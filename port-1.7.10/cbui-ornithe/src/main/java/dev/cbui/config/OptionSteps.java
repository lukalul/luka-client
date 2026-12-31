package dev.cbui.config;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.GameSettings$Options;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * The game's own Sensitivity and FOV sliders. A slider is 142 GUI pixels wide and moved one of them at a time, so of the 200
 * sensitivity values about every third (48% for one) could not be picked: it follows the real mouse position in whole
 * percents now, and the left and right arrow keys move the slider under the mouse by one. FOV goes up to {@link #MAX_FOV}.
 */
public final class OptionSteps {
  public static final float MAX_FOV = 150;
  /** The widest view that is drawn: sprinting and speed widen it further, and at 180 degrees the picture turns inside out. */
  public static final float WIDEST = 170;

  private static long nextStep;
  private static int heldKey;

  private OptionSteps() {}

  public static void install() {
    try {
      GameSettings$Options.FOV.setValueMax(MAX_FOV);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("fov limit", error);
    }
  }

  /** The value for the place the mouse is at on a slider that starts at {@code x} and is {@code width} wide. */
  public static float dragged(GameSettings$Options option, float value, int x, int width) {
    if (option != GameSettings$Options.SENSITIVITY) return value;
    Minecraft mc = Minecraft.getMinecraft();
    GuiScreen screen = mc.currentScreen;
    if (screen == null || mc.displayWidth <= 0) return value;
    float mouse = Mouse.getX() * (float) screen.width / mc.displayWidth;
    return percent(shown(value, mouse - (x + 4), width - 8));
  }

  /** The percent for a mouse {@code along} a track; a menu drawn at another size has its own positions, and those count then. */
  static int shown(float value, float along, int track) {
    float theirs = value * track, fine = Math.max(0, Math.min(track, along));
    return Math.round((Math.abs(fine - theirs) <= 1.01f ? fine : theirs) / track * 200);
  }

  /** The sensitivity the game shows as this many percent; it cuts the decimals off, so a value just below shows one less. */
  public static float percent(int shown) {
    int wanted = Math.max(0, Math.min(200, shown));
    float value = wanted / 200f;
    return (int) (value * 200f) < wanted ? Math.nextUp(value) : value;
  }

  /** An arrow key over a slider: its new value, or NaN when nothing is pressed. A held key repeats. */
  public static float stepped(GameSettings$Options option, boolean over) {
    boolean sensitivity = option == GameSettings$Options.SENSITIVITY;
    if (!over || !sensitivity && option != GameSettings$Options.FOV) return Float.NaN;
    int key = Keyboard.isKeyDown(Keyboard.KEY_LEFT) ? Keyboard.KEY_LEFT : Keyboard.isKeyDown(Keyboard.KEY_RIGHT) ? Keyboard.KEY_RIGHT : 0;
    long now = System.currentTimeMillis();
    boolean fresh = key != heldKey;
    heldKey = key;
    if (key == 0 || !fresh && now < nextStep) return Float.NaN;
    nextStep = now + (fresh ? 400 : 50);
    int by = key == Keyboard.KEY_LEFT ? -1 : 1;
    GameSettings game = Minecraft.getMinecraft().gameSettings;
    if (sensitivity) return percent((int) (game.mouseSensitivity * 200f) + by);
    return Math.max(30, Math.min(MAX_FOV, Math.round(game.fovSetting) + by));
  }
}
