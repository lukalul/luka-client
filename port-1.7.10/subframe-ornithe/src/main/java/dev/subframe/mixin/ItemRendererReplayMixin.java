package dev.subframe.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Clips made before the hand's raise was recorded (PlayerState.hand): in a replay the held item only changes through the
 * server's slot updates. A hit on a player wore the sword down on the client at once in the live game (same stack,
 * nothing to re-equip), but the replay only gets the server's copy, which looks like a new item, so the hand would drop
 * and come back up in the middle of the swing. There, only the durability or the count differing is not a new item.
 */
@Mixin(ItemRenderer.class)
abstract class ItemRendererReplayMixin {
    @Shadow private ItemStack itemToRender;
    @Shadow private int equippedItemSlot;

    @Inject(method = "updateEquippedItem", at = @At("HEAD"), require = 0)
    private void subframe$sameItem(CallbackInfo ci) {
        if (!dev.subframe.SubFrameMod.replayWithoutHand()) return;
        EntityPlayer p = Minecraft.getMinecraft().thePlayer;
        if (p == null) return;
        ItemStack now = p.inventory.getCurrentItem(), shown = itemToRender;
        if (now == null || shown == null || now == shown || equippedItemSlot != p.inventory.currentItem) return;
        if (now.getItem() == shown.getItem() && ItemStack.areItemStackTagsEqual(now, shown)) itemToRender = now;
    }
}
