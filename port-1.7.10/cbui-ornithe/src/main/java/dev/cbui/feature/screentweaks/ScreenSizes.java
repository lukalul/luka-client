package dev.cbui.feature.screentweaks;

import dev.cbui.Cbui;
import dev.cbui.hud.Setting;
import java.lang.ref.WeakReference;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.inventory.GuiContainer;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/**
 * Screen Tweaks sizes: parts of the screen at a GUI scale of their own instead of the game's.
 * <p>
 * Container screens: when one is given the window's scaled size ({@code setWorldAndResolution}, on opening and on every
 * window resize) it gets the size of its own scale instead ({@code ScreenTweaksScreenMixin}). Vanilla turns raw mouse
 * events into GUI units with the screen's own width and height, so clicks, dragging and hover follow by themselves. While
 * the screen draws, the projection is the one of its scale and the mouse position is worked out with its size
 * ({@code ScreenTweaksRendererMixin}); the enchanting table's book viewport uses the same numbers
 * ({@code ScreenTweaksEnchantMixin}).
 * <p>
 * Bottom HUD: the hotbar with its items, the held item name, the jump and XP bars with the level and the health, food,
 * armour and air rows are drawn under a matrix that scales them about the bottom centre by own scale / game scale
 * ({@code ScreenTweaksHotbarMixin}). Anything hooked inside those draw calls is scaled along with them.
 */
public final class ScreenSizes {
  /** Choice value that follows the game's GUI scale. */
  public static final String GAME = "Game";
  /** Choices of a size row: Game, then vanilla's GUI scale values (Auto = largest that fits, then fixed scales). */
  public static final String[] SIZES = {GAME, "Auto", "1", "2", "3", "4", "5", "6"};

  /** Vanilla's smallest scaled window: a scale is only used while the window holds this many units. */
  private static final int MIN_W = 320, MIN_H = 240;

  /** The container screen laid out at its own scale, and that scale. */
  private static WeakReference<GuiScreen> sizedScreen = new WeakReference<GuiScreen>(null);
  private static int sizedFactor;
  /** Scale of the screen being drawn right now, 0 outside a sized draw. */
  private static int drawFactor;

  /** Game scale cache, keyed by what vanilla's ScaledResolution reads. */
  private static int cacheW = -1, cacheH = -1, cacheGui = -1, cacheFactor = 1;
  private static boolean cacheUnicode;

  private ScreenSizes() { }

  /** The GUI scale setting a size row stands for: -1 for Game, 0 for Auto, else the fixed scale. */
  static int scaleSetting(Setting.Choice choice) {
    return choice.choices().indexOf(choice.get()) - 1;
  }

  /** Vanilla's GUI scale factor for a window size and a GUI scale setting (0 = auto). */
  static int factor(int setting, int width, int height, boolean unicode) {
    int limit = setting <= 0 ? 1000 : setting;
    int f = 1;
    while (f < limit && width / (f + 1) >= MIN_W && height / (f + 1) >= MIN_H) f++;
    if (unicode && f % 2 != 0 && f != 1) f--;
    return f;
  }

  /** Window pixels to GUI units at a scale, rounded up the way vanilla does. */
  static int units(int pixels, int factor) {
    return (int) Math.ceil(pixels / (double) factor);
  }

  /** The game's own GUI scale factor right now. */
  private static int gameFactor(Minecraft mc) {
    int w = mc.displayWidth, h = mc.displayHeight, gui = mc.gameSettings.guiScale;
    boolean unicode = mc.isUnicode();
    if (w != cacheW || h != cacheH || gui != cacheGui || unicode != cacheUnicode) {
      cacheW = w;
      cacheH = h;
      cacheGui = gui;
      cacheUnicode = unicode;
      cacheFactor = Math.max(1, new ScaledResolution(mc, w, h).getScaleFactor());
    }
    return cacheFactor;
  }

  /**
   * How much a replay render at its own size grows the GUI (set by the replay mod for the render, which scales the
   * game's GUI the same way), so a fixed size keeps its share of the picture; 1 otherwise.
   */
  private static float renderRatio() {
    String r = System.getProperty("luka.render.guiRatio");
    if (r == null) return 1f;
    try {
      float v = Float.parseFloat(r);
      return v > 0 && v < 64 ? v : 1f;
    } catch (NumberFormatException e) {
      return 1f;
    }
  }

  /** The scale for a size setting, or 0 when it is Game or comes out the same as the game's scale. */
  private static int ownFactor(Minecraft mc, int setting) {
    if (setting < 0) return 0;
    if (setting > 0) setting = Math.max(1, Math.round(setting * renderRatio()));
    int f = factor(setting, mc.displayWidth, mc.displayHeight, mc.isUnicode());
    return f == gameFactor(mc) ? 0 : f;
  }

  // ---- container screens ----

