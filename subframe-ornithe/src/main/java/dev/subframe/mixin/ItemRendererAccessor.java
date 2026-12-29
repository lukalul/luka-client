package dev.subframe.mixin;

import net.minecraft.client.renderer.ItemRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** How far the held item is raised (1 = fully up): recorded per tick so replays move the hand as it moved. */
@Mixin(ItemRenderer.class)
public interface ItemRendererAccessor {
    @Accessor("equippedProgress") float subframe$getEquipped();
    @Accessor("equippedProgress") void subframe$setEquipped(float value);
    @Accessor("prevEquippedProgress") float subframe$getPrevEquipped();
    @Accessor("itemToRender") void subframe$setItem(net.minecraft.item.ItemStack value);
    @Accessor("equippedItemSlot") void subframe$setItemSlot(int value);
    @Accessor("prevEquippedProgress") void subframe$setPrevEquipped(float value);
}
