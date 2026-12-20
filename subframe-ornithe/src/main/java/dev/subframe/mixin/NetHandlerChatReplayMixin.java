package dev.subframe.mixin;

import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.play.server.S02PacketChat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks chat lines that came from the server: they are in the recording already, so RecordedChat leaves them out. */
@Mixin(NetHandlerPlayClient.class)
abstract class NetHandlerChatReplayMixin {
    @Inject(method = "handleChat", at = @At("HEAD"), require = 0)
    private void subframe$serverLineStart(S02PacketChat packet, CallbackInfo ci) {
        dev.subframe.SubFrameMod.serverChatLine(true);
    }

    @Inject(method = "handleChat", at = @At("RETURN"), require = 0)
    private void subframe$serverLineEnd(S02PacketChat packet, CallbackInfo ci) {
        dev.subframe.SubFrameMod.serverChatLine(false);
    }
}
