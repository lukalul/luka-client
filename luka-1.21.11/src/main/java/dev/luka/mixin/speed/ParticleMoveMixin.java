package dev.luka.mixin.speed;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.luka.perf.ParticleCollisions;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Particle.move's block collision through the particle's kept block walk ({@link ParticleCollisions}). */
@Mixin(Particle.class)
abstract class ParticleMoveMixin {
    @Unique private ParticleCollisions.Kept luka$kept;

    @WrapOperation(method = "move", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;collideBoundingBox(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Lnet/minecraft/world/level/Level;Ljava/util/List;)Lnet/minecraft/world/phys/Vec3;"))
    private Vec3 luka$collide(Entity entity, Vec3 movement, AABB box, Level level, List<VoxelShape> extra, Operation<Vec3> original) {
        if (!ParticleCollisions.wanted || entity != null || !extra.isEmpty() || !(level instanceof ClientLevel client)) {
            return original.call(entity, movement, box, level, extra);
        }
        ParticleCollisions.Kept kept = luka$kept;
        if (kept == null) luka$kept = kept = new ParticleCollisions.Kept();
        List<VoxelShape> shapes = ParticleCollisions.colliders(kept, client, box.expandTowards(movement));
        if (shapes == null) return original.call(entity, movement, box, level, extra);
        Vec3 ours = EntityCollideInvoker.luka$collideWithShapes(movement, box, shapes);
        if (ParticleCollisions.rigVerify) {
            Vec3 real = original.call(entity, movement, box, level, extra);
            ParticleCollisions.verify(ours.x, ours.y, ours.z, real.x, real.y, real.z);
            return real;
        }
        return ours;
    }
}
