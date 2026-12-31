package dev.cbui.feature.labels;

import dev.cbui.config.GlobalOptions;
import dev.cbui.feature.nickhider.NickHiderModule;
import dev.cbui.social.RankIcon;
import java.util.ArrayList;
import net.minecraft.client.Minecraft;
import dev.cbui.mixin.WorldRendererAccessor;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/**
 * All name tags of a frame in about ten draws. LabelPainter turns the GL
 * matrix to face the camera for every tag and draws its box, see-through text, solid text, shadow and rank icon one by
 * one, each with its own state changes. Here every corner is placed on the CPU instead (the same turn as LabelPainter:
 * to the tag, -yaw about y, pitch about x, scale (-s, -s, s), down by the sneak drop and shift), the letters are laid out
 * the way the vanilla font draws them (renderDefaultChar corners and texture coordinates, colour codes, bold, italic,
 * shadow colours), and each pass of all tags goes into one buffer, with the tag's light in every corner:
 * boxes, see-through text and icons (through walls or not), then the solid bars, text and icons, then LabelBatch's depth
 * marks. One pass for all tags would put a far tag's letters over a nearer tag's box, so tags that cover each other on the
 * screen go into different layers (see layers), each with its own passes; the picture is the same as one by one.
 * Tags this cannot draw exactly as the font would (unicode font, right-to-left, characters outside the plain font,
 * random / underlined / struck-through text, a width the font measures differently, such as with the nick hider
 * swapping a name of another length) go to LabelPainter as before.
 */
final class LabelMesh {
  /** Set while a replay shows other names: takes and gives a text. */
  public static volatile java.util.function.Function<Object, Object> names;

  // On since 2026-12-22: 40 tags one by one are 120 changes of state for the Vulkan renderer's own thread, which is what
  // holds the frame in a crowd (+13 % FPS). On 2026-12-02 other work held it and this changed nothing.
  // -Dcbui.labelMesh=false draws one by one. Not final: the rig flips it.
  static boolean ENABLED = !"false".equals(System.getProperty("cbui.labelMesh"));
  /** So many of the nearest tags are put in order; farther ones (a few pixels high) share the first layer. */
  private static final int ORDERED = 192;
  private static final ResourceLocation FONT = new ResourceLocation("textures/font/ascii.png");
  private static final ResourceLocation ICON = new ResourceLocation("cbui", "logo_white_40.png");
  private static final float BASE_SCALE = 1.6f / 60f;
  private static final float SNEAK_DROP = 9.374999f;
  private static final int FAINT_ALPHA = 0x20;
  private static final int ROUND_STEPS = 6;

  // passes, drawn in this order
  private static final int BOX_THROUGH = 0, BOX = 1, FAINT_THROUGH = 2, FAINT = 3, ICON_THROUGH = 4, ICON_FAINT = 5,
      SOLID_BARS = 6, SOLID = 7, ICON_SOLID = 8,
      PASSES = 9;
  /** Per corner: x, y, z, u, v, colour (argb bits), light (bits). */
  private static final int STRIDE = 7;
  private static final int[][] buffers = new int[PASSES][STRIDE * 4 * 256];
  private static final int[] counts = new int[PASSES];
  /**
   * Where the current layer starts in each buffer. The solid passes keep the corners of all layers: drawn once more at
   * the end, depth only, they are the marks of tags without a solid box (see LabelPainter).
   */
  private static final int[] starts = new int[PASSES];
  private static boolean marked;

  // the tag being written: its place and the two directions of font space in the world
  private static double baseX, baseY, baseZ, axX, axZ, byX, byY, byZ, lift;
  private static int light;

  /**
   * A text's letters laid out in font space, kept with LabelPainter's prepared text for up to a second: the shadow's
   * letters (if any), then the text's own. All letters of one kind have the same top and bottom, so a letter is only its
   * four x places, its place on the font sheet and its colour.
   */
  private static final class Letters {
    String drawn;
    int colour, faint, width;
    float y;
    boolean shadow, sneaking, fits;
    /** Of the shadow's letters, and of all. */
    int behind, all;
    float[] x;
    int[] uv, colours, faints;
    /** How often it was drawn, and the shapes kept in the graphics card once that is often enough. */
    int drawnTimes;
    Kept kept;
  }

  /**
   * A tag's text and box kept as display lists in font space: drawing it is one matrix and one call, with no letter
   * placed or sent again. Only for texts that stay (see KEEP_AFTER): a text that changes all the time is cheaper as
   * it was. Kept by what it looks like, so the same name on two tags is one set of lists.
   */
  private static final class Kept {
    static final int FAINT_LIST = 0, SOLID_LIST = 1, BOX_LIST = 2;
    int lists;
    float[] x;
    int[] uv, colours, faints;
    long used;
    boolean boxed;
    float left, top, right, bottom, radius;
    int boxColour;
  }

