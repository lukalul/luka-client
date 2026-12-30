package dev.cbui.feature.hideblocks;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.feature.viewoverlays.ViewOverlaysModule;
import net.minecraft.block.Block;
import net.minecraft.block.BlockLiquid;
import net.minecraft.block.material.Material;

/**
 * Blocks that are not drawn, for the "Hide foliage" setting (Performance). Nothing else about the blocks changes: you still
 * stand on them, bump into them and break them. Only blocks you can walk through are ever hidden, so this can never be used
 * to look through walls.
 *
 * <p>This was the "Hide Blocks" mod; its card and its own block lists were removed on 2026-11-13 (Hide foliage covers them).
 * It has no card any more and only runs that setting. The name stays so the mixins and old configs keep working.
 * It also tells the liquids whether to leave out their top ("Clear water" and "Clear lava" of Overlay Tweaks).
 */
public final class HideBlocksModule extends FeatureModule implements Features.Synced {
  /** The in-game "Hide foliage" setting (Performance tab). */
  private static final String[] FOLIAGE = {"tallgrass", "deadbush", "yellow_flower", "red_flower", "double_plant", "brown_mushroom", "red_mushroom", "vine"};

  private static volatile boolean[] hidden = new boolean[4096];
  /** Overlay Tweaks' "Clear water" and "Clear lava": the top of the liquid is not drawn, its sides are. */
  private static volatile boolean waterTop, lavaTop;
  private String applied = "";

  public HideBlocksModule() {
    super("Hide Blocks", false);
  }

  @Override public String category() { return "VISUALS"; }

  /** No card: the setting that uses this lives in Performance. */
  @Override public boolean visible() { return false; }

  public static boolean hides(Block block) {
    int id = Block.getIdFromBlock(block);
    return id >= 0 && id < 4096 && hidden[id];
  }

  /** Whether this liquid is drawn without its top. */
  public static boolean topless(Block liquid) {
    return waterTop && liquid.getMaterial() == Material.water || lavaTop && liquid.getMaterial() == Material.lava;
  }

  /** True when a full block may be hidden, so the faces next to it have to be drawn. Foliage never is. */
  public static boolean anySolid() { return false; }

  /** Runs every tick, so changing the setting brings the blocks back or hides them. */
  private static int appliedPace = Integer.MIN_VALUE;

  @Override public void sync() {
    try {
      // the Vulkan renderer has its own chunk scheduling and cannot see luka's settings, so it reads this
      // only when it changes (2026-12-02: setting it every tick showed up in profiles; System properties are synchronized)
      int pace = dev.cbui.config.GlobalOptions.chunkPace;
      if (pace != appliedPace) {
        appliedPace = pace;
        System.setProperty("luka.chunkPace", Integer.toString(pace));
      }
      boolean foliage = dev.cbui.config.GlobalOptions.hideFoliage;
      boolean water = ViewOverlaysModule.topless(false), lava = ViewOverlaysModule.topless(true);
      String signature = String.valueOf(foliage) + "," + water + "," + lava;
      if (signature.equals(applied)) return;
      boolean first = applied.isEmpty();
      applied = signature;
      boolean[] table = new boolean[4096];
      if (foliage) for (String name : FOLIAGE) mark(table, Block.getBlockFromName("minecraft:" + name));
      boolean any = water || lava;
      for (boolean value : table) any |= value;
      boolean wasAny = waterTop || lavaTop;
      for (boolean value : hidden) wasAny |= value;
      hidden = table;
      waterTop = water;
      lavaTop = lava;
      if (!(first && !any) && (any || wasAny) && mc.renderGlobal != null && mc.theWorld != null) mc.renderGlobal.loadRenderers();
    } catch (Throwable error) {
      Cbui.reportOnce("hide blocks", error);
    }
  }

  private static void mark(boolean[] table, Block block) {
    if (block == null || block instanceof BlockLiquid) return;
    int id = Block.getIdFromBlock(block);
    if (id > 0 && id < 4096) table[id] = true;
  }

  public static HideBlocksModule get() { return Features.get(HideBlocksModule.class); }
}
