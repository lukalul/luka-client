package dev.cbui.feature.soundmixer;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.audio.ISound;
import net.minecraft.util.ResourceLocation;

/**
 * A volume mixer on top of vanilla's sound categories: one slider per kind of sound (0..200 %). Single sounds have their
 * own card ({@link SoundsModule}), whose rules win. Lives on the GENERAL settings tab. The factor for a sound name is looked up when the sound starts,
 * so it is cached per name and the cache is dropped whenever a slider or the rules change.
 */
public final class SoundMixerModule extends FeatureModule {
  private final Map<String, Setting.Slider> byLabel = new HashMap<String, Setting.Slider>();
  private final Setting.Slider[] sliders;

  private final Setting.Toggle louder = grouped("Limits", add(new Setting.Toggle("Allow above 100 %", false,
      "Past vanilla's loudest level. Restart a sound to hear the change.")));

  {
    slider("Combat", SoundGroups.PLAYERS_HURT, "Damage, fall and death sounds of players.");
    slider("Combat", SoundGroups.MOBS_HURT, "Damage and death sounds of animals and monsters.");
    slider("Combat", SoundGroups.BOW, "Shooting a bow (also skeletons and dispensers) and arrows landing. Throws have their own slider.");
    slider("Combat", SoundGroups.THROWS, "Throwing ender pearls, splash potions, snowballs, eggs and XP bottles, and casting a rod"
        + " (the game plays a quieter bow sound for these).");
    slider("Combat", SoundGroups.DING, "The chime when your arrow strikes a target.");
    slider("Combat", SoundGroups.BLASTS, "Explosions and the hiss before TNT or a creeper goes off.");
    slider("World", SoundGroups.STEPS, "Walking and running on any surface.");
    slider("World", SoundGroups.DIGGING, "Breaking and placing blocks.");
    slider("World", SoundGroups.LIQUIDS, "Splashing, swimming and flowing liquids.");
    slider("World", SoundGroups.FIRE, "Flames, lighting fires, fire charges, things being put out.");
    slider("World", SoundGroups.WEATHER, "Rain, thunder and eerie cave noises.");
    slider("World", SoundGroups.PORTALS, "Portal hum and the travel whoosh.");
    slider("Blocks and items", SoundGroups.CONTAINERS, "Opening and shutting containers and doors.");
    slider("Blocks and items", SoundGroups.REDSTONE, "Pistons, levers, buttons and pressure plates.");
    slider("Blocks and items", SoundGroups.MENU, "Clicking buttons in menus.");
    slider("Blocks and items", SoundGroups.ANVILS, "Using, dropping and breaking anvils.");
    slider("Blocks and items", SoundGroups.EATING, "Munching, gulping and the burp after.");
    slider("Blocks and items", SoundGroups.POTIONS, "Thrown potions shattering.");
    slider("Blocks and items", SoundGroups.PICKUPS, "The pop when you collect an item.");
    slider("Blocks and items", SoundGroups.BROKEN, "A tool or piece of armour wearing out.");
    slider("Blocks and items", SoundGroups.XP, "XP orbs and levelling up.");
    slider("Blocks and items", SoundGroups.FIREWORKS, "Launch, burst and crackle.");
    slider("Blocks and items", SoundGroups.MINECARTS, "Rolling carts.");
    slider("Blocks and items", SoundGroups.NOTES, "Every note block instrument.");
    slider("Creatures", SoundGroups.CREATURES, "Idle, attack and step noises of all animals and monsters.");
    slider("Creatures", SoundGroups.VILLAGERS, "Villager chatter and trading; overrides Creature voices.");
    slider("Creatures", SoundGroups.ENDERMEN, "Endermen noises; overrides Creature voices.");
    slider("Creatures", SoundGroups.BOSSES, "Ender dragon and wither; overrides Creature voices.");
    slider("Music", SoundGroups.MUSIC, "The game's soundtrack.");
    slider("Music", SoundGroups.RECORDS, "Music discs.");
    sliders = byLabel.values().toArray(new Setting.Slider[0]);
  }