  /** Letters stay on the card between frames. Only with the Vulkan renderer: through OpenGL display lists it is slower.
   * -Dcbui.labelKept=true|false overrides. Not final: the rig flips it. */
  static boolean KEPT = Boolean.parseBoolean(System.getProperty("cbui.labelKept",
      String.valueOf(net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("astatine"))));
  /** Draws of one text before it is kept: more than a counting number or a damage number lives. */
  private static final int KEEP_AFTER = 30;
  private static final int KEPT_LIMIT = 1024;
  private static final java.util.HashMap<String, Kept> keptTexts = new java.util.HashMap<>();
  private static long keptSwept;
  /** Kept shapes to draw, per pass: which list, and where its tag's place is in {@link #places}. */
  private static final int[][] calls = new int[PASSES][2 * 64];
  private static final int[] callCounts = new int[PASSES], callStarts = new int[PASSES];
  /** Per tag: x, y, z, light (bits). */
  private static float[] places = new float[4 * 64];
  private static int placeCount;
  /** The way every tag of the frame faces, with one tag's place in the last column. */
  private static final java.nio.FloatBuffer facing = org.lwjgl.BufferUtils.createFloatBuffer(16);

  private static void call(int pass, int list, int place) {
    int at = callCounts[pass] * 2;
    if (at == calls[pass].length) calls[pass] = java.util.Arrays.copyOf(calls[pass], at * 2);
    calls[pass][at] = list;
    calls[pass][at + 1] = place;
    callCounts[pass]++;
  }

  /** The kept shapes for a text drawn often enough, or null while its letters are placed one by one. */
  private static Kept kept(Letters l) {
    if (l.kept != null) {
      l.kept.used = System.nanoTime();
      return l.kept;
    }
    if (!KEPT || l.all == 0) return null;
    String key = null;
    if (l.drawnTimes == 0) {
      // laid out again (once a second): the lists of the last time still hold when nothing about the letters changed
      Kept k = keptTexts.get(key = key(l));
      if (k != null && java.util.Arrays.equals(k.x, l.x) && java.util.Arrays.equals(k.uv, l.uv)
          && java.util.Arrays.equals(k.colours, l.colours) && java.util.Arrays.equals(k.faints, l.faints)) {
        k.used = System.nanoTime();
        return l.kept = k;
      }
    }
    if (++l.drawnTimes < KEEP_AFTER) return null;
    if (key == null) key = key(l);
    Kept old = keptTexts.remove(key);
    if (old != null) GL11.glDeleteLists(old.lists, 3);
    if (keptTexts.size() >= KEPT_LIMIT) return null;
    Kept k = new Kept();
    k.lists = GL11.glGenLists(3);
    if (k.lists == 0) return null;
    k.x = l.x;
    k.uv = l.uv;
    k.colours = l.colours;
    k.faints = l.faints;
    k.used = System.nanoTime();
    list(k.lists + Kept.FAINT_LIST, l, l.behind, l.all, 0, l.faints, l.behind);
    if (!l.sneaking) list(k.lists + Kept.SOLID_LIST, l, 0, l.all, l.behind, l.colours, 0);
    keptTexts.put(key, k);
    return l.kept = k;
  }

  private static String key(Letters l) {
    return l.drawn + '\0' + l.colour + ' ' + l.faint + ' ' + l.width + ' ' + l.y + (l.shadow ? 's' : ' ') + (l.sneaking ? 'n' : ' ');
  }

  /** The letters {@code first} to {@code end} into a list; those before {@code lower} lie one pixel lower (the shadow). */
  private static void list(int id, Letters l, int first, int end, int lower, int[] colours, int colourFrom) {
    Tessellator tessellator = Tessellator.getInstance();
    WorldRenderer buffer = tessellator.getWorldRenderer();
    GL11.glNewList(id, GL11.GL_COMPILE);
    buffer.begin(7, DefaultVertexFormats.POSITION_TEX_COLOR);
    for (int i = first; i < end; i++) {
      float top = i < lower ? l.y + 1f : l.y, bottom = top + 7.99f;
      int c = i * 4, argb = colours[i - colourFrom];
      float u0 = Float.intBitsToFloat(l.uv[c]), v0 = Float.intBitsToFloat(l.uv[c + 1]);
      float u1 = Float.intBitsToFloat(l.uv[c + 2]), v1 = Float.intBitsToFloat(l.uv[c + 3]);
      vertex(buffer, l.x[c], top, u0, v0, argb);
      vertex(buffer, l.x[c + 1], bottom, u0, v1, argb);
      vertex(buffer, l.x[c + 2], bottom, u1, v1, argb);
      vertex(buffer, l.x[c + 3], top, u1, v0, argb);
    }
    tessellator.draw();
    GL11.glEndList();
  }

  /** Colours as {@link #corner} stores them: red in the lowest byte. */
  private static void vertex(WorldRenderer buffer, float x, float y, float u, float v, int abgr) {
    buffer.pos(x, y, 0).tex(u, v).color(abgr & 255, abgr >> 8 & 255, abgr >> 16 & 255, abgr >>> 24).endVertex();
  }

