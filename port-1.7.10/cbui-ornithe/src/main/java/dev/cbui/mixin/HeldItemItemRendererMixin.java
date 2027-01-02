package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.Cbui;
import dev.cbui.feature.helditem.HeldItemModule;
import dev.cbui.feature.inspect.InspectModule;
import dev.luka.compat.GlStateManager;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.client.renderer.entity.RenderPlayer;
import net.minecraft.entity.player.EntityPlayer;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Item Customizer on 1.7.10. renderItemInFirstPerson places the item with glTranslatef(0.7 * 0.8, ..., -0.9 * 0.8) in
 * view space and sizes it with glScalef(0.4, 0.4, 0.4); only those two calls are changed (found by their values, so the
 * map, swing and bow calls stay as they are).
 */
@Mixin(ItemRenderer.class)
public abstract class HeldItemItemRendererMixin {
  private static final FloatBuffer HAND_BUFFER =
      ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();

  @WrapOperation(method = "renderItemInFirstPerson",
      at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glTranslatef(FFF)V", remap = false), require = 0)
  private void cbui$heldItemPlace(float x, float y, float z, Operation<Void> original) {
    boolean placing = Math.abs(x - 0.56F) < 1e-3F && Math.abs(z + 0.72F) < 1e-3F;
    try {
      HeldItemModule module = HeldItemModule.active();
      if (module != null && placing) {
        float ox = module.offsetX(), oy = module.offsetY(), oz = module.offsetZ();
        if (ox != 0F || oy != 0F || oz != 0F) GlStateManager.translate(ox, oy, -oz);
      }
    } catch (Throwable error) {
      Cbui.reportOnce("Item Customizer", error);
    }
    if (placing) InspectModule.apply();
    original.call(x, y, z);
  }

  @WrapOperation(method = "renderItemInFirstPerson",
      at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glScalef(FFF)V", remap = false), require = 0)
  private void cbui$heldItemScale(float x, float y, float z, Operation<Void> original) {
    try {
      HeldItemModule module = HeldItemModule.active();
      if (module != null && x == 0.4F && y == 0.4F && z == 0.4F) {
        float s = module.size();
        x *= s;
        y *= s;
        z *= s;
      }
    } catch (Throwable error) {
      Cbui.reportOnce("Item Customizer", error);
    }
    original.call(x, y, z);
  }

  @WrapOperation(method = "renderItemInFirstPerson",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/RenderPlayer;renderFirstPersonArm(Lnet/minecraft/entity/player/EntityPlayer;)V"),
      require = 0)
  private void cbui$inspectHands(RenderPlayer self, EntityPlayer player, Operation<Void> original) {
    int state = 0;
    try {
      state = InspectModule.handsState();
    } catch (Throwable error) {
      Cbui.reportOnce("inspect", error);
    }
    if (state == 0) {
      original.call(self, player);
      return;
    }
    if (state == 2) {
      try {
        float lower = InspectModule.handsLower();
        HAND_BUFFER.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, HAND_BUFFER);
        HAND_BUFFER.put(13, HAND_BUFFER.get(13) - lower);
        HAND_BUFFER.position(0);
        GlStateManager.loadIdentity(); // glLoadMatrix does nothing on the Vulkan renderer
        GlStateManager.multMatrix(HAND_BUFFER);
      } catch (Throwable error) {
        Cbui.reportOnce("inspect", error);
      }
      original.call(self, player);
    }
    // The arm placement push is still on the stack; pop it and push the view matrix back so the game's pop balances.
    GlStateManager.popMatrix();
    GlStateManager.pushMatrix();
    try {
      InspectModule.drawHands();
    } catch (Throwable error) {
      Cbui.reportOnce("inspect", error);
    }
  }
}
