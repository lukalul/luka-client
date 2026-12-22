package dev.customcolors.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.customcolors.cit.CustomItems;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Item icons, held items and item frames: the custom item texture model for the stack. Runs for every item drawn, so it creates nothing. */
@Mixin(RenderItem.class)
public abstract class CcRenderItemCitMixin {
    @ModifyExpressionValue(method = {"shouldRenderItemIn3D", "preTransform",
            "renderItem(Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/renderer/block/model/ItemCameraTransforms$TransformType;)V",
            "renderItemModelForEntity", "renderItemIntoGUI"},
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemModelMesher;getItemModel(Lnet/minecraft/item/ItemStack;)Lnet/minecraft/client/resources/model/IBakedModel;"),
        require = 0)
    private IBakedModel customcolors$citModel(IBakedModel model, @Local(argsOnly = true) ItemStack stack) {
        return CustomItems.model(stack, model);
    }
}
