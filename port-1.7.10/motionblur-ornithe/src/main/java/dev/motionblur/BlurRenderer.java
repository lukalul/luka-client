package dev.motionblur;

import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;

/**
 * Temporal blur with three modes:
 * <ul>
 *   <li>V1 phosphor: {@code history = max(history * f, frame)} - bright things leave fading ghosts</li>
 *   <li>V2 blend: {@code history = history * w + frame * (1 - w)} - symmetric smear</li>
 *   <li>V3 capped blend: V2 with the history weight limited to 0.675 - never gets long or mushy</li>
 * </ul>
 * The weights apply as they are at the reference frame rate (240 FPS by default, see {@link AlphaMath}) and are scaled by
 * frame time so the look is the same at any FPS. The history lives in one 16-bit float texture
 * (rendered into through a framebuffer), because at hundreds of FPS the weight of a new frame is far below 1/255 and an
 * 8-bit history would stop updating (stuck ghosts). If float framebuffers are unavailable, an 8-bit history copied from
 * the screen is used instead (V1 then behaves like V2).
 * <p>
 * Cost: the history takes in a new frame at most {@link #updatesPerSecond} times a second. A frame in between only lays the
 * history over itself with the weight the time since then gives, which is one quad instead of two passes over the float
 * picture; nothing on the way to the screen shows trails finer than that. A frame that is taken in is read where it was
 * drawn, without a copy, unless frames in between follow (Vulkan then draws straight into the window, which a copy keeps).
 * <p>
 * Memory: the float path holds the history (8 bytes a pixel) and, when it needs one, the scene copy (4 bytes a pixel),
 * 18.4 to 27.6 MB at 1920x1200; the 8-bit path one picture (9.2 MB). When the renderer reports pictures it could not make (out of memory),
 * the blur drops from the float path to the 8-bit one, and turns itself off only if that fails too.
 */
public final class BlurRenderer {
    private static final BlurState STATE = new BlurState();
    /** Exactly the state groups touched by the blend pass; avoids the far costlier GL_ALL_ATTRIB_BITS. */
    private static final int BLEND_ATTRIB_BITS = GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT
        | GL11.GL_CURRENT_BIT | GL11.GL_TEXTURE_BIT | GL11.GL_TRANSFORM_BIT | GL11.GL_LIGHTING_BIT
        | GL11.GL_FOG_BIT | GL11.GL_SCISSOR_BIT | GL11.GL_VIEWPORT_BIT;

    // 8-bit fallback: one texture holding the previous output
    private static int texture;
    // preferred path: one float history (V1 updates it in place, see mixPass) + a scene copy (8-bit), made when needed
    private static int sceneTexture;
    private static int historyTexture;
    private static int historyFbo;
    /** The bound framebuffer's own picture, once its size was checked, and frames drawn since the history took one in. */
    private static int screenPicture;
    private static int framesBetween;
    private static boolean fboTried;
    private static boolean fboOk;

    private static int textureWidth = -1;
    private static int textureHeight = -1;
    private static long lastBlendNanos;
    private static EntityPlayerSP lastPlayer;
    private static int lastDimension = Integer.MIN_VALUE;
    private static int dbgFrames, dbgBlends, dbgCaptures;
    private static double dbgWeight;

    /** Offline renders (the replay mod): when above 0, every blended frame counts as this many seconds instead of the real time between frames. */
    public static volatile double fixedDt;

    /** How often the history takes in a frame at most; 0 takes in every frame. */
    public static volatile int updatesPerSecond = 1000;

    // ---- colour correction in the same pass ----
    // luka's Colour Correction hands its shader function over instead of drawing a pass of its own, when it can
    // (takesGrade): one picture taken and one quad for both instead of two each. Set by the card, through reflection.

    /** GLSL 120: uniforms and {@code vec3 grade(vec3 colour)}. */
    public static volatile String gradeSource;
    /** Sets those uniforms on the program in use, whose name it is given. */
    public static volatile java.util.function.IntConsumer gradeUniforms;
    /** Corrects the screen in a pass of its own: for the frames the blur leaves alone after all. */
    public static volatile Runnable gradeAlone;
    private static boolean hooked, gradePending;
    /** The function of this frame: the card's, or {@link #UNCHANGED} when the blur is on its own. */
    static String source;
    static java.util.function.IntConsumer uniforms;
    private static final String UNCHANGED = "vec3 grade(vec3 c) { return c; }\n";
    /** On its own the blur takes the same way when the picture is handed over without a copy: no gain measured on 1.7.10, so off here. */
    public static volatile boolean takeAlone = false;

