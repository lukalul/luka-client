package dev.luka.mixin.move;

import dev.luka.module.move.ToggleSprintModule;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Always sprint and sneak in containers: the movement keys after vanilla read them. */
@Mixin(KeyboardInput.class)
public abstract class KeyboardInputMixin extends ClientInput {
    @Inject(method = "tick", at = @At("TAIL"), require = 0)
    private void luka$keys(CallbackInfo ci) {
        try {
            keyPresses = ToggleSprintModule.adjust(keyPresses);
        } catch (Throwable t) {
            dev.luka.Luka.report("toggle sprint input", t);
        }
    }
}
