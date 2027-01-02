package dev.fastpacks.gui;

import dev.fastpacks.preview.PackPreview;
import dev.fastpacks.preview.PackPreviewReader;
import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.util.ResourceLocation;

/** In the row of the pack under the mouse: its swords, armor, tools, blocks and so on, one group after the other, in place of the description. */
final class HoverIcons {
    private static final int GROUP_MS = 1100, FADE_MS = 220, SIDE = 18, KEPT = 16;

    interface Reader {
        CompletableFuture<PackPreview> read(File pack);
    }

    private static final class Entry {
        final CompletableFuture<PackPreview> read;
        final List<ResourceLocation> pictures = new ArrayList<ResourceLocation>();

        Entry(CompletableFuture<PackPreview> read) {
            this.read = read;
        }
    }

    private final Minecraft mc = Minecraft.getMinecraft();
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<String, Entry>(16, .75f, true);
    private String shown;
    private int base;
    private long since;

    /** The pack under the mouse, or a null name for none. */
    void over(String name, File pack, Reader reader) {
        if (name == null || !name.equals(shown)) {
            shown = name;
            base = 0;
            since = System.currentTimeMillis() - FADE_MS;
        }
        if (name == null || entries.get(name) != null) return;
        entries.put(name, new Entry(reader.read(pack)));
        for (Iterator<Entry> i = entries.values().iterator(); entries.size() > KEPT; ) {
            Entry oldest = i.next();
            i.remove();
            release(oldest);
        }
    }

    boolean on() {
        return shown != null;
    }

    boolean on(String name) {
        return name.equals(shown);
    }

    /** Straight to the next group. */
    void next() {
        base++;
        since = System.currentTimeMillis() - FADE_MS;
    }

    void draw(int x, int y, int right) {
        Entry e = shown == null ? null : entries.get(shown);
        if (e == null) return;
        PackPreview data = e.read.isCompletedExceptionally() ? null : e.read.getNow(null);
        if (data == null || data.items.isEmpty()) {
            mc.fontRendererObj.drawStringWithShadow(data == null && !e.read.isDone() ? "Loading preview..." : "No item or block textures in this pack", x, y + 5, 0x999999);
            return;
        }
        if (e.pictures.isEmpty()) for (int i = 0; i < data.items.size(); i++) {
                DynamicTexture texture = new DynamicTexture(data.items.get(i).image);
                texture.setBlurMipmapDirect(false, false);
                e.pictures.add(mc.getTextureManager().getDynamicTextureLocation("fastpacks/preview/" + Integer.toHexString((shown + "/" + i).hashCode()), texture));
        }
        long elapsed = Math.max(0, System.currentTimeMillis() - since), t = elapsed % GROUP_MS;
        int group = data.groups.get((base + (int) (elapsed / GROUP_MS)) % data.groups.size());
        float alpha = data.groups.size() == 1 ? 1 : Math.min(1, Math.min(t, GROUP_MS - t) / (float) FADE_MS);
        int at = x;
        for (int i = 0; i < data.items.size() && at + SIDE <= right; i++) if (data.items.get(i).group == group) {
            picture(e.pictures.get(i), at, y, alpha);
            at += SIDE + 4;
        }
        String label = PackPreviewReader.GROUP_LABELS[group];
        // the font takes an alpha under 4 for none given
        if (at + 2 + mc.fontRendererObj.getStringWidth(label) <= right) mc.fontRendererObj.drawStringWithShadow(label, at + 2, y + 5, 0x888888 | Math.max(4, (int) (alpha * 255)) << 24);
        GlStateManager.color(1, 1, 1, 1);
    }

    private void picture(ResourceLocation picture, int x, int y, float alpha) {
        if (alpha <= 0) return;
        Gui.drawRect(x, y, x + SIDE, y + SIDE, (int) (alpha * 40) << 24 | 0xffffff);
        GlStateManager.enableBlend();
        GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
        GlStateManager.color(1, 1, 1, alpha);
        mc.getTextureManager().bindTexture(picture);
        // squares of 16 to 64 pixels: scaled into the slot, not tiled
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer wr = tessellator.getWorldRenderer();
        wr.begin(7, DefaultVertexFormats.POSITION_TEX);
        wr.pos(x, y + SIDE, 0).tex(0, 1).endVertex();
        wr.pos(x + SIDE, y + SIDE, 0).tex(1, 1).endVertex();
        wr.pos(x + SIDE, y, 0).tex(1, 0).endVertex();
        wr.pos(x, y, 0).tex(0, 0).endVertex();
        tessellator.draw();
        GlStateManager.color(1, 1, 1, 1);
    }

    private void release(Entry e) {
        for (ResourceLocation r : e.pictures) mc.getTextureManager().deleteTexture(r);
    }

    void close() {
        for (Entry e : entries.values()) release(e);
        entries.clear();
        shown = null;
    }
}
