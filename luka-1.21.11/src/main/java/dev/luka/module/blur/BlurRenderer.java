package dev.luka.module.blur;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.opengl.GlDevice;
import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.DestFactor;
import com.mojang.blaze3d.platform.SourceFactor;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import java.util.OptionalInt;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;

/**
 * The GPU side of Motion Blur on 1.21.11's blaze3d API, with vanilla shaders only ({@code core/screenquad} +
 * {@code post/blit}, which samples {@code InSampler} and multiplies it by {@code BlitConfig.ColorModulate}). Our own
 * pipelines only change the blend and the colour write mask, so no shader file of luka's is needed.
 *
 * <p>The history is two RGBA16F textures (ping-pong). 1.21.11's {@link TextureFormat} has no float format, so on the
 * OpenGL backend the history textures are made by hand ({@code GL_RGBA16F}) and wrapped in a {@link GlTexture}; if that
 * fails, or the backend is not OpenGL, the history is RGBA8 (then the trail can stick at very high FPS). One blend, from
 * history {@code cur} into {@code next}:
 * <ul>
 *   <li>{@code next = cur * keep} (no blending)</li>
 *   <li>V2/V3: {@code next += frame * (1 - keep)} (ONE, ONE add); V1: {@code next = max(next, frame)} (blend equation
 *       {@code GL_MAX}, set around that one draw: 1.21.11's {@link BlendFunction} has no blend op and vanilla never changes
 *       the equation from {@code GL_FUNC_ADD})</li>
 *   <li>the world in the main target is replaced by {@code next} (colour only, alpha kept)</li>
 * </ul>
 * Splitting the mix into a multiply and an add makes it independent of the frame's alpha (1.8.9 had to force the sky's
 * alpha to 1 first because its single blend took the weight from the copied alpha).
 */
final class BlurRenderer {
    private static final int TEXTURE_USAGE = GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT
        | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST;
    private static final BlendFunction ADD = new BlendFunction(SourceFactor.ONE, DestFactor.ONE);
    // MAX ignores the factors; the pipeline only needs blending on, the equation is switched around the draw
    private static final BlendFunction MAX = new BlendFunction(SourceFactor.ONE, DestFactor.ONE);

    /** RGBA16F history, or RGBA8 if the float history could not be made (then the trail can stick at very high FPS). */
    private boolean floatHistory = true;
    private boolean triedFallback;
    private boolean failed;

    private final GpuTexture[] textures = new GpuTexture[2];
    private final GpuTextureView[] views = new GpuTextureView[2];
    private int current;
    private int width = -1, height = -1;

    private RenderPipeline copy, add, max, show;
    private MappableRingBuffer historyMod, frameMod;
    private GpuBuffer one;

    boolean failed() { return failed; }

    boolean hasResources() { return textures[0] != null || one != null; }

    /** Seeds the history with the frame now in {@code main} (nothing changes on screen). */
    void seed(RenderTarget main) {
        if (!ensure(main.width, main.height)) return;
        GpuTextureView frame = main.getColorTextureView();
        if (frame == null) return;
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        try (RenderPass pass = encoder.createRenderPass(() -> "luka motion blur seed", views[current], OptionalInt.empty())) {
            draw(pass, copy, frame, one, false);
        }
    }

    /** Blends the frame in {@code main} into the history with {@code keep} and shows the result in {@code main}. */
    void blend(RenderTarget main, float keep, int mode) {
        if (!ensure(main.width, main.height)) return;
        GpuTextureView frame = main.getColorTextureView();
        if (frame == null) return;
        // GL_MAX needs the OpenGL backend; elsewhere V1 falls back to the V2 add
        boolean phosphor = mode == BlurMath.MODE_PHOSPHOR && isGl();
        float addShare = 1f - keep;
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        write(encoder, historyMod, keep, keep, keep, keep);
        write(encoder, frameMod, addShare, addShare, addShare, addShare);
        int next = 1 - current;
        try (RenderPass pass = encoder.createRenderPass(() -> "luka motion blur mix", views[next], OptionalInt.empty())) {
            draw(pass, copy, views[current], historyMod.currentBuffer(), false);
            if (phosphor) draw(pass, max, frame, one, true);
            else draw(pass, add, frame, frameMod.currentBuffer(), false);
        }
        try (RenderPass pass = encoder.createRenderPass(() -> "luka motion blur show", frame, OptionalInt.empty())) {
            draw(pass, show, views[next], one, false);
        }
        historyMod.rotate();
        frameMod.rotate();
        current = next;
    }

    private static void draw(RenderPass pass, RenderPipeline pipeline, GpuTextureView source, GpuBuffer modulate, boolean maxEquation) {
        pass.setPipeline(pipeline);
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("BlitConfig", modulate);
        GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        pass.bindTexture("InSampler", source, sampler);
        if (!maxEquation || !(RenderSystem.getDevice() instanceof GlDevice)) {
            // no GL under VulkanMod: plain blending there (phosphor looks like the normal blur)
            pass.draw(0, 3);
            return;
        }
        // GL draws run immediately in 1.21.11, so the equation only covers this draw
        GL14.glBlendEquation(GL14.GL_MAX);
        try {
            pass.draw(0, 3);
        } finally {
            GL14.glBlendEquation(GL14.GL_FUNC_ADD);
        }
    }

