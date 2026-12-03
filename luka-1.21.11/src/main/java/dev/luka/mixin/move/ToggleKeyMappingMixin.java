package dev.luka.mixin.move;

import dev.luka.module.move.ToggleSprintModule;
import java.util.function.BooleanSupplier;
import net.minecraft.client.ToggleKeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Toggle sprint / toggle sneak: while luka's module is on it decides whether the sprint and sneak keys toggle. */
@Mixin(ToggleKeyMapping.class)
public abstract class ToggleKeyMappingMixin {
    @Redirect(method = {"setDown", "release", "shouldSetOnIngameFocus", "shouldRestoreStateOnScreenClosed"},
            at = @At(value = "INVOKE", target = "Ljava/util/function/BooleanSupplier;getAsBoolean()Z"), require = 0)
    private boolean luka$needsToggle(BooleanSupplier vanilla) {
        Boolean luka = ToggleSprintModule.needsToggle(this);
        return luka != null ? luka : vanilla.getAsBoolean();
    }
}
