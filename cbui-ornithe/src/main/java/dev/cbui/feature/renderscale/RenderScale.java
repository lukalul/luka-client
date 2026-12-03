package dev.cbui.feature.renderscale;

import dev.cbui.Cbui;
import dev.cbui.feature.Features;
import dev.cbui.mixin.RenderScaleMinecraftAccessor;
import java.lang.reflect.Method;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.shader.Framebuffer;
import org.lwjgl.opengl.GL11;

/**
 * Render scale, 1.8.9. Around the world pass of {@code EntityRenderer.updateCameraAndRender} the game's main framebuffer is swapped
 * for a framebuffer of the scaled size, so everything the world pass binds or reads as "the main framebuffer" is the scaled one, and
 * the pass's own viewport call is set to that size. Right after the pass the real framebuffer comes back and the scaled picture is
 * drawn over it as one quad. Everything after that (entity outlines, post shaders, motion blur, HUD, menus, F2 screenshots) sees a
 * normal full-size main framebuffer.
 *
 * <p>On luka's Vulkan renderer none of this runs: the renderer scales the world pass itself (its render/RenderScale) and only gets
 * the wish through the system property {@code luka.renderScale} ("percent" or "percent,nearest"); it says it can by setting
 * {@code luka.renderScaleNative=true}. An older renderer without that property hides the option.
 *
 * <p>Falls back to 100 % (draws normally) when: framebuffers are off or unsupported, a replay is being rendered, the spectator outline key is held (its outline buffer is window-sized),
 * the motion blur mod's "hand only" layer is on (also window-sized), or a hook did not run (then it stays off for the session).
 */
public final class RenderScale {
  /** luka's Vulkan renderer: it draws the scale itself when it sets {@link #NATIVE_SUPPORT}, the wish goes in {@link #NATIVE_WISH}. */
  private static final boolean VULKAN = FabricLoader.getInstance().isModLoaded("astatine");
  private static final String NATIVE_SUPPORT = "luka.renderScaleNative", NATIVE_WISH = "luka.renderScale";
  /** The value last put in {@link #NATIVE_WISH}; null when it is not set. */
  private static String nativeWish;

  private static Framebuffer scaled;
  /** The game's own main framebuffer while the world draws into {@link #scaled}; null otherwise. */
  private static Framebuffer real;
  private static boolean active, viewportSeen, broken;
  private static int filter = -1, maxSize, missedEnds;
  private static Method handBlurWanted;
  private static boolean handBlurLooked;

  private RenderScale() {}

  public static boolean rendererSupported() { return !VULKAN || Boolean.getBoolean(NATIVE_SUPPORT); }

  /** Start of every frame: puts the real framebuffer back if the last world pass never finished (it threw, or the end hook is gone). */
  public static void frameStart() {
    if (!active) {
      missedEnds = 0;
      return;
    }
    Minecraft mc = Minecraft.getMinecraft();
    restore(mc);
    // the game bound "its" framebuffer for this frame while the swap was still in place, so that was the scaled one
    try {
      mc.getFramebuffer().bindFramebuffer(true);
    } catch (Throwable ignored) {
      // the next bind by the game fixes it
    }
    if (++missedEnds >= 3) stop("world pass did not finish", null);
  }

