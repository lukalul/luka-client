package dev.subframe;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.SoundCategory;

/**
 * Plays a recording's desktop audio and microphone in the viewer and the studio preview, following the viewer's
 * clock: it pauses with it, follows its speed (pitch kept) and starts over at the new place after a jump. ffmpeg
 * decodes each track from the playhead; the tracks are mixed here with their volumes and played on the sound card
 * beside the game. The game sound's own volume slider scales the game's master volume while a replay is open.
 */
final class AudioPlayer implements Runnable {
    private static AudioPlayer current;
    private static float appliedMaster = -1;
    /** The game's master volume: desktop audio and microphone follow it too (a muted game plays nothing). */
    private static volatile float masterLevel = 1f;
    private static int frames;

    private final File recording;
    private final AudioTracks tracks;
    private volatile boolean running = true;
    private volatile boolean playing;
    private volatile double clockNs, speed = 1;
    private volatile long clockAt;

    private AudioPlayer(File recording, AudioTracks tracks) {
        this.recording = recording;
        this.tracks = tracks;
    }

    /** Volumes {game, desktop, mic}: the studio's own while it is open, else the viewer's. */
    static float[] volumes() {
        return Studio.open ? new float[]{Studio.volGame, Studio.volDesktop, Studio.volMic}
                : new float[]{SubFrameMod.volGame, SubFrameMod.volDesktop, SubFrameMod.volMic};
    }

    /** Every frame (client thread). */
    static void frame() {
        Replay r = Replay.active;
        Minecraft mc = Minecraft.getMinecraft();
        boolean watching = r != null && r.isWatching();
        // the game sound's volume: the master level times the slider while watching
        float base = mc.gameSettings.getSoundLevel(SoundCategory.MASTER);
        masterLevel = base;
        float want = watching ? base * Math.min(2f, volumes()[0]) : -1;
        if (want != appliedMaster || watching && ++frames % 60 == 0) {
            if (want >= 0) {
                mc.getSoundHandler().setSoundLevel(SoundCategory.MASTER, Math.min(1f, want));
            } else if (appliedMaster >= 0) {
                mc.getSoundHandler().setSoundLevel(SoundCategory.MASTER, base);
            }
            appliedMaster = want;
        }
        File file = watching ? r.recordingFile() : null;
        if (current != null && (file == null || !current.recording.equals(file))) {
            current.running = false;
            current = null;
        }
        if (file == null) {
            return;
        }
        if (current == null) {
            AudioTracks t = AudioTracks.load(file);
            if (t == null || !FfmpegInstaller.ready()) {
                return;
            }
            current = new AudioPlayer(file, t);
            Thread th = new Thread(current, "SubFrame audio playback");
            th.setDaemon(true);
            th.start();
        }
        current.clockNs = r.clockNs();
        current.clockAt = System.nanoTime();
        current.speed = r.clockSpeed();
        current.playing = r.clockRunning();
    }

    /** A track was deleted or the volumes changed a lot: start over (next frame). */
    static void reload() {
        if (current != null) {
            current.running = false;
            current = null;
        }
    }

    private static final int CHUNK = 480; // 10 ms

    public void run() {
        SourceDataLine line = null;
        List<Process> procs = new ArrayList<Process>();
        List<InputStream> ins = new ArrayList<InputStream>();
        List<String> names = new ArrayList<String>();
        try {
            AudioFormat fmt = new AudioFormat(48000f, 16, 2, true, false);
            line = AudioSystem.getSourceDataLine(fmt);
            line.open(fmt, 48000 * 4 / 10); // 100 ms
            line.start();
            int lineSize = line.getBufferSize();
            byte[] in = new byte[CHUNK * 4];
            float[] mix = new float[CHUNK * 2];
            byte[] out = new byte[CHUNK * 4];
            double startS = 0, decSpeed = 1;
            long written = 0;
            while (running) {
                double sp = speed;
                boolean on = playing && sp >= 0.25 && sp <= 4;
                if (!on) {
                    if (!procs.isEmpty()) {
                        stopAll(procs, ins, names);
                        line.flush();
                    }
                    Thread.sleep(15);
                    continue;
                }
                // where the viewer is now: its clock plus the time since it was read
                double want = (clockNs + (System.nanoTime() - clockAt) * sp - tracks.startNs) / 1e9;
                long queued = (lineSize - line.available()) / 4;
                double heard = startS + (written - queued) / 48000.0 * decSpeed;
                if (procs.isEmpty() || Math.abs(sp - decSpeed) > 1e-6 || Math.abs(heard - want) > 0.12) {
                    stopAll(procs, ins, names);
                    line.flush();
                    startS = want;
                    decSpeed = sp;
                    written = 0;
                    for (String t : tracks.tracks) {
                        Process p = AudioTracks.decoder(SubFrameMod.ffmpegPath, AudioTracks.trackFile(recording, t), startS, -1, sp, "s16le");
                        procs.add(p);
                        ins.add(p.getInputStream());
                        names.add(t);
                    }
                    // ffmpeg takes a moment to start: wait for its first bytes, then skip what the viewer played meanwhile
                    for (InputStream i : ins) {
                        readFully(i, in);
                    }
                    double lag = (clockNs + (System.nanoTime() - clockAt) * sp - tracks.startNs) / 1e9 - startS - CHUNK / 48000.0 * sp;
                    if (lag > 0) {
                        long drop = (long) (lag / sp * 48000) * 4;
                        for (InputStream i : ins) {
                            skipFully(i, drop);
                        }
                        startS += lag;
                    }
                    startS += CHUNK / 48000.0 * sp;
                }
                float[] v = volumes();
                v[1] *= masterLevel;
                v[2] *= masterLevel;
                java.util.Arrays.fill(mix, 0f);
                for (int i = 0; i < ins.size(); i++) {
                    int got = readFully(ins.get(i), in);
                    float g = AudioTracks.MIC.equals(names.get(i)) ? v[2] : v[1];
                    if (g <= 0f) continue;
                    for (int k = 0; k + 1 < got; k += 2) {
                        mix[k / 2] += (short) ((in[k] & 0xFF) | (in[k + 1] << 8)) * g;
                    }
                }
                for (int k = 0; k < mix.length; k++) {
                    int s = (int) Math.max(-32768, Math.min(32767, mix[k]));
                    out[k * 2] = (byte) s;
                    out[k * 2 + 1] = (byte) (s >> 8);
                }
                line.write(out, 0, out.length);
                written += CHUNK;
            }
        } catch (Exception e) {
            SubFrameMod.LOG.warn("[audio] playback stopped: " + e);
        } finally {
            stopAll(procs, ins, names);
            if (line != null) {
                line.stop();
                line.close();
            }
        }
    }

    private static int readFully(InputStream in, byte[] b) throws java.io.IOException {
        int got = 0;
        while (got < b.length) {
            int n = in.read(b, got, b.length - got);
            if (n < 0) {
                java.util.Arrays.fill(b, got, b.length, (byte) 0);
                return b.length;
            }
            got += n;
        }
        return got;
    }

    private static void skipFully(InputStream in, long n) throws java.io.IOException {
        byte[] b = new byte[8192];
        while (n > 0) {
            int r = in.read(b, 0, (int) Math.min(b.length, n));
            if (r < 0) return;
            n -= r;
        }
    }

    private static void stopAll(List<Process> procs, List<InputStream> ins, List<String> names) {
        for (Process p : procs) {
            p.destroy();
        }
        procs.clear();
        ins.clear();
        names.clear();
    }
}
