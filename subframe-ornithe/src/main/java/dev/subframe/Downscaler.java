package dev.subframe;

import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * Render scale (supersampling): the game draws each frame at a whole multiple of the video size, and this shrinks it to
 * the video size on the graphics card before the frame is read back, averaging each block of pixels in linear light.
 * It uses the motion blur's two shader programs (the Vulkan renderer runs only shaders it knows, by their source):
 * every position inside a block is added at weight 1 / (factor * factor) into a float buffer of the video size, which is
 * then turned back to sRGB and drawn into the corner of the frame the game just drew, where the sink reads it. The
 * encoder, the file and its limits only ever see the video size.
 */
final class Downscaler {
    private static final String VERT =
            "void main() { gl_Position = ftransform(); gl_TexCoord[0] = gl_MultiTexCoord0; }";
    // the same sources as Accumulator's (see the class comment)
    private static final String FRAG_ADD =
            "uniform sampler2D tex; uniform float weight;\n"
            + "void main() { vec3 c = texture2D(tex, gl_TexCoord[0].xy).rgb;\n"
            + "  gl_FragColor = vec4(pow(c, vec3(2.2)) * weight, weight); }";
    private static final String FRAG_OUT =
            "uniform sampler2D tex;\n"
            + "void main() { vec3 c = texture2D(tex, gl_TexCoord[0].xy).rgb;\n"
            + "  gl_FragColor = vec4(pow(c, vec3(1.0 / 2.2)), 1.0); }";

    private final int srcW, srcH, outW, outH, factor;
    private final int staging, sumTex, sumFbo, progAdd, progOut;

    Downscaler(int srcW, int srcH, int factor) {
        this.srcW = srcW;
        this.srcH = srcH;
        this.factor = factor;
        this.outW = srcW / factor;
        this.outH = srcH / factor;
        GL11.glPushAttrib(GL11.GL_TEXTURE_BIT);
        staging = texture(srcW, srcH, GL11.GL_RGBA8, GL11.GL_UNSIGNED_BYTE);
        sumTex = texture(outW, outH, GL30.GL_RGBA16F, GL11.GL_FLOAT);
        GL11.glPopAttrib();
        int prev = GL11.glGetInteger(0x8CA6);
        sumFbo = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, sumFbo);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, sumTex, 0);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, prev);
        int a = 0, o = 0;
        try {
            a = program(FRAG_ADD);
            o = program(FRAG_OUT);
        } catch (RuntimeException e) {
            delete(a, o);
            throw e;
        }
        progAdd = a;
        progOut = o;
    }

    private static int texture(int w, int h, int format, int type) {
        int t = GL11.glGenTextures();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, t);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL11.GL_CLAMP);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL11.GL_CLAMP);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, format, w, h, 0, GL11.GL_RGBA, type, (ByteBuffer) null);
        return t;
    }

    private static int program(String frag) {
        int vs = compile(GL20.GL_VERTEX_SHADER, VERT);
        int fs = compile(GL20.GL_FRAGMENT_SHADER, frag);
        int p = GL20.glCreateProgram();
        GL20.glAttachShader(p, vs);
        GL20.glAttachShader(p, fs);
        GL20.glLinkProgram(p);
        if (GL20.glGetProgrami(p, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
            throw new IllegalStateException("Shader link failed: " + GL20.glGetProgramInfoLog(p, 4096));
        }
        return p;
    }

    private static int compile(int type, String src) {
        int s = GL20.glCreateShader(type);
        GL20.glShaderSource(s, src);
        GL20.glCompileShader(s);
        if (GL20.glGetShaderi(s, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
            throw new IllegalStateException("Shader compile failed: " + GL20.glGetShaderInfoLog(s, 4096));
        }
        return s;
    }

    private static void quad(float u0, float v0, float u1, float v1) {
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(u0, v0); GL11.glVertex2f(0, 0);
        GL11.glTexCoord2f(u1, v0); GL11.glVertex2f(1, 0);
        GL11.glTexCoord2f(u1, v1); GL11.glVertex2f(1, 1);
        GL11.glTexCoord2f(u0, v1); GL11.glVertex2f(0, 1);
        GL11.glEnd();
    }

    /**
     * Copies the frame bound for reading and draws it shrunk into the bottom-left corner of the same framebuffer, where
     * the sink reads a frame of the video size. Returns the framebuffer that was bound, for {@link #restore}.
     */
    int shrink() {
        int prev = GL11.glGetInteger(0x8CA6);
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, staging);
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, srcW, srcH);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glOrtho(0, 1, 0, 1, -1, 1);
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glDisable(GL11.GL_CULL_FACE);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_ALPHA_TEST);
        GL11.glDisable(GL11.GL_FOG);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(1f, 1f, 1f, 1f);
        // the sum: each output pixel's centre is its block's centre; every texel centre of the block, one quad each
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, sumFbo);
        GL11.glViewport(0, 0, outW, outH);
        GL11.glClearColor(0, 0, 0, 0);
        GL11.glClear(GL11.GL_COLOR_BUFFER_BIT);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_ONE, GL11.GL_ONE);
        GL20.glUseProgram(progAdd);
        GL20.glUniform1i(GL20.glGetUniformLocation(progAdd, "tex"), 0);
        GL20.glUniform1f(GL20.glGetUniformLocation(progAdd, "weight"), 1f / (factor * factor));
        float c = (factor - 1) / 2f;
        for (int i = 0; i < factor; i++) {
            for (int j = 0; j < factor; j++) {
                float du = (i - c) / srcW, dv = (j - c) / srcH;
                quad(du, dv, 1 + du, 1 + dv);
            }
        }
        // back to sRGB, into the corner of the game's frame
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, prev);
        GL11.glViewport(0, 0, outW, outH);
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, sumTex);
        GL20.glUseProgram(progOut);
        GL20.glUniform1i(GL20.glGetUniformLocation(progOut, "tex"), 0);
        quad(0, 0, 1, 1);
        GL20.glUseProgram(0);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPopMatrix();
        GL11.glPopAttrib();
        return prev;
    }

    void restore(int prev) {
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, prev);
    }

    int factor() {
        return factor;
    }

    void delete() {
        delete(progAdd, progOut);
    }

    private void delete(int a, int o) {
        GL11.glDeleteTextures(staging);
        GL11.glDeleteTextures(sumTex);
        GL30.glDeleteFramebuffers(sumFbo);
        if (a != 0) {
            GL20.glDeleteProgram(a);
        }
        if (o != 0) {
            GL20.glDeleteProgram(o);
        }
    }

    /**
     * The largest factor up to {@code wanted} the graphics card can draw at this video size: within its largest texture
     * and framebuffer, and at most about 40 million pixels a frame (4K at 2x, 1440p at 3x, 1080p at 4x).
     */
    static int fit(int w, int h, int wanted) {
        int max = Math.min(GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE), GL11.glGetInteger(GL30.GL_MAX_RENDERBUFFER_SIZE));
        GL11.glGetError();
        if (max <= 0) {
            max = 8192;
        }
        int s = Math.max(1, Math.min(4, wanted));
        while (s > 1 && ((long) w * s * h * s > 40_000_000L || w * s > max || h * s > max)) {
            s--;
        }
        return s;
    }
}
