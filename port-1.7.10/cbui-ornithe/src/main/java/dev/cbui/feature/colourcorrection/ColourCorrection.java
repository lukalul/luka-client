package dev.cbui.feature.colourcorrection;

import dev.cbui.Cbui;
import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

/**
 * The Colour Correction pass. Called once a frame after the world (hand included) is drawn and before the HUD: the bound
 * framebuffer is copied into a texture, then drawn back over the whole target through a small GLSL program that changes
 * the colours. Plain GL calls only, so it runs the same on OpenGL and on a renderer that translates GL and GLSL.
 */
public final class ColourCorrection {
  /** The GL state groups the pass changes; restored with glPopAttrib. */
  private static final int ATTRIB_BITS = GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT
      | GL11.GL_CURRENT_BIT | GL11.GL_TEXTURE_BIT | GL11.GL_TRANSFORM_BIT | GL11.GL_LIGHTING_BIT
      | GL11.GL_FOG_BIT | GL11.GL_SCISSOR_BIT | GL11.GL_VIEWPORT_BIT;
  private static final int GL_CURRENT_PROGRAM = 0x8B8D;

  private static final String VERTEX = ""
      + "#version 120\n"
      + "varying vec2 texCoord;\n"
      + "void main() {\n"
      + "    gl_Position = ftransform();\n"
      + "    texCoord = gl_MultiTexCoord0.xy;\n"
      + "}\n";

  /**
   * grade = (brightness, contrast, saturation, 1 / gamma), tint = (tint RGB, tint strength), all as factors. Order:
   * brightness scales, contrast pivots on middle grey, saturation mixes with the Rec. 709 luma, the tint multiplies by
   * vibrance = saturation weighted by how dull the colour already is (1 - (max - min)), then the tint multiplies by
   * the tint colour and rescales to the old luma (so it shifts hue, not brightness), gamma is a power curve last.
   */
  private static final String FRAGMENT = ""
      + "#version 120\n"
      + "uniform sampler2D scene;\n"
      + "uniform vec4 grade;\n"
      + "uniform vec4 tint;\n"
      + "uniform float vibrance;\n"
      + "varying vec2 texCoord;\n"
      + "void main() {\n"
      + "    vec4 source = texture2D(scene, texCoord);\n"
      + "    vec3 weights = vec3(0.2126, 0.7152, 0.0722);\n"
      + "    vec3 c = source.rgb * grade.x;\n"
      + "    c = (c - 0.5) * grade.y + 0.5;\n"
      + "    c = clamp(mix(vec3(dot(c, weights)), c, grade.z), 0.0, 1.0);\n"
      + "    float spread = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));\n"
      + "    c = clamp(mix(vec3(dot(c, weights)), c, 1.0 + vibrance * (1.0 - spread)), 0.0, 1.0);\n"
      + "    vec3 filtered = c * tint.rgb;\n"
      + "    filtered *= dot(c, weights) / max(dot(filtered, weights), 0.0001);\n"
      + "    c = mix(c, clamp(filtered, 0.0, 1.0), tint.a);\n"
      + "    gl_FragColor = vec4(pow(c, vec3(grade.w)), source.a);\n"
      + "}\n";

  private static int program;
  private static int sceneLocation = -1, gradeLocation = -1, tintLocation = -1, vibranceLocation = -1;
  private static int texture;
  private static int textureWidth = -1, textureHeight = -1;
  /** Set when the program could not be made or the pass threw; the pass then stays off until restart. */
  private static boolean broken;

  private ColourCorrection() {}

  /** After the world pass, before the HUD (ColourCorrectionEntityRendererMixin). Returns at once when off or neutral. */
  public static void afterWorld() {
    if (broken) return;
    ColourCorrectionModule module = ColourCorrectionModule.active();
    if (module == null || module.neutral()) return;
    Minecraft mc = Minecraft.getMinecraft();
    if (mc.theWorld == null) return;
    int width = mc.displayWidth, height = mc.displayHeight;
    if (width <= 0 || height <= 0) return;
    try {
      if (program == 0 && !makeProgram()) return;
      draw(module, width, height);
    } catch (Throwable error) {
      broken = true;
      Cbui.reportOnce("colour correction", error);
    }
  }

