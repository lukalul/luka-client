package dev.cbui.feature.hitboxes;

import dev.cbui.Cbui;
import dev.cbui.mixin.EntityArrowAccessor;
import dev.cbui.mixin.HitboxesFovInvoker;
import java.nio.FloatBuffer;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.culling.ICamera;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.passive.EntityHorse;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.entity.projectile.EntityWitherSkull;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.Vec3;
import net.minecraft.world.World;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/**
 * Draws every hitbox of a frame in one batch, after the world's entities. Lines are flat strips that face the camera
 * and are sized in screen pixels, so they look the same with any renderer, field of view or zoom.
 *
 * <p>All positions are relative to the render origin (the interpolated viewer position) that entities are drawn
 * against. The real camera position and facing come from the current modelview matrix, which already holds view
 * bobbing and the third-person offset.
 */
public final class HitboxPass {
  private static final int QUADS = 7;
  /** Base strip width in screen pixels for a width setting of 1. */
  private static final float PIXELS_PER_WIDTH = 2.5F;
  /** Beyond this distance lines start to thin out (with "Shrink lines far away"). */
  private static final double FULL_WIDTH_RANGE = 4.0;
  /** World length of one dash step per unit of the dash setting. */
  private static final double DASH_UNIT = 0.05;
  /** Dashes never get shorter than this on screen. */
  private static final double MIN_DASH_PIXELS = 4.0;
  private static final double NEAR = 0.05;
  private static final double LOOK_LENGTH = 2.0;
  private static final double MAX_BOX = 16.0;

  private static final HitboxPass INSTANCE = new HitboxPass();
  private static volatile boolean broken;

  private final Minecraft mc = Minecraft.getMinecraft();
  private final FloatBuffer matrix = BufferUtils.createFloatBuffer(16);

  // camera, relative to the render origin
  private double camX, camY, camZ;
  private double fwdX, fwdY, fwdZ;
  /** World size of one screen pixel at a depth of 1 block. */
  private double pixelAtOne;
  private boolean shrink;

  private WorldRenderer buffer;
  private boolean drawing;
  // GL state found before drawing, to put back afterwards
  private boolean hadBlend, hadTexture, hadLighting, hadCull, hadAlpha, hadFog, hadDepth;

  private HitboxPass() {}

  /** Called once per frame after entities and block entities are drawn. */
  public static void run(ICamera camera, float partialTicks) {
    if (broken) return;
    HitboxesModule module = HitboxesModule.active();
    if (module == null) return;
    try {
      INSTANCE.frame(module, camera, partialTicks);
    } catch (Throwable error) {
      broken = true;
      Cbui.reportOnce("hitboxes", error);
      try {
        INSTANCE.abort();
      } catch (Throwable ignored) {
        // already reported
      }
    }
  }

