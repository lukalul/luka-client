package dev.cbui.feature.colourcorrection;

import dev.cbui.Cbui;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntConsumer;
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
   * The colour function "grade" for the values in use; what does nothing is left out of it. Order: brightness scales,
   * contrast pivots on middle grey, saturation mixes with the Rec. 709 luma, vibrance does the same weighted by how dull
   * the colour already is (1 - (max - min)), then the tint multiplies by the tint colour and rescales to the old luma (so
   * it shifts hue, not brightness), gamma is a power curve last. The first three are linear and collapse into
   * colour * linear.x + luma * linear.y + linear.z.
   */
  private static String source(ColourCorrectionModule module) {
    boolean vibrance = Math.round(module.vibrance.get()) != 0, tint = module.tinted(), gamma = Math.abs(module.gamma.get() - 1F) >= 0.001F;
    int key = (vibrance ? 1 : 0) | (tint ? 2 : 0) | (gamma ? 4 : 0);
    if (SOURCES[key] == null) {
      SOURCES[key] = "uniform vec3 linear;\n"
          + (vibrance ? "uniform float vibrance;\n" : "") + (tint ? "uniform vec4 tint;\n" : "") + (gamma ? "uniform float curve;\n" : "")
          + "vec3 grade(vec3 c) {\n"
          + "    vec3 weights = vec3(0.2126, 0.7152, 0.0722);\n"
          + "    c = clamp(c * linear.x + vec3(dot(c, weights) * linear.y + linear.z), 0.0, 1.0);\n"
          + (!vibrance ? "" : "    float spread = max(c.r, max(c.g, c.b)) - min(c.r, min(c.g, c.b));\n"
              + "    c = clamp(mix(vec3(dot(c, weights)), c, 1.0 + vibrance * (1.0 - spread)), 0.0, 1.0);\n")
          + (!tint ? "" : "    vec3 filtered = c * tint.rgb;\n"
              + "    filtered *= dot(c, weights) / max(dot(filtered, weights), 0.0001);\n"
              + "    c = mix(c, clamp(filtered, 0.0, 1.0), tint.a);\n")
          + (gamma ? "    c = pow(c, vec3(curve));\n" : "")
          + "    return c;\n"
          + "}\n";
    }
    return SOURCES[key];
  }

  private static final String[] SOURCES = new String[8];
  private static final String MAIN = ""
      + "uniform sampler2D scene;\n"
      + "varying vec2 texCoord;\n"
      + "void main() {\n"
      + "    vec4 source = texture2D(scene, texCoord);\n"
      + "    gl_FragColor = vec4(grade(source.rgb), source.a);\n"
      + "}\n";

  /** Program names by colour function, and where each program (this one's or the blur's) keeps its values. */
  private static final Map<String, Integer> PROGRAMS = new HashMap<String, Integer>();
  private static final Map<Integer, int[]> PLACES = new HashMap<Integer, int[]>();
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
      if (blurTakesOver(module)) return;
      draw(module, width, height);
    } catch (Throwable error) {
      broken = true;
      Cbui.reportOnce("colour correction", error);
    }
  }

  // ---- with Motion Blur ----
  // Both effects read the finished picture and draw over it, so with both on the blur does it once for both: it gets the
  // colour function and corrects the frame on the way (BlurRenderer.takesGrade). Another mod, so by reflection.

  private static MethodHandle blurTakes, blurSource;
  private static boolean blurLooked;

  private static boolean blurTakesOver(ColourCorrectionModule module) throws Throwable {
    if (!blurLooked) {
      blurLooked = true;
      try {
        Class<?> blur = Class.forName("dev.motionblur.BlurRenderer");
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        MethodHandle takes = lookup.findStatic(blur, "takesGrade", MethodType.methodType(boolean.class));
        blurSource = lookup.findStaticSetter(blur, "gradeSource", String.class);
        lookup.findStaticSetter(blur, "gradeUniforms", IntConsumer.class).invoke((IntConsumer) ColourCorrection::values);
        lookup.findStaticSetter(blur, "gradeAlone", Runnable.class).invoke((Runnable) ColourCorrection::alone);
        blurTakes = takes;
      } catch (ReflectiveOperationException olderOrMissing) { }
    }
    if (blurTakes == null) return false;
    blurSource.invokeExact(source(module));
    return (boolean) blurTakes.invokeExact();
  }

  /** The pass on its own, in a frame the blur left alone after all. */
  private static void alone() {
    ColourCorrectionModule module = ColourCorrectionModule.active();
    Minecraft mc = Minecraft.getMinecraft();
    if (broken || module == null || module.neutral()) return;
    try {
      draw(module, mc.displayWidth, mc.displayHeight);
    } catch (Throwable error) {
      broken = true;
      Cbui.reportOnce("colour correction", error);
    }
  }

  /** Gives the values in use to a program that holds the colour function and is in use. */
  private static void values(int program) {
    ColourCorrectionModule module = ColourCorrectionModule.active();
    if (module == null) return;
    int[] at = PLACES.get(program);
    if (at == null) {
      at = new int[] {GL20.glGetUniformLocation(program, "linear"), GL20.glGetUniformLocation(program, "vibrance"),
          GL20.glGetUniformLocation(program, "tint"), GL20.glGetUniformLocation(program, "curve")};
      PLACES.put(program, at);
    }
    float contrast = module.contrast.get() / 100F, saturation = module.saturation.get() / 100F, scale = module.brightness.get() / 100F * contrast;
    GL20.glUniform3f(at[0], scale * saturation, scale * (1F - saturation), 0.5F - 0.5F * contrast);
    if (at[1] >= 0) GL20.glUniform1f(at[1], module.vibrance.get() / 100F);
    int rgb = module.tint.get();
    if (at[2] >= 0) GL20.glUniform4f(at[2], (rgb >> 16 & 0xFF) / 255F, (rgb >> 8 & 0xFF) / 255F, (rgb & 0xFF) / 255F, module.tintStrength.get() / 100F);
    if (at[3] >= 0) GL20.glUniform1f(at[3], 1F / Math.max(0.05F, module.gamma.get()));
  }

  // luka's Vulkan renderer can hand over the finished picture without copying it
  private static MethodHandle takePicture;
  private static boolean takeLooked;

  /** The finished world picture, from the bound framebuffer into the bound texture; the pass then draws over all of it. */
  private static void take(int width, int height) {
    if (!takeLooked) {
      takeLooked = true;
      try {
        takePicture = MethodHandles.publicLookup().findStatic(Class.forName("yt.ren.astatine.compat.GLCompat"), "takePicture",
            MethodType.methodType(void.class, int.class, int.class, boolean.class));
      } catch (Throwable otherRenderer) { }
    }
    if (takePicture != null) {
      try {
        takePicture.invokeExact(width, height, false);
        return;
      } catch (Throwable error) {
        takePicture = null;
      }
    }
    GL11.glCopyTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, 0, 0, width, height);
  }

  private static void draw(ColourCorrectionModule module, int width, int height) {
    int program = program(source(module));
    if (program == 0) return;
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

      ensureTexture(width, height);
      take(width, height);

      GL20.glUseProgram(program);
      values(program);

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

  /** The program for this colour function, made once; on failure the pass is switched off and the reason logged. */
  private static int program(String source) {
    Integer made = PROGRAMS.get(source);
    if (made != null) return made;
    int vertex = 0, fragment = 0, linked = 0, before = GL11.glGetInteger(GL_CURRENT_PROGRAM);
    try {
      vertex = shader(GL20.GL_VERTEX_SHADER, VERTEX);
      fragment = shader(GL20.GL_FRAGMENT_SHADER, "#version 120\n" + source + MAIN);
      linked = GL20.glCreateProgram();
      GL20.glAttachShader(linked, vertex);
      GL20.glAttachShader(linked, fragment);
      GL20.glLinkProgram(linked);
      if (GL20.glGetProgrami(linked, GL20.GL_LINK_STATUS) == 0) {
        throw new IllegalStateException("link failed: " + GL20.glGetProgramInfoLog(linked, 2048));
      }
      GL20.glUseProgram(linked);
      GL20.glUniform1i(GL20.glGetUniformLocation(linked, "scene"), 0);
      PROGRAMS.put(source, linked);
      return linked;
    } catch (Throwable error) {
      broken = true;
      Cbui.reportOnce("colour correction program", error);
      if (linked != 0) GL20.glDeleteProgram(linked);
      return 0;
    } finally {
      GL20.glUseProgram(before);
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
