package dev.cbui.feature.breakprogress;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.render.VulkanApi;
import dev.cbui.hud.Setting;
import dev.cbui.input.InputTrack;
import dev.cbui.render.Draw;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.DestroyBlockProgress;
import dev.luka.compat.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.entity.RenderManager;
import org.lwjgl.opengl.GL11;

/**
 * Block Break Progress: how far the block you are breaking is, on the block itself. A box that grows
 * (or fills up) with the progress, its colour going from the start colour to the done colour, and a label with the
 * percentage and/or the time left (estimated from how fast the progress went over the last ticks). Optionally the same
 * for other players' breaking (from the server's break stages, in steps of 10 %).
 *
 * The own progress comes from {@link InputTrack}, so a SubFrame replay shows it as it was (the recording carries it);
 * a replay made before that (no recorded progress) shows the crack stage the replay draws instead (10 % steps).
 * Cost: one small batch of quads and one label per frame while breaking, nothing otherwise.
 *
 * 1.7.10 port: no BlockPos (x, y, z ints), Tessellator.instance, static RenderManager.renderPos*, raw damagedBlocks map.
 */
public final class BreakProgressModule extends FeatureModule {
  static final String GROW = "Grow", FILL = "Fill up", WHOLE = "Whole block";
  static final String PERCENT = "Percent", TIME = "Time left", BOTH = "Both";

  private final Setting.Toggle box = grouped("Box", add(new Setting.Toggle("Show box", true, "")));
  private final Setting.Choice style = Setting.showWhen(grouped("Box", add(Setting.tip(new Setting.Choice("Box style", GROW, GROW, FILL, WHOLE),
      "Grow: from the middle. Fill up: from the bottom. Whole block: colour only"))),
      () -> box.get());
  private final Setting.Color startColor = Setting.showWhen(grouped("Box", add(new Setting.Color("Start colour", 0x55FF3B3B,
      ""))), () -> box.get());
  private final Setting.Color doneColor = Setting.showWhen(grouped("Box", add(new Setting.Color("Done colour", 0x5543FF6B,
      "Colour just before the block breaks"))), () -> box.get());
  private final Setting.Toggle outline = Setting.showWhen(grouped("Box", add(new Setting.Toggle("Outline", true,
      ""))), () -> box.get());
  private final Setting.Slider outlineWidth = Setting.showWhen(grouped("Box", add(new Setting.Slider("Outline width", 2, 1, 5, .5f,
      ""))), () -> box.get() && outline.get());

  private final Setting.Toggle text = grouped("Label", add(new Setting.Toggle("Show label", true, "")));
  private final Setting.Choice textShows = Setting.showWhen(grouped("Label", add(Setting.tip(new Setting.Choice("Label shows", PERCENT, PERCENT, TIME, BOTH),
      "The percentage, the time left (estimated from your speed), or both"))), () -> text.get());
  private final Setting.Toggle textGradient = Setting.showWhen(grouped("Label", add(new Setting.Toggle("Label follows progress colour", true,
      "Off: the text uses Label colour"))), () -> text.get());
  private final Setting.Color textColor = Setting.showWhen(grouped("Label", add(new Setting.Color("Label colour", 0xFFFFFFFF, ""))),
      () -> text.get() && !textGradient.get());
  private final Setting.Slider textSize = Setting.showWhen(grouped("Label", add(new Setting.Slider("Label size", 1, .5f, 3, .1f, ""))),
      () -> text.get());
  private final Setting.Toggle textShadow = Setting.showWhen(grouped("Label", add(new Setting.Toggle("Label shadow", true, ""))),
      () -> text.get());

  private final Setting.Toggle throughWalls = grouped("Look", add(new Setting.Toggle("Visible through blocks", true,
      "")));
  private final Setting.Toggle others = grouped("Look", add(new Setting.Toggle("Other players", false,
      "Also show other players' breaking, in steps of 10 %")));

  // progress speed for "time left": the last progress values per tick
  private float lastProgress = -1;
  private int lastX, lastY, lastZ;
  private float rate; // progress per tick, smoothed
  private final float[] state = new float[4];
  private String label = "";
  private int labelKey = Integer.MIN_VALUE;

  public BreakProgressModule() {
    super("Block Break Progress", false);
  }

  @Override public String category() {
    return "VISUALS";
  }

  @Override public void tick() {
    InputTrack.breaking(state);
    float p = state[3];
    int x = (int) state[0], y = (int) state[1], z = (int) state[2];
    if (p < 0 || x != lastX || y != lastY || z != lastZ || lastProgress < 0 || p < lastProgress) {
      rate = 0;
    } else {
      float step = p - lastProgress;
      rate = rate == 0 ? step : rate + (step - rate) * 0.5f;
    }
    lastProgress = p;
    lastX = x;
    lastY = y;
    lastZ = z;
  }

