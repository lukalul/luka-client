package dev.luka.mixin.chat;

import dev.luka.module.chat.NumericalEnchantmentsModule;
import net.minecraft.client.resources.language.ClientLanguage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Numerical Enchantments: digits for the level and potency language keys. */
@Mixin(ClientLanguage.class)
public abstract class ClientLanguageMixin {
    @Inject(method = "getOrDefault", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$digits(String key, String fallback, CallbackInfoReturnable<String> cir) {
        String digits = NumericalEnchantmentsModule.lookup(key);
        if (digits != null) cir.setReturnValue(digits);
    }
}
