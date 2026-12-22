package dev.cbui.mixin;

import dev.cbui.cosmetics.HatLayer;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Cosmetics: the name of a player with a hat goes above the hat. */
@Mixin(Render.class)
public abstract class HatNameMixin {
  @ModifyArg(method = "doRender(Lnet/minecraft/entity/Entity;DDDFF)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/Render;renderName(Lnet/minecraft/entity/Entity;DDD)V"), index = 2, require = 0)
  private double cbui$aboveHat(Entity entity, double x, double y, double z) {
    return y + HatLayer.nameLift(entity);
  }
}
