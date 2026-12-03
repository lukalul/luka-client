package dev.luka.mixin.tickcull;

import dev.luka.perf.BlockCheckCache;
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

/** Chunk data, chunk drops and view moves in the client world count as changes for BlockCheckCache. */
@Mixin(ClientChunkCache.class)
public abstract class ChunkDataChangeMixin {
    @Shadow @Final ClientLevel level;

    @Inject(method = "replaceWithPacketData", at = @At("HEAD"))
    private void luka$chunkData(int x, int z, net.minecraft.network.FriendlyByteBuf buf, java.util.Map<?, ?> heightmaps,
                                java.util.function.Consumer<?> blockEntities, CallbackInfoReturnable<?> cir) {
        BlockCheckCache.chunkChanged(level, x, z);
    }

    @Inject(method = "drop", at = @At("HEAD"))
    private void luka$chunkDrop(ChunkPos pos, CallbackInfo ci) {
        BlockCheckCache.chunkChanged(level, pos.x, pos.z);
    }

    @Inject(method = {"updateViewCenter", "updateViewRadius"}, at = @At("HEAD"))
    private void luka$view(CallbackInfo ci) {
        BlockCheckCache.worldChanged();
    }
}
