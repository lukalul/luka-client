package dev.cbui.feature.instantreplay;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Keyboard;

/**
 * Instant replay: while the card is on, SubFrame keeps the last moments of the world you are in, and the
 * key saves them as a replay clip ({@code subframe/clip-<time>.sfr}, listed under Replays like any recording, ready to
 * watch or render). The recording itself is SubFrame's ({@code dev.subframe.SubFrameMod.instantReplay / saveClip},
 * reached by reflection, so luka works without SubFrame too). Like the No Glint key, the key is not listed in Controls;
 * its code is kept in {@code config/cbui/instant-replay-key.txt} (F9 until changed).
 */
public final class InstantReplayModule extends FeatureModule implements Features.Synced {
  private static final String[] LENGTHS = {"30 s", "1 min", "1:30", "2 min", "3 min"};
  private static final int[] SECONDS = {30, 60, 90, 120, 180};

  public final Setting.Choice length = add(Setting.tip(new Setting.Choice("Clip length", "1:30", LENGTHS),
      "How much of the last moments a clip keeps"));
  private final Setting.Key keyRow = grouped("Key", add(new Setting.Key("Save clip key", 0,
      "Click, then press a key; pressing it in game saves the last moments as a replay clip. Escape clears it")));

  private int code;
  private KeyBinding key;
  private Method push, save;
  private boolean noSubFrame;

  public InstantReplayModule() {
    super("Instant Replay", true);
    code = loadCode();
    keyRow.bind(new Setting.Key.Binding() {
      @Override public int get() { return code; }

      @Override public void set(int value) {
        if (code == value) return;
        code = value;
        if (key != null) {
          key.setKeyCode(value);
          KeyBinding.resetKeyBindingArrayAndHash();
        }
        saveCode();
      }
    });
  }

  @Override public String category() { return "UTILITY"; }

  /** Found in the menu search by what players call this elsewhere; never shown. */
  @Override public String searchWords() { return "shadowplay shadow play clip clips clipping record recording highlight save last"; }

  /** The card is only useful with SubFrame (the replay mod) in the game. */
  @Override public boolean visible() { return hooks(); }

  private boolean hooks() {
    if (push != null) return true;
    if (noSubFrame) return false;
    try {
      Class<?> mod = Class.forName("dev.subframe.SubFrameMod");
      push = mod.getMethod("instantReplay", boolean.class, int.class);
      save = mod.getMethod("saveClip");
      return true;
    } catch (Throwable missing) {
      noSubFrame = true;
      return false;
    }
  }

  private int seconds() {
    String v = length.get();
    for (int i = 0; i < LENGTHS.length; i++) if (LENGTHS[i].equals(v)) return SECONDS[i];
    return 90;
  }

  /** Every client tick, also while the card is off: tells SubFrame whether to keep the last moments, and the key. */
  @Override
  public void sync() {
    if (!hooks()) return;
    try {
      push.invoke(null, enabled(), seconds());
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("instant replay", error);
    }
    if (key == null) {
      if (mc.gameSettings == null) return;
      key = new KeyBinding("Save instant replay clip", code, "luka");
      KeyBinding.resetKeyBindingArrayAndHash();
    }
    boolean pressed = false;
    while (key.isPressed()) pressed = true;
    if (!pressed || code == 0 || mc.thePlayer == null) return;
    try {
      save.invoke(null);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("instant replay clip", error);
    }
  }

  private File codeFile() {
    return new File(mc.mcDataDir, "config/cbui/instant-replay-key.txt");
  }

  private int loadCode() {
    try {
      File file = codeFile();
      if (file.isFile()) return Integer.parseInt(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim());
    } catch (Throwable ignored) { }
    return Keyboard.KEY_F9;
  }

  private void saveCode() {
    try {
      File file = codeFile();
      if (!file.getParentFile().isDirectory()) file.getParentFile().mkdirs();
      Files.write(file.toPath(), Integer.toString(code).getBytes(StandardCharsets.UTF_8));
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("instant replay key", error);
    }
  }
}
