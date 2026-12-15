package dev.customcolors.mixin;

import dev.customcolors.cit.CitHolder;
import dev.customcolors.cit.CitState;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Gives every item stack a slot for the custom item texture rules it matched ({@link CitState}). */
@Mixin(ItemStack.class)
public abstract class CcItemStackState implements CitHolder {
    @Unique
    private CitState customcolors$cit;

    @Override
    public CitState customcolors$cit() {
        return customcolors$cit;
    }

    @Override
    public void customcolors$cit(CitState state) {
        customcolors$cit = state;
    }
}
