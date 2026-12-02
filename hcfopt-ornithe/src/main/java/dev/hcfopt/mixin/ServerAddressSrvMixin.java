package dev.hcfopt.mixin;

import dev.hcfopt.SrvLookup;
import net.minecraft.client.multiplayer.ServerAddress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The server list's SRV lookup goes through {@link SrvLookup}: retried, remembered, no trailing dot. */
@Mixin(ServerAddress.class)
public abstract class ServerAddressSrvMixin {
    @Inject(method = "getServerAddress", at = @At("HEAD"), cancellable = true, require = 0)
    private static void hcfopt$srv(String host, CallbackInfoReturnable<String[]> cir) {
        if (Boolean.getBoolean("luka.vanillaSrv")) return; // for comparisons
        try {
            cir.setReturnValue(SrvLookup.lookup(host));
        } catch (Throwable error) {
            // vanilla's own lookup runs instead
        }
    }
}
