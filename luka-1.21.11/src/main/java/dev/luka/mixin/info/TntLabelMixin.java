package dev.luka.mixin.info;

import dev.luka.module.info.TntCountdownModule;
import net.minecraft.client.renderer.entity.TntRenderer;
import net.minecraft.client.renderer.entity.state.TntRenderState;
import net.minecraft.world.entity.item.PrimedTnt;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** TNTCountdown: the fuse label goes into the TNT's render state as its name tag. */
@Mixin(TntRenderer.class)
public abstract class TntLabelMixin {
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/item/PrimedTnt;Lnet/minecraft/client/renderer/entity/state/TntRenderState;F)V",
            at = @At("TAIL"), require = 0)
    private void luka$fuse(PrimedTnt tnt, TntRenderState state, float partialTick, CallbackInfo ci) {
        TntCountdownModule.label(tnt, state, partialTick);
    }
}