  /** From the world pass (RenderGlobal.renderEntities TAIL). */
  /** Calls of the world hook (test bot, through InputTrack.debug). */
  public static int renders;

  public static void render(float partialTicks, Map<?, ?> damaged) {
    renders++;
    BreakProgressModule m = Features.get(BreakProgressModule.class);
    if (m == null || !m.enabled() || VulkanApi.afterPack(() -> m.drawSafely(partialTicks, damaged))) return;
    m.drawSafely(partialTicks, damaged);
  }

  private void drawSafely(float partialTicks, Map<?, ?> damaged) {
    try {
      draw(partialTicks, damaged);
    } catch (Throwable error) {
      Cbui.reportOnce("block break progress", error);
    }
  }

  private void draw(float partialTicks, Map<?, ?> damaged) {
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.theWorld == null) return;
    InputTrack.breaking(state);
    // a replay without recorded progress (older recordings): the recorded player's crack stage, in steps of 10 %
    if (InputTrack.breakFromCracks()) {
      state[3] = -1;
      Object found = damaged != null && mc.thePlayer != null ? damaged.get(mc.thePlayer.getEntityId()) : null;
      DestroyBlockProgress mine = found instanceof DestroyBlockProgress ? (DestroyBlockProgress) found : null;
      if (mine != null && mine.getPartialBlockDamage() >= 0 && mine.getPartialBlockDamage() <= 9) {
        state[0] = mine.getPartialBlockX();
        state[1] = mine.getPartialBlockY();
        state[2] = mine.getPartialBlockZ();
        state[3] = (mine.getPartialBlockDamage() + 1) / 10f;
      }
    }
    boolean own = state[3] >= 0;
    boolean otherAny = others.get() && damaged != null && !damaged.isEmpty();
    if (!own && !otherAny) return;
    RenderManager rm = RenderManager.instance;
    double cx = RenderManager.renderPosX, cy = RenderManager.renderPosY, cz = RenderManager.renderPosZ;

