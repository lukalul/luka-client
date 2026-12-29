package dev.subframe;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.minecraft.entity.EntityLivingBase;

/**
 * The hand smoothing of luka's Motion Blur (swings, sway, block-hits) is always on while a replay plays, whatever its own
 * switches say. Found by class name (no compile link); without that mod the hand moves as the game moves it.
 */
final class HandBridge {
    private static Field replay;
    private static Method swingTick;
    private static boolean resolved, missing;

    private HandBridge() {
    }

    private static boolean ready() {
        if (!resolved) {
            resolved = true;
            try {
                replay = Class.forName("dev.motionblur.MotionBlurSettings").getField("replay");
                swingTick = Class.forName("dev.motionblur.SmoothedSwing").getMethod("motionblur$swingTick", boolean.class);
            } catch (Throwable notThere) {
                missing = true;
            }
        }
        return !missing;
    }

    /** The recorded state of a tick was put on the player. {@code jumped}: many ticks run at once (a seek). */
    static void tick(EntityLivingBase player, boolean jumped) {
        if (!ready()) {
            return;
        }
        try {
            replay.setBoolean(null, true);
            if (swingTick.getDeclaringClass().isInstance(player)) {
                swingTick.invoke(player, jumped);
            }
        } catch (Throwable t) {
            missing = true;
            SubFrameMod.LOG.warn("The hand smoothing stopped: " + t);
        }
    }

    static void end() {
        if (resolved && replay != null) {
            try {
                replay.setBoolean(null, false);
            } catch (Throwable ignored) {
                // nothing to put back
            }
        }
    }
}
