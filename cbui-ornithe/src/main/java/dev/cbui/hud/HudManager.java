package dev.cbui.hud;

import dev.cbui.Cbui;
import dev.cbui.hud.module.*;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import org.lwjgl.input.Mouse;

/** Owns the CBUI modules and draws them (each module is placed by its own anchor + offset). */
public final class HudManager {
  private static volatile float partialTicks;
  private final Minecraft mc = Minecraft.getMinecraft();
  private final List<AbstractHudModule> modules = new ArrayList<>();
  private final Map<AbstractHudModule, HudElement> nativeElements = new IdentityHashMap<>();
  private boolean leftDown, editorOpen;
  /** Timing of the HUD pass (CPU time spent issuing it), logged every 600 frames when config/cbui-hudprofile exists. */
  private final boolean profile = new java.io.File(Minecraft.getMinecraft().mcDataDir, "config/cbui-hudprofile").exists();
  private long guiStart, guiNanos;
  private long profileNanos;
  private int profileFrames, profileDrawn;

  public HudManager() {
    // Direction, Resource packs, Memory and Server address boxes were removed 2026-12-09 (Coordinates shows the facing)
    modules.add(new KeystrokesModule()); modules.add(new MouseMovementModule()); modules.add(new CpsModule()); modules.add(new FpsModule()); modules.add(new CoordinatesModule());
    modules.add(new ArmourModule()); modules.add(new PotionModule()); modules.add(new ToggleSprintModule()); modules.add(new PotionCounterModule()); modules.add(new ItemCounterModule()); modules.add(new PingModule()); modules.add(new TpsModule()); modules.add(new ClockModule()); modules.add(new InputLatencyModule()); modules.add(new ComboModule()); modules.add(new ReachModule()); modules.add(new JumpResetModule()); modules.add(new ScoreboardModule()); modules.add(new BossBarModule()); modules.add(new TitlesModule()); modules.add(new dev.cbui.feature.chat.ChatPlaceModule()); modules.add(new GuiBlurModule()); modules.add(new AlertsModule());
    modules.add(new PaperDollModule()); modules.add(new SpeedModule()); modules.add(new StopwatchModule()); modules.add(new InventoryModule());
    try { modules.addAll(dev.cbui.feature.Features.create()); } catch (Throwable error) { Cbui.reportOnce("feature modules", error); }
    // the block being broken, for Block Break Progress and replays (InputTrack)
    dev.cbui.input.InputTrack.setBreakSource(out -> {
      net.minecraft.client.multiplayer.PlayerControllerMP pc = Minecraft.getMinecraft().playerController;
      dev.cbui.mixin.BreakProgressControllerAccessor a = (dev.cbui.mixin.BreakProgressControllerAccessor) pc;
      if (pc == null || !a.cbui$breaking() || a.cbui$breakPos() == null) { out[3] = -1; return; }
      net.minecraft.util.BlockPos pos = a.cbui$breakPos();
      out[0] = pos.getX();
      out[1] = pos.getY();
      out[2] = pos.getZ();
      out[3] = a.cbui$breakProgress();
    });
    try { dev.cbui.feature.bridge.BridgeFeatures.mergeHud(modules); } catch (Throwable error) { Cbui.reportOnce("merge HUD cards", error); }
  }

  /** One left click in the world: counted for the CPS box and keystrokes (right clicks: CpsKeyBindingMixin). */
  public void leftClick() {
    CpsCounter.LEFT.click(System.currentTimeMillis());
    dev.cbui.input.InputTrack.click(false);
  }

  private static final int MAX_ERRORS = 5;
  private static final long REST_MS = 10_000L;
  /** Cards that threw: {errors, when}. One rests ten seconds after an error and until the next start after five; its
   *  switch stays as the player set it (it used to be switched off, and saved that way, after one error). */
  private java.util.Map<AbstractHudModule, long[]> errors;

  private void failed(AbstractHudModule module) {
    if (errors == null) errors = new java.util.IdentityHashMap<>();
    long[] e = errors.computeIfAbsent(module, m -> new long[2]);
    e[0]++;
    e[1] = System.currentTimeMillis();
  }

  private boolean resting(AbstractHudModule module) {
    if (errors == null) return false;
    long[] e = errors.get(module);
    return e != null && (e[0] >= MAX_ERRORS || System.currentTimeMillis() - e[1] < REST_MS);
  }

  public void tick() {
    findHolds();
    for (int i = 0, n = modules.size(); i < n; i++) {
      AbstractHudModule module = modules.get(i);
      if (module.enabled() && !resting(module))
        try { module.tick(); }
        catch (Throwable error) { failed(module); Cbui.reportOnce("module tick: " + module.name(), error); }
    }
    dev.cbui.gui.onyx.PausePanel.tick();
    try { dev.cbui.feature.chat.ChatPlaceModule.endTick(); }
    catch (Throwable error) { Cbui.reportOnce("chat place", error); }
    try { dev.cbui.config.ServerProfiles.tick(); }
    catch (Throwable error) { Cbui.reportOnce("server profiles", error); }
    try { dev.cbui.hud.module.SprintKey.endTick(net.minecraft.client.Minecraft.getMinecraft()); }
    catch (Throwable error) { Cbui.reportOnce("sprint key", error); }
  }

  /** Start of vanilla's in-game GUI pass (only timed when profiling). */
  public void guiBegin() { if (profile) guiStart = System.nanoTime(); }

