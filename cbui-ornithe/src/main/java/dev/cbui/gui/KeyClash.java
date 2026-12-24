package dev.cbui.gui;

import dev.cbui.Cbui;
import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.Setting;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.settings.KeyBinding;

/** What else uses the key of a key row: the game's controls (mods' too) and luka's own keys of cards that are on. */
public final class KeyClash {
  private KeyClash() {}

  /** The other uses, the first by name ("Toggle Perspective", "Sneak +2"), or null when the key is free or not set. */
  public static String with(Setting.Key row) {
    int code = row.code();
    if (code == 0) return null;
    Set<String> names = new LinkedHashSet<String>();
    Object own = row.control();
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.gameSettings != null)
      for (KeyBinding b : mc.gameSettings.keyBindings) if (b != own && b.getKeyCode() == code) names.add(I18n.format(b.getKeyDescription()));
    if (Cbui.hud() != null)
      for (AbstractHudModule m : Cbui.hud().modules()) {
        if (!m.userEnabled()) continue;
        for (Setting<?> s : m.settings()) {
          if (s == row || !(s instanceof Setting.Key)) continue;
          Setting.Key k = (Setting.Key) s;
          // a control of the game is counted above; one key may show several boxes
          if (k.code() != code || k.control() != null || AbstractHudModule.isHold(k) && AbstractHudModule.isHold(row)) continue;
          names.add(AbstractHudModule.isHold(k) ? m.name() + " (hold)" : k.name().contains(m.name()) ? k.name() : m.name() + ": " + k.name());
        }
      }
    if (names.isEmpty()) return null;
    String first = names.iterator().next();
    return names.size() == 1 ? first : first + " +" + (names.size() - 1);
  }
}
