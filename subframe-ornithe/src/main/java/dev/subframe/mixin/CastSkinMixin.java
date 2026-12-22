package dev.subframe.mixin;

import dev.subframe.Cast;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The skin a clip gives a player (Cast): the model, the first-person arm. */
@Mixin(AbstractClientPlayer.class)
abstract class CastSkinMixin {
    @Inject(method = "getLocationSkin()Lnet/minecraft/util/ResourceLocation;", at = @At("RETURN"), cancellable = true, require = 0)
    private void subframe$skin(CallbackInfoReturnable<ResourceLocation> cir) {
        ResourceLocation skin = Cast.skin(((AbstractClientPlayer) (Object) this).getGameProfile().getName());
        if (skin != null) {
            cir.setReturnValue(skin);
        }
    }

    @Inject(method = "getSkinType()Ljava/lang/String;", at = @At("RETURN"), cancellable = true, require = 0)
    private void subframe$arms(CallbackInfoReturnable<String> cir) {
        Boolean slim = Cast.slim(((AbstractClientPlayer) (Object) this).getGameProfile().getName());
        if (slim != null) {
            cir.setReturnValue(slim ? "slim" : "default");
        }
    }
}
