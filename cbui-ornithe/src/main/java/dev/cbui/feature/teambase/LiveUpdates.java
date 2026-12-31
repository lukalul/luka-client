package dev.cbui.feature.teambase;

import com.google.gson.JsonObject;
import dev.cbui.Cbui;
import dev.cbui.feature.ChatBox;
import dev.cbui.feature.Features;
import dev.cbui.hud.AbstractHudModule;
import dev.cbui.hud.HudManager;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.ResourceLocation;

/**
 * The menu's part of updates without a restart. A jar of its own fetches a new build and changes the running code; what is left to
 * do here is choosing a quiet moment, making the cards again that are different now, and showing new pictures.
 */
public final class LiveUpdates {
  /** The branch this build belongs to; empty for the public release. */
  private static final String CHANNEL = "";
  private static final long QUIET_MS = 8000;
  /** Cards that hold rows of each other: all of them are made again, or none. */
  private static final List<String> TOGETHER = Arrays.asList("BridgeModule", "LabelsModule", "StaffModeModule", "ServerFeaturesModule", "FuseTimerModule",
      "BossBarModule", "WorldEffectsModule", "ViewOverlaysModule", "BetterHurtCamModule", "SteadyCamModule");
  private static Method tick;
  private static long fought;
  private static volatile String notice;
  /** New pictures that are ready for the graphics card. */
  private static final Queue<Object[]> PICTURES = new ConcurrentLinkedQueue<>();

  static {
    try {
      tick = Class.forName("dev.live.Live").getMethod("tick", boolean.class, boolean.class);
    } catch (ReflectiveOperationException | LinkageError leftOut) {
      tick = null;
    }
  }

  private LiveUpdates() {}

  public static boolean there() { return tick != null; }

  public static String channel() { return CHANNEL; }

  /** Every tick, before the cards'. */
  public static void tick() {
    if (tick == null) return;
    try {
      Minecraft mc = Minecraft.getMinecraft();
      if (notice != null && mc.thePlayer != null) {
        String text = notice;
        notice = null;
        mc.thePlayer.addChatMessage(new ChatComponentText("\u00a75[luka] \u00a7f" + text));
      }
      Object[] picture = PICTURES.poll(); // one per tick
      if (picture != null) show(picture);
      LiveUpdatesModule card = Features.get(LiveUpdatesModule.class);
      tick.invoke(null, card == null || card.userEnabled(), quiet(mc));
    } catch (Throwable error) {
      Cbui.reportOnce("live updates", error);
    }
  }

  /** Changing the code takes a fraction of a second: only in a world without a fight and without a screen, or in the main menu, never with a replay. */
  private static boolean quiet(Minecraft mc) {
    if (replay()) return false;
    long now = System.currentTimeMillis();
    if (mc.thePlayer != null) {
      MovingObjectPosition aim = mc.objectMouseOver;
      if (mc.thePlayer.hurtTime > 0 || mc.thePlayer.isUsingItem()
          || mc.thePlayer.isSwingInProgress && aim != null && aim.entityHit != null) fought = now;
      if (now - fought < QUIET_MS) return false;
    }
    return mc.theWorld == null ? mc.currentScreen instanceof GuiMainMenu : mc.currentScreen == null;
  }

  /** Whether a replay plays, is opened or is rendered. */
  private static boolean replay() {
    if (dev.cbui.social.LukaNet.inReplay()) return true;
    try {
      Class<?> mod = Class.forName("dev.subframe.SubFrameMod");
      return (Boolean) mod.getMethod("replaySwapsWorld").invoke(null) || (Boolean) mod.getMethod("inRenderJob").invoke(null);
    } catch (ClassNotFoundException without) {
      return false;
    } catch (ReflectiveOperationException | LinkageError unknown) {
      return true;
    }
  }

  /** A line in the chat, now or once the player is in a world. */
  public static void notice(String text) { notice = text; }

