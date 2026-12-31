package dev.fastpacks.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.DefaultResourcePack;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.data.IMetadataSerializer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(Minecraft.class)
public interface MinecraftAccessor {
    @Accessor("metadataSerializer_")
    IMetadataSerializer fastpacks$sections();

    @Accessor("mcDefaultResourcePack")
    DefaultResourcePack fastpacks$own();

    @Accessor("mcResourceManager")
    IReloadableResourceManager fastpacks$manager();
}