  private final NameTable<String> groups = SoundGroups.table();
  private final ConcurrentHashMap<String, Float> factors = new ConcurrentHashMap<String, Float>();
  private int factorsStamp;

  private final LoudSources loud = new LoudSources();

  public SoundMixerModule() {
    super("SoundTweaks", true);
  }

  @Override
  public String category() {
    return "UTILITY";
  }

  private final Setting.Toggle muteOwnSteps = grouped("World", add(new Setting.Toggle("Mute your own footsteps", false,
      "Your own steps are silent; other players' steps still play.")));

  /** Own step sounds skipped so far (read by the test rig). */
  public static int ownStepsMuted;

  /** True while your own step sounds should be skipped (Entity.playStepSound hook). */
  public static boolean muteOwnSteps() {
    SoundMixerModule module = active();
    return module != null && module.muteOwnSteps.get();
  }

  /** The module while it should change sounds, else null. */
  public static SoundMixerModule active() {
    SoundMixerModule module = Features.get(SoundMixerModule.class);
    return module != null && module.enabled() ? module : null;
  }

  /** Set once "Throws" has been given the "Bow and arrow" value it was part of before it had its own slider. Never listed. */
  private final Setting.Toggle throwsSplit = Setting.showWhen(add(new Setting.Toggle("Throws slider set", false,
      "")), () -> false);

  private void slider(String heading, String label, String tooltip) {
    // the long "Blocks and items" list is kept under More options; combat, world, creatures and music stay in view
    Setting.Slider made = new Setting.Slider(label, 100, 0, 200, 5, tooltip);
    Setting.Slider s = grouped(heading, "Blocks and items".equals(heading) ? adv(made) : add(made));
    byLabel.put(label, s);
  }

  /** Whether vanilla's full-volume ceiling is lifted. */
  public boolean liftCeiling() {
    return louder.get();
  }

  /** The volume multiplier for a sound (1 = unchanged), by the rules of the Sounds card and, while this card is on, its sliders. */
  public float factor(ISound sound) {
    if (SoundsModule.isPreview(sound)) return 1f;
    ResourceLocation where = sound == null ? null : sound.getSoundLocation();
    String name = where == null ? null : where.getResourcePath();
    if (name == null) return 1f;
    String key = SoundGroups.isThrow(name, sound.getVolume()) ? SoundGroups.THROWN : name;
    int stamp = stamp();
    if (stamp != factorsStamp) {
      factors.clear();
      factorsStamp = stamp;
    }
    Float cached = factors.get(key);
    if (cached != null) return cached;
    float f = percent(name, key) / 100f;
    factors.put(key, f);
    return f;
  }

  float percent(String name, String groupName) {
    return SoundGroups.percentFor(SoundsModule.rules(), groups, this::sliderPercent, name, groupName);
  }

  private double sliderPercent(String label) {
    Setting.Slider slider = enabled() ? byLabel.get(label) : null;
    return slider == null ? 100 : slider.get();
  }

  /** A number that changes whenever a slider or the rules change. */
  private int stamp() {
    int h = SoundsModule.version() * 31 + (enabled() ? 1 : 0);
    for (Setting.Slider s : sliders) h = h * 31 + Float.floatToIntBits(s.get());
    return h;
  }

  /** Called with every finished volume; above 1 the source is made louder on the next tick. */
  public void volumeWorkedOut(Object soundManager, ISound sound, float volume) {
    if (louder.get()) loud.noteVolume(soundManager, sound, volume);
  }

  @Override
  public void tick() {
    if (!throwsSplit.get()) {
      // configs from before the split: throws keep the volume the bow slider gave them
      throwsSplit.set(true);
      Setting.Slider bow = byLabel.get(SoundGroups.BOW), thrown = byLabel.get(SoundGroups.THROWS);
      if (bow != null && thrown != null) thrown.set(bow.get());
    }
    try {
      if (!louder.get()) loud.clear();
      else loud.apply();
    } catch (Throwable error) {
      loud.clear();
      Cbui.reportOnce("SoundTweaks loud sounds", error);
    }
  }

}