  private void frame(HitboxesModule module, ICamera camera, float pt) {
    EntityPlayerSP you = mc.thePlayer;
    World world = mc.theWorld;
    if (you == null || world == null || camera == null) return;
    if (module.hideWithHud.get() && mc.gameSettings.hideGUI) return;
    if (you.hasReducedDebug() || mc.gameSettings.reducedDebugInfo) return;
    boolean firstPerson = mc.gameSettings.thirdPersonView == 0;
    List<Entity> entities = world.loadedEntityList;
    if (firstPerson && entities.size() <= 1) return;
    if (!module.anythingToDraw()) return;

    RenderManager manager = mc.getRenderManager();
    double ox = manager.viewerPosX, oy = manager.viewerPosY, oz = manager.viewerPosZ;
    sampleView();
    float fov = ((HitboxesFovInvoker) mc.entityRenderer).cbui$hitboxFov(pt, true);
    pixelAtOne = 2.0 * Math.tan(Math.toRadians(fov) / 2.0) / Math.max(1, mc.displayHeight);
    boolean vanilla = module.vanillaBoxes.get();
    shrink = module.shrinkFar.get() && !vanilla;
    boolean toggled = module.toggled.get();
    Entity view = mc.getRenderViewEntity();
    Entity pointed = mc.pointedEntity;
    Entity mount = you.ridingEntity;
    HitboxGroup arrowRules = module.groups[HitboxesModule.ARROWS];
    Vec3 eyes = you.getPositionEyes(pt);
    reachEyeX = eyes.xCoord - ox;
    reachEyeY = eyes.yCoord - oy;
    reachEyeZ = eyes.zCoord - oz;
    double reach = mc.playerController != null && mc.playerController.extendedReach() ? 6.0 : 3.0;
    reachSq = reach * reach;
    reachFrom = you;

    for (int i = 0, n = entities.size(); i < n; i++) {
      Entity e = entities.get(i);
      if (e == null || e.isDead) continue;
      int category = HitboxesModule.categoryOf(e, you);
      if (!module.shows(category)) continue;
      String mode = module.visibilityOf(category).visibility.get();
      if (HitboxGroup.NEVER.equals(mode)) continue;
      if (HitboxGroup.WHEN_TOGGLED.equals(mode) && !toggled) continue;
      if (HitboxGroup.WHEN_AIMED.equals(mode) && e != pointed) continue;
      if (category == HitboxesModule.ARROWS && !arrowRules.stuckArrows.get()
          && e instanceof EntityArrow && ((EntityArrowAccessor) e).cbui$inGround()) continue;
      HitboxGroup look = module.lookOf(category);
      if (!vanilla && !look.anyPart()) continue;
      if (e == view && firstPerson) continue;
      if (e.isInvisible() || e.isInvisibleToPlayer(you)) continue;
      if (hologram(e)) continue;
      if (e != mount) {
        if (!world.isBlockLoaded(new BlockPos(e))) continue;
        if (!manager.shouldRender(e, camera, ox, oy, oz)) continue;
      }
      entity(module, look, e, e == pointed, world, ox, oy, oz, pt);
    }
    finish();
  }

  /** Server tricks that would otherwise draw boxes for text holograms or across the whole screen. */
  private static boolean hologram(Entity e) {
    if (e instanceof EntityWitherSkull && (e.riddenByEntity != null || e.ridingEntity != null)) return true;
    if (e.ridingEntity instanceof EntityWitherSkull) return true;
    if (e instanceof EntityHorse && ((EntityHorse) e).getGrowingAge() < -100000) return true;
    AxisAlignedBB box = e.getEntityBoundingBox();
    if (box == null) return true;
    double w = box.maxX - box.minX, h = box.maxY - box.minY, d = box.maxZ - box.minZ;
    return w < 0 || h < 0 || d < 0 || w > MAX_BOX || h > MAX_BOX || d > MAX_BOX;
  }

  /** Your eyes this frame, relative to the view, and the reach the game allows; for the in-range colours. */
  private double reachEyeX, reachEyeY, reachEyeZ, reachSq;
  private Entity reachFrom;

  /** Whether the area an attack hits (the box grown by its collision border) is within your reach from your eyes. */
  private boolean inReach(Entity e, AxisAlignedBB box, double sx, double sy, double sz) {
    if (e == reachFrom || e == reachFrom.ridingEntity || !e.canBeCollidedWith()) return false;
    double b = e.getCollisionBorderSize();
    double dx = gap(reachEyeX, box.minX - b + sx, box.maxX + b + sx);
    double dy = gap(reachEyeY, box.minY - b + sy, box.maxY + b + sy);
    double dz = gap(reachEyeZ, box.minZ - b + sz, box.maxZ + b + sz);
    return dx * dx + dy * dy + dz * dz <= reachSq;
  }

  private static double gap(double v, double min, double max) {
    return v < min ? min - v : v > max ? v - max : 0.0;
  }

