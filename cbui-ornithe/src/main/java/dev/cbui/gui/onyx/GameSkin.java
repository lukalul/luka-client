package dev.cbui.gui.onyx;

import dev.cbui.Cbui;
import dev.cbui.gui.LukaMainMenu;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.resources.I18n;
import org.lwjgl.opengl.GL11;

/**
 * The game's own menus (pause, options, controls, server screens, other mods' buttons) drawn like luka's: the same
 * buttons at the same places with the same clicks, only the paint is ours. Settings > Menus > "Game menus" switches
 * back to the resource pack's buttons.
 */
public final class GameSkin {
  private GameSkin() { }

  private static LukaMainMenu backdrop;
  private static long backdropTick;
  /** Something already drew this screen's background in this frame. */
  private static boolean hasBackdrop;
  private static boolean broken;

  public static boolean on() {
    return !broken && Onyx.on() && OnyxOptions.flag("gameMenus", true) && !dev.cbui.gui.VanillaHome.showing()
        && !(Minecraft.getMinecraft().currentScreen instanceof dev.cbui.gui.LukaPauseMenu && dev.cbui.gui.LukaPauseMenu.plain());
  }

  /** Whether the text of this screen is drawn in the menus' font too (containers keep theirs). */
  public static boolean text(GuiScreen screen) {
    return on() && !(screen instanceof GuiContainer);
  }

  /** Whether luka's HUD stays away under this screen: the pause menu and what opens from it. */
  public static boolean hidesHud(GuiScreen screen) {
    return screen != null && screen.getClass() != net.minecraft.client.gui.GuiGameOver.class && plainMenu(screen) && on();
  }

  /** One of the game's own menus: not a container, the chat, a book or a sign. */
  private static boolean plainMenu(GuiScreen screen) {
    return (screen instanceof dev.cbui.gui.LukaPauseMenu || screen instanceof dev.cbui.feature.leaveguard.LeaveGuardScreen
        || screen.getClass().getName().startsWith("net.minecraft.") || screen.getClass().getName().startsWith("dev.fastpacks."))
        && !(screen instanceof GuiContainer) && !(screen instanceof net.minecraft.client.gui.GuiChat)
        && !(screen instanceof net.minecraft.client.gui.GuiScreenBook) && !(screen instanceof net.minecraft.client.gui.inventory.GuiEditSign);
  }

  static void failed(String what, Throwable error) {
    broken = true;
    Onyx.recover();
    Cbui.reportOnce("game menu skin: " + what, error);
  }

  /** Every button: its size, which the game keeps to itself (a width of 0 leaves it). */
  public interface Sized {
    void cbui$size(int width, int height);
  }

  /** The menus' theme; a light one becomes the dark glass here, because these screens write in white and light grey. */
  private static Onyx.Theme theme() {
    Onyx.Theme th = Onyx.theme();
    return th.light && !(Minecraft.getMinecraft().currentScreen instanceof dev.cbui.gui.LukaPauseMenu) ? Onyx.dark(true) : th;
  }

  // ---- buttons ----

  /** The line picture of the next buttons (null: words alone). */
  public static String glyph;

