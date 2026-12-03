package dev.luka.mixin;

import dev.luka.perf.DebugTextCache;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** F3: each entry's lines worked out 10 times a second (DebugTextCache); a chunk change or reset starts over. */
@Mixin(DebugScreenOverlay.class)
public abstract class DebugTextMixin {
    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/debug/DebugScreenEntry;display(Lnet/minecraft/client/gui/components/debug/DebugScreenDisplayer;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/chunk/LevelChunk;Lnet/minecraft/world/level/chunk/LevelChunk;)V"),
            require = 0)
    private void luka$cachedLines(DebugScreenEntry entry, DebugScreenDisplayer out, Level level, LevelChunk client, LevelChunk server) {
        DebugTextCache.display(entry, out, level, client, server);
    }

    @Inject(method = {"clearChunkCache", "reset"}, at = @At("TAIL"), require = 0)
    private void luka$startOver(CallbackInfo ci) {
        DebugTextCache.clear();
    }
}
