package dev.customcolors.pack;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.util.ResourceLocation;

/**
 * Pack textures this mod made the game load (HD font sheets, unicode pages, mob alternates). They are
 * dropped from the texture manager before it reloads, so a pack that is gone leaves no broken texture.
 */
public final class OwnTextures {
    private static final Set<ResourceLocation> HANDED_OUT = new HashSet<ResourceLocation>();

    private OwnTextures() {
    }

    public static synchronized void note(ResourceLocation loc) {
        HANDED_OUT.add(loc);
    }

    /**
     * Makes sure {@code loc} draws the pack's picture. When a pack is switched away, the game reloads every texture it
     * knows, finds no file and keeps its missing texture (magenta and black) under that name; switching back to a pack
     * that has the file "reloads" the missing texture, which does nothing, so all text drew as magenta blocks until a
     * restart. A texture still held as missing is loaded again here from the packs now enabled.
     */
    public static void usable(ResourceLocation loc) {
        TextureManager textures = net.minecraft.client.Minecraft.getMinecraft().getTextureManager();
        if (textures != null && textures.getTexture(loc) == net.minecraft.client.renderer.texture.TextureUtil.missingTexture) {
            textures.loadTexture(loc, new net.minecraft.client.renderer.texture.SimpleTexture(loc));
        }
    }

    public static synchronized void forget(TextureManager textures) {
        java.util.Map<Object, Object> table = null;
        try {
            table = ((dev.customcolors.mixin.CcTextureManagerAccess) textures).customcolors$textures();
        } catch (Throwable t) {
            // without the table only the GL texture is freed; usable() repairs what that leaves behind
            dev.customcolors.CustomColorsMod.reportOnce("texture table", t);
        }
        for (ResourceLocation loc : HANDED_OUT) {
            if (textures.getTexture(loc) != null) {
                textures.deleteTexture(loc);
                // deleteTexture leaves the entry here: the reload would load a file that may be gone, and free the
                // old GL name again after it may have been handed to another texture
                if (table != null) {
                    table.remove(loc);
                }
            }
        }
        HANDED_OUT.clear();
    }
}
