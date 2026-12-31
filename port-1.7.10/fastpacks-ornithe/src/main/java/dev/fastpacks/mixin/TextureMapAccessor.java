package dev.fastpacks.mixin;

import java.util.Map;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(TextureMap.class)
public interface TextureMapAccessor {
    @Accessor("mapRegisteredSprites")
    Map<String, TextureAtlasSprite> fastpacks$registered();

    @Accessor("anisotropicFiltering")
    int fastpacks$anisotropy();

    @Accessor("mipmapLevels")
    int fastpacks$mipmaps();

    @Invoker("completeResourceLocation")
    ResourceLocation fastpacks$file(ResourceLocation name, int level);
}
