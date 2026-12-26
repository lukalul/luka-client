package dev.cbui.mixin;

import dev.cbui.feature.oldanimations.OldAnimationsModule;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Dynamic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Argentum's baked item icons would keep the game's own glint: not baked while it is the 1.7 one, hidden or changed. */
@Pseudo
@Mixin(targets = "dev/rdh/argentum/impl/render/gui/hud/item/GuiItemIcons", remap = false)
public abstract class OldAnimationsGuiItemIconsMixin {
  @Dynamic
  @Inject(method = "canBake", at = @At("HEAD"), cancellable = true, remap = false, require = 0)
  private static void cbui$skipLegacyGlint(ItemStack item, CallbackInfoReturnable<Boolean> cir) {
    try {
      if (item != null && item.hasEffect() && (dev.cbui.feature.oldanimations.LegacyGlint.on()
          || dev.cbui.feature.enchantglint.EnchantGlintModule.hidden(true) || dev.cbui.feature.enchantglint.EnchantGlintModule.changed())) cir.setReturnValue(false);
    } catch (Throwable ignored) { }
  }
}
