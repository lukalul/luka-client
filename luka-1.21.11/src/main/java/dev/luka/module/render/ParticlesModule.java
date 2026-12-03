package dev.luka.module.render;

import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.SpellParticle;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * CheatBreaker-style particle settings (as on 1.8.9): sprint dust, block break bits, the crit and sharpness stars of a hit
 * (on you and on the one you hit, set apart) and the burst of a splash potion. Every default leaves vanilla's particles as
 * they are. The hooks are the Particles* mixins in dev.luka.mixin.render.
 *
 * <p>Every crit and sharpness burst goes through {@code ParticleEngine.createTrackingEmitter(Entity, ParticleOptions)}: your
 * own client draws a crit when you land one, and the server sends a burst (animate packet) to everyone near the one hit, you
 * included. A burst on you is "when damaged"; a burst on the entity you hit last (within a short window, so the server's echo
 * counts) is "when attacking"; any other burst is left alone.
 */
public final class ParticlesModule extends Module {
    private static final String GENERAL = "General particles";
    private static final String ATTACK = "Attack particles";
    private static final String EFFECT = "Effect particles";
    static final String OFF = "Off", VANILLA = "Vanilla", OVERRIDE = "Override", ALWAYS = "Always";

    /** How long after your hit a burst on that entity still counts as yours (the server's echo comes one ping later). */
    private static final long HIT_WINDOW_MS = 1500;
    /** A burst the server sends for a hit on you that this module already drew itself is dropped within this time. */
    private static final long SELF_REPEAT_MS = 250;
    /** Vanilla tries 16 stars a tick for 3 ticks per burst. */
    private static final int VANILLA_PER_TICK = 16;

    private static volatile ParticlesModule instance;

    private final Setting.Toggle sprint = add(Setting.grouped(GENERAL, new Setting.Toggle(
            "Show sprinting particles", true, "The dust kicked up under running players.")));
    private final Setting.Toggle blockBreak = add(Setting.grouped(GENERAL, new Setting.Toggle(
            "Show block breaking particles", true, "The bits that fly off a block while it is mined and when it breaks.")));

    private final Setting.Choice whenDamaged = add(Setting.grouped(ATTACK, new Setting.Choice(
            "Show when damaged", VANILLA, "Crit and sharpness stars on you when someone hits you. Off hides them, Override uses the rows below.",
            OFF, VANILLA, OVERRIDE)));
    private final Setting.Choice whenAttacking = add(Setting.grouped(ATTACK, new Setting.Choice(
            "Show when attacking", VANILLA, "Crit and sharpness stars on the player or mob you hit. Off hides them, Override uses the rows below.",
            OFF, VANILLA, OVERRIDE)));
    private final Setting.Choice sharpness = add(Setting.grouped(ATTACK, new Setting.Choice(
            "Sharpness particles", VANILLA,
            "With Override: the blue stars of a hit with a sharpness (or smite, bane) weapon. Always: on every hit with such a weapon, also when the game would skip them.",
            OFF, VANILLA, ALWAYS)));
    private final Setting.Slider sharpnessMultiplier = add(Setting.grouped(ATTACK, new Setting.Slider(
            "Sharpness multiplier", 1, 0, 10, 0.5f, "With Override: how many blue stars, times vanilla's amount. 0 draws none.")));
    private final Setting.Choice crit = add(Setting.grouped(ATTACK, new Setting.Choice(
            "Crit particles", VANILLA, "With Override: the stars of a critical hit. Always: on every hit, critical or not.",
            OFF, VANILLA, ALWAYS)));
    private final Setting.Slider critMultiplier = add(Setting.grouped(ATTACK, new Setting.Slider(
            "Crit multiplier", 1, 0, 10, 0.5f, "With Override: how many crit stars, times vanilla's amount. 0 draws none.")));

