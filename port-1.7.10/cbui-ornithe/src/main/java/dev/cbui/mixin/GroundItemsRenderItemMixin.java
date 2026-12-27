package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.cbui.Cbui;
import dev.cbui.feature.grounditems.GroundItemsModule;
import dev.cbui.feature.itemphysics.ItemPhysicsModule;
import net.minecraft.block.Block;
import net.minecraft.client.renderer.RenderBlocks;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Dropped Item Tweaks on 1.7.10. Everything is inline in RenderItem.doRender: the bob is its only sine, the copy count
 * is its first int local (picked before the first glTranslatef, which positions the item). Item frames draw their
 * item through the same method with {@code renderInFrame} set; those are left alone.
 */
@Mixin(RenderItem.class)
public abstract class GroundItemsRenderItemMixin {
  private static GroundItemsModule cbui$forGround() {
    if (RenderItem.renderInFrame) return null;
    return GroundItemsModule.active();
  }

  @Inject(method = "doRender(Lnet/minecraft/entity/item/EntityItem;DDDFF)V", at = @At("HEAD"), cancellable = true,
      require = 0)
  private void cbui$itemShown(EntityItem item, double x, double y, double z, float yaw, float partialTicks,
      CallbackInfo ci) {
    try {
      GroundItemsModule module = cbui$forGround();
      if (module != null && item.getEntityItem() != null && module.hidden(item.getEntityItem())) ci.cancel();
    } catch (Throwable error) {
      Cbui.reportOnce("Dropped Item Tweaks", error);
    }
  }

  @ModifyExpressionValue(method = "doRender(Lnet/minecraft/entity/item/EntityItem;DDDFF)V",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/util/MathHelper;sin(F)F", ordinal = 0),
      require = 0)
  private float cbui$bob(float wave) {
    try {
      if (!RenderItem.renderInFrame && ItemPhysicsModule.active() != null) return -1f;
      GroundItemsModule module = cbui$forGround();
      return module == null ? wave : module.bobWave(wave);
    } catch (Throwable error) {
      Cbui.reportOnce("Dropped Item Tweaks", error);
      return wave;
    }
  }

  @ModifyVariable(method = "doRender(Lnet/minecraft/entity/item/EntityItem;DDDFF)V",
      at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glTranslatef(FFF)V", ordinal = 0),
      ordinal = 0, require = 0)
  private int cbui$copies(int vanillaCopies, EntityItem item) {
    try {
      GroundItemsModule module = cbui$forGround();
      return module == null ? vanillaCopies : module.copies(item.getEntityItem(), vanillaCopies);
    } catch (Throwable error) {
      Cbui.reportOnce("Dropped Item Tweaks", error);
      return vanillaCopies;
    }
  }

  @Inject(method = "doRender(Lnet/minecraft/entity/item/EntityItem;DDDFF)V",
      at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glTranslatef(FFF)V", ordinal = 0,
          shift = At.Shift.AFTER),
      require = 0)
  private void cbui$size(EntityItem item, double x, double y, double z, float yaw, float partialTicks,
      CallbackInfo ci) {
    try {
      GroundItemsModule module = cbui$forGround();
      if (module != null) module.resize(item.getEntityItem());
    } catch (Throwable error) {
      Cbui.reportOnce("Dropped Item Tweaks", error);
    }
    try {
      ItemPhysicsModule physics = RenderItem.renderInFrame ? null : ItemPhysicsModule.active();
      ItemStack stack = item.getEntityItem();
      if (physics == null || stack == null || stack.getItem() == null) return;
      Block block = stack.getItemSpriteNumber() == 0 && stack.getItem() instanceof ItemBlock ? Block.getBlockFromItem(stack.getItem()) : null;
      boolean solid = block != null && RenderBlocks.renderItemIn3d(block.getRenderType());
      int type = solid ? block.getRenderType() : 0;
      float size = !solid || type == 1 || type == 19 || type == 12 || type == 2 ? 0.5f : 0.25f;
      int n = stack.stackSize, copies = n > 40 && solid ? 5 : n > 20 && solid ? 4 : n > 5 && solid ? 3 : n > 1 ? n < 16 && !solid ? 2 : n < 32 && !solid ? 3 : solid ? 2 : 4 : 1;
      RenderManager manager = RenderManager.instance;
      // blocks and thick pictures spin; with Fast graphics a picture faces the player instead
      float spun = solid || manager.options != null && manager.options.fancyGraphics
          ? ((item.age + partialTicks) / 20f + item.hoverStart) * (180f / (float) Math.PI) : 180f - manager.playerViewY;
      if (!solid && (manager.options == null || !manager.options.fancyGraphics)) {
        // a flat picture has no back; it must be seen from every side while it tumbles
        org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_CULL_FACE);
        cbui$bothSides = true;
      }
      physics.lay(item, partialTicks, !solid, solid ? 0f : 0.125f, 0.125f, size, copies, spun);
    } catch (Throwable error) {
      Cbui.reportOnce("Item Physics", error);
    }
  }

  private static boolean cbui$bothSides;

  @Inject(method = "doRender(Lnet/minecraft/entity/item/EntityItem;DDDFF)V", at = @At("RETURN"), require = 0)
  private void cbui$oneSide(EntityItem item, double x, double y, double z, float yaw, float partialTicks, CallbackInfo ci) {
    if (!cbui$bothSides) return;
    cbui$bothSides = false;
    org.lwjgl.opengl.GL11.glEnable(org.lwjgl.opengl.GL11.GL_CULL_FACE);
  }

  /** The blocks of a stack lie side by side, not above and below each other. */
  @ModifyArg(method = "doRender(Lnet/minecraft/entity/item/EntityItem;DDDFF)V",
      at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glTranslatef(FFF)V", ordinal = 2, remap = false), index = 1, require = 0)
  private float cbui$pile(float up) {
    return RenderItem.renderInFrame || ItemPhysicsModule.active() == null ? up : Math.abs(up) * 0.2f;
  }
}
