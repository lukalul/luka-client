package dev.luka.mixin.info;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** End tick of one item cooldown (ItemCooldowns.CooldownInstance is package-private). */
@Mixin(targets = "net.minecraft.world.item.ItemCooldowns$CooldownInstance")
public interface CooldownInstanceAccessor {
    @Accessor("endTime")
    int luka$endTime();

    @Accessor("startTime")
    int luka$startTime();
}
