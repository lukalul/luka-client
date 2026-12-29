package dev.cbui.config;

import dev.cbui.hud.Setting;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.util.EnumParticleTypes;

/**
 * Every picture setting of Video Settings, on both renderers. The group of a row is the page it is shown on (Main, Quality,
 * Details, Engine on the Performance page, Animations, Particle types, Other). Rows a renderer does not have are left out.
 */
public final class VideoOptions {
  /** Row name, system property read by the sky, colour and texture code at its next resource reload (Vulkan renderer). */
  private static final String[][] PACK_FEATURES = {
      {"Random mobs", "luka.randomMobs", "Alternate mob skins from the resource pack"},
      {"HD fonts", "luka.hdFonts", "High resolution font from the resource pack"},
      {"Custom colours", "luka.customColors", "Water, grass, foliage and lightmap colours from the resource pack"},
      {"Connected textures", "luka.connectedTextures", "Glass, bookshelves and other blocks join up where the resource pack supports it"},
      {"Custom sky", "luka.customSky", "Skies from the resource pack"},
  };
  private static final String[] ANIMATION_KEYS = {"water_animation", "lava_animation", "fire_animation", "portal_animation",
      "redstone_dust", "void_particles", "item_block_break", "damage_numbers"};
  private static final boolean PACK_ROWS = FabricLoader.getInstance().isModLoaded("astatine");

  private VideoOptions() {}

