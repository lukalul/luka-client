package dev.cbui.mixin;

import dev.cbui.render.EntityReach;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** "Entity distance" setting ({@link EntityReach}). */
@Mixin(Entity.class)
public abstract class EntityReachMixin {
  @Inject(method = "isInRangeToRender3d", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$reach(double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
    if (EntityReach.tooFar((Entity) (Object) this, x, y, z)) cir.setReturnValue(Boolean.FALSE);
  }
}