  /**
   * A screen is being given a size. For a container given the window's scaled size while a container size is set, returns
   * the size to use instead and remembers the screen; otherwise returns null and the size passes unchanged. A screen
   * given its own sized dimensions again (the call this method asks for) keeps its record.
   */
  public static int[] containerSize(GuiScreen screen, int width, int height) {
    try {
      if (!(screen instanceof GuiContainer)) return null;
      Minecraft mc = Minecraft.getMinecraft();
      boolean recorded = sizedScreen.get() == screen;
      int f = ownFactor(mc, ScreenTweaksModule.containerScaleSetting());
      int gameFactor = gameFactor(mc);
      if (width == units(mc.displayWidth, gameFactor) && height == units(mc.displayHeight, gameFactor)) {
        if (f <= 0) {
          if (recorded) forget();
          return null;
        }
        sizedScreen = new WeakReference<GuiScreen>(screen);
        sizedFactor = f;
        return new int[] {units(mc.displayWidth, f), units(mc.displayHeight, f)};
      }
      if (recorded && (width != units(mc.displayWidth, sizedFactor) || height != units(mc.displayHeight, sizedFactor))) forget();
      return null;
    } catch (Throwable error) {
      Cbui.reportOnce("screen tweaks container size", error);
      return null;
    }
  }

  private static void forget() {
    sizedScreen = new WeakReference<GuiScreen>(null);
    sizedFactor = 0;
  }

  /**
   * Before the current screen draws. If it was laid out at its own scale for this window size, sets up the projection of
   * that scale and returns true; {@link #endScreen()} must follow. Otherwise returns false and nothing changed.
   */
  public static boolean beginScreen(GuiScreen screen) {
    try {
      int f = sizedFactor;
      if (f <= 0 || screen == null || sizedScreen.get() != screen) return false;
      Minecraft mc = Minecraft.getMinecraft();
      if (screen.width != units(mc.displayWidth, f) || screen.height != units(mc.displayHeight, f)) return false;
      projection(mc.displayWidth / (double) f, mc.displayHeight / (double) f);
      drawFactor = f;
      return true;
    } catch (Throwable error) {
      Cbui.reportOnce("screen tweaks container size", error);
      return false;
    }
  }

  /** After a sized screen drew: the game's own GUI projection again, as vanilla had set it up before the screen. */
  public static void endScreen() {
    drawFactor = 0;
    try {
      Minecraft mc = Minecraft.getMinecraft();
      ScaledResolution res = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
      projection(res.getScaledWidth_double(), res.getScaledHeight_double());
    } catch (Throwable error) {
      Cbui.reportOnce("screen tweaks container size", error);
    }
  }

  /** The 2D projection vanilla uses for its GUI, for a scaled window size; the modelview matrix is left alone. */
  private static void projection(double width, double height) {
    GL11.glMatrixMode(GL11.GL_PROJECTION);
    GL11.glLoadIdentity();
    GL11.glOrtho(0.0D, width, height, 0.0D, 1000.0D, 3000.0D);
    GL11.glMatrixMode(GL11.GL_MODELVIEW);
  }

  /** Cursor x in the units of a sized screen. */
  public static int mouseX(GuiScreen screen) {
    Minecraft mc = Minecraft.getMinecraft();
    return Mouse.getX() * screen.width / Math.max(1, mc.displayWidth);
  }

  /** Cursor y in the units of a sized screen (top down, like vanilla). */
  public static int mouseY(GuiScreen screen) {
    Minecraft mc = Minecraft.getMinecraft();
    return screen.height - Mouse.getY() * screen.height / Math.max(1, mc.displayHeight) - 1;
  }

  /** Scale factor a container reads from a fresh ScaledResolution while it draws (the enchanting book viewport). */
  public static int drawScale(int vanilla) {
    return drawFactor > 0 ? drawFactor : vanilla;
  }

  /** Scaled width a container reads from a fresh ScaledResolution while it draws. */
  public static int drawWidth(int vanilla) {
    int f = drawFactor;
    return f > 0 ? units(Minecraft.getMinecraft().displayWidth, f) : vanilla;
  }

  /** Scaled height a container reads from a fresh ScaledResolution while it draws. */
  public static int drawHeight(int vanilla) {
    int f = drawFactor;
    return f > 0 ? units(Minecraft.getMinecraft().displayHeight, f) : vanilla;
  }

  // ---- bottom HUD ----

  /**
   * Before a part of the bottom HUD draws, with the game's scaled window size. When the hotbar size differs from the game's
   * scale, pushes a matrix that scales about the bottom centre and returns true; {@link #endHud()} must follow.
   */
  public static boolean beginHud(int width, int height) {
    try {
      Minecraft mc = Minecraft.getMinecraft();
      int f = ownFactor(mc, ScreenTweaksModule.hotbarScaleSetting());
      if (f <= 0) return false;
      float k = f / (float) gameFactor(mc);
      float x = width / 2, y = height;
      GL11.glPushMatrix();
      GL11.glTranslatef(x, y, 0f);
      GL11.glScalef(k, k, 1f);
      GL11.glTranslatef(-x, -y, 0f);
      return true;
    } catch (Throwable error) {
      Cbui.reportOnce("screen tweaks hotbar size", error);
      return false;
    }
  }

  /** After a part of the bottom HUD drew under {@link #beginHud(int, int)}. */
  public static void endHud() {
    GL11.glPopMatrix();
  }

  /**
   * {@link #beginHud(int, int)} with the game's scaled window size, for draws that are not handed a ScaledResolution.
   */
  public static boolean beginHud() {
    Minecraft mc = Minecraft.getMinecraft();
    int f = gameFactor(mc);
    return beginHud(units(mc.displayWidth, f), units(mc.displayHeight, f));
  }
}
