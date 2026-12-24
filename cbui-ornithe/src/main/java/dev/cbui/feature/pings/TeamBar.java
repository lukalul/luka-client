package dev.cbui.feature.pings;

import dev.cbui.Cbui;
import dev.cbui.feature.screentweaks.ScreenSizes;
import dev.cbui.gui.onyx.GameSkin;
import dev.cbui.hud.module.TeamHudModule;
import dev.cbui.social.LukaNet;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.opengl.GL11;

/**
 * Teammates on the XP bar: the bar stands for the 120 degrees in front of you and each mate is a mark on it, in the
 * direction they are. Close ones are bigger; one far above or below is a triangle that points up or down. Mates beyond
 * the render distance show where the server says they are (Apollo team view).
 */
public final class TeamBar {
  private static final int WIDE = 182, ABOVE_BOTTOM = 27;
  private static final float SIDE = 60, FADE = 6;
  private static final long LIST_EVERY = 1000, FIND_EVERY = 100;
  private static final int[] OWN = {0xFFFF6B6B, 0xFFFFA94D, 0xFFFFE066, 0xFFA9E34B, 0xFF51CF66, 0xFF38D9A9, 0xFF3BC9DB, 0xFF4DABF7,
      0xFF9775FA, 0xFFDA77F2, 0xFFF783AC, 0xFFF1F3F5};
  /** The game's text colours, by their digit. */
  private static final int[] TEXT = {0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
      0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF};

  /** One mate; kept between looks, so a place that only comes now and then glides. */
  private static final class Mate {
    UUID id;
    String name = "";
    int team, own;
    EntityPlayer player;
    /** Where the server says they are, and where the mark is on its way there. */
    double x, y, z, atX, atY, atZ;
    boolean placed, sent, seen;
    // for the frame
    float angle, distance, rise;
  }

  private static final Map<UUID, Mate> mates = new HashMap<UUID, Mate>();
  private static final List<Mate> order = new ArrayList<Mate>();
  private static final Comparator<Mate> FAR_FIRST = new Comparator<Mate>() {
    @Override public int compare(Mate a, Mate b) { return Float.compare(b.distance, a.distance); }
  };
  private static Object world;
  private static long listed, found, last;
  private static boolean drawn;
  private static float partial;
  private static double myX, myY, myZ;

  private static boolean tried;
  private static Field fieldX, fieldY, fieldZ, fieldColour;

  private TeamBar() {}

  /** Before the HUD of a frame. */
  public static void frame(float partialTicks) {
    partial = partialTicks;
    drawn = false;
  }

  /** Right after the game's XP bar, before its level number. {@code sized}: the hotbar's size is set already. */
  public static void overBar(int width, int height, boolean sized) {
    drawn = true;
    draw(width, height, sized, false);
  }

