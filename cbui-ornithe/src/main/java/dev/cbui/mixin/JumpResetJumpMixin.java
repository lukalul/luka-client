package dev.cbui.mixin;

import dev.cbui.hud.module.JumpResetModule;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.EntityLivingBase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Jump Reset label: the tick your own player jumps. */
@Mixin(EntityLivingBase.class)
public abstract class JumpResetJumpMixin {
  @Inject(method = "jump", at = @At("HEAD"), require = 0)
  private void cbui$jumpResetJump(CallbackInfo ci) {
    Minecraft mc = Minecraft.getMinecraft();
    if ((Object) this == mc.thePlayer) JumpResetModule.onJump(mc.thePlayer);
  }
}
