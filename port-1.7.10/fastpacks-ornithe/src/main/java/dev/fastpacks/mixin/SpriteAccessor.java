package dev.fastpacks.mixin;

import java.util.List;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.data.AnimationMetadataSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(TextureAtlasSprite.class)
public interface SpriteAccessor {
    @Accessor("framesTextureData")
    List fastpacks$frames();

    @Accessor("framesTextureData")
    void fastpacks$frames(List value);

    @Accessor("animationMetadata")
    AnimationMetadataSection fastpacks$animation();

    @Accessor("animationMetadata")
    void fastpacks$animation(AnimationMetadataSection value);

    @Accessor("useAnisotropicFiltering")
    void fastpacks$smooth(boolean value);

    @Accessor("rotated")
    boolean fastpacks$rotated();

    @Accessor("frameCounter")
    void fastpacks$frame(int value);

    @Accessor("tickCounter")
    void fastpacks$ticks(int value);

    @Invoker("<init>")
    static TextureAtlasSprite fastpacks$make(String name) {
        throw new AssertionError();
    }
}
