package dev.subframe;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.ISound;
import net.minecraft.client.audio.SoundCategory;
import net.minecraft.client.audio.SoundEventAccessorComposite;
import net.minecraft.client.audio.SoundHandler;
import net.minecraft.client.audio.SoundPoolEntry;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;

/**
 * The game's sounds in rendered replays. A render runs slower or
 * faster than real time, so the sound card's output cannot be recorded. Instead every sound the game starts during a
 * render is noted with its place on the video timeline (the recorded time of the subframe it started in, minus the
 * render's start, which is exactly where its frames land), its file, volume and pitch, and where it is relative to the
 * camera. When the video is done, the files are decoded with ffmpeg, mixed into a 48 kHz stereo track (distance fade
 * and left/right placement like the game's), and the track is added to the video as AAC without encoding the picture
 * again. So the sound is in sync at any frame rate and with any number of subframes. The master volume slider is left
 * out (players often mute while rendering); each category slider (players, blocks, ...) is kept.
 */
final class SoundTrack {
    static final int RATE = 48000;

    /** The track of the render in progress, or null. */
    static volatile SoundTrack current;

    /**
     * True while the render draws its throwaway frames before the first one: the game keeps ticking the same moment
     * there, so a sound that repeats while it lasts (eating, drinking, walking) would pile up at the video's start.
     */
    static volatile boolean holding;

    private static final class Event {
        double at;
        ResourceLocation file;
        float gain, pitch, range;
        boolean positional;
        double x, y, z, lx, ly, lz;
        float yaw;
    }

    private final long startT;
    private volatile long nowT;
    /** Recorded seconds per video second (studio speed), the recording (for its desktop/mic tracks) and the volumes. */
    private final double speed;
    private final File recording;
    private final float gameGain, desktopGain, micGain;

    /** Volumes {game, desktop, mic} a render job asked for (studio), else null: the viewer's settings. */
    static volatile float[] jobVolumes;
    private final List<Event> events = new ArrayList<Event>();

    private SoundTrack(long startT, File recording, double speed) {
        this.startT = startT;
        this.nowT = startT;
        this.recording = recording;
        this.speed = speed > 0 ? speed : 1;
        float[] v = jobVolumes;
        gameGain = v != null ? v[0] : SubFrameMod.volGame;
        desktopGain = v != null ? v[1] : SubFrameMod.volDesktop;
        micGain = v != null ? v[2] : SubFrameMod.volMic;
    }

    /** A render of this recording starts at this recorded time (ns), at this speed (recorded s per video s). */
    static void begin(long startT, File recording, double speed) {
        holding = false;
        current = new SoundTrack(startT, recording, speed);
    }

    /** The render is about to draw (and tick up to) this recorded time. */
    static void at(long t) {
        SoundTrack s = current;
        if (s != null) s.nowT = t;
    }

    /** SoundManager.playSound, at its start (before the master volume check, so a muted game still fills the track). */
    static void onSound(ISound sound) {
        SoundTrack s = current;
        if (s == null || sound == null || holding) return;
        try {
            s.add(sound);
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("[sound] could not note a sound: " + t);
        }
    }

    private void add(ISound sound) {
        Minecraft mc = Minecraft.getMinecraft();
        SoundHandler handler = mc.getSoundHandler();
        SoundEventAccessorComposite accessor = handler.getSound(sound.getSoundLocation());
        if (accessor == null) return;
        SoundPoolEntry entry = accessor.m_55656588(); // cloneEntry (unmapped in 1.7.10)
        if (entry == null || entry == SoundHandler.missing_sound) return;
        SoundCategory category = accessor.getSoundCategory();
        float level = category == null || category == SoundCategory.MASTER ? 1f : mc.gameSettings.getSoundLevel(category);
        Event e = new Event();
        e.at = (nowT - startT) / 1e9 / speed;
        e.file = entry.getSoundPoolEntryLocation();
        e.gain = clamp((float) (sound.getVolume() * entry.getVolume() * level), 0f, 1f) * gameGain;
        e.pitch = clamp((float) (sound.getPitch() * entry.getPitch()), 0.5f, 2f);
        e.range = 16f * Math.max(1f, sound.getVolume());
        e.positional = !"NONE".equals(String.valueOf(sound.getAttenuationType())); // the nested enum is not visible to javac in the remapped 1.7.10 jar
        e.x = sound.getXPosF();
        e.y = sound.getYPosF();
        e.z = sound.getZPosF();
        Entity eye = mc.renderViewEntity;
        if (eye != null) {
            e.lx = eye.posX;
            e.ly = eye.posY + eye.getEyeHeight();
            e.lz = eye.posZ;
            e.yaw = eye.rotationYaw;
        } else {
            e.positional = false;
        }
        if (e.gain <= 0f || e.at < 0) return;
        synchronized (events) {
            events.add(e);
        }
    }

