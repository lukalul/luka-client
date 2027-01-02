package dev.motionblur;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL30;

/**
 * "Hand only": the world stays sharp and only the first-person hand and held item get the blur (the swing, the sway when
 * turning, the item use pose). The hand is drawn into its own transparent layer instead of the screen; that layer is mixed
 * into a float history ({@code history = history * keep + hand * (1 - keep)}, colours premultiplied by their coverage)
 * and the history is laid over the finished world.
 * <p>
 * "Inspect only" is the same for the time an inspect of the held item runs (the client says so each frame, {@link #inspecting})
 * and until its trail has faded; at any other time nothing is drawn into the layer and nothing is blurred.
 * <p>
 * Block-hits (swinging while blocking) get the same with a strength of their own, whether the blur is switched on or not,
 * unless the blur covers the hand already.
 * <p>
 * "Separate hand blur" uses the same layer: the world gets its own blur first, then the hand's is laid over it. It stays one
 * blur for both where the hand cannot be taken out of the picture (a shader pack, Render Scale) or memory is short.
 */
public final class HandBlur {
    private static int handTexture, handFbo, handDepth;
    private static int historyTexture, historyFbo;
    private static int width = -1, height = -1;
    private static boolean failed;
    /** The hand of this frame went into the layer (renderHand ran); otherwise the layer is cleared before mixing. */
    private static boolean drawn;
    private static boolean inHand;
    private static int screenFbo;
    /** The hand of the last frame that drew one went into the layer next to a blurred world. */
    private static boolean apart;
    /** The history holds the hand of the frames before; not after a frame that did not use it. */
    private static boolean kept;
    /** Memory ran short: the hand shares the world's blur until the blur is switched on again. */
    static boolean shared;
    private static final IntBuffer VIEWPORT = BufferUtils.createIntBuffer(16);
    private static java.lang.invoke.MethodHandle shaderPack;
    private static boolean shaderPackLooked;

    private HandBlur() { }

    private static volatile long inspectSeen;
    private static volatile boolean inspectEver;

    /** The client calls this in every frame that draws an inspect. */
    public static void inspecting() {
        inspectSeen = System.nanoTime();
        inspectEver = true;
    }

    /** An inspect runs, or its trail has not faded yet. */
    static boolean inspected() {
        return inspectEver && System.nanoTime() - inspectSeen < AlphaMath.fadeSeconds(
            AlphaMath.frameWeight(MotionBlurSettings.levelOfHand(), MotionBlurSettings.mode), MotionBlurSettings.referenceFps) * 1e9;
    }

    /** Seconds until the trail of the last block-hit has faded; 0 while there is none. */
    private static double hitLeft;
    private static long hitTime;

    /** Before the hand is drawn: whether the player swings while blocking. */
    public static void look(boolean blocking, boolean swinging) {
        if (!blocking || !swinging || !MotionBlurSettings.blockHits || failed) return;
        hitLeft = AlphaMath.fadeSeconds(hitWeight(), AlphaMath.DEFAULT_REFERENCE_FPS);
        hitTime = System.nanoTime();
    }

    /** The end of a frame: {@code fixed} is the time it stands for in a render, 0 in play. */
    static void passed(double fixed) {
        if (hitLeft <= 0) return;
        long now = System.nanoTime();
        hitLeft -= fixed > 0 ? fixed : (now - hitTime) / 1e9;
        hitTime = now;
        if (hitLeft <= 0) kept = false;
    }

    /** A block-hit, or its trail, is the reason for the layer: the blur is off or leaves the hand alone. */
    static boolean hit() {
        return hitLeft > 0 && !failed && (!MotionBlurSettings.enabled || MotionBlurSettings.inspectOnly && !inspected());
    }

    /** A scale of its own: a swing is over in a third of a second, and a longer trail than the top one leaves only a ghost of the sword. */
    private static double hitWeight() {
        return 0.45 + 0.05 * AlphaMath.clamp(MotionBlurSettings.blockHitLevel, 1, 10);
    }

    /** What the hand's history keeps per frame at the reference rate. */
    static double weight() {
        return hit() ? hitWeight() : AlphaMath.frameWeight(MotionBlurSettings.levelOfHand(), MotionBlurSettings.mode);
    }

    static int referenceFps() {
        return hit() ? AlphaMath.DEFAULT_REFERENCE_FPS : MotionBlurSettings.referenceFps;
    }

    /** No world and no blur: the layer's memory is given back. */
    static void idle() {
        hitLeft = 0;
        if (handFbo != 0) release();
    }

