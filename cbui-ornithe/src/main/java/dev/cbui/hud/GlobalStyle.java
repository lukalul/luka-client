package dev.cbui.hud;

import java.util.ArrayList;
import java.util.List;

/**
 * "Global style": one set of look settings that is applied to every HUD module at once. The settings
 * here are copies, seeded from the first module that has each one; changing a copy writes the value to
 * every module's setting of the same name and type.
 */
public final class GlobalStyle {
  private static final String[] NAMES = {
    "Background", "Background color", "Corner radius", "Padding", "Border", "Border color", "Border width", "Chroma border",
    "Text color", "Chroma text", "Chroma style", "Chroma speed", "Minecraft font", "Brackets"
  };

  @SuppressWarnings("unchecked")
  public static List<Setting<?>> build(List<AbstractHudModule> modules) {
    List<Setting<?>> out = new ArrayList<>();
    for (String name : NAMES) {
      Setting<?> source = null;
      for (AbstractHudModule m : modules) {
        for (Setting<?> s : m.settings()) if (s.name().equals(name)) { source = s; break; }
        if (source != null) break;
      }
      if (source == null) continue;
      Setting<?> copy = copyOf(source);
      if (copy != null) {
        // seeded with the value most modules share, not the first module's (2026-12-03, UI review: changing only
        // Keystrokes, the first module, changed the STYLE row and the menu's own colour)
        Object common = value(name, modules);
        if (common != null && common.getClass() == copy.get().getClass()) ((Setting<Object>) copy).set(common);
        copy.setGroup(source.group());
        out.add(copy);
      }
    }
    return out;
  }

  @SuppressWarnings("unchecked")
  private static Setting<?> copyOf(Setting<?> s) {
    if (s instanceof Setting.Toggle) {
      Setting.Toggle c = new Setting.Toggle(s.name(), (Boolean) s.defaultValue(), s.tooltip());
      c.set((Boolean) s.get());
      return c;
    }
    if (s instanceof Setting.Slider) {
      Setting.Slider o = (Setting.Slider) s;
      Setting.Slider c = new Setting.Slider(o.name(), o.defaultValue(), o.min(), o.max(), o.step(), o.tooltip());
      c.set(o.get());
      return c;
    }
    if (s instanceof Setting.Color) {
      Setting.Color c = new Setting.Color(s.name(), (Integer) s.defaultValue(), s.tooltip());
      c.set((Integer) s.get());
      return c;
    }
    if (s instanceof Setting.Choice) {
      Setting.Choice o = (Setting.Choice) s;
      Setting.Choice c = Setting.tip(new Setting.Choice(o.name(), o.defaultValue(), o.choices().toArray(new String[0])), o.tooltip());
      c.set(o.get());
      return c;
    }
    return null;
  }

  /** Writes a changed global setting to every module that has a setting of the same name and kind. */
  @SuppressWarnings("unchecked")
  public static void apply(Setting<?> global, List<AbstractHudModule> modules) {
    for (AbstractHudModule m : modules) {
      String name = nameIn(m, global.name());
      for (Setting<?> s : m.settings())
        if ((s.name().equals(name) || s.name().equals(global.name()) && Boolean.FALSE.equals(global.get())) && s.getClass() == global.getClass())
          ((Setting<Object>) s).set(global.get());
    }
  }

  /**
   * What a style row is called on a module: the background of Keystrokes is the one of its keys and that of Mouse Movement its
   * pad, not the box behind them. "Background" off still takes that box away too.
   */
  public static String nameIn(AbstractHudModule module, String name) {
    if (!name.equals("Background")) return name;
    return module.name().equals("Keystrokes") ? "Key background" : module.name().equals("Mouse Movement") ? "Pad background" : name;
  }

  /** The client-wide value of a style row: the value most HUD boxes that have it share (ties: the earlier one), or null. */
  public static Object value(String name, List<AbstractHudModule> modules) {
    java.util.Map<Object, Integer> counts = new java.util.LinkedHashMap<>();
    for (AbstractHudModule m : modules) {
      if (!m.hasHud()) continue;
      String own = nameIn(m, name);
      for (Setting<?> s : m.settings())
        if (s.name().equals(own)) { counts.merge(s.get(), 1, Integer::sum); break; }
    }
    Object best = null;
    int bestCount = 0;
    for (java.util.Map.Entry<Object, Integer> e : counts.entrySet())
      if (e.getValue() > bestCount) { best = e.getKey(); bestCount = e.getValue(); }
    return best;
  }

  private GlobalStyle() {}
}
