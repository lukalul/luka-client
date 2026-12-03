package dev.luka.mixin.render;

import dev.luka.module.render.NameTagCache;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * World text drawn from a Component (name tags, holograms). Display order without java.text.Bidi for plain left-to-right
 * text (NameTagCache.order; off with -Dluka.fastNameTags=false), and "Fast name tags": a kept name tag component draws
 * its kept layout (NameTagCache.draw). Only this drawing call changes (not chat, menus or text fields).
 */
@Mixin(Font.class)
public abstract class NameTagOrderMixin {
    private static final String DRAW = "drawInBatch(Lnet/minecraft/network/chat/Component;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)V";

    @Redirect(method = DRAW, at = @At(value = "INVOKE", target = "Lnet/minecraft/network/chat/Component;getVisualOrderText()Lnet/minecraft/util/FormattedCharSequence;"),
            require = 0)
    private FormattedCharSequence luka$order(Component text) {
        return NameTagCache.order(text);
    }

    @Inject(method = DRAW, at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$keptTag(Component text, float x, float y, int color, boolean shadow, Matrix4f pose, MultiBufferSource buffers,
            Font.DisplayMode mode, int background, int light, CallbackInfo ci) {
        try {
            if (NameTagCache.draw((Font) (Object) this, text, x, y, color, shadow, pose, buffers, mode, background, light)) ci.cancel();
        } catch (Throwable t) {
            dev.luka.Luka.report("name tag cache", t);
        }
    }
}
