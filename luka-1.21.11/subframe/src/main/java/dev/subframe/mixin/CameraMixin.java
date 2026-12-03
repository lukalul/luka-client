package dev.subframe.mixin;

import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The replay's free camera: the camera still belongs to the player (so the player is drawn, as in third person, and the
 * first-person hand is not), but sits where the free camera is.
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Shadow private boolean detached;

    @Shadow protected abstract void setRotation(float yaw, float pitch);

    @Shadow protected abstract void setPosition(double x, double y, double z);

    // 1.21.11: Camera.setup(level, entity, detached, mirrored, partialTick) (26.3: update(DeltaTracker))
    @Inject(method = "setup", at = @At("TAIL"), require = 0)
    private void subframe$free(net.minecraft.world.level.Level level, net.minecraft.world.entity.Entity entity, boolean third, boolean mirror, float partial, CallbackInfo ci) {
        double[] c = dev.subframe.Hooks.freeCamera();
        if (c != null) {
            setPosition(c[0], c[1], c[2]);
            setRotation((float) c[3], (float) c[4]);
            detached = true;
        }
    }
}
