package dev.luka.mixin.move;

import dev.luka.module.move.FreelookModule;
import dev.luka.module.move.ZoomModule;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Zoom (slower aim, wheel steps, smooth aim) and Freelook (the mouse turns the camera) on the mouse. */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Redirect(method = "turnPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;turn(DD)V"), require = 0)
    private void luka$turn(LocalPlayer player, double dx, double dy) {
        double scale = 1;
        try {
            scale = ZoomModule.aimScale();
            if (FreelookModule.turn(player, dx * scale, dy * scale)) return;
        } catch (Throwable t) {
            dev.luka.Luka.report("mouse turn", t);
        }
        player.turn(dx * scale, dy * scale);
    }

    @Redirect(method = "turnPlayer", at = @At(value = "FIELD", target = "Lnet/minecraft/client/Options;smoothCamera:Z", opcode = Opcodes.GETFIELD), require = 0)
    private boolean luka$smooth(Options options) {
        return options.smoothCamera || ZoomModule.forcesSmoothCamera() || FreelookModule.forcesSmoothCamera();
    }

    @Inject(method = "onScroll", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$scroll(long window, double dx, double dy, CallbackInfo ci) {
        try {
            if (ZoomModule.takeWheel(dy)) ci.cancel();
        } catch (Throwable t) {
            dev.luka.Luka.report("zoom wheel", t);
        }
    }
}
