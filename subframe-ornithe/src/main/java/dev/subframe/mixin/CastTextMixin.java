package dev.subframe.mixin;

import dev.subframe.Cast;
import net.minecraft.client.gui.FontRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Names changed for a clip (Cast): every text the game draws or measures. Priority 1500: after mods that replace the method (a hook of an earlier mixin would go with it). */
@Mixin(value = FontRenderer.class, priority = 1500)
abstract class CastTextMixin {
    @ModifyVariable(method = "renderStringAtPos", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    private String subframe$drawn(String text) {
        return Cast.text(text);
    }

    @ModifyVariable(method = "getStringWidth", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
    private String subframe$measured(String text) {
        return Cast.text(text);
    }
}
