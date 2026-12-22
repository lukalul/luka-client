package dev.cbui.cosmetics;

/**
 * The shape and the mesh of a moving cape. Three lines run down the sheet (left edge, middle, right edge). Each is laid row by
 * row along the pull of {@link CapeMotion}, so it keeps its length, and is steered over the back and the leg behind it instead of
 * being pushed out afterwards. The columns between are blended from the three. Units are sixteenths of a block in the model's
 * space: x towards the left arm, y down, z behind the back. No game types, no allocation after the first use. Render thread only.
 */
public final class CapeSheet {
  private static final int LINES = CapeMotion.LINES, ROWS = CapeMotion.ROWS, COLUMNS = 8;
  /** Half the cape's width and its thickness. */
  private static final float HALF = 5, THICK = 0.7f, SCALE = 1 / 16f;
  /** How soft the cloth lands on the body: the sine of the angle in which it starts to be steered. */
  private static final float SOFT = 0.10f;
  /** Rows above a corner of the body in which its hold on the cloth fades out. */
  private static final float FADE = 1.5f;

  /** Ints of a vertex: position, texture place, normal (bytes), as the game's position-texture-normal format has them. */
  public static final int VERTEX = 6;
  /** Columns and rows per level of detail, near to far. */
  private static final int[] COLUMN_STEP = {1, 2, 4}, ROW_STEP = {1, 2, 4};
  public static final int LEVELS = 3;

  // ---- the body, set per frame

  private static float neckY, neckZ;
  /** The lower corner of the back. */
  private static float waistY, waistZ;
  /** The farthest point the cape can reach on the back of: right leg, left leg, right arm, left arm. */
  private static final float[] endY = new float[4], endZ = new float[4];

  /**
   * The body the cape lies on. lean: how far the torso leans forward (radians). hipY, hipZ: where the legs turn. right, left:
   * the legs' turn, positive to the back; rightArm, leftArm: the same for the arms. torso, leg: from the middle of the part
   * to its back, armour included.
   */
  public static void body(float lean, float hipY, float hipZ, float right, float left, float rightArm, float leftArm, float torso, float leg) {
    float sin = (float) Math.sin(lean), cos = (float) Math.cos(lean);
    // leaning forward the head comes down on the shoulders: the cape begins a little below it
    float below = lean * 2;
    neckY = below * cos - torso * sin;
    neckZ = below * sin + torso * cos;
    waistY = 12 * cos - torso * sin;
    waistZ = 12 * sin + torso * cos;
    end(0, hipY, hipZ, right, leg, 12.2f);
    end(1, hipY, hipZ, left, leg, 12.2f);
    end(2, 2, 0, rightArm, torso, 10.2f);
    end(3, 2, 0, leftArm, torso, 10.2f);
  }

  private static void end(int which, float jointY, float jointZ, float turn, float half, float length) {
    float sin = (float) Math.sin(turn), cos = (float) Math.cos(turn);
    float y = jointY - half * sin, z = jointZ + half * cos;
    float ay = y - neckY, az = z - neckZ;
    // where a cape stretched from the neck to the limb ends, or the limb's own end
    float along = ay * cos + az * sin, room = along * along - ay * ay - az * az + ROWS * ROWS;
    float t = room <= 0 ? 0 : Math.max(0, Math.min(length, (float) Math.sqrt(room) - along));
    endY[which] = y + t * cos;
    endZ[which] = z + t * sin;
  }

  // ---- the three lines

  private static final float[] pulls = new float[CapeMotion.KEY];
  /** Left edge (x = -5, over the right leg), middle, right edge. */
  private static final float[][] lineX = new float[3][LINES], lineY = new float[3][LINES], lineZ = new float[3][LINES];
  /** The middle line's direction, for the folds. */
  private static final float[] alongY = new float[LINES], alongZ = new float[LINES];
  private static float dirY, dirZ;