    /** True when this frame's hand should go into the hand layer. */
    public static boolean wanted() {
        return hit() || MotionBlurSettings.enabled && (MotionBlurSettings.inspectOnly ? inspected() : MotionBlurSettings.handOnly)
            && MotionBlurSettings.levelOfHand() > 0 && !failed;
    }

    /** True when the hand has a strength of its own next to a blurred world. */
    public static boolean wantedApart() {
        return MotionBlurSettings.enabled && !MotionBlurSettings.worldSharp() && MotionBlurSettings.handSeparate
            && MotionBlurSettings.handLevel != MotionBlurSettings.level && !failed && !shared;
    }

    /** True when this frame's picture is a world without the hand, which {@link #composite} or {@link #between} adds. */
    static boolean isApart() {
        return apart && wantedApart();
    }

    /** The hand can be taken out of the picture: no shader pack draws it, and the world is drawn at the window's size. */
    private static boolean separable(int screenWidth, int screenHeight) {
        if (shaderPackActive()) return false;
        VIEWPORT.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, VIEWPORT);
        return VIEWPORT.get(2) == screenWidth && VIEWPORT.get(3) == screenHeight;
    }

    private static boolean shaderPackActive() {
        try {
            if (!shaderPackLooked) {
                shaderPackLooked = true;
                shaderPack = java.lang.invoke.MethodHandles.publicLookup().findStatic(Class.forName("yt.ren.astatine.shaderpack.Shaderpacks"),
                    "isActive", java.lang.invoke.MethodType.methodType(boolean.class));
            }
            return shaderPack != null && (boolean) shaderPack.invokeExact();
        } catch (Throwable none) {
            shaderPack = null; // OpenGL, or a renderer without shader packs
            return false;
        }
    }

    /** renderHand starts: draw into the hand layer, cleared to transparent. */
    public static void beginHand(int screenWidth, int screenHeight) {
        if (inHand) return;
        boolean alone = wanted();
        if (!alone && !wantedApart()) return;
        try {
            if (hit() && !separable(screenWidth, screenHeight)) {
                hitLeft = 0; // a shader pack or Render Scale: the hand stays in the picture, without a trail
                return;
            }
            apart = !alone && separable(screenWidth, screenHeight);
            if (!alone && !apart) return;
            if (!ensure(screenWidth, screenHeight)) {
                apart = false;
                return;
            }
            screenFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, handFbo);
            GL11.glPushAttrib(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            GL11.glClearColor(0f, 0f, 0f, 0f);
            GL11.glColorMask(true, true, true, true);
            GL11.glDepthMask(true);
            GL11.glClear(GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT);
            GL11.glPopAttrib();
            inHand = true;
        } catch (Throwable t) {
            fail("hand layer", t);
        }
    }

    /** renderHand is done: back to the screen. */
    public static void endHand() {
        if (!inHand) return;
        inHand = false;
        try {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, screenFbo);
            drawn = true;
        } catch (Throwable t) {
            fail("hand layer", t);
        }
    }

    /** After the world (and where the hand would have been drawn): mix the hand layer into the history and show it. */
    static void composite(int screenWidth, int screenHeight, float keep, boolean first, BlurRenderer.Pass pass) {
        if (failed || !ensure(screenWidth, screenHeight)) return;
        int previousFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        boolean begun = false;
        try {
            if (!drawn) {
                // no hand this frame (third person, F1, a menu that hides it): the trail fades out on its own
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, handFbo);
                GL11.glPushAttrib(GL11.GL_COLOR_BUFFER_BIT);
                GL11.glClearColor(0f, 0f, 0f, 0f);
                GL11.glColorMask(true, true, true, true);
                GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
                GL11.glPopAttrib();
            }
            drawn = false;
            first |= !kept;
            kept = true;
            pass.begin();
            begun = true;
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, historyFbo);
            GL11.glViewport(0, 0, width, height);
            if (first) {
                GL11.glDisable(GL11.GL_BLEND);
                pass.quad(handTexture, 1f, 1f);
            } else {
                GL11.glEnable(GL11.GL_BLEND);
                // history *= keep (every channel)
                GL11.glDisable(GL11.GL_TEXTURE_2D);
                GL11.glBlendFunc(GL11.GL_ZERO, GL11.GL_SRC_ALPHA);
                pass.quad(0, 0f, keep);
                GL11.glEnable(GL11.GL_TEXTURE_2D);
                // history += hand * (1 - keep)
                GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE);
                float add = 1f - keep;
                pass.quad(handTexture, add, add);
            }
            // the history over the sharp world (premultiplied)
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFbo);
            GL11.glViewport(0, 0, width, height);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            pass.quad(historyTexture, 1f, 1f);
        } catch (Throwable t) {
            fail("hand blur", t);
        } finally {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFbo);
            if (begun) pass.end();
        }
    }

    /**
     * A frame between two updates of the history: this frame's hand and the history's, weighted by the time since the update,
     * laid over the world in one pass. False when there is no history to use or no shader.
     */
    static boolean between(int screenWidth, int screenHeight, float keep, BlurRenderer.Pass pass) {
        if (!ready(screenWidth, screenHeight)) return false;
        try {
            pass.begin();
            GL11.glViewport(0, 0, width, height);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            // without a hand in this frame the layer still holds an old one: only the trail counts
            BlurProgram.quad(pass, historyTexture, keep, handTexture, drawn ? 1f - keep : 0f);
        } finally {
            drawn = false;
            pass.end();
        }
        return true;
    }

    /** {@link #between} can lay the history over a frame of this size. */
    static boolean ready(int screenWidth, int screenHeight) {
        return !failed && kept && historyTexture != 0 && screenWidth == width && screenHeight == height && BlurProgram.ready();
    }

    /** This frame did not use the layer: the next one that does starts without an old trail. */
    static void forget() {
        kept = false;
    }

    /** The end of a frame: a hand in the layer that no blur took is laid over the world as it is, so it never goes missing. */
    static void finish(BlurRenderer.Pass pass) {
        if (!drawn) return;
        drawn = false;
        if (failed || handTexture == 0) return;
        pass.begin();
        try {
            GL11.glViewport(0, 0, width, height);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            pass.quad(handTexture, 1f, 1f);
        } finally {
            pass.end();
        }
    }

    private static boolean ensure(int w, int h) {
        if (failed) return false;
        if (handFbo != 0 && w == width && h == height) return true;
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int previousFbo = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        try {
            release();
            handTexture = texture(w, h, GL11.GL_RGBA8, GL11.GL_UNSIGNED_BYTE);
            historyTexture = texture(w, h, GL30.GL_RGBA16F, GL11.GL_FLOAT);
            handDepth = GL30.glGenRenderbuffers();
            GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, handDepth);
            GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL30.GL_DEPTH24_STENCIL8, w, h);
            handFbo = GL30.glGenFramebuffers();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, handFbo);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, handTexture, 0);
            GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_DEPTH_STENCIL_ATTACHMENT, GL30.GL_RENDERBUFFER, handDepth);
            int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
            historyFbo = GL30.glGenFramebuffers();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, historyFbo);
            GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, historyTexture, 0);
            int historyStatus = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
            if (status != GL30.GL_FRAMEBUFFER_COMPLETE || historyStatus != GL30.GL_FRAMEBUFFER_COMPLETE) {
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFbo);
                fail("hand layer framebuffer incomplete (" + status + ", " + historyStatus + ")", null);
                return false;
            }
            width = w;
            height = h;
            return true;
        } catch (Throwable t) {
            fail("hand layer", t);
            return false;
        } finally {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFbo);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
        }
    }

    private static int texture(int w, int h, int internalFormat, int type) {
        int id = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, id);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, internalFormat, w, h, 0, GL11.GL_RGBA, type, (ByteBuffer) null);
        return id;
    }

    /** Frees the layer and the history (resizing, turning the blur off). */
    public static void release() {
        try {
            if (handFbo != 0) GL30.glDeleteFramebuffers(handFbo);
            if (historyFbo != 0) GL30.glDeleteFramebuffers(historyFbo);
            if (handDepth != 0) GL30.glDeleteRenderbuffers(handDepth);
            if (handTexture != 0) GL11.glDeleteTextures(handTexture);
            if (historyTexture != 0) GL11.glDeleteTextures(historyTexture);
        } catch (Throwable ignored) { }
        handFbo = historyFbo = handDepth = handTexture = historyTexture = 0;
        width = height = -1;
        drawn = false;
        kept = false;
        apart = false;
    }

    static void fail(String where, Throwable t) {
        // the hand is then drawn on the screen as usual (no blur on it) instead of disappearing
        failed = true;
        inHand = false;
        MotionBlur.LOG.error("MotionBlur hand layer failed in {}; the hand is drawn without blur", where, t);
        release();
    }
}
