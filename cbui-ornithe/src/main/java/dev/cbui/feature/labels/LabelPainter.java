package dev.cbui.feature.labels;

import dev.cbui.social.RankIcon;
import java.util.regex.Pattern;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import org.lwjgl.opengl.GL11;

/** Draws one entity label in the card's style, in the same place and with the same billboard as vanilla. */
final class LabelPainter {
  /** Vanilla's label scale: 1.6 / 60 of a block per font pixel. */
  private static final float BASE_SCALE = 1.6f / 60f;
  /** How far vanilla lowers a sneaking entity's label, in font pixels. */
  private static final float SNEAK_DROP = 9.374999f;
  /** Vanilla's strength for the see-through copy of the text (alpha 0x20). */
  private static final int FAINT_ALPHA = 0x20;
  /** Colour codes, also when a server sent the section sign double-encoded ("Â§"); style codes are left alone. */
  private static final Pattern COLOUR_CODE = Pattern.compile("Â?§[0-9a-fA-F]");
  private static final int ROUND_STEPS = 6;

  private LabelPainter() { }

  static void paint(LabelsModule card, FontRenderer font, float viewPitch, float viewYaw, Entity owner, String raw,
      double x, double y, double z) {
    paint(card, font, viewPitch, viewYaw, owner, raw, x, y, z, false);
  }

  // what a tag's text becomes and how wide it is, per raw text: names repeat every frame, so the colour-code regex and
  // the measuring run once per text (cleared now and then, so a font change from a pack reload shows within a second)
  private static final java.util.HashMap<String, Object[]> PREPARED = new java.util.HashMap<>();
  private static long preparedAt;

  /** Forgets the prepared texts once a second. Asked once a frame for a batch, for every tag drawn by itself. */
  static void tidy() {
    long now = System.currentTimeMillis();
    if (now - preparedAt > 1000L || PREPARED.size() > 4096) {
      PREPARED.clear();
      preparedAt = now;
    }
  }

  static Object[] prepared(FontRenderer font, String raw, boolean forceColour) {
    String key = forceColour ? "" + raw : raw;
    Object[] hit = PREPARED.get(key);
    if (hit == null || hit[2] != font) {
      String text = forceColour ? COLOUR_CODE.matcher(raw).replaceAll("") : raw;
      hit = new Object[] {text, font.getStringWidth(text), font, null}; // the last: LabelMesh's laid out letters
      PREPARED.put(key, hit);
    }
    return hit;
  }

