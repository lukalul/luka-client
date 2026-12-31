package dev.subframe;

import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * Turns a finished frame into the layout video encoders take (NV12, BT.709: a plane of brightness, then half a plane of
 * colour) on the graphics card. Half as many bytes come back from the card as for RGB, the picture is already the right
 * way up, and ffmpeg hands it to the encoder as it is: no conversion on the processor is left.
 */
final class GpuYuv {
    private static final String VERT = "#version 120\nvarying vec2 place;\n"
            + "void main() { gl_Position = ftransform(); place = gl_MultiTexCoord0.xy; }\n";
    /** size: the picture; span: brightness scale and offset. Each pixel written holds four brightness bytes of a row. */
    private static final String FRAG_Y = "#version 120\n"
            + "uniform sampler2D tex;\nuniform vec2 size;\nuniform vec2 span;\nvarying vec2 place;\n"
            + "float bright(float x, float y) {\n"
            + "  vec3 c = texture2D(tex, vec2((x + 0.5) / size.x, (y + 0.5) / size.y)).rgb;\n"
            + "  return dot(c, vec3(0.2126, 0.7152, 0.0722)) * span.x + span.y;\n}\n"
            + "void main() {\n"
            + "  float x = floor(place.x * size.x / 4.0) * 4.0;\n"
            + "  float y = size.y - 1.0 - floor(place.y * size.y);\n"
            + "  gl_FragColor = vec4(bright(x, y), bright(x + 1.0, y), bright(x + 2.0, y), bright(x + 3.0, y));\n}\n";
    /** Each pixel written holds the colour of two blocks of 2 x 2 pixels. */
    private static final String FRAG_UV = "#version 120\n"
            + "uniform sampler2D tex;\nuniform vec2 size;\nuniform vec2 span;\nvarying vec2 place;\n"
            + "vec3 at(float x, float y) { return texture2D(tex, vec2((x + 0.5) / size.x, (y + 0.5) / size.y)).rgb; }\n"
            + "vec2 colour(float x, float y) {\n"
            + "  vec3 c = (at(x, y) + at(x + 1.0, y) + at(x, y - 1.0) + at(x + 1.0, y - 1.0)) * 0.25;\n"
            + "  float l = dot(c, vec3(0.2126, 0.7152, 0.0722));\n"
            + "  return vec2((c.b - l) / 1.8556, (c.r - l) / 1.5748) * span.x + span.y;\n}\n"
            + "void main() {\n"
            + "  float x = floor(place.x * size.x / 4.0) * 4.0;\n"
            + "  float y = size.y - 1.0 - 2.0 * floor(place.y * size.y / 2.0);\n"
            + "  gl_FragColor = vec4(colour(x, y), colour(x + 2.0, y));\n}\n";

    private final int w, h;
    private final boolean full;
    private final int staging, tex, fbo, progY, progUv;

    static boolean fits(int w, int h) {
        return w % 4 == 0 && h % 2 == 0 && !"false".equals(System.getProperty("subframe.gpuYuv"));
    }

    GpuYuv(int w, int h, boolean full) {
        this.w = w;
        this.h = h;
        this.full = full;
        progY = Accumulator.program(VERT, FRAG_Y);
        progUv = Accumulator.program(VERT, FRAG_UV);
        GL11.glPushAttrib(GL11.GL_TEXTURE_BIT);
        staging = Downscaler.texture(w, h, GL11.GL_RGBA8, GL11.GL_UNSIGNED_BYTE);
        tex = Downscaler.texture(w / 4, h / 2 * 3, GL11.GL_RGBA8, GL11.GL_UNSIGNED_BYTE);
        GL11.glPopAttrib();
        int prev = GL11.glGetInteger(0x8CA6);
        fbo = GL30.glGenFramebuffers();
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, tex, 0);
        boolean whole = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER) == GL30.GL_FRAMEBUFFER_COMPLETE;
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, prev);
        if (!whole) {
            delete();
            throw new IllegalStateException("no framebuffer for the video's colours");
        }
    }

    int bytes() {
        return w * h / 2 * 3;
    }

    /** Converts the frame bound for reading; into null for the bound pixel buffer. */
    void read(ByteBuffer into) {
        int prev = GL11.glGetInteger(0x8CA6);
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL13.glActiveTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, staging);
        GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, w, h);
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
        GL11.glDisable(GL11.GL_BLEND);
        GL11.glColorMask(true, true, true, true);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glColor4f(1f, 1f, 1f, 1f);
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
        // video levels: 16 to 235 for brightness and 16 to 240 for colour, or everything for lossless files
        pass(progY, 0, h, full ? 1f : 219f / 255f, full ? 0f : 16f / 255f);
        pass(progUv, h, h / 2, full ? 1f : 224f / 255f, 128f / 255f);
        GL20.glUseProgram(0);
        if (into == null) {
            GL11.glReadPixels(0, 0, w / 4, h / 2 * 3, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);
        } else {
            GL11.glReadPixels(0, 0, w / 4, h / 2 * 3, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, into);
        }
        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, prev);
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPopMatrix();
        GL11.glPopAttrib();
    }

    private void pass(int prog, int y, int rows, float scale, float offset) {
        GL11.glViewport(0, y, w / 4, rows);
        GL20.glUseProgram(prog);
        GL20.glUniform1i(GL20.glGetUniformLocation(prog, "tex"), 0);
        GL20.glUniform2f(GL20.glGetUniformLocation(prog, "size"), w, h);
        GL20.glUniform2f(GL20.glGetUniformLocation(prog, "span"), scale, offset);
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glTexCoord2f(0, 0); GL11.glVertex2f(0, 0);
        GL11.glTexCoord2f(1, 0); GL11.glVertex2f(1, 0);
        GL11.glTexCoord2f(1, 1); GL11.glVertex2f(1, 1);
        GL11.glTexCoord2f(0, 1); GL11.glVertex2f(0, 1);
        GL11.glEnd();
    }

    void delete() {
        GL11.glDeleteTextures(staging);
        GL11.glDeleteTextures(tex);
        GL30.glDeleteFramebuffers(fbo);
        GL20.glDeleteProgram(progY);
        GL20.glDeleteProgram(progUv);
    }
}