  /** Steers the direction (dirY, dirZ) so that it does not pass in front of a point. {@code much}: 1 fully, less only partly. */
  private static void steer(float y, float z, float pointY, float pointZ, float much) {
    float y1 = pointY - y, z1 = pointZ - z;
    float d = y1 * y1 + z1 * z1;
    if (y1 <= 0 || dirY <= 0) return; // passed it, or flying above it
    float over = dirZ * y1 - dirY * z1;
    if (over > 0 && over * over >= SOFT * SOFT * d && (z1 >= 0 || much == 1)) return; // well behind it: the usual case
    if (y1 < FADE) much *= y1 / FADE; // let go gently while passing
    d = 1 / (float) Math.sqrt(d);
    y1 *= d;
    z1 *= d;
    if (much < 1) {
      z1 *= much;
      y1 = 1 - much + y1 * much;
      d = 1 / (float) Math.sqrt(y1 * y1 + z1 * z1);
      y1 *= d;
      z1 *= d;
    }
    over = dirZ * y1 - dirY * z1;
    if (over >= SOFT) return;
    over = over <= -SOFT ? 0 : (over + SOFT) * (over + SOFT) / (4 * SOFT);
    float rest = (float) Math.sqrt(1 - over * over);
    dirY = y1 * rest - z1 * over;
    dirZ = z1 * rest + y1 * over;
  }

  // turns of the ripples from one row to the next
  private static final float K1 = 0.42f, K2 = 0.80f, K3 = 0.30f;
  private static final float C1 = (float) Math.cos(K1), S1 = (float) Math.sin(K1), C2 = (float) Math.cos(K2), S2 = (float) Math.sin(K2);
  private static final float C3 = (float) Math.cos(K3), S3 = (float) Math.sin(K3);

  /**
   * Lays the three lines. step: the phase of the walk (radians, two steps are 2 pi). stride: how strongly it walks, 0 to 1.
   * rows: how many rows are laid at once, 1 or 2.
   */
  private static void lines(float step, float stride, int rows) {
    float wind = Math.min(1, pulls[CapeMotion.WIND]), phase = pulls[CapeMotion.PHASE];
    float big = 0.08f + 0.22f * wind, small = 0.02f + 0.20f * wind, bounce = 0.17f * stride;
    for (int line = 0; line < 3; line++) {
      int side = line - 1;
      float[] xs = lineX[line], ys = lineY[line], zs = lineZ[line];
      float x = 0, y = neckY, z = neckZ;
      xs[0] = 0;
      ys[0] = y;
      zs[0] = z;
      // the edges do not ripple at the same moment
      float a1 = phase + side * 0.55f, a2 = phase * 1.7f - side * 1.1f, a3 = 2 * step + side * 0.25f;
      float s1 = (float) Math.sin(a1), c1 = (float) Math.cos(a1), s2 = (float) Math.sin(a2), c2 = (float) Math.cos(a2);
      float s3 = (float) Math.sin(a3), c3 = (float) Math.cos(a3), t;
      for (int i = rows; i < LINES; i += rows) {
        int at = i * CapeMotion.KINDS;
        float s = i / (float) ROWS;
        float dx = pulls[at + CapeMotion.SIDE], dy = pulls[at + CapeMotion.DOWN];
        float dz = pulls[at + CapeMotion.BACK] - side * pulls[at + CapeMotion.TWIST];
        // the ripples run down the cloth: each row is one step behind the row above
        for (int k = 0; k < rows; k++) {
          t = s1 * C1 - c1 * S1; c1 = c1 * C1 + s1 * S1; s1 = t;
          t = s2 * C2 - c2 * S2; c2 = c2 * C2 + s2 * S2; s2 = t;
          t = s3 * C3 - c3 * S3; c3 = c3 * C3 + s3 * S3; s3 = t;
        }
        float ripple = s * (big * s1 + small * s * s2 + bounce * s3);
        float unit = 1 / (float) Math.sqrt((dy * dy + dz * dz + 1e-6f) * (1 + ripple * ripple));
        dirY = (dy - ripple * dz) * unit;
        dirZ = (dz + ripple * dy) * unit;
        dx *= unit;
        // never folded in under the body
        if (dirZ < 0 && dirY > 0) dirZ *= 0.2f;
        steer(y, z, waistY, waistZ, 1);
        float drape = Math.min(1, 0.3f + 1.3f * s);
        // an edge lies over its own leg, and over the other one too once the cape has swung that way
        float across = side == 0 ? drape : Math.min(drape, -side * x * 0.25f);
        if (side <= 0) steer(y, z, endY[0], endZ[0], drape);
        else if (across > 0) steer(y, z, endY[0], endZ[0], across);
        if (side >= 0) steer(y, z, endY[1], endZ[1], drape);
        else if (across > 0) steer(y, z, endY[1], endZ[1], across);
        // swung out to a side it lies on the arm there: judged by where it will be a few rows down
        float reach = x + dx * 6 + side * HALF, outside = side == 0 ? (Math.abs(reach) - 2) * 0.35f : (Math.abs(reach) - 4.3f) * 0.6f;
        if (outside > 0) steer(y, z, endY[reach < 0 ? 2 : 3], endZ[reach < 0 ? 2 : 3], Math.min(1, outside));
        float length = rows / (float) Math.sqrt(dirY * dirY + dirZ * dirZ + dx * dx);
        x += dx * length;
        y += dirY * length;
        z += dirZ * length;
        xs[i] = x;
        ys[i] = y;
        zs[i] = z;
        if (line == 1) {
          alongY[i] = dirY;
          alongZ[i] = dirZ;
        }
      }
    }
    alongY[0] = alongY[rows];
    alongZ[0] = alongZ[rows];
    for (int i = 0; i < LINES; i += rows) {
      // a turned row keeps its width: its ends come closer together sideways
      float deep = lineZ[2][i] - lineZ[0][i], high = lineY[2][i] - lineY[0][i];
      float half = 0.5f * (float) Math.sqrt(Math.max(30, 4 * HALF * HALF - deep * deep - high * high)), middle = lineX[1][i];
      lineX[0][i] = middle - half;
      lineX[2][i] = middle + half;
    }
  }

