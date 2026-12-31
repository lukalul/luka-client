package dev.subframe;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiMainMenu;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.world.WorldSettings;
import net.minecraft.world.WorldType;

import java.io.File;

/**
 * Developer aid, enabled with -Dsubframe.selftest=true: opens a flat creative world, walks and turns
 * for a few seconds while recording, leaves, replays the recording to an mp4 and quits.
 */
final class SelfTest {
    private enum Stage { MENU, JOINING, RECORDING, LEAVING, REPLAYING, DONE, VIEWING }

    private static final int RECORD_TICKS = 200;
    private static final boolean VIEWER = Boolean.getBoolean("subframe.viewer");
    private static final boolean PVP = Boolean.getBoolean("subframe.pvp");
    private static final String VIEWREC = System.getProperty("subframe.viewrec");
    private static final String RENDERREC = System.getProperty("subframe.renderrec");
    private static final boolean VIEWMENU = Boolean.getBoolean("subframe.viewmenu");
    /** -Dsubframe.menushots=true: the viewer menu at each GUI scale, a screenshot each, layout lines, then quit. */
    private static final boolean MENUSHOTS = Boolean.getBoolean("subframe.menushots");
    private static final boolean NOSTART = Boolean.getBoolean("subframe.nostart");
    /** Developer check: in the test world take an in-game screenshot (with the client's own crosshair), then quit. */
    private static final boolean SHOT = Boolean.getBoolean("subframe.shot");
    private static final boolean TWO_TAKES = Boolean.getBoolean("subframe.twotakes");
    private final PvpBot bot = new PvpBot();

    private final Minecraft mc = Minecraft.getMinecraft();
    private Stage stage = Stage.MENU;
    private int timer;
    private boolean replayStarted;

    static boolean enabled() {
        return Boolean.getBoolean("subframe.selftest");
    }