    /** Asked right before {@link #render}, once a frame: true when the blur corrects the colours of this frame too. */
    public static boolean takesGrade() {
        gradePending = hooked && gradeAlone != null && gradeUniforms != null && oneStep(gradeSource, gradeUniforms);
        return gradePending;
    }

    private static boolean oneStep(String function, java.util.function.IntConsumer values) {
        source = function;
        uniforms = values;
        return MotionBlurSettings.enabled && !MotionBlurSettings.worldSharp() && MotionBlurSettings.level > 0 && selfTest == null
            && !HandBlur.isApart() && !(fboTried && !fboOk) && BlurProgram.canGrade(function);
    }

    private static void gradeNow() {
        if (!gradePending) return;
        gradePending = false;
        if (source != UNCHANGED) gradeAlone.run();
    }

    // luka's Vulkan renderer can hand over the finished picture without copying it
    private static java.lang.invoke.MethodHandle takePicture;
    private static boolean takeLooked;

    /** The screen so far into the bound texture. {@code elsewhere}: it is only read while drawing into another framebuffer. */
    static void take(int width, int height, boolean elsewhere) {
        if (canTake()) {
            try {
                takePicture.invokeExact(width, height, elsewhere);
                return;
            } catch (Throwable t) {
                takePicture = null;
            }
        }
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
    }

    private static boolean canTake() {
        if (!takeLooked) {
            takeLooked = true;
            try {
                takePicture = java.lang.invoke.MethodHandles.publicLookup().findStatic(Class.forName("yt.ren.astatine.compat.GLCompat"),
                    "takePicture", java.lang.invoke.MethodType.methodType(void.class, int.class, int.class, boolean.class));
            } catch (Throwable otherRenderer) { }
        }
        return takePicture != null;
    }

    /** The full-screen pass setup and quad drawing, shared with {@link HandBlur}. */
    static final class Pass {
        private final boolean[] saved = new boolean[4];

        void begin() {
            java.util.Arrays.fill(saved, false);
            beginPass(saved);
        }

        void end() {
            endPass(saved);
        }

        /** A quad over the whole target; {@code textureId} 0 draws plain colour (texturing must be off). */
        void quad(int textureId, float scale, float alpha) {
            if (textureId == 0) {
                GL11.glColor4f(scale, scale, scale, alpha);
                GL11.glBegin(GL11.GL_QUADS);
                GL11.glVertex2f(0.0F, 0.0F);
                GL11.glVertex2f(1.0F, 0.0F);
                GL11.glVertex2f(1.0F, 1.0F);
                GL11.glVertex2f(0.0F, 1.0F);
                GL11.glEnd();
            } else {
                drawQuad(textureId, scale, alpha);
            }
        }
    }

    private static final Pass PASS = new Pass();

    /** Starts the blur history afresh (the next frame seeds it). */
    public static void reset() {
        release();
    }

    // optional GPU timing by luka's profiler (reflection: this mod also runs without luka)
    private static java.lang.invoke.MethodHandle gpuBegin, gpuEnd;
    private static Object gpuPhase;
    private static boolean gpuLooked;

    private static void gpu(boolean begin) {
        try {
            if (!gpuLooked) {
                gpuLooked = true;
                Class<?> profiler = Class.forName("dev.cbui.Profiler");
                Class<?> phase = Class.forName("dev.cbui.Profiler$GpuPhase");
                gpuPhase = Enum.valueOf((Class) phase, "BLUR");
                java.lang.invoke.MethodHandles.Lookup lookup = java.lang.invoke.MethodHandles.publicLookup();
                java.lang.invoke.MethodType type = java.lang.invoke.MethodType.methodType(void.class, phase);
                gpuBegin = lookup.findStatic(profiler, "gpuBegin", type);
                gpuEnd = lookup.findStatic(profiler, "gpuEnd", type);
            }
            if (gpuBegin == null) return;
            if (begin) gpuBegin.invoke(gpuPhase); else gpuEnd.invoke(gpuPhase);
        } catch (Throwable t) {
            gpuBegin = null;
        }
    }

