package dev.schematics.mixin;

import dev.schematics.Schematics;
import net.minecraft.client.renderer.RenderGlobal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderGlobal.class)
public abstract class RenderGlobalMixin {
    /** The game makes the whole world again (other textures, smooth lighting): the building with it. */
    @Inject(method = "loadRenderers", at = @At("RETURN"), require = 0)
    private void schematics$again(CallbackInfo ci) {
        Schematics.again();
    }
}
