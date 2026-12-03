package dev.luka.module.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.luka.Luka;
import dev.luka.mixin.render.BedRendererAccessor;
import dev.luka.mixin.render.BlockEntityRenderersAccessor;
import dev.luka.mixin.render.ChestRendererAccessor;
import dev.luka.mixin.render.LevelRendererInvoker;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.SpriteCoordinateExpander;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockModelPart;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BedRenderState;
import net.minecraft.client.renderer.blockentity.state.ChestRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.AtlasIds;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.CopperChestBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.TrappedChestBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Render Tweaks > "Baked beds" and "Baked chests" (2026-12-03, the same idea as SignBake): beds and closed chests become
 * part of the terrain mesh (built once with the chunk) instead of an entity model drawn every frame.
 *
 * Beds never move: every bed state gets a block model captured from the game's own bed model, texture and placement, and
 * the bed renderer then draws nothing.
 *
 * Chests open, so they are baked per position, which only Fabric's renderer API gives a model (emitQuads gets the block
 * position; Sodium and VulkanMod both mesh through it; ChestFrapiModel, separate so luka loads without the API). A chest
 * whose lid is moving or open, or that is being broken, is "owned" by the entity renderer: its section is meshed again
 * without the baked chest and the chest renderer draws it as vanilla does; once the lid is shut again it is released, its
 * section is meshed again with the baked chest, and the chest renderer keeps drawing it for a short grace time (until the
 * new mesh is on screen). The chest renderer skips a chest only after its baked quads went into a mesh (bakedAt), so if no
 * mesher calls emitQuads every chest stays drawn as before.
 *
 * Models are captured once on the render thread after each reload (buildAll), never on chunk-builder threads (VulkanMod
 * keeps transformed vertices inside the shared model objects). Textures: entity/bed and entity/chest are added to the
 * block atlas (assets/minecraft/atlases/blocks.json).
 */
public final class BlockEntityBake {
    /** How long the chest renderer still draws a chest after its baked quads went into a new mesh (mesh upload). */
    private static final long GRACE_NS = 200_000_000L;

    private static BlockModelShaper shaper;
    private static Map<BlockState, BlockStateModel> original;
    private static boolean bedsApplied, chestsApplied;
    private static volatile boolean reapplyQueued;
    private static List<Baked> pending = List.of();
    private static int buildTries;

    /** Chest positions drawn by the chest renderer (lid moving/open or being broken): emitQuads leaves them out. */
    private static final Map<Long, Boolean> OWNED = new ConcurrentHashMap<>();
    /** Chest positions whose baked quads went into a mesh, with the time they first did (System.nanoTime). */
    private static final Map<Long, Long> BAKED_AT = new ConcurrentHashMap<>();
    private static ClientLevel trackedLevel;

    private BlockEntityBake() { }

    static boolean bedsWanted() { return RenderTweaks.bakeBeds(); }
    static boolean chestsWanted() { return RenderTweaks.bakeChests() && frapi(); }

    private static Boolean frapi;
    /** True when Fabric's renderer API is there (bundled in Sodium and VulkanMod): chests need emitQuads' position. */
    static boolean frapi() {
        Boolean f = frapi;
        if (f == null) {
            boolean loaded;
            try { loaded = FabricLoader.getInstance().isModLoaded("fabric-renderer-api-v1"); } catch (Throwable t) { loaded = false; }
            frapi = f = loaded;
        }
        return f;
    }

