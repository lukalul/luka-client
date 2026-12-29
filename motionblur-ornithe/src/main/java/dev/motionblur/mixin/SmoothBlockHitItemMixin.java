package dev.motionblur.mixin;

import dev.motionblur.PoseEase;
import net.minecraft.client.renderer.entity.RenderItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Block-hits: eases the held item after the model's own transform, which can differ while blocking (see SmoothBlockHitMixin). */
@Mixin(RenderItem.class)
public abstract class SmoothBlockHitItemMixin {
    @Inject(method = "renderItemModelTransform", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/entity/RenderItem;renderItem(Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/resources/model/IBakedModel;)V"), require = 0)
    private void framejob$easePlaced(CallbackInfo ci) {
        PoseEase.applyArmed();
    }
}