    private BlurRenderer() { }

    // luka (2026-12-06, an 8 GB Intel UHD laptop closed every time Motion Blur was turned on): on luka's Vulkan
    // renderer a picture that cannot be made because the PC is out of memory is now skipped instead of crashing the
    // game. The blur would then show a broken picture, so it switches itself off and says why. Found by reflection:
    // the mod also runs on OpenGL, where none of this exists.
    private static java.lang.invoke.MethodHandle skippedPictures;
    private static boolean skippedLooked;
    private static int skippedBaseline = -1;

    private static int skippedPictures() {
        try {
            if (!skippedLooked) {
                skippedLooked = true;
                Class<?> nativeClass;
                try {
                    nativeClass = Class.forName("dev.lukarender.api.RendererApi");
                } catch (ClassNotFoundException otherRenderer) {
                    nativeClass = Class.forName("yt.ren.astatine.Native");
                }
                skippedPictures = java.lang.invoke.MethodHandles.publicLookup().findStatic(nativeClass, "skippedPictures",
                    java.lang.invoke.MethodType.methodType(int.class));
            }
            return skippedPictures == null ? -1 : (int) skippedPictures.invokeExact();
        } catch (Throwable t) {
            skippedPictures = null; // OpenGL, or a renderer without the counter
            return -1;
        }
    }

    private static boolean outOfMemory() {
        int now = skippedPictures();
        if (now < 0) return false;
        if (skippedBaseline < 0) skippedBaseline = now;
        return now > skippedBaseline;
    }

    /** Pictures skipped so far are accounted for (the blur already reacted to them). */
    private static void acceptSkipped() {
        int now = skippedPictures();
        if (now >= 0) skippedBaseline = now;
    }

    /**
     * Out of memory: the float history (27.6 MB at 1920x1200) is given up for the 8-bit one (9.2 MB). Returns false when
     * there is nothing lighter left (already 8-bit, or Hand only, which has no 8-bit form).
     */
    private static boolean lighten(Minecraft mc) {
        if (MotionBlurSettings.worldSharp()) return false;
        if (HandBlur.isApart()) {
            // the hand's own pictures go first: one blur for hand and world
            HandBlur.shared = true;
            HandBlur.release();
            return lighter(mc, "one blur for hand and world");
        }
        if (fboTried && !fboOk) return false;
        deleteFbo();
        fboTried = true;
        fboOk = false;
        textureWidth = -1;
        textureHeight = -1;
        return lighter(mc, "using the 8-bit history");
    }

    private static boolean lighter(Minecraft mc, String how) {
        STATE.clearHistory();
        acceptSkipped();
        MotionBlur.LOG.warn("MotionBlur: the PC is low on memory for the blur pictures; {}", how);
        try {
            if (mc.thePlayer != null) {
                mc.ingameGUI.getChatGUI().printChatMessage(new net.minecraft.util.ChatComponentText(
                    "\u00a77Motion blur switched to a \u00a7elighter mode\u00a77: this PC is low on memory for it."));
            }
        } catch (Throwable ignored) { }
        return true;
    }

    private static void giveUp(Minecraft mc) {
        skippedBaseline = -1;
        MotionBlur.LOG.warn("MotionBlur: the PC ran out of memory for the blur pictures; turning Motion Blur off");
        MotionBlur.setEnabled(false);
        MotionBlur.save();
        try {
            if (mc.thePlayer != null) {
                mc.ingameGUI.getChatGUI().printChatMessage(new net.minecraft.util.ChatComponentText(
                    "\u00a77Motion blur turned \u00a7coff\u00a77: this PC ran out of memory for it. Close other programs or lower the game's RAM, then try again."));
            }
        } catch (Throwable ignored) { }
    }

