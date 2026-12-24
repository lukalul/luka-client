package dev.cbui.hud.module;

import dev.cbui.Cbui;
import dev.cbui.feature.Features;
import dev.cbui.feature.techniques.TechniqueTracker;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import dev.cbui.social.LukaNet;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Properties;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.MovingObjectPosition;

/**
 * "Techniques": tells what you just did (block-in, block clutch, tellies, the way you bridged, combo) with its time or length, and keeps counts
 * and bests in {@code config/cbui/techniques.properties} on this computer. It only looks back at what happened: nothing is
 * pressed, aimed or placed for the player, and nothing is sent anywhere.
 */
public final class TechniquesModule extends LabelModule implements dev.cbui.hud.SearchWords, dev.cbui.hud.Sample, TechniqueTracker.World, TechniqueTracker.Listener {
  private static final String OFF = "Off", BEST = "New best", ALWAYS = "Every time";
  private static final String[] KEYS = {"blockin", "clutch", "telly", "combo", "lowcombo", "speed", "god", "breezily", "moonwalk", "diagonal", "andromeda", "stairs", "tower"};
  private static final String[] NAMES = {"Block-ins", "Block clutches", "Tellies", "Combos", "Low-health combos", "Speed bridges", "God bridges", "Breezily bridges", "Moonwalks", "Diagonal bridges",
      "Andromedas", "Stairs", "Towers"};
  private static final String[] ONE = {"Speed bridge", "God bridge", "Breezily", "Moonwalk", "Diagonal bridge", "Andromeda", "Stairs", "Tower"};
  private static final long CLIP_DELAY = 2000, CLIP_APART = 30000;

  private final Setting.Toggle blockIns = grouped("Recognise", add(new Setting.Toggle("Block-ins", true, "How long walling yourself in took, from the first block")));
  private final Setting.Toggle clutches = grouped("Recognise", add(new Setting.Toggle("Block clutches", true, "Landing on a block you placed while falling")));
  private final Setting.Toggle tellies = grouped("Recognise", add(new Setting.Toggle("Tellies", true, "Three or more in a row, with the speed")));
  private final Setting.Toggle bridges = grouped("Recognise", add(new Setting.Toggle("Bridges", true, "Speed bridge, god bridge, breezily, moonwalk, diagonal and andromeda, from 8 blocks, with the speed")));
  private final Setting.Toggle climbs = grouped("Recognise", add(new Setting.Toggle("Stairs and towers", true, "From 5 blocks up, with the speed")));
  private final Setting.Toggle combos = grouped("Recognise", add(new Setting.Toggle("Combos", true, "Hits in a row without being hit, marked when you had 3 hearts or less")));
  private final Setting.Slider comboFrom = grouped("Recognise", add(new Setting.Slider("Combos from", 5, 3, 20, 1, "Hits")));
  private final Setting.Slider clearAfter = grouped("Display", add(new Setting.Slider("Clear after", 4, 1, 30, 1, "Seconds the last result stays")));
  private final Setting.Choice clip = grouped("Clips", add(Setting.tip(new Setting.Choice("Save a clip", OFF, OFF, BEST, ALWAYS),
      "Uses Instant Replay, which has to be on; at most one every 30 seconds")));
  private final Setting.Toggle show = grouped("Statistics", add(new Setting.Toggle("Show in chat", false, "Your counts and bests, only for you").button("Show")));
  private final Setting.Toggle reset = grouped("Statistics", add(new Setting.Toggle("Start over", false, "Clears the counts and bests").button("Clear")));

  private static TechniquesModule instance;

  private final TechniqueTracker tracker = new TechniqueTracker(this, this);
  private final int[] counts = new int[KEYS.length];
  private final float[] bests = new float[KEYS.length];
  private boolean loaded, showing, running;
  private Object world;
  private double lastX, lastZ;
  private long shownAt, clipAt, lastClip = Long.MIN_VALUE / 2;
  private Entity target;
  private int targetHurt, waitHit;
  private boolean spotFree;
  private int spotX, spotY, spotZ;

  public TechniquesModule() {
    super("Techniques", false, Anchor.TOP_CENTER, 0, 72, "Block-in 1.35 s");
    instance = this;
    shownWith("Combos", "Combos from");
  }

  public String searchWords() { return "block in blockin clutch telly speedtelly combo bridge bridging speedbridge ninja godbridge breezily moonwalk diagonal andromeda stairs tower statistics stats bedwars clip highlight"; }

  private static long now() {
    return System.nanoTime() / 1_000_000L;
  }

