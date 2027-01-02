package dev.cbui.feature.particles;

/** Which slider a particle belongs to, and how often a spawn runs for an amount. */
public final class ParticleAmountChecks {
  private ParticleAmountChecks() {}

  public static void run() {
    kind("blockcrack_1_0", ParticleKind.STEPS);
    kind("blockdust_35_2", ParticleKind.STEPS);
    kind("mobSpell", ParticleKind.SWIRLS);
    kind("mobSpellAmbient", ParticleKind.SWIRLS);
    kind("witchMagic", ParticleKind.SWIRLS);
    kind("spell", ParticleKind.SWIRLS);
    kind("instantSpell", ParticleKind.SWIRLS);
    kind("flame", ParticleKind.FIRE);
    kind("smoke", ParticleKind.FIRE);
    kind("largesmoke", ParticleKind.FIRE);
    kind("lava", ParticleKind.FIRE);
    kind("explode", ParticleKind.EXPLOSIONS);
    kind("largeexplode", ParticleKind.EXPLOSIONS);
    kind("reddust", ParticleKind.REDSTONE);
    kind("portal", ParticleKind.PORTALS);
    kind("enchantmenttable", ParticleKind.PORTALS);
    for (String water : new String[] {"bubble", "splash", "wake", "droplet", "dripWater", "dripLava", "suspended"}) kind(water, ParticleKind.WATER);
    for (String rest : new String[] {"heart", "note", "slime", "snowballpoof", "iconcrack_260", "fireworksSpark", "angryVillager", "cloud", "something new"}) kind(rest, ParticleKind.OTHER);
    // the stars of a hit have rows of their own; a carrier's own particles are counted one by one
    for (String own : new String[] {"crit", "magicCrit", "hugeexplosion"}) kind(own, null);
    check(ParticleKind.ofName(null) == null, "no name: no slider");

    check(ParticleKind.drop(0, 0.999f) && ParticleKind.drop(0, 0f), "0 hides everything");
    check(!ParticleKind.drop(1, 0f) && !ParticleKind.drop(3, 0f), "1 and more drop nothing");
    check(ParticleKind.drop(0.25f, 0.25f) && !ParticleKind.drop(0.25f, 0.2f), "a quarter stays");
    check(ParticleKind.repeats(1, 0f) == 0 && ParticleKind.repeats(0.5f, 0f) == 0, "no repeat up to 1");
    check(ParticleKind.repeats(3, 0.9f) == 2, "3 times: two more");
    check(ParticleKind.repeats(2.5f, 0.4f) == 2 && ParticleKind.repeats(2.5f, 0.6f) == 1, "the half by chance");
    check(ParticleKind.repeats(25, 0f) == 24, "both sliders full");
  }

  private static void kind(String name, ParticleKind want) {
    check(ParticleKind.ofName(name) == want, name + " is " + ParticleKind.ofName(name) + ", not " + want);
  }

  private static void check(boolean ok, String what) {
    if (!ok) throw new AssertionError(what);
  }
}
