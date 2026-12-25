package dev.cbui.feature.crashguard;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import org.lwjgl.opengl.GL11;

/**
 * Puts rendering back into a state where a screen can be drawn after a frame died half way. Every step is on its
 * own, because on the Vulkan renderers some of them do not apply and may fail.
 */
final class GlRescue {
  private GlRescue() {}

  static void reset(Minecraft mc) {
    step("vertex batch", () -> Tessellator.getInstance().getWorldRenderer().finishDrawing());
    step("renderer", dev.cbui.render.VulkanApi::frameDied);
    step("framebuffer", () -> mc.getFramebuffer().unbindFramebuffer());
    step("matrix stacks", () -> {
      unwind(GL11.GL_TEXTURE, GL11.GL_TEXTURE_STACK_DEPTH);
      unwind(GL11.GL_PROJECTION, GL11.GL_PROJECTION_STACK_DEPTH);
      unwind(GL11.GL_MODELVIEW, GL11.GL_MODELVIEW_STACK_DEPTH);
    });
    step("render state", () -> {
      // each switch goes the other way first: the remembered state may differ from the real one after a crash
      GlStateManager.color(0f, 0f, 0f, 0f);
      GlStateManager.color(1f, 1f, 1f, 1f);
      GlStateManager.enableLighting();
      GlStateManager.disableLighting();
      GlStateManager.enableFog();
      GlStateManager.disableFog();
      GlStateManager.disableTexture2D();
      GlStateManager.enableTexture2D();
      GlStateManager.enableBlend();
      GlStateManager.disableBlend();
      GlStateManager.disableAlpha();
      GlStateManager.alphaFunc(GL11.GL_ALWAYS, 0f);
      GlStateManager.alphaFunc(GL11.GL_GREATER, 0.1f);
      GlStateManager.depthFunc(GL11.GL_ALWAYS);
      GlStateManager.depthFunc(GL11.GL_LEQUAL);
      GlStateManager.depthMask(false);
      GlStateManager.colorMask(false, false, false, false);
      GlStateManager.tryBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ZERO);
      GlStateManager.enableAlpha();
      GlStateManager.depthMask(true);
      GlStateManager.colorMask(true, true, true, true);
    });
    step("light map", () -> {
      OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
      OpenGlHelper.setActiveTexture(OpenGlHelper.lightmapTexUnit);
      GlStateManager.enableTexture2D();
      GlStateManager.disableTexture2D();
      OpenGlHelper.setActiveTexture(OpenGlHelper.defaultTexUnit);
    });
    step("post shader", () -> {
      if (mc.entityRenderer != null) mc.entityRenderer.stopUseShader();
    });
    step("profiler", () -> mc.mcProfiler.clearProfiling());
    step("gl errors", () -> {
      for (int i = 0; i < 64 && GL11.glGetError() != GL11.GL_NO_ERROR; i++) {
        // drain the error queue
      }
    });
  }

  private static void unwind(int mode, int depthQuery) {
    GL11.glMatrixMode(mode);
    int depth = GL11.glGetInteger(depthQuery);
    for (int i = 1; i < depth && i < 64; i++) GL11.glPopMatrix();
  }

  private static void step(String what, Runnable action) {
    try {
      action.run();
    } catch (Throwable ignored) {
      // not drawing, no GL context or a renderer without this state: nothing to undo
    }
  }
}
