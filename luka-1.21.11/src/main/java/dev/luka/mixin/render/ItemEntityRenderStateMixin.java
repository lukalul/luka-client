package dev.luka.mixin.render;

import dev.luka.module.render.ItemSizeState;
import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Dropped Item Tweaks: the size worked out at extraction travels with the render state to submit. */
@Mixin(ItemEntityRenderState.class)
public abstract class ItemEntityRenderStateMixin implements ItemSizeState {
    @Unique
    private float luka$size = 1f;

    @Override
    public float luka$size() { return luka$size; }

    @Override
    public void luka$setSize(float size) { luka$size = size; }
}
