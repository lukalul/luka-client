package dev.luka.perf;

import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;

/** The only class that touches Sodium for particle culling; loaded only when Sodium is installed. Sodium widens the box by 0.5. */
final class SodiumVisibility {
    private SodiumVisibility() { }

    static boolean boxVisible(double x, double y, double z) {
        SodiumWorldRenderer renderer = SodiumWorldRenderer.instanceNullable();
        return renderer == null || renderer.isBoxVisible(x, y, z, x, y, z);
    }
}