  private void entity(HitboxesModule module, HitboxGroup look, Entity e, boolean aimed, World world,
      double ox, double oy, double oz, float pt) {
    AxisAlignedBB box = e.getEntityBoundingBox();
    boolean vanilla = module.vanillaBoxes.get();
    double grow = module.reachMargin.get() && !vanilla ? e.getCollisionBorderSize() : 0.0;
    // Move the box from the entity's current position to where it is drawn this frame.
    double sx = e.lastTickPosX + (e.posX - e.lastTickPosX) * pt - e.posX - ox;
    double sy = e.lastTickPosY + (e.posY - e.lastTickPosY) * pt - e.posY - oy;
    double sz = e.lastTickPosZ + (e.posZ - e.lastTickPosZ) * pt - e.posZ - oz;
    double x0 = box.minX - grow + sx, y0 = box.minY - grow + sy, z0 = box.minZ - grow + sz;
    double x1 = box.maxX + grow + sx, y1 = box.maxY + grow + sy, z1 = box.maxZ + grow + sz;
    double eyeY = e.lastTickPosY + (e.posY - e.lastTickPosY) * pt - oy + e.getEyeHeight();
    double eyeX = (x0 + x1) / 2.0, eyeZ = (z0 + z1) / 2.0;
    if (vanilla) {
      vanillaBox(e, x0, y0, z0, x1, y1, z1, eyeX, eyeY, eyeZ, pt);
      return;
    }

    int state = 0;
    if (look.hitColours.get() && e instanceof EntityLivingBase && ((EntityLivingBase) e).hurtTime > 0) state = 2;
    else if (look.aimedColours.get() && aimed) state = 1;
    else if (look.rangeColours.get() && inReach(e, box, sx, sy, sz)) state = 3;
    int team = state == 0 && module.teamColours.get() ? teamColour(e) : -1;
    boolean dashed = HitboxGroup.DASHED.equals(look.pattern.get());
    float dash = look.dash.get();

    double k = look.throughModel.get() ? pullFactor(world, x0, y0, z0, x1, y1, z1, ox, oy, oz) : 1.0;
    if (k != 1.0) {
      x0 = pull(x0, camX, k); x1 = pull(x1, camX, k);
      y0 = pull(y0, camY, k); y1 = pull(y1, camY, k);
      z0 = pull(z0, camZ, k); z1 = pull(z1, camZ, k);
    }
    double ey = k != 1.0 ? pull(eyeY, camY, k) : eyeY;

    if (look.fill.get()) {
      paintSolid(x0, y0, z0, x1, y1, z1, tint(look.pick(look.fillColour.get(), look.fillAimed.get(), look.fillHit.get(), look.fillRange.get(), state), team));
    }
    if (look.edges.get()) {
      int c = tint(look.pick(look.edgeColour.get(), look.edgeAimed.get(), look.edgeHit.get(), look.edgeRange.get(), state), team);
      float w = look.edgeWidth.get();
      chroma = module.chroma.get() && state == 0 && team == -1 ? module : null;
      cx = x0; cy = y1; cz = z0;
      edges(x0, y0, z0, x1, y1, z1, w, c, dashed, dash);
    }
    if (look.eye.get()) {
      int c = look.pick(look.eyeColour.get(), look.eyeAimed.get(), look.eyeHit.get(), look.eyeRange.get(), state);
      float w = look.eyeWidth.get();
      line(x0, ey, z0, x1, ey, z0, w, c, dashed, dash);
      line(x1, ey, z0, x1, ey, z1, w, c, dashed, dash);
      line(x1, ey, z1, x0, ey, z1, w, c, dashed, dash);
      line(x0, ey, z1, x0, ey, z0, w, c, dashed, dash);
    }
    if (look.look.get()) {
      // Never pulled forward: it starts at the real eyes.
      Vec3 dir = e.getLook(pt);
      int c = look.pick(look.lookColour.get(), look.lookAimed.get(), look.lookHit.get(), look.lookRange.get(), state);
      line(eyeX, eyeY, eyeZ, eyeX + dir.xCoord * LOOK_LENGTH, eyeY + dir.yCoord * LOOK_LENGTH,
          eyeZ + dir.zCoord * LOOK_LENGTH, look.lookWidth.get(), c, dashed, dash);
    }
  }

  /** The card while this box's edges are in chroma, else null; and the box's near top corner. */
  private HitboxesModule chroma;
  private double cx, cy, cz;

