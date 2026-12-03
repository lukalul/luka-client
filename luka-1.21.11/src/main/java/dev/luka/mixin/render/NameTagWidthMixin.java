package dev.luka.mixin.render;

import dev.luka.module.render.NameTagCache;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.feature.NameTagFeatureRenderer;
import net.minecraft.network.chat.FormattedText;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** "Fast name tags": a kept name tag is measured once per font (NameTagCache.width). */
@Mixin(NameTagFeatureRenderer.Storage.class)
public abstract class NameTagWidthMixin {
    @Redirect(method = "add", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Font;width(Lnet/minecraft/network/chat/FormattedText;)I"),
            require = 0)
    private int luka$width(Font font, FormattedText text) {
        return NameTagCache.width(font, text);
    }
}
