package dev.hcfopt.mixin;

import dev.hcfopt.BodyParts;
import net.minecraft.client.model.ModelBox;
import net.minecraft.client.model.ModelRenderer;
import net.minecraft.client.renderer.Tessellator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ModelRenderer.class)
abstract class BodyPartMixin {
    @Inject(method = "compileDisplayList", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glNewList(II)V",
        remap = false, shift = At.Shift.AFTER), require = 0)
    private void hcfopt$begin(float scale, CallbackInfo ci) {
        BodyParts.begin();
    }

    /** A box of another kind may draw by itself: the faces so far go first. */
    @Redirect(method = "compileDisplayList", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/model/ModelBox;render(Lnet/minecraft/client/renderer/Tessellator;F)V"), require = 0)
    private void hcfopt$box(ModelBox box, Tessellator tessellator, float scale) {
        if (box.getClass() == ModelBox.class) {
            box.render(tessellator, scale);
        } else {
            BodyParts.end();
            box.render(tessellator, scale);
            BodyParts.begin();
        }
    }

    @Inject(method = "compileDisplayList", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glEndList()V",
        remap = false), require = 0)
    private void hcfopt$end(float scale, CallbackInfo ci) {
        BodyParts.end();
    }
}
