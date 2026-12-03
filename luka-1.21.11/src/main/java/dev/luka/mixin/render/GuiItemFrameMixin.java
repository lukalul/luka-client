package dev.luka.mixin.render;

import dev.luka.module.render.GuiItemCache;
import net.minecraft.client.gui.render.GuiRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** "Fast inventory items": a frame counter for GuiItemCache (unused entries dropped). */
@Mixin(GuiRenderer.class)
public abstract class GuiItemFrameMixin {
    @Inject(method = "render", at = @At("HEAD"), require = 0)
    private void luka$frame(com.mojang.blaze3d.buffers.GpuBufferSlice fog, CallbackInfo ci) {
        GuiItemCache.frame();
    }
}
