package dev.fastpacks.mixin;

import java.util.List;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.data.AnimationMetadataSection;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(TextureAtlasSprite.class)
public interface SpriteAccessor {
    @Accessor("framesTextureData")
    List<int[][]> fastpacks$frames();

    @Accessor("framesTextureData")
    void fastpacks$frames(List<int[][]> value);

    @Accessor("rotated")
    boolean fastpacks$rotated();

    @Accessor("interpolatedFrameData")
    int[][] fastpacks$between();

    @Accessor("animationMetadata")
    AnimationMetadataSection fastpacks$animation();

    @Accessor("animationMetadata")
    void fastpacks$animation(AnimationMetadataSection value);

    @Accessor("interpolatedFrameData")
    void fastpacks$between(int[][] value);

    @Accessor("frameCounter")
    void fastpacks$frame(int value);

    @Accessor("tickCounter")
    void fastpacks$ticks(int value);

    @Invoker("makeAtlasSprite")
    static TextureAtlasSprite fastpacks$make(ResourceLocation name) {
        throw new AssertionError();
    }
}
