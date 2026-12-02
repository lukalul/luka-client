package dev.cbui.mixin;

import dev.cbui.feature.labels.LabelBatch;
import net.minecraft.client.renderer.RenderGlobal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Name tags in one pass (LabelBatch): noted while the world's entities are drawn, drawn together right after them. */
@Mixin(RenderGlobal.class)
public abstract class LabelBatchRenderGlobalMixin {
  @Inject(method = "renderEntities", at = @At("HEAD"), require = 0)
  private void cbui$labelsBegin(CallbackInfo ci) {
    LabelBatch.begin();
  }

  /** After the entities, before the block entities: the light map and the entities' lighting are still set up. */
  @Inject(method = "renderEntities", at = @At(value = "INVOKE_STRING",
      target = "Lnet/minecraft/profiler/Profiler;endStartSection(Ljava/lang/String;)V", args = "ldc=blockentities"), require = 0)
  private void cbui$labelsDraw(CallbackInfo ci) {
    LabelBatch.flush();
  }

  /** Whatever is left (the section above moved, or a tag was noted later): never carried into the next frame. */
  @Inject(method = "renderEntities", at = @At("RETURN"), require = 0)
  private void cbui$labelsEnd(CallbackInfo ci) {
    LabelBatch.flush();
  }
}