  /** From PlayerControllerMP.attackEntity. */
  public static void onAttack(EntityPlayer attacker, Entity hit) {
    TechniquesModule m = instance;
    if (m == null || !m.running || attacker != net.minecraft.client.Minecraft.getMinecraft().thePlayer || !(hit instanceof EntityLivingBase)) return;
    if (hit != m.target) m.targetHurt = ((EntityLivingBase) hit).hurtTime;
    m.target = hit;
    m.waitHit = 10;
  }

  /** Before ({@code done} false) and after a right click on a block: a place that was free and is solid now was built on. */
  public static void onUse(boolean done) {
    TechniquesModule m = instance;
    if (m == null || !m.running) return;
    try {
      if (!done) m.spotFree = m.aim() && !m.solid(m.spotX, m.spotY, m.spotZ);
      else if (m.spotFree) {
        m.spotFree = false;
        if (m.solid(m.spotX, m.spotY, m.spotZ)) m.tracker.place(m.spotX, m.spotY, m.spotZ, now());
      }
    } catch (Throwable error) {
      Cbui.reportOnce("Techniques", error);
    }
  }

  /** The two buttons of the card, also while it is off. */
  @Override public void sample() {
    if (!loaded) load();
    if (reset.get()) {
      reset.set(false);
      java.util.Arrays.fill(counts, 0);
      java.util.Arrays.fill(bests, 0);
      save();
    }
    if (show.get()) {
      show.set(false);
      print();
    }
  }

  @Override public void tick() {
    sample();
    long now = now();
    if (showing && now - shownAt > clearAfter.get() * 1000L) showing = false;
    if (clipAt != 0 && now >= clipAt) {
      clipAt = 0;
      saveClip();
    }
    EntityPlayer p = mc.thePlayer;
    if (p == null || mc.theWorld == null || LukaNet.inReplay()) {
      running = false;
      return;
    }
    double dx = p.posX - lastX, dz = p.posZ - lastZ;
    lastX = p.posX;
    lastZ = p.posZ;
    if (!running || mc.theWorld != world || dx * dx + dz * dz > 25 || p.getHealth() <= 0f) {
      running = true;
      world = mc.theWorld;
      target = null;
      tracker.clear();
      return;
    }
    if (target != null) {
      int hurt = ((EntityLivingBase) target).hurtTime;
      if (hurt > targetHurt && waitHit > 0) {
        tracker.hit(target.getEntityId(), p.getHealth(), now);
        waitHit = 0;
      }
      targetHurt = hurt;
      if (waitHit > 0) waitHit--;
      if (target.isDead) target = null;
    }
    tracker.comboFrom = Math.round(comboFrom.get());
    boolean free = p.capabilities.isFlying || p.isInWater() || p.isOnLadder() || p.ridingEntity != null;
    net.minecraft.util.MovementInput keys = ((net.minecraft.client.entity.EntityPlayerSP) p).movementInput;
    if (keys != null) tracker.keys((int) Math.signum(keys.moveForward), (int) Math.signum(keys.moveStrafe), keys.sneak);
    tracker.tick(p.posX, p.boundingBox.minY, p.posZ, p.onGround, free, p.rotationYaw, p.hurtTime, now);
  }

  private static final int[] SIDE_X = {0, 0, 0, 0, -1, 1}, SIDE_Y = {-1, 1, 0, 0, 0, 0}, SIDE_Z = {0, 0, -1, 1, 0, 0};

  private boolean aim() {
    MovingObjectPosition hit = mc.objectMouseOver;
    if (hit == null || hit.typeOfHit != net.minecraft.util.MovingObjectPosition$MovingObjectType.BLOCK || hit.sideHit < 0 || hit.sideHit > 5) return false;
    spotX = hit.blockX + SIDE_X[hit.sideHit];
    spotY = hit.blockY + SIDE_Y[hit.sideHit];
    spotZ = hit.blockZ + SIDE_Z[hit.sideHit];
    return true;
  }

  @Override public boolean solid(int x, int y, int z) {
    return mc.theWorld != null && mc.theWorld.getBlock(x, y, z).getMaterial().blocksMovement();
  }

