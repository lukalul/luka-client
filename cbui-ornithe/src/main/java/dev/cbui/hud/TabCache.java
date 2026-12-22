package dev.cbui.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.opengl.GL11;

/**
 * The player list (Tab) drawn into an offscreen picture at the HUD refresh rate and pasted on the frames in between
 * (holding Tab on a full server took 750 FPS down to 450). Vanilla redraws every row each frame: a
 * background, a head, a name in two passes and the ping bars, and sorts and formats every player again.
 *
 * While the picture is painted, blending keeps premultiplied alpha (TabCacheBlendMixin), so the see-through rows over the
 * see-through background come out the same as when drawn straight onto the screen. Only the list's own area is pasted: the
 * union of the rectangles vanilla fills behind the header, the rows and the footer ({@link #mark}).
 */
public final class TabCache {
  private static Framebuffer fbo;
  private static int width, height;
  private static long lastPaint, lastCall;
  private static boolean broken;
  /** True while the list is being painted into the picture: the real draw runs, blending is premultiplied. */
  public static boolean painting;
  /** GUI coordinates covered by the last painted list; empty when left > right. */
  private static float left, top, right, bottom;
  private static float paintLeft, paintTop, paintRight, paintBottom;
  /** Longer than this between two frames with the list shown: it was closed, so the next frame paints at once. */
  private static final long GAP = 100_000_000L;

  private TabCache() {}

  public static boolean active() {
    return !broken && !painting && HudCache.active();
  }

  /** A rectangle vanilla filled while painting the list. */
  public static void mark(int x0, int y0, int x1, int y1) {
    if (!painting) return;
    paintLeft = Math.min(paintLeft, Math.min(x0, x1));
    paintTop = Math.min(paintTop, Math.min(y0, y1));
    paintRight = Math.max(paintRight, Math.max(x0, x1));
    paintBottom = Math.max(paintBottom, Math.max(y0, y1));
  }

  /** Paints the list with {@code paint} when it is due, then pastes the picture. */
  public static void draw(Runnable paint) {
    Minecraft mc = Minecraft.getMinecraft();
    int w = mc.displayWidth, h = mc.displayHeight;
    if (w <= 0 || h <= 0) return;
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
      if (due) {
        lastPaint = now;
        fbo.framebufferClear();
        fbo.bindFramebuffer(true);
        paintLeft = paintTop = Float.MAX_VALUE;
        paintRight = paintBottom = -Float.MAX_VALUE;
        painting = true;
        try {
          paint.run();
        } finally {
          painting = false;
          mc.getFramebuffer().bindFramebuffer(true);
          // vanilla's next blend call puts the alpha factors back; make sure it is not skipped as unchanged
          GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        }
        left = paintLeft;
        top = paintTop;
        right = paintRight;
        bottom = paintBottom;
      }
      paste(mc);
    } catch (Throwable error) {
      broken = true;
      painting = false;
      dev.cbui.Cbui.reportOnce("tab list cache (drawing directly instead)", error);
      try { mc.getFramebuffer().bindFramebuffer(true); } catch (Throwable ignored) { }
      paint.run();
    }
  }

  /** While painting: start over with an empty picture. */
  public static void clear() {
    if (!painting || fbo == null) return;
    fbo.framebufferClear();
    fbo.bindFramebuffer(true);
    paintLeft = paintTop = Float.MAX_VALUE;
    paintRight = paintBottom = -Float.MAX_VALUE;
  }

  private static void paste(Minecraft mc) {
    if (left > right || top > bottom) return;
    ScaledResolution r = new ScaledResolution(mc);
    double sw = r.getScaledWidth_double(), sh = r.getScaledHeight_double();
    // a pixel of margin for text shadows and the heads' hat layer at the edges
    double x0 = Math.max(0, left - 1), y0 = Math.max(0, top - 1), x1 = Math.min(sw, right + 1), y1 = Math.min(sh, bottom + 1);
    GlStateManager.enableTexture2D();
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
    GlStateManager.disableAlpha();
    GlStateManager.disableDepth();
    GlStateManager.color(1f, 1f, 1f, 1f);
    fbo.bindFramebufferTexture();
    Tessellator tess = Tessellator.getInstance();
    WorldRenderer wr = tess.getWorldRenderer();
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
