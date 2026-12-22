package dev.cbui.feature.soundmixer;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Plain words for the game's sound names: the well-known ones by hand, the rest from the name itself. */
public final class SoundNames {
  private static final Map<String, String> KNOWN = new HashMap<String, String>();
  static {
    String[] list = {
        "random.orb", "XP orb ding", "random.successful_hit", "Arrow hit ding", "random.levelup", "Level up",
        "random.pop", "Item pickup pop", "random.click", "Click", "random.wood_click", "Wooden click",
        "random.bow", "Bow shot or throw", "random.bowhit", "Arrow lands", "random.break", "Item breaks",
        "random.explode", "Explosion", "random.fizz", "Fizz", "random.eat", "Eating", "random.drink", "Drinking",
        "random.burp", "Burp", "random.splash", "Splash", "random.chestopen", "Chest opens",
        "random.chestclosed", "Chest closes", "random.door_open", "Door opens", "random.door_close", "Door closes",
        "random.anvil_use", "Anvil used", "random.anvil_land", "Anvil lands", "random.anvil_break", "Anvil breaks",
        "note.pling", "Pling (note block)", "note.harp", "Harp (note block)", "note.bass", "Bass (note block)",
        "note.bassattack", "Bass attack (note block)", "note.bd", "Bass drum (note block)",
        "note.hat", "Hi-hat (note block)", "note.snare", "Snare (note block)",
        "gui.button.press", "Menu button", "game.player.hurt", "Player hurt", "game.player.die", "Player dies",
        "game.player.hurt.fall.big", "Player falls far", "game.player.hurt.fall.small", "Player falls",
        "game.tnt.primed", "TNT lit", "creeper.primed", "Creeper hisses", "game.potion.smash", "Potion breaks",
        "fire.ignite", "Fire lit", "fire.fire", "Fire burns", "mob.endermen.portal", "Ender pearl teleport",
        "mob.wither.spawn", "Wither spawns", "mob.wither.death", "Wither dies", "mob.enderdragon.growl", "Dragon growls",
        "mob.enderdragon.end", "Dragon dies", "mob.irongolem.hit", "Iron golem hit", "ambient.weather.thunder", "Thunder",
        "ambient.weather.rain", "Rain", "ambient.cave.cave", "Cave noise", "fireworks.launch", "Firework launches",
    };
    for (int i = 0; i < list.length; i += 2) KNOWN.put(list[i], list[i + 1]);
  }

  private SoundNames() {}

  /** "Zombie hurt" for "mob.zombie.hurt". */
  public static String of(String sound) {
    String name = NameTable.normal(sound), known = KNOWN.get(name);
    if (known != null) return known;
    String[] parts = name.split("[._]+");
    if (parts.length == 0) return sound;
    int from = parts.length > 1 && (parts[0].equals("mob") || parts[0].equals("random") || parts[0].equals("game")) ? 1 : 0;
    StringBuilder out = new StringBuilder();
    if (parts[0].equals("step") && parts.length > 1) return "Footstep on " + rest(parts, 1);
    if (parts[0].equals("dig") && parts.length > 1) return "Break or place " + rest(parts, 1);
    if (parts[0].equals("records") && parts.length > 1) return "Record: " + rest(parts, 1);
    out.append(rest(parts, from));
    if (out.length() == 0) return sound;
    out.setCharAt(0, String.valueOf(out.charAt(0)).toUpperCase(Locale.ROOT).charAt(0));
    return out.toString();
  }

  private static String rest(String[] parts, int from) {
    StringBuilder out = new StringBuilder();
    for (int i = from; i < parts.length; i++) out.append(out.length() == 0 ? "" : " ").append(parts[i]);
    return out.toString();
  }
}
