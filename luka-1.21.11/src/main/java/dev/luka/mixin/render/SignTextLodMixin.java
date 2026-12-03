package dev.luka.mixin.render;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.luka.module.move.ZoomModule;
import dev.luka.module.render.RenderTweaks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.AbstractSignRenderer;
import net.minecraft.client.renderer.blockentity.state.SignRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Render Tweaks > "Simple far sign text" (2026-12-03, like luka's 1.8.9 renderer's sign text LOD): when a sign's letters
 * would come out under 2.5 screen pixels tall (from the distance, the window height and the FOV after zoom), each of its
 * lines is one faint bar as wide as the line, in the line's first colour at 0.6 alpha, instead of a quad per
 * letter. Glowing text is always drawn as the game draws it. In a scene with 625 signs the letters were hundreds of
 * thousands of vertices per frame (rig heavy1211.ps1).
 */
@Mixin(AbstractSignRenderer.class)
public abstract class SignTextLodMixin {
    private static final float LUKA_MIN_PX = 2.5f;
    private static final float LUKA_ALPHA = 0.6f;

    @Shadow @Final private Font font;
    @Shadow protected abstract Vec3 getTextOffset();
    @Shadow protected abstract float getSignTextRenderScale();
    @Shadow private void translateSignText(PoseStack poseStack, boolean front, Vec3 offset) { }

    /** "Baked sign boards": set while a sign whose board is in the terrain is drawn (render thread). */
    private static boolean lukaBoardBaked;

    @Inject(method = "submitSignWithText", at = @At("HEAD"), require = 0)
    private void luka$boardCheck(SignRenderState state, PoseStack poseStack, net.minecraft.world.level.block.state.BlockState blockState,
                                 net.minecraft.world.level.block.SignBlock block, net.minecraft.world.level.block.state.properties.WoodType wood,
                                 net.minecraft.client.model.Model.Simple model, net.minecraft.client.renderer.feature.ModelFeatureRenderer.CrumblingOverlay crumbling,
                                 SubmitNodeCollector collector, CallbackInfo ci) {
        lukaBoardBaked = dev.luka.module.render.SignBake.boardBaked(blockState);
    }

    @Inject(method = "submitSign", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$skipBakedBoard(CallbackInfo ci) {
        if (lukaBoardBaked) { lukaBoardBaked = false; ci.cancel(); }
    }

    @Inject(method = "submitSignText", at = @At("HEAD"), cancellable = true, require = 0)
    private void luka$farText(SignRenderState state, PoseStack poseStack, SubmitNodeCollector collector, boolean front, CallbackInfo ci) {
        if (!RenderTweaks.simpleFarSigns()) return;
        SignText text = front ? state.frontText : state.backText;
        BlockPos pos = state.blockPos;
        if (text == null || pos == null || text.hasGlowingText()) return;
        Minecraft mc = Minecraft.getInstance();
        Vec3 cam = mc.gameRenderer.getMainCamera().position();
        double dx = pos.getX() + 0.5 - cam.x, dy = pos.getY() + 0.5 - cam.y, dz = pos.getZ() + 0.5 - cam.z;
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        float fov = ZoomModule.fov(mc.options.fov().get().floatValue(), 1f, true);
        double letter = 8.0 * 0.015625 * getSignTextRenderScale();                      // a letter's height in blocks
        double px = letter / (dist * 2.0 * Math.tan(Math.toRadians(fov) / 2.0)) * mc.getWindow().getHeight();
        if (px >= LUKA_MIN_PX) return;

        dev.luka.module.render.SignBars cache = (dev.luka.module.render.SignBars) (Object) text;
        FormattedCharSequence[] lines = cache.luka$lines(state.isTextFilteringEnabled); // no lambda per sign per frame
        if (lines == null) lines = text.getRenderMessages(state.isTextFilteringEnabled,
                c -> { var split = this.font.split(c, state.maxTextLineWidth); return split.isEmpty() ? FormattedCharSequence.EMPTY : split.get(0); });
        int base = AbstractSignRenderer.getDarkColor(text);
        int light = state.lightCoords;
        int half = 4 * state.textLineHeight / 2;
        poseStack.pushPose();
        translateSignText(poseStack, front, getTextOffset());
        int[] bars = cache.luka$bars(lines, this.font, base);
        int count = Math.min(4, lines.length);
        boolean any = false;
        for (int i = 0; i < count; i++) any |= bars[i] > 0;
        if (any) {
            // one submission for the whole sign (each one copies the pose and makes a node): far signs are many
            final int lineHeight = state.textLineHeight, alpha = (int) (LUKA_ALPHA * 255) << 24;
            collector.submitCustomGeometry(poseStack, RenderTypes.textBackground(), (pose, vc) -> {
                for (int i = 0; i < count; i++) {
                    int w = bars[i];
                    if (w <= 0) continue;
                    int argb = alpha | (bars[4 + i] & 0xFFFFFF);
                    float x0 = -w / 2f, x1 = w / 2f;
                    float y0 = i * lineHeight - half + 1, y1 = y0 + 6;
                    vc.addVertex(pose, x0, y0, -2f).setColor(argb).setLight(light);
                    vc.addVertex(pose, x0, y1, -2f).setColor(argb).setLight(light);
                    vc.addVertex(pose, x1, y1, -2f).setColor(argb).setLight(light);
                    vc.addVertex(pose, x1, y0, -2f).setColor(argb).setLight(light);
                }
            });
        }
        poseStack.popPose();
        ci.cancel();
    }
}