    /** Called after all world/post processing and before vanilla starts its GUI profiler section. */
    public static void render(Minecraft mc) {
        if (!MotionBlurSettings.enabled && !HandBlur.hit()) return; // required zero-cost disabled fast path
        hooked = true;
        try {
            if (!gradePending && takeAlone && fixedDt <= 0 && canTake()) gradePending = oneStep(UNCHANGED, program -> { });
            blur(mc);
            gradeNow();
            HandBlur.finish(PASS);
            HandBlur.passed(fixedDt);
        } catch (Throwable t) {
            gpu(false);
            MotionBlur.report("render", t);
        } finally {
            gradePending = false;
        }
    }

    private static void blur(Minecraft mc) {
        // The settings flag can be switched on without enabledChanged() ever running (a config that loads as
        // enabled): then BlurState stayed off and no frame was ever blended. Keep the two in step here.
        STATE.setEnabled(true);
        boolean on = MotionBlurSettings.enabled;
        if (outOfMemory()) {
            if (!on) HandBlur.fail("out of memory", null);
            else if (!lighten(mc)) giveUp(mc);
            return;
        }
        if (selfTest != null) {
            runSelfTest(mc);
            return;
        }
        boolean worldSharp = !on || MotionBlurSettings.worldSharp();
        boolean hand = HandBlur.hit() || on && (MotionBlurSettings.inspectOnly ? HandBlur.inspected() : worldSharp || HandBlur.isApart());
        boolean world = !worldSharp && MotionBlurSettings.level > 0;
        if (!hand) HandBlur.forget();
        if (!world && (!hand || HandBlur.weight() <= 0)) {
            STATE.clearHistory();
            return;
        }
        EntityPlayerSP player = mc.thePlayer;
        if (player != lastPlayer || (player != null && player.dimension != lastDimension)) {
            STATE.clearHistory();
            lastPlayer = player;
            lastDimension = player == null ? Integer.MIN_VALUE : player.dimension;
        }
        boolean allowed = mc.currentScreen == null || MotionBlurSettings.blurMenus
            || mc.currentScreen.getClass().getName().equals("dev.subframe.ReplayScreen"); // the replay viewer is only a timeline over the picture
        BlurState.Action action = STATE.next(
            mc.displayWidth, mc.displayHeight, mc.theWorld, allowed, MotionBlurSettings.frameSkip);
        dbgFrames++;
        int mode = MotionBlurSettings.mode;
        gpu(true);
        if (action == BlurState.Action.CAPTURE) {
            dbgCaptures++;
            if (world) process(mc.displayWidth, mc.displayHeight, 0f, true, mode);
            if (hand) HandBlur.composite(mc.displayWidth, mc.displayHeight, 0f, true, PASS);
            lastBlendNanos = System.nanoTime();
        } else if (action == BlurState.Action.BLEND) {
            long now = System.nanoTime();
            int ref = MotionBlurSettings.referenceFps;
            int skip = AlphaMath.clamp(MotionBlurSettings.frameSkip, 1, 10);
            // a blend stands for every frame since the last one: with "Blend every Nth frame" that is N frames, also
            // for offline renders, where fixedDt is the time of one rendered frame
            double dt = fixedDt > 0 ? fixedDt * skip
                : lastBlendNanos == 0L ? AlphaMath.referenceDt(ref, skip) : (now - lastBlendNanos) / 1_000_000_000.0;
            float keep = (float) AlphaMath.retention(AlphaMath.frameWeight(MotionBlurSettings.level, mode), dt, ref);
            float handKeep = hand ? (float) AlphaMath.retention(HandBlur.weight(), dt, HandBlur.referenceFps()) : 0f;
            int updates = updatesPerSecond;
            if (updates > 0 && fixedDt <= 0 && skip == 1 && lastBlendNanos != 0L && dt * updates < 1.0
                && (!hand || HandBlur.ready(mc.displayWidth, mc.displayHeight))
                && (!world || between(mc.displayWidth, mc.displayHeight, keep, mode))) {
                if (hand) HandBlur.between(mc.displayWidth, mc.displayHeight, handKeep, PASS);
                framesBetween++;
                gpu(false);
                if (dbgFrames >= 600) debugReport(mc);
                return;
            }
            lastBlendNanos = now;
            dbgBlends++;
            dbgWeight += keep;
            if (world) process(mc.displayWidth, mc.displayHeight, keep, false, mode);
            if (hand) HandBlur.composite(mc.displayWidth, mc.displayHeight, handKeep, false, PASS);
            framesBetween = 0;
        }
        gpu(false);
        if (dbgFrames >= 600) debugReport(mc);
    }

