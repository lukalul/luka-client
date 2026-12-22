package dev.cbui.feature.screentweaks;

import dev.cbui.Cbui;
import java.lang.ref.WeakReference;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.inventory.GuiContainer;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.GL11;

/**
 * Screen Tweaks sizes: parts of the screen at a GUI scale of their own instead of the game's. Text at a
 * scale that is not a whole number goes through {@link SmoothText}.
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
  /** A size row's range: a share of the game's GUI size, 1 = the same as the game. */
  public static final float SMALLEST = 0.1f, LARGEST = 3f, STEP = 0.05f;

  /** What a size was saved as before the sizes became sliders: Game, Auto or a GUI scale. */
  static final String GAME = "Game";
  static final String[] OLD_SIZES = {GAME, "Auto", "1", "2", "3", "4", "5", "6"};

  /** Vanilla's smallest scaled window: a scale is only used while the window holds this many units. */
  private static final int MIN_W = 320, MIN_H = 240;
  /** What the bottom HUD needs: the hotbar is 182 wide, the held item name starts 59 above the edge. */
  private static final int HUD_W = 190, HUD_H = 120;

  /** The container screen laid out at its own scale, and that scale. */
  private static WeakReference<GuiScreen> sizedScreen = new WeakReference<GuiScreen>(null);
  private static float sizedFactor;
  /** Scale of the screen being drawn right now, 0 outside a sized draw. */
  private static float drawFactor;

  /** Game scale cache, keyed by what vanilla's ScaledResolution reads. */
  private static int cacheW = -1, cacheH = -1, cacheGui = -1, cacheFactor = 1;
  private static boolean cacheUnicode;

  private ScreenSizes() { }

  /** The slider value that comes out like an old saved size does with the game's GUI scale now. */
  static float fromOld(String old) {
    Minecraft mc = Minecraft.getMinecraft();
    int setting = java.util.Arrays.asList(OLD_SIZES).indexOf(old) - 1;
    if (setting < 0) return 1f;
    return factor(setting, mc.displayWidth, mc.displayHeight, mc.isUnicode()) / (float) gameFactor(mc);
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
  static int units(int pixels, float factor) {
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
   * Screen pixels per GUI unit for a size, or 0 when it comes out the same as the game's. The slider position nearest to a
   * whole number of pixels gives exactly that number, so the sizes that are sharp by themselves can be picked. A size is
   * lowered to where the window still holds this many units.
   */
  private static float ownFactor(Minecraft mc, float size, float minWidth, float minHeight) {
    int game = gameFactor(mc);
    if (Math.abs(size - 1f) < STEP / 2) return 0f;
    float f = snap(size * game, game);
    f = Math.min(f, Math.max(game, Math.min(mc.displayWidth / minWidth, mc.displayHeight / minHeight)));
    return f == game ? 0f : f;
  }

  static float snap(float f, int game) {
    int whole = Math.round(f);
    return whole >= 1 && Math.abs(f - whole) <= STEP / 2 * game + 1e-3f ? whole : f;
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
      float f = ownFactor(mc, ScreenTweaksModule.containerSize(), MIN_W, MIN_H);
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
      float f = sizedFactor;
      if (f <= 0 || screen == null || sizedScreen.get() != screen) return false;
      Minecraft mc = Minecraft.getMinecraft();
      if (screen.width != units(mc.displayWidth, f) || screen.height != units(mc.displayHeight, f)) return false;
      projection(mc.displayWidth / (double) f, mc.displayHeight / (double) f);
      drawFactor = f;
      SmoothText.begin(f);
      return true;
    } catch (Throwable error) {
      Cbui.reportOnce("screen tweaks container size", error);
      return false;
    }
  }

  /** After a sized screen drew: the game's own GUI projection again, as vanilla had set it up before the screen. */
  public static void endScreen() {
    drawFactor = 0;
    SmoothText.end();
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

  /** Scale factor the enchanting table reads for its book's viewport: 1 while a sized screen draws ({@link #book}). */
  public static int drawScale(int vanilla) {
    return drawFactor > 0 ? 1 : vanilla;
  }

  /** Scaled width a container reads from a fresh ScaledResolution while it draws. */
  public static int drawWidth(int vanilla) {
    float f = drawFactor;
    return f > 0 ? units(Minecraft.getMinecraft().displayWidth, f) : vanilla;
  }

  /** Scaled height a container reads from a fresh ScaledResolution while it draws. */
  public static int drawHeight(int vanilla) {
    float f = drawFactor;
    return f > 0 ? units(Minecraft.getMinecraft().displayHeight, f) : vanilla;
  }

  /** One value of the book's viewport (320 x 240 units), worked out in GUI units, in window pixels. */
  public static int book(int value, int width, int height) {
    float f = drawFactor;
    return f > 0 && width == 320 && height == 240 ? Math.round(value * f) : value;
  }

  // ---- bottom HUD ----

  /**
   * Before a part of the bottom HUD draws, with the game's scaled window size. When the hotbar size differs from the game's
   * scale, pushes a matrix that scales about the bottom centre and returns true; {@link #endHud()} must follow.
   */
  public static boolean beginHud(int width, int height) {
    try {
      Minecraft mc = Minecraft.getMinecraft();
      float f = ownFactor(mc, ScreenTweaksModule.hotbarSize(), HUD_W, HUD_H);
      if (f <= 0) return false;
      int game = gameFactor(mc);
      float k = f / (float) game;
      // the exact bottom edge: the scaled height is rounded up, and a small HUD would sink below the window by it
      float x = width / 2, y = Math.min(height, mc.displayHeight / (float) game);
      GL11.glPushMatrix();
      GL11.glTranslatef(x, y, 0f);
      GL11.glScalef(k, k, 1f);
      GL11.glTranslatef(-x, -y, 0f);
      SmoothText.begin(f);
      return true;
    } catch (Throwable error) {
      Cbui.reportOnce("screen tweaks hotbar size", error);
      return false;
    }
  }

  /** After a part of the bottom HUD drew under {@link #beginHud(int, int)}. */
  public static void endHud() {
    SmoothText.end();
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
