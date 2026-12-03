package dev.luka.module.move;

import com.mojang.blaze3d.platform.InputConstants;
import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.setting.Setting;

/**
 * Zoom: a spyglass key plus a slow cinematic zoom. Both run as 0..1 ramps advanced once per client tick (also while the
 * module is off, so they can ease out); the render hooks (CameraMixin, MouseHandlerMixin, GameRendererMixin, HudMixin in
 * dev.luka.mixin.move) only read the current state.
 */
public final class ZoomModule extends Module {
    private static final String HOLD = "Hold", SWITCH = "Press to switch";
    private static final float MOST = 500f;
    private static volatile ZoomModule instance;

    // in 1.8.9 the zoom key sits in Controls; here it heads the Keys group with Key mode
    private final Setting.Key magnifyKey = add(Setting.grouped("Keys", new Setting.Key("Zoom key", InputConstants.KEY_C, "")));
    private final Setting.Choice keyMode = add(new Setting.Choice("Key mode", HOLD,
            "Keep the key down, or tap it to start and stop zooming", HOLD, SWITCH));

    private final Setting.Slider power = add(new Setting.Slider("Magnification", 4, 1, 50, 1,
            "How many times closer the main zoom brings things"));
    private final Setting.Slider inSeconds = add(new Setting.Slider("Ease-in time", 1, 0, 5, 0.05f,
            "Seconds to reach full magnification; 0 snaps"));
    private final Setting.Slider outSeconds = add(new Setting.Slider("Ease-out time", 0.5f, 0, 5, 0.05f,
            "Seconds to return to the normal view; 0 snaps"));
    private final Setting.Choice inCurve = add(new Setting.Choice("Ease-in curve", "Expo out", "", ZoomRamp.CURVES));
    private final Setting.Choice outCurve = add(new Setting.Choice("Ease-out curve", "Expo out", "", ZoomRamp.CURVES));
    private final Setting.Toggle bigHand = add(new Setting.Toggle("Magnify held item", true,
            "Scale the hand and held item with the world"));

    private final Setting.Toggle wheel = add(new Setting.Toggle("Mouse wheel refines zoom", true,
            "Scroll while zoomed to go closer or further"));
    private final Setting.Toggle keysOnly = add(new Setting.Toggle("Refine with keys only", false,
            "Leave the wheel alone and use the step keys instead"));
    private final Setting.Key closerKey = add(new Setting.Key("Step closer key", 0, ""));
    private final Setting.Key backKey = add(new Setting.Key("Step back key", 0, ""));
    private final Setting.Toggle keepSteps = add(new Setting.Toggle("Keep wheel steps", false,
            "Start the next zoom at the last stepped magnification"));
    private final Setting.Slider maxSteps = add(new Setting.Slider("Max wheel steps", 10, 0, 50, 1,
            "How many steps closer than the base magnification you can go"));
    private final Setting.Slider stepPercent = add(new Setting.Slider("Step factor (%)", 150, 100, 500, 1,
            "How much each step multiplies the magnification"));
    private final Setting.Slider glide = add(new Setting.Slider("Step glide speed", 70, 0, 100, 1,
            "How fast a step settles; 100 jumps straight there"));

    private final Setting.Slider slowAim = add(new Setting.Slider("Slow aim when magnified (%)", 100, 0, 100, 1,
            "How strongly mouse speed drops as you zoom in"));
    private final Setting.Toggle calmBob = add(new Setting.Toggle("Steady head-bob", true,
            "Reduce walking bob while zoomed"));
    private final Setting.Slider smoothAim = add(new Setting.Slider("Smooth aim while zoomed", 0, 0, 100, 1,
            "Vanilla's cinematic camera during the main zoom; 0 is off"));

