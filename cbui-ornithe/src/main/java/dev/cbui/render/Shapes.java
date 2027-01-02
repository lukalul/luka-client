package dev.cbui.render;

import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.opengl.GL11;

/** Extra HUD shapes that {@link Draw} does not provide: a rounded outline (one batched draw). */
public final class Shapes {
  /** The border's outer edge, where it is full, where it stops being full, its inner edge. */
  private static final float[][] RINGS = new float[4][(Draw.MAX_SEG + 1) * 8];

  /** GL cull state when the overlay started this frame; a glIsEnabled per box stalled the pipeline. */
  public static boolean overlayCull;

  private static boolean overlayStale = true;

  /** Marks a new overlay pass; the cull state is read only if an outline is actually drawn (a GL read makes the game wait for the driver). */
  public static void captureOverlayState() { overlayStale = true; }

  /** A {@code thickness}-wide border just inside the rounded box. */
  public static void roundedOutline(
      float left, float top, float right, float bottom, float radius, float thickness, int color) {
    if (right - left <= 0 || bottom - top <= 0 || thickness <= 0) return;
    float full = Math.min(1, thickness / Draw.screenPixel());
    int n = rings(left, top, right, bottom, radius, thickness);
    if (Draw.collecting()) {
      int solid = Math.round((color >>> 24) * full) << 24 | color & 0xFFFFFF, clear = color & 0xFFFFFF;
      for (int band = 0; band < 3; band++) {
        float[] out = RINGS[band], in = RINGS[band + 1];
        int co = band == 0 ? clear : solid, ci = band == 2 ? clear : solid;
        for (int i = 0; i < n; i += 2) {
          int j = (i + 2) % n;
          Draw.quad(in[i], in[i + 1], ci, in[j], in[j + 1], ci, out[j], out[j + 1], co, out[i], out[i + 1], co);
        }
      }
      return;
    }
    if (overlayStale) {
      overlayStale = false;
      overlayCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
    }
    boolean cull = overlayCull;
    GlStateManager.disableCull();
    GlStateManager.disableTexture2D();
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    GlStateManager.shadeModel(GL11.GL_SMOOTH);
    int a = Math.round((color >>> 24) * full), cr = color >>> 16 & 255, cg = color >>> 8 & 255, cb = color & 255;
    WorldRenderer wr = Tessellator.getInstance().getWorldRenderer();
    wr.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
    for (int band = 0; band < 3; band++) {
      float[] out = RINGS[band], in = RINGS[band + 1];
      int ao = band == 0 ? 0 : a, ai = band == 2 ? 0 : a;
      for (int i = 0; i < n; i += 2) {
        int j = (i + 2) % n;
        wr.pos(out[i], out[i + 1], 0).color(cr, cg, cb, ao).endVertex();
        wr.pos(in[i], in[i + 1], 0).color(cr, cg, cb, ai).endVertex();
        wr.pos(in[j], in[j + 1], 0).color(cr, cg, cb, ai).endVertex();
        wr.pos(out[j], out[j + 1], 0).color(cr, cg, cb, ao).endVertex();
      }
    }
    Tessellator.getInstance().draw();
    GlStateManager.shadeModel(GL11.GL_FLAT);
    GlStateManager.enableTexture2D();
    GlStateManager.color(1, 1, 1, 1);
    if (cull) GlStateManager.enableCull();
  }