  /** End of vanilla's GUI pass, just before CBUI draws its own HUD. */
  public void guiEnd() { if (profile && guiStart != 0L) { guiNanos += System.nanoTime() - guiStart; guiStart = 0L; } }

  public void render(float partialTicks) { render(partialTicks, false); }

  public void render(float partialTicks, boolean editor) {
    HudManager.partialTicks = partialTicks;
    if (!editor) updateHolds();
    // the HUD editor draws its own preview of every box: the live HUD underneath would ghost through it
    if (editorOpen && !editor) return;
    if (mc.gameSettings.showDebugInfo && !editor) return;
    if (!editor && dev.cbui.gui.onyx.GameSkin.hidesHud(mc.currentScreen)) return;
    if (!editor && HudCache.active()) {
      HudCache.draw(new Runnable() {
        @Override public void run() { paintModules(HudManager.partialTicks, false); }
      });
      return;
    }
    paintModules(partialTicks, editor);
  }

  private void paintModules(float partialTicks, boolean editor) {
    long started = profile ? System.nanoTime() : 0L;
    int drawn = 0;
    boolean costs = !editor && HudCosts.begin();
    ScaledResolution resolution = null;
    for (int i = 0, n = modules.size(); i < n; i++) {
      AbstractHudModule module = modules.get(i);
      if ((editor || module.enabled()) && module.hasHud() && !resting(module))
        try {
          if (resolution == null) resolution = new ScaledResolution(mc);
          long from = costs ? System.nanoTime() : 0;
          module.render(resolution, partialTicks, editor);
          if (costs) HudCosts.add(module, System.nanoTime() - from);
          if (!editor) HudCache.mark(module.bounds(resolution), resolution);
          drawn++;
        }
        catch (Throwable error) { failed(module); Cbui.reportOnce("module render: " + module.name(), error); }
    }
    if (profile && !editor) {
      profileNanos += System.nanoTime() - started;
      profileDrawn += drawn;
      if (++profileFrames >= 600) {
        try {
          String line = String.format(java.util.Locale.ROOT, "HUD pass: %.1f us/frame CPU, %.1f modules drawn/frame; vanilla GUI pass: %.1f us/frame (600 frames)%n",
              profileNanos / 600.0 / 1000.0, profileDrawn / 600.0, guiNanos / 600.0 / 1000.0);
          guiNanos = 0L;
          java.nio.file.Files.write(new java.io.File(mc.mcDataDir, "config/cbui-hudprofile.log").toPath(), line.getBytes("UTF-8"),
              java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (Throwable ignored) { }
        profileNanos = 0L; profileDrawn = 0; profileFrames = 0;
      }
    }
  }

  /**
   * Hold-to-show keys: a box with one shows only while the key is down and no screen is open, whatever its saved
   * visibility is. Read every frame so the box follows the key at once; nothing of this is saved.
   */
  private void updateHolds() {
    if (holds.length == 0) return;
    boolean free = mc.currentScreen == null;
    boolean changed = false;
    for (AbstractHudModule m : holds) {
      int code = m.holdKeyCode();
      if (code == 0 && !m.held()) continue;
      if (m.held(code != 0 && m.hudVisible() != (free && dev.cbui.input.Keys.down(code)))) changed = true;
    }
    if (changed) HudCache.dirty = true;
  }

  /** The boxes with a hold key, looked for once a tick: asking every box every frame took 5 % of a fast frame. */
  private AbstractHudModule[] holds = {};

  private void findHolds() {
    int found = 0;
    boolean same = true;
    for (int i = 0, n = modules.size(); i < n; i++) {
      AbstractHudModule m = modules.get(i);
      if (m.holdKeyCode() == 0 && !m.held()) continue;
      same &= found < holds.length && holds[found] == m;
      found++;
    }
    if (same && found == holds.length) return;
    AbstractHudModule[] now = new AbstractHudModule[found];
    found = 0;
    for (AbstractHudModule m : modules) if (m.holdKeyCode() != 0 || m.held()) now[found++] = m;
    holds = now;
  }

  /** Latest frame's partial ticks. */
  public static float partialTicks() { return partialTicks; }

  /** Every box the CBUI HUD editor can move. */
  public List<HudElement> editorElements() {
    List<HudElement> out = new ArrayList<>();
    for (AbstractHudModule module : modules) {
      if (!module.hasHud() || !module.enabled() || home && underButtons(module)) continue;
      HudElement e = nativeElements.get(module);
      if (e == null) nativeElements.put(module, e = new NativeHudElement(module));
      out.add(e);
    }
    return out;
  }

  /** The titles' usual place is under the menu key's buttons: their box is only in the whole editor, unless it was moved. */
  private static boolean underButtons(AbstractHudModule module) {
    return module instanceof TitlesModule && module.anchor() == Anchor.CENTER;
  }

  private static boolean home;

  /** The menu key's screen with its buttons in the middle is open. */
  public static void home(boolean open) { home = open; }

  private static boolean editing;

  /** Whether a HUD editor is open and shows samples in place of the real thing. */
  public static boolean editing() { return editing; }

  /** The CBUI HUD editor opened or closed. */
  public void editorOpen(boolean open) {
    if (editorOpen == open) return;
    editing = editorOpen = open;
    HudCache.dirty = true;
  }

  public AbstractHudModule find(String name) { for (AbstractHudModule m : modules) if (m.name().equals(name)) return m; return null; }
  public List<AbstractHudModule> modules() { return Collections.unmodifiableList(modules); }
}
