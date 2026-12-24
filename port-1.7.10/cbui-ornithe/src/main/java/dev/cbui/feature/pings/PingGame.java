package dev.cbui.feature.pings;

import dev.cbui.mixin.ActiveRenderInfoAccessor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.ISound$AttenuationType;
import net.minecraft.client.audio.PositionedSound;
import net.minecraft.client.gui.GuiPlayerInfo;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.MovingObjectPosition$MovingObjectType;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.Vec3;

/** What the pings read from the game: the players and their teams, the place looked at, the camera. */
final class PingGame {
  private static final double AHEAD = 40, STEP = 50;
  private static final int STEPS = 4;

  private PingGame() {}

  // ---- players

  private static final Map<String, UUID> seen = new HashMap<String, UUID>();
  private static Object seenIn;

  /** The teammates that are in the tab list or named by the server. */
  static List<TeamSides.Player> mates(Minecraft mc) {
    if (mc.getNetHandler() == null || mc.thePlayer == null || mc.theWorld == null) return Collections.emptyList();
    Scoreboard board = mc.theWorld.getScoreboard();
    if (seenIn != mc.theWorld) {
      seenIn = mc.theWorld;
      seen.clear();
    }
    // the tab list has names only: the accounts are those of players seen in this world
    Set<String> names = new HashSet<String>();
    for (Object o : mc.theWorld.playerEntities) {
      EntityPlayer p = (EntityPlayer) o;
      if (!real(p.getCommandSenderName())) continue;
      seen.put(p.getCommandSenderName(), p.getUniqueID());
      names.add(p.getCommandSenderName());
    }
    for (Object o : mc.getNetHandler().playerInfoList) if (real(((GuiPlayerInfo) o).name)) names.add(((GuiPlayerInfo) o).name);
    List<TeamSides.Player> all = new ArrayList<TeamSides.Player>();
    for (String name : names) all.add(player(board, name, seen.get(name)));
    return TeamSides.mates(player(board, mc.thePlayer.getCommandSenderName(), mc.thePlayer.getUniqueID()), all, sent());
  }

  /** Whether the tab list has this player. */
  static boolean listed(Minecraft mc, String name) {
    if (mc.getNetHandler() == null) return false;
    for (Object o : mc.getNetHandler().playerInfoList) if (name.equalsIgnoreCase(((GuiPlayerInfo) o).name)) return true;
    return false;
  }

  /** A player's name: servers also fill the list with lines of their own. */
  private static boolean real(String name) {
    if (name == null || name.isEmpty() || name.length() > 16) return false;
    for (int i = 0; i < name.length(); i++) {
      char c = name.charAt(i);
      if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_')) return false;
    }
    return true;
  }

  private static TeamSides.Player player(Scoreboard board, String name, UUID uuid) {
    ScorePlayerTeam t = board.getPlayersTeam(name);
    return new TeamSides.Player(name, uuid, t == null ? null : t.getRegisteredName(), t == null ? 0 : t.getMembershipCollection().size(),
        t == null ? "" : t.getColorPrefix(), t == null || t.getAllowFriendlyFire(), false);
  }

  static int dimension(Minecraft mc) { return mc.theWorld.provider.dimensionId; }

  // Apollo team view (envoy), optional
  private static boolean tried;
  private static Method members;
  private static Field memberId;

  /** The members the server names itself. */
  static Set<UUID> sentMembers() { return sent(); }

  /** The server's own entries, for {@link TeamBar}. */
  static List<?> sentList() throws Exception { return members == null ? Collections.emptyList() : (List<?>) members.invoke(null); }

  static UUID sentId(Object member) throws Exception { return (UUID) memberId.get(member); }

  private static Set<UUID> sent() {
    if (!tried) {
      tried = true;
      try {
        members = Class.forName("dev.envoy.module.team.TeamState").getMethod("members");
        memberId = Class.forName("dev.envoy.module.team.TeamState$Member").getField("uuid");
      } catch (Throwable notThere) {
        members = null;
      }
    }
    if (members == null) return Collections.emptySet();
    Set<UUID> ids = new HashSet<UUID>();
    try {
      for (Object m : (List<?>) members.invoke(null)) ids.add((UUID) memberId.get(m));
    } catch (Throwable changed) {
      members = null;
    }
    return ids;
  }

