package dev.fastpacks.mixin;

import dev.fastpacks.LivePacks;
import net.minecraft.client.gui.GuiIngame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** One small line while other packs load. */
@Mixin(GuiIngame.class)
public abstract class ProgressMixin {
    @Inject(method = "renderGameOverlay", at = @At("RETURN"), require = 0)
    private void fastpacks$progress(float part, boolean screen, int x, int y, CallbackInfo ci) {
        LivePacks.draw();
    }
}
