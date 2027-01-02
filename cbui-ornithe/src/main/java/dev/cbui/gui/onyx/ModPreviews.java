package dev.cbui.gui.onyx;

import dev.cbui.Cbui;
import dev.cbui.feature.blockoverlay.BlockOverlayModule;
import dev.cbui.feature.crosshair.CrosshairModule;
import dev.cbui.hud.AbstractHudModule;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/**
 * The picture on the page of a mod that has no HUD box: the crosshair and the block outline as they are set now, sample chat
 * lines, or the game without and with the mod ({@code assets/cbui/preview/<name>.jpg}, off above on), split where the pointer is.
 */
final class ModPreviews {
  private static final Map<String, ResourceLocation> PICTURES = new HashMap<>();
  /** Where the split stands now, 0 to 1. */
  private static float split = 0.5f, splitTo = 0.5f;
  /** The picture the split was set on; another one starts in the middle again. */
  private static ResourceLocation splitOn;

  private ModPreviews() {}

  private static ResourceLocation picture(String name) {
    if (PICTURES.containsKey(name)) return PICTURES.get(name);
    String path = "preview/" + name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "") + ".jpg";
    ResourceLocation loc = ModPreviews.class.getResource("/assets/cbui/" + path) == null ? null : new ResourceLocation("cbui", path);
    PICTURES.put(name, loc);
    return loc;
  }

  /** Draws it {@code w} wide and returns its height. */
  static float draw(Onyx.Theme th, AbstractHudModule m, float x, float y, float w, float px, float py, ResourceLocation icon, String tab) {
    float h = Math.round(w * 0.64f);
    try {
      ResourceLocation pic = picture(m.name());
      List<String> say = PageLayout.plan(m.name()).say;
      if (m instanceof CrosshairModule) crosshair((CrosshairModule) m, tab, x, y, w, h);
      else if (m instanceof BlockOverlayModule) block((BlockOverlayModule) m, x, y, w, h);
      else if (pic != null) offOn(th, pic, x, y, w, h, px, py);
      else if (!say.isEmpty()) chat(say, x, y, w, h);
      else {
        Onyx.round(x, y, w, h, th.rs, th.card);
        if (icon != null) Onyx.image(icon, x + w / 2 - 28, y + h / 2 - 28, 56, 56, 0, 0, 1, 1, m.userEnabled() ? th.accent : th.muted);
      }
    } catch (Throwable error) {
      Cbui.reportOnce("mod preview: " + m.name(), error);
    }
    Onyx.outline(x, y, w, h, th.rs, 1, th.line);
    return h;
  }

  private static void offOn(Onyx.Theme th, ResourceLocation pic, float x, float y, float w, float h, float px, float py) {
    Minecraft.getMinecraft().getTextureManager().bindTexture(pic);
    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
    if (!pic.equals(splitOn)) {
      splitOn = pic;
      split = splitTo = 0.5f;
    }
    // it stays where the pointer left it; a little past the edge still counts, so a quick move reaches the end
    if (Onyx.inside(px, py, x - 24, y, w + 48, h)) {
      float to = (px - x) / w;
      splitTo = to < 0.04f ? 0 : to > 0.96f ? 1 : to;
    }
    split += (splitTo - split) * 0.2f;
    if (Math.abs(splitTo - split) < 0.002f) split = splitTo;
    float at = w * split;
    // a hair inside each half, so the other one never shows at the edge
    if (at > 0) {
      Onyx.clip(x, y, at, h);
      Onyx.imageRound(pic, x, y, w, h, 0, 0.002f, 1, 0.498f, th.rs);
      Onyx.unclip();
    }
    if (at < w) {
      Onyx.clip(x + at, y, w - at, h);
      Onyx.imageRound(pic, x, y, w, h, 0, 0.502f, 1, 0.998f, th.rs);
      Onyx.unclip();
    }
    float side = Math.min(at, w - at), in = side >= th.rs ? 0 : th.rs - (float) Math.sqrt(Math.max(0, side * (2 * th.rs - side)));
    if (side > 1) Onyx.rect(x + at - 1, y + in, 2, h - 2 * in, 0xFFFFFFFF);
    if (at > 44) tag("Off", x + 6, y + h - 24);
    if (w - at > 44) tag("On", x + w - 12 - Onyx.width("On", 11.5f, true) - 4, y + h - 24);
  }

  private static void tag(String s, float x, float y) {
    Onyx.round(x, y, Onyx.width(s, 11.5f, true) + 12, 18, 9, 0xB0000000);
    Onyx.text(s, x + 6, y + 2.5f, 11.5f, true, 0xFFFFFFFF);
  }

  /** A few chat lines in the game's own font. */
  private static void chat(List<String> lines, float x, float y, float w, float h) {
    Onyx.round(x, y, w, h, 8, 0xFF3C5A46);
    float size = 1.45f, row = 9 * size + 3, top = y + h - 14 - lines.size() * row;
    Onyx.rect(x + 1, top - 3, w - 2, lines.size() * row + 5, 0x80000000);
    Minecraft mc = Minecraft.getMinecraft();
    for (String l : lines) {
      float s = Math.min(size, (w - 16) / Math.max(1, mc.fontRendererObj.getStringWidth(l)));
      GlStateManager.pushMatrix();
      GlStateManager.translate(x + 8, top, 0);
      GlStateManager.scale(s, s, 1);
      GlStateManager.enableTexture2D();
      mc.fontRendererObj.drawStringWithShadow(l, 0, 0, 0xFFFFFFFF);
      GlStateManager.popMatrix();
      top += row;
    }
    GlStateManager.color(1, 1, 1, 1);
  }

  private static void crosshair(CrosshairModule m, String tab, float x, float y, float w, float h) {
    Onyx.rect(x, y, w / 2, h, 0xFF6C93C7);
    Onyx.rect(x + w / 2, y, w / 2, h, 0xFF2B3A26);
    Onyx.clip(x, y, w, h);
    float gui = Onyx.unitsPerGui();
    GlStateManager.pushMatrix();
    try {
      GlStateManager.translate(x + w / 2, y + h / 2, 0);
      GlStateManager.scale(gui * 1.6f, gui * 1.6f, 1);
      m.sample(tab);
    } finally {
      GlStateManager.popMatrix();
      GlStateManager.enableBlend();
      GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
      GlStateManager.disableDepth();
      Onyx.unclip();
    }
  }

  // ---- the block outline on a block seen from a corner ----

  private static void block(BlockOverlayModule m, float x, float y, float w, float h) {
    Onyx.rect(x, y, w, h, 0xFF7FA6DC);
    Onyx.rect(x, y + h * 0.62f, w, h * 0.38f, 0xFF56803A);
    float s = h * 0.33f, cx = x + w / 2, cy = y + h * 0.5f;
    // top, left and right side: the corners as (along, down) on the block
    float[][] p = {{0, -s}, {s * 0.9f, -s * 0.5f}, {0, 0}, {-s * 0.9f, -s * 0.5f}, {-s * 0.9f, s * 0.55f}, {0, s * 1.05f}, {s * 0.9f, s * 0.55f}};
    float[] along = {1, 2, 1, 0, 0, 1, 2}, down = {0, 0, 0, 0, 1, 1, 1};
    int[][] faces = {{3, 0, 1, 2}, {3, 2, 5, 4}, {2, 1, 6, 5}};
    int[] stone = {0xFF9A9A9A, 0xFF707070, 0xFF838383};
    GlStateManager.disableTexture2D();
    GlStateManager.disableCull();
    GlStateManager.enableBlend();
    GL11.glShadeModel(GL11.GL_SMOOTH);
    GL11.glBegin(GL11.GL_QUADS);
    for (int f = 0; f < 3; f++) for (int c : faces[f]) corner(stone[f], cx + p[c][0], cy + p[c][1]);
    if (m.fill.get() && !m.none.get()) for (int[] face : faces) for (int c : face) corner(m.resolve(m.fillColor.get(), along[c], down[c]), cx + p[c][0], cy + p[c][1]);
    GL11.glEnd();
    if (m.outline.get() && !m.none.get()) {
      int[][] edges = {{3, 0}, {0, 1}, {1, 2}, {2, 3}, {3, 4}, {2, 5}, {1, 6}, {4, 5}, {5, 6}};
      float t = Math.max(0.5f, m.width.get() * 0.4f);
      GL11.glBegin(GL11.GL_QUADS);
      for (int[] e : edges) {
        float ax = cx + p[e[0]][0], ay = cy + p[e[0]][1], bx = cx + p[e[1]][0], by = cy + p[e[1]][1];
        float dx = bx - ax, dy = by - ay, l = (float) Math.sqrt(dx * dx + dy * dy), nx = -dy / l * t, ny = dx / l * t;
        int a = m.resolve(m.outlineColor.get(), along[e[0]], down[e[0]]), b = m.resolve(m.outlineColor.get(), along[e[1]], down[e[1]]);
        corner(a, ax + nx, ay + ny);
        corner(a, ax - nx, ay - ny);
        corner(b, bx - nx, by - ny);
        corner(b, bx + nx, by + ny);
      }
      GL11.glEnd();
    }
    GL11.glShadeModel(GL11.GL_FLAT);
    GL11.glColor4f(1, 1, 1, 1); // coloured past the state manager
    GlStateManager.color(1, 1, 1, 1);
    GlStateManager.enableTexture2D();
  }

  private static void corner(int c, float x, float y) {
    GL11.glColor4f((c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f, (c >>> 24) / 255f);
    GL11.glVertex2f(x, y);
  }
}
