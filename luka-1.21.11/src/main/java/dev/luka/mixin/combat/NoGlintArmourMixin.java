package dev.luka.mixin.combat;

import dev.luka.module.combat.NoGlintModule;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** No Glint: worn armour (and elytra, horse armour...) asks the stack for foil here. */
@Mixin(EquipmentLayerRenderer.class)
public abstract class NoGlintArmourMixin {
    @Redirect(method = "renderLayers", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;hasFoil()Z"), require = 0)
    private boolean luka$noArmourGlint(ItemStack stack) {
        boolean foil = stack.hasFoil();
        try {
            return foil && !NoGlintModule.hidesArmour();
        } catch (Throwable t) {
            return foil;
        }
    }
}
