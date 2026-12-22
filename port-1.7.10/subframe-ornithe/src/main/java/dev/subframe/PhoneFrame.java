package dev.subframe;

import dev.luka.compat.GlStateManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.Tessellator;
import org.lwjgl.opengl.GL11;

/**
 * Upright phone videos (taller than wide, like 1080x1920 for TikTok, Shorts and Reels).
 *
 * <p>The apps draw their own buttons over such a video: tabs along the top, a column of buttons down the right side and
 * the caption across the bottom. While the in-game overlay is drawn (hotbar, health, chat, scoreboard, titles and every
 * luka HUD box), the game is told its screen is only the part those leave free, so everything anchors to that part's
 * edges and nothing ends up under the buttons. Chat is drawn at 70 % at most so it leaves room beside it. The world, the hand and the crosshair keep the whole picture; vignette,
 * pumpkin and portal tints also cover all of it.
 *
 * <p>The overlay is always laid out on the same GUI size (320 units wide at GUI scale 3, the height following the free
 * part's shape) and stretched onto the free part, so the viewer's preview and every render size show the same layout.
 * The viewer previews it: with an upright size picked, the picture outside the video's shape is darkened and the HUD
 * moves into the free part, as in the video.
 */
public final class PhoneFrame {
    /** Parts of the picture the apps cover, as shares of its width and height (TikTok's, the largest of the three). */
    static final float LEFT = 0.055f, RIGHT = 0.13f, TOP = 0.085f, BOTTOM = 0.23f;
    /** The overlay's screen size while drawn into the free part: GUI scale 3, 320 units wide. */
    private static final int GUI_SCALE = 3, VIRTUAL_W = 320 * GUI_SCALE;

    private static boolean inside;
    private static int savedW, savedH, savedGuiScale;
    private static float savedChatScale, savedChatWidth;
    /** Chat is drawn at most this big: at full size its 320 units would fill the whole width and cover the HUD boxes beside it. */
    private static final float CHAT_SCALE = 0.7f;
    private static boolean savedRenderingProperty;
    /** The free part in framebuffer pixels (y from the top), the whole video frame, and the framebuffer. */
    private static int rx, ry, rw, rh, fx, fy, fw, fh, bufW, bufH;
    private static boolean previewing;
    private static boolean crosshairMoved, fullFrame;
    private static String savedRatio;
    private static int fullH;

    private PhoneFrame() {}

    /** Whether upright videos keep the overlay clear of the apps' buttons (subframe.properties phoneSafeArea). */
    static boolean enabled() {
        return SubFrameMod.phoneSafeArea;
    }

    /** True for a render size taller than wide. */
    static boolean upright(int w, int h) {
        return w > 0 && h > w;
    }

    /** Before the in-game overlay: moves it into the free part when the picture is an upright video (or its preview). */
    public static void enterOverlay() {
        inside = false;
        if (!enabled()) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        int[] frame;
        try {
            frame = Replay.phoneFrame(mc);
        } catch (Throwable t) {
            return;
        }
        if (frame == null) {
            return;
        }
        bufW = mc.displayWidth;
        bufH = mc.displayHeight;
        fx = frame[0];
        fy = frame[1];
        fw = frame[2];
        fh = frame[3];
        previewing = frame[4] != 0;
        rx = fx + Math.round(fw * LEFT);
        ry = fy + Math.round(fh * TOP);
        rw = Math.max(16, Math.round(fw * (1f - LEFT - RIGHT)));
        rh = Math.max(16, Math.round(fh * (1f - TOP - BOTTOM)));
        if (previewing) {
            darkenOutside(mc);
        }
        savedW = mc.displayWidth;
        savedH = mc.displayHeight;
        savedGuiScale = mc.gameSettings.guiScale;
        // one GUI layout for every size: 320 GUI units across the free part at GUI scale 3 (auto picks 3 at this width)
        mc.displayWidth = VIRTUAL_W;
        mc.displayHeight = Math.max(240 * GUI_SCALE, Math.round(VIRTUAL_W * rh / (float) rw));
        mc.gameSettings.guiScale = 0;
        savedChatScale = mc.gameSettings.chatScale;
        mc.gameSettings.chatScale = Math.min(savedChatScale, CHAT_SCALE);
        // the chat box keeps its width at any text size (lines were wrapped at the full width), so it narrows by the same share
        savedChatWidth = mc.gameSettings.chatWidth;
        float share = mc.gameSettings.chatScale / Math.max(0.01f, savedChatScale);
        float boxWidth = (savedChatWidth * 280f + 40f) * share;
        mc.gameSettings.chatWidth = Math.max(0f, (boxWidth - 40f) / 280f);
        // the HUD's cached picture is the size of the whole screen: draw directly while the overlay is moved
        savedRenderingProperty = System.getProperty("luka.rendering") != null;
        if (!savedRenderingProperty) {
            System.setProperty("luka.rendering", "true");
        }
        // fixed sizes of other mods follow the layout in here, not the scale of the whole picture
        savedRatio = System.getProperty("luka.render.guiRatio");
        if (savedRatio != null && savedGuiScale > 0) {
            try {
                System.setProperty("luka.render.guiRatio", String.valueOf(Float.parseFloat(savedRatio) * GUI_SCALE / savedGuiScale));
            } catch (NumberFormatException e) {
                savedRatio = null;
            }
        } else {
            savedRatio = null;
        }
        inside = true;
        GlStateManager.viewport(rx, bufH - ry - rh, rw, rh);
        mc.entityRenderer.setupOverlayRendering();
    }

