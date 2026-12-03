package dev.luka.mixin.render;

import dev.luka.module.render.GuiLayerIndex;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.state.GuiRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** "Fast inventory items": GUI layer placement from a grid of the chain's elements (GuiLayerIndex; same layers). */
@Mixin(GuiRenderState.class)
public abstract class GuiLayerIndexMixin {
    @Shadow private List<?> strata;

    @Inject(method = "navigateToAboveHighestElementWithIntersectingBounds", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$navigate(ScreenRectangle rect, CallbackInfo ci) {
        try {
            if (GuiLayerIndex.navigate((GuiRenderState) (Object) this, strata.isEmpty() ? null : strata.getLast(), rect)) ci.cancel();
        } catch (Throwable t) {
            dev.luka.Luka.report("gui layer index", t);
        }
    }

    @Inject(method = "reset", at = @At("HEAD"), require = 0)
    private void luka$reset(CallbackInfo ci) {
        GuiLayerIndex.reset();
    }
}
