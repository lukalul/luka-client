package dev.cbui.hud.module;

import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import net.minecraft.entity.Entity;

/** "Speed": how fast you move, averaged over the last quarter of a second. */
public final class SpeedModule extends LabelModule implements dev.cbui.hud.SearchWords {
  private final Setting.Choice unit = grouped("Display", add(new Setting.Choice("Unit", "Blocks", "Blocks", "km/h")));
  private final Setting.Toggle vertical = grouped("Display", add(new Setting.Toggle("Count up and down", false, "Falling and flying up count too")));
  private final double[] last = new double[5];
  private int at;

  public SpeedModule() { super("Speed", Anchor.TOP_LEFT, 5, 71, "12.34 blocks/s"); }

  public String searchWords() { return "bps blocks per second speedometer velocity"; }

  @Override public void tick() {
    double moved = 0;
    Entity me = mc.thePlayer == null ? null : mc.thePlayer.ridingEntity != null ? mc.thePlayer.ridingEntity : mc.thePlayer;
    if (me != null) {
      double x = me.posX - me.prevPosX, y = vertical.get() ? me.posY - me.prevPosY : 0, z = me.posZ - me.prevPosZ;
      moved = Math.sqrt(x * x + y * y + z * z);
      if (moved > 10) moved = 0; // a teleport
    }
    last[at++ % last.length] = moved;
    double sum = 0;
    for (double d : last) sum += d;
    double speed = sum / last.length * 20;
    boolean blocks = "Blocks".equals(unit.get());
    sample(blocks ? "12.34 blocks/s" : "44.4 km/h");
    label(blocks ? String.format(java.util.Locale.ROOT, "%.2f blocks/s", speed) : String.format(java.util.Locale.ROOT, "%.1f km/h", speed * 3.6));
  }
}