  public static List<Setting<?>> build() {
    Minecraft mc = Minecraft.getMinecraft();
    GameSettings g = mc.gameSettings;
    List<Setting<?>> list = new ArrayList<>();
    add(list, "Main", choice("Graphics", g.fancyGraphics ? 1 : 0, new String[] {"Fast", "Fancy"}, 1, "Fancy adds transparent leaves, entity shadows and the vignette"));
    add(list, "Main", slider("Render distance", g.renderDistanceChunks, 2, 32, 1, "How many chunks you can see. The biggest setting for FPS. Servers can limit it"));
    add(list, "Main", choice("Smooth lighting", g.ambientOcclusion, new String[] {"Off", "Minimum", "Maximum"}, 2, "Soft shadows in block corners. Off is fastest"));
    add(list, "Main", slider("Max FPS", Math.min(g.limitFramerate, FpsLimit.MAX), 10, FpsLimit.MAX, 10, "Frame rate cap, up to " + (FpsLimit.MAX - 10) + ". All the way right is unlimited"));
    add(list, "Main", toggle("VSync", g.enableVsync, false, "Matches the monitor refresh rate. Stops tearing but adds input delay"));
    add(list, "Main", toggle("View bobbing", g.viewBobbing, true, "The camera bobs as you walk. The Camera mod can keep the bob off for the view or the hand only"));
    add(list, "Main", toggle("Dynamic FOV", dev.cbui.feature.viewangle.ViewAngleModule.videoOn(), true, "Sprinting, speed effects, flying, drawing a bow and water widen or narrow your view. Off keeps it still. The FOVChanger mod can set each one apart"));
    add(list, "Main", guiScale(mc));
    add(list, "Main", slider("Brightness", Math.round(g.gammaSetting * 100f), 0, 100, 5, "Vanilla gamma. The Fullbright mod goes further"));
    add(list, "Main", toggle("Block alternatives", g.allowBlockAlternatives, true, "Random rotated block variants from resource packs"));
    if (CeraBridge.present()) add(list, "Main", CeraBridge.dynamicLights());

    add(list, "Quality", slider("Mipmap levels", g.mipmapLevels, 0, 4, 1, "Smooths distant textures. 0 is sharpest and fastest"));
    if (PACK_ROWS)
      add(list, "Quality", choice("Anisotropic filtering", Integer.numberOfTrailingZeros(GlobalOptions.anisotropy), new String[] {"Off", "2x", "4x", "8x", "16x"}, 0, "Keeps ground textures sharp at shallow angles. Needs Mipmap levels above 0"));
    add(list, "Quality", toggle("FXAA", PACK_ROWS ? GlobalOptions.fxaa : ArgentumExtrasBridge.on("fxaa"), false, "Antialiasing: smooths jagged edges. Costs a little FPS and slightly softens text"));
    for (Setting<?> row : dev.cbui.feature.renderscale.RenderScaleModule.videoRows()) add(list, "Quality", row);
    add(list, "Quality", toggle("Item stitching", GlobalOptions.animationEnabled(dev.cbui.render.ItemStitching.KEY), true, "Closes the tiny see-through lines between the pixels of held and dropped items"));
    add(list, "Quality", choice("Clear glass", GlobalOptions.clearGlass, new String[] {"Off", "Regular", "All"}, 0, "Glass is not drawn, frame included, so you see straight through it. Regular: normal glass and panes. All: stained glass too"));
    if (PACK_ROWS) {
      add(list, "Quality", toggle("Better grass", GlobalOptions.betterGrass, false, "The sides of grass blocks are fully green, like the top. Same speed"));
      for (String[] feature : PACK_FEATURES) add(list, "Quality", toggle(feature[0], !"false".equals(System.getProperty(feature[1])), true, feature[2]));
    } else if (CeraBridge.present()) {
      for (Setting<?> row : CeraBridge.qualityRows()) add(list, "Quality", row);
    }

    add(list, "Details", choice("Clouds", g.clouds, new String[] {"Off", "Fast", "Fancy"}, 2, "Off is fastest"));
    add(list, "Details", slider("Cloud height", GlobalOptions.cloudHeight, 64, 256, 4, "How high the clouds sit. Vanilla is 128"));
    extras(list, "Cloud distance");
    extras(list, "Cloud fog");
    add(list, "Details", choice("Leaves", GlobalOptions.leavesMode, new String[] {"Follow graphics", "Fast", "Fancy"}, 0, "Solid or see-through leaves, separate from Graphics. Fast is much quicker in forests"));
    add(list, "Details", animationRow("rain_snow"));
    extras(list, "Weather distance");
    extras(list, "Sky");
    // the old Smooth Skies card's switches (2026-12-09)
    for (Setting<?> row : dev.cbui.feature.skyhorizon.SkyHorizonModule.videoRows()) add(list, "Details", row);
    add(list, "Details", animationRow("sky_clouds"));
    add(list, "Details", animationRow("stars"));
    add(list, "Details", animationRow("sun_moon"));
    add(list, "Details", animationRow("terrain_fog"));
    add(list, "Details", slider("Fog start", GlobalOptions.fogStart, 0, 100, 5, "How far away distance fog begins, as a percent of your render distance. Vanilla is 75"));
    add(list, "Details", slider("Fog end", GlobalOptions.fogEnd, 25, 200, 5, "Where distance fog becomes solid. Higher pushes it past your render distance. Vanilla is 100"));
    add(list, "Details", animationRow("fluid_fog"));
    add(list, "Details", toggle("Held item names", g.heldItemTooltips, true, "The item name above the hotbar when you switch"));
    add(list, "Details", toggle("Entity shadows", g.entityShadows, true, "The round shadow under players, mobs and items. Off saves a little in crowds"));
    extras(list, "Shadow distance");
    if (PACK_ROWS && AstatineBridge.has(AstatineBridge.SHADOW_DISTANCE))
      add(list, "Details", slider("Shader shadow distance", AstatineBridge.get(AstatineBridge.SHADOW_DISTANCE, 32), 0, 32, 1, "How far the shadows of a shader pack reach, in chunks. Lower is faster. 0 turns them off. Some packs set their own distance. Only with a shader pack on"));
    add(list, "Details", toggle("Vignette", GlobalOptions.vignette && ArgentumExtrasBridge.on("vignette"), true, "The dark edges of the screen on Fancy graphics"));
    extras(list, "Leashes");
    extras(list, "Portal distortion");

    for (Setting<?> row : ArgentumEngineBridge.rows()) add(list, "Engine", row);

    if (PACK_ROWS && AstatineBridge.has(AstatineBridge.CHUNK_THREADS))
      add(list, "Engine", slider("Chunk update threads", AstatineBridge.get(AstatineBridge.CHUNK_THREADS, 0), 0, AstatineBridge.maxChunkThreads(), 1, "How many threads build chunks. More loads chunks faster but leaves less for everything else. 0 (Auto): half your processor cores, at most 8"));

    for (String key : ANIMATION_KEYS) add(list, "Animations", animationRow(key));
    for (EnumParticleTypes type : EnumParticleTypes.values())
      add(list, "Particle types", toggle(particleName(type), GlobalOptions.animationEnabled(AnimationOptions.particleKey(type)), true, particleTip(type)));

    add(list, "Other", toggle("Fullscreen", mc.isFullScreen(), false, "Exclusive fullscreen, also F11. While Borderless fullscreen is on, this switch and F11 move between the borderless window and a normal window instead"));
    add(list, "Other", toggle("Borderless fullscreen", GlobalOptions.borderless, false, "A window without a frame that covers the whole screen. Alt-tab and other windows keep working and the screen does not flicker when you switch"));
    if (Resolution.supported()) {
      String[] sizes = Resolution.choices();
      add(list, "Other", choice("Resolution", Resolution.index(sizes), sizes, 0, "Native is your monitor's own. A stretched size (like 1440x1080 stretched) draws the game at that size and stretches it over the whole window, in every window mode. Other sizes: in fullscreen the monitor switches to it; in borderless the game is drawn at it and stretched over the screen"));
    }
    add(list, "Other", toggle("Advanced tooltips", g.advancedItemTooltips, false, "Item tooltips also show the item id and durability (F3+H)"));
    extras(list, "Steady F3");
    extras(list, "F3 refresh");
    extras(list, "F3 scale");
    return list;
  }

