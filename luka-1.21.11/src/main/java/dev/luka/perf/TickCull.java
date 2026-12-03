package dev.luka.perf;

import dev.luka.Luka;
import dev.luka.module.render.RenderTweaks;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.bee.Bee;
import net.minecraft.world.entity.animal.dolphin.Dolphin;
import net.minecraft.world.entity.animal.happyghast.HappyGhast;
import net.minecraft.world.entity.animal.nautilus.AbstractNautilus;
import net.minecraft.world.entity.animal.panda.Panda;
import net.minecraft.world.entity.animal.sniffer.Sniffer;
import net.minecraft.world.entity.animal.squid.GlowSquid;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.monster.Blaze;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.entity.monster.Endermite;
import net.minecraft.world.entity.monster.Guardian;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.entity.monster.Ravager;
import net.minecraft.world.entity.monster.Shulker;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.monster.breeze.Breeze;
import net.minecraft.world.entity.monster.illager.SpellcasterIllager;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;

/**
 * Tick culling by visibility (luka's own code, ported from hcfopt's 1.8.9/1.7.10 one).
 *
 * <p>In the client world, a mob that was not drawn in the last frame and is more than {@link #distance} blocks from both
 * the camera and the player skips its client tick. Instead {@link Living#luka$cheapTick()} moves it one interpolation step
 * towards the position the server sent (the same step the full tick takes) and carries its turn and walking animation on,
 * so it keeps gliding and walking when it comes back into view. The client sends nothing about other entities, so the
 * server sees no difference.
 *
 * <p>Always ticked fully: players, the camera entity, riders and ridden mobs, leashed mobs, mobs being hurt, dying or
 * swinging or using an item, mobs with potion swirls, the one under the crosshair, the one the player last hit, was hit by or hooked,
 * bosses, mobs on their first tick, and the kinds whose client tick makes particles or sounds of its own or changes what
 * the player collides with ({@link #ownClientTick}). A class is only culled after one of its kind was seen drawn through
 * {@code LivingEntityRenderer.submit}, so a mob drawn some other way is never taken for a hidden one; if the entity
 * extraction pass of the level renderer never runs, nothing is culled.
 */
public final class TickCull {
    private TickCull() { }

    /** Live switch: Render Tweaks "Mob tick culling" or -Dluka.tickcull; the rig flips it (bot staticfield). */
    public static boolean on;
    public static double distance = 6.0;
    /** Mob ticks replaced by the cheap tick so far (rig counter). */
    public static long culled;
    /** True only while a cheap tick runs (InterpolationCheapMixin). */
    public static boolean inCheapTick;

    /**
     * Rig check that nothing jumps: with rigWatch on, the largest move of a mob within one tick, kept apart for cheap
     * ticks, for the first full tick after cheap ones (it came back into view), and for other full ticks.
     */
    public static boolean rigWatch;
    public static double rigStepCulled, rigStepResumed, rigStepFull;
    public static long rigResumed;

    /** Level-renderer entity passes so far, and living entities marked drawn (rig counters). */
    public static int pass;
    public static long drawnMarks;
    private static final Set<Class<?>> DRAWN_CLASSES = new HashSet<>();

    private static final Boolean PROPERTY = property("luka.tickcull");
    private static Boolean lastWanted;

    /** Implemented on LivingEntity by LivingEntityTickCullMixin. */
    public interface Living {
        int luka$drawnPass();

        void luka$setDrawnPass(int pass);

        /** The client tick of a hidden mob: interpolation step, turn and animation values only. */
        void luka$cheapTick();

        boolean luka$wasCulled();

        void luka$setWasCulled(boolean culled);

        /** Potion swirls are spawned by the client tick (LivingEntity.tickEffects). */
        boolean luka$effectParticles();

        boolean luka$firstTick();
    }

    /** Implemented on LivingEntityRenderState by TickCullStateMixin: the entity it was extracted from (one frame). */
    public interface StateLink {
        LivingEntity luka$source();

