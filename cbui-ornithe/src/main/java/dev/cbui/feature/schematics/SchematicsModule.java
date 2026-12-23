package dev.cbui.feature.schematics;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.ScreenCard;
import java.lang.reflect.Method;
import net.minecraft.client.gui.GuiScreen;

/**
 * The Schematics card. A jar of its own holds the feature, which players can leave out: then there is no card. The card's switch
 * shows or hides the building that stands in the world, and a press on the card opens the screen.
 */
public final class SchematicsModule extends FeatureModule implements ScreenCard {
  private static Method isOn, turn;
  private static Class<?> screen;

  static {
    try {
      Class<?> main = Class.forName("dev.schematics.Schematics");
      isOn = main.getMethod("on");
      turn = main.getMethod("on", boolean.class);
      screen = Class.forName("dev.schematics.gui.SchematicsScreen", false, SchematicsModule.class.getClassLoader());
    } catch (Throwable leftOut) {
      screen = null;
    }
  }

  public SchematicsModule() {
    super("Schematics", true);
  }

  @Override public String category() { return "VISUALS"; }

  @Override public String searchWords() { return "schematica litematica schematic hologram ghost blocks building blueprint build plan"; }

  @Override public boolean visible() { return screen != null && super.visible(); }

  @Override public boolean userEnabled() {
    if (screen == null) return false;
    try {
      return (Boolean) isOn.invoke(null);
    } catch (Throwable error) {
      Cbui.reportOnce("schematics switch", error);
      return false;
    }
  }

  @Override public void enabled(boolean value) {
    super.enabled(value);
    // the saved config sets every switch while the game starts; the mod keeps its own
    if (screen == null || mc.currentScreen == null && mc.theWorld == null) return;
    try {
      turn.invoke(null, value);
    } catch (Throwable error) {
      Cbui.reportOnce("schematics switch", error);
    }
  }

  @Override public GuiScreen open(GuiScreen parent) {
    if (mc.theWorld == null) return null; // a building needs a world to stand in
    try {
      return (GuiScreen) screen.getConstructor(GuiScreen.class).newInstance(parent);
    } catch (Throwable error) {
      Cbui.reportOnce("schematics screen", error);
      return null;
    }
  }
}
