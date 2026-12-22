package dev.cbui.feature.screentweaks;

import dev.cbui.Cbui;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.opengl.GL11;

/**
 * Minecraft's font at a scale that is not a whole number of screen pixels per font pixel. The font sheet is drawn without
 * filtering, so at 2.4 pixels some strokes and shadows come out 2 pixels wide and others 3. While a resized container or
 * bottom HUD draws ({@link ScreenSizes}), the sheet is replaced by a copy enlarged to the next whole scale (or averaged down
 * for sizes below one pixel) with linear filtering: every stroke and shadow has the same width at every size, and letters
 * keep their place and proportions. Whole scales use the game's own sheet. Render thread only.
 */
public final class SmoothText {
  /** Letters per row of a font sheet times the 8 units a cell is drawn at. */
  private static final int SHEET_UNITS = 128;
  private static final int MAX_SHEET = 2048, KEPT = 8;

  private static float scale;
  private static boolean drawing, broken;

  /** Copies by sheet and size; the ones used longest ago go first. */
  private static final LinkedHashMap<String, DynamicTexture> copies = new LinkedHashMap<String, DynamicTexture>(16, .75f, true);
  /** Width of each sheet's picture, 0 = not a font sheet or not readable. */
  private static final Map<ResourceLocation, Integer> widths = new HashMap<ResourceLocation, Integer>();

  private SmoothText() { }

  /** Text drawn from here to {@link #end()} is at this many screen pixels per GUI unit. */
  static void begin(float pixels) {
    scale = broken || Math.abs(pixels - Math.round(pixels)) < 1e-3f ? 0f : pixels;
  }

  static void end() {
    scale = 0f;
  }

  public static boolean on() {
    return scale > 0f;
  }

  public static boolean drawing() {
    return drawing;
  }

  /** Before a string: its soft edges need blending, which item counts are drawn without. Returns whether it was on. */
  public static boolean beginText() {
    boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    drawing = true;
    return blend;
  }

  public static void endText(boolean blend) {
    drawing = false;
    if (!blend) GlStateManager.disableBlend();
  }

  /** Binds the smooth copy of a font sheet; false when the sheet is to be bound as usual. */
  public static boolean bind(ResourceLocation sheet) {
    if (sheet == null || broken) return false;
    try {
      Integer width = widths.get(sheet);
      if (width == null) {
        BufferedImage image = sheet.getResourcePath().contains("font") ? read(sheet) : null;
        width = image == null || image.getWidth() < SHEET_UNITS || image.getWidth() != image.getHeight() ? 0 : image.getWidth();
        widths.put(sheet, width);
      }
      if (width == 0) return false;
      int step = step(width / (float) SHEET_UNITS, width);
      String key = sheet + "/" + step;
      DynamicTexture copy = copies.get(key);
      if (copy == null) {
        copy = new DynamicTexture(resize(read(sheet), step));
        copies.put(key, copy);
        GlStateManager.bindTexture(copy.getGlTextureId());
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        if (copies.size() > KEPT) {
          String oldest = copies.keySet().iterator().next();
          GlStateManager.deleteTexture(copies.remove(oldest).getGlTextureId());
        }
      } else {
        GlStateManager.bindTexture(copy.getGlTextureId());
      }
      return true;
    } catch (Throwable error) {
      broken = true;
      Cbui.reportOnce("smooth text (the game's font sheet is used)", error);
      return false;
    }
  }

  /** How a sheet with this many pixels per unit is resized for the current scale: n = n times larger, -n = n times smaller. */
  private static int step(float density, int width) {
    if (scale >= density) return Math.max(1, Math.min((int) Math.ceil(scale / density - 0.01f), MAX_SHEET / width));
    int down = 1;
    while (density / (down * 2) >= scale * 0.9f && width / (down * 2) >= 32) down *= 2;
    return down == 1 ? 1 : -down;
  }

  private static BufferedImage read(ResourceLocation sheet) throws java.io.IOException {
    try (InputStream in = Minecraft.getMinecraft().getResourceManager().getResource(sheet).getInputStream()) {
      return ImageIO.read(in);
    }
  }

  private static BufferedImage resize(BufferedImage from, int step) {
    int w = from.getWidth(), h = from.getHeight();
    int[] in = from.getRGB(0, 0, w, h, null, 0, w);
    // see-through pixels take white, so filtering does not pull a dark rim into the letters
    for (int i = 0; i < in.length; i++) if (in[i] >>> 24 == 0) in[i] = 0x00FFFFFF;
    int down = step < 0 ? -step : 1, up = step > 0 ? step : 1, ow = w * up / down, oh = h * up / down;
    int[] out = new int[ow * oh];
    if (down == 1) {
      for (int y = 0; y < oh; y++) {
        int row = y * ow;
        if (y % up != 0) {
          System.arraycopy(out, row - ow, out, row, ow);
          continue;
        }
        for (int x = 0; x < w; x++) Arrays.fill(out, row + x * up, row + (x + 1) * up, in[y / up * w + x]);
      }
    } else {
      for (int y = 0; y < oh; y++) {
        for (int x = 0; x < ow; x++) {
          int a = 0, r = 0, g = 0, b = 0;
          for (int dy = 0; dy < down; dy++) {
            for (int dx = 0; dx < down; dx++) {
              int c = in[(y * down + dy) * w + x * down + dx], alpha = c >>> 24;
              a += alpha;
              r += (c >> 16 & 255) * alpha;
              g += (c >> 8 & 255) * alpha;
              b += (c & 255) * alpha;
            }
          }
          out[y * ow + x] = a == 0 ? 0x00FFFFFF : a / (down * down) << 24 | r / a << 16 | g / a << 8 | b / a;
        }
      }
    }
    BufferedImage image = new BufferedImage(ow, oh, BufferedImage.TYPE_INT_ARGB);
    image.setRGB(0, 0, ow, oh, out, 0, ow);
    return image;
  }

  /** The font sheets changed (resource pack, reload). */
  public static void clear() {
    for (DynamicTexture copy : copies.values()) GlStateManager.deleteTexture(copy.getGlTextureId());
    copies.clear();
    widths.clear();
    broken = false;
  }
}
