package dev.cbui.feature.borders;

import dev.cbui.Cbui;
import dev.cbui.feature.Features;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.util.IIcon;
import net.minecraft.world.IBlockAccess;

/**
 * Block Borders in the world. Chunk builders ask for a face's pattern: which of its four sides and corners join a block of the
 * same kind. Both renderers draw blocks through the game's RenderBlocks, so {@link Face} works for both.
 */
public final class BlockBorders {
  static final String[] COLOURS = {"white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "silver", "cyan", "purple", "blue", "brown", "green", "red", "black"};
  private static final String[] WOODS = {"oak", "spruce", "birch", "jungle", "acacia", "big_oak"};

  // Steps along a face, by side (down, up, north, south, west, east): "right" and "up" as the face is looked at.
  private static final int[] RIGHT_X = {1, 1, -1, 1, 0, 0}, RIGHT_Z = {0, 0, 0, 0, 1, -1};
  private static final int[] UP_Y = {0, 0, 1, 1, 1, 1}, UP_Z = {1, -1, 0, 0, 0, 0};
  private static final int[] OUT_X = {0, 0, 0, 0, -1, 1}, OUT_Y = {-1, 1, 0, 0, 0, 0}, OUT_Z = {0, 0, -1, 1, 0, 0};

  /** Bits of a pattern: the side or corner joins. */
  static final int UP = 1, DOWN = 2, LEFT = 4, RIGHT = 8, UP_LEFT = 16, UP_RIGHT = 32, DOWN_LEFT = 64, DOWN_RIGHT = 128;

  /** Everything the chunk builders read; never changed, only replaced. */
  private static final class Look {
    final byte[] pairs;
    final float[] rects;
    final float thickness;
    final boolean connect;

    Look(byte[] pairs, float[] rects, float thickness, boolean connect) {
      this.pairs = pairs;
      this.rects = rects;
      this.thickness = thickness;
      this.connect = connect;
    }
  }

  private static volatile Look look;
  private static BorderSheet sheet;
  /** For every picture its two cells and its own place on the block sheet, 12 numbers. */
  private static float[] places;
  private static TextureAtlasSprite square;
  private static String shape = "", colours = "";
  private static boolean picturesChanged, listening, asked, cleaned;
  private static long shapeSince;

  private BlockBorders() {}

  // ---------------------------------------------------------------- the block sheet

  private static BlockBordersModule module() { return Features.get(BlockBordersModule.class); }

  /** Before the block sheet is put together: takes a square on it, while the card is on. */
  public static void stitching(TextureMap map) {
    square = null;
    sheet = null;
    look = null;
    BlockBordersModule card = module();
    if (card == null || !card.enabled()) return;
    try {
      square = (TextureAtlasSprite) map.registerIcon("cbui:borders_" + BorderSheet.cellSize() * BorderSheet.SIDE); // no slash allowed
    } catch (Throwable error) {
      Cbui.reportOnce("block borders", error);
    }
  }

  public static void stitched(TextureMap map, int levels) {
    TextureAtlasSprite place = square;
    if (place == null) return;
    try {
      Set<String> names = new LinkedHashSet<>();
      for (Kind kind : kinds()) names.addAll(Arrays.asList(kind.pictures));
      String[] list = names.toArray(new String[0]);
      // with the game's own anisotropic filtering every picture has a margin of 8 around it
      int side = Integer.highestOneBit(place.getIconWidth()), cell = side / BorderSheet.SIDE, margin = (place.getIconWidth() - side) / 2;
      if (cell < 16 || list.length > BorderSheet.MOST) return; // the square's picture did not load
      sheet = new BorderSheet(list, cell, place.getOriginX() + margin, place.getOriginY() + margin, levels);
      places = new float[list.length * 12];
      float u = place.getMinU(), v = place.getMinV();
      float du = (place.getMaxU() - u) / BorderSheet.SIDE, dv = (place.getMaxV() - v) / BorderSheet.SIDE;
      float in = 1f / 16 / cell; // a sixteenth of a pixel, so that rounding never shows the cell next to it
      for (int i = 0; i < list.length; i++) {
        for (int k = 0; k < 2; k++) {
          int column = (i * 2 + k) % BorderSheet.SIDE, row = (i * 2 + k) / BorderSheet.SIDE;
          places[i * 12 + k * 4] = u + du * (column + in);
          places[i * 12 + k * 4 + 1] = u + du * (column + 1 - in);
          places[i * 12 + k * 4 + 2] = v + dv * (row + in);
          places[i * 12 + k * 4 + 3] = v + dv * (row + 1 - in);
        }
        TextureAtlasSprite own = map.getAtlasSprite(list[i]);
        places[i * 12 + 8] = own.getMinU();
        places[i * 12 + 9] = own.getMaxU();
        places[i * 12 + 10] = own.getMinV();
        places[i * 12 + 11] = own.getMaxV();
      }
      BlockBordersModule card = module();
      paint(card, true);
      take(card);
    } catch (Throwable error) {
      sheet = null;
      look = null;
      Cbui.reportOnce("block borders", error);
    }
  }

  private static void paint(BlockBordersModule card, boolean all) {
    colours = coloursOf(card);
    picturesChanged = false;
    cleaned = card.clean.get();
    if (all) sheet.paint(card.clean.get(), card.style.get(), card.color.get(), card.shade.get() / 100f);
    else sheet.tint(card.style.get(), card.color.get(), card.shade.get() / 100f);
  }

  private static String coloursOf(BlockBordersModule card) {
    return card.style.get() + card.color.get() + "," + card.shade.get();
  }

  // ---------------------------------------------------------------- settings

  private static final class Kind {
    final String block;
    final int meta;
    /** One picture for all sides, or those of the bottom, the top and the sides. */
    final String[] pictures;
    final java.util.function.Predicate<BlockBordersModule> on;

    Kind(java.util.function.Predicate<BlockBordersModule> on, String block, int meta, String... pictures) {
      this.on = on;
      this.block = block;
      this.meta = meta;
      this.pictures = pictures;
    }
  }

  private static List<Kind> kinds;

  private static List<Kind> kinds() {
    if (kinds != null) return kinds;
    List<Kind> list = new ArrayList<>();
    list.add(new Kind(m -> m.glass.get(), "glass", 0, "glass"));
    for (int i = 0; i < 16; i++) {
      list.add(new Kind(m -> m.stainedGlass.get(), "stained_glass", i, "glass_" + COLOURS[i]));
      list.add(new Kind(m -> m.wool.get(), "wool", i, "wool_colored_" + COLOURS[i]));
      list.add(new Kind(m -> m.clay.get(), "stained_hardened_clay", i, "hardened_clay_stained_" + COLOURS[i]));
    }
    list.add(new Kind(m -> m.clay.get(), "hardened_clay", 0, "hardened_clay"));
    for (int i = 0; i < WOODS.length; i++) list.add(new Kind(m -> m.planks.get(), "planks", i, "planks_" + WOODS[i]));
    list.add(new Kind(m -> m.endStone.get(), "end_stone", 0, "end_stone"));
    list.add(new Kind(m -> m.obsidian.get(), "obsidian", 0, "obsidian"));
    list.add(new Kind(m -> m.stone.get(), "stone", 0, "stone"));
    list.add(new Kind(m -> m.stone.get(), "cobblestone", 0, "cobblestone"));
    list.add(new Kind(m -> m.stone.get(), "stonebrick", 0, "stonebrick"));
    list.add(new Kind(m -> m.stone.get(), "brick_block", 0, "brick"));
    list.add(new Kind(m -> m.stone.get(), "sandstone", 0, "sandstone_bottom", "sandstone_top", "sandstone_normal"));
    for (String mineral : new String[] {"iron", "gold", "diamond", "emerald", "lapis", "redstone", "coal"}) {
      list.add(new Kind(m -> m.minerals.get(), mineral + "_block", 0, mineral + "_block"));
    }
    return kinds = list;
  }

  /** Makes what the chunk builders read from the card's settings. */
  private static void take(BlockBordersModule card) {
    shape = shapeOf(card);
    if (sheet == null || !card.enabled()) {
      look = null;
      return;
    }
    List<String> names = Arrays.asList(sheet.names);
    byte[] pairs = new byte[65536 * 6];
    for (Kind kind : kinds()) {
      Block block = kind.on.test(card) ? Block.getBlockFromName("minecraft:" + kind.block) : null;
      if (block == null) continue;
      int raw = Block.getIdFromBlock(block) << 4 | kind.meta;
      for (int face = 0; face < 6; face++) {
        String picture = kind.pictures[kind.pictures.length == 1 ? 0 : Math.min(face, 2)];
        pairs[raw * 6 + face] = (byte) (names.indexOf(picture) + 1);
      }
    }
    look = new Look(pairs, places, card.thickness.get() / 16f, card.connect.get());
  }

  private static String shapeOf(BlockBordersModule card) {
    if (!card.enabled()) return "off";
    StringBuilder out = new StringBuilder().append(card.thickness.get()).append(card.connect.get()).append(card.clean.get());
    for (Kind kind : kinds()) out.append(kind.on.test(card) ? '1' : '0');
    return out.toString();
  }

  /** Every tick. A new colour is only painted; the rest builds the chunks again, once a slider rests. */
  static void sync(BlockBordersModule card) {
    try {
      Minecraft mc = Minecraft.getMinecraft();
      if (!listening && mc.getResourceManager() instanceof IReloadableResourceManager) {
        listening = true;
        ((IReloadableResourceManager) mc.getResourceManager()).registerReloadListener(manager -> picturesChanged = true);
        picturesChanged = false;
      }
      if (!card.enabled()) {
        asked = false;
        if (look != null) {
          take(card);
          reload(mc);
        }
        return;
      }
      if (sheet == null) {
        if (asked) return; // once: it did not work out
        asked = true;
        mc.refreshResources();
        return;
      }
      if (picturesChanged) paint(card, true);
      else if (!coloursOf(card).equals(colours)) paint(card, false);
      String now = shapeOf(card);
      if (now.equals(shape)) {
        shapeSince = 0;
        return;
      }
      long time = System.currentTimeMillis();
      if (shapeSince == 0 || !now.equals(waiting)) {
        waiting = now;
        shapeSince = time;
      }
      if (time - shapeSince < 200) return;
      shapeSince = 0;
      if (card.clean.get() != cleaned) paint(card, true);
      take(card);
      reload(mc);
    } catch (Throwable error) {
      Cbui.reportOnce("block borders", error);
    }
  }

  private static String waiting = "";

  private static void reload(Minecraft mc) {
    if (mc.renderGlobal != null && mc.theWorld != null) mc.renderGlobal.loadRenderers();
  }

  // ---------------------------------------------------------------- chunk builders

  private static int raw(IBlockAccess world, int x, int y, int z) {
    return Block.getIdFromBlock(world.getBlock(x, y, z)) << 4 | world.getBlockMetadata(x, y, z) & 15;
  }

  /** The pattern of a side, -1 when the same block is in front of it. */
  private static int pattern(Look now, IBlockAccess world, int raw, int x, int y, int z, int face) {
    if (raw(world, x + OUT_X[face], y + OUT_Y[face], z + OUT_Z[face]) == raw) return -1;
    if (now.thickness <= 0) return 255;
    if (!now.connect) return 0;
    int pattern = 0;
    if (joins(world, raw, x, y, z, face, 0, 1)) pattern |= UP;
    if (joins(world, raw, x, y, z, face, 0, -1)) pattern |= DOWN;
    if (joins(world, raw, x, y, z, face, -1, 0)) pattern |= LEFT;
    if (joins(world, raw, x, y, z, face, 1, 0)) pattern |= RIGHT;
    if ((pattern & (UP | LEFT)) == (UP | LEFT) && joins(world, raw, x, y, z, face, -1, 1)) pattern |= UP_LEFT;
    if ((pattern & (UP | RIGHT)) == (UP | RIGHT) && joins(world, raw, x, y, z, face, 1, 1)) pattern |= UP_RIGHT;
    if ((pattern & (DOWN | LEFT)) == (DOWN | LEFT) && joins(world, raw, x, y, z, face, -1, -1)) pattern |= DOWN_LEFT;
    if ((pattern & (DOWN | RIGHT)) == (DOWN | RIGHT) && joins(world, raw, x, y, z, face, 1, -1)) pattern |= DOWN_RIGHT;
    return pattern;
  }

  /** The same block, with nothing of its kind in front of it. */
  private static boolean joins(IBlockAccess world, int raw, int x, int y, int z, int face, int right, int up) {
    x += RIGHT_X[face] * right;
    y += UP_Y[face] * up;
    z += RIGHT_Z[face] * right + UP_Z[face] * up;
    return raw(world, x, y, z) == raw && raw(world, x + OUT_X[face], y + OUT_Y[face], z + OUT_Z[face]) != raw;
  }

  /** Whether piece column {@code i}, row {@code j} (0 left or bottom, 1 middle, 2 right or top) belongs to the border. */
  static boolean edge(int pattern, int i, int j) {
    if (i == 0 && (pattern & LEFT) == 0 || i == 2 && (pattern & RIGHT) == 0) return true;
    if (j == 0 && (pattern & DOWN) == 0 || j == 2 && (pattern & UP) == 0) return true;
    if (i == 1 || j == 1) return false;
    return (pattern & (i == 0 ? j == 0 ? DOWN_LEFT : UP_LEFT : j == 0 ? DOWN_RIGHT : UP_RIGHT)) == 0;
  }

  private static boolean any(int pattern, boolean column, int at) {
    for (int k = 0; k < 3; k++) if (column ? edge(pattern, at, k) : edge(pattern, k, at)) return true;
    return false;
  }

  public static boolean on() { return look != null; }

  /** One block face taken apart. Every block renderer has its own, chunk threads included. */
  public static final class Face {
    /** Where the pieces of the columns and rows begin and end, along "right" and "up" of the face. */
    public final float[] columns = new float[4], rows = new float[4];
    private final Cell inside = new Cell(), border = new Cell();
    private int pattern, face;

    /** False when this face has no border. */
    public boolean take(IBlockAccess world, Block block, int x, int y, int z, int face) {
      Look now = look;
      if (now == null) return false;
      int raw = Block.getIdFromBlock(block) << 4 | world.getBlockMetadata(x, y, z) & 15;
      if (raw < 0 || raw > 65535) return false;
      int pair = now.pairs[raw * 6 + face];
      if (pair == 0) return false;
      int pattern = pattern(now, world, raw, x, y, z, face);
      if (pattern < 0) return false;
      this.pattern = pattern;
      this.face = face;
      inside.set(now.rects, (pair - 1) * 12);
      border.set(now.rects, (pair - 1) * 12 + 4);
      cut(columns, any(pattern, true, 0), any(pattern, true, 2), now.thickness);
      cut(rows, any(pattern, false, 0), any(pattern, false, 2), now.thickness);
      return true;
    }

    private static void cut(float[] at, boolean first, boolean last, float thick) {
      at[0] = 0;
      at[1] = first ? thick : 0;
      at[2] = last ? 1 - thick : 1;
      at[3] = 1;
    }

    public boolean empty(int i, int j) { return columns[i + 1] <= columns[i] || rows[j + 1] <= rows[j]; }

    public IIcon icon(int i, int j) { return edge(pattern, i, j) ? border : inside; }

    /** The axis (0 x, 1 y, 2 z) that "right" or "up" runs along, and whether it runs backwards. */
    public int rightAxis() { return RIGHT_X[face] != 0 ? 0 : 2; }
    public boolean rightBack() { return RIGHT_X[face] + RIGHT_Z[face] < 0; }
    public int upAxis() { return UP_Y[face] != 0 ? 1 : 2; }
    public boolean upBack() { return UP_Y[face] + UP_Z[face] < 0; }
  }

  /** One cell of the square as a block picture. */
  private static final class Cell implements IIcon {
    private float minU, maxU, minV, maxV;

    void set(float[] rects, int at) {
      minU = rects[at];
      maxU = rects[at + 1];
      minV = rects[at + 2];
      maxV = rects[at + 3];
    }

    @Override public int getIconWidth() { return 16; }
    @Override public int getIconHeight() { return 16; }
    @Override public float getMinU() { return minU; }
    @Override public float getMaxU() { return maxU; }
    @Override public float getInterpolatedU(double at) { return minU + (maxU - minU) * (float) at / 16; }
    @Override public float getMinV() { return minV; }
    @Override public float getMaxV() { return maxV; }
    @Override public float getInterpolatedV(double at) { return minV + (maxV - minV) * (float) at / 16; }
    @Override public String getIconName() { return "cbui:borders"; }
  }
}
