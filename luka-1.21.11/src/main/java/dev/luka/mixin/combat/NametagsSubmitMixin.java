package dev.luka.mixin.combat;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.luka.module.combat.NametagsModule;
import net.minecraft.client.renderer.feature.NameTagFeatureRenderer;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Optional;

/**
 * Nametags on NameTagFeatureRenderer.Storage.add (1.21.11: SubmitNodeCollection.submitNameTag forwards here): size and vertical
 * shift (after vanilla's 0.025 scale), text colour, forced colour and the box colour of the NameTagSubmit records it builds.
 * Text shadow and "blocked by walls" are drawn in NameTagFeatureRenderer.render (NametagsRendererMixin).
 */
@Mixin(NameTagFeatureRenderer.Storage.class)
public abstract class NametagsSubmitMixin {
    private static final String SUBMIT =
            "Lnet/minecraft/client/renderer/SubmitNodeStorage$NameTagSubmit;<init>(Lorg/joml/Matrix4f;FFLnet/minecraft/network/chat/Component;IIID)V";

    @Inject(method = "add", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;scale(FFF)V", shift = At.Shift.AFTER),
            require = 0)
    private void luka$nametagSize(PoseStack pose, Vec3 at, int offset, Component text, boolean seeThrough, int light, double distanceSq,
            CameraRenderState camera, CallbackInfo ci) {
        try {
            float tnt = dev.luka.module.info.TntCountdownModule.labelSize(text);
            if (tnt > 0) { // TNTCountdown's label: its own size, not the name tag settings (as on 1.8.9)
                if (tnt != 1f) pose.scale(tnt, tnt, tnt);
                return;
            }
            float s = NametagsModule.scale();
            if (s != 1f) pose.scale(s, s, s);
            float up = NametagsModule.shift();
            if (up != 0f) pose.translate(0f, -up, 0f);
        } catch (Throwable t) {
            dev.luka.Luka.report("nametag size", t);
        }
    }

    @ModifyArg(method = "add", at = @At(value = "INVOKE", target = SUBMIT), index = 5, require = 0)
    private int luka$nametagColour(int colour) {
        try {
            return NametagsModule.textColour(colour);
        } catch (Throwable t) {
            return colour;
        }
    }

    /** "Force this colour": NametagsModule.text works on FormattedCharSequence; 1.21.11 keeps the Component, so strip it here. */
    @ModifyArg(method = "add", at = @At(value = "INVOKE", target = SUBMIT), index = 3, require = 0)
    private Component luka$nametagForce(Component text) {
        try {
            if (text == null || NametagsModule.text(FormattedCharSequence.EMPTY) == FormattedCharSequence.EMPTY) return text;
            // a kept name tag ("Fast name tags") keeps its colourless copy too, so that copy's layout is kept as well
            dev.luka.module.render.NameTagCache.Entry kept = dev.luka.module.render.NameTagCache.cacheOf(text);
            if (kept != null) {
                if (kept.forced == null) kept.forced = dev.luka.module.render.NameTagCache.keep(luka$withoutColours(text));
                return kept.forced;
            }
            return luka$withoutColours(text);
        } catch (Throwable t) {
            return text;
        }
    }

    @ModifyArg(method = "add", at = @At(value = "INVOKE", target = SUBMIT), index = 6, require = 0)
    private int luka$nametagBox(int background) {
        try {
            return NametagsModule.box(background);
        } catch (Throwable t) {
            return background;
        }
    }

    @Unique
    private static Component luka$withoutColours(Component text) {
        MutableComponent out = Component.empty();
        text.visit((style, s) -> {
            out.append(Component.literal(s).setStyle(style.withColor((TextColor) null)));
            return Optional.empty();
        }, Style.EMPTY);
        return out;
    }
}
