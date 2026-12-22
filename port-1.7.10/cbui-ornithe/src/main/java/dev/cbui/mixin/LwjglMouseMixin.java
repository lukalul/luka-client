package dev.cbui.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.cbui.config.Resolution;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * A stretched resolution on the normal renderer: the pointer is given in the size the game is drawn at. Inside, the library
 * keeps the pointer in the real window ({@link LwjglDisplayMixin} would limit it to the chosen size there).
 */
@Pseudo
@Mixin(targets = "org.lwjgl.input.Mouse", remap = false)
public abstract class LwjglMouseMixin {
  @ModifyReturnValue(method = {"getX", "getEventX"}, at = @At("RETURN"), require = 0, remap = false)
  private static int cbui$x(int x) {
    return Resolution.lwjgl ? Resolution.toGameX(x) : x;
  }

  @ModifyReturnValue(method = {"getY", "getEventY"}, at = @At("RETURN"), require = 0, remap = false)
  private static int cbui$y(int y) {
    return Resolution.lwjgl ? Resolution.toGameY(y) : y;
  }

  @ModifyVariable(method = "setCursorPosition", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0, remap = false)
  private static int cbui$setX(int x) {
    return Resolution.lwjgl ? Resolution.toWindowX(x) : x;
  }

  @ModifyVariable(method = "setCursorPosition", at = @At("HEAD"), argsOnly = true, ordinal = 1, require = 0, remap = false)
  private static int cbui$setY(int y) {
    return Resolution.lwjgl ? Resolution.toWindowY(y) : y;
  }

  @ModifyExpressionValue(method = {"poll", "next"}, require = 0, remap = false,
      at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/Display;getWidth()I", remap = false))
  private static int cbui$realWidth(int width) {
    return Resolution.lwjgl ? Resolution.realWidth : width;
  }

  @ModifyExpressionValue(method = {"poll", "next"}, require = 0, remap = false,
      at = @At(value = "INVOKE", target = "Lorg/lwjgl/opengl/Display;getHeight()I", remap = false))
  private static int cbui$realHeight(int height) {
    return Resolution.lwjgl ? Resolution.realHeight : height;
  }
}
