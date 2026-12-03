package dev.luka.module.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.luka.Luka;
import dev.luka.mixin.render.BlockEntityRenderersAccessor;
import dev.luka.mixin.render.SignRendererInvoker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.SpriteCoordinateExpander;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;
import net.minecraft.data.AtlasIds;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.WoodType;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Render Tweaks > "Baked sign boards" (2026-12-03, like the "Enhanced Block Entities" mod and luka's 1.8.9 renderer's
 * SignBake): standing and wall signs get a real block model, so their board and post are part of the terrain mesh (built
 * once with the chunk) instead of an entity model drawn every frame. The text stays drawn every frame by the sign
 * renderer (with luka's far-sign bars). The model is captured from the game's own sign model, texture, scale and
 * placement (so it lines up with the text exactly); the sign textures are added to the block atlas
 * (assets/minecraft/atlases/blocks.json). Hanging signs are left as they are. Works with Sodium and VulkanMod (both mesh
 * vanilla block models).
 */
public final class SignBake {
    private static BlockModelShaper shaper;
    private static Map<BlockState, BlockStateModel> original;
    private static boolean applied;
    private static volatile boolean reapplyQueued;
    /** The models of the last wrap, built on the render thread (buildAll). */
    private static List<Baked> pending = List.of();
    private static int buildTries;

    private SignBake() { }

    static boolean wanted() { return RenderTweaks.bakeSigns(); }

    /** BlockModelShaper.replaceCache: the models with sign states wrapped while the setting is on. */
    public static Map<BlockState, BlockStateModel> wrap(BlockModelShaper s, Map<BlockState, BlockStateModel> models) {
        shaper = s;
        original = models;
        applied = wanted();
        if (!applied) return models;
        try {
            Map<BlockState, BlockStateModel> out = new HashMap<>(models);
            List<Baked> made = new ArrayList<>();
            for (Map.Entry<BlockState, BlockStateModel> e : models.entrySet()) {
                if (bakeable(e.getKey())) { Baked b = new Baked(e.getKey(), e.getValue()); out.put(e.getKey(), b); made.add(b); }
            }
            pending = made;
            buildTries = 0;
            Minecraft.getInstance().schedule(SignBake::buildAll);
            return out;
        } catch (Throwable t) {
            Luka.report("baked signs", t);
            applied = false;
            return models;
        }
    }

    static boolean bakeable(BlockState state) {
        return state.getBlock() instanceof SignBlock && !(state.getBlock() instanceof CeilingHangingSignBlock)
                && !(state.getBlock() instanceof WallHangingSignBlock);
    }

    /** True when this sign's board is in the terrain (the sign renderer then draws only the text). Render thread. */
    public static boolean boardBaked(BlockState state) {
        // the switch changed: re-applied as the next game task, not here in the middle of drawing a frame
        if (applied != wanted() && !reapplyQueued) {
            reapplyQueued = true;
            Minecraft.getInstance().schedule(() -> { reapplyQueued = false; if (applied != wanted()) reapply(); }); // queued even on this thread
        }
        if (!applied || shaper == null || !bakeable(state)) return false;
        return shaper.getBlockModel(state) instanceof Baked b && b.ready();
    }

    /**
     * Builds every sign model on the render thread (the model objects are shared with the sign renderer, and VulkanMod's
     * model code keeps transformed vertices in them, so they are never used from a chunk-builder thread), then has the
     * terrain built again so the boards appear in it. Until then chunks use the vanilla (empty) model and the sign
     * renderer keeps drawing the board. Tried again on later frames while the sign renderer or the atlas is not ready
     * (resource reload still running).
     */
    private static void buildAll() {
        List<Baked> list = pending;
        if (list.isEmpty()) return;
        if (!prerequisitesReady()) {
            if (++buildTries < 400) Minecraft.getInstance().schedule(SignBake::buildAll);
            return;
        }
        pending = List.of();
        boolean any = false;
        for (Baked b : list) { b.build(); any |= b.ready(); }
        Minecraft mc = Minecraft.getInstance();
        if (any && mc.level != null && mc.levelRenderer != null) mc.levelRenderer.allChanged();
    }

    private static boolean prerequisitesReady() {
        try {
            Minecraft mc = Minecraft.getInstance();
            BlockEntityRenderer<?, ?> r = ((BlockEntityRenderersAccessor) mc.getBlockEntityRenderDispatcher()).luka$renderers().get(BlockEntityType.SIGN);
            if (!(r instanceof SignRendererInvoker signs)) return false;
            var atlas = mc.getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);
            TextureAtlasSprite oak = atlas.getSprite(signs.luka$signMaterial(WoodType.OAK).texture());
            return oak != null && !oak.contents().name().equals(atlas.missingSprite().contents().name());
        } catch (Throwable t) {
            return false;
        }
    }

    /** The setting changed: models swapped and the terrain built again. */
    private static void reapply() {
        if (shaper == null || original == null) { applied = wanted(); return; }
        shaper.replaceCache(original); // wraps again (or not) through BlockModelShaperMixin
        Minecraft mc = Minecraft.getInstance();
        if (mc.levelRenderer != null) mc.levelRenderer.allChanged();
    }

    /** A sign state's model: the board quads, captured on the render thread after a reload (buildAll). */
    static final class Baked implements BlockStateModel {
        private final BlockState state;
        private final BlockStateModel vanilla;
        private volatile List<BakedQuad> quads;
        private volatile BlockModelPart part;
        private volatile boolean failed;

        Baked(BlockState state, BlockStateModel vanilla) { this.state = state; this.vanilla = vanilla; }

        boolean ready() { return quads != null && !quads.isEmpty(); }

        @Override public void collectParts(RandomSource random, List<BlockModelPart> parts) {
            // chunk-builder threads: only reads; the quads are made on the render thread (buildAll)
            if (ready()) parts.add(part);
            else vanilla.collectParts(random, parts);
        }

        @Override public TextureAtlasSprite particleIcon() { return vanilla.particleIcon(); }

        synchronized void build() {
            if (quads != null || failed) return;
            try {
                Minecraft mc = Minecraft.getInstance();
                BlockEntityRenderer<?, ?> r = ((BlockEntityRenderersAccessor) mc.getBlockEntityRenderDispatcher()).luka$renderers().get(BlockEntityType.SIGN);
                if (!(r instanceof SignRendererInvoker signs)) { failed = true; return; }
                WoodType wood = SignBlock.getWoodType(state.getBlock());
                Model.Simple model = signs.luka$signModel(state, wood);
                TextureAtlasSprite sprite = mc.getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS).getSprite(signs.luka$signMaterial(wood).texture());
                if (sprite == null || sprite.contents().name().equals(mc.getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS).missingSprite().contents().name())) {
                    failed = true; // the sign textures are not in the block atlas (another pack replaced the list): drawn as before
                    return;
                }
                PoseStack pose = new PoseStack();
                signs.luka$translateSign(pose, -((SignBlock) state.getBlock()).getYRotationDegrees(state), state);
                float s = signs.luka$modelScale();
                pose.scale(s, -s, -s);
                Capture capture = new Capture(sprite);
                model.root().render(pose, new SpriteCoordinateExpander(capture, sprite), 0xF000F0, OverlayTexture.NO_OVERLAY, -1);
                List<BakedQuad> q = List.copyOf(capture.quads);
                part = new Part(q, vanilla.particleIcon());
                quads = q;
            } catch (Throwable t) {
                failed = true;
                Luka.report("baked sign model", t);
            }
        }
    }

    /** The board's one model part (separate class: BlockStateModel and BlockModelPart both have particleIcon, which are
     *  different methods in the game's own names). */
    record Part(List<BakedQuad> quads, TextureAtlasSprite particle) implements BlockModelPart {
        @Override public List<BakedQuad> getQuads(Direction direction) { return direction == null ? quads : List.of(); }
        @Override public boolean useAmbientOcclusion() { return false; }
        @Override public TextureAtlasSprite particleIcon() { return particle; }
    }

    /** Collects the model's vertices four at a time as baked quads. */
    static final class Capture implements VertexConsumer {
        final List<BakedQuad> quads = new ArrayList<>();
        private final TextureAtlasSprite sprite;
        private final Vector3f[] pos = new Vector3f[4];
        private final long[] uv = new long[4];
        private int n;
        private float nx, ny, nz;

        Capture(TextureAtlasSprite sprite) { this.sprite = sprite; }

        @Override
        public void addVertex(float x, float y, float z, int color, float u, float v, int overlay, int light, float nx, float ny, float nz) {
            pos[n] = new Vector3f(x, y, z);
            uv[n] = UVPair.pack(u, v);
            this.nx = nx; this.ny = ny; this.nz = nz;
            if (++n == 4) {
                n = 0;
                quads.add(new BakedQuad(pos[0], pos[1], pos[2], pos[3], uv[0], uv[1], uv[2], uv[3], -1,
                        Direction.getApproximateNearest(this.nx, this.ny, this.nz), sprite, true, 0));
            }
        }

        // the model only uses the call above; these keep the interface whole
        @Override public VertexConsumer addVertex(float x, float y, float z) { return this; }
        @Override public VertexConsumer setColor(int r, int g, int b, int a) { return this; }
        @Override public VertexConsumer setColor(int argb) { return this; }
        @Override public VertexConsumer setUv(float u, float v) { return this; }
        @Override public VertexConsumer setUv1(int u, int v) { return this; }
        @Override public VertexConsumer setUv2(int u, int v) { return this; }
        @Override public VertexConsumer setNormal(float x, float y, float z) { return this; }
        @Override public VertexConsumer setLineWidth(float width) { return this; }
    }
}