    GlStateManager.pushMatrix();
    boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
    // full brightness: the world pass leaves the lightmap on, and the label sits inside the block (light 0)
    mc.entityRenderer.disableLightmap(0);
    try {
      GlStateManager.disableLighting();
      GlStateManager.disableTexture2D();
      GlStateManager.enableBlend();
      GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
      GlStateManager.disableCull();
      GlStateManager.depthMask(false);
      if (throughWalls.get()) GlStateManager.disableDepth();
      if (own) drawBlock((int) state[0], (int) state[1], (int) state[2], Math.min(1, state[3]), cx, cy, cz, true, mc, rm);
      if (otherAny) {
        int me = mc.thePlayer != null ? mc.thePlayer.getEntityId() : Integer.MIN_VALUE;
        for (Map.Entry<?, ?> e : damaged.entrySet()) {
          if (e.getKey() instanceof Integer && (Integer) e.getKey() == me) continue;
          if (!(e.getValue() instanceof DestroyBlockProgress)) continue;
          DestroyBlockProgress d = (DestroyBlockProgress) e.getValue();
          int stage = d.getPartialBlockDamage();
          if (stage < 0 || stage > 9) continue;
          int px = d.getPartialBlockX(), py = d.getPartialBlockY(), pz = d.getPartialBlockZ();
          if (own && px == (int) state[0] && py == (int) state[1] && pz == (int) state[2]) continue;
          drawBlock(px, py, pz, (stage + 1) / 10f, cx, cy, cz, false, mc, rm);
        }
      }
    } finally {
      GlStateManager.enableDepth();
      GlStateManager.depthMask(true);
      if (cull) GlStateManager.enableCull();
      GlStateManager.enableTexture2D();
      GlStateManager.color(1, 1, 1, 1);
      mc.entityRenderer.enableLightmap(0);
      GlStateManager.popMatrix();
    }
  }

  private void drawBlock(int bx, int by, int bz, float p, double cx, double cy, double cz, boolean own, Minecraft mc, RenderManager rm) {
    double x = bx - cx, y = by - cy, z = bz - cz;
    int colour = Draw.lerpColor(startColor.get(), doneColor.get(), p);
    if (box.get()) {
      double x0, y0, z0, x1, y1, z1;
      String s = style.get();
      if (GROW.equals(s)) {
        double h = 0.5 * Math.max(0.04, p) + 0.002;
        x0 = 0.5 - h; y0 = 0.5 - h; z0 = 0.5 - h; x1 = 0.5 + h; y1 = 0.5 + h; z1 = 0.5 + h;
      } else if (FILL.equals(s)) {
        x0 = -0.002; z0 = -0.002; x1 = 1.002; z1 = 1.002; y0 = -0.002; y1 = Math.max(0.02, p) + 0.002;
      } else {
        x0 = y0 = z0 = -0.002; x1 = y1 = z1 = 1.002;
      }
      x0 += x; x1 += x; y0 += y; y1 += y; z0 += z; z1 += z;
      // one colour per draw through the GL colour (as Block Overlay does): the world pass does not take vertex colours
      // on every renderer
      // (1.7.10: no colour set on the Tessellator, so it draws with the GL colour)
      Tessellator wr = Tessellator.instance;
      colour(colour);
      wr.startDrawingQuads();
      faces(wr, x0, y0, z0, x1, y1, z1);
      wr.draw();
      if (outline.get()) {
        GL11.glLineWidth(outlineWidth.get());
        colour(colour | 0xFF000000);
        wr.startDrawing(GL11.GL_LINES);
        edges(wr, x0, y0, z0, x1, y1, z1);
        wr.draw();
        GL11.glLineWidth(1f);
      }
      GlStateManager.color(1, 1, 1, 1);
    }
    if (text.get()) label(x + 0.5, y + 0.5, z + 0.5, p, own, colour, mc, rm);
  }

  private void label(double x, double y, double z, float p, boolean own, int colour, Minecraft mc, RenderManager rm) {
    String shows = textShows.get();
    int pct = Math.round(p * 100);
    String s;
    int key = pct * 31 + shows.hashCode() + (own ? 1 : 0);
    if (own && !PERCENT.equals(shows) && rate > 0) {
      float ticksLeft = (1 - p) / rate;
      int tenths = Math.max(0, Math.round(ticksLeft / 2f)); // ticks to tenths of a second
      key = key * 131 + tenths;
      if (key != labelKey) {
        String time = (tenths / 10) + "." + (tenths % 10) + "s";
        label = TIME.equals(shows) ? time : pct + "%  " + time;
      }
    } else if (key != labelKey) {
      label = pct + "%";
    }
    labelKey = key;
    s = label;
    FontRenderer font = mc.fontRendererObj;
    int c = textGradient.get() ? colour | 0xFF000000 : textColor.get();
    float scale = 0.025f * textSize.get();
    GlStateManager.pushMatrix();
    try {
      GlStateManager.translate(x, y, z);
      boolean front = mc.gameSettings.thirdPersonView == 2;
      GlStateManager.rotate(-rm.playerViewY, 0, 1, 0);
      GlStateManager.rotate(front ? -rm.playerViewX : rm.playerViewX, 1, 0, 0);
      GlStateManager.scale(-scale, -scale, scale);
      GlStateManager.enableTexture2D();
      int w = font.getStringWidth(s);
      font.drawString(s, -w / 2, -font.FONT_HEIGHT / 2, c, textShadow.get());
      GlStateManager.disableTexture2D();
    } finally {
      GlStateManager.popMatrix();
    }
  }

  private static void colour(int c) {
    GlStateManager.color((c >> 16 & 255) / 255f, (c >> 8 & 255) / 255f, (c & 255) / 255f, (c >>> 24) / 255f);
  }

  private static void v(Tessellator wr, double x, double y, double z) {
    wr.addVertex(x, y, z);
  }

  private static void faces(Tessellator wr, double x0, double y0, double z0, double x1, double y1, double z1) {
    v(wr, x0, y0, z0); v(wr, x1, y0, z0); v(wr, x1, y0, z1); v(wr, x0, y0, z1);
    v(wr, x0, y1, z0); v(wr, x0, y1, z1); v(wr, x1, y1, z1); v(wr, x1, y1, z0);
    v(wr, x0, y0, z0); v(wr, x0, y1, z0); v(wr, x1, y1, z0); v(wr, x1, y0, z0);
    v(wr, x0, y0, z1); v(wr, x1, y0, z1); v(wr, x1, y1, z1); v(wr, x0, y1, z1);
    v(wr, x0, y0, z0); v(wr, x0, y0, z1); v(wr, x0, y1, z1); v(wr, x0, y1, z0);
    v(wr, x1, y0, z0); v(wr, x1, y1, z0); v(wr, x1, y1, z1); v(wr, x1, y0, z1);
  }

  private static final int[][] EDGES = {{0, 1}, {1, 2}, {2, 3}, {3, 0}, {4, 5}, {5, 6}, {6, 7}, {7, 4}, {0, 4}, {1, 5}, {2, 6}, {3, 7}};

  private static void edges(Tessellator wr, double x0, double y0, double z0, double x1, double y1, double z1) {
    double[][] p = {{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}, {x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}};
    for (int[] k : EDGES) {
      v(wr, p[k[0]][0], p[k[0]][1], p[k[0]][2]);
      v(wr, p[k[1]][0], p[k[1]][1], p[k[1]][2]);
    }
  }

  // the menu shows the main rows first, the rest folded (2026-12-09)
  {
    foldRows("Start colour", "Done colour", "Outline", "Outline width", "Label shows", "Label follows progress colour", "Label colour", "Label size", "Label shadow");
    regroup("More", "Visible through blocks", "Other players");
    fold("More");
  }
}
