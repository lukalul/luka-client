package dev.luka.module.hud;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;

/**
 * The player's own input for replays (2026-12-03, owner: luka's HUD must work in replays on 1.21.11 too): keys held and
 * clicks, recorded by SubFrame next to its frames (InputBridge, by class name) and played back in order, so Keystrokes
 * and CPS show the recorded player instead of the viewer. Layout v1: {VERSION, key bits, left clicks, right clicks}.
 */
public final class InputTrack {
    public static final int VERSION = 1;
    public static final int FORWARD = 1, LEFT = 2, BACK = 4, RIGHT = 8, JUMP = 16, SNEAK = 32, ATTACK = 64, USE = 128;

    private static int pendingLeft, pendingRight, lastKeys = -1;
    private static volatile boolean replaying;
    private static volatile int replayKeys;

    private InputTrack() {}

    /** A live click (CpsModule.click). */
    static void click(boolean right) {
        if (right) pendingRight++;
        else pendingLeft++;
    }

    /** True while a replay drives the HUD: live keys and clicks are not shown then. */
    public static boolean replaying() { return replaying; }

    /** Whether a key is held: the recorded one during a replay, the live one otherwise. */
    public static boolean down(int bit, KeyMapping live) {
        return replaying ? (replayKeys & bit) != 0 : live.isDown();
    }

    private static int keys(Options o) {
        int k = 0;
        if (o.keyUp.isDown()) k |= FORWARD;
        if (o.keyLeft.isDown()) k |= LEFT;
        if (o.keyDown.isDown()) k |= BACK;
        if (o.keyRight.isDown()) k |= RIGHT;
        if (o.keyJump.isDown()) k |= JUMP;
        if (o.keyShift.isDown()) k |= SNEAK;
        if (o.keyAttack.isDown()) k |= ATTACK;
        if (o.keyUse.isDown()) k |= USE;
        return k;
    }

    /** Recording (SubFrame, every frame): what changed since the last call, or null. */
    public static int[] capture() {
        if (replaying) return null;
        int k = keys(Minecraft.getInstance().options);
        if (k == lastKeys && pendingLeft == 0 && pendingRight == 0) return null;
        int[] d = {VERSION, k, pendingLeft, pendingRight};
        lastKeys = k;
        pendingLeft = 0;
        pendingRight = 0;
        return d;
    }

    /** Playback: one recorded entry, at its moment. */
    public static void replay(int[] d) {
        if (d == null || d.length < 4 || d[0] != VERSION) return;
        replaying = true;
        replayKeys = d[1];
        for (int i = 0; i < Math.min(d[2], 100); i++) CpsModule.replayClick(false);
        for (int i = 0; i < Math.min(d[3], 100); i++) CpsModule.replayClick(true);
    }

    /** The replay closed (or jumped back): back to live input. */
    public static void replayEnd() {
        replaying = false;
        replayKeys = 0;
        lastKeys = -1;
        CpsModule.clear();
    }
}
