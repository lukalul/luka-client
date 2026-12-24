package dev.cbui.feature.kills;

import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import java.util.Random;
import net.minecraft.entity.effect.EntityLightningBolt;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

/** "Kill Effects": a picture and a sound where a player you killed stood. Only you see and hear it; replays show it too. */
public final class KillEffectsModule extends FeatureModule implements Features.Synced {
  private static final String NONE = "None", LIGHTNING = "Lightning", FIREWORK = "Firework", FLAMES = "Flames", BLOOD = "Blood", HEARTS = "Hearts",
      MAGIC = "Magic", SMOKE = "Smoke";
  private static final Random RANDOM = new Random();

  private final Setting.Choice effect = add(Setting.tip(new Setting.Choice("Effect", LIGHTNING, LIGHTNING, FIREWORK, FLAMES, BLOOD, HEARTS, MAGIC, SMOKE, NONE),
      "Drawn where the player stood"));
  private final Setting.Color color = Setting.showWhen(add(new Setting.Color("Firework color", 0xFF9655F5, "")), () -> FIREWORK.equals(effect.get()));
  private final Setting.Choice sound = add(new Setting.Choice("Sound", "Ding", "Ding", "Level up", "Thunder", "Anvil", "Bell", "Explosion", NONE));
  private final Setting.Slider volume = add(new Setting.Slider("Volume", 60, 5, 100, 5, "In percent"));
  private final Setting.Toggle mobs = add(new Setting.Toggle("Also for mobs", false, ""));
  private final Setting.Toggle test = add(new Setting.Toggle("Try it", false, "Shows the effect in front of you").button("Try"));

  public KillEffectsModule() {
    super("Kill Effects", false);
  }

  @Override public String searchWords() { return "kill sound lightning firework blood killsound death effect"; }

  /** Every tick, also while the card is off: the Session box counts with the same kills. */
  @Override public void sync() {
    try {
      Kills.tick();
      if (!test.get()) return;
      test.set(false);
      if (mc.thePlayer == null) return;
      double yaw = Math.toRadians(mc.thePlayer.rotationYaw);
      show(mc.thePlayer.posX - Math.sin(yaw) * 5, mc.thePlayer.getEntityBoundingBox().minY, mc.thePlayer.posZ + Math.cos(yaw) * 5, true);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("kills", error);
    }
  }

  static void kill(boolean player, double x, double y, double z, boolean placed) {
    KillEffectsModule m = Features.get(KillEffectsModule.class);
    if (m == null || !m.enabled() || !player && !m.mobs.get()) return;
    try {
      m.show(x, y, z, placed);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("kill effect", error);
    }
  }

  private void show(double x, double y, double z, boolean placed) {
    String wanted = effect.get();
    if (placed && mc.theWorld != null) {
      if (LIGHTNING.equals(wanted)) mc.theWorld.addWeatherEffect(new EntityLightningBolt(mc.theWorld, x, y, z));
      else if (FIREWORK.equals(wanted)) mc.theWorld.makeFireworks(x, y + 1.2, z, 0, 0.05, 0, burst());
      else if (FLAMES.equals(wanted)) cloud("flame", x, y, z, 70, 0.06);
      else if (BLOOD.equals(wanted)) cloud("blood", x, y, z, 120, 0.15);
      else if (HEARTS.equals(wanted)) cloud("heart", x, y, z, 16, 0.05);
      else if (MAGIC.equals(wanted)) cloud("witchMagic", x, y, z, 90, 0.1);
      else if (SMOKE.equals(wanted)) cloud("largesmoke", x, y, z, 40, 0.04);
    }
    switch (sound.get()) {
      case "Ding": play("random.orb", 0.8f); break;
      case "Level up": play("random.levelup", 1f); break;
      case "Thunder": play("ambient.weather.thunder", 1f); break;
      case "Anvil": play("random.anvil_land", 1f); break;
      case "Bell": play("note.pling", 1.6f); break;
      case "Explosion": play("random.explode", 1f); break;
      default: break;
    }
  }

  private NBTTagCompound burst() {
    NBTTagCompound one = new NBTTagCompound(), all = new NBTTagCompound();
    one.setByte("Type", (byte) 1);
    one.setBoolean("Trail", true);
    one.setIntArray("Colors", new int[] {color.get() & 0xFFFFFF, 0xFFFFFF});
    NBTTagList list = new NBTTagList();
    list.appendTag(one);
    all.setTag("Explosions", list);
    return all;
  }

  /** Particles over a player's body, flying apart. */
  private void cloud(String kind, double x, double y, double z, int count, double speed) {
    double wide = "heart".equals(kind) ? 2 : 0.7; // hearts do not fly apart
    for (int i = 0; i < count; i++)
      spark(kind, x + (RANDOM.nextDouble() - 0.5) * wide, y + RANDOM.nextDouble() * 1.8, z + (RANDOM.nextDouble() - 0.5) * wide,
          RANDOM.nextGaussian() * speed, RANDOM.nextDouble() * speed * 1.5, RANDOM.nextGaussian() * speed);
  }

  private void spark(String kind, double x, double y, double z, double dx, double dy, double dz) {
    boolean blood = "blood".equals(kind);
    for (net.minecraft.util.EnumParticleTypes type : net.minecraft.util.EnumParticleTypes.values()) {
      if (!type.getParticleName().equals(blood ? "blockcrack_" : kind)) continue;
      if (blood) mc.theWorld.spawnParticle(type, true, x, y, z, dx, dy, dz, net.minecraft.block.Block.getStateId(net.minecraft.init.Blocks.redstone_block.getDefaultState()));
      else mc.theWorld.spawnParticle(type, true, x, y, z, dx, dy, dz);
      return;
    }
  }

  private void play(String name, float pitch) {
    mc.getSoundHandler().playSound(new net.minecraft.client.audio.PositionedSoundRecord(new net.minecraft.util.ResourceLocation(name), volume.get() / 100f, pitch,
        (float) mc.thePlayer.posX, (float) mc.thePlayer.posY, (float) mc.thePlayer.posZ));
  }
}
