package dev.subframe.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Minecraft.class)
public interface MinecraftAccessor {
    @Accessor("pendingConnection")
    void subframe$setPendingConnection(Connection c);

    @Accessor("pause")
    void subframe$setPause(boolean pause);
}
