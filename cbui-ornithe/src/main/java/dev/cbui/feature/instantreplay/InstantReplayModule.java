package dev.cbui.feature.instantreplay;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Keyboard;

/**
 * Instant replay: while the card is on, SubFrame keeps the last moments of the world you are in, and the
 * key saves them as a replay clip ({@code subframe/clip-<time>.sfr}, listed under Replays like any recording, ready to
 * watch or render). The recording itself is SubFrame's ({@code dev.subframe.SubFrameMod.instantReplay / saveClip},
 * reached by reflection, so luka works without SubFrame too). The key "Save instant replay clip" is listed in Controls
 * under luka (default F9) and saved in options.txt like the game's keys. A key changed before that was kept in
 * {@code config/cbui/instant-replay-key.txt}; it is still read once as the starting key and kept up to date.
 */
public final class InstantReplayModule extends FeatureModule implements Features.Synced {
  private static final String[] LENGTHS = {"30 s", "1 min", "1:30", "2 min", "3 min"};
  private static final int[] SECONDS = {30, 60, 90, 120, 180};

  public final Setting.Choice length = add(Setting.tip(new Setting.Choice("Clip length", "1:30", LENGTHS),
      ""));
  private final Setting.Key keyRow = grouped("Key", add(new Setting.Key("Save clip key", 0,
      "")));
  private final Setting.Toggle desktop = grouped("Sound", Setting.showWhen(add(new Setting.Toggle("Record desktop sound", false,
      "Other programs (Discord, music) as their own track in replays and clips, not the game's own sound")), () -> this.audio));
  private final Setting.Choice mic = grouped("Sound", Setting.showWhen(add(Setting.tip(new Setting.Choice("Microphone", "Off",
      "Off", "System default"), "A microphone as its own track in replays and clips; click to pick one")), () -> this.audio));

  private static final String KEY_NAME = "Save instant replay clip";

  /** The key code before the key is in Controls (from the old file, else F9); afterwards the binding holds it. */
  private int code;
  private KeyBinding key;
  private boolean keyFailed;
  private Method push, save;
  private boolean noSubFrame;
  /** SubFrame's sound settings (it saves them); the card's rows follow them and pass changes on. */
  private Method getDesktop, setDesktop, micList, getMic, setMic;
  private boolean audio;
  private Boolean desktopApplied;
  private String micApplied;
  private int micListAge;

  public InstantReplayModule() {
    super("Instant Replay", true);
    code = loadCode();
    keyRow.bind(new Setting.Key.Binding() {
      @Override public int get() { return key != null ? key.getKeyCode() : code; }

      @Override public Object control() { return key; }

      @Override public void set(int value) {
        if (get() == value) return;
        code = value;
        if (key != null) {
          key.setKeyCode(value);
          KeyBinding.resetKeyBindingArrayAndHash();
          if (mc.gameSettings != null) mc.gameSettings.saveOptions();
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
      try {
        getDesktop = mod.getMethod("recordDesktop");
        setDesktop = mod.getMethod("recordDesktop", boolean.class);
        micList = mod.getMethod("micChoices");
        getMic = mod.getMethod("micChoice");
        setMic = mod.getMethod("micChoice", String.class);
        audio = (Boolean) mod.getMethod("audioSupported").invoke(null);
      } catch (Throwable older) {
        audio = false;
      }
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
    syncSound();
    if (key == null && !listKey()) return;
    boolean pressed = false;
    while (key.isPressed()) pressed = true;
    if (!pressed || key.getKeyCode() == 0 || mc.thePlayer == null) return;
    try {
      save.invoke(null);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("instant replay clip", error);
    }
  }

  /**
   * The sound rows: SubFrame holds and saves the values. A row the player changed is passed on; otherwise the row
   * shows SubFrame's value (the first time, and when SubFrame refused, e.g. a microphone that is not plugged in).
   */
  private void syncSound() {
    if (!audio) return;
    try {
      boolean theirs = (Boolean) getDesktop.invoke(null);
      if (desktopApplied != null && desktop.get() != desktopApplied.booleanValue()) setDesktop.invoke(null, desktop.get());
      else if (desktop.get() != theirs) desktop.set(theirs);
      desktopApplied = desktop.get();
      if (micApplied == null || --micListAge <= 0) {
        mic.choices((String[]) micList.invoke(null));
        micListAge = 40;
      }
      if (micApplied != null && !mic.get().equals(micApplied)) setMic.invoke(null, mic.get());
      else {
        String chosen = (String) getMic.invoke(null);
        if (!mic.get().equals(chosen)) {
          if (!mic.choices().contains(chosen)) mic.choices((String[]) micList.invoke(null));
          mic.set(chosen);
        }
      }
      micApplied = mic.get();
    } catch (Throwable error) {
      audio = false;
      dev.cbui.Cbui.reportOnce("instant replay sound", error);
    }
  }

  /**
   * Adds the key to the game's keys so Controls lists it (category luka, reset gives F9). Its code comes from
   * options.txt when the game saved it there, else from the old key file (the key the player set before), else F9.
   */
  private boolean listKey() {
    if (keyFailed || mc.gameSettings == null) return false;
    try {
      KeyBinding made = new KeyBinding(KEY_NAME, Keyboard.KEY_F9, "luka");
      made.setKeyCode(code);
      File options = new File(mc.mcDataDir, "options.txt");
      if (options.isFile()) {
        Integer saved = dev.cbui.config.CardRenames.savedKeyCode(
            Files.readAllLines(options.toPath(), StandardCharsets.UTF_8), made.getKeyDescription());
        if (saved != null) made.setKeyCode(saved);
      }
      KeyBinding[] old = mc.gameSettings.keyBindings;
      KeyBinding[] all = Arrays.copyOf(old, old.length + 1);
      all[old.length] = made;
      mc.gameSettings.keyBindings = all;
      KeyBinding.resetKeyBindingArrayAndHash();
      key = made;
      return true;
    } catch (Throwable error) {
      keyFailed = true;
      dev.cbui.Cbui.reportOnce("instant replay key", error);
      return false;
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
