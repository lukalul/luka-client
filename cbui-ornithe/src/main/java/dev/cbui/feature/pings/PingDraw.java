package dev.cbui.feature.pings;

import dev.cbui.Cbui;
import dev.cbui.gui.onyx.GameSkin;
import dev.cbui.gui.onyx.Onyx;
import dev.cbui.render.ReplayClock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.opengl.GL11;

/** Draws the markers over the HUD, in the menus' units, and the line that says when the next ping is ready. */
public final class PingDraw {
  private static final float R = 12, TIP = 8, EDGE = 44, TOP = 58;
  private static final long POP = 180, RING = 520, FADE = 1000, SHOWN_AFTER = 500;
  private static final int DARK = 0xE60E0F14, RED = 0xFFE5383B, PILL = 0xA00E0F14, TEXT = 0xFFF4F5F8, QUIET = 0xFFC3C8D4;
  private static final float[] at = new float[3];

  private PingDraw() {}

  /** Over the HUD, every frame. */
  public static void draw() {
    try {
      PingBook book = TeamPingsModule.shown();
      TeamPingsModule m = TeamPingsModule.instance();
      if (book == null || m == null) return;
      long now = ReplayClock.hudMillis();
      boolean note = book == m.book && now < m.noteUntil;
      if (book.marks().isEmpty() && !note) return;
      Minecraft mc = Minecraft.getMinecraft();
      if (mc.theWorld == null || mc.thePlayer == null || mc.gameSettings.hideGUI || GameSkin.hidesHud(mc.currentScreen)) return;
      Onyx.begin(Onyx.OVERLAY);
      if (!book.marks().isEmpty()) {
        PingGame.camera(mc);
        int dim = PingGame.dimension(mc);
        for (PingBook.Mark k : book.marks()) if (k.dim == dim && now < k.until && now >= k.at) mark(m, k, now);
      }
      if (note && mc.currentScreen == null) note(m, now);
      Onyx.end();
    } catch (Throwable error) {
      Onyx.recover();
      Cbui.reportOnce("team ping markers", error);
    }
  }

  private static void mark(TeamPingsModule m, PingBook.Mark k, long now) {
    float w = Onyx.width(), h = Onyx.height(), size = m.markerScale();
    boolean front = PingGame.project(k.x, k.y, k.z, at);
    float age = now - k.at, in = Math.min(1, age / POP);
    float r = R * size * (1.6f - 0.6f * in * (2 - in)), lift = (R + TIP) * size;
    float sx = (at[0] + 1) / 2 * w, sy = (1 - at[1]) / 2 * h; // the place itself
    float cx = sx, cy = sy - lift; // the middle of the icon

    // off the screen, or under the hotbar: at the edge, with an arrow
    float bottom = Math.min(h * 0.25f, 48 * Onyx.unitsPerGui() + 18);
    float left = EDGE, right = w - EDGE, low = h - bottom;
    boolean inside = front && cx >= left && cx <= right && cy >= TOP && cy <= low;
    float dx = 0, dy = 0;
    if (!inside) {
      dx = cx - w / 2;
      dy = cy - h / 2;
      float t = Float.MAX_VALUE;
      if (dx != 0) t = Math.min(t, (dx > 0 ? right - w / 2 : left - w / 2) / dx);
      if (dy != 0) t = Math.min(t, (dy > 0 ? low - h / 2 : TOP - h / 2) / dy);
      cx = w / 2 + dx * t;
      cy = h / 2 + dy * t;
      float len = (float) Math.sqrt(dx * dx + dy * dy);
      dx /= len;
      dy /= len;
    }

    float show = Math.min(1, (k.until - now) / (float) FADE);
    if (inside) {
      // aimed at: nearly see-through, so it hides nobody; a new one is shown for a moment first
      float d = Math.min(gap(sx - w / 2, sy - h / 2), gap(cx - w / 2, cy - h / 2));
      float clear = 0.14f + 0.86f * smooth((d - 16 * size) / (52 * size));
      float fresh = 0.8f * (1 - smooth((age - SHOWN_AFTER) / 300f));
      show *= Math.max(clear, fresh);
      if (age < RING) {
        float t = age / RING;
        Onyx.ring(sx, sy, (6 + 26 * t * (2 - t)) * size, 2 * size, Onyx.fade(k.danger ? RED : k.colour, (1 - t) * Math.min(1, show * 1.2f)));
      }
    }
    if (show < 0.02f) return;

    int colour = Onyx.fade(k.colour, show), fill = Onyx.fade(k.danger ? RED : DARK, show);
    if (inside) triangle(cx, cy + r * 0.72f, 0, 1, 6.5f * size, r * 0.28f + TIP * size, colour);
    else triangle(cx + dx * (r + 3 * size), cy + dy * (r + 3 * size), dx, dy, 6 * size, 8 * size, colour);
    Onyx.circle(cx, cy, r, fill);
    Onyx.ring(cx, cy, r, 2.2f * size, colour);
    if (k.danger) {
      int white = Onyx.fade(0xFFFFFFFF, show);
      Onyx.round(cx - 1.5f * size, cy - 6.2f * size, 3 * size, 7.6f * size, 1.5f * size, white);
      Onyx.circle(cx, cy + 4.6f * size, 1.8f * size, white);
    } else {
      Onyx.circle(cx, cy, 3.8f * size, colour);
    }
    boolean up = !inside && dy < -0.5f; // the arrow is where the label would be
    label(m, k, cx, up ? cy + r + 5 * size : cy - r - 22 * size, size, show, w);
  }

