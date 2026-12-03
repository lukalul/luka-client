package dev.hcfopt.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.hcfopt.ParticleCollisions;
import net.minecraft.entity.Entity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** Particles' block collision boxes and fire answer from {@link ParticleCollisions} while their blocks are unchanged. */
@Mixin(Entity.class)
abstract class ParticleMoveMixin {
    @SuppressWarnings({"rawtypes", "unchecked"})
    @WrapOperation(method = "moveEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/World;getCollidingBoundingBoxes(Lnet/minecraft/entity/Entity;Lnet/minecraft/util/AxisAlignedBB;)Ljava/util/List;"))
    private List hcfopt$particleBoxes(World world, Entity entity, AxisAlignedBB bb, Operation<List> original) {
        if (!ParticleCollisions.on || !(this instanceof ParticleCollisions.Holder) || entity != (Object) this) return original.call(world, entity, bb);
        List<AxisAlignedBB> cached = ParticleCollisions.collidingBoxes(entity, ((ParticleCollisions.Holder) this).hcfopt$collisionState(), world, bb);
        if (ParticleCollisions.rigVerify) return ParticleCollisions.verify(cached, original.call(world, entity, bb));
        return cached != null ? cached : original.call(world, entity, bb);
    }

    @WrapOperation(method = "moveEntity", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/World;m_17671767(Lnet/minecraft/util/AxisAlignedBB;)Z"))
    private boolean hcfopt$particleFire(World world, AxisAlignedBB bb, Operation<Boolean> original) {
        if (!ParticleCollisions.on || !(this instanceof ParticleCollisions.Holder)) return original.call(world, bb);
        ParticleCollisions.State state = ((ParticleCollisions.Holder) this).hcfopt$collisionState();
        int known = ParticleCollisions.fire((Entity) (Object) this, state, world, bb);
        if (ParticleCollisions.rigVerify) {
            boolean real = original.call(world, bb);
            if (known >= 0) {
                ParticleCollisions.rigChecked++;
                if ((known == 1) != real) ParticleCollisions.rigMismatches++;
            }
            return ParticleCollisions.storeFire(state, bb, real);
        }
        return known >= 0 ? known == 1 : ParticleCollisions.storeFire(state, bb, original.call(world, bb));
    }
}