    private final Setting.Key cinematicKey = add(new Setting.Key("Cinematic zoom key", 0, ""));
    private final Setting.Slider cinePower = add(new Setting.Slider("Cinematic zoom magnification", 4, 1, 50, 1,
            ""));
    private final Setting.Slider cineIn = add(new Setting.Slider("Cinematic zoom in time", 10, 0, 30, 0.5f,
            "Seconds the cinematic zoom takes to arrive"));
    private final Setting.Slider cineOut = add(new Setting.Slider("Cinematic zoom out time", 1, 0, 30, 0.5f,
            "Seconds it takes to pull back"));
    private final Setting.Toggle cineHideHud = add(new Setting.Toggle("Hide HUD in cinematic zoom", true,
            "Clear the screen while the cinematic zoom is active"));

    private final ZoomRamp mainRamp = new ZoomRamp();
    private final ZoomRamp cineRamp = new ZoomRamp();
    private long ticks;
    private boolean mainOn, cineOn;
    private int steps;
    private float stepNow = 1f, stepBefore = 1f;
    private float lastTotal = 1f;
    /** Presses seen by onKey since the last tick. */
    private int magnifyPresses, cinePresses, closerPresses, backPresses;
    /** Set while vanilla draws the hand, so the head-bob hook knows which pass it is in. */
    private boolean handPass;

    public ZoomModule() {
        super("Zoom", "UTILITY", "Zoom in with a key (C), scroll to go closer, plus a slow cinematic zoom", true);
        instance = this;
    }

    /** The module whether or not it is on (it still eases out while off), or null before it exists. */
    public static ZoomModule get() { return instance; }

    /**
     * Vanilla's save/load-hotbar activator (C by default, like luka's zoom key) while luka's zoom key, bound to the same
     * key, is held: true, so that zooming and pressing a number in creative does not overwrite a saved hotbar.
     */
    public static boolean takesHotbarActivator(net.minecraft.client.KeyMapping mapping) {
        ZoomModule z = instance;
        if (z == null || !z.enabled() || mapping == null) return false;
        for (Setting.Key k : new Setting.Key[]{z.magnifyKey, z.cinematicKey}) {
            int code = k.code();
            if (code > 0 && k.isDown() && mapping.matches(new net.minecraft.client.input.KeyEvent(code, 0, 0))) return true;
        }
        return false;
    }

    @Override
    public boolean onKey(int code) {
        if (code == 0) return false;
        if (code == magnifyKey.code()) magnifyPresses++;
        if (code == cinematicKey.code()) cinePresses++;
        if (code == closerKey.code()) closerPresses++;
        if (code == backKey.code()) backPresses++;
        return false;
    }

    @Override
    public void tick() {
        ticks++;
        boolean live = enabled() && mc.player != null && mc.level != null;
        boolean wasMain = mainOn;
        int magnify = magnifyPresses, cine = cinePresses, closer = closerPresses, back = backPresses;
        magnifyPresses = cinePresses = closerPresses = backPresses = 0;
        if (!live) {
            mainOn = cineOn = false;
            steps = 0;
        } else if (SWITCH.equals(keyMode.get())) {
            if (magnify % 2 == 1) mainOn = !mainOn;
            if (cine % 2 == 1) cineOn = !cineOn;
        } else {
            boolean free = mc.screen == null;
            mainOn = free && magnifyKey.code() != 0 && magnifyKey.isDown();
            cineOn = free && cinematicKey.code() != 0 && cinematicKey.isDown();
        }
        if (mainOn) {
            for (int i = 0; i < closer; i++) nudge(1);
            for (int i = 0; i < back; i++) nudge(-1);
        }
        if (wasMain && !mainOn && !keepSteps.on()) steps = 0;
        clampSteps();

        if (mainRamp.target() != (mainOn ? 1f : 0f)) {
            mainRamp.aim(ticks, mainOn ? 1f : 0f, mainOn ? inSeconds.get() : outSeconds.get(), mainOn ? inCurve.get() : outCurve.get());
        }
        if (cineRamp.target() != (cineOn ? 1f : 0f)) {
            cineRamp.aim(ticks, cineOn ? 1f : 0f, cineOn ? cineIn.get() : cineOut.get(), "Linear");
        }

        stepBefore = stepNow;
        float goal = stepGoal();
        float speed = glide.get() / 100f;
        if (speed >= 0.999f) stepNow = goal;
        else stepNow += (goal - stepNow) * Math.max(0.03f, speed);
        if (Math.abs(goal - stepNow) < 1.0E-4f) stepNow = goal;
        lastTotal = magnification(1f);
    }

