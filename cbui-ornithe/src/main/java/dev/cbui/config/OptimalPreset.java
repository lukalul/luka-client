package dev.cbui.config;

import dev.cbui.Cbui;
import java.io.File;
import java.util.EnumSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.util.EnumParticleTypes;
import org.lwjgl.opengl.Display;

/**
 * luka's optimal video settings. A new player (no config/cbui.json before this launch) gets them once; Video Settings > Other >
 * Reset video settings puts them back. FOV, GUI scale, brightness, view bobbing, mipmaps, liquid fog, sky, weather, keys and the HUD are
 * left alone.
 */
public final class OptimalPreset {
  /** The only particles left on: hits (crit, sharpness) and potion effects (swirls on players, splash bursts). */
  private static final Set<EnumParticleTypes> KEEP = EnumSet.of(EnumParticleTypes.CRIT, EnumParticleTypes.CRIT_MAGIC,
      EnumParticleTypes.SPELL, EnumParticleTypes.SPELL_INSTANT, EnumParticleTypes.SPELL_MOB, EnumParticleTypes.SPELL_MOB_AMBIENT);

  private static Boolean hadConfig;
  /** luka was played before, in this game folder or in the other version's beside it: no first-start pages. */
  private static boolean played;
  private static boolean decided;

  private OptimalPreset() {}

  private static File configFile() {
    return new File(Minecraft.getMinecraft().mcDataDir, "config/cbui.json");
  }

  /** Before the game starts loading: notes whether this game folder already had luka settings. Only the first call counts. */
  public static void noticeConfig() {
    if (hadConfig != null) return;
    try {
      hadConfig = configFile().isFile();
      File game = Minecraft.getMinecraft().mcDataDir.getCanonicalFile(), root = game.getParentFile();
      played = hadConfig || new File(game, "config/cbui/onyx.json").isFile()
          || root != null && (new File(root, "1.7.10/game/config/cbui.json").isFile()
              || root.getParentFile() != null && root.getName().equals("1.7.10") && new File(root.getParentFile(), "game/config/cbui.json").isFile());
    } catch (Throwable error) {
      hadConfig = Boolean.TRUE;
      played = true;
      Cbui.reportOnce("optimal settings", error);
    }
  }

  /** Once the game has started (and again on the first tick, in case that hook did not run): a new player gets the preset, once. */
  public static void firstLaunch() {
    if (decided) return;
    noticeConfig();
    decided = true;
    if (hadConfig) return;
    if (!played) dev.cbui.gui.onyx.OnyxOptions.set("firstSetup", "due");
    else if (GlobalOptions.uiFont < 0) {
      GlobalOptions.uiFont = 0;
      GlobalOptions.applyFont();
      GlobalOptions.fontChosenForHud();
    }
    try {
      apply();
      System.out.println("[CBUI] new player: optimal video settings applied");
      lighterForWeakGpu();
    } catch (Throwable error) {
      Cbui.reportOnce("optimal settings", error);
    }
  }

  /** A new player who has not been through gui/FirstSetupScreen yet, also when the game was closed before it. */
  public static boolean setupDue() {
    return "due".equals(dev.cbui.gui.onyx.OnyxOptions.text("firstSetup", ""));
  }

  public static void setupDone() {
    dev.cbui.gui.onyx.OnyxOptions.set("firstSetup", "done");
  }

  /**
   * A new player on an integrated or entry-level graphics chip (render/WeakGpu) also gets render distance 6 instead of 8.
   * Only here, on the very first start: never on Reset, never over a saved setting.
   */
  private static void lighterForWeakGpu() {
    String gpu = dev.cbui.render.WeakGpu.currentName();
    if (!dev.cbui.render.WeakGpu.isWeak(gpu)) return;
    Minecraft mc = Minecraft.getMinecraft();
    GameSettings g = mc.gameSettings;
    if (g == null) return;
    g.renderDistanceChunks = 6;
    g.saveOptions();
    if (mc.theWorld != null && mc.renderGlobal != null) mc.renderGlobal.loadRenderers();
    System.out.println("[CBUI] new player on a light graphics chip (" + gpu + "): render distance 6");
  }

  /** Sets the preset, saves options.txt and cbui.json, and rebuilds the world when one is loaded. */
  public static void apply() {
    Minecraft mc = Minecraft.getMinecraft();
    GameSettings g = mc.gameSettings;
    if (g == null) return;
    boolean rebuild = g.fancyGraphics || g.ambientOcclusion != 0 || g.renderDistanceChunks != 8 || GlobalOptions.leavesMode != 0;

    g.particleSetting = 0;
    for (EnumParticleTypes type : EnumParticleTypes.values()) GlobalOptions.animationEnabled(AnimationOptions.particleKey(type), KEEP.contains(type));
    GlobalOptions.animationEnabled("item_block_break", false);
    GlobalOptions.animationEnabled("void_particles", false);
    GlobalOptions.animationEnabled("redstone_dust", false);
    GlobalOptions.animationEnabled("terrain_fog", false); // distance fog off; fog in water and lava stays
    GlobalOptions.fewerAmbientEffects = true;
    GlobalOptions.particleCollisions = false;

    g.fancyGraphics = false;
    g.ambientOcclusion = 0;
    g.clouds = 0;
    g.renderDistanceChunks = 8;
    g.entityShadows = false;
    g.limitFramerate = FpsLimit.MAX;
    GlobalOptions.leavesMode = 0;
    g.enableVsync = false;
    try {
      Display.setVSyncEnabled(false);
    } catch (Throwable noWindowYet) {
      // the window reads the saved option when it is made
    }

    g.saveOptions();
    if (rebuild && mc.theWorld != null && mc.renderGlobal != null) mc.renderGlobal.loadRenderers();
    if (Cbui.config() != null && Cbui.hud() != null) Cbui.config().save(Cbui.hud());
  }
}
