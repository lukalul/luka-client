package dev.cbui.feature.teambase;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.ScreenCard;
import java.lang.reflect.Method;
import net.minecraft.client.gui.GuiScreen;

/** The Team Base card: chests and a building shared with a team. A jar of its own holds the feature; without it there is no card. */
public final class TeamBaseModule extends FeatureModule implements ScreenCard {
  private static Method isOn, turn;
  private static Class<?> screen;

  static {
    try {
      Class<?> main = Class.forName("dev.teamsync.TeamSync");
      isOn = main.getMethod("on");
      turn = main.getMethod("on", boolean.class);
      screen = Class.forName("dev.teamsync.gui.TeamScreen", false, TeamBaseModule.class.getClassLoader());
    } catch (Throwable leftOut) {
      screen = null;
    }
  }

  public TeamBaseModule() {
    super("Team Base", true);
  }

  public static boolean there() { return screen != null; }

  @Override public String category() { return "UTILITY"; }

  @Override public String searchWords() { return "chest search find item storage team faction shared schematic layers floors sync"; }

  @Override public boolean userEnabled() {
    try {
      return (Boolean) isOn.invoke(null);
    } catch (Throwable error) {
      Cbui.reportOnce("team base switch", error);
      return false;
    }
  }

  @Override public void enabled(boolean value) {
    super.enabled(value);
    // the saved config sets every switch while the game starts; the mod keeps its own
    if (mc.currentScreen == null && mc.theWorld == null) return;
    try {
      turn.invoke(null, value);
    } catch (Throwable error) {
      Cbui.reportOnce("team base switch", error);
    }
  }

  @Override public GuiScreen open(GuiScreen parent) {
    if (mc.theWorld == null) return null; // it is about the server the player is on
    try {
      return (GuiScreen) screen.getConstructor(GuiScreen.class).newInstance(parent);
    } catch (Throwable error) {
      Cbui.reportOnce("team base screen", error);
      return null;
    }
  }
}
