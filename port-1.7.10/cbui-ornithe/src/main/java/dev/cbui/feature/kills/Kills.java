package dev.cbui.feature.kills;

import dev.cbui.feature.Features;
import dev.cbui.social.LukaNet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;

/**
 * Our kills and deaths, for the Session box and Kill Effects. Two sources, whichever comes first: something we hit in the
 * last seconds dies (also mobs), or the server says so in chat (servers that move the loser away instead of letting them die).
 * Reads only what the game shows anyway and does nothing while both cards are off.
 */
public final class Kills {
  /** Something we hit: where it is, or was before it left. */
  private static final class Hit {
    final Entity entity;
    double x, y, z;
    int age;

    Hit(Entity entity) {
      this.entity = entity;
      place();
    }

    void place() {
      x = entity.posX;
      y = entity.posY;
      z = entity.posZ;
    }
  }

  private static final int REMEMBER = 200, SAME = 60;
  private static final List<Hit> HITS = new ArrayList<Hit>();
  /** Names killed a moment ago, with the tick: the same death seen twice (it dies, and chat says so). */
  private static final Map<String, Integer> DONE = new HashMap<String, Integer>();
  private static KillLines lines;
  private static String linesFor;
  private static int ticks, thisTick, deadAt = -SAME;
  private static boolean dead;
  private static Object world;

  private Kills() {}

  private static boolean wanted() {
    return Features.on(KillEffectsModule.class) || Features.on(SessionModule.class);
  }

  /** From PlayerControllerMP.attackEntity. */
  public static void onAttack(EntityPlayer attacker, Entity target) {
    if (!(target instanceof EntityLivingBase) || attacker != Minecraft.getMinecraft().thePlayer || !wanted()) return;
    for (Hit h : HITS) {
      if (h.entity == target) {
        h.age = 0;
        h.place();
        return;
      }
    }
    if (HITS.size() > 15) HITS.remove(0);
    HITS.add(new Hit(target));
  }

  /** Every client tick. */
  static void tick() {
    ticks++;
    thisTick = 0;
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.theWorld != world) {
      world = mc.theWorld;
      HITS.clear();
      DONE.clear();
      dead = false;
    }
    if (mc.thePlayer == null || !wanted()) return;
    for (Iterator<Hit> it = HITS.iterator(); it.hasNext();) {
      Hit h = it.next();
      if (++h.age > REMEMBER) {
        it.remove();
        continue;
      }
      double dx = h.entity.posX - h.x, dy = h.entity.posY - h.y, dz = h.entity.posZ - h.z;
      if (dx * dx + dy * dy + dz * dz < 64) h.place(); // further in one tick: moved away by the server
      if (h.age <= 100 && ((EntityLivingBase) h.entity).getHealth() <= 0f) {
        it.remove();
        boolean player = h.entity instanceof EntityPlayer;
        kill(player ? h.entity.getCommandSenderName() : "#" + h.entity.getEntityId(), player, h.x, h.y, h.z, true);
      }
    }
    boolean now = mc.thePlayer.getHealth() <= 0f;
    if (now && !dead) died();
    dead = now;
  }

  /** Every line put into the chat, colours taken out. */
  public static void onChat(String text) {
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.thePlayer == null || text.length() > 200 || !wanted()) return;
    String me = mc.thePlayer.getCommandSenderName();
    if (!me.equals(linesFor)) {
      lines = new KillLines(me);
      linesFor = me;
    }
    for (String line : text.split("\n")) {
      line = line.trim();
      String victim = lines.victim(line);
      if (victim == null) {
        if (lines.death(line)) died();
        continue;
      }
      Hit at = null;
      for (Hit h : HITS) if (h.entity instanceof EntityPlayer && victim.equalsIgnoreCase(h.entity.getCommandSenderName())) at = h;
      if (at != null) {
        kill(victim, true, at.x, at.y, at.z, true);
        HITS.remove(at);
        continue;
      }
      EntityPlayer there = mc.theWorld.getPlayerEntityByName(victim);
      if (there != null) kill(victim, true, there.posX, there.posY, there.posZ, true);
      else kill(victim, true, 0, 0, 0, false);
    }
  }

  private static void kill(String name, boolean player, double x, double y, double z, boolean placed) {
    String key = name.toLowerCase(java.util.Locale.ROOT);
    Integer before = DONE.get(key);
    if (before != null && ticks - before < SAME) return;
    if (DONE.size() > 100) DONE.clear();
    DONE.put(key, ticks);
    if (player && !LukaNet.inReplay()) SessionModule.kill();
    // a jump in a replay puts many old lines into the chat at once
    if (++thisTick <= 2) KillEffectsModule.kill(player, x, y, z, placed);
  }

  private static void died() {
    if (ticks - deadAt < SAME) return;
    deadAt = ticks;
    if (!LukaNet.inReplay()) SessionModule.death();
  }
}
