package dev.hcfopt.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.hcfopt.ItemModelCache;
import java.util.Map;
import net.minecraft.client.renderer.ItemMeshDefinition;
import net.minecraft.client.renderer.ItemModelMesher;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Item model lookups served from {@link ItemModelCache}. A miss runs vanilla's lookup and keeps its answer; any change
 * to the model table drops what was kept.
 */
@Mixin(ItemModelMesher.class)
abstract class ItemModelMesherMixin {
    @Shadow @Final private Map<Item, ItemMeshDefinition> shapers;

    @WrapMethod(method = "getItemModel(Lnet/minecraft/item/ItemStack;)Lnet/minecraft/client/resources/model/IBakedModel;")
    private IBakedModel hcfopt$keptModel(ItemStack stack, Operation<IBakedModel> original) {
        if (!ItemModelCache.on || stack == null) return original.call(stack);
        Item item = stack.getItem();
        if (item == null) return original.call(stack);
        int meta = stack.isItemStackDamageable() ? 0 : stack.getMetadata();
        IBakedModel kept = ItemModelCache.find(item, meta);
        if (kept != null) return ItemModelCache.rigVerify ? ItemModelCache.verify(kept, original.call(stack)) : kept;
        IBakedModel model = original.call(stack);
        ItemModelCache.store(item, meta, model, shapers);
        return model;
    }

    @Inject(method = {"rebuildCache", "register(Lnet/minecraft/item/Item;ILnet/minecraft/client/resources/model/ModelResourceLocation;)V",
            "register(Lnet/minecraft/item/Item;Lnet/minecraft/client/renderer/ItemMeshDefinition;)V"}, at = @At("RETURN"))
    private void hcfopt$tableChanged(CallbackInfo ci) {
        ItemModelCache.invalidate();
    }
}