    /**
     * The render ended: reads the sound files (here, on the game thread, through the resource packs), then mixes and adds
     * the track on a background thread. video: the finished mp4, or null for a PNG render (the track goes to wav).
     */
    private static final java.util.ArrayDeque<Thread> WORKERS = new java.util.ArrayDeque<Thread>();

    /**
     * Waits (up to 5 minutes each) until at most this many finished renders still get their sound: a job draws its next clip
     * meanwhile, and joins the clips once all have it.
     */
    static void awaitWorkers(int left) {
        while (WORKERS.size() > left) {
            try {
                WORKERS.poll().join(300000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    static void end(File video, File wavIfNoVideo, double seconds, String ffmpeg) {
        SoundTrack s = current;
        current = null;
        if (s == null || seconds <= 0 || video == null && wavIfNoVideo == null) return;
        final List<Event> list;
        synchronized (s.events) {
            list = new ArrayList<Event>(s.events);
        }
        final List<Object[]> extra = s.extraTracks();
        if (list.isEmpty() && extra.isEmpty()) {
            SubFrameMod.LOG.info("[sound] no sounds in this render");
            return;
        }
        final Map<ResourceLocation, byte[]> files = new HashMap<ResourceLocation, byte[]>();
        for (Event e : list) {
            if (files.containsKey(e.file)) continue;
            try (InputStream in = Minecraft.getMinecraft().getResourceManager().getResource(e.file).getInputStream()) {
                files.put(e.file, readAll(in));
            } catch (Throwable t) {
                files.put(e.file, null);
                SubFrameMod.LOG.warn("[sound] could not read " + e.file + ": " + t);
            }
        }
        Thread worker = new Thread(() -> {
            try {
                mixAndAdd(list, files, seconds, ffmpeg, video, wavIfNoVideo, extra, s.startT, s.speed);
            } catch (Throwable t) {
                SubFrameMod.LOG.error("[sound] adding the sound to the render failed", t);
            }
        }, "SubFrame sound track");
        worker.setDaemon(false);
        worker.start();
        WORKERS.add(worker);
        if (Boolean.getBoolean("subframe.selftest")) {
            // the self-test quits the game right after the render: wait for the track (rig renders)
            try {
                worker.join(300000);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** The recording's desktop/mic tracks for this render: {File, gain, startNs}, the muted ones left out. */
    private List<Object[]> extraTracks() {
        List<Object[]> out = new ArrayList<Object[]>();
        AudioTracks a = AudioTracks.load(recording);
        if (a == null) return out;
        for (String t : a.tracks) {
            float g = AudioTracks.MIC.equals(t) ? micGain : desktopGain;
            if (g > 0f) out.add(new Object[]{AudioTracks.trackFile(recording, t), g, a.startNs});
        }
        return out;
    }

    private static void mixAndAdd(List<Event> list, Map<ResourceLocation, byte[]> files, double seconds, String ffmpeg,
                                  File video, File wavIfNoVideo, List<Object[]> extra, long startT, double speed)
            throws IOException, InterruptedException {
        long t0 = System.nanoTime();
        // all decoding at once on a few threads: one after another this took longer than drawing a short clip
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(2, Math.min(6, Runtime.getRuntime().availableProcessors() - 1)));
        List<Future<byte[]>> tracks = new ArrayList<Future<byte[]>>();
        Map<ResourceLocation, float[]> pcm = new HashMap<ResourceLocation, float[]>();
        try {
            // desktop audio and microphone: decoded at the render's speed from where the render starts
            for (Object[] x : extra) {
                tracks.add(pool.submit(() -> {
                    Process p = AudioTracks.decoder(ffmpeg, (File) x[0], (startT - (Long) x[2]) / 1e9, seconds * speed, speed, "f32le");
                    byte[] raw = AudioTracks.readAll(p.getInputStream());
                    p.waitFor();
                    return raw;
                }));
            }
            Map<ResourceLocation, Future<float[]>> decoding = new HashMap<ResourceLocation, Future<float[]>>();
            for (Map.Entry<ResourceLocation, byte[]> f : files.entrySet()) {
                byte[] file = f.getValue();
                if (file != null) decoding.put(f.getKey(), pool.submit(() -> decode(ffmpeg, file)));
            }
            for (Map.Entry<ResourceLocation, Future<float[]>> f : decoding.entrySet()) pcm.put(f.getKey(), result(f.getValue()));
        } finally {
            pool.shutdown(); // what was handed in still finishes
        }
        int frames = (int) Math.ceil(seconds * RATE);
        float[] mix = new float[frames * 2];
        int used = 0;
        for (Event e : list) {
            float[] src = pcm.get(e.file);
            if (src == null || src.length == 0) continue;
            float left = e.gain, right = e.gain;
            if (e.positional) {
                double dx = e.x - e.lx, dy = e.y - e.ly, dz = e.z - e.lz;
                double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
                float fade = (float) Math.max(0, 1 - dist / e.range);
                if (fade <= 0f) continue;
                left *= fade;
                right *= fade;
                double flat = Math.sqrt(dx * dx + dz * dz);
                if (flat > 1e-3) {
                    double yaw = Math.toRadians(e.yaw);
                    // the camera looks along (-sin yaw, cos yaw) in x/z; its right hand is (-cos yaw, -sin yaw)
                    double side = (dx * -Math.cos(yaw) + dz * -Math.sin(yaw)) / flat;
                    double amount = side * Math.min(1, flat / 2.0); // close sounds stay nearly centred
                    if (amount > 0) left *= (float) (1 - 0.7 * amount);
                    else right *= (float) (1 + 0.7 * amount);
                }
            }
            int start = (int) Math.round(e.at * RATE);
            double pos = 0;
            for (int i = start; i < frames; i++) {
                int a = (int) pos;
                if (a + 1 >= src.length) break;
                float f = (float) (pos - a);
                float v = src[a] + (src[a + 1] - src[a]) * f;
                mix[i * 2] += v * left;
                mix[i * 2 + 1] += v * right;
                pos += e.pitch;
            }
            used++;
        }
        for (int track = 0; track < extra.size(); track++) {
            Object[] x = extra.get(track);
            File f = (File) x[0];
            float g = (Float) x[1];
            double from = (startT - (Long) x[2]) / 1e9;
            byte[] raw = result(tracks.get(track));
            ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
            int n = Math.min(mix.length, raw.length / 4);
            for (int i = 0; i < n; i++) mix[i] += bb.getFloat(i * 4) * g;
            used++;
            SubFrameMod.LOG.info(String.format(java.util.Locale.ROOT, "[sound] added %s at %.0f%% from %.2f s", f.getName(), g * 100, from));
        }
        // keep loud moments (many sounds at once) from clipping harshly: soft limit above 0.8
        for (int i = 0; i < mix.length; i++) {
            float v = mix[i], a = Math.abs(v);
            if (a > 0.8f) mix[i] = Math.signum(v) * (0.8f + 0.2f * (float) Math.tanh((a - 0.8f) / 0.2f));
        }
        File wav = video != null ? new File(video.getPath() + ".sound.wav") : wavIfNoVideo;
        writeWav(wav, mix);
        SubFrameMod.LOG.info(String.format(java.util.Locale.ROOT, "[sound] mixed %d of %d sounds (%d files) into %.1f s in %.1f s",
                used, list.size(), pcm.size(), seconds, (System.nanoTime() - t0) / 1e9));
        if (video == null) {
            SubFrameMod.LOG.info("[sound] the sound of this PNG render is in " + wav);
            return;
        }
        File joined = new File(video.getPath() + ".sound.mp4");
        List<String> cmd = new ArrayList<String>(Arrays.asList(ffmpeg, "-y", "-loglevel", "error", "-i", video.getAbsolutePath(),
                "-i", wav.getAbsolutePath(), "-map", "0:v:0", "-map", "1:a:0", "-c:v", "copy", "-c:a", "aac", "-b:a", "192k",
                "-shortest", "-movflags", "+faststart", joined.getAbsolutePath()));
        String log = run(cmd, null);
        if (joined.length() > 0 && log != null) {
            if (video.delete() && joined.renameTo(video)) {
                wav.delete();
                SubFrameMod.LOG.info("[sound] added the sound to " + video.getName());
                return;
            }
            SubFrameMod.LOG.error("[sound] could not replace " + video + " with the version with sound; it is " + joined);
        } else {
            SubFrameMod.LOG.error("[sound] adding the sound failed: " + log + "; the track is kept at " + wav);
            joined.delete();
        }
    }

    private static <T> T result(Future<T> f) throws IOException, InterruptedException {
        try {
            return f.get();
        } catch (ExecutionException e) {
            throw new IOException(e.getCause());
        }
    }

    /** A sound file as 48 kHz mono floats; empty when it cannot be decoded. */
    private static float[] decode(String ffmpeg, byte[] file) throws IOException, InterruptedException {
        try {
            float[] own = decodeOgg(file);
            if (own != null) return own;
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("[sound] the game's decoder could not read a sound, trying ffmpeg: " + t);
        }
        return decodeWithFfmpeg(ffmpeg, file);
    }

    /** With the game's own decoder: a program start for every sound file took far longer than the render itself. */
    private static float[] decodeOgg(byte[] file) throws IOException {
        if (file.length < 4 || file[0] != 'O' || file[1] != 'g' || file[2] != 'g' || file[3] != 'S') return null;
        java.net.URL url = new java.net.URL(null, "subframe:sound.ogg", new java.net.URLStreamHandler() {
            @Override
            protected java.net.URLConnection openConnection(java.net.URL u) {
                return new java.net.URLConnection(u) {
                    @Override
                    public void connect() {
                    }

                    @Override
                    public InputStream getInputStream() {
                        return new java.io.ByteArrayInputStream(file);
                    }
                };
            }
        });
        paulscode.sound.codecs.CodecJOrbis codec = new paulscode.sound.codecs.CodecJOrbis();
        if (!codec.initialize(url)) return null;
        paulscode.sound.SoundBuffer all = codec.readAll();
        codec.cleanup();
        if (all == null || all.audioData == null || all.audioFormat == null || all.audioFormat.getSampleSizeInBits() != 16) return null;
        ByteOrder order = all.audioFormat.isBigEndian() ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN;
        java.nio.ShortBuffer pcm = ByteBuffer.wrap(all.audioData).order(order).asShortBuffer();
        int channels = Math.max(1, all.audioFormat.getChannels());
        float[] mono = new float[pcm.remaining() / channels];
        for (int i = 0, at = 0; i < mono.length; i++) {
            float sum = 0;
            for (int c = 0; c < channels; c++) sum += pcm.get(at++);
            mono[i] = sum / (32768f * channels);
        }
        return resample(mono, all.audioFormat.getSampleRate());
    }

    /** To 48 kHz with a 16-point windowed sinc, so high tones stay clean. */
    static float[] resample(float[] in, float rate) {
        if (rate == RATE || in.length == 0 || rate <= 0) return in;
        double step = rate / RATE, cut = Math.min(1, 1 / step);
        final int half = 8, phases = 512;
        float[] table = new float[(phases + 1) * half * 2];
        for (int p = 0; p <= phases; p++) {
            double sum = 0;
            for (int k = 0; k < half * 2; k++) {
                double x = k - half + 1 - p / (double) phases;
                double sinc = x == 0 ? cut : Math.sin(Math.PI * x * cut) / (Math.PI * x);
                double w = Math.abs(x) >= half ? 0 : 0.42 + 0.5 * Math.cos(Math.PI * x / half) + 0.08 * Math.cos(2 * Math.PI * x / half);
                table[p * half * 2 + k] = (float) (sinc * w);
                sum += sinc * w;
            }
            for (int k = 0; k < half * 2; k++) table[p * half * 2 + k] /= (float) sum;
        }
        float[] out = new float[(int) Math.floor(in.length / step)];
        for (int i = 0; i < out.length; i++) {
            double at = i * step;
            int a = (int) at, row = (int) Math.round((at - a) * phases) * half * 2;
            float v = 0;
            for (int k = 0; k < half * 2; k++) {
                int s = a + k - half + 1;
                if (s >= 0 && s < in.length) v += in[s] * table[row + k];
            }
            out[i] = v;
        }
        return out;
    }

    private static float[] decodeWithFfmpeg(String ffmpeg, byte[] file) throws IOException, InterruptedException {
        List<String> cmd = Arrays.asList(ffmpeg, "-v", "error", "-i", "pipe:0", "-f", "f32le", "-ac", "1", "-ar",
                String.valueOf(RATE), "pipe:1");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Process p = new ProcessBuilder(cmd)
            .redirectError(ProcessBuilder.Redirect.to(new File(System.getProperty("java.io.tmpdir"), "subframe-sound-decode.log"))).start();
        Thread feed = new Thread(() -> {
            try (OutputStream o = p.getOutputStream()) {
                o.write(file);
            } catch (IOException ignored) {
                // ffmpeg stopped reading early
            }
        });
        feed.start();
        try (InputStream in = p.getInputStream()) {
            byte[] b = new byte[1 << 16];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
        }
        feed.join();
        p.waitFor();
        ByteBuffer bb = ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN);
        float[] samples = new float[bb.remaining() / 4];
        bb.asFloatBuffer().get(samples);
        return samples;
    }

    private static void writeWav(File f, float[] stereo) throws IOException {
        int bytes = stereo.length * 2;
        try (DataOutputStream d = new DataOutputStream(new java.io.BufferedOutputStream(new FileOutputStream(f), 1 << 16))) {
            d.writeBytes("RIFF");
            d.writeInt(Integer.reverseBytes(36 + bytes));
            d.writeBytes("WAVEfmt ");
            d.writeInt(Integer.reverseBytes(16));
            d.writeShort(Short.reverseBytes((short) 1));
            d.writeShort(Short.reverseBytes((short) 2));
            d.writeInt(Integer.reverseBytes(RATE));
            d.writeInt(Integer.reverseBytes(RATE * 4));
            d.writeShort(Short.reverseBytes((short) 4));
            d.writeShort(Short.reverseBytes((short) 16));
            d.writeBytes("data");
            d.writeInt(Integer.reverseBytes(bytes));
            for (float v : stereo) {
                int s = Math.round(clamp(v, -1f, 1f) * 32767f);
                d.writeShort(Short.reverseBytes((short) s));
            }
        }
    }

    /** Runs a command; its output, or null when it failed. */
    private static String run(List<String> cmd, byte[] stdin) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        p.getOutputStream().close();
        String out = new String(readAll(p.getInputStream()), java.nio.charset.StandardCharsets.UTF_8);
        return p.waitFor() == 0 ? out : null;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] b = new byte[1 << 15];
        int n;
        while ((n = in.read(b)) > 0) out.write(b, 0, n);
        return out.toByteArray();
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }
}
