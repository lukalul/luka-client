package dev.cbui.gui.onyx;

import java.util.Arrays;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.KeyBinding;

/** A light for a moment around one option of the game's own pages, so a search result is seen at once where it lives. */
public final class ShowOption {
  /** How long the light stays. */
  static final int MS = 3000;

  /** The game's scrolling lists: where a row is, and moving there. */
  public interface Rows {
    void cbui$to(int index);
    /** Left, top, width and height of the row, or null while it is scrolled away. */
    int[] cbui$row(int index);
  }

  private static GuiScreen screen;
  private static int id;
  private static GuiButton button;
  private static KeyBinding key;
  private static Rows rows;
  private static int row;
  /** How far the names of the keys stand out of the list on the left. */
  private static int names;
  private static long since;

  private ShowOption() { }

  private static void begin(GuiScreen on) {
    screen = on;
    id = -1;
    button = null;
    key = null;
    rows = null;
    since = System.currentTimeMillis();
  }

  /** Opens the page and lights the button with this number (the game numbers them by option). */
  static void button(GuiScreen page, int number) {
    begin(page);
    id = number;
    Minecraft.getMinecraft().displayGuiScreen(page);
  }

  /** Lights a button of a page that is open. */
  public static void button(GuiScreen page, GuiButton one) {
    begin(page);
    button = one;
  }

  /** Opens the controls at this key. */
  static void key(GuiScreen page, KeyBinding wanted) {
    begin(page);
    key = wanted;
    Minecraft.getMinecraft().displayGuiScreen(page);
  }

  /** The list of keys was built for a page: when it is the wanted one, it starts at the wanted key. */
  public static void list(GuiScreen page, Rows list) {
    if (page != screen || key == null || !lit()) return;
    // the list is the sorted keys with a heading before each category
    KeyBinding[] keys = Minecraft.getMinecraft().gameSettings.keyBindings.clone();
    Arrays.sort(keys);
    String category = null;
    int at = 0;
    names = 0;
    for (KeyBinding one : keys) names = Math.max(names, Minecraft.getMinecraft().fontRendererObj.getStringWidth(I18n.format(one.getKeyDescription())) - 86);
    for (KeyBinding one : keys) {
      if (!one.getKeyCategory().equals(category)) {
        category = one.getKeyCategory();
        at++;
      }
      if (one == key) {
        rows = list;
        row = at;
        list.cbui$to(at);
        return;
      }
      at++;
    }
  }

  private static boolean lit() {
    return System.currentTimeMillis() - since < MS;
  }

  /** After a screen drew its buttons. */
  public static void draw(GuiScreen now, List<?> buttons) {
    if (screen == null) return;
    if (!lit() || Minecraft.getMinecraft().currentScreen != screen) {
      screen = null;
      button = null;
      key = null;
      rows = null;
      return;
    }
    if (now != screen) return;
    float glow = Math.min(1, (1 - (System.currentTimeMillis() - since) / (float) MS) * 3);
    if (rows != null) {
      int[] at = rows.cbui$row(row);
      if (at != null) GameSkin.mark(at[0] - names, at[1], at[2] + names, at[3], glow);
      return;
    }
    for (Object one : buttons) {
      GuiButton b = (GuiButton) one;
      if (b.visible && (b == button || button == null && id >= 0 && b.id == id)) GameSkin.mark(b.xPosition - 1, b.yPosition - 1, b.getButtonWidth() + 2, 22, glow);
    }
  }
}
