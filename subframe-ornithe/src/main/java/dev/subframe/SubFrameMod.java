package dev.subframe;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.particle.EffectRenderer;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.network.NetworkManager;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.input.Keyboard;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.Properties;

/** Fabric/Ornithe entrypoint and guarded bridge used by the mixin platform hooks. */
public final class SubFrameMod implements ClientModInitializer {
    public static final String MOD_ID = "subframe";
    static final Logger LOG = LogManager.getLogger("SubFrame");

    static int gpuQp = 14;
    static boolean crosshairOverlay = true;
    /** High-fps (over H.264's limit) GPU exports use HEVC; true = lossless (big files), false = constant quality; both 4:2:0. */
    static boolean hevcLossless = true;
    static int clientMenuKey = Keyboard.KEY_RSHIFT;
    static volatile long lastBeat;
    static int outputFps = 60;

    /**
     * With subframes on (Motion blur ON) a video is 30 or 60 fps; going above that needs Motion blur
     * off (raw frames). Typed or saved values snap to the nearer of the two.
     */
    static final int[] BLEND_FPS = {30, 60};

    static int blendFps(int fps) {
        return fps <= 45 ? 30 : 60;
    }

    /** The video fps allowed with the current Motion blur setting. */
    static int allowedFps(int fps) {
        return blend ? blendFps(fps) : fps;
    }
    static int subframes = 64;
    /** Intensity of the in-mod frame blending: how many output frame intervals each frame's subframes span (0.05 to 2). */
    static double shutter = 0.5;
    /** How the subframes of one frame are weighted (BlendPlan.WEIGHTINGS). */
    static String weighting = "equal";
    static int warmupFrames = 60;
    static boolean exportVideo = true;
    static boolean blend = true;
    static boolean outputPng;
    /** Upright videos keep the in-game overlay out of the parts phone apps cover with their buttons (PhoneFrame). */
    static boolean phoneSafeArea = true;
    static int maxSeconds;
    static String rawEncoderArgs = Encoders.CPU_RAW;
    static boolean useRecordedSettings;
    static boolean asyncReadback = true;
    static boolean disableVignette;
    static boolean autoRecord;
    static boolean showIndicator = true;
    /** Chests and other containers the recorded player opened are drawn over the replay picture (and so in renders). */
    static boolean showContainers = true;
    /** Discord compatibility for rendered videos (Encoders.discordArgs), and the size a blended render aims under. */
    static boolean discord = false;
    static int discordMb = 10;
    /** The highest frame rate a video for Discord has. */
    static final int DISCORD_FPS = 60;

    /** Whether the chosen frame rate goes with Discord: with motion blur always, raw frames only up to {@link #DISCORD_FPS}. */
    static boolean discordFits() {
        return allowedFps(outputFps) <= DISCORD_FPS;
    }

    /** Discord is chosen and the frame rate allows it. The choice itself is kept for when the rate is lower again. */
    static boolean discordOn() {
        return discord && discordFits();
    }
    /** The sizes the Discord size button steps through: Discord's free limit, then common Nitro and server limits. */
    static final int[] DISCORD_SIZES = {10, 25, 50, 100, 500};
    static boolean captureLive = Boolean.getBoolean("subframe.diff");
    static int liveStride = 8;
    static String ffmpegPath = "ffmpeg";
    /** Record the desktop's sound (every program but the game) beside recordings (Windows). */
    static volatile boolean recordDesktop = false;
    /** Microphone recorded beside recordings: "" off, "default" the system's default, else a device id. */
    static volatile String micDevice = "";
    /** The chosen microphone's name, shown when it is not plugged in. */
    static volatile String micName = "";
    /** Volumes (0..2) of the game sound, desktop audio and microphone in the viewer and its renders. */
    static volatile float volGame = 1f, volDesktop = 1f, volMic = 1f;
    /** Where rendered videos go; empty: next to the recording (the subframe folder). */
    static String videoDir = "";

