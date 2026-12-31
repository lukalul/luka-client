package dev.cbui.feature.customweather;

import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import net.minecraft.entity.Entity;
import net.minecraft.util.MathHelper;

/**
 * Custom Weather: the rain or snow the player sees falling, on this screen only. Nothing is sent to the server and the world's
 * own weather is never changed; sky and light are told the chosen weather when "Sky and light too" is on. The drawing of the falling
 * columns is steered ({@code CustomWeatherMixin}): Clear draws none and also stops the ground splashes and the rain sound;
 * Rain and Snow draw with the Opacity row as strength and pick rain or snow whatever the biome's temperature says; the
 * Intensity row leaves out a fixed share of the falling columns. Deserts get it too.
 * Splashes and the rain sound in Rain mode still come from the server's real rain, their number scaled by Intensity.
 */
public final class CustomWeatherModule extends dev.cbui.feature.ambiance.AmbianceModule.Part implements Features.Synced {
  static final String CLEAR = "Clear";
  static final String RAIN = "Rain";
  static final String SNOW = "Snow";
  /** How far below the player's feet a column may start once it may pass through blocks (more than any weather range). */
  private static final int BELOW = 64;
  /**
   * How far above the viewer a left-out column's ground is put. The game draws a column from max(ground, eyes - range) to
   * max(ground, eyes + range) and skips it when both ends are equal, which a ground above eyes + range guarantees (the range
   * is 5 or 10 blocks, more with renderer options, never close to this).
   */
  private static final int ABOVE = 4096;

  private final Setting.Choice weather = add(Setting.tip(new Setting.Choice("Current Weather", CLEAR, CLEAR, RAIN, SNOW),
      "Only on your screen."));
  private final Setting.Toggle skyToo = add(new Setting.Toggle("Sky and light too", true,
      "The sky and the light follow this weather. Off: they follow the server."));
  private final Setting.Slider dark = Setting.showWhen(add(new Setting.Slider("Cloudy sky (%)", 100, 0, 100, 5,
      "How far the rain or snow greys the sky and dims the light. 100 is a full rain.")), () -> skyToo.get() && falling());
  private final Setting.Slider storm = Setting.showWhen(add(new Setting.Slider("Thunderstorm (%)", 0, 0, 100, 5,
      "Darker still, as in a thunderstorm.")), () -> skyToo.get() && falling());
  private final Setting.Toggle throughBlocks = add(new Setting.Toggle("Allow Through Blocks", false,
      "Rain and snow also fall under roofs and indoors."));
  private final Setting.Slider intensity = Setting.showWhen(add(new Setting.Slider("Intensity (%)", 100, 0, 100, 5,
      "How much rain or snow falls: fewer falling columns and fewer splashes. 100 is a full storm.")), this::falling);
  private final Setting.Slider opacity = Setting.showWhen(add(new Setting.Slider("Opacity (%)", 100, 0, 100, 5,
      "How solid the falling rain or snow looks. Lower is more see-through. 100 is the game's own look.")), this::falling);

  public CustomWeatherModule() { super("Custom Weather"); }

  /** Rain or Snow is chosen, so something falls and the Intensity and Opacity rows apply. */
  private boolean falling() { return !CLEAR.equals(weather.get()); }

  /**
   * Shader packs draw their own rain look (wetness, darker sky, puddles, snow cover) from the rain strength and the biome's
   * precipitation the renderer gives them. Every tick the card's choice is handed to luka's Vulkan renderer, so a pack
   * follows the card too: Clear = no rain, Rain / Snow = rain at the Opacity row with rain or snow as the biome's kind.
   * Card off: the world's own values. Nothing happens without the renderer.
   */
  @Override public void sync() {
    push();
  }

  /** The weather a replay clip asks for (0 clear, 1 rain, 2 snow), -1 for none: it goes before the card. */
  private static int replay = -1;

  /** From the replay mod, by name: the weather of the clip on screen. */
  public static void replay(int weather) {
    replay = weather;
    dev.cbui.config.AnimationOptions.replayWeather(weather > 0);
    push();
  }

  /** Whether something steers the weather: a replay clip or the card. */
  public static boolean steered() { return replay >= 0 || active() != null; }

  /** A replay clip wants rain or snow, whatever the rain and snow switch says. */
  public static boolean replayFalls() { return replay > 0; }

  /** Clear, Rain or Snow, null for the world's own. */
  private static String mode() {
    if (replay >= 0) return replay == 0 ? CLEAR : replay == 1 ? RAIN : SNOW;
    CustomWeatherModule module = active();
    return module == null ? null : module.weather.get();
  }

  /** The card while it also decides the sky and the light of this world; replay clips set the world's own weather. */
  private static CustomWeatherModule forSky(Object world) {
    if (replay >= 0 || world != net.minecraft.client.Minecraft.getMinecraft().theWorld) return null;
    CustomWeatherModule module = active();
    return module != null && module.skyToo.get() ? module : null;
  }

  /** The rain strength the world reports, which greys the sky and dims the light. */
  public static float worldRain(Object world, float real) {
    CustomWeatherModule module = forSky(world);
    return module == null ? real : module.falling() ? fraction(module.dark) : 0F;
  }

  /** The same for thunder. */
  public static float worldThunder(Object world, float real) {
    CustomWeatherModule module = forSky(world);
    return module == null ? real : module.falling() ? fraction(module.storm) : 0F;
  }