  /** Name and distance on a dark strip that starts at {@code top}. */
  private static void label(TeamPingsModule m, PingBook.Mark k, float cx, float top, float size, float show, float w) {
    int blocks = Math.round(at[2]);
    if (blocks != k.blocks) {
      k.blocks = blocks;
      k.distance = blocks + "m";
    }
    float font = 12 * size, pad = 6 * size, tall = 17 * size;
    String name = m.showNames() ? k.name : "";
    float nw = name.isEmpty() ? 0 : Onyx.width(name, font, true) + 5 * size, dw = Onyx.width(k.distance, font, false), all = nw + dw + 2 * pad;
    float x = Math.max(6, Math.min(w - 6 - all, cx - all / 2));
    Onyx.round(x, top, all, tall, 5 * size, Onyx.fade(PILL, show));
    if (nw > 0) Onyx.text(name, x + pad, top + 1.6f * size, font, true, Onyx.fade(TEXT, show));
    Onyx.text(k.distance, x + pad + nw, top + 1.6f * size, font, false, Onyx.fade(QUIET, show));
  }

  private static void note(TeamPingsModule m, long now) {
    String text = m.note;
    if (m.noteReady > 0) {
      long left = m.noteReady - now;
      if (left <= 0) return;
      text = "Ping ready in " + (left + 999) / 1000 + "s";
    }
    float show = Math.min(1, (m.noteUntil - now) / 250f), cx = Onyx.width() / 2, y = Onyx.height() / 2 + 26;
    float w = Onyx.width(text, 12.5f, false) + 18;
    Onyx.round(cx - w / 2, y, w, 20, 6, Onyx.fade(PILL, show));
    Onyx.centred(text, cx, y + 2.6f, 12.5f, false, Onyx.fade(TEXT, show));
  }

  private static float gap(float x, float y) { return (float) Math.sqrt(x * x + y * y); }

  private static float smooth(float t) {
    t = Math.max(0, Math.min(1, t));
    return t * t * (3 - 2 * t);
  }

  /** A triangle with its base's middle at (x, y), pointing along (dx, dy). */
  private static void triangle(float x, float y, float dx, float dy, float half, float len, int argb) {
    GlStateManager.disableTexture2D();
    GlStateManager.enableBlend();
    GlStateManager.disableAlpha();
    GlStateManager.disableCull();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    GlStateManager.color(0, 0, 0, 0); // text sets the colour behind GlStateManager's back
    GlStateManager.color((argb >> 16 & 255) / 255f, (argb >> 8 & 255) / 255f, (argb & 255) / 255f, (argb >>> 24) / 255f);
    GL11.glBegin(GL11.GL_TRIANGLES);
    GL11.glVertex2f(x + dy * half, y - dx * half);
    GL11.glVertex2f(x - dy * half, y + dx * half);
    GL11.glVertex2f(x + dx * len, y + dy * len);
    GL11.glEnd();
    GlStateManager.enableCull();
    GlStateManager.enableAlpha();
    GlStateManager.enableTexture2D();
    GlStateManager.color(1, 1, 1, 1);
  }
}
