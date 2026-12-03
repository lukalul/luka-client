package dev.luka.gui;

import com.mojang.blaze3d.platform.NativeImage;
import dev.luka.Luka;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * luka's own pictures. Without Fabric API a mod's files are not part of the game's resources, so each PNG is read from
 * luka's jar ({@code assets/luka/<path>}) once and registered as a texture ({@code luka:<path>}).
 */
public final class Tex {
    private static final Map<String, Identifier> IDS = new HashMap<>();
    private static final Map<String, int[]> SIZES = new HashMap<>();

    private Tex() { }

    public static Identifier get(String path) {
        if (IDS.containsKey(path)) return IDS.get(path);
        Identifier id = null;
        try (InputStream in = Luka.class.getResourceAsStream("/assets/luka/" + path)) {
            if (in == null) throw new IllegalStateException("missing assets/luka/" + path);
            NativeImage image = NativeImage.read(in);
            SIZES.put(path, new int[]{image.getWidth(), image.getHeight()});
            id = Identifier.fromNamespaceAndPath("luka", path);
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> "luka/" + path, image));
        } catch (Throwable t) {
            Luka.report("texture " + path, t);
        }
        IDS.put(path, id);
        return id;
    }

    /** The picture's size in pixels ({w, h}), or null when it could not be read. */
    public static int[] size(String path) {
        return get(path) == null ? null : SIZES.get(path);
    }

    /** Draws the whole picture stretched to w x h, tinted (ARGB: 0xB3FFFFFF draws it at 70 %). */
    public static void draw(GuiGraphics g, String path, int x, int y, int w, int h, int tint) {
        Identifier id = get(path);
        if (id == null) return;
        int[] s = SIZES.get(path);
        g.blit(RenderPipelines.GUI_TEXTURED, id, x, y, 0f, 0f, w, h, s[0], s[1], s[0], s[1], tint);
    }

    /** Draws the whole picture stretched to w x h. */
    public static void draw(GuiGraphics g, String path, int x, int y, int w, int h) {
        Identifier id = get(path);
        if (id == null) return;
        int[] s = SIZES.get(path);
        g.blit(RenderPipelines.GUI_TEXTURED, id, x, y, 0f, 0f, w, h, s[0], s[1], s[0], s[1]);
    }
}
