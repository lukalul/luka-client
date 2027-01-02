package dev.cbui.feature;

import dev.cbui.hud.AbstractHudModule;
import dev.cbui.feature.betterhurtcam.BetterHurtCamModule;
import dev.cbui.feature.viewangle.ViewAngleModule;
import dev.cbui.feature.lookaround.LookAroundModule;
import java.util.ArrayList;
import java.util.List;

/** Every ported feature module, created once and registered with the HUD manager. Mixins look their module up here. */
public final class Features {
  private static final List<AbstractHudModule> ALL = new ArrayList<>();
  /** The box that can be used while the chat is open, null without Now Playing. */
  public static ChatBox chatBox;

  /** A module that pushes its values somewhere else (another mod's settings) and needs to run every tick, even while switched off. */
  public interface Synced {
    void sync();
  }

  private Features() {}

  /** Called every client tick. */
  public static void syncAll() {
    // hcfopt and bakeplus follow Video Settings > Performance (not a module: works whether or not any card is on)
    try { dev.cbui.config.SiblingLimits.sync(); } catch (Throwable ignored) { /* reported inside */ }
    dev.cbui.feature.buildguides.GuidePass.tick();
    dev.cbui.feature.teambase.LiveUpdates.tick(); // before the cards: it may put others in their place
    ToggleKey.tickAll(); // the Chat / Scoreboard hide keys, also while those cards are off
    for (int i = 0, n = ALL.size(); i < n; i++) {
      AbstractHudModule m = ALL.get(i);
      if (m instanceof Synced) {
        try { ((Synced) m).sync(); } catch (Throwable ignored) { /* a module's own guard reports */ }
      }
    }
  }