        void luka$setSource(LivingEntity entity);
    }

    static Boolean property(String name) {
        String value = System.getProperty(name);
        return value == null ? null : Boolean.parseBoolean(value);
    }

    /** Start of the client's entity tick: the switch follows the setting (when it changed) unless -D fixed it. */
    static void sync() {
        boolean wanted = PROPERTY != null ? PROPERTY : RenderTweaks.mobTickCulling();
        if (lastWanted == null || lastWanted != wanted) {
            lastWanted = wanted;
            on = wanted;
        }
    }

    /** Start of LevelRenderer.extractVisibleEntities. */
    public static void renderPass() {
        pass++;
    }

    /** LivingEntityRenderer.submit ran to its end for this entity. */
    public static void drawn(LivingEntity entity) {
        if (entity instanceof Living living) living.luka$setDrawnPass(pass);
        drawnMarks++;
        Class<?> type = entity.getClass();
        if (!DRAWN_CLASSES.contains(type)) DRAWN_CLASSES.add(type);
    }

    /** Called instead of Entity.tick in ClientLevel.tickNonPassenger; true when the cheap tick ran and the full one must not. */
    public static boolean cull(Entity entity) {
        if (!on || !(entity instanceof Living living)) return false;
        try {
            if (pass - living.luka$drawnPass() <= 1) return false;
            if (!eligible((LivingEntity) entity, living)) return false;
            inCheapTick = true;
            try {
                living.luka$cheapTick();
            } finally {
                inCheapTick = false;
            }
            culled++;
            return true;
        } catch (Throwable t) {
            on = false;
            Luka.report("tick culling", t);
            return false;
        }
    }

    private static boolean eligible(LivingEntity e, Living living) {
        if (e instanceof Player || !(e.level() instanceof ClientLevel)) return false;
        if (e.isPassenger() || e.isVehicle()) return false;
        // using an item: the client tick makes its eating/drinking particles and sounds (LivingEntity.updatingUsingItem)
        if (e.hurtTime > 0 || e.deathTime > 0 || e.swinging || e.attackAnim > 0.0F || e.isDeadOrDying() || e.isUsingItem()) return false;
        if (ownClientTick(e)) return false;
        if (e instanceof Leashable leashable && leashable.isLeashed()) return false;
        if (!DRAWN_CLASSES.contains(e.getClass())) return false;
        if (living.luka$firstTick() || living.luka$effectParticles()) return false;
        Minecraft mc = Minecraft.getInstance();
        Entity camera = mc.getCameraEntity();
        LocalPlayer player = mc.player;
        if (camera == null || player == null || e == camera) return false;
        double near = distance * distance;
        if (e.distanceToSqr(camera) <= near || e.distanceToSqr(player) <= near) return false;
        if (e == mc.crosshairPickEntity || (mc.hitResult instanceof EntityHitResult hit && hit.getEntity() == e)) return false;
        if (player.getLastHurtMob() == e || player.getLastHurtByMob() == e) return false;
        return player.fishing == null || player.fishing.getHookedIn() != e;
    }

    /**
     * Kinds whose 1.21.11 client tick does something besides moving and animating (checked in each one's tick/aiStep):
     * bosses (boss bar, dragon/wither particles), creeper (swelling flash and size), blaze (smoke, burning sound), enderman
     * (portal particles), endermite (portal particles), guardian and elder guardian (bubbles, attack beam sound), warden
     * (heartbeat sound, digging particles), breeze (ground and jump trail particles, whirl sound), phantom (flap sound,
     * particles), slime and magma cube (landing particles), evoker and illusioner (spell particles, mirror sound), ravager
     * (stun particles), panda (sneeze and eating particles), sniffer (digging particles), dolphin (swimming trail), glow squid
     * (glow particles), bee (nectar drips), wolf (shake splash), nautilus (bubbles), shulker (its peek changes the box the
     * player collides with) and happy ghast (a platform players stand on).
     */
    static boolean ownClientTick(LivingEntity e) {
        return e instanceof WitherBoss || e instanceof EnderDragon || e instanceof Creeper || e instanceof Blaze
                || e instanceof EnderMan || e instanceof Endermite || e instanceof Guardian || e instanceof Warden
                || e instanceof Breeze || e instanceof Phantom || e instanceof Slime || e instanceof SpellcasterIllager
                || e instanceof Ravager || e instanceof Panda || e instanceof Sniffer || e instanceof Dolphin
                || e instanceof GlowSquid || e instanceof Bee || e instanceof Wolf || e instanceof AbstractNautilus
                || e instanceof Shulker || e instanceof HappyGhast;
    }