    /** BlockModelShaper.replaceCache: vanilla is the game's models, current what SignBake made of them. */
    public static Map<BlockState, BlockStateModel> wrap(BlockModelShaper s, Map<BlockState, BlockStateModel> vanilla, Map<BlockState, BlockStateModel> current) {
        shaper = s;
        original = vanilla;
        bedsApplied = bedsWanted();
        chestsApplied = chestsWanted();
        BAKED_AT.clear();
        OWNED.clear();
        if (!bedsApplied && !chestsApplied) { pending = List.of(); return current; }
        try {
            Map<BlockState, BlockStateModel> out = new HashMap<>(current);
            List<Baked> made = new ArrayList<>();
            for (Map.Entry<BlockState, BlockStateModel> e : vanilla.entrySet()) {
                BlockState st = e.getKey();
                Baked b = null;
                if (bedsApplied && isBed(st)) b = new BedBaked(st, e.getValue());
                else if (chestsApplied && isChest(st)) b = ChestFrapiModel.create(st, e.getValue());
                if (b != null) { out.put(st, b); made.add(b); }
            }
            pending = made;
            buildTries = 0;
            Minecraft.getInstance().schedule(BlockEntityBake::buildAll);
            return out;
        } catch (Throwable t) {
            Luka.report("baked beds/chests", t);
            bedsApplied = chestsApplied = false;
            return current;
        }
    }

    private static boolean vanillaBlock(Block b) {
        return "minecraft".equals(BuiltInRegistries.BLOCK.getKey(b).getNamespace());
    }

    static boolean isBed(BlockState st) { return st.getBlock() instanceof BedBlock && vanillaBlock(st.getBlock()); }

    static boolean isChest(BlockState st) {
        Block b = st.getBlock();
        return (b instanceof ChestBlock || b instanceof EnderChestBlock) && vanillaBlock(b);
    }

    // ---- switch ----

    /** Client tick (RenderTweaks.tick): a switch is applied even while no bed or chest is drawn (baked ones far away). */
    public static void tick() { if (shaper != null) checkSwitch(); }

    private static void checkSwitch() {
        if ((bedsApplied != bedsWanted() || chestsApplied != chestsWanted()) && !reapplyQueued) {
            reapplyQueued = true;
            Minecraft.getInstance().schedule(() -> {
                reapplyQueued = false;
                if (bedsApplied != bedsWanted() || chestsApplied != chestsWanted()) reapply();
            });
        }
    }

    private static void reapply() {
        if (shaper == null || original == null) { bedsApplied = bedsWanted(); chestsApplied = chestsWanted(); return; }
        shaper.replaceCache(original); // wraps again (or not) through BlockModelShaperMixin
        Minecraft mc = Minecraft.getInstance();
        if (mc.levelRenderer != null) mc.levelRenderer.allChanged();
    }

    // ---- beds (render thread) ----

    /** True when this bed is in the terrain: the bed renderer then draws nothing. */
    public static boolean skipBed(BedRenderState state) {
        checkSwitch();
        if (!bedsApplied || shaper == null || state.blockState == null) return false;
        return shaper.getBlockModel(state.blockState) instanceof BedBaked b && b.ready();
    }

    // ---- chests ----

    /** Chest renderer, render thread: true when the chest is in the terrain and the renderer draws nothing for it. */
    public static boolean skipChest(ChestRenderState state) {
        checkSwitch();
        if (!chestsApplied || shaper == null || state.blockPos == null || state.blockState == null) return false;
        if (!(shaper.getBlockModel(state.blockState) instanceof Baked b) || !b.ready()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != trackedLevel) { trackedLevel = mc.level; OWNED.clear(); BAKED_AT.clear(); }
        long p = state.blockPos.asLong();
        if (state.open > 0f || state.breakProgress != null) {
            // lid moving or open, or being broken: drawn here, and its section meshed again without it
            if (OWNED.put(p, Boolean.TRUE) == null) { BAKED_AT.remove(p); remesh(mc, state.blockPos); }
            return false;
        }
        if (OWNED.remove(p) != null) { BAKED_AT.remove(p); remesh(mc, state.blockPos); return false; }
        Long t = BAKED_AT.get(p);
        return t != null && System.nanoTime() - t > GRACE_NS;
    }

