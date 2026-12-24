package dev.cbui.feature.snaplook;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;

/**
 * Card "Snaplook": a key that jumps the camera to third person (behind or in front) and back. Held: the view switches while
 * the key is down. Toggle: one press switches, the next press switches back. The view from before is put back only if it is
 * still the one this card set, so pressing F5 in between is kept. The key is a normal key binding saved in options.txt.
 */
public final class SnapLookModule extends FeatureModule implements Features.Synced {
  static final String BEHIND = "Behind you", FRONT = "In front of you";
  static final String HELD = "Hold", TOGGLE = "Toggle";

  private final KeyBinding key = new KeyBinding("Snaplook", 0, "luka");
  private final Setting.Choice view = add(Setting.tip(new Setting.Choice("View", BEHIND, BEHIND, FRONT),
      "Which third person view the key shows"));
  private final Setting.Choice keyStyle = add(Setting.tip(new Setting.Choice("Key behaviour", HELD, HELD, TOGGLE),
      "Hold: only while the key is down. Toggle: press once to switch, again to switch back"));
  private final Setting.Key keyRow = add(new Setting.Key("Snaplook key", 0, ""));
  private boolean keyListed;

  private boolean snapped;
  private boolean waitForRelease;
  private int viewBefore, viewSet;

  public SnapLookModule() {
    super("Snaplook", true);
    keyRow.bind(new Setting.Key.Binding() {
      @Override public Object control() { return key; }

      @Override public int get() {
        return key.getKeyCode();
      }

      @Override public void set(int code) {
        key.setKeyCode(code);
        KeyBinding.resetKeyBindingArrayAndHash();
        if (keyListed && mc.gameSettings != null) mc.gameSettings.saveOptions();
      }
    });
  }

  @Override
  public String category() {
    return "UTILITY";
  }

  @Override
  public String searchWords() {
    return "snaplook snap look third person perspective behind front f5 view key hold";
  }

  @Override
  public void enabled(boolean value) {
    super.enabled(value);
    if (!value && snapped) end();
  }

  @Override
  public void sync() {
    try {
      listKey();
      if (!enabled() || mc.thePlayer == null || mc.theWorld == null || mc.gameSettings == null) {
        if (snapped) end();
        while (key.isPressed()) { /* presses made while off are dropped */ }
        return;
      }
      boolean down = key.isKeyDown();
      int presses = 0;
      while (key.isPressed()) presses++;
      if (snapped && mc.gameSettings.thirdPersonView != viewSet) {
        // the view was changed some other way (F5): leave it and stop; a held key must be let go before it snaps again
        snapped = false;
        waitForRelease = down;
        return;
      }
      if (waitForRelease) {
        if (down) return;
        waitForRelease = false;
      }
      if (TOGGLE.equals(keyStyle.get())) {
        for (int i = 0; i < presses; i++) {
          if (snapped) end();
          else begin();
        }
      } else if (down && !snapped) {
        begin();
      } else if (!down && snapped) {
        end();
      }
    } catch (Throwable error) {
      Cbui.reportOnce("snaplook tick", error);
    }
  }

  private void begin() {
    GameSettings settings = mc.gameSettings;
    viewBefore = settings.thirdPersonView;
    viewSet = FRONT.equals(view.get()) ? 2 : 1;
    settings.thirdPersonView = viewSet;
    snapped = true;
  }

  private void end() {
    snapped = false;
    GameSettings settings = mc.gameSettings;
    if (settings != null && settings.thirdPersonView == viewSet) settings.thirdPersonView = viewBefore;
  }

  /** Adds the key to the controls list once, reading its saved code from options.txt first. */
  private void listKey() throws Exception {
    if (keyListed || mc.gameSettings == null) return;
    keyListed = true;
    File options = new File(mc.mcDataDir, "options.txt");
    String prefix = "key_" + key.getKeyDescription() + ":";
    if (options.isFile()) {
      for (String line : Files.readAllLines(options.toPath(), StandardCharsets.UTF_8)) {
        if (!line.startsWith(prefix)) continue;
        try {
          key.setKeyCode(Integer.parseInt(line.substring(prefix.length()).trim()));
        } catch (NumberFormatException ignored) {
          // keep the key unbound
        }
      }
    }
    KeyBinding[] old = mc.gameSettings.keyBindings;
    KeyBinding[] all = Arrays.copyOf(old, old.length + 1);
    all[old.length] = key;
    mc.gameSettings.keyBindings = all;
    KeyBinding.resetKeyBindingArrayAndHash();
  }
}
