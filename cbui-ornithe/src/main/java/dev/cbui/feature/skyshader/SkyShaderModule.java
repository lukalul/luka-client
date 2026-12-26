package dev.cbui.feature.skyshader;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;

/**
 * The moving sky of the custom sky mod (dev.customsky.ShaderSky): nebula, aurora or galaxy. No card, only rows on Video
 * Settings > Quality with the Vulkan renderer. The mod reads the values from system properties, a few times a second.
 */
public final class SkyShaderModule extends FeatureModule implements Features.Synced {
  private static final boolean THERE = FabricLoader.getInstance().isModLoaded("customsky") && FabricLoader.getInstance().isModLoaded("astatine");
  private static final String[] COLOURS = {"Auto", "Violet", "Blue", "Cyan", "Green", "Gold", "Red", "Pink", "White"};
  private static final String[] HEX = {"auto", "7A4DFF", "2F7BFF", "18C8E0", "33FF99", "FFB030", "FF3B40", "FF5AC8", "C8D0FF"};

  private final Setting.Choice look = add(Setting.tip(new Setting.Choice("Shader sky", "Off", "Off", "Nebula", "Aurora", "Galaxy"),
      "A moving sky in place of the game's own, in the overworld and the End. Painted ahead of time, so it costs very little FPS. A shader pack brings its own sky"));
  private final Setting.Choice colour = add(Setting.tip(new Setting.Choice("Shader sky colour", "Auto", COLOURS),
      "The main colour of the shader sky. Auto: violet for Nebula and Galaxy, green for Aurora"));
  private final Setting.Slider speed = add(new Setting.Slider("Shader sky speed", 100, 0, 400, 25, "How fast the shader sky moves. 0 keeps it still"));
  private final Setting.Slider size = add(new Setting.Slider("Shader sky size", 100, 50, 200, 10, "How big the clouds and lights of the shader sky are"));
  private final Setting.Toggle night = add(new Setting.Toggle("Shader sky only at night", false, "The game's own sky by day, the shader sky fades in at dusk"));

  private String sent = "";

  public SkyShaderModule() { super("Shader Sky", true); }

  @Override public String category() { return "VISUALS"; }

  @Override public boolean visible() { return false; }

  /** Hands the values over when they changed. */
  @Override public void sync() {
    if (!THERE) return;
    String color = HEX[Math.max(0, Arrays.asList(COLOURS).indexOf(colour.get()))];
    int pace = Math.round(speed.get()), scale = Math.round(size.get());
    String now = look.get() + color + pace + '/' + scale + night.get();
    if (now.equals(sent)) return;
    sent = now;
    System.setProperty("luka.skyShader.color", color);
    System.setProperty("luka.skyShader.speed", Integer.toString(pace));
    System.setProperty("luka.skyShader.size", Integer.toString(scale));
    System.setProperty("luka.skyShader.when", night.get() ? "night" : "always");
    System.setProperty("luka.skyShader", look.get().toLowerCase(java.util.Locale.ROOT));
  }

  private List<Setting<?>> rows() { return Arrays.<Setting<?>>asList(look, colour, speed, size, night); }

  /** Copies of the settings for Video Settings > Quality, written back by {@link #applyVideoRow}. */
  public static List<Setting<?>> videoRows() {
    SkyShaderModule module = Features.get(SkyShaderModule.class);
    if (!THERE || module == null) return Collections.emptyList();
    List<Setting<?>> out = new ArrayList<>();
    Setting.Choice look = Setting.tip(new Setting.Choice(module.look.name(), "Off", module.look.choices().toArray(new String[0])), module.look.tooltip());
    look.set(module.look.get());
    out.add(look);
    Setting.Choice colour = Setting.tip(new Setting.Choice(module.colour.name(), "Auto", COLOURS), module.colour.tooltip());
    colour.set(module.colour.get());
    out.add(colour);
    Setting.Slider speed = new Setting.Slider(module.speed.name(), 100, 0, 400, 25, module.speed.tooltip());
    speed.set(module.speed.get());
    out.add(speed);
    Setting.Slider size = new Setting.Slider(module.size.name(), 100, 50, 200, 10, module.size.tooltip());
    size.set(module.size.get());
    out.add(size);
    Setting.Toggle night = new Setting.Toggle(module.night.name(), false, module.night.tooltip());
    night.set(module.night.get());
    out.add(night);
    return out;
  }

  /** True when the row is one of the rows above; applies it if so. */
  public static boolean applyVideoRow(Setting<?> row) {
    SkyShaderModule module = Features.get(SkyShaderModule.class);
    if (module == null) return false;
    for (Setting<?> own : module.rows()) {
      if (!own.name().equals(row.name())) continue;
      if (own instanceof Setting.Choice) ((Setting.Choice) own).set(String.valueOf(row.get()));
      else if (own instanceof Setting.Slider) ((Setting.Slider) own).set((Float) row.get());
      else ((Setting.Toggle) own).set((Boolean) row.get());
      module.sync();
      return true;
    }
    return false;
  }
}
