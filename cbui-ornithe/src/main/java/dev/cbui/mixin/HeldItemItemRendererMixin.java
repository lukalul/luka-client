package dev.cbui.mixin;

import dev.cbui.Cbui;
import dev.cbui.feature.helditem.HeldItemModule;
import net.minecraft.client.renderer.ItemRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Item Customizer: the first person item's place and size. Both run inside the method's own push/pop of the matrix. */
@Mixin(ItemRenderer.class)
public abstract class HeldItemItemRendererMixin {
  @Inject(method = "renderItemInFirstPerson",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ItemRenderer;transformFirstPersonItem(FF)V"), require = 0)
  private void cbui$heldItemPlace(float partialTicks, CallbackInfo ci) {
    try {
      HeldItemModule module = HeldItemModule.active();
      if (module != null) module.place();
    } catch (Throwable error) {
      Cbui.reportOnce("Item Customizer", error);
    }
  }

  @Inject(method = "renderItemInFirstPerson",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ItemRenderer;renderItem(Lnet/minecraft/entity/EntityLivingBase;Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/renderer/block/model/ItemCameraTransforms$TransformType;)V"),
      require = 0)
  private void cbui$heldItemScale(float partialTicks, CallbackInfo ci) {
    try {
      HeldItemModule module = HeldItemModule.active();
      if (module != null) module.resizeItem();
    } catch (Throwable error) {
      Cbui.reportOnce("Item Customizer", error);
    }
  }
}
