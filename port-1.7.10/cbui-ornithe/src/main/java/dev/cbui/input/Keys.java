package dev.cbui.input;

import java.util.List;
import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Keys the way the player sees them. The game hands a key to one control only, so any other control on it is dead; here the
 * controls of mods get it too. And a few keys (extra ones of some keyboards) have no number of their own: as in the game's
 * own Controls those are known by what they type, as 256 + the character.
 */
public final class Keys {
  private static final int TYPED = 256;
  /** The other name of a key without a number: one renderer sends what it types as an event of its own. */
  private static final int NONE = -1;
  /** The key without a number that is down, or 0: when it is let go the game does not say which one it was. */
  private static int odd;

  private Keys() {}

  /** Whether the key or mouse button (-100 + button) is down right now. */
  public static boolean down(int code) {
    if (code == 0) return false;
    if (code >= TYPED) return code == odd || !narrow && far(code);
    try {
      return code < 0 ? Mouse.isButtonDown(code + 100) : Keyboard.isKeyDown(code);
    } catch (Throwable notReady) {
      return false;
    }
  }

  /** One renderer numbers a few extra keys past the usual end; the game's own keyboard knows none there. */
  private static boolean narrow;

  private static boolean far(int code) {
    try {
      return Keyboard.isKeyDown(code);
    } catch (Throwable none) {
      narrow = true;
      return false;
    }
  }

  /** Holds or lets go this control only: by the number of its key the game would find whichever was listed last. */
  public static void hold(KeyBinding key, boolean down) {
    if ((Object) key instanceof Control) ((Control) (Object) key).cbui$down(down);
    else KeyBinding.setKeyBindState(key.getKeyCode(), down);
  }

  private static boolean matching;

  /** Tells every control on a key what the keyboard says about it now, without a press. */
  public static void match(int code, boolean down) {
    matching = true;
    try {
      KeyBinding.setKeyBindState(code, down);
    } finally {
      matching = false;
    }
  }

  /** The code to keep for a key pressed in a screen. */
  public static int typed(char c, int key) {
    return key != 0 && key != NONE ? key : c > ' ' && c != 127 ? TYPED + Character.toLowerCase(c) : 0;
  }

  /** What a code of a key without a number is called, or null for the others. */
  public static String name(int code) {
    if (code < TYPED) return null;
    try {
      String known = narrow ? null : Keyboard.getKeyName(code);
      if (known != null && !known.isEmpty()) return known;
    } catch (Throwable none) {
      // the game's own keyboard
    }
    return String.valueOf((char) (code - TYPED)).toUpperCase(java.util.Locale.ROOT);
  }

  private static boolean numbered() {
    int key = Keyboard.getEventKey();
    return key != 0 && key != NONE;
  }

  /** The code of what the game was told, or 0: some versions say 0 for a key without a number, others tell capitals apart. */
  public static int code(int told) {
    if (told != 0 && told != NONE && (told < TYPED || told == Keyboard.getEventKey())) return told;
    return !numbered() ? typed(Keyboard.getEventCharacter(), 0) : 0;
  }

  /** Whether a code past the usual end is a real number of the keyboard in use, not a character. */
  private static boolean named(int code) {
    try {
      String known = narrow ? null : Keyboard.getKeyName(code);
      return known != null && !known.isEmpty();
    } catch (Throwable none) {
      return false; // the game's own keyboard
    }
  }

  /**
   * Controls taken over from a game where this key had no number were saved by what it types (the number row of some
   * layouts on Linux). Here the key has one, so they would be dead: they get the number, unless something is on it.
   */
  public static void settle(int told, List<KeyBinding> all) {
    if (told <= 0 || told >= TYPED || Keyboard.getEventKey() != told || !Keyboard.getEventKeyState()) return;
    int typed = typed(Keyboard.getEventCharacter(), 0);
    if (typed == 0) return;
    boolean found = false;
    for (int i = 0, n = all.size(); i < n; i++) {
      int code = ((Control) all.get(i)).cbui$code();
      if (code == told) return;
      found |= code == typed;
    }
    if (!found || named(typed)) return;
    for (int i = 0, n = all.size(); i < n; i++) if (((Control) all.get(i)).cbui$code() == typed) all.get(i).setKeyCode(told);
    KeyBinding.resetKeyBindingArrayAndHash();
    net.minecraft.client.Minecraft.getMinecraft().gameSettings.saveOptions();
  }

  /** The code of a key pressed in an inventory: the game says 0 there for a key without a number. */
  public static int inScreen(int told) {
    if (told != 0 && told != NONE) settle(told, java.util.Arrays.asList(net.minecraft.client.Minecraft.getMinecraft().gameSettings.keyBindings));
    if (told != 0 && told != NONE || !Keyboard.getEventKeyState() || numbered()) return told;
    int typed = typed(Keyboard.getEventCharacter(), 0);
    return typed != 0 ? typed : told;
  }

  /** Whether this comes from the keyboard or the mouse, not from a mod that holds a control down. */
  private static boolean real(int code, boolean down) {
    if (code < 0) return Mouse.getEventButton() == code + 100 && Mouse.getEventButtonState() == down;
    return code >= TYPED || Keyboard.getEventKey() == code && Keyboard.getEventKeyState() == down;
  }

  public interface Control {
    int cbui$code();
    void cbui$press();
    void cbui$down(boolean down);
  }

  private static boolean mods(KeyBinding k) {
    return !k.getKeyDescription().startsWith("key.");
  }

  /** A press the game hands to {@code first} only. */
  public static void pressed(int told, KeyBinding first, List<KeyBinding> all) {
    int code = code(told);
    if (code != 0) others(code, code == told ? first : null, all, true, false);
  }

  /** A key that goes down or up, told to {@code first} only. */
  public static void state(int told, boolean down, KeyBinding first, List<KeyBinding> all) {
    int code = code(told);
    boolean typed = (told == 0 || told == NONE || told >= TYPED) && !numbered();
    if (!down && typed && odd != 0) {
      code = odd;
      odd = 0;
    }
    if (code == 0 || !matching && !real(code, down)) return;
    if (down && typed) odd = code;
    others(code, code == told ? first : null, all, false, down);
  }

  /** Every control of a mod on this key, and the game's own one when a mod's took its place. */
  private static void others(int code, KeyBinding first, List<KeyBinding> all, boolean press, boolean down) {
    KeyBinding own = null;
    for (int i = 0, n = all.size(); i < n; i++) {
      KeyBinding k = all.get(i);
      if (k == first || ((Control) k).cbui$code() != code) continue;
      if (mods(k)) tell(k, press, down);
      else own = k;
    }
    if (own != null && (first == null || mods(first))) tell(own, press, down);
  }

  private static void tell(KeyBinding k, boolean press, boolean down) {
    if (press) ((Control) k).cbui$press();
    else ((Control) k).cbui$down(down);
  }
}