  /**
   * A button at GUI position {@code gx, gy}. {@code knob} is the slider's handle (GUI units from the left), or negative.
   * {@code glow} goes from 0 to 1 while the mouse rests on it. False when it could not be drawn (vanilla does it then).
   */
  public static boolean button(String label, float gx, float gy, float gw, float gh, boolean enabled, float glow, float knob) {
    int pixel = 0;
    try {
      Onyx.begin(Onyx.SCREEN);
      try {
        float u = Onyx.unitsPerGui(), x = gx * u, y = gy * u, w = gw * u, h = gh * u;
        Onyx.Theme th = theme();
        float r = Math.min(th.rs, h * 0.3f);
        boolean primary = enabled && knob < 0 && main(label);
        if (primary) {
          Onyx.plate(th, x, y, w, h, r, true, glow);
        } else {
          // the title screen's plate on every screen: dark enough to read on snow and sky
          if (enabled || knob >= 0) Onyx.plate(th, x, y, w, h, r, false, glow);
          else Onyx.round(x, y, w, h, r, Onyx.alpha(th.panel, 0x66));
          if (knob >= 0) {
            // filled up to the handle, with a bright line under it: a handle would stand in the middle of the letters
            float full = gw - 8, f = full <= 0 ? 0 : Math.max(0, Math.min(1, (knob - 4) / full));
            if (f > 0) {
              Onyx.round(x, y, Math.max(2 * r, w * f), h, r, Onyx.alpha(th.accent, Math.round(0x20 + 0x14 * glow)));
              float line = Math.max(1.5f, h * 0.05f);
              Onyx.round(x + r, y + h - line - 1, Math.max(line, (w - 2 * r) * f), line, line / 2, Onyx.alpha(th.accent, 0xE0));
            }
          }
        }
        boolean live = enabled || knob >= 0;
        int ink = primary ? th.primaryText : live ? th.text : Onyx.alpha(th.muted, 0x90);
        if (glyph != null) Onyx.iconLabel(glyph, label, x, y, w, h, 15, ink);
        else if (Onyx.minecraftFont()) pixel = ink;
        else Onyx.label(label, x + 4, y, w - 8, h, h * 0.36f, true, ink);
      } finally {
        Onyx.end();
      }
      GlStateManager.enableBlend();
      GlStateManager.enableTexture2D();
      if (pixel != 0 && label != null) { // the pixel font only looks right at the game's own size
        net.minecraft.client.gui.FontRenderer f = Minecraft.getMinecraft().fontRendererObj;
        f.drawString(label, Math.round(gx + (gw - f.getStringWidth(label)) / 2), Math.round(gy + (gh - 8) / 2), pixel);
      }
      return true;
    } catch (Throwable error) {
      failed("button", error);
      return false;
    }
  }

  /** What a setting does, beside the mouse: its name and a few lines. False when it could not be drawn. */
  public static boolean tip(String title, String text, int mouseX, int mouseY) {
    try {
      Onyx.begin(Onyx.SCREEN);
      try {
        Onyx.Theme th = theme();
        float u = Onyx.unitsPerGui(), size = 14, line = 19, pad = 11, w = Onyx.width(title, size, true);
        java.util.List<String> lines = new java.util.ArrayList<String>();
        String now = "";
        for (String word : text.split(" ")) {
          String next = now.isEmpty() ? word : now + ' ' + word;
          if (!now.isEmpty() && Onyx.width(next, size, false) > 400) {
            lines.add(now);
            next = word;
          }
          now = next;
        }
        if (!now.isEmpty()) lines.add(now);
        for (String s : lines) w = Math.max(w, Onyx.width(s, size, false));
        w += 2 * pad;
        float h = 2 * pad + line * (1 + lines.size()) - (line - size) + 2;
        float x = mouseX * u + 18, y = mouseY * u + 14;
        if (x + w > Onyx.width() - 6) x = Math.max(6, mouseX * u - w - 12);
        if (y + h > Onyx.height() - 6) y = Math.max(6, mouseY * u - h - 8);
        Onyx.panel(th, x, y, w, h, th.rs);
        Onyx.round(x + 1, y + 1, w - 2, h - 2, th.rs, 0xFF000000 | th.panel);
        Onyx.text(title, x + pad, y + pad, size, true, th.text);
        for (int i = 0; i < lines.size(); i++) Onyx.text(lines.get(i), x + pad, y + pad + 2 + line * (i + 1), size, false, th.muted);
      } finally {
        Onyx.end();
      }
      GlStateManager.enableBlend();
      GlStateManager.enableTexture2D();
      return true;
    } catch (Throwable error) {
      failed("tip", error);
      return false;
    }
  }

  /** The difficulty lock beside its button: a small padlock in the same frame. */
  public static boolean lock(int gx, int gy, int gw, int gh, boolean locked, boolean enabled, boolean over) {
    if (!button("", gx, gy, gw, gh, enabled, over ? 1 : 0, -1)) return false;
    Onyx.begin(Onyx.SCREEN);
    try {
      float u = Onyx.unitsPerGui(), cx = (gx + gw / 2f) * u, cy = (gy + gh / 2f) * u;
      int ink = enabled ? theme().text : Onyx.alpha(theme().muted, 0x90);
      float lift = locked ? 0 : 1.6f * u;
      Onyx.ring(cx, cy - 1.6f * u - lift, 2.6f * u, 1.1f * u, ink);
      Onyx.round(cx - 3.8f * u, cy - 1 * u, 7.6f * u, 6 * u, 1.2f * u, ink);
    } finally {
      Onyx.end();
    }
    return true;
  }

  private static String done, back;

  /** The one button that leads on: filled instead of outlined. */
  private static boolean main(String label) {
    if (done == null) {
      done = I18n.format("gui.done");
      back = I18n.format("menu.returnToGame");
    }
    return label != null && (label.equals(done) || label.equals(back));
  }