    private float stepFactor() { return stepPercent.get() / 100f; }

    private float stepGoal() { return (float) Math.pow(stepFactor(), steps); }

    /** Fewest steps allowed: the first step that reaches 1x (magnification() clamps anything below to 1x). */
    private int fewestSteps() {
        double factor = stepFactor();
        if (factor <= 1.0001) return 0;
        return -(int) Math.ceil(Math.log(power.get()) / Math.log(factor) - 1.0E-6);
    }

    private void clampSteps() {
        int most = Math.round(maxSteps.get());
        if (steps > most) steps = most;
        int least = fewestSteps();
        if (steps < least) steps = least;
    }

    private void nudge(int direction) {
        steps += direction;
        clampSteps();
    }

    /** Total world magnification for this frame (1 = none). Pure: reads state only. */
    public float magnification(float partialTicks) {
        float stepped = stepBefore + (stepNow - stepBefore) * partialTicks;
        float mainFull = Math.max(1f, power.get() * stepped);
        float main = 1f + (mainFull - 1f) * mainRamp.at(ticks, partialTicks);
        float cine = 1f + (cinePower.get() - 1f) * cineRamp.at(ticks, partialTicks);
        float total = main * cine;
        return total < 1f ? 1f : Math.min(MOST, total);
    }

    // ---- hooks (render thread, read only) ----

    /** The FOV after zoom; {@code world} false is the hand. */
    public static float fov(float fov, float partialTicks, boolean world) {
        ZoomModule m = instance;
        if (m == null || !world && !m.bigHand.on()) return fov;
        try {
            float total = m.magnification(partialTicks);
            return total <= 1f ? fov : fov / total;
        } catch (Throwable t) {
            Luka.report("zoom fov", t);
            return fov;
        }
    }

    /** The mouse wheel moved by {@code delta}; true when it was spent on zoom steps (the game must not see it). */
    public static boolean takeWheel(double delta) {
        ZoomModule m = instance;
        if (m == null || delta == 0 || !m.mainOn || !m.enabled() || !m.wheel.on() || m.keysOnly.on() || m.mc.screen != null) return false;
        m.nudge(delta > 0 ? 1 : -1);
        return true;
    }

    /** How much mouse turning is scaled while zoomed (1 = normal). */
    public static double aimScale() {
        ZoomModule m = instance;
        if (m == null) return 1;
        float total = m.lastTotal;
        float strength = m.slowAim.get() / 100f;
        if (total <= 1.0001f || strength <= 0f) return 1;
        return 1f + (1f / total - 1f) * strength;
    }

    /** True while vanilla's cinematic camera should be on. */
    public static boolean forcesSmoothCamera() {
        ZoomModule m = instance;
        return m != null && (m.cineOn || m.mainOn && m.smoothAim.get() > 0f);
    }

    /** True while the cinematic zoom wants the HUD gone. */
    public static boolean hidesHud() {
        ZoomModule m = instance;
        return m != null && m.cineOn && m.cineHideHud.on();
    }

    public static void handPass(boolean on) {
        ZoomModule m = instance;
        if (m != null) m.handPass = on;
    }

    /** Scale for the walking bob being drawn now (world or hand pass). */
    public static float bobScale() {
        ZoomModule m = instance;
        if (m == null || !m.calmBob.on()) return 1f;
        if (m.handPass && !m.bigHand.on()) return 1f;
        float total = m.lastTotal;
        return total <= 1.0001f ? 1f : (float) Math.pow(total, -0.75);
    }
}
