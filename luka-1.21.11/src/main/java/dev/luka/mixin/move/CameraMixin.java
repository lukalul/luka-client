package dev.luka.mixin.move;

import dev.luka.module.move.FovChangerModule;
import dev.luka.module.move.FreelookModule;
import dev.luka.module.move.ZoomModule;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Freelook (camera angles, glide out) on the camera (Camera.setup on 1.21.11; 26.3: alignWithEntity). */
@Mixin(Camera.class)
public abstract class CameraMixin {
    // (FOV hooks are in FovMixin on 1.21.11: GameRenderer.getFov does world, hand and the water factor)

    @Redirect(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewYRot(F)F"), require = 0)
    private float luka$yaw(Entity entity, float partial) {
        return FreelookModule.cameraYaw(entity, entity.getViewYRot(partial));
    }

    @Redirect(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewXRot(F)F"), require = 0)
    private float luka$pitch(Entity entity, float partial) {
        return FreelookModule.cameraPitch(entity, entity.getViewXRot(partial));
    }

    @ModifyArg(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;getMaxZoom(F)F"), index = 0, require = 0)
    private float luka$glide(float distance) {
        return distance * FreelookModule.orbitScale();
    }
}