  // ---- the mesh

  private static final int WIDE = COLUMNS + 1, POINTS = WIDE * LINES;
  private static final float[] px = new float[POINTS], py = new float[POINTS], pz = new float[POINTS];
  /**
   * The corners the quads share, ready to copy: position and packed normal. First the outer face, then the inner one, then the
   * corners of the four edges, which lie in the same places with normals of their own: both sides (outer, inner) and both ends.
   */
  private static final int INNER = POINTS, SIDES = POINTS * 2, ENDS = SIDES + LINES * 4, CORNER = 4;
  private static final int[] corners = new int[(ENDS + WIDE * 4) * CORNER];
  /** Per level of detail: which corner each vertex of the mesh is, as its place in {@code corners}. */
  private static final int[][] order = new int[LEVELS][];
  /** Vertex data per texture layout and level of detail. The texture places in it never change. */
  private static final int[][][] ready = new int[2][LEVELS][];
  private static final float[] folds = new float[WIDE];
  private static final float[] left = new float[WIDE], mid = new float[WIDE], right = new float[WIDE];
  static {
    for (int c = 0; c < WIDE; c++) {
      float u = 2f * c / COLUMNS - 1;
      left[c] = u * (u - 1) / 2;
      mid[c] = 1 - u * u;
      right[c] = u * (u + 1) / 2;
    }
    for (int level = 0; level < LEVELS; level++) order[level] = order(COLUMN_STEP[level], ROW_STEP[level]);
  }

  /** The moving cape of a wearer: vertex data for quads (see {@link #VERTEX}), in blocks. The array is used again by the next cape. */
  public static int[] mesh(CapeMotion motion, float partial, float step, float stride, int level, boolean gameLayout) {
    motion.at(partial, pulls);
    return build(step, stride, level, gameLayout);
  }

  /** The cape of a preview. */
  public static int[] idle(double seconds, int level, boolean gameLayout) {
    CapeMotion.idle(seconds, pulls);
    return build(0, 0, level, gameLayout);
  }

  private static int[] build(float step, float stride, int level, boolean gameLayout) {
    int cs = COLUMN_STEP[level], rs = ROW_STEP[level], layout = gameLayout ? 1 : 0;
    lines(step, stride, level == 0 ? 1 : 2);
    points(cs, rs);
    for (int i = 0; i < LINES; i += rs) corners(i, cs, rs);
    int[] out = ready[layout][level];
    if (out == null) out = ready[layout][level] = places(level, gameLayout);
    copy(order[level], out);
    return out;
  }

