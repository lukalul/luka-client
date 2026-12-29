package dev.cbui.gui.onyx;

import dev.cbui.font.Fonts;
import dev.cbui.font.LukaFontRenderer;
import dev.cbui.render.Draw;
import dev.cbui.render.Shapes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Mouse;

/**
 * luka's menus in the Onyx look (the chosen design, {@code ui-mockups/luka-ui-directions.html}, the same one idek draws):
 * black and white, rounded panels, laid out for a 1280 x 720 window and scaled to the window (its smaller side decides).
 * Between {@link #begin()} and {@link #end()} one unit is {@link #k()} screen pixels.
 *
 * Two looks: Glass (see-through panels over the blurred game) and Solid (opaque black panels), read from the
 * {@code menuLook} option the first-start screen sets ("glass" or "solid"; Glass when not set). Settings > Menus
 * changes the rest, as in idek: a colour theme ({@code menuTheme}), an own accent colour ({@code menuOwnAccent},
 * {@code menuAccent}), panel opacity ({@code menuOpacity}), corner roundness ({@code menuRadius}) and the menus' size
 * ({@code menuScale}); see {@link #theme()} and {@link #scaleFor(int, int)}.
 */
public final class Onyx {
  /** The colours of a look. */
  public static final class Theme {
    public final boolean glass;
    /** A light theme (dark text on light panels). */
    public final boolean light;
    public final int dim, panel, line, text, muted, accent, button, primary, primaryText, selected, off, field, card, cardOn;
    /** Corner radius of panels and of smaller parts. */
    public final float r, rs;

    Theme(boolean glass, int dim, int panel, int line, int text, int muted, int accent, int button, int primary, int primaryText,
        int selected, int off, int field, int card, int cardOn, float r, float rs) {
      this(glass, false, dim, panel, line, text, muted, accent, button, primary, primaryText, selected, off, field, card, cardOn, r, rs);
    }

    Theme(boolean glass, boolean light, int dim, int panel, int line, int text, int muted, int accent, int button, int primary,
        int primaryText, int selected, int off, int field, int card, int cardOn, float r, float rs) {
      this.glass = glass; this.light = light; this.dim = dim; this.panel = panel; this.line = line; this.text = text; this.muted = muted;
      this.accent = accent; this.button = button; this.primary = primary; this.primaryText = primaryText; this.selected = selected;
      this.off = off; this.field = field; this.card = card; this.cardOn = cardOn; this.r = r; this.rs = rs;
    }

    /** White for white-on-clear pictures (logo, mod icons); the text colour on a light theme. */
    public int ink() {
      return light ? 0xFF000000 | text : 0xFFFFFFFF;
    }
  }

  public static final Theme SOLID = new Theme(false, 0x99000000, 0xFF0B0B0B, 0xFF262626, 0xFFF5F5F5, 0xFF8A8A8A, 0xFFFFFFFF,
      0xFF121212, 0xFFFFFFFF, 0xFF000000, 0xFF1C1C1C, 0xFF2A2A2A, 0xFF0F0F0F, 0xFF0F0F0F, 0xFF5A5A5A, 14, 10);
  public static final Theme GLASS = new Theme(true, 0x40000000, 0xC4080808, 0x26FFFFFF, 0xFFF5F5F5, 0xFFA0A0A0, 0xFFFFFFFF,
      0x14FFFFFF, 0xF2FFFFFF, 0xFF000000, 0x22FFFFFF, 0x38FFFFFF, 0x14FFFFFF, 0x10FFFFFF, 0x80FFFFFF, 14, 10);

  /** The colour themes of Settings > Menus (idek's {@code THEMES}); "luka" is the violet one, "onyx" the looks' own black and white. */
  public static final String[] THEMES = {"luka", "onyx", "midnight", "ocean", "rose", "forest", "sunset", "paper"};
  /** The accent colour offered when the own accent is first switched on (idek's default). */
  public static final int DEFAULT_ACCENT = 0xFF6EA8FF;

  /** A theme's base colours (RGB): panels, text, the quieter text, the accent, then 1 for a light theme or 2 for white main buttons; null for Onyx. */
  private static int[] palette(String name) {
    switch (name) {
      case "luka": return new int[] {0x0E0F14, 0xF4F5F8, 0xADB3C3, 0x9B6CFF, 2};
      case "midnight": return new int[] {0x0B1020, 0xF5F5F5, 0x8A93AD, 0x6EA8FF, 0};
      case "ocean": return new int[] {0x071A1C, 0xF5F5F5, 0x86A9A8, 0x3FD0C9, 0};
      case "rose": return new int[] {0x1A0B12, 0xF5F5F5, 0xAD8A99, 0xFF7AA8, 0};
      case "forest": return new int[] {0x0B160D, 0xF5F5F5, 0x8DA591, 0x7BD88F, 0};
      case "sunset": return new int[] {0x1A100A, 0xF5F5F5, 0xAD9886, 0xFFA24A, 0};
      case "paper": return new int[] {0xF4F4F2, 0x141414, 0x6A6A6A, 0x141414, 1};
      default: return null;
    }
  }

