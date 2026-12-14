package dev.cbui.gui.onyx;

import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

/**
 * The colour picker of every colour setting, in the Onyx look: a hue and saturation wheel (hue around the edge, white
 * in the middle), a brightness and an opacity slider, a before / now preview, the hex code (typing it works too) and the
 * presets with the recent colours under them. Drawn and pressed in Onyx units (between {@link Onyx#begin()} and
 * {@link Onyx#end()}), centred on the window, so any screen can show it over itself.
 *
 * Every move is sent to {@code live} at once; {@code commit} runs when a press or drag is finished (the place to save).
 */
public final class ColourWheel {
  /** The presets when a screen gives none. */
  public static final int[] PRESETS = {
      0xFFFFFFFF, 0xFFD9D9D9, 0xFFA6A6A6, 0xFF737373, 0xFF404040, 0xFF000000,
      0xFFFF5555, 0xFFFF8A3D, 0xFFFFD43B, 0xFF8CE99A, 0xFF55FF55, 0xFF38D9A9,
      0xFF55FFFF, 0xFF4DABF7, 0xFF5C7CFA, 0xFF9775FA, 0xFFDA77F2, 0xFFFF55FF,
      0xFFAA0000, 0xFFAA5500, 0xFF00AA00, 0xFF00AAAA, 0xFF0000AA, 0xFFAA00AA,
  };

  private static final int SEGMENTS = 120, COLS = 12;
  private static final float W = 412, PAD = 18, WHEEL = 172, TOP = 48, CELL_GAP = 5, TRACK = 12;
  private static final float[] COS = new float[SEGMENTS + 1], SIN = new float[SEGMENTS + 1];
  private static final int[] EDGE = new int[SEGMENTS + 1];

  static {
    for (int i = 0; i <= SEGMENTS; i++) {
      double a = Math.PI * 2 * i / SEGMENTS;
      COS[i] = (float) Math.cos(a);
      SIN[i] = (float) Math.sin(a);
      EDGE[i] = java.awt.Color.HSBtoRGB(i / (float) SEGMENTS, 1, 1);
    }
  }

  private final String title;
  private final IntSupplier source;
  private final IntConsumer live;
  private final Runnable commit;
  private final boolean alpha;
  private int[] presets = PRESETS;
  private List<Integer> recent = dev.cbui.config.GlobalOptions.recentColors;
  private final int before;
  /** Hue, saturation, brightness and opacity, 0 to 1; kept apart so a black colour remembers its hue. */
  private float h, s, v, a;
  private int shown, keepAlpha = 0xFF;
  private boolean dirty, changedAtAll;
  /** 0 nothing, 1 the wheel, 2 brightness, 3 opacity. */
  private int dragging;
  private boolean typing;
  private String hex = "";
  private float x, y, height;

  /** {@code alpha}: whether the setting uses transparency (shows the opacity slider and eight-digit codes). */
  public ColourWheel(String title, IntSupplier source, IntConsumer live, Runnable commit, boolean alpha) {
    this.title = title == null ? "Colour" : title;
    this.source = source;
    this.live = live;
    this.commit = commit;
    this.alpha = alpha;
    this.before = source.getAsInt();
    read(before);
    shown = before;
  }

  public ColourWheel(String title, IntSupplier source, IntConsumer live, Runnable commit) {
    this(title, source, live, commit, true);
  }

  /** Other presets than {@link #PRESETS} (their transparency is not used). */
  public ColourWheel presets(int[] presets) {
    if (presets != null && presets.length > 0) this.presets = presets;
    return this;
  }

  /** No recent colours row (a screen that keeps its colour to itself until it is saved). */
  public ColourWheel noRecent() {
    recent = null;
    return this;
  }

  // ---- value ----

  private void read(int argb) {
    float[] hsb = java.awt.Color.RGBtoHSB(argb >> 16 & 255, argb >> 8 & 255, argb & 255, null);
    // a grey or black keeps the hue (and a black the saturation) it had
    if (hsb[1] > 0.001f && hsb[2] > 0.001f) h = hsb[0];
    if (hsb[2] > 0.001f) s = hsb[1];
    v = hsb[2];
    keepAlpha = argb >>> 24;
    a = alpha ? keepAlpha / 255f : 1;
  }

