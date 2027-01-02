package dev.cbui.cosmetics;

import java.util.Random;

/** The fast smaller copies of a cape picture are the same, bit for bit, as averaging in linear light with Math.pow; and the memory limit. */
public final class CapePixelsChecks {
  private CapePixelsChecks() {}

  public static void run() {
    copies();
    budget();
  }

  private static void copies() {
    Random random = new Random(5);
    int[][] sizes = {{352, 272, 4}, {176, 136, 3}, {44, 34, 1}, {22, 17, 0}};
    for (int[] s : sizes) {
      for (int kind = 0; kind < 6; kind++) {
        int[] pixels = picture(random, s[0], s[1], kind), before = pixels.clone();
        int[][] got = CapePixels.levels(pixels, s[0], s[1], s[2]);
        String at = s[0] + "x" + s[1] + ", kind " + kind;
        check(got.length == s[2] + 1, "number of copies, " + at);
        check(got[0] == pixels, "the first copy is the picture itself, " + at);
        for (int i = 0; i < pixels.length; i++) {
          check(before[i] >>> 24 == 0 ? pixels[i] >>> 24 == 0 : pixels[i] == before[i], "visible pixels stay as they are, " + at);
        }
        if (s[2] > 0) hiddenColour(before, pixels, at);
        // the switch between the two ways of averaging looks at the first (levels + 1) pixels only, as the game's own code does
        boolean clear = false;
        for (int i = 0; i <= s[2]; i++) clear |= before[i] >>> 24 == 0;
        int[] above = pixels;
        int w = s[0], h = s[1];
        for (int l = 1; l <= s[2]; l++) {
          int nw = w / 2, nh = h / 2;
          int[] want = new int[nw * nh];
          for (int y = 0; y < nh; y++) {
            for (int x = 0; x < nw; x++) {
              int p = 2 * y * w + 2 * x;
              want[y * nw + x] = slow(new int[] {above[p], above[p + 1], above[p + w], above[p + w + 1]}, clear);
            }
          }
          check(got[l].length == want.length, "size of copy " + l + ", " + at);
          for (int i = 0; i < want.length; i++) {
            check(got[l][i] == want[i], "copy " + l + " pixel " + i + ", " + at + ": " + Integer.toHexString(got[l][i]) + " instead of " + Integer.toHexString(want[i]));
          }
          above = want;
          w = nw;
          h = nh;
        }
      }
    }
  }

  /** Invisible pixels take the average colour of the visible ones, so that smooth filtering has no dark edge. */
  private static void hiddenColour(int[] before, int[] after, String at) {
    long r = 0, g = 0, b = 0, n = 0;
    for (int p : before) {
      if (p >>> 24 == 0) continue;
      r += p >> 16 & 255;
      g += p >> 8 & 255;
      b += p & 255;
      n++;
    }
    if (n == 0) return;
    int want = (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
    for (int i = 0; i < before.length; i++) if (before[i] >>> 24 == 0) check(after[i] == want, "colour of invisible pixels, " + at);
  }

  private static int[] picture(Random random, int w, int h, int kind) {
    int[] p = new int[w * h];
    for (int i = 0; i < p.length; i++) {
      int c = random.nextInt();
      if (kind == 0) c |= 0xFF000000; // any colour, solid
      if (kind == 1) c = 0xFF000000 | c & 0x0F0F0F; // very dark, where one step of light matters most
      if (kind == 2) c = i % w < w / 4 ? c & 0xFFFFFF : c | 0xFF000000; // the clear corner of Minecraft's cape layout
      if (kind == 3) c = c & 0xFFFFFF; // nothing visible
      if (kind == 4) c = i < 16 ? c | 0xFF000000 : c; // see-through pixels, but not among the first
      if (kind == 5) c = 0xFF000000 | (i % w * 255 / w) * 0x010101; // a soft ramp
      p[i] = c;
    }
    return p;
  }

  private static int slow(int[] four, boolean clear) {
    int out = 0;
    for (int shift = 24; shift >= 0; shift -= 8) {
      float sum = 0;
      for (int p : four) if (!clear || p >>> 24 != 0) sum += (float) Math.pow((p >> shift & 255) / 255.0F, 2.2D);
      int v = clear ? (int) (Math.pow(sum / 4.0F, 0.45454545454545453D) * 255.0D)
          : (int) ((float) Math.pow(sum * 0.25D, 0.45454545454545453D) * 255.0D);
      if (clear && shift == 24 && v < 96) v = 0;
      out |= v << shift;
    }
    return out;
  }

  private static void budget() {
    // 352 x 272 with four smaller copies: 95744 + 23936 + 5984 + 1496 + 374 pixels of four bytes
    check(CapePixels.bytes(352, 272, 4, 1) == 510136L, "bytes of one frame");
    check(CapePixels.bytes(352, 272, 4, 24) == 24 * 510136L, "bytes of 24 frames");
    check(CapePixels.bytes(22, 17, 0, 1) == 1496L, "bytes of a small cape");
    check(CapePixels.bytes(1024, 1024, 4, 4000) > Integer.MAX_VALUE, "big sheets do not overflow");
    long one = CapePixels.bytes(352, 272, 4, 24);
    check(CapePixels.framesThatFit(0, one, 24) == 24, "the first animated cape moves");
    check(CapePixels.framesThatFit(CapePixels.BUDGET - one, one, 24) == 24, "exactly full still moves");
    check(CapePixels.framesThatFit(CapePixels.BUDGET - one + 1, one, 24) == 1, "one byte too many: a still picture");
    check(CapePixels.framesThatFit(CapePixels.BUDGET * 2, one, 24) == 1, "never nothing");
    check(CapePixels.framesThatFit(CapePixels.BUDGET, 510136L, 1) == 1, "a still cape is always shown");
    check(CapePixels.BUDGET == 256L << 20, "the limit is 256 MB");
  }

  private static void check(boolean ok, String what) {
    if (!ok) throw new AssertionError("cape pictures: " + what);
  }
}