  /** Black or white, whichever reads better on {@code c}. */
  private static int on(int c) {
    float l = 0.2126f * (c >> 16 & 255) + 0.7152f * (c >> 8 & 255) + 0.0722f * (c & 255);
    return l > 140 ? 0xFF000000 : 0xFFFFFFFF;
  }

  /** A theme's colours in one of the two looks (idek's {@code Theme::from_palette}). */
  private static Theme fromPalette(int[] p, boolean glass) {
    boolean light = p[4] == 1, white = p[4] == 2;
    int panel = 0xFF000000 | p[0], text = 0xFF000000 | p[1], muted = 0xFF000000 | p[2], accent = 0xFF000000 | p[3];
    // the main button of a screen: white where the accent means "on" and nothing else
    int primary = white ? text : accent;
    if (glass) {
      return new Theme(true, light, light ? 0x30FFFFFF : 0x40000000, alpha(panel, light ? 0xD0 : 0xC4), alpha(text, 0x26), text, muted,
          accent, alpha(text, 0x14), alpha(primary, 0xF2), on(primary), alpha(text, 0x22), alpha(text, 0x38), alpha(text, 0x14),
          alpha(text, 0x10), alpha(accent, 0x80), 14, 10);
    }
    return new Theme(false, light, light ? 0x66FFFFFF : 0x99000000, panel, mix(panel, text, 0.13f), text, muted, accent,
        mix(panel, text, 0.07f), primary, on(primary), mix(panel, text, 0.10f), mix(panel, text, 0.19f), mix(panel, text, 0.045f),
        mix(panel, text, 0.045f), mix(panel, accent, 0.4f), 14, 10);
  }

  /** The theme last built and the option state it was built for. */
  private static Theme current;
  private static long currentStamp = Long.MIN_VALUE, currentAt;

  public static final float DESIGN_W = 1280, DESIGN_H = 720;

  private static float k = 1, s = 1;
  private static int dw = 1, dh = 1, gui = 1;

  /** Whether luka's menus use the Onyx look (on unless {@code -Dluka.onyx=false}). */
  public static boolean on() {
    return !"false".equalsIgnoreCase(System.getProperty("luka.onyx"));
  }

  /** Whether the Glass look is chosen (else Solid). */
  public static boolean glass() {
    return "glass".equalsIgnoreCase(OnyxOptions.text("menuLook", "solid"));
  }

  /** The look in use, with the Appearance changes (rebuilt when an option changes, at most a few times a second). */
  public static Theme theme() {
    long stamp = OnyxOptions.version(), now = System.currentTimeMillis();
    Theme t = current;
    if (t != null && stamp == currentStamp && now - currentAt < 500) return t;
    t = build();
    current = t;
    currentStamp = stamp;
    currentAt = now;
    return t;
  }

  private static Theme build() {
    boolean glass = glass();
    int[] p = palette(OnyxOptions.text("menuTheme", "luka").toLowerCase(java.util.Locale.ROOT));
    Theme t = p != null ? fromPalette(p, glass) : glass ? GLASS : SOLID;
    boolean own = OnyxOptions.flag("menuOwnAccent", false);
    float opacity = Math.max(0.2f, Math.min(1, OnyxOptions.number("menuOpacity", 100) / 100f));
    float r = Math.max(0, Math.min(24, OnyxOptions.number("menuRadius", 14)));
    boolean clear = t.glass && !blurred();
    if (!own && opacity >= 1 && r == t.r && !clear) return t;
    int accent = t.accent, primary = t.primary, primaryText = t.primaryText, cardOn = t.cardOn, panel = t.panel;
    if (own) {
      accent = 0xFF000000 | OnyxOptions.colour("menuAccent", DEFAULT_ACCENT);
      primary = t.glass ? alpha(accent, 0xF2) : accent;
      primaryText = on(accent);
      cardOn = t.glass ? alpha(accent, 0x80) : mix(t.panel, accent, 0.4f);
    }
    if (clear) panel = alpha(panel, 0xE4); // without the blur the game behind made the text hard to read
    if (opacity < 1) panel = alpha(panel, Math.round((panel >>> 24) * opacity));
    return new Theme(t.glass, t.light, t.dim, panel, t.line, t.text, t.muted, accent, t.button, primary, primaryText, t.selected,
        t.off, t.field, t.card, cardOn, r, r * 10 / 14);
  }