  /** The twelve edges of a box. */
  private void edges(double x0, double y0, double z0, double x1, double y1, double z1, float w, int c, boolean dashed, float dash) {
    if ((c >>> 24) == 0) return;
    // Depth and half line width of the corners, worked out once: bit 0 is x1, bit 1 is y1, bit 2 is z1.
    double[] half = cornerHalf;
    boolean plain = !dashed && x1 - x0 > 1e-6 && y1 - y0 > 1e-6 && z1 - z0 > 1e-6;
    for (int i = 0; plain && i < 8; i++) {
      double x = (i & 1) == 0 ? x0 : x1, y = (i & 2) == 0 ? y0 : y1, z = (i & 4) == 0 ? z0 : z1, d = depth(x, y, z);
      plain = d >= NEAR;
      half[i] = pixels(w, x, y, z) * 0.5 * d * pixelAtOne;
    }
    for (int axis = 0; axis < 3; axis++) {
      int along = 1 << axis;
      for (int i = 0; i < 8; i++) {
        if ((i & along) != 0) continue;
        int j = i | along;
        double ax = (i & 1) == 0 ? x0 : x1, ay = (i & 2) == 0 ? y0 : y1, az = (i & 4) == 0 ? z0 : z1;
        double bx = (j & 1) == 0 ? x0 : x1, by = (j & 2) == 0 ? y0 : y1, bz = (j & 4) == 0 ? z0 : z1;
        int colour = chroma == null ? c : dev.cbui.render.Chroma.color(chroma.chromaStyle.get(), 12000F / chroma.chromaSpeed.get(), c,
            (float) (((ax + bx) / 2 - cx + (az + bz) / 2 - cz) * 45), (float) ((cy - (ay + by) / 2) * 25), 0.8F);
        if (plain) strip(ax, ay, az, bx, by, bz, axis == 0 ? 1 : 0, axis == 1 ? 1 : 0, axis == 2 ? 1 : 0, half[i], half[j], colour);
        else if (axis == 0 && az == z1 || axis == 2 && ax == x0) line(bx, by, bz, ax, ay, az, w, colour, dashed, dash); // dashes run around the box
        else line(ax, ay, az, bx, by, bz, w, colour, dashed, dash);
      }
    }
  }

  private final double[] cornerHalf = new double[8];

  /**
   * "Vanilla boxes": what the game's own F3+B draws (RenderManager.renderDebugBoundingBox): the box in white, on
   * living entities a thin red band at eye height (0.01 above and below), and a blue line 2 blocks along the look.
   */
  private void vanillaBox(Entity e, double x0, double y0, double z0, double x1, double y1, double z1,
      double eyeX, double eyeY, double eyeZ, float pt) {
    final int white = 0xFFFFFFFF, red = 0xFFFF0000, blue = 0xFF0000FF;
    final float w = 1.0f;
    chroma = null;
    edges(x0, y0, z0, x1, y1, z1, w, white, false, 0);
    if (e instanceof EntityLivingBase) {
      for (int k = -1; k <= 1; k += 2) {
        double ey = eyeY + k * 0.01;
        line(x0, ey, z0, x1, ey, z0, w, red, false, 0);
        line(x1, ey, z0, x1, ey, z1, w, red, false, 0);
        line(x1, ey, z1, x0, ey, z1, w, red, false, 0);
        line(x0, ey, z1, x0, ey, z0, w, red, false, 0);
      }
    }
    Vec3 dir = e.getLook(pt);
    line(eyeX, eyeY, eyeZ, eyeX + dir.xCoord * LOOK_LENGTH, eyeY + dir.yCoord * LOOK_LENGTH, eyeZ + dir.zCoord * LOOK_LENGTH,
        w, blue, false, 0);
  }

  /** The 16 chat colours as the font draws them, by code 0-9, a-f. */
  private static final int[] CHAT_RGB = {0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
      0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF};

  /**
   * "Team colours": the colour a player's name is drawn in, from the last colour code of their scoreboard team's prefix.
   * Hypixel and CompMC put every player alone in a team and show the side only there (CompMC "\u00a7cR ", Hypixel
   * "\u00a7a\u00a7lG \u00a7r\u00a7a"); the team's own colour field is not the side on either. -1 when there is none.
   */
  private static int teamColour(Entity e) {
    if (!(e instanceof net.minecraft.entity.player.EntityPlayer) || e.worldObj == null) return -1;
    net.minecraft.scoreboard.ScorePlayerTeam team = e.worldObj.getScoreboard().getPlayersTeam(e.getName());
    if (team == null) return -1;
    String prefix = team.getColorPrefix();
    int code = -1;
    for (int i = 0; prefix != null && i + 1 < prefix.length(); i++) {
      if (prefix.charAt(i) != '\u00a7') continue;
      int c = "0123456789abcdef".indexOf(Character.toLowerCase(prefix.charAt(i + 1)));
      if (c >= 0) code = c;
    }
    return code < 0 ? -1 : CHAT_RGB[code];
  }

