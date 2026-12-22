package dev.subframe.mixin;

import dev.subframe.SubFrameMod;
import net.minecraft.client.entity.EntityPlayerSP;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The player's own sounds (footsteps, landing, hurt, eating, ...): the server sends them to everyone but the player, whose
 * client plays them itself here, so recordings never had them.
 */
@Mixin(EntityPlayerSP.class)
abstract class EntityPlayerSPSoundMixin {
    @Inject(method = "playSound(Ljava/lang/String;FF)V", at = @At("HEAD"), require = 0)
    private void subframe$ownSound(String name, float volume, float pitch, CallbackInfo ci) {
        EntityPlayerSP self = (EntityPlayerSP) (Object) this;
        SubFrameMod.onOwnSound(name, self.posX, self.posY - self.yOffset, self.posZ, volume, pitch);
    }
}
