package dev.luka.module.blur;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;

/**
 * Motion Blur from the 1.8.9 motionblur mod: frame-history blending that is frame-rate independent (weights as they are at
 * 240 FPS, see {@link BlurMath}). Runs after the world and its post effects and before the GUI, so the HUD and menus stay
 * sharp; the first-person hand is part of the world pass and is blurred with it, as in 1.8.9.
 */
public final class MotionBlurModule extends Module {
    static final String V1 = "V1 Phosphor", V2 = "V2 Blend", V3 = "V3 Capped blend";
    private static volatile MotionBlurModule instance;

    private final Setting.Choice mode = add(new Setting.Choice("Mode", V3,
        "V1: bright things leave fading ghosts. V2: even smear, gets long at high levels. V3: even smear with a limit, never mushy",
        V1, V2, V3));
    private final Setting.Slider level = add(new Setting.Slider("Level", 5, 1, 10, 1,
        "How long the trail lasts. 1 is faint, 10 is a long smear"));
    private final Setting.Toggle blurMenus = add(new Setting.Toggle("Blur while in menus", true,
        "Keeps the world-background blur running while a menu is open"));
    private final Setting.Slider frameSkip = add(new Setting.Slider("Blend every Nth frame", 1, 1, 10, 1,
        "1 blends every frame; higher trades smoothness for less GPU work"));

    private final BlurRenderer renderer = new BlurRenderer();
    // the 1.8.9 BlurState: when a frame seeds the history, is blended, or is left alone
    private boolean historyValid;
    private int frame;
    private int lastWidth = -1, lastHeight = -1;
    private Object lastLevel, lastPlayer;
    private long lastBlendNanos;

    public MotionBlurModule() {
        super("Motion Blur", "VISUALS", "Blurs the world between frames, the same at any frame rate. The HUD and menus stay sharp", false);
        instance = this;
    }

    @Override
    protected void onEnable() {
        resetHistory();
        lastBlendNanos = 0L;
        renderer.clearFailure();
    }

    @Override
    protected void onDisable() {
        resetHistory();
        // the GPU textures are freed by the next frame (on the render thread)
    }

    private void resetHistory() {
        historyValid = false;
        frame = 0;
    }

    /** GameRenderer.render, right after the world and its post effects, before the GUI. */
    public static void afterWorld(GameRenderer gameRenderer) {
        MotionBlurModule m = instance;
        if (m == null) return;
        if (!m.enabled()) {
            if (m.renderer.hasResources()) m.releaseQuietly();
            return;
        }
        try {
            m.render(gameRenderer);
        } catch (Throwable t) {
            Luka.report("motion blur", t);
            m.resetHistory();
        }
    }

    private void releaseQuietly() {
        try {
            renderer.release();
        } catch (Throwable t) {
            Luka.report("motion blur release", t);
        }
    }

    private int modeIndex() {
        String v = mode.get();
        if (V1.equals(v)) return BlurMath.MODE_PHOSPHOR;
        if (V2.equals(v)) return BlurMath.MODE_BLEND;
        return BlurMath.MODE_CAPPED;
    }

    private void render(GameRenderer gameRenderer) {
        if (renderer.failed()) return;
        Minecraft mc = this.mc;
        RenderTarget main = mc.getMainRenderTarget();
        if (main == null) return;
        int lvl = BlurMath.clamp(Math.round(level.get()), 1, 10);
        int skip = BlurMath.clamp(Math.round(frameSkip.get()), 1, 10);
        boolean allowed = mc.screen == null || blurMenus.on();
        Object world = mc.level, player = mc.player;
        int w = main.width, h = main.height;
        if (!allowed || w <= 0 || h <= 0 || world == null) {
            resetHistory();
            return;
        }
        if (w != lastWidth || h != lastHeight || world != lastLevel || player != lastPlayer) {
            lastWidth = w;
            lastHeight = h;
            lastLevel = world;
            lastPlayer = player;
            resetHistory();
        }
        frame++;
        if (!historyValid) {
            historyValid = true;
            renderer.seed(main);
            lastBlendNanos = System.nanoTime();
            return;
        }
        if (frame % skip != 0) return; // as in 1.8.9: frames between blends show as they are
        long now = System.nanoTime();
        // a blend stands for every frame since the last one: with "Blend every Nth frame" that is N frames
        double dt = lastBlendNanos == 0L ? BlurMath.referenceDt(skip) : (now - lastBlendNanos) / 1_000_000_000.0;
        lastBlendNanos = now;
        int modeIndex = modeIndex();
        float keep = (float) BlurMath.retention(BlurMath.frameWeight(lvl, modeIndex), dt);
        renderer.blend(main, keep, modeIndex);
    }
}