  /** {@code colour} in the team colour of this player's name, with its own opacity; unchanged without a team. */
  public static int teamTint(Entity e, int colour) {
    return tint(colour, teamColour(e));
  }

  /** The colour with its own opacity and the team's RGB, or unchanged without a team colour. */
  private static int tint(int colour, int team) {
    return team < 0 ? colour : (colour & 0xFF000000) | team;
  }

  private static double pull(double value, double camera, double k) {
    return camera + (value - camera) * k;
  }

  /**
   * How far to shrink the box toward the camera so it sits in front of the entity's model. Shrinking toward the eye
   * keeps its outline on screen exactly where it was and only brings it closer. Returns 1 (no pull) when the camera is
   * too close or when the space between would cross blocks, so terrain keeps covering it correctly.
   */
  private double pullFactor(World world, double x0, double y0, double z0, double x1, double y1, double z1,
      double ox, double oy, double oz) {
    double dx = (x0 + x1) / 2.0 - camX, dy = (y0 + y1) / 2.0 - camY, dz = (z0 + z1) / 2.0 - camZ;
    double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
    double w = x1 - x0, h = y1 - y0, d = z1 - z0;
    double radius = Math.sqrt(w * w + h * h + d * d) / 2.0 + 0.25;
    if (distance - radius < 0.3) return 1.0;
    double k = (distance - radius) / (distance + radius);
    double lx = Math.min(x0, pull(x0, camX, k)), hx = Math.max(x1, pull(x1, camX, k));
    double ly = Math.min(y0, pull(y0, camY, k)), hy = Math.max(y1, pull(y1, camY, k));
    double lz = Math.min(z0, pull(z0, camZ, k)), hz = Math.max(z1, pull(z1, camZ, k));
    int bx0 = floor(lx + ox + 0.01), bx1 = floor(hx + ox - 0.01);
    int by0 = floor(ly + oy + 0.01), by1 = floor(hy + oy - 0.01);
    int bz0 = floor(lz + oz + 0.01), bz1 = floor(hz + oz - 0.01);
    long cells = (long) (bx1 - bx0 + 3) * (by1 - by0 + 3) * (bz1 - bz0 + 3);
    if (cells > 1500) return 1.0;
    for (int x = bx0 - 1; x <= bx1 + 1; x++) {
      for (int y = by0 - 1; y <= by1 + 1; y++) {
        for (int z = bz0 - 1; z <= bz1 + 1; z++) {
          BlockPos pos = new BlockPos(x, y, z);
          boolean inside = x >= bx0 && x <= bx1 && y >= by0 && y <= by1 && z >= bz0 && z <= bz1;
          if (inside && !world.isAirBlock(pos)) return 1.0;
          // block entities draw past their own block, so they count one block further out
          if (world.getTileEntity(pos) != null) return 1.0;
        }
      }
    }
    return k;
  }

  private static int floor(double value) {
    int i = (int) value;
    return value < i ? i - 1 : i;
  }

  // ---------------------------------------------------------------- geometry

