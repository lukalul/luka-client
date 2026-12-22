package dev.cbui.mixin;

import net.minecraft.client.multiplayer.GuiConnecting;
import net.minecraft.client.multiplayer.ServerAddress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The address of a server (its SRV record) is looked up beside the game instead of inside the click on Join: with a slow
 * or blocked DNS the whole window hung for up to several seconds before "Connecting to the server" even showed.
 */
@Mixin(GuiConnecting.class)
public abstract class ConnectLookupMixin {
  /** A port other than 25565 is never looked up, so this costs nothing; the real address follows from the lookup. */
  @Unique private static final String CBUI$LATER = "lookup.invalid:1";
  @Unique private String cbui$address;

  @Shadow private boolean cancel;
  @Shadow private void connect(String host, int port) { }

  @Redirect(method = "<init>(Lnet/minecraft/client/gui/GuiScreen;Lnet/minecraft/client/Minecraft;Lnet/minecraft/client/multiplayer/ServerData;)V",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ServerAddress;m_16211887(Ljava/lang/String;)Lnet/minecraft/client/multiplayer/ServerAddress;"),
      require = 0)
  private ServerAddress cbui$lookUpLater(String address) {
    this.cbui$address = address;
    return ServerAddress.m_16211887(CBUI$LATER);
  }

  @Inject(method = "connect", at = @At("HEAD"), cancellable = true, require = 0)
  private void cbui$lookUp(String host, int port, CallbackInfo ci) {
    final String address = this.cbui$address;
    if (address == null) return;
    this.cbui$address = null;
    ci.cancel();
    Thread t = new Thread("luka server lookup") {
      @Override public void run() {
        ServerAddress found = ServerAddress.m_16211887(address);
        if (!cancel) connect(found.getIP(), found.getPort());
      }
    };
    t.setDaemon(true);
    t.start();
  }
}
