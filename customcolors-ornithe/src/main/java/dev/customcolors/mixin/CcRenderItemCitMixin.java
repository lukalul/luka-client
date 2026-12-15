package dev.customcolors.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.customcolors.cit.CustomItems;
import net.minecraft.client.renderer.ItemModelMesher;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Item icons, held items and item frames: the custom item texture model for the stack. */
@Mixin(RenderItem.class)
public abstract class CcRenderItemCitMixin {
    @WrapOperation(method = {"shouldRenderItemIn3D", "preTransform",
            "renderItem(Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/renderer/block/model/ItemCameraTransforms$TransformType;)V",
            "renderItemModelForEntity", "renderItemIntoGUI"},
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemModelMesher;getItemModel(Lnet/minecraft/item/ItemStack;)Lnet/minecraft/client/resources/model/IBakedModel;"),
        require = 0)
    private IBakedModel customcolors$citModel(ItemModelMesher mesher, ItemStack stack, Operation<IBakedModel> original) {
        return CustomItems.model(stack, original.call(mesher, stack));
    }
}
