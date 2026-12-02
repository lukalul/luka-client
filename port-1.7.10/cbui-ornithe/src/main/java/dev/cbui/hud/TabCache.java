package dev.cbui.hud;

import dev.luka.compat.DefaultVertexFormats;
import dev.luka.compat.GlStateManager;
import dev.luka.compat.VertexBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.opengl.GL11;

/**
 * The player list (Tab) drawn into an offscreen picture at the HUD refresh rate and pasted on the frames in between
 * (2026-12-01, owner: holding Tab on a full server took 750 FPS down to 450; same as 1.8.9's TabCache).
 *
 * 1.7.10 draws the list at the end of GuiIngame.renderGameOverlay, behind one check of the player-list key, and the
 * method ends right after it. So the cache steers that check ({@link #steer}): when the picture is due, the list is drawn
 * into it (key reads pressed, framebuffer bound); otherwise vanilla skips the list (key reads released). At the method's
 * end ({@link #tail}) the screen's framebuffer is bound again and the picture pasted.
 *
 * While painting, OpenGlHelper.glBlendFunc keeps premultiplied alpha (TabCacheBlendMixin), so the see-through rows over the
 * see-through background come out as when drawn straight onto the screen. Only the list's own area is pasted: the union of
 * the rectangles vanilla fills ({@link #mark}).
 */
public final class TabCache {
  private static Framebuffer fbo;
  private static int width, height;
  private static long lastPaint, lastCall;
  private static boolean broken;
  /** True while the list is being painted into the picture. */
  public static boolean painting;
  /** The list was asked for this frame through the cache: {@link #tail} pastes. */
  private static boolean shown;
  private static float left, top, right, bottom;
  private static float paintLeft, paintTop, paintRight, paintBottom;
  private static final long GAP = 100_000_000L;

  private TabCache() {}

  public static void mark(int x0, int y0, int x1, int y1) {
    if (!painting) return;
    paintLeft = Math.min(paintLeft, Math.min(x0, x1));
    paintTop = Math.min(paintTop, Math.min(y0, y1));
    paintRight = Math.max(paintRight, Math.max(x0, x1));
    paintBottom = Math.max(paintBottom, Math.max(y0, y1));
  }

  /** The player-list key check in renderGameOverlay. Returns what vanilla should see. */
  public static boolean steer(boolean pressed) {
    shown = false;
    if (!pressed || broken || painting || !HudCache.active()) return pressed;
    Minecraft mc = Minecraft.getMinecraft();
    int w = mc.displayWidth, h = mc.displayHeight;
    if (w <= 0 || h <= 0) return pressed;
    long now = System.nanoTime();
    try {
      boolean due = fbo == null || w != width || h != height || now - lastCall > GAP
          || now - lastPaint >= 1_000_000_000L / Math.max(1, dev.cbui.config.GlobalOptions.hudRefresh);
      lastCall = now;
      if (fbo == null || w != width || h != height) {
        if (fbo != null) fbo.deleteFramebuffer();
        fbo = new Framebuffer(w, h, true);
        fbo.setFramebufferColor(0f, 0f, 0f, 0f);
        fbo.setFramebufferFilter(GL11.GL_NEAREST);
        width = w;
        height = h;
      }
      shown = true;
      if (!due) return false;
      lastPaint = now;
      fbo.framebufferClear();
      fbo.bindFramebuffer(true);
      paintLeft = paintTop = Float.MAX_VALUE;
      paintRight = paintBottom = -Float.MAX_VALUE;
      painting = true;
      return true;
    } catch (Throwable error) {
      fail(mc, error);
      return pressed;
    }
  }

  /** End of renderGameOverlay: finish a paint, then paste. */
  public static void tail() {
    if (!shown && !painting) return;
    Minecraft mc = Minecraft.getMinecraft();
    try {
      if (painting) {
        painting = false;
        mc.getFramebuffer().bindFramebuffer(true);
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        left = paintLeft;
        top = paintTop;
        right = paintRight;
        bottom = paintBottom;
      }
      if (shown) paste(mc);
    } catch (Throwable error) {
      fail(mc, error);
    } finally {
      shown = false;
    }
  }

  private static void fail(Minecraft mc, Throwable error) {
    broken = true;
    painting = false;
    shown = false;
    dev.cbui.Cbui.reportOnce("tab list cache (drawing directly instead)", error);
    try { mc.getFramebuffer().bindFramebuffer(true); } catch (Throwable ignored) { }
  }

  private static void paste(Minecraft mc) {
    if (left > right || top > bottom) return;
    ScaledResolution r = dev.luka.compat.Compat.scaled(mc);
    double sw = r.getScaledWidth_double(), sh = r.getScaledHeight_double();
    double x0 = Math.max(0, left - 1), y0 = Math.max(0, top - 1), x1 = Math.min(sw, right + 1), y1 = Math.min(sh, bottom + 1);
    GlStateManager.enableTexture2D();
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
    GlStateManager.disableAlpha();
    GlStateManager.disableDepth();
    GlStateManager.color(1f, 1f, 1f, 1f);
    fbo.bindFramebufferTexture();
    Tessellator tess = Tessellator.instance;
    VertexBuffer wr = VertexBuffer.INSTANCE;
    wr.begin(7, DefaultVertexFormats.POSITION_TEX);
    wr.pos(x0, y1, 0).tex(x0 / sw, 1 - y1 / sh).endVertex();
    wr.pos(x1, y1, 0).tex(x1 / sw, 1 - y1 / sh).endVertex();
    wr.pos(x1, y0, 0).tex(x1 / sw, 1 - y0 / sh).endVertex();
    wr.pos(x0, y0, 0).tex(x0 / sw, 1 - y0 / sh).endVertex();
    tess.draw();
    fbo.unbindFramebufferTexture();
    GlStateManager.enableDepth();
    GlStateManager.enableAlpha();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
  }
}
