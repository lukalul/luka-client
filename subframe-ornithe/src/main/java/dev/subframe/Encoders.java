package dev.subframe;

import java.util.concurrent.TimeUnit;

/**
 * Picks the ffmpeg output settings. With "auto" (the default) the graphics card's NVENC encoder is used when ffmpeg
 * has it and a short test encode works: it is several times faster than x264 for raw high-fps output and does not
 * compete with the game for the CPU. Settings the user changed in the config always win.
 */
final class Encoders {
    /** CRF 16: same 1080p test as below, 32 % smaller than CRF 12 at the quality the GPU path reaches. */
    static final String CPU_BLENDED = "-c:v libx264 -preset medium -crf 16 -pix_fmt yuv420p";
    /** Defaults of older versions, still written in players' subframe.properties: treated as "not changed". */
    static final String OLD_CPU_BLENDED = "-c:v libx264 -preset medium -crf 12 -pix_fmt yuv420p";
    /** CRF 10 4:2:0: x264 lossless (-qp 0) needs the High 4:4:4 profile, which editors such as Vegas cannot open. */
    static final String CPU_RAW = "-c:v libx264 -preset veryfast -crf 10 -pix_fmt yuv420p";
    static final String OLD_CPU_RAW = "-c:v libx264 -preset veryfast -qp 0 -pix_fmt yuv444p";
    /**
     * GPU H.264 at constant quality: -cq with a -qmin/-qmax band around it and no bitrate cap (-b:v 0). Constant QP
     * (-rc constqp) left look-ahead, multipass and adaptive quantisation nothing to decide, so those are not used either.
     * Measured 2026-11-27 on 300 frames of real 1080p footage (RTX 3070): -cq 17 without them = QP 17 with them
     * (4.6 vs 4.5 Mbit/s at 60 fps, SSIM 0.9795 vs 0.9792) and 16 % faster.
     * The band stops 2 above the target: with q + 12 fast mouse turns (the whole picture moving, with motion blur) could
     * drop to QP 29 and looked blocky. 2026-12-15, 15 s of 30 fps PvP with 64 subframes: H.264 quality 14 with the
     * tight band = 26.6 Mbit/s, VMAF worst frame 97.0 (quality 17 with the wide one: 16.8 Mbit/s, 96.9); lossless
     * HEVC of the same clip is about 120 Mbit/s.
     */
    static String cq(int q) {
        return "-rc vbr -cq " + q + " -b:v 0 -qmin " + Math.max(0, q - 8) + " -qmax " + Math.min(51, q + 2);
    }

    private static String gpuBlended(boolean tuned) {
        return "-c:v h264_nvenc -preset p5" + (tuned ? " -tune hq " + cq(SubFrameMod.gpuQp) : " -rc constqp -qp " + SubFrameMod.gpuQp) + " -pix_fmt yuv420p";
    }

    /** 4:2:0 (High profile): video editors such as Vegas do not open 4:4:4. */
    private static String gpuRaw(boolean tuned) {
        return "-c:v h264_nvenc -preset p5" + (tuned ? " -tune hq " + cq(SubFrameMod.gpuQp) : " -rc constqp -qp " + SubFrameMod.gpuQp)
                + " -profile:v high -pix_fmt yuv420p";
    }

    /**
     * The highest frame rate the GPU encoder's level allows at this size: H.264 about 4.18 M macroblocks per second (the
     * level NVENC accepts), HEVC level 6.2 about 4.28 G luma samples per second. Both with a little margin.
     */
    static int gpuMaxFps(String args, int w, int h) {
        double perSecond, perFrame;
        if (args.contains("hevc_")) {
            perSecond = 4.0e9;
            perFrame = (double) ((w + 7) / 8 * 8) * ((h + 7) / 8 * 8);
        } else {
            perSecond = 4.0e6;
            perFrame = (double) ((w + 15) / 16) * ((h + 15) / 16);
        }
        return (int) Math.max(1, Math.floor(perSecond / perFrame));
    }

    private static Thread warming;