    /**
     * Decay check for the test rig: set to {@code "<mode 0-2>,<level>[,frames[,between or all[,taken]]]"} (commas or spaces) while the blur is on. On the next frame the
     * real pass is run on one white frame and then {@code frames} black ones (all within that frame), and the centre of the
     * screen after each pass is written to {@link #selfTestResult} as a percentage of white. Uses {@link #fixedDt} when set,
     * else one frame at the reference frame rate. With {@code between} the black frames only get the white history laid over
     * them, as frames between two updates do: the numbers must be the same. {@code taken} takes the way of {@link #takeAlone}. The
     * history then starts afresh.
     */
    public static volatile String selfTest;
    public static volatile String selfTestResult = "";

    private static void runSelfTest(Minecraft mc) {
        String spec = selfTest;
        selfTest = null;
        StringBuilder out = new StringBuilder();
        try {
            String[] p = spec.trim().split("[\\s,]+");
            int mode = AlphaMath.clamp(Integer.parseInt(p[0]), 0, 2);
            int level = AlphaMath.clamp(Integer.parseInt(p[1]), 1, 10);
            int frames = p.length > 2 ? AlphaMath.clamp(Integer.parseInt(p[2]), 1, 20) : 3;
            boolean between = p.length > 3 && p[3].equals("between");
            boolean taken = p.length > 4 && oneStep(UNCHANGED, program -> { });
            int w = mc.displayWidth, h = mc.displayHeight;
            int ref = AlphaMath.referenceFps(MotionBlurSettings.referenceFps);
            double dt = fixedDt > 0 ? fixedDt : 1.0 / ref;
            double weight = AlphaMath.frameWeight(level, mode);
            float keep = (float) AlphaMath.retention(weight, dt, ref);
            STATE.clearHistory();
            fillScreen(1f);
            process(w, h, 0f, true, mode);
            out.append(String.format(java.util.Locale.ROOT, "mode=V%d level=%d weight=%.4f dt=%.6f ref=%d keep=%.4f floatHistory=%b size=%dx%d seed=%.1f |",
                mode + 1, level, weight, dt, ref, keep, fboOk, w, h, centrePercent(w, h)));
            for (int i = 0; i < frames; i++) {
                fillScreen(0f);
                gradePending = taken;
                if (!between) process(w, h, keep, false, mode);
                else if (!between(w, h, (float) AlphaMath.retention(weight, dt * (i + 1), ref), mode)) out.append(" (none)");
                out.append(String.format(java.util.Locale.ROOT, " %.1f", centrePercent(w, h)));
            }
        } catch (Throwable t) {
            out.append(" ERROR ").append(t);
        }
        STATE.clearHistory();
        selfTestResult = out.toString();
        System.out.println("[motionblur] self-test " + selfTestResult);
    }

    private static void fillScreen(float value) {
        GL11.glPushAttrib(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_SCISSOR_BIT);
        try {
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glColorMask(true, true, true, true);
            GL11.glClearColor(value, value, value, 1f);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        } finally {
            GL11.glPopAttrib();
        }
    }

    /** The mean of R, G and B over a 16x16 block in the middle of the bound framebuffer, in percent of 255. */
    private static double centrePercent(int w, int h) {
        int size = 16;
        ByteBuffer pixels = org.lwjgl.BufferUtils.createByteBuffer(size * size * 4);
        GL11.glReadPixels(w / 2 - size / 2, h / 2 - size / 2, size, size, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, pixels);
        long sum = 0;
        for (int i = 0; i < size * size; i++) {
            sum += (pixels.get(i * 4) & 0xFF) + (pixels.get(i * 4 + 1) & 0xFF) + (pixels.get(i * 4 + 2) & 0xFF);
        }
        return sum * 100.0 / (size * size * 3 * 255.0);
    }

