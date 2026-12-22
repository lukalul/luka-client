package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.cbui.config.Resolution;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** As {@link LwjglMouseMixin}: LWJGL 3's pointer callback turns the height around with the window's real height. */
@Pseudo
@Mixin(targets = {"io.github.moehreag.legacylwjgl3.implementation.glfw.GLFWMouseImplementation",
    "io.github.moehreag.legacylwjgl3.implementation.glfw.VirtualGLFWMouseImplementation"}, remap = false)
public abstract class LwjglGlfwMouseMixin {
  @ModifyExpressionValue(method = "*", require = 0, remap = false,
      at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/Display;getHeight()I", remap = false))
  private static int cbui$realHeight(int height) {
    return Resolution.lwjgl ? Resolution.realHeight : height;
  }

  @ModifyExpressionValue(method = "*", require = 0, remap = false,
      at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/Display;getWidth()I", remap = false))
  private static int cbui$realWidth(int width) {
    return Resolution.lwjgl ? Resolution.realWidth : width;
  }
}