  private static void draw(ColourCorrectionModule module, int width, int height) {
    int previousActive = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
    GL13.glActiveTexture(GL13.GL_TEXTURE0);
    int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
    int previousProgram = GL11.glGetInteger(GL_CURRENT_PROGRAM);
    boolean attribs = false, projection = false, modelview = false, textureMatrix = false;
    try {
      GL11.glPushAttrib(ATTRIB_BITS);
      attribs = true;
      GL11.glMatrixMode(GL11.GL_PROJECTION);
      GL11.glPushMatrix();
      projection = true;
      GL11.glLoadIdentity();
      GL11.glOrtho(0.0, 1.0, 0.0, 1.0, -1.0, 1.0);
      GL11.glMatrixMode(GL11.GL_MODELVIEW);
      GL11.glPushMatrix();
      modelview = true;
      GL11.glLoadIdentity();
      GL11.glMatrixMode(GL11.GL_TEXTURE);
      GL11.glPushMatrix();
      textureMatrix = true;
      GL11.glLoadIdentity();

      GL11.glDisable(GL11.GL_DEPTH_TEST);
      GL11.glDepthMask(false);
      GL11.glDisable(GL11.GL_ALPHA_TEST);
      GL11.glDisable(GL11.GL_BLEND);
      GL11.glDisable(GL11.GL_CULL_FACE);
      GL11.glDisable(GL11.GL_LIGHTING);
      GL11.glDisable(GL11.GL_FOG);
      GL11.glDisable(GL11.GL_SCISSOR_TEST);
      GL11.glEnable(GL11.GL_TEXTURE_2D);
      GL11.glColorMask(true, true, true, true);
      GL11.glViewport(0, 0, width, height);

      // the finished world picture, from the bound framebuffer
      ensureTexture(width, height);
      GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);

      GL20.glUseProgram(program);
      GL20.glUniform1i(sceneLocation, 0);
      GL20.glUniform4f(gradeLocation, module.brightness.get() / 100F, module.contrast.get() / 100F,
          module.saturation.get() / 100F, 1F / Math.max(0.05F, module.gamma.get()));
      int rgb = module.tint.get();
      float strength = module.tinted() ? module.tintStrength.get() / 100F : 0F;
      GL20.glUniform4f(tintLocation, (rgb >> 16 & 0xFF) / 255F, (rgb >> 8 & 0xFF) / 255F, (rgb & 0xFF) / 255F, strength);
      GL20.glUniform1f(vibranceLocation, module.vibrance.get() / 100F);

      GL11.glColor4f(1F, 1F, 1F, 1F);
      GL11.glBegin(GL11.GL_QUADS);
      GL11.glTexCoord2f(0F, 0F); GL11.glVertex2f(0F, 0F);
      GL11.glTexCoord2f(1F, 0F); GL11.glVertex2f(1F, 0F);
      GL11.glTexCoord2f(1F, 1F); GL11.glVertex2f(1F, 1F);
      GL11.glTexCoord2f(0F, 1F); GL11.glVertex2f(0F, 1F);
      GL11.glEnd();
    } finally {
      GL20.glUseProgram(previousProgram);
      if (textureMatrix) { GL11.glMatrixMode(GL11.GL_TEXTURE); GL11.glPopMatrix(); }
      if (modelview) { GL11.glMatrixMode(GL11.GL_MODELVIEW); GL11.glPopMatrix(); }
      if (projection) { GL11.glMatrixMode(GL11.GL_PROJECTION); GL11.glPopMatrix(); }
      if (attribs) GL11.glPopAttrib();
      GL11.glBindTexture(GL11.GL_TEXTURE_2D, previousTexture);
      GL13.glActiveTexture(previousActive);
    }
  }

  private static void ensureTexture(int width, int height) {
    if (texture == 0) texture = GL11.glGenTextures();
    GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
    if (width == textureWidth && height == textureHeight) return;
    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
    GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
    GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, width, height, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
    textureWidth = width;
    textureHeight = height;
  }

  /** Compiles and links the program once; on failure the pass is switched off and the reason logged. */
  private static boolean makeProgram() {
    int vertex = 0, fragment = 0, linked = 0;
    try {
      vertex = shader(GL20.GL_VERTEX_SHADER, VERTEX);
      fragment = shader(GL20.GL_FRAGMENT_SHADER, FRAGMENT);
      linked = GL20.glCreateProgram();
      GL20.glAttachShader(linked, vertex);
      GL20.glAttachShader(linked, fragment);
      GL20.glLinkProgram(linked);
      if (GL20.glGetProgrami(linked, GL20.GL_LINK_STATUS) == 0) {
        throw new IllegalStateException("link failed: " + GL20.glGetProgramInfoLog(linked, 2048));
      }
      sceneLocation = GL20.glGetUniformLocation(linked, "scene");
      gradeLocation = GL20.glGetUniformLocation(linked, "grade");
      tintLocation = GL20.glGetUniformLocation(linked, "tint");
      vibranceLocation = GL20.glGetUniformLocation(linked, "vibrance");
      program = linked;
      linked = 0;
      return true;
    } catch (Throwable error) {
      broken = true;
      Cbui.reportOnce("colour correction program", error);
      if (linked != 0) GL20.glDeleteProgram(linked);
      return false;
    } finally {
      if (vertex != 0) GL20.glDeleteShader(vertex);
      if (fragment != 0) GL20.glDeleteShader(fragment);
    }
  }

  private static int shader(int type, String source) {
    int shader = GL20.glCreateShader(type);
    GL20.glShaderSource(shader, source);
    GL20.glCompileShader(shader);
    if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == 0) {
      String log = GL20.glGetShaderInfoLog(shader, 2048);
      GL20.glDeleteShader(shader);
      throw new IllegalStateException("compile failed: " + log);
    }
    return shader;
  }

  /** Frees the copy of the picture while the pass is not in use (called from the client tick). */
  static void release() {
    if (texture == 0) return;
    GL11.glDeleteTextures(texture);
    texture = 0;
    textureWidth = -1;
    textureHeight = -1;
  }
}