    /** The folder a recording's videos are written to and looked for in. */
    static java.io.File videoDirFor(java.io.File recording) {
        String d = videoDir == null ? "" : videoDir.trim();
        if (!d.isEmpty()) {
            java.io.File f = new java.io.File(d);
            f.mkdirs();
            if (f.isDirectory()) {
                return f;
            }
        }
        return SideFiles.videos(recording);
    }
    static String encoderArgs = Encoders.CPU_BLENDED;
    static String encoderMode = "auto";
    /** Linux VAAPI render node for AMD/Intel GPU encoding; empty = the first /dev/dri/renderD* there is. */
    static String vaapiDevice = "";
    /** Render size; 0 = the game window's size. Set in the replay menu (presets or typed), kept in subframe.properties. */
    static int renderWidth, renderHeight;
    /** Render scale (supersampling): frames are drawn this many times bigger, then shrunk to the video size (Downscaler). */
    static int renderScale = 1;
    /** For a render in the background game: the GUI scale factor and window height of the game that asked for it
     *  (0 = not known: the render game's own window is used). */
    static int jobGuiFactor, jobGuiHeight;
    /** The player's own render settings from before they picked a preset ("fps;blend;subframes;intensity;weighting"), "" = none. */
    static String customPreset = "";
    /** The replay tour was shown (it shows by itself the first time a replay opens). */
    static boolean replayTourSeen;

    static final KeyBinding startKey = new KeyBinding("Start recording", Keyboard.KEY_F6, "SubFrame");
    static final KeyBinding stopKey = new KeyBinding("Stop recording", Keyboard.KEY_F7, "SubFrame");
    static final KeyBinding managerKey = new KeyBinding("Open replay manager", Keyboard.KEY_F8, "SubFrame");

    private static final java.util.Map<String, Integer> PROBLEMS = new java.util.HashMap<String, Integer>();
    private static boolean keysRegistered;
    private static boolean effectRendererWarned;

    @Override
    public void onInitializeClient() {
        try {
            loadTestSettings();
            loadConfig();
            if (!RenderJob.active()) {
                TakeRescue.atStart(new File(Minecraft.getMinecraft().mcDataDir, "subframe"));
                SideFiles.tidyLater(new File(Minecraft.getMinecraft().mcDataDir, "subframe"));
            }
            if (SelfTest.enabled()) {
                selfTest = new SelfTest();
            }
            LOG.info("SubFrame Ornithe initialized");
        } catch (Throwable t) {
            problem("initialize", t);
        }
    }

    static void problem(String where, Throwable t) {
        Integer n = PROBLEMS.get(where);
        n = n == null ? 1 : n + 1;
        PROBLEMS.put(where, n);
        if (n <= 3) {
            LOG.error("SubFrame error in " + where + " (occurrence " + n + "), carrying on", t);
        }
        if (n == 1 && where.startsWith("onRender") && Replay.active != null) {
            try {
                Replay.abort();
            } catch (Throwable ignored) {
            }
        }
    }

    public static void onLoginSuccess(NetworkManager manager) {
        try {
            Recorder.start(manager);
        } catch (Throwable t) {
            problem("onConnect", t);
        }
    }

    /** Instant replay (luka's Instant Replay card): keep the last {@link #instantSeconds} of play, saved by a key. */
    static volatile boolean instantReplay;
    static volatile int instantSeconds = 90;

    /** Called by luka's Instant Replay card every tick: on or off, and how many seconds a clip keeps (10..600). */
    public static void instantReplay(boolean on, int seconds) {
        instantReplay = on;
        instantSeconds = Math.max(10, Math.min(600, seconds));
    }

    /** Called by luka's Instant Replay card when its key is pressed: saves the last seconds as subframe/clip-<time>.sfr. */
    public static void saveClip() {
        Recorder.saveClipKey();
    }

    /** Whether the desktop sound and a microphone can be recorded here (Windows and 64-bit Linux). */
    public static boolean audioSupported() {
        return AudioTracks.SUPPORTED;
    }

    /** Desktop sound recorded beside recordings and instant replay clips (luka's Instant Replay card sets it). */
    public static boolean recordDesktop() {
        return recordDesktop;
    }

    public static void recordDesktop(boolean on) {
        if (recordDesktop == on) {
            return;
        }
        recordDesktop = on;
        saveConfig();
        Recorder.audioSettingsChanged();
    }

