package dev.luka.module.info;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/** Display only: how far from your eyes the entity you last attacked was, to the point your crosshair hit. */
public final class ReachModule extends ValueHud {
    private double last = -1;
    private boolean dirty = true;

    public ReachModule() {
        super("Reach", "How far away your last hit was", 0.90f, 0.18f, "blocks", "3.0", 6, 0.1f, 2, RED, 3, GREEN);
    }

    void attacked(Player player, Entity target) {
        Vec3 eye = player.getEyePosition();
        Vec3 point;
        if (mc.hitResult instanceof EntityHitResult hit && hit.getEntity() == target) {
            point = hit.getLocation();
        } else {
            // not aimed through the crosshair: the nearest point of its box
            AABB box = target.getBoundingBox();
            point = new Vec3(clamp(eye.x, box.minX, box.maxX), clamp(eye.y, box.minY, box.maxY), clamp(eye.z, box.minZ, box.maxZ));
        }
        last = eye.distanceTo(point);
        dirty = true;
    }

    private static double clamp(double v, double lo, double hi) { return v < lo ? lo : v > hi ? hi : v; }

    @Override
    public void tick() {
        if (!dirty) return;
        dirty = false;
        long tenths = Math.round(last * 10);
        if (last < 0) noValue("-.-");
        else value(tenths / 10.0, tenths / 10 + "." + tenths % 10);
    }
}
