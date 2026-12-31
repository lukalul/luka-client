package dev.subframe;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Desktop sound and the microphone while connected (settings: Desktop audio, Microphone). The helper
 * (luka-audio, for Windows and Linux) writes each track as raw 10-second pieces in {@code subframe/.audio-<time>/}, sample-exact on the
 * same clock as {@link System#nanoTime()}: frame f of a track is at T0 + f / 48000 s. Pieces older than what a take or
 * an instant replay clip can still need are deleted. Saving a recording cuts its time span out of the pieces and
 * encodes each track to Opus beside it (see {@link AudioTracks}); a track that stayed silent is not kept.
 */
final class AudioCapture {
    private static final long SEG_FRAMES = 480_000L;
    private static final long SEG_NS = 10_000_000_000L;

    private final File dir;
    private final Process proc;
    private final long recT0;
    private volatile long audioT0 = Long.MIN_VALUE;
    private final List<String> tracks = new ArrayList<String>();
    private long lastPrune;

    private AudioCapture(File dir, Process proc, long recT0, boolean desktop, boolean mic) {
        this.dir = dir;
        this.proc = proc;
        this.recT0 = recT0;
        if (desktop) tracks.add(AudioTracks.DESKTOP);
        if (mic) tracks.add(AudioTracks.MIC);
    }

    /** Starts the helper when a track is switched on; null otherwise. recT0: the recorder's clock zero. */
    static AudioCapture start(File subframeDir, long recT0) {
        boolean desktop = SubFrameMod.recordDesktop;
        String mic = SubFrameMod.micDevice == null ? "" : SubFrameMod.micDevice.trim();
        if (!AudioTracks.SUPPORTED || !desktop && mic.isEmpty()) {
            return null;
        }
        try {
            File dir = new File(subframeDir, ".audio-" + new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()));
            List<String> cmd = new ArrayList<String>(Arrays.asList(AudioTracks.helper().getAbsolutePath(), "capture", "--dir", dir.getAbsolutePath()));
            if (desktop) {
                cmd.add("--desktop");
                cmd.add(Long.toString(pid()));
            }
            if (!mic.isEmpty()) {
                cmd.add("--mic");
                cmd.add(mic);
            }
            Process p = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.to(AudioTracks.NULL_FILE)).start();
            final AudioCapture c = new AudioCapture(dir, p, recT0, desktop, !mic.isEmpty());
            Thread reader = new Thread(new Runnable() {
                public void run() {
                    c.readHelper();
                }
            }, "SubFrame audio");
            reader.setDaemon(true);
            reader.start();
            return c;
        } catch (Exception e) {
            SubFrameMod.LOG.error("[audio] could not start the audio helper", e);
            Recorder.chat("Desktop sound and microphone are not recorded: the sound helper did not start (see the game log).");
            return null;
        }
    }

    /** What went wrong, from the helper's "ERR track reason" line. */
    private static String reason(String line) {
        String[] p = line.split(" ", 3);
        return p.length < 3 || p[2].isEmpty() ? "the sound system refused" : p[2];
    }

    /** This game's process id (Java 8 has no ProcessHandle): "pid@host". */
    private static long pid() {
        String name = ManagementFactory.getRuntimeMXBean().getName();
        try {
            return Long.parseLong(name.substring(0, name.indexOf('@')));
        } catch (Exception e) {
            return 0;
        }
    }

    private void readHelper() {
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8));
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("T0 ")) {
                    audioT0 = Long.parseLong(line.substring(3).trim());
                } else if (line.startsWith("NOW ")) {
                    long helperNow = Long.parseLong(line.substring(4).trim());
                    long diff = System.nanoTime() - helperNow;
                    if (Math.abs(diff) > 1_000_000_000L && audioT0 != Long.MIN_VALUE) {
                        // a different clock than nanoTime (should not happen): line it up by when the line arrived
                        audioT0 += diff;
                        SubFrameMod.LOG.warn("[audio] helper clock differs by " + diff / 1_000_000 + " ms; corrected");
                    }
                } else if (line.startsWith("ERR ")) {
                    SubFrameMod.LOG.warn("[audio] " + line.substring(4));
                    if (line.startsWith("ERR mic")) {
                        Recorder.chat("Could not open the microphone for the recording (" + AudioTracks.micName(SubFrameMod.micDevice) + "): " + reason(line));
                    } else if (line.startsWith("ERR desktop")) {
                        Recorder.chat("Could not record the desktop sound: " + reason(line));
                    }
                } else if (line.startsWith("OK ")) {
                    SubFrameMod.LOG.info("[audio] recording " + line.substring(3));
                }
            }
        } catch (Exception e) {
            SubFrameMod.LOG.warn("[audio] helper output: " + e);
        }
    }

    /** Deletes pieces that end before this time (nanoTime). At most every 5 seconds. */
    void prune(long keepFromNs) {
        long now = System.nanoTime();
        if (now - lastPrune < 5_000_000_000L || audioT0 == Long.MIN_VALUE) {
            return;
        }
        lastPrune = now;
        long lastGone = (keepFromNs - audioT0) / SEG_NS - 1;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            String n = f.getName();
            int dash = n.lastIndexOf('-');
            if (dash < 0 || !n.endsWith(".raw")) continue;
            try {
                long k = Long.parseLong(n.substring(dash + 1, n.length() - 4));
                if (k <= lastGone) f.delete();
            } catch (NumberFormatException ignored) {
            }
        }
    }

    /**
     * Saves the tracks for recorded nanoTime span [fromNs, toNs] beside the recording. Blocks (saver threads): waits
     * until the helper has written past toNs, then encodes with ffmpeg.
     */
    void save(File recording, long fromNs, long toNs) {
        if (audioT0 == Long.MIN_VALUE || tracks.isEmpty()) {
            return;
        }
        long wait = toNs + 450_000_000L - System.nanoTime();
        if (wait > 0) {
            try {
                Thread.sleep(wait / 1_000_000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        if (!FfmpegInstaller.ready()) {
            Recorder.chat("The sound tracks were not saved: ffmpeg is needed (Replays > Settings > Find ffmpeg).");
            return;
        }
        long a = frameAt(fromNs), b = frameAt(toNs);
        int kept = 0;
        for (String t : tracks) {
            try {
                if (encode(t, a, b, SideFiles.toWrite(recording, t + ".opus"))) kept++;
            } catch (Exception e) {
                SubFrameMod.LOG.error("[audio] could not save the " + t + " track of " + recording.getName(), e);
            }
        }
        if (kept > 0) {
            try {
                AudioTracks.write(recording, fromNs - recT0, fromNs);
            } catch (Exception e) {
                SubFrameMod.LOG.error("[audio] could not write " + AudioTracks.sidecar(recording), e);
            }
        }
    }

    private long frameAt(long ns) {
        return (long) Math.floor((ns - audioT0) * (double) AudioTracks.RATE / 1e9);
    }

    /** Encodes frames [a, b) of a track to Opus. False when the track stayed silent (nothing kept). */
    private boolean encode(String track, long a, long b, File out) throws Exception {
        int channels = AudioTracks.MIC.equals(track) ? 1 : 2;
        int bpf = channels * 2;
        File tmp = new File(out.getPath() + ".part");
        List<String> cmd = new ArrayList<String>(Arrays.asList(SubFrameMod.ffmpegPath, "-y", "-v", "error",
                "-f", "s16le", "-ar", "48000", "-ac", Integer.toString(channels), "-i", "pipe:0",
                "-c:a", "libopus", "-b:a", channels == 1 ? "32k" : "96k", "-vbr", "on",
                "-application", channels == 1 ? "voip" : "audio", "-f", "ogg", tmp.getAbsolutePath()));
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.to(AudioTracks.NULL_FILE)).start();
        int peak = 0;
        byte[] buf = new byte[(int) (48000 * bpf / 10)];
        OutputStream o = p.getOutputStream();
        try {
            long f = a;
            while (f < b) {
                long seg = Math.floorDiv(f, SEG_FRAMES);
                long inSeg = f - seg * SEG_FRAMES;
                int n = (int) Math.min(buf.length / bpf, Math.min(b - f, SEG_FRAMES - inSeg));
                Arrays.fill(buf, 0, n * bpf, (byte) 0);
                File piece = new File(dir, track + "-" + String.format(Locale.ROOT, "%06d", seg) + ".raw");
                if (seg >= 0 && piece.isFile()) {
                    try (RandomAccessFile raf = new RandomAccessFile(piece, "r")) {
                        long pos = inSeg * bpf;
                        if (pos < raf.length()) {
                            raf.seek(pos);
                            int want = (int) Math.min(n * (long) bpf, raf.length() - pos);
                            raf.readFully(buf, 0, want);
                        }
                    }
                }
                for (int i = 0; i + 1 < n * bpf; i += 2) {
                    int v = Math.abs((short) ((buf[i] & 0xFF) | (buf[i + 1] << 8)));
                    if (v > peak) peak = v;
                }
                o.write(buf, 0, n * bpf);
                f += n;
            }
        } finally {
            o.close();
        }
        int code = p.waitFor();
        if (code != 0 || !tmp.isFile()) {
            tmp.delete();
            throw new IllegalStateException("ffmpeg exit " + code + " (libopus missing from this ffmpeg?)");
        }
        if (peak < 33) {
            // nothing but silence (-60 dB): not worth a track
            tmp.delete();
            SubFrameMod.LOG.info("[audio] " + track + " was silent; no track kept");
            return false;
        }
        java.nio.file.Files.move(tmp.toPath(), out.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        SubFrameMod.LOG.info(String.format(Locale.ROOT, "[audio] %s: %.1f s, %d KB", out.getName(), (b - a) / 48000.0, out.length() / 1024));
        return true;
    }

    /** Ends the helper and deletes its pieces. */
    void stop() {
        try {
            OutputStream o = proc.getOutputStream();
            o.write("quit\n".getBytes(StandardCharsets.US_ASCII));
            o.flush();
            o.close();
        } catch (Exception ignored) {
        }
        try {
            if (!proc.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) proc.destroy();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            proc.destroy();
        }
        deleteDir(dir);
    }

    /** Pieces left by a game that did not end cleanly: folders nothing wrote to for two minutes. */
    static void cleanOld(File subframeDir) {
        File[] dirs = subframeDir.listFiles();
        if (dirs == null) return;
        long now = System.currentTimeMillis();
        for (File d : dirs) {
            if (!d.isDirectory() || !d.getName().startsWith(".audio-")) continue;
            long newest = d.lastModified();
            File[] in = d.listFiles();
            if (in != null) for (File f : in) newest = Math.max(newest, f.lastModified());
            if (now - newest > 120_000L) deleteDir(d);
        }
    }

    private static void deleteDir(File d) {
        File[] in = d.listFiles();
        if (in != null) for (File f : in) f.delete();
        d.delete();
    }
}
