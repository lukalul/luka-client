package dev.cbui.gui.onyx;

import net.minecraft.client.gui.GuiScreen;
import org.lwjgl.input.Keyboard;

/**
 * The number box beside a slider. It always looks like a box, so it is clear that the number can be typed. A click (or a
 * double click) opens it with the number selected: typing replaces it, Enter or a click elsewhere keeps it, Esc puts the
 * old value back, Up and Down go one step (with Shift ten), Tab goes to the next box.
 */
final class ValueBox {
  static final float W = 58, H = 28;
  /** What a key did: nothing for the owner to do, or what it should do now. */
  enum Did { TYPED, DONE, CANCEL, NEXT, PREVIOUS, UP, DOWN }

  private static final int WRONG = 0xFFFF6B6B, MOST = 9;
  private String text = "", first = "";
  private boolean all;
  private float min, max;

  void open(String value, float min, float max) {
    text = first = value;
    this.min = min;
    this.max = max;
    all = true;
  }

  /** The number changed from outside (Up and Down); it stays selected. */
  void show(String value) {
    text = value;
    all = true;
  }

  /** Whether there is a new number to keep. */
  boolean changed() {
    return !text.equals(first) && !Float.isNaN(value());
  }

  /** The typed number, NaN while it is none. */
  float value() {
    try {
      return Float.parseFloat(text.replace(',', '.'));
    } catch (NumberFormatException notYet) {
      return Float.NaN;
    }
  }

  /** The number is outside the slider's range (it becomes the nearest end when kept). */
  boolean outside() {
    float v = value();
    return v < min || v > max;
  }

  Did key(char c, int key) {
    boolean ctrl = GuiScreen.isCtrlKeyDown();
    switch (key) {
      case Keyboard.KEY_RETURN: case Keyboard.KEY_NUMPADENTER: return Did.DONE;
      case Keyboard.KEY_ESCAPE: return Did.CANCEL;
      case Keyboard.KEY_TAB: return GuiScreen.isShiftKeyDown() ? Did.PREVIOUS : Did.NEXT;
      case Keyboard.KEY_UP: return Did.UP;
      case Keyboard.KEY_DOWN: return Did.DOWN;
      case Keyboard.KEY_BACK: case Keyboard.KEY_DELETE:
        text = all || text.isEmpty() ? "" : text.substring(0, text.length() - 1);
        all = false;
        return Did.TYPED;
      default:
    }
    if (ctrl && key == Keyboard.KEY_A) all = !text.isEmpty();
    else if (ctrl && key == Keyboard.KEY_C) GuiScreen.setClipboardString(text);
    else if (ctrl && key == Keyboard.KEY_V) add(GuiScreen.getClipboardString());
    else if (!ctrl) add(String.valueOf(c));
    return Did.TYPED;
  }

  private void add(String typed) {
    if (typed == null) return;
    for (int i = 0; i < typed.length(); i++) {
      char c = typed.charAt(i);
      boolean point = c == '.' || c == ',';
      if (!(c >= '0' && c <= '9' || point || c == '-' && min < 0)) continue;
      if (all) { text = ""; all = false; }
      if (text.length() >= MOST || point && (text.contains(".") || text.contains(",")) || c == '-' && !text.isEmpty()) continue;
      text += c;
    }
  }

  /** The box while it is typed in. */
  void draw(Onyx.Theme th, float x, float y, float w, boolean blink) {
    int edge = outside() ? WRONG : Onyx.fade(th.accent, 0.9f);
    Onyx.round(x, y, w, H, 8, th.field);
    Onyx.outline(x, y, w, H, 8, 1.4f, edge);
    float size = 13.5f, tw = Onyx.width(text, size, false), ty = y + (H - size * 1.17f) / 2;
    float tx = tw > w - 12 ? x + w - 6 - tw : x + (w - tw) / 2;
    Onyx.clip(x + 3, y, w - 6, H);
    if (all) Onyx.round(tx - 3, ty - 1, tw + 6, size * 1.17f + 2, 3, Onyx.fade(th.accent, 0.45f));
    Onyx.text(text, tx, ty, size, false, outside() ? WRONG : th.text);
    if (blink && !all) Onyx.rect(tx + tw + 1, ty, 1, size * 1.17f, th.text);
    Onyx.unclip();
  }

  /** The lowest and highest number under the ends of the slider, while its box is open. */
  void range(Onyx.Theme th, float x, float y, float w, String low, String high) {
    float v = value();
    Onyx.text(low, x, y, 10.5f, false, v < min ? WRONG : th.muted);
    Onyx.right(high, x + w, y, 10.5f, false, v > max ? WRONG : th.muted);
  }

  /** The box at rest. */
  static void rest(Onyx.Theme th, float x, float y, float w, String text, boolean hover) {
    Onyx.round(x, y, w, H, 8, hover ? th.selected : th.field);
    Onyx.outline(x, y, w, H, 8, 1, hover ? Onyx.fade(th.accent, 0.6f) : th.line);
    float size = 13.5f;
    while (size > 9 && Onyx.width(text, size, false) > w - 8) size -= 0.5f;
    Onyx.centred(text, x + w / 2, Onyx.middle(y + H / 2, size), size, false, th.text);
  }
}
