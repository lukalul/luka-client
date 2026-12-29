package dev.cbui.render;

import dev.cbui.config.GlobalOptions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.renderer.block.model.BlockFaceUV;
import net.minecraft.client.renderer.block.model.BlockPart;
import net.minecraft.client.renderer.block.model.BlockPartFace;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.EnumFacing;
import org.lwjgl.util.vector.Vector3f;

/**
 * Item stitching: closes the see-through slits along the pixels of flat items (held, dropped, in frames).
 *
 * An item is one picture on the front, one on the back and thin walls along the pixel edges. The picture's place on the
 * atlas is 0.01 pixel smaller on each side, so its pixels end up to that much before or behind the walls, which stand on
 * the exact edge. Here the walls are made from the item's pixels: the outline, moved INSIDE under the picture. Each wall ends
 * where the next one starts, and takes its colours from inside its own pixels, never from the edge, where the empty
 * pixel beside it may be read.
 */
public final class ItemStitching {
  public static final String KEY = "item_stitching";
  /** How far under the picture the walls stand, and how far from a pixel's edge its colour is read; in pixels of the item. */
  private static final float INSIDE = 0.02F, EDGE = 0.015F;
  /** Alpha a pixel needs to be drawn (the alpha test is 0.1). Some packs save their empty pixels with alpha 1. */
  private static final int SOLID = 26;

  private ItemStitching() {}

  /** The walls of one layer in place of those that were made; null leaves them as they are. */
  public static List<BlockPart> walls(TextureAtlasSprite sprite, String layer, int tint) {
    if (!GlobalOptions.animationEnabled(KEY)) return null;
    int width = sprite.getIconWidth(), height = sprite.getIconHeight(), frames = sprite.getFrameCount();
    if (width < 1 || height < 1 || frames < 1) return null;
    int[][] pixels = new int[frames][];
    for (int i = 0; i < frames; i++) {
      int[][] frame = sprite.getFrameTextureData(i);
      if (frame == null || frame.length == 0 || frame[0] == null || frame[0].length < width * height) return null;
      pixels[i] = frame[0];
    }
    List<BlockPart> walls = new ArrayList<BlockPart>();
    for (EnumFacing side : new EnumFacing[] {EnumFacing.UP, EnumFacing.DOWN, EnumFacing.WEST, EnumFacing.EAST}) {
      boolean flat = side == EnumFacing.UP || side == EnumFacing.DOWN;
      int step = side == EnumFacing.UP || side == EnumFacing.WEST ? -1 : 1;
      int slices = flat ? height : width, length = flat ? width : height;
      for (int slice = 0; slice < slices; slice++) {
        int first = -1;
        for (int along = 0; along <= length; along++) {
          boolean shows = along < length && shows(pixels, width, height, flat, along, slice, step);
          if (shows && first < 0) first = along;
          if (shows || first < 0) continue;
          walls.add(wall(side, flat, slice, first, along, solid(pixels, width, height, flat, first - 1, slice + step),
              solid(pixels, width, height, flat, along, slice + step), width, height, layer, tint));
          first = -1;
        }
      }
    }
    return walls;
  }

  /** A wall over the pixels first to end - 1. In an inner corner it reaches on to the next wall, at an outer one it stops short. */
  private static BlockPart wall(EnumFacing side, boolean flat, int slice, int first, int end, boolean innerFirst, boolean innerEnd,
      int width, int height, String layer, int tint) {
    float along = 16.0F / (flat ? width : height), across = 16.0F / (flat ? height : width);
    boolean near = side == EnumFacing.UP || side == EnumFacing.WEST;
    float plane = (near ? slice + INSIDE : slice + 1 - INSIDE) * across, colour = (slice + 0.5F) * across;
    float from = (innerFirst ? first - INSIDE : first + INSIDE) * along, to = (innerEnd ? end + INSIDE : end - INSIDE) * along;
    float colourFrom = (innerFirst ? first + EDGE : first + INSIDE) * along, colourTo = (innerEnd ? end - EDGE : end - INSIDE) * along;
    Vector3f low, high;
    float[] place;
    if (flat) {
      low = new Vector3f(from, 16.0F - plane, 7.5F);
      high = new Vector3f(to, 16.0F - plane, 8.5F);
      place = new float[] {colourFrom, colour, colourTo, colour};
    } else {
      // the picture runs down, the model up
      low = new Vector3f(plane, 16.0F - to, 7.5F);
      high = new Vector3f(plane, 16.0F - from, 8.5F);
      place = new float[] {colour, colourFrom, colour, colourTo};
    }
    BlockPartFace face = new BlockPartFace(null, tint, layer, new BlockFaceUV(place, 0));
    return new BlockPart(low, high, Collections.singletonMap(side, face), null, true);
  }

  /** A solid pixel with an empty one, or the end of the picture, beside it; in any frame of an animated item. */
  private static boolean shows(int[][] frames, int width, int height, boolean flat, int along, int slice, int step) {
    for (int[] pixels : frames) {
      if (solid(pixels, width, height, flat, along, slice) && !solid(pixels, width, height, flat, along, slice + step)) return true;
    }
    return false;
  }

  private static boolean solid(int[][] frames, int width, int height, boolean flat, int along, int slice) {
    for (int[] pixels : frames) if (solid(pixels, width, height, flat, along, slice)) return true;
    return false;
  }

  private static boolean solid(int[] pixels, int width, int height, boolean flat, int along, int slice) {
    int x = flat ? along : slice, y = flat ? slice : along;
    return x >= 0 && y >= 0 && x < width && y < height && pixels[y * width + x] >>> 24 >= SOLID;
  }
}
