package dev.subframe.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Recording: the player opening their own inventory (only the client knows). */
@Mixin(Minecraft.class) // 1.21.11: setScreen is on Minecraft (26.x moved it to Gui)
public abstract class GuiMixin {
    @Inject(method = "setScreen", at = @At("HEAD"), require = 0)
    private void subframe$screen(Screen screen, CallbackInfo ci) {
        if (screen instanceof InventoryScreen) {
            dev.subframe.Hooks.clientUi(6);
        }
    }
}
