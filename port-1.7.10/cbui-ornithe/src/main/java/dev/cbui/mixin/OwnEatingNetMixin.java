package dev.cbui.mixin;

import dev.cbui.feature.soundmixer.OwnEating;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.play.server.S29PacketSoundEffect;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Leaves out the server's copy of your own chewing and drinking (OwnEating). */
@Mixin(NetHandlerPlayClient.class)
public abstract class OwnEatingNetMixin {
  @Inject(method = "handleSoundEffect", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$ownEating(S29PacketSoundEffect packet, CallbackInfo ci) {
    if (OwnEating.isEcho(packet.m_80028015(), packet.m_95170897(), packet.m_07144161(), packet.m_87756637())) ci.cancel();
  }
}
