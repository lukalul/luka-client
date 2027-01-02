package dev.subframe;

import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.gui.GuiScreen;
import com.mojang.authlib.GameProfile;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.GuiDownloadTerrain;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.entity.Entity;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.network.EnumConnectionState;
import net.minecraft.network.EnumPacketDirection;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.server.S38PacketPlayerListItem;
import net.minecraft.util.Timer;
import dev.subframe.mixin.MinecraftAccessor;
import org.lwjgl.opengl.Display;

import java.io.File;
import java.util.Locale;
import java.util.UUID;

/**
 * Plays a recording back on a virtual clock and renders it offline. Each output frame is the average
 * (in linear light, weighted, see BlendPlan) of N subframes spread across the shutter window; the game's real-time loop is
 * frozen, so ticks, packets and the camera are all driven from here.
 */
final class Replay {
    static volatile Replay active;
    /** Whether the clip being watched recorded how far the hand was raised. */
    static volatile boolean handRecorded;
    /** Test helper: a time (ms from the start) for {@link #testState()} to jump to first, or -1. */
    static volatile long testSeekMs = -1;

    /** Test helper: jumps to testSeekMs when set, then tells the viewer's time and the player's sneak state. */
    public static String testState() {
        Replay r = active;
        if (r == null) {
            return "no replay";
        }
        if (testSeekMs >= 0) {
            r.seekRel(testSeekMs * 1_000_000L);
            testSeekMs = -1;
        }
        EntityPlayerSP p = Minecraft.getMinecraft().thePlayer;
        PlayerState s = r.rec.stateAt(r.ticksRun);
        int first = -1, last = -1;
        for (int tk = 0; tk <= r.ticksRun + 400; tk++) {
            PlayerState q = r.rec.stateAt(tk);
            if (q != null && q.sneaking) {
                if (first < 0) first = tk;
                last = tk;
            }
        }
        return "t=" + r.posNs() / 1_000_000L + "ms tick=" + r.ticksRun + " sneak=" + (p != null && p.isSneaking()) + " eye="
            + (p == null ? 0 : p.getEyeHeight()) + " recorded=" + (s != null && s.sneaking) + " sneakTicks=" + first + ".." + last;
    }

    /**
     * While a replay is open the game must not take or let go of the mouse: a jump back re-joins the recorded world, and
     * the game's own grab and release on the way (loading screen closing, viewer screen back) put the pointer in the middle
     * of the window. The viewer is always a screen with a free pointer; the free camera grabs the mouse itself.
     */
    /** True while a render runs here, and always in the background render game. */
    public static boolean keepPauseMenuShut() {
        Replay r = active;
        return r != null && !r.preview || System.getProperty("subframe.renderserver") != null;
    }

    public static boolean holdsPointer() {
        return active != null;
    }

    /**
     * While a replay is open the game's own grab and release of the mouse are skipped (MouseHelperMixin), so a grab
     * left from play or from the free camera would keep the pointer hidden in the viewer, its menus and after leaving.
     * Every frame: the mouse stays taken only while the free camera steers on the viewer's own screen.
     */
    static void keepPointerVisible() {
        if (!org.lwjgl.input.Mouse.isCreated() || !org.lwjgl.input.Mouse.isGrabbed()) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        Replay r = active;
        if (r != null && Freecam.on() && !Freecam.cursorFree() && mc.currentScreen != null && mc.currentScreen == r.screen) {
            return;
        }
        if (r == null && mc.currentScreen == null && mc.theWorld != null) {
            return;
        }
        Freecam.freeCursor();
        org.lwjgl.input.Mouse.setGrabbed(false);
        mc.inGameHasFocus = false;
    }
    /** Set when a replay was started from the manager screen, so closing it goes back there. */
    static boolean returnToManager;

    /** Ticks before the first recorded frame that are replayed one by one. */
    private static final int PREROLL_TICKS = 100;
    /** A jump forward longer than this (ticks) applies the packets at once instead of running every tick. */
    private static final int FAST_JUMP_TICKS = 200;
    /** The viewer runs only this many ticks before the moment it opens at (entities glide into place in about 3). */
    private static final int PREVIEW_PREROLL_TICKS = 20;
    /** The world is being swapped for the replay's (unload, join): no loading screen and no forced garbage collection. */
    static volatile boolean loadingWorld;

    private static final String[] TIMER_FIELD = {"timer", "field_71428_T"};

    private final Minecraft mc = Minecraft.getMinecraft();
    private final Recording rec;
    private final File outFile;
    private int outFps, subframes;
    private double shutter;
    /** Blended renders: which subframes each frame averages and their weights (weighting and intensity). */
    private BlendPlan plan;
    /** Next grid moment to draw, and whether the accumulators hold the frames after the last written one. */
    private long nextGrid;
    private boolean blendCarried;
    private double frameDur; // nanoseconds of recorded time per output frame

    // viewer: plays in real time with one subframe per displayed frame, so settings can be changed while watching
    private boolean preview;
    /** The viewer looked whether this recording has a picture for the replay list yet. */
    private boolean coverAsked;
    private long coverFrom;
    private boolean paused;
    private double tCur;
    private long lastReal;

    private EmbeddedChannel channel;
    private NetworkManager net;
    private NetHandlerPlayClient handler;
    private Timer savedTimer;
    private ReplayScreen screen;
    private ChunkWait chunks;

    // render log (render mode only)
    private FileLog rlog;
    private int fTicks, fSettle, fPackets, identicalRun, tickFailures;
    private long prevHash = Long.MIN_VALUE, nsTicks, nsRender, nsWrite, lastProgressNs;
    private long lastProgressFrame;
    private long sumFrameNs, sumRenderNs, sumWriteNs, sumTicksNs, sumWaitNs;
    private int outW, outH;
    private boolean windowWarned;
    private int entryFbo;
    private int pendingErrors;
    private String encoderUsed = "(none)";
    private boolean waitingForWindow;
    private int windowStableFrames;
    private long windowHiddenSince;
    private Accumulator acc;
    /** Shrinks supersampled frames to the video size before they are written (null at render scale 1). */
    private Downscaler downscaler;
    private FrameSink sink;
    /** Why the video cannot be written any more: the render ends at the next frame. */
    private String writeFailure;

    private boolean overrodeSettings;
    private float savedFov, savedBob;
    private int savedRenderDistance, savedFramerate;
    /** The window title before the replay ("Minecraft 1.8.9 - luka"), put back when it ends. */
    private String savedTitle;
    /** The render has its own size (not the window's): the game's size is set back to the window's when it ends. */
    private boolean customSize;
    private int savedGuiScale;
    private boolean savedHideGui, savedVsync;

    private int packetIdx;
    private int ticksRun;
    private int limbTick = -1;
    private float limbPhase, limbAmount, limbPrevAmount, bodyYaw, prevBodyYaw;
    private volatile long frameIndex;
    private Boolean savedShowGlErrors;
    /** Private off-screen target, used when the game itself draws into the window (no off-screen game framebuffer). */
    private boolean useRt;
    private int rtFbo, rtTex, rtDepth;
    private boolean hiddenLogged;
    /** The game redraws into the window whatever target is bound on some clients, so a minimised window cannot be rendered. */
    private boolean windowDependent;
    private int drawChecks;
    private Boolean savedFboEnable;
    private boolean diagNext = true;
    private Integer savedChunkUpdates;
    private boolean probed;
    private boolean vulkanNoted;
    private int vulkanCompiledAfter = -1;
    private int vulkanTicks = -1, vulkanPackets = -1;
    private boolean vulkanSettled;
    /** -Dsubframe.vulkanTwice=true: every subframe is drawn a second time to see that no terrain is missing, as before. */
    private final boolean VULKAN_TWICE = Boolean.getBoolean("subframe.vulkanTwice");
    private int crosshairFailures;
    /** Test only (-Dsubframe.frameMarker=true): a square coloured by the frame number, to check the readback is current. */
    private static final boolean FRAME_MARKER = Boolean.getBoolean("subframe.frameMarker");
    private int pinnedResizes;
    private int warmup;
    /** When the first video frame was done (for the log's time per frame). */
    private long firstFrameAt;
    private boolean running;
    /** Recording time of the frame being drawn, for the FPS counter (-1 before the first). */
    private volatile long shownT = -1;

    /**
     * The frame rate the player had live at the moment of the recording being shown, or -1 when no replay is shown.
     * Like the game's own counter it changes once a second: it is the count of the last whole recorded second (the
     * first second of the recording shows its own count), not a window that slides with every drawn frame.
     */
    /** Recorded time of the frame being drawn, in milliseconds, or -1 while no replay is showing. */
    /**
     * The shown moment of the replay in milliseconds (recording clock), -1 with no replay open. While paused, ended or
     * jumping (seek, loop) there is no shown moment for a while: the last one stays. Returning -1 there made everything
     * on this clock (enchantment shine, luka's chroma and blinking) switch to the wall clock and back, so it flickered
     * in replays (2026-12-02).
     */
    static long shownMillis() {
        Replay r = active;
        if (r == null) {
            lastShownMillis = -1;
            return -1;
        }
        if (!r.running || r.finished || r.shownT < 0) {
            return lastShownMillis;
        }
        lastShownMillis = r.shownT / 1_000_000L;
        return lastShownMillis;
    }
    private static volatile long lastShownMillis = -1;