    /** Called once per client tick (end of Minecraft#runTick) from SubFrameMod. */
    public void onTick() {
        timer++;
        mc.gameSettings.pauseOnLostFocus = false;
        if (Boolean.getBoolean("subframe.noparticles")) {
            mc.gameSettings.particleSetting = 2;
        }
        if (stage == Stage.MENU && timer % 200 == 0) {
            SubFrameMod.LOG.info("[selftest] waiting for the main menu, screen=" + (mc.currentScreen == null ? "none" : mc.currentScreen.getClass().getName()) + ", ticks=" + timer);
        }
        switch (stage) {
            case MENU:
                if (RENDERREC != null && menuReady()) {
                    SubFrameMod.outputFps = Integer.getInteger("subframe.render.fps", 480);
                    SubFrameMod.blend = Boolean.parseBoolean(System.getProperty("subframe.render.blend", "false"));
                    SubFrameMod.maxSeconds = Integer.getInteger("subframe.render.seconds", 20);
                    SubFrameMod.LOG.info("[render] rendering " + RENDERREC);
                    if (SubFrameMod.captureLive) {
                        // -Dsubframe.diff=true too: compare this recording's saved live frames with the replay (A/B of a change)
                        Replay.startDiff(new File(RENDERREC));
                    } else {
                        Replay.start(new File(RENDERREC));
                    }
                    replayStarted = Replay.active != null;
                    stage = replayStarted ? Stage.REPLAYING : Stage.DONE;
                    timer = 0;
                    break;
                }
                if (VIEWREC != null && menuReady()) {
                    SubFrameMod.LOG.info("[view] starting the viewer on " + VIEWREC);
                    Replay.startPreview(new File(VIEWREC));
                    stage = Stage.VIEWING;
                    timer = 0;
                    break;
                }
                if (VIEWREC == null && menuReady()) {
                    SubFrameMod.LOG.info("[selftest] opening world");
                    String worldName = System.getProperty("subframe.worldname", "sftest");
                    mc.launchIntegratedServer(worldName, worldName,
                            new WorldSettings(1234L, PVP ? WorldSettings.GameType.SURVIVAL : WorldSettings.GameType.CREATIVE, false, false,
                                    "default".equals(System.getProperty("subframe.worldtype")) ? WorldType.DEFAULT : WorldType.FLAT));
                    stage = Stage.JOINING;
                    timer = 0;
                }
                break;
            case JOINING:
                if (mc.thePlayer != null && mc.theWorld != null && timer > 80
                        && !(mc.currentScreen instanceof net.minecraft.client.gui.GuiDownloadTerrain)) {
                    if (SHOT) {
                        mc.thePlayer.rotationPitch = mc.thePlayer.prevRotationPitch = 15f;
                        if (timer > 160) {
                            try {
                                net.minecraft.util.ScreenShotHelper.saveScreenshot(mc.mcDataDir, mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
                                SubFrameMod.LOG.info("[selftest] screenshot taken in the test world");
                            } catch (Throwable t) {
                                SubFrameMod.LOG.error("[selftest] screenshot failed", t);
                            }
                            stage = Stage.DONE;
                            mc.shutdown();
                        }
                        break;
                    }
                    SubFrameMod.LOG.info("[selftest] in world, recording");
                    mc.thePlayer.rotationPitch = mc.thePlayer.prevRotationPitch = 15f; // other clients may start the player looking straight up
                    if (PVP) {
                        bot.setup();
                    } else {
                        KeyBinding.setKeyBindState(mc.gameSettings.keyBindForward.getKeyCode(), true);
                    }
                    if (!NOSTART) {
                        Recorder.startKey();
                    }
                    stage = Stage.RECORDING;
                    timer = 0;
                }
                break;
            case RECORDING:
                if (TWO_TAKES && timer == 100) {
                    Recorder.stopKey();
                }
                if (TWO_TAKES && timer == 140) {
                    Recorder.startKey();
                }
                if (PVP) {
                    bot.onTick();
                } else {
                    if (timer == 60 || timer == 120) {
                        mc.thePlayer.swingItem();
                    }
                    if (timer == 90) {
                        mc.thePlayer.jump();
                    }
                }
                if (timer >= (PVP ? 360 : RECORD_TICKS)) {
                    bot.stop();
                    if (!NOSTART) {
                        Recorder.stopKey();
                    }
                    KeyBinding.setKeyBindState(mc.gameSettings.keyBindForward.getKeyCode(), false);
                    SubFrameMod.LOG.info("[selftest] leaving world");
                    mc.theWorld.sendQuittingDisconnectingPacket();
                    mc.loadWorld(null);
                    mc.displayGuiScreen(new GuiMainMenu());
                    stage = Stage.LEAVING;
                    timer = 0;
                }
                break;
            case LEAVING:
                if (timer > 60) {
                    File dir = new File(mc.mcDataDir, "subframe");
                    File newest = null;
                    File[] files = dir.listFiles();
                    if (files != null) {
                        for (File f : files) {
                            if (f.getName().endsWith(".sfr") && (newest == null || f.getName().compareTo(newest.getName()) > 0)) {
                                newest = f;
                            }
                        }
                    }
                    if (newest == null) {
                        SubFrameMod.LOG.error("[selftest] no recording found");
                        mc.shutdown();
                        return;
                    }
                    if (Integer.getInteger("subframe.replay.particles") != null) {
                        // a settings change made after recording: the replay must follow it
                        mc.gameSettings.particleSetting = Integer.getInteger("subframe.replay.particles");
                        SubFrameMod.LOG.info("[selftest] particle setting changed to " + mc.gameSettings.particleSetting + " after recording");
                    }
                    SubFrameMod.LOG.info("[selftest] replaying " + newest);
                    if (VIEWER) {
                        Replay.startPreview(newest);
                    } else if (SubFrameMod.captureLive) {
                        Replay.startDiff(newest);
                    } else {
                        Replay.start(newest);
                    }
                    replayStarted = Replay.active != null;
                    stage = replayStarted ? Stage.REPLAYING : Stage.DONE;
                    timer = 0;
                }
                break;
            case REPLAYING:
                if (VIEWER && Replay.active != null && Replay.active.isPreview() && timer == 200) {
                    // what a user does in the viewer: change options, pick 240 fps, press render
                    SubFrameMod.LOG.info("[selftest] viewer: changing fov and render distance, rendering at 240 fps");
                    mc.gameSettings.fovSetting = 90f;
                    mc.gameSettings.renderDistanceChunks = 6;
                    mc.renderGlobal.loadRenderers();
                    SubFrameMod.outputFps = Integer.getInteger("subframe.viewer.fps", 240);
                    SubFrameMod.subframes = 4;
                    SubFrameMod.blend = Boolean.parseBoolean(System.getProperty("subframe.viewer.blend", "true"));
                    SubFrameMod.outputPng = Boolean.getBoolean("subframe.viewer.png");
                    SubFrameMod.maxSeconds = Integer.getInteger("subframe.viewer.seconds", 0);
                    Replay.active.startRender();
                }
                if (Replay.active == null && timer > 20) {
                    stage = Stage.DONE;
                }
                break;
            case VIEWING:
                break;
            case DONE:
                SubFrameMod.LOG.info("[selftest] done, replay started=" + replayStarted);
                if (timer > 40) {
                    mc.shutdown();
                }
                break;
            default:
                break;
        }
    }

    /** Turns the camera every frame while recording, so the frame-rate camera path has real content. */
    private long vmStart, vmNext;
    private int vmStep;
    private final java.util.ArrayList<String> vmQueue = new java.util.ArrayList<String>();
    private String vmCurrent;
    private boolean modConfigDone;
    private int cfgIndex;
    private final java.util.ArrayList<Integer> cfgQueue = new java.util.ArrayList<Integer>();

    

    

    /** The vanilla main menu, or after half a minute any screen (other clients draw their own menu). */
    private boolean menuReady() {
        return mc.currentScreen instanceof GuiMainMenu && timer > 40 || mc.currentScreen != null && mc.theWorld == null && timer > 600;
    }

    private String screenName() {
        return mc.currentScreen == null ? "none" : mc.currentScreen.getClass().getName();
    }



    private long viewStart;
    private boolean pressedEsc, loggedAfter, finishedView;
    private boolean viewRendered;

    /** Viewer check on wall-clock time, since no client ticks run while the viewer is paused or a menu is open. */
    private void viewerCheck() {
        // -Dsubframe.viewrender=<s>: after that many seconds in the viewer, press Render there (the render rejoins the world,
        // unlike a render started from the main menu); the game quits once the render is over
        if (VIEWREC != null && stage == Stage.VIEWING && Integer.getInteger("subframe.viewrender") != null) {
            if (viewStart == 0) {
                viewStart = System.nanoTime();
            }
            Replay r = Replay.active;
            if (!viewRendered && r != null && (System.nanoTime() - viewStart) / 1e9 > Integer.getInteger("subframe.viewrender")) {
                viewRendered = true;
                SubFrameMod.LOG.info("[selftest] pressing Render in the viewer");
                r.startRender();
            } else if (viewRendered && r == null) {
                mc.shutdown();
            }
            return;
        }
        // -Dsubframe.viewstay: leave the viewer running for the test bot (screenshots of a player's replay)
        if (VIEWREC == null || stage != Stage.VIEWING || finishedView || Boolean.getBoolean("subframe.viewstay")) {
            return;
        }
        if (viewStart == 0) {
            viewStart = System.nanoTime();
        }
        double sec = (System.nanoTime() - viewStart) / 1e9;
        if (MENUSHOTS) {
            menuShots(sec);
            return;
        }
        if (VIEWMENU) {
            fpsBoxCheck(sec);
            return;
        }
        Replay r = Replay.active;
        if (sec > 6 && !pressedEsc && mc.currentScreen != null) {
            pressedEsc = true;
            SubFrameMod.LOG.info("[view] before Esc: screen=" + mc.currentScreen.getClass().getName() + " pumps=" + (r == null ? -1 : r.inputPumps));
            openExport();
        }
        if (sec > 9 && pressedEsc && !loggedAfter) {
            loggedAfter = true;
            SubFrameMod.LOG.info("[view] 3 s after Esc: screen=" + (mc.currentScreen == null ? "none" : mc.currentScreen.getClass().getName())
                    + " pumps=" + (r == null ? -1 : r.inputPumps) + " (grows every frame while the menu is open)");
        }
        if (sec > 11) {
            finishedView = true;
            Replay.abort();
            mc.shutdown();
        }
    }

    private void openExport() {
        Replay r = Replay.active;
        if (r != null) {
            mc.displayGuiScreen(new ReplayMenuScreen(mc.currentScreen, r.recordingFile()));
        }
    }

    /** Export page check (-Dsubframe.viewmenu): what typed frame rates become, and the question before a big export. */
    private void fpsBoxCheck(double sec) {
        if (sec < 6) {
            return;
        }
        finishedView = true;
        for (String typed : new String[] {"144", "25000ab", "75", "0", "1000001", "5 000", "1,000,000"}) {
            int fps = ReplayMenuScreen.rigTyped(typed);
            Replay rp = Replay.active;
            String[] big = rp == null ? null : ReplayMenuScreen.bigRender(rp, 1920, 1080);
            SubFrameMod.LOG.info("[fpsbox] typed " + typed + ": fps=" + fps + ", question at 1920x1080: " + (big == null ? "none" : String.join(" | ", big)));
        }
        Replay.abort();
        mc.shutdown();
    }

    /** GUI scales the menu pictures are taken at (0 = Auto). */
    private static final int[] SHOT_SCALES = {0, 1, 2, 3, 4};
    private int shotStep = -1, shotFrames, savedGuiScale;

    /** Menu pictures (-Dsubframe.menushots): one per GUI scale, saved as screenshots/subframe-menu-scale<N>.png. */
    private void menuShots(double sec) {
        if (sec < 6) {
            return;
        }
        if (shotStep < 0) {
            savedGuiScale = mc.gameSettings.guiScale;
            shotStep = 0;
            openMenuAt(SHOT_SCALES[0]);
            return;
        }
        if (++shotFrames < 4) {
            return;
        }
        int scale = SHOT_SCALES[shotStep];
        if (mc.currentScreen instanceof ReplayMenuScreen) {
            SubFrameMod.LOG.info("[menushot] scale " + (scale == 0 ? "auto" : scale));
            try {
                net.minecraft.util.ScreenShotHelper.saveScreenshot(mc.mcDataDir, "subframe-menu-scale" + scale + ".png", mc.displayWidth, mc.displayHeight, mc.getFramebuffer());
            } catch (Throwable t) {
                SubFrameMod.LOG.error("[menushot] screenshot failed", t);
            }
        } else {
            SubFrameMod.LOG.info("[menushot] FAIL: the viewer menu is not open at scale " + scale + " (" + mc.currentScreen + ")");
        }
        shotStep++;
        if (shotStep < SHOT_SCALES.length) {
            openMenuAt(SHOT_SCALES[shotStep]);
            return;
        }
        mc.gameSettings.guiScale = savedGuiScale;
        finishedView = true;
        Replay.abort();
        mc.shutdown();
    }

    private void openMenuAt(int scale) {
        mc.gameSettings.guiScale = scale;
        shotFrames = 0;
        openExport();
    }

    /** Called at the start of every rendered frame (the Forge version's render-tick START phase). */
    public void onRenderStart() {
        viewerCheck();
        if (stage == Stage.RECORDING && mc.thePlayer != null && mc.currentScreen == null) {
            if (PVP) {
                bot.aim();
            } else {
                mc.thePlayer.setAngles(6f, 0.4f);
            }
        }
    }

    /** Rig: opens the viewer on a recording (test bot callstatic passes strings only). */
    public static void rigPreview(String path) {
        Replay.startPreview(new java.io.File(path));
    }

    /** Rig: the left and right clicks per second the HUD shows now (luka's input track). */
    public static String rigCps() throws Exception {
        Class<?> c = Class.forName("dev.cbui.input.InputTrack");
        long now = (Long) c.getMethod("now").invoke(null);
        Object l = c.getMethod("left").invoke(null), r = c.getMethod("right").invoke(null);
        java.lang.reflect.Method count = l.getClass().getMethod("count", long.class);
        return "left=" + count.invoke(l, now) + " right=" + count.invoke(r, now) + " now=" + now;
    }

    /** Rig: opens the viewer's Replay menu. */
    public static void rigReplayMenu() {
        net.minecraft.client.gui.GuiScreen g = net.minecraft.client.Minecraft.getMinecraft().currentScreen;
        if (g instanceof ReplayScreen) {
            ((ReplayScreen) g).controls.openMenu();
        }
    }

    /** Rig: opens the studio's Sound panel. */
    public static void rigStudioSound() {
        net.minecraft.client.gui.GuiScreen g = net.minecraft.client.Minecraft.getMinecraft().currentScreen;
        if (g instanceof StudioScreen) {
            ((StudioScreen) g).soundPanel = true;
        }
    }

    /** Rig: renders a recording with the current settings (as the replay list's Render). */
    public static void rigRender(String path) {
        Replay.start(new java.io.File(path));
    }

    /** Rig: "which,value" sets a volume (0 game, 1 desktop audio, 2 microphone; 0..2). */
    public static void rigVolume(String what) {
        String[] p = what.split(",");
        VolumeSlider.set(Integer.parseInt(p[0].trim()), Float.parseFloat(p[1].trim()));
    }

    /** Other players in the replay world: name, entity id, block position (and whether the tab list knows them). */
    public static String rigPlayers() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        if (mc.theWorld == null) return "no world";
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (Object o : mc.theWorld.playerEntities) {
            net.minecraft.entity.player.EntityPlayer e = (net.minecraft.entity.player.EntityPlayer) o;
            if (e == mc.thePlayer) continue;
            n++;
            b.append(e.getName()).append('#').append(e.getEntityId()).append('@').append((int) Math.floor(e.posX)).append(',')
                    .append((int) Math.floor(e.posY)).append(',').append((int) Math.floor(e.posZ))
                    .append(mc.theWorld.loadedEntityList.contains(e) ? "" : " NOTLOADED").append(mc.theWorld.getEntityByID(e.getEntityId()) == e ? "" : " NOID").append(e.isInvisible() ? " inv" : "").append(e.isDead ? " dead" : "").append("; ");
        }
        int tab = mc.getNetHandler() == null ? -1 : mc.getNetHandler().getPlayerInfoMap().size();
        Replay rp = Replay.active;
        return (rp == null ? "-" : String.format(java.util.Locale.ROOT, "%.2f", rp.posNs() / 1e9)) + (rp != null && rp.isPaused() ? " paused " : " playing ") + n + " players, tab " + tab + ", entities " + mc.theWorld.loadedEntityList.size() + ", " + mc.renderGlobal.getDebugInfoEntities() + ", me@" + (mc.thePlayer == null ? "-" : (int) mc.thePlayer.posX + "," + (int) mc.thePlayer.posZ) + ": " + b;
    }