  /** Just before the world pass. */
  public static void beginWorld() {
    Minecraft mc = Minecraft.getMinecraft();
    if (active) restore(mc);
    RenderScaleModule module = Features.get(RenderScaleModule.class);
    float factor = module == null ? 1f : module.factor();
    if (VULKAN) {
      // the renderer does it (and skips shader packs); a replay render stays at 100 % as on OpenGL
      boolean on = factor != 1f && rendererSupported() && System.getProperty("luka.rendering") == null;
      wishNative(on ? Math.round(factor * 100f) + (factor < 1f && module.pixelated() ? ",nearest" : "") : null);
      return;
    }
    if (factor == 1f || broken || !rendererSupported() || !OpenGlHelper.isFramebufferEnabled()) {
      release();
      return;
    }
    if (skipThisFrame(mc)) return;
    Framebuffer main = mc.getFramebuffer();
    if (main == null || main.framebufferWidth <= 0 || main.framebufferHeight <= 0) return;
    try {
      if (maxSize == 0) maxSize = Math.max(1024, GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE));
      float fit = Math.min(factor, Math.min(maxSize / (float) main.framebufferWidth, maxSize / (float) main.framebufferHeight));
      int width = Math.max(1, Math.round(main.framebufferWidth * fit));
      int height = Math.max(1, Math.round(main.framebufferHeight * fit));
      if (scaled == null) {
        scaled = new Framebuffer(width, height, true);
        filter = -1;
      } else if (scaled.framebufferWidth != width || scaled.framebufferHeight != height) {
        scaled.createBindFramebuffer(width, height); // window resized or scale changed
        filter = -1;
      }
      int wanted = fit < 1f && module.pixelated() ? GL11.GL_NEAREST : GL11.GL_LINEAR;
      if (wanted != filter) {
        scaled.setFramebufferFilter(wanted);
        filter = wanted;
      }
      real = main;
      ((RenderScaleMinecraftAccessor) mc).cbui$setFramebufferMc(scaled);
      active = true;
      viewportSeen = false;
      scaled.bindFramebuffer(true);
    } catch (Throwable error) {
      stop("start", error);
    }
  }

  private static void wishNative(String value) {
    if (value == null ? nativeWish == null : value.equals(nativeWish)) return;
    nativeWish = value;
    if (value == null) System.clearProperty(NATIVE_WISH);
    else System.setProperty(NATIVE_WISH, value);
  }

  /** Right after the world pass's viewport call (renderWorldPass): the same call at the scaled size. */
  public static void worldViewport() {
    if (!active) return;
    viewportSeen = true;
    GlStateManager.viewport(0, 0, scaled.framebufferWidth, scaled.framebufferHeight);
  }

  /** Just after the world pass: the real framebuffer comes back and gets the scaled picture. */
  public static void endWorld() {
    if (!active) return;
    Minecraft mc = Minecraft.getMinecraft();
    Framebuffer main = real;
    restore(mc);
    missedEnds = 0;
    try {
      main.bindFramebuffer(true);
      drawOver(scaled, main.framebufferWidth, main.framebufferHeight);
    } catch (Throwable error) {
      stop("draw", error);
      return;
    }
    // without the viewport hook the world was cut off at the scaled size: show this frame, then stay at 100 %
    if (!viewportSeen) stop("world viewport hook did not run", null);
  }

  private static boolean skipThisFrame(Minecraft mc) {
    if (System.getProperty("luka.rendering") != null) return true; // SubFrame renders a replay at its own size
    // spectator outlines draw into a window-sized buffer during the world pass
    if (mc.thePlayer != null && mc.thePlayer.isSpectator() && mc.gameSettings.keyBindSpectatorOutlines.isKeyDown()) return true;
    return handBlurOn();
  }

  /** The motion blur mod's "hand only" mode draws the hand into a window-sized layer during the world pass. */
  private static boolean handBlurOn() {
    if (!handBlurLooked) {
      handBlurLooked = true;
      try {
        handBlurWanted = Class.forName("dev.motionblur.HandBlur").getMethod("wanted");
      } catch (Throwable ignored) {
        // the motion blur mod is not installed
      }
    }
    if (handBlurWanted == null) return false;
    try {
      return Boolean.TRUE.equals(handBlurWanted.invoke(null));
    } catch (Throwable error) {
      handBlurWanted = null;
      return false;
    }
  }

  /** One opaque quad over the whole target, leaving the GL state and matrices as they were. */
  private static void drawOver(Framebuffer source, int width, int height) {
    boolean depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST), blend = GL11.glIsEnabled(GL11.GL_BLEND);
    boolean alpha = GL11.glIsEnabled(GL11.GL_ALPHA_TEST), fog = GL11.glIsEnabled(GL11.GL_FOG);
    boolean lighting = GL11.glIsEnabled(GL11.GL_LIGHTING), cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
    GlStateManager.matrixMode(GL11.GL_PROJECTION);
    GlStateManager.pushMatrix();
    GlStateManager.loadIdentity();
    GlStateManager.ortho(0.0D, width, height, 0.0D, 1000.0D, 3000.0D);
    GlStateManager.matrixMode(GL11.GL_MODELVIEW);
    GlStateManager.pushMatrix();
    GlStateManager.loadIdentity();
    GlStateManager.translate(0.0F, 0.0F, -2000.0F);
    try {
      GlStateManager.colorMask(true, true, true, false);
      GlStateManager.disableDepth();
      GlStateManager.depthMask(false);
      GlStateManager.disableBlend(); // the world's alpha is 0 where the sky was cleared
      GlStateManager.disableAlpha();
      GlStateManager.disableFog();
      GlStateManager.disableLighting();
      GlStateManager.disableCull();
      GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
      GlStateManager.enableTexture2D();
      GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
      source.bindFramebufferTexture();
      float u = source.framebufferWidth / (float) source.framebufferTextureWidth;
      float v = source.framebufferHeight / (float) source.framebufferTextureHeight;
      Tessellator tessellator = Tessellator.getInstance();
      WorldRenderer buffer = tessellator.getWorldRenderer();
      buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_TEX);
      buffer.pos(0.0D, height, 0.0D).tex(0.0D, 0.0D).endVertex();
      buffer.pos(width, height, 0.0D).tex(u, 0.0D).endVertex();
      buffer.pos(width, 0.0D, 0.0D).tex(u, v).endVertex();
      buffer.pos(0.0D, 0.0D, 0.0D).tex(0.0D, v).endVertex();
      tessellator.draw();
      source.unbindFramebufferTexture();
    } finally {
      GlStateManager.depthMask(true);
      GlStateManager.colorMask(true, true, true, true);
      if (depth) GlStateManager.enableDepth();
      if (blend) GlStateManager.enableBlend();
      if (alpha) GlStateManager.enableAlpha();
      if (fog) GlStateManager.enableFog();
      if (lighting) GlStateManager.enableLighting();
      if (cull) GlStateManager.enableCull();
      GlStateManager.matrixMode(GL11.GL_PROJECTION);
      GlStateManager.popMatrix();
      GlStateManager.matrixMode(GL11.GL_MODELVIEW);
      GlStateManager.popMatrix();
    }
  }

  private static void restore(Minecraft mc) {
    if (real != null) ((RenderScaleMinecraftAccessor) mc).cbui$setFramebufferMc(real);
    real = null;
    active = false;
  }

  /** Something went wrong: back to normal drawing for the rest of the session. */
  private static void stop(String what, Throwable error) {
    Minecraft mc = Minecraft.getMinecraft();
    restore(mc);
    broken = true;
    try {
      if (mc.getFramebuffer() != null) mc.getFramebuffer().bindFramebuffer(true);
    } catch (Throwable ignored) {
      // nothing more to undo
    }
    release();
    Cbui.reportOnce("render scale: " + what, error != null ? error : new IllegalStateException(what));
  }

  /** Frees the scaled framebuffer (scale back at 100 %, card off, or stopped). */
  private static void release() {
    if (scaled == null) return;
    try {
      scaled.deleteFramebuffer();
    } catch (Throwable ignored) {
      // the context may already be gone
    }
    scaled = null;
    filter = -1;
  }
}
