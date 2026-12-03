package dev.luka.mixin.render;

import com.mojang.blaze3d.platform.Window;
import dev.luka.Luka;
import dev.luka.module.render.BorderlessModule;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Borderless fullscreen as the kind of the game's fullscreen (luka V2; see {@link BorderlessModule}). The window's own
 * {@code fullscreen} flag stays "the game is fullscreen" (F11 and Video Settings flip it, it shows in Video Settings);
 * {@code setMode}, which carries a change out, makes the borderless window instead of exclusive fullscreen while that kind is
 * chosen, and puts the window from before back when it ends.
 */
@Mixin(Window.class)
public abstract class BorderlessWindowMixin implements BorderlessModule.ModeWindow {
    @Shadow @Final private long handle;
    @Shadow private boolean fullscreen;
    @Shadow private boolean actuallyFullscreen;
    @Shadow private int windowedX;
    @Shadow private int windowedY;
    @Shadow private int windowedWidth;
    @Shadow private int windowedHeight;
    @Shadow private int x;
    @Shadow private int y;
    @Shadow private int width;
    @Shadow private int height;

    /** Fullscreen saved on with the borderless kind: the window is made as a window; the first tick makes it borderless. */
    @ModifyArg(method = "<init>", at = @At(value = "INVOKE", target = "Lorg/lwjgl/glfw/GLFW;glfwCreateWindow(IILjava/lang/CharSequence;JJ)J"),
            index = 3, require = 0)
    private long luka$startWindowed(long monitor) {
        try {
            return monitor != 0L && BorderlessModule.wanted() ? 0L : monitor;
        } catch (Throwable t) {
            return monitor;
        }
    }

    @Inject(method = "setMode", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$borderlessMode(CallbackInfo ci) {
        try {
            BorderlessModule b = BorderlessModule.instance();
            if (b == null) return;
            if (fullscreen && BorderlessModule.wanted()) {
                ci.cancel();
                // while the window is being made its move / resize events are not hooked yet: the first tick does it
                if (!b.started()) return;
                if (GLFW.glfwGetWindowMonitor(handle) != 0L) {
                    // exclusive fullscreen -> back to the window it came from, then borderless from there
                    GLFW.glfwSetWindowMonitor(handle, 0L, windowedX, windowedY, windowedWidth, windowedHeight, GLFW.GLFW_DONT_CARE);
                    b.cover(handle, windowedX, windowedY, windowedWidth, windowedHeight);
                } else {
                    b.cover(handle, x, y, width, height);
                }
                return;
            }
            if (!b.applied()) return;
            int[] before = b.uncover(handle);
            if (before == null) return;
            // the game goes on: to a window (it puts windowedX.. back) or, when the switch went off while borderless, to
            // exclusive fullscreen (it keeps x, y, width, height as the window to come back to)
            windowedX = x = before[0];
            windowedY = y = before[1];
            windowedWidth = width = before[2];
            windowedHeight = height = before[3];
        } catch (Throwable t) {
            Luka.report("borderless window", t);
        }
    }

    /** The next frame's updateDisplay sees a change and calls setMode (and resizes the game's buffers) again. */
    @Override
    public void luka$redoMode() {
        actuallyFullscreen = !fullscreen;
    }
}
