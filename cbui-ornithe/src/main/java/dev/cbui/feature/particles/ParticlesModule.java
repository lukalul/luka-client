package dev.cbui.feature.particles;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.particle.EntitySpellParticleFX;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumParticleTypes;

/**
 * CheatBreaker-style particle settings: sprint dust, block break bits, the crit and sharpness stars of a hit (on you and on
 * the one you hit, set apart) and the burst of a splash potion. Every default leaves vanilla's particles as they are.
 *
 * <p>Every crit and sharpness burst of 1.8.9 goes through {@code EffectRenderer.emitParticleAtEntity}: your own client draws
 * one when you hit a player, and the server sends one (animation 4 or 5) to everyone near the one hit, you included. A burst
 * on you is "when damaged"; a burst on the entity you hit last (within a short window, so the server's echo counts) is
 * "when attacking"; any other burst is left alone.
 */
public final class ParticlesModule extends FeatureModule {
  private static final String GENERAL = "General particles";
  private static final String AMOUNTS = "Amounts";
  private static final String ATTACK = "Attack particles";
  private static final String EFFECT = "Effect particles";
  private static final String COLOURS = "Particle colours";
  private static final String GLOW = "Particle glow";
  static final String OFF = "Off", VANILLA = "Vanilla", OVERRIDE = "Override", ALWAYS = "Always";

  /** How long after your hit a burst on that entity still counts as yours (the server's echo comes one ping later). */
  private static final long HIT_WINDOW_MS = 1500;
  /** A burst the server sends for a hit on you that this module already drew itself is dropped within this time. */
  private static final long SELF_REPEAT_MS = 250;
  /** Vanilla tries 16 stars a tick for 3 ticks per burst. */
  private static final int VANILLA_PER_TICK = 16;
  /** How far the player who hit you can stand (squared blocks). */
  private static final double REACH_SQ = 6.0 * 6.0;

  private final Setting.Slider multiplier = grouped(GENERAL, add(new Setting.Slider(
      "Particle multiplier", 1, 0, 5, 0.25f,
      "Scales every particle in the world: below 1 shows fewer, above 1 more, 0 hides them. Applies to everything, on top of the sliders below.")));
  private final Setting.Slider blocks = grouped(AMOUNTS, add(new Setting.Slider(
      "Block breaking amount", 1, 0, 5, 0.25f, "Bits of blocks being broken")));
  private final Setting.Slider steps = grouped(AMOUNTS, add(new Setting.Slider(
      "Running and landing amount", 1, 0, 5, 0.25f, "Dust under feet, also of other players")));
  private final Setting.Slider swirls = grouped(AMOUNTS, add(new Setting.Slider(
      "Potion swirl amount", 1, 0, 5, 0.25f, "")));
  private final Setting.Slider splashAmount = grouped(AMOUNTS, add(new Setting.Slider(
      "Splash potion amount", 1, 0, 5, 0.25f, "")));
  private final Setting.Slider fire = grouped(AMOUNTS, add(new Setting.Slider(
      "Fire and smoke amount", 1, 0, 5, 0.25f, "Torches, furnaces, lava")));
  private final Setting.Slider explosions = grouped(AMOUNTS, add(new Setting.Slider(
      "Explosion amount", 1, 0, 5, 0.25f, "")));
  private final Setting.Slider redstone = grouped(AMOUNTS, add(new Setting.Slider(
      "Redstone amount", 1, 0, 5, 0.25f, "")));
  private final Setting.Slider portals = grouped(AMOUNTS, add(new Setting.Slider(
      "Portal amount", 1, 0, 5, 0.25f, "Portals, endermen, enchanting tables")));
  private final Setting.Slider water = grouped(AMOUNTS, add(new Setting.Slider(
      "Water and rain amount", 1, 0, 5, 0.25f, "")));
  private final Setting.Slider other = grouped(AMOUNTS, add(new Setting.Slider(
      "Other particles amount", 1, 0, 5, 0.25f, "Hearts, notes, slime, item bits, fireworks and the rest")));
  private final Setting.Toggle sprint = grouped(GENERAL, add(new Setting.Toggle(
      "Show sprinting particles", true, "")));
  private final Setting.Toggle blockBreak = grouped(GENERAL, add(new Setting.Toggle(
      "Show block breaking particles", true, "")));
  // hides the particle effects you would see on yourself in first person: potion effects on you, and sharpness or
  // crit stars from hits you take
  private final Setting.Toggle firstPerson = grouped(GENERAL, add(new Setting.Toggle(
      "Hide own particles in first person", false,
      "Your potion swirls and the crit/sharpness stars on you when you get hit. Stars on players you hit still show. F5 shows everything.")));

