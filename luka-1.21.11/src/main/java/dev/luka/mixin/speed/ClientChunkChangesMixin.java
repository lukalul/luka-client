package dev.luka.mixin.speed;

import dev.luka.perf.BlockChanges;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Chunk data, chunk drops and view changes of the client level count as changes ({@link BlockChanges}). */
@Mixin(ClientChunkCache.class)
abstract class ClientChunkChangesMixin {
    @Shadow @Final ClientLevel level;

    @Inject(method = "replaceWithPacketData", at = @At("HEAD"))
    private void luka$chunkData(int x, int z, net.minecraft.network.FriendlyByteBuf buf, java.util.Map<?, ?> heightmaps, java.util.function.Consumer<?> blockEntities,
            CallbackInfoReturnable<?> cir) {
        BlockChanges.chunkChanged(x, z, this.level.getMinSectionY(), this.level.getMaxSectionY());
    }

    @Inject(method = "drop", at = @At("HEAD"))
    private void luka$chunkDropped(ChunkPos pos, CallbackInfo ci) {
        BlockChanges.chunkChanged(pos.x, pos.z, this.level.getMinSectionY(), this.level.getMaxSectionY());
    }

    @Inject(method = {"updateViewCenter", "updateViewRadius", "<init>"}, at = @At("RETURN"))
    private void luka$viewChanged(CallbackInfo ci) {
        BlockChanges.everythingChanged();
    }
}
