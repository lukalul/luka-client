package dev.cbui.feature.borders;

import dev.cbui.Cbui;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureMap;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.util.ResourceLocation;

/**
 * The pictures Block Borders draws with. They lie in one square of the block sheet, 16 by 16 cells: for every block picture one
 * cell without the pack's border and one tinted as the border. A face is put together from pieces of the two, so any thickness
 * works, and another colour only needs the tinted cells painted again.
 */
final class BorderSheet {
  static final int SIDE = 16;
  static final int MOST = SIDE * SIDE / 2;

  final String[] names;
  final int cell, x, y, levels;
  private final int[][] inner, border;
  private final int[] frame;

  /** {@code x} and {@code y} are the square's place on the sheet, {@code levels} the smaller sizes it has. */
  BorderSheet(String[] names, int cell, int x, int y, int levels) {
    this.names = names;
    this.cell = cell;
    this.x = x;
    this.y = y;
    this.levels = levels;
    inner = new int[names.length][];
    border = new int[names.length][];
    frame = new int[names.length];
  }

  /** The cell size for the current pack: that of its wool and glass, 16 to 128. */
  static int cellSize() {
    int size = 16;
    for (String name : new String[] {"wool_colored_white", "glass"}) {
      BufferedImage image = read(name);
      if (image != null) size = Math.max(size, image.getWidth());
    }
    return Math.min(128, Integer.highestOneBit(size));
  }

  private static BufferedImage read(String name) {
    try (InputStream in = Minecraft.getMinecraft().getResourceManager().getResource(new ResourceLocation("textures/blocks/" + name + ".png")).getInputStream()) {
      return javax.imageio.ImageIO.read(in);
    } catch (Exception missing) {
      return null;
    }
  }

  /** Reads the pack's pictures and paints everything. */
  void paint(boolean clean, String style, int color, float shade) {
    Minecraft.getMinecraft().getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
    for (int i = 0; i < names.length; i++) {
      try {
        int[] picture = picture(names[i]);
        frame[i] = frameColour(picture, cell);
        inner[i] = clean ? withoutBorder(picture, cell) : picture;
        upload(i * 2, inner[i]);
      } catch (Throwable error) {
        Cbui.reportOnce("block borders picture", error);
      }
    }
    tint(style, color, shade);
  }

  /** Paints the tinted cells again. */
  void tint(String style, int color, float shade) {
    Minecraft.getMinecraft().getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
    for (int i = 0; i < names.length; i++) {
      if (inner[i] == null) continue;
      if (border[i] == null) border[i] = new int[cell * cell];
      for (int p = 0; p < border[i].length; p++) border[i][p] = tinted(inner[i][p], frame[i], style, color, shade);
      upload(i * 2 + 1, border[i]);
    }
  }

  static int tinted(int pixel, int frame, String style, int color, float shade) {
    int alpha = pixel >>> 24;
    if (style.equals(BlockBordersModule.CUSTOM)) {
      float mix = (color >>> 24) / 255f;
      // see-through pixels have no colour of their own to mix with
      return Math.round(alpha + (255 - alpha) * mix) << 24 | mix(pixel, color, alpha == 0 ? 1f : mix);
    }
    if (alpha < 128) pixel = frame;
    int target = style.equals(BlockBordersModule.DARKER) ? 0 : 0xFFFFFF;
    return Math.max(alpha, 208) << 24 | mix(pixel, target, shade);
  }

  private static int mix(int from, int to, float share) {
    int out = 0;
    for (int shift = 0; shift <= 16; shift += 8) {
      int a = from >> shift & 255, b = to >> shift & 255;
      out |= Math.round(a + (b - a) * share) << shift;
    }
    return out;
  }

  private int[] picture(String name) {
    BufferedImage image = read(name);
    int[] out = new int[cell * cell];
    if (image == null) return out;
    int side = Math.min(image.getWidth(), image.getHeight()); // the first picture of a moving one
    int[] all = image.getRGB(0, 0, side, side, null, 0, side);
    if (side <= cell) {
      for (int py = 0; py < cell; py++) for (int px = 0; px < cell; px++) out[py * cell + px] = all[py * side / cell * side + px * side / cell];
      return out;
    }
    while (side / 2 >= cell) {
      all = half(all, side);
      side /= 2;
    }
    for (int py = 0; py < cell; py++) for (int px = 0; px < cell; px++) out[py * cell + px] = all[py * side / cell * side + px * side / cell];
    return out;
  }