  // ---- text ----

  /** While one of the game's own screens is drawn, its text uses the menus' font (render thread only). */
  public static boolean font;
  private static Thread drawer;

  /**
   * {@link #font}, for the thread that draws only. The Vulkan renderer measures sign texts on its builder threads: there
   * the menus' font would be the wrong one, and making its sheet there ended the game.
   */
  public static boolean fontHere() {
    return font && Thread.currentThread() == drawer;
  }

  /** A menu of luka's other mods that writes with the game's font. */
  private static boolean sister(GuiScreen screen) {
    String name = screen.getClass().getName();
    return name.startsWith("dev.subframe.") || name.startsWith("dev.fastpacks.") || name.startsWith("dev.schematics.") || name.startsWith("dev.envoy.gui.");
  }

  /** Called around the drawing of every screen. */
  public static void fontFor(GuiScreen screen) {
    drawer = Thread.currentThread();
    font = screen != null && (plainMenu(screen) || sister(screen)) && on() && !Onyx.minecraftFont();
  }

  /** Whether the menus' font has every letter of the text (the game's font draws it otherwise, and all of it). */
  public static boolean covers(String text) {
    for (int i = 0, n = text.length(); i < n; i++) {
      char c = text.charAt(i);
      if (c >= 256 && c != NARROW_SPACE) return false;
    }
    return true;
  }

  /** The space before AM and PM in dates since Java 20. */
  private static final char NARROW_SPACE = 0x202F;

  private static String plain(String text) {
    return text.indexOf(NARROW_SPACE) < 0 ? text : text.replace(NARROW_SPACE, ' ');
  }

  public static int width(String text) {
    return dev.cbui.font.Fonts.screen().getStringWidth(plain(text));
  }

  /** Text where the game's font would stand: capitals end on the same line. */
  public static int draw(String text, float x, float y, int colour, boolean shadow) {
    int argb = (colour & 0xFC000000) == 0 ? 0xFF000000 | colour : colour;
    dev.cbui.font.LukaFontRenderer f = dev.cbui.font.Fonts.screen();
    return (int) Math.ceil(f.drawString(plain(text), x, y - 1.4f, argb));
  }

  /** A line of a screen's text; {@code centred} puts its middle at {@code gx}. The top line of a screen is its title. */
  public static boolean line(String text, float gx, float gy, int colour, boolean centred, boolean title) {
    if (Onyx.minecraftFont()) return false;
    try {
      Onyx.begin(Onyx.SCREEN);
      try {
        float u = Onyx.unitsPerGui(), size = (title ? 11f : 8.5f) * u;
        int argb = (colour & 0xFF000000) == 0 ? 0xFF000000 | colour : colour;
        Onyx.Theme th = theme();
        if ((argb & 0xFFFFFF) == 0xFFFFFF && !th.light) argb = th.text;
        if (title && gy >= 6 && gy <= 8) gy -= 3; // the key list has its first buttons right under the title
        float x = gx * u, y = gy * u + (9 * u - size * 1.17f) / 2;
        if (centred) Onyx.centred(text, x, y, size, title, argb);
        else Onyx.text(text, x, y, size, title, argb);
      } finally {
        Onyx.end();
      }
      GlStateManager.enableTexture2D();
      return true;
    } catch (Throwable error) {
      failed("text", error);
      return false;
    }
  }

  /** A text box's frame. */
  public static boolean field(float gx, float gy, float gw, float gh, boolean focused) {
    try {
      Onyx.begin(Onyx.SCREEN);
      try {
        float u = Onyx.unitsPerGui();
        Onyx.Theme th = theme();
        float r = Math.min(Math.min(th.rs, 4), gh * u * 0.3f);
        Onyx.round(gx * u, gy * u, gw * u, gh * u, r, 0x90000000);
        Onyx.outline(gx * u, gy * u, gw * u, gh * u, r, 1, focused ? Onyx.alpha(th.accent, 0xC0) : th.line);
      } finally {
        Onyx.end();
      }
      GlStateManager.enableTexture2D();
      return true;
    } catch (Throwable error) {
      failed("text box", error);
      return false;
    }
  }

  // ---- backgrounds and lists ----

