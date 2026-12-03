package dev.luka.mixin.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.TextureSetup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * luka 1.21.11 smoothness (2026-12-03): every GUI glyph asks for TextureSetup.singleTextureWithLightmap(font page, sampler)
 * each frame and got a new record: 2.1 GB of the render thread's garbage in a 40 s travel recording. TextureSetup is an
 * immutable record whose sort key is its hashCode, so an equal one built earlier is handed back instead (the last few
 * kept, compared by identity, the lightmap and the linear sampler included). Render thread only. Off with
 * -Dluka.guiGarbage=false.
 */
@Mixin(TextureSetup.class)
public abstract class TextureSetupCacheMixin {
    private static final boolean LUKA_REUSE = !"false".equals(System.getProperty("luka.guiGarbage"));
    private static final int LUKA_SIZE = 8;
    private static final GpuTextureView[] lukaViews = new GpuTextureView[LUKA_SIZE];
    private static final GpuSampler[] lukaSamplers = new GpuSampler[LUKA_SIZE];
    private static final GpuTextureView[] lukaLights = new GpuTextureView[LUKA_SIZE];
    private static final GpuSampler[] lukaLinear = new GpuSampler[LUKA_SIZE];
    private static final TextureSetup[] lukaSetups = new TextureSetup[LUKA_SIZE];
    private static int lukaNext;
    private static Thread lukaOwner;

    @Inject(method = "singleTextureWithLightmap(Lcom/mojang/blaze3d/textures/GpuTextureView;Lcom/mojang/blaze3d/textures/GpuSampler;)Lnet/minecraft/client/gui/render/TextureSetup;",
            at = @At("HEAD"), cancellable = true, require = 0)
    private static void luka$cached(GpuTextureView view, GpuSampler sampler, CallbackInfoReturnable<TextureSetup> cir) {
        if (!LUKA_REUSE) return;
        Thread t = Thread.currentThread();
        if (lukaOwner == null) lukaOwner = t;
        if (t != lukaOwner) return;
        GpuTextureView light = Minecraft.getInstance().gameRenderer.lightTexture().getTextureView();
        GpuSampler linear = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        for (int i = 0; i < LUKA_SIZE; i++) {
            if (lukaViews[i] == view && lukaSamplers[i] == sampler && lukaLights[i] == light && lukaLinear[i] == linear && lukaSetups[i] != null) {
                cir.setReturnValue(lukaSetups[i]);
                return;
            }
        }
        TextureSetup made = new TextureSetup(view, null, light, sampler, null, linear);
        int i = lukaNext;
        lukaNext = (i + 1) % LUKA_SIZE;
        lukaViews[i] = view; lukaSamplers[i] = sampler; lukaLights[i] = light; lukaLinear[i] = linear; lukaSetups[i] = made;
        cir.setReturnValue(made);
    }
}
