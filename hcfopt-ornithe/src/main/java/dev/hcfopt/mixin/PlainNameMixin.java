package dev.hcfopt.mixin;

import net.minecraft.util.EnumChatFormatting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Text without a colour code stays as it is, so the search for codes is not needed. The game asks for every living
 * thing in every frame (to find the two names it draws upside down).
 */
@Mixin(EnumChatFormatting.class)
abstract class PlainNameMixin {
    @Inject(method = "getTextWithoutFormattingCodes", at = @At("HEAD"), cancellable = true, require = 0)
    private static void hcfopt$plain(String text, CallbackInfoReturnable<String> cir) {
        if (text != null && text.indexOf('\u00a7') < 0) cir.setReturnValue(text);
    }
}