    private static void remesh(Minecraft mc, BlockPos pos) {
        try {
            if (mc.levelRenderer != null) ((LevelRendererInvoker) mc.levelRenderer).luka$setSectionDirty(
                    SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getY()), SectionPos.blockToSectionCoord(pos.getZ()), true);
        } catch (Throwable t) {
            Luka.report("baked chest remesh", t);
        }
    }

    /** emitQuads (chunk-builder threads): the chest's baked part for this position, or null when it is drawn by the renderer. */
    static BlockModelPart chestPart(Baked model, BlockPos pos) {
        long p = pos.asLong();
        if (OWNED.containsKey(p) || !model.ready()) { BAKED_AT.remove(p); return null; }
        BAKED_AT.putIfAbsent(p, System.nanoTime());
        return model.part;
    }

    // ---- building (render thread) ----

    private static void buildAll() {
        List<Baked> list = pending;
        if (list.isEmpty()) return;
        if (!prerequisitesReady()) {
            if (++buildTries < 400) Minecraft.getInstance().schedule(BlockEntityBake::buildAll);
            return;
        }
        pending = List.of();
        boolean any = false;
        for (Baked b : list) { b.build(); any |= b.ready(); }
        Minecraft mc = Minecraft.getInstance();
        if (any && mc.level != null && mc.levelRenderer != null) mc.levelRenderer.allChanged();
    }

    private static Map<BlockEntityType<?>, BlockEntityRenderer<?, ?>> renderers() {
        return ((BlockEntityRenderersAccessor) Minecraft.getInstance().getBlockEntityRenderDispatcher()).luka$renderers();
    }

    private static boolean prerequisitesReady() {
        try {
            Map<BlockEntityType<?>, BlockEntityRenderer<?, ?>> r = renderers();
            if (bedsApplied && !(r.get(BlockEntityType.BED) instanceof BedRendererAccessor)) return false;
            if (chestsApplied && !(r.get(BlockEntityType.CHEST) instanceof ChestRendererAccessor)) return false;
            TextureAtlas atlas = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);
            Material probe = bedsApplied ? Sheets.getBedMaterial(net.minecraft.world.item.DyeColor.RED) : Sheets.CHEST_LOCATION;
            return present(atlas, atlas.getSprite(probe.texture()));
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean present(TextureAtlas atlas, TextureAtlasSprite s) {
        return s != null && !s.contents().name().equals(atlas.missingSprite().contents().name());
    }

    /** The block-atlas sprite for an entity material, or null when it is not in the block atlas (a pack replaced the list). */
    private static TextureAtlasSprite sprite(Material m) {
        TextureAtlas atlas = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);
        TextureAtlasSprite s = atlas.getSprite(m.texture());
        return present(atlas, s) ? s : null;
    }

    private static List<BakedQuad> capture(ModelPart root, PoseStack pose, TextureAtlasSprite sprite) {
        SignBake.Capture capture = new SignBake.Capture(sprite);
        root.render(pose, new SpriteCoordinateExpander(capture, sprite), 0xF000F0, OverlayTexture.NO_OVERLAY, -1);
        return List.copyOf(capture.quads);
    }

    /** A baked state's model: quads captured once on the render thread (buildAll). */
    abstract static class Baked implements BlockStateModel {
        final BlockState state;
        final BlockStateModel vanilla;
        volatile List<BakedQuad> quads;
        volatile BlockModelPart part;
        private volatile boolean failed;

        Baked(BlockState state, BlockStateModel vanilla) { this.state = state; this.vanilla = vanilla; }

        boolean ready() { return quads != null && !quads.isEmpty(); }

        @Override public TextureAtlasSprite particleIcon() { return vanilla.particleIcon(); }

        abstract List<BakedQuad> make();

        synchronized void build() {
            if (quads != null || failed) return;
            try {
                List<BakedQuad> q = make();
                if (q == null) { failed = true; return; }
                part = new SignBake.Part(q, vanilla.particleIcon());
                quads = q;
            } catch (Throwable t) {
                failed = true;
                Luka.report("baked block entity model", t);
            }
        }
    }

    /** A bed half: always baked (beds never move). */
    static final class BedBaked extends Baked {
        BedBaked(BlockState state, BlockStateModel vanilla) { super(state, vanilla); }

        @Override public void collectParts(RandomSource random, List<BlockModelPart> parts) {
            if (ready()) parts.add(part);
            else vanilla.collectParts(random, parts);
        }

        @Override List<BakedQuad> make() {
            if (!(renderers().get(BlockEntityType.BED) instanceof BedRendererAccessor beds)) return null;
            TextureAtlasSprite sprite = sprite(Sheets.getBedMaterial(((BedBlock) state.getBlock()).getColor()));
            if (sprite == null) return null;
            Direction facing = state.getValue(BedBlock.FACING);
            boolean head = state.getValue(BedBlock.PART) == BedPart.HEAD;
            // BedRenderer.preparePose(pose, false, facing): beds in the world are drawn with the "false" offset for both halves
            PoseStack pose = new PoseStack();
            pose.translate(0.0F, 0.5625F, 0.0F);
            pose.mulPose(Axis.XP.rotationDegrees(90.0F));
            pose.translate(0.5F, 0.5F, 0.5F);
            pose.mulPose(Axis.ZP.rotationDegrees(180.0F + facing.toYRot()));
            pose.translate(-0.5F, -0.5F, -0.5F);
            return capture((head ? beds.luka$headModel() : beds.luka$footModel()).root(), pose, sprite);
        }
    }

    /** A chest: its closed model, put into the mesh per position by ChestFrapiModel.emitQuads. */
    static class ChestBaked extends Baked {
        ChestBaked(BlockState state, BlockStateModel vanilla) { super(state, vanilla); }

        // the plain (position-less) path never shows the baked chest: only emitQuads knows whether this chest is shut
        @Override public void collectParts(RandomSource random, List<BlockModelPart> parts) { vanilla.collectParts(random, parts); }

        @Override List<BakedQuad> make() {
            if (!(renderers().get(BlockEntityType.CHEST) instanceof ChestRendererAccessor chests)) return null;
            Block b = state.getBlock();
            ChestType type = state.hasProperty(ChestBlock.TYPE) ? state.getValue(ChestBlock.TYPE) : ChestType.SINGLE;
            // ChestRenderer.getChestMaterial, from the block instead of the block entity
            ChestRenderState.ChestMaterialType mt;
            if (b instanceof EnderChestBlock) mt = ChestRenderState.ChestMaterialType.ENDER_CHEST;
            else if (chests.luka$xmasTextures()) mt = ChestRenderState.ChestMaterialType.CHRISTMAS;
            else if (b instanceof TrappedChestBlock) mt = ChestRenderState.ChestMaterialType.TRAPPED;
            else if (b instanceof CopperChestBlock c) mt = switch (c.getState()) {
                case UNAFFECTED -> ChestRenderState.ChestMaterialType.COPPER_UNAFFECTED;
                case EXPOSED -> ChestRenderState.ChestMaterialType.COPPER_EXPOSED;
                case WEATHERED -> ChestRenderState.ChestMaterialType.COPPER_WEATHERED;
                case OXIDIZED -> ChestRenderState.ChestMaterialType.COPPER_OXIDIZED;
            };
            else mt = ChestRenderState.ChestMaterialType.REGULAR;
            TextureAtlasSprite sprite = sprite(Sheets.chooseMaterial(mt, type));
            if (sprite == null) return null;
            var model = type == ChestType.LEFT ? chests.luka$doubleLeftModel() : type == ChestType.RIGHT ? chests.luka$doubleRightModel() : chests.luka$singleModel();
            float angle = state.getValue(BlockStateProperties.HORIZONTAL_FACING).toYRot();
            PoseStack pose = new PoseStack();
            pose.translate(0.5F, 0.5F, 0.5F);
            pose.mulPose(Axis.YP.rotationDegrees(-angle));
            pose.translate(-0.5F, -0.5F, -0.5F);
            model.setupAnim(0.0F); // lid shut (the renderer sets it again before each draw)
            return capture(model.root(), pose, sprite);
        }
    }
}
