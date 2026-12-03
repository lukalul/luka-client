package dev.luka.mixin.chat;

import dev.luka.gui.ChatTextCache;
import dev.luka.module.chat.ChatModule;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.state.GuiTextRenderState;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix3x2fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * The chat lines' text as the GUI's shared text collector makes it (one hook, two jobs, only while the chat is being drawn,
 * {@link ChatModule#drawing}):
 * <ul><li>Chat "Text shadow" ("Chat text shadow" before luka V2): the collector always asks for a drop shadow; with the
 * setting off it is dropped. (1.21.11's GuiTextRenderState is in client.gui.render.state; the 26.3 package name left over
 * here made this miss until luka V2.)</li>
 * <li>An unchanged line reuses last frame's laid-out state ({@link ChatTextCache}, 2026-12-03: less garbage, fewer GC
 * pauses).</li></ul>
 * Text drawn outside the chat is made exactly as the game makes it.
 */
@Mixin(targets = "net.minecraft.client.gui.GuiGraphics$RenderingTextCollector")
public abstract class ChatTextShadowMixin {
    @Redirect(method = "accept(Lnet/minecraft/client/gui/TextAlignment;IILnet/minecraft/client/gui/ActiveTextCollector$Parameters;Lnet/minecraft/util/FormattedCharSequence;)V",
            at = @At(value = "NEW", target = "(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;Lorg/joml/Matrix3x2fc;IIIIZZLnet/minecraft/client/gui/navigation/ScreenRectangle;)Lnet/minecraft/client/gui/render/state/GuiTextRenderState;"),
            require = 0)
    private GuiTextRenderState luka$chatText(Font font, FormattedCharSequence text, Matrix3x2fc pose, int x, int y, int color, int background,
                                             boolean shadow, boolean includeEmpty, ScreenRectangle scissor) {
        if (!ChatModule.drawing) return new GuiTextRenderState(font, text, pose, x, y, color, background, shadow, includeEmpty, scissor);
        return ChatTextCache.state(font, text, pose, x, y, color, background, shadow && !ChatModule.noShadow(), includeEmpty, scissor);
    }
}