    /** Writes how many frames were blended (only when config/motionblur-debug exists). */
    private static void debugReport(Minecraft mc) {
        try {
            java.io.File marker = new java.io.File(mc.mcDataDir, "config/motionblur-debug");
            if (marker.exists()) {
                String line = String.format(java.util.Locale.ROOT,
                    "frames=%d captures=%d blends=%d avgKeep=%.4f level=%d mode=V%d floatHistory=%b%n",
                    dbgFrames, dbgCaptures, dbgBlends, dbgBlends == 0 ? 0.0 : dbgWeight / dbgBlends,
                    MotionBlurSettings.level, MotionBlurSettings.mode + 1, fboOk);
                java.nio.file.Files.write(new java.io.File(mc.mcDataDir, "config/motionblur-debug.log").toPath(),
                    line.getBytes("UTF-8"), java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND);
            }
        } catch (Throwable ignored) { }
        dbgFrames = 0; dbgBlends = 0; dbgCaptures = 0; dbgWeight = 0.0;
    }

    public static void enabledChanged(boolean enabled) {
        STATE.setEnabled(enabled);
        // pictures skipped before this switch-on do not count; read now, before Hand only makes its layer in renderHand
        skippedBaseline = enabled ? skippedPictures() : -1;
        HandBlur.shared = false;
        lastBlendNanos = 0L;
        lastPlayer = null;
        lastDimension = Integer.MIN_VALUE;
        if (!enabled) release();
    }

    public static void release() {
        STATE.setEnabled(false);
        HandBlur.release();
        if (texture != 0) {
            GL11.glDeleteTextures(texture);
            texture = 0;
        }
        deleteFbo();
        textureWidth = -1;
        textureHeight = -1;
        lastBlendNanos = 0L;
    }

    private static void process(int width, int height, float keep, boolean first, int mode) {
        if (ensureFbo(width, height)) {
            mixPass(width, height, keep, first, mode == MotionBlurSettings.MODE_PHOSPHOR);
            return;
        }
        gradeNow();
        if (first) capture(width, height);
        else blendAndCapture(width, height, keep);
    }

    // ---- float history path ----