    /** The microphone choices by name: Off, System default, then each microphone found (listed in the background). */
    public static String[] micChoices() {
        AudioTracks.listMicsOnce();
        java.util.List<String> names = new java.util.ArrayList<String>();
        names.add(AudioTracks.micName(""));
        names.add(AudioTracks.micName("default"));
        for (String[] m : AudioTracks.mics) {
            if (!names.contains(m[1])) {
                names.add(m[1]);
            }
        }
        String current = AudioTracks.micName(micDevice);
        if (!names.contains(current)) {
            names.add(current);
        }
        return names.toArray(new String[0]);
    }

    /** The chosen microphone's name ("Off" when none). */
    public static String micChoice() {
        return AudioTracks.micName(micDevice);
    }

    /** Picks the microphone by one of the names from {@link #micChoices()}. */
    public static void micChoice(String name) {
        String id = null;
        if (AudioTracks.micName("").equals(name)) {
            id = "";
        } else if (AudioTracks.micName("default").equals(name)) {
            id = "default";
        } else {
            for (String[] m : AudioTracks.mics) {
                if (m[1].equals(name)) {
                    id = m[0];
                    break;
                }
            }
        }
        if (id == null || id.equals(micDevice)) {
            return; // the chosen one is not plugged in now: kept
        }
        micDevice = id;
        micName = id.isEmpty() || "default".equals(id) ? "" : name;
        saveConfig();
        Recorder.audioSettingsChanged();
    }

    /**
     * While a replay is shown or rendered: the frame rate the player had when it was recorded, at the moment being shown
     * (luka's FPS counter shows this instead of the replay's own drawing speed). -1 otherwise.
     */
    public static int replayFps() {
        try {
            return Replay.recordedFps();
        } catch (Throwable notReady) {
            return -1;
        }
    }

    /**
     * The clock for the enchantment shine: the recorded time while a replay is shown or rendered, the game's wall clock
     * otherwise. Vanilla scrolls the shine by {@code Minecraft.getSystemTime()}, which in a render runs at the render's
     * speed instead of the video's, so at high frame rates the shine raced and jumped. luka's cbui uses this too.
     */
    public static long glintMillis() {
        long t;
        try {
            t = Replay.shownMillis();
        } catch (Throwable notReady) {
            t = -1;
        }
        return t >= 0 ? t : net.minecraft.client.Minecraft.getSystemTime();
    }

    /** luka's HUD clock in a replay (chroma, blinking): the shown moment in ms, -1 with no replay open. */
    public static long replayMillis() {
        try {
            return Replay.shownMillis();
        } catch (Throwable notReady) {
            return -1;
        }
    }

    /** When the shown moment of the replay was recorded (epoch ms) for luka's Clock box; -1 with no replay or unknown. */
    public static long replayWallMillis() {
        try {
            return Replay.recordedWallMillis();
        } catch (Throwable notReady) {
            return -1;
        }
    }

    public static void onDisconnect() {
        try {
            Recorder.stop();
        } catch (Throwable t) {
            problem("onDisconnect", t);
        }
    }

    /** A network connection closed: the recorder stops only when it is the game's own one. */
    public static void onDisconnect(NetworkManager closed) {
        try {
            Recorder.stopFor(closed);
        } catch (Throwable t) {
            problem("onDisconnect", t);
        }
    }

    public static void onClientTickStart() {
        try {
            lastBeat = System.nanoTime();
            Recorder recorder = Recorder.active;
            if (recorder != null) {
                recorder.onTickStart();
            }
        } catch (Throwable t) {
            problem("onClientTickStart", t);
        }
    }

    public static void onClientTickEnd() {
        try {
            lastBeat = System.nanoTime();
            if (selfTest != null) {
                selfTest.onTick();
            }
            RenderJob.tick();
            RenderServer.tick();
            Studio.tick();
            Minecraft mc = Minecraft.getMinecraft();
            registerKeys(mc);
            if (mc.effectRenderer != null && !(mc.effectRenderer instanceof DeterministicEffectRenderer)) {
                if (mc.effectRenderer.getClass() == EffectRenderer.class) {
                    mc.effectRenderer = new DeterministicEffectRenderer(mc.theWorld, mc.getTextureManager());
                } else if (!effectRendererWarned) {
                    effectRendererWarned = true;
                    LOG.warn("Another mod replaced the particle renderer; particle matching is disabled");
                }
            }
            Recorder recorder = Recorder.active;
            if (recorder != null) {
                recorder.onTick();
            }
            while (startKey.isPressed()) {
                Recorder.startKey();
            }
            while (stopKey.isPressed()) {
                Recorder.stopKey();
            }
            // a menu screen is open on the title screen, and the game only feeds key bindings while none is: poll the key
            boolean managerDown = org.lwjgl.input.Keyboard.isKeyDown(managerKey.getKeyCode());
            if (managerDown && !managerWasDown && mc.theWorld == null && mc.currentScreen instanceof GuiMainMenu) {
                ReplayManagerScreen.open();
            }
            managerWasDown = managerDown;
            while (managerKey.isPressed()) {
                if (mc.theWorld == null && (mc.currentScreen instanceof GuiMainMenu || mc.currentScreen == null)) {
                    ReplayManagerScreen.open();
                }
            }
        } catch (Throwable t) {
            problem("onClientTickEnd", t);
        }
    }