  private final Setting.Choice whenDamaged = grouped(ATTACK, add(Setting.tip(new Setting.Choice(
      "Show when damaged", VANILLA, OFF, VANILLA, OVERRIDE),
      "Crit and sharpness stars on you. Override uses the rows below.")));
  private final Setting.Choice whenAttacking = grouped(ATTACK, add(Setting.tip(new Setting.Choice(
      "Show when attacking", VANILLA, OFF, VANILLA, OVERRIDE),
      "Crit and sharpness stars on what you hit. Override uses the rows below.")));
  /**
   * Sharpness stars on every hit, whether the weapon has sharpness or not: a plain switch,
   * without the Override mode. Every hit you land draws sharpness stars; on a real sharpness weapon the game's own burst
   * is replaced by this one, so there is never a double. "Show when attacking: Off" still hides them.
   */
  private final Setting.Toggle alwaysSharpness = grouped(ATTACK, add(new Setting.Toggle(
      "Always sharpness particles", false, "Sharpness stars on every hit you land, enchanted weapon or not.")));
  private final Setting.Choice sharpness = Setting.showWhen(grouped(ATTACK, add(Setting.tip(new Setting.Choice(
      "Sharpness particles", VANILLA, OFF, VANILLA, ALWAYS),
      "Always: on every hit, enchanted weapon or not."))),
      () -> overrides());
  private final Setting.Slider sharpnessMultiplier = grouped(ATTACK, add(new Setting.Slider(
      "Sharpness multiplier", 1, 0, 10, 0.5f, "")));
  private final Setting.Choice crit = Setting.showWhen(grouped(ATTACK, add(Setting.tip(new Setting.Choice(
      "Crit particles", VANILLA, OFF, VANILLA, ALWAYS),
      "Always: on every hit, critical or not."))),
      () -> overrides());
  private final Setting.Slider critMultiplier = grouped(ATTACK, add(new Setting.Slider(
      "Crit multiplier", 1, 0, 10, 0.5f, "")));

  private final Setting.Toggle splash = grouped(EFFECT, add(new Setting.Toggle(
      "Show splash particles", true, "")));
  private final Setting.Slider instantOpacity = Setting.showWhen(grouped(EFFECT, add(new Setting.Slider(
      "Instant splash opacity", 100, 0, 100, 1, "Instant health and harming potions."))),
      () -> splash.get());
  private final Setting.Slider normalOpacity = Setting.showWhen(grouped(EFFECT, add(new Setting.Slider(
      "Normal splash opacity", 100, 0, 100, 1, "Every other splash potion."))),
      () -> splash.get());