  /**
   * The code has changed.
   *
   * @param remade classes whose objects are made differently now
   * @param changed every class that is different, names with slashes
   * @param files what else is new in the jars
   */
  public static void swapped(Set<String> remade, Set<String> changed, Map<String, byte[]> files) {
    pictures(files);
    try {
      boolean list = changed.contains("dev/cbui/feature/Features") || changed.contains("dev/cbui/hud/HudManager") || changed.contains("dev/cbui/feature/bridge/BridgeFeatures");
      for (AbstractHudModule m : Cbui.hud().modules()) if (list |= remade(m.getClass(), remade)) break;
      if (list) cards(remade, changed.contains("dev/cbui/feature/bridge/BridgeFeatures"));
      dev.cbui.hud.HudCache.dirty = true;
    } catch (Throwable error) {
      Cbui.reportOnce("new cards", error);
    }
  }

  private static boolean remade(Class<?> type, Set<String> remade) {
    for (Class<?> c = type; c != null; c = c.getSuperclass()) if (remade.contains(c.getName().replace('.', '/'))) return true;
    return false;
  }

  @SuppressWarnings("unchecked")
  private static <T> T value(Class<?> in, Object of, String name) throws ReflectiveOperationException {
    Field f = in.getDeclaredField(name);
    f.setAccessible(true);
    return (T) f.get(of);
  }

  private static void value(Class<?> in, Object of, String name, Object to) throws ReflectiveOperationException {
    Field f = in.getDeclaredField(name);
    f.setAccessible(true);
    f.set(of, to);
  }

  /** Makes all cards as the game's start does, and puts those back that have not changed, with what they have counted so far. */
  private static void cards(Set<String> remade, boolean bridges) throws ReflectiveOperationException {
    Minecraft mc = Minecraft.getMinecraft();
    HudManager old = Cbui.hud();
    List<AbstractHudModule> before = new ArrayList<>(old.modules());
    dev.cbui.config.ConfigStore config = value(Cbui.class, null, "config");
    JsonObject saved = config.snapshot(old);
    boolean together = bridges;
    for (AbstractHudModule m : before) if (TOGETHER.contains(m.getClass().getSimpleName()) && remade(m.getClass(), remade)) together = true;
    Set<AbstractHudModule> stay = Collections.newSetFromMap(new IdentityHashMap<AbstractHudModule, Boolean>());
    HudManager fresh;
    synchronized (Features.class) {
      List<AbstractHudModule> all = value(Features.class, null, "ALL");
      Map<Class<?>, Object> lookup = value(Features.class, null, "LOOKUP");
      List<AbstractHudModule> features = new ArrayList<>(all);
      ChatBox chatBox = Features.chatBox;
      all.clear();
      lookup.clear();
      value(Features.class, null, "created", false);
      fresh = new HudManager();
      if (!(Boolean) value(Features.class, null, "created")) { // a card failed: the old ones stay
        all.clear();
        all.addAll(features);
        lookup.clear();
        Features.chatBox = chatBox;
        value(Features.class, null, "created", true);
        toggles(before);
        return;
      }
      List<AbstractHudModule> shown = value(HudManager.class, fresh, "modules");
      for (int i = 0; i < shown.size(); i++) {
        AbstractHudModule now = shown.get(i), was = same(before, now);
        if (was == null || (TOGETHER.contains(now.getClass().getSimpleName()) ? together : remade(now.getClass(), remade))) continue;
        shown.set(i, was);
        for (int k = 0; k < all.size(); k++) if (all.get(k) == now) all.set(k, was);
        if (Features.chatBox == now) Features.chatBox = (ChatBox) was;
        for (Field f : was.getClass().getDeclaredFields()) if (Modifier.isStatic(f.getModifiers()) && f.getType() == was.getClass()) {
          f.setAccessible(true);
          if (f.get(null) == now) f.set(null, was);
        }
        stay.add(was);
        saved.getAsJsonObject("modules").remove(was.name());
      }
      lookup.clear();
    }
    before.removeAll(stay);
    keys(mc, before);
    toggles(fresh.modules());
    value(Cbui.class, null, "hud", fresh);
    config.apply(fresh, saved);
  }

  private static AbstractHudModule same(List<AbstractHudModule> in, AbstractHudModule as) {
    for (AbstractHudModule m : in) if (m.getClass() == as.getClass() && m.name().equals(as.name())) return m;
    return null;
  }

