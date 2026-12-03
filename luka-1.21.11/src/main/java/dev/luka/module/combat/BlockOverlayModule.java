package dev.luka.module.combat;

import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.client.renderer.state.BlockOutlineRenderState;
import net.minecraft.client.renderer.state.LevelRenderState;
import net.minecraft.gizmos.GizmoProperties;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.phys.AABB;

/**
 * Block Overlay: the box drawn around the block you look at, replacing vanilla's thin outline. An outline and a translucent fill,
 * each with its own colour and opacity, an optional rainbow, and an option to show through other blocks. Like 1.8 it boxes the
 * block's whole selection bounds. Drawn as a gizmo from LevelExtractor.extractBlockOutline; vanilla's outline state is cleared.
 */
public final class BlockOverlayModule extends Module {
    private final Setting.Toggle outline = add(new Setting.Toggle("Outline", true, "Draw the edges of the block you are looking at."));
    private final Setting.Color outlineColor = add(new Setting.Color("Outline colour", 0xFFFFFFFF, ""));
    private final Setting.Slider width = add(new Setting.Slider("Outline width", 2.5f, 1f, 8f, 0.5f, ""));
    private final Setting.Toggle fill = add(new Setting.Toggle("Fill", true, "Tint the block's faces."));
    private final Setting.Color fillColor = add(new Setting.Color("Fill colour", 0x33FFFFFF, ""));
    private final Setting.Toggle chroma = add(new Setting.Toggle("Chroma", false, "Cycle the colours through the rainbow (keeps each colour's opacity)."));
    private final Setting.Slider chromaSpeed = add(new Setting.Slider("Chroma speed", 3f, 1f, 10f, 0.5f, ""));
    private final Setting.Toggle throughWalls = add(new Setting.Toggle("Show through blocks", false,
            "Keep the overlay visible when something is in front of the block."));
    private final Setting.Toggle hideHud = add(new Setting.Toggle("Hide with the HUD", true, "Do not draw the overlay while the HUD is hidden (F1)."));

    private static BlockOverlayModule instance;

    public BlockOverlayModule() {
        super("Block Overlay", "VISUALS", "Custom outline and fill on the block you look at", true);
        instance = this;
    }

    /** After vanilla extracted its block outline: draw luka's instead and clear vanilla's. */
    public static void extracted(LevelRenderState level) {
        BlockOverlayModule m = instance;
        if (m == null || !m.enabled() || level == null) return;
        BlockOutlineRenderState state = level.blockOutlineRenderState;
        if (state == null) return;
        try {
            level.blockOutlineRenderState = null;
            if (m.hideHud.on() && m.mc.options.hideGui) return;
            if (state.shape() == null || state.shape().isEmpty()) return;
            AABB box = state.shape().bounds().move(state.pos()).inflate(0.002);
            int edge = Combat.chroma(m.outlineColor.get(), m.chroma.on(), m.chromaSpeed.get());
            int face = Combat.chroma(m.fillColor.get(), m.chroma.on(), m.chromaSpeed.get());
            boolean doEdge = m.outline.on() && (edge >>> 24) != 0;
            boolean doFill = m.fill.on() && (face >>> 24) != 0;
            if (!doEdge && !doFill) return;
            GizmoStyle style = doEdge && doFill ? GizmoStyle.strokeAndFill(edge, m.width.get(), face)
                    : doEdge ? GizmoStyle.stroke(edge, m.width.get()) : GizmoStyle.fill(face);
            GizmoProperties p = Gizmos.cuboid(box, style);
            if (m.throughWalls.on() && p != null) p.setAlwaysOnTop();
        } catch (Throwable t) {
            level.blockOutlineRenderState = state;
            Luka.report("block overlay", t);
        }
    }
}