    public static void onRenderStart() {
        try {
            if (selfTest != null) {
                selfTest.onRenderStart();
            }
            lastBeat = System.nanoTime();
            Recorder recorder = Recorder.active;
            if (recorder != null) {
                recorder.onRenderStart();
            }
            if (Replay.active != null) {
                Replay.keepPointerVisible();
            }
            holdGame();
            if (!renderGame()) {
                AudioPlayer.frame();
            } else {
                BackgroundRender.hideOwnWindow();
            }
        } catch (Throwable t) {
            problem("onRenderStart", t);
        }
    }

    public static void onRenderEnd(float partialTick) {
        try {
            lastBeat = System.nanoTime();
            Recorder recorder = Recorder.active;
            if (recorder != null) {
                recorder.onFrame(partialTick);
            }
            Replay replay = Replay.active;
            if (replay != null) {
                if (gameHeld) { // the game's own drawing asks for it too, and the video's frames go through that
                    Minecraft.getMinecraft().skipRenderWorld = false;
                }
                replay.frames();
            }
            TimelineShots.frameEnd(recorder != null && recorder.keeps() ? recorder : null);
            ReplayCovers.frame();
        } catch (Throwable t) {
            problem("onRenderEnd", t);
        }
    }

    /** True when this subframe goes without the overlay. */
    public static boolean holdHud() {
        Replay r = Replay.active;
        return r != null && r.holdHud();
    }

    private static boolean gameHeld;

    /** While a render draws its own frames the game draws none in between: nobody sees them and they cost as much. */
    private static void holdGame() {
        Replay r = Replay.active;
        boolean hold = r != null && r.drawsForGame();
        if (hold || gameHeld) {
            Minecraft.getMinecraft().skipRenderWorld = hold;
        }
        gameHeld = hold;
    }

    /** The view is finished and the HUD comes next. */
    public static void beforeHud() {
        try {
            TimelineShots.beforeHud();
        } catch (Throwable t) {
            problem("beforeHud", t);
        }
    }

    public static void renderIndicator() {
        RecIndicator.render();
    }

    /** From the HUD hook: the container the recorded player has open, drawn over the replay picture. */
    public static void drawRecordedContainer(float partialTick) {
        Replay r = Replay.active;
        if (r != null) {
            r.drawRecordedContainer(partialTick);
        }
    }

    private static long lastCrosshairProbe;

    /** Replay diagnostics: once a second, whether the game asked to draw the crosshair and what it answered. */
    public static void probeCrosshair(boolean visible) {
        try {
            if (Replay.active == null) return;
            long now = System.currentTimeMillis();
            if (now - lastCrosshairProbe < 1000) return;
            lastCrosshairProbe = now;
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
            LOG.info("[crosshair-probe] showCrosshair=" + visible + " screen=" + (mc.currentScreen == null ? "none" : mc.currentScreen.getClass().getName())
                    + " thirdPerson=" + mc.gameSettings.thirdPersonView + " hideGUI=" + mc.gameSettings.hideGUI
                    + " spectator=" + (mc.playerController != null && mc.playerController.isSpectator()));
        } catch (Throwable ignored) {
        }
    }

    public static boolean shouldCancelCrosshair() {
        return CrosshairOverlay.shouldCancelVanilla() || lookHides("crosshair");
    }

