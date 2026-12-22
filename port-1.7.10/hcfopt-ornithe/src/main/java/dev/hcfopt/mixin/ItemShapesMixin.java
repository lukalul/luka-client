package dev.hcfopt.mixin;

import dev.hcfopt.ItemShapes;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.client.renderer.Tessellator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemRenderer.class)
abstract class ItemShapesMixin {
    @Inject(method = "renderItemIn2D", at = @At("HEAD"), cancellable = true, require = 0)
    private static void hcfopt$keptShape(Tessellator tessellator, float maxU, float minV, float minU, float maxV,
                                         int width, int height, float thickness, CallbackInfo ci) {
        if (ItemShapes.draw(tessellator, maxU, minV, minU, maxV, width, height, thickness)) ci.cancel();
    }
}
