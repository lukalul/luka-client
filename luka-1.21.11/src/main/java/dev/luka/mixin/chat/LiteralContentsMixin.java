package dev.luka.mixin.chat;

import dev.luka.module.chat.NickHiderModule;
import net.minecraft.network.chat.contents.PlainTextContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * Nick Hider: the text a literal component hands to drawing and measuring (the styled visit). {@code getString()} uses the
 * other visit and keeps the real name.
 */
@Mixin(PlainTextContents.LiteralContents.class)
public abstract class LiteralContentsMixin {
    @ModifyArg(method = "visit(Lnet/minecraft/network/chat/FormattedText$StyledContentConsumer;Lnet/minecraft/network/chat/Style;)Ljava/util/Optional;",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/network/chat/FormattedText$StyledContentConsumer;accept(Lnet/minecraft/network/chat/Style;Ljava/lang/String;)Ljava/util/Optional;"),
            index = 1, require = 0)
    private String luka$nick(String text) {
        return NickHiderModule.replace(text);
    }
}
