package dev.hcfopt;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.boss.IBossDisplayData;
import net.minecraft.entity.monster.EntityBlaze;
import net.minecraft.entity.monster.EntityCreeper;
import net.minecraft.entity.monster.EntityEnderman;
import net.minecraft.entity.monster.EntityEndermite;
import net.minecraft.entity.monster.EntityGuardian;
import net.minecraft.entity.player.EntityPlayer;

import java.util.HashSet;
import java.util.Set;

/**
 * Tick culling by visibility (luka's own code, written from the behaviour notes only).
 *
 * <p>On the client, a mob that was not drawn in the last frame and is more than {@link #distance} blocks from both the
 * camera and the player skips its client tick. Instead {@link Living#hcfopt$cheapTick()} moves it one interpolation step
 * towards the position the server sent (exactly as the full tick does) and carries its animation values on, so it keeps
 * gliding and walking when it comes back into view. The client never sends anything about other entities, so the server
 * sees no difference.
 *
 * <p>Always ticked fully: players, the camera entity, riders and ridden mobs, leashed mobs, mobs being hurt, dying or
 * swinging, mobs with potion swirls, the one under the crosshair, the one the player last hit or hooked, bosses, and
 * mobs whose client tick makes sounds or particles of its own (creeper, blaze, enderman, endermite, guardian). A class is
 * only culled after luka has seen one of its kind drawn through the normal living-entity renderer, so a mob drawn some
 * other way is never mistaken for a hidden one.
 */
public final class TickCull {
    /** Live switches: config plus -Dluka.tickcull; the rig flips them with setfield. */
    public static boolean on;
    public static double distance = 6.0;
    /** Mob ticks replaced by the cheap tick so far (rig counter). */
    public static long culled;
    /**
     * Rig check that nothing jumps: with rigWatch on, the largest move of a mob within one tick, kept apart for cheap
     * ticks, for the first full tick after cheap ones (the mob came back into view), and for other full ticks.
     */
    public static boolean rigWatch;
    public static double rigStepCulled, rigStepResumed, rigStepFull;
    public static long rigResumed;

    /** World render passes so far (start of each RenderGlobal.renderEntities). */
    private static int pass;
    private static final Set<Class<?>> DRAWN_CLASSES = new HashSet<Class<?>>();

    private TickCull() { }

    /** Implemented on EntityLivingBase by a mixin. */
    public interface Living {
        int hcfopt$drawnPass();

        void hcfopt$setDrawnPass(int pass);

        /** The client tick of a hidden mob: interpolation step and animation values only. */
        void hcfopt$cheapTick();

        boolean hcfopt$wasCulled();

        void hcfopt$setWasCulled(boolean culled);
    }

    /** Rig only (rigWatch): records how far a mob moved in the tick that just ran. */
    public static void watch(Entity entity, boolean wasCheap) {
        if (!(entity instanceof Living) || entity instanceof EntityPlayer || entity.worldObj == null || !entity.worldObj.isRemote) return;
        Living living = (Living) entity;
        double x = entity.posX - entity.lastTickPosX, y = entity.posY - entity.lastTickPosY, z = entity.posZ - entity.lastTickPosZ;
        double step = Math.sqrt(x * x + y * y + z * z);
        if (wasCheap) rigStepCulled = Math.max(rigStepCulled, step);
        else if (living.hcfopt$wasCulled()) {
            rigStepResumed = Math.max(rigStepResumed, step);
            rigResumed++;
        } else rigStepFull = Math.max(rigStepFull, step);
        living.hcfopt$setWasCulled(wasCheap);
    }

    public static void refresh() {
        HcfOptConfig c = HcfOptMod.config();
        on = c.masterEnabled && property("luka.tickcull", c.tickCulling);
        distance = c.tickCullDistance;
        BlockCheckCache.on = c.masterEnabled && property("luka.blockcache", c.blockCheckCache);
        ParticleCollisions.on = c.masterEnabled && property("luka.particlecache", c.particleCollisionCache);
        ItemModelCache.on = c.masterEnabled && property("luka.itemmodelcache", c.itemModelCache) && !ItemModelCache.othersLoaded();
    }

    private static boolean property(String name, boolean fallback) {
        String value = System.getProperty(name);
        return value == null ? fallback : Boolean.parseBoolean(value);
    }

    public static void renderPass() {
        pass++;
    }

    /** A living entity's renderer ran to its end this pass. */
    public static void drawn(EntityLivingBase entity) {
        if (entity instanceof Living) ((Living) entity).hcfopt$setDrawnPass(pass);
        Class<?> type = entity.getClass();
        if (!DRAWN_CLASSES.contains(type)) DRAWN_CLASSES.add(type);
    }

    /** Called instead of the entity's onUpdate on a world tick; true when the cheap tick ran and the full one must not. */
    public static boolean cull(Entity entity) {
        if (!on || !(entity instanceof Living)) return false;
        try {
            Living living = (Living) entity;
            if (pass - living.hcfopt$drawnPass() <= 1) return false;
            if (!eligible((EntityLivingBase) entity)) return false;
            living.hcfopt$cheapTick();
            culled++;
            return true;
        } catch (Throwable t) {
            on = false;
            HcfOptMod.problemOnce("tick-cull", t);
            return false;
        }
    }

    private static boolean eligible(EntityLivingBase e) {
        if (e instanceof EntityPlayer || e.worldObj == null || !e.worldObj.isRemote) return false;
        if (e.ridingEntity != null || e.riddenByEntity != null) return false;
        if (e.hurtTime > 0 || e.deathTime > 0 || e.isSwingInProgress || e.getHealth() <= 0.0F) return false;
        if (e instanceof IBossDisplayData || e instanceof EntityCreeper || e instanceof EntityBlaze
                || e instanceof EntityEnderman || e instanceof EntityEndermite || e instanceof EntityGuardian) return false;
        if (e instanceof EntityLiving && ((EntityLiving) e).getLeashed()) return false;
        if (!DRAWN_CLASSES.contains(e.getClass())) return false;
        Minecraft mc = Minecraft.getMinecraft();
        Entity camera = mc.getRenderViewEntity();
        EntityPlayer player = mc.thePlayer;
        if (camera == null || player == null || e == camera) return false;
        double near = distance * distance;
        if (squared(e, camera) <= near || squared(e, player) <= near) return false;
        if (e == mc.pointedEntity || (mc.objectMouseOver != null && mc.objectMouseOver.entityHit == e)) return false;
        if (player.getLastAttacker() == e) return false;
        if (player.fishEntity != null && player.fishEntity.caughtEntity == e) return false;
        // potion swirls are spawned by the client tick
        return e.getDataWatcher().getWatchableObjectInt(7) == 0;
    }

    private static double squared(Entity a, Entity b) {
        double x = a.posX - b.posX, y = a.posY - b.posY, z = a.posZ - b.posZ;
        return x * x + y * y + z * z;
    }
}
