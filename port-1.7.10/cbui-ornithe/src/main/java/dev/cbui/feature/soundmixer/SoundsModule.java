package dev.cbui.feature.soundmixer;

import dev.cbui.Cbui;
import dev.cbui.feature.FeatureModule;
import dev.cbui.feature.Features;
import dev.cbui.hud.Setting;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.ISound;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.audio.SoundHandler;
import net.minecraft.util.RegistrySimple;
import net.minecraft.util.ResourceLocation;

/**
 * Card "Sounds": the volume of every single sound, or none at all. Its page lists the sounds just heard, so a sound with
 * no known name (a server's kill ding) is found by hearing it. The volumes are rules in config/luka-soundtweaks.txt, which
 * can be written by hand too; they win over the sliders of Sound Tweaks.
 */
public final class SoundsModule extends FeatureModule {
  private static final String PATH = "config" + File.separator + "luka-soundtweaks.txt";
  /** Client ticks between two looks at the file (about five seconds). */
  private static final int POLL_TICKS = 100;
  private static final int MAX_HEARD = 60;
  private static final NameTable<Float> NONE = new NameTable<Float>();

  private final Setting.Toggle open = Setting.widget(add(new Setting.Toggle("Sound list", false, "")), new SoundsRow(this));

  private List<String> lines = new ArrayList<String>(Arrays.asList(RuleLines.EXPLANATION.split("\n")));
  private volatile NameTable<Float> rules = NONE;
  private volatile int version = 1;
  private int ticksToLook;
  private long seenTime = Long.MIN_VALUE, seenSize = -1;
  private boolean unsaved;

  /** -Dluka.soundlog=true: every started sound goes to the log, for tests. */
  private static final boolean LOG = Boolean.getBoolean("luka.soundlog");
  /** Names in the order they were last heard, newest at the end. */
  private static final LinkedHashSet<String> HEARD = new LinkedHashSet<String>();
  /** The sound played from the list, heard even when its rule is silent. */
  private static ISound preview;

  public SoundsModule() {
    super("Sounds", true);
  }

  @Override public String category() { return "UTILITY"; }

  @Override public String searchWords() { return "sound mute volume ding kill orb pling noise audio silence"; }

  public static SoundsModule get() {
    return Features.get(SoundsModule.class);
  }

  /** The rules in force: none while the card is off. */
  static NameTable<Float> rules() {
    SoundsModule m = get();
    return m == null || !m.enabled() ? NONE : m.rules;
  }

  /** Changes with the rules in force. */
  static int version() {
    SoundsModule m = get();
    return m == null || !m.enabled() ? 0 : m.version;
  }

  @Override public void tick() {
    if (--ticksToLook > 0) return;
    ticksToLook = POLL_TICKS;
    look();
  }

  /** Reads the file when it changed. */
  public void look() {
    if (unsaved) return;
    try {
      File file = new File(mc.mcDataDir, PATH);
      if (!file.isFile()) {
        // deleted: no rules again, and the explanation is written anew
        lines = new ArrayList<String>(Arrays.asList(RuleLines.EXPLANATION.split("\n")));
        apply();
        write(file);
        return;
      }
      if (file.lastModified() == seenTime && file.length() == seenSize) return;
      seenTime = file.lastModified();
      seenSize = file.length();
      List<String> read;
      try {
        read = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
      } catch (MalformedInputException notUtf8) {
        read = Files.readAllLines(file.toPath(), StandardCharsets.ISO_8859_1);
      }
      lines = new ArrayList<String>(read);
      apply();
    } catch (Throwable error) {
      Cbui.reportOnce("sound rules file", error);
    }
  }

  private void apply() {
    rules = RuleLines.parse(lines);
    version++;
  }

  private void write(File file) throws IOException {
    File dir = file.getParentFile();
    if (dir != null && !dir.isDirectory()) dir.mkdirs();
    StringBuilder text = new StringBuilder();
    for (String line : lines) text.append(line).append('\n');
    Files.write(file.toPath(), text.toString().getBytes(StandardCharsets.UTF_8));
    seenTime = file.lastModified();
    seenSize = file.length();
  }