  /** Instead of the dirt: the title screen's moving picture, darkened. */
  public static boolean background(int w, int h) {
    try {
      Minecraft mc = Minecraft.getMinecraft();
      if (backdrop == null) backdrop = LukaMainMenu.forBackdrop(mc);
      long now = System.currentTimeMillis();
      if (backdropTick == 0 || now - backdropTick > 1000) backdropTick = now;
      while (now - backdropTick >= 50) {
        backdrop.tickBackdrop();
        backdropTick += 50;
      }
      GlStateManager.disableLighting();
      GlStateManager.disableFog();
      GlStateManager.disableAlpha();
      backdrop.drawBackdrop(w, h, (now - backdropTick) / 50f);
      GlStateManager.enableAlpha();
      GlStateManager.enableBlend();
      net.minecraft.client.gui.Gui.drawRect(0, 0, w, h, 0xA0000000);
      GlStateManager.color(1, 1, 1, 1);
      hasBackdrop = true;
      return true;
    } catch (Throwable error) {
      failed("background", error);
      return false;
    }
  }

  /** A screen begins or ends its frame. */
  public static void frame() {
    hasBackdrop = false;
  }

  /** The game dimmed the world behind this screen. */
  public static void dimmed() {
    hasBackdrop = true;
  }

  /** Under a list: a background when the screen has none (language, statistics), then a soft dark panel. */
  public static void list(int left, int top, int right, int bottom, int w, int h) {
    if (!hasBackdrop) {
      if (Minecraft.getMinecraft().theWorld == null) background(w, h);
      else net.minecraft.client.gui.Gui.drawRect(0, 0, w, h, 0xC0080808);
      hasBackdrop = true;
    }
    net.minecraft.client.gui.Gui.drawRect(left, top, right, bottom, 0x50000000);
    int line = theme().line;
    net.minecraft.client.gui.Gui.drawRect(left, top - 1, right, top, line);
    net.minecraft.client.gui.Gui.drawRect(left, bottom, right, bottom + 1, line);
    GlStateManager.enableTexture2D();
    GlStateManager.color(1, 1, 1, 1);
  }

  /** The chosen row of a list. */
  public static void chosen(float gx, float gy, float gw, float gh) {
    Onyx.begin(Onyx.SCREEN);
    try {
      float u = Onyx.unitsPerGui();
      Onyx.Theme th = theme();
      Onyx.round(gx * u, gy * u, gw * u, gh * u, Math.min(th.rs, 4), Onyx.alpha(th.text, 0x1C));
      Onyx.outline(gx * u, gy * u, gw * u, gh * u, Math.min(th.rs, 4), 1, Onyx.alpha(th.accent, 0xA0));
    } finally {
      Onyx.end();
    }
    GlStateManager.enableTexture2D();
  }

  /** The light around an option a search result led to; {@code lit} goes from 1 to 0. */
  static void mark(float gx, float gy, float gw, float gh, float lit) {
    Onyx.begin(Onyx.SCREEN);
    try {
      float u = Onyx.unitsPerGui();
      Onyx.Theme th = theme();
      Onyx.round(gx * u, gy * u, gw * u, gh * u, th.rs, Onyx.alpha(th.accent, Math.round(0x30 * lit)));
      Onyx.outline(gx * u, gy * u, gw * u, gh * u, th.rs, 2, Onyx.alpha(th.accent, Math.round(0xFF * lit)));
    } finally {
      Onyx.end();
    }
    GlStateManager.enableTexture2D();
  }

  /** Rows are cut off at the list's edges (the dirt above and below used to hide them). */
  public static void clip(int top, int bottom) {
    Minecraft mc = Minecraft.getMinecraft();
    int scale = new ScaledResolution(mc).getScaleFactor();
    GL11.glEnable(GL11.GL_SCISSOR_TEST);
    GL11.glScissor(0, mc.displayHeight - bottom * scale, mc.displayWidth, Math.max(0, (bottom - top) * scale));
  }

  public static void unclip() {
    GL11.glDisable(GL11.GL_SCISSOR_TEST);
  }

  /** The list's scroll handle. */
  public static void scrollBar(int x, int top, int bottom, int y, int length) {
    Onyx.begin(Onyx.SCREEN);
    try {
      float u = Onyx.unitsPerGui();
      Onyx.Theme th = theme();
      Onyx.round((x + 2) * u, (top + 2) * u, 2 * u, (bottom - top - 4) * u, u, th.off);
      Onyx.round((x + 1.5f) * u, y * u, 3 * u, length * u, 1.5f * u, Onyx.alpha(th.accent, 0xD0));
    } finally {
      Onyx.end();
    }
  }
}