  /** Creates all feature modules (called once by the HUD manager). A feature that fails to construct is skipped, not fatal. */
  public static synchronized List<AbstractHudModule> create() {
    if (!ALL.isEmpty()) return ALL;
    add(new dev.cbui.feature.saturation.SaturationModule());
    add(new LookAroundModule());
    add(new dev.cbui.feature.emotes.EmotesModule());
    add(new ViewAngleModule());
    add(new dev.cbui.feature.hotbarwheel.HotbarWheelModule());
    // one Camera card: Shake Tweaks' module shows BetterHurtCam's rows; BetterHurtCam has no card of its own (2026-12-02)
    BetterHurtCamModule hurtCam = new BetterHurtCamModule();
    add(hurtCam);
    add(new dev.cbui.feature.steadycam.SteadyCamModule(hurtCam));
    add(new dev.cbui.feature.hurttint.HurtTintModule());
    add(new dev.cbui.feature.skyhorizon.SkyHorizonModule());
    add(new dev.cbui.feature.skyshader.SkyShaderModule());
    add(new dev.cbui.feature.worldfx.WorldEffectsModule());
    add(new dev.cbui.feature.viewoverlays.ViewOverlaysModule());
    add(new dev.cbui.feature.particles.ParticlesModule());
    add(new dev.cbui.feature.grounditems.GroundItemsModule());
    add(new dev.cbui.feature.itemphysics.ItemPhysicsModule());
    add(new dev.cbui.feature.helditem.HeldItemModule());
    add(new dev.cbui.feature.inspect.InspectModule());
    add(new dev.cbui.feature.leveldigits.LevelDigitsModule());
    add(new dev.cbui.feature.blockoverlay.BlockOverlayModule());
    add(new dev.cbui.feature.borders.BlockBordersModule());
    add(new dev.cbui.feature.breakprogress.BreakProgressModule());
    add(new dev.cbui.feature.buildguides.BuildGuidesModule());
    add(new dev.cbui.feature.skyclock.SkyClockModule());
    add(new dev.cbui.feature.mousesens.MouseSensitivityModule());
    add(new dev.cbui.feature.customweather.CustomWeatherModule());
    add(new dev.cbui.feature.fogcontrol.FogControlModule());
    add(new dev.cbui.feature.soundmixer.SoundMixerModule());
    add(new dev.cbui.feature.soundmixer.SoundsModule());
    add(new dev.cbui.feature.fusetimer.FuseTimerModule());
    add(new dev.cbui.feature.labels.LabelsModule());
    add(new dev.cbui.feature.hitboxes.HitboxesModule());
    add(new dev.cbui.feature.crosshair.CrosshairModule());
    add(new dev.cbui.feature.packmaker.PackMakerModule());
    add(new dev.cbui.feature.schematics.SchematicsModule());
    add(new dev.cbui.feature.schematics.BuildGuideModule());
    if (dev.cbui.feature.teambase.TeamBaseModule.there()) { // a jar of its own
      add(new dev.cbui.feature.teambase.TeamBaseModule());
      add(new dev.cbui.feature.teambase.ChatGamesModule());
    }
    if (dev.cbui.feature.teambase.LiveUpdates.there()) add(new dev.cbui.feature.teambase.LiveUpdatesModule());
    add(new dev.cbui.feature.oldanimations.OldAnimationsModule());
    add(new dev.cbui.feature.enchantglint.EnchantGlintModule());
    add(new dev.cbui.feature.rawinput.RawInputModule());
    add(new dev.cbui.feature.shotchat.ShotChatModule());
    add(new dev.cbui.feature.crashguard.CrashGuardModule());
    add(new dev.cbui.feature.staff.StaffModeModule());
    add(new dev.cbui.feature.serverfeatures.ServerFeaturesModule());
    dev.cbui.feature.bridge.BridgeFeatures.addAll(ALL);
    add(new dev.cbui.feature.leaveguard.LeaveGuardModule());
    add(new dev.cbui.feature.centerinventory.CenterInventoryModule());
    add(new dev.cbui.feature.containers.ContainersModule());
    add(new dev.cbui.feature.zoom.ZoomModule());
    add(new dev.cbui.feature.autoreconnect.AutoReconnectModule());
    add(new dev.cbui.feature.profiler.FpsProfilerModule());
    add(new dev.cbui.feature.fullbright.FullbrightModule());
    add(new dev.cbui.feature.chat.ChatModule());
    add(new dev.cbui.feature.chatmacros.ChatMacrosModule());
    add(new dev.cbui.feature.instantreplay.InstantReplayModule());
    add(new dev.cbui.feature.nickhider.NickHiderModule());
    add(new dev.cbui.feature.tablist.TabListModule());
    if (dev.cbui.Release.SOCIAL) add(new dev.cbui.feature.online.LukaOnlineModule());
    add(new dev.cbui.feature.cheatwatch.CheatWatchModule());
    add(new dev.cbui.feature.clienttags.ClientTagsModule());
    if (dev.cbui.Release.SOCIAL) add(new dev.cbui.feature.pings.TeamPingsModule());
    add(new dev.cbui.feature.hideblocks.HideBlocksModule());
    if (!dev.cbui.feature.discord.DiscordStatusModule.APP_ID.isEmpty()) add(new dev.cbui.feature.discord.DiscordStatusModule());
    add(new dev.cbui.feature.snaptap.SnapTapModule());
    add(new dev.cbui.feature.snaplook.SnapLookModule());
    add(new dev.cbui.feature.renderscale.RenderScaleModule());
    add(new dev.cbui.feature.colourcorrection.ColourCorrectionModule());
    add(new dev.cbui.feature.screentweaks.ScreenTweaksModule());
    try { // Hypixel Utilities card plus its HUD boxes (only active on Hypixel)
      add(new dev.cbui.feature.hypixel.HypixelModule());
      add(new dev.cbui.feature.hypixel.BedWarsHudModule());
      add(new dev.cbui.feature.hypixel.BuildHeightModule());
      add(new dev.cbui.feature.hypixel.SessionStatsModule());
      add(new dev.cbui.feature.hypixel.HypixelNoticesModule());
    } catch (Throwable error) { dev.cbui.Cbui.reportOnce("hypixel modules", error); }
    try { // a jar of its own, which players can leave out
      AbstractHudModule box = (AbstractHudModule) Class.forName("dev.cbui.feature.nowplaying.NowPlayingModule").getConstructor().newInstance();
      add(box);
      chatBox = (ChatBox) box;
    } catch (ClassNotFoundException leftOut) {
      // no Now Playing
    } catch (Throwable error) { dev.cbui.Cbui.reportOnce("now playing", error); }
    add(new dev.cbui.feature.kills.SessionModule());
    add(new dev.cbui.feature.kills.KillEffectsModule());
    add(new dev.cbui.hud.module.TechniquesModule());
    // Render Tweaks' rows sit on the Overlay Tweaks card (2026-12-09)
    try {
      dev.cbui.feature.worldfx.WorldEffectsModule guest = get(dev.cbui.feature.worldfx.WorldEffectsModule.class);
      dev.cbui.feature.viewoverlays.ViewOverlaysModule host = get(dev.cbui.feature.viewoverlays.ViewOverlaysModule.class);
      if (guest != null && host != null) for (dev.cbui.hud.Setting<?> row : guest.hostRows()) { row.markAdvanced(); host.adopt(row); }
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("merge render tweaks", error);
    }
    try {
      dev.cbui.feature.ambiance.AmbianceModule all = new dev.cbui.feature.ambiance.AmbianceModule();
      all.host(get(dev.cbui.feature.skyclock.SkyClockModule.class), get(dev.cbui.feature.customweather.CustomWeatherModule.class),
          get(dev.cbui.feature.fogcontrol.FogControlModule.class));
      add(all);
    } catch (Throwable error) {
      dev.cbui.Cbui.reportOnce("ambiance card", error);
    }
    // FEATURES-REGISTER (one line per feature, added during integration): add(new LookAroundModule());
    try { dev.cbui.feature.bridge.BridgeFeatures.merge(ALL); } catch (Throwable error) { dev.cbui.Cbui.reportOnce("merge nametag cards", error); }
    LOOKUP.clear();
    created = true;
    return ALL;
  }

  @SuppressWarnings("unused")
  private static void add(AbstractHudModule module) {
    ALL.add(module);
  }

  /** Answers of {@link #get}: a lookup runs from render and world hooks many times a frame, so it is a lock-free map read, not a scan. */
  private static final java.util.concurrent.ConcurrentHashMap<Class<?>, Object> LOOKUP = new java.util.concurrent.ConcurrentHashMap<Class<?>, Object>();
  private static final Object MISSING = new Object();
  private static volatile boolean created;

  /** The module of this class, or null when it is not registered. */
  @SuppressWarnings("unchecked")
  public static <T extends AbstractHudModule> T get(Class<T> type) {
    Object hit = LOOKUP.get(type);
    if (hit != null) return hit == MISSING ? null : (T) hit;
    return scan(type);
  }

  @SuppressWarnings("unchecked")
  private static synchronized <T extends AbstractHudModule> T scan(Class<T> type) {
    for (AbstractHudModule m : ALL) {
      if (type.isInstance(m)) {
        LOOKUP.put(type, m);
        return (T) m;
      }
    }
    if (created) LOOKUP.put(type, MISSING); // nothing will be added any more, so "not there" is final
    return null;
  }

  /** True when the module exists and is switched on. Safe to call from any mixin. */
  public static boolean on(Class<? extends AbstractHudModule> type) {
    AbstractHudModule m = get(type);
    return m != null && m.enabled();
  }
}