    /** After the in-game overlay: the whole picture again. */
    public static void leaveOverlay() {
        if (!inside) {
            return;
        }
        inside = false;
        Minecraft mc = Minecraft.getMinecraft();
        if (crosshairMoved) {
            crosshairMoved = false;
            GlStateManager.popMatrix();
        }
        mc.displayWidth = savedW;
        mc.displayHeight = savedH;
        mc.gameSettings.guiScale = savedGuiScale;
        mc.gameSettings.chatScale = savedChatScale;
        mc.gameSettings.chatWidth = savedChatWidth;
        if (savedRatio != null) {
            System.setProperty("luka.render.guiRatio", savedRatio);
            savedRatio = null;
        }
        if (!savedRenderingProperty) {
            System.clearProperty("luka.rendering");
        }
        GlStateManager.viewport(0, 0, bufW, bufH);
        mc.entityRenderer.setupOverlayRendering();
        if (previewing) {
            outlineFreePart(mc);
        }
    }

    /** Before the crosshair: moves it from the middle of the free part to the middle of the video. */
    public static void beforeCrosshair() {
        if (!inside || crosshairMoved || fullFrame) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        ScaledResolution r = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
        double sw = r.getScaledWidth_double(), sh = r.getScaledHeight_double();
        double dx = (fx + fw / 2.0 - rx) * sw / rw - sw / 2.0;
        double dy = (fy + fh / 2.0 - ry) * sh / rh - sh / 2.0;
        GlStateManager.pushMatrix();
        GlStateManager.translate(dx, dy, 0);
        crosshairMoved = true;
    }

    /** After the crosshair. */
    public static void afterCrosshair() {
        if (crosshairMoved) {
            crosshairMoved = false;
            GlStateManager.popMatrix();
        }
    }

    /**
     * For a tint that covers the screen (vignette, pumpkin, portal), which the game gives the overlay's width and height:
     * the whole video frame for that call. Returns the width that belongs to it, {@link #fullHeight} the height;
     * {@link #endFullFrame()} goes back.
     */
    public static int beginFullFrame(int givenWidth) {
        if (!inside || fullFrame) {
            return givenWidth;
        }
        Minecraft mc = Minecraft.getMinecraft();
        fullFrame = true;
        mc.displayWidth = fw;
        mc.displayHeight = fh;
        mc.gameSettings.guiScale = savedGuiScale;
        GlStateManager.viewport(fx, bufH - fy - fh, fw, fh);
        mc.entityRenderer.setupOverlayRendering();
        ScaledResolution full = new ScaledResolution(mc, fw, fh);
        fullH = full.getScaledHeight();
        return full.getScaledWidth();
    }

    public static int fullHeight(int givenHeight) {
        return fullFrame ? fullH : givenHeight;
    }

    public static void endFullFrame() {
        if (!fullFrame) {
            return;
        }
        fullFrame = false;
        Minecraft mc = Minecraft.getMinecraft();
        mc.displayWidth = VIRTUAL_W;
        mc.displayHeight = Math.max(240 * GUI_SCALE, Math.round(VIRTUAL_W * rh / (float) rw));
        mc.gameSettings.guiScale = 0;
        GlStateManager.viewport(rx, bufH - ry - rh, rw, rh);
        mc.entityRenderer.setupOverlayRendering();
    }

    /** Preview: darkens the window outside the video's shape (the world and hand are already drawn). */
    private static void darkenOutside(Minecraft mc) {
        if (fx <= 0 && fw >= bufW) {
            return;
        }
        pixelOrtho();
        GlStateManager.disableTexture2D();
        GlStateManager.disableDepth();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.color(0f, 0f, 0f, 0.72f);
        quad(0, 0, fx, bufH);
        quad(fx + fw, 0, bufW, bufH);
        GlStateManager.color(1f, 1f, 1f, 1f);
        GlStateManager.enableTexture2D();
        mc.entityRenderer.setupOverlayRendering();
    }

    /** Preview: a faint line around the part the apps leave free. */
    private static void outlineFreePart(Minecraft mc) {
        pixelOrtho();
        GlStateManager.disableTexture2D();
        GlStateManager.disableDepth();
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.color(1f, 1f, 1f, 0.22f);
        quad(rx, ry, rx + rw, ry + 1);
        quad(rx, ry + rh - 1, rx + rw, ry + rh);
        quad(rx, ry, rx + 1, ry + rh);
        quad(rx + rw - 1, ry, rx + rw, ry + rh);
        GlStateManager.color(1f, 1f, 1f, 1f);
        GlStateManager.enableTexture2D();
        mc.entityRenderer.setupOverlayRendering();
    }

    private static void pixelOrtho() {
        GlStateManager.viewport(0, 0, bufW, bufH);
        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.loadIdentity();
        GlStateManager.ortho(0, bufW, bufH, 0, 1000, 3000);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
        GlStateManager.loadIdentity();
        GlStateManager.translate(0, 0, -2000);
    }

    private static void quad(double x0, double y0, double x1, double y1) {
        if (x1 <= x0 || y1 <= y0) {
            return;
        }
        Tessellator t = Tessellator.instance;
        t.startDrawingQuads();
        t.addVertex(x0, y1, 0);
        t.addVertex(x1, y1, 0);
        t.addVertex(x1, y0, 0);
        t.addVertex(x0, y0, 0);
        t.draw();
    }
}
