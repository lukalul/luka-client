package dev.luka.module.move;

import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.setting.Setting;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Hide Blocks: blocks that are not drawn. Nothing else about them changes: you still stand on them, bump into them and
 * break them. Only blocks you can walk through (foliage) and glass are ever hidden, so this can never be used to look
 * through walls. In 1.8.9 these were the "Hide foliage" (Performance) and "Clear glass" (Video Settings) options backed by
 * this module; here they are its two settings. The chunk builder asks {@link #hides} (SectionCompilerMixin).
 */
public final class HideBlocksModule extends Module {
    private static final String[] FOLIAGE = {"short_grass", "tall_grass", "fern", "large_fern", "dead_bush", "bush", "short_dry_grass",
            "tall_dry_grass", "sunflower", "lilac", "rose_bush", "peony", "brown_mushroom", "red_mushroom", "vine"};
    private static final String[] COLOURS = {"white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "light_gray",
            "cyan", "purple", "blue", "brown", "green", "red", "black"};
    private static final String OFF = "Off", REGULAR = "Regular glass", ALL = "All glass";
    private static volatile Set<Block> hidden = Collections.emptySet();
    private static volatile boolean foliageFlowers;

    private final Setting.Toggle foliage = add(new Setting.Toggle("Hide foliage", true,
            "Do not draw grass, ferns, flowers, dead bushes, mushrooms and vines"));
    private final Setting.Choice glass = add(new Setting.Choice("Clear glass", OFF,
            "Do not draw glass: regular glass and panes, or stained and tinted glass too", OFF, REGULAR, ALL));

    private String applied = "";

    public HideBlocksModule() {
        super("Hide Blocks", "VISUALS", "Stop drawing foliage and glass (you still collide with them)", false);
    }

    /** Called by the chunk builder (worker threads) for each block about to be drawn. */
    public static boolean hides(BlockState state) {
        if (state == null) return false;
        Set<Block> set = hidden;
        if (set.isEmpty() && !foliageFlowers) return false;
        if (set.contains(state.getBlock())) return true;
        return foliageFlowers && state.is(BlockTags.SMALL_FLOWERS);
    }

    @Override
    public void tick() {
        try {
            boolean hideFoliage = enabled() && foliage.on();
            String glassMode = enabled() ? glass.get() : OFF;
            String signature = hideFoliage + "," + glassMode;
            if (signature.equals(applied)) return;
            boolean first = applied.isEmpty();
            applied = signature;
            Set<Block> table = Collections.newSetFromMap(new IdentityHashMap<>());
            if (hideFoliage) for (String name : FOLIAGE) mark(table, name);
            if (!OFF.equals(glassMode)) {
                mark(table, "glass");
                mark(table, "glass_pane");
                if (ALL.equals(glassMode)) {
                    mark(table, "tinted_glass");
                    for (String c : COLOURS) {
                        mark(table, c + "_stained_glass");
                        mark(table, c + "_stained_glass_pane");
                    }
                }
            }
            boolean any = !table.isEmpty() || hideFoliage;
            boolean wasAny = !hidden.isEmpty() || foliageFlowers;
            hidden = table;
            foliageFlowers = hideFoliage;
            if (!(first && !any) && (any || wasAny) && mc.level != null && mc.levelRenderer != null) mc.levelRenderer.allChanged();
        } catch (Throwable t) {
            Luka.report("hide blocks", t);
        }
    }

    private static void mark(Set<Block> table, String name) {
        BuiltInRegistries.BLOCK.getOptional(Identifier.withDefaultNamespace(name)).ifPresent(block -> {
            if (!(block instanceof LiquidBlock)) table.add(block);
        });
    }
}
