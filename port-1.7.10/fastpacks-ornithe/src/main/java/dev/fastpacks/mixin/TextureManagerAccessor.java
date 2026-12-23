package dev.fastpacks.mixin;

import java.util.Map;
import net.minecraft.client.renderer.texture.ITextureObject;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(TextureManager.class)
public interface TextureManagerAccessor {
    @Accessor("mapTextureObjects")
    Map<ResourceLocation, ITextureObject> fastpacks$textures();

    @Accessor("theResourceManager")
    IResourceManager fastpacks$resources();

    @Mutable
    @Accessor("theResourceManager")
    void fastpacks$resources(IResourceManager from);
}
