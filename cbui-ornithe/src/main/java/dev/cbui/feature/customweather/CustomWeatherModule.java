package dev.cbui.feature.customweather;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import net.minecraft.entity.Entity;
import net.minecraft.util.MathHelper;

/**
 * Custom Weather: the rain or snow the player sees falling, on this screen only. Nothing is sent to the server and the world's
 * own weather is never changed: sky colour, light and thunder keep following the server. Only the drawing of the falling
 * columns is steered ({@code CustomWeatherMixin}): Clear draws none and also stops the ground splashes and the rain sound;
 * Rain and Snow draw at full strength and pick rain or snow whatever the biome's temperature says. Biomes without any
 * precipitation (deserts) stay dry. Splashes and the rain sound in Rain mode still come from the server's real rain.
 */
public final class CustomWeatherModule extends FeatureModule {
  static final String CLEAR = "Clear";
  static final String RAIN = "Rain";
  static final String SNOW = "Snow";
  /** How far below the player's feet a column may start once it may pass through blocks (more than any weather range). */
  private static final int BELOW = 64;

  private final Setting.Choice weather = add(Setting.tip(new Setting.Choice("Current Weather", CLEAR, CLEAR, RAIN, SNOW),
      "Only on your screen. Sky, light and thunder follow the server."));
  private final Setting.Toggle throughBlocks = add(new Setting.Toggle("Allow Through Blocks", false,
      "Rain and snow also fall under roofs and indoors."));

  public CustomWeatherModule() { super("Custom Weather", false); }

  @Override public String category() { return "VISUALS"; }

  @Override public String searchWords() { return "weather changer rain snow clear"; }

  /** The module when it exists and is switched on (and not blocked by the server), otherwise null. */
  public static CustomWeatherModule active() {
    try {
      CustomWeatherModule module = Features.get(CustomWeatherModule.class);
      return module != null && module.enabled() ? module : null;
    } catch (Throwable failure) {
      return null;
    }
  }

  /** Strength the falling rain or snow is drawn with: none for Clear, full for Rain and Snow, else the world's own. */
  public static float drawnStrength(float real) {
    CustomWeatherModule module = active();
    if (module == null) return real;
    return CLEAR.equals(module.weather.get()) ? 0F : 1F;
  }

  /** Temperature a column is judged by (0.15 and above rains, below snows): forced for Rain and Snow. */
  public static float columnTemperature(float real) {
    CustomWeatherModule module = active();
    if (module == null) return real;
    String mode = module.weather.get();
    if (RAIN.equals(mode)) return 1F;
    if (SNOW.equals(mode)) return 0F;
    return real;
  }

  /**
   * Height the game takes as the top of a column's ground (the highest block). With Allow Through Blocks the column is let
   * down below the player, so it is drawn indoors too; otherwise the game's own height.
   */
  public static int columnGround(int real, Entity viewer) {
    CustomWeatherModule module = active();
    if (module == null || !module.throughBlocks.get() || viewer == null) return real;
    return Math.min(real, MathHelper.floor_double(viewer.posY) - BELOW);
  }

  /** True when the rain splashes on the ground and the rain sound must not happen (Clear and Snow). */
  public static boolean skipGroundRain() {
    CustomWeatherModule module = active();
    return module != null && !RAIN.equals(module.weather.get());
  }
}
