package dev.cbui.config;

import dev.cbui.hud.Setting;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;
import org.lwjgl.opengl.Display;

/** The performance tab: the vanilla video options that cost the most frame time, read from and written to the game settings. */
public final class PerfOptions {
  private static boolean reload, refreshResources, save;
  private static int pendingMipmap = -1;

  private PerfOptions() {}

  public static List<Setting<?>> build() {
    List<Setting<?>> list = new ArrayList<>();
    // the picture settings are in the VIDEO tab (VideoOptions), this one is for what only trades look for speed
    list.add(grp("Frame rate", toggle("Limit FPS when unfocused", GlobalOptions.unfocusedLimit, true, "Drops to 30 FPS while the game window is in the background so it stops using your GPU")));
    list.add(grp("Frame rate", choice("Main menu FPS", FpsContexts.index(GlobalOptions.menuFps), FpsContexts.CHOICES, 0, "Frame rate cap on the title screen and other menus outside a world. Off: your own Max Framerate (Unlimited: the screen refresh rate)")));
    list.add(grp("Frame rate", choice("Pause menu FPS", FpsContexts.index(GlobalOptions.pauseFps), FpsContexts.CHOICES, 0, "Frame rate cap while the pause menu is open. Off: the normal limit")));
    list.add(grp("Frame rate", choice("Container FPS", FpsContexts.index(GlobalOptions.containerFps), FpsContexts.CHOICES, 0, "Frame rate cap while a chest, furnace, crafting table or your inventory is open. Off: the normal limit")));
    list.add(grp("Frame rate", choice("HUD editor FPS", FpsContexts.index(GlobalOptions.hudEditorFps), FpsContexts.CHOICES, 0, "Frame rate cap while the HUD editor is open. Off: the normal limit")));
    boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
    if (windows) list.add(grp("Frame rate", toggle("Above normal priority", GlobalOptions.highPriority, true, "Asks Windows to favour the game over ordinary background programs. Removes nearly all stutter over 4 ms in a crowd. Voice chat and recording keep working")));
    list.add(grp("Frame rate", toggle("Precise FPS cap", GlobalOptions.preciseFpsCap, false, "Holds your Max Framerate on an exact schedule: the game sleeps until just before each frame is due and waits out the last fraction of a millisecond, so frames come at even intervals. Uses a little more CPU while capped. No effect when Unlimited")));
    if (windows) list.add(grp("Frame rate", toggle("Game thread boost", GlobalOptions.gameThreadBoost, false, "Registers the game with Windows' multimedia scheduler (the way games and audio programs ask to run on time), so busy background programs interrupt it less. Undone when switched off or when the game closes")));
    if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("astatine"))
      list.add(grp("Frame rate", toggle("Low latency", LowLatency.on(), false, "Reads your mouse and keys as late as possible before each frame, so what you do shows up sooner (like NVIDIA Reflex). Costs next to no FPS")));
    list.add(grp("Frame rate", slider("HUD refresh rate", GlobalOptions.hudRefresh, 30, 250, 10, "How many times a second the luka HUD boxes are redrawn; in between the last picture is reused, which saves a lot at high FPS. 250 redraws every frame. Default 120")));
    list.add(grp("World", choice("FPS boost", FpsBoost.level(), FpsBoost.LEVELS, 0, "Lowers the distances and loading settings on this page together: more FPS, less to see far away. Off puts back what you had. Every row can still be changed on its own")));
    list.add(grp("World", slider("Entity distance", GlobalOptions.entityDistance, 8, 64, 4, "Players, mobs, armour stands and item frames farther than this (in blocks) are not drawn, and neither are their names. Lower is faster in crowds. Arrows, pearls, lit TNT and bosses always show. 64 (default): as far as the game draws them")));
    list.add(grp("World", slider("Block entity distance", GlobalOptions.tileDistance, 8, 64, 4, "How far away chests, portals, spawners and other block entities are still drawn, in blocks. Lower is faster. Signs, chests, skulls, banners, beacon beams and spawner mobs also have shorter limits of their own that shrink with this one (at 64: signs 24, spawner mobs 16, the others 48)")));
    list.add(grp("World", slider("Entity detail distance", GlobalOptions.layerDistance, 16, 128, 8, "Players and mobs farther than this (in blocks) are drawn without armour, held items and capes. Their bodies stay. Lower is faster in crowds. 128 (default): no limit, armour shows as far as players are drawn")));
    list.add(grp("World", slider("Dropped item distance", GlobalOptions.itemDistance, 8, 64, 4, "Dropped items and experience orbs farther than this (in blocks) are not drawn. Lower is faster when loot piles up. Lower also draws fewer of the far items in a big pile (at most 256 at 64, 64 at 32). 64 is vanilla (off). Default 48")));
    list.add(grp("World", slider("Nametag distance", GlobalOptions.nametagDistance, 8, 64, 4, "Names above players and mobs are drawn only within this many blocks, with or without the Nametags card, and the server's (Apollo) tags too. Lower is faster in crowds. 64 (default): no extra limit, names show as far as vanilla draws them")));
    list.add(grp("World", slider("Glint distance", GlobalOptions.glintDistance, 0, 64, 8, "The enchantment shine on other players, mobs and dropped items is drawn only within this many blocks. Worth up to 20% in a crowd. Your own hand and inventory always keep it. 0 removes it. 64 (default): no limit, as far as players are drawn")));
    list.add(grp("World", choice("Lazy chunk loading", GlobalOptions.chunkPace, new String[] {"Off", "Low", "Medium", "High"}, 0, "Spreads the work of loading new chunks over more frames. Higher keeps FPS steadier when you join a server, teleport or fly fast, but chunks appear a little slower. Block changes near you are never delayed")));
    list.add(grp("World", toggle("Entity culling", GlobalOptions.entityCulling, true, "Players, mobs and dropped items completely behind solid blocks are not drawn, which saves a lot when a base or wall hides a crowd or loot. Names still show through walls as usual")));
    list.add(grp("World", toggle("Hide foliage", GlobalOptions.hideFoliage, false, "Does not draw tall grass, ferns, flowers, dead bushes, vines or mushrooms. Fewer things to draw, and it is easier to see players and items. Leaves stay (they follow Graphics in Video Settings)")));
    // Entity shadows is on Video Settings > Details only (one place per setting)
    list.add(grp("World", toggle("Hide stuck arrows", GlobalOptions.hideStuckArrows, false, "Arrows stuck in players and mobs are not drawn. Lots of them on one player cost FPS in fights")));
    list.add(grp("World", toggle("Hide arrows in the ground", GlobalOptions.hideGroundArrows, false, "Arrows lying in blocks are not drawn. Bow fights leave many of them around")));
    list.add(grp("World", toggle("Hide arrows in flight", GlobalOptions.hideFlyingArrows, false, "Arrows in the air are not drawn. They still hit; you only stop seeing them coming")));
    list.add(grp("Particles", toggle("Fewer ambient effects", GlobalOptions.fewerAmbientEffects, false, "Drips, torch and fire flames, void and portal particles appear a tenth as often: the game checks 100 spots around you each tick instead of 1,000")));
    list.add(grp("Particles", toggle("Particle collisions", GlobalOptions.particleCollisions, true, "Off: particles fly through blocks instead of bouncing off and landing on them, which saves time when there are many. Applies to new particles")));
    return list;
  }

  private static Setting.Slider slider(String name, float v, float min, float max, float step, String tip) {
    Setting.Slider s = new Setting.Slider(name, v, min, max, step, tip);
    return s;
  }

  private static Setting.Toggle toggle(String name, boolean v, boolean def, String tip) {
    Setting.Toggle t = new Setting.Toggle(name, def, tip);
    t.set(v);
    return t;
  }

  private static Setting<?> grp(String group, Setting<?> s) {
    s.setGroup(group);
    return s;
  }

  private static Setting.Choice choice(String name, int index, String[] names, int def, String tip) {
    Setting.Choice c = Setting.tip(new Setting.Choice(name, names[def], names), tip);
    c.set(names[Math.max(0, Math.min(names.length - 1, index))]);
    return c;
  }

  /** Writes one changed row to the game settings. */
  public static void apply(Setting<?> s) {
    Minecraft mc = Minecraft.getMinecraft();
    GameSettings g = mc.gameSettings;
    String n = s.name();
    if (VideoOptions.applyAnimation(s)) return;
    if (VideoOptions.applyParticle(s)) return;
    if (VideoOptions.applyAstatine(s)) return;
    if (dev.cbui.feature.renderscale.RenderScaleModule.applyVideoRow(s)) return;
    if (dev.cbui.feature.skyhorizon.SkyHorizonModule.applyVideoRow(s)) return;
    if (VideoOptions.applyCera(s)) return;
    if (VideoOptions.applyExtras(s)) return;
    int engine = VideoOptions.applyEngine(s);
    if (engine > 0) {
      if (engine == 2) reload = true;
      return;
    }
    if (VideoOptions.applyPackFeature(s)) { refreshResources = true; return; }
    save = true;
    if (n.equals("Max FPS")) g.limitFramerate = Math.round((Float) s.get());
    else if (n.equals("VSync")) {
      g.enableVsync = (Boolean) s.get();
      Display.setVSyncEnabled(g.enableVsync);
    } else if (n.equals("Fullscreen")) {
      if (mc.isFullScreen() != (Boolean) s.get()) mc.toggleFullscreen();
    } else if (n.equals("Borderless fullscreen")) {
      VideoOptions.applyBorderless((Boolean) s.get());
    } else if (n.equals("Resolution")) {
      Resolution.choose(String.valueOf(s.get()));
    } else if (n.equals("GUI scale")) {
      g.guiScale = ((Setting.Choice) s).choices().indexOf(s.get());
      net.minecraft.client.gui.ScaledResolution r = new net.minecraft.client.gui.ScaledResolution(mc);
      if (mc.currentScreen != null) mc.currentScreen.setWorldAndResolution(mc, r.getScaledWidth(), r.getScaledHeight());
    } else if (n.equals("Brightness")) g.gammaSetting = (Float) s.get() / 100f;
    else if (n.equals("FOV")) g.fovSetting = (Float) s.get();
    else if (n.equals("View bobbing")) g.viewBobbing = (Boolean) s.get();
    else if (n.equals("Dynamic FOV")) dev.cbui.feature.viewangle.ViewAngleModule.videoOn((Boolean) s.get());
    else if (n.equals("Leaves")) {
      GlobalOptions.leavesMode = ((Setting.Choice) s).choices().indexOf(s.get());
      reload = true;
    } else if (n.equals("Clear glass")) {
      GlobalOptions.clearGlass = ((Setting.Choice) s).choices().indexOf(s.get());
      // the Hide blocks tick sees the change and rebuilds the world
    } else if (n.equals("Vignette")) VideoOptions.applyVignette((Boolean) s.get());
    else if (n.equals("Held item names")) g.heldItemTooltips = (Boolean) s.get();
    else if (n.equals("Advanced tooltips")) g.advancedItemTooltips = (Boolean) s.get();
    else if (n.equals("Block alternatives")) {
      g.allowBlockAlternatives = (Boolean) s.get();
      reload = true;
    } else if (n.equals("Mipmap levels")) pendingMipmap = Math.round((Float) s.get());
    else if (n.equals("FXAA")) VideoOptions.applyFxaa((Boolean) s.get());
    else if (n.equals("Item stitching")) {
      GlobalOptions.animationEnabled(dev.cbui.render.ItemStitching.KEY, (Boolean) s.get());
      refreshResources = true; // the item models are made while the pack loads
    }
    else if (n.equals("Better grass")) {
      GlobalOptions.betterGrass = (Boolean) s.get();
      reload = true;
    }
    else if (n.equals("Anisotropic filtering")) {
      VideoOptions.applyAnisotropy(1 << ((Setting.Choice) s).choices().indexOf(s.get()));
      refreshResources = true;
    }
    else if (n.equals("Entity culling")) {
      GlobalOptions.entityCulling = (Boolean) s.get();
    } else if (n.equals("Hide arrows in the ground")) {
      GlobalOptions.hideGroundArrows = (Boolean) s.get();
    } else if (n.equals("Hide arrows in flight")) {
      GlobalOptions.hideFlyingArrows = (Boolean) s.get();
    } else if (n.equals("Fewer ambient effects")) {
      GlobalOptions.fewerAmbientEffects = (Boolean) s.get();
    } else if (n.equals("Particle collisions")) {
      GlobalOptions.particleCollisions = (Boolean) s.get();
    } else if (n.equals("Hide stuck arrows")) {
      GlobalOptions.hideStuckArrows = (Boolean) s.get();
    } else if (n.equals("Hide foliage")) {
      GlobalOptions.hideFoliage = (Boolean) s.get();
      reload = true;
    } else if (n.equals("Low latency")) {
      LowLatency.set((Boolean) s.get());
    } else if (n.equals("Above normal priority")) {
      GlobalOptions.highPriority = (Boolean) s.get();
      dev.cbui.render.GamePriority.apply(GlobalOptions.highPriority);
    } else if (n.equals("Precise FPS cap")) {
      GlobalOptions.preciseFpsCap = (Boolean) s.get();
    } else if (n.equals("Game thread boost")) {
      GlobalOptions.gameThreadBoost = (Boolean) s.get();
    } else if (n.equals("Limit FPS when unfocused")) GlobalOptions.unfocusedLimit = (Boolean) s.get();
    else if (n.equals("Main menu FPS")) GlobalOptions.menuFps = FpsContexts.value((String) s.get());
    else if (n.equals("Pause menu FPS")) GlobalOptions.pauseFps = FpsContexts.value((String) s.get());
    else if (n.equals("Container FPS")) GlobalOptions.containerFps = FpsContexts.value((String) s.get());
    else if (n.equals("HUD editor FPS")) GlobalOptions.hudEditorFps = FpsContexts.value((String) s.get());
    else if (n.equals("Render distance")) {
      g.renderDistanceChunks = Math.round((Float) s.get());
      reload = true;
    } else if (n.equals("Block entity distance")) GlobalOptions.tileDistance = Math.round((Float) s.get());
    else if (n.equals("HUD refresh rate")) { GlobalOptions.hudRefresh = Math.round((Float) s.get()); dev.cbui.hud.HudCache.dirty = true; }
    else if (n.equals("Nametag distance")) GlobalOptions.nametagDistance = Math.round((Float) s.get());
    else if (n.equals("Glint distance")) GlobalOptions.glintDistance = Math.round((Float) s.get());
    else if (n.equals("Dropped item distance")) GlobalOptions.itemDistance = Math.round((Float) s.get());
    else if (n.equals("Entity distance")) GlobalOptions.entityDistance = Math.round((Float) s.get());
    else if (n.equals("FPS boost")) FpsBoost.set(((Setting.Choice) s).choices().indexOf(s.get()));
    else if (n.equals("Entity detail distance")) GlobalOptions.layerDistance = Math.round((Float) s.get());
    else if (n.equals("Lazy chunk loading")) GlobalOptions.chunkPace = ((Setting.Choice) s).choices().indexOf(s.get());
    else if (n.equals("Fog start")) GlobalOptions.fogStart = Math.round((Float) s.get());
    else if (n.equals("Fog end")) GlobalOptions.fogEnd = Math.round((Float) s.get());
    else if (n.equals("Cloud height")) GlobalOptions.cloudHeight = Math.round((Float) s.get());
    else if (n.equals("Clouds")) g.clouds = ((Setting.Choice) s).choices().indexOf(s.get());
    else if (n.equals("Graphics")) {
      g.fancyGraphics = "Fancy".equals(s.get());
      reload = true;
    } else if (n.equals("Smooth lighting")) {
      g.ambientOcclusion = ((Setting.Choice) s).choices().indexOf(s.get());
      reload = true;
    }
    else if (n.equals("Entity shadows")) g.entityShadows = (Boolean) s.get();
  }

  /** Rebuilds chunk renderers once after a slider drag ends instead of on every step. */
  /**
   * Clear glass from outside the settings screens (the Resource Packs screen calls this by reflection): 0 off, 1 normal glass
   * and panes, 2 also stained glass. Saved at once; the world is rebuilt so the glass goes or comes back.
   */
  public static void setClearGlass(int mode) {
    GlobalOptions.clearGlass = Math.max(0, Math.min(2, mode));
    // the Hide blocks tick sees the change and rebuilds the world
    if (dev.cbui.Cbui.config() != null && dev.cbui.Cbui.hud() != null) dev.cbui.Cbui.config().save(dev.cbui.Cbui.hud());
  }

  public static void flush() {
    Minecraft mc = Minecraft.getMinecraft();
    GameSettings g = mc.gameSettings;
    int renderer = VideoOptions.saveRendererSettings();
    if (renderer == 2) {
      // Cera reads its switches while loading the resource pack, so like OptiFine reload once now (this also rebuilds the world)
      mc.refreshResources();
      refreshResources = false;
    } else if (renderer == 1) reload = true;
    if (pendingMipmap >= 0 && pendingMipmap != g.mipmapLevels) g.setOptionFloatValue(GameSettings.Options.MIPMAP_LEVELS, pendingMipmap);
    pendingMipmap = -1;
    if (refreshResources) {
      refreshResources = false;
      mc.scheduleResourcesRefresh();
    }
    if (reload) {
      reload = false;
      if (mc.renderGlobal != null) mc.renderGlobal.loadRenderers();
      save = true;
    }
    if (save) {
      save = false;
      g.saveOptions();
    }
  }
}