  /** True when the row belongs to this tab's list of per-effect switches. Applies it if so. */
  static boolean applyAnimation(Setting<?> s) {
    String[] keys = AnimationOptions.OTHER_KEYS, names = AnimationOptions.OTHER_NAMES;
    for (int i = 0; i < names.length; i++) {
      if (names[i].equals(s.name())) {
        GlobalOptions.animationEnabled(keys[i], (Boolean) s.get());
        ArgentumExtrasBridge.set(keys[i], (Boolean) s.get());
        return true;
      }
    }
    return false;
  }

  /** True when the row switches one particle type. Applies it if so. */
  static boolean applyParticle(Setting<?> s) {
    if (!(s instanceof Setting.Toggle) || !"Particle types".equals(s.group())) return false;
    for (EnumParticleTypes type : EnumParticleTypes.values()) {
      if (particleName(type).equals(s.name())) {
        GlobalOptions.animationEnabled(AnimationOptions.particleKey(type), (Boolean) s.get());
        return true;
      }
    }
    return false;
  }

  /**
   * Plain names and one-line tips for the per-type particle rows, by particle type (lower case). Only the row text: the switch
   * is saved under {@link AnimationOptions#particleKey}, so renaming a row keeps every saved setting.
   */
  private static final String[][] PARTICLE_TEXT = {
      {"explosion_normal", "Smoke puffs", "The white puffs when a mob dies and around small explosions"},
      {"explosion_large", "Explosions", "The grey balls of an explosion"},
      {"explosion_huge", "Big explosions", "The big burst of a TNT or creeper explosion"},
      {"fireworks_spark", "Firework sparks", "The sparks and trails of fireworks"},
      {"water_bubble", "Bubbles", "Air bubbles under water"},
      {"water_splash", "Water splashes", "Splashes when something falls into water or swims"},
      {"water_wake", "Boat wake", "The ripples behind boats and around a fishing bobber when a fish comes"},
      {"suspended", "Underwater dust", "Tiny specks floating in water"},
      {"suspended_depth", "Void fog", "Dark specks near bedrock. Void particles on the Animations page also hides them"},
      {"crit", "Crits", "The stars of a critical hit"},
      {"crit_magic", "Enchanted hits", "The blue stars of a hit with an enchanted weapon"},
      {"smoke_normal", "Smoke", "Smoke from torches, fire, furnaces and spawners"},
      {"smoke_large", "Thick smoke", "Big smoke from fire, lava and burning mobs"},
      {"spell", "Splash potions", "The swirls where a splash potion lands"},
      {"spell_instant", "Instant potions", "The sparkles of instant health and damage potions"},
      {"spell_mob", "Potion effects", "The coloured swirls around players and mobs with a potion effect"},
      {"spell_mob_ambient", "Beacon effects", "The faint swirls of effects from a beacon"},
      {"spell_witch", "Witch magic", "The purple sparkles around a witch"},
      {"drip_water", "Water drips", "Drops falling from the ceiling under water"},
      {"drip_lava", "Lava drips", "Drops falling from the ceiling under lava"},
      {"villager_angry", "Angry villagers", "The storm clouds over an angry villager"},
      {"villager_happy", "Happy villagers", "The green sparkles of trading, bone meal and breeding"},
      {"town_aura", "Mycelium specks", "The specks rising from mycelium"},
      {"note", "Music notes", "The notes over a playing note block"},
      {"portal", "Portal particles", "The purple specks of portals, endermen and ender pearls"},
      {"enchantment_table", "Enchanting letters", "The letters flying from bookshelves into an enchanting table"},
      {"flame", "Flames", "The flames of torches, fire, furnaces and spawners"},
      {"lava", "Lava pops", "The sparks that jump out of lava"},
      {"footstep", "Footsteps", "Footprints left on the ground"},
      {"cloud", "Cloud puffs", "Small white puffs of cloud"},
      {"redstone", "Redstone sparks", "The red specks of powered redstone. Redstone dust on the Animations page also hides them"},
      {"snowball", "Snowball hits", "The bits of snow where a snowball lands"},
      {"snow_shovel", "Snow puffs", "Small puffs of snow"},
      {"slime", "Slime", "The splats of a landing slime and of thrown slimeballs"},
      {"heart", "Hearts", "The hearts of breeding and tamed animals"},
      {"barrier", "Barrier icons", "The barrier sign shown while you hold a barrier block"},
      {"item_crack", "Item bits", "The bits of an item that breaks or is eaten, and of thrown eggs"},
      {"block_crack", "Block bits", "The bits of a block being broken, and the ground under your feet when you sprint or land"},
      {"block_dust", "Block dust", "The dust of the ground when a player or mob lands from a fall"},
      {"water_drop", "Rain drops", "The drops where rain hits the ground"},
      {"item_take", "Item pickup", "Items flying to whoever picks them up"},
      {"mob_appearance", "Elder guardian face", "The elder guardian face that appears on the screen"},
  };

