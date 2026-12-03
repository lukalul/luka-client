package dev.luka.mixin.info;

import java.util.Map;
import net.minecraft.world.item.ItemCooldowns;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Armour status "Shield status": the exact ticks left on the shield's cooldown (an axe disabled it). */
@Mixin(ItemCooldowns.class)
public interface ItemCooldownsAccessor {
    /** Values are ItemCooldowns.CooldownInstance (package-private record), read through {@link CooldownInstanceAccessor}. */
    @Accessor("cooldowns")
    Map<?, ?> luka$cooldowns();

    @Accessor("tickCount")
    int luka$tickCount();
}
