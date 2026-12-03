package dev.luka.mixin.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.luka.module.render.OverlayTweaks;
import dev.luka.module.render.ShakeTweaks;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.gui.render.state.GuiRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Overlay Tweaks (hand with F1) and Shake Tweaks (camera / hand bob and hurt tilt apart, bob without
 * the sideways sway). renderLevel applies bob and tilt to the camera, renderItemInHand to the hand.
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Shadow
    private void bobHurt(PoseStack pose, float partial) { }

    @Shadow
    private void bobView(PoseStack pose, float partial) { }

    // Overlay Tweaks' sky in cleared lava: 26.3's extractCamera redirect lives in SkyFluidMixin (LevelRenderer.addSkyPass) on 1.21.11.

    @Redirect(method = "renderItemInHand", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/Options;hideGui:Z", opcode = Opcodes.GETFIELD), require = 0)
    private boolean luka$handHud(net.minecraft.client.Options options) {
        return OverlayTweaks.handSeesHiddenHud(options.hideGui);
    }

    @Redirect(method = "renderItemInHand", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;bobHurt(Lcom/mojang/blaze3d/vertex/PoseStack;F)V"),
            require = 0)
    private void luka$handHurt(GameRenderer self, PoseStack pose, float partial) {
        if (ShakeTweaks.keepsHandHurt()) bobHurt(pose, partial);
    }

    @Redirect(method = "renderItemInHand", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;bobView(Lcom/mojang/blaze3d/vertex/PoseStack;F)V"),
            require = 0)
    private void luka$handBob(GameRenderer self, PoseStack pose, float partial) {
        if (ShakeTweaks.keepsHandBob()) bobView(pose, partial);
    }

    @Redirect(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;bobHurt(Lcom/mojang/blaze3d/vertex/PoseStack;F)V"),
            require = 0)
    private void luka$viewHurt(GameRenderer self, PoseStack pose, float partial) {
        if (ShakeTweaks.keepsViewHurt()) bobHurt(pose, partial);
    }

    @Redirect(method = "renderLevel", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/GameRenderer;bobView(Lcom/mojang/blaze3d/vertex/PoseStack;F)V"),
            require = 0)
    private void luka$viewBob(GameRenderer self, PoseStack pose, float partial) {
        if (ShakeTweaks.keepsViewBob()) bobView(pose, partial);
    }

    /** The bob's sideways shift. */
    @ModifyArg(method = "bobView", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(FFF)V"),
            index = 0, require = 0)
    private float luka$bobSideways(float x) {
        return ShakeTweaks.verticalOnly() ? 0f : x;
    }

    /** The bob's roll (the first rotation, around Z). */
    @ModifyArg(method = "bobView", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;rotateDegrees(Lcom/mojang/math/Axis;F)V", ordinal = 0),
            index = 1, require = 0)
    private float luka$bobRoll(float degrees) {
        return ShakeTweaks.verticalOnly() ? 0f : degrees;
    }
}
