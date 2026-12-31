package dev.cbui.feature.fogcontrol;

import dev.cbui.config.GlobalOptions;
import dev.cbui.feature.Features;
import dev.cbui.feature.viewoverlays.ViewOverlaysModule;
import dev.cbui.hud.Setting;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.potion.Potion;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;

/**
 * Fog Control: how thick or how far away the distance fog is, how thick the fog under water is, and the distance fog's colour. Applied where the game
 * sets up its fog each frame ({@code AnimationsFogMixin} for distances and density, {@code FogControlColourMixin} for the
 * colour), so both renderers and Video Settings' Fog start / Fog end rows see the result. A slider at 1 leaves the game's fog
 * alone; lava and blindness fog are never changed; nothing changes while the matching Video Settings fog switch is off.
 */
public final class FogControlModule extends dev.cbui.feature.ambiance.AmbianceModule.Part {
  /** Upper bound of Fog distance in blocks. */
  private static final float MAX_DISTANCE = 1000F;
  /** Fog end used for a distance of 0: start and end must differ for linear fog, and it must stay above 0 (0 means off). */
  private static final float MIN_FOG_END = 0.01F;
  private final Setting.Toggle skyOn = add(new Setting.Toggle("Own sky colour", false, "Still darker at night and in the rain."));
  private final Setting.Color sky = Setting.showWhen(add(new Setting.Color("Sky colour", 0xFF6FA8FF, "")), skyOn::get);
  private final Setting.Slider waterDensity = add(new Setting.Slider("Water fog density", 1, 0, 1.8f, 0.05f,
      "0 is clear water. 1 is the game's own."));
  private final Setting.Toggle customDistance = add(new Setting.Toggle("Custom fog distance", false,
      "Choose how far away the fog is, on the Vulkan and the normal renderer. Off: the renderer's own fog."));
  /** Step 1 so a typed distance is kept as typed (the slider rounds every value to its step). */
  private final Setting.Slider distanceBlocks = Setting.showWhen(add(new Setting.Slider("Fog distance (blocks)", 96, 0, MAX_DISTANCE, 1,
      "The fog is thickest this many blocks away and starts at three quarters of it. Click the name to type any distance "
          + "from 0 to 1000.")), () -> customDistance.get());
  private final Setting.Slider distanceDensity = Setting.showWhen(add(new Setting.Slider("Render distance fog density", 1, 0, 1.95f, 0.05f,
      "Above 1 the fog comes closer. 0 removes it. 1 is the game's own.")), () -> !customDistance.get());
  private final Setting.Toggle colourOn = add(new Setting.Toggle("Render distance fog colour", false, ""));
  private final Setting.Color colour = Setting.showWhen(add(new Setting.Color("Fog colour", 0xFFB8D4FF, "")), colourOn::get);

  /** Reused by {@link #fogColour}: the colour handed to the game, read before the next call. */
  private final float[] rgb = new float[3];

  public FogControlModule() { super("Fog Control"); }

  @Override public String category() { return "VISUALS"; }

  @Override public String searchWords() { return "fog customizer distance water haze colour color"; }

  /** The sky's colour in the client world: the chosen one, darker by night and in the rain as the game's own. */
  public static net.minecraft.util.Vec3 skyColour(World world, net.minecraft.util.Vec3 real, float partialTicks) {
    if (world != net.minecraft.client.Minecraft.getMinecraft().theWorld || world.provider.getHasNoSky()) return real;
    FogControlModule module = active();
    if (module == null || !module.skyOn.get()) return real;
    float light = MathHelper.cos(world.getCelestialAngle(partialTicks) * (float) Math.PI * 2F) * 2F + 0.5F;
    light = Math.max(0F, Math.min(1F, light)) * (1F - world.getRainStrength(partialTicks) * 0.5F) * (1F - world.getThunderStrength(partialTicks) * 0.5F);
    int argb = module.sky.get();
    return new net.minecraft.util.Vec3(((argb >> 16) & 0xFF) / 255.0 * light, ((argb >> 8) & 0xFF) / 255.0 * light, (argb & 0xFF) / 255.0 * light);
  }