  private final Setting.Toggle packColours = grouped(COLOURS, add(new Setting.Toggle(
      "True pack colours", false,
      "Particles show their texture's own colours, without the tint the game puts on them. Block bits keep the leaf and grass tint.")));
  private final Setting.Toggle packColoursCoded = Setting.showWhen(grouped(COLOURS, add(new Setting.Toggle(
      "Also untint colour-coded particles", false,
      "Redstone dust, potion swirls, note particles and firework sparks and flashes lose their colour too."))),
      () -> packColours.get());
  private final Setting.Toggle glow = grouped(GLOW, add(new Setting.Toggle(
      "Glow", false,
      "Coloured particles (crits, sharpness stars, potion swirls, redstone, flames, notes) shine with a soft halo. Smoke, puffs and block bits stay plain.")));
  private final Setting.Slider glowSize = Setting.showWhen(grouped(GLOW, add(new Setting.Slider(
      "Glow size (%)", 250, 150, 500, 10, "How big the halo is compared to the particle"))), () -> glow.get());
  private final Setting.Slider glowStrength = Setting.showWhen(grouped(GLOW, add(new Setting.Slider(
      "Glow strength (%)", 60, 5, 100, 5, "How bright the glow is"))), () -> glow.get());
  private final Setting.Toggle glowInDark = Setting.showWhen(grouped(GLOW, add(new Setting.Toggle(
      "Glow in the dark", true, "The halo stays bright at night and in caves"))), () -> glow.get());

  /** The entity you hit last and when (client clock). */
  private Entity lastTarget;
  private long lastHitAt;
  /** When this module last drew its own crit or sharpness burst on you. */
  private long selfCritAt = Long.MIN_VALUE / 2, selfSharpAt = Long.MIN_VALUE / 2;
  /** Opacity for the spell particles of the splash being spawned right now, or below 0 outside a splash. */
  private static float splashAlpha = -1f;
  /** True while a potion splash is being spawned, so its bits use the splash slider. */
  private static boolean splashActive;
  /** The kind of the spawn running right now, or null outside a spawn. */
  private static ParticleKind currentKind;

  public ParticlesModule() { super("Particles", true); }

  @Override public String category() { return "VISUALS"; }

  @Override public String searchWords() { return "crit sharpness splash potion sprint block break hit damage colour color tint pack texture glow halo bloom amount fewer more"; }

  /** The module when it exists and is switched on, otherwise null. */
  /** The live particle count, as F3 shows it (test rig: callstatic). */
  public static String debugParticles() {
    return net.minecraft.client.Minecraft.getMinecraft().effectRenderer.getStatistics();
  }

  public static ParticlesModule active() {
    try {
      ParticlesModule module = Features.get(ParticlesModule.class);
      return module != null && module.enabled() ? module : null;
    } catch (Throwable failure) {
      return null;
    }
  }

  private boolean overrides() {
    return OVERRIDE.equals(whenDamaged.get()) || OVERRIDE.equals(whenAttacking.get());
  }

  // ---- general ----

  public static boolean hideSprint() {
    ParticlesModule module = active();
    return module != null && !module.sprint.get();
  }

  /** Set while a spawn is being repeated for the multiplier, so the repeats are not multiplied again. */
  private static boolean repeating;
  private static final java.util.Random ROLL = new java.util.Random();

  /** True when the module is off or every amount slider is 1, so spawns need no extra work. */
  public static boolean allOne() {
    try {
      ParticlesModule module = active();
      return module == null || module.kindsAllOne();
    } catch (Throwable error) {
      return true;
    }
  }

  private boolean kindsAllOne() {
    return multiplier.get() == 1f
        && blocks.get() == 1f && steps.get() == 1f && swirls.get() == 1f
        && splashAmount.get() == 1f && fire.get() == 1f && explosions.get() == 1f
        && redstone.get() == 1f && portals.get() == 1f && water.get() == 1f && other.get() == 1f;
  }

  /** The kind of a spawn from its particle name; a potion splash wins over the name. */
  public static ParticleKind kindForName(String name) {
    try {
      return splashActive ? ParticleKind.SPLASH : ParticleKind.ofName(name);
    } catch (Throwable error) {
      return null;
    }
  }

  /** The kind of a spawn from its particle id. */
  public static ParticleKind kindForId(int id) {
    try {
      EnumParticleTypes type = EnumParticleTypes.getParticleFromId(id);
      return kindForName(type == null ? null : type.getParticleName());
    } catch (Throwable error) {
      return null;
    }
  }

