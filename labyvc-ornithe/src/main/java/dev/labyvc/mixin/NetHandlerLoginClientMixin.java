package dev.labyvc.mixin;

import dev.labyvc.LabyVcMod;
import net.minecraft.client.network.NetHandlerLoginClient;
import net.minecraft.network.login.server.S02PacketLoginSuccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(NetHandlerLoginClient.class)
public abstract class NetHandlerLoginClientMixin {
    @Inject(method = "handleLoginSuccess", at = @At("RETURN"), require = 0)
    private void labyvc$onLoginSuccess(S02PacketLoginSuccess packet, CallbackInfo ci) {
        LabyVcMod.onConnect();
    }
}
