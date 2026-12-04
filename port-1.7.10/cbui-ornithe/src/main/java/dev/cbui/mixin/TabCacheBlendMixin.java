package dev.cbui.mixin;

import dev.cbui.hud.TabCache;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * While the tab list or the HUD is painted into its cached picture ({@link TabCache}, {@link dev.cbui.hud.HudCache}), blending keeps premultiplied alpha: the
 * picture's alpha adds up as layers go on (ONE, ONE_MINUS_SRC_ALPHA) instead of taking the last layer's. 1.7.10's list
 * blends only through OpenGlHelper.glBlendFunc (Gui.drawRect).
 */
@Mixin(OpenGlHelper.class)
public abstract class TabCacheBlendMixin {
  @ModifyVariable(method = "glBlendFunc", at = @At("HEAD"), argsOnly = true, ordinal = 2, require = 0)
  private static int cbui$alphaSource(int factor) {
    return (TabCache.painting || dev.cbui.hud.HudCache.painting) ? GL11.GL_ONE : factor;
  }

  @ModifyVariable(method = "glBlendFunc", at = @At("HEAD"), argsOnly = true, ordinal = 3, require = 0)
  private static int cbui$alphaDestination(int factor) {
    return (TabCache.painting || dev.cbui.hud.HudCache.painting) ? GL11.GL_ONE_MINUS_SRC_ALPHA : factor;
  }
}