  /** Sets the kind of the spawn running now and returns the previous one for {@link #popKind(ParticleKind)}. */
  public static ParticleKind pushKind(ParticleKind kind) {
    ParticleKind previous = currentKind;
    currentKind = kind;
    return previous;
  }

  public static void popKind(ParticleKind previous) {
    currentKind = previous;
  }

  /** Invisible particles that only spawn others: never dropped or repeated themselves. */
  public static boolean isCarrier(EntityFX particle) {
    return particle instanceof HitSparks
        || particle instanceof net.minecraft.client.particle.EntityFirework.StarterFX
        || particle instanceof net.minecraft.client.particle.EntityHugeExplodeFX;
  }

  private static boolean isFirework(EntityFX particle) {
    return particle instanceof net.minecraft.client.particle.EntityFirework.SparkFX
        || particle instanceof net.minecraft.client.particle.EntityFirework.OverlayFX;
  }

  private Setting.Slider slider(ParticleKind kind) {
    switch (kind) {
      case BLOCKS: return blocks;
      case STEPS: return steps;
      case SWIRLS: return swirls;
      case SPLASH: return splashAmount;
      case FIRE: return fire;
      case EXPLOSIONS: return explosions;
      case REDSTONE: return redstone;
      case PORTALS: return portals;
      case WATER: return water;
      default: return other;
    }
  }

  private float amount(ParticleKind kind) {
    float m = (float) multiplier.get();
    return kind == null ? m : m * slider(kind).get();
  }

  private static float amountNow() {
    ParticlesModule module = active();
    return module == null ? 1f : module.amount(currentKind);
  }

  /** From EffectRenderer.addEffect: true drops this particle (its amount is below 1). */
  public static boolean dropParticle(EntityFX particle) {
    try {
      ParticlesModule module = active();
      if (module == null || module.kindsAllOne()) return false;
      if (isCarrier(particle)) return false;
      ParticleKind kind = currentKind;
      if (kind == null && isFirework(particle)) kind = ParticleKind.OTHER;
      float amount = module.amount(kind);
      if (amount <= 0f) return true;
      if (amount >= 1f) return false;
      return ParticleKind.drop(amount, ROLL.nextFloat());
    } catch (Throwable error) {
      return false;
    }
  }

  /** After a spawn: how many more times to run it (its amount above 1), 0 while already repeating. Pair with {@link #endRepeat()}. */
  public static int beginRepeat() {
    try {
      if (repeating) return 0;
      float m = amountNow();
      if (m <= 1f) return 0;
      int n = ParticleKind.repeats(m, ROLL.nextFloat());
      if (n > 0) repeating = true;
      return n;
    } catch (Throwable error) {
      return 0;
    }
  }

  public static void endRepeat() {
    repeating = false;
  }

  public static boolean hideBlockBreak() {
    ParticlesModule module = active();
    return module != null && !module.blockBreak.get();
  }

  /** From EntityLivingBase.updatePotionEffects: true when this potion swirl is your own and you look through your own eyes. */
  public static boolean hideOwnSwirl(Entity entity) {
    ParticlesModule module = active();
    return module != null && module.hidingOwn() && entity == Minecraft.getMinecraft().thePlayer;
  }

  /** "Hide own particles in first person" is on and the camera is first person (F5 shows everything). */
  private boolean hidingOwn() {
    return firstPerson.get() && Minecraft.getMinecraft().gameSettings.thirdPersonView == 0;
  }

  // ---- hits ----

