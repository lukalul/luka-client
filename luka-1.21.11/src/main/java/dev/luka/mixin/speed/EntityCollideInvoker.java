package dev.luka.mixin.speed;

import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Entity's private collideWithShapes (the last step of collideBoundingBox), for the particle collision cache. */
@Mixin(Entity.class)
public interface EntityCollideInvoker {
    @Invoker("collideWithShapes")
    static Vec3 luka$collideWithShapes(Vec3 movement, AABB box, List<VoxelShape> shapes) {
        throw new AssertionError();
    }
}
