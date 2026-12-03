package dev.cbui.mixin;

import dev.cbui.feature.particles.ParticlesModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.play.server.S19PacketEntityStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Particles card: hits on you, for the "Always" stars when damaged (runs on the client thread, after the game). */
@Mixin(NetHandlerPlayClient.class)
public abstract class ParticlesNetHandlerMixin {
  @Inject(method = "handleEntityStatus", at = @At("TAIL"), require = 0)
  private void cbui$particlesHurt(S19PacketEntityStatus packet, CallbackInfo ci) {
    Minecraft mc = Minecraft.getMinecraft();
    if (packet == null || mc.theWorld == null) return;
    ParticlesModule.onStatus(packet.getEntity(mc.theWorld), packet.getOpCode());
  }
}