  /** The same border with a colour that changes along it (chroma): long sides are cut into short pieces so the colours stay clean. */
  public static void roundedOutline(
      float left, float top, float right, float bottom, float radius, float thickness, Chroma.Paint paint) {
    if (right - left <= 0 || bottom - top <= 0 || thickness <= 0) return;
    float full = Math.min(1, thickness / Draw.screenPixel());
    int n = rings(left, top, right, bottom, radius, thickness);
    if (overlayStale) {
      overlayStale = false;
      overlayCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
    }
    boolean cull = overlayCull;
    GlStateManager.disableCull();
    GlStateManager.disableTexture2D();
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    GL11.glShadeModel(GL11.GL_SMOOTH);
    GL11.glBegin(GL11.GL_QUADS);
    for (int band = 0; band < 3; band++) {
      float[] out = RINGS[band], in = RINGS[band + 1];
      float ao = band == 0 ? 0 : full, ai = band == 2 ? 0 : full;
      for (int i = 0; i < n; i += 2) {
        int j = (i + 2) % n;
        float ox = out[j] - out[i], oy = out[j + 1] - out[i + 1], ix = in[j] - in[i], iy = in[j + 1] - in[i + 1];
        int parts = Math.max(1, (int) Math.ceil(Math.max(Math.abs(ox), Math.abs(oy)) / 8f));
        for (int k = 0; k < parts; k++) {
          float a = k / (float) parts, b = (k + 1) / (float) parts;
          int from = paint.at(out[i] + ox * a, out[i + 1] + oy * a), to = paint.at(out[i] + ox * b, out[i + 1] + oy * b);
          colour(from, ao);
          GL11.glVertex2f(out[i] + ox * a, out[i + 1] + oy * a);
          colour(from, ai);
          GL11.glVertex2f(in[i] + ix * a, in[i + 1] + iy * a);
          colour(to, ai);
          GL11.glVertex2f(in[i] + ix * b, in[i + 1] + iy * b);
          colour(to, ao);
          GL11.glVertex2f(out[i] + ox * b, out[i + 1] + oy * b);
        }
      }
    }
    GL11.glEnd();
    GL11.glShadeModel(GL11.GL_FLAT);
    GL11.glColor4f(1, 1, 1, 1); // the state manager did not see the colours above
    GlStateManager.color(1, 1, 1, 1);
    GlStateManager.enableTexture2D();
    if (cull) GlStateManager.enableCull();
  }

  private static void colour(int argb, float alpha) {
    GL11.glColor4f((argb >>> 16 & 255) / 255f, (argb >>> 8 & 255) / 255f, (argb & 255) / 255f, (argb >>> 24) / 255f * alpha);
  }

  /** Fills RINGS for a border whose two edges fade over a little under a screen pixel; returns the float count of each. */
  private static int rings(float l, float t, float r, float b, float radius, float thickness) {
    float w = Math.min((r - l) / 2, (b - t) / 2), rad = Math.max(0, Math.min(radius, w)), px = Draw.screenPixel();
    float fade = Draw.smoothEdges ? px * 0.9f : 0, from = fade / 2, to = Math.max(from, thickness - fade / 2);
    float[] inset = {from - fade, from, to, to + fade};
    int n = 0, seg = Draw.segments(rad / px);
    for (int i = 0; i < 4; i++) {
      float o = Math.min(inset[i], w);
      n = ring(RINGS[i], l + o, t + o, r - o, b - o, rad > 0 ? Math.max(0, rad - o) : 0, seg);
    }
    return n;
  }

  /** Clockwise ring of a rounded box starting at the left end of the top-left corner. */
  private static int ring(float[] out, float l, float t, float r, float b, float rad, int seg) {
    int n = 0;
    float cxl = l + rad, cxr = r - rad, cyt = t + rad, cyb = b - rad;
    float[] c = Draw.COS[seg], s = Draw.SIN[seg];
    for (int k = 0; k <= seg; k++) { out[n++] = cxl - c[k] * rad; out[n++] = cyt - s[k] * rad; }
    for (int k = 0; k <= seg; k++) { out[n++] = cxr + s[k] * rad; out[n++] = cyt - c[k] * rad; }
    for (int k = 0; k <= seg; k++) { out[n++] = cxr + c[k] * rad; out[n++] = cyb + s[k] * rad; }
    for (int k = 0; k <= seg; k++) { out[n++] = cxl - s[k] * rad; out[n++] = cyb + c[k] * rad; }
    return n;
  }

  private Shapes() {}
}
