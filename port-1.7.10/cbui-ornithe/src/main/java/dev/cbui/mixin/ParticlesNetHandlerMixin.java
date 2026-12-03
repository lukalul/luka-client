package dev.cbui.mixin;

import dev.cbui.feature.particles.ParticlesModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.play.server.S0BPacketAnimation;
import net.minecraft.network.play.server.S19PacketEntityStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Particles card: the crit (animation 4) and sharpness (5) bursts the server announces, caught before the game builds them,
 * and hits on you for the "Always" stars when damaged. 1.7.10 names: m_18157545 = entity id, m_87015290 = animation type,
 * m_16748207 = entity in a world, m_59227312 = status code.
 */
@Mixin(NetHandlerPlayClient.class)
public abstract class ParticlesNetHandlerMixin {
  @Inject(method = "handleAnimation", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$particlesHitBurst(S0BPacketAnimation packet, CallbackInfo ci) {
    if (packet == null) return;
    int type = packet.m_87015290();
    if (type != 4 && type != 5) return;
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.theWorld == null) return;
    // for types 4 and 5 the method does nothing but build the burst, so skipping it is safe
    if (ParticlesModule.takeOverBurst(mc.theWorld.getEntityByID(packet.m_18157545()), type == 5)) ci.cancel();
  }

  @Inject(method = "handleEntityStatus", at = @At("TAIL"), require = 0)
  private void cbui$particlesHurt(S19PacketEntityStatus packet, CallbackInfo ci) {
    Minecraft mc = Minecraft.getMinecraft();
    if (packet == null || mc.theWorld == null) return;
    ParticlesModule.onStatus(packet.m_16748207(mc.theWorld), packet.m_59227312());
  }
}
