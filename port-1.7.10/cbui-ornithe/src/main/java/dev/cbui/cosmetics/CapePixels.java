package dev.cbui.cosmetics;

/**
 * Fast smaller copies of a cape picture, the same bit for bit as averaging in linear light with Math.pow. No game classes, so it can
 * run on any thread; nothing is shared between calls.
 */
public final class CapePixels {
  /** Memory kept for cape pictures on the GPU. */
  public static final long BUDGET = 256L << 20;

  private static final double INV = 0.45454545454545453D;
  private static final float[] LIGHT = new float[256];
  private static final float[] SOLID_THRESHOLD = new float[256];
  private static final float[] CLEAR_THRESHOLD = new float[256];
  /** Buckets per unit of the float sum, so a lookup starts close to the answer. */
  private static final int SCALE = 4096;
  private static final int[] SOLID_COARSE = new int[4 * SCALE + 1];
  private static final int[] CLEAR_COARSE = new int[4 * SCALE + 1];

  static {
    for (int v = 0; v < 256; v++) LIGHT[v] = (float) Math.pow(v / 255.0F, 2.2D);
    build(false, SOLID_THRESHOLD, SOLID_COARSE);
    build(true, CLEAR_THRESHOLD, CLEAR_COARSE);
  }

  private CapePixels() {}

  private static int solidValue(float sum) {
    return (int) ((float) Math.pow(sum * 0.25D, INV) * 255.0D);
  }

  private static int clearValue(float sum) {
    return (int) (Math.pow(sum / 4.0F, INV) * 255.0D);
  }

  /** The result only grows with the sum, so the smallest float sum for each value is enough to look it up without Math.pow. */
  private static void build(boolean clear, float[] threshold, int[] coarse) {
    threshold[0] = 0.0F;
    int max = Float.floatToIntBits(4.0F);
    for (int v = 1; v < 256; v++) {
      int lo = 0, hi = max;
      while (lo < hi) {
        int mid = (lo + hi) >>> 1;
        float s = Float.intBitsToFloat(mid);
        int got = clear ? clearValue(s) : solidValue(s);
        if (got >= v) hi = mid;
        else lo = mid + 1;
      }
      threshold[v] = Float.intBitsToFloat(lo);
    }
    for (int i = 0; i < coarse.length; i++) {
      float s = i / (float) SCALE;
      coarse[i] = clear ? clearValue(s) : solidValue(s);
    }
  }

  private static int value(float sum, float[] threshold, int[] coarse) {
    int idx = (int) (sum * (double) SCALE);
    if (idx >= coarse.length) idx = coarse.length - 1;
    int v = coarse[idx];
    while (v < 255 && threshold[v + 1] <= sum) v++;
    return v;
  }

  /**
   * The picture itself (index 0, the same array) and {@code levels} copies, each half as wide and high. Pixels are ARGB rows.
   */
  public static int[][] levels(int[] pixels, int width, int height, int levels) {
    hideInvisible(pixels);
    // the game picks the way once, from the first few pixels of the picture
    boolean clear = false;
    int first = Math.min(pixels.length, levels + 1);
    for (int i = 0; i < first; i++) {
      if (pixels[i] >>> 24 == 0) {
        clear = true;
        break;
      }
    }
    int[][] out = new int[levels + 1][];
    out[0] = pixels;
    int w = width, h = height;
    int[] above = pixels;
    for (int l = 1; l <= levels; l++) {
      int nw = w / 2, nh = h / 2;
      int[] next = new int[nw * nh];
      if (clear) {
        for (int y = 0; y < nh; y++) {
          int row = 2 * y * w;
          int outRow = y * nw;
          for (int x = 0; x < nw; x++) {
            int p = row + 2 * x;
            next[outRow + x] = averageClear(above[p], above[p + 1], above[p + w], above[p + w + 1]);
          }
        }
      } else {
        for (int y = 0; y < nh; y++) {
          int row = 2 * y * w;
          int outRow = y * nw;
          for (int x = 0; x < nw; x++) {
            int p = row + 2 * x;
            next[outRow + x] = averageSolid(above[p], above[p + 1], above[p + w], above[p + w + 1]);
          }
        }
      }
      out[l] = next;
      above = next;
      w = nw;
      h = nh;
    }
    return out;
  }

  /** Invisible pixels take the average colour of the visible ones, so smooth filtering has no dark edge. */
  private static void hideInvisible(int[] pixels) {
    long r = 0, g = 0, b = 0, n = 0;
    int hidden = 0;
    for (int p : pixels) {
      if (p >>> 24 == 0) {
        hidden++;
        continue;
      }
      r += p >> 16 & 255;
      g += p >> 8 & 255;
      b += p & 255;
      n++;
    }
    if (hidden == 0 || n == 0) return;
    int colour = (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
    for (int i = 0; i < pixels.length; i++) {
      if (pixels[i] >>> 24 == 0) pixels[i] = colour;
    }
  }

  private static int averageSolid(int a, int b, int c, int d) {
    int out = 0;
    for (int shift = 24; shift >= 0; shift -= 8) {
      float sum = LIGHT[a >> shift & 255] + LIGHT[b >> shift & 255]
          + LIGHT[c >> shift & 255] + LIGHT[d >> shift & 255];
      out |= value(sum, SOLID_THRESHOLD, SOLID_COARSE) << shift;
    }
    return out;
  }

  private static int averageClear(int a, int b, int c, int d) {
    boolean va = a >>> 24 != 0, vb = b >>> 24 != 0, vc = c >>> 24 != 0, vd = d >>> 24 != 0;
    int out = 0;
    for (int shift = 24; shift >= 0; shift -= 8) {
      float sum = 0.0F;
      if (va) sum += LIGHT[a >> shift & 255];
      if (vb) sum += LIGHT[b >> shift & 255];
      if (vc) sum += LIGHT[c >> shift & 255];
      if (vd) sum += LIGHT[d >> shift & 255];
      int v = value(sum, CLEAR_THRESHOLD, CLEAR_COARSE);
      if (shift == 24 && v < 96) v = 0;
      out |= v << shift;
    }
    return out;
  }

  /** Four bytes per pixel of every copy, times the frames. */
  public static long bytes(int width, int height, int levels, int frames) {
    long total = 0;
    long w = width, h = height;
    for (int l = 0; l <= levels; l++) {
      total += w * h * 4L;
      w /= 2;
      h /= 2;
    }
    return total * frames;
  }

  /** How many frames fit in the budget; a cape always shows at least as a still picture. */
  public static int framesThatFit(long usedBytes, long neededBytes, int frames) {
    return usedBytes + neededBytes <= BUDGET ? frames : 1;
  }
}
