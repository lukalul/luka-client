package dev.luka.module.info;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;

/**
 * Spots ender pearls you just threw. 26.x sends the thrower with the pearl, so a new pearl whose owner is you counts;
 * one without an owner counts when it appears right next to your eyes (a server that hides the owner).
 */
final class OwnPearls {
    private final Set<Integer> seen = new HashSet<>();
    private Object level;

    /** Number of new pearls of yours since the last call (call once a tick). */
    int poll() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) { seen.clear(); level = null; return 0; }
        if (mc.level != level) { seen.clear(); level = mc.level; }
        int found = 0;
        Set<Integer> now = new HashSet<>();
        double ex = mc.player.getX(), ey = mc.player.getEyeY(), ez = mc.player.getZ();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof ThrownEnderpearl pearl)) continue;
            now.add(e.getId());
            if (seen.contains(e.getId()) || e.tickCount > 5) continue;
            Entity owner = pearl.getOwner();
            boolean mine;
            if (owner != null) mine = owner == mc.player;
            else {
                double dx = e.getX() - ex, dy = e.getY() - ey, dz = e.getZ() - ez;
                mine = dx * dx + dy * dy + dz * dz <= 9.0;
            }
            if (mine) found++;
        }
        // only remember pearls that still exist, so the set never grows
        seen.clear();
        seen.addAll(now);
        return found;
    }
}