  private int value() {
    int rgb = java.awt.Color.HSBtoRGB(h, s, v) & 0xFFFFFF;
    int al = alpha ? Math.round(a * 255) : keepAlpha;
    return al << 24 | rgb;
  }

  private void push() {
    emit(value());
  }

  /** Sends exactly this colour (a typed or preset one is not rounded through the wheel). */
  private void emit(int argb) {
    if (argb == shown) return;
    shown = argb;
    dirty = true;
    changedAtAll = true;
    try {
      live.accept(argb);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("colour wheel", error);
    }
  }

  private void set(int argb) {
    read(argb);
    emit(argb);
  }

  private void finish() {
    if (!dirty) return;
    dirty = false;
    try {
      if (commit != null) commit.run();
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("colour wheel save", error);
    }
  }

  private String hexText() {
    return alpha ? String.format("#%08X", shown) : String.format("#%06X", shown & 0xFFFFFF);
  }

  /** The typed code as a colour, or null while it is not one yet (six digits keep the opacity). */
  private Integer parse(String text) {
    String t = text.trim();
    if (t.startsWith("#")) t = t.substring(1);
    if (t.startsWith("0x") || t.startsWith("0X")) t = t.substring(2);
    try {
      if (t.length() == 6) return (shown & 0xFF000000) | Integer.parseInt(t, 16);
      if (t.length() == 8) return (int) Long.parseLong(t, 16);
      if (t.length() == 3) {
        int r = Integer.parseInt(t.substring(0, 1), 16), g = Integer.parseInt(t.substring(1, 2), 16), b = Integer.parseInt(t.substring(2, 3), 16);
        return (shown & 0xFF000000) | (r * 17) << 16 | (g * 17) << 8 | b * 17;
      }
    } catch (NumberFormatException ignored) {
      // not a code yet
    }
    return null;
  }

  // ---- layout ----

  private void place() {
    float sw = Onyx.width(), sh = Onyx.height();
    int rows = (presets.length + COLS - 1) / COLS + (recent != null && !recent.isEmpty() ? 1 : 0);
    height = TOP + WHEEL + 22 + rows * (cell() + CELL_GAP) - CELL_GAP + PAD;
    x = Math.round((sw - W) / 2);
    y = Math.round(Math.max(8, (sh - height) / 2));
  }

  private static float cell() {
    return (W - 2 * PAD - (COLS - 1) * CELL_GAP) / COLS;
  }

  private float wheelCx() { return x + PAD + WHEEL / 2; }
  private float wheelCy() { return y + TOP + WHEEL / 2; }
  private float colX() { return x + PAD + WHEEL + 22; }
  private float colW() { return x + W - PAD - colX(); }
  private float hexY() { return y + TOP + 62; }
  private float brightY() { return y + TOP + 126; }
  private float opacityY() { return y + TOP + 166; }
  private float swatchY() { return y + TOP + WHEEL + 22; }

  // ---- drawing ----