    /** A background render hides this (hud, hand, crosshair, chat, scoreboard, nametags): RenderLook, render jobs only. */
    public static boolean lookHides(String what) {
        if (!RenderJob.active()) {
            return false;
        }
        switch (what) {
            case "hud":
                return RenderLook.hideHud;
            case "hand":
                return RenderLook.hideHand;
            case "crosshair":
                return RenderLook.hideCrosshair;
            case "chat":
                return RenderLook.hideChat;
            case "scoreboard":
                return RenderLook.hideScoreboard;
            case "nametags":
                return RenderLook.hideNametags;
            default:
                return false;
        }
    }

    /** This game is a background render game (it must not save the player's options). */
    public static boolean inRenderJob() {
        return RenderJob.active();
    }

    public static void onEntityJoined(Entity entity, World world) {
        Determinism.onEntityJoin(entity, world);
    }

    /** A sound only this client plays for its own player (EntityPlayerSPSoundMixin, mining hits): recorded as a sound packet. */
    public static void onOwnSound(String name, double x, double y, double z, float volume, float pitch) {
        Recorder r = Recorder.active;
        if (r != null && name != null && Replay.active == null) {
            r.ownPacket(new net.minecraft.network.play.server.S29PacketSoundEffect(name, x, y, z, volume, pitch));
        }
    }

    /** The game started a sound (SoundManagerMixin): noted for the sound track while a replay renders. */
    /** The viewer is catching up (opening, a jump): no sounds, they would all play at once. */
    public static boolean soundsHeld() {
        return Replay.quiet;
    }

    /** A replay swaps worlds (opening, a jump back): the game's loading screen and its forced GC are skipped then. */
    /** True while a replay is open: the game's own mouse grab and release are skipped (see Replay.holdsPointer). */
    public static boolean keepPauseMenuShut() {
        return Replay.keepPauseMenuShut();
    }

    public static boolean replayHoldsPointer() {
        return Replay.holdsPointer();
    }

    /** The game is adding a chat line the server sent (true) or is done with it (false). */
    public static void serverChatLine(boolean on) {
        RecordedChat.serverLine(on);
    }

    /** A chat line was added (GuiNewChatReplayMixin). */
    public static void chatLineShown(net.minecraft.util.IChatComponent line, int id) {
        try {
            RecordedChat.onLine(line, id);
        } catch (Throwable t) {
            LOG.warn("Could not record a chat line: " + t);
        }
    }

    /** The recording player's open chat box, drawn over a replay's HUD. */
    public static void drawRecordedChat() {
        try {
            RecordedChat.draw();
        } catch (Throwable t) {
            LOG.warn("Could not draw the recorded chat box: " + t);
        }
    }

    /** True while a replay shows the recording player's chat box open. */
    public static boolean recordedChatOpen() {
        return Replay.active != null && RecordedChat.open != null;
    }

    /** True while a replay is watched: the player moves only as recorded (MovementInputReplayMixin). */
    public static boolean replayHoldsPlayer() {
        return Replay.active != null;
    }

    /** True while a replay of a clip without the recorded hand raise is being watched (ItemRendererReplayMixin). */
    public static boolean replayWithoutHand() {
        return Replay.active != null && !Replay.handRecorded;
    }

    public static boolean replaySwapsWorld() {
        return Replay.loadingWorld || Replay.active != null;
    }

    public static void onSoundStarted(net.minecraft.client.audio.ISound sound) {
        if (SoundTrack.current != null) SoundTrack.onSound(sound);
    }

    /** The player placed or broke a block on the client (PlayerControllerMPMixin): recorded at once, see Recorder.ownBlock. */
    public static void onOwnBlock(World world, net.minecraft.util.BlockPos pos) {
        Recorder r = Recorder.active;
        if (r != null && world != null && pos != null) r.ownBlock(world, pos);
    }

    /** The own block broke: its particles and sound, which the server sends to everyone but the breaker. */
    public static void onOwnBlockBroken(World world, net.minecraft.util.BlockPos pos, net.minecraft.block.state.IBlockState was) {
        Recorder r = Recorder.active;
        if (r != null && pos != null && was != null && was.getBlock().getMaterial() != net.minecraft.block.material.Material.air)
            r.ownPacket(new net.minecraft.network.play.server.S28PacketEffect(2001, pos, net.minecraft.block.Block.getStateId(was), false));
    }

