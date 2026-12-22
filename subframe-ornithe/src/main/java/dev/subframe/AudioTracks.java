package dev.subframe;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import net.minecraft.client.Minecraft;

/**
 * Desktop and microphone sound recorded beside a recording, each its own track:
 * {@code <name>.desktop.opus} and {@code <name>.mic.opus} next to {@code <name>.sfr}, and {@code <name>.audio} saying
 * at which recorded time (ns, the recording's own clock) their first sample is. Deleting a track deletes its file;
 * the recording itself never changes. The game's own sounds are not a track: they are rebuilt from the recording
 * (see {@link SoundTrack}), so they follow the camera in renders.
 */
final class AudioTracks {
    static final String DESKTOP = "desktop", MIC = "mic";
    static final List<String> NAMES = Collections.unmodifiableList(Arrays.asList(DESKTOP, MIC));
    static final int RATE = 48000;
    static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    private static final boolean LINUX = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
    private static final boolean X64 = System.getProperty("os.arch", "").matches("amd64|x86_64");
    /** Whether the desktop sound and a microphone can be recorded here: there is a helper for this system. */
    static final boolean SUPPORTED = WINDOWS || LINUX && X64;
    /** Where unwanted process output goes (Java 8 has no Redirect.DISCARD). */
    static final File NULL_FILE = new File(WINDOWS ? "NUL" : "/dev/null");

    /** Recorded time (ns) of the tracks' first sample. */
    final long startNs;
    final List<String> tracks;

    private AudioTracks(long startNs, List<String> tracks) {
        this.startNs = startNs;
        this.tracks = tracks;
    }

    boolean has(String track) {
        return tracks.contains(track);
    }

    static String label(String track) {
        return DESKTOP.equals(track) ? "Desktop audio" : MIC.equals(track) ? "Microphone" : track;
    }

    // ---- files ----

    static String base(File recording) {
        return recording.getName().replaceAll("\\.sfr$", "");
    }

    static File sidecar(File recording) {
        return new File(recording.getParentFile(), base(recording) + ".audio");
    }

    static File trackFile(File recording, String track) {
        return new File(recording.getParentFile(), base(recording) + "." + track + ".opus");
    }

    /** The tracks of this recording, or null when it has none. */
    static AudioTracks load(File recording) {
        if (recording == null) {
            return null;
        }
        File f = sidecar(recording);
        if (!f.isFile()) {
            return null;
        }
        Properties p = new Properties();
        try (FileInputStream in = new FileInputStream(f)) {
            p.load(in);
            long start = Long.parseLong(p.getProperty("start", "0").trim());
            List<String> list = new ArrayList<String>();
            for (String t : NAMES) {
                if (trackFile(recording, t).isFile()) {
                    list.add(t);
                }
            }
            return list.isEmpty() ? null : new AudioTracks(start, list);
        } catch (Exception e) {
            SubFrameMod.LOG.warn("[audio] could not read " + f + ": " + e);
            return null;
        }
    }

    static void write(File recording, long startNs, long startNano) throws java.io.IOException {
        Properties p = new Properties();
        p.setProperty("start", Long.toString(startNs));
        p.setProperty("startNano", Long.toString(startNano));
        p.setProperty("rate", Integer.toString(RATE));
        try (FileOutputStream out = new FileOutputStream(sidecar(recording))) {
            p.store(out, "SubFrame audio tracks: start = recorded time (ns) of the first sample");
        }
    }

    static void deleteTrack(File recording, String track) {
        trackFile(recording, track).delete();
        if (load(recording) == null) {
            sidecar(recording).delete();
        }
    }

    static void deleteAll(File recording) {
        for (String t : NAMES) {
            trackFile(recording, t).delete();
        }
        sidecar(recording).delete();
    }

    static void rename(File from, File to) {
        for (String t : NAMES) {
            File f = trackFile(from, t);
            if (f.isFile()) {
                f.renameTo(trackFile(to, t));
            }
        }
        File s = sidecar(from);
        if (s.isFile()) {
            s.renameTo(sidecar(to));
        }
    }

    // ---- the helper (source in native/luka-audio; Linux: PipeWire, PulseAudio or ALSA) ----