  /** The keys of cards that are gone; the new ones read theirs from the saved options. */
  private static void keys(Minecraft mc, List<AbstractHudModule> gone) throws ReflectiveOperationException {
    List<KeyBinding> old = new ArrayList<>();
    for (AbstractHudModule m : gone) for (Class<?> c = m.getClass(); c != AbstractHudModule.class && c != null; c = c.getSuperclass()) keys(c, m, old);
    if (old.isEmpty() || mc.gameSettings == null) return;
    mc.gameSettings.saveOptions();
    List<KeyBinding> listed = new ArrayList<>(Arrays.asList(mc.gameSettings.keyBindings));
    for (KeyBinding key : old) {
      for (Iterator<KeyBinding> i = listed.iterator(); i.hasNext(); ) if (i.next() == key) i.remove();
      key.setKeyCode(0);
    }
    mc.gameSettings.keyBindings = listed.toArray(new KeyBinding[0]);
    KeyBinding.resetKeyBindingArrayAndHash();
  }

  private static void keys(Class<?> in, Object of, List<KeyBinding> out) throws ReflectiveOperationException {
    for (Field f : in.getDeclaredFields()) {
      if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
      f.setAccessible(true);
      Object v = f.get(of);
      if (v instanceof KeyBinding) out.add((KeyBinding) v);
      if (v instanceof KeyBinding[]) for (KeyBinding key : (KeyBinding[]) v) if (key != null) out.add(key);
      if (v instanceof Collection && f.getName().equals("binds")) for (Object bind : (Collection<?>) v) keys(bind.getClass(), bind, out);
    }
  }

  /** Keys that switch a card, of cards that are not there. */
  private static void toggles(List<AbstractHudModule> there) throws ReflectiveOperationException {
    Class<?> type = dev.cbui.feature.ToggleKey.class;
    List<Object> all = value(type, null, "ALL");
    synchronized (all) {
      for (Iterator<Object> i = all.iterator(); i.hasNext(); ) {
        Object module = value(type, i.next(), "module");
        boolean found = false;
        for (AbstractHudModule m : there) found |= m == module;
        if (!found) i.remove();
      }
    }
  }

  // ---- pictures

  /** The game reads the jars it was started with, so what is new goes to the graphics card from here (and stays when packs are loaded again). */
  private static void pictures(Map<String, byte[]> files) {
    Map<String, byte[]> pictures = new HashMap<>();
    for (Map.Entry<String, byte[]> file : files.entrySet()) if (file.getKey().matches("assets/[^/]+/.+\\.png")) pictures.put(file.getKey(), file.getValue());
    if (pictures.isEmpty()) return;
    Thread reader = new Thread(() -> {
      for (Map.Entry<String, byte[]> file : pictures.entrySet()) {
        String[] p = file.getKey().split("/", 3);
        try {
          BufferedImage image = ImageIO.read(new ByteArrayInputStream(file.getValue()));
          if (image != null) PICTURES.add(new Object[] {new ResourceLocation(p[1], p[2]), image});
        } catch (Throwable damaged) {
          Cbui.reportOnce("new picture " + p[2], damaged);
        }
      }
      PICTURES.add(new Object[0]);
    }, "luka new pictures");
    reader.setDaemon(true);
    reader.start();
  }

  /** @param picture its name and what it shows; empty after the last one */
  private static void show(Object[] picture) throws ReflectiveOperationException {
    if (picture.length > 0) {
      Minecraft.getMinecraft().getTextureManager().loadTexture((ResourceLocation) picture[0], new DynamicTexture((BufferedImage) picture[1]));
      return;
    }
    ((Map<?, ?>) value(Class.forName("dev.cbui.gui.ModIcons"), null, "CACHE")).clear();
    ((Map<?, ?>) value(dev.cbui.gui.onyx.OnyxModMenu.class, null, "ICONS")).clear();
    ((Set<?>) value(dev.cbui.gui.onyx.OnyxModMenu.class, null, "SMOOTHED")).clear();
  }
}
