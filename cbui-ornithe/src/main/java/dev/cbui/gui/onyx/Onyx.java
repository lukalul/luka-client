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
    /** The quietest text: descriptions, counts, hints. */
    public final int faint;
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
      this.faint = mix(muted | 0xFF000000, panel | 0xFF000000, 0.15f);
    }

    /** The accent as a soft fill, for what is on without being a button. */
    public int soft() {
      return alpha(accent, glass ? 0x40 : 0x2A);
    }

    /** The accent as a line or letter colour on {@link #soft()}. */
    public int ink2() {
      return 0xFF000000 | mix(accent, light ? 0xFF000000 : 0xFFFFFFFF, 0.25f);
    }

    /** White for white-on-clear pictures (logo, mod icons); the text colour on a light theme. */
    public int ink() {
      return light ? 0xFF000000 | text : 0xFFFFFFFF;
    }
  }

  /** The colour themes of Settings > Menus (idek's {@code THEMES}); "luka" is the violet one, "onyx" the looks' own black and white. */
  public static final String[] THEMES = {"luka", "onyx", "midnight", "ocean", "rose", "forest", "sunset", "paper"};
  /** The accent colour offered when the own accent is first switched on (idek's default). */
  public static final int DEFAULT_ACCENT = 0xFF6EA8FF;

  /** A theme's base colours (RGB): panels, text, the quieter text, the accent, then 1 for a light theme. */
  private static int[] palette(String name) {
    switch (name) {
      case "onyx": return new int[] {0x0B0B0B, 0xF5F5F5, 0xA6A6A6, 0xF5F5F5, 0};
      case "midnight": return new int[] {0x0B1020, 0xF5F5F5, 0x8A93AD, 0x6EA8FF, 0};
      case "ocean": return new int[] {0x071A1C, 0xF5F5F5, 0x86A9A8, 0x3FD0C9, 0};
      case "rose": return new int[] {0x1A0B12, 0xF5F5F5, 0xAD8A99, 0xFF7AA8, 0};
      case "forest": return new int[] {0x0B160D, 0xF5F5F5, 0x8DA591, 0x7BD88F, 0};
      case "sunset": return new int[] {0x1A100A, 0xF5F5F5, 0xAD9886, 0xFFA24A, 0};
      case "paper": return new int[] {0xF4F4F2, 0x141414, 0x6A6A6A, 0x141414, 1};
      default: return new int[] {0x0D0D10, 0xEFEEF4, 0xAFADBB, 0x9881EE, 0};
    }
  }

  /** luka's dark colours, solid or see-through, for what is dark in every theme. */
  public static Theme dark(boolean glass) {
    if (dark == null || dark.glass != glass) dark = fromPalette(palette("luka"), glass);
    return dark;
  }

  private static Theme dark;

  /** The accent the theme has by itself. */
  static int themeAccent() {
    return 0xFF000000 | palette(OnyxOptions.text("menuTheme", "luka"))[3];
  }

  /** Black or white, whichever reads better on {@code c}. */
  private static int on(int c) {
    float l = 0.2126f * (c >> 16 & 255) + 0.7152f * (c >> 8 & 255) + 0.0722f * (c & 255);
    return l > 140 ? 0xFF000000 : 0xFFFFFFFF;
  }

  /** A theme's colours in one of the two looks: every surface is the panel a step nearer to the text. */
  private static Theme fromPalette(int[] p, boolean glass) {
    boolean light = p[4] == 1;
    int panel = 0xFF000000 | p[0], text = 0xFF000000 | p[1], muted = 0xFF000000 | p[2], accent = 0xFF000000 | p[3];
    if (glass) {
      return new Theme(true, light, light ? 0x30FFFFFF : 0x50000000, alpha(panel, light ? 0xD0 : 0xC4), alpha(text, 0x1C), text, muted,
          accent, alpha(text, 0x16), alpha(accent, 0xF2), on(accent), alpha(text, 0x26), alpha(text, 0x3A), alpha(text, 0x0C),
          alpha(text, 0x0E), alpha(accent, 0x80), RADIUS, RADIUS * 0.8f);
    }
    return new Theme(false, light, light ? 0x66FFFFFF : 0x8F040507, panel, mix(panel, text, 0.085f), text, muted, accent,
        mix(panel, text, 0.084f), accent, on(accent), mix(panel, text, 0.146f), mix(panel, text, 0.208f), mix(panel, text, 0.022f),
        mix(panel, text, 0.05f), mix(panel, accent, 0.4f), RADIUS, RADIUS * 0.8f);
  }

  /** The corner radius of the panel; smaller parts take four fifths of it. */
  public static final float RADIUS = 10;

  /** The theme last built and the option state it was built for. */
  private static Theme current;
  private static long currentStamp = Long.MIN_VALUE, currentAt;

  public static final float DESIGN_W = 1280, DESIGN_H = 720;
  /**
   * How big a unit is. WINDOW: the menus, a unit is a screen pixel on a 1080p screen and grows with the window. SCREEN: the
   * title, pause and menu key screens, two units are a GUI pixel, so a button is as big as Minecraft's. OVERLAY: what is
   * drawn over the running game, 1280 x 720 units in every window.
   */
  public static final int WINDOW = 0, SCREEN = 1, OVERLAY = 2;

  private static float k = 1, s = 1;
  private static int dw = 1, dh = 1, gui = 1;

  /** Whether luka's menus use the Onyx look (on unless {@code -Dluka.onyx=false}). */
  public static boolean on() {
    return !"false".equalsIgnoreCase(System.getProperty("luka.onyx"));
  }

  /** Whether the Glass look is chosen (else Solid). */
  /** The look until another is chosen. */
  public static final String LOOK = "solid";

  public static boolean glass() {
    return "glass".equalsIgnoreCase(OnyxOptions.text("menuLook", LOOK));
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
    Theme t = fromPalette(p, glass);
    boolean own = OnyxOptions.flag("menuOwnAccent", false);
    float opacity = Math.max(0.2f, Math.min(1, OnyxOptions.number("menuOpacity", 100) / 100f));
    float r = Math.max(0, Math.min(24, OnyxOptions.number("menuRadius", RADIUS)));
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
        t.off, t.field, t.card, cardOn, r, r * 0.8f);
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
        boolean home = parent == null && net.minecraft.client.Minecraft.getMinecraft().theWorld != null && OnyxOptions.flag("menuHome", true);
        GuiScreen first = home ? ((dev.cbui.gui.ModuleMenu) screen).inHome() : parent;
        GuiScreen left = parent == null ? OnyxModMenu.whereLeft(first) : null;
        return left != null ? left : home ? first : new OnyxModMenu(parent);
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

  /** Screen pixels a unit of the menus for a window of {@code w} x {@code h} pixels (times the Appearance menu size). */
  public static float scaleFor(int w, int h) {
    return scaleFor(w, h, WINDOW);
  }

  public static float scaleFor(int w, int h, int mode) {
    if (mode == OVERLAY) return Math.max(0.5f, Math.min(6f, Math.min(w / DESIGN_W, h / DESIGN_H) * menuScale()));
    if (mode == SCREEN) {
      float gui = new ScaledResolution(Minecraft.getMinecraft()).getScaleFactor() / 2f;
      float least = Math.min(w / 1920f, h / 1080f); // GUI scale 1 is too small to read here
      return Math.max(0.5f, Math.min(Math.max(gui, least), Math.min(w / 440f, h / 400f)));
    }
    boolean mc = minecraftFont();
    float normal = Math.min(w / 1855f, h / 1043f) * (mc ? 1.2f : 1), least = mc ? 1.24f : 0.9f;
    // letters stay readable in a small window for as long as the menu still fits into it
    float k = Math.max(normal, Math.min(least, Math.min(w / 860f, h / 520f)));
    return Math.max(0.4f, Math.min(6f, Math.min(k * menuScale(), Math.min(w / 640f, h / 400f))));
  }

  /** Switches the GUI matrix to units (call after anything drawn in GUI units). */
  private static boolean begun;

  /** After a failed frame: undoes {@link #begin()} if {@link #end()} was not reached. */
  public static void recover() {
    if (begun) end();
  }

  public static void begin() {
    begin(WINDOW);
  }

  public static void begin(int mode) {
    begun = true;
    Minecraft mc = Minecraft.getMinecraft();
    dw = Math.max(1, mc.displayWidth);
    dh = Math.max(1, mc.displayHeight);
    gui = Math.max(1, new ScaledResolution(mc).getScaleFactor());
    k = scaleFor(dw, dh, mode);
    s = k / gui;
    GlStateManager.pushMatrix();
    GlStateManager.scale(s, s, 1);
    GlStateManager.disableDepth();
    GlStateManager.enableBlend();
    GlStateManager.alphaFunc(516, 0.004f); // the faintest fills are under the game's own limit of a tenth
  }

  /**
   * Between {@link #begin()} and {@link #end()}, for a screen that puts nothing of its own on the matrix while it draws with
   * these methods: they work their places out instead of asking the graphics driver for the matrix every time, which
   * took most of a frame on OpenGL. Off around anything that scales or moves the matrix.
   */
  public static void steady(boolean on) {
    steady = on && matrixRead();
    Draw.knownPixel = steady ? 1 / k : 0;
  }

  private static boolean steady;
  private static float baseX, baseY;
  private static final java.nio.FloatBuffer BASE = org.lwjgl.BufferUtils.createFloatBuffer(16);

  /** Where the menu's own matrix stands, once a frame; false when it is not just moved and scaled by {@link #begin()}. */
  private static boolean matrixRead() {
    BASE.clear();
    org.lwjgl.opengl.GL11.glGetFloat(org.lwjgl.opengl.GL11.GL_MODELVIEW_MATRIX, BASE);
    baseX = BASE.get(12);
    baseY = BASE.get(13);
    return Math.abs(BASE.get(0) - s) < 1e-4f && Math.abs(BASE.get(5) - s) < 1e-4f && BASE.get(1) == 0 && BASE.get(4) == 0;
  }

  public static void end() {
    begun = false;
    steady = false;
    Draw.knownPixel = 0;
    GlStateManager.alphaFunc(516, 0.1f);
    if (!CLIPS.isEmpty()) { CLIPS.clear(); org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_SCISSOR_TEST); }
    GlStateManager.popMatrix();
    GlStateManager.color(1, 1, 1, 1);
  }

  public static float k() { return k; }
  /** Units a GUI unit, between {@link #begin()} and {@link #end()}. */
  public static float unitsPerGui() { return rowUnits > 0 ? rowUnits : 1 / s; }
  /** While a module draws its own row in the mods menu: units a unit of that row (0 = none, GUI units). */
  static float rowUnits;
  public static float width() { return dw / k; }
  public static float height() { return dh / k; }
  public static float mouseX() { return Mouse.getX() / k; }
  public static float mouseY() { return (dh - Mouse.getY() - 1) / k; }

  /** A GUI-unit position (what screens are given) in units. */
  public static float units(int gui) {
    return units(gui, WINDOW);
  }

  public static float units(int gui, int mode) {
    Minecraft mc = Minecraft.getMinecraft();
    return gui * Math.max(1, new ScaledResolution(mc).getScaleFactor()) / scaleFor(Math.max(1, mc.displayWidth), Math.max(1, mc.displayHeight), mode);
  }

  public static boolean inside(float px, float py, float x, float y, float w, float h) {
    return px >= x && px < x + w && py >= y && py < y + h;
  }

  public static boolean hover(float x, float y, float w, float h) {
    return inside(mouseX(), mouseY(), x, y, w, h);
  }

  /** The nearest place on a whole screen pixel: edges drawn there are sharp. */
  public static float snap(float v) {
    return Math.round(v * k) / k;
  }

  // ---- shapes ----

  /** A line one screen pixel thin, across. */
  public static void hair(float x, float y, float w, int argb) {
    y = snap(y);
    rect(x, y, w, Math.max(1, Math.round(k)) / k, argb);
  }

  /** As {@link #hair}, down. */
  public static void hairDown(float x, float y, float h, int argb) {
    x = snap(x);
    rect(x, y, Math.max(1, Math.round(k)) / k, h, argb);
  }

  public static void rect(float x, float y, float w, float h, int argb) {
    if (w <= 0 || h <= 0) return;
    stale();
    // on whole screen pixels, and never thinner than one: whole units made thin lines uneven
    float x0 = snap(x), y0 = snap(y);
    Draw.rectExact(x0, y0, Math.max(snap(x + w), x0 + 1 / k), Math.max(snap(y + h), y0 + 1 / k), argb);
  }

  public static void round(float x, float y, float w, float h, float r, int argb) {
    if ((argb >>> 24) == 0) return;
    stale();
    float n = nudge();
    Draw.rounded(x + n, y + n, x + w + n, y + h + n, r, argb);
  }

  /** Keeps edges off the exact centres of pixels (a box on half a pixel), where a row flickers with the last digit of a float. */
  private static float nudge() {
    return 1 / (64 * k);
  }

  public static void outline(float x, float y, float w, float h, float r, float t, int argb) {
    if ((argb >>> 24) == 0) return;
    // never thinner than a screen pixel: thinner edges drop out on small windows
    // and always whole ones: one and a half were one or two, not the same at the top and the bottom
    t = Math.max(1, Math.round(t * k - 0.25f)) / k;
    stale();
    float n = nudge();
    Shapes.roundedOutline(x + n, y + n, x + w + n, y + h + n, r, t, argb);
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

  /** The luka mark, sharp at every size. */
  public static void mark(float x, float y, float size) {
    stale();
    Draw.mark(x, y, size, 1);
    GlStateManager.enableBlend();
  }

  /** As {@link #image}, the four corners cut round by {@code r}. */
  public static void imageRound(ResourceLocation texture, float x, float y, float w, float h, float u0, float v0, float u1, float v1, float r) {
    r = Math.min(r, Math.min(w, h) / 2);
    if (r < 1) {
      image(texture, x, y, w, h, u0, v0, u1, v1);
      return;
    }
    // the picture up to half a pixel inside its edge, then a band that fades out
    int steps = 10, n = 4 * (steps + 1);
    float half = 0.5f / k;
    float[] in = new float[n * 2], out = new float[n * 2];
    for (int i = 0; i < n; i++) {
      int corner = i / (steps + 1);
      double a = Math.toRadians(180 + corner * 90 + i % (steps + 1) * 90.0 / steps);
      float cx = corner == 0 || corner == 3 ? x + r : x + w - r, cy = corner < 2 ? y + r : y + h - r;
      float c = (float) Math.cos(a), s = (float) Math.sin(a);
      in[i * 2] = cx + c * (r - half);
      in[i * 2 + 1] = cy + s * (r - half);
      out[i * 2] = cx + c * (r + half);
      out[i * 2 + 1] = cy + s * (r + half);
    }
    Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
    GlStateManager.enableTexture2D();
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    GlStateManager.color(1, 1, 1, 1);
    GlStateManager.shadeModel(7425);
    WorldRenderer wr = Tessellator.getInstance().getWorldRenderer();
    wr.begin(7, DefaultVertexFormats.POSITION_TEX_COLOR);
    for (int i = 0; i < n; i++) {
      int j = (i + 1) % n;
      float[][] corners = {{x + w / 2, y + h / 2, 255}, {in[j * 2], in[j * 2 + 1], 255}, {in[i * 2], in[i * 2 + 1], 255}, {in[i * 2], in[i * 2 + 1], 255},
          {in[i * 2], in[i * 2 + 1], 255}, {in[j * 2], in[j * 2 + 1], 255}, {out[j * 2], out[j * 2 + 1], 0}, {out[i * 2], out[i * 2 + 1], 0}};
      for (float[] p : corners) {
        float u = Math.max(0, Math.min(1, (p[0] - x) / w)), t = Math.max(0, Math.min(1, (p[1] - y) / h));
        wr.pos(p[0], p[1], 0).tex(u0 + (u1 - u0) * u, v0 + (v1 - v0) * t).color(255, 255, 255, (int) p[2]).endVertex();
      }
    }
    Tessellator.getInstance().draw();
    GlStateManager.shadeModel(7424);
    GlStateManager.color(1, 1, 1, 1);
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
    softLine(t, argb, x1, y1, x2, y2);
  }

  /** Strokes through the points (x, y pairs) whose edges fade over a screen pixel, for small shapes with slanted lines. */
  public static void softLine(float t, int argb, float... p) {
    float half = t / 2, fade = 1 / k;
    int a = argb >>> 24;
    if (t < fade) { // thinner than a pixel: a pixel wide, fainter
      a = Math.round(a * t / fade);
      half = fade / 2;
    }
    if (Draw.collecting()) {
      int clear = argb & 0xFFFFFF, full = a << 24 | clear;
      float in = half - fade / 2, out = half + fade / 2;
      for (int i = 0; i + 3 < p.length; i += 2) {
        float x0 = p[i], y0 = p[i + 1], x1 = p[i + 2], y1 = p[i + 3], dx = x1 - x0, dy = y1 - y0, len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1e-4f) continue;
        float nx = -dy / len, ny = dx / len;
        Draw.quad(x0 - nx * in, y0 - ny * in, full, x1 - nx * in, y1 - ny * in, full, x1 - nx * out, y1 - ny * out, clear, x0 - nx * out, y0 - ny * out, clear);
        Draw.quad(x0 + nx * in, y0 + ny * in, full, x1 + nx * in, y1 + ny * in, full, x1 - nx * in, y1 - ny * in, full, x0 - nx * in, y0 - ny * in, full);
        Draw.quad(x0 + nx * out, y0 + ny * out, clear, x1 + nx * out, y1 + ny * out, clear, x1 + nx * in, y1 + ny * in, full, x0 + nx * in, y0 + ny * in, full);
      }
      return;
    }
    int r = argb >>> 16 & 255, g = argb >>> 8 & 255, b = argb & 255;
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
    if (Draw.collecting()) {
      for (int i = 0; i + 3 < p.length; i += 2) Draw.quad(cx, cy, argb, p[i + 2], p[i + 3], argb, p[i], p[i + 1], argb, p[i], p[i + 1], argb);
      softLine(1 / k, argb, p);
      return;
    }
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
    softLine(1 / k, argb, p); // its smooth edge
  }

  public static void circle(float cx, float cy, float r, int argb) {
    if ((argb >>> 24) == 0 || r <= 0) return;
    if (r < 1.5f) {
      dot(cx, cy, r, argb);
      return;
    }
    stale();
    Draw.rounded(cx - r, cy - r, cx + r, cy + r, r, argb);
  }

  /** The 16 corners of a small dot (and the first one again), x and y in turn. */
  private static final float[] ROUND = new float[34];
  static {
    for (int i = 0; i <= 16; i++) {
      ROUND[i * 2] = (float) Math.cos(Math.PI * 2 * i / 16);
      ROUND[i * 2 + 1] = (float) Math.sin(Math.PI * 2 * i / 16);
    }
  }

  /** A small round dot with a smooth edge: line ends and joints ({@link Draw#rounded} makes squares of the smallest). */
  private static void dot(float cx, float cy, float r, int argb) {
    float half = 0.5f / k;
    int a = argb >>> 24, red = argb >>> 16 & 255, g = argb >>> 8 & 255, b = argb & 255, n = 16;
    if (r < half) {
      a = Math.round(a * r / half);
      r = half;
    }
    if (Draw.collecting()) {
      int clear = argb & 0xFFFFFF, full = a << 24 | clear;
      float in = r - half, out = r + half, c0 = 1, s0 = 0;
      for (int i = 1; i <= n; i++) {
        float c1 = ROUND[i * 2], s1 = ROUND[i * 2 + 1];
        Draw.quad(cx, cy, full, cx + c1 * in, cy + s1 * in, full, cx + c0 * in, cy + s0 * in, full, cx + c0 * in, cy + s0 * in, full);
        Draw.quad(cx + c0 * in, cy + s0 * in, full, cx + c1 * in, cy + s1 * in, full, cx + c1 * out, cy + s1 * out, clear, cx + c0 * out, cy + s0 * out, clear);
        c0 = c1;
        s0 = s1;
      }
      return;
    }
    GlStateManager.disableTexture2D();
    GlStateManager.enableBlend();
    GlStateManager.disableAlpha();
    GlStateManager.shadeModel(7425);
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    WorldRenderer wr = Tessellator.getInstance().getWorldRenderer();
    wr.begin(7, DefaultVertexFormats.POSITION_COLOR);
    for (int i = 0; i < n; i++) {
      double from = Math.PI * 2 * i / n, to = Math.PI * 2 * (i + 1) / n;
      float c0 = (float) Math.cos(from), s0 = (float) Math.sin(from), c1 = (float) Math.cos(to), s1 = (float) Math.sin(to), in = r - half, out = r + half;
      wr.pos(cx, cy, 0).color(red, g, b, a).endVertex();
      wr.pos(cx + c1 * in, cy + s1 * in, 0).color(red, g, b, a).endVertex();
      wr.pos(cx + c0 * in, cy + s0 * in, 0).color(red, g, b, a).endVertex();
      wr.pos(cx + c0 * in, cy + s0 * in, 0).color(red, g, b, a).endVertex();
      wr.pos(cx + c0 * in, cy + s0 * in, 0).color(red, g, b, a).endVertex();
      wr.pos(cx + c1 * in, cy + s1 * in, 0).color(red, g, b, a).endVertex();
      wr.pos(cx + c1 * out, cy + s1 * out, 0).color(red, g, b, 0).endVertex();
      wr.pos(cx + c0 * out, cy + s0 * out, 0).color(red, g, b, 0).endVertex();
    }
    Tessellator.getInstance().draw();
    GlStateManager.shadeModel(7424);
    GlStateManager.enableAlpha();
    GlStateManager.enableTexture2D();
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

  /** An on/off switch (36 x 20 in a place of 38 x 22), {@code t} 0 (off) to 1 (on) as it moves. */
  public static void toggle(Theme th, float x, float y, float t) {
    boolean batch = Draw.beginBatch();
    round(x + 1, y + 1, 36, 20, 10, mix(th.off, th.accent, t));
    circle(x + 11 + 16 * t, y + 11, 8, mix(th.light ? 0xFFFFFFFF : 0xFFCBCAD1, 0xFFFFFFFF, t));
    endShapes(batch);
  }

  public static void button(Theme th, float x, float y, float w, float h, String label, boolean primary, boolean hover) {
    if (primary) round(x, y, w, h, th.rs, hover ? mix(th.primary, 0xFFFFFFFF, 0.14f) : th.primary);
    else {
      round(x, y, w, h, th.rs, hover ? th.selected : th.button);
      outline(x, y, w, h, th.rs, 1, edge(th));
    }
    label(label, x, y, w, h, 14, true, primary ? th.primaryText : th.text);
  }

  /** The thin edge of buttons and other small raised parts. */
  public static int edge(Theme th) {
    return alpha(th.text, 0x16);
  }

  /** A button without a box until the pointer is on it. */
  public static void quiet(Theme th, float x, float y, float w, float h, String label, boolean hover) {
    if (hover) round(x, y, w, h, th.rs, th.selected);
    label(label, x, y, w, h, 13.5f, false, hover ? th.text : th.muted);
  }

  /** The bed of a segmented control and the piece that is chosen. */
  public static void segment(Theme th, float x, float y, float w, float h) {
    round(x, y, w, h, th.rs, th.button);
  }

  public static void segmentOn(Theme th, float x, float y, float w, float h) {
    float r = Math.max(0, th.rs - 2);
    round(x + 2, y + 2, w - 4, h - 4, r, th.light ? 0xFFFFFFFF : 0xFF000000 | th.panel);
    outline(x + 2, y + 2, w - 4, h - 4, r, 1, edge(th));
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
    float t = hover ? 1 : 0;
    round(x + w * f - 7 - t / 2, y + 2 - t / 2, 14 + t, 18 + t, 5, th.light ? th.accent : 0xFFFFFFFF);
  }

  /** A mod's icon: its initials on a soft square. */
  public static void icon(Theme th, float x, float y, float size, String letters, boolean on) {
    round(x, y, size, size, size * 0.32f, on ? th.soft() : th.button);
    float fs = size * 0.36f;
    centred(letters, x + size / 2, middle(y + size / 2, fs), fs, true, on ? th.ink2() : th.muted);
  }

  /** A text field: its text (or the hint when empty) and, when focused, a caret. */
  public static void field(Theme th, float x, float y, float w, float h, String text, String hint, boolean focused, boolean blink) {
    field(th, x, y, w, h, text, hint, focused, blink, false);
  }

  /** A text field; {@code all}: the whole text is selected (Ctrl+A), drawn on the accent colour. */
  public static void field(Theme th, float x, float y, float w, float h, String text, String hint, boolean focused, boolean blink, boolean all) {
    round(x, y, w, h, th.rs, th.field);
    outline(x, y, w, h, th.rs, 1, focused ? th.accent : edge(th));
    float size = 14, ty = middle(y + h / 2, size);
    clip(x + 6, y, w - 12, h);
    if (text.isEmpty()) {
      text(fit(hint, size, false, w - 20), x + 10, ty, size, false, th.faint);
      if (focused && blink) rect(x + 10, ty, 1, size * 1.17f, th.text);
    } else if (!focused && width(text, size, false) > w - 20) { // at rest its start, not the end the typing left it at
      text(fit(text, size, false, w - 20), x + 10, ty, size, false, th.text);
    } else {
      float tw = width(text, size, false);
      float x0 = tw > w - 20 ? x + w - 10 - tw : x + 10;
      if (all) rect(x0 - 1, ty - 1, tw + 2, size * 1.17f + 2, fade(th.accent, 0.45f));
      text(text, x0, ty, size, false, th.text);
      if (focused && blink && !all) rect(x0 + tw + 1, ty, 1, size * 1.17f, th.text);
    }
    unclip();
  }

  /** The menus' panel: the fill and a thin edge. */
  public static void panel(Theme th, float x, float y, float w, float h, float r) {
    boolean batch = Draw.beginBatch();
    round(x, y, w, h, r, th.panel);
    outline(x, y, w, h, r, 1, alpha(th.text, 0x24));
    endShapes(batch);
  }

  /**
   * The body of a big button or card over a picture or the world: dark, with a thin edge. {@code main}
   * fills it with the accent; {@code hover} goes from 0 to 1.
   */
  public static void plate(Theme th, float x, float y, float w, float h, float r, boolean main, float hover) {
    int body = main ? mix(th.primary, 0xFFFFFFFF, 0.14f * hover) : alpha(mix(0xFF000000 | th.panel, 0xFF000000 | th.text, 0.13f * hover), 0xE4 + Math.round(0x12 * hover));
    round(x, y, w, h, r, body);
    outline(x, y, w, h, r, 1, main ? 0x30FFFFFF : alpha(th.text, 0x22 + Math.round(0x22 * hover)));
  }

  /** A line picture and words, together in the middle of the box. Words too long for it lose the picture, then their weight and size, then their end. */
  public static void iconLabel(String glyph, String label, float x, float y, float w, float h, float size, int argb) {
    float is = 2 * Math.round((size + 3) / 2), gap = 9, room = w - 20;
    boolean bold = true;
    float tw = width(label, size, true);
    if (glyph != null && tw + is + gap > room) glyph = null;
    if (tw > room) { bold = false; tw = width(label, size, false); }
    if (tw > room) { size *= 0.84f; label = fit(label, size, false, room); tw = width(label, size, false); }
    float at = x + (w - tw - (glyph == null ? 0 : is + gap)) / 2;
    if (glyph != null) {
      glyph(glyph, at, y + (h - is) / 2, is, argb);
      at += is + gap;
    }
    text(label, at, middle(y + h / 2, size), size, bold, argb);
  }

  /** A small floating card (lists, tooltips). */
  public static void popup(Theme th, float x, float y, float w, float h, float r) {
    for (int i = 3; i >= 1; i--) round(x - i * 4, y - i * 4 + 6, w + i * 8, h + i * 8, r + i * 4, 0x16000000);
    round(x, y, w, h, r, mix(th.panel | 0xFF000000, th.text, 0.04f));
    outline(x, y, w, h, r, 1, alpha(th.text, 0x24));
  }

  /**
   * A small line picture in a square of {@code size} units: list, pencil, bookmark, play, sparkle, people, gear, search,
   * close, back, reset, look, share, plus, person, globe, shirt, door, trophy, chart, signal. Drawn on a grid of 24.
   */
  public static void glyph(String what, float x, float y, float size, int argb) {
    boolean batch = Draw.beginBatch();
    try {
      shape(what, x, y, size, argb);
    } finally {
      endShapes(batch);
    }
  }

  /** Draws what was collected since {@link Draw#beginBatch}, and leaves blending on as every shape here does. */
  static void endShapes(boolean opened) {
    if (!opened) return;
    Draw.endBatch(true, true);
    GlStateManager.enableBlend();
  }

  private static void shape(String what, float x, float y, float size, int argb) {
    // strokes a whole number of pixels thick, the picture's middle where such a stroke covers whole pixels
    float u = size / 24, px = Math.max(1, Math.round(2 * u * k)), t = px / k, half = px % 2 / 2;
    x = (Math.round((x + 12 * u) * k - half) + half) / k - 12 * u;
    y = (Math.round((y + 12 * u) * k - half) + half) / k - 12 * u;
    switch (what) {
      case "list": {
        float apart = snap(6 * u);
        for (int i = -1; i <= 1; i++) {
          circle(x + 4.5f * u, y + 12 * u + i * apart, 1.3f * u, argb);
          grid(x, y + i * apart, u, t, argb, 9, 12, 20, 12);
        }
        break;
      }
      case "pencil":
        grid(x, y, u, t, argb, 4, 20, 5.2f, 15.4f, 16, 4.6f, 19.4f, 8, 8.6f, 18.8f, 4, 20);
        break;
      case "cube":
        grid(x, y, u, t, argb, 12, 3.5f, 19.5f, 7.8f, 19.5f, 16.2f, 12, 20.5f, 4.5f, 16.2f, 4.5f, 7.8f, 12, 3.5f);
        grid(x, y, u, t, argb, 4.5f, 7.8f, 12, 12, 19.5f, 7.8f);
        grid(x, y, u, t, argb, 12, 12, 12, 20.5f);
        break;
      case "bookmark":
        grid(x, y, u, t, argb, 6, 4, 18, 4, 18, 20, 12, 15.5f, 6, 20, 6, 4);
        break;
      case "play":
        grid(x, y, u, t, argb, 7, 4.5f, 19, 12, 7, 19.5f, 7, 4.5f);
        break;
      case "sparkle":
        grid(x, y, u, t, argb, 10, 5, 12, 11, 18, 13, 12, 15, 10, 21, 8, 15, 2, 13, 8, 11, 10, 5);
        grid(x, y, u, t * 0.6f, argb, 18.5f, 2.5f, 18.5f, 8.5f);
        grid(x, y, u, t * 0.6f, argb, 15.5f, 5.5f, 21.5f, 5.5f);
        break;
      case "people":
        arc(x + 9 * u, y + 8 * u, 3.6f * u, 0, 360, t, argb);
        arc(x + 9 * u, y + 20.5f * u, 6 * u, 180, 360, t, argb);
        arc(x + 15.5f * u, y + 8 * u, 3.6f * u, -80, 80, t, argb);
        arc(x + 15.5f * u, y + 20.5f * u, 6 * u, 280, 360, t, argb);
        break;
      case "gear":
        arc(x + 12 * u, y + 12 * u, 3 * u, 0, 360, t, argb);
        arc(x + 12 * u, y + 12 * u, 6.7f * u, 0, 360, t, argb);
        for (int i = 0; i < 8; i++) {
          double a = Math.toRadians(i * 45 + 22.5);
          float cx = (float) Math.cos(a), cy = (float) Math.sin(a);
          grid(x, y, u, t * 1.25f, argb, 12 + cx * 7, 12 + cy * 7, 12 + cx * 9.6f, 12 + cy * 9.6f);
        }
        break;
      case "search":
        arc(x + 10.5f * u, y + 10.5f * u, 6.5f * u, 0, 360, t, argb);
        grid(x, y, u, t, argb, 15.4f, 15.4f, 20.5f, 20.5f);
        break;
      case "close":
        grid(x, y, u, t, argb, 6, 6, 18, 18);
        grid(x, y, u, t, argb, 18, 6, 6, 18);
        break;
      case "back":
        grid(x, y, u, t, argb, 20, 12, 4.5f, 12);
        grid(x, y, u, t, argb, 11, 5.5f, 4.5f, 12, 11, 18.5f);
        break;
      case "reset":
        arc(x + 12 * u, y + 12 * u, 8 * u, -20, 270, t, argb);
        grid(x, y, u, t, argb, 20, 4, 20, 9.5f, 14.5f, 9.5f);
        break;
      case "look":
        grid(x, y, u, t, argb, 4, 4, 20, 4, 20, 20, 4, 20, 4, 4);
        grid(x, y, u, t, argb, 4, 10, 20, 10);
        grid(x, y, u, t, argb, 11, 10, 11, 20);
        break;
      case "share":
        grid(x, y, u, t, argb, 12, 15, 12, 3.5f);
        grid(x, y, u, t, argb, 7.5f, 8, 12, 3.5f, 16.5f, 8);
        grid(x, y, u, t, argb, 5, 13, 5, 20, 19, 20, 19, 13);
        break;
      case "plus":
        grid(x, y, u, t, argb, 12, 5, 12, 19);
        grid(x, y, u, t, argb, 5, 12, 19, 12);
        break;
      case "person":
        arc(x + 12 * u, y + 8 * u, 3.8f * u, 0, 360, t, argb);
        arc(x + 12 * u, y + 20.5f * u, 7 * u, 180, 360, t, argb);
        break;
      case "globe": {
        arc(x + 12 * u, y + 12 * u, 8.5f * u, 0, 360, t, argb);
        grid(x, y, u, t, argb, 3.5f, 12, 20.5f, 12);
        float[] q = new float[50];
        for (int i = 0; i < 25; i++) {
          double a = Math.toRadians(i * 15);
          q[i * 2] = x + (12 + 3.7f * (float) Math.cos(a)) * u;
          q[i * 2 + 1] = y + (12 + 8.5f * (float) Math.sin(a)) * u;
        }
        softLine(t, argb, q);
        break;
      }
      case "shirt":
        grid(x, y, u, t, argb, 8.5f, 4, 3, 7, 5.2f, 11.4f, 7.5f, 10.3f, 7.5f, 20, 16.5f, 20, 16.5f, 10.3f, 18.8f, 11.4f, 21, 7, 15.5f, 4, 12, 6.8f, 8.5f, 4);
        break;
      case "door":
        grid(x, y, u, t, argb, 10, 4, 4.5f, 4, 4.5f, 20, 10, 20);
        grid(x, y, u, t, argb, 10, 12, 20, 12);
        grid(x, y, u, t, argb, 16, 7.8f, 20, 12, 16, 16.2f);
        break;
      case "trophy":
        grid(x, y, u, t, argb, 7.2f, 4, 16.8f, 4, 16, 11, 12, 14, 8, 11, 7.2f, 4);
        grid(x, y, u, t, argb, 7.4f, 6, 3.8f, 6, 4.8f, 10, 7.8f, 10.4f);
        grid(x, y, u, t, argb, 16.6f, 6, 20.2f, 6, 19.2f, 10, 16.2f, 10.4f);
        grid(x, y, u, t, argb, 12, 14, 12, 20);
        grid(x, y, u, t, argb, 8, 20, 16, 20);
        break;
      case "chart":
        grid(x, y, u, t, argb, 5, 20, 5, 13);
        grid(x, y, u, t, argb, 12, 20, 12, 4.5f);
        grid(x, y, u, t, argb, 19, 20, 19, 9);
        break;
      case "signal":
        circle(x + 12 * u, y + 18.5f * u, 1.7f * u, argb);
        arc(x + 12 * u, y + 18.5f * u, 6.5f * u, 222, 318, t, argb);
        arc(x + 12 * u, y + 18.5f * u, 12 * u, 222, 318, t, argb);
        break;
      default:
    }
  }

  private static void grid(float x, float y, float u, float t, int argb, float... p) {
    float[] q = new float[p.length];
    for (int i = 0; i < p.length; i += 2) { q[i] = x + p[i] * u; q[i + 1] = y + p[i + 1] * u; }
    softLine(t, argb, q);
    for (int i = 0; i < q.length; i += 2) circle(q[i], q[i + 1], t / 2, argb);
  }

  /** Part of a circle; degrees run clockwise from the right. */
  private static void arc(float cx, float cy, float r, float from, float to, float t, int argb) {
    int n = Math.max(6, Math.round((to - from) / 15));
    float[] q = new float[(n + 1) * 2];
    for (int i = 0; i <= n; i++) {
      double a = Math.toRadians(from + (to - from) * i / n);
      q[i * 2] = cx + (float) Math.cos(a) * r;
      q[i * 2 + 1] = cy + (float) Math.sin(a) * r;
    }
    softLine(t, argb, q);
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

  /** The font size (GUI units) used for {@code size} units: a whole number of screen pixels, never more than an atlas holds. */
  private static float guiSize(float size) {
    return Math.min(pixels(size) / gui, 140f / raster());
  }

  private static float pixels(float size) {
    return Math.max(7, Math.round(size * k));
  }

  /** How much bigger than its font the text is drawn (1 unless the size was capped). */
  private static float stretch(float size) {
    return pixels(size) / gui / guiSize(size);
  }

  /** Headings and names are semibold, labels medium, small print regular. */
  private static LukaFontRenderer font(float size, boolean bold) {
    return Fonts.menu(bold ? 2 : size >= 13.4f ? 1 : 0, guiSize(size));
  }

  /*
   * Minecraft's font. LukaFontRenderer hands it whole GUI pixels (1x, or 2x from 15 GUI units up), so in these menus,
   * whose units follow the window and not the GUI scale, it came out up to twice Roboto's size (GUI scale 3 or 4) and
   * overflowed boxes laid out for Roboto. Here it is drawn by the game's font renderer directly: its capitals (7 font
   * pixels) as tall as Roboto's at the same size, on a whole number of screen pixels per font pixel so the nearest
   * filtered letters stay sharp, standing on Roboto's baseline.
   */

  /** The menu font's capital height and where its baseline sits below the line's top, as parts of the size. */
  private static final float CAP = 0.74f, BASELINE = 1.01f;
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
    // the baseline stays where the line's size puts it, whatever whole pixel size is drawn
    GlStateManager.translate(x, y + size * BASELINE - pixels(size) / k, 0);
    GlStateManager.scale(st / s, st / s, 1);
    if (steady) {
      LukaFontRenderer.knownScale = st;
      LukaFontRenderer.knownX = baseX + x * s;
      LukaFontRenderer.knownY = baseY + (y + size * BASELINE - pixels(size) / k) * s;
    }
    try {
      f.drawString(str, 0, 0, argb);
    } finally {
      LukaFontRenderer.knownScale = 0;
    }
    GlStateManager.popMatrix();
    GlStateManager.enableBlend();
    return f.exactWidth(str) * st / s;
  }

  public static float width(String str, float size, boolean bold) {
    if (str == null || str.isEmpty()) return 0;
    if (minecraftFont()) return mcWidth(str, bold) * mcUnit(size);
    return font(size, bold).exactWidth(str) * stretch(size) / s;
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
