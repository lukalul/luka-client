package dev.luka.mixin.tickcull;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.luka.perf.TickCull;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * During a cheap tick (TickCull) the interpolation step skips its collision test when the entity has not moved since the
 * last step: the test only decides whether that zero move is added to the target, which changes nothing. Any other
 * case, and every full tick, runs vanilla's test.
 */
@Mixin(InterpolationHandler.class)
public abstract class InterpolationCheapMixin {
    @WrapOperation(method = "interpolate", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;noCollision(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Z"))
    private boolean luka$zeroMove(Level level, Entity entity, AABB box, Operation<Boolean> original, @Local(ordinal = 0) Vec3 moved) {
        if (TickCull.inCheapTick && moved.x == 0.0 && moved.y == 0.0 && moved.z == 0.0) return true;
        return original.call(level, entity, box);
    }
}
