package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cbui.Cbui;
import dev.cbui.feature.helditem.HeldItemModule;
import net.minecraft.client.renderer.ItemRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Item Customizer on 1.7.10. renderItemInFirstPerson places the item with glTranslatef(0.7 * 0.8, ..., -0.9 * 0.8) in
 * view space and sizes it with glScalef(0.4, 0.4, 0.4); only those two calls are changed (found by their values, so the
 * map, swing and bow calls stay as they are).
 */
@Mixin(ItemRenderer.class)
public abstract class HeldItemItemRendererMixin {
  @WrapOperation(method = "renderItemInFirstPerson",
      at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glTranslatef(FFF)V", remap = false), require = 0)
  private void cbui$heldItemPlace(float x, float y, float z, Operation<Void> original) {
    try {
      HeldItemModule module = HeldItemModule.active();
      if (module != null && Math.abs(x - 0.56F) < 1e-3F && Math.abs(z + 0.72F) < 1e-3F) {
        x += module.offsetX();
        y += module.offsetY();
        z -= module.offsetZ();
      }
    } catch (Throwable error) {
      Cbui.reportOnce("Item Customizer", error);
    }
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
}
