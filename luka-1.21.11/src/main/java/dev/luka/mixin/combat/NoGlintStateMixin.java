package dev.luka.mixin.combat;

import dev.luka.module.combat.NoGlintModule;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.world.item.ItemDisplayContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** No Glint: the display context of an item render state (package-private in vanilla). */
@Mixin(ItemStackRenderState.class)
public abstract class NoGlintStateMixin implements NoGlintModule.ContextAccess {
    @Shadow ItemDisplayContext displayContext;

    @Override
    public ItemDisplayContext luka$displayContext() {
        return displayContext;
    }
}
