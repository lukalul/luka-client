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
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;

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
      SOLID_BARS = 6, SOLID = 7, ICON_SOLID = 8, DRAWN = 9,
      // depth only, after every layer: the letters, bars and icons of tags without a solid box (see LabelPainter)
      MARK_BARS = 9, MARK_TEXT = 10, MARK_ICONS = 11, PASSES = 12;
  /** Per corner: x, y, z, u, v, colour (argb bits), light (bits). */
  private static final int STRIDE = 7;
  private static final int[][] buffers = new int[PASSES][STRIDE * 4 * 256];
  private static final int[] counts = new int[PASSES];

  // the tag being written: its place and the two directions of font space in the world
  private static double baseX, baseY, baseZ, axX, axZ, byX, byY, byZ, lift;
  private static int light;

  /** A text's letters laid out in font space (corners as in the buffers), kept with LabelPainter's prepared text for up to a second. */
  private static final class Letters {
    String drawn;
    int colour, faint, width;
    float y;
    boolean shadow, sneaking, fits;
    int[] through, solid;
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
    l.fits = text(font, drawn, x, y, faint, false, SOLID, width);
    if (l.fits) {
      l.through = java.util.Arrays.copyOfRange(buffers[SOLID], mark * STRIDE, counts[SOLID] * STRIDE);
      counts[SOLID] = mark;
      if (!sneaking) {
        l.fits = text(font, drawn, x, y, colour, shadow, SOLID, width);
        l.solid = java.util.Arrays.copyOfRange(buffers[SOLID], mark * STRIDE, counts[SOLID] * STRIDE);
      }
    }
    counts[SOLID] = mark;
    prepared[3] = l;
    return l;
  }

  /** Laid out letters to where the current tag is. */
  private static void place(int pass, int[] from) {
    int at = counts[pass] * STRIDE;
    int[] b = buffers[pass];
    if (at + from.length > b.length) buffers[pass] = b = java.util.Arrays.copyOf(b, Math.max(b.length * 2, at + from.length));
    for (int i = 0; i < from.length; i += STRIDE, at += STRIDE) {
      double x = Float.intBitsToFloat(from[i]), y = Float.intBitsToFloat(from[i + 1]) + lift;
      b[at] = Float.floatToRawIntBits((float) (baseX + x * axX + y * byX));
      b[at + 1] = Float.floatToRawIntBits((float) (baseY + y * byY));
      b[at + 2] = Float.floatToRawIntBits((float) (baseZ + x * axZ + y * byZ));
      b[at + 3] = from[i + 3];
      b[at + 4] = from[i + 4];
      b[at + 5] = from[i + 5];
      b[at + 6] = light;
    }
    counts[pass] += from.length / STRIDE;
  }

  private LabelMesh() {}

  /** Draws {@code entries} (far to near), those it cannot draw itself through LabelPainter; {@code rest} is scratch. */
  static void draw(ArrayList<LabelBatch.Entry> entries, ArrayList<LabelBatch.Entry> rest) {
    Minecraft mc = Minecraft.getMinecraft();
    int last = layers(entries);
    for (int p = DRAWN; p < PASSES; p++) counts[p] = 0;
    for (int layer = 0; layer <= last; layer++) {
      drawLayer(mc, entries, layer, rest);
      if (!rest.isEmpty()) LabelBatch.paintEach(rest);
    }
    rest.clear();
    GlStateManager.colorMask(false, false, false, false);
    GlStateManager.depthMask(true);
    flush(mc, DRAWN, PASSES);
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
    for (int i = 0; i < n; i++) {
      LabelBatch.Entry e = entries.get(i);
      e.layer = i < first || first == 0 ? 0 : 1;
      if (i < first) continue;
      place(e, front);
      for (int j = first; j < i; j++) {
        LabelBatch.Entry far = entries.get(j);
        if (far.layer >= e.layer && e.left < far.right && far.left < e.right && e.top < far.bottom && far.top < e.bottom) e.layer = far.layer + 1;
      }
      last = Math.max(last, e.layer);
    }
    return last;
  }

  /** Works out where the tag is on the screen, a little too large rather than too small. */
  private static void place(LabelBatch.Entry e, LabelBatch.Entry front) {
    e.left = e.top = Float.NEGATIVE_INFINITY;
    e.right = e.bottom = Float.POSITIVE_INFINITY;
    if (e.pitch != front.pitch || e.yaw != front.yaw) return; // not in one plane with the others: covers everything
    boolean box = e.card.box.get();
    float half = (Integer) LabelPainter.prepared(e.font, e.text, e.card.forceColour.get())[1] * 0.5f;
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
    for (int p = 0; p < DRAWN; p++) counts[p] = 0;
    rest.clear();
    for (int i = 0, n = entries.size(); i < n; i++) {
      LabelBatch.Entry e = entries.get(i);
      if (e.layer != layer) continue;
      boolean drawn = false;
      try {
        drawn = e.font == mc.fontRendererObj && !e.font.getUnicodeFlag() && !e.font.getBidiFlag()
            && add(e.card, e.font, e.pitch, e.yaw, e.owner, e.text, e.x, e.y, e.z);
      } catch (Throwable error) {
        dev.cbui.Cbui.reportOnce("nametag mesh", error);
      }
      if (!drawn) rest.add(e);
    }
    flush(mc, 0, DRAWN);
  }

  private static boolean add(LabelsModule card, FontRenderer font, float pitch, float yaw, Entity owner, String raw,
      double x, double y, double z) {
    if (dev.cbui.feature.clienttags.ClientTags.onNametag(owner) != 0) return false; // LabelPainter draws the badges
    Object[] prepared = LabelPainter.prepared(font, raw, card.forceColour.get());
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

    boolean letterMarks = !sneaking && !LabelPainter.solidBox(card);
    if (!lod) {
      place(throughWalls ? FAINT_THROUGH : FAINT, letters.through);
      if (!sneaking) place(SOLID, letters.solid);
      if (letterMarks) place(MARK_TEXT, letters.solid);
    }
    int markRgb = scoreLine || lod ? -1 : RankIcon.colorFor(owner);
    boolean mark = markRgb >= 0;
    float logo = mark ? RankIcon.ROOM : 0f; // the box goes behind the mark too
    int boxPass = throughWalls ? BOX_THROUGH : BOX;
    if (box) {
      float padX = card.padSides.get(), padY = card.padEnds.get();
      float radius = card.rounded.get() ? card.roundness.get() : 0f;
      box(boxPass, -half - 1 - padX - logo, -1 + textY - padY, half + 1 + padX, 8 + textY + padY, radius, card.boxColour.get());
    }
    if (lod) {
      bar(boxPass, textX, textY, width, faint);
      if (!sneaking) bar(SOLID_BARS, textX, textY, width, colour);
      if (letterMarks) bar(MARK_BARS, textX, textY, width, colour);
    }
    if (mark) {
      icon(throughWalls ? ICON_THROUGH : ICON_FAINT, textX, textY, 0.35f, markRgb);
      if (!sneaking) icon(ICON_SOLID, textX, textY, 1f, markRgb);
      if (letterMarks) icon(MARK_ICONS, textX, textY, 1f, markRgb);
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
    for (int p = first; p < end; p++) any |= counts[p] > 0;
    if (!any) return;
    for (int p = first; p < end; p++) {
      if (counts[p] == 0) continue;
      boolean textured = p != BOX_THROUGH && p != BOX && p != SOLID_BARS && p != MARK_BARS;
      boolean depth = p != BOX_THROUGH && p != FAINT_THROUGH && p != ICON_THROUGH;
      if (depth) GlStateManager.enableDepth();
      else GlStateManager.disableDepth();
      if (textured) {
        GlStateManager.enableTexture2D();
        mc.getTextureManager().bindTexture(p == ICON_THROUGH || p == ICON_FAINT || p == ICON_SOLID || p == MARK_ICONS ? ICON : FONT);
      } else {
        GlStateManager.disableTexture2D();
      }
      GlStateManager.color(1f, 1f, 1f, 1f);
      Tessellator tessellator = Tessellator.getInstance();
      WorldRenderer buffer = tessellator.getWorldRenderer();
      buffer.begin(7, DefaultVertexFormats.PARTICLE_POSITION_TEX_COLOR_LMAP);
      // the vertices already lie the way this format does (position, texture, colour bytes, light), so they go in as one
      // block; value by value this was a sixth of the game thread in a crowd
      WorldRendererAccessor inside = (WorldRendererAccessor) buffer;
      int ints = counts[p] * STRIDE;
      inside.cbui$ints().position(0);
      inside.cbui$grow(ints);
      java.nio.IntBuffer raw = inside.cbui$ints();
      raw.position(0);
      raw.put(buffers[p], 0, ints);
      inside.cbui$setVertexCount(counts[p]);
      tessellator.draw();
    }
    GlStateManager.enableTexture2D();
  }
}
