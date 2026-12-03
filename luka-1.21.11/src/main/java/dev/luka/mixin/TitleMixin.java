package dev.luka.mixin;

import dev.luka.gui.LukaTitleScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Every time the game opens its own title screen, luka's opens instead. */
@Mixin(Minecraft.class) // 1.21.11: setScreen is on Minecraft (26.x moved it to Gui)
public abstract class TitleMixin {
    @ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true, require = 0)
    private Screen luka$title(Screen screen) {
        return screen != null && screen.getClass() == TitleScreen.class ? new LukaTitleScreen() : screen;
    }
}
