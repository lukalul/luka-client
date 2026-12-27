package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.cbui.Cbui;
import dev.cbui.feature.grounditems.GroundItemsModule;
import dev.cbui.feature.itemphysics.ItemPhysicsModule;
import net.minecraft.client.renderer.entity.RenderEntityItem;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Dropped Item Tweaks on 1.8.9. m_34765557 places one item entity (bob, spin, stack spread) and returns how many copies
 * to draw; m_03196414 turns a stack size into vanilla's copy count.
 */
@Mixin(RenderEntityItem.class)
public abstract class GroundItemsRenderEntityItemMixin {
  @Inject(method = "doRender(Lnet/minecraft/entity/item/EntityItem;DDDFF)V", at = @At("HEAD"), cancellable = true,
      require = 0)
  private void cbui$itemShown(EntityItem item, double x, double y, double z, float yaw, float partialTicks,
      CallbackInfo ci) {
    try {
      GroundItemsModule module = GroundItemsModule.active();
      if (module != null && module.hidden(item.getEntityItem())) ci.cancel();
    } catch (Throwable error) {
      Cbui.reportOnce("Dropped Item Tweaks", error);
    }
  }

  @ModifyExpressionValue(method = "m_34765557",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/util/MathHelper;sin(F)F", ordinal = 0),
      require = 0)
  private float cbui$bob(float wave) {
    try {
      if (ItemPhysicsModule.active() != null) return -1f;
      GroundItemsModule module = GroundItemsModule.active();
      return module == null ? wave : module.bobWave(wave);
    } catch (Throwable error) {
      Cbui.reportOnce("Dropped Item Tweaks", error);
      return wave;
    }
  }

  @Inject(method = "m_34765557",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;translate(FFF)V",
          ordinal = 0, shift = At.Shift.AFTER),
      require = 0)
  private void cbui$size(EntityItem item, double x, double y, double z, float partialTicks, IBakedModel model,
      CallbackInfoReturnable<Integer> cir) {
    try {
      GroundItemsModule module = GroundItemsModule.active();
      if (module != null) module.resize(item.getEntityItem(), model);
    } catch (Throwable error) {
      Cbui.reportOnce("Dropped Item Tweaks", error);
    }
    try {
      ItemPhysicsModule physics = ItemPhysicsModule.active();
      if (physics == null) return;
      // the game puts the middle a quarter of the ground height up, and turns the item right after this
      float high = model.getItemCameraTransforms().getTransform(ItemCameraTransforms.TransformType.GROUND).scale.y;
      physics.lay(item, partialTicks, !model.isGui3d(), 0f, 0.25f * high, (model.isGui3d() ? 0.25f : 0.5f) * high, m_03196414(item.getEntityItem()),
          ((item.getAge() + partialTicks) / 20f + item.hoverStart) * (180f / (float) Math.PI));
    } catch (Throwable error) {
      Cbui.reportOnce("Item Physics", error);
    }
  }

  @Shadow private int m_03196414(ItemStack stack) { throw new AssertionError(); }

  /** The blocks of a stack lie side by side, not above and below each other. */
  @ModifyArg(method = "doRender(Lnet/minecraft/entity/item/EntityItem;DDDFF)V",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;translate(FFF)V", ordinal = 0), index = 1, require = 0)
  private float cbui$pile(float up) {
    return ItemPhysicsModule.active() == null ? up : Math.abs(up) * 0.2f;
  }

  @Inject(method = "m_03196414", at = @At("RETURN"), cancellable = true, require = 0)
  private void cbui$copies(ItemStack stack, CallbackInfoReturnable<Integer> cir) {
    try {
      GroundItemsModule module = GroundItemsModule.active();
      if (module != null) cir.setReturnValue(module.copies(stack, cir.getReturnValue()));
    } catch (Throwable error) {
      Cbui.reportOnce("Dropped Item Tweaks", error);
    }
  }
}
