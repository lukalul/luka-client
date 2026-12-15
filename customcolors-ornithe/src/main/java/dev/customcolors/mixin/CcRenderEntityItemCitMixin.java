package dev.customcolors.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.customcolors.cit.CustomItems;
import net.minecraft.client.renderer.ItemModelMesher;
import net.minecraft.client.renderer.entity.RenderEntityItem;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Dropped items: the custom item texture model for the stack. */
@Mixin(RenderEntityItem.class)
public abstract class CcRenderEntityItemCitMixin {
    @WrapOperation(method = "doRender(Lnet/minecraft/entity/item/EntityItem;DDDFF)V",
        at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/ItemModelMesher;getItemModel(Lnet/minecraft/item/ItemStack;)Lnet/minecraft/client/resources/model/IBakedModel;"),
        require = 0)
    private IBakedModel customcolors$citModel(ItemModelMesher mesher, ItemStack stack, Operation<IBakedModel> original) {
        return CustomItems.model(stack, original.call(mesher, stack));
    }
}
