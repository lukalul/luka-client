package dev.luka.mixin.tickcull;

import dev.luka.perf.TickCull;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Counts the level renderer's entity passes for TickCull: if entities are never collected here, nothing is culled. */
@Mixin(LevelRenderer.class)
public abstract class TickCullPassMixin {
    @Inject(method = "extractVisibleEntities", at = @At("HEAD"))
    private void luka$entityPass(CallbackInfo ci) {
        TickCull.renderPass();
    }
}