    /** This system's helper from this jar, put in subframe/bin when missing or different. */
    static synchronized File helper() throws Exception {
        File d = new File(Minecraft.getMinecraft().mcDataDir, "subframe" + File.separator + "bin");
        d.mkdirs();
        String name = WINDOWS ? "luka-audio.exe" : "luka-audio-linux-x64";
        File target = new File(d, name);
        byte[] bytes;
        try (InputStream in = AudioTracks.class.getResourceAsStream("/subframe/" + name)) {
            if (in == null) {
                throw new IllegalStateException(name + " is missing from the jar");
            }
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[16384];
            int n;
            while ((n = in.read(b)) > 0) {
                buf.write(b, 0, n);
            }
            bytes = buf.toByteArray();
        }
        if (!target.isFile() || target.length() != bytes.length || !Arrays.equals(Files.readAllBytes(target.toPath()), bytes)) {
            File tmp = new File(d, name + ".tmp");
            Files.write(tmp.toPath(), bytes);
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        if (!WINDOWS && !target.canExecute()) {
            target.setExecutable(true);
        }
        return target;
    }

    /** Microphones as {id, name}; filled by {@link #refreshMics()}. */
    static volatile List<String[]> mics = Collections.emptyList();
    private static volatile boolean listing, listed;

    /** Lists the microphones the first time they are needed. */
    static void listMicsOnce() {
        if (!listed) {
            listed = true;
            refreshMics();
        }
    }

    /** Lists the microphones in the background (a fraction of a second). */
    static void refreshMics() {
        if (!SUPPORTED || listing) {
            return;
        }
        listing = true;
        Thread t = new Thread(new Runnable() {
            public void run() {
                try {
                    Process p = new ProcessBuilder(helper().getAbsolutePath(), "devices").redirectError(ProcessBuilder.Redirect.to(NULL_FILE)).start();
                    List<String[]> out = new ArrayList<String[]>();
                    BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
                    String line;
                    while ((line = r.readLine()) != null) {
                        String[] f = line.split("\t");
                        if (f.length >= 3 && "mic".equals(f[0])) {
                            out.add(new String[]{f[1], f[2]});
                        }
                    }
                    p.waitFor();
                    mics = out;
                } catch (Exception e) {
                    SubFrameMod.LOG.warn("[audio] could not list the microphones: " + e);
                } finally {
                    listing = false;
                }
            }
        }, "SubFrame mic list");
        t.setDaemon(true);
        t.start();
    }

    /** The shown name of a microphone setting ("default" = the system's default microphone). */
    static String micName(String id) {
        if (id == null || id.isEmpty()) {
            return "Off";
        }
        if ("default".equals(id)) {
            return "System default";
        }
        for (String[] m : mics) {
            if (m[0].equals(id)) {
                return m[1];
            }
        }
        return SubFrameMod.micName.isEmpty() ? "Chosen microphone" : SubFrameMod.micName;
    }

    /** The next microphone setting after this one: off, system default, then each microphone. */
    static String nextMic(String id) {
        List<String> order = new ArrayList<String>();
        order.add("");
        order.add("default");
        for (String[] m : mics) {
            order.add(m[0]);
        }
        int i = order.indexOf(id == null ? "" : id);
        return order.get((i + 1) % order.size());
    }

    // ---- decoding (viewer playback and renders) ----

    /** ffmpeg filters for a speed: atempo takes 0.5..2 per step, so slower or faster speeds chain several. */
    static String atempo(double speed) {
        StringBuilder sb = new StringBuilder();
        double s = speed;
        while (s > 2.0) {
            sb.append("atempo=2.0,");
            s /= 2.0;
        }
        while (s < 0.5) {
            sb.append("atempo=0.5,");
            s /= 0.5;
        }
        sb.append(String.format(Locale.ROOT, "atempo=%.6f", s));
        return sb.toString();
    }

    /**
     * ffmpeg decoding a track from {@code fromS} seconds into the file as 48 kHz stereo (format "s16le" or "f32le") on
     * its standard output, played at {@code speed} (recorded seconds per output second, pitch kept); {@code durS}
     * recorded seconds, or all when negative. Starting before the file adds silence in front.
     */
    static Process decoder(String ffmpeg, File track, double fromS, double durS, double speed, String format) throws java.io.IOException {
        List<String> cmd = new ArrayList<String>(Arrays.asList(ffmpeg, "-v", "error", "-nostdin"));
        double skip = Math.max(0, fromS);
        if (skip > 0) {
            cmd.add("-ss");
            cmd.add(String.format(Locale.ROOT, "%.6f", skip));
        }
        if (durS >= 0) {
            cmd.add("-t");
            cmd.add(String.format(Locale.ROOT, "%.6f", durS + Math.min(0, fromS)));
        }
        cmd.add("-i");
        cmd.add(track.getAbsolutePath());
        StringBuilder af = new StringBuilder("aresample=48000");
        if (fromS < 0) {
            long ms = Math.round(-fromS * 1000);
            af.append(",adelay=").append(ms).append('|').append(ms);
        }
        if (Math.abs(speed - 1) > 1e-6) {
            af.append(',').append(atempo(speed));
        }
        cmd.addAll(Arrays.asList("-af", af.toString(), "-ac", "2", "-ar", "48000", "-f", format, "pipe:1"));
        return new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.to(NULL_FILE)).start();
    }

    /** Reads a whole stream (a decoder's output). */
    static byte[] readAll(InputStream in) throws java.io.IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(1 << 20);
        byte[] b = new byte[1 << 16];
        int n;
        while ((n = in.read(b)) > 0) {
            out.write(b, 0, n);
        }
        return out.toByteArray();
    }
}