  /** Half the size; see-through pixels do not count for the colour. */
  static int[] half(int[] from, int side) {
    int to = Math.max(1, side / 2);
    int[] out = new int[to * to];
    for (int py = 0; py < to; py++) for (int px = 0; px < to; px++) {
      int a = 0, r = 0, g = 0, b = 0;
      for (int k = 0; k < 4; k++) {
        int c = from[Math.min(side - 1, py * 2 + (k >> 1)) * side + Math.min(side - 1, px * 2 + (k & 1))];
        int alpha = c >>> 24;
        a += alpha;
        r += (c >> 16 & 255) * alpha;
        g += (c >> 8 & 255) * alpha;
        b += (c & 255) * alpha;
      }
      out[py * to + px] = a == 0 ? 0 : (a + 2) / 4 << 24 | r / a << 16 | g / a << 8 | b / a;
    }
    return out;
  }

  /** Mean colour of the outermost ring: what the pack uses for the frame of glass. */
  static int frameColour(int[] picture, int n) {
    long a = 0, r = 0, g = 0, b = 0;
    for (int i = 0; i < n * n; i++) {
      int px = i % n, py = i / n;
      if (px > 0 && py > 0 && px < n - 1 && py < n - 1) continue;
      int alpha = picture[i] >>> 24;
      a += alpha;
      r += (long) (picture[i] >> 16 & 255) * alpha;
      g += (long) (picture[i] >> 8 & 255) * alpha;
      b += (long) (picture[i] & 255) * alpha;
    }
    return a == 0 ? 0xFFC8DCE0 : 0xFF000000 | (int) (r / a) << 16 | (int) (g / a) << 8 | (int) (b / a);
  }

  /** The picture with its border, if it has one, painted over with what is next to it, mirrored. */
  static int[] withoutBorder(int[] picture, int n) {
    int deep = borderDepth(picture, n);
    if (deep == 0) return picture;
    int[] out = new int[n * n];
    for (int py = 0; py < n; py++) for (int px = 0; px < n; px++) out[py * n + px] = picture[mirrored(py, deep, n) * n + mirrored(px, deep, n)];
    return out;
  }

  private static int mirrored(int at, int deep, int n) {
    return at < deep ? 2 * deep - 1 - at : at >= n - deep ? 2 * (n - deep) - 1 - at : at;
  }

  /** How many rings from the outside, at most a fifth of the picture, differ from the middle on all four sides. */
  static int borderDepth(int[] picture, int n) {
    double[] sum = new double[4], square = new double[4], one = new double[4];
    int from = n / 4, to = n - from, count = (to - from) * (to - from);
    for (int py = from; py < to; py++) for (int px = from; px < to; px++) {
      weigh(picture[py * n + px], one);
      for (int c = 0; c < 4; c++) { sum[c] += one[c]; square[c] += one[c] * one[c]; }
    }
    double spread = 0;
    for (int c = 0; c < 4; c++) {
      sum[c] /= count;
      spread += Math.max(0, square[c] / count - sum[c] * sum[c]);
    }
    double enough = Math.max(7, 3.5 * Math.sqrt(spread / n));
    for (int ring = 0; ring < n / 5; ring++) {
      for (int side = 0; side < 4; side++) {
        double[] mean = new double[4];
        for (int i = ring; i < n - ring; i++) {
          int at = side == 0 ? ring * n + i : side == 1 ? (n - 1 - ring) * n + i : side == 2 ? i * n + ring : i * n + n - 1 - ring;
          weigh(picture[at], one);
          for (int c = 0; c < 4; c++) mean[c] += one[c] / (n - 2 * ring);
        }
        double far = 0;
        for (int c = 0; c < 4; c++) far += (mean[c] - sum[c]) * (mean[c] - sum[c]);
        if (Math.sqrt(far) < enough) return ring;
      }
    }
    return n / 5;
  }

  private static void weigh(int pixel, double[] out) {
    double a = (pixel >>> 24) / 255.0;
    out[0] = (pixel >> 16 & 255) * a;
    out[1] = (pixel >> 8 & 255) * a;
    out[2] = (pixel & 255) * a;
    out[3] = a * 255;
  }

  private void upload(int number, int[] pixels) {
    int[][] sizes = new int[levels + 1][];
    sizes[0] = pixels;
    for (int level = 1, side = cell; level <= levels; level++, side = Math.max(1, side / 2)) {
      sizes[level] = side > 1 ? half(sizes[level - 1], side) : Arrays.copyOf(sizes[level - 1], sizes[level - 1].length);
    }
    TextureUtil.uploadTextureMipmap(sizes, cell, cell, x + number % SIDE * cell, y + number / SIDE * cell, false, false);
  }
}
