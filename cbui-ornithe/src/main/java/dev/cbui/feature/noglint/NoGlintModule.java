package dev.cbui.feature.noglint;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import dev.cbui.input.GameKey;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Turns the enchantment shine off. Every enchanted item is otherwise drawn twice (the item, then the moving shine over it),
 * so in fights full of enchanted armour and swords this saves a lot of drawing. The hooks are the Glint distance ones
 * ({@link dev.cbui.render.GlintDistance#skip()}).
 *
 * <p>A key on the card and in Controls switches it on and off (shine hidden / shown), also while the card is off.
 */
public final class NoGlintModule extends FeatureModule implements Features.Synced {
  private static volatile NoGlintModule instance;

  public final Setting.Toggle hand = add(new Setting.Toggle("Hand and inventory", true,
      "No shine on the item in your hand, the hotbar and items in menus"));
  public final Setting.Toggle world = add(new Setting.Toggle("Players, armour and dropped items", true,
      "Everything else in the world. This is the part that saves FPS"));
  private final Setting.Key keyRow = grouped("Key", add(new Setting.Key("Glint toggle key", 0,
      "")));

  private final GameKey key = new GameKey("Toggle enchant glint", oldCode());

  public NoGlintModule() {
    super("No Glint", false);
    instance = this;
    keyRow.bind(key);
  }

  @Override public String category() { return "VISUALS"; }

  /** The module when it is on, else null. */
  public static NoGlintModule active() {
    NoGlintModule m = instance;
    return m != null && m.enabled() ? m : null;
  }

  /** Every client tick, also while the card is off: the toggle key. Key presses only count outside menus. */
  @Override
  public void sync() {
    try {
      key.list();
    } catch (java.io.IOException error) {
      dev.cbui.Cbui.reportOnce("glint key", error);
    }
    if (!key.pressed() || mc.thePlayer == null) return;
    enabled(!userEnabled());
    try {
      if (dev.cbui.Cbui.config() != null && dev.cbui.Cbui.hud() != null) dev.cbui.Cbui.config().save(dev.cbui.Cbui.hud());
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("glint key save", error);
    }
    try {
      if (mc.ingameGUI != null) mc.ingameGUI.setRecordPlaying("Enchant glint: " + (userEnabled() ? "hidden" : "shown"), false);
    } catch (Throwable ignored) { }
  }

  /** The key as it was kept until 3.4, in a file of its own. */
  private static int oldCode() {
    try {
      File file = new File(net.minecraft.client.Minecraft.getMinecraft().mcDataDir, "config/cbui/glint-key.txt");
      if (file.isFile()) return Integer.parseInt(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim());
    } catch (Throwable ignored) { }
    return 0;
  }
}