    /** Rig: moves the viewer to a second of the recording. */
    public static void rigSeek(String seconds) {
        // runs inside a replay tick, as a click on the timeline does
        Replay r = Replay.active;
        if (r != null) {
            r.seekRel((long) (Double.parseDouble(seconds) * 1e9));
        }
    }

    /** Rig: "x,y,z,yaw,pitch" (one word for the test bot) puts the free camera's eye there with that look (turned on, pointer left free). */
    public static void rigFreecam(String where) {
        String[] p = where.trim().split("[\\s,]+");
        Freecam.follow(Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2]),
                Float.parseFloat(p[3]), Float.parseFloat(p[4]));
    }

    /** Rig: the camera path's state and the camera's eye and look now. */
    public static String rigPath() {
        Replay r = Replay.active;
        if (r == null) {
            return "no replay";
        }
        double[] v = Freecam.view();
        String cam = v == null ? "none" : String.format(java.util.Locale.ROOT, "%.2f,%.2f,%.2f yaw %.1f pitch %.1f", v[0], v[1], v[2], v[3], v[4]);
        String line = String.format(java.util.Locale.ROOT, "keys=%d on=%s follows=%s ticks=%.2f pos=%.2fs cam=%s",
                r.cameraPath().size(), r.pathOn(), r.followsPath(), r.ticksNow(), r.posNs() / 1e9, cam);
        SubFrameMod.LOG.info("[rig] path " + line);
        return line;
    }

    /** Rig: opens the replay list. */
    public static void rigList() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        mc.displayGuiScreen(new ReplayManagerScreen(mc.currentScreen));
    }

    /** Rig: logs the frame rate the game counted over the last second. */
    /** Test hook: "x,y" moves the pointer there (window pixels); always returns where the pointer is now. */
    public static String rigCursor(String xy) {
        if (xy != null && xy.contains(",")) {
            String[] p = xy.split(",");
            org.lwjgl.input.Mouse.setCursorPosition(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()));
        }
        return org.lwjgl.input.Mouse.getX() + "," + org.lwjgl.input.Mouse.getY() + " grabbed=" + org.lwjgl.input.Mouse.isGrabbed();
    }

    public static void rigFps() {
        SubFrameMod.LOG.info("[timing] fps " + net.minecraft.client.Minecraft.getDebugFPS() + " on " + net.minecraft.client.Minecraft.getMinecraft().currentScreen);
    }

    /** Rig: "x,y[,button]" clicks there in a replay screen (window pixels from the top left); "x,y,x2,y2" drags from there to the second place. */
    public static String rigClick(String where) throws Exception {
        net.minecraft.client.gui.GuiScreen g = net.minecraft.client.Minecraft.getMinecraft().currentScreen;
        String[] p = where.split(",");
        int x = guiX(g, p[0]), y = guiY(g, p[1]), button = p.length == 3 ? Integer.parseInt(p[2].trim()) : 0;
        if (g instanceof ReplayScreen) {
            ReplayScreen s = (ReplayScreen) g;
            s.mouseClicked(x, y, button);
            if (p.length == 4) {
                s.mouseClickMove(guiX(g, p[2]), guiY(g, p[3]), 0, 100);
                x = guiX(g, p[2]);
                y = guiY(g, p[3]);
            }
            s.mouseReleased(x, y, button);
        } else if (g instanceof UiScreen) {
            ((UiScreen) g).mouseClicked(x, y, button);
        }
        g = net.minecraft.client.Minecraft.getMinecraft().currentScreen;
        return g == null ? "none" : g.getClass().getSimpleName();
    }

    /** Rig: "on" notes where the parts of the replay screens are; "a_label" clicks that part; "?a_label" says where it is; "all" lists them. */
    public static String rigPart(String what) throws Exception {
        if (Ui.marks == null || "on".equals(what)) {
            Ui.marks = new java.util.TreeMap<String, float[]>();
            return "noting";
        }
        if ("clear".equals(what)) {
            Ui.marks.clear();
            return "cleared";
        }
        if ("all".equals(what)) {
            return Ui.marks.keySet().toString();
        }
        float[] at = Ui.marks.get(what.replace("?", "").replace('_', ' '));
        if (at == null) {
            return "not there";
        }
        return what.startsWith("?") ? java.util.Arrays.toString(at) : rigClick(Math.round(at[0]) + "," + Math.round(at[1]));
    }

    private static int guiX(net.minecraft.client.gui.GuiScreen g, String px) {
        return Integer.parseInt(px.trim()) * g.width / net.minecraft.client.Minecraft.getMinecraft().displayWidth;
    }

    private static int guiY(net.minecraft.client.gui.GuiScreen g, String px) {
        return Integer.parseInt(px.trim()) * g.height / net.minecraft.client.Minecraft.getMinecraft().displayHeight;
    }

    /** Rig: types a text in a replay screen ("<" deletes a letter, ">" is Enter). */
    public static void rigType(String text) throws Exception {
        for (char c : text.toCharArray()) {
            press(c == '<' ? '\b' : c == '>' ? '\n' : c, c == '<' ? org.lwjgl.input.Keyboard.KEY_BACK : c == '>' ? org.lwjgl.input.Keyboard.KEY_RETURN : 0);
        }
    }

    /** Rig: presses a key in a replay screen by its name ("N", "ESCAPE", "DELETE"). */
    public static String rigPress(String key) throws Exception {
        int code = org.lwjgl.input.Keyboard.getKeyIndex(key.trim());
        press(key.length() == 1 ? Character.toLowerCase(key.charAt(0)) : 0, code);
        net.minecraft.client.gui.GuiScreen g = net.minecraft.client.Minecraft.getMinecraft().currentScreen;
        return code + " " + (g == null ? "none" : g.getClass().getSimpleName());
    }

    private static void press(int c, int code) throws Exception {
        net.minecraft.client.gui.GuiScreen g = net.minecraft.client.Minecraft.getMinecraft().currentScreen;
        if (g instanceof ReplayScreen) {
            ((ReplayScreen) g).keyTyped((char) c, code);
        } else if (g instanceof UiScreen) {
            ((UiScreen) g).keyTyped((char) c, code);
        }
    }

    /** Rig: undoes ("") or makes again ("redo") the last change to the camera's points. */
    public static String rigUndo(String what) {
        Replay.active.undoPath("redo".equals(what));
        return rigPoints();
    }

    /** Rig: every camera point: its time, place and look. */
    public static String rigPoints() {
        Replay r = Replay.active;
        StringBuilder b = new StringBuilder();
        for (CameraPath.Key k : r.cameraPath().keys) {
            b.append(String.format(java.util.Locale.ROOT, "%.2fs@%.1f,%.1f,%.1f/%.0f,%.0f%s ", r.nsAtTicks(k.t) / 1e9, k.x, k.y, k.z, k.yaw, k.pitch, k == r.cameraPath().picked ? "*" : ""));
        }
        return b + (r.cameraPath().straight ? "straight" : "smooth") + (r.isPaused() ? " paused" : " playing") + (r.pathOn() ? " moving" : "");
    }

    /** Rig: opens the export page of a recording ("" for the viewer's). */
    public static void rigExport(String path) {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        java.io.File f = path == null || path.isEmpty() ? Replay.active.recordingFile() : new java.io.File(path);
        mc.displayGuiScreen(new ReplayMenuScreen(mc.currentScreen, f));
    }

    /** Rig: "degrees,entity" sets the free camera's zoom (0: none) and who it keeps looking at (-1: nobody). */
    public static void rigCamera(String what) {
        String[] p = what.split(",");
        Freecam.setFov(Float.parseFloat(p[0].trim()));
        Freecam.setAim(Integer.parseInt(p[1].trim()));
    }

    /** Rig: "name,degrees" puts the free camera four blocks from that player, looking at them. */
    public static String rigLook(String what) {
        String[] p = what.split(",");
        for (Object o : net.minecraft.client.Minecraft.getMinecraft().theWorld.playerEntities) {
            net.minecraft.entity.player.EntityPlayer e = (net.minecraft.entity.player.EntityPlayer) o;
            if (e.getName().equals(p[0].trim())) {
                double yaw = Math.toRadians(e.rotationYaw + 25);
                Freecam.follow(e.posX - Math.sin(yaw) * 4, e.posY + 2, e.posZ + Math.cos(yaw) * 4, 0, 0);
                Freecam.setFov(Float.parseFloat(p[1].trim()));
                Freecam.setAim(e.getEntityId());
                return e.posX + "," + e.posY + "," + e.posZ;
            }
        }
        return "not here";
    }

    /** Rig: a camera point here, or "clear", or "on" / "off" for following the path. */
    public static void rigKey(String what) {
        Replay r = Replay.active;
        if (r == null) {
            return;
        }
        if ("clear".equals(what)) {
            r.clearPath();
        } else if ("on".equals(what) || "off".equals(what)) {
            r.setPathOn("on".equals(what));
        } else {
            r.addPathKey();
        }
    }

    /** Rig: adds a recording to the end of the studio timeline. */
    public static void rigAddClip(String path) {
        Studio.addCut(new java.io.File(path));
    }

    /** Rig: opens the studio (with this recording when the timeline is empty). */
    public static void rigStudio(String path) {
        Studio.openStudio(new java.io.File(path));
    }

    /** Rig: logs the seconds of a recording where the recorded mouse in a window first moves. */
    public static void rigPointerAt(String path) throws java.io.IOException {
        Recording r = Recording.loadShared(new java.io.File(path));
        int n = 0;
        for (Recording.Pkt p : r.packets) {
            if (p.id == 0x3F && new String(p.data, java.nio.charset.StandardCharsets.ISO_8859_1).contains(Replay.POINTER) && p.t > r.startTime() && ++n == 10) {
                SubFrameMod.LOG.info("[timing] pointer at " + (p.t - r.startTime()) / 1e9 + " s");
                return;
            }
        }
        SubFrameMod.LOG.info("[timing] pointer at none");
    }

    /** Rig: "old>new" renames a recording's other files, "name" deletes them; answers with what the folder of the name holds. */
    public static String rigFiles(String what) {
        String[] n = what.split(">");
        java.io.File a = new java.io.File(ReplayManagerScreen.dir(), n[0] + ".sfr"), b = new java.io.File(ReplayManagerScreen.dir(), n[n.length - 1] + ".sfr");
        if (n.length == 2) {
            a.renameTo(b);
            SideFiles.renamed(a, b);
        } else {
            SideFiles.deleted(a);
        }
        return java.util.Arrays.toString(SideFiles.folder(a).list()) + " > " + java.util.Arrays.toString(SideFiles.folder(b).list());
    }

    /** Rig: the replay list's scroll and pick ("scroll,row" scrolls and picks; "delete" deletes the pick; "" logs). */
    public static void rigListDo(String what) {
        net.minecraft.client.gui.GuiScreen g = net.minecraft.client.Minecraft.getMinecraft().currentScreen;
        if (!(g instanceof ReplayManagerScreen)) {
            SubFrameMod.LOG.info("[rig] list not open: " + g);
            return;
        }
        ReplayManagerScreen r = (ReplayManagerScreen) g;
        if ("settings".equals(what)) {
            net.minecraft.client.Minecraft.getMinecraft().displayGuiScreen(new ReplayManagerScreen.SettingsScreen(r));
        } else if ("delete".equals(what)) {
            r.rigDelete();
        } else if (what != null && what.contains(",")) {
            String[] p = what.split(",");
            r.rigScrollPick(Integer.parseInt(p[0].trim()), Integer.parseInt(p[1].trim()));
        }
        g = net.minecraft.client.Minecraft.getMinecraft().currentScreen;
        SubFrameMod.LOG.info("[rig] list " + (g instanceof ReplayManagerScreen ? ((ReplayManagerScreen) g).rigState() : String.valueOf(g)));
    }

    /** Rig: "blend,subframes,shutter,fps,start,end;name=value;..." sets up the next render ({@link #rigRender}), size=WxH, scale=N, discord=true and system switches. */
    public static String rigSetup(String what) {
        String[] parts = what.split(";");
        boolean discord = false;
        for (int i = 1; i < parts.length; i++) {
            String[] kv = parts[i].split("=");
            if (kv[0].equals("size")) {
                SubFrameMod.renderWidth = Integer.parseInt(kv[1].split("x")[0]);
                SubFrameMod.renderHeight = Integer.parseInt(kv[1].split("x")[1]);
            } else if (kv[0].equals("scale")) {
                SubFrameMod.renderScale = Integer.parseInt(kv[1]);
            } else if (kv[0].equals("discord")) {
                discord = kv[1].equals("true");
            } else {
                System.setProperty(kv[0], kv[1]);
            }
        }
        String[] p = parts[0].split(",");
        SubFrameMod.blend = Boolean.parseBoolean(p[0]);
        SubFrameMod.subframes = Integer.parseInt(p[1]);
        SubFrameMod.shutter = Double.parseDouble(p[2]);
        SubFrameMod.outputFps = Integer.parseInt(p[3]);
        SubFrameMod.discord = discord;
        rigStart = Double.parseDouble(p[4]);
        rigEnd = Double.parseDouble(p[5]);
        return "blend " + SubFrameMod.blend + " x" + SubFrameMod.subframes + " " + SubFrameMod.outputFps + " fps";
    }

    private static double rigStart, rigEnd;

    /** Rig: renders the part of this recording set up before. */
    public static String rigRenderPart(String what) {
        RenderRange r = new RenderRange();
        r.start = rigStart;
        r.end = rigEnd;
        r.save(new java.io.File(what));
        Replay.start(new java.io.File(what));
        return Replay.active != null ? "rendering" : "not started";
    }

    public static String rigBusy() {
        return Replay.active != null ? "busy" : "free";
    }
}