    private final Setting.Toggle splash = add(Setting.grouped(EFFECT, new Setting.Toggle(
            "Show splash particles", true, "The glass bits and coloured burst of a thrown potion. Off keeps the breaking sound.")));
    private final Setting.Slider instantOpacity = add(Setting.grouped(EFFECT, new Setting.Slider(
            "Instant splash opacity", 100, 0, 100, 1, "How visible the burst of instant health and harming potions is.")));
    private final Setting.Slider normalOpacity = add(Setting.grouped(EFFECT, new Setting.Slider(
            "Normal splash opacity", 100, 0, 100, 1, "How visible the burst of every other splash potion is.")));

    /** The entity you hit last and when (client clock, ms). */
    private Entity lastTarget;
    private long lastHitAt;
    /** When this module last drew its own crit or sharpness burst on you. */
    private long selfCritAt = Long.MIN_VALUE / 2, selfSharpAt = Long.MIN_VALUE / 2;
    /** Opacity for the spell particles of the splash being spawned right now, or below 0 outside a splash. */
    private static float splashAlpha = -1f;

    public ParticlesModule() {
        super("Particles", "VISUALS", "Sprint dust, block break bits, crit and sharpness stars of hits, splash potion bursts", true);
        instance = this;
    }

    /** The module when it exists and is switched on, otherwise null. */
    public static ParticlesModule active() {
        ParticlesModule m = instance;
        return m != null && m.enabled() ? m : null;
    }

    /** The live particle count, as F3 shows it (test rig: callstatic). */
    public static String debugParticles() {
        return Minecraft.getInstance().particleEngine.countParticles();
    }

    private static long now() {
        return System.nanoTime() / 1_000_000L;
    }

    // ---- general ----

    public static boolean hideSprint() {
        ParticlesModule m = active();
        return m != null && !m.sprint.on();
    }

    public static boolean hideBlockBreak() {
        ParticlesModule m = active();
        return m != null && !m.blockBreak.on();
    }

    // ---- hits ----

    /** From ParticleEngine.createTrackingEmitter: true when vanilla's burst should not be added (hidden or redrawn here). */
    public static boolean takeOverBurst(Entity entity, ParticleOptions options) {
        if (entity == null || options == null) return false;
        boolean critStars = options.getType() == ParticleTypes.CRIT, sharpStars = options.getType() == ParticleTypes.ENCHANTED_HIT;
        if (!critStars && !sharpStars) return false;
        ParticlesModule m = active();
        if (m == null) return false;
        try {
            return m.takeOver(entity, sharpStars);
        } catch (Throwable t) {
            Luka.report("Particles hit stars", t);
            return false;
        }
    }

