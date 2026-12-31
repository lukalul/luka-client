package dev.cbui.feature.soundmixer;

import dev.cbui.input.InputTrack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.EnumAction;
import net.minecraft.item.ItemStack;

/**
 * Your own chewing and drinking, once and only while you really eat.
 *
 * <p>The game plays these sounds itself. Some servers send the same sound back to the player who eats, one ping later, so
 * it was heard twice; that copy is left out here. And when a server refreshes the slot of the food in the same moment a
 * new bite starts, the game stops eating without telling the server, which then goes on alone: {@link #sameMeal} keeps
 * the meal going instead, so letting go of the button ends it on both sides.
 */
public final class OwnEating {
  /** Where the player was in the last ticks: the server's copy comes from where it saw the player, one ping ago. */
  private static final int TICKS = 30;
  private static final double[] X = new double[TICKS], Y = new double[TICKS], Z = new double[TICKS];
  private static int count;
  /** The server may still chew a whole meal (32 ticks) that ended here, and its sounds need the ping on top. */
  private static final int AFTER_MEAL = 50;
  private static int lastMeal = -AFTER_MEAL;
  /** In a replay both sounds come out of the recording, so only the time between two of them tells them apart. */
  private static final long REPLAY_GAP_MS = 150;
  private static long lastReplayMs = Long.MIN_VALUE / 2;

  /** -Dluka.ownEating=false: as the game does it, for comparing. */
  private static final boolean ON = !"false".equals(System.getProperty("luka.ownEating"));

  private OwnEating() {}

  /** Once per tick, before the player's own update. */
  public static void tick(EntityPlayer player) {
    ItemStack using = player.getItemInUse();
    if (using != null && isMeal(using)) lastMeal = count;
    int i = count++ % TICKS;
    X[i] = player.posX;
    Y[i] = player.getEntityBoundingBox().minY;
    Z[i] = player.posZ;
  }

  /** Whether a sound the server sent is the player's own chewing or drinking, which the game has played already. */
  public static boolean isEcho(String name, double x, double y, double z) {
    if (!ON || name == null || !name.endsWith("random.eat") && !name.endsWith("random.drink")) return false;
    Minecraft mc = Minecraft.getMinecraft();
    EntityPlayerSP me = mc.thePlayer;
    if (me == null || mc.theWorld == null || !wasHere(x, y, z)) return false;
    for (Object o : mc.theWorld.playerEntities) {
      EntityPlayer other = (EntityPlayer) o;
      if (other != me && other.isEating() && other.getDistanceSq(x, y, z) < 2.25) return false;
    }
    if (!InputTrack.replaying()) return count - lastMeal <= AFTER_MEAL; // the same sound for something else is the server's own
    long now = InputTrack.now();
    boolean soon = now >= lastReplayMs && now - lastReplayMs < REPLAY_GAP_MS;
    if (!soon) lastReplayMs = now;
    return soon;
  }

  private static boolean wasHere(double x, double y, double z) {
    for (int i = Math.min(count, TICKS) - 1; i >= 0; i--) {
      double dx = X[i] - x, dy = Y[i] - y, dz = Z[i] - z;
      if (dx * dx + dz * dz < 0.16 && dy > -0.6 && dy < 0.6) return true;
    }
    return false;
  }

  /**
   * Whether the stack now in the hand is the food that is being eaten, only sent again by the server. A finished meal
   * (no time left) and a changed count are left to the game.
   */
  public static boolean sameMeal(ItemStack inUse, ItemStack now, int ticksLeft) {
    if (!ON || inUse == null || now == null || inUse == now || ticksLeft <= 0) return false;
    return isMeal(inUse) && ItemStack.areItemStacksEqual(inUse, now);
  }

  private static boolean isMeal(ItemStack stack) {
    EnumAction action = stack.getItemUseAction();
    return action == EnumAction.EAT || action == EnumAction.DRINK;
  }
}