  /** The volume this sound plays at now, in percent: its rule, else its Sound Tweaks slider, else 100. */
  public static float percent(String sound) {
    SoundMixerModule mixer = Features.get(SoundMixerModule.class);
    if (mixer != null) return mixer.percent(sound, sound);
    Float rule = rules().find(sound);
    return rule == null ? 100 : rule;
  }

  /** Sets one sound's volume, or with null takes its own rule away. Heard at once; {@link #save} keeps it. */
  public void set(String sound, Float percent) {
    lines = RuleLines.with(lines, sound, percent);
    unsaved = true;
    apply();
  }

  /** Silent, or audible again (at the volume it has without its own rule, at 100 when that is silent too). */
  public void mute(String sound, boolean silent) {
    set(sound, silent ? 0f : null);
    if (!silent && percent(sound) <= 0) set(sound, 100f);
    save();
  }

  public void save() {
    if (!unsaved) return;
    try {
      write(new File(mc.mcDataDir, PATH));
      unsaved = false;
    } catch (Throwable error) {
      Cbui.reportOnce("sound rules save", error);
    }
  }

  /** The sounds that have a rule of their own, by name. */
  public List<String> changed() {
    Set<String> out = new TreeSet<String>();
    for (String line : lines) {
      int eq = line.trim().startsWith("#") ? -1 : line.indexOf('=');
      if (eq <= 0 || RuleLines.percent(line.substring(eq + 1)) == null) continue;
      String name = NameTable.normal(line.substring(0, eq));
      if (!name.isEmpty() && name.indexOf('*') < 0) out.add(name);
    }
    return new ArrayList<String>(out);
  }

  /** Every sound the game started, silent ones too. */
  public static void heard(ISound sound) {
    if (sound == null || sound == preview || sound.getSoundLocation() == null) return;
    if (LOG) org.apache.logging.log4j.LogManager.getLogger("luka").info("[sound] " + sound.getSoundLocation().getResourcePath());
    if (Minecraft.getMinecraft().currentScreen instanceof dev.cbui.gui.onyx.OnyxSounds) return; // the list stands still while it is open
    String name = NameTable.normal(sound.getSoundLocation().getResourcePath());
    synchronized (HEARD) {
      HEARD.remove(name);
      HEARD.add(name);
      if (HEARD.size() > MAX_HEARD) HEARD.remove(HEARD.iterator().next());
    }
  }

  /** The sounds heard last, newest first. */
  public static List<String> heard() {
    List<String> out;
    synchronized (HEARD) {
      out = new ArrayList<String>(HEARD);
    }
    Collections.reverse(out);
    return out;
  }

  /** Every sound the game and the resource packs in use have, by name. */
  public static List<String> all() {
    Set<String> out = new TreeSet<String>();
    try {
      SoundHandler handler = Minecraft.getMinecraft().getSoundHandler();
      for (Field f : SoundHandler.class.getDeclaredFields()) {
        if (!RegistrySimple.class.isAssignableFrom(f.getType())) continue;
        f.setAccessible(true);
        for (Object key : ((RegistrySimple) f.get(handler)).getKeys())
          if (key instanceof ResourceLocation) out.add(NameTable.normal(((ResourceLocation) key).getResourcePath()));
      }
    } catch (Throwable error) {
      Cbui.reportOnce("sound list", error);
    }
    out.remove("");
    return new ArrayList<String>(out);
  }

  /** Whether this is the sound played from the list, which is always audible. */
  static boolean isPreview(ISound sound) {
    return sound != null && sound == preview;
  }

  public static void play(String sound) {
    preview = PositionedSoundRecord.createPositionedSoundRecord(new ResourceLocation(sound), 1.0f);
    Minecraft.getMinecraft().getSoundHandler().playSound(preview);
  }
}
