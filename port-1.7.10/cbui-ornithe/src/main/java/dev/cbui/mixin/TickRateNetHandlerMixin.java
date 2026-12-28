package dev.cbui.mixin;

import dev.cbui.feature.serverfeatures.TickRate;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.play.server.S03PacketTimeUpdate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Time packets for the TPS box. */
@Mixin(NetHandlerPlayClient.class)
public abstract class TickRateNetHandlerMixin {
  @Inject(method = "handleTimeUpdate", at = @At("HEAD"), require = 0)
  private void cbui$tickRate(S03PacketTimeUpdate packet, CallbackInfo ci) {
    TickRate.packet(packet.m_34960538(), System.nanoTime());
  }
}
