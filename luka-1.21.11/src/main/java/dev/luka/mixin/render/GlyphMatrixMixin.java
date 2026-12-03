package dev.luka.mixin.render;

import net.minecraft.client.gui.render.state.GlyphRenderState;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * luka 1.21.11 smoothness (2026-12-03): GlyphRenderState.buildVertices makes a new Matrix4f for every glyph of every GUI
 * text, every frame (chat, HUD, menus): 3.7 GB of the render thread's garbage in a 40 s travel recording, and garbage is
 * what makes the collector pause. The matrix only carries the pose into TextRenderable.render, which uses it right away,
 * so one matrix is reused on the render thread. Other threads (none known) still get their own. Off with
 * -Dluka.guiGarbage=false.
 */
@Mixin(GlyphRenderState.class)
public abstract class GlyphMatrixMixin {
    private static final boolean LUKA_REUSE = !"false".equals(System.getProperty("luka.guiGarbage"));
    private static final Matrix4f LUKA_SCRATCH = new Matrix4f();
    private static Thread lukaOwner;

    @Redirect(method = "buildVertices(Lcom/mojang/blaze3d/vertex/VertexConsumer;)V", at = @At(value = "NEW", target = "()Lorg/joml/Matrix4f;"), require = 0)
    private Matrix4f luka$scratch() {
        if (!LUKA_REUSE) return new Matrix4f();
        Thread t = Thread.currentThread();
        if (lukaOwner == null) lukaOwner = t;
        return t == lukaOwner ? LUKA_SCRATCH.identity() : new Matrix4f();
    }
}
