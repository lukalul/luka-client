package dev.hcfopt.mixin;

import dev.hcfopt.BodyParts;
import net.minecraft.client.model.TexturedQuad;
import net.minecraft.client.renderer.Tessellator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(TexturedQuad.class)
abstract class BodyFaceMixin {
    @Redirect(method = "draw", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/Tessellator;startDrawingQuads()V"), require = 0)
    private void hcfopt$start(Tessellator tessellator) {
        BodyParts.startQuad(tessellator);
    }

    @Redirect(method = "draw", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/Tessellator;draw()I"), require = 0)
    private int hcfopt$end(Tessellator tessellator) {
        return BodyParts.endQuad(tessellator);
    }
}
