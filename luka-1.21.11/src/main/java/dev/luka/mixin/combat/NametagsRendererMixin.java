package dev.luka.mixin.combat;

import dev.luka.module.combat.NametagsModule;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.feature.NameTagFeatureRenderer;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Nametags where 1.21.11 draws the labels (NameTagFeatureRenderer.render): text shadow, and "blocked by walls" (the see-through
 * part is drawn depth-tested like the rest).
 */
@Mixin(NameTagFeatureRenderer.class)
public abstract class NametagsRendererMixin {
    @Redirect(method = "render", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/gui/Font$DisplayMode;SEE_THROUGH:Lnet/minecraft/client/gui/Font$DisplayMode;",
            opcode = Opcodes.GETSTATIC), require = 0)
    private Font.DisplayMode luka$nametagWallsMode() {
        try {
            return NametagsModule.blockedByWalls() ? Font.DisplayMode.NORMAL : Font.DisplayMode.SEE_THROUGH;
        } catch (Throwable t) {
            return Font.DisplayMode.SEE_THROUGH;
        }
    }

    @ModifyArg(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/Font;drawInBatch(Lnet/minecraft/network/chat/Component;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)V"),
            index = 4, require = 0)
    private boolean luka$nametagShadow(boolean shadow) {
        try {
            return NametagsModule.shadow(shadow);
        } catch (Throwable t) {
            return shadow;
        }
    }
}
