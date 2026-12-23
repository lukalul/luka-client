package dev.cbui.mixin;

import dev.cbui.feature.Features;
import dev.cbui.feature.betterhurtcam.BetterHurtCamModule;
import dev.cbui.hud.module.JumpResetModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.play.server.S12PacketEntityVelocity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Jump Reset label and the hurt tilt's direction: knockback for your own player (runs on the client thread, after the game set the velocity). */
@Mixin(NetHandlerPlayClient.class)
public abstract class JumpResetNetMixin {
  @Inject(method = "handleEntityVelocity", at = @At("TAIL"), require = 0)
  private void cbui$jumpResetVelocity(S12PacketEntityVelocity packet, CallbackInfo ci) {
    Minecraft mc = Minecraft.getMinecraft();
    if (packet == null || mc.thePlayer == null || packet.getEntityID() != mc.thePlayer.getEntityId()) return;
    JumpResetModule.onVelocity(mc.thePlayer);
    try {
      BetterHurtCamModule hurt = Features.get(BetterHurtCamModule.class);
      if (hurt != null) hurt.onKnockback(mc.thePlayer);
    } catch (Throwable ignored) { }
  }
}
