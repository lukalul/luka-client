package dev.cbui.feature;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Setting;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;

/**
 * A key that switches a module on and off in game (for example a bind that hides the chat, the
 * same for the scoreboard). Off hides what the module shows (Chat: the chat; Scoreboard: the server's sidebar), on brings
 * it back; the card's switch moves with it and is saved. Presses come from vanilla's KeyBinding.onTick (every key
 * pressed in game, never in menus; CpsKeyBindingMixin), not from a KeyBinding of its own, so it works even when another
 * key binding uses the same key (1.8.9/1.7.10 give a key code to one binding only). Not listed in Controls; its code is
 * kept in {@code config/cbui/<file>}.
 */
public final class ToggleKey {
  private static final List<ToggleKey> ALL = new ArrayList<>();

  private final AbstractHudModule module;
  private final String file, title;
  private int code;
  /** Presses seen since the last tick (render/input thread writes, client tick reads; both are the client thread). */
  private int presses;
  /** What a press does instead of switching the module on and off; only while the module is on. */
  private Runnable action;

  private ToggleKey(AbstractHudModule module, String file, String title) {
    this.module = module;
    this.file = file;
    this.title = title;
    this.code = load();
  }

  /** Ties the module's key row to a new toggle key; returns the row. */
  public static Setting.Key attach(AbstractHudModule module, Setting.Key row, String file, String title) {
    return attach(module, row, file, title, null);
  }

  /** A key that does {@code action} while the module is on. */
  public static Setting.Key action(AbstractHudModule module, Setting.Key row, String file, Runnable action) {
    return attach(module, row, file, "", action);
  }

  private static Setting.Key attach(AbstractHudModule module, Setting.Key row, String file, String title, Runnable action) {
    final ToggleKey toggle = new ToggleKey(module, file, title);
    toggle.action = action;
    synchronized (ALL) {
      ALL.add(toggle);
    }
    row.bind(new Setting.Key.Binding() {
      @Override public int get() { return toggle.code; }

      @Override public void set(int value) {
        if (toggle.code == value) return;
        toggle.code = value;
        toggle.presses = 0;
        toggle.save();
      }
    });
    return row;
  }

  /** A key pressed in game (CpsKeyBindingMixin, from KeyBinding.onTick). */
  public static void press(int keyCode) {
    if (keyCode == 0) return;
    synchronized (ALL) {
      for (int i = 0, n = ALL.size(); i < n; i++) {
        ToggleKey k = ALL.get(i);
        if (k.code == keyCode) k.presses++;
      }
    }
  }

  /** Every client tick (Features.syncAll), whether or not the modules are on. */
  public static void tickAll() {
    synchronized (ALL) {
      for (int i = 0, n = ALL.size(); i < n; i++) {
        try {
          ALL.get(i).tick();
        } catch (Throwable error) {
          dev.cbui.Cbui.reportOnce("toggle key", error);
        }
      }
    }
  }

  private void tick() {
    Minecraft mc = Minecraft.getMinecraft();
    int n = presses;
    presses = 0;
    // an even number of presses in one tick cancels out
    if (n % 2 == 0 || code == 0 || mc.thePlayer == null || mc.currentScreen != null) return;
    if (action != null) {
      if (module.enabled()) action.run();
      return;
    }
    module.enabled(!module.userEnabled());
    if (dev.cbui.Cbui.config() != null && dev.cbui.Cbui.hud() != null) dev.cbui.Cbui.config().save(dev.cbui.Cbui.hud());
    try {
      if (mc.ingameGUI != null) mc.ingameGUI.setRecordPlaying(module.name() + ": " + (module.userEnabled() ? "shown" : "hidden"), false);
    } catch (Throwable ignored) { }
  }

  private File codeFile() {
    return new File(Minecraft.getMinecraft().mcDataDir, "config/cbui/" + file);
  }

  private int load() {
    try {
      File f = codeFile();
      if (f.isFile()) return Integer.parseInt(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim());
    } catch (Throwable ignored) { }
    return 0;
  }

  private void save() {
    try {
      File f = codeFile();
      if (!f.getParentFile().isDirectory()) f.getParentFile().mkdirs();
      Files.write(f.toPath(), Integer.toString(code).getBytes(StandardCharsets.UTF_8));
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("toggle key " + file, error);
    }
  }
}