  /** Draws the picker over the screen; {@code px, py} is the mouse in units. */
  public void draw(float px, float py) {
    int now = source.getAsInt();
    if (now != shown && dragging == 0) {
      read(now);
      shown = now;
    }
    place();
    Onyx.Theme th = Onyx.theme();
    boolean blink = (System.currentTimeMillis() / 500) % 2 == 0;
    Onyx.rect(0, 0, Onyx.width(), Onyx.height(), 0x50000000);
    Onyx.panel(th, x, y, W, height, th.r);
    Onyx.text(Onyx.fit(title, 15, true, W - 2 * PAD - 30), x + PAD, y + 17, 15, true, th.text);
    boolean overX = Onyx.inside(px, py, x + W - 38, y + 10, 28, 28);
    float xc = x + W - 24, yc = y + 24;
    Onyx.line(xc - 5, yc - 5, xc + 5, yc + 5, 1.6f, overX ? th.text : th.muted);
    Onyx.line(xc - 5, yc + 5, xc + 5, yc - 5, 1.6f, overX ? th.text : th.muted);

    wheel(th);
    float cx = colX(), cw = colW();
    // before | now
    float pvY = y + TOP, pvH = 50;
    Onyx.round(cx, pvY, cw, pvH, 6, 0xFFFFFFFF);
    checker(cx + 2, pvY + 2, cw - 4, pvH - 4, 8);
    Onyx.clip(cx, pvY, cw / 2, pvH);
    Onyx.round(cx, pvY, cw, pvH, 6, before);
    Onyx.unclip();
    Onyx.clip(cx + cw / 2, pvY, cw / 2, pvH);
    Onyx.round(cx, pvY, cw, pvH, 6, shown);
    Onyx.unclip();
    Onyx.outline(cx, pvY, cw, pvH, 6, 1, th.line);
    Onyx.text("Before", cx + 8, pvY + pvH + 4, 11, false, th.muted);
    Onyx.right("Now", cx + cw - 8, pvY + pvH + 4, 11, false, th.muted);

    Onyx.field(th, cx, hexY(), cw, 34, typing ? hex : hexText(), alpha ? "#AARRGGBB" : "#RRGGBB", typing, blink);

    int full = 0xFF000000 | (java.awt.Color.HSBtoRGB(h, s, 1) & 0xFFFFFF);
    int opaque = 0xFF000000 | (shown & 0xFFFFFF);
    float by = brightY();
    Onyx.text("Brightness", cx, by - 18, 12, false, th.muted);
    Onyx.right(Math.round(v * 100) + "%", cx + cw, by - 18, 12, false, th.text);
    track(th, cx, by, cw, 0xFF000000, full, v, opaque, false);
    if (alpha) {
      float oy = opacityY();
      Onyx.text("Opacity", cx, oy - 18, 12, false, th.muted);
      Onyx.right(Math.round(a * 100) + "%", cx + cw, oy - 18, 12, false, th.text);
      track(th, cx, oy, cw, opaque & 0xFFFFFF, opaque, a, shown, true);
    }

    float c = cell(), sy = swatchY();
    for (int i = 0; i < presets.length; i++) {
      float sx = x + PAD + (i % COLS) * (c + CELL_GAP), cy = sy + (i / COLS) * (c + CELL_GAP);
      swatch(th, sx, cy, c, presets[i] | 0xFF000000, px, py);
    }
    if (recent != null && !recent.isEmpty()) {
      float ry = sy + ((presets.length + COLS - 1) / COLS) * (c + CELL_GAP);
      for (int i = 0; i < Math.min(COLS, recent.size()); i++) swatch(th, x + PAD + i * (c + CELL_GAP), ry, c, recent.get(i), px, py);
    }
  }

  private void swatch(Onyx.Theme th, float sx, float sy, float c, int argb, float px, float py) {
    boolean hover = Onyx.inside(px, py, sx, sy, c, c);
    if ((argb >>> 24) < 255) {
      Onyx.round(sx, sy, c, c, 6, 0xFFFFFFFF);
      checker(sx + 2, sy + 2, c - 4, c - 4, c / 4);
    }
    Onyx.round(sx, sy, c, c, 6, argb);
    boolean picked = (argb & 0xFFFFFF) == (shown & 0xFFFFFF);
    Onyx.outline(sx, sy, c, c, 6, picked || hover ? 1.5f : 1, picked ? th.text : hover ? Onyx.fade(th.text, 0.6f) : th.line);
  }

  /** A slider whose track runs from colour {@code from} to {@code to} (over a checker when it fades). */
  private void track(Onyx.Theme th, float tx, float ty, float tw, int from, int to, float f, int knob, boolean fades) {
    float r = TRACK / 2;
    if (fades) checker(tx + 3, ty + 1.5f, tw - 6, TRACK - 3, (TRACK - 3) / 2);
    Onyx.round(tx, ty, TRACK, TRACK, r, from);
    Onyx.round(tx + tw - TRACK, ty, TRACK, TRACK, r, to);
    batch(GL11.GL_QUADS);
    quad(tx + r, ty, tw - TRACK, TRACK, from, to);
    draw();
    Onyx.outline(tx, ty, tw, TRACK, r, 1, th.line);
    float kx = tx + r + (tw - TRACK) * Math.max(0, Math.min(1, f)), ky = ty + r;
    Onyx.circle(kx, ky, 8.5f, 0xFFFFFFFF);
    if ((knob >>> 24) < 255) Onyx.circle(kx, ky, 6, 0xFFB0B0B0);
    Onyx.circle(kx, ky, 6, knob);
    Onyx.ring(kx, ky, 8.5f, 1, 0x50000000);
  }

