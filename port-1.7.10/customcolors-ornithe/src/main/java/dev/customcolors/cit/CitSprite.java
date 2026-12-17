package dev.customcolors.cit;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/** An item atlas picture whose name is a pack path (with slashes), which TextureMap.registerIcon refuses. */
final class CitSprite extends TextureAtlasSprite {
    CitSprite(String name) {
        super(name);
    }
}
