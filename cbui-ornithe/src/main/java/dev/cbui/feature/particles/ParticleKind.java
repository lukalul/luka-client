package dev.cbui.feature.particles;

/** Which amount slider a particle belongs to, and how an amount turns into drops and repeats. */
public enum ParticleKind {
  BLOCKS, STEPS, SWIRLS, SPLASH, FIRE, EXPLOSIONS, REDSTONE, PORTALS, WATER, OTHER;

  /**
   * The kind of a particle from the game's particle name. Null for the hit stars and the huge explosion
   * carrier, which have their own rows or none; unknown names are OTHER.
   */
  public static ParticleKind ofName(String name) {
    if (name == null) return null;
    switch (name) {
      case "crit":
      case "magicCrit":
      case "hugeexplosion":
        return null;
      case "mobSpell":
      case "mobSpellAmbient":
      case "witchMagic":
      case "spell":
      case "instantSpell":
        return SWIRLS;
      case "flame":
      case "smoke":
      case "largesmoke":
      case "lava":
        return FIRE;
      case "explode":
      case "largeexplode":
        return EXPLOSIONS;
      case "reddust":
        return REDSTONE;
      case "portal":
      case "enchantmenttable":
        return PORTALS;
      case "bubble":
      case "splash":
      case "wake":
      case "droplet":
      case "dripWater":
      case "dripLava":
      case "suspended":
        return WATER;
      default:
        if (name.startsWith("blockcrack") || name.startsWith("blockdust")) return STEPS;
        return OTHER;
    }
  }

  /** True when a particle with this amount is left out; roll is 0..1 and the particle stays when roll < amount. */
  public static boolean drop(float amount, float roll) {
    return amount < 1f && (amount <= 0f || roll >= amount);
  }

  /** How many more times a spawn runs for this amount; the fraction is decided by roll. */
  public static int repeats(float amount, float roll) {
    if (amount <= 1f) return 0;
    float more = amount - 1f;
    int whole = (int) more;
    return whole + (roll < more - whole ? 1 : 0);
  }
}
