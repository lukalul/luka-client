package dev.customcolors.cit;

import net.minecraft.item.Item;
import net.minecraft.nbt.NBTTagCompound;

/** The rules one item stack matched, kept on the stack so a stack drawn every frame is matched only now and then. */
public final class CitState {
    int generation = -1;
    Item item;
    NBTTagCompound tag;
    int damage;
    int size;
    long checkedNs;
    CustomItems.Rule itemRule;
    CustomItems.Rule armorRule;
}