  private void sampleView() {
    matrix.clear();
    GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, matrix);
    float m0 = matrix.get(0), m1 = matrix.get(1), m2 = matrix.get(2);
    float m4 = matrix.get(4), m5 = matrix.get(5), m6 = matrix.get(6);
    float m8 = matrix.get(8), m9 = matrix.get(9), m10 = matrix.get(10);
    float tx = matrix.get(12), ty = matrix.get(13), tz = matrix.get(14);
    camX = -(m0 * tx + m1 * ty + m2 * tz);
    camY = -(m4 * tx + m5 * ty + m6 * tz);
    camZ = -(m8 * tx + m9 * ty + m10 * tz);
    double fx = -m2, fy = -m6, fz = -m10;
    double length = Math.sqrt(fx * fx + fy * fy + fz * fz);
    if (length < 1e-6) {
      fwdX = 0; fwdY = 0; fwdZ = 1;
    } else {
      fwdX = fx / length; fwdY = fy / length; fwdZ = fz / length;
    }
  }

  private double depth(double x, double y, double z) {
    return (x - camX) * fwdX + (y - camY) * fwdY + (z - camZ) * fwdZ;
  }

  /** Line width in screen pixels at a point. */
  private double pixels(float width, double x, double y, double z) {
    double base = width * PIXELS_PER_WIDTH;
    if (!shrink) return base;
    double dx = x - camX, dy = y - camY, dz = z - camZ;
    double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
    if (distance <= FULL_WIDTH_RANGE) return base;
    return Math.max(1.0, base * FULL_WIDTH_RANGE / distance);
  }

  /** A line from one point to another, clipped to the space in front of the camera, solid or dashed. */
  private void line(double ax, double ay, double az, double bx, double by, double bz,
      float width, int colour, boolean dashed, float dashSetting) {
    if ((colour >>> 24) == 0) return;
    double da = depth(ax, ay, az), db = depth(bx, by, bz);
    if (da < NEAR && db < NEAR) return;
    if (da < NEAR) {
      double t = (NEAR - da) / (db - da);
      ax += (bx - ax) * t; ay += (by - ay) * t; az += (bz - az) * t;
    } else if (db < NEAR) {
      double t = (NEAR - db) / (da - db);
      bx += (ax - bx) * t; by += (ay - by) * t; bz += (az - bz) * t;
    }
    if (!dashed) {
      strip(ax, ay, az, bx, by, bz, width, colour);
      return;
    }
    double dx = bx - ax, dy = by - ay, dz = bz - az;
    double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
    if (length < 1e-6) return;
    double mx = (ax + bx) / 2.0, my = (ay + by) / 2.0, mz = (az + bz) / 2.0;
    double step = Math.max(dashSetting * DASH_UNIT, MIN_DASH_PIXELS * depth(mx, my, mz) * pixelAtOne);
    step = Math.max(step, length / 256.0);
    for (double s = 0; s < length; s += 2 * step) {
      double e = Math.min(s + step, length);
      double t0 = s / length, t1 = e / length;
      strip(ax + dx * t0, ay + dy * t0, az + dz * t0, ax + dx * t1, ay + dy * t1, az + dz * t1, width, colour);
    }
  }

  /** One camera-facing strip with square ends; its width is in screen pixels at each end. */
  private void strip(double ax, double ay, double az, double bx, double by, double bz, float width, int colour) {
    double dx = bx - ax, dy = by - ay, dz = bz - az;
    double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
    if (length < 1e-6) return;
    dx /= length; dy /= length; dz /= length;
    strip(ax, ay, az, bx, by, bz, dx, dy, dz, pixels(width, ax, ay, az) * 0.5 * Math.max(NEAR, depth(ax, ay, az)) * pixelAtOne,
        pixels(width, bx, by, bz) * 0.5 * Math.max(NEAR, depth(bx, by, bz)) * pixelAtOne, colour);
  }

  /** The strip itself: the line's direction (length 1) and half its width in the world at each end. */
  private void strip(double ax, double ay, double az, double bx, double by, double bz, double dx, double dy, double dz,
      double ha, double hb, int colour) {
    // Across the line and across the view ray: the same direction anywhere along a straight line.
    double vx = ax - camX, vy = ay - camY, vz = az - camZ;
    double sx = dy * vz - dz * vy, sy = dz * vx - dx * vz, sz = dx * vy - dy * vx;
    double side = Math.sqrt(sx * sx + sy * sy + sz * sz);
    if (side < 1e-9) return; // the line points straight at the camera
    sx /= side; sy /= side; sz /= side;
    ax -= dx * ha; ay -= dy * ha; az -= dz * ha;
    bx += dx * hb; by += dy * hb; bz += dz * hb;
    begin();
    int c = packed(colour);
    corner(ax - sx * ha, ay - sy * ha, az - sz * ha, c);
    corner(ax + sx * ha, ay + sy * ha, az + sz * ha, c);
    corner(bx + sx * hb, by + sy * hb, bz + sz * hb, c);
    corner(bx - sx * hb, by - sy * hb, bz - sz * hb, c);
  }

  private void paintSolid(double x0, double y0, double z0, double x1, double y1, double z1, int colour) {
    if ((colour >>> 24) == 0) return;
    begin();
    int c = packed(colour);
    face(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, c);
    face(x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, c);
    face(x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0, c);
    face(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, c);
    face(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, c);
    face(x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1, c);
  }

  private void face(double ax, double ay, double az, double bx, double by, double bz, double cx, double cy, double cz,
      double dx, double dy, double dz, int c) {
    corner(ax, ay, az, c);
    corner(bx, by, bz, c);
    corner(cx, cy, cz, c);
    corner(dx, dy, dz, c);
  }

  /** Vertices on their way to the buffer, in blocks of 64 quads: one call for 256 corners instead of three for each. */
  private final int[] block = new int[64 * 4 * 4];
  private int filled;

  /** ARGB as the vertex format wants it: red in the lowest byte. */
  private static int packed(int argb) {
    return argb & 0xFF00FF00 | (argb & 0xFF) << 16 | argb >> 16 & 0xFF;
  }

  private void corner(double x, double y, double z, int c) {
    int[] b = block;
    int at = filled;
    b[at] = Float.floatToRawIntBits((float) x);
    b[at + 1] = Float.floatToRawIntBits((float) y);
    b[at + 2] = Float.floatToRawIntBits((float) z);
    b[at + 3] = c;
    filled = at + 4;
    if (filled < b.length) return;
    filled = 0;
    buffer.addVertexData(b);
  }

  // ---------------------------------------------------------------- GL

  private void begin() {
    if (drawing) return;
    hadBlend = GL11.glIsEnabled(GL11.GL_BLEND);
    hadTexture = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
    hadLighting = GL11.glIsEnabled(GL11.GL_LIGHTING);
    hadCull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
    hadAlpha = GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
    hadFog = GL11.glIsEnabled(GL11.GL_FOG);
    hadDepth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
    GlStateManager.disableTexture2D();
    GlStateManager.disableLighting();
    GlStateManager.disableCull();
    GlStateManager.disableAlpha();
    GlStateManager.disableFog();
    GlStateManager.enableBlend();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    GlStateManager.enableDepth();
    GlStateManager.depthMask(false);
    buffer = Tessellator.getInstance().getWorldRenderer();
    buffer.begin(QUADS, DefaultVertexFormats.POSITION_COLOR);
    drawing = true;
  }

  private void finish() {
    if (!drawing) return;
    drawing = false;
    if (filled > 0) { // the rest of the block: quads without a size, which draw nothing
      java.util.Arrays.fill(block, filled, block.length, 0);
      filled = 0;
      buffer.addVertexData(block);
    }
    Tessellator.getInstance().draw();
    restoreState();
  }

  /** After an error: drop what was half built and put GL back. */
  private void abort() {
    if (!drawing) return;
    drawing = false;
    filled = 0;
    try {
      buffer.finishDrawing();
    } catch (Throwable ignored) {
      // nothing more to undo
    }
    restoreState();
  }

  private void restoreState() {
    GlStateManager.depthMask(true);
    if (hadDepth) GlStateManager.enableDepth(); else GlStateManager.disableDepth();
    if (hadTexture) GlStateManager.enableTexture2D(); else GlStateManager.disableTexture2D();
    if (hadLighting) GlStateManager.enableLighting(); else GlStateManager.disableLighting();
    if (hadCull) GlStateManager.enableCull(); else GlStateManager.disableCull();
    if (hadAlpha) GlStateManager.enableAlpha(); else GlStateManager.disableAlpha();
    if (hadFog) GlStateManager.enableFog(); else GlStateManager.disableFog();
    if (hadBlend) GlStateManager.enableBlend(); else GlStateManager.disableBlend();
    GlStateManager.color(1F, 1F, 1F, 1F);
  }
}
