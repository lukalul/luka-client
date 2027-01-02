package dev.cbui.feature.inspect;

/** Places an arm box in view space: the hand point lands on {@code hand}, the arm points from {@code elbow}. */
public final class InspectArm {
  private InspectArm() {}

  /**
   * How much longer than normal the arm must be so that its open end stays below the picture's edge; {@code lift}: how
   * much higher than {@code hand} it is drawn.
   */
  public static float reach(float[] hand, float[] elbow, float scale, float lift) {
    float dx = elbow[0] - hand[0], dy = elbow[1] - hand[1], dz = elbow[2] - hand[2];
    float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    float fall = len < 1e-6F ? 0F : (EDGE * dz - dy) / len; // how fast it nears the edge on its way to the elbow
    if (fall < 0.05F) return 1F;
    float needed = (hand[1] - EDGE * hand[2] + 0.12F + lift) / fall / (scale * 10F / 16F);
    return Math.max(1F, Math.min(2.6F, needed));
  }

  /** The picture's lower edge at distance 1: the hand is drawn with a field of view of 70 degrees. */
  private static final float EDGE = 0.72F;

  /**
   * {@code view} times {@code arm}, then enlarged {@code times} times about the eye: the picture stays the same, but the
   * arm is that much farther away, so what is held is always in front of it and never cuts into it.
   */
  public static void behind(float[] view, float[] arm, float times, float[] out) {
    for (int c = 0; c < 4; c++) for (int r = 0; r < 4; r++) {
      float sum = 0;
      for (int k = 0; k < 4; k++) sum += view[k * 4 + r] * arm[c * 4 + k];
      out[c * 4 + r] = r < 3 ? sum * times : sum;
    }
  }

  /** How far an arm placed by {@code m} reaches over the middle of the view to the other side (0: not at all). */
  public static float across(float[] m, float middle, boolean left) {
    float half = Math.abs(middle) < 0.75F ? 1.5F : 2F, most = 0F;
    for (int corner = 0; corner < 8; corner++) {
      float px = middle + ((corner & 1) == 0 ? -half : half), py = (corner & 2) == 0 ? -2F : 10F, pz = (corner & 4) == 0 ? -2F : 2F;
      float x = (m[0] * px + m[4] * py + m[8] * pz) / 16F + m[12];
      most = Math.max(most, left ? x : -x);
    }
    return most;
  }

  /**
   * Column-major matrix for an arm box drawn with its rotation point at 0 and size 1/16. Point (middle, 8, 0) pixels
   * lands on {@code hand}, +y points from {@code elbow} to {@code hand}, and {@code roll} turns the box about its length.
   * {@code stretch} makes it longer towards the elbow; its front end stays where it is.
   */
  public static void matrix(float[] hand, float[] elbow, float roll, float scale, float stretch, float middle, float[] out) {
    float dx = hand[0] - elbow[0];
    float dy = hand[1] - elbow[1];
    float dz = hand[2] - elbow[2];
    float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
    if (len < 1e-6F) {
      dx = 0F;
      dy = 1F;
      dz = 0F;
      len = 1F;
    }
    float ux = dx / len, uy = dy / len, uz = dz / len;
    float along = scale * stretch, back = (stretch * 10F - 2F) / 16F * scale;
    float yx = ux * along, yy = uy * along, yz = uz * along;
    // x = cross(y, view +z), or view +x when parallel
    float cx = uy, cy = -ux, cz = 0F;
    float clen = (float) Math.sqrt(cx * cx + cy * cy + cz * cz);
    float xx, xy, xz;
    if (clen < 1e-6F) {
      xx = 1F;
      xy = 0F;
      xz = 0F;
    } else {
      xx = cx / clen;
      xy = cy / clen;
      xz = cz / clen;
    }
    // z completes the right-handed set
    float zx = xy * uz - xz * uy;
    float zy = xz * ux - xx * uz;
    float zz = xx * uy - xy * ux;
    // roll about the arm's length
    float rad = (float) Math.toRadians(roll);
    float c = (float) Math.cos(rad), s = (float) Math.sin(rad);
    float uxx = uy * xz - uz * xy;
    float uxy = uz * xx - ux * xz;
    float uxz = ux * xy - uy * xx;
    float rxx = (xx * c + uxx * s) * scale;
    float rxy = (xy * c + uxy * s) * scale;
    float rxz = (xz * c + uxz * s) * scale;
    float uzx = uy * zz - uz * zy;
    float uzy = uz * zx - ux * zz;
    float uzz = ux * zy - uy * zx;
    float rzx = (zx * c + uzx * s) * scale;
    float rzy = (zy * c + uzy * s) * scale;
    float rzz = (zz * c + uzz * s) * scale;
    float tx = hand[0] - rxx * (middle / 16F) - ux * back;
    float ty = hand[1] - rxy * (middle / 16F) - uy * back;
    float tz = hand[2] - rxz * (middle / 16F) - uz * back;
    out[0] = rxx; out[1] = rxy; out[2] = rxz; out[3] = 0F;
    out[4] = yx; out[5] = yy; out[6] = yz; out[7] = 0F;
    out[8] = rzx; out[9] = rzy; out[10] = rzz; out[11] = 0F;
    out[12] = tx; out[13] = ty; out[14] = tz; out[15] = 1F;
  }
}
