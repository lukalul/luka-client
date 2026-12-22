package dev.cbui.mixin;

import java.nio.IntBuffer;
import net.minecraft.client.renderer.WorldRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The vertex buffer's inside, to put a block of finished vertices in at once (LabelMesh, ParticleQuad). */
@Mixin(WorldRenderer.class)
public interface WorldRendererAccessor {
  @Accessor("rawIntBuffer")
  IntBuffer cbui$ints();

  @Accessor("vertexCount")
  void cbui$setVertexCount(int count);

  @Accessor("xOffset")
  double cbui$offsetX();

  @Accessor("yOffset")
  double cbui$offsetY();

  @Accessor("zOffset")
  double cbui$offsetZ();

  @Invoker("growBuffer")
  void cbui$grow(int ints);
}
