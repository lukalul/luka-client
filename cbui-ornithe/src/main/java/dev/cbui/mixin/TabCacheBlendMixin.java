package dev.cbui.mixin;

import dev.cbui.hud.TabCache;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.opengl.GL11;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While the tab list or the HUD is painted into its cached picture ({@link TabCache}, {@link dev.cbui.hud.HudCache}), every blend keeps premultiplied alpha: the
 * picture's alpha adds up as layers go on (ONE, ONE_MINUS_SRC_ALPHA) instead of taking the last layer's, so pasting it
 * gives what drawing straight onto the screen would have.
 */
@Mixin(GlStateManager.class)
public abstract class TabCacheBlendMixin {
  @ModifyVariable(method = "tryBlendFuncSeparate", at = @At("HEAD"), argsOnly = true, ordinal = 2, require = 0)
  private static int cbui$alphaSource(int factor) {
    return (TabCache.painting || dev.cbui.hud.HudCache.painting) ? GL11.GL_ONE : factor;
  }

  @ModifyVariable(method = "tryBlendFuncSeparate", at = @At("HEAD"), argsOnly = true, ordinal = 3, require = 0)
  private static int cbui$alphaDestination(int factor) {
    return (TabCache.painting || dev.cbui.hud.HudCache.painting) ? GL11.GL_ONE_MINUS_SRC_ALPHA : factor;
  }

  @Inject(method = "blendFunc", at = @At("HEAD"), cancellable = true, require = 0)
  private static void cbui$separate(int source, int destination, CallbackInfo ci) {
    if (!TabCache.painting && !dev.cbui.hud.HudCache.painting) return;
    GlStateManager.tryBlendFuncSeparate(source, destination, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
    ci.cancel();
  }
}