  /** Whether the Menu Blur mod softens what is behind the menus. */
  private static boolean blurred() {
    dev.cbui.hud.AbstractHudModule blur = dev.cbui.Cbui.hud() == null ? null : dev.cbui.Cbui.hud().find("Menu Blur");
    return blur != null && blur.userEnabled();
  }

  /** The menus' size from Settings > Menus (1 is the normal size). */
  public static float menuScale() {
    return Math.max(0.7f, Math.min(1.5f, OnyxOptions.number("menuScale", 100) / 100f));
  }

  /** Swaps luka's screens for their Onyx versions (called for every screen shown). */
  public static GuiScreen swap(GuiScreen screen) {
    if (screen == null || !on()) return screen;
    try {
      if (screen.getClass() == dev.cbui.gui.LukaMainMenu.class) return new OnyxMainMenu();
      if (screen.getClass() == dev.cbui.gui.ModuleMenu.class) {
        // luka's menu on its cards (not the HUD editor, not the mods-only list) becomes the Onyx one
        if (!"CARDS".equals(String.valueOf(field(screen, "view"))) || Boolean.TRUE.equals(field(screen, "modsOnly"))
            || Boolean.TRUE.equals(field(screen, "startInHud"))) return screen;
        GuiScreen parent = (GuiScreen) field(screen, "parent");
        // the menu key in a world: the HUD itself, with Mods, Cosmetics and Settings over it
        if (parent == null && net.minecraft.client.Minecraft.getMinecraft().theWorld != null && OnyxOptions.flag("menuHome", true))
          return ((dev.cbui.gui.ModuleMenu) screen).inHome();
        return new OnyxModMenu(parent);
      }
      if (screen.getClass() == dev.cbui.gui.CosmeticsScreen.class) return new OnyxCosmetics((GuiScreen) field(screen, "parent"));
      // the friends screen becomes the friends panel at the right (Shift+Tab, the Open friends key, the menus' friends buttons)
      if (screen.getClass() == dev.cbui.gui.FriendsScreen.class) return new OnyxFriends((GuiScreen) field(screen, "parent"));
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("onyx screen", error);
    }
    return screen;
  }

  private static Object field(Object o, String name) throws ReflectiveOperationException {
    java.lang.reflect.Field f = o.getClass().getDeclaredField(name);
    f.setAccessible(true);
    return f.get(o);
  }

  /** Screen pixels a unit for a window of {@code w} x {@code h} pixels (times the Appearance menu size). */
  public static float scaleFor(int w, int h) {
    return Math.max(0.5f, Math.min(6f, Math.min(w / DESIGN_W, h / DESIGN_H) * menuScale()));
  }

  /** Switches the GUI matrix to units (call after anything drawn in GUI units). */
  private static boolean begun;

  /** After a failed frame: undoes {@link #begin()} if {@link #end()} was not reached. */
  public static void recover() {
    if (begun) end();
  }

  public static void begin() {
    begun = true;
    Minecraft mc = Minecraft.getMinecraft();
    dw = Math.max(1, mc.displayWidth);
    dh = Math.max(1, mc.displayHeight);
    gui = Math.max(1, new ScaledResolution(mc).getScaleFactor());
    k = scaleFor(dw, dh);
    s = k / gui;
    GlStateManager.pushMatrix();
    GlStateManager.scale(s, s, 1);
    GlStateManager.disableDepth();
    GlStateManager.enableBlend();
  }

