package dev.hcfopt.mixin;

import dev.hcfopt.BlockCheckCache;
import net.minecraft.client.multiplayer.WorldClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A client chunk loading or unloading counts as a change of all its blocks for {@link BlockCheckCache}. */
@Mixin(WorldClient.class)
abstract class BlockChangeWorldClientMixin {
    @Inject(method = "doPreChunk", at = @At("HEAD"))
    private void hcfopt$chunkLoadOrUnload(int chunkX, int chunkZ, boolean load, CallbackInfo ci) {
        BlockCheckCache.chunkChanged(chunkX, chunkZ);
    }
}