  /** batched: inside LabelBatch.flush, which sets up and restores the shared state and draws all depth marks at once. */
  static void paint(LabelsModule card, FontRenderer font, float viewPitch, float viewYaw, Entity owner, String raw,
      double x, double y, double z, boolean batched) {
    boolean scoreLine = RankIcon.isBelowNameScore(raw); // no luka icon on the "20 ❤" line under a name
    boolean sneaking = owner.isSneaking();
    if (!batched) tidy();
    Object[] prepared = prepared(font, raw, card.forceColour.get());
    String text = (String) prepared[0];
    float scale = BASE_SCALE;
    int width = (Integer) prepared[1];
    int half = width / 2;
    float textX = -width / 2;
    float lift = "deadmau5".equals(raw) ? -10f : 0f;
    boolean throughWalls = !card.walls.get() && !sneaking;
    int colour = card.nameColour.get();
    // far away the letters are a smudge: one bar per pass instead of a quad per letter
    boolean lod = glyphPixels(x, y + owner.height + 0.5, z, scale) < LOD_PIXELS;
    float logo = !scoreLine && !lod && RankIcon.colorFor(owner) >= 0 ? RankIcon.ROOM : 0f; // the box goes behind the mark too

    GlStateManager.pushMatrix();
    try {
      GlStateManager.translate((float) x, (float) y + owner.height + 0.5f, (float) z);
      if (!batched) GL11.glNormal3f(0f, 1f, 0f);
      GlStateManager.rotate(-viewYaw, 0f, 1f, 0f);
      GlStateManager.rotate(viewPitch, 1f, 0f, 0f);
      GlStateManager.scale(-scale, -scale, scale);
      GlStateManager.translate(0f, (sneaking ? SNEAK_DROP : 0f) - card.shift.get(), 0f);
      if (!batched) {
        GlStateManager.disableLighting();
        GlStateManager.depthMask(false);
      }
      if (throughWalls) GlStateManager.disableDepth();
      else GlStateManager.enableDepth();
      GlStateManager.enableBlend();
      GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);

      if (card.box.get()) {
        float padX = card.padSides.get(), padY = card.padEnds.get();
        float radius = card.rounded.get() ? card.roundness.get() : 0f;
        box(-half - 1 - padX - logo, -1 + lift - padY, half + 1 + padX, 8 + lift + padY, radius, card.boxColour(owner));
      }

      // faint copy first (seen through blocks unless they block labels), then the solid text on top
      if (lod) bar(textX, lift, width, faint(colour, card.box.get()));
      else font.drawString(text, textX, lift, faint(colour, card.box.get()), false);
      if (!scoreLine && !lod) RankIcon.draw(owner, textX, lift, false);
      int tags = scoreLine || lod ? 0 : dev.cbui.feature.clienttags.ClientTags.onNametag(owner);
      float tagX = textX + width + 3 + (card.box.get() ? card.padSides.get() : 0f);
      if (tags != 0) dev.cbui.feature.clienttags.ClientTags.draw(tags, tagX, lift, 0.35f);
      if (!sneaking) {
        GlStateManager.enableDepth();
        // still without depth writes: the shadow and the letters share one plane and must not fight over it
        if (lod) bar(textX, lift, width, colour);
        else font.drawString(text, textX, lift, colour, card.shadow.get());
        if (!scoreLine && !lod) RankIcon.draw(owner, textX, lift, true);
        if (tags != 0) dev.cbui.feature.clienttags.ClientTags.draw(tags, tagX, lift, 1f);
        // Ice, stained glass and water are drawn after entities and their labels; without depth here they were blended
        // over a label standing in front of them. Mark the label in the depth buffer, drawing nothing: what lies behind
        // it stays behind it, what is in front still covers it. Only the letters and icons, or the whole area when the
        // box is mostly solid: marking a clear box cut a hole into the glass behind it.
        if (!solidBox(card)) {
          GlStateManager.colorMask(false, false, false, false);
          GlStateManager.depthMask(true);
          if (lod) bar(textX, lift, width, colour);
          else font.drawString(text, textX, lift, colour, card.shadow.get());
          if (!scoreLine && !lod) RankIcon.draw(owner, textX, lift, true);
          if (tags != 0) dev.cbui.feature.clienttags.ClientTags.draw(tags, tagX, lift, 1f);
          GlStateManager.depthMask(false);
          GlStateManager.colorMask(true, true, true, true);
          return;
        }
        float padX = card.box.get() ? card.padSides.get() : 0f, padY = card.box.get() ? card.padEnds.get() : 0f;
        if (batched) {
          LabelBatch.mark(x, y + owner.height + 0.5, z, viewYaw, viewPitch, scale, -card.shift.get(),
              -half - 1 - padX - logo, -1 + lift - padY, half + 1 + padX, 8 + lift + padY);
          return;
        }
        GlStateManager.colorMask(false, false, false, false);
        GlStateManager.depthMask(true);
        box(-half - 1 - padX - logo, -1 + lift - padY, half + 1 + padX, 8 + lift + padY, 0f, 0xFFFFFFFF);
        GlStateManager.depthMask(false);
        GlStateManager.colorMask(true, true, true, true);
      }
    } finally {
      if (!batched) {
        GlStateManager.depthMask(true);
        GlStateManager.enableDepth();
        GlStateManager.enableLighting();
        GlStateManager.disableBlend();
        GlStateManager.color(1f, 1f, 1f, 1f);
      }
      GlStateManager.popMatrix();
    }
  }

  /*
   * Name tag LOD: when a letter of the tag (8
   * font pixels at the tag's scale) comes out under LOD_PIXELS screen pixels, worked out from the distance, the window
   * height and the field of view, each text pass is one bar as wide as the text, in its colour at about the share of a
   * cell a letter covers. -Dcbui.labelLodPx=0 turns it off.
   */
  // paused: 0 draws the letters at any distance; 2.5 brings the bars back
  private static final float LOD_PIXELS = Float.parseFloat(System.getProperty("cbui.labelLodPx", "0"));

  /** True when the tag at (x, y, z) is far enough to be drawn as bars (see LOD_PIXELS). */
  static boolean lod(double x, double y, double z, float scale) {
    return glyphPixels(x, y, z, scale) < LOD_PIXELS;
  }

  private static double glyphPixels(double x, double y, double z, float scale) {
    net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
    double distance = Math.max(0.5, Math.sqrt(x * x + y * y + z * z));
    double fov = Math.max(1.0, Math.min(170.0, mc.gameSettings.fovSetting));
    return 8.0 * scale * mc.displayHeight / (2.0 * Math.tan(Math.toRadians(fov) / 2.0) * distance);
  }

  /** True when the box behind the name hides most of what is behind it. */
  static boolean solidBox(LabelsModule card) {
    return card.box.get() && card.boxColour.get() >>> 24 >= 0x80;
  }

  /** A text pass as one bar: the text's width, a letter's height, the colour at the coverage of a letter. */
  private static void bar(float x, float y, int width, int argb) {
    int alpha = (int) ((argb >>> 24) * 0.45f);
    box(x, y + 1, x + width, y + 7, 0f, (alpha << 24) | (argb & 0xFFFFFF));
  }

  /** The see-through copy: vanilla's faint strength, or up to half the text's strength when there is no box behind it. */
  private static int faint(int colour, boolean withBox) {
    int alpha = colour >>> 24;
    int faintAlpha = withBox ? FAINT_ALPHA : Math.max(FAINT_ALPHA, alpha / 2);
    return (faintAlpha << 24) | (colour & 0xFFFFFF);
  }

  /** A flat box in the label plane; corners rounded by {@code radius} (never more than half the box). */
  private static void box(float left, float top, float right, float bottom, float radius, int argb) {
    float r = Math.max(0f, Math.min(radius, Math.min((right - left) / 2f, (bottom - top) / 2f)));
    float red = (argb >> 16 & 255) / 255f, green = (argb >> 8 & 255) / 255f, blue = (argb & 255) / 255f, alpha = (argb >>> 24) / 255f;
    GlStateManager.disableTexture2D();
    Tessellator tessellator = Tessellator.getInstance();
    WorldRenderer buffer = tessellator.getWorldRenderer();
    buffer.begin(7, DefaultVertexFormats.POSITION_COLOR);
    if (r <= 0f) {
      rect(buffer, left, top, right, bottom, red, green, blue, alpha);
    } else {
      rect(buffer, left + r, top, right - r, bottom, red, green, blue, alpha);
      rect(buffer, left, top + r, left + r, bottom - r, red, green, blue, alpha);
      rect(buffer, right - r, top + r, right, bottom - r, red, green, blue, alpha);
      corner(buffer, left + r, top + r, r, 180, red, green, blue, alpha);
      corner(buffer, right - r, top + r, r, 270, red, green, blue, alpha);
      corner(buffer, right - r, bottom - r, r, 0, red, green, blue, alpha);
      corner(buffer, left + r, bottom - r, r, 90, red, green, blue, alpha);
    }
    tessellator.draw();
    GlStateManager.enableTexture2D();
  }

  /** Quad wound the same way as vanilla's label box. */
  private static void rect(WorldRenderer buffer, float x0, float y0, float x1, float y1, float r, float g, float b, float a) {
    buffer.pos(x0, y0, 0).color(r, g, b, a).endVertex();
    buffer.pos(x0, y1, 0).color(r, g, b, a).endVertex();
    buffer.pos(x1, y1, 0).color(r, g, b, a).endVertex();
    buffer.pos(x1, y0, 0).color(r, g, b, a).endVertex();
  }

  /** A quarter circle as thin triangles (quads with a repeated corner), wound like {@link #rect}. */
  private static void corner(WorldRenderer buffer, float cx, float cy, float r, float startDegrees, float red, float green, float blue, float alpha) {
    for (int i = 0; i < ROUND_STEPS; i++) {
      double a0 = Math.toRadians(startDegrees + 90.0 * i / ROUND_STEPS);
      double a1 = Math.toRadians(startDegrees + 90.0 * (i + 1) / ROUND_STEPS);
      float x0 = cx + (float) Math.cos(a0) * r, y0 = cy + (float) Math.sin(a0) * r;
      float x1 = cx + (float) Math.cos(a1) * r, y1 = cy + (float) Math.sin(a1) * r;
      // vanilla's box turns clockwise in these coordinates (negative signed area); keep every piece the same way
      boolean clockwise = (x0 - cx) * (y1 - cy) - (y0 - cy) * (x1 - cx) < 0;
      float ax = clockwise ? x0 : x1, ay = clockwise ? y0 : y1, bx = clockwise ? x1 : x0, by = clockwise ? y1 : y0;
      buffer.pos(cx, cy, 0).color(red, green, blue, alpha).endVertex();
      buffer.pos(ax, ay, 0).color(red, green, blue, alpha).endVertex();
      buffer.pos(bx, by, 0).color(red, green, blue, alpha).endVertex();
      buffer.pos(bx, by, 0).color(red, green, blue, alpha).endVertex();
    }
  }
}