    private static boolean ensureFbo(int width, int height) {
        if (fboTried && !fboOk) return false;
        if (historyFbo != 0 && width == textureWidth && height == textureHeight) return true;
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            int previousFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
            deleteFbo();
            historyTexture = makeTexture(width, height, GL30.GL_RGBA16F, GL11.GL_FLOAT);
            historyFbo = GL30.glGenFramebuffers();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, historyFbo);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, historyTexture, 0);
            int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
            if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFbo);
                fboTried = true;
                fboOk = false;
                deleteFbo();
                // a framebuffer the renderer could not make counts as a skipped picture: this fallback is the answer
                acceptSkipped();
                MotionBlur.report("float history framebuffer incomplete (status " + status + "), using 8-bit history", null);
                return false;
            }
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFbo);
            fboTried = true;
            fboOk = true;
            textureWidth = width;
            textureHeight = height;
            return true;
        } catch (Throwable t) {
            fboTried = true;
            fboOk = false;
            deleteFbo();
            acceptSkipped();
            MotionBlur.report("float history unavailable, using 8-bit history", t);
            return false;
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
        }
    }

    private static int makeTexture(int width, int height, int internalFormat, int type) {
        int id = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, internalFormat, width, height, 0,
            GL11.GL_RGBA, type, (ByteBuffer) null);
        return id;
    }

    private static void deleteFbo() {
        try {
            if (historyFbo != 0) GL30.glDeleteFramebuffers(historyFbo);
        } catch (Throwable ignored) { }
        historyFbo = 0;
        if (historyTexture != 0) GL11.glDeleteTextures(historyTexture);
        historyTexture = 0;
        if (sceneTexture != 0) GL11.glDeleteTextures(sceneTexture);
        sceneTexture = 0;
        screenPicture = 0;
    }

    /**
     * Mixes the finished frame into the float history and shows the history.
     * <ul>
     *   <li>V2, V3: {@code history = history * keep + frame * (1 - keep)}; the first frame just seeds the history</li>
     *   <li>V1: {@code history = max(history * keep, frame)}, in place: the history is dimmed by blending a plain quad
     *   (dst * srcAlpha, srcAlpha = keep), then the frame is drawn with a GL_MAX blend</li>
     * </ul>
     */
    private static void mixPass(int width, int height, float keep, boolean first, boolean phosphor) {
        int previousFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        boolean shaders = BlurProgram.ready(), grade = gradePending;
        gradePending = false;
        boolean[] saved = new boolean[4];
        try {
            beginPass(saved);
            // the picture is taken in every frame, or in none but this one (then a copy: see the class comment)
            boolean every = shaders && (grade || framesBetween == 0) && fixedDt <= 0;
            int frame = every && !canTake() ? screenPicture(previousFbo, width, height) : 0;
            if (frame == 0) {
                if (!shaders) forceOpaque();
                if (sceneTexture == 0) sceneTexture = makeTexture(width, height, GL11.GL_RGBA8, GL11.GL_UNSIGNED_BYTE);
                frame = sceneTexture;
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, frame);
                if (every) take(width, height, true);
                else GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
            }
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, historyFbo);
            GL11.glViewport(0, 0, width, height);
            if (first) {
                GL11.glDisable(GL11.GL_BLEND);
                drawFrame(shaders, grade, frame, 1.0F);
            } else if (phosphor) {
                GL11.glEnable(GL11.GL_BLEND);
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                GL11.glBlendFunc(GL11.GL_ZERO, GL11.GL_SRC_ALPHA);
                PASS.quad(0, 0.0F, keep);
                GL11.glEnable(GL11.GL_TEXTURE_2D);
                // the frame wins wherever it is brighter (the blend factors do not apply to GL_MAX)
                GL14.glBlendEquation(GL14.GL_MAX);
                drawFrame(shaders, grade, frame, 1.0F);
                GL14.glBlendEquation(GL14.GL_FUNC_ADD);
            } else {
                GL11.glEnable(GL11.GL_BLEND);
                GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                drawFrame(shaders, grade, frame, 1.0F - keep);
            }
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFbo);
            GL11.glViewport(0, 0, width, height);
            GL11.glDisable(GL11.GL_BLEND);
            draw(shaders, historyTexture, 1.0F);
        } finally {
            if (phosphor) try { GL14.glBlendEquation(GL14.GL_FUNC_ADD); } catch (Throwable ignored) { }
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFbo);
            endPass(saved);
        }
    }

    /**
     * A frame between two updates: the history, as it was left, laid over the frame with the weight the time since then
     * gives. False when that is not possible (no history yet, no shaders).
     */
    private static boolean between(int width, int height, float keep, int mode) {
        int history = fboOk ? historyTexture : texture;
        if (history == 0 || width != textureWidth || height != textureHeight || !BlurProgram.ready()) return false;
        boolean phosphor = fboOk && mode == MotionBlurSettings.MODE_PHOSPHOR;
        boolean[] saved = new boolean[4];
        try {
            beginPass(saved);
            GL11.glViewport(0, 0, width, height);
            if (gradePending) {
                gradePending = false;
                if (sceneTexture == 0) sceneTexture = makeTexture(width, height, GL11.GL_RGBA8, GL11.GL_UNSIGNED_BYTE);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, sceneTexture);
                take(width, height, false);
                GL11.glDisable(GL11.GL_BLEND);
                BlurProgram.gradedQuad(PASS, sceneTexture, history, keep, phosphor);
                return true;
            }
            GL11.glEnable(GL11.GL_BLEND);
            if (phosphor) {
                GL14.glBlendEquation(GL14.GL_MAX);
                BlurProgram.quad(PASS, history, keep, 1.0F);
            } else {
                GL14.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ZERO, GL11.GL_ONE);
                BlurProgram.quad(PASS, history, 1.0F, keep);
            }
        } finally {
            if (phosphor) GL14.glBlendEquation(GL14.GL_FUNC_ADD);
            endPass(saved);
        }
        return true;
    }

    private static void drawFrame(boolean shaders, boolean grade, int picture, float opacity) {
        if (grade) BlurProgram.gradedQuad(PASS, picture, opacity);
        else draw(shaders, picture, opacity);
    }

    private static void draw(boolean shaders, int picture, float opacity) {
        if (shaders) BlurProgram.quad(PASS, picture, 1.0F, opacity);
        else drawQuad(picture, 1.0F, opacity);
    }

    /** The texture the bound framebuffer draws into, when it is one of the screen's size; 0 when the frame must be copied. */
    private static int screenPicture(int framebuffer, int width, int height) {
        if (framebuffer == 0 || GL30.glGetFramebufferAttachmentParameteri(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
            GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE) != GL11.GL_TEXTURE) return 0;
        int picture = GL30.glGetFramebufferAttachmentParameteri(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
            GL30.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
        if (picture != 0 && picture != screenPicture) {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, picture);
            if (GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH) != width
                || GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT) != height) return 0;
            screenPicture = picture;
        }
        return picture;
    }

    /**
     * The sky (and anything else drawn without writing alpha) leaves alpha 0 in the screen. The blend weights come from
     * the copied texture's alpha, so those pixels never updated and stayed at whatever the seeding frame had (a black sky).
     * Writing alpha 1 over the whole screen (colour untouched) makes every pixel take part. Needs the colour state saved.
     */
    private static void forceOpaque() {
        GL11.glColorMask(false, false, false, true);
        GL11.glClearColor(0f, 0f, 0f, 1f);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        GL11.glColorMask(true, true, true, true);
    }

    private static void forceOpaqueScoped() {
        GL11.glPushAttrib(GL11.GL_COLOR_BUFFER_BIT);
        try {
            forceOpaque();
        } finally {
            GL11.glPopAttrib();
        }
    }

    private static void beginPass(boolean[] saved) {
        GL11.glPushAttrib(BLEND_ATTRIB_BITS);
        saved[0] = true;
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        saved[1] = true;
        GL11.glLoadIdentity();
        GL11.glOrtho(0.0, 1.0, 0.0, 1.0, -1.0, 1.0);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        saved[2] = true;
        GL11.glLoadIdentity();
        GL11.glMatrixMode(GL11.GL_TEXTURE);
        GL11.glPushMatrix();
        saved[3] = true;
        GL11.glLoadIdentity();
        quadState();
    }

    private static void endPass(boolean[] saved) {
        if (saved[3]) { GL11.glMatrixMode(GL11.GL_TEXTURE); GL11.glPopMatrix(); }
        if (saved[2]) { GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPopMatrix(); }
        if (saved[1]) { GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPopMatrix(); }
        if (saved[0]) GL11.glPopAttrib();
    }

    private static void quadState() {
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDepthMask(false);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glColorMask(true, true, true, true);
    }

    /** Draws the texture over the whole target; {@code scale} multiplies the colour, {@code alpha} the opacity. */
    private static void drawQuad(int textureId, float scale, float alpha) {
        GL11.glColor4f(scale, scale, scale, alpha);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, textureId);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(0.0F, 0.0F); GL11.glVertex2f(0.0F, 0.0F);
        GL11.glTexCoord2f(1.0F, 0.0F); GL11.glVertex2f(1.0F, 0.0F);
        GL11.glTexCoord2f(1.0F, 1.0F); GL11.glVertex2f(1.0F, 1.0F);
        GL11.glTexCoord2f(0.0F, 1.0F); GL11.glVertex2f(0.0F, 1.0F);
        GL11.glEnd();
    }

    // ---- 8-bit fallback path ----

    private static void capture(int width, int height) {
        int previousActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            forceOpaqueScoped();
            ensureTexture(width, height);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
            GL13.glActiveTexture(previousActive);
        }
    }

    private static void blendAndCapture(int width, int height, float keep) {
        boolean[] saved = new boolean[4];
        try {
            beginPass(saved);
            forceOpaque();
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            ensureTexture(width, height);
            drawQuad(texture, 1.0F, keep); // previous output drawn over the new frame with the history's weight
            GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
        } finally {
            endPass(saved);
        }
    }

    private static void ensureTexture(int width, int height) {
        if (texture == 0) texture = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        if (width == textureWidth && height == textureHeight && !fboOk) return;
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0,
            GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        textureWidth = width;
        textureHeight = height;
    }
}