    /** Rig only (rigWatch): how far a mob moved in the tick that just ran. */
    public static void watch(Entity entity, boolean wasCheap) {
        if (!(entity instanceof Living living) || entity instanceof Player || !(entity.level() instanceof ClientLevel)) return;
        double x = entity.getX() - entity.xo, y = entity.getY() - entity.yo, z = entity.getZ() - entity.zo;
        double step = Math.sqrt(x * x + y * y + z * z);
        if (wasCheap) rigStepCulled = Math.max(rigStepCulled, step);
        else if (living.luka$wasCulled()) {
            rigStepResumed = Math.max(rigStepResumed, step);
            rigResumed++;
        } else rigStepFull = Math.max(rigStepFull, step);
        living.luka$setWasCulled(wasCheap);
    }

    // ---- rig counters (bot: staticfield dev.luka.perf.TickCull|rigStats, |rigReset|true) ----

    /** Set true by the rig: counters start over at the next entity tick. */
    public static boolean rigReset;
    /** Set true by the rig: {@link #rigStats} is written after every entity tick. */
    public static boolean rig;
    /** One line of counters, refreshed after every entity tick. */
    public static String rigStats = "";
    public static long tickNanos;
    public static int ticks;
    private static long tickStart;
    private static Object lastLevel;
    private static int passAtReset;
    private static long drawnAtReset;

    /** HEAD of ClientLevel.tickEntities. */
    public static void tickStart(ClientLevel level) {
        try {
            if (level != lastLevel) {
                lastLevel = level;
                BlockCheckCache.worldChanged();
            }
            sync();
            BlockCheckCache.sync();
            if (rigReset) {
                rigReset = false;
                tickNanos = 0;
                ticks = 0;
                culled = 0;
                rigStepCulled = rigStepResumed = rigStepFull = 0;
                rigResumed = 0;
                passAtReset = pass;
                drawnAtReset = drawnMarks;
                BlockCheckCache.resetCounters();
            }
        } catch (Throwable t) {
            Luka.report("tick culling start", t);
        }
        tickStart = System.nanoTime();
    }

    /** RETURN of ClientLevel.tickEntities. */
    public static void tickEnd() {
        tickNanos += System.nanoTime() - tickStart;
        ticks++;
        if (!rig) return;
        rigStats ="ticks=" + ticks + " tickUs=" + (ticks == 0 ? 0 : tickNanos / 1000 / ticks) + " culled=" + culled
                + " cacheHits=" + BlockCheckCache.hits + " cacheMisses=" + BlockCheckCache.misses
                + " tickCull=" + on + " blockCache=" + BlockCheckCache.on + " passes=" + (pass - passAtReset)
                + " drawn=" + (drawnMarks - drawnAtReset) + " classes=" + DRAWN_CLASSES.size()
                + String.format(java.util.Locale.ROOT, " stepCulled=%.3f stepResumed=%.3f stepFull=%.3f resumed=%d",
                        rigStepCulled, rigStepResumed, rigStepFull, rigResumed)
                + " verified=" + BlockCheckCache.rigChecked + " mismatches=" + BlockCheckCache.rigMismatches;
    }
}
