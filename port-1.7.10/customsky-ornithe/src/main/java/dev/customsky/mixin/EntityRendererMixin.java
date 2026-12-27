package dev.customsky.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.customsky.CustomSky;
import dev.luka.compat.GlStateManager;
import java.nio.FloatBuffer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.EntityRenderer;
import net.minecraft.client.renderer.GLAllocation;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.texture.TextureMap;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.glu.Project;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws the sky after the blocks when a pack brings its own: its pictures fill the whole screen, one over the other, and
 * most of that then lies behind blocks. Everything in the sky is put on the far end of the depth range, so it only
 * reaches the pixels no block was drawn to.
 */
@Mixin(value = EntityRenderer.class, priority = 1100)
public abstract class EntityRendererMixin {
    @Shadow private Minecraft mc;
    @Shadow private float farPlaneDistance;
    @Shadow private float fogColorRed;
    @Shadow private float fogColorGreen;
    @Shadow private float fogColorBlue;
    @Shadow private boolean cloudFog;
    @Shadow private double cameraZoom;

    @Shadow private float getFOVModifier(float partialTicks, boolean useFOVSetting) { throw new AssertionError(); }
    @Shadow private void setupFog(int startCoords, float partialTicks) { throw new AssertionError(); }

    @Unique private boolean customsky$waiting;
    /** Depth becomes w, so that it is 1, the cleared value, after the division. Column by column. */
    @Unique private static final FloatBuffer FARTHEST = customsky$farthest();

    @Unique
    private static FloatBuffer customsky$farthest() {
        FloatBuffer matrix = GLAllocation.createDirectFloatBuffer(16);
        matrix.put(new float[] {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 1, 1}).flip();
        return matrix;
    }

    /** Painted before the world, while no picture of the frame is begun. */
    @Inject(method = "renderWorld", at = @At("HEAD"), require = 0)
    private void customsky$paint(float partialTicks, long finishTimeNano, CallbackInfo ci) {
        dev.customsky.ShaderSky.frame(partialTicks);
    }

    /** Far hills fade into the shader sky. Fog Control's own colour, set further in, still wins. */
    @WrapOperation(method = "updateFogColor", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glClearColor(FFFF)V", remap = false), require = 0)
    private void customsky$fog(float red, float green, float blue, float alpha, Operation<Void> original) {
        float[] sky = cloudFog ? null : dev.customsky.ShaderSky.fog(red, green, blue);
        if (sky != null) {
            fogColorRed = red = sky[0];
            fogColorGreen = green = sky[1];
            fogColorBlue = blue = sky[2];
        }
        original.call(red, green, blue, alpha);
    }

    /** Clouds are drawn before the blocks and blend with the sky, so with them the sky keeps its place. */
    @WrapOperation(method = "renderWorld", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderGlobal;renderSky(F)V"), require = 0)
    private void customsky$wait(RenderGlobal world, float partialTicks, Operation<Void> original) {
        customsky$waiting = CustomSky.late() && mc.theWorld.provider.isSurfaceWorld() && !mc.gameSettings.shouldRenderClouds()
            && !mc.gameSettings.anaglyph && cameraZoom == 1.0D && !mc.playerController.enableEverythingIsScrewedUpMode();
        if (!customsky$waiting) original.call(world, partialTicks);
    }

    /** Right after the solid blocks; the entities, water and everything else see-through come later. */
    @Inject(method = "renderWorld", at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/GL11;glAlphaFunc(IF)V", ordinal = 1, shift = At.Shift.AFTER, remap = false), require = 0)
    private void customsky$draw(float partialTicks, long finishTimeNano, CallbackInfo ci) {
        if (!customsky$waiting) return;
        customsky$waiting = false;
        setupFog(-1, partialTicks);
        customsky$projection(partialTicks, true);
        mc.renderGlobal.renderSky(partialTicks);
        customsky$projection(partialTicks, false);
        GL11.glEnable(GL11.GL_FOG);
        setupFog(0, partialTicks);
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        mc.getTextureManager().bindTexture(TextureMap.locationBlocksTexture);
    }

    @Unique
    private void customsky$projection(float partialTicks, boolean farthest) {
        GlStateManager.matrixMode(GL11.GL_PROJECTION);
        GlStateManager.loadIdentity();
        if (farthest) GlStateManager.multMatrix(FARTHEST);
        Project.gluPerspective(getFOVModifier(partialTicks, true), (float) mc.displayWidth / (float) mc.displayHeight, 0.05F, farPlaneDistance * 2.0F);
        GlStateManager.matrixMode(GL11.GL_MODELVIEW);
    }
}
