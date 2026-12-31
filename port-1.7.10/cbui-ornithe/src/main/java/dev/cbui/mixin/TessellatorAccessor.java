package dev.cbui.mixin;

import net.minecraft.client.renderer.Tessellator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets a primitive be thrown away instead of drawn (1.8's WorldRenderer.finishDrawing) and finished corners go in as one block (LabelMesh). */
@Mixin(Tessellator.class)
public interface TessellatorAccessor {
  @Invoker("reset") void cbui$reset();
  @Accessor("isDrawing") void cbui$setDrawing(boolean drawing);
  @Accessor("rawBuffer") int[] cbui$ints();
  @Accessor("rawBufferIndex") void cbui$setIndex(int index);
  @Accessor("vertexCount") void cbui$setVertexCount(int count);
  @Accessor("addedVertices") void cbui$setAdded(int count);
}