  private static String[] particleText(EnumParticleTypes type) {
    String id = type.name().toLowerCase(java.util.Locale.ROOT);
    for (String[] text : PARTICLE_TEXT) if (text[0].equals(id)) return text;
    return null;
  }

  /** The row name of a particle type; a type without a plain name keeps its readable enum name. */
  static String particleName(EnumParticleTypes type) {
    String[] text = particleText(type);
    return text != null ? text[1] : AnimationOptions.readable(type);
  }

  private static String particleTip(EnumParticleTypes type) {
    String[] text = particleText(type);
    return text != null ? text[2] : "Turn off to stop this particle from appearing";
  }

  /** True when the row is one of the Vulkan renderer's own options. Applies it if so (both are read live). */
  static boolean applyAstatine(Setting<?> s) {
    if (!PACK_ROWS) return false;
    String field = s.name().equals("Shader shadow distance") ? AstatineBridge.SHADOW_DISTANCE
        : s.name().equals("Chunk update threads") ? AstatineBridge.CHUNK_THREADS : null;
    if (field == null) return false;
    AstatineBridge.set(field, Math.round((Float) s.get()));
    return true;
  }

  /** The Borderless fullscreen row: the same switch as before in the luka menu, saved with luka's options. */
  static void applyBorderless(boolean on) {
    GlobalOptions.borderless = on;
    Borderless.apply(on);
  }

  /** True when the row is a resource pack feature. It takes effect at the next resource reload, which the caller schedules. */
  static boolean applyPackFeature(Setting<?> s) {
    if (!PACK_ROWS) return false;
    for (String[] feature : PACK_FEATURES) {
      if (feature[0].equals(s.name())) {
        boolean on = (Boolean) s.get();
        System.setProperty(feature[1], on ? "true" : "false");
        GlobalOptions.packFeatures.put(feature[1], on);
        return true;
      }
    }
    return false;
  }

  /** Cera's rows (Normal renderer): true when the row was one of them. */
  static boolean applyCera(Setting<?> s) {
    return CeraBridge.apply(s);
  }

  /** Argentum's engine rows (Normal renderer): 0 when the row is not one of them, 1 when applied, 2 when applied and the world must be rebuilt. */
  static int applyEngine(Setting<?> s) {
    return ArgentumEngineBridge.apply(s);
  }

  /** The level is read when the block textures are next built, which the caller schedules. */
  static void applyAnisotropy(int level) {
    GlobalOptions.anisotropy = level;
    System.setProperty("luka.anisotropy", Integer.toString(level));
  }

  static void applyFxaa(boolean on) {
    GlobalOptions.fxaa = on;
    System.setProperty("luka.fxaa", on ? "true" : "false");
    ArgentumExtrasBridge.set("fxaa", on);
  }

  static void applyVignette(boolean on) {
    GlobalOptions.vignette = on;
    ArgentumExtrasBridge.set("vignette", on);
  }

  /** Saves the renderer mods' own settings. Returns 1 when the world must be rebuilt, 2 when the resources must be reloaded now. */
  static int saveRendererSettings() {
    ArgentumExtrasBridge.save();
    AstatineBridge.save();
    int engine = ArgentumEngineBridge.save();
    int cera = CeraBridge.save();
    return Math.max(engine, cera);
  }