  /** The module when it exists and is switched on (and not blocked by the server), otherwise null. */
  public static FogControlModule active() {
    try {
      FogControlModule module = Features.get(FogControlModule.class);
      return module != null && module.enabled() ? module : null;
    } catch (Throwable failure) {
      return null;
    }
  }

  private static boolean neutral(float value) { return Math.abs(value - 1F) < 1e-3F; }

  /**
   * What distance fog's start and end are multiplied by: 2 - s (at least 0.01), 5 at exactly 0, 1 when the card is off, the
   * slider is at 1 or Video Settings' Distance fog is off.
   */
  public static float distanceFactor() {
    FogControlModule module = active();
    if (module == null || !GlobalOptions.animationEnabled("terrain_fog")) return 1F;
    float s = module.distanceDensity.get();
    if (neutral(s)) return 1F;
    if (s < 1e-3F) return 5F;
    return Math.max(0.01F, 2F - s);
  }

  /**
   * Custom fog distance in blocks (where the fog is thickest), or 0 when the card or its switch is off. Replaces the renderer's
   * own distance fog, the density slider and Video Settings' Fog start / Fog end, and also applies while Video Settings'
   * Distance fog is off (the player asked for this fog).
   */
  public static float customDistance() {
    FogControlModule module = active();
    if (module == null || !module.customDistance.get()) return 0F;
    return Math.max(MIN_FOG_END, Math.min(MAX_DISTANCE, module.distanceBlocks.get()));
  }

  /** What the game's water fog density is multiplied by: 1 when the card is off or Fog in water and lava is off. */
  public static float waterFactor() {
    FogControlModule module = active();
    if (module == null || !GlobalOptions.animationEnabled("fluid_fog")) return 1F;
    float s = module.waterDensity.get();
    return neutral(s) ? 1F : Math.max(0F, s);
  }

  /** The water fog density the game itself sets for this viewer (1.8.9: 0.01 with water breathing, else less with Respiration). */
  public static float vanillaWaterDensity(Entity viewer) {
    if (viewer instanceof EntityLivingBase && ((EntityLivingBase) viewer).isPotionActive(Potion.waterBreathing)) return 0.01F;
    return 0.1F - EnchantmentHelper.getRespiration(viewer) * 0.03F;
  }

  /**
   * The distance fog colour to use this frame, or null to keep the game's: the chosen colour dimmed by the time of day, only
   * in open air (not in water, lava, a cloud or while blind) and only while Video Settings' Distance fog is on.
   */
  public static float[] fogColour(World world, Entity viewer, float partialTicks, boolean inCloud) {
    FogControlModule module = active();
    if (module == null || !module.colourOn.get() || inCloud || world == null || viewer == null) return null;
    if (!GlobalOptions.animationEnabled("terrain_fog")) return null;
    if (viewer instanceof EntityLivingBase && ((EntityLivingBase) viewer).isPotionActive(Potion.blindness)) return null;
    Block block = ViewOverlaysModule.fogBlock(ActiveRenderInfo.getBlockAtEntityViewpoint(world, viewer, partialTicks));
    if (block != null) {
      Material material = block.getMaterial();
      if (material == Material.water || material == Material.lava) return null;
    }
    float dim = 1F;
    if (!world.provider.getHasNoSky()) {
      float light = MathHelper.cos(world.getCelestialAngle(partialTicks) * (float) Math.PI * 2F) * 2F + 0.5F;
      light = Math.max(0F, Math.min(1F, light));
      dim = light * 0.94F + 0.06F;
    }
    int argb = module.colour.get();
    module.rgb[0] = ((argb >> 16) & 0xFF) / 255F * dim;
    module.rgb[1] = ((argb >> 8) & 0xFF) / 255F * dim;
    module.rgb[2] = (argb & 0xFF) / 255F * dim;
    return module.rgb;
  }
}