  private void wheel(Onyx.Theme th) {
    float cx = wheelCx(), cy = wheelCy(), r = WHEEL / 2;
    int g = Math.round(v * 255);
    batch(GL11.GL_TRIANGLES);
    for (int i = 0; i < SEGMENTS; i++) {
      vertex(cx, cy, 0xFF000000 | g << 16 | g << 8 | g);
      vertex(cx + COS[i] * r, cy - SIN[i] * r, scaled(EDGE[i], v));
      vertex(cx + COS[i + 1] * r, cy - SIN[i + 1] * r, scaled(EDGE[i + 1], v));
    }
    draw();
    Onyx.ring(cx, cy, r, 1.5f, th.line);
    // the picked point
    double ang = h * Math.PI * 2;
    float mx = cx + (float) Math.cos(ang) * r * s, my = cy - (float) Math.sin(ang) * r * s;
    Onyx.circle(mx, my, 8, 0xFFFFFFFF);
    Onyx.circle(mx, my, 6, 0xFF000000 | (shown & 0xFFFFFF));
    Onyx.ring(mx, my, 8, 1, 0x60000000);
  }

  private static int scaled(int rgb, float f) {
    int r = Math.round((rgb >> 16 & 255) * f), g = Math.round((rgb >> 8 & 255) * f), b = Math.round((rgb & 255) * f);
    return 0xFF000000 | r << 16 | g << 8 | b;
  }

  /** Light and dark squares of {@code size}, the backdrop of see-through colours (one draw call). */
  private static void checker(float cx, float cy, float w, float h, float size) {
    if (w <= 0 || h <= 0 || size <= 0) return;
    batch(GL11.GL_QUADS);
    quad(cx, cy, w, h, 0xFFE6E6E6, 0xFFE6E6E6);
    int nx = (int) Math.ceil(w / size), ny = (int) Math.ceil(h / size);
    for (int j = 0; j < ny; j++)
      for (int i = (j & 1); i < nx; i += 2) {
        float qx = cx + i * size, qy = cy + j * size;
        quad(qx, qy, Math.min(size, cx + w - qx), Math.min(size, cy + h - qy), 0xFFA8A8A8, 0xFFA8A8A8);
      }
    draw();
  }

  // ---- vertices ----

  private static boolean cull;

  private static void batch(int mode) {
    GlStateManager.disableTexture2D();
    GlStateManager.enableBlend();
    GlStateManager.disableAlpha();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    GlStateManager.shadeModel(GL11.GL_SMOOTH);
    cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
    if (cull) GlStateManager.disableCull();
    Tessellator.getInstance().getWorldRenderer().begin(mode, DefaultVertexFormats.POSITION_COLOR);
  }

  private static void vertex(float vx, float vy, int argb) {
    Tessellator.getInstance().getWorldRenderer().pos(vx, vy, 0).color(argb >> 16 & 255, argb >> 8 & 255, argb & 255, argb >>> 24).endVertex();
  }

  /** A box whose colour runs from {@code left} to {@code right}. */
  private static void quad(float qx, float qy, float w, float h, int left, int right) {
    vertex(qx, qy + h, left);
    vertex(qx + w, qy + h, right);
    vertex(qx + w, qy, right);
    vertex(qx, qy, left);
  }

  private static void draw() {
    Tessellator.getInstance().draw();
    GlStateManager.shadeModel(GL11.GL_FLAT);
    if (cull) GlStateManager.enableCull();
    GlStateManager.enableAlpha();
    GlStateManager.enableTexture2D();
    GlStateManager.color(0, 0, 0, 0);
    GlStateManager.color(1, 1, 1, 1);
  }

  // ---- input ----

