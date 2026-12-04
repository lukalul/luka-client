package dev.cbui.mixin;

import net.minecraft.client.multiplayer.ServerAddress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Servers with several SRV records: the first one that resolves, not just the first one DNS lists ({@link dev.cbui.server.SrvLookup}). */
@Mixin(ServerAddress.class)
public abstract class ServerAddressSrvMixin {
  @Inject(method = "getServerAddress", at = @At("HEAD"), cancellable = true, require = 0)
  private static void cbui$srv(String host, CallbackInfoReturnable<String[]> cir) {
    try {
      String[] found = dev.cbui.server.SrvLookup.resolve(host);
      if (found != null) cir.setReturnValue(found);
    } catch (Throwable ignored) {
      // vanilla's own lookup
    }
  }
}