    /**
     * Asks ffmpeg on a thread of its own which encoder this render can use, while the replay still loads: the test encodes
     * take one to three seconds. The answers are remembered, so {@link #ready} and the calls after it cost nothing.
     */
    static synchronized void warm(final boolean blended, final double seconds, final int w, final int h, final int fps) {
        final Thread before = warming;
        warming = new Thread(() -> {
            try {
                if (before != null) {
                    before.join();
                }
                String args = SubFrameMod.discord && fps <= SubFrameMod.DISCORD_FPS ? discordArgs(blended, seconds, w, h, fps) : args(blended);
                if (isGpu(args)) {
                    acceptsRate(args, w, h, fps);
                }
            } catch (Throwable t) {
                SubFrameMod.LOG.warn("[render] looking for the encoder ahead of time failed: " + t);
            }
        }, "SubFrame encoder check");
        warming.setDaemon(true);
        warming.start();
    }

    /**
     * Tries the encoders a render server's jobs will most likely ask for while the game still starts: one per line, width,
     * height, frame rate and the output arguments. The first job then finds the answers.
     */
    static synchronized void warm(final java.io.File list) {
        if (!list.isFile()) {
            return;
        }
        warming = new Thread(() -> {
            try {
                for (String line : java.nio.file.Files.readAllLines(list.toPath(), java.nio.charset.StandardCharsets.UTF_8)) {
                    String[] p = line.trim().split("\\s+", 4);
                    if (p.length == 4 && probe(p[3]) && isGpu(p[3])) {
                        acceptsRate(p[3], Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
                    }
                }
            } catch (Throwable t) {
                SubFrameMod.LOG.warn("[render] trying the encoders while starting failed: " + t);
            }
        }, "SubFrame encoder check");
        warming.setDaemon(true);
        warming.start();
    }

    /** Waits for {@link #warm}. */
    static void ready() {
        Thread t;
        synchronized (Encoders.class) {
            t = warming;
            warming = null;
        }
        if (t != null) {
            try {
                t.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static final java.util.Map<String, Boolean> rates = new java.util.concurrent.ConcurrentHashMap<String, Boolean>();

    /** True if the encoder takes this size and frame rate: a short test encode of four frames (each case tried once). */
    static boolean acceptsRate(String outputArgs, int w, int h, int fps) {
        int ew = w / 2 * 2, eh = h / 2 * 2;
        String key = outputArgs + "|" + ew + "x" + eh + "@" + fps;
        Boolean cached = rates.get(key);
        if (cached != null) {
            return cached;
        }
        boolean ok = false;
        try {
            java.util.List<String> cmd = new java.util.ArrayList<String>(java.util.Arrays.asList(SubFrameMod.ffmpegPath, "-hide_banner",
                    "-loglevel", "error"));
            cmd.addAll(hwInput(outputArgs));
            cmd.addAll(java.util.Arrays.asList("-f", "lavfi", "-i", "color=c=black:s=" + ew + "x" + eh + ":r=" + fps, "-frames:v", "4"));
            if (!hwFilter(outputArgs).isEmpty()) {
                cmd.addAll(java.util.Arrays.asList("-vf", hwFilter(outputArgs).substring(1)));
            }
            cmd.addAll(java.util.Arrays.asList(outputArgs.trim().split("\\s+")));
            cmd.addAll(java.util.Arrays.asList("-f", "null", "-"));
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            p.getOutputStream().close();
            java.io.InputStream in = p.getInputStream();
            byte[] b = new byte[1024];
            while (in.read(b) > 0) {
                // discard
            }
            ok = p.waitFor(20, TimeUnit.SECONDS) && p.exitValue() == 0;
            if (!ok) {
                p.destroyForcibly();
            }
        } catch (Exception e) {
            ok = false;
        }
        rates.put(key, ok);
        return ok;
    }

    /** HEVC on the GPU, lossless or not by the Lossless switch ({@link SubFrameMod#hevcLossless}). Null when ffmpeg or the driver refuse it. */
    static String hevcGpuArgs() {
        return SubFrameMod.hevcLossless ? hevcLosslessArgs() : hevcQualityArgs();
    }

    /**
     * Lossless HEVC (4:2:0, Main profile, so video editors such as Vegas open it). Preset p5: measured on 300 frames of real 1080p footage
     * (2026-11-27, RTX 3070) it gives the same file size and speed as p7 (54 KB per frame, about 220 fps).
     */
    static String hevcLosslessArgs() {
        String lossless = "-c:v hevc_nvenc -preset p5 -tune lossless -profile:v main -pix_fmt yuv420p -tag:v hvc1";
        return probe(lossless) ? lossless : hevcQualityArgs();
    }

    /**
     * HEVC at constant quality (gpuQuality, lower = better), 4:2:0 Main profile so video editors open it. -b:v 0 turns off
     * NVENC's default bitrate cap so -cq alone decides the quality; qmin/qmax keep every frame near it. Same 1080p test:
     * quality 18 = 11 KB per frame (44 dB), 25 = 5.6 KB (41 dB); p7 was 40 % slower than p5 for 0.3 dB.
     */
    static String hevcQualityArgs() {
        int q = SubFrameMod.gpuQp;
        String best = "-c:v hevc_nvenc -preset p5 -tune hq " + cq(q) + " -profile:v main -pix_fmt yuv420p -tag:v hvc1";
        if (probe(best)) {
            return best;
        }
        String plain = "-c:v hevc_nvenc -preset p5 -rc constqp -qp " + q + " -pix_fmt yuv420p -tag:v hvc1";
        return probe(plain) ? plain : null;
    }

    private static final java.util.Map<String, Boolean> probes = new java.util.concurrent.ConcurrentHashMap<String, Boolean>();

    /** True if ffmpeg can encode a tiny test clip with these output arguments. Each distinct set is tried once. */
    private static boolean probe(String outputArgs) {
        Boolean cached = probes.get(outputArgs);
        if (cached != null) {
            return cached;
        }
        boolean ok = false;
        try {
            java.util.List<String> cmd = new java.util.ArrayList<String>(java.util.Arrays.asList(SubFrameMod.ffmpegPath, "-hide_banner",
                    "-loglevel", "error"));
            cmd.addAll(hwInput(outputArgs));
            cmd.addAll(java.util.Arrays.asList("-f", "lavfi", "-i", "color=c=black:s=256x256:d=0.5:r=30", "-frames:v", "8"));
            if (!hwFilter(outputArgs).isEmpty()) {
                cmd.addAll(java.util.Arrays.asList("-vf", hwFilter(outputArgs).substring(1)));
            }
            cmd.addAll(java.util.Arrays.asList(outputArgs.trim().split("\\s+")));
            cmd.addAll(java.util.Arrays.asList("-f", "null", "-"));
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
            p.getOutputStream().close();
            final java.io.InputStream in = p.getInputStream();
            new Thread(new Runnable() {
                public void run() {
                    try {
                        byte[] b = new byte[1024];
                        while (in.read(b) > 0) {
                            // discard
                        }
                    } catch (java.io.IOException ignored) {
                    }
                }
            }).start();
            if (p.waitFor(15, TimeUnit.SECONDS)) {
                ok = p.exitValue() == 0;
            } else {
                p.destroyForcibly();
            }
        } catch (Exception e) {
            ok = false;
        }
        probes.put(outputArgs, ok);
        return ok;
    }

    /** Which GPU encoder family works here: "nvenc", "amf", "vaapi", "qsv", or "" for none. Found once with tiny test encodes. */
    private static volatile String gpuKind;

    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");

    static String gpuKind() {
        String kind = gpuKind;
        if (kind != null) {
            return kind;
        }
        if (probe("-c:v h264_nvenc")) {
            kind = "nvenc";
        } else if (WINDOWS && probe("-c:v h264_amf")) {
            kind = "amf";
        } else if (!WINDOWS && vaapiWorks()) {
            kind = "vaapi";
        } else if (probe("-c:v h264_qsv")) {
            kind = "qsv";
        } else {
            kind = "";
        }
        gpuKind = kind;
        SubFrameMod.LOG.info(kind.isEmpty() ? "GPU encoding is not available (no NVIDIA, AMD or Intel encoder works with this ffmpeg); using the CPU encoder"
                : "GPU encoding: " + gpuName(kind));
        return kind;
    }

    private static String gpuName(String kind) {
        if ("nvenc".equals(kind)) {
            return "NVIDIA (NVENC)";
        }
        if ("amf".equals(kind)) {
            return "AMD (AMF)";
        }
        if ("vaapi".equals(kind)) {
            return "VAAPI (AMD or Intel)";
        }
        return "qsv".equals(kind) ? "Intel (Quick Sync)" : "none";
    }

    /** True if ffmpeg can encode on the graphics card here (NVIDIA, AMD or Intel). */
    static boolean gpuAvailable() {
        return !gpuKind().isEmpty();
    }

    /** True for output arguments that encode on a graphics card. */
    static boolean isGpu(String args) {
        return args.contains("_nvenc") || args.contains("_amf") || args.contains("_vaapi") || args.contains("_qsv");
    }

    /** The render node that encoded the test clip. */
    private static volatile String vaapiNode;

    /** Tries every graphics card: with two of them the first may have no encoder. */
    private static boolean vaapiWorks() {
        String test = "-c:v h264_vaapi";
        if (SubFrameMod.vaapiDevice != null && !SubFrameMod.vaapiDevice.isEmpty()) {
            return probe(test);
        }
        for (int i = 128; i < 136; i++) {
            java.io.File f = new java.io.File("/dev/dri/renderD" + i);
            if (f.exists()) {
                vaapiNode = f.getPath();
                probes.remove(test);
                if (probe(test)) {
                    return true;
                }
            }
        }
        vaapiNode = null;
        return false;
    }

    /**
     * Linux VAAPI needs the GPU's render node: vaapiDevice in subframe.properties, else the one that passed the test,
     * else the first present.
     */
    static String vaapiDevice() {
        String set = SubFrameMod.vaapiDevice;
        if (set != null && !set.isEmpty()) {
            return set;
        }
        if (vaapiNode != null) {
            return vaapiNode;
        }
        for (int i = 128; i < 136; i++) {
            java.io.File f = new java.io.File("/dev/dri/renderD" + i);
            if (f.exists()) {
                return f.getPath();
            }
        }
        return null;
    }

    /** Options that go before ffmpeg's input for these output arguments (the VAAPI device). */
    static java.util.List<String> hwInput(String args) {
        if (args.contains("_vaapi") && vaapiDevice() != null) {
            return java.util.Arrays.asList("-vaapi_device", vaapiDevice());
        }
        return java.util.Collections.emptyList();
    }

    /**
     * Colour. The game's frames are RGB and video is YUV. Left to itself, ffmpeg converts with the old SD matrix (BT.601)
     * and writes no colour information, so players and editors guess (most take BT.709 for HD video) and colours come out
     * slightly off: reds towards orange, greens towards yellow. The conversion is made explicit as BT.709 and written into
     * the file. Normal video uses limited range (16-235, what every player expects); lossless output keeps the full 0-255
     * range so no shades are merged. Left alone when the player's own encoder arguments already set colour.
     */
    static String colorFilter(String args) {
        if (ownColor(args)) {
            return "";
        }
        // setparams stamps the same values on every frame: newer ffmpeg takes the file's colour tags from the frames
        String range = lossless(args) ? "full" : "tv";
        return ",scale=out_color_matrix=bt709:out_range=" + range
                + ",setparams=range=" + range + ":color_primaries=bt709:color_trc=bt709:colorspace=bt709";
    }

    /** The colour tags written into the file, matching {@link #colorFilter}. */
    static java.util.List<String> colorTags(String args) {
        if (ownColor(args)) {
            return java.util.Collections.emptyList();
        }
        return java.util.Arrays.asList("-colorspace", "bt709", "-color_primaries", "bt709", "-color_trc", "bt709",
                "-color_range", lossless(args) ? "pc" : "tv");
    }

    /** Lossless output settings: NVENC's lossless tune, or x264/x265 at quantiser or CRF 0. */
    static boolean lossless(String args) {
        return args.contains("-tune lossless") || args.matches("(?s).*(^|\\s)-(qp|crf)\\s+0(\\s.*|$)");
    }

    private static boolean ownColor(String args) {
        return args.contains("-color") || args.contains("colorspace") || args.contains("out_color_matrix") || args.contains("zscale");
    }

    /** What the filter chain needs at its end for these output arguments: VAAPI encodes frames uploaded to the GPU. */
    static String hwFilter(String args) {
        return args.contains("_vaapi") ? ",format=nv12,hwupload" : "";
    }

    /**
     * Output arguments for AMD (AMF, Windows), VAAPI (Linux, AMD or Intel) or Intel Quick Sync: constant QP at gpuQuality,
     * HEVC where the card has it, else H.264. None of them has a lossless mode, so hevcLossless applies to NVENC only.
     */
    private static String otherGpuArgs(String kind) {
        int q = SubFrameMod.gpuQp;
        String[] choices;
        if ("amf".equals(kind)) {
            choices = new String[]{
                    "-c:v hevc_amf -usage transcoding -quality quality -rc cqp -qp_i " + q + " -qp_p " + q + " -pix_fmt yuv420p -tag:v hvc1",
                    "-c:v h264_amf -usage transcoding -quality quality -rc cqp -qp_i " + q + " -qp_p " + q + " -qp_b " + q + " -pix_fmt yuv420p"};
        } else if ("vaapi".equals(kind)) {
            choices = new String[]{"-c:v hevc_vaapi -rc_mode CQP -qp " + q + " -tag:v hvc1", "-c:v h264_vaapi -rc_mode CQP -qp " + q};
        } else {
            choices = new String[]{"-c:v hevc_qsv -preset slow -global_quality " + q + " -pix_fmt nv12 -tag:v hvc1",
                    "-c:v h264_qsv -preset slow -global_quality " + q + " -pix_fmt nv12"};
        }
        for (String c : choices) {
            if (probe(c) && (!"vaapi".equals(kind) || readable(c))) {
                return c;
            }
        }
        return null;
    }

    /**
     * The bare stream format ("hevc", "h264") a VAAPI encoder has to write first, null for every other encoder. Written
     * straight into an mp4, ffmpeg puts a header of its own there, and that one names other settings than AMD's driver
     * encodes with (start QP, transform depth): no player can read the video. The bare stream carries the driver's header,
     * and {@link #wrap} makes the mp4's from that one.
     */
    static String bareFormat(String args) {
        return args.contains("hevc_vaapi") ? "hevc" : args.contains("h264_vaapi") ? "h264" : null;
    }

    /** Output options for the bare stream. It holds no times, so its frames have to lie in the order they are shown. */
    static java.util.List<String> bareOutput(String format, java.io.File file) {
        return java.util.Arrays.asList("-bf", "0", "-f", format, file.getAbsolutePath());
    }

    /**
     * The command that puts a bare stream into an mp4 at this frame rate without encoding again. Every frame gets its time
     * from its number: the rate written in the stream is the one the encoder was told, which can be lower.
     */
    static java.util.List<String> wrap(String exe, String format, java.io.File bare, int fps, boolean hvc1, java.io.File out) {
        java.util.List<String> cmd = new java.util.ArrayList<String>(java.util.Arrays.asList(exe, "-hide_banner", "-y", "-loglevel", "error",
                "-framerate", String.valueOf(fps), "-f", format, "-i", bare.getAbsolutePath(), "-c", "copy",
                "-bsf:v", "setts=ts=N/(" + fps + "*TB)", "-video_track_timescale", String.valueOf(fps)));
        if (hvc1) {
            cmd.addAll(java.util.Arrays.asList("-tag:v", "hvc1"));
        }
        cmd.add(out.getAbsolutePath());
        return cmd;
    }

    private static final java.util.Map<String, Boolean> readables = new java.util.concurrent.ConcurrentHashMap<String, Boolean>();

    /**
     * True if a short test video made with these arguments shows what went in. Some drivers report success and write a file
     * no player can read. The video is decoded again and compared with its source: above 40 dB when right, below 10 when
     * broken. A file that cannot be compared counts as broken: the next encoder makes the video. Each distinct set is tried once.
     */
    private static boolean readable(String outputArgs) {
        Boolean cached = readables.get(outputArgs);
        if (cached != null) {
            return cached;
        }
        boolean ok = false;
        java.io.File file = null, bare = null;
        try {
            file = java.io.File.createTempFile("subframe-encoder", ".mp4");
            String format = bareFormat(outputArgs);
            String source = "testsrc2=s=1920x1080:r=60:d=0.2";
            java.util.List<String> cmd = new java.util.ArrayList<String>(java.util.Arrays.asList(SubFrameMod.ffmpegPath, "-hide_banner",
                    "-y", "-loglevel", "error"));
            cmd.addAll(hwInput(outputArgs));
            cmd.addAll(java.util.Arrays.asList("-f", "lavfi", "-i", source, "-frames:v", "8"));
            if (!hwFilter(outputArgs).isEmpty()) {
                cmd.addAll(java.util.Arrays.asList("-vf", hwFilter(outputArgs).substring(1)));
            }
            cmd.addAll(java.util.Arrays.asList(outputArgs.trim().split("\\s+")));
            if (format == null) {
                cmd.add(file.getAbsolutePath());
            } else {
                bare = new java.io.File(file.getPath() + "." + format);
                cmd.addAll(bareOutput(format, bare));
            }
            if (said(cmd) != null && (format == null || said(wrap(SubFrameMod.ffmpegPath, format, bare, 60, outputArgs.contains("hvc1"), file)) != null)) {
                String said = said(java.util.Arrays.asList(SubFrameMod.ffmpegPath, "-hide_banner", "-nostats", "-i", file.getAbsolutePath(),
                        "-f", "lavfi", "-i", source, "-frames:v", "8", "-lavfi",
                        "[0:v]format=yuv420p[a];[1:v]format=yuv420p[b];[a][b]psnr", "-f", "null", "-"));
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("PSNR .*average:(inf|[0-9.]+)").matcher(said == null ? "" : said);
                boolean found = m.find();
                ok = found && ("inf".equals(m.group(1)) || Double.parseDouble(m.group(1)) >= 20);
                if (!ok) {
                    SubFrameMod.LOG.warn("[render] the graphics card's test video came out broken (" + (found ? m.group(1) + " dB" : "not readable")
                            + "), not used: " + outputArgs);
                }
            }
        } catch (Exception e) {
            SubFrameMod.LOG.warn("[render] the graphics card's test video could not be checked: " + e);
        } finally {
            if (file != null) {
                file.delete();
            }
            if (bare != null) {
                bare.delete();
            }
        }
        readables.put(outputArgs, ok);
        return ok;
    }

    /** Runs ffmpeg for at most 20 seconds: all it wrote, or null when it failed. */
    private static String said(java.util.List<String> cmd) throws java.io.IOException, InterruptedException {
        final Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        p.getOutputStream().close();
        final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        Thread reader = new Thread(() -> {
            try {
                byte[] b = new byte[4096];
                int n;
                while ((n = p.getInputStream().read(b)) > 0) {
                    out.write(b, 0, n);
                }
            } catch (java.io.IOException ignored) {
            }
        }, "SubFrame encoder check output");
        reader.setDaemon(true);
        reader.start();
        if (!p.waitFor(20, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            return null;
        }
        reader.join(2000);
        return p.exitValue() == 0 ? out.toString("UTF-8") : null;
    }

    /** The GPU arguments for this render: the tuned set if this ffmpeg and driver accept it, else plain constant QP, else null. */
    private static String gpuArgs(boolean blended) {
        String tuned = blended ? gpuBlended(true) : gpuRaw(true);
        if (probe(tuned)) {
            return tuned;
        }
        String plain = blended ? gpuBlended(false) : gpuRaw(false);
        if (probe(plain)) {
            SubFrameMod.LOG.info("NVENC quality tuning is not supported here; using plain constant QP");
            return plain;
        }
        return null;
    }

    private static boolean customised(boolean blended) {
        return blended ? !CPU_BLENDED.equals(SubFrameMod.encoderArgs) && !OLD_CPU_BLENDED.equals(SubFrameMod.encoderArgs)
                : !CPU_RAW.equals(SubFrameMod.rawEncoderArgs) && !OLD_CPU_RAW.equals(SubFrameMod.rawEncoderArgs);
    }

    /** Output arguments a render job asks for ({@code encoder.args}: the editor's preview copies need many keyframes); null = the settings. */
    static String jobArgs;

    /** The ffmpeg output arguments for this render. */
    static String args(boolean blended) {
        if (jobArgs != null && probe(jobArgs)) {
            return jobArgs;
        }
        if (customised(blended)) {
            return blended ? SubFrameMod.encoderArgs : SubFrameMod.rawEncoderArgs;
        }
        String mode = SubFrameMod.encoderMode;
        boolean gpu = "gpu".equals(mode) || ("auto".equals(mode) && gpuAvailable());
        String kind = gpu ? gpuKind() : "";
        if (gpu && !kind.isEmpty() && !"nvenc".equals(kind)) {
            String other = otherGpuArgs(kind);
            if (other != null) {
                return other;
            }
            SubFrameMod.LOG.warn("The " + gpuName(kind) + " encoder rejected these settings; using the CPU encoder");
            return blended ? CPU_BLENDED : CPU_RAW;
        }
        if (gpu) {
            // Lossless on: lossless HEVC for every GPU render (blended or raw). Off: raw renders use HEVC at constant
            // quality (smaller), blended renders H.264 at constant QP (the finished video, plays everywhere)
            if (SubFrameMod.hevcLossless || !blended) {
                String hevc = hevcGpuArgs();
                if (hevc != null) {
                    return hevc;
                }
            }
            String g = gpuArgs(blended);
            if (g != null) {
                return g;
            }
            SubFrameMod.LOG.warn("The GPU encoder rejected these settings; using the CPU encoder");
        }
        return blended ? CPU_BLENDED : CPU_RAW;
    }

    /** The sound track SoundTrack adds afterwards (AAC 192 kbit/s), taken off a Discord size target. */
    static final int AUDIO_KBPS = 192;

    /**
     * The video bitrate (kbit/s) that keeps a Discord render of this length under the chosen size: the size in MB (10^6
     * bytes, below Discord's MiB limits), 92 % of it for container overhead and encoder drift, minus the sound.
     */
    static int discordVideoKbps(double seconds) {
        double totalKbits = SubFrameMod.discordMb * 8_000.0 * 0.92;
        return (int) Math.max(150, totalKbits / Math.max(0.5, seconds) - AUDIO_KBPS);
    }

    /**
     * Discord compatibility: a file Discord plays in the app. H.264 (Discord does not play HEVC),
     * 4:2:0 colour, the index at the front (+faststart) so it starts at once. Blended renders aim at the chosen size
     * at the normal quality with the size as a ceiling (a peak rate from the size, not a target): a short or calm
     * clip stays as small as its quality needs (15 s, 500 MB limit: 61 MB) and only a long one is squeezed to the
     * limit, where it looked as good as a constant bitrate or better (10 MB: VMAF 95.9 vs 95.8). Raw-frame renders
     * keep their quality (no size to choose). The graphics card's encoder when it can do this size and
     * rate, else x264 on the processor.
     */
    static String discordArgs(boolean blended, double seconds, int w, int h, int fps) {
        String mode = SubFrameMod.encoderMode;
        boolean gpu = ("gpu".equals(mode) || ("auto".equals(mode) && gpuAvailable())) && "nvenc".equals(gpuKind());
        String common = " -profile:v high -pix_fmt yuv420p -movflags +faststart";
        String rate;
        if (blended) {
            int k = discordVideoKbps(seconds);
            int q = SubFrameMod.gpuQp;
            String cap = " -maxrate " + k + "k -bufsize " + (2 * k) + "k";
            rate = gpu ? "-tune hq -rc vbr -cq " + q + " -b:v 0 -qmin " + Math.max(0, q - 8) + cap : "-crf 16" + cap;
        } else {
            rate = gpu ? "-tune hq " + cq(SubFrameMod.gpuQp) : "-crf 18";
        }
        if (gpu) {
            String nvenc = "-c:v h264_nvenc -preset p5 " + rate + common;
            if (gpuMaxFps(nvenc, w, h) >= fps && probe(nvenc)) {
                return nvenc;
            }
        }
        return "-c:v libx264 -preset " + (blended ? "medium " : "veryfast ") + rate + common;
    }

    static String label() {
        String mode = SubFrameMod.encoderMode;
        if ("cpu".equals(mode)) {
            return "CPU";
        }
        if ("gpu".equals(mode)) {
            String kind = gpuKind;
            return kind == null ? "GPU" : kind.isEmpty() ? "GPU (none)" : "GPU (" + kind.toUpperCase(java.util.Locale.ROOT) + ")";
        }
        return "Auto";
    }

    static String nextMode() {
        String mode = SubFrameMod.encoderMode;
        return "auto".equals(mode) ? "cpu" : "cpu".equals(mode) ? "gpu" : "auto";
    }
}
