package dev.luka.mixin.render;

import dev.luka.module.render.GuiLayerIndex;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.client.gui.render.state.GuiItemRenderState;
import net.minecraft.client.gui.render.state.GuiTextRenderState;
import net.minecraft.client.gui.render.state.pip.PictureInPictureRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** "Fast inventory items": a GUI layer knows its height in its chain; its elements go into GuiLayerIndex's grid. */
@Mixin(targets = "net.minecraft.client.gui.render.state.GuiRenderState$Node")
public abstract class GuiNodeMixin implements GuiLayerIndex.NodeInfo {
    @Unique private int luka$depth;
    @Unique private Object luka$root;

    @Override public int luka$depth() { return luka$depth; }
    @Override public void luka$setDepth(int depth) { luka$depth = depth; }
    @Override public Object luka$root() { return luka$root; }
    @Override public void luka$setRoot(Object root) { luka$root = root; }

    @Inject(method = "<init>", at = @At("RETURN"), require = 0)
    private void luka$made(CallbackInfo ci) { GuiLayerIndex.nodeMade(this); }

    @Inject(method = "submitItem", at = @At("HEAD"), require = 0)
    private void luka$item(GuiItemRenderState s, CallbackInfo ci) { GuiLayerIndex.added(this, s.bounds()); }

    @Inject(method = "submitText", at = @At("HEAD"), require = 0)
    private void luka$text(GuiTextRenderState s, CallbackInfo ci) { GuiLayerIndex.added(this, s.bounds()); }

    @Inject(method = "submitGuiElement", at = @At("HEAD"), require = 0)
    private void luka$element(GuiElementRenderState s, CallbackInfo ci) { GuiLayerIndex.added(this, s.bounds()); }

    @Inject(method = "submitPicturesInPictureState", at = @At("HEAD"), require = 0)
    private void luka$picture(PictureInPictureRenderState s, CallbackInfo ci) { GuiLayerIndex.added(this, s.bounds()); }
}
