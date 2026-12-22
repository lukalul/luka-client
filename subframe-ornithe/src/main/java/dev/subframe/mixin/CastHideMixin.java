package dev.subframe.mixin;

import dev.subframe.Cast;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** People, mobs and items a clip does not show (Cast). */
@Mixin(RenderManager.class)
abstract class CastHideMixin {
    @Inject(method = "renderEntityStatic(Lnet/minecraft/entity/Entity;FZ)Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void subframe$hide(Entity entity, float partialTicks, boolean noBox, CallbackInfoReturnable<Boolean> cir) {
        if (Cast.hides(entity)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true, require = 0)
    private void subframe$hideInView(Entity entity, ICamera camera, double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        if (Cast.hides(entity)) {
            cir.setReturnValue(false);
        }
    }
}
