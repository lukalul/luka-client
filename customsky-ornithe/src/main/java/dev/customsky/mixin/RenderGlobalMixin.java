package dev.customsky.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.customsky.CustomSky;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.RenderHelper;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.vertex.VertexBuffer;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderGlobal.class)
public abstract class RenderGlobalMixin {
    @Unique private boolean customsky$covered;

    @Inject(method = "renderSky(FI)V", at = @At("HEAD"), require = 0)
    private void customsky$measure(float partialTicks, int pass, CallbackInfo ci) {
        customsky$covered = false;
        int dimension = Minecraft.getMinecraft().theWorld.provider.getDimensionId();
        if (dimension != 1 && Minecraft.getMinecraft().theWorld.provider.isSurfaceWorld()) customsky$covered = CustomSky.covers(partialTicks);
    }

    /** The game's own dome (display list and "Use VBOs" path) fills the screen under a pack's sky that hides all of it. */
    @WrapWithCondition(method = "renderSky(FI)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;callList(I)V", ordinal = 0), require = 0)
    private boolean customsky$domeList(int list) {
        return !customsky$covered;
    }

    @WrapWithCondition(method = "renderSky(FI)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/vertex/VertexBuffer;drawArrays(I)V", ordinal = 0), require = 0)
    private boolean customsky$domeBuffer(VertexBuffer buffer, int mode) {
        return !customsky$covered;
    }

    /** Right before the sun and moon, so they stay on top of the layers. */
    @Inject(method = "renderSky(FI)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;pushMatrix()V", ordinal = 1), require = 0)
    private void customsky$layers(float partialTicks, int pass, CallbackInfo ci) {
        if (!CustomSky.active()) return;
        CustomSky.render(partialTicks);
        GlStateManager.tryBlendFuncSeparate(770, 1, 1, 0);
    }

    @Redirect(method = "renderSky(FI)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/TextureManager;bindTexture(Lnet/minecraft/util/ResourceLocation;)V", ordinal = 0), require = 0)
    private void customsky$sun(TextureManager textures, ResourceLocation location) {
        textures.bindTexture(CustomSky.celestial(location, true));
        float fade = CustomSky.celestialFade(true, 1.0F);
        if (fade < 1.0F) net.minecraft.client.renderer.GlStateManager.color(1.0F, 1.0F, 1.0F, fade * (1.0F - Minecraft.getMinecraft().theWorld.getRainStrength(1.0F)));
    }

    @Redirect(method = "renderSky(FI)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/texture/TextureManager;bindTexture(Lnet/minecraft/util/ResourceLocation;)V", ordinal = 1), require = 0)
    private void customsky$moon(TextureManager textures, ResourceLocation location) {
        textures.bindTexture(CustomSky.celestial(location, false));
        float fade = CustomSky.celestialFade(false, 1.0F);
        if (fade < 1.0F) net.minecraft.client.renderer.GlStateManager.color(1.0F, 1.0F, 1.0F, fade * (1.0F - Minecraft.getMinecraft().theWorld.getRainStrength(1.0F)));
    }

    /** A pack's sky brings its own stars. */
    @Redirect(method = "renderSky(FI)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/WorldClient;getStarBrightness(F)F"), require = 0)
    private float customsky$stars(WorldClient world, float partialTicks) {
        return CustomSky.active() ? 0.0F : world.getStarBrightness(partialTicks);
    }

    /** The End's starfield box is replaced entirely when the pack has an End sky. */
    @Inject(method = "renderSkyEnd", at = @At("HEAD"), cancellable = true, require = 0)
    private void customsky$end(CallbackInfo ci) {
        if (!CustomSky.active()) return;
        GlStateManager.disableFog();
        GlStateManager.disableAlpha();
        RenderHelper.disableStandardItemLighting();
        GlStateManager.depthMask(false);
        CustomSky.render(0.0F);
        GlStateManager.depthMask(true);
        GlStateManager.enableAlpha();
        ci.cancel();
    }
}