  /** At the end of the HUD: when no level number was drawn. In creative mode there is no bar at all, so it gets one. */
  public static void afterHud() {
    boolean done = drawn;
    drawn = false;
    if (done) return;
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.thePlayer == null || mc.playerController == null || mc.gameSettings.hideGUI || GameSkin.hidesHud(mc.currentScreen)) return;
    if (mc.thePlayer.isSpectator()) return;
    TeamHudModule card = TeamHudModule.instance();
    if (card == null || !card.onBar()) return;
    ScaledResolution r = new ScaledResolution(mc);
    draw(r.getScaledWidth(), r.getScaledHeight(), false, !mc.playerController.gameIsSurvivalOrAdventure() && !mc.thePlayer.isRidingHorse());
  }

  private static void draw(int width, int height, boolean sized, boolean track) {
    boolean scaled = false;
    try {
      TeamHudModule card = TeamHudModule.instance();
      Minecraft mc = Minecraft.getMinecraft();
      if (card == null || !card.onBar() || mc.thePlayer == null || mc.theWorld == null || LukaNet.inReplay()) return;
      long now = System.currentTimeMillis();
      look(mc, card, now);
      float step = Math.min(1, Math.max(0, now - last) / 180f);
      last = now;
      if (mates.isEmpty()) return;
      place(mc, card, step);
      if (order.isEmpty() && !track) return;
      if (!sized) scaled = ScreenSizes.beginHud(width, height);
      float middle = width / 2, y = height - ABOVE_BOTTOM + 0.5f;
      begin();
      if (track) {
        rect(middle - WIDE / 2f, y - 2.5f, WIDE, 5, 0x90000000);
        rect(middle - WIDE / 2f + 1, y - 1.5f, WIDE - 2, 3, 0x30FFFFFF);
      }
      boolean faces = card.barFaces();
      for (int i = 0; i < order.size(); i++) {
        Mate m = order.get(i);
        float a = Math.max(-SIDE, Math.min(SIDE, m.angle)), out = Math.abs(m.angle);
        float show = out > SIDE ? 0.45f : Math.min(1, 0.45f + (SIDE - out) / FADE);
        float x = middle + a / SIDE * (WIDE / 2f - 4);
        int colour = card.barTeamColours() && m.team != 0 ? m.team : OWN[m.own];
        ResourceLocation skin = faces ? skin(mc, m) : null;
        if (skin != null) {
          end();
          face(mc, skin, x, y, colour, show, m);
          begin();
        } else {
          mark(x, y, m.distance < 48 ? 3.5f : m.distance < 160 ? 3f : 2.5f, colour, show, m.rise);
        }
      }
      end();
    } catch (Throwable error) {
      Cbui.reportOnce("teammates on the XP bar", error);
    } finally {
      if (scaled) ScreenSizes.endHud();
    }
  }

  // ---- who and where

  private static void look(Minecraft mc, TeamHudModule card, long now) {
    if (world != mc.theWorld) {
      world = mc.theWorld;
      mates.clear();
      listed = 0;
    }
    if (now - listed >= LIST_EVERY || now < listed) {
      listed = now;
      list(mc, card);
      found = 0;
    }
    if (now - found < FIND_EVERY && now >= found) return;
    found = now;
    if (mates.isEmpty()) return;
    for (Mate m : mates.values()) {
      m.player = null;
      m.sent = false;
    }
    for (Object o : mc.theWorld.playerEntities) {
      EntityPlayer p = (EntityPlayer) o;
      Mate m = p == mc.thePlayer ? null : mates.get(p.getUniqueID());
      if (m != null) m.player = p;
    }
    if (card.countsSent()) sent();
  }

  private static void list(Minecraft mc, TeamHudModule card) {
    for (Mate m : mates.values()) m.seen = false;
    Set<UUID> named = PingGame.sentMembers();
    for (TeamSides.Player p : PingGame.mates(mc)) {
      if (named.contains(p.uuid) ? !card.countsSent() : !card.countsTeam()) continue;
      Mate m = keep(p.uuid, p.name);
      m.team = teamColour(mc, p.name);
    }
    if (card.countsFriends()) friends(mc);
    for (java.util.Iterator<Mate> it = mates.values().iterator(); it.hasNext();) if (!it.next().seen) it.remove();
  }

  /** The colour nobody has yet, from {@code first} on; with more mates than colours they repeat. */
  private static int free(int first) {
    int used = 0;
    for (Mate m : mates.values()) used |= 1 << m.own;
    for (int i = 0; i < OWN.length; i++) {
      int c = (first + i * 5) % OWN.length;
      if ((used & 1 << c) == 0) return c;
    }
    return first;
  }

  private static Mate keep(UUID id, String name) {
    Mate m = mates.get(id);
    if (m == null) {
      m = new Mate();
      m.id = id;
      m.own = free((id.hashCode() & 0x7FFFFFFF) % OWN.length);
      mates.put(id, m);
    }
    m.name = name;
    m.seen = true;
    return m;
  }

  /** luka friends near you, but none who is on another side in this game. */
  private static void friends(Minecraft mc) {
    LukaNet.FriendsData data = LukaNet.friends();
    if (data == null || data.friends == null || data.friends.isEmpty()) return;
    Set<String> ids = new HashSet<String>(), names = new HashSet<String>();
    for (LukaNet.Person p : data.friends) {
      if (p.uuid != null) ids.add(p.uuid.replace("-", "").toLowerCase(Locale.ROOT));
      if (p.name != null) names.add(p.name.toLowerCase(Locale.ROOT));
    }
    int mine = side(mc, mc.thePlayer.getName());
    for (Object o : mc.theWorld.playerEntities) {
      EntityPlayer p = (EntityPlayer) o;
      if (p == mc.thePlayer || mates.containsKey(p.getUniqueID()) && mates.get(p.getUniqueID()).seen) continue;
      if (!ids.contains(p.getUniqueID().toString().replace("-", "")) && !names.contains(p.getName().toLowerCase(Locale.ROOT))) continue;
      int theirs = side(mc, p.getName());
      if (mine >= 0 && theirs >= 0 && mine != theirs || p.isSneaking() || p.isInvisible()) continue;
      keep(p.getUniqueID(), p.getName()).team = 0;
    }
  }

  private static int side(Minecraft mc, String name) {
    ScorePlayerTeam t = mc.theWorld.getScoreboard().getPlayersTeam(name);
    return t == null ? -1 : TeamSides.side(t.getColorPrefix());
  }

  private static int teamColour(Minecraft mc, String name) {
    int side = name.isEmpty() ? -1 : side(mc, name);
    return side < 0 ? 0 : 0xFF000000 | TEXT[side];
  }

  /** The places and colours the server sends. */
  private static void sent() {
    if (!tried) {
      tried = true;
      try {
        Class<?> member = Class.forName("dev.envoy.module.team.TeamState$Member");
        fieldX = member.getField("x");
        fieldY = member.getField("y");
        fieldZ = member.getField("z");
        fieldColour = member.getField("markerArgb");
      } catch (Throwable notThere) {
        fieldX = null;
      }
    }
    if (fieldX == null) return;
    try {
      for (Object o : PingGame.sentList()) {
        Mate m = mates.get(PingGame.sentId(o));
        if (m == null) continue;
        int colour = fieldColour.getInt(o);
        if ((colour & 0xFFFFFF) != 0) m.team = 0xFF000000 | colour;
        double x = fieldX.getDouble(o);
        if (Double.isNaN(x)) continue;
        m.x = x;
        m.y = fieldY.getDouble(o);
        m.z = fieldZ.getDouble(o);
        m.sent = true;
      }
    } catch (Throwable changed) {
      fieldX = null;
    }
  }

  private static void place(Minecraft mc, TeamHudModule card, float step) {
    order.clear();
    Entity me = mc.getRenderViewEntity() == null ? mc.thePlayer : mc.getRenderViewEntity();
    float part = partial;
    myX = me.lastTickPosX + (me.posX - me.lastTickPosX) * part;
    myY = me.lastTickPosY + (me.posY - me.lastTickPosY) * part;
    myZ = me.lastTickPosZ + (me.posZ - me.lastTickPosZ) * part;
    float yaw = me.prevRotationYaw + (me.rotationYaw - me.prevRotationYaw) * part;
    for (Mate m : mates.values()) {
      EntityPlayer p = m.player;
      if (p != null && !p.isDead) {
        m.atX = p.lastTickPosX + (p.posX - p.lastTickPosX) * part;
        m.atY = p.lastTickPosY + (p.posY - p.lastTickPosY) * part;
        m.atZ = p.lastTickPosZ + (p.posZ - p.lastTickPosZ) * part;
      } else if (m.sent) {
        boolean jump = !m.placed || Math.abs(m.x - m.atX) + Math.abs(m.z - m.atZ) > 64;
        m.atX = jump ? m.x : m.atX + (m.x - m.atX) * step;
        m.atY = jump ? m.y : m.atY + (m.y - m.atY) * step;
        m.atZ = jump ? m.z : m.atZ + (m.z - m.atZ) * step;
      } else {
        m.placed = false;
        continue;
      }
      m.placed = true;
      double dx = m.atX - myX, dy = m.atY - myY, dz = m.atZ - myZ, flat = Math.sqrt(dx * dx + dz * dz);
      m.angle = turn(dx, dz, yaw);
      m.distance = (float) Math.sqrt(flat * flat + dy * dy);
      m.rise = Math.abs(dy) > 4 && Math.abs(dy) > flat * 0.36 ? (dy > 0 ? 1 : -1) : 0;
      if (Math.abs(m.angle) <= SIDE || card.barKeepsBehind()) order.add(m);
    }
    if (order.size() > 1) Collections.sort(order, FAR_FIRST);
  }

  /** Degrees to turn to face the offset, from -180 to 180; to the right is more. */
  static float turn(double dx, double dz, float yaw) {
    double a = Math.toDegrees(Math.atan2(-dx, dz)) - yaw;
    a = (a % 360 + 540) % 360 - 180;
    return (float) a;
  }

  // ---- drawing

  private static void begin() {
    GlStateManager.disableTexture2D();
    GlStateManager.enableBlend();
    GlStateManager.disableAlpha();
    GlStateManager.disableCull();
    GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
    GL11.glBegin(GL11.GL_QUADS);
  }

  private static void end() {
    GL11.glEnd();
    GlStateManager.enableTexture2D();
    GlStateManager.enableAlpha();
    GlStateManager.enableCull();
    // what the quads set behind GlStateManager's back
    GlStateManager.color(0, 0, 0, 0);
    GlStateManager.color(1, 1, 1, 1);
  }

  private static void rect(float x, float y, float w, float h, int argb) {
    GL11.glColor4f((argb >> 16 & 255) / 255f, (argb >> 8 & 255) / 255f, (argb & 255) / 255f, (argb >>> 24) / 255f);
    GL11.glVertex2f(x, y);
    GL11.glVertex2f(x, y + h);
    GL11.glVertex2f(x + w, y + h);
    GL11.glVertex2f(x + w, y);
  }

  private static int fade(int argb, float by) { return argb & 0xFFFFFF | Math.round((argb >>> 24) * by) << 24; }

  private static int shade(int argb, float by) {
    return argb & 0xFF000000 | Math.round((argb >> 16 & 255) * by) << 16 | Math.round((argb >> 8 & 255) * by) << 8 | Math.round((argb & 255) * by);
  }

  /** A dot with cut corners and a dark edge, or a triangle that points up or down. */
  private static void mark(float x, float y, float r, int colour, float show, float rise) {
    int edge = fade(0xFF101014, show), fill = fade(colour, show), low = fade(shade(colour, 0.72f), show);
    if (rise == 0) {
      rect(x - r + 1, y - r, 2 * r - 2, 1, edge);
      rect(x - r, y - r + 1, 2 * r, 2 * r - 2, edge);
      rect(x - r + 1, y + r - 1, 2 * r - 2, 1, edge);
      float cut = r >= 3 ? 1 : 0;
      rect(x - r + 1 + cut, y - r + 1, 2 * r - 2 - 2 * cut, 1, fill);
      rect(x - r + 1, y - r + 2, 2 * r - 2, 2 * r - 4, fill);
      rect(x - r + 1 + cut, y + r - 2, 2 * r - 2 - 2 * cut, 1, low);
      return;
    }
    // rows of a triangle, from its tip
    int rows = Math.round(2 * r) - 1;
    float top = y - rows / 2f, dir = rise > 0 ? 1 : -1, start = rise > 0 ? top : top + rows - 1;
    for (int i = 0; i < rows; i++) {
      float half = 0.5f + 0.5f * i + 0.5f;
      rect(x - half - 1, start + dir * i, 2 * half + 2, 1, edge);
    }
    rect(x - 1, start - dir, 2, 1, edge);
    for (int i = 0; i < rows - 1; i++) {
      float half = 0.5f + 0.5f * i;
      rect(x - half, start + dir * i, 2 * half, 1, i == rows - 2 ? low : fill);
    }
  }

  private static ResourceLocation skin(Minecraft mc, Mate m) {
    if (m.player instanceof AbstractClientPlayer) return ((AbstractClientPlayer) m.player).getLocationSkin();
    if (mc.getNetHandler() == null) return null;
    NetworkPlayerInfo info = mc.getNetHandler().getPlayerInfo(m.id);
    return info == null ? null : info.getLocationSkin();
  }

  private static void face(Minecraft mc, ResourceLocation skin, float x, float y, int colour, float show, Mate m) {
    int size = m.distance < 48 ? 8 : m.distance < 160 ? 7 : 6;
    float r = size / 2f;
    begin();
    rect(x - r - 1, y - r - 1, size + 2, size + 2, fade(colour, show));
    end();
    GlStateManager.pushMatrix();
    GlStateManager.translate(x - r, y - r, 0);
    mc.getTextureManager().bindTexture(skin);
    GlStateManager.enableBlend();
    GlStateManager.color(1, 1, 1, show);
    Gui.drawScaledCustomSizeModalRect(0, 0, 8, 8, 8, 8, size, size, 64, 64);
    Gui.drawScaledCustomSizeModalRect(0, 0, 40, 8, 8, 8, size, size, 64, 64);
    GlStateManager.color(1, 1, 1, 1);
    GlStateManager.popMatrix();
    if (m.rise == 0) return;
    begin();
    mark(x, m.rise > 0 ? y - r - 2 : y + r + 2, 2, 0xFFFFFFFF, show, m.rise);
    end();
  }

  /** For the test games: every mark with its angle and distance. */
  public static String debug() {
    StringBuilder b = new StringBuilder(mates.size() + " mates");
    for (Mate m : order) b.append(' ').append(m.name.isEmpty() ? "?" : m.name).append(':').append(Math.round(m.angle)).append("deg,").append(Math.round(m.distance)).append("m,").append((int) m.rise);
    return b.toString();
  }
}