  /** The tag's box as a list, made again when its size or look changed. */
  private static int box(Kept k, float left, float top, float right, float bottom, float radius, int argb) {
    int id = k.lists + Kept.BOX_LIST;
    if (k.boxed && k.left == left && k.top == top && k.right == right && k.bottom == bottom && k.radius == radius && k.boxColour == argb) return id;
    double x = baseX, y = baseY, z = baseZ, ax = axX, az = axZ, bx = byX, by = byY, bz = byZ, up = lift;
    int lit = light, mark = counts[SOLID_BARS];
    baseX = baseY = baseZ = axZ = byX = byZ = lift = 0;
    axX = byY = 1;
    light = 0;
    box(SOLID_BARS, left, top, right, bottom, radius, argb);
    Tessellator tessellator = Tessellator.getInstance();
    WorldRenderer buffer = tessellator.getWorldRenderer();
    GL11.glNewList(id, GL11.GL_COMPILE);
    buffer.begin(7, DefaultVertexFormats.POSITION_TEX_COLOR);
    int[] b = buffers[SOLID_BARS];
    for (int i = mark, at = mark * STRIDE; i < counts[SOLID_BARS]; i++, at += STRIDE) {
      vertex(buffer, Float.intBitsToFloat(b[at]), Float.intBitsToFloat(b[at + 1]), 0, 0, b[at + 5]);
    }
    tessellator.draw();
    GL11.glEndList();
    counts[SOLID_BARS] = mark;
    baseX = x; baseY = y; baseZ = z; axX = ax; axZ = az; byX = bx; byY = by; byZ = bz; lift = up;
    light = lit;
    k.boxed = true;
    k.left = left; k.top = top; k.right = right; k.bottom = bottom; k.radius = radius;
    k.boxColour = argb;
    return id;
  }

  /** Where the current tag is, for the kept shapes' matrix. */
  private static int placeOfTag() {
    int at = placeCount * 4;
    if (at == places.length) places = java.util.Arrays.copyOf(places, at * 2);
    places[at] = (float) (baseX + lift * byX);
    places[at + 1] = (float) (baseY + lift * byY);
    places[at + 2] = (float) (baseZ + lift * byZ);
    places[at + 3] = Float.intBitsToFloat(light);
    return placeCount++;
  }

  /** Once a second: lets go of what no tag has shown for five. */
  private static void sweep() {
    long now = System.nanoTime();
    if (now - keptSwept < 1_000_000_000L) return;
    keptSwept = now;
    for (java.util.Iterator<Kept> i = keptTexts.values().iterator(); i.hasNext(); ) {
      Kept k = i.next();
      if (now - k.used < 5_000_000_000L) continue;
      GL11.glDeleteLists(k.lists, 3);
      i.remove();
    }
  }

