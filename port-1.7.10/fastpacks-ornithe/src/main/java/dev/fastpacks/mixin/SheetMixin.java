package dev.fastpacks.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.fastpacks.Prepared;
import dev.fastpacks.ReadySheet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.texture.Stitcher;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's sheet takes the places of pictures that were made ready in the background (see ReadySheet). */
@Mixin(TextureMap.class)
public abstract class SheetMixin {
    @Shadow @Final private TextureAtlasSprite missingImage;
    @Shadow private int mipmapLevels;
    @Unique private List<TextureAtlasSprite> fastpacks$wanted;
    @Unique private boolean fastpacks$whole;

    /** At the start and whenever else the game makes its sheet all by itself (see {@link Prepared#whole}). */
    @ModifyVariable(method = "loadTextureAtlas", at = @At(value = "INVOKE", target = "Ljava/util/Map;entrySet()Ljava/util/Set;", ordinal = 0, remap = false), argsOnly = true, require = 0)
    private IResourceManager fastpacks$ahead(IResourceManager from) {
        if (ReadySheet.active != null) return from;
        TextureMapAccessor map = (TextureMapAccessor) this;
        List<ResourceLocation> files = new ArrayList<ResourceLocation>();
        for (String name : map.fastpacks$registered().keySet()) files.add(map.fastpacks$file(new ResourceLocation(name), 0));
        // pictures get a border for that filter before they are made smaller
        IResourceManager ready = Prepared.whole(from, files, map.fastpacks$anisotropy() > 1 ? 0 : mipmapLevels);
        fastpacks$whole = ready != from;
        return ready;
    }

    @Inject(method = "loadTextureAtlas", at = @At("RETURN"), require = 0)
    private void fastpacks$made(IResourceManager from, CallbackInfo ci) {
        if (!fastpacks$whole) return;
        fastpacks$whole = false;
        Prepared.over();
    }

    @WrapOperation(method = "loadTextureAtlas", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/Stitcher;addSprite(Lnet/minecraft/client/renderer/texture/TextureAtlasSprite;)V"), require = 0)
    private void fastpacks$add(Stitcher stitcher, TextureAtlasSprite sprite, Operation<Void> add) {
        ReadySheet.hooks |= ReadySheet.ADD;
        if (ReadySheet.active == null) {
            add.call(stitcher, sprite);
            return;
        }
        if (fastpacks$wanted == null) fastpacks$wanted = new ArrayList<TextureAtlasSprite>();
        if (sprite != missingImage) fastpacks$wanted.add(sprite);
    }

    @WrapOperation(method = "loadTextureAtlas", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/Stitcher;doStitch()V"), require = 0)
    private void fastpacks$stitch(Stitcher stitcher, Operation<Void> stitch) {
        ReadySheet.hooks |= ReadySheet.STITCH;
        List<TextureAtlasSprite> wanted = fastpacks$wanted;
        fastpacks$wanted = null;
        if (ReadySheet.active == null) {
            stitch.call(stitcher);
            return;
        }
        ReadySheet.active.check(wanted, mipmapLevels);
        fastpacks$wanted = wanted;
    }

    @WrapOperation(method = "loadTextureAtlas", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/Stitcher;getStichSlots()Ljava/util/List;"), require = 0)
    private List<TextureAtlasSprite> fastpacks$slots(Stitcher stitcher, Operation<List<TextureAtlasSprite>> slots) {
        ReadySheet.hooks |= ReadySheet.SLOTS;
        if (ReadySheet.active == null) return slots.call(stitcher);
        List<TextureAtlasSprite> wanted = fastpacks$wanted;
        fastpacks$wanted = null;
        return ReadySheet.active.slots(wanted, missingImage);
    }

    @WrapOperation(method = "loadTextureAtlas", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/Stitcher;getCurrentWidth()I"), require = 0)
    private int fastpacks$width(Stitcher stitcher, Operation<Integer> width) {
        ReadySheet.hooks |= ReadySheet.WIDTH;
        return ReadySheet.active == null ? width.call(stitcher) : ReadySheet.active.width();
    }

    @WrapOperation(method = "loadTextureAtlas", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/Stitcher;getCurrentHeight()I"), require = 0)
    private int fastpacks$height(Stitcher stitcher, Operation<Integer> height) {
        ReadySheet.hooks |= ReadySheet.HEIGHT;
        return ReadySheet.active == null ? height.call(stitcher) : ReadySheet.active.height();
    }
}
