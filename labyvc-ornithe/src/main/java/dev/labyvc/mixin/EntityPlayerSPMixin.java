package dev.labyvc.mixin;

import dev.labyvc.command.LabyVcCommand;
import net.minecraft.client.entity.EntityPlayerSP;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityPlayerSP.class)
public abstract class EntityPlayerSPMixin {
    @Inject(method = "sendChatMessage", at = @At("HEAD"), cancellable = true, require = 0)
    private void labyvc$handleLocalCommand(String message, CallbackInfo ci) {
        if (LabyVcCommand.handleOutgoingChat(message)) {
            ci.cancel();
        }
    }
}
