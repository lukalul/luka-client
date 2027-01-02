package dev.cbui.feature.packmaker;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.ScreenCard;
import java.lang.reflect.Method;
import net.minecraft.client.gui.GuiScreen;

/**
 * The Pack Maker's place in the menu. FastPacks holds the feature itself (the screen and the mix that stays on above the
 * chosen packs). It has no card: the menu lists it at the left, beside its own pages; without FastPacks it is not there.
 */
public final class PackMakerModule extends FeatureModule implements ScreenCard {
  private static final String SCREEN = "dev.fastpacks.gui.PackMakerScreen";
  private static Method isOn, turn;
  private static Class<?> screen;

  static {
    try {
      Class<?> mix = Class.forName("dev.fastpacks.LiveMix");
      isOn = mix.getMethod("on");
      turn = mix.getMethod("on", boolean.class);
      screen = Class.forName(SCREEN, false, PackMakerModule.class.getClassLoader());
    } catch (Throwable missing) {
      screen = null; // no FastPacks, or an older one
    }
  }

  public PackMakerModule() {
    super("Pack Maker", false);
  }

  @Override public String category() { return "VISUALS"; }

  @Override public String searchWords() { return "texture resource pack mixer creator swords hearts blocks sky skies water lava crosshair hotbar"; }

  /** Never among the cards. */
  @Override public boolean visible() { return false; }

  /** Whether there is a Pack Maker to open. */
  public static boolean there() { return screen != null; }

  @Override public boolean userEnabled() {
    if (screen == null) return false;
    try {
      return (Boolean) isOn.invoke(null);
    } catch (Throwable error) {
      Cbui.reportOnce("pack maker switch", error);
      return false;
    }
  }

  @Override public void enabled(boolean value) {
    super.enabled(value);
    // the saved config sets every switch while the game starts; the mix keeps its own, and changing it there would load the packs twice
    if (screen == null || mc.currentScreen == null && mc.theWorld == null) return;
    try {
      turn.invoke(null, value);
    } catch (Throwable error) {
      Cbui.reportOnce("pack maker switch", error);
    }
  }

  @Override public GuiScreen open(GuiScreen parent) {
    try {
      return (GuiScreen) screen.getConstructor(GuiScreen.class).newInstance(parent);
    } catch (Throwable error) {
      Cbui.reportOnce("pack maker screen", error);
      return null;
    }
  }
}
