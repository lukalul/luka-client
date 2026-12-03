package dev.subframe;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;

/** What the mixins call. Every hook is guarded: SubFrame must never stop the game. */
public final class Hooks {
    private static int errors;

    private Hooks() {
    }

    private static void report(String where, Throwable t) {
        if (errors++ < 30) {
            SubFrameMod.LOG.error("SubFrame " + where + " failed", t);
        }
    }

    public static void receive(Connection c, Packet<?> p) {
        try {
            Recorder.onReceive(c, p);
        } catch (Throwable t) {
            report("receive", t);
        }
    }

    public static void handle(PacketListener l, Packet<?> p) {
        try {
            if (!Replay.active()) {
                Recorder.onHandle(l, p);
            }
        } catch (Throwable t) {
            report("handle", t);
        }
    }

    public static void runTick() {
        try {
            Recorder.onRunTick();
        } catch (Throwable t) {
            report("runTick", t);
        }
    }

    /** The ticks to run this frame: the replay's (it runs them itself and returns 0), or -1 for the game's own. */
    public static int replayTicks() {
        return Replay.onAdvanceTime();
    }

    public static void tickStart() {
        try {
            Recorder.onTickStart();
        } catch (Throwable t) {
            report("tickStart", t);
        }
    }

    public static void tickEnd() {
        try {
            if (!Replay.active()) {
                Recorder.onTickEnd();
            }
            SubFrameMod.clientTick();
        } catch (Throwable t) {
            report("tickEnd", t);
        }
    }

    public static void frameStart() {
        try {
            if (Replay.active()) {
                Replay.onFrameStart();
            } else {
                Recorder.onFrame();
            }
        } catch (Throwable t) {
            report("frameStart", t);
        }
    }

    public static void frameDrawn() {
        try {
            Replay.onFrameDrawn();
        } catch (Throwable t) {
            report("frameDrawn", t);
        }
    }

    public static double[] freeCamera() {
        Replay r = Replay.get();
        return r == null ? null : r.freeCamera();
    }

    public static void gameModeIn() {
        Recorder.gameModeDepth++;
    }

    public static void gameModeOut() {
        if (Recorder.gameModeDepth > 0) Recorder.gameModeDepth--;
    }

    public static void clientEffect(int kind, int a, net.minecraft.core.BlockPos pos, int b, net.minecraft.core.Direction dir, boolean flag) {
        try {
            if (!Replay.active()) {
                Recorder.onClientEffect(kind, a, pos, b, dir, flag);
            }
        } catch (Throwable t) {
            report("clientEffect", t);
        }
    }

    /** 5: the player closed a window, 6: the player opened their inventory. */
    public static void clientUi(int kind) {
        try {
            if (!Replay.active()) {
                Recorder.onClientEffect(kind, 0, net.minecraft.core.BlockPos.ZERO, 0, null, false);
            }
        } catch (Throwable t) {
            report("clientUi", t);
        }
    }

    public static float partialTick() {
        return Replay.partialTick();
    }

    public static void hud(GuiGraphics g) {
        try {
            if (!Recorder.taking() || !SubFrameMod.showIndicator || Replay.active()) {
                return;
            }
            Minecraft mc = Minecraft.getInstance();
            long s = Recorder.takeMillis() / 1000;
            String text = String.format("REC %d:%02d", s / 60, s % 60);
            int w = mc.font.width(text) + 14;
            int x = mc.getWindow().getGuiScaledWidth() / 2 - w / 2, y = 2;
            g.fill(x, y, x + w, y + 12, 0x90000000);
            if ((System.currentTimeMillis() / 500) % 2 == 0) {
                g.fill(x + 3, y + 3, x + 9, y + 9, 0xFFFF3030);
            }
            g.drawString(mc.font, text, x + 12, y + 2, 0xFFFFFFFF, true);
        } catch (Throwable t) {
            report("hud", t);
        }
    }

    // ---- for luka's title screen and the test bot (found by name) --------------------------------------------------

    public static boolean replayActive() {
        return Replay.active();
    }

    public static boolean recording() {
        return Recorder.taking();
    }

    public static void startRecording() {
        Recorder.requestStart();
    }

    public static void stopRecording() {
        Recorder.requestStop();
    }

    public static String replayStatus() {
        Replay r = Replay.get();
        if (r == null) {
            return "none";
        }
        net.minecraft.client.player.LocalPlayer p = Minecraft.getInstance().player;
        String pose = p == null ? "" : String.format(java.util.Locale.ROOT, " x=%.2f y=%.2f z=%.2f yaw=%.1f pitch=%.1f", p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot());
        return String.format(java.util.Locale.ROOT, "joined=%s time=%.2f/%.2f playing=%s rendering=%s progress=%.2f error=%s", r.joined(), r.seconds(),
                r.rec.seconds(), r.playing, r.output != null, r.output == null ? 1.0 : r.output.progress(), r.lastError) + pose + " fx=" + r.rec.clientEffects + " markers=" + r.markers.size();
    }

    /** Starts a render of the open replay (whole range or marks) with these settings; the output file name or an error. */
    /** For tests: PNG frames instead of a video for the next renders. */
    public static void outputPng(boolean on) {
        SubFrameMod.outputPng = on;
    }

    public static String render(int fps, int subframes, double seconds) {
        Replay r = Replay.get();
        if (r == null || !r.joined()) {
            return "no replay";
        }
        SubFrameMod.outputFps = fps;
        SubFrameMod.subframes = Math.max(1, subframes);
        SubFrameMod.blend = subframes > 1;
        if (seconds > 0) {
            r.markIn = r.rec.start();
            r.markOut = Math.min(r.rec.end(), r.rec.start() + (long) (seconds * 1e9));
        }
        java.io.File out = new java.io.File(new java.io.File(SubFrameMod.dir(), "renders"), "test-" + System.currentTimeMillis() + (SubFrameMod.outputPng ? "-frames" : ".mp4"));
        r.lastError = null;
        r.startRender(out);
        return r.output == null ? "error: " + r.lastError : out.getAbsolutePath();
    }

    public static void seek(double seconds) {
        Replay r = Replay.get();
        if (r != null && r.joined()) {
            r.seek(r.rec.start() + (long) (seconds * 1e9));
        }
    }

    public static void setPlaying(boolean playing) {
        Replay r = Replay.get();
        if (r != null) {
            if (r.playing != playing) r.togglePause();
        }
    }

    /** For tests: free camera on/off, and a move of it (blocks, degrees). */
    public static String freecam(boolean on, double dx, double dy, double dz, float dyaw, float dpitch) {
        Replay r = Replay.get();
        if (r == null || !r.joined()) {
            return "no replay";
        }
        if (r.freecam != on) {
            r.toggleFreecam();
        }
        r.moveCamera(dx, dy, dz, dyaw, dpitch);
        return "freecam=" + r.freecam;
    }

    /** For tests: the next (true) or previous death marker. */
    public static void jumpMarker(boolean next) {
        Replay r = Replay.get();
        if (r != null && r.joined()) {
            r.jumpMarker(next);
        }
    }

    public static void exitReplay() {
        Replay r = Replay.get();
        if (r != null) {
            r.stop();
        }
    }
}
