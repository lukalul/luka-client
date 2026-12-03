package dev.luka.module.hud;

import dev.luka.module.HudModule;
import dev.luka.setting.Setting;
import java.util.ArrayDeque;
import net.minecraft.client.gui.GuiGraphics;

/** Clicks per second: left clicks, optionally with right clicks ("12 | 4 CPS"). */
public final class CpsModule extends HudModule {
    private final Setting.Toggle showRight = add(new Setting.Toggle("Show right clicks", false, ""));
    private static final ArrayDeque<Long> LEFT = new ArrayDeque<>(), RIGHT = new ArrayDeque<>();

    public CpsModule() { super("CPS", "Clicks per second", true, 0.005f, 0.34f); }

    /** Called for every mouse button press (render thread). 26.x numbers: 1 left, 3 right. */
    public static void click(int button) {
        if (InputTrack.replaying()) return; // a replay shows the recorded clicks, not the viewer's
        long now = System.nanoTime();
        if (button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) {
            LEFT.addLast(now);
            InputTrack.click(false);
        } else if (button == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_RIGHT) {
            RIGHT.addLast(now);
            InputTrack.click(true);
        }
    }

    /** A recorded click played back by a replay (InputTrack.replay). */
    static void replayClick(boolean right) {
        (right ? RIGHT : LEFT).addLast(System.nanoTime());
    }

    /** Forget all clicks (a replay closed or jumped back). */
    static void clear() {
        LEFT.clear();
        RIGHT.clear();
    }

    private static int count(ArrayDeque<Long> q) {
        long cutoff = System.nanoTime() - 1_000_000_000L;
        while (!q.isEmpty() && q.peekFirst() < cutoff) q.pollFirst();
        return q.size();
    }

    /** Left clicks in the last second (Keystrokes' CPS line). */
    public static int leftCps() { return count(LEFT); }

    /** Right clicks in the last second. */
    public static int rightCps() { return count(RIGHT); }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        int l = count(LEFT), r = count(RIGHT);
        String s = showRight.on() ? l + " | " + r + " CPS" : l + " CPS";
        size(textWidth(s), 9);
        text(g, s, 0, 0, color());
    }
}
