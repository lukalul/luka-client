package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.ClientBrandRetriever;
import net.minecraft.client.network.NetHandlerPlayClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The brand the client tells a server when it joins (MC|Brand). The mod loader renames the game's "vanilla" to "fabric",
 * and some servers read "fabric" as a modern client joining through a version translator and kick at once. A 1.7/1.8
 * client says "vanilla", so luka does too.
 */
@Mixin(NetHandlerPlayClient.class)
public abstract class VanillaBrandMixin {
  @ModifyExpressionValue(method = "handleJoinGame",
      at = @At(value = "INVOKE", target = "Lnet/minecraft/client/ClientBrandRetriever;getClientModName()Ljava/lang/String;"),
      require = 0)
  private String cbui$vanillaBrand(String brand) {
    return "vanilla";
  }
}