    /** A crack stage on the client world; only the player's own ones are recorded (others' come as packets already). */
    public static void onBreakProgress(World world, int breakerId, net.minecraft.util.BlockPos pos, int progress) {
        Recorder r = Recorder.active;
        if (r == null || world == null || !world.isRemote || pos == null) return;
        net.minecraft.client.entity.EntityPlayerSP me = Minecraft.getMinecraft().thePlayer;
        if (me == null || breakerId != me.getEntityId() || Minecraft.getMinecraft().theWorld != world) return;
        r.ownPacket(new net.minecraft.network.play.server.S25PacketBlockBreakAnim(breakerId, pos, progress));
    }

    public static void onWorldLoaded(World world) {
        Determinism.onWorldLoad(world);
    }

    private static void registerKeys(Minecraft mc) {
        if (keysRegistered || mc.gameSettings == null) {
            return;
        }
        // options.txt was read before these keys existed: take their saved codes from it, or they come back as the defaults every start
        for (KeyBinding key : new KeyBinding[] {startKey, stopKey, managerKey}) {
            try {
                File options = new File(mc.mcDataDir, "options.txt");
                if (!options.isFile()) break;
                String prefix = "key_" + key.getKeyDescription() + ":";
                for (String line : java.nio.file.Files.readAllLines(options.toPath(), java.nio.charset.StandardCharsets.UTF_8)) {
                    if (line.startsWith(prefix)) {
                        key.setKeyCode(Integer.parseInt(line.substring(prefix.length()).trim()));
                        break;
                    }
                }
            } catch (Exception ignored) {
                // keep the default
            }
        }
        KeyBinding[] old = mc.gameSettings.keyBindings;
        KeyBinding[] all = Arrays.copyOf(old, old.length + 3);
        all[old.length] = startKey;
        all[old.length + 1] = stopKey;
        all[old.length + 2] = managerKey;
        mc.gameSettings.keyBindings = all;
        KeyBinding.resetKeyBindingArrayAndHash();
        keysRegistered = true;
    }

    static SelfTest selfTest;
    private static boolean managerWasDown;

    /** Developer hook: <gameDir>/subframe/selftest.properties becomes system properties for the automated checks. */
    private static void loadTestSettings() {
        File f = new File(FabricLoader.getInstance().getGameDir().toFile(), "subframe/selftest.properties");
        if (!f.isFile()) {
            return;
        }
        try (FileInputStream in = new FileInputStream(f)) {
            Properties p = new Properties();
            p.load(in);
            for (String k : p.stringPropertyNames()) {
                System.setProperty(k, p.getProperty(k));
            }
            LOG.info("Loaded " + p.size() + " test settings from " + f.getName());
        } catch (Exception e) {
            LOG.warn("Could not read " + f, e);
        }
    }

