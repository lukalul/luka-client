package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.Cbui;
import dev.cbui.feature.helditem.HeldItemModule;
import dev.cbui.feature.inspect.InspectModule;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.GlStateManager;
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
    InspectModule.apply();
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

  @WrapOperation(method = "renderItemInFirstPerson",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ItemRenderer;renderPlayerArm(Lnet/minecraft/client/entity/AbstractClientPlayer;FF)V"),
      require = 0)
  private void cbui$inspectHands(ItemRenderer self, AbstractClientPlayer player, float equip, float swing,
      Operation<Void> original) {
    int state = 0;
    try {
      state = InspectModule.handsState();
    } catch (Throwable error) {
      Cbui.reportOnce("inspect", error);
    }
    if (state == 0) {
      original.call(self, player, equip, swing);
      return;
    }
    if (state == 2) {
      GlStateManager.pushMatrix();
      try {
        GlStateManager.translate(0F, -InspectModule.handsLower(), 0F);
        original.call(self, player, equip, swing);
      } finally {
        GlStateManager.popMatrix();
      }
    }
    try {
      InspectModule.drawHands();
    } catch (Throwable error) {
      Cbui.reportOnce("inspect", error);
    }
  }
}
