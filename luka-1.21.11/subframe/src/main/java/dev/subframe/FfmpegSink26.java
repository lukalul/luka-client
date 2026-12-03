package dev.subframe;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Pipes raw top-down RGB frames into ffmpeg from its own thread, a few frames ahead of the encoder at most. */
final class FfmpegSink26 implements FrameOut {
    private static final byte[] END = new byte[0];
    private final Process proc;
    private final OutputStream out;
    private final ArrayBlockingQueue<byte[]> queue = new ArrayBlockingQueue<>(6);
    private final Thread writer;
    private final StringBuilder log = new StringBuilder();
    private volatile IOException failure;

    FfmpegSink26(String exe, int w, int h, int fps, String encoderArgs, File outFile) throws IOException {
        List<String> cmd = new ArrayList<>();
        cmd.add(exe);
        cmd.addAll(Arrays.asList("-y", "-hide_banner", "-loglevel", "error"));
        cmd.addAll(Encoders.hwInput(encoderArgs));
        cmd.addAll(Arrays.asList("-f", "rawvideo", "-pix_fmt", "rgb24", "-s", w + "x" + h, "-framerate", String.valueOf(fps), "-i", "-",
                "-vf", "crop=trunc(iw/2)*2:trunc(ih/2)*2" + Encoders.colorFilter(encoderArgs) + Encoders.hwFilter(encoderArgs)));
        cmd.addAll(Arrays.asList(encoderArgs.trim().split("\\s+")));
        cmd.addAll(Encoders.colorTags(encoderArgs));
        cmd.add(outFile.getAbsolutePath());
        proc = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        out = proc.getOutputStream();
        InputStream in = proc.getInputStream();
        Thread drain = new Thread(() -> {
            byte[] b = new byte[4096];
            try {
                int n;
                while ((n = in.read(b)) > 0) {
                    synchronized (log) {
                        log.append(new String(b, 0, n));
                    }
                }
            } catch (IOException ignored) {
            }
        }, "SubFrame-ffmpeg-log");
        drain.setDaemon(true);
        drain.start();
        writer = new Thread(() -> {
            try {
                while (true) {
                    byte[] f = queue.take();
                    if (f == END) {
                        break;
                    }
                    if (failure == null) {
                        try {
                            out.write(f);
                        } catch (IOException e) {
                            failure = e;
                        }
                    }
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "SubFrame-ffmpeg-pipe");
        writer.setDaemon(true);
        writer.start();
    }

    @Override
    public void write(byte[] rgb) throws IOException, InterruptedException {
        if (failure != null) {
            throw new IOException("ffmpeg stopped taking frames: " + failure.getMessage() + " " + ffmpegLog());
        }
        queue.put(rgb);
    }

    /** Waits for the encoder to finish; the exit code (0 = the file is complete). */
    @Override
    public int close() {
        try {
            queue.put(END);
            writer.join();
            out.close();
            if (!proc.waitFor(10, TimeUnit.MINUTES)) {
                proc.destroyForcibly();
                return -1;
            }
            int code = proc.exitValue();
            if (code != 0) {
                SubFrameMod.LOG.warn("ffmpeg: " + ffmpegLog());
            }
            return code;
        } catch (Exception e) {
            SubFrameMod.LOG.warn("Closing ffmpeg failed", e);
            return -1;
        }
    }

    @Override
    public void abort() {
        writer.interrupt();
        proc.destroyForcibly();
    }

    private String ffmpegLog() {
        synchronized (log) {
            return log.toString().trim();
        }
    }
}
