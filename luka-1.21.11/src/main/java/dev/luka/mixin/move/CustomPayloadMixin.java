package dev.luka.mixin.move;

import dev.luka.module.move.FreelookModule;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.DiscardedPayload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Freelook and Snap Tap: a server's "freelook:disable" / "snaptap:disable" / "socd:disable" plugin message (an unknown
 * channel, so it arrives as a DiscardedPayload).
 */
@Mixin(ClientCommonPacketListenerImpl.class)
public abstract class CustomPayloadMixin {
    @Inject(method = "handleCustomPayload(Lnet/minecraft/network/protocol/common/ClientboundCustomPayloadPacket;)V", at = @At("HEAD"), require = 0)
    private void luka$freelook(ClientboundCustomPayloadPacket packet, CallbackInfo ci) {
        try {
            if (packet.payload() instanceof DiscardedPayload d) {
                String channel = d.id().toString();
                if (FreelookModule.QUIT_CHANNEL.equals(channel)) FreelookModule.disableFromServer();
                else if (dev.luka.module.move.SnapTapModule.isQuitChannel(channel)) dev.luka.module.move.SnapTapModule.disableFromServer();
            }
        } catch (Throwable t) {
            dev.luka.Luka.report("freelook payload", t);
        }
    }
}