    static File configFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("subframe.properties").toFile();
    }

    /** True in the background game that renders for the studio and the launcher (never plays sound out loud). */
    static boolean renderGame() {
        return System.getProperty(RenderServer.PROPERTY) != null || Boolean.getBoolean("subframe.renderGame");
    }

    private static float volume(Properties p, String key) {
        try {
            return Math.max(0f, Math.min(2f, Float.parseFloat(p.getProperty(key, "1").trim())));
        } catch (NumberFormatException e) {
            return 1f;
        }
    }

    private static void loadConfig() {
        File file = configFile();
        Properties p = new Properties();
        if (file.isFile()) {
            try (FileInputStream in = new FileInputStream(file)) {
                p.load(in);
            } catch (Exception e) {
                LOG.warn("Could not read " + file, e);
            }
        }
        outputFps = integer(p, "outputFps", outputFps, 1, 1_000_000);
        subframes = integer(p, "subframes", subframes, 1, 4096);
        shutter = BlendPlan.clampIntensity(decimal(p, "shutter", shutter));
        weighting = BlendPlan.normalizeName(p.getProperty("weighting", weighting));
        warmupFrames = integer(p, "warmupFrames", warmupFrames, 0, 1000);
        maxSeconds = integer(p, "maxSeconds", maxSeconds, 0, 100000);
        gpuQp = integer(p, "gpuQuality", gpuQp, 1, 51);
        liveStride = integer(p, "liveStride", liveStride, 1, 1000);
        exportVideo = bool(p, "exportVideo", exportVideo);
        blend = bool(p, "blend", blend);
        outputFps = allowedFps(outputFps); // see BLEND_FPS
        outputPng = bool(p, "outputPng", outputPng);
        useRecordedSettings = bool(p, "useRecordedSettings", useRecordedSettings);
        asyncReadback = bool(p, "asyncReadback", asyncReadback);
        autoRecord = bool(p, "autoRecord", autoRecord);
        crosshairOverlay = bool(p, "crosshairOverlay", crosshairOverlay);
        hevcLossless = bool(p, "hevcLossless", hevcLossless);
        showIndicator = bool(p, "showIndicator", showIndicator);
        showContainers = bool(p, "showContainers", showContainers);
        discord = bool(p, "discord", discord);
        discordMb = integer(p, "discordMb", discordMb, 1, 100000);
        disableVignette = bool(p, "disableVignette", disableVignette);
        captureLive = bool(p, "captureLive", captureLive) || Boolean.getBoolean("subframe.diff");
        ffmpegPath = p.getProperty("ffmpegPath", ffmpegPath);
        recordDesktop = bool(p, "recordDesktop", recordDesktop);
        micDevice = p.getProperty("micDevice", micDevice).trim();
        micName = p.getProperty("micName", micName);
        volGame = volume(p, "volumeGame");
        volDesktop = volume(p, "volumeDesktop");
        volMic = volume(p, "volumeMic");
        videoDir = p.getProperty("videoDir", videoDir);
        encoderArgs = System.getProperty("subframe.encoderArgs", p.getProperty("encoderArgs", encoderArgs)).replace('~', ' ');
        if (Encoders.OLD_CPU_BLENDED.equals(encoderArgs)) {
            encoderArgs = Encoders.CPU_BLENDED; // the old default (CRF 12) becomes the new one; a changed line is kept
        }
        rawEncoderArgs = System.getProperty("subframe.rawEncoderArgs", p.getProperty("rawEncoderArgs", rawEncoderArgs)).replace('~', ' ');
        if (Encoders.OLD_CPU_RAW.equals(rawEncoderArgs)) {
            rawEncoderArgs = Encoders.CPU_RAW; // the old 4:4:4 default becomes the 4:2:0 one; a changed line is kept
        }
        encoderMode = p.getProperty("encoder", encoderMode);
        vaapiDevice = p.getProperty("vaapiDevice", vaapiDevice);
        phoneSafeArea = !"false".equalsIgnoreCase(p.getProperty("phoneSafeArea", "true").trim());
        renderScale = integer(p, "renderScale", 1, 1, 4);
        renderWidth = integer(p, "renderWidth", 0, 0, 7680) / 2 * 2;
        renderHeight = integer(p, "renderHeight", 0, 0, 4320) / 2 * 2;
        if (renderWidth < 16 || renderHeight < 16) {
            renderWidth = renderHeight = 0;
        }
        customPreset = p.getProperty("customPreset", customPreset);
        replayTourSeen = bool(p, "replayTourSeen", replayTourSeen);
        if (integer(p, "presetVersion", 1, 1, 1000) < 2) {
            // the presets changed: Smooth and Cinematic mix 64 moments now, and Cinematic blurs 1.5 frames
            String style = BlendPlan.normalizeName(weighting);
            if (blend && subframes == 16 && Math.abs(shutter - 0.5) < 1e-6 && "equal".equals(style)) {
                subframes = 64;
            } else if (blend && subframes == 32 && Math.abs(shutter - 1.0) < 1e-6 && "gaussian_sym".equals(style)) {
                subframes = 64;
                shutter = 1.5;
            }
        }
        if (integer(p, "presetVersion", 1, 1, 1000) < 3 && gpuQp == 17) {
            gpuQp = 14; // the old default looked blocky in fast turns
        }
        writeConfig(); // adds keys a newer version knows to an older file
    }

    /**
     * Writes the current settings to config/subframe.properties. Called whenever a setting changes in the replay menu,
     * the replays list's settings or by the ffmpeg download, so choices survive a restart. Not during a self-test run,
     * which changes settings on purpose (unless -Dsubframe.test.saveConfig=true).
     */
    static void saveConfig() {
        if (SelfTest.enabled() && !Boolean.getBoolean("subframe.test.saveConfig")) {
            return;
        }
        writeConfig();
    }

    private static synchronized void writeConfig() {
        File file = configFile();
        // start from what the file holds, so keys this version does not know are kept
        Properties p = new Properties();
        if (file.isFile()) {
            try (FileInputStream in = new FileInputStream(file)) {
                p.load(in);
            } catch (Exception e) {
                LOG.warn("Could not read " + file, e);
            }
        }
        p.setProperty("outputFps", Integer.toString(outputFps));
        p.setProperty("subframes", Integer.toString(subframes));
        p.setProperty("shutter", Double.toString(shutter));
        p.setProperty("weighting", weighting);
        p.setProperty("warmupFrames", Integer.toString(warmupFrames));
        p.setProperty("maxSeconds", Integer.toString(maxSeconds));
        p.setProperty("gpuQuality", Integer.toString(gpuQp));
        p.setProperty("liveStride", Integer.toString(liveStride));
        p.setProperty("exportVideo", Boolean.toString(exportVideo));
        p.setProperty("blend", Boolean.toString(blend));
        p.setProperty("outputPng", Boolean.toString(outputPng));
        p.setProperty("useRecordedSettings", Boolean.toString(useRecordedSettings));
        p.setProperty("asyncReadback", Boolean.toString(asyncReadback));
        p.setProperty("autoRecord", Boolean.toString(autoRecord));
        p.setProperty("crosshairOverlay", Boolean.toString(crosshairOverlay));
        p.setProperty("hevcLossless", Boolean.toString(hevcLossless));
        p.setProperty("showIndicator", Boolean.toString(showIndicator));
        p.setProperty("showContainers", Boolean.toString(showContainers));
        p.setProperty("discord", Boolean.toString(discord));
        p.setProperty("discordMb", Integer.toString(discordMb));
        p.setProperty("disableVignette", Boolean.toString(disableVignette));
        p.setProperty("captureLive", Boolean.toString(captureLive));
        p.setProperty("ffmpegPath", ffmpegPath);
        p.setProperty("recordDesktop", Boolean.toString(recordDesktop));
        p.setProperty("micDevice", micDevice);
        p.setProperty("micName", micName);
        p.setProperty("volumeGame", Float.toString(volGame));
        p.setProperty("volumeDesktop", Float.toString(volDesktop));
        p.setProperty("volumeMic", Float.toString(volMic));
        p.setProperty("videoDir", videoDir == null ? "" : videoDir);
        p.setProperty("encoder", encoderMode);
        p.setProperty("vaapiDevice", vaapiDevice);
        p.setProperty("phoneSafeArea", Boolean.toString(phoneSafeArea));
        p.setProperty("renderScale", Integer.toString(renderScale));
        p.setProperty("renderWidth", Integer.toString(renderWidth));
        p.setProperty("renderHeight", Integer.toString(renderHeight));
        p.setProperty("encoderArgs", encoderArgs);
        p.setProperty("rawEncoderArgs", rawEncoderArgs);
        p.setProperty("customPreset", customPreset);
        p.setProperty("replayTourSeen", Boolean.toString(replayTourSeen));
        p.setProperty("presetVersion", "3");
        file.getParentFile().mkdirs();
        // written beside the file and moved over it, so a crash mid-write never leaves a half file
        File tmp = new File(file.getPath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            p.store(out, "SubFrame Ornithe settings");
        } catch (Exception e) {
            LOG.warn("Could not write " + tmp, e);
            return;
        }
        try {
            java.nio.file.Files.move(tmp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            LOG.warn("Could not write " + file, e);
            tmp.delete();
        }
    }

    /** A key binding's key as shown to players ("F8"), or null when it is unbound or a mouse button. */
    static String keyName(KeyBinding key) {
        int code = key.getKeyCode();
        if (code <= 0 || code >= 256) {
            return null;
        }
        String name = Keyboard.getKeyName(code);
        return name == null || name.isEmpty() || "NONE".equals(name) ? null : name;
    }

    private static boolean bool(Properties p, String key, boolean fallback) {
        return Boolean.parseBoolean(p.getProperty(key, Boolean.toString(fallback)));
    }

    private static int integer(Properties p, String key, int fallback, int min, int max) {
        try {
            return Math.max(min, Math.min(max, Integer.parseInt(p.getProperty(key, Integer.toString(fallback)))));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static double decimal(Properties p, String key, double fallback) {
        try {
            return Double.parseDouble(p.getProperty(key, Double.toString(fallback)));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
