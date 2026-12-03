package dev.subframe;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.File;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;

/**
 * Renders a replay range to a video. Each output frame averages the subframes of its {@link BlendPlan} window in linear
 * light (true motion blur); with blending off every frame is one drawn moment. Each moment is drawn as an ordinary game
 * frame at that recording time, read back from the main render target (asynchronously, through the game's own screenshot
 * path, so it works on Vulkan and OpenGL) and added to the frames it counts in. A moment is drawn again, without being
 * kept, until the chunks around the camera are built (at most 2 s).
 */
final class Output {
    private static final int MAX_IN_FLIGHT = 3;
    private static final float[] TO_LINEAR = new float[256];
    private static final byte[] TO_SRGB = new byte[4097];

    static {
        for (int i = 0; i < 256; i++) {
            double c = i / 255.0;
            TO_LINEAR[i] = (float) (c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
        }
        for (int i = 0; i <= 4096; i++) {
            double l = i / 4096.0;
            double c = l <= 0.0031308 ? l * 12.92 : 1.055 * Math.pow(l, 1 / 2.4) - 0.055;
            TO_SRGB[i] = (byte) Math.max(0, Math.min(255, Math.round(c * 255)));
        }
    }

    private final Replay replay;
    private final Minecraft mc = Minecraft.getInstance();
    final long start, end;
    final int fps, frames;
    private final double frameDur;
    private final BlendPlan plan;
    final File file;
    private final FrameOut sink;
    private final int w, h;
    private final long started = System.currentTimeMillis();

    private long next;             // next moment to draw and keep
    private long received;         // moments read back so far
    private int inFlight;
    private int settle = 4;        // frames drawn and thrown away first, so the world is built and the HUD has caught up
    private long waitStart;
    private long waits;
    private long emitted;
    private boolean finished;
    private final Map<Long, float[]> sums = new HashMap<>();

    Output(Replay replay, long a, long b, File out) throws Exception {
        this.replay = replay;
        this.start = a;
        this.end = b;
        this.fps = SubFrameMod.outputFps;
        this.frameDur = 1e9 / fps;
        this.frames = (int) Math.max(1, Math.floor((b - a) / frameDur));
        this.plan = SubFrameMod.blend ? new BlendPlan(SubFrameMod.subframes, SubFrameMod.shutter, SubFrameMod.weighting)
                : new BlendPlan(1, 1, "equal");
        this.next = Math.max(plan.first(0), 0);
        this.received = next;
        RenderTarget target = mc.getMainRenderTarget();
        this.w = target.width;
        this.h = target.height;
        this.file = out;
        out.getParentFile().mkdirs();
        String args = SubFrameMod.outputPng ? "PNG frames" : Encoders.args(SubFrameMod.blend);
        this.sink = SubFrameMod.outputPng ? new PngSink26(out, w, h) : new FfmpegSink26(SubFrameMod.ffmpegPath, w, h, fps, args, out);
        SubFrameMod.LOG.info("SubFrame render: " + frames + " frames at " + fps + " fps, " + plan.n + " subframes per frame ("
                + (SubFrameMod.blend ? plan.weighting : "no blending") + "), " + w + "x" + h + " -> " + out.getName() + " [" + args + "]");
    }

    /** The recording time of the moment this frame draws. */
    long nextTime() {
        long t = Math.round(plan.time(next, start, frameDur));
        return Math.max(start, Math.min(end, t));
    }

    /** After the frame is drawn: keep it (read it back) or draw the same moment again. */
    void afterDraw() {
        if (finished) {
            return;
        }
        if (settle > 0) {
            settle--;
            return;
        }
        if (inFlight >= MAX_IN_FLIGHT || next >= plan.end(frames - 1)) {
            return;
        }
        long now = System.nanoTime();
        if (!mc.levelRenderer.hasRenderedAllSections()) {
            if (waitStart == 0) {
                waitStart = now;
            }
            if (now - waitStart < 2_000_000_000L) {
                return;
            }
            waits++;
        }
        waitStart = 0;
        long j = next++;
        long k0 = Math.floorDiv(next, plan.perFrame);
        if (plan.first(k0) > next) {
            next = plan.first(k0); // moments between two frames' windows (intensity under 1) are not drawn
        }
        inFlight++;
        try {
            Screenshot.takeScreenshot(mc.getMainRenderTarget(), img -> receive(j, img));
        } catch (Throwable t) {
            inFlight--;
            fail("Reading the frame back failed: " + t);
        }
        if (emitted % 10 == 0) {
            mc.getWindow().setTitle(String.format("SubFrame render %d%% (%d/%d frames)", emitted * 100 / frames, emitted, frames));
        }
    }

    private void receive(long j, NativeImage img) {
        inFlight--;
        try {
            if (finished) {
                return;
            }
            if (img.getWidth() != w || img.getHeight() != h) {
                fail("The window changed size during the render (" + w + "x" + h + " -> " + img.getWidth() + "x" + img.getHeight() + ")");
                return;
            }
            int[] px = img.getPixels();
            long kHi = Math.floorDiv(j, plan.perFrame) + 1;
            long kLo = Math.max(0, kHi - plan.overlap() - 2);
            for (long k = kLo; k <= Math.min(frames - 1, kHi); k++) {
                float wgt = plan.weight(j, k);
                if (wgt <= 0) {
                    continue;
                }
                float[] s = sums.computeIfAbsent(k, x -> new float[w * h * 3]);
                for (int i = 0, o = 0; i < px.length; i++, o += 3) {
                    int c = px[i];
                    s[o] += TO_LINEAR[(c >> 16) & 255] * wgt;
                    s[o + 1] += TO_LINEAR[(c >> 8) & 255] * wgt;
                    s[o + 2] += TO_LINEAR[c & 255] * wgt;
                }
            }
            received = j + 1;
            while (emitted < frames && plan.end(emitted) <= received) {
                emit(emitted++);
            }
            if (emitted >= frames) {
                finish();
            }
        } catch (Throwable t) {
            fail("Frame " + j + ": " + t);
        } finally {
            img.close();
        }
    }

    private void emit(long k) throws Exception {
        float[] s = sums.remove(k);
        byte[] rgb = new byte[w * h * 3];
        if (s != null) {
            for (int i = 0; i < rgb.length; i++) {
                float l = s[i];
                rgb[i] = TO_SRGB[l <= 0 ? 0 : l >= 1 ? 4096 : (int) (l * 4096 + 0.5f)];
            }
        }
        sink.write(rgb);
    }

    private void finish() {
        finished = true;
        long ms = System.currentTimeMillis() - started;
        Thread t = new Thread(() -> {
            int code = sink.close();
            String msg = code == 0 ? "Rendered " + frames + " frames to " + file.getName() + (SubFrameMod.outputPng ? "/" : "") + " in " + (ms / 1000) + " s"
                    + (waits > 0 ? " (" + waits + " frames drawn before the chunks were built)" : "")
                    : "ffmpeg failed (code " + code + "); see the log";
            SubFrameMod.LOG.info("SubFrame render finished: " + msg);
            mc.execute(() -> replay.renderFinished(msg));
        }, "SubFrame-render-finish");
        t.setDaemon(true);
        t.start();
    }

    private void fail(String why) {
        if (finished) {
            return;
        }
        finished = true;
        SubFrameMod.LOG.warn("SubFrame render failed: " + why);
        sink.abort();
        replay.renderFinished("Render failed: " + why);
    }

    void cancel(String why) {
        if (finished) {
            return;
        }
        finished = true;
        sink.abort();
        if (file.isFile()) {
            file.delete();
        }
        SubFrameMod.LOG.info("SubFrame render cancelled");
    }

    /** 0..1 for the viewer. */
    double progress() {
        return frames == 0 ? 1 : emitted / (double) frames;
    }
}
