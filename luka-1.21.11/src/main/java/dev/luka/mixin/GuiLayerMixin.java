package dev.luka.mixin;

import dev.luka.perf.GuiLayerIndex;
import java.util.List;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.state.GuiRenderState;
import net.minecraft.client.gui.render.state.ScreenArea;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** GUI layer overlap checks through a grid instead of every element (see {@link GuiLayerIndex}). */
@Mixin(GuiRenderState.class)
public abstract class GuiLayerMixin {
    @Inject(method = "hasIntersection", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$fastIntersection(ScreenRectangle rect, List<? extends ScreenArea> list, CallbackInfoReturnable<Boolean> cir) {
        if (GuiLayerIndex.OFF) {
            return;
        }
        try {
            cir.setReturnValue(GuiLayerIndex.intersects(rect, list));
        } catch (Throwable t) {
            dev.luka.Luka.report("gui layers", t); // vanilla's own check runs instead
        }
    }

    @Inject(method = "reset", at = @At("HEAD"), require = 0)
    private void luka$resetLayers(CallbackInfo ci) {
        GuiLayerIndex.reset();
    }
}
