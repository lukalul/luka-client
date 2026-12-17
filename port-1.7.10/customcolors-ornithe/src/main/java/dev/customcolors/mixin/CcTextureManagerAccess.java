package dev.customcolors.mixin;

import java.util.Map;
import net.minecraft.client.renderer.texture.TextureManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * The texture manager's table. On this version deleteTexture only frees the GL texture and keeps the entry, so a
 * dropped pack texture has to be taken out of the table as well.
 */
@Mixin(TextureManager.class)
public interface CcTextureManagerAccess {
    @Accessor("mapTextureObjects")
    Map<Object, Object> customcolors$textures();
}