  /** The columns between the three lines, with the long folds. */
  private static void points(int cs, int rs) {
    float wind = Math.min(1, pulls[CapeMotion.WIND]), lastSide = pulls[ROWS * CapeMotion.KINDS + CapeMotion.SIDE];
    // the long folds shift a little when the cape swings sideways
    float shift = 0.9f + lastSide / (1 + Math.abs(lastSide));
    for (int c = 0; c < WIDE; c += cs) folds[c] = 0.5f + 0.5f * (float) Math.cos(4.6f * (2f * c / COLUMNS - 1) + shift);
    for (int i = 0; i < LINES; i += rs) {
      float s = i / (float) ROWS, deep = 0.2f + (1.9f - 0.9f * wind) * s;
      float ny = -alongZ[i] * deep, nz = alongY[i] * deep;
      float x0 = lineX[0][i], x1 = lineX[1][i], x2 = lineX[2][i], y0 = lineY[0][i], y1 = lineY[1][i], y2 = lineY[2][i];
      float z0 = lineZ[0][i], z1 = lineZ[1][i], z2 = lineZ[2][i];
      for (int c = 0, p = i * WIDE; c < WIDE; c += cs) {
        float a = left[c], b = mid[c], d = right[c], f = folds[c];
        px[p + c] = x0 * a + x1 * b + x2 * d;
        py[p + c] = y0 * a + y1 * b + y2 * d + ny * f;
        pz[p + c] = z0 * a + z1 * b + z2 * d + nz * f;
      }
    }
  }

  /** One row of corners with their normals, taken from the neighbours across and along the cloth. */
  private static void corners(int i, int cs, int rs) {
    int up = i == 0 ? 0 : -rs * WIDE, down = i == ROWS ? 0 : rs * WIDE;
    for (int c = 0; c < WIDE; c += cs) {
      int p = i * WIDE + c, l = c == 0 ? p : p - cs, r = c == COLUMNS ? p : p + cs;
      float x = px[p], y = py[p], z = pz[p];
      float ax = px[r] - px[l], ay = py[r] - py[l], az = pz[r] - pz[l];
      float bx = px[p + down] - px[p + up], by = py[p + down] - py[p + up], bz = pz[p + down] - pz[p + up];
      float nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
      float n = 1 / (float) Math.sqrt(nx * nx + ny * ny + nz * nz + 1e-12f);
      nx *= n;
      ny *= n;
      nz *= n;
      int out = p * CORNER, in = (INNER + p) * CORNER;
      corner(out, x + nx * THICK, y + ny * THICK, z + nz * THICK, pack(nx, ny, nz));
      corner(in, x, y, z, pack(-nx, -ny, -nz));
      if (c == 0 || c == COLUMNS) {
        float k = (c == 0 ? -1 : 1) / (float) Math.sqrt(ax * ax + ay * ay + az * az + 1e-12f);
        edge(SIDES + (c == 0 ? 0 : LINES * 2) + i, LINES, out, in, pack(ax * k, ay * k, az * k));
      }
      if (i == 0 || i == ROWS) {
        float k = (i == 0 ? -1 : 1) / (float) Math.sqrt(bx * bx + by * by + bz * bz + 1e-12f);
        edge(ENDS + (i == 0 ? 0 : WIDE * 2) + c, WIDE, out, in, pack(bx * k, by * k, bz * k));
      }
    }
  }

  private static void corner(int at, float x, float y, float z, int normal) {
    corners[at] = Float.floatToRawIntBits(x * SCALE);
    corners[at + 1] = Float.floatToRawIntBits(y * SCALE);
    corners[at + 2] = Float.floatToRawIntBits(z * SCALE);
    corners[at + 3] = normal;
  }

  /** The two corners of an edge: the outer one at {@code point}, the inner one {@code apart} points on. */
  private static void edge(int point, int apart, int out, int in, int normal) {
    int a = point * CORNER, b = (point + apart) * CORNER;
    for (int k = 0; k < 3; k++) {
      corners[a + k] = corners[out + k];
      corners[b + k] = corners[in + k];
    }
    corners[a + 3] = corners[b + 3] = normal;
  }

