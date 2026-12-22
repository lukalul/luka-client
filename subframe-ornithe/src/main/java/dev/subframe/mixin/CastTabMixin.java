package dev.subframe.mixin;

import dev.subframe.Cast;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The heads in the player list wear the skin a clip gives (Cast). */
@Mixin(NetworkPlayerInfo.class)
abstract class CastTabMixin {
    @Shadow
    public abstract GameProfile getGameProfile();

    @Inject(method = "getLocationSkin", at = @At("RETURN"), cancellable = true, require = 0)
    private void subframe$head(CallbackInfoReturnable<ResourceLocation> cir) {
        ResourceLocation skin = getGameProfile() == null ? null : Cast.skin(getGameProfile().getName());
        if (skin != null) {
            cir.setReturnValue(skin);
        }
    }
}
