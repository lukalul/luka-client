package dev.labyvc.mixin;

import dev.labyvc.LabyVcMod;
import net.minecraft.client.gui.GuiIngame;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GuiIngame.class)
public abstract class GuiIngameMixin {
    @Inject(method = "renderGameOverlay", at = @At("RETURN"), require = 0)
    private void labyvc$renderOverlay(float partialTicks, CallbackInfo ci) {
        LabyVcMod.onRenderOverlay(partialTicks);
    }
}