  /** Once the game is up: the sky, colour and texture code read these at resource load, which ran before the settings were known. */
  public static void startup() {
    FpsLimit.install();
    OptionSteps.install();
    LowLatency.load();
    dev.cbui.render.WeakGpu.log();
    OptimalPreset.firstLaunch();
    holdParticleLevel();
    Migrations.run();
    // Argentum's screen is gone: Argentum Extras switches that luka also has are held neutral so luka's settings decide alone
    if (ArgentumExtrasBridge.neutralize() && dev.cbui.Cbui.config() != null && dev.cbui.Cbui.hud() != null)
      dev.cbui.Cbui.config().save(dev.cbui.Cbui.hud());
    ArgentumEngineBridge.holdEntityCullingOff();
    ArgentumEngineBridge.guardTranslatedDriver(dev.cbui.render.WeakGpu.currentName());
    System.setProperty("luka.fxaa", GlobalOptions.fxaa ? "true" : "false");
    boolean anyOff = GlobalOptions.anisotropy > 1;
    if (anyOff) System.setProperty("luka.anisotropy", Integer.toString(GlobalOptions.anisotropy));
    for (java.util.Map.Entry<String, Boolean> e : GlobalOptions.packFeatures.entrySet()) {
      System.setProperty(e.getKey(), e.getValue() ? "true" : "false");
      anyOff |= !e.getValue();
    }
    if (anyOff && PACK_ROWS) Minecraft.getMinecraft().scheduleResourcesRefresh();
  }

  /**
   * Vanilla's particle level (All / Decreased / Minimal) has no row any more: it is held at All, so the per-type switches on
   * the Animations page are the only control (Minimal would also hide the crits those switches keep).
   */
  static void holdParticleLevel() {
    GameSettings g = Minecraft.getMinecraft().gameSettings;
    if (g != null && g.particleSetting != 0) {
      g.particleSetting = 0;
      g.saveOptions();
    }
  }

  private static Setting<?> animationRow(String key) {
    String[] keys = AnimationOptions.OTHER_KEYS, names = AnimationOptions.OTHER_NAMES;
    for (int i = 0; i < keys.length; i++) {
      if (keys[i].equals(key)) return toggle(names[i], GlobalOptions.animationEnabled(key) && ArgentumExtrasBridge.on(key), true, "Turn off to skip this effect");
    }
    throw new IllegalArgumentException(key);
  }

  /** An Argentum Extras row (Normal renderer only); its page is the group of the rows around it. */
  private static void extras(List<Setting<?>> list, String name) {
    Setting<?> row = ArgentumExtrasBridge.settingRow(name);
    if (row != null) add(list, list.get(list.size() - 1).group(), row);
  }

  /** True when the row is one of Argentum Extras' own switches. Applies it if so. */
  static boolean applyExtras(Setting<?> s) {
    return ArgentumExtrasBridge.applyRow(s);
  }

  private static void add(List<Setting<?>> list, String group, Setting<?> s) {
    s.setGroup(group);
    list.add(s);
  }

  static Setting.Slider slider(String name, float v, float min, float max, float step, String tip) {
    return new Setting.Slider(name, v, min, max, step, tip);
  }

  static Setting.Toggle toggle(String name, boolean v, boolean def, String tip) {
    Setting.Toggle t = new Setting.Toggle(name, def, tip);
    t.set(v);
    return t;
  }

  /**
   * Auto and every size this window has room for (the game needs 320 x 240 GUI units), so a 1440p window goes to 6x and a 4K
   * one to 9x. The place in the list is the number the game saves. A saved size too big for the window stays in the list.
   */
  private static Setting.Choice guiScale(Minecraft mc) {
    int now = Math.max(0, Math.min(32, mc.gameSettings.guiScale));
    int most = Math.max(Math.max(3, now), Math.min(mc.displayWidth / 320, mc.displayHeight / 240));
    String[] names = new String[most + 1];
    names[0] = "Auto";
    names[1] = "Small";
    names[2] = "Normal";
    names[3] = "Large";
    for (int i = 4; i <= most; i++) names[i] = i + "x";
    return choice("GUI scale", now, names, 0, "Size of menus and the hotbar. Small is 1x, Normal 2x, Large 3x. A bigger window has more sizes, up to 9x at 4K. Right click goes back one");
  }

  static Setting.Choice choice(String name, int index, String[] names, int def, String tip) {
    Setting.Choice c = Setting.tip(new Setting.Choice(name, names[def], names), tip);
    c.set(names[Math.max(0, Math.min(names.length - 1, index))]);
    return c;
  }
}