    private static void write(CommandEncoder encoder, MappableRingBuffer ring, float r, float g, float b, float a) {
        try (GpuBuffer.MappedView view = encoder.mapBuffer(ring.currentBuffer(), false, true)) {
            Std140Builder.intoBuffer(view.data()).putVec4(r, g, b, a);
        }
    }

    private static boolean isGl() {
        return RenderSystem.getDevice() instanceof GlDevice;
    }

    /** Makes the history textures (and pipelines and uniform buffers) for this size; false when the blur cannot run. */
    private boolean ensure(int w, int h) {
        if (failed || w <= 0 || h <= 0) return false;
        try {
            if (copy == null) buildPipelines();
            if (one == null) {
                GpuDevice device = RenderSystem.getDevice();
                try (MemoryStack stack = MemoryStack.stackPush()) {
                    one = device.createBuffer(() -> "luka motion blur 1", GpuBuffer.USAGE_UNIFORM,
                        Std140Builder.onStack(stack, 16).putVec4(1f, 1f, 1f, 1f).get());
                }
                historyMod = new MappableRingBuffer(() -> "luka motion blur keep", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 16);
                frameMod = new MappableRingBuffer(() -> "luka motion blur add", GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_MAP_WRITE, 16);
            }
            if (textures[0] != null && w == width && h == height) return true;
            closeTextures();
            try {
                makeTextures(w, h);
            } catch (Throwable t) {
                closeTextures();
                if (!floatHistory || triedFallback) throw t;
                triedFallback = true;
                dev.luka.Luka.report("motion blur float history (using 8-bit)", t);
                floatHistory = false;
                makeTextures(w, h);
            }
            width = w;
            height = h;
            current = 0;
            return true;
        } catch (Throwable t) {
            failed = true;
            dev.luka.Luka.report("motion blur setup", t);
            release();
            return false;
        }
    }

    private void makeTextures(int w, int h) {
        GpuDevice device = RenderSystem.getDevice();
        if (floatHistory && !(device instanceof GlDevice)) {
            // no float TextureFormat in 1.21.11 and no GL to make one by hand
            floatHistory = false;
            triedFallback = true;
        }
        for (int i = 0; i < 2; i++) {
            int index = i;
            textures[i] = floatHistory
                ? glFloatTexture("luka motion blur history " + index, w, h)
                : device.createTexture(() -> "luka motion blur history " + index, TEXTURE_USAGE, TextureFormat.RGBA8, w, h, 1, 1);
            views[i] = device.createTextureView(textures[i]);
        }
    }

    /** A GL_RGBA16F texture set up like GlDevice.createTexture does (one mip level), wrapped so blaze3d can use it. */
    private static GpuTexture glFloatTexture(String label, int w, int h) {
        GlStateManager.clearGlErrors();
        int id = GlStateManager._genTexture();
        GlStateManager._bindTexture(id);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL30.GL_TEXTURE_MAX_LEVEL, 0);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL30.GL_TEXTURE_MIN_LOD, 0);
        GlStateManager._texParameter(GL11.GL_TEXTURE_2D, GL30.GL_TEXTURE_MAX_LOD, 0);
        GlStateManager._texImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_RGBA16F, w, h, 0, GL11.GL_RGBA, GL11.GL_FLOAT, null);
        int error = GlStateManager._getError();
        if (error != GL11.GL_NO_ERROR) {
            GlStateManager._deleteTexture(id);
            throw new IllegalStateException("GL_RGBA16F texture " + w + "x" + h + " failed, GL error " + error);
        }
        // the format only tells blaze3d it is a colour texture; nothing of ours copies it by pixel size
        return new GlTexture(TEXTURE_USAGE, label, TextureFormat.RGBA8, w, h, 1, 1, id) { };
    }

    private void buildPipelines() {
        copy = pipeline("copy", null, true);
        add = pipeline("add", ADD, true);
        max = pipeline("max", MAX, true);
        // the main target is RGBA8; only the colour is replaced, its alpha stays as the world left it
        show = pipeline("show", null, false);
    }

    private static RenderPipeline pipeline(String name, BlendFunction blend, boolean writeAlpha) {
        RenderPipeline.Builder builder = RenderPipeline.builder(RenderPipelines.POST_PROCESSING_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("luka", "pipeline/motion_blur_" + name))
            .withVertexShader("core/screenquad")
            .withFragmentShader("post/blit")
            .withSampler("InSampler")
            .withUniform("BlitConfig", UniformType.UNIFORM_BUFFER)
            .withColorWrite(true, writeAlpha);
        if (blend != null) builder.withBlend(blend);
        else builder.withoutBlend();
        return builder.build();
    }

    private void closeTextures() {
        for (int i = 0; i < 2; i++) {
            try { if (views[i] != null) views[i].close(); } catch (Throwable ignored) { }
            try { if (textures[i] != null) textures[i].close(); } catch (Throwable ignored) { }
            views[i] = null;
            textures[i] = null;
        }
        width = height = -1;
        current = 0;
    }

    /** Frees everything on the GPU (module off, setup failure). Pipelines are kept: they hold no GPU memory of ours. */
    void release() {
        closeTextures();
        try { if (one != null) one.close(); } catch (Throwable ignored) { }
        try { if (historyMod != null) historyMod.close(); } catch (Throwable ignored) { }
        try { if (frameMod != null) frameMod.close(); } catch (Throwable ignored) { }
        one = null;
        historyMod = frameMod = null;
    }

    /** After a failure: try once more from scratch (the module was switched off and on). */
    void clearFailure() {
        failed = false;
    }
}
