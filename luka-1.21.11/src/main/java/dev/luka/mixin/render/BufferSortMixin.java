package dev.luka.mixin.render;

import dev.luka.module.render.RenderTweaks;
import java.util.IdentityHashMap;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Per-frame quad sorting in the world's buffer source (1.21.11, 2026-12-02). BufferSource sorts every batch of a render type
 * marked sortOnUpload by distance before drawing it. In a crowd of players holding swords that sort was ~17 % of the frame
 * (rig, crowd1211.ps1: item_entity_translucent_cull, entity_translucent and eyes are sorted every frame; held items are
 * nearly all of the cost). Not sorted here:
 *  - eyes (spider/enderman/phantom eyes): drawn with additive blending, so the order never changes the picture;
 *  - held and dropped items (item_entity_translucent_cull) while Render Tweaks' "Fast held items" is on (default): only
 *    see-through item pixels can blend in a different order; opaque pixels write depth as before.
 *  - world text glyphs (sign text: text_polygon_offset; text, text_intensity...) while Render Tweaks' "Fast sign text" is on
 *    (default, 2026-12-03): glyph pixels are solid or clear, so their order never shows (~20 % of the frame near 625 signs).
 * Every other sorted type (see-through entities such as invisible teammates, text backgrounds, see-through name text,
 * beacon beams) is sorted as in vanilla.
 */
@Mixin(MultiBufferSource.BufferSource.class)
public abstract class BufferSortMixin {
    private static final int SORT = 0, ITEMS = 1, NEVER = 2, TEXT = 3;
    /** Render types are made once per texture and kept: each one's kind is worked out once (render thread only). */
    private static final IdentityHashMap<RenderType, Integer> KINDS = new IdentityHashMap<>();

    @Redirect(method = "endBatch(Lnet/minecraft/client/renderer/rendertype/RenderType;Lcom/mojang/blaze3d/vertex/BufferBuilder;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/rendertype/RenderType;sortOnUpload()Z"), require = 0)
    private boolean luka$sort(RenderType type) {
        if (!type.sortOnUpload()) return false;
        Integer kind = KINDS.get(type);
        if (kind == null) {
            String name = type.toString();
            kind = name.startsWith("RenderType[eyes:") ? NEVER : name.startsWith("RenderType[item_entity_translucent_cull:") ? ITEMS
                    // glyph types only: text backgrounds (see-through boxes) and see-through name text stay sorted
                    : name.startsWith("RenderType[text:") || name.startsWith("RenderType[text_polygon_offset:")
                      || name.startsWith("RenderType[text_intensity:") || name.startsWith("RenderType[text_intensity_polygon_offset:") ? TEXT : SORT;
            if (KINDS.size() > 4096) KINDS.clear();
            KINDS.put(type, kind);
        }
        boolean sort = kind == SORT || kind == ITEMS && RenderTweaks.sortItems() || kind == TEXT && RenderTweaks.sortText();
        if (kind == ITEMS) dev.luka.module.render.VulkanModLink.unsortedItems(!sort); // the fork draws them instanced only unsorted
        if (dev.luka.module.render.SortStats.on) {
            String n = type.toString();
            int c = n.indexOf(':');
            dev.luka.module.render.SortStats.count(c > 0 ? n.substring(11, c) : n, sort);
        }
        return sort;
    }
}