    private boolean takeOver(Entity entity, boolean sharp) {
        LocalPlayer me = mc.player;
        if (me == null) return false;
        long now = now();
        boolean onMe = entity == me;
        String context;
        if (onMe) context = whenDamaged.get();
        else if (entity == lastTarget && now - lastHitAt <= HIT_WINDOW_MS) context = whenAttacking.get();
        else return false;
        if (VANILLA.equals(context)) return false;
        if (OFF.equals(context)) return true;
        String kind = (sharp ? sharpness : crit).get();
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

    /** From MultiPlayerGameMode.attack, before the game handles the hit. */
    public static void onAttack(Player attacker, Entity target) {
        if (attacker == null || target == null) return;
        ParticlesModule m = active();
        if (m == null) return;
        try {
            m.attacked(attacker, target);
        } catch (Throwable t) {
            Luka.report("Particles attack", t);
        }
    }

    private void attacked(Player attacker, Entity target) {
        if (attacker != mc.player) return;
        lastTarget = target;
        lastHitAt = now();
        if (!OVERRIDE.equals(whenAttacking.get())) return;
        if (attacker.isSpectator() || !(target instanceof LivingEntity) || !target.isAttackable() || !target.isAlive()) return;
        if (ALWAYS.equals(crit.get())) burst(target, false, multiplier(false));
        if (ALWAYS.equals(sharpness.get()) && damageBonus(attacker.getMainHandItem(), target)) burst(target, true, multiplier(true));
    }

    /** From ClientPacketListener.handleDamageEvent, after the game handled it (main thread). */
    public static void onDamage(int entityId, int causeId, int directId) {
        ParticlesModule m = active();
        if (m == null) return;
        try {
            m.hurt(entityId, causeId, directId);
        } catch (Throwable t) {
            Luka.report("Particles hurt", t);
        }
    }

    /** "Always" on you: the server only sends stars for real crits and sharpness hits, so a melee hit on you draws its own. */
    private void hurt(int entityId, int causeId, int directId) {
        LocalPlayer me = mc.player;
        ClientLevel level = mc.level;
        if (me == null || level == null || entityId != me.getId() || !OVERRIDE.equals(whenDamaged.get())) return;
        boolean critAlways = ALWAYS.equals(crit.get());
        boolean sharpAlways = ALWAYS.equals(sharpness.get());
        if (!critAlways && !sharpAlways) return;
        // only a player's melee hit (the one who hit is also what hit): fall, fire, arrows and mobs keep vanilla's stars only
        if (causeId < 0 || causeId != directId || causeId == me.getId()) return;
        if (!(level.getEntity(causeId) instanceof Player hitter)) return;
        long now = now();
        if (critAlways) {
            burst(me, false, multiplier(false));
            selfCritAt = now;
        }
        if (sharpAlways && damageBonus(hitter.getMainHandItem(), me)) {
            burst(me, true, multiplier(true));
            selfSharpAt = now;
        }
    }

    /** Whether the weapon has sharpness, or smite / bane of arthropods against a target they work on (the game's blue stars). */
    private static boolean damageBonus(ItemStack held, Entity target) {
        if (held == null || held.isEmpty() || !(target instanceof LivingEntity)) return false;
        for (Holder<Enchantment> e : held.getEnchantments().keySet()) {
            if (e.is(Enchantments.SHARPNESS)) return true;
            if (e.is(Enchantments.SMITE) && target.getType().is(EntityTypeTags.SENSITIVE_TO_SMITE)) return true;
            if (e.is(Enchantments.BANE_OF_ARTHROPODS) && target.getType().is(EntityTypeTags.SENSITIVE_TO_BANE_OF_ARTHROPODS)) return true;
        }
        return false;
    }

    private float multiplier(boolean sharp) {
        float times = (sharp ? sharpnessMultiplier : critMultiplier).get();
        return Math.max(0f, Math.min(10f, times));
    }

    private void burst(Entity entity, boolean sharp, float times) {
        int perTick = Math.round(VANILLA_PER_TICK * times);
        if (perTick <= 0) return;
        ClientLevel level = mc.level;
        if (level == null || mc.particleEngine == null) return;
        mc.particleEngine.add(new HitSparks(level, entity, sharp ? ParticleTypes.ENCHANTED_HIT : ParticleTypes.CRIT, perTick));
    }

    // ---- splash potions ----

    /** From LevelEventHandler.levelEvent before it runs: true when a potion splash should play only its sound. */
    public static boolean splashStart(int event) {
        splashAlpha = -1f;
        if (event != 2002 && event != 2007) return false;
        ParticlesModule m = active();
        if (m == null) return false;
        try {
            if (!m.splash.on()) return true;
            boolean instant = event == 2007;
            float alpha = Math.max(0f, Math.min(1f, (instant ? m.instantOpacity : m.normalOpacity).get() / 100f));
            if (alpha < 1f) splashAlpha = alpha;
        } catch (Throwable t) {
            Luka.report("Particles splash", t);
        }
        return false;
    }

    /** From LevelEventHandler.levelEvent when it returns. */
    public static void splashEnd() {
        splashAlpha = -1f;
    }

    /** The opacity for a spell particle being added right now, or below 0 when it is left alone (0 drops it). */
    public static float splashAlpha(Particle particle) {
        float alpha = splashAlpha;
        return alpha >= 0f && particle instanceof SpellParticle ? alpha : -1f;
    }
}
