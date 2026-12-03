package dev.hcfopt;

import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.renderer.culling.ClippingHelper;

/**
 * Particles outside the camera's view are not drawn (luka's own code; 1.7.10 draws every particle, even behind the
 * camera). Uses the view planes the game computed for this frame's world pass, with a box one block around the particle
 * so a quad near the edge still shows. Stands aside when the Vulkan renderer culls particles itself by its visible
 * sections ({@code luka.particleSectionCull=true}).
 */
public final class ParticleFrustum {
    /** Live switch: config particleFrustumCulling plus -Dluka.particlecull. */
    public static boolean on = true;
    public static long drawn, skipped;
    /** Rig: time spent in the particle pass (layers 0-2) and how many passes, since the last reset. */
    public static long passNanos, passes;
    private static long passStart;
    private static ClippingHelper planes;
    private static boolean decided;
    private static Boolean rendererCulls;

    private ParticleFrustum() { }

    /** Start of a particle pass. */
    public static void begin(ClippingHelper current) {
        passStart = System.nanoTime();
        if (rendererCulls == null) rendererCulls = Boolean.getBoolean("luka.particleSectionCull");
        planes = on && !rendererCulls ? current : null;
    }

    /** Whether this particle may show; remembered for the draw that follows. */
    public static boolean decide(EntityFX particle) {
        ClippingHelper p = planes;
        if (p == null) return decided = true;
        double x = particle.posX - EntityFX.interpPosX, y = particle.posY - EntityFX.interpPosY, z = particle.posZ - EntityFX.interpPosZ;
        decided = p.isBoxInFrustum(x - 1.0, y - 1.0, z - 1.0, x + 1.0, y + 1.0, z + 1.0);
        if (decided) drawn++;
        else skipped++;
        return decided;
    }

    public static void end() {
        passNanos += System.nanoTime() - passStart;
        passes++;
    }

    public static boolean decided() {
        return decided;
    }

    public static String stats() {
        return "frustumDrawn=" + drawn + " frustumSkipped=" + skipped + " passUs=" + (passes == 0 ? 0 : passNanos / 1000.0 / passes) + " frustum=" + on + " rendererCulls=" + rendererCulls;
    }

    public static void reset() {
        drawn = skipped = passNanos = passes = 0;
    }
}
