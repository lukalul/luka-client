package dev.cbui.feature.emotes;

/** Which emotes go on while walking, and how the legs are shared between the emote and the game's own walk. */
public final class EmoteWalkChecks {
  private EmoteWalkChecks() {}

  public static void run() {
    String walk = "";
    for (Emote e : Emotes.all()) if (e.walk) walk += e.id + " ";
    check(walk.equals("wave clap cheer facepalm groove robot laugh salute "), "emotes for walking: " + walk);
    Emote wave = Emotes.byId("wave"), sit = Emotes.byId("sit");
    check(Emotes.standing(wave, 0) == 1, "standing: all of the emote");
    check(Emotes.standing(wave, 1) == 0, "sprinting: the legs are the game's");
    float last = 1;
    for (float speed = 0; speed <= 1; speed += 0.01f) {
      float now = Emotes.standing(wave, speed);
      check(now <= last && last - now < 0.1f, "no jump between standing and walking at " + speed);
      last = now;
    }
    check(Emotes.standing(sit, 1) == 1, "an emote on the spot keeps its legs until it ends");
  }

  private static void check(boolean ok, String what) {
    if (!ok) throw new AssertionError(what);
  }
}