  /** Changes with every choice that changes which columns fall and how. */
  public static int look() {
    CustomWeatherModule module = replay >= 0 ? null : active();
    if (module == null) return replay;
    return module.weather.get().hashCode() * 31 + module.intensity.get().intValue() * 1009 + module.opacity.get().intValue() * 7 + (module.throughBlocks.get() ? 1 : 0);
  }

  private static float solidity() {
    CustomWeatherModule module = replay >= 0 ? null : active();
    return module == null ? 1F : fraction(module.opacity);
  }

  private static void push() {
    float rain = -1F;
    int precipitation = -1;
    String mode = mode();
    if (mode != null) {
      if (CLEAR.equals(mode)) rain = 0F;
      else {
        rain = solidity();
        precipitation = RAIN.equals(mode) ? 1 : 2;
      }
    }
    if (rain == sentRain && precipitation == sentPrecipitation) return;
    if (dev.cbui.render.VulkanApi.own()) dev.cbui.render.VulkanApi.call("overrideWeather", new Class<?>[] {float.class, int.class}, rain, precipitation);
    else try {
      if (overrideClass == null) overrideClass = Class.forName("yt.ren.astatine.shaderpack.WeatherOverride");
      overrideClass.getField("rain").setFloat(null, rain);
      overrideClass.getField("precipitation").setInt(null, precipitation);
    } catch (Throwable noRenderer) {
      // the Normal renderer, or a renderer without the hook
    }
    sentRain = rain;
    sentPrecipitation = precipitation;
  }

  private static Class<?> overrideClass;
  private static float sentRain = -1F;
  private static int sentPrecipitation = -1;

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

  /**
   * Strength the falling rain or snow is drawn with: none for Clear, Opacity for Rain and Snow, else the world's own. In
   * renderRainSnow this value only gates the drawing (above 0) and multiplies every column's alpha, so it is the opacity.
   */
  public static float drawnStrength(float real) {
    String mode = mode();
    return mode == null ? real : CLEAR.equals(mode) ? 0F : solidity();
  }

  /**
   * Alpha test cutoff while the rain and snow are drawn (the game uses 0.1). Scaled by the same Opacity as the alpha, so the
   * pixels kept are exactly the ones the game keeps at full opacity: lower Opacity fades the streaks instead of cutting them off.
   */
  public static float alphaCutoff(float cutoff) {
    String mode = mode();
    return mode == null || CLEAR.equals(mode) ? cutoff : cutoff * solidity();
  }

  /**
   * Rain strength the ground splashes are worked out from (addRainParticles, Rain only; Clear and Snow cancel it). The game
   * spawns 100 x strength squared splashes per tick, so the square root of Intensity scales their number by Intensity.
   */
  public static float splashStrength(float real) {
    CustomWeatherModule module = replay >= 0 ? null : active();
    if (module == null) return real;
    float share = fraction(module.intensity);
    return share >= 1F ? real : real * (float) Math.sqrt(share);
  }

  /**
   * False when the falling column at (x, z) is left out for Intensity. Each column gets a fixed pseudo-random number from
   * its coordinates, so the same columns stay away from frame to frame and while the player moves.
   */
  static boolean columnShown(CustomWeatherModule module, int x, int z) {
    float share = fraction(module.intensity);
    if (share >= 1F) return true;
    if (share <= 0F) return false;
    int h = x * 0x9E3779B1 ^ z * 0x85EBCA6B;
    h ^= h >>> 16;
    h *= 0x7FEB352D;
    h ^= h >>> 15;
    h *= 0x846CA68B;
    h ^= h >>> 16;
    return (h >>> 8) * (1F / (1 << 24)) < share;
  }

  private static float fraction(Setting.Slider percent) {
    return Math.max(0F, Math.min(1F, percent.get() / 100F));
  }

  /** Temperature a column is judged by (0.15 and above rains, below snows): forced for Rain and Snow. */
  public static float columnTemperature(float real) {
    String mode = mode();
    if (RAIN.equals(mode)) return 1F;
    if (SNOW.equals(mode)) return 0F;
    return real;
  }

  /**
   * Height the game takes as the top of the ground of the column at (x, z) (the highest block). A column left out for
   * Intensity gets a ground far above the viewer: the game then finds no height to fill and draws nothing there. With Allow
   * Through Blocks the column is let down below the player, so it is drawn indoors too; otherwise the game's own height.
   */
  public static int columnGround(int x, int real, int z, Entity viewer) {
    CustomWeatherModule module = replay >= 0 ? null : active();
    if (module == null || viewer == null) return real;
    if (!CLEAR.equals(module.weather.get()) && !columnShown(module, x, z)) return MathHelper.floor_double(viewer.posY) + ABOVE;
    if (!module.throughBlocks.get()) return real;
    return Math.min(real, MathHelper.floor_double(viewer.posY) - BELOW);
  }

  /** Whether a column's biome has rain or snow: with Rain or Snow chosen every biome does, deserts too. */
  public static boolean biomeFalls(boolean real) {
    String mode = mode();
    return real || RAIN.equals(mode) || SNOW.equals(mode);
  }

  /** True when the rain splashes on the ground and the rain sound must not happen (Clear and Snow). */
  public static boolean skipGroundRain() {
    String mode = mode();
    return mode != null && !RAIN.equals(mode);
  }
}
