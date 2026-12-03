package dev.luka.mixin.render;

import dev.luka.module.render.GuiItemCache;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * "Fast inventory items": animated item icons (glint, animated textures) are drawn into the GUI item atlas again at most
 * about every 4 ms instead of on every frame (GuiItemCache.redrawAnimated). Only the first check (whether to draw again)
 * changes; method_71055 is the per-item lambda of GuiRenderer.prepareItemElements.
 */
@Mixin(GuiRenderer.class)
public abstract class GuiAnimatedItemMixin {
    @Redirect(method = "method_71055", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/item/TrackingItemStackRenderState;isAnimated()Z", ordinal = 0), require = 0)
    private boolean luka$redraw(TrackingItemStackRenderState state) {
        return GuiItemCache.redrawAnimated(state.isAnimated());
    }
}
