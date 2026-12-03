package dev.luka.module.info;

import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/** Walks your carried items: the 36 inventory slots and the offhand (not the armour). */
final class InvScan {
    private InvScan() { }

    static void each(Consumer<ItemStack> out) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        Inventory inv = mc.player.getInventory();
        for (ItemStack stack : inv.getNonEquipmentItems()) if (!stack.isEmpty()) out.accept(stack);
        ItemStack off = mc.player.getOffhandItem();
        if (!off.isEmpty()) out.accept(off);
    }
}
