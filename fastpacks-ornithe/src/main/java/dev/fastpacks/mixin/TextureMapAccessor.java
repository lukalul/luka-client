package dev.fastpacks.mixin;

import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(TextureMap.class)
public interface TextureMapAccessor {
    @Accessor("mapUploadedSprites")
    Map<String, TextureAtlasSprite> fastpacks$uploaded();

    @Accessor("mapRegisteredSprites")
    Map<String, TextureAtlasSprite> fastpacks$registered();

    @Accessor("listAnimatedSprites")
    List<TextureAtlasSprite> fastpacks$animated();

    @Accessor("mipmapLevels")
    int fastpacks$mipmaps();
}