  /** A left press in units; false when it was outside the picker or on its close button (the screen then closes it). */
  public boolean press(float px, float py) {
    place();
    if (!Onyx.inside(px, py, x, y, W, height) || Onyx.inside(px, py, x + W - 38, y + 10, 28, 28)) return false;
    if (typing) stopTyping(true);
    float cx = wheelCx(), cy = wheelCy();
    float dx = px - cx, dy = py - cy;
    if (dx * dx + dy * dy <= (WHEEL / 2 + 6) * (WHEEL / 2 + 6)) {
      if (v < 0.02f) v = 1;
      dragging = 1;
      drag(px, py);
      return true;
    }
    float tx = colX(), tw = colW();
    if (Onyx.inside(px, py, tx - 8, brightY() - 8, tw + 16, TRACK + 16)) {
      dragging = 2;
      drag(px, py);
      return true;
    }
    if (alpha && Onyx.inside(px, py, tx - 8, opacityY() - 8, tw + 16, TRACK + 16)) {
      dragging = 3;
      drag(px, py);
      return true;
    }
    if (Onyx.inside(px, py, tx, hexY(), tw, 34)) {
      typing = true;
      hex = hexText();
      return true;
    }
    float c = cell(), sy = swatchY();
    for (int i = 0; i < presets.length; i++) {
      float sx = x + PAD + (i % COLS) * (c + CELL_GAP), qy = sy + (i / COLS) * (c + CELL_GAP);
      if (Onyx.inside(px, py, sx, qy, c, c)) {
        int keep = alpha ? shown & 0xFF000000 : 0xFF000000;
        if ((keep >>> 24) == 0) keep = 0xFF000000;
        set(keep | (presets[i] & 0xFFFFFF));
        finish();
        return true;
      }
    }
    if (recent != null) {
      float ry = sy + ((presets.length + COLS - 1) / COLS) * (c + CELL_GAP);
      for (int i = 0; i < Math.min(COLS, recent.size()); i++) {
        if (Onyx.inside(px, py, x + PAD + i * (c + CELL_GAP), ry, c, c)) {
          set(recent.get(i));
          finish();
          return true;
        }
      }
    }
    return true;
  }

  /** The mouse moved with the left button held (units). */
  public void drag(float px, float py) {
    if (dragging == 1) {
      float dx = px - wheelCx(), dy = wheelCy() - py;
      double ang = Math.atan2(dy, dx);
      if (ang < 0) ang += Math.PI * 2;
      h = (float) (ang / (Math.PI * 2));
      s = Math.min(1, (float) Math.sqrt(dx * dx + dy * dy) / (WHEEL / 2));
      push();
    } else if (dragging == 2 || dragging == 3) {
      float f = Math.max(0, Math.min(1, (px - colX() - TRACK / 2) / (colW() - TRACK)));
      if (dragging == 2) v = f;
      else a = f;
      push();
    }
  }

  /** The left button went up. */
  public void release() {
    if (dragging != 0) {
      dragging = 0;
      finish();
    }
  }

  /** A key; false when it closes the picker (Escape, or Enter while not typing). */
  public boolean key(char c, int code) {
    if (typing) {
      if (code == Keyboard.KEY_ESCAPE) { typing = false; return true; }
      if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) { stopTyping(true); return true; }
      if (code == Keyboard.KEY_BACK) { if (!hex.isEmpty()) hex = hex.substring(0, hex.length() - 1); }
      else if (code == Keyboard.KEY_V && GuiScreen.isCtrlKeyDown()) hex += GuiScreen.getClipboardString().trim();
      else if (code == Keyboard.KEY_A && GuiScreen.isCtrlKeyDown()) hex = "";
      else if (Character.digit(c, 16) >= 0 || c == '#') hex += Character.toUpperCase(c);
      if (hex.length() > 11) hex = hex.substring(0, 11);
      Integer typed = parse(hex);
      if (typed != null && typed != shown) set(typed);
      return true;
    }
    return code != Keyboard.KEY_ESCAPE && code != Keyboard.KEY_RETURN && code != Keyboard.KEY_NUMPADENTER;
  }

  private void stopTyping(boolean keep) {
    typing = false;
    if (keep) finish();
  }

  /** Whether the hex code has the keyboard. */
  public boolean typing() {
    return typing;
  }

  /** The picker goes away: a typed code is kept, the change saved and the colour added to the recent ones. */
  public void close() {
    typing = false;
    dragging = 0;
    finish();
    if (changedAtAll && recent != null) dev.cbui.config.GlobalOptions.pushRecentColor(shown);
    changedAtAll = false;
  }
}
