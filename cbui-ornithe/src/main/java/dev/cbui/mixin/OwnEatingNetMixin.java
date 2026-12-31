package dev.cbui.mixin;

import dev.cbui.feature.soundmixer.OwnEating;
import net.minecraft.client.Minecraft;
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
    // the first call comes on the network thread and only hands the packet over
    if (!Minecraft.getMinecraft().isCallingFromMinecraftThread()) return;
    if (OwnEating.isEcho(packet.getSoundName(), packet.getX(), packet.getY(), packet.getZ())) ci.cancel();
  }
}