  public static void end() {
    begun = false;
    if (!CLIPS.isEmpty()) { CLIPS.clear(); org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST); }
    GlStateManager.popMatrix();
    GlStateManager.color(1, 1, 1, 1);
  }

  public static float k() { return k; }
  /** Units a GUI unit, between {@link #begin()} and {@link #end()}. */
  public static float unitsPerGui() { return 1 / s; }
  public static float width() { return dw / k; }
  public static float height() { return dh / k; }
  public static float mouseX() { return Mouse.getX() / k; }
  public static float mouseY() { return (dh - Mouse.getY() - 1) / k; }

  /** A GUI-unit position (what screens are given) in units. */
  public static float units(int gui) {
    Minecraft mc = Minecraft.getMinecraft();
    return gui * Math.max(1, new ScaledResolution(mc).getScaleFactor()) / scaleFor(Math.max(1, mc.displayWidth), Math.max(1, mc.displayHeight));
  }

  public static boolean inside(float px, float py, float x, float y, float w, float h) {
    return px >= x && px < x + w && py >= y && py < y + h;
  }

  public static boolean hover(float x, float y, float w, float h) {
    return inside(mouseX(), mouseY(), x, y, w, h);
  }

  // ---- shapes ----

  public static void rect(float x, float y, float w, float h, int argb) {
    stale();
    Draw.rect(x, y, x + w, y + h, argb);
  }

  public static void round(float x, float y, float w, float h, float r, int argb) {
    if ((argb >>> 24) == 0) return;
    stale();
    Draw.rounded(x, y, x + w, y + h, r, argb);
  }

  public static void outline(float x, float y, float w, float h, float r, float t, int argb) {
    if ((argb >>> 24) == 0) return;
    // never thinner than a screen pixel: thinner edges drop out on small windows
    t = Math.max(t, 1 / k);
    stale();
    Shapes.roundedOutline(x, y, x + w, y + h, r, t, argb);
  }

  public static void gradientAcross(float x, float y, float w, float h, int left, int right) {
    Draw.gradientH(x, y, x + w, y + h, left, right);
  }

  /** Part {@code [u0, v0, u1, v1]} (0 to 1) of a texture. */
  public static void image(ResourceLocation texture, float x, float y, float w, float h, float u0, float v0, float u1, float v1) {
    image(texture, x, y, w, h, u0, v0, u1, v1, 0xFFFFFFFF);
  }

  /** Part {@code [u0, v0, u1, v1]} (0 to 1) of a texture, multiplied by {@code argb} (white: as it is). */
  public static void image(ResourceLocation texture, float x, float y, float w, float h, float u0, float v0, float u1, float v1, int argb) {
    Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
    GlStateManager.enableTexture2D();
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    GlStateManager.color((argb >> 16 & 255) / 255f, (argb >> 8 & 255) / 255f, (argb & 255) / 255f, (argb >>> 24) / 255f);
    Tessellator t = Tessellator.getInstance();
    WorldRenderer wr = t.getWorldRenderer();
    wr.begin(7, DefaultVertexFormats.POSITION_TEX);
    wr.pos(x, y + h, 0).tex(u0, v1).endVertex();
    wr.pos(x + w, y + h, 0).tex(u1, v1).endVertex();
    wr.pos(x + w, y, 0).tex(u1, v0).endVertex();
    wr.pos(x, y, 0).tex(u0, v0).endVertex();
    t.draw();
    GlStateManager.color(1, 1, 1, 1);
  }

  /** As {@link #image}, the four corners cut round by {@code r}. */
  public static void imageRound(ResourceLocation texture, float x, float y, float w, float h, float u0, float v0, float u1, float v1, float r) {
    r = Math.min(r, Math.min(w, h) / 2);
    if (r < 1) {
      image(texture, x, y, w, h, u0, v0, u1, v1);
      return;
    }
    int steps = 10, n = 4 * (steps + 1);
    float[] p = new float[n * 2];
    for (int i = 0; i < n; i++) {
      int corner = i / (steps + 1);
      double a = Math.toRadians(180 + corner * 90 + i % (steps + 1) * 90.0 / steps);
      p[i * 2] = (corner == 0 || corner == 3 ? x + r : x + w - r) + (float) Math.cos(a) * r;
      p[i * 2 + 1] = (corner < 2 ? y + r : y + h - r) + (float) Math.sin(a) * r;
    }
    Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
    GlStateManager.enableTexture2D();
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    GlStateManager.color(1, 1, 1, 1);
    Tessellator t = Tessellator.getInstance();
    WorldRenderer wr = t.getWorldRenderer();
    wr.begin(7, DefaultVertexFormats.POSITION_TEX);
    for (int i = 0; i < n; i++) {
      int j = (i + 1) % n;
      wr.pos(x + w / 2, y + h / 2, 0).tex((u0 + u1) / 2, (v0 + v1) / 2).endVertex();
      for (int at : new int[] {j, i, i}) {
        float ax = p[at * 2], ay = p[at * 2 + 1];
        wr.pos(ax, ay, 0).tex(u0 + (u1 - u0) * (ax - x) / w, v0 + (v1 - v0) * (ay - y) / h).endVertex();
      }
    }
    t.draw();
  }

  private static final java.util.ArrayDeque<int[]> CLIPS = new java.util.ArrayDeque<>();

  /** Draws only inside the box (units, cut to any clip already set) until {@link #unclip()}. */
  public static void clip(float x, float y, float w, float h) {
    int x0 = (int) Math.floor(x * k), y0 = (int) Math.floor(y * k);
    int x1 = (int) Math.ceil((x + w) * k), y1 = (int) Math.ceil((y + h) * k);
    int[] outer = CLIPS.peek();
    if (outer != null) {
      x0 = Math.max(x0, outer[0]); y0 = Math.max(y0, outer[1]);
      x1 = Math.min(x1, outer[2]); y1 = Math.min(y1, outer[3]);
    }
    int[] box = { x0, y0, Math.max(x0, x1), Math.max(y0, y1) };
    CLIPS.push(box);
    scissor(box);
  }

  public static void unclip() {
    if (!CLIPS.isEmpty()) CLIPS.pop();
    int[] outer = CLIPS.peek();
    if (outer != null) scissor(outer);
    else org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST);
  }

  private static void scissor(int[] b) {
    org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST);
    org.lwjgl.opengl.GL11.glScissor(b[0], dh - b[3], b[2] - b[0], b[3] - b[1]);
  }

  /** A straight stroke {@code t} units thick. */
  public static void line(float x1, float y1, float x2, float y2, float t, int argb) {
    float dx = x2 - x1, dy = y2 - y1, len = (float) Math.sqrt(dx * dx + dy * dy);
    if (len < 1e-4f) return;
    float nx = -dy / len * t / 2, ny = dx / len * t / 2;
    GlStateManager.disableTexture2D();
    GlStateManager.enableBlend();
    GlStateManager.disableAlpha();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    Tessellator tess = Tessellator.getInstance();
    WorldRenderer wr = tess.getWorldRenderer();
    int a = argb >>> 24, r = argb >>> 16 & 255, g = argb >>> 8 & 255, b = argb & 255;
    wr.begin(7, DefaultVertexFormats.POSITION_COLOR);
    wr.pos(x1 + nx, y1 + ny, 0).color(r, g, b, a).endVertex();
    wr.pos(x2 + nx, y2 + ny, 0).color(r, g, b, a).endVertex();
    wr.pos(x2 - nx, y2 - ny, 0).color(r, g, b, a).endVertex();
    wr.pos(x1 - nx, y1 - ny, 0).color(r, g, b, a).endVertex();
    tess.draw();
    GlStateManager.enableAlpha();
    GlStateManager.enableTexture2D();
  }

  /** Strokes through the points (x, y pairs) whose edges fade over a screen pixel, for small shapes with slanted lines. */
  public static void softLine(float t, int argb, float... p) {
    float half = t / 2, fade = 1 / k;
    int a = argb >>> 24, r = argb >>> 16 & 255, g = argb >>> 8 & 255, b = argb & 255;
    GlStateManager.disableTexture2D();
    GlStateManager.enableBlend();
    GlStateManager.disableAlpha();
    GlStateManager.shadeModel(7425);
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    Tessellator tess = Tessellator.getInstance();
    WorldRenderer wr = tess.getWorldRenderer();
    wr.begin(7, DefaultVertexFormats.POSITION_COLOR);
    float[] at = {-half - fade / 2, -half + fade / 2, half - fade / 2, half + fade / 2};
    for (int i = 0; i + 3 < p.length; i += 2) {
      float dx = p[i + 2] - p[i], dy = p[i + 3] - p[i + 1], len = (float) Math.sqrt(dx * dx + dy * dy);
      if (len < 1e-4f) continue;
      float nx = -dy / len, ny = dx / len;
      for (int band = 0; band < 3; band++) {
        float in = at[band], out = at[band + 1];
        int ai = band == 0 ? 0 : a, ao = band == 2 ? 0 : a;
        wr.pos(p[i] + nx * out, p[i + 1] + ny * out, 0).color(r, g, b, ao).endVertex();
        wr.pos(p[i + 2] + nx * out, p[i + 3] + ny * out, 0).color(r, g, b, ao).endVertex();
        wr.pos(p[i + 2] + nx * in, p[i + 3] + ny * in, 0).color(r, g, b, ai).endVertex();
        wr.pos(p[i] + nx * in, p[i + 1] + ny * in, 0).color(r, g, b, ai).endVertex();
      }
    }
    tess.draw();
    GlStateManager.shadeModel(7424);
    GlStateManager.enableAlpha();
    GlStateManager.enableTexture2D();
  }

  /** Joined strokes through the points (x, y pairs), with round joints. */
  public static void polyline(float t, int argb, float... p) {
    for (int i = 0; i + 3 < p.length; i += 2) line(p[i], p[i + 1], p[i + 2], p[i + 3], t, argb);
    for (int i = 2; i + 3 < p.length; i += 2) circle(p[i], p[i + 1], t / 2, argb);
  }

  /** A filled shape: triangles from (cx, cy) to its outline (x, y pairs clockwise, the last point the first again). */
  public static void fan(float cx, float cy, int argb, float... p) {
    GlStateManager.disableTexture2D();
    GlStateManager.enableBlend();
    GlStateManager.disableAlpha();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    Tessellator tess = Tessellator.getInstance();
    WorldRenderer wr = tess.getWorldRenderer();
    int a = argb >>> 24, r = argb >>> 16 & 255, g = argb >>> 8 & 255, b = argb & 255;
    wr.begin(7, DefaultVertexFormats.POSITION_COLOR);
    for (int i = 0; i + 3 < p.length; i += 2) {
      wr.pos(cx, cy, 0).color(r, g, b, a).endVertex();
      wr.pos(p[i + 2], p[i + 3], 0).color(r, g, b, a).endVertex();
      wr.pos(p[i], p[i + 1], 0).color(r, g, b, a).endVertex();
      wr.pos(p[i], p[i + 1], 0).color(r, g, b, a).endVertex();
    }
    tess.draw();
    GlStateManager.enableAlpha();
    GlStateManager.enableTexture2D();
  }

  public static void circle(float cx, float cy, float r, int argb) {
    stale();
    Draw.rounded(cx - r, cy - r, cx + r, cy + r, r, argb);
  }

  public static void ring(float cx, float cy, float r, float t, int argb) {
    Shapes.roundedOutline(cx - r, cy - r, cx + r, cy + r, r, t, argb);
  }

  /** A chevron pointing right ({@code open} 0) or down (1), centred on (cx, cy). */
  public static void chevron(float cx, float cy, float open, int argb) {
    double a = Math.toRadians(Math.max(0, Math.min(1, open)) * 90);
    float s = (float) Math.sin(a), c = (float) Math.cos(a);
    float[] p = { -1.5f, -4, 2.5f, 0, -1.5f, 4 };
    float[] q = new float[6];
    for (int i = 0; i < 6; i += 2) { q[i] = cx + p[i] * c - p[i + 1] * s; q[i + 1] = cy + p[i] * s + p[i + 1] * c; }
    polyline(1.6f, argb, q);
  }

  public static void backArrow(float cx, float cy, int argb) {
    polyline(1.8f, argb, cx + 2.5f, cy - 5, cx - 2.5f, cy, cx + 2.5f, cy + 5);
  }

  public static int fade(int argb, float f) {
    int a = Math.round((argb >>> 24) * Math.max(0, Math.min(1, f)));
    return a << 24 | (argb & 0xFFFFFF);
  }

  // ---- widgets ----

  /** An on/off switch (38 x 22), {@code t} 0 (off) to 1 (on) as it moves. */
  public static void toggle(Theme th, float x, float y, float t) {
    round(x, y, 38, 22, 11, mix(th.off, th.accent, t));
    circle(x + 11 + 16 * t, y + 11, 8, mix(0xFFFFFFFF, on(th.accent), t));
  }

  public static void button(Theme th, float x, float y, float w, float h, String label, boolean primary, boolean hover) {
    if (primary) round(x, y, w, h, th.rs, hover ? mix(th.primary, th.primaryText, 0.1f) : th.primary);
    else {
      round(x, y, w, h, th.rs, hover ? mix(th.button, th.text, 0.08f) : th.button);
      outline(x, y, w, h, th.rs, 1, th.line);
    }
    label(label, x, y, w, h, 14, true, primary ? th.primaryText : th.text);
  }

  /**
   * A label centred in the box {@code x, y, w, h} at {@code size}, made smaller (then cut with "...") when it is wider
   * than the box. With the Minecraft font the box keeps a margin of 6 units each side.
   */
  public static void label(String str, float x, float y, float w, float h, float size, boolean bold, int argb) {
    if (str == null || str.isEmpty()) return;
    float room = minecraftFont() ? w - 12 : w;
    while (size > 9 && width(str, size, bold) > room) size -= 0.5f;
    centred(fit(str, size, bold, room), x + w / 2, middle(y + h / 2, size), size, bold, argb);
  }

  public static void slider(Theme th, float x, float y, float w, float f, boolean hover) {
    f = Math.max(0, Math.min(1, f));
    round(x, y + 9, w, 4, 2, th.off);
    round(x, y + 9, w * f, 4, 2, th.accent);
    circle(x + w * f, y + 11, hover ? 8 : 7, 0xFFFFFFFF);
    if (!th.glass) ring(x + w * f, y + 11, 7.5f, 1, 0x40000000);
  }

  /** A mod's icon: its initials on a soft square. */
  public static void icon(Theme th, float x, float y, float size, String letters, boolean on) {
    round(x, y, size, size, th.rs, alpha(th.text, on ? 0x24 : 0x14));
    float fs = size * 0.36f;
    centred(letters, x + size / 2, y + (size - fs * 1.17f) / 2, fs, true, on ? th.text : th.muted);
  }

  /** A text field: its text (or the hint when empty) and, when focused, a caret. */
  public static void field(Theme th, float x, float y, float w, float h, String text, String hint, boolean focused, boolean blink) {
    field(th, x, y, w, h, text, hint, focused, blink, false);
  }

  /** A text field; {@code all}: the whole text is selected (Ctrl+A), drawn on the accent colour. */
  public static void field(Theme th, float x, float y, float w, float h, String text, String hint, boolean focused, boolean blink, boolean all) {
    round(x, y, w, h, th.rs, th.field);
    outline(x, y, w, h, th.rs, 1, focused ? fade(th.accent, 0.6f) : th.line);
    float size = 14, ty = middle(y + h / 2, size);
    clip(x + 6, y, w - 12, h);
    if (text.isEmpty()) {
      text(fit(hint, size, false, w - 28), x + 14, ty, size, false, th.muted);
      if (focused && blink) rect(x + 14, ty, 1, size * 1.17f, th.text);
    } else {
      float tw = width(text, size, false);
      float x0 = tw > w - 28 ? x + w - 14 - tw : x + 14;
      if (all) rect(x0 - 1, ty - 1, tw + 2, size * 1.17f + 2, fade(th.accent, 0.45f));
      text(text, x0, ty, size, false, th.text);
      if (focused && blink && !all) rect(x0 + tw + 1, ty, 1, size * 1.17f, th.text);
    }
    unclip();
  }

  /** The menus' panel: a soft shadow, the fill, a light top edge on Glass and the outline. */
  public static void panel(Theme th, float x, float y, float w, float h, float r) {
    for (int i = 4; i >= 1; i--) {
      float g = i * 5;
      round(x - g, y - g + 6, w + 2 * g, h + 2 * g, r + g, alpha(0, (th.glass ? 0x0A : 0x14)));
    }
    round(x, y, w, h, r, th.panel);
    if (th.glass) gradientAcross(x + r, y + 0.5f, w - 2 * r, 1, 0x30FFFFFF, 0x00FFFFFF);
    outline(x, y, w, h, r, 1, th.line);
  }

  /** A power symbol (a ring open at the top with a bar through the gap). */
  public static void power(float cx, float cy, int argb) {
    float r = 7.5f, dot = 1.2f;
    for (int deg = 40; deg <= 320; deg += 6) {
      double a = Math.toRadians(deg);
      float x = cx + (float) Math.sin(a) * r, y = cy - (float) Math.cos(a) * r;
      Draw.rounded(x - dot, y - dot, x + dot, y + dot, dot, argb);
    }
    Draw.rounded(cx - dot, cy - r - 2.2f, cx + dot, cy + 0.6f, dot, argb);
  }

  /**
   * GlStateManager keeps the last colour it set and skips setting the same one again, but text drawing sets the GL colour
   * itself: a white shape after grey text then came out grey. A different colour first makes the next one stick.
   */
  private static void stale() {
    GlStateManager.color(0, 0, 0, 0);
  }

  public static int mix(int a, int b, float t) {
    t = Math.max(0, Math.min(1, t));
    int out = 0;
    for (int sh = 0; sh < 32; sh += 8) {
      int x = (a >>> sh) & 255, y = (b >>> sh) & 255;
      out |= (Math.round(x + (y - x) * t) & 255) << sh;
    }
    return out;
  }

  public static int alpha(int argb, int a) {
    return (a & 255) << 24 | (argb & 0xFFFFFF);
  }

  // ---- text ----

  /** Screen pixels a GUI unit as the fonts raster their atlases (2 to 4). */
  private static int raster() {
    return Math.max(2, Math.min(4, gui));
  }

  /** The font size (GUI units) used for {@code size} units: quarter steps, and never more than an atlas holds. */
  private static float guiSize(float size) {
    float want = Math.round(size * s * 4) / 4f;
    return Math.min(want, 140f / raster());
  }

  /** How much bigger than its font the text is drawn (1 unless the size was capped). */
  private static float stretch(float size) {
    return size * s / guiSize(size);
  }

  private static LukaFontRenderer font(float size, boolean bold) {
    float g = guiSize(size);
    return bold ? Fonts.bold(g) : Fonts.regular(g);
  }

  /*
   * Minecraft's font. LukaFontRenderer hands it whole GUI pixels (1x, or 2x from 15 GUI units up), so in these menus,
   * whose units follow the window and not the GUI scale, it came out up to twice Roboto's size (GUI scale 3 or 4) and
   * overflowed boxes laid out for Roboto. Here it is drawn by the game's font renderer directly: its capitals (7 font
   * pixels) as tall as Roboto's at the same size, on a whole number of screen pixels per font pixel so the nearest
   * filtered letters stay sharp, standing on Roboto's baseline.
   */

  /** Roboto's capital height and where its baseline sits below the line's top, as parts of the size. */
  private static final float CAP = 0.711f, BASELINE = 1.01f;
  /** Capitals of Minecraft's font are 7 of its pixels tall, standing on row 7. */
  private static final float MC_CAP = 7;

  /** Whether text is drawn in Minecraft's font (the UI font option). */
  public static boolean minecraftFont() {
    return LukaFontRenderer.minecraft && !LukaFontRenderer.moduleRoboto && Minecraft.getMinecraft().fontRendererObj != null;
  }

  /** Units per pixel of Minecraft's font at {@code size}: the nearest whole screen pixels. Never more than 15 %
   * too big, but 35 % for the smallest texts: one pixel instead of two would leave them a third too small to read. */
  private static float mcUnit(float size) {
    float want = size * CAP / MC_CAP * k;
    if (want < 0.75f) return want / k;
    float n = Math.round(want);
    if (n > 1 && n > want * (n == 2 ? 1.35f : 1.15f)) n -= 1;
    return Math.max(1, n) / k;
  }

  /** The width of {@code str} in Minecraft's font pixels (cached per text by LukaFontRenderer). */
  private static int mcWidth(String str, boolean bold) {
    return (bold ? Fonts.bold() : Fonts.regular()).getStringWidth(str);
  }

  private static float mcText(String str, float x, float y, float size, boolean bold, int argb) {
    float u = mcUnit(size);
    // the game's renderer draws a colour with almost no alpha fully opaque
    if ((argb >>> 24) >= 4) {
      GlStateManager.pushMatrix();
      GlStateManager.translate(Math.round(x * k) / k, Math.round((y + size * BASELINE - MC_CAP * u) * k) / k, 0);
      GlStateManager.scale(u, u, 1);
      GlStateManager.enableTexture2D();
      Minecraft.getMinecraft().fontRendererObj.drawString(bold ? "\u00a7l" + str : str, 0, 0, argb, false);
      GlStateManager.popMatrix();
      GlStateManager.color(1, 1, 1, 1);
      GlStateManager.enableBlend();
    }
    return mcWidth(str, bold) * u;
  }

  /** The top of a line whose capitals stand in the middle of {@code cy}, in either font. */
  public static float middle(float cy, float size) {
    return cy + (minecraftFont() ? MC_CAP * mcUnit(size) : CAP * size) / 2 - size * BASELINE;
  }

  /** Text with its top at {@code y}; returns its width. */
  public static float text(String str, float x, float y, float size, boolean bold, int argb) {
    if (str == null || str.isEmpty()) return 0;
    if (minecraftFont()) return mcText(str, x, y, size, bold, argb);
    LukaFontRenderer f = font(size, bold);
    float st = stretch(size);
    GlStateManager.pushMatrix();
    GlStateManager.translate(x, y + size * 0.08f, 0);
    GlStateManager.scale(st / s, st / s, 1);
    f.drawString(str, 0, 0, argb);
    GlStateManager.popMatrix();
    GlStateManager.enableBlend();
    return f.getStringWidth(str) * st / s;
  }

  public static float width(String str, float size, boolean bold) {
    if (str == null || str.isEmpty()) return 0;
    if (minecraftFont()) return mcWidth(str, bold) * mcUnit(size);
    return font(size, bold).getStringWidth(str) * stretch(size) / s;
  }

  public static void centred(String str, float cx, float y, float size, boolean bold, int argb) {
    text(str, cx - width(str, size, bold) / 2, y, size, bold, argb);
  }

  public static void right(String str, float rx, float y, float size, boolean bold, int argb) {
    text(str, rx - width(str, size, bold), y, size, bold, argb);
  }

  /** {@code str} cut with "..." to fit {@code max} units. */
  public static String fit(String str, float size, boolean bold, float max) {
    if (str == null || width(str, size, bold) <= max) return str;
    String cut = str;
    while (cut.length() > 1 && width(cut + "...", size, bold) > max) cut = cut.substring(0, cut.length() - 1);
    return cut + "...";
  }

  private Onyx() { }
}