  private static void drawKept(int pass) {
    int[] list = calls[pass];
    float litX = -1, litY = -1;
    for (int i = callStarts[pass] * 2, end = callCounts[pass] * 2; i < end; i += 2) {
      int at = list[i + 1] * 4, lit = Float.floatToRawIntBits(places[at + 3]);
      float x = lit % 65536, y = lit / 65536;
      if (x != litX || y != litY) OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, litX = x, litY = y);
      facing.put(12, places[at]).put(13, places[at + 1]).put(14, places[at + 2]);
      GlStateManager.pushMatrix();
      GlStateManager.multMatrix(facing);
      GL11.glCallList(list[i]); // not GlStateManager.callList: the Vulkan renderer leaves that one out
      GlStateManager.popMatrix();
    }
  }

  // the turn towards the camera, the same for every tag of a frame
  private static float turnPitch = Float.NaN, turnYaw = Float.NaN;
  private static double cp, sp, cy, sy;

  private static void turn(float pitch, float yaw) {
    if (pitch == turnPitch && yaw == turnYaw) return;
    turnPitch = pitch;
    turnYaw = yaw;
    double py = Math.toRadians(pitch), yw = Math.toRadians(-yaw);
    cp = Math.cos(py);
    sp = Math.sin(py);
    cy = Math.cos(yw);
    sy = Math.sin(yw);
  }

  private static float facePitch, faceYaw;

  /** The kept shapes' matrix without a place: font space turned to the camera and scaled, as add() sets it for the letters. */
  private static void face(float pitch, float yaw) {
    turn(pitch, yaw);
    facePitch = pitch;
    faceYaw = yaw;
    float s = BASE_SCALE;
    facing.put(0, (float) (-s * cy)).put(1, 0f).put(2, (float) (s * sy)).put(3, 0f);
    facing.put(4, (float) (-s * sp * sy)).put(5, (float) (-s * cp)).put(6, (float) (-s * sp * cy)).put(7, 0f);
    facing.put(8, (float) (s * cp * sy)).put(9, (float) (-s * sp)).put(10, (float) (s * cp * cy)).put(11, 0f);
    facing.put(15, 1f);
  }

  private static Letters letters(FontRenderer font, Object[] prepared, String drawn, float x, float y, int faint, int colour,
      boolean shadow, boolean sneaking, int width) {
    Letters l = (Letters) prepared[3];
    if (l != null && l.colour == colour && l.faint == faint && l.width == width && l.y == y && l.shadow == shadow
        && l.sneaking == sneaking && l.drawn.equals(drawn)) return l;
    l = new Letters();
    l.drawn = drawn;
    l.colour = colour;
    l.faint = faint;
    l.width = width;
    l.y = y;
    l.shadow = shadow;
    l.sneaking = sneaking;
    // corner() with no turn and no place writes font space as it is
    baseX = baseY = baseZ = axZ = byX = byZ = lift = 0;
    axX = byY = 1;
    light = 0;
    int mark = counts[SOLID];
    // the plain letters first in the faint colour, then all of them again as they are drawn solid
    l.fits = text(font, drawn, x, y, faint, false, SOLID, width);
    int plain = (counts[SOLID] - mark) / 4;
    if (l.fits && !sneaking) l.fits = text(font, drawn, x, y, colour, shadow, SOLID, width);
    if (l.fits) {
      int[] b = buffers[SOLID];
      int from = mark * STRIDE;
      l.faints = new int[plain];
      for (int i = 0; i < plain; i++) l.faints[i] = b[from + i * 4 * STRIDE + 5];
      if (!sneaking) from += plain * 4 * STRIDE;
      l.all = sneaking ? plain : (counts[SOLID] - mark) / 4 - plain;
      l.behind = l.all - plain;
      l.x = new float[l.all * 4];
      l.uv = new int[l.all * 4];
      l.colours = new int[l.all];
      for (int i = 0; i < l.all; i++, from += 4 * STRIDE) {
        for (int c = 0; c < 4; c++) l.x[i * 4 + c] = Float.intBitsToFloat(b[from + c * STRIDE]);
        l.uv[i * 4] = b[from + 3];
        l.uv[i * 4 + 1] = b[from + 4];
        l.uv[i * 4 + 2] = b[from + 2 * STRIDE + 3];
        l.uv[i * 4 + 3] = b[from + 2 * STRIDE + 4];
        l.colours[i] = b[from + 5];
      }
    }
    counts[SOLID] = mark;
    prepared[3] = l;
    return l;
  }

  /** Room for {@code quads} more in a pass; returns where they start. */
  private static int room(int pass, int quads) {
    int at = counts[pass] * STRIDE, need = at + quads * 4 * STRIDE;
    if (need > buffers[pass].length) buffers[pass] = java.util.Arrays.copyOf(buffers[pass], Math.max(buffers[pass].length * 2, need));
    counts[pass] += quads * 4;
    return at;
  }

  /** The letters {@code first} to {@code end} to where the current tag is, their top at {@code y}. */
  private static void place(int pass, Letters l, int first, int end, float y, int[] colours) {
    int at = room(pass, end - first);
    int[] b = buffers[pass], uv = l.uv;
    float[] xs = l.x;
    double top = y + lift, bottom = y + 7.99f + lift;
    float topX = (float) (baseX + top * byX), topZ = (float) (baseZ + top * byZ);
    float bottomX = (float) (baseX + bottom * byX), bottomZ = (float) (baseZ + bottom * byZ);
    int topY = Float.floatToRawIntBits((float) (baseY + top * byY)), bottomY = Float.floatToRawIntBits((float) (baseY + bottom * byY));
    float ax = (float) axX, az = (float) axZ;
    int lit = light;
    for (int i = first, c = first * 4; i < end; i++, c += 4, at += 4 * STRIDE) {
      float x0 = xs[c], x1 = xs[c + 1], x2 = xs[c + 2], x3 = xs[c + 3];
      int u0 = uv[c], v0 = uv[c + 1], u1 = uv[c + 2], v1 = uv[c + 3], argb = colours[i];
      b[at] = Float.floatToRawIntBits(topX + x0 * ax);
      b[at + 1] = topY;
      b[at + 2] = Float.floatToRawIntBits(topZ + x0 * az);
      b[at + 3] = u0;
      b[at + 4] = v0;
      b[at + 5] = argb;
      b[at + 6] = lit;
      b[at + 7] = Float.floatToRawIntBits(bottomX + x1 * ax);
      b[at + 8] = bottomY;
      b[at + 9] = Float.floatToRawIntBits(bottomZ + x1 * az);
      b[at + 10] = u0;
      b[at + 11] = v1;
      b[at + 12] = argb;
      b[at + 13] = lit;
      b[at + 14] = Float.floatToRawIntBits(bottomX + x2 * ax);
      b[at + 15] = bottomY;
      b[at + 16] = Float.floatToRawIntBits(bottomZ + x2 * az);
      b[at + 17] = u1;
      b[at + 18] = v1;
      b[at + 19] = argb;
      b[at + 20] = lit;
      b[at + 21] = Float.floatToRawIntBits(topX + x3 * ax);
      b[at + 22] = topY;
      b[at + 23] = Float.floatToRawIntBits(topZ + x3 * az);
      b[at + 24] = u1;
      b[at + 25] = v0;
      b[at + 26] = argb;
      b[at + 27] = lit;
    }
  }

  /** The last {@code quads} letters of the solid pass once more, in other colours. */
  private static void again(int pass, int quads, int[] colours) {
    int at = room(pass, quads);
    int[] b = buffers[pass];
    System.arraycopy(buffers[SOLID], (counts[SOLID] - quads * 4) * STRIDE, b, at, quads * 4 * STRIDE);
    for (int i = 0, c = at + 5; i < quads; i++, c += 4 * STRIDE) b[c] = b[c + STRIDE] = b[c + 2 * STRIDE] = b[c + 3 * STRIDE] = colours[i];
  }

  private LabelMesh() {}

  /** Draws {@code entries} (far to near), those it cannot draw itself through LabelPainter; {@code rest} is scratch. */
  static void draw(ArrayList<LabelBatch.Entry> entries, ArrayList<LabelBatch.Entry> rest) {
    Minecraft mc = Minecraft.getMinecraft();
    int last = layers(entries);
    java.util.Arrays.fill(counts, 0);
    java.util.Arrays.fill(callCounts, 0);
    placeCount = 0;
    marked = false;
    sweep();
    for (int layer = 0; layer <= last; layer++) {
      drawLayer(mc, entries, layer, rest);
      if (!rest.isEmpty()) LabelBatch.paintEach(rest);
    }
    rest.clear();
    if (!marked) return;
    java.util.Arrays.fill(starts, 0);
    java.util.Arrays.fill(callStarts, 0);
    GlStateManager.colorMask(false, false, false, false);
    GlStateManager.depthMask(true);
    flush(mc, SOLID_BARS, PASSES);
    GlStateManager.depthMask(false);
    GlStateManager.colorMask(true, true, true, true);
  }

  /**
   * Gives every tag a layer: one above the highest layer of the farther tags it touches on the screen, 0 when it touches
   * none. Tags of one layer do not touch, so the order among them cannot be seen. Returns the highest layer.
   *
   * <p>All tags face the same way, so their corners are compared after dividing by the distance along that direction from
   * the camera itself (which third person, view bobbing and replays move away from the point positions are relative to).
   */
  private static int layers(ArrayList<LabelBatch.Entry> entries) {
    int n = entries.size(), first = Math.max(0, n - ORDERED), last = 0;
    LabelBatch.Entry front = entries.get(n - 1);
    face(front.pitch, front.yaw);
    int low = first == 0 ? 0 : 1;
    java.util.Arrays.fill(strips, 0);
    for (int i = 0; i < first; i++) entries.get(i).layer = 0;
    for (int i = first; i < n; i++) {
      LabelBatch.Entry e = entries.get(i);
      place(e, front);
      float left = e.left, top = e.top, right = e.right, bottom = e.bottom;
      int layer = low, k = i - first;
      // only the farther tags of the same strips of the screen can touch this one
      int from = strip(left), to = strip(right);
      for (int word = 0; word <= k >> 6; word++) {
        long near = 0;
        for (int s = from; s <= to; s++) near |= strips[s * WORDS + word];
        while (near != 0) {
          int j = (word << 6) + Long.numberOfTrailingZeros(near);
          near &= near - 1;
          if (left < rights[j] && lefts[j] < right && top < bottoms[j] && tops[j] < bottom && above[j] > layer) layer = above[j];
        }
      }
      for (int s = from; s <= to; s++) strips[s * WORDS + (k >> 6)] |= 1L << k;
      lefts[k] = left;
      tops[k] = top;
      rights[k] = right;
      bottoms[k] = bottom;
      above[k] = layer + 1;
      e.layer = layer;
      last = Math.max(last, layer);
    }
    return last;
  }

  // the nearest tags' places on the screen and the layer above each, side by side: every tag is held against all farther ones
  private static final float[] lefts = new float[ORDERED], tops = new float[ORDERED], rights = new float[ORDERED], bottoms = new float[ORDERED];
  private static final int[] above = new int[ORDERED];

  /** Which of those tags reach into each upright strip of the screen, a bit each. */
  private static final int STRIPS = 48, WORDS = (ORDERED + 63) / 64;
  private static final long[] strips = new long[STRIPS * WORDS];

  /** The strip of a place across the screen (the middle is 0); what lies past the sides counts to the last strip. */
  private static int strip(float across) {
    return Math.max(0, Math.min(STRIPS - 1, (int) (across * 16f + STRIPS / 2)));
  }

  /** Works out where the tag is on the screen, a little too large rather than too small. */
  private static void place(LabelBatch.Entry e, LabelBatch.Entry front) {
    e.left = e.top = Float.NEGATIVE_INFINITY;
    e.right = e.bottom = Float.POSITIVE_INFINITY;
    if (e.pitch != front.pitch || e.yaw != front.yaw) return; // not in one plane with the others: covers everything
    boolean box = e.card.box.get();
    e.prepared = LabelPainter.prepared(e.font, e.text, e.card.forceColour.get());
    float half = (Integer) e.prepared[1] * 0.5f;
    float padX = box ? e.card.padSides.get() : 0f, padY = box ? e.card.padEnds.get() : 0f;
    float textY = "deadmau5".equals(e.text) ? -10f : 0f;
    turn(e.pitch, e.yaw);
    net.minecraft.util.Vec3 eye = ActiveRenderInfo.getPosition();
    double x = e.x - eye.xCoord, y = e.y + e.owner.height + 0.5 - eye.yCoord, z = e.z - eye.zCoord;
    // the tag's own directions, one block long: right (-cy, 0, sy), down (-sp sy, -cp, -sp cy), and away from the camera
    double across = -x * cy + z * sy, down = -x * sp * sy - y * cp - z * sp * cy;
    double away = Math.abs(x * cp * sy - y * sp + z * cp * cy);
    if (!(away > 0.3)) return;
    double shift = (e.owner.isSneaking() ? SNEAK_DROP : 0f) - e.card.shift.get();
    double spare = 0.08; // blocks: the camera position is a point on the near plane, and rounding
    e.left = (float) ((across - BASE_SCALE * (half + padX + 14) - spare) / away);
    e.right = (float) ((across + BASE_SCALE * (half + padX + 4) + spare) / away);
    e.top = (float) ((down + BASE_SCALE * (textY - padY - 3 + shift) - spare) / away);
    e.bottom = (float) ((down + BASE_SCALE * (textY + padY + 11 + shift) + spare) / away);
  }

  private static void drawLayer(Minecraft mc, ArrayList<LabelBatch.Entry> entries, int layer, ArrayList<LabelBatch.Entry> rest) {
    for (int p = 0; p < PASSES; p++) {
      if (p < SOLID_BARS) counts[p] = callCounts[p] = 0;
      starts[p] = counts[p];
      callStarts[p] = callCounts[p];
    }
    rest.clear();
    for (int i = 0, n = entries.size(); i < n; i++) {
      LabelBatch.Entry e = entries.get(i);
      if (e.layer != layer) continue;
      boolean drawn = false;
      try {
        drawn = e.font == mc.fontRendererObj && !e.font.getUnicodeFlag() && !e.font.getBidiFlag()
            && add(e.card, e.font, e.pitch, e.yaw, e.owner, e.text, e.prepared, e.x, e.y, e.z);
      } catch (Throwable error) {
        dev.cbui.Cbui.reportOnce("nametag mesh", error);
      }
      if (!drawn) rest.add(e);
    }
    flush(mc, 0, PASSES);
  }

  private static boolean add(LabelsModule card, FontRenderer font, float pitch, float yaw, Entity owner, String raw,
      Object[] prepared, double x, double y, double z) {
    if (dev.cbui.feature.clienttags.ClientTags.onNametag(owner) != 0) return false; // LabelPainter draws the badges
    if (prepared == null) prepared = LabelPainter.prepared(font, raw, card.forceColour.get());
    String text = (String) prepared[0];
    String drawn = NickHiderModule.replace(names == null ? text : (String) names.apply(text));
    int width = (Integer) prepared[1];
    boolean sneaking = owner.isSneaking();
    boolean throughWalls = !card.walls.get() && !sneaking;
    boolean scoreLine = RankIcon.isBelowNameScore(raw);
    float scale = BASE_SCALE;
    int half = width / 2;
    float textX = -width / 2;
    float textY = "deadmau5".equals(raw) ? -10f : 0f;
    int colour = card.nameColour.get();
    boolean box = card.box.get();
    boolean shadow = card.shadow.get() && GlobalOptions.textShadow;

    // font space -> world: v = (lx, ly + offset, 0), scaled (-s, -s, s), turned by pitch about x, by -yaw about y
    baseY = y + owner.height + 0.5;
    boolean lod = LabelPainter.lod(x, baseY, z, scale);
    int faint = faint(colour, box);
    Letters letters = lod ? null : letters(font, prepared, drawn, textX, textY, faint, colour, shadow, sneaking, width);
    if (letters != null && !letters.fits) return false;
    turn(pitch, yaw);
    baseX = x;
    baseY = y + owner.height + 0.5;
    baseZ = z;
    axX = -scale * cy;
    axZ = scale * sy;
    byX = -scale * sp * sy;
    byY = -scale * cp;
    byZ = -scale * sp * cy;
    lift = (sneaking ? SNEAK_DROP : 0f) - card.shift.get();
    int packed = owner.getBrightnessForRender(1f);
    light = packed;

    Kept kept = lod || pitch != facePitch || yaw != faceYaw ? null : kept(letters);
    int place = kept == null ? 0 : placeOfTag();
    boolean letterMarks = !sneaking && !LabelPainter.solidBox(card);
    if (!lod) {
      int faintPass = throughWalls ? FAINT_THROUGH : FAINT, behind = letters.behind;
      if (kept != null) {
        call(faintPass, kept.lists + Kept.FAINT_LIST, place);
        if (!sneaking) call(SOLID, kept.lists + Kept.SOLID_LIST, place);
      } else if (sneaking) {
        place(faintPass, letters, 0, letters.all, textY, letters.faints);
      } else {
        if (behind > 0) place(SOLID, letters, 0, behind, textY + 1f, letters.colours);
        place(SOLID, letters, behind, letters.all, textY, letters.colours);
        again(faintPass, letters.all - behind, letters.faints);
      }
    }
    marked |= letterMarks;
    int markRgb = scoreLine || lod ? -1 : RankIcon.colorFor(owner);
    boolean mark = markRgb >= 0;
    float logo = mark ? RankIcon.ROOM : 0f; // the box goes behind the mark too
    int boxPass = throughWalls ? BOX_THROUGH : BOX;
    if (box) {
      float padX = card.padSides.get(), padY = card.padEnds.get();
      float radius = card.rounded.get() ? card.roundness.get() : 0f;
      float left = -half - 1 - padX - logo, top = -1 + textY - padY, right = half + 1 + padX, bottom = 8 + textY + padY;
      if (kept != null && !mark) call(boxPass, box(kept, left, top, right, bottom, radius, card.boxColour(owner)), place);
      else box(boxPass, left, top, right, bottom, radius, card.boxColour(owner));
    }
    if (lod) {
      bar(boxPass, textX, textY, width, faint);
      if (!sneaking) bar(SOLID_BARS, textX, textY, width, colour);
    }
    if (mark) {
      icon(throughWalls ? ICON_THROUGH : ICON_FAINT, textX, textY, 0.35f, markRgb);
      if (!sneaking) icon(ICON_SOLID, textX, textY, 1f, markRgb);
    }
    if (!sneaking && !letterMarks) {
      float padX = box ? card.padSides.get() : 0f, padY = box ? card.padEnds.get() : 0f;
      LabelBatch.mark(x, baseY, z, yaw, pitch, scale, (float) -card.shift.get(),
          -half - 1 - padX - logo, -1 + textY - padY, half + 1 + padX, 8 + textY + padY);
    }
    return true;
  }

  // ---- letters, as FontRenderer.renderStringAtPos / renderDefaultChar with the plain font ----

  private static boolean text(FontRenderer font, String s, float x0, float y0, int colour, boolean shadow, int pass, int width) {
    if ((colour & 0xFC000000) == 0) colour |= 0xFF000000;
    if (shadow && !run(font, s, x0 + 1f, y0 + 1f, (colour & 0xFCFCFC) >> 2 | colour & 0xFF000000, true, pass, width)) return false;
    return run(font, s, x0, y0, colour, false, pass, width);
  }

  private static boolean run(FontRenderer font, String s, float x, float y, int base, boolean shadow, int pass, int width) {
    int alpha = base >>> 24;
    int colour = base;
    boolean bold = false, italic = false;
    int measured = 0;
    for (int i = 0, n = s.length(); i < n; i++) {
      char c = s.charAt(i);
      if (c == '§' && i + 1 < n) {
        int code = "0123456789abcdefklmnor".indexOf(Character.toLowerCase(s.charAt(i + 1)));
        if (code >= 0 && code < 16) {
          colour = alpha << 24 | colourCode(code + (shadow ? 16 : 0));
          bold = false;
          italic = false;
        } else if (code == 17) {
          bold = true;
        } else if (code == 20) {
          italic = true;
        } else if (code == 21) {
          colour = base;
          bold = false;
          italic = false;
        } else {
          return false; // random, struck through, underlined, or a code the font would turn white
        }
        i++;
        continue;
      }
      if (c < 32 || c > 126) return false;
      int advance = font.getCharWidth(c);
      if (advance < 0) return false;
      if (c != ' ') {
        glyph(pass, c, x, y, advance, italic, colour);
        if (bold) glyph(pass, c, x + 1f, y, advance, italic, colour);
      }
      int step = advance + (bold ? 1 : 0);
      x += step;
      measured += step;
    }
    return measured == width;
  }

  private static void glyph(int pass, int code, float x, float y, int advance, boolean italic, int argb) {
    float k = italic ? 1f : 0f;
    float f = advance - 0.01f;
    float u0 = (code % 16 * 8) / 128f, v0 = (code / 16 * 8) / 128f;
    float u1 = u0 + (f - 1f) / 128f, v1 = v0 + 7.99f / 128f;
    // corners in the font's own strip order, as one quad: top left, bottom left, bottom right, top right
    corner(pass, x + k, y, u0, v0, argb);
    corner(pass, x - k, y + 7.99f, u0, v1, argb);
    corner(pass, x + f - 1f - k, y + 7.99f, u1, v1, argb);
    corner(pass, x + f - 1f + k, y, u1, v0, argb);
  }

  /** Minecraft's 32 text colours (16..31 the shadow ones), as FontRenderer builds them. */
  private static int colourCode(int i) {
    int dark = (i >> 3 & 1) * 85;
    int r = (i >> 2 & 1) * 170 + dark, g = (i >> 1 & 1) * 170 + dark, b = (i & 1) * 170 + dark;
    if (i == 6) r += 85;
    if (i >= 16) {
      r /= 4;
      g /= 4;
      b /= 4;
    }
    return (r & 255) << 16 | (g & 255) << 8 | b & 255;
  }

  // ---- shapes ----

  private static int faint(int colour, boolean withBox) {
    int alpha = colour >>> 24;
    int faintAlpha = withBox ? FAINT_ALPHA : Math.max(FAINT_ALPHA, alpha / 2);
    return faintAlpha << 24 | colour & 0xFFFFFF;
  }

  private static void bar(int pass, float x, float y, int width, int argb) {
    int alpha = (int) ((argb >>> 24) * 0.45f);
    rect(pass, x, y + 1, x + width, y + 7, alpha << 24 | argb & 0xFFFFFF);
  }

  private static void icon(int pass, float textX, float textY, float fill, int rgb) {
    float x0 = textX - RankIcon.LEFT, y0 = textY + RankIcon.TOP;
    int argb = Math.round(fill * 255) << 24 | rgb & 0xFFFFFF;
    corner(pass, x0, y0 + RankIcon.SIZE, 0, 1, argb);
    corner(pass, x0 + RankIcon.SIZE, y0 + RankIcon.SIZE, 1, 1, argb);
    corner(pass, x0 + RankIcon.SIZE, y0, 1, 0, argb);
    corner(pass, x0, y0, 0, 0, argb);
  }

  /** As LabelPainter.box: a flat box, corners rounded by {@code radius} (never more than half the box). */
  private static void box(int pass, float left, float top, float right, float bottom, float radius, int argb) {
    float r = Math.max(0f, Math.min(radius, Math.min((right - left) / 2f, (bottom - top) / 2f)));
    if (r <= 0f) {
      rect(pass, left, top, right, bottom, argb);
      return;
    }
    rect(pass, left + r, top, right - r, bottom, argb);
    rect(pass, left, top + r, left + r, bottom - r, argb);
    rect(pass, right - r, top + r, right, bottom - r, argb);
    roundCorner(pass, left + r, top + r, r, 180, argb);
    roundCorner(pass, right - r, top + r, r, 270, argb);
    roundCorner(pass, right - r, bottom - r, r, 0, argb);
    roundCorner(pass, left + r, bottom - r, r, 90, argb);
  }

  private static void rect(int pass, float x0, float y0, float x1, float y1, int argb) {
    corner(pass, x0, y0, 0, 0, argb);
    corner(pass, x0, y1, 0, 0, argb);
    corner(pass, x1, y1, 0, 0, argb);
    corner(pass, x1, y0, 0, 0, argb);
  }

  private static void roundCorner(int pass, float cx, float cy, float r, float startDegrees, int argb) {
    for (int i = 0; i < ROUND_STEPS; i++) {
      double a0 = Math.toRadians(startDegrees + 90.0 * i / ROUND_STEPS);
      double a1 = Math.toRadians(startDegrees + 90.0 * (i + 1) / ROUND_STEPS);
      float x0 = cx + (float) Math.cos(a0) * r, y0 = cy + (float) Math.sin(a0) * r;
      float x1 = cx + (float) Math.cos(a1) * r, y1 = cy + (float) Math.sin(a1) * r;
      boolean clockwise = (x0 - cx) * (y1 - cy) - (y0 - cy) * (x1 - cx) < 0;
      float ax = clockwise ? x0 : x1, ay = clockwise ? y0 : y1, bx = clockwise ? x1 : x0, by = clockwise ? y1 : y0;
      corner(pass, cx, cy, 0, 0, argb);
      corner(pass, ax, ay, 0, 0, argb);
      corner(pass, bx, by, 0, 0, argb);
      corner(pass, bx, by, 0, 0, argb);
    }
  }

  /** One corner at (lx, ly) in font space of the current tag (floats kept as their bits). */
  private static void corner(int pass, float lx, float ly, float u, float v, int argb) {
    int[] b = buffers[pass];
    int at = counts[pass] * STRIDE;
    if (at + STRIDE > b.length) buffers[pass] = b = java.util.Arrays.copyOf(b, b.length * 2);
    double fy = ly + lift;
    b[at] = Float.floatToRawIntBits((float) (baseX + lx * axX + fy * byX));
    b[at + 1] = Float.floatToRawIntBits((float) (baseY + fy * byY));
    b[at + 2] = Float.floatToRawIntBits((float) (baseZ + lx * axZ + fy * byZ));
    b[at + 3] = Float.floatToRawIntBits(u);
    b[at + 4] = Float.floatToRawIntBits(v);
    b[at + 5] = argb & 0xFF00FF00 | argb >> 16 & 255 | (argb & 255) << 16; // red in the lowest byte
    b[at + 6] = light;
    counts[pass]++;
  }

  // ---- drawing ----

  private static void flush(Minecraft mc, int first, int end) {
    boolean any = false;
    boolean lists = false;
    for (int p = first; p < end; p++) {
      any |= counts[p] > starts[p];
      lists |= callCounts[p] > callStarts[p];
    }
    if (!any && !lists) return;
    for (int p = first; p < end; p++) {
      int count = counts[p] - starts[p];
      boolean fromLists = callCounts[p] > callStarts[p];
      if (count == 0 && !fromLists) continue;
      boolean textured = p != BOX_THROUGH && p != BOX && p != SOLID_BARS;
      boolean depth = p != BOX_THROUGH && p != FAINT_THROUGH && p != ICON_THROUGH;
      if (depth) GlStateManager.enableDepth();
      else GlStateManager.disableDepth();
      if (textured) {
        GlStateManager.enableTexture2D();
        mc.getTextureManager().bindTexture(p == ICON_THROUGH || p == ICON_FAINT || p == ICON_SOLID ? ICON : FONT);
      } else {
        GlStateManager.disableTexture2D();
      }
      GlStateManager.color(1f, 1f, 1f, 1f);
      if (fromLists) {
        drawKept(p);
        GlStateManager.color(1f, 1f, 1f, 1f);
      }
      if (count == 0) continue;
      Tessellator tessellator = Tessellator.getInstance();
      WorldRenderer buffer = tessellator.getWorldRenderer();
      buffer.begin(7, DefaultVertexFormats.PARTICLE_POSITION_TEX_COLOR_LMAP);
      // the vertices already lie the way this format does (position, texture, colour bytes, light), so they go in as one
      // block; value by value this was a sixth of the game thread in a crowd
      WorldRendererAccessor inside = (WorldRendererAccessor) buffer;
      int ints = count * STRIDE;
      inside.cbui$ints().position(0);
      inside.cbui$grow(ints);
      java.nio.IntBuffer raw = inside.cbui$ints();
      raw.position(0);
      raw.put(buffers[p], starts[p] * STRIDE, ints);
      inside.cbui$setVertexCount(count);
      tessellator.draw();
    }
    GlStateManager.enableTexture2D();
  }
}