    /**
     * The date and time the shown moment was recorded (epoch milliseconds) for luka's Clock box, -1 when unknown. A
     * recording keeps no wall-clock time of its own, but its name does: rec-yyyyMMdd-HHmmss.sfr is named when the take
     * starts, clip-yyyyMMdd-HHmmss.sfr when the clip is saved (its end).
     */
    static long recordedWallMillis() {
        Replay r = active;
        long shown = shownMillis();
        if (r == null || shown < 0) {
            return -1;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(rec|clip)-(\\d{8}-\\d{6})").matcher(r.recFile.getName());
        if (!m.find()) {
            return -1;
        }
        try {
            long named = new java.text.SimpleDateFormat("yyyyMMdd-HHmmss").parse(m.group(2)).getTime();
            long fromStart = shown - r.rec.startTime() / 1_000_000L;
            long toEnd = r.rec.endTime() / 1_000_000L - shown;
            return "rec".equals(m.group(1)) ? named + fromStart : named - toEnd;
        } catch (java.text.ParseException badName) {
            return -1;
        }
    }

    /**
     * The frame rate the player had at the shown moment, for luka's FPS box (-1: no replay open). While the replay is
     * paused, has ended, or jumps (seek, loop) there is no shown moment for a while: the last recorded value stays,
     * instead of -1 for those frames, which made the FPS box jump to the replay's own drawing rate and back (a player
     * saw the HUD "flicker" in replays; 2026-12-02, rig: -1 for ~0.45 s at every loop).
     */
    static int recordedFps() {
        Replay r = active;
        if (r == null) {
            lastRecordedFps = -1;
            return -1;
        }
        if (!r.running || r.finished || r.shownT < 0) {
            return lastRecordedFps;
        }
        long second = 1_000_000_000L;
        long start = r.rec.startTime();
        long boundary = start + Math.max(1, Math.floorDiv(r.shownT - start, second)) * second;
        int fps = r.rec.fpsAt(boundary);
        if (fps >= 0) lastRecordedFps = fps;
        return fps >= 0 ? fps : lastRecordedFps;
    }
    private static volatile int lastRecordedFps = -1;
    private boolean finished;

    private final File recFile;
    private final RenderRange range;
    /** The recording's camera path (see {@link CameraPath}); followed in the viewer while {@link #pathOn}, and in every video when it has two points and they are used. */
    private final CameraPath path;
    private boolean pathOn;
    /** Absolute recording times (ns) of the selected render range; the whole recording when nothing is selected. */
    private long rangeStartT, rangeEndT;
    private double pendingSeekT = -1;
    private boolean loopRange;
    // handing the screen to the client's own menu (Right Shift and similar)
    private boolean menuReleased, clientScreenSeen, menuDrove, menuWasPaused, pendingPaused;
    private long menuReleaseT, menuSavedPos, menuLastTick;
    private final boolean diffMode;
    private FrameDiff diff;
    private java.io.DataInputStream liveIn;
    private byte[][] diffLive;
    private int diffW, diffH;
    private float lastPartial;
    private int particlesMatched, particlesUnmatched, emittersInjected, particlesInjected, particlesInjectFailed;
    private final java.util.TreeMap<String, int[]> particleStats = new java.util.TreeMap<String, int[]>();

    private Replay(Recording rec, File recFile, File outFile, boolean diffMode, boolean preview) {
        this.rec = rec;
        this.recFile = recFile;
        this.range = RenderRange.load(recFile);
        this.path = CameraPath.load(recFile);
        // the editor shows the picture as its video will have it
        this.pathOn = preview && Studio.open && path.used && path.size() >= 2;
        this.diffMode = diffMode;
        this.preview = preview;
        this.staleCloses = findStaleCloses(rec.packets);
        this.outFile = outFile;
        readRenderSettings();
        applyRange();
        this.warmup = preview ? Math.min(SubFrameMod.warmupFrames, 3) : SubFrameMod.warmupFrames;
    }

    /** Output fps, subframes and shutter are read when a render starts, so the viewer menu can change them. */
    private static boolean lukaMotionBlurOn() {
        try {
            return Class.forName("dev.motionblur.MotionBlurSettings").getField("enabled").getBoolean(null);
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean forcedBlend;
    /** A blended render that also has the player's Motion Blur in every subframe. */
    private boolean gameBlur;
    /** Raw high-fps renders: the seconds each rendered frame counts as in luka's own Motion Blur (0 = leave the blur alone). */
    private double blurDt;

    /** True while a blended render has luka's Motion Blur switched off; finish() puts it back. */
    private boolean motionBlurPaused;

    /**
     * luka's Motion Blur on or off for the length of a blended render: the in-mod blending is the blur there, and the live
     * blur would otherwise run on every subframe on wall-clock time (stacked on top, and depending on how fast the PC draws).
     * Only the switch the blur reads is touched, not its saved settings.
     */
    private static void setLukaMotionBlur(boolean on) {
        try {
            Class.forName("dev.motionblur.MotionBlurSettings").getField("enabled").setBoolean(null, on);
            Class.forName("dev.motionblur.BlurRenderer").getMethod("reset").invoke(null);
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("[render] could not switch luka's Motion Blur " + (on ? "back on" : "off") + ": " + t);
        }
    }

    /** Runs the game's own Motion Blur on every frame of an offline render, as if the game ran at the output frame rate. */
    private static void setBlurClock(double dt) {
        try {
            Class<?> r = Class.forName("dev.motionblur.BlurRenderer");
            r.getField("fixedDt").setDouble(null, dt);
            r.getMethod("reset").invoke(null);
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("[render] could not set the Motion Blur clock: " + t);
        }
    }

    private void readRenderSettings() {
        forcedBlend = false;
        blurDt = 0;
        outFps = SubFrameMod.allowedFps(SubFrameMod.outputFps); // Motion blur on: 30 or 60 (SubFrameMod.BLEND_FPS)
        subframes = SubFrameMod.blend ? Math.max(1, SubFrameMod.subframes) : 1;
        // (2026-12-02: up to 60 fps, as subframes are only offered at 30 and 60; above that luka's blur runs per raw frame)
        if (!SubFrameMod.blend && lukaMotionBlurOn() && outFps <= 60) {
            // the live motion blur is a screen effect that cannot run while frames are rendered offline: the same look comes from
            // blending subframes, so a render with luka's Motion Blur on is blended even when "raw high-fps frames" was picked
            subframes = Math.max(8, SubFrameMod.subframes);
            forcedBlend = true;
            SubFrameMod.LOG.info("[render] Motion Blur is on: blending " + subframes + " subframes per frame instead of writing raw frames");
        }
        shutter = BlendPlan.clampIntensity(SubFrameMod.shutter);
        // the player's own Motion Blur is part of what they saw: it runs on every subframe, as if the game had been recorded
        // at that rate, and those frames are averaged. Its trail needs every moment drawn, so the shutter is open all the time
        gameBlur = subframes > 1 && lukaMotionBlurOn() && !Boolean.getBoolean("subframe.noGameBlur");
        if (gameBlur) {
            shutter = Math.max(1, shutter);
        }
        plan = new BlendPlan(subframes, shutter, SubFrameMod.weighting);
        blendCarried = false;
        frameDur = 1e9 / outFps;
        blurDt = (outFps > 60 && subframes == 1 && lukaMotionBlurOn()) ? 1.0 / outFps : gameBlur ? 1.0 / ((double) outFps * plan.perFrame) : 0;
    }

    /** Renders the whole recording to an mp4 straight away. */
    static void start(File file) {
        start(file, false, false);
    }

    /** Opens the viewer: real-time playback with a menu (Esc) for options and for starting the render. */
    static void startPreview(File file) {
        start(file, false, true);
    }

    /** Re-renders the frames LiveCapture saved, one unblended subframe each, and reports how far they are from the live ones. */
    static void startDiff(File file) {
        start(file, true, false);
    }

    /** Recorded seconds per real second while the studio plays a clip (its speed); 1 in the viewer. */
    static double previewSpeed = 1;
    /** Where the next preview starts (ns from the recording start), or -1 for the start: the studio's seeks. */
    private static long previewStartNs = -1;

    /** Opens a preview of the recording at a moment (ns from its start): the studio switching to another file. */
    static void startPreviewAt(File file, long ns) {
        previewStartNs = ns;
        try {
            start(file, false, true);
        } finally {
            previewStartNs = -1;
        }
    }

    Recording recording() {
        return rec;
    }

    File file() {
        return recFile;
    }

    /** The preview is joined and showing (seeks work). */
    boolean playing() {
        return running && preview && !finished;
    }

    void setPaused(boolean p) {
        paused = p;
        if (pendingSeekT >= 0) {
            pendingPaused = p; // a jump back is still loading
        }
    }

    /** How the last replay ended ("finished", "error", "closed", ...): read by RenderJob. */
    static volatile String lastFinish;

    /**
     * Renders part of a recording into the given video (RenderJob: the studio's background renders). The range is the
     * job's own: the recording's saved viewer selection is neither used nor changed. False when it could not start.
     */
    static boolean startJob(File file, double startS, double endS, File out, double speed) {
        jobSpeed = speed;
        jobOut = out;
        jobStart = startS;
        jobEnd = endS;
        try {
            start(file, false, false);
        } finally {
            jobOut = null;
        }
        return active != null;
    }

    private static File jobOut;
    private static double jobStart, jobEnd;
    /** Recorded seconds per video second for a job clip: 0.5 is slow motion at half speed, 2 is double speed. */
    private static double jobSpeed = 1;

    /** Share of the range rendered so far, 0..1. */
    double jobProgress() {
        double len = rangeEndT - rangeStartT;
        return len > 0 ? Math.max(0, Math.min(1, frameIndex * frameDur / len)) : 0;
    }

    /** An output name that does not exist yet (video or PNG folder), so a render never overwrites an earlier one. */
    private static File freeOutput(File dir, String base) {
        File f = new File(dir, base + ".mp4");
        for (int n = 2; f.exists() || new File(dir, base + (n == 2 ? "" : "-" + (n - 1)) + "-frames").exists(); n++) {
            f = new File(dir, base + "-" + n + ".mp4");
        }
        return f;
    }

    private static void start(File file, boolean diffMode, boolean preview) {
        Minecraft mc = Minecraft.getMinecraft();
        if (active != null) {
            return;
        }
        if (mc.theWorld != null) {
            SubFrameMod.LOG.warn("Leave the world first, then start a replay from the main menu.");
            return;
        }
        try {
            long tLoad = System.nanoTime();
            // the list read it already when it was picked (shared): no second read
            Recording rec = Recording.loadShared(file);
            rec.resetParticles();
            SubFrameMod.LOG.info("[timing] read " + file.getName() + " in " + (System.nanoTime() - tLoad) / 1000000 + " ms");
            String base = file.getName().replaceAll("\\.sfr$", "");
            Replay r = new Replay(rec, file, jobOut != null ? jobOut : freeOutput(SubFrameMod.videoDirFor(file), base), diffMode, preview);
            if (jobOut != null) {
                r.range.start = Math.max(0, jobStart);
                r.range.end = jobEnd > jobStart ? jobEnd : (rec.endTime() - rec.startTime()) / 1e9;
                r.applyRange();
                r.frameDur *= jobSpeed;
            }
            if (preview && previewStartNs >= 0) {
                r.pendingSeekT = rec.startTime() + Math.max(0, Math.min(r.totalNs() - 1, previewStartNs));
            }
            r.begin();
            active = r;
        } catch (Throwable t) {
            SubFrameMod.LOG.error("Could not start replay", t);
            active = null;
            HandBridge.end();
            DynamicFps.resume();
        }
    }

    static void abort() {
        Replay r = active;
        if (r != null) {
            r.finish("aborted");
        }
    }

    private static final boolean READ_WINDOW_TEST = Boolean.getBoolean("subframe.test.readWindow");

    private void begin() throws Exception {
        DynamicFps.pause();
        GameSettings gs = mc.gameSettings;
        savedFov = gs.fovSetting;
        savedRenderDistance = gs.renderDistanceChunks;
        savedBob = gs.viewBobbing ? 1 : 0;
        savedHideGui = gs.hideGUI;
        savedFramerate = gs.limitFramerate;
        savedVsync = gs.enableVsync;
        if (savedTitle == null) {
            savedTitle = Display.getTitle();
        }
        muteGlErrorChat(true);
        if (!preview) {
            speedUpChunkBuilding(true);
            if (!diffMode && SubFrameMod.exportVideo && !SubFrameMod.outputPng) {
                boolean own = SubFrameMod.renderWidth > 0;
                Encoders.warm(SubFrameMod.blend || forcedBlend, videoSeconds(), own ? SubFrameMod.renderWidth : mc.displayWidth,
                        own ? SubFrameMod.renderHeight : mc.displayHeight, outFps);
            }
        }
        // by default the replay uses your CURRENT settings, so changing FOV, render distance, resource packs or
        // OptiFine options after recording applies to the replay; the diff test needs the recorded ones
        overrodeSettings = diffMode || SubFrameMod.useRecordedSettings;
        if (overrodeSettings) {
            gs.fovSetting = rec.fov;
            gs.renderDistanceChunks = rec.renderDistance;
            gs.viewBobbing = rec.viewBobbing;
        }
        gs.hideGUI = false; // true would also hide the first-person hand
        if (RenderJob.active()) {
            RenderLook.applySettings(gs);
        }
        gs.limitFramerate = Math.max(260, Integer.getInteger("luka.fpsMax", 260)); // unlimited (luka raises the top past 260)
        gs.enableVsync = false;
        Display.setVSyncEnabled(false);

        savedTimer = ((MinecraftAccessor) mc).subframe$getTimer();
        ((MinecraftAccessor) mc).subframe$setTimer(new FrozenTimer());

        chunks = new ChunkWait();
        Determinism.seed = rec.seed;
        Determinism.active = true;
        connect();
    }

    private UUID selfIdCache;

    /**
     * The recording player's UUID as the server knew it. The player's skin (third person, free camera, the first-person
     * arm) comes from the tab list entry with that UUID. Recordings before 2026-12-03 stored the launcher session's
     * UUID, which on offline-mode servers and some proxies is not the one the server gave: then the tab list entry with
     * the player's name is used.
     */
    private UUID selfId() {
        if (selfIdCache != null) {
            return selfIdCache;
        }
        UUID byName = null;
        for (Recording.Pkt p : rec.packets) {
            if (p.id != 0x38) {
                continue;
            }
            try {
                S38PacketPlayerListItem list = new S38PacketPlayerListItem();
                list.readPacketData(new PacketBuffer(Unpooled.wrappedBuffer(p.data)));
                if (list.getAction() != S38PacketPlayerListItem.Action.ADD_PLAYER) {
                    continue;
                }
                for (S38PacketPlayerListItem.AddPlayerData entry : list.getEntries()) {
                    GameProfile profile = entry.getProfile();
                    if (profile == null || profile.getId() == null) {
                        continue;
                    }
                    if (profile.getId().equals(rec.playerId)) {
                        return selfIdCache = rec.playerId;
                    }
                    if (byName == null && rec.playerName != null && rec.playerName.equals(profile.getName())) {
                        byName = profile.getId();
                    }
                }
            } catch (Throwable t) {
                // an unreadable entry: keep looking
            }
        }
        selfIdCache = byName != null ? byName : rec.playerId != null ? rec.playerId : UUID.randomUUID();
        if (byName != null && !byName.equals(rec.playerId)) {
            SubFrameMod.LOG.info("Replay: the server knew " + rec.playerName + " by another UUID than the session's; the skin comes from that tab list entry");
        }
        return selfIdCache;
    }

    /** Builds the fake connection and joins the recorded world. Also used to restart from the beginning. */
    private long joinedAt;

    private void connect() {
        clearChatLines();
        packetIdx = 0;
        recordedContainer = null;
        ownInventoryOpen = false;
        clearPointer();
        net = new NetworkManager(EnumPacketDirection.CLIENTBOUND);
        channel = new EmbeddedChannel(net);
        net.setConnectionState(EnumConnectionState.PLAY);
        // Forge's patched handleJoinGame asks the connection's dispatcher for the dimension
        UUID id = selfId();
        handler = new NetHandlerPlayClient(mc, null, net, new GameProfile(id, rec.playerName));
        net.setNetHandler(handler);

        // a take can start long after joining: the packets before it are applied at once, and only the last few
        // ticks before the first frame are run (enough for entities to finish gliding to their positions)
        long startRef = diffMode ? rec.startTime() : preview ? (pendingSeekT >= 0 ? (long) pendingSeekT : rec.startTime()) : rangeStartT;
        int firstTick = (int) Math.floor(rec.gameTimeAt(startRef));
        // packets older than this are applied at once; the last stretch is replayed tick by tick so that effects
        // from just before the take (hurt animations, knockback, particles) play out and fade as they did live
        int cut = Math.max(rec.joinTick, firstTick - (preview ? PREVIEW_PREROLL_TICKS : PREROLL_TICKS));
        ticksRun = cut;
        screen = Studio.open && preview ? new StudioScreen() : new ReplayScreen();
        mc.displayGuiScreen(screen);
        // the world as it was: login, chunks, spawns
        long tCatch = System.nanoTime();
        int skipped = 0;
        loadingWorld = true;
        quiet = preview;
        try {
            if (preview) {
                skipped = fastForward(cut);
            } else {
                // renders apply everything, as before: the viewer takes the shortcuts, a video stays exact
                processPacketsByTick(cut);
            }
        } finally {
            quiet = false;
            loadingWorld = false;
        }
        SubFrameMod.LOG.info("[timing] caught up " + packetIdx + " packets (" + skipped + " skipped, to tick " + cut + ") in "
                + (System.nanoTime() - tCatch) / 1000000 + " ms");
        joinedAt = System.nanoTime();
        if (ENT_DIAG && ENT_DIAG_ID != 0 && mc.theWorld != null) {
            net.minecraft.entity.Entity e = mc.theWorld.getEntityByID(ENT_DIAG_ID);
            if (e != null) {
                SubFrameMod.LOG.info("[entdiag] at catch-up end " + ENT_DIAG_ID + ": in list=" + mc.theWorld.loadedEntityList.contains(e) + " pos=" + (int) e.posX + "," + (int) e.posZ
                        + " chunkCoord=" + e.chunkCoordX + "," + e.chunkCoordZ + " addedToChunk=" + e.addedToChunk + " chunk loaded="
                        + mc.theWorld.getChunkProvider().chunkExists(e.chunkCoordX, e.chunkCoordZ) + " pos chunk loaded="
                        + mc.theWorld.getChunkProvider().chunkExists((int) Math.floor(e.posX) >> 4, (int) Math.floor(e.posZ) >> 4));
            }
        }
        if (ENT_DIAG) {
            SubFrameMod.LOG.info("[entdiag] catch-up done at packet " + packetIdx + ", world " + System.identityHashCode(mc.theWorld) + " with "
                    + (mc.theWorld == null ? 0 : mc.theWorld.loadedEntityList.size()) + " entities, player " + (mc.thePlayer == null ? "-" : mc.thePlayer.getEntityId()));
        }
        SubFrameMod.LOG.info("Replay started: " + rec.frameCount + " frames, " + rec.packets.size()
                + " packets, output " + outFile);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void processPackets(long upToT) {
        while (packetIdx < rec.packets.size() && rec.packets.get(packetIdx).t <= upToT) {
            fPackets++;
            applyRecorded(rec.packets.get(packetIdx++));
        }
        channel.outboundMessages().clear();
    }

    int currentTick() {
        return ticksRun;
    }

    /** The replayed game made an emitter itself (from a packet): mark the matching live record as covered. */
    void emitterSeen(int tick, int entityId, int typeId) {
        for (int dt : new int[]{0, -1, 1}) {
            java.util.List<int[]> l = rec.emitters.get(tick + dt);
            if (l == null) {
                continue;
            }
            for (int[] e : l) {
                if (e[2] == 0 && e[0] == entityId && e[1] == typeId) {
                    e[2] = 1;
                    return;
                }
            }
        }
    }

    /** Recreates emitters the live game made from local input (own hits), which a replay has no input for. */
    private void injectEmitters() {
        java.util.List<int[]> l = rec.emitters.get(ticksRun);
        if (l == null || mc.theWorld == null || !(mc.effectRenderer instanceof DeterministicEffectRenderer)) {
            return;
        }
        for (int[] e : l) {
            if (e[2] != 0) {
                continue;
            }
            Entity target = mc.theWorld.getEntityByID(e[0]);
            EnumParticleTypes type = EnumParticleTypes.getParticleFromId(e[1]);
            e[2] = 1;
            if (target != null && type != null) {
                ((DeterministicEffectRenderer) mc.effectRenderer).inject(target, type);
                emittersInjected++;
            }
        }
    }

    /** Rebuilds recorded particles that no replayed spawn claimed (made live from the player's own input). */
    private void injectParticles(int upToTick) {
        if (!(mc.effectRenderer instanceof DeterministicEffectRenderer) || mc.theWorld == null) {
            return;
        }
        for (ParticleState.Rec r : rec.dueParticles(upToTick)) {
            if (!r.injectable) {
                continue;
            }
            try {
                net.minecraft.client.particle.EntityFX fx = ParticleState.rebuild(r);
                // it would have been updated once in the tick it was created, and once in each tick since
                for (int i = ticksRun - r.tick; i > 0 && !fx.isDead; i--) {
                    fx.onUpdate();
                }
                if (!fx.isDead) {
                    ((DeterministicEffectRenderer) mc.effectRenderer).injectEffect(fx);
                    particlesInjected++;
                }
            } catch (Throwable t) {
                if (particlesInjectFailed++ < 3) {
                    SubFrameMod.LOG.error("Could not rebuild particle " + r.cls, t);
                }
            }
        }
    }

    /** Channels of the empty marker packets the recorder writes when the player opens or closes their own inventory. */
    static final String INVENTORY_OPEN = "subframe|inv+", INVENTORY_CLOSED = "subframe|inv-";
    /**
     * Written once at the start of every recording since luka 1.6.2: closing chests and menus is in this recording.
     * Older recordings (before 1.5.9) never saved the close, so a chest or server menu stayed drawn for the rest of
     * the replay; recordings with no SubFrame marker at all get no chests drawn.
     */
    static final String SCREENS_TRACKED = "subframe|scr";
    /** The mouse in an open window (since 2026-12-05): two shorts, GUI pixels from the screen centre. */
    static final String POINTER = "subframe|ptr";
    /** The recorded mouse in the open window, this tick and the one before (MIN_VALUE: not recorded). */
    private int ptrX = Integer.MIN_VALUE, ptrY, ptrPrevX, ptrPrevY, ptrTick = Integer.MIN_VALUE;
    private static final net.minecraft.util.ResourceLocation CURSOR = new net.minecraft.util.ResourceLocation("subframe", "textures/cursor.png");

    private void clearPointer() {
        ptrX = Integer.MIN_VALUE;
    }
    /** -1 not checked yet, 0 an old recording (no SubFrame markers), 1 closes are recorded. */
    private int screensTracked = -1;

    private boolean screensTracked() {
        if (screensTracked < 0) {
            screensTracked = 0;
            for (Recording.Pkt p : rec.packets) {
                String c = p.id == 0x3F ? markerChannel(p.data) : null;
                if (c != null && c.startsWith("subframe|")) {
                    screensTracked = 1;
                    break;
                }
            }
            if (screensTracked == 0) {
                SubFrameMod.LOG.info("[viewer] recording made before closing chests was saved: chests and menus are not drawn over it");
            }
        }
        return screensTracked == 1;
    }
    /** The recorded player has their own inventory open (from the markers). */
    private boolean ownInventoryOpen;
    private ReplayInventoryGui ownInventoryGui;

    /** A custom-payload packet: true (and handled) when it is one of the recorder's inventory markers. */
    private boolean inventoryMarker(byte[] data) {
        String channel = markerChannel(data);
        if (channel == null) {
            return false;
        }
        if (SCREENS_TRACKED.equals(channel)) {
            return true;
        }
        if (INVENTORY_OPEN.equals(channel)) {
            ownInventoryOpen = true;
            clearPointer();
            return true;
        }
        if (INVENTORY_CLOSED.equals(channel)) {
            ownInventoryOpen = false;
            clearPointer();
            return true;
        }
        if (POINTER.equals(channel)) {
            // the two shorts are the last four bytes (1.7.10 puts a length before them, 1.8.9 does not)
            int at = data.length - 4;
            if (at > POINTER.length()) {
                int x = (short) (((data[at] & 0xFF) << 8) | (data[at + 1] & 0xFF));
                int y = (short) (((data[at + 2] & 0xFF) << 8) | (data[at + 3] & 0xFF));
                // recordings made since 2026-12-14 have the mouse at frame rate: several in one tick are shown as they come
                boolean dense = ptrTick == ticksRun;
                ptrTick = ticksRun;
                if (ptrX == Integer.MIN_VALUE || dense) {
                    ptrPrevX = x;
                    ptrPrevY = y;
                } else {
                    ptrPrevX = ptrX;
                    ptrPrevY = ptrY;
                }
                ptrX = x;
                ptrY = y;
            }
            return true;
        }
        return false;
    }

    /** The channel of a custom-payload packet's data, or null when it cannot be read. */
    static String markerChannel(byte[] data) {
        // the channel name comes first: a VarInt length, then UTF-8
        int len = 0, shift = 0, i = 0;
        while (i < data.length && i < 5) {
            int b = data[i++] & 0xFF;
            len |= (b & 0x7F) << shift;
            shift += 7;
            if ((b & 0x80) == 0) {
                break;
            }
        }
        if (len < 1 || len > 32 || i + len > data.length) {
            return null;
        }
        try {
            return new String(data, i, len, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return null;
        }
    }

    /** The container screen (chest, furnace, ...) the recorded player has open: drawn over the picture, never shown as a screen. */
    private GuiContainer recordedContainer;
    int containersOpened;

    /**
     * Applies one recorded packet. Some packets open or close a screen in the live game (open window, close window,
     * sign editor). In the replay that took the screen away from the viewer, so playback stopped until the player
     * closed it by hand. Here whatever screen was open before stays open; a container the packet opened is kept
     * aside and drawn over the picture instead (drawRecordedContainer).
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    /** Developer check (-Dsubframe.entdiag=true): where entities go in a replay. */
    private static final boolean ENT_DIAG = Boolean.getBoolean("subframe.entdiag");
    private java.util.Set<Integer> entDiagLast = new java.util.HashSet<Integer>();
    private static final int ENT_DIAG_ID = Integer.getInteger("subframe.entdiagId", 0);
    private boolean entDiagIdThere;

    private void entDiag(String when) {
        if (!ENT_DIAG || mc.theWorld == null) {
            return;
        }
        java.util.Set<Integer> now = new java.util.HashSet<Integer>();
        for (Object o : mc.theWorld.loadedEntityList) {
            now.add(((net.minecraft.entity.Entity) o).getEntityId());
        }
        java.util.Set<Integer> gone = new java.util.HashSet<Integer>(entDiagLast);
        gone.removeAll(now);
        java.util.Set<Integer> added = new java.util.HashSet<Integer>(now);
        added.removeAll(entDiagLast);
        if (!gone.isEmpty() || !added.isEmpty()) {
            StringBuilder sb = new StringBuilder("[entdiag] " + when + " tick " + ticksRun + " packet " + packetIdx + " world "
                    + System.identityHashCode(mc.theWorld) + ": " + now.size() + " entities");
            for (Integer id : added) {
                net.minecraft.entity.Entity e = mc.theWorld.getEntityByID(id);
                sb.append(" +").append(id).append(e == null ? "" : "(" + e.getClass().getSimpleName() + ")");
            }
            for (Integer id : gone) {
                net.minecraft.entity.Entity e = mc.theWorld.getEntityByID(id);
                sb.append(" -").append(id).append(e == null ? "(no longer in the id map)" : "(" + e.getClass().getSimpleName() + " dead=" + e.isDead
                        + " pos=" + (int) e.posX + "," + (int) e.posY + "," + (int) e.posZ + " chunk loaded="
                        + mc.theWorld.getChunkProvider().chunkExists(e.chunkCoordX, e.chunkCoordZ) + " addedToChunk=" + e.addedToChunk
                        + " chunkCoord=" + e.chunkCoordX + "," + e.chunkCoordZ + " posChunk=" + ((int) Math.floor(e.posX) >> 4) + "," + ((int) Math.floor(e.posZ) >> 4) + ")");
            }
            SubFrameMod.LOG.info(sb.toString());
        }
        entDiagLast = now;
    }

    /** A helmet sent for the recording player's own entity: the game has no such slot there and drops the packet with an error. */
    private boolean refusedLive(Packet packet) {
        return packet instanceof net.minecraft.network.play.server.S04PacketEntityEquipment && mc.theWorld != null
                && ((net.minecraft.network.play.server.S04PacketEntityEquipment) packet).getEquipmentSlot() > 3
                && mc.theWorld.getEntityByID(((net.minecraft.network.play.server.S04PacketEntityEquipment) packet).getEntityID()) == mc.thePlayer
                && mc.thePlayer != null;
    }

    /** Older recordings hold the creative menu's item list as slots of the own inventory, past its end. */
    private boolean creativeList(Packet packet) {
        if (!(packet instanceof net.minecraft.network.play.server.S2FPacketSetSlot) || mc.thePlayer == null) {
            return false;
        }
        net.minecraft.network.play.server.S2FPacketSetSlot s = (net.minecraft.network.play.server.S2FPacketSetSlot) packet;
        return s.m_39751523() == 0 && s.m_40505239() >= mc.thePlayer.inventoryContainer.inventorySlots.size();
    }

    private void applyPacket(Packet packet) {
        GuiScreen before = mc.currentScreen;
        if (staleClose(packet) || refusedLive(packet) || creativeList(packet)) {
            return;
        }
        packet.processPacket(handler);
        ownSlotInWindow(packet);
        if (ENT_DIAG && ENT_DIAG_ID != 0 && mc.theWorld != null) {
            boolean there = mc.theWorld.getEntityByID(ENT_DIAG_ID) != null;
            if (there != entDiagIdThere) {
                entDiagIdThere = there;
                StringBuilder sb = new StringBuilder("[entdiag] entity " + ENT_DIAG_ID + (there ? " appeared" : " GONE") + " after "
                        + packet.getClass().getSimpleName() + " (" + EnumConnectionState.PLAY.getPacketId(EnumPacketDirection.CLIENTBOUND, packet)
                        + ") tick " + ticksRun + " packet " + packetIdx + " world " + System.identityHashCode(mc.theWorld));
                if (packet instanceof net.minecraft.network.play.server.S13PacketDestroyEntities) {
                    sb.append(" ids ").append(java.util.Arrays.toString(((net.minecraft.network.play.server.S13PacketDestroyEntities) packet).getEntityIDs()));
                }
                SubFrameMod.LOG.info(sb.toString());
            }
        }
        if (ENT_DIAG && mc.theWorld != null && mc.theWorld.loadedEntityList.size() != entDiagLast.size()) {
            entDiag("after " + packet.getClass().getSimpleName() + " (" + EnumConnectionState.PLAY.getPacketId(EnumPacketDirection.CLIENTBOUND, packet) + ")");
        }
        GuiScreen now = mc.currentScreen;
        if (now == before || now instanceof GuiDownloadTerrain || (before instanceof GuiDownloadTerrain && now == null)) {
            // the loading-terrain screen comes and goes as in the live game; reclaimScreen takes over once it is gone
            return;
        }
        // Also with no screen open (the packets before a clip or preview start are applied at once, before the viewer
        // has its screen back): a menu opened then became the real screen, and its recorded close put it back as
        // "the screen before", so it stayed over the whole replay and render. Whatever was open before stays.
        if (now instanceof GuiContainer) {
            recordedContainer = (GuiContainer) now;
            clearPointer();
            containersOpened++;
            if (containersOpened <= 20) {
                SubFrameMod.LOG.info("[viewer] the recording opened " + now.getClass().getName() + "; drawn over the replay (tick "
                        + ticksRun + ", packet " + packetIdx + ", t " + String.format(java.util.Locale.ROOT, "%.3f", tCur / 1e9) + ")");
            }
        }
        mc.currentScreen = before;
        // the packet's displayGuiScreen also started (or ended) luka's menu blur; the screen that stays is the viewer's
        syncMenuBlur(before);
        if (mc.inGameHasFocus) {
            // closing a screen (displayGuiScreen(null)) grabbed the mouse for play
            mc.setIngameNotInFocus();
            putPointerBack();
        }
    }


    /**
     * The game closes whatever window is open on any close-window packet, whichever window it names. Hypixel's shops
     * open every page, purchase and category as a new window without closing the one before, and recorders before
     * 2.1.19 wrote the close of the page before one tick after the next page had opened: in the replay that close took
     * the new page away. Those closes are found when the replay starts ({@link #findStaleCloses}) and skipped here.
     */
    private boolean staleClose(Packet packet) {
        return packet instanceof net.minecraft.network.play.server.S2EPacketCloseWindow && currentPkt != null
                && staleCloses.contains(currentPkt);
    }

    /** The recorded packet being applied now. */
    private Recording.Pkt currentPkt;
    /** Close-window packets of the recording that close nothing the player closed (see {@link #findStaleCloses}). */
    private java.util.Set<Recording.Pkt> staleCloses = java.util.Collections.emptySet();

    /**
     * A close that names another window than the one open (and not 0, the server closing any window) is the close of
     * the page before written late if the open window gets a close of its own at the next close. Otherwise it is the
     * player closing the window that is open: that window opened and was closed between two of the recorder's ticks,
     * so the recorder still named the one before (a shop page refreshed by a purchase as Esc was pressed), and
     * skipping it left the shop on the screen for the rest of the replay.
     */
    static java.util.Set<Recording.Pkt> findStaleCloses(java.util.List<Recording.Pkt> ps) {
        java.util.Set<Recording.Pkt> stale = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Recording.Pkt, Boolean>());
        int open = 0;
        for (int i = 0; i < ps.size(); i++) {
            Recording.Pkt p = ps.get(i);
            if (p.data == null || p.data.length == 0) {
                continue;
            }
            if (p.id == 0x2D) {
                open = p.data[0] & 255;
            } else if (p.id == 0x2E) {
                int id = p.data[0] & 255;
                if (id != 0 && open != 0 && id != open) {
                    int next = -1;
                    for (int j = i + 1; j < ps.size(); j++) {
                        Recording.Pkt q = ps.get(j);
                        if (q.id == 0x2E && q.data != null && q.data.length > 0) {
                            next = q.data[0] & 255;
                            break;
                        }
                    }
                    if (next == open) {
                        stale.add(p);
                        continue;
                    }
                }
                open = 0;
            }
        }
        return stale;
    }

    /**
     * The recorder writes the player's own slots as window-0 set-slot packets. While a chest or menu is open the game
     * only takes the hotbar ones (a server never sends the rest then), so items moved between the own inventory and
     * a chest stayed where they were in replays. They are put into the own inventory here.
     */
    private void ownSlotInWindow(Packet packet) {
        if (!(packet instanceof net.minecraft.network.play.server.S2FPacketSetSlot) || mc.thePlayer == null) {
            return;
        }
        net.minecraft.network.play.server.S2FPacketSetSlot s = (net.minecraft.network.play.server.S2FPacketSetSlot) packet;
        net.minecraft.inventory.Container own = mc.thePlayer.inventoryContainer;
        int slot = s.m_40505239();
        if (s.m_39751523() == 0 && own != null && mc.thePlayer.openContainer != own
                && slot >= 0 && slot < own.inventorySlots.size() && !(slot >= 36 && slot < 45)) {
            own.putStackInSlot(slot, s.m_64707080());
        }
    }

    private static java.lang.reflect.Method menuBlur;
    private static boolean menuBlurLooked;

    /**
     * Tells luka's menu blur (cbui GuiBlur) which screen is really open. A chest the recording opened started the blur
     * through displayGuiScreen, and it ran until the recording closed the chest: in recordings that never saved the
     * close, the whole rest of the replay was blurred.
     */
    private static void syncMenuBlur(GuiScreen screen) {
        if (!menuBlurLooked) {
            menuBlurLooked = true;
            try {
                menuBlur = Class.forName("dev.cbui.render.GuiBlur").getMethod("onScreen", GuiScreen.class);
            } catch (Throwable t) {
                menuBlur = null; // luka's menu mod is not installed
            }
        }
        if (menuBlur != null) {
            try {
                menuBlur.invoke(null, screen);
            } catch (Throwable t) {
                SubFrameMod.LOG.warn("[viewer] could not reset the menu blur: " + t);
                menuBlur = null;
            }
        }
    }

    /** Draws the container the recorded player has open, if any, on top of the HUD (from the HUD hook, so also into renders). */
    /** A container or inventory window was drawn over this frame (the crosshair stays under it). */
    boolean containerShown;

    void drawRecordedContainer(float partialTick) {
        containerShown = false;
        GuiContainer g = recordedContainer;
        if (g != null && (mc.thePlayer == null || mc.thePlayer.openContainer != g.inventorySlots)) {
            // closed by the recording (close-window packet), or the world was rebuilt (seek, restart)
            recordedContainer = g = null;
        }
        if (g != null && !screensTracked()) {
            // an old recording: its close was never saved, so the chest or menu would stay drawn for good
            g = null;
        }
        int mouseX = -10000, mouseY = -10000;
        if (g == null && ownInventoryOpen && mc.thePlayer != null) {
            if (ownInventoryGui == null || ownInventoryGui.player != mc.thePlayer) {
                ownInventoryGui = new ReplayInventoryGui(mc.thePlayer);
            }
            g = ownInventoryGui;
        }
        if (g == null) {
            clearPointer();
        }
        if (g == null || !SubFrameMod.showContainers) {
            return;
        }
        try {
            ScaledResolution sr = new ScaledResolution(mc);
            if (g.width != sr.getScaledWidth() || g.height != sr.getScaledHeight()) {
                g.setWorldAndResolution(mc, sr.getScaledWidth(), sr.getScaledHeight());
            }
            if (ptrX != Integer.MIN_VALUE) {
                // the recorded mouse: the item held on it, the slot under it and its tooltip, as the player saw them
                float f = Math.max(0f, Math.min(1f, partialTick));
                mouseX = g.width / 2 + Math.round(ptrPrevX + (ptrX - ptrPrevX) * f);
                mouseY = g.height / 2 + Math.round(ptrPrevY + (ptrY - ptrPrevY) * f);
            } else if (g == ownInventoryGui) {
                // the player model looks straight ahead (it follows the mouse)
                mouseX = ownInventoryGui.modelX();
                mouseY = ownInventoryGui.modelEyeY();
            }
            // the game clears the depth buffer before it draws any screen; without it the HUD's hotbar items, drawn
            // just before, won the depth test and showed through the window, doubled and over its border (2026-12-05)
            GlStateManager.clear(256);
            GlStateManager.pushMatrix();
            GlStateManager.color(1f, 1f, 1f, 1f);
            // with no recorded mouse (older recordings) it is off the slots: no hover highlight, tooltip or held item
            g.drawScreen(mouseX, mouseY, partialTick);
            containerShown = true;
            if (ptrX != Integer.MIN_VALUE) {
                // the recorded mouse as an arrow over everything (the game draws none of its own in a window)
                GlStateManager.disableDepth();
                GlStateManager.disableLighting();
                StudioThumbs.blit(CURSOR, mouseX, mouseY, mouseX + 8, mouseY + 12, 0, 1, 255);
            }
            GlStateManager.popMatrix();
            RenderHelper.disableStandardItemLighting();
            GlStateManager.disableLighting();
            GlStateManager.disableDepth();
            GlStateManager.enableAlpha();
            GlStateManager.color(1f, 1f, 1f, 1f);
        } catch (Throwable t) {
            SubFrameMod.LOG.error("Drawing the recorded container failed; not drawing it again", t);
            recordedContainer = null;
            ownInventoryOpen = false;
        }
    }

    /** Applies recorded packets that arrived while the live game had completed at most this many ticks. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    /**
     * Players missing from replays (a player who walked away and came
     * back before the take started was never drawn). When a chunk unloads, 1.8.9 puts its entities on the world's
     * unloaded list, and the next tick takes everything on that list out of the world, comparing entities by id. Live,
     * ticks pass between the unload and the player coming back. Here the packets before the take are applied at once,
     * with no ticks between them, so the list still held the old entity when the player was spawned again with the same
     * id, and the first tick took the new one out. The list is now emptied whenever the packets move on to the next
     * tick, as a tick would. -Dsubframe.catchupUnloads=false leaves it to the ticks as before.
     */
    private static final boolean FLUSH_UNLOADS = !"false".equals(System.getProperty("subframe.catchupUnloads"));

    /** What World.updateEntities does first in every tick: the entities of unloaded chunks leave the world. */
    private void flushUnloads() {
        net.minecraft.world.World world = mc.theWorld;
        if (!FLUSH_UNLOADS || world == null) {
            return;
        }
        java.util.List<net.minecraft.entity.Entity> unloaded = ((dev.subframe.mixin.WorldUnloadAccessor) world).subframe$unloaded();
        StaleUnloads.drop(world, unloaded);
        if (unloaded.isEmpty()) {
            return;
        }
        world.loadedEntityList.removeAll(unloaded);
        for (net.minecraft.entity.Entity e : unloaded) {
            if (e.addedToChunk && world.getChunkProvider().chunkExists(e.chunkCoordX, e.chunkCoordZ)) {
                world.getChunkFromChunkCoords(e.chunkCoordX, e.chunkCoordZ).removeEntity(e);
            }
        }
        for (net.minecraft.entity.Entity e : unloaded) {
            ((dev.subframe.mixin.WorldUnloadAccessor) world).subframe$onEntityRemoved(e);
        }
        unloaded.clear();
    }

    private void applyRecorded(Recording.Pkt p) {
        if (finished) {
            return; // closed by a click inside this very tick: nothing may start the clock again
        }
        if (p.id == 0x3F && inventoryMarker(p.data)) {
            return;
        }
        try {
            Packet packet = EnumConnectionState.PLAY.getPacket(EnumPacketDirection.CLIENTBOUND, p.id);
            if (packet == null) {
                return;
            }
            packet.readPacketData(new PacketBuffer(Unpooled.wrappedBuffer(p.data)));
            currentPkt = p;
            System.getProperties().put("luka.replay.nanos", p.t); // timers of other mods that start from what arrives
            applyPacket(packet);
        } catch (Throwable t) {
            SubFrameMod.LOG.error("Packet " + p.id + " failed in replay", t);
        }
    }

    /**
     * Applies the packets up to a tick at once (opening, jumps back, long jumps forward). A recording holds everything
     * since the player joined, often several lobbies and games: every world before the last world change up to that
     * tick is thrown away by that change, so of those packets only what outlives a new world is applied (the player
     * list and tab header, the scoreboard since the last join, the last 100 chat lines). Packets that leave nothing
     * behind (sounds, swings, particles, keep-alives) are skipped. Returns how many packets were skipped.
     */
    private int fastForward(int maxTick) {
        java.util.List<Recording.Pkt> ps = rec.packets;
        int end = packetIdx;
        while (end < ps.size() && ps.get(end).tick <= maxTick) {
            end++;
        }
        int from = packetIdx;
        int chatFrom = end;
        for (int i = end - 1, n = 0; i >= from && n < 100; i--) {
            if (ps.get(i).id == 0x02) {
                chatFrom = i;
                n++;
            }
        }
        int skipped = 0;
        int reset = rec.lastWorldResetBefore(end), began = from;
        if (reset > from) {
            int lastJoin = rec.lastJoinBefore(end);
            // a respawn needs a world to respawn in: with none yet, the join before it makes one (its chunks are skipped)
            int join = ps.get(reset).id == 0x01 || mc.theWorld != null ? -1 : rec.lastJoinBefore(reset);
            for (int i = from; i < reset; i++) {
                Recording.Pkt p = ps.get(i);
                int id = p.id;
                boolean world = mc.theWorld != null;
                boolean keep = i == join || id == 0x38 || id == 0x47 || id == 0x02 && i >= chatFrom
                        || id >= 0x3B && id <= 0x3E && i >= lastJoin && world;
                if (keep) {
                    applyAged(p, maxTick);
                } else {
                    skipped++;
                }
            }
            from = reset;
        }
        PacketFold fold = end - from > 2000 ? foldTo(from, maxTick, 0) : null;
        if (fold != null) {
            fold.live = reset <= began && mc.theWorld != null;
        }
        int lastTick = Integer.MIN_VALUE;
        for (int i = from; i < end; i++) {
            Recording.Pkt p = ps.get(i);
            if (p.tick != lastTick) {
                if (lastTick != Integer.MIN_VALUE) {
                    flushUnloads();
                }
                lastTick = p.tick;
            }
            if (PacketFold.leavesNothing(p.id) || p.id == 0x02 && i < chatFrom
                    || fold != null && fold.drop(i, p.tick, p.id, p.data, 0, p.data.length)) {
                skipped++;
                continue;
            }
            applyAged(p, maxTick);
        }
        packetIdx = end;
        channel.outboundMessages().clear();
        return skipped;
    }

    /** A packet from before the moment the replay jumps to: a chat line gets the age it has by then, so old lines stay faded out. */
    private void applyAged(Recording.Pkt p, int now) {
        if (p.id != 0x02 || mc.ingameGUI == null) {
            applyRecorded(p);
            return;
        }
        dev.subframe.mixin.GuiIngameCounterAccessor hud = (dev.subframe.mixin.GuiIngameCounterAccessor) mc.ingameGUI;
        int counter = hud.subframe$getUpdateCounter();
        hud.subframe$setUpdateCounter(counter - Math.max(0, now - p.tick));
        try {
            applyRecorded(p);
        } finally {
            hud.subframe$setUpdateCounter(counter);
        }
    }

    /** True while the viewer runs many packets or ticks at once: no sounds then (they would all play in one burst). */
    static volatile boolean quiet;

    /** What of the packets from {@code from} on a jump to a tick can leave out. */
    private PacketFold foldTo(int from, int maxTick, int tail) {
        PacketFold fold = new PacketFold(maxTick, tail, false);
        java.util.List<Recording.Pkt> ps = rec.packets;
        for (int i = from; i < ps.size(); i++) {
            Recording.Pkt p = ps.get(i);
            if (!fold.scan(i, p.tick, p.id, p.data, 0, p.data.length)) {
                break;
            }
        }
        return fold;
    }

    private void processPacketsByTick(int maxTick) {
        int lastTick = Integer.MIN_VALUE;
        while (packetIdx < rec.packets.size() && rec.packets.get(packetIdx).tick <= maxTick) {
            Recording.Pkt p = rec.packets.get(packetIdx++);
            if (p.tick != lastTick) {
                if (lastTick != Integer.MIN_VALUE) {
                    flushUnloads();
                }
                lastTick = p.tick;
            }
            applyAged(p, maxTick);
        }
        channel.outboundMessages().clear();
    }

    private void tickOnce() {
        // packets that arrived before this tick started were applied before it in the live game; ticks from before
        // the take have no recorded start time, so those use the tick number the packet arrived in
        long start = rec.tickStartTime(ticksRun + 1);
        if (start >= 0) {
            processPackets(start);
        } else {
            processPacketsByTick(ticksRun);
        }
        injectEmitters();
        // entities update after the player in the live tick, so they must see the player where the tick leaves it
        PlayerState next = rec.stateAt(ticksRun + 1);
        if (mc.thePlayer != null && next != null) {
            mc.thePlayer.setPosition(next.x, next.y, next.z);
        }
        long tk0 = System.nanoTime();
        entDiag("before tick");
        try {
            mc.runTick();
        } catch (Throwable t) {
            SubFrameMod.LOG.error("Tick failed in replay", t);
            if (rlog != null && tickFailures++ < 20) {
                java.io.StringWriter sw = new java.io.StringWriter();
                t.printStackTrace(new java.io.PrintWriter(sw));
                rlog.important("TICK FAILED at tick " + ticksRun + ": " + sw.toString().replace("\r", "").replace("\n", " | "));
            }
        }
        nsTicks += System.nanoTime() - tk0;
        fTicks++;
        ticksRun++;
        applyPlayerState();
        // particles the replay did not make (the player's own hits) are rebuilt at the end of the tick they were made in,
        // as the live game showed them; waiting longer (it was 2 ticks) made them pop in half-way through their motion.
        // A late replayed spawn of the same particle then finds nothing to match and is dropped.
        injectParticles(ticksRun - 1);
        channel.outboundMessages().clear();
        reclaimScreen();
    }

    /** The join packet opens the download-terrain screen; take it over, but leave the viewer's own menus alone. */
    private void reclaimScreen() {
        // the loading-terrain screen closes itself when the position packet is processed, as in the live game
        if (mc.theWorld != null && mc.currentScreen == null) {
            if (menuReleased) {
                long waited = System.nanoTime() - menuReleaseT;
                if (!clientScreenSeen && waited < 3_000_000_000L) {
                    driveClientTicks();
                    return;
                }
                finishMenuRelease();
            }
            mc.displayGuiScreen(screen);
            putPointerBack();
        } else if (!preview && mc.currentScreen instanceof net.minecraft.client.gui.GuiIngameMenu) {
            // a pause menu over a render would be drawn into the video
            SubFrameMod.LOG.info("[render] the pause menu opened during the render; closed it");
            mc.displayGuiScreen(screen);
        } else if (menuReleased && mc.currentScreen != null && mc.currentScreen != screen) {
            if (!clientScreenSeen) {
                SubFrameMod.LOG.info("[viewer] the client opened " + mc.currentScreen.getClass().getName());
            }
            clientScreenSeen = true;
        }
    }

    /**
     * Gives the screen back to the game for a moment so the client can react to a key it only handles with no screen
     * open (the mod menu key). Closing the client's menu returns to the viewer, at the same place and pause state.
     */
    void releaseForClientMenu() {
        if (!running || !preview || menuReleased || mc.currentScreen != screen) {
            return;
        }
        menuReleased = true;
        clientScreenSeen = false;
        menuDrove = false;
        menuWasPaused = paused;
        menuSavedPos = posNs();
        menuReleaseT = System.nanoTime();
        menuLastTick = 0;
        mc.displayGuiScreen(null);
    }

    /** The client's key handling runs inside the game's own client tick, which the viewer otherwise only runs with the replay clock. */
    private void driveClientTicks() {
        long now = System.nanoTime();
        if (now - menuLastTick < 50_000_000L) {
            return;
        }
        menuLastTick = now;
        try {
            menuDrove = true;
            mc.runTick();
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("[viewer] client tick while handing over input failed: " + t);
        }
    }

    private void finishMenuRelease() {
        menuReleased = false;
        if (menuDrove) {
            // the world kept ticking while the client had control: go back to where the viewer was
            pendingPaused = menuWasPaused;
            seekRel(menuSavedPos);
        } else if (menuWasPaused) {
            paused = true;
        }
    }

    private void applyPlayerState() {
        EntityPlayerSP p = mc.thePlayer;
        PlayerState s = rec.stateAt(ticksRun);
        if (p != null && s != null) {
            handRecorded = s.hasHand;
            s.applyTo(p);
            s.smoothHand(rec.stateAt(ticksRun - 1), rec.stateAt(ticksRun - 2));
            HandBridge.tick(p, quiet);
            applyClientView(s);
            if (s.hasPose) {
                return;
            }
            // a clip from before the real pose was saved: work it out from the recorded movement
            advanceLimbs();
            p.limbSwing = limbPhase;
            p.limbSwingAmount = limbAmount;
            p.prevLimbSwingAmount = limbPrevAmount;
            p.renderYawOffset = bodyYaw;
            p.prevRenderYawOffset = prevBodyYaw;
            p.rotationYawHead = s.yaw;
            p.prevRotationYawHead = s.pyaw;
        }
    }

    /** A replay starts (and starts over after a seek) with an empty chat: the lines come back as the recording reaches them. */
    private void clearChatLines() {
        try {
            net.minecraft.client.gui.GuiNewChat chat = mc.ingameGUI.getChatGUI();
            java.util.List<String> sent = new java.util.ArrayList<>(chat.getSentMessages());
            chat.clearChatMessages();
            chat.getSentMessages().addAll(sent);
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("Could not clear the chat for the replay: " + t);
        }
    }

    /** The viewer's own F5 view, put back when the replay ends; -1 while the replay has not changed it. */
    private int viewBefore = -1;
    /** The view the viewer picked in the replay (F5, the studio), or -1: the view as recorded, freelook included. */
    static int viewerView = -1;

    /** F5 in a replay: as recorded, first person, behind, in front, then as recorded again. */
    static void cycleView() {
        chooseView(viewerView >= 2 ? -1 : viewerView + 1);
    }

    /** {@code v}: 0 to 2 a fixed view, -1 the view as recorded. */
    static void chooseView(int v) {
        viewerView = v;
        Minecraft game = Minecraft.getMinecraft();
        Replay r = active;
        if (v >= 0) {
            game.gameSettings.thirdPersonView = v;
            LookBridge.play(null);
            if (v > 0) {
                ZoomBridge.play(null);
            }
        } else if (r != null && r.rec != null) {
            PlayerState s = r.rec.stateAt(r.ticksRun);
            if (s != null) {
                r.applyClientView(s);
            }
        }
        if (game.renderGlobal != null) {
            game.renderGlobal.setDisplayListEntitiesDirty();
        }
    }

    /**
     * The recording player's F5 view, freelook camera and chat box (clips from 2026-12-20 on). The free camera keeps its
     * own view; the chat box still shows.
     */
    private void applyClientView(PlayerState s) {
        ZoomBridge.play(viewerView > 0 || Freecam.detached() ? null : s.zoom);
        if (!s.hasView) {
            LookBridge.play(null);
            RecordedChat.open = null;
            return;
        }
        RecordedChat.open = s.chat;
        if (viewerView >= 0 || Freecam.detached()) {
            LookBridge.play(null);
            return;
        }
        if (viewBefore < 0) {
            viewBefore = mc.gameSettings.thirdPersonView;
        }
        mc.gameSettings.thirdPersonView = Math.max(0, Math.min(2, s.view));
        if (!s.looking) {
            LookBridge.play(null);
            return;
        }
        PlayerState before = ticksRun > 0 ? rec.stateAt(ticksRun - 1) : null;
        boolean was = before != null && before.hasView && before.looking;
        LookBridge.play(new float[] {was ? before.lookYaw : s.lookYaw, was ? before.lookPitch : s.lookPitch, s.lookYaw, s.lookPitch, s.lookOrbit});
    }

    /**
     * The walk animation comes from how far the player moved in each tick. The replay places the player directly, so the game sees no movement
     * and the legs would stand still; this is the game's own calculation run on the recorded positions. It starts over after a seek back or a
     * jump forward, so a tick always gets the same pose however it was reached.
     */
    private void advanceLimbs() {
        if (limbTick < 0 || ticksRun < limbTick || ticksRun > limbTick + 1) {
            limbTick = 0;
            limbPhase = limbAmount = limbPrevAmount = 0f;
            PlayerState first = rec.stateAt(1);
            bodyYaw = prevBodyYaw = first == null ? 0f : first.yaw;
        }
        for (; limbTick < ticksRun; limbTick++) {
            PlayerState s = rec.stateAt(limbTick + 1);
            if (s == null) {
                continue;
            }
            double dx = s.x - s.px, dz = s.z - s.pz;
            float target = Math.min(1f, (float) Math.sqrt(dx * dx + dz * dz) * 4f);
            limbPrevAmount = limbAmount;
            limbAmount += (target - limbAmount) * 0.4f;
            limbPhase += limbAmount;
            turnBody(s, dx, dz);
        }
    }

    /** The game's body rotation on the recorded movement: the body leans toward the way the player is travelling and stays within 75 degrees of the head. */
    private static float wrapDegrees(float degrees) {
        degrees %= 360f;
        return degrees >= 180f ? degrees - 360f : degrees < -180f ? degrees + 360f : degrees;
    }

    private void turnBody(PlayerState s, double dx, double dz) {
        prevBodyYaw = bodyYaw;
        float wanted = bodyYaw;
        if (dx * dx + dz * dz > 0.0025) {
            wanted = (float) Math.toDegrees(Math.atan2(dz, dx)) - 90f;
        }
        if (s.swing > 0f) {
            wanted = s.yaw;
        }
        bodyYaw += wrapDegrees(wanted - bodyYaw) * 0.3f;
        float off = wrapDegrees(s.yaw - bodyYaw);
        off = Math.max(-75f, Math.min(75f, off));
        bodyYaw = s.yaw - off;
        if (off * off > 2500f) {
            bodyYaw += off * 0.2f;
        }
    }

    /**
     * The game reads mouse and keyboard input for the open screen only inside a client tick. The replay freezes the
     * game clock and runs ticks itself, so while paused (or in the menu) no tick runs and clicks and keys would never
     * be read. Read them here, once per displayed frame.
     */
    private void pumpInput() {
        // a mod screen that closes itself leaves no screen open: take the replay screen back so input keeps working
        reclaimScreen();
        net.minecraft.client.gui.GuiScreen s = mc.currentScreen;
        if (s != null) {
            try {
                s.handleInput();
                inputPumps++;
            } catch (Throwable t) {
                SubFrameMod.LOG.error("Reading input failed", t);
            }
            try {
                Freecam.input();
            } catch (Throwable t) {
                SubFrameMod.LOG.error("Free camera input failed", t);
            }
        }
    }

    int inputPumps;

    /** Called from the render-tick END hook, while the game framebuffer is bound. */
    void onRenderEnd() {
        if (finished) {
            return;
        }
        entryFbo = org.lwjgl.opengl.GL11.glGetInteger(0x8CA6);
        notePointer();
        pumpInput();
        if (finished) {
            return;
        }
        if (!running) {
            warmUp();
            return;
        }
        if (preview) {
            takeCover();
            previewStep();
            return;
        }
        if (diffMode) {
            diffStep();
            return;
        }
        if (writeFailure != null) {
            finish("failed: " + writeFailure);
            return;
        }
        double tEnd = rangeStartT + (frameIndex + 1) * frameDur;
        boolean capped = SubFrameMod.maxSeconds > 0 && frameIndex * frameDur >= SubFrameMod.maxSeconds * 1e9;
        if (tEnd > rangeEndT || capped) {
            finish("finished");
            return;
        }
        if (!windowReady()) {
            return;
        }
        boolean dry = settling();
        // The game's own off-screen framebuffer, when it uses one: the frame is drawn into it and read from it, as the
        // game does each frame. Before, the frame was drawn with whatever was bound (the window, between the game's
        // frames): fine on OpenGL, but the Vulkan renderer reads its main framebuffer for "the window", which still
        // held the game's own frame from before, so every Vulkan render ran one frame late.
        boolean gameFb = !useRt && OpenGlHelper.isFramebufferEnabled() && mc.getFramebuffer() != null
                && mc.getFramebuffer().framebufferObject > 0;
        if (useRt) {
            org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER, rtFbo);
            org.lwjgl.opengl.GL11.glViewport(0, 0, outW, outH);
        } else if (gameFb) {
            mc.getFramebuffer().bindFramebuffer(true);
        }
        long frameStart = System.nanoTime();
        fTicks = 0;
        fSettle = 0;
        fPackets = 0;
        nsTicks = 0;
        nsRender = 0;
        nsWrite = 0;
        if (acc == null) {
            // raw output: one untouched frame per 1/fps of recorded time, to be blended (or not) by other software
            renderSubframe((long) (tEnd - frameDur));
        } else {
            blendFrame(dry);
            // restoring the buffer bindings raises a harmless INVALID_OPERATION on setups where the game draws straight
            // into the window; clear it so the readback check below only reports real problems
            org.lwjgl.opengl.GL11.glGetError();
        }
        if (drawsCrosshairItself()) {
            try {
                CrosshairOverlay.draw();
            } catch (Throwable t) {
                if (crosshairFailures++ < 3) {
                    SubFrameMod.LOG.warn("Could not draw the crosshair on the finished frame: " + t);
                }
            }
            org.lwjgl.opengl.GL11.glGetError();
        }
        int pendingGlError = org.lwjgl.opengl.GL11.glGetError();
        if (pendingGlError != 0 && rlog != null && pendingErrors++ < 3) {
            rlog.important("frame " + frameIndex + ": GL error " + pendingGlError + " was already pending before the frame was read back (raised while drawing or blending)");
        }
        if (FRAME_MARKER) {
            drawMarker();
        }
        long wr0 = System.nanoTime();
        if (READ_WINDOW_TEST) {
            // test only: read with the window bound, as some setups leave it (checks the renderer's fallback picture)
            org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER, 0);
        }
        if (sink != null && !dry && writeFailure == null) {
            writeFrame();
        }
        nsWrite = System.nanoTime() - wr0;
        if (rlog != null && !dry) {
            logFrame(tEnd, System.nanoTime() - frameStart);
        }
        if (useRt) {
            org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER, entryFbo);
        } else if (gameFb) {
            mc.getFramebuffer().unbindFramebuffer();
        }
        if (dry) {
            return;
        }
        if (frameIndex++ == 0) {
            firstFrameAt = System.nanoTime();
        }
        if (frameIndex % 60 == 0) {
            double done = (frameIndex * frameDur) / (rangeEndT - rangeStartT) * 100;
            Display.setTitle(String.format("SubFrame replay %.0f%%", done));
        }
    }

    /** While the world loads: starts the replay once its surroundings are built. */
    private void warmUp() {
        if (!preview) {
            System.setProperty("luka.rendering", "true"); // the world loads without a frame limit too
        }
        // let the real render loop run a while so chunk meshes for the starting view are built
        if (mc.theWorld != null && mc.thePlayer != null && --warmup <= 0) {
            if (preview) {
                SubFrameMod.LOG.info("[timing] warm-up " + (System.nanoTime() - joinedAt) / 1000000 + " ms");
                // the viewer starts still too (see cameraKick)
                cameraKick = 2;
                running = true;
                tCur = pendingSeekT >= 0 ? pendingSeekT : rec.startTime();
                pendingSeekT = -1;
                if (pendingPaused) {
                    paused = true;
                    pendingPaused = false;
                }
                lastReal = System.nanoTime();
            } else {
                startOutput();
            }
        } else {
            reclaimScreen();
        }
    }

    /** Asks for the recording's picture in the list, three seconds into watching one that has none. */
    private void takeCover() {
        if (coverFrom == 0) {
            coverFrom = System.nanoTime();
        }
        if (!finished && !coverAsked && !paused && System.nanoTime() - coverFrom > 3_000_000_000L && mc.currentScreen == null) {
            coverAsked = true;
            if (!ReplayCovers.file(recordingFile()).isFile() && StudioThumbs.finished(recordingFile()) == null) {
                ReplayCovers.take(recordingFile());
            }
        }
    }

    /** Test only: a square in the corner whose red is the frame number, drawn just before the readback. */
    private void drawMarker() {
        org.lwjgl.opengl.GL11.glPushAttrib(org.lwjgl.opengl.GL11.GL_ALL_ATTRIB_BITS);
        org.lwjgl.opengl.GL11.glMatrixMode(org.lwjgl.opengl.GL11.GL_PROJECTION);
        org.lwjgl.opengl.GL11.glPushMatrix();
        org.lwjgl.opengl.GL11.glLoadIdentity();
        org.lwjgl.opengl.GL11.glOrtho(0, outW, outH, 0, -1, 1);
        org.lwjgl.opengl.GL11.glMatrixMode(org.lwjgl.opengl.GL11.GL_MODELVIEW);
        org.lwjgl.opengl.GL11.glPushMatrix();
        org.lwjgl.opengl.GL11.glLoadIdentity();
        org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_TEXTURE_2D);
        org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_DEPTH_TEST);
        org.lwjgl.opengl.GL11.glDisable(org.lwjgl.opengl.GL11.GL_BLEND);
        org.lwjgl.opengl.GL11.glColor4f(((frameIndex * 8) % 256) / 255f, 0f, 1f, 1f);
        org.lwjgl.opengl.GL11.glBegin(org.lwjgl.opengl.GL11.GL_QUADS);
        org.lwjgl.opengl.GL11.glVertex2f(0, 0);
        org.lwjgl.opengl.GL11.glVertex2f(0, 32);
        org.lwjgl.opengl.GL11.glVertex2f(32, 32);
        org.lwjgl.opengl.GL11.glVertex2f(32, 0);
        org.lwjgl.opengl.GL11.glEnd();
        org.lwjgl.opengl.GL11.glPopMatrix();
        org.lwjgl.opengl.GL11.glMatrixMode(org.lwjgl.opengl.GL11.GL_PROJECTION);
        org.lwjgl.opengl.GL11.glPopMatrix();
        org.lwjgl.opengl.GL11.glMatrixMode(org.lwjgl.opengl.GL11.GL_MODELVIEW);
        org.lwjgl.opengl.GL11.glPopAttrib();
    }

    /** Hands the finished frame to the encoder, shrunk first when it was drawn larger. */
    private void writeFrame() {
        try {
            if (downscaler != null) {
                int drawn = downscaler.shrink();
                try {
                    sink.writeFrame();
                } finally {
                    downscaler.restore(drawn);
                }
            } else {
                sink.writeFrame();
            }
        } catch (Exception e) {
            SubFrameMod.LOG.error("Writing frame failed", e);
            if (rlog != null) {
                rlog.important("frame " + frameIndex + ": WRITING THE FRAME FAILED: " + e);
            }
            writeFailure = String.valueOf(e.getMessage());
        }
    }


    /**
     * Draws the subframes this frame still needs and blends them. Each subframe is drawn once and added to every frame
     * whose window it falls in (more than one when the intensity is over 1), so the slots of the next frames carry over.
     * A settle frame (not written) starts that carry-over afresh, so nothing is added twice.
     */
    private void blendFrame(boolean dry) {
        long k = frameIndex;
        int slots = acc.slots();
        if (dry || !blendCarried) {
            for (int s = 0; s < slots; s++) {
                acc.clear(s);
            }
            nextGrid = plan.first(k);
        }
        if (dry) {
            // a throwaway frame only makes the world build and load: one moment, always the same, so nothing jumps back
            renderSubframe((long) Math.max(rangeStartT, plan.time(nextGrid, rangeStartT, frameDur)));
            blendCarried = false;
            return;
        }
        // with an intensity under 1 the moments between two windows count for no frame: nothing is drawn for them
        nextGrid = Math.max(nextGrid, plan.first(k));
        long end = plan.end(k);
        if (nextGrid < end) {
            hudHeld = false;
        }
        for (long j = nextGrid; j < end; j++) {
            hudOnce = HUD_ONCE;
            // the first frames of an intensity over 1 reach back before the range: those moments show its first moment
            renderSubframe((long) Math.max(rangeStartT, plan.time(j, rangeStartT, frameDur)));
            hudOnce = false;
            acc.capture();
            for (int m = 0; m < slots; m++) {
                float wgt = plan.weight(j, k + m);
                if (wgt > 0f) {
                    acc.addCaptured((int) ((k + m) % slots), wgt);
                }
            }
        }
        nextGrid = end;
        int slot = (int) (k % slots);
        acc.resolve(slot);
        acc.clear(slot);
        if (hudHeld) {
            drawHud();
        }
        blendCarried = true;
    }

    /** -Dsubframe.hudOnce=false: the overlay is drawn on every subframe and blended, as before. */
    private final boolean HUD_ONCE = !"false".equals(System.getProperty("subframe.hudOnce"));
    private boolean hudOnce, hudHeld;

    /** The overlay is asked for inside a subframe: true when it waits for the finished frame. */
    boolean holdHud() {
        if (hudOnce) {
            hudHeld = true;
        }
        return hudOnce;
    }

    /**
     * The overlay on top of a finished blended frame. It hardly changes between the subframes of one frame, but drawing
     * it took a third of the time of each of them.
     */
    private void drawHud() {
        PhoneFrame.enterOverlay();
        try {
            GlStateManager.alphaFunc(516, 0.1F);
            mc.ingameGUI.renderGameOverlay(lastPartial);
        } finally {
            PhoneFrame.leaveOverlay();
        }
    }

    private static final long SHOW_NS = 50_000_000L;
    private static final int SHOW_DRAWS = 64;
    /**
     * The Vulkan renderer hands its work over best when a frame is shown (16 subframes per frame: 6.9 s instead of 8.9 s),
     * so there every frame of the video is shown, unless showing one takes longer than this: a window in the background
     * can be held back by the driver.
     */
    private static final long SLOW_SHOW_NS = 12_000_000L;
    private long shownAt, showCost;

    /**
     * Frames of a video for {@link #SHOW_NS}, then the game goes on and shows the newest one in its window. Showing every
     * frame tied a render to the window: a driver that holds back windows in the background held the render back too.
     */
    void frames() {
        long from = System.nanoTime();
        int perFrame = acc != null ? plan.perFrame : 1;
        if (shownAt != 0) {
            showCost += (from - shownAt - showCost) / 8;
        }
        try {
            draw(from, perFrame, chunks.vulkanPending() >= 0 && showCost < SLOW_SHOW_NS && !Boolean.getBoolean("subframe.showLess"));
        } finally {
            shownAt = System.nanoTime();
        }
    }

    private void draw(long from, int perFrame, boolean showEach) {
        for (int drawn = perFrame; ; drawn += perFrame) {
            long before = frameIndex;
            onRenderEnd();
            if (frameIndex == before || active != this || !drawsForGame() || showEach || drawn + perFrame > SHOW_DRAWS
                    || System.nanoTime() - from >= SHOW_NS) {
                return;
            }
        }
    }

    /** True while frames of a video are drawn here and the game's own ones are only shown in the window. */
    boolean drawsForGame() {
        return running && !finished && !preview && !diffMode && !useRt && OpenGlHelper.isFramebufferEnabled()
                && !Boolean.getBoolean("subframe.gameFrames");
    }

    /** One displayed frame of the viewer: advance the virtual clock by real time, unless paused or in a menu. */
    private void previewStep() {
        long now = System.nanoTime();
        boolean menuOpen = mc.currentScreen != screen;
        if (!paused && !menuOpen) {
            tCur += (now - lastReal) * (Studio.open ? previewSpeed : ReplayControls.speedFor(this));
        }
        lastReal = now;
        if (loopRange && range.isSet() && tCur >= rangeEndT) {
            seekRel(inNs());
            return;
        }
        if (tCur >= rec.endTime()) {
            if (Studio.open) {
                // the studio moves on to its next clip; looping back to the start would undo that
                tCur = rec.endTime() - 1;
                paused = true;
            } else {
                restart(true);
                return;
            }
        }
        renderSubframe((long) tCur);
    }

    /** Re-joins the recorded world from the start; the user's settings changes are kept. */
    /** Counts restarts, so a loop that started before one (in the same frame) can tell and stop. */
    private int restarts;

    private void restart(boolean asPreview) {
        restarts++;
        preview = asPreview;
        running = false;
        // the viewer does not wait for every chunk mesh (they fill in while it plays); renders still do
        warmup = asPreview ? Math.min(SubFrameMod.warmupFrames, 3) : SubFrameMod.warmupFrames;
        frameIndex = 0;
        paused = false;
        if (channel != null) {
            channel.close();
        }
        long tUnload = System.nanoTime();
        loadingWorld = true;
        try {
            mc.loadWorld(null);
        } finally {
            loadingWorld = false;
        }
        SubFrameMod.LOG.info("[timing] world unloaded in " + (System.nanoTime() - tUnload) / 1000000 + " ms");
        rec.resetParticles();
        connect();
    }

    // ---- viewer controls, called from ReplayScreen / ReplayMenuScreen ----

    private static final boolean CROSSHAIR_DIAG = Boolean.getBoolean("subframe.crosshairdiag");

    /** Developer check (-Dsubframe.crosshairdiag): every 2 s of video the crosshair handling changes: 0 = game only, 1 = game's cancelled, 2 = cancelled and drawn here. */
    private int crosshairPhase() {
        return CROSSHAIR_DIAG ? (int) ((frameIndex / 120) % 3) : 2;
    }

    private boolean crosshairActive() {
        return SubFrameMod.crosshairOverlay && running && !preview && !diffMode && !finished && !CrosshairOverlay.lunarCrosshairActive();
    }

    /** True while the game's own crosshair is cancelled for the subframes of a render. */
    boolean cancelsCrosshair() {
        return crosshairActive() && crosshairPhase() >= 1;
    }

    /** True while a render draws the crosshair once on the finished frame. */
    boolean drawsCrosshairItself() {
        return crosshairActive() && crosshairPhase() == 2;
    }

    private void applyRange() {
        if (range.isSet()) {
            rangeStartT = rec.startTime() + (long) (range.start * 1e9);
            rangeEndT = Math.min(rec.endTime(), rec.startTime() + (long) (range.end * 1e9));
            if (rangeEndT <= rangeStartT) {
                rangeStartT = rec.startTime();
                rangeEndT = rec.endTime();
            }
        } else {
            rangeStartT = rec.startTime();
            rangeEndT = rec.endTime();
        }
    }

    /** The name of the player who recorded it. */
    String playerName() {
        return rec.playerName;
    }

    private java.util.List<KillMarks.Kill> killList;

    /** The kills the recording player got, in timeline order (found once, from the recorded chat). */
    java.util.List<KillMarks.Kill> kills() {
        if (killList == null) {
            try {
                killList = KillMarks.scan(rec);
            } catch (Throwable t) {
                SubFrameMod.LOG.warn("Could not look for kills: " + t);
                killList = new java.util.ArrayList<KillMarks.Kill>();
            }
        }
        return killList;
    }

    /** Length of the recording in ns. */
    long totalNs() {
        return rec.endTime() - rec.startTime();
    }

    /** Where the viewer is, in ns from the start of the recording. */
    long posNs() {
        return (long) Math.max(0, Math.min(totalNs(), tCur - rec.startTime()));
    }

    boolean rangeActive() {
        return range.isSet();
    }

    long inNs() {
        return rangeStartT - rec.startTime();
    }

    long outNs() {
        return rangeEndT - rec.startTime();
    }

    boolean isLooping() {
        return loopRange;
    }

    void toggleLoop() {
        loopRange = !loopRange;
    }

    /** Where the pointer last was over the viewer's screen (window pixels from the bottom left), or -1. */
    private static int pointerX = -1, pointerY = -1;

    private void notePointer() {
        if (mc.currentScreen != null && mc.currentScreen == screen && !org.lwjgl.input.Mouse.isGrabbed()) {
            pointerX = org.lwjgl.input.Mouse.getX();
            pointerY = org.lwjgl.input.Mouse.getY();
        }
    }

    /**
     * A jump back re-joins the recorded world: the game takes the mouse when its loading screen closes and lets it go
     * when the viewer's screen is back, and letting go puts the pointer in the middle of the window. It goes back to
     * where it was (also between recordings in the studio, the place is kept across viewers).
     */
    private static void putPointerBack() {
        if (pointerX < 0 || org.lwjgl.input.Mouse.isGrabbed()) {
            return;
        }
        int x = org.lwjgl.input.Mouse.getX(), y = org.lwjgl.input.Mouse.getY();
        if (x == Display.getWidth() / 2 && y == Display.getHeight() / 2 && (x != pointerX || y != pointerY)) {
            org.lwjgl.input.Mouse.setCursorPosition(pointerX, pointerY);
        }
    }

    /** Jumps the viewer to a time (ns from the start). Going back means re-joining the recorded world and catching up. */
    void seekRel(long ns) {
        if (!running || !preview) {
            return;
        }
        double t = rec.startTime() + Math.max(0, Math.min(totalNs() - 1, ns));
        if (t >= tCur) {
            tCur = t;
        } else {
            notePointer();
            pendingSeekT = t;
            pendingPaused = paused || pendingPaused; // it stays still when it was
            restart(true);
        }
    }

    // ---- the camera path ----

    CameraPath cameraPath() {
        return path;
    }

    boolean pathOn() {
        return pathOn;
    }

    /** True when the camera moves along its points: in the viewer while that is switched on, in every video of a recording that has them (unless switched off). */
    boolean followsPath() {
        return !diffMode && path.size() >= 2 && (preview ? pathOn : path.used);
    }

    /** The viewer's place on the recording's tick clock (ticks and partial tick). */
    double ticksNow() {
        return rec.gameTimeAt((long) tCur);
    }

    /** A moment on the tick clock as ns from the start of the recording (for the timeline). */
    long nsAtTicks(double ticks) {
        return Math.max(0, Math.min(totalNs(), rec.timeAtGame(ticks) - rec.startTime()));
    }

    /** The camera as it is now, at a moment on the tick clock; null without a view. */
    private CameraPath.Key viewKey(double ticks) {
        double[] v = Freecam.view();
        return v == null ? null : new CameraPath.Key(ticks, v[0], v[1], v[2], (float) v[3], (float) v[4], Freecam.fov(), Freecam.aim());
    }

    /** How long after a point at the same moment the next one goes, in ticks. */
    private static final double NEXT_POINT = 60;

    /**
     * The camera as it is now becomes a camera point at the viewer's place, saved beside the recording. Where a point is
     * already at this moment the new one goes a little later (3 s, or half way to the next point), so flying from spot to
     * spot in a paused replay makes a move. Null without a view, or where there is no later moment.
     */
    CameraPath.Key addPathKey() {
        double t = ticksNow();
        int here = path.nearest(t, 0.5);
        if (here >= 0) {
            double from = path.keys.get(here).t;
            double end = rec.gameTimeAt(rec.endTime()) - 1;
            t = here + 1 < path.size() ? (from + path.keys.get(here + 1).t) / 2 : Math.min(end, from + NEXT_POINT);
            if (t - from < 1) {
                return null;
            }
        }
        CameraPath.Key k = viewKey(t);
        if (k == null) {
            return null;
        }
        path.remember();
        path.add(k);
        path.save(recFile);
        SubFrameMod.LOG.info(String.format(java.util.Locale.ROOT, "[path] point at tick %.2f: %.2f %.2f %.2f yaw %.1f pitch %.1f (%d points)",
                k.t, k.x, k.y, k.z, k.yaw, k.pitch, path.size()));
        return k;
    }

    /** The point keeps its moment and takes the camera as it is now. */
    boolean replacePathKey(CameraPath.Key old) {
        CameraPath.Key k = viewKey(old.t);
        if (k == null || !path.keys.contains(old)) {
            return false;
        }
        path.remember();
        path.put(old, k);
        path.save(recFile);
        return true;
    }

    /** The point moves to another moment (ns from the start), never onto another point. */
    CameraPath.Key movePathKey(CameraPath.Key old, long ns) {
        double t = rec.gameTimeAt(rec.startTime() + Math.max(0, Math.min(totalNs() - 1, ns)));
        for (int tries = 0; tries < path.size(); tries++) {
            for (CameraPath.Key o : path.keys) {
                if (o != old && Math.abs(o.t - t) < 1) {
                    t = o.t + (old.t < o.t && o.t > 1 ? -1 : 1);
                }
            }
        }
        path.remember();
        CameraPath.Key k = old.at(t);
        path.put(old, k);
        path.save(recFile);
        return k;
    }

    void dropPathKey(CameraPath.Key k) {
        path.remember();
        path.keys.remove(k);
        if (path.picked == k) {
            path.picked = null;
        }
        pathChanged();
    }

    /** Takes back (or makes again) the last change to the points; false when there is none. */
    boolean undoPath(boolean again) {
        if (!path.undo(again)) {
            return false;
        }
        pathChanged();
        return true;
    }

    private void pathChanged() {
        if (path.size() < 2) {
            pathOn = false;
        }
        path.save(recFile);
        SubFrameMod.LOG.info("[path] " + path.size() + " points");
    }

    /** Removes the point nearest to {@code ticks} if it is within {@code within} ticks; false when there is none. */
    boolean removePathKey(double ticks, double within) {
        int i = path.nearest(ticks, within);
        if (i < 0) {
            return false;
        }
        dropPathKey(path.keys.get(i));
        return true;
    }

    void clearPath() {
        if (path.size() > 0) {
            path.remember();
        }
        path.keys.clear();
        path.picked = null;
        pathChanged();
    }

    /** Moves the camera along the points or stops that (needs two); stopping leaves the free camera where it is then. */
    void setPathOn(boolean on) {
        pathOn = on && path.size() >= 2;
        SubFrameMod.LOG.info("[path] follow " + (pathOn ? "on" : "off"));
    }

    private static final long MIN_RANGE_NS = 200_000_000L;

    /** Sets the first and last moment to render (ns from the start) and saves them next to the recording. */
    void setRange(long inNs, long outNs) {
        long total = totalNs();
        inNs = Math.max(0, Math.min(total - MIN_RANGE_NS, inNs));
        outNs = Math.max(inNs + MIN_RANGE_NS, Math.min(total, outNs));
        range.start = inNs / 1e9;
        range.end = outNs / 1e9;
        range.save(recFile);
        applyRange();
    }

    void clearRange() {
        range.start = range.end = -1;
        range.save(recFile);
        applyRange();
    }

    String rangeLabel() {
        return range.isSet() ? RenderRange.format(range.start) + " - " + RenderRange.format(range.end) : null;
    }

    boolean isPreview() {
        return preview;
    }

    boolean isPaused() {
        return paused || pendingSeekT >= 0 && pendingPaused;
    }

    void togglePause() {
        setPaused(!isPaused());
    }

    void restartPreview() {
        restart(true);
    }

    /** Renders the whole recording to an mp4 with the current settings and the output fps / subframes from the menu. */
    // ---- for the desktop/mic playback in the viewer (AudioPlayer) ----

    File recordingFile() {
        return recFile;
    }

    /** True while the viewer's clock runs: watching (not rendering), not paused, no menu over it. */
    boolean clockRunning() {
        return preview && !diffMode && !paused && !finished && mc.currentScreen == screen;
    }

    /** The viewer's recorded time (ns, the recording's clock). */
    double clockNs() {
        return tCur;
    }

    /** Recorded seconds per real second right now. */
    double clockSpeed() {
        return Studio.open ? previewSpeed : ReplayControls.speedFor(this);
    }

    boolean isWatching() {
        return preview && !diffMode && !finished;
    }

    void startRender() {
        readRenderSettings();
        restart(false);
    }

    ReplayScreen screen() {
        return screen;
    }

    void quit() {
        finish("closed");
    }

    /**
     * The upright video frame the overlay is fitted into ({@link PhoneFrame}), in framebuffer pixels from the top left:
     * {x, y, width, height, 1 when it is the viewer's preview}. Null when the picture is not an upright video.
     */
    static int[] phoneFrame(Minecraft mc) {
        Replay r = active;
        if (r == null || r.diffMode) {
            return null;
        }
        if (!r.preview) {
            if (r.running && r.customSize && PhoneFrame.upright(r.outW, r.outH)) {
                return new int[] {0, 0, mc.displayWidth, mc.displayHeight, 0};
            }
            return null;
        }
        int vw = SubFrameMod.renderWidth, vh = SubFrameMod.renderHeight;
        if (!PhoneFrame.upright(vw, vh)) {
            return null;
        }
        // the middle of the window at the video's shape (the same vertical field of view, so the same picture)
        int fh = mc.displayHeight;
        int fw = Math.round(fh * vw / (float) vh);
        int fy = 0;
        if (fw > mc.displayWidth) {
            fw = mc.displayWidth;
            fh = Math.round(fw * vh / (float) vw);
            fy = (mc.displayHeight - fh) / 2;
        }
        return new int[] {(mc.displayWidth - fw) / 2, fy, fw, fh, 1};
    }

    private double videoSeconds() {
        double seconds = (rangeEndT - rangeStartT) / 1e9;
        return SubFrameMod.maxSeconds > 0 ? Math.min(seconds, SubFrameMod.maxSeconds) : seconds;
    }

    private void startOutput() {
        if (!preview && followsPath()) {
            SubFrameMod.LOG.info("[render] the camera moves along the recording's " + path.size() + " camera points");
        }
        customSize = SubFrameMod.renderWidth > 0 && !preview && !diffMode;
        // the video's size; the game draws at scale times that (render scale), and frames are shrunk before writing
        int bw = customSize ? SubFrameMod.renderWidth : mc.displayWidth;
        int bh = customSize ? SubFrameMod.renderHeight : mc.displayHeight;
        int scale = preview || diffMode || SubFrameMod.renderScale <= 1 ? 1 : Downscaler.fit(bw, bh, SubFrameMod.renderScale);
        if (scale < SubFrameMod.renderScale && !preview && !diffMode) {
            SubFrameMod.LOG.warn("[render] render scale " + SubFrameMod.renderScale + "x is too big for " + bw + "x" + bh + " on this graphics card; using " + scale + "x");
        }
        if (scale > 1) {
            customSize = true;
        }
        int w = bw * scale;
        int h = bh * scale;
        if (diffMode) {
            try {
                loadLiveFrames(w, h);
            } catch (Throwable t) {
                SubFrameMod.LOG.error("Could not load live frames for the diff", t);
                finish("error");
                return;
            }
            running = true;
            return;
        }
        try {
            if (subframes > 1) {
                acc = new Accumulator(w, h, plan.overlap());
                blendCarried = false;
                SubFrameMod.LOG.info("[render] blending: " + plan);
                if (lukaMotionBlurOn() && !gameBlur) {
                    setLukaMotionBlur(false);
                    motionBlurPaused = true;
                    SubFrameMod.LOG.info("[render] luka Motion Blur is off for this blended render (the blending is the blur); it comes back after");
                }
            }
            if (blurDt > 0) {
                setBlurClock(blurDt);
                SubFrameMod.LOG.info("[render] luka Motion Blur runs on every frame as if the game ran at " + Math.round(1 / blurDt) + " fps (same strength and mode as in game)");
            }
            if (SubFrameMod.exportVideo) {
                if (SubFrameMod.outputPng) {
                    File dir = new File(outFile.getParentFile(), outFile.getName().replaceAll("\\.mp4$", "") + "-frames");
                    sink = new PngSink(dir, bw, bh, outFps, RenderJob.thumbs);
                } else {
                    openVideo(bw, bh);
                }
            }
            if (scale > 1) {
                downscaler = new Downscaler(w, h, scale);
                SubFrameMod.LOG.info("[render] render scale " + scale + "x: drawn at " + w + "x" + h + ", written at " + bw + "x" + bh);
            }
            if (sink != null) {
                SoundTrack.begin(rangeStartT, recFile, jobSpeed);
            }
        } catch (Throwable t) {
            SubFrameMod.LOG.error("Could not start offline renderer", t);
            finish("error");
            return;
        }
        outW = w;
        outH = h;
        // other mods leave a render alone while this is set (luka's "Limit FPS when unfocused" would throttle it to 30 fps)
        System.setProperty("luka.rendering", "true");
        if (customSize) {
            growGui(w, h);
        }
        openLog();
        lastProgressNs = System.nanoTime();
        cameraKick = 2;
        settleStart = System.nanoTime();
        steadyText = "";
        steadySince = settleStart;
        steadyFrames = 0;
        dryLeft = DRY_MIN;
        running = true;
        startWatchdog();
    }

    /** Picks the encoder for the video's size and frame rate and starts it. */
    private void openVideo(int bw, int bh) throws java.io.IOException {
        boolean blendedOut = SubFrameMod.blend || forcedBlend;
        double videoSeconds = videoSeconds();
        Encoders.ready();
        boolean discord = SubFrameMod.discord && outFps <= SubFrameMod.DISCORD_FPS;
        String args = discord ? Encoders.discordArgs(blendedOut, videoSeconds, bw, bh, outFps) : Encoders.args(blendedOut);
        if (discord) {
            SubFrameMod.LOG.info("[render] Discord compatibility: H.264" + (blendedOut ? ", at most " + SubFrameMod.discordMb
                    + " MB for " + String.format(java.util.Locale.ROOT, "%.1f", videoSeconds) + " s" : " (raw frames: no size target)"));
        }
        // H.264 level 6.2 (the top one NVENC accepts) allows about 4.18 M macroblocks per second: raw high-fps renders
        // (e.g. 960 fps at 1080p) exceed it and NVENC fails with "Invalid Level", leaving an empty file
        // (not for Discord: Discord does not play HEVC, and discordArgs already chose an encoder that takes the rate)
        if (!discord && args.contains("h264_nvenc") && Encoders.gpuMaxFps(args, bw, bh) < outFps) {
            String hevc = Encoders.hevcGpuArgs();
            if (hevc != null) {
                SubFrameMod.LOG.warn("[render] " + outFps + " fps at " + bw + "x" + bh + " is above H.264's limit; using HEVC on the GPU");
                args = hevc;
            }
        }
        // Some GPU encoders refuse frame rates above their level (about 2,000 fps at 1080p for HEVC; the NVIDIA driver
        // tested on 2026-11-24 took 20,000 directly). A short test encode at the real size and rate decides; when it
        // is refused, the encoder is told a rate it accepts and FfmpegSink rescales the finished file's timestamps
        // to the real one: same frames, GPU speed
        int encodeFps = outFps;
        if (Encoders.isGpu(args) && !Encoders.acceptsRate(args, bw, bh, outFps)) {
            encodeFps = Math.min(outFps, Encoders.gpuMaxFps(args, bw, bh));
            while (encodeFps > 30 && !Encoders.acceptsRate(args, bw, bh, encodeFps)) {
                encodeFps /= 2;
            }
            SubFrameMod.LOG.warn("[render] the GPU encoder refuses " + outFps + " fps at " + bw + "x" + bh + "; encoding at "
                    + encodeFps + " fps, then setting the file's frame rate to " + outFps);
        }
        Integer testRate = Integer.getInteger("subframe.test.encodeFps"); // rig check of the rescaling path
        if (testRate != null && testRate < outFps) {
            encodeFps = testRate;
        }
        SubFrameMod.LOG.info("[render] encoder arguments: " + args);
        encoderUsed = args;
        sink = new FfmpegSink(SubFrameMod.ffmpegPath, bw, bh, outFps, encodeFps, args, outFile, null);
    }

    /** The GUI scale and the fixed sizes of other mods for a render of another size than the window. */
    private void growGui(int w, int h) {
        // the HUD keeps its share of the picture: the GUI scale grows with the render size (GUI scale 2 in a 1080p window
        // becomes 4 in a 4K render), and goes back when the render ends
        savedGuiScale = mc.gameSettings.guiScale;
        int windowScale = new net.minecraft.client.gui.ScaledResolution(mc).getScaleFactor();
        int windowHeight = mc.displayHeight;
        // a render in the background game: its hidden window (often 854x480) is not what the player sees, so the
        // share comes from the window of the game that asked for the render
        if (SubFrameMod.jobGuiFactor > 0 && SubFrameMod.jobGuiHeight > 0) {
            windowScale = SubFrameMod.jobGuiFactor;
            windowHeight = SubFrameMod.jobGuiHeight;
        }
        mc.gameSettings.guiScale = Math.max(1, Math.round(windowScale * (float) h / Math.max(1, windowHeight)));
        // fixed sizes of other mods (Screen Tweaks) grow by the same amount
        float guiRatio = h / (float) Math.max(1, windowHeight);
        if (PhoneFrame.upright(w, h) && PhoneFrame.enabled()) {
            // an upright video lays its overlay out at GUI scale 3 inside the part the apps leave free (PhoneFrame)
            // (3 at 1080 across: what is drawn outside the overlay, the crosshair and chests, keeps its share at any size)
            mc.gameSettings.guiScale = Math.max(1, Math.round(3f * w / 1080f));
            guiRatio = mc.gameSettings.guiScale / (float) Math.max(1, windowScale);
        }
        System.setProperty("luka.render.guiRatio", String.valueOf(guiRatio));
        pinSize();
        {
            SubFrameMod.LOG.info("[render] render size " + w + "x" + h + " (window " + Display.getWidth() + "x" + Display.getHeight() + "), GUI scale " + windowScale + " -> " + mc.gameSettings.guiScale);
        }
    }

    /** The render's own log file, and the target it draws into. */
    private void openLog() {
        try {
            String base = outFile.getName().replaceAll("\\.mp4$", "");
            File home = outFile.getParentFile(); // the logs of the Videos folder stay with the others
            rlog = new FileLog(new File(home.getName().equals(SideFiles.VIDEOS) ? home.getParentFile() : home, "logs/render-" + base + ".log"));
            rlog.important("SubFrame render log for " + recFile.getName());
            for (String l : RenderDiag.environment(rec).split("\n")) {
                rlog.line(l);
            }
            rlog.line("encoder: " + encoderUsed);
            rlog.important("drawing target: framebuffer bound when each frame starts = " + entryFbo + ", game uses an off-screen framebuffer = "
                    + OpenGlHelper.isFramebufferEnabled() + ", game framebuffer object id=" + mc.getFramebuffer().framebufferObject
                    + " texture=" + mc.getFramebuffer().framebufferTexture);
            rlog.important("start state: " + RenderDiag.snapshot());
            createRenderTarget();
        } catch (Throwable t) {
            SubFrameMod.LOG.error("Could not open the render log", t);
        }
    }

    /**
     * A render that starts in the middle of a recording used to write a broken first frame (the world black, the HUD
     * drawn twice), and skins and chunks could still be loading. So before the first frame is written, frames of the
     * first moment are drawn the same way and thrown away until the world has settled: at least DRY_MIN of them and
     * SETTLE_MIN_MS, the chunk builders idle (and the Vulkan renderer's queue empty), the players' skins loaded (at most
     * SKIN_WAIT_MS: offline players never get one), and never longer than SETTLE_MAX_MS.
     */
    private static final int DRY_MIN = 3, SETTLE_MIN_MS = 500, SKIN_WAIT_MS = 4000, SKIN_REST_MS = 900, SETTLE_MAX_MS = 15000;
    private long settleStart;
    private int dryLeft, dryDrawn, lastMissing = -1;
    private long skinSince;

    /**
     * Renderers with chunk builders of their own (Argentum) leave the game's queues empty, so idle queues say nothing
     * there. What both have is the F3 line with the number of chunks drawn: it has to stay the same for this many
     * throwaway frames and this long, but a line that never rests holds a render up no longer than STEADY_MAX_MS.
     */
    private static final int STEADY_FRAMES = 10, STEADY_MS = 400, STEADY_MAX_MS = 6000;
    /** A busy or slow computer can need seconds for its first frame: time alone does not end the wait before this many frames, up to a minute. */
    private static final int ENOUGH_FRAMES = 40, SLOW_MAX_MS = 60000, EMPTY_MS = 2500;
    private String steadyText = "";
    private long steadySince;
    private int steadyFrames;

    private boolean chunksSteady(long ms) {
        String now;
        try {
            now = String.valueOf(mc.renderGlobal.getDebugInfoRenders());
        } catch (Throwable t) {
            return true;
        }
        long at = System.nanoTime();
        if (!now.equals(steadyText)) {
            steadyText = now;
            steadySince = at;
            steadyFrames = 0;
        } else {
            steadyFrames++;
        }
        if (now.startsWith("C: 0/") && ms < EMPTY_MS) {
            return false; // nothing drawn yet: rather the first chunks on their way than a world without any
        }
        return ms >= STEADY_MAX_MS && dryDrawn >= ENOUGH_FRAMES || steadyFrames >= STEADY_FRAMES && (at - steadySince) / 1_000_000L >= STEADY_MS;
    }

    /**
     * Throwaway frames left that draw from a spot 24 blocks above the camera. The Normal renderer (Argentum) works out
     * which chunks and entities are visible again only when the camera moves; when a replay's camera starts still it
     * could keep a list made while the world was arriving, and drew nothing but sky, hand and HUD for the whole render
     * (rig recording rec-20261125-183422; the Vulkan renderer and the game without Argentum drew it fine). Moving the
     * camera away and back makes it look again before the first real frame.
     */
    private int cameraKick;

    /** True while the frame about to be drawn is a throwaway one (see DRY_MIN). */
    private boolean settling() {
        if (settleStart == 0) {
            return false;
        }
        long at = System.nanoTime(), ms = (at - settleStart) / 1_000_000L;
        boolean chunksReady = chunksSteady(ms) & (chunks.idle() && chunks.vulkanPending() <= 0);
        int missing = skinsMissing();
        if (missing != lastMissing) {
            lastMissing = missing;
            skinSince = at;
        }
        // most servers have a few computer players whose skin never comes: no use waiting once nothing arrives any more
        boolean skins = missing == 0, skinsStill = (at - skinSince) / 1_000_000L >= SKIN_REST_MS;
        boolean enough = dryLeft <= 0 && ms >= SETTLE_MIN_MS;
        if ((enough && chunksReady && (skins || skinsStill || ms >= SKIN_WAIT_MS)) || ms >= SETTLE_MAX_MS && dryDrawn >= ENOUGH_FRAMES || ms >= SLOW_MAX_MS) {
            String what = "[render] world settled after " + ms + " ms and " + dryDrawn + " throwaway frames (chunks "
                    + (chunksReady ? "ready" : "still building") + ", skins " + (skins ? "loaded" : "not all loaded") + "), " + steadyText;
            SubFrameMod.LOG.info(what);
            if (rlog != null) {
                rlog.important(what);
                rlog.line("  settled state: " + RenderDiag.snapshot());
            }
            settleStart = 0;
            SoundTrack.holding = false;
            return false;
        }
        SoundTrack.holding = true;
        dryLeft--;
        dryDrawn++;
        try {
            // leave the chunk builders and the skin downloads some room
            Thread.sleep(2);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        return true;
    }

    /**
     * How many players in the world still wait for a skin to download (the default skin would show in the first frames). Players whose profile has no textures (offline names, the recorded player itself) never get one.
     */
    private int skinsMissing() {
        int n = 0;
        if (mc.theWorld == null) {
            return n;
        }
        try {
            for (Object o : mc.theWorld.playerEntities) {
                if (o instanceof AbstractClientPlayer && !((AbstractClientPlayer) o).hasSkin()
                        && ((AbstractClientPlayer) o).getGameProfile().getProperties().containsKey("textures")) {
                    n++;
                }
            }
        } catch (Throwable t) {
            return n;
        }
        return n;
    }

    /**
     * If no frame is finished for several seconds, write every thread's stack into the render log, so a hang inside the
     * game, another mod or the driver can be seen afterwards instead of guessed at.
     */
    private void startWatchdog() {
        final FileLog log = rlog;
        if (log == null) {
            return;
        }
        Thread t = new Thread("SubFrame watchdog") {
            @Override
            public void run() {
                long seen = -1;
                long since = System.nanoTime();
                int dumps = 0;
                while (Replay.active == Replay.this && dumps < 3) {
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException e) {
                        return;
                    }
                    long now = System.nanoTime();
                    if (frameIndex != seen) {
                        seen = frameIndex;
                        since = now;
                    } else if (now - since > 8_000_000_000L) {
                        StringBuilder sb = new StringBuilder("NO FRAME FOR 8 s at frame " + seen + ", thread stacks: ");
                        for (java.util.Map.Entry<Thread, StackTraceElement[]> en : Thread.getAllStackTraces().entrySet()) {
                            String n = en.getKey().getName();
                            if (!n.equals("Client thread") && !n.startsWith("SubFrame") && !n.contains("Render") && !n.contains("ffmpeg")) {
                                continue;
                            }
                            sb.append("[").append(n).append(" ").append(en.getKey().getState()).append(": ");
                            StackTraceElement[] st = en.getValue();
                            for (int i = 0; i < Math.min(st.length, 25); i++) {
                                sb.append(st[i]).append(" < ");
                            }
                            sb.append("] ");
                        }
                        log.important(sb.toString());
                        dumps++;
                        since = now;
                    }
                }
            }
        };
        t.setDaemon(true);
        t.start();
    }

    /**
     * Rendering does not depend on the window: when the player alt-tabs or minimises the game, the game keeps being
     * drawn into an off-screen buffer of the render size. The game itself reacts to a minimised window by resizing
     * its buffers to nothing, so the size is put back before every frame.
     */
    private boolean windowReady() {
        if (windowDependent && !Display.isVisible()) {
            if (!waitingForWindow) {
                waitingForWindow = true;
                windowHiddenSince = System.nanoTime();
                String m = "render PAUSED at frame " + frameIndex + ": this client draws into the game window and the window is minimised. "
                        + "Bring the game window back and the render continues by itself.";
                SubFrameMod.LOG.warn("[render] " + m);
                if (rlog != null) {
                    rlog.important(m);
                }
            }
            Display.setTitle("SubFrame render PAUSED - bring this window back (frame " + frameIndex + ")");
            windowStableFrames = 0;
            return false;
        }
        if (waitingForWindow) {
            if (++windowStableFrames < 6) {
                return false;
            }
            waitingForWindow = false;
            String m = String.format("render RESUMED at frame %d after %.1f s paused", frameIndex, (System.nanoTime() - windowHiddenSince) / 1e9);
            SubFrameMod.LOG.info("[render] " + m);
            if (rlog != null) {
                rlog.important(m);
            }
            prevHash = Long.MIN_VALUE;
            identicalRun = 0;
        }
        if (mc.displayWidth != outW || mc.displayHeight != outH) {
            pinSize();
        }
        boolean hidden = !Display.isVisible() || !Display.isActive();
        if (hidden && !hiddenLogged) {
            hiddenLogged = true;
            diagNext = true;
            String m = "frame " + frameIndex + ": the window is hidden or in the background (visible=" + Display.isVisible()
                    + ", active=" + Display.isActive() + "), rendering carries on off-screen";
            SubFrameMod.LOG.info("[render] " + m);
            if (rlog != null) {
                rlog.important(m);
            }
        } else if (!hidden && hiddenLogged) {
            hiddenLogged = false;
            if (rlog != null) {
                rlog.important("frame " + frameIndex + ": window back in the foreground");
            }
        }
        return true;
    }

    /** Puts the game's view of the window size back to the render size (what a normal window resize does). */
    private void pinSize() {
        try {
            ((MinecraftAccessor) mc).subframe$resize(outW, outH);
            if (pinnedResizes++ < 3 && rlog != null) {
                rlog.important("frame " + frameIndex + ": window size was " + Display.getWidth() + "x" + Display.getHeight()
                        + ", game size set back to " + outW + "x" + outH);
            }
        } catch (Throwable t) {
            if (pinnedResizes++ < 3) {
                SubFrameMod.LOG.warn("Could not set the render size back: " + t);
            }
            mc.displayWidth = outW;
            mc.displayHeight = outH;
        }
    }

    /** A colour + depth/stencil target of the render size, for games that draw straight into the window. */
    private void createRenderTarget() {
        useRt = false;
        if (OpenGlHelper.isFramebufferEnabled() || preview || diffMode) {
            return;
        }
        // Prefer the game's own off-screen framebuffer (what most setups use anyway): some clients redraw into the
        // window whatever buffer is bound, and a hidden window has nothing to draw into.
        if (!OpenGlHelper.framebufferSupported && rlog != null) {
            rlog.important("the graphics driver reports no framebuffer support, drawing into the window");
        }
        if (OpenGlHelper.framebufferSupported) {
            try {
                savedFboEnable = mc.gameSettings.fboEnable;
                mc.gameSettings.fboEnable = true;
                pinSize();
                if (rlog != null) {
                    rlog.important("tried switching the game framebuffers on: fboEnable was " + savedFboEnable + ", now enabled="
                            + OpenGlHelper.isFramebufferEnabled() + ", game framebuffer id=" + mc.getFramebuffer().framebufferObject
                            + " " + mc.getFramebuffer().framebufferWidth + "x" + mc.getFramebuffer().framebufferHeight);
                }
                if (OpenGlHelper.isFramebufferEnabled() && mc.getFramebuffer().framebufferObject > 0) {
                    if (rlog != null) {
                        rlog.important("game framebuffers were off; switched them on for this render (game framebuffer id="
                                + mc.getFramebuffer().framebufferObject + " " + mc.getFramebuffer().framebufferWidth + "x" + mc.getFramebuffer().framebufferHeight + ")");
                    }
                    SubFrameMod.LOG.info("[render] game framebuffers switched on for the render");
                    return;
                }
            } catch (Throwable t) {
                SubFrameMod.LOG.warn("[render] could not switch the game framebuffers on: " + t);
                if (rlog != null) {
                    rlog.important("could not switch the game framebuffers on: " + t);
                }
            }
            mc.gameSettings.fboEnable = savedFboEnable;
            savedFboEnable = null;
            try {
                pinSize();
            } catch (Throwable ignored) {
                // keep going with the window as the target
            }
        }
        try {
            int prev = org.lwjgl.opengl.GL11.glGetInteger(0x8CA6);
            rtTex = org.lwjgl.opengl.GL11.glGenTextures();
            org.lwjgl.opengl.GL11.glBindTexture(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, rtTex);
            org.lwjgl.opengl.GL11.glTexParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL11.GL_TEXTURE_MIN_FILTER, org.lwjgl.opengl.GL11.GL_NEAREST);
            org.lwjgl.opengl.GL11.glTexParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL11.GL_TEXTURE_MAG_FILTER, org.lwjgl.opengl.GL11.GL_NEAREST);
            org.lwjgl.opengl.GL11.glTexImage2D(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, 0, org.lwjgl.opengl.GL11.GL_RGBA8, outW, outH, 0,
                    org.lwjgl.opengl.GL11.GL_RGBA, org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE, (java.nio.ByteBuffer) null);
            rtDepth = org.lwjgl.opengl.GL30.glGenRenderbuffers();
            org.lwjgl.opengl.GL30.glBindRenderbuffer(org.lwjgl.opengl.GL30.GL_RENDERBUFFER, rtDepth);
            org.lwjgl.opengl.GL30.glRenderbufferStorage(org.lwjgl.opengl.GL30.GL_RENDERBUFFER, org.lwjgl.opengl.GL30.GL_DEPTH24_STENCIL8, outW, outH);
            rtFbo = org.lwjgl.opengl.GL30.glGenFramebuffers();
            org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER, rtFbo);
            org.lwjgl.opengl.GL30.glFramebufferTexture2D(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER, org.lwjgl.opengl.GL30.GL_COLOR_ATTACHMENT0,
                    org.lwjgl.opengl.GL11.GL_TEXTURE_2D, rtTex, 0);
            org.lwjgl.opengl.GL30.glFramebufferRenderbuffer(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER, org.lwjgl.opengl.GL30.GL_DEPTH_STENCIL_ATTACHMENT,
                    org.lwjgl.opengl.GL30.GL_RENDERBUFFER, rtDepth);
            int status = org.lwjgl.opengl.GL30.glCheckFramebufferStatus(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER);
            org.lwjgl.opengl.GL30.glBindFramebuffer(org.lwjgl.opengl.GL30.GL_FRAMEBUFFER, prev);
            useRt = status == org.lwjgl.opengl.GL30.GL_FRAMEBUFFER_COMPLETE;
            if (!useRt) {
                SubFrameMod.LOG.warn("[render] off-screen render target incomplete (status " + status + "), drawing into the window");
                deleteRenderTarget();
            }
            org.lwjgl.opengl.GL11.glGetError();
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("[render] could not create an off-screen render target: " + t);
            useRt = false;
            deleteRenderTarget();
        }
    }

    /** Which framebuffers are bound and where the viewport is, plus the centre pixel the game just drew (for the render log). */
    private String glState() {
        try {
            java.nio.IntBuffer vp = org.lwjgl.BufferUtils.createIntBuffer(16);
            org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_VIEWPORT, vp);
            int draw = org.lwjgl.opengl.GL11.glGetInteger(0x8CA6);
            int read = org.lwjgl.opengl.GL11.glGetInteger(0x8CAA);
            int pack = org.lwjgl.opengl.GL11.glGetInteger(0x88ED);
            String px = "n/a";
            if (pack == 0) {
                java.nio.ByteBuffer b = org.lwjgl.BufferUtils.createByteBuffer(16);
                org.lwjgl.opengl.GL11.glReadPixels(outW / 2, outH / 2, 1, 1, org.lwjgl.opengl.GL11.GL_RGB, org.lwjgl.opengl.GL11.GL_UNSIGNED_BYTE, b);
                px = (b.get(0) & 255) + "," + (b.get(1) & 255) + "," + (b.get(2) & 255);
            }
            org.lwjgl.opengl.GL11.glGetError();
            return "drawFbo=" + draw + " readFbo=" + read + " (private target=" + rtFbo + " used=" + useRt + ", game framebuffer id="
                    + mc.getFramebuffer().framebufferObject + " " + mc.getFramebuffer().framebufferWidth + "x" + mc.getFramebuffer().framebufferHeight
                    + ", framebuffers enabled=" + OpenGlHelper.isFramebufferEnabled() + ") viewport=" + vp.get(0) + "," + vp.get(1) + "," + vp.get(2) + "," + vp.get(3)
                    + " display=" + mc.displayWidth + "x" + mc.displayHeight + " centrePixel=" + px;
        } catch (Throwable t) {
            return "glState failed: " + t;
        }
    }

    private void deleteRenderTarget() {
        try {
            if (rtFbo != 0) {
                org.lwjgl.opengl.GL30.glDeleteFramebuffers(rtFbo);
            }
            if (rtDepth != 0) {
                org.lwjgl.opengl.GL30.glDeleteRenderbuffers(rtDepth);
            }
            if (rtTex != 0) {
                org.lwjgl.opengl.GL11.glDeleteTextures(rtTex);
            }
        } catch (Throwable ignored) {
            // context may be gone
        }
        rtFbo = rtDepth = rtTex = 0;
    }

    /** Logs one finished output frame: freezes, slow frames, window changes and periodic progress. */
    private void logFrame(double tEnd, long wallNs) {
        long h = sink != null ? sink.lastHash() : 0;
        int glErr = sink != null ? sink.lastGlError() : 0;
        if (glErr != 0) {
            rlog.important("frame " + frameIndex + ": GL ERROR " + glErr + " while reading the frame back | " + RenderDiag.snapshot());
        }
        net.minecraft.client.shader.Framebuffer fb = mc.getFramebuffer();
        boolean windowOk = fb.framebufferWidth == outW && fb.framebufferHeight == outH;
        if (!windowOk && !windowWarned) {
            windowWarned = true;
            rlog.important("frame " + frameIndex + ": WINDOW CHANGED (framebuffer " + fb.framebufferWidth + "x" + fb.framebufferHeight
                    + ", started at " + outW + "x" + outH + ", visible=" + Display.isVisible() + ") | " + RenderDiag.snapshot());
        } else if (windowOk && windowWarned) {
            windowWarned = false;
            rlog.important("frame " + frameIndex + ": window back to normal");
        }
        int freezeMin = Math.max(10, outFps / 2); // half a second: shorter stills are just a still scene
        if (sink != null && h == prevHash) {
            identicalRun++;
            if (identicalRun == freezeMin) {
                String m = "FREEZE START: frame " + frameIndex + " is identical to the previous " + freezeMin + " (half a second or more; a real freeze lasts seconds) | virtual t=" + String.format("%.3f", (tEnd - rec.startTime()) / 1e9)
                        + "s g=" + String.format("%.3f", rec.gameTimeAt((long) tEnd)) + " ticksRun=" + ticksRun + " | " + RenderDiag.snapshot();
                rlog.important(m);
                SubFrameMod.LOG.warn("[render] " + m);
            } else if (identicalRun > freezeMin && identicalRun % 480 == 0) {
                rlog.important("still frozen after " + identicalRun + " identical frames (frame " + frameIndex + ") | " + RenderDiag.snapshot());
            }
        } else {
            if (identicalRun >= freezeMin) {
                String m = "FREEZE END: " + identicalRun + " identical frames, picture changes again at frame " + frameIndex;
                rlog.important(m);
                SubFrameMod.LOG.warn("[render] " + m);
            }
            identicalRun = 0;
        }
        prevHash = h;
        sumFrameNs += wallNs;
        sumRenderNs += nsRender;
        sumWriteNs += nsWrite;
        sumTicksNs += nsTicks;
        sumWaitNs += sink != null ? sink.lastWaitNs() : 0;
        double wallMs = wallNs / 1e6;
        if (wallMs > 150) {
            rlog.important(String.format("SLOW FRAME %d: %.0f ms (ticks %.0f ms for %d ticks, render %.0f ms incl. %d extra draws waiting for chunks, write %.0f ms, %d packets) | chunks: %s | %s",
                    frameIndex, wallMs, nsTicks / 1e6, fTicks, nsRender / 1e6, fSettle, nsWrite / 1e6, fPackets, chunks.describe(), RenderDiag.snapshot()));
        }
        if (frameIndex - lastProgressFrame >= 240) {
            long now = System.nanoTime();
            rlog.line(String.format("progress: frame %d, video %.2fs of %.2fs, %.0f frames/s, g=%.2f ticksRun=%d, last frame: %d ticks %d packets %d extra draws",
                    frameIndex, frameIndex * frameDur / 1e9, (rangeEndT - rangeStartT) / 1e9,
                    (frameIndex - lastProgressFrame) / ((now - lastProgressNs) / 1e9), rec.gameTimeAt((long) tEnd), ticksRun, fTicks, fPackets, fSettle));
            rlog.line("  world: " + RenderDiag.snapshot());
            diagNext = true;
            long n = Math.max(1, frameIndex - lastProgressFrame);
            rlog.line(String.format("  average per frame: total %.2f ms = render %.2f + ticks %.2f + readback/queue %.2f (of which waiting for ffmpeg %.2f) + other %.2f",
                    sumFrameNs / 1e6 / n, sumRenderNs / 1e6 / n, sumTicksNs / 1e6 / n, sumWriteNs / 1e6 / n, sumWaitNs / 1e6 / n,
                    (sumFrameNs - sumRenderNs - sumTicksNs - sumWriteNs) / 1e6 / n));
            sumFrameNs = sumRenderNs = sumWriteNs = sumTicksNs = sumWaitNs = 0;
            lastProgressNs = now;
            lastProgressFrame = frameIndex;
        }
    }

    /** The moment of the recording being drawn, for effects of other mods that move by themselves (the animated sky). */
    private void publishClock(long t) {
        if (!finished && (settleStart == 0 || preview)) {
            System.getProperties().put("luka.replay.nanos", t);
        }
    }

    private void renderSubframe(long t) {
        shownT = t;
        publishClock(t);
        SoundTrack.at(t);
        InputBridge.at(rec, t);
        LukaBridge.at(rec, t);
        EnvoyBridge.at(rec, t);
        double g = rec.gameTimeAt(t);
        int target = (int) Math.floor(g);
        if (preview && target - ticksRun > FAST_JUMP_TICKS) {
            jumpTo(target);
        }
        quiet = preview && target - ticksRun > 3;
        int gen = restarts;
        try {
            // a click on the timeline is handled inside a tick: a jump back restarts the replay there, and the old
            // target means nothing after that (running on to it played the whole stretch again, with its sounds)
            while (ticksRun < target && gen == restarts && !finished) {
                tickOnce();
            }
        } finally {
            quiet = false;
        }
        if (gen != restarts || finished) {
            return;
        }
        processPackets(rec.packetCutoff(t));
        publishClock(t); // each packet set it to its own moment
        float partial = (float) (g - target);
        lastPartial = partial;
        EntityPlayerSP p = mc.thePlayer;
        if (p != null) {
            p.rotationYaw = p.prevRotationYaw = rec.yawAt(t);
            p.rotationPitch = p.prevRotationPitch = rec.pitchAt(t);
        }
        if (followsPath()) {
            double[] cam = path.view(g, partial);
            if (cam != null) {
                Freecam.setFov((float) cam[5]);
                Freecam.follow(cam[0], cam[1], cam[2], (float) cam[3], (float) cam[4]);
            }
        }
        Freecam.keepAim(partial);
        Freecam.apply();
        Timer timer = ((MinecraftAccessor) mc).subframe$getTimer();
        timer.renderPartialTicks = partial;
        mc.ingameGUI.prevVignetteBrightness = rec.vignetteAt(t);
        if (RenderJob.active() || Studio.open) {
            RenderLook.applyWorld(mc);
        }
        // chunk meshes build on other threads: draw until none were pending at the start of the last draw
        boolean idleBefore = chunks.idle();
        long rd0 = System.nanoTime();
        drawWorld(partial);
        if (useRt && drawChecks < 5) {
            drawChecks++;
            if (org.lwjgl.opengl.GL11.glGetInteger(0x8CA6) != rtFbo && !windowDependent) {
                windowDependent = true;
                if (rlog != null) {
                    rlog.important("frame " + frameIndex + ": this client draws straight into the game window; the render will wait while the window is minimised");
                }
            }
        }
        if (diagNext && rlog != null) {
            diagNext = false;
            rlog.important("frame " + frameIndex + ": after the game drew: " + glState());
        }
        if (!preview) {
            settleChunks(partial, idleBefore);
        }
        if (!preview && chunks.vulkanPending() >= 0) {
            settleVulkan(partial);
        }
        nsRender += System.nanoTime() - rd0;
    }

    /** A long jump forward in the viewer: everything up to a few seconds before the target without ticking the game. */
    private void jumpTo(int target) {
        // a long jump forward: the packets at once, only the last few seconds tick by tick (as when opening)
        long t0 = System.nanoTime();
        int cut = target - PREVIEW_PREROLL_TICKS;
        quiet = true;
        int skipped;
        try {
            skipped = fastForward(cut);
        } finally {
            quiet = false;
        }
        ticksRun = cut;
        SubFrameMod.LOG.info("[timing] jumped to tick " + cut + " (" + skipped + " packets skipped) in " + (System.nanoTime() - t0) / 1000000 + " ms");
    }

    /** One draw of the game. */
    private void drawWorld(float partial) {
        // throwaway frames before the first one: the camera visits a spot 24 blocks up and comes back (see cameraKick)
        net.minecraft.entity.Entity kicked = cameraKick > 0 ? mc.getRenderViewEntity() : null;
        if (kicked != null) {
            kicked.posY += 24;
            kicked.prevPosY += 24;
            kicked.lastTickPosY += 24;
        }
        try {
            mc.entityRenderer.updateCameraAndRender(partial, System.nanoTime());
        } finally {
            if (kicked != null) {
                kicked.posY -= 24;
                kicked.prevPosY -= 24;
                kicked.lastTickPosY -= 24;
                cameraKick--;
            }
        }
    }

    /** Waits until the chunk builders have made every mesh the picture is missing, and draws it again with them. */
    private void settleChunks(float partial, boolean idleBefore) {
        // The draw queued whatever chunk meshes were missing. Instead of redrawing the whole frame until they
        // are done, give the builders time and upload their results, then draw once more.
        for (int round = 0; round < 6 && !(idleBefore && chunks.idle()); round++) {
            long deadline = System.nanoTime() + 3_000_000_000L;
            int pumps = 0;
            while (!chunks.idle() && System.nanoTime() < deadline) {
                mc.renderGlobal.updateChunks(System.nanoTime() + 3_000_000L);
                fSettle++;
                if (chunks.stalled()) {
                    break; // nothing is being built and the list is stuck: the timeout handling below takes over
                }
                if (++pumps > 3) {
                    try {
                        Thread.sleep(1);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                if (pumps == 1500 && rlog != null) {
                    rlog.important("frame " + frameIndex + ": still waiting for chunk builders after 1500 polls | " + chunks.describe());
                }
            }
            if (!chunks.idle()) {
                // the builders did not settle within the deadline: waiting longer per frame would stall the render
                if (rlog != null) {
                    rlog.important("frame " + frameIndex + ": chunk list did not settle, not waiting for the chunk list any more in this render | " + chunks.describe());
                }
                if (rlog != null && !probed) {
                    probed = true;
                    rlog.important("frame " + frameIndex + ": " + chunks.probe());
                }
                chunks.giveUp();
            }
            idleBefore = chunks.idle();
            mc.entityRenderer.updateCameraAndRender(partial, System.nanoTime());
        }
    }

    /** The same for the Vulkan renderer, which builds its terrain while frames are drawn. */
    private void settleVulkan(float partial) {
        if (!vulkanNoted && rlog != null) {
            vulkanNoted = true;
            rlog.important("frame " + frameIndex + ": Vulkan renderer: each frame waits until the terrain in view is built");
        }
        // Vulkan builds terrain while frames are drawn: each draw schedules the sections in view and its own threads
        // build them. Draw until nothing is being built and no new section got finished, twice in a row, then the
        // picture is complete; one more draw makes sure the last finished sections are in it
        // a slow builder gets longer: up to 20 s for a frame while sections keep finishing (a big first build on a
        // slow machine took 12 s), 2 s otherwise
        long started = System.nanoTime(), deadline = started + 2_000_000_000L, hardDeadline = started + 20_000_000_000L;
        // Between two ticks nothing in the world changes: when the last picture was complete and the draw just made asked
        // for no section, this one is complete too and needs no second draw (most subframes)
        ChunkWait.vulkanSync();
        boolean same = vulkanSettled && ticksRun == vulkanTicks && packetIdx == vulkanPackets && !VULKAN_TWICE;
        vulkanTicks = ticksRun;
        vulkanPackets = packetIdx;
        int quiet = same ? 1 : 0, draws = 0, building, lastCompiled = vulkanCompiledAfter; // what the last frame's wait ended on
        chunks.vulkanWaitStart();
        int firstCompiled = -1;
        String why = "settled";
        while ((building = chunks.vulkanPending()) >= 0 && quiet < 2 && System.nanoTime() < deadline) {
            int compiled = chunks.vulkanCompiled();
            if (firstCompiled < 0) {
                firstCompiled = compiled;
            }
            if (compiled != lastCompiled && deadline < hardDeadline) {
                deadline = Math.min(hardDeadline, System.nanoTime() + 2_000_000_000L); // still finishing sections: keep going
            }
            if (building == 0 && compiled == lastCompiled) {
                quiet++;
            } else {
                quiet = 0;
                if (building > 0 && chunks.vulkanStalled(building)) {
                    why = "stuck";
                    break;
                }
            }
            lastCompiled = compiled;
            if (quiet >= 2) {
                break;
            }
            mc.entityRenderer.updateCameraAndRender(partial, System.nanoTime());
            ChunkWait.vulkanSync();
            draws++;
            fSettle++;
            if (draws > 2) {
                // Each draw here only asks for the sections in view, but the Vulkan renderer still queues the
                // whole scene for the graphics card and runs it at the next present: a big first build drew
                // about 64,000 times in 6 s and the present after it then took 9.6 s. A short pause per draw
                // leaves the builders the same time with a few hundred draws instead.
                try {
                    ChunkWait.pause(draws);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        vulkanCompiledAfter = chunks.vulkanCompiled();
        vulkanSettled = quiet >= 2;
        if (frameIndex < 5 && rlog != null) {
            rlog.line("frame " + frameIndex + ": Vulkan terrain wait: " + draws + " extra draws, sections finished " + firstCompiled + " -> "
                    + chunks.vulkanCompiled() + ", queued in view distance " + chunks.vulkanQueued() + ", "
                    + (System.nanoTime() >= deadline ? "time limit" : why));
        }
        if (quiet < 2 && System.nanoTime() >= deadline) {
            boolean off = chunks.vulkanTimedOut(firstCompiled >= 0 && chunks.vulkanCompiled() != firstCompiled);
            if (rlog != null) {
                rlog.important("frame " + frameIndex + ": Vulkan terrain still building after " + (System.nanoTime() - started) / 1_000_000L + " ms"
                        + (off ? "; not waiting for it any more in this render" : ""));
            }
        }
    }

    private void loadLiveFrames(int w, int h) throws java.io.IOException {
        File f = LiveCapture.liveFile(recFile);
        // streamed one frame at a time: a long recording's live frames do not fit in memory
        liveIn = new java.io.DataInputStream(new java.io.BufferedInputStream(new java.io.FileInputStream(f), 1 << 20));
        diffW = liveIn.readInt();
        diffH = liveIn.readInt();
        if (diffW != w || diffH != h) {
            throw new java.io.IOException("Window is " + w + "x" + h + " but live frames are "
                    + diffW + "x" + diffH + ": run the diff with the same window size");
        }
        diffLive = new byte[1][w * h * 3];
        diff = new FrameDiff(recFile);
        SubFrameMod.LOG.info("Diff: comparing the saved live frames of " + f.getName());
    }

    /** Renders exactly the live frame's moment as one unblended subframe and compares it with the saved live pixels. */
    private void diffStep() {
        int k;
        try {
            k = liveIn.readInt();
            liveIn.readFully(diffLive[0]);
        } catch (java.io.EOFException end) {
            logProbeSummary();
            SubFrameMod.LOG.info("DIFF RESULT: " + diff.finish());
            finish("diff finished");
            return;
        } catch (java.io.IOException e) {
            SubFrameMod.LOG.error("Reading live frames failed", e);
            finish("error");
            return;
        }
        renderSubframe(rec.frameApplied[k]);
        logProbeMismatch(k);
        diff.add(k, diffLive[0], LiveCapture.readFramebuffer(diffW, diffH), diffW, diffH);
    }

    private final int[] probeCounts = new int[Probe.SIZE];
    private final int[] probeLiveNonzero = new int[Probe.SIZE];
    private final int[] probeShown = new int[Probe.SIZE];
    private int probeFrames;

    /** Counts, per field, the frames whose camera / opponent state differs from the live game, and prints a few examples. */
    private void logProbeMismatch(int k) {
        double[] now = Probe.capture(lastPartial);
        probeFrames++;
        for (int i = 0; i < Probe.SIZE; i++) {
            double live = rec.frameProbe[k * Probe.SIZE + i];
            double tol = i == 3 || i == 4 ? 0.01 : 0.002;
            if (live != 0) {
                probeLiveNonzero[i]++;
            }
            if (Math.abs(live - now[i]) > tol) {
                probeCounts[i]++;
                if (i == 24 && probeShown[i] < 6) {
                    String liveCls = "?", nowCls = "?";
                    for (String key : rec.particles.keySet()) {
                        String c = key.split("[|]")[1];
                        if ((double) c.hashCode() == live) {
                            liveCls = c;
                        }
                        if ((double) c.hashCode() == now[i]) {
                            nowCls = c;
                        }
                    }
                    SubFrameMod.LOG.info("PROBE nearest particle class at frame " + k + ": live=" + liveCls + " replay=" + nowCls);
                }
                if (probeShown[i]++ < 3) {
                    SubFrameMod.LOG.info(String.format(java.util.Locale.ROOT,
                            "PROBE %s frame %d (ticksRun %d, g %.3f): live=%.4f replay=%.4f",
                            Probe.NAMES[i], k, ticksRun, rec.frameG[k], live, now[i]));
                }
            }
        }
    }

    /** Called for every particle the replayed game creates: restore the recorded random values if there is a match. */
    boolean particle(net.minecraft.client.particle.EntityFX fx) throws IllegalAccessException {
        ParticleState.Rec r = null;
        for (int dt : new int[]{0, -1, 1}) {
            // ambient potion swirls pick their spot from the player's own random stream, which a replay cannot
            // reproduce, so they get a wide search; everything else spawns at a precise place
            double radius = fx instanceof net.minecraft.client.particle.EntitySpellParticleFX ? 2.5 : 0.6;
            r = rec.takeParticle(ticksRun + dt, fx.getClass().getName(), fx.posX, fx.posY, fx.posZ, radius);
            if (r != null) {
                break;
            }
        }
        int[] stat = particleStats.get(fx.getClass().getSimpleName());
        if (stat == null) {
            stat = new int[2];
            particleStats.put(fx.getClass().getSimpleName(), stat);
        }
        stat[r == null ? 1 : 0]++;
        if (r == null) {
            if (particlesUnmatched++ < 0) {
                String cls = fx.getClass().getName();
                StringBuilder near = new StringBuilder();
                for (String k : rec.particles.keySet()) {
                    String[] parts = k.split("[|]");
                    if (parts[1].equals(cls) && Math.abs(Integer.parseInt(parts[0]) - ticksRun) <= 2 && near.length() < 300) {
                        near.append(' ').append(k.replace(cls, "C"));
                    }
                }
                SubFrameMod.LOG.info("PARTICLE UNMATCHED " + ParticleState.key(ticksRun, fx).replace(cls, "C") + " near:" + near);
            }
            // the recording is the authority for particle types it contains: an unclaimed replay spawn is a random
            // extra, and the real ones that the replay failed to make are rebuilt from the recording
            String c = fx.getClass().getName();
            return !(rec.classSeen.contains(c) && !rec.nonInjectable.contains(c));
        }
        particlesMatched++;
        ParticleState.apply(r, fx);
        ParticleState.reseed(fx, r.seed);
        return true;
    }

    /** Particle bookkeeping of a render, written to the render log: what the recording had and what the replay made of it. */
    private void logParticleSummary() {
        if (rlog == null) {
            return;
        }
        int recorded = 0, injectable = 0;
        java.util.TreeMap<String, int[]> byClass = new java.util.TreeMap<String, int[]>();
        for (java.util.Map.Entry<String, java.util.ArrayList<ParticleState.Rec>> e : rec.particles.entrySet()) {
            String cls = e.getKey().split("[|]")[1];
            cls = cls.substring(cls.lastIndexOf('.') + 1);
            int[] c = byClass.get(cls);
            if (c == null) {
                c = new int[2];
                byClass.put(cls, c);
            }
            c[0] += e.getValue().size();
            for (ParticleState.Rec r : e.getValue()) {
                recorded++;
                if (r.injectable) {
                    injectable++;
                    c[1]++;
                }
            }
        }
        rlog.important("PARTICLES in the recording not yet claimed at the end: " + recorded + " (" + injectable + " can be rebuilt); by class (count/rebuildable): "
                + describe(byClass));
        rlog.important("PARTICLES replay: matched with a recorded one=" + particlesMatched + ", spawned with no recorded match=" + particlesUnmatched
                + ", rebuilt from the recording=" + particlesInjected + ", rebuild failed=" + particlesInjectFailed
                + ", emitters injected=" + emittersInjected + ", particle setting=" + mc.gameSettings.particleSetting
                + ", effect renderer=" + mc.effectRenderer.getClass().getSimpleName());
        for (java.util.Map.Entry<String, int[]> e : particleStats.entrySet()) {
            rlog.line("  spawned " + e.getKey() + ": matched=" + e.getValue()[0] + " unmatched=" + e.getValue()[1]);
        }
    }

    private static String describe(java.util.Map<String, int[]> m) {
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, int[]> e : m.entrySet()) {
            sb.append(e.getKey()).append('=').append(e.getValue()[0]).append('/').append(e.getValue()[1]).append(' ');
        }
        return sb.toString();
    }

    private void logProbeSummary() {
        SubFrameMod.LOG.info("PARTICLES matched=" + particlesMatched + " unmatched=" + particlesUnmatched
                + " emittersInjected=" + emittersInjected + " particlesRebuilt=" + particlesInjected
                + " rebuildFailed=" + particlesInjectFailed);
        int emitTotal = 0, emitConsumed = 0;
        for (java.util.List<int[]> l : rec.emitters.values()) {
            for (int[] e : l) {
                emitTotal++;
                emitConsumed += e[2];
            }
        }
        SubFrameMod.LOG.info("EMITTERS recorded=" + emitTotal + " consumed(seen or injected)=" + emitConsumed);
        java.util.TreeMap<String, Integer> recorded = new java.util.TreeMap<String, Integer>();
        for (java.util.Map.Entry<String, java.util.ArrayList<ParticleState.Rec>> e : rec.particles.entrySet()) {
            String cls = e.getKey().split("[|]")[1];
            cls = cls.substring(cls.lastIndexOf('.') + 1);
            Integer c = recorded.get(cls);
            recorded.put(cls, (c == null ? 0 : c) + e.getValue().size());
        }
        SubFrameMod.LOG.info("PARTICLES left unclaimed in recording (by class, after replay): " + recorded);
        for (java.util.Map.Entry<String, int[]> e : particleStats.entrySet()) {
            SubFrameMod.LOG.info("PARTICLE CLASS " + e.getKey() + " matched=" + e.getValue()[0] + " unmatched=" + e.getValue()[1]);
        }
        StringBuilder sb = new StringBuilder("PROBE SUMMARY over " + probeFrames + " frames, mismatches:");
        for (int i = 0; i < Probe.SIZE; i++) {
            sb.append(' ').append(Probe.NAMES[i]).append('=').append(probeCounts[i]);
        }
        SubFrameMod.LOG.info(sb.toString());
        SubFrameMod.LOG.info("PROBE live frames where the value was non-zero: pHurt=" + probeLiveNonzero[12]
                + " zHurt=" + probeLiveNonzero[10] + " using(blocking)=" + probeLiveNonzero[18] + " of " + probeFrames);
    }

    /**
     * OptiFine prints "OpenGL Error" lines into the chat when the game's own drawing raises one. They would end up in
     * the video, and the render log already records GL errors, so they are switched off while rendering.
     */
    private void speedUpChunkBuilding(boolean on) {
        try {
            java.lang.reflect.Field f = GameSettings.class.getField("ofChunkUpdates");
            if (on) {
                savedChunkUpdates = f.getInt(mc.gameSettings);
                f.setInt(mc.gameSettings, 5);
            } else if (savedChunkUpdates != null) {
                f.setInt(mc.gameSettings, savedChunkUpdates);
            }
        } catch (Throwable ignored) {
            // OptiFine not installed: vanilla has no such limit
        }
    }

    private void muteGlErrorChat(boolean mute) {
        try {
            java.lang.reflect.Field f = GameSettings.class.getField("ofShowGlErrors");
            if (mute) {
                savedShowGlErrors = f.getBoolean(mc.gameSettings);
                f.setBoolean(mc.gameSettings, false);
            } else if (savedShowGlErrors != null) {
                f.setBoolean(mc.gameSettings, savedShowGlErrors);
            }
        } catch (Throwable ignored) {
            // OptiFine not installed
        }
    }

    private void finish(String why) {
        if (blurDt > 0) {
            setBlurClock(0);
            blurDt = 0;
        }
        if (motionBlurPaused) {
            motionBlurPaused = false;
            setLukaMotionBlur(true);
            SubFrameMod.LOG.info("[render] luka Motion Blur is back on");
        }
        Freecam.exit();
        LookBridge.play(null);
        ZoomBridge.play(null);
        RecordedChat.open = null;
        viewerView = -1;
        if (viewBefore >= 0) {
            mc.gameSettings.thirdPersonView = viewBefore;
            viewBefore = -1;
        }
        if (finished) {
            return;
        }
        finished = true;
        active = null;
        System.getProperties().remove("luka.replay.nanos");
        HandBridge.end();
        RenderLook.weatherGone();
        keepPointerVisible();
        lastFinish = why;
        InputBridge.end();
        LukaBridge.end();
        EnvoyBridge.end();
        Determinism.active = false;
        DynamicFps.resume();
        SubFrameMod.LOG.info("Replay " + why + " after " + frameIndex + " frames"
                + (firstFrameAt == 0 || frameIndex < 2 ? "" : String.format(java.util.Locale.ROOT, ", %.1f ms each",
                        (System.nanoTime() - firstFrameAt) / 1e6 / (frameIndex - 1))));
        if (!preview && !diffMode) {
            try {
                logParticleSummary();
            } catch (Throwable t) {
                SubFrameMod.LOG.warn("Could not write the particle summary: " + t);
            }
        }
        if (rlog != null) {
            rlog.important("render " + why + " after " + frameIndex + " frames");
            rlog.close();
            rlog = null;
        }
        if (sink != null) {
            sink.close();
            String broken = writeFailure != null ? writeFailure : sink.failure();
            if (broken != null) {
                lastFinish = "failed: " + broken;
                SubFrameMod.LOG.error("[render] the video is not complete: " + broken);
                ReplayManagerScreen.notice = "The last render failed: " + broken;
            }
            boolean png = sink instanceof PngSink;
            File frames = new File(outFile.getParentFile(), outFile.getName().replaceAll("\\.mp4$", "") + "-frames");
            // studio picture strips need no sound (it was about 10 MB per minute of recording)
            SoundTrack.end(png ? null : outFile, png && !RenderJob.thumbs ? new File(frames, "sound.wav") : null, frameIndex / (double) outFps,
                    SubFrameMod.ffmpegPath);
        } else {
            SoundTrack.current = null;
        }
        if (acc != null) {
            acc.delete();
        }
        if (downscaler != null) {
            downscaler.delete();
            downscaler = null;
        }
        deleteRenderTarget();
        if (liveIn != null) {
            try {
                liveIn.close();
            } catch (java.io.IOException ignored) {
            }
        }
        ((MinecraftAccessor) mc).subframe$setTimer(savedTimer);
        GameSettings gs = mc.gameSettings;
        if (overrodeSettings) {
            gs.fovSetting = savedFov;
            gs.renderDistanceChunks = savedRenderDistance;
            gs.viewBobbing = savedBob != 0;
        }
        muteGlErrorChat(false);
        speedUpChunkBuilding(false);
        if (savedFboEnable != null) {
            mc.gameSettings.fboEnable = savedFboEnable;
            try {
                mc.getFramebuffer().deleteFramebuffer();
            ((MinecraftAccessor) mc).subframe$resize(
                        Math.max(1, Display.getWidth()), Math.max(1, Display.getHeight()));
            } catch (Throwable t) {
                SubFrameMod.LOG.warn("Could not restore the game framebuffer setting: " + t);
            }
            savedFboEnable = null;
        }
        gs.hideGUI = savedHideGui;
        gs.limitFramerate = savedFramerate;
        gs.enableVsync = savedVsync;
        Display.setVSyncEnabled(savedVsync);
        System.clearProperty("luka.rendering");
        if (customSize) {
            customSize = false;
            mc.gameSettings.guiScale = savedGuiScale;
            System.clearProperty("luka.render.guiRatio");
            try {
                ((MinecraftAccessor) mc).subframe$resize(Math.max(1, Display.getWidth()), Math.max(1, Display.getHeight()));
            } catch (Throwable t) {
                SubFrameMod.LOG.warn("Could not set the game back to the window size: " + t);
            }
        }
        Display.setTitle(savedTitle != null ? savedTitle : "Minecraft 1.8.9");
        if (channel != null) {
            channel.close();
        }
        mc.loadWorld(null);
        if (Studio.open) {
            // the studio moves to another recording, or shows its timeline with nothing loaded
            mc.displayGuiScreen(new StudioScreen());
        } else if (returnToManager) {
            returnToManager = false;
            mc.displayGuiScreen(new ReplayManagerScreen(new GuiMainMenu()));
        } else {
            mc.displayGuiScreen(new GuiMainMenu());
        }
    }
}
