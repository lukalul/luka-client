package dev.cbui.feature.labels;

import dev.cbui.Cbui;
import java.util.ArrayList;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import org.lwjgl.opengl.GL11;

/**
 * Name tags in one pass (2026-12-01, owner's lobby profile: 180 hologram tags, LabelPainter 15 % of the game thread).
 * While the world's entities are drawn, each tag is only noted; right after the entities (before block entities) all of
 * them are drawn together: the shared state is set once, the tags go far to near so a nearer tag's box covers a farther
 * tag's text (before, the order was whatever order the entities came in), each keeps its entity's light like vanilla, and
 * the invisible depth marks that keep ice and water from covering tags are one draw for all tags instead of one each.
 * Tags drawn outside the world pass (the inventory model) are drawn at once, as before.
 */
public final class LabelBatch {
  /** True between the start of the world's entity pass and the flush. */
  public static boolean collecting;

  static final class Entry {
    LabelsModule card;
    FontRenderer font;
    float pitch, yaw;
    Entity owner;
    String text;
    double x, y, z, distance;
  }

  private static final ArrayList<Entry> entries = new ArrayList<>();
  private static final ArrayList<Entry> pool = new ArrayList<>();
  /** The tags LabelMesh left for LabelPainter this frame. */
  private static final ArrayList<Entry> rest = new ArrayList<>();
  /** Depth marks: 4 corners x 3 floats each, in camera-relative world units. */
  private static float[] marks = new float[12 * 64];
  private static int markCount;
  private static boolean broken;

  private LabelBatch() {}

  public static void begin() {
    clear();
    collecting = !broken;
  }

  static void add(LabelsModule card, FontRenderer font, float pitch, float yaw, Entity owner, String text, double x, double y, double z) {
    Entry e = pool.isEmpty() ? new Entry() : pool.remove(pool.size() - 1);
    e.card = card;
    e.font = font;
    e.pitch = pitch;
    e.yaw = yaw;
    e.owner = owner;
    e.text = text;
    e.x = x;
    e.y = y;
    e.z = z;
    e.distance = x * x + y * y + z * z;
    entries.add(e);
  }

  /** Draws every noted tag. Called right after the entities and again (with nothing left) at the end of the entity pass. */
  public static void flush() {
    collecting = false;
    if (entries.isEmpty()) return;
    try {
      entries.sort((a, b) -> Double.compare(b.distance, a.distance));
      markCount = 0;
      GlStateManager.disableLighting();
      GL11.glNormal3f(0f, 1f, 0f);
      GlStateManager.depthMask(false);
      GlStateManager.enableBlend();
      GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
      // 2026-12-02: all tags LabelMesh can draw exactly go out in about ten draws; the rest one by one as before
      ArrayList<Entry> painted = entries;
      if (LabelMesh.ENABLED) {
        rest.clear();
        LabelMesh.draw(entries, rest);
        painted = rest;
      }
      for (int i = 0, n = painted.size(); i < n; i++) {
        Entry e = painted.get(i);
        try {
          int light = e.owner.getBrightnessForRender(1f);
          OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, light % 65536, light / 65536);
          LabelPainter.paint(e.card, e.font, e.pitch, e.yaw, e.owner, e.text, e.x, e.y, e.z, true);
        } catch (Throwable error) {
          Cbui.reportOnce("nametag draw", error);
        }
      }
      drawMarks();
    } catch (Throwable error) {
      broken = true;
      Cbui.reportOnce("nametag batch (drawing one by one instead)", error);
    } finally {
      GlStateManager.colorMask(true, true, true, true);
      GlStateManager.depthMask(true);
      GlStateManager.enableDepth();
      GlStateManager.enableTexture2D();
      GlStateManager.enableLighting();
      GlStateManager.disableBlend();
      GlStateManager.color(1f, 1f, 1f, 1f);
      clear();
    }
  }

  private static void clear() {
    rest.clear();
    for (int i = 0, n = entries.size(); i < n; i++) {
      Entry e = entries.get(i);
      e.owner = null;
      e.card = null;
      e.font = null;
      e.text = null;
      pool.add(e);
    }
    entries.clear();
  }

  /**
   * The tag's area in the depth buffer, as LabelPainter places the tag: translate to the tag, turn to face the camera
   * (yaw, then pitch), scale (-s, -s, s), move by lift; the rectangle (left, top)-(right, bottom) in font pixels.
   */
  static void mark(double x, double y, double z, float yaw, float pitch, float scale, float lift,
      float left, float top, float right, float bottom) {
    if (markCount * 12 + 12 > marks.length) marks = java.util.Arrays.copyOf(marks, marks.length * 2);
    double py = Math.toRadians(pitch), yw = Math.toRadians(-yaw);
    double cp = Math.cos(py), sp = Math.sin(py), cy = Math.cos(yw), sy = Math.sin(yw);
    float[] xs = {left, left, right, right}, ys = {top, bottom, bottom, top};
    int at = markCount * 12;
    for (int i = 0; i < 4; i++) {
      double lx = -scale * xs[i], ly = -scale * (ys[i] + lift);
      // rotate about x by pitch (z is 0), then about y by -yaw
      double ry = ly * cp, rz = ly * sp;
      double wx = lx * cy + rz * sy, wz = -lx * sy + rz * cy;
      marks[at++] = (float) (x + wx);
      marks[at++] = (float) (y + ry);
      marks[at++] = (float) (z + wz);
    }
    markCount++;
  }

  private static void drawMarks() {
    if (markCount == 0) return;
    GlStateManager.enableDepth();
    GlStateManager.disableTexture2D();
    GlStateManager.disableCull(); // the corners' winding depends on the view
    GlStateManager.colorMask(false, false, false, false);
    GlStateManager.depthMask(true);
    Tessellator tessellator = Tessellator.getInstance();
    WorldRenderer buffer = tessellator.getWorldRenderer();
    buffer.begin(7, DefaultVertexFormats.POSITION);
    for (int i = 0, n = markCount * 12; i < n; i += 3) buffer.pos(marks[i], marks[i + 1], marks[i + 2]).endVertex();
    tessellator.draw();
    GlStateManager.colorMask(true, true, true, true);
    GlStateManager.depthMask(false);
    GlStateManager.enableCull();
    GlStateManager.enableTexture2D();
  }
}
