package dev.cbui.input;

import dev.cbui.hud.Setting;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;

/**
 * A key of luka's in the game's own controls (heading "luka"), saved in options.txt like the others and also shown as a
 * row on a card. Call {@link #list} every tick: it adds the key once the game's settings exist.
 */
public final class GameKey implements Setting.Key.Binding {
  private final KeyBinding key;
  private final int first;
  private boolean listed;

  /** {@code first}: the key it gets when nothing is saved and no other control has it (0: none). */
  public GameKey(String name, int first) {
    key = new KeyBinding(name, 0, "luka");
    this.first = first;
  }

  @Override public int get() {
    return key.getKeyCode();
  }

  @Override public Object control() { return key; }

  @Override public void set(int code) {
    key.setKeyCode(code);
    KeyBinding.resetKeyBindingArrayAndHash();
    Minecraft mc = Minecraft.getMinecraft();
    if (listed && mc.gameSettings != null) mc.gameSettings.saveOptions();
  }

  /** Whether it was pressed since the last call. */
  public boolean pressed() {
    boolean pressed = false;
    while (key.isPressed()) pressed = true;
    return pressed;
  }

  public void list() throws java.io.IOException {
    Minecraft mc = Minecraft.getMinecraft();
    if (listed || mc.gameSettings == null) return;
    listed = true;
    String prefix = "key_" + key.getKeyDescription() + ":";
    boolean saved = false;
    File options = new File(mc.mcDataDir, "options.txt");
    if (options.isFile())
      for (String line : Files.readAllLines(options.toPath(), StandardCharsets.UTF_8)) {
        if (!line.startsWith(prefix)) continue;
        try {
          key.setKeyCode(Integer.parseInt(line.substring(prefix.length()).trim()));
          saved = true;
        } catch (NumberFormatException ignored) {
          // the first key below
        }
      }
    KeyBinding[] old = mc.gameSettings.keyBindings;
    if (!saved && first != 0) {
      boolean taken = false;
      for (KeyBinding k : old) if (k.getKeyCode() == first) taken = true;
      if (!taken) key.setKeyCode(first);
    }
    KeyBinding[] all = Arrays.copyOf(old, old.length + 1);
    all[old.length] = key;
    mc.gameSettings.keyBindings = all;
    KeyBinding.resetKeyBindingArrayAndHash();
  }
}
