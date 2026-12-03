package dev.luka.mixin.move;

import dev.luka.module.move.ZoomModule;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Zoom vs. vanilla's hotbar save/load activators: in Minecraft.handleKeybinds the first two KeyMapping.isDown calls read
 * keySaveHotbarActivator and keyLoadHotbarActivator (C by default, luka's zoom key too). While the zoom key bound to
 * the same key is held they read as up, so a number key while zooming only selects the slot.
 */
@Mixin(Minecraft.class)
public abstract class HotbarActivatorMixin {
    @Redirect(method = "handleKeybinds", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;isDown()Z", ordinal = 0), require = 0)
    private boolean luka$saveActivator(KeyMapping key) {
        return key.isDown() && !takenByZoom(key);
    }

    @Redirect(method = "handleKeybinds", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;isDown()Z", ordinal = 1), require = 0)
    private boolean luka$loadActivator(KeyMapping key) {
        return key.isDown() && !takenByZoom(key);
    }

    private static boolean takenByZoom(KeyMapping key) {
        try {
            return ZoomModule.takesHotbarActivator(key);
        } catch (Throwable t) {
            return false;
        }
    }
}