  private static int pack(float x, float y, float z) {
    return (int) (x * 127) & 255 | ((int) (y * 127) & 255) << 8 | ((int) (z * 127) & 255) << 16;
  }

  private static void copy(int[] order, int[] out) {
    int[] from = corners;
    for (int k = 0, at = 0; k < order.length; k++, at += VERTEX) {
      int p = order[k];
      out[at] = from[p];
      out[at + 1] = from[p + 1];
      out[at + 2] = from[p + 2];
      out[at + 5] = from[p + 3];
    }
  }

  /** The quads of a level of detail; {@link #places} lists the texture places in the same order. */
  private static int[] order(int cs, int rs) {
    int[] list = new int[quads(cs, rs) * 4];
    int at = 0, down = rs * WIDE;
    for (int i = 0; i < ROWS; i += rs) for (int c = 0; c < COLUMNS; c += cs) {
      int p = i * WIDE + c, q = INNER + p;
      at = quad(list, at, p, p + cs, p + down + cs, p + down);
      at = quad(list, at, q + cs, q, q + down, q + down + cs);
    }
    for (int i = 0; i < ROWS; i += rs) {
      int o = SIDES + i, in = o + LINES;
      at = quad(list, at, in, o, o + rs, in + rs);
      o += LINES * 2;
      in += LINES * 2;
      at = quad(list, at, o, in, in + rs, o + rs);
    }
    for (int c = 0; c < COLUMNS; c += cs) {
      int o = ENDS + c, in = o + WIDE;
      at = quad(list, at, in, in + cs, o + cs, o);
      o += WIDE * 2;
      in += WIDE * 2;
      at = quad(list, at, o, o + cs, in + cs, in);
    }
    return list;
  }

  private static int quad(int[] list, int at, int a, int b, int c, int d) {
    list[at] = a * CORNER;
    list[at + 1] = b * CORNER;
    list[at + 2] = c * CORNER;
    list[at + 3] = d * CORNER;
    return at + 4;
  }

  private static int quads(int cs, int rs) {
    int cols = COLUMNS / cs, rows = ROWS / rs;
    return cols * rows * 2 + rows * 2 + cols * 2;
  }

  // ---- texture places: the box layout of the 22 x 17 cape area (one unit of depth), as the stiff cape has it

  private static int[] places(int level, boolean gameLayout) {
    int cs = COLUMN_STEP[level], rs = ROW_STEP[level];
    int[] out = new int[quads(cs, rs) * 4 * VERTEX];
    float w = gameLayout ? 64 : 22, h = gameLayout ? 32 : 17;
    int at = 0;
    for (int i = 0; i < ROWS; i += rs) for (int c = 0; c < COLUMNS; c += cs) {
      // u runs against x on the outside and with it on the inside
      float a = 10f * c / COLUMNS, b = 10f * (c + cs) / COLUMNS, v = 1 + i, v1 = v + rs;
      at = quad(out, at, w, h, 11 - a, v, 11 - b, v, 11 - b, v1, 11 - a, v1);
      at = quad(out, at, w, h, 12 + b, v, 12 + a, v, 12 + a, v1, 12 + b, v1);
    }
    for (int i = 0; i < ROWS; i += rs) {
      float v = 1 + i, v1 = v + rs;
      at = quad(out, at, w, h, 12, v, 11, v, 11, v1, 12, v1);
      at = quad(out, at, w, h, 1, v, 0, v, 0, v1, 1, v1);
    }
    for (int c = 0; c < COLUMNS; c += cs) {
      float a = 10f * c / COLUMNS, b = 10f * (c + cs) / COLUMNS;
      at = quad(out, at, w, h, 11 - a, 0, 11 - b, 0, 11 - b, 1, 11 - a, 1);
      at = quad(out, at, w, h, 21 - a, 1, 21 - b, 1, 21 - b, 0, 21 - a, 0);
    }
    return out;
  }

  private static int quad(int[] out, int at, float w, float h, float... uv) {
    for (int i = 0; i < 4; i++, at += VERTEX) {
      out[at + 3] = Float.floatToRawIntBits(uv[i * 2] / w);
      out[at + 4] = Float.floatToRawIntBits(uv[i * 2 + 1] / h);
    }
    return at;
  }

  private CapeSheet() {}
}