  // ---- the place

  /** The block face looked at up to 200 blocks away, else a place in the air ahead: x, y, z, distance. */
  static double[] target(Minecraft mc) {
    Vec3 eye = mc.thePlayer.getPosition(1), look = mc.thePlayer.getLook(1);
    double x = eye.xCoord, y = eye.yCoord, z = eye.zCoord;
    // in steps: the game gives up after 200 block edges, which a slanted look crosses sooner
    for (int i = 0; i < STEPS; i++) {
      double a = i * STEP, b = a + STEP;
      MovingObjectPosition hit = mc.theWorld.rayTraceBlocks(Vec3.createVectorHelper(x + look.xCoord * a, y + look.yCoord * a, z + look.zCoord * a),
          Vec3.createVectorHelper(x + look.xCoord * b, y + look.yCoord * b, z + look.zCoord * b), false, true, false);
      if (hit == null || hit.typeOfHit != MovingObjectPosition$MovingObjectType.BLOCK) continue;
      double dx = hit.hitVec.xCoord - x, dy = hit.hitVec.yCoord - y, dz = hit.hitVec.zCoord - z;
      return new double[] {hit.hitVec.xCoord, hit.hitVec.yCoord, hit.hitVec.zCoord, Math.sqrt(dx * dx + dy * dy + dz * dz)};
    }
    return new double[] {x + look.xCoord * AHEAD, y + look.yCoord * AHEAD, z + look.zCoord * AHEAD, AHEAD};
  }

  // ---- the camera

  private static final float[] model = new float[16], projection = new float[16];
  private static double camX, camY, camZ;

  /** Takes over the camera the game noted for this frame. */
  static void camera(Minecraft mc) {
    FloatBuffer m = ActiveRenderInfoAccessor.cbui$modelview(), p = ActiveRenderInfoAccessor.cbui$projection();
    for (int i = 0; i < 16; i++) {
      model[i] = m.get(i);
      projection[i] = p.get(i);
    }
    camX = RenderManager.renderPosX;
    camY = RenderManager.renderPosY;
    camZ = RenderManager.renderPosZ;
  }

  /**
   * Where a place in the world is on the screen, into {@code out}: x and y from -1 to 1 (right and up) and the distance
   * from the eye. False when it is behind the camera; x and y are then the direction to it, far outside the screen.
   */
  static boolean project(double wx, double wy, double wz, float[] out) {
    float x = (float) (wx - camX), y = (float) (wy - camY), z = (float) (wz - camZ);
    float ex = model[0] * x + model[4] * y + model[8] * z + model[12];
    float ey = model[1] * x + model[5] * y + model[9] * z + model[13];
    float ez = model[2] * x + model[6] * y + model[10] * z + model[14];
    float cx = projection[0] * ex + projection[4] * ey + projection[8] * ez + projection[12];
    float cy = projection[1] * ex + projection[5] * ey + projection[9] * ez + projection[13];
    float cw = projection[3] * ex + projection[7] * ey + projection[11] * ez + projection[15];
    out[2] = (float) Math.sqrt(ex * ex + ey * ey + ez * ez);
    boolean front = cw > 0.05f;
    float w = Math.max(0.05f, Math.abs(cw));
    out[0] = cx / w;
    out[1] = cy / w;
    if (!front) {
      float most = Math.max(Math.abs(out[0]), Math.abs(out[1]));
      if (most < 1e-3f) { // straight behind
        out[0] = 0;
        out[1] = -10;
      } else if (most < 10) {
        out[0] *= 10 / most;
        out[1] *= 10 / most;
      }
    }
    return front;
  }

  // ---- sound

  private static final class Tone extends PositionedSound {
    Tone(String name, float volume, float pitch) {
      super(new ResourceLocation(name));
      this.volume = volume;
      this.pitch = pitch;
      attenuationType = ISound$AttenuationType.NONE; // the same from everywhere
    }
  }

  static void play(Minecraft mc, String name, float volume, float pitch) {
    if (volume > 0 && mc.getSoundHandler() != null) mc.getSoundHandler().playSound(new Tone(name, volume, pitch));
  }
}