  @Override public void done(int kind, float value, float extra) {
    Setting.Toggle on = kind == TechniqueTracker.BLOCK_IN ? blockIns : kind == TechniqueTracker.CLUTCH ? clutches : kind == TechniqueTracker.TELLY ? tellies
        : kind >= TechniqueTracker.STAIRS ? climbs : kind >= TechniqueTracker.SPEED ? bridges : combos;
    if (!on.get()) return;
    boolean less = kind == TechniqueTracker.BLOCK_IN;
    boolean best = counts[kind] == 0 || (less ? value < bests[kind] : value > bests[kind]);
    counts[kind]++;
    if (best) bests[kind] = value;
    save();
    label(text(kind, value, extra) + (best && counts[kind] > 1 ? " (best)" : ""));
    showing = true;
    shownAt = now();
    if (clip.get().equals(ALWAYS) || best && clip.get().equals(BEST)) {
      if (shownAt - lastClip >= CLIP_APART && clipAt == 0) clipAt = shownAt + CLIP_DELAY;
    }
  }

  private static String text(int kind, float value, float extra) {
    switch (kind) {
      case TechniqueTracker.BLOCK_IN: return String.format(Locale.ROOT, "Block-in %.2f s", value);
      case TechniqueTracker.CLUTCH: return "Block clutch, " + Math.round(value) + " blocks";
      case TechniqueTracker.TELLY: return String.format(Locale.ROOT, "%d tellies, %.1f blocks/s", Math.round(value), extra);
      case TechniqueTracker.LOW_COMBO: return String.format(Locale.ROOT, "%d hit combo on %.1f hearts", Math.round(value), extra / 2f);
      case TechniqueTracker.COMBO: return Math.round(value) + " hit combo";
      default: return String.format(Locale.ROOT, "%s, %d blocks, %.1f blocks/s", ONE[kind - TechniqueTracker.SPEED], Math.round(value), extra);
    }
  }

  private void print() {
    if (mc.thePlayer == null) return;
    boolean any = false;
    for (int i = 0; i < KEYS.length; i++) {
      if (counts[i] == 0) continue;
      any = true;
      String best = i == TechniqueTracker.BLOCK_IN ? String.format(Locale.ROOT, "%.2f s", bests[i])
          : Math.round(bests[i]) + (i == TechniqueTracker.CLUTCH || i >= TechniqueTracker.SPEED ? " blocks" : i == TechniqueTracker.TELLY ? " in a row" : " hits");
      say(NAMES[i] + ": " + counts[i] + ", best " + best);
    }
    if (!any) say("No techniques recognised yet");
  }

  private void say(String text) {
    mc.thePlayer.addChatMessage(new ChatComponentText("\u00a75[luka] \u00a7f" + text));
  }

  private void saveClip() {
    lastClip = now();
    dev.cbui.feature.instantreplay.InstantReplayModule replay = Features.get(dev.cbui.feature.instantreplay.InstantReplayModule.class);
    if (replay == null || !replay.enabled() || mc.thePlayer == null) return;
    try {
      Method save = Class.forName("dev.subframe.SubFrameMod").getMethod("saveClip");
      save.invoke(null);
    } catch (ClassNotFoundException noReplayMod) {
      // the card works without it, only the clips need it
    } catch (Throwable error) {
      Cbui.reportOnce("Techniques clip", error);
    }
  }

  private static File file() {
    return new File(net.minecraft.client.Minecraft.getMinecraft().mcDataDir, "config/cbui/techniques.properties");
  }

  private void load() {
    loaded = true;
    File file = file();
    if (!file.isFile()) return;
    Properties p = new Properties();
    try (InputStream in = new FileInputStream(file)) {
      p.load(in);
      for (int i = 0; i < KEYS.length; i++) {
        counts[i] = Math.max(0, Integer.parseInt(p.getProperty(KEYS[i] + ".count", "0").trim()));
        bests[i] = Float.parseFloat(p.getProperty(KEYS[i] + ".best", "0").trim());
      }
    } catch (Throwable error) {
      Cbui.reportOnce("Techniques file", error);
    }
  }

  private void save() {
    Properties p = new Properties();
    for (int i = 0; i < KEYS.length; i++) {
      p.setProperty(KEYS[i] + ".count", Integer.toString(counts[i]));
      p.setProperty(KEYS[i] + ".best", Float.toString(bests[i]));
    }
    File file = file();
    if (!file.getParentFile().isDirectory()) file.getParentFile().mkdirs();
    try (OutputStream out = new FileOutputStream(file)) {
      p.store(out, "luka: recognised techniques, kept on this computer only");
    } catch (Throwable error) {
      Cbui.reportOnce("Techniques file", error);
    }
  }

  /** Test rig (callstatic): counts and bests. */
  public static String debug() {
    TechniquesModule m = instance;
    return m == null ? "none" : "running=" + m.running + " counts=" + java.util.Arrays.toString(m.counts) + " bests=" + java.util.Arrays.toString(m.bests);
  }

  @Override protected boolean nothingToShow() { return !showing; }
}
