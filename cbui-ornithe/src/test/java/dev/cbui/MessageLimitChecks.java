package dev.cbui;

import dev.cbui.feature.soundmixer.NameTable;
import dev.cbui.feature.soundmixer.RuleLines;
import dev.cbui.feature.soundmixer.SoundNames;
import dev.cbui.social.MessageLimit;
import java.util.Arrays;
import java.util.List;

/** Plain-Java checks for the friend message limit and the Sounds card's rules file. */
final class MessageLimitChecks {
  private MessageLimitChecks() {}

  static void run() {
    MessageLimit limit = new MessageLimit();
    long t = 1_000_000;
    int shown = 0;
    for (int i = 0; i < 40; i++) if (limit.allow("a", 1, t + i * 1000, 5)) shown++;
    truth(shown == 3, "one friend gets 3 a minute, got " + shown);
    truth(limit.allow("b", 1, t + 40_000, 5) && limit.allow("c", 2, t + 40_000, 5), "others still come through");
    truth(!limit.allow("d", 4, t + 40_000, 5), "5 a minute in all");
    truth(limit.report(t + 41_000).isEmpty(), "nothing is reported before a minute");
    java.util.Map<String, Integer> held = limit.report(t + 70_000);
    truth(held.get("a") == 37 && held.get("d") == 4 && held.size() == 2, "held back: " + held);
    truth(limit.report(t + 200_000).isEmpty(), "reported once");
    truth(limit.allow("a", 1, t + 70_000, 5), "a minute later the friend shows again");
    truth(limit.sound(t) && !limit.sound(t + 9_999) && limit.sound(t + 10_000), "one sound in 10 seconds");
    for (int i = 0; i < 5; i++) limit.allow("e", 1, t + 300_000, 5);
    limit.read("e");
    truth(limit.report(t + 400_000).isEmpty(), "read messages are not reported");

    List<String> file = Arrays.asList("# note.pling=5", "mob.*=0", "Random.Orb = 40%", "", "random.orb=10");
    List<String> set = RuleLines.with(file, "random.orb", 0f);
    truth(set.equals(Arrays.asList("# note.pling=5", "mob.*=0", "random.orb=0", "")), "one line for the sound, the rest kept: " + set);
    truth(RuleLines.with(file, "random.orb", null).size() == 3, "its lines go with null");
    NameTable<Float> rules = RuleLines.parse(RuleLines.with(file, "mob.cow.say", 100f));
    truth(rules.find("mob.cow.say") == 100f && rules.find("mob.pig.say") == 0f, "a single sound beats a * rule");
    truth(SoundNames.of("random.orb").equals("XP orb ding") && SoundNames.of("mob.zombie.hurt").equals("Zombie hurt")
        && SoundNames.of("step.grass").equals("Footstep on grass") && !SoundNames.of("...").isEmpty() && !SoundNames.of("a").isEmpty(), "sound names");
  }

  private static void truth(boolean ok, String what) {
    if (!ok) throw new AssertionError(what);
  }
}