  /** From EffectRenderer.emitParticleAtEntity: true when vanilla's burst should not be added (hidden or redrawn here). */
  public static boolean takeOverBurst(Entity entity, EnumParticleTypes type) {
    if (entity == null || (type != EnumParticleTypes.CRIT && type != EnumParticleTypes.CRIT_MAGIC)) return false;
    ParticlesModule module = active();
    if (module == null) return false;
    try {
      return module.takeOver(entity, type == EnumParticleTypes.CRIT_MAGIC);
    } catch (Throwable error) {
      Cbui.reportOnce("Particles hit stars", error);
      return false;
    }
  }

  private boolean takeOver(Entity entity, boolean sharp) {
    EntityPlayerSP me = Minecraft.getMinecraft().thePlayer;
    if (me == null) return false;
    long now = Minecraft.getSystemTime();
    boolean onMe = entity == me;
    String context;
    if (onMe) context = whenDamaged.get();
    else if (entity == lastTarget && now - lastHitAt <= HIT_WINDOW_MS) context = whenAttacking.get();
    else return false;
    // stars on you, in first person (hidden: no sharpness stars from a hit you take, while a hit you land still
    // shows them): the ones on what you hit are left to the rows below
    if (onMe && hidingOwn()) return true;
    if (OFF.equals(context)) return true;
    // Always sharpness particles: your hits draw their own burst in attacked(), so the game's is left out
    if (sharp && !onMe && alwaysSharpness.get()) return true;
    String kind = VANILLA.equals(context) ? VANILLA : (sharp ? sharpness : crit).get();
    if (OFF.equals(kind)) return true;
    if (ALWAYS.equals(kind)) {
      if (!onMe) return true; // your hits draw their own burst in attacked()
      if (now - (sharp ? selfSharpAt : selfCritAt) <= SELF_REPEAT_MS) return true;
    }
    float times = multiplier(sharp);
    if (Math.abs(times - 1f) < 1e-3f) return false;
    burst(entity, sharp, times);
    return true;
  }

  /** From PlayerControllerMP.attackEntity, before the game handles the hit. */
  public static void onAttack(EntityPlayer attacker, Entity target) {
    if (attacker == null || target == null) return;
    ParticlesModule module = active();
    if (module == null) return;
    try {
      module.attacked(attacker, target);
    } catch (Throwable error) {
      Cbui.reportOnce("Particles attack", error);
    }
  }

  private void attacked(EntityPlayer attacker, Entity target) {
    if (attacker != Minecraft.getMinecraft().thePlayer) return;
    lastTarget = target;
    lastHitAt = Minecraft.getSystemTime();
    boolean override = OVERRIDE.equals(whenAttacking.get());
    if (!override && !alwaysSharpness.get() || OFF.equals(whenAttacking.get())) return;
    if (attacker.isSpectator() || !(target instanceof EntityLivingBase) || !target.canAttackWithItem() || !target.isEntityAlive()) return;
    if (override && ALWAYS.equals(crit.get())) burst(target, false, multiplier(false));
    if (alwaysSharpness.get() || override && ALWAYS.equals(sharpness.get())) burst(target, true, multiplier(true));
  }

  /** From NetHandlerPlayClient.handleEntityStatus, after the game applied it. Status 2 is "was hurt". */
  public static void onStatus(Entity entity, int status) {
    if (status != 2 || entity == null) return;
    ParticlesModule module = active();
    if (module == null) return;
    try {
      module.hurt(entity);
    } catch (Throwable error) {
      Cbui.reportOnce("Particles hurt", error);
    }
  }

  /** "Always" on you: the server only sends stars for real crits and sharpness hits, so a melee hit on you draws its own. */
  private void hurt(Entity entity) {
    EntityPlayerSP me = Minecraft.getMinecraft().thePlayer;
    if (me == null || entity != me || !OVERRIDE.equals(whenDamaged.get()) || hidingOwn()) return;
    boolean critAlways = ALWAYS.equals(crit.get());
    boolean sharpAlways = ALWAYS.equals(sharpness.get());
    if (!critAlways && !sharpAlways) return;
    EntityPlayer hitter = likelyHitter(me);
    if (hitter == null) return; // fall, fire, arrows and mobs keep vanilla's stars only
    long now = Minecraft.getSystemTime();
    if (critAlways) {
      burst(me, false, multiplier(false));
      selfCritAt = now;
    }
    if (sharpAlways) {
      burst(me, true, multiplier(true));
      selfSharpAt = now;
    }
  }

  /** The player who most likely just hit you: the closest one in reach who is mid-swing. */
  private static EntityPlayer likelyHitter(EntityPlayerSP me) {
    EntityPlayer best = null;
    double bestSq = REACH_SQ;
    for (EntityPlayer player : me.worldObj.playerEntities) {
      if (player == me || !player.isSwingInProgress) continue;
      double distanceSq = player.getDistanceSqToEntity(me);
      if (distanceSq <= bestSq) {
        best = player;
        bestSq = distanceSq;
      }
    }
    return best;
  }

  private float multiplier(boolean sharp) {
    float times = (sharp ? sharpnessMultiplier : critMultiplier).get();
    return Math.max(0f, Math.min(10f, times));
  }

  private static void burst(Entity entity, boolean sharp, float times) {
    int perTick = Math.round(VANILLA_PER_TICK * times);
    if (perTick <= 0) return;
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.theWorld == null || mc.effectRenderer == null) return;
    mc.effectRenderer.addEffect(new HitSparks(mc.theWorld, entity, sharp ? EnumParticleTypes.CRIT_MAGIC : EnumParticleTypes.CRIT, perTick));
  }

  // ---- splash potions ----

  /** From RenderGlobal.playAuxSFX before it runs: true when a potion splash should play only its sound. */
  public static boolean splashStart(int sfx, int data) {
    splashAlpha = -1f;
    splashActive = false;
    if (sfx != 2002) return false;
    ParticlesModule module = active();
    if (module == null) return false;
    try {
      if (!module.splash.get()) return true;
      splashActive = true;
      boolean instant = Items.potionitem != null && Items.potionitem.isEffectInstant(data);
      float alpha = Math.max(0f, Math.min(1f, (instant ? module.instantOpacity : module.normalOpacity).get() / 100f));
      if (alpha < 1f) splashAlpha = alpha;
    } catch (Throwable error) {
      splashActive = false;
      Cbui.reportOnce("Particles splash", error);
    }
    return false;
  }

  /** From RenderGlobal.playAuxSFX when it returns. */
  public static void splashEnd() {
    splashAlpha = -1f;
    splashActive = false;
    for (int i = 0; i + 1 < SPLASH_EXTRAS.size(); i += 2) {
      EntityFX bit = SPLASH_EXTRAS.get(i), extra = SPLASH_EXTRAS.get(i + 1);
      extra.setRBGColorF(bit.getRedColorF(), bit.getGreenColorF(), bit.getBlueColorF());
    }
    SPLASH_EXTRAS.clear();
  }

  /** Bits of the splash being spawned, each followed by one more of it: the game colours only the ones it asked for, at the end. */
  private static final java.util.ArrayList<EntityFX> SPLASH_EXTRAS = new java.util.ArrayList<>();

  /** One more of a splash's bits: as fast as the game makes its own (it scales them by the length of the direction), its colour comes in {@link #splashEnd()}. */
  public static void splashExtra(EntityFX bit, EntityFX extra, double vx, double vz) {
    if (!splashActive || extra == null || !(bit instanceof EntitySpellParticleFX)) return;
    extra.multiplyVelocity((float) Math.sqrt(vx * vx + vz * vz));
    SPLASH_EXTRAS.add(bit);
    SPLASH_EXTRAS.add(extra);
  }

  /**
   * From EffectRenderer.addEffect: fades the burst particles of the splash being spawned (set before the particle is filed,
   * so it lands with the see-through particles like vanilla's faint ones). True when it should not be added at all.
   */
  public static boolean splashParticle(EntityFX particle) {
    float alpha = splashAlpha;
    if (alpha < 0f || !(particle instanceof EntitySpellParticleFX)) return false;
    if (alpha <= 0f) return true;
    particle.setAlphaF(alpha);
    return false;
  }

  // ---- pack colours ----

  /** What "True pack colours" does to a particle class. */
  private static final int TINTED = 0, CODED = 1, BLOCK = 2, OTHER = 3;
  /** The grey every block bit is multiplied by in its constructor, before the block's own tint. */
  private static final float BLOCK_SHADE = 0.6f;

  /**
   * Vanilla particle classes by what their colour means. Block bits (crack and dust) carry the block's tint (leaves, grass,
   * vines); redstone dust, potion swirls, notes and firework sparks and flashes carry meaning in their colour; every other
   * vanilla particle's colour is a plain tint (grey shading, the blue of sharpness stars, the purple of portal bits). Particles
   * of other mods keep their colour.
   */
  private static final ClassValue<Integer> KINDS = new ClassValue<Integer>() {
    @Override protected Integer computeValue(Class<?> type) {
      if (net.minecraft.client.particle.EntityDiggingFX.class.isAssignableFrom(type)) return BLOCK;
      if (net.minecraft.client.particle.EntityReddustFX.class.isAssignableFrom(type)
          || EntitySpellParticleFX.class.isAssignableFrom(type)
          || net.minecraft.client.particle.EntityNoteFX.class.isAssignableFrom(type)
          || net.minecraft.client.particle.EntityFirework.SparkFX.class.isAssignableFrom(type)
          || net.minecraft.client.particle.EntityFirework.OverlayFX.class.isAssignableFrom(type)) return CODED;
      return type.getName().startsWith("net.minecraft.") ? TINTED : OTHER;
    }
  };

  /** 0: particles keep their colour; 1: plain tints are left out; 2: colour-coded tints are left out too. */
  private static int packColourMode;

  /** From EffectRenderer.renderParticles and renderLitParticles at their start: the colour switches, read once a pass. */
  public static void beginParticlePass() {
    try {
      ParticlesModule module = active();
      packColourMode = module == null || !module.packColours.get() ? 0 : module.packColoursCoded.get() ? 2 : 1;
    } catch (Throwable error) {
      packColourMode = 0;
      Cbui.reportOnce("Particles pack colours", error);
    }
  }

  /**
   * From the vertex colour call of {@code renderParticle} (EntityFX and the classes that draw their own quad): the colour the
   * particle's texture is multiplied by. With "True pack colours" it is white, so the texture shows as the pack drew it; block
   * bits lose only the constant 0.6 shade and keep the block's tint. Alpha is never changed.
   */
  boolean glowOn() { return glow.get(); }
  float glowSize() { return glowSize.get() / 100f; }
  float glowStrength() { return glowStrength.get() / 100f; }
  boolean glowFullBright() { return glowInDark.get(); }

  public static WorldRenderer packColour(EntityFX particle, WorldRenderer buffer, float red, float green, float blue, float alpha) {
    int mode = packColourMode;
    if (mode != 0) {
      int kind = KINDS.get(particle.getClass());
      if (kind == BLOCK) {
        red = Math.min(1f, red / BLOCK_SHADE);
        green = Math.min(1f, green / BLOCK_SHADE);
        blue = Math.min(1f, blue / BLOCK_SHADE);
      } else if (kind == TINTED || kind == CODED && mode == 2) {
        red = green = blue = 1f;
      }
    }
    if (ParticleGlow.drawing) return ParticleGlow.colour(buffer, red, green, blue, alpha);
    return ParticleQuad.color(buffer, red, green, blue, alpha);
  }

  // the menu shows the main rows first, the rest folded (2026-12-09)
  {
    fold("Effect particles", "Particle colours", "Particle glow");
    foldRows("Always sharpness particles");
  }
}
