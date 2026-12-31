package dev.motionblur;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

/**
 * The two small shaders of the blur. They give each pixel the opacity asked for instead of the one stored in the picture,
 * so the screen's alpha need not be written over first, and lay the hand and its trail over the world in one go.
 */
final class BlurProgram {
    private static final String VERTEX = "#version 120\n"
        + "varying vec2 place;\n"
        + "void main() {\n"
        + "    place = gl_MultiTexCoord0.xy;\n"
        + "    gl_Position = gl_ModelViewProjectionMatrix * gl_Vertex;\n"
        + "}\n";
    private static final String ONE = "#version 120\n"
        + "uniform sampler2D picture;\n"
        + "uniform vec2 weight;\n" // colour, opacity
        + "varying vec2 place;\n"
        + "void main() {\n"
        + "    gl_FragColor = vec4(texture2D(picture, place).rgb * weight.x, weight.y);\n"
        + "}\n";
    private static final String TWO = "#version 120\n"
        + "uniform sampler2D picture;\n"
        + "uniform sampler2D second;\n"
        + "uniform vec2 weight;\n" // of the first, of the second
        + "varying vec2 place;\n"
        + "void main() {\n"
        + "    gl_FragColor = texture2D(picture, place) * weight.x + texture2D(second, place) * weight.y;\n"
        + "}\n";

    // the same with the frame's colours corrected on the way (BlurRenderer.gradeSource holds the function "grade")
    private static final String GRADED_ONE = "uniform sampler2D picture;\n"
        + "uniform vec2 weight;\n" // unused, opacity
        + "varying vec2 place;\n"
        + "void main() {\n"
        + "    gl_FragColor = vec4(grade(texture2D(picture, place).rgb), weight.y);\n"
        + "}\n";
    /** The corrected frame with the history laid over it, the alpha of the frame kept. */
    private static final String GRADED_MIX = "uniform sampler2D picture;\n"
        + "uniform sampler2D second;\n"
        + "uniform vec2 weight;\n" // of the history; 1 = the brighter one wins (V1)
        + "varying vec2 place;\n"
        + "void main() {\n"
        + "    vec4 frame = texture2D(picture, place);\n"
        + "    vec3 now = grade(frame.rgb), old = texture2D(second, place).rgb;\n"
        + "    gl_FragColor = vec4(weight.y > 0.5 ? max(now, old * weight.x) : mix(now, old, weight.x), frame.a);\n"
        + "}\n";

    /** The two programs made for one text of the colour function, and where their weights are. */
    private static final class Graded {
        int one, mix, oneWeight, mixWeight;
    }

    private static final java.util.Map<String, Graded> GRADED = new java.util.HashMap<String, Graded>();
    private static boolean tried;
    private static int one, two, oneWeight, twoWeight;

    private BlurProgram() { }

    /** False when the shaders cannot be made: the blur then works with fixed drawing, as slow as it always was. */
    static boolean ready() {
        if (!tried) {
            tried = true;
            int before = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
            try {
                int first = link(ONE), both = link(TWO);
                oneWeight = GL20.glGetUniformLocation(first, "weight");
                twoWeight = GL20.glGetUniformLocation(both, "weight");
                GL20.glUseProgram(first);
                GL20.glUniform1i(GL20.glGetUniformLocation(first, "picture"), 0);
                GL20.glUseProgram(both);
                GL20.glUniform1i(GL20.glGetUniformLocation(both, "picture"), 0);
                GL20.glUniform1i(GL20.glGetUniformLocation(both, "second"), 1);
                one = first;
                two = both;
            } catch (Throwable t) {
                MotionBlur.report("blur shaders unavailable, using fixed drawing", t);
            } finally {
                GL20.glUseProgram(before);
            }
        }
        return one != 0;
    }

    /** The picture over the whole target: its colour times {@code colour}, with {@code opacity} as alpha everywhere. */
    static void quad(BlurRenderer.Pass pass, int picture, float colour, float opacity) {
        int before = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        try {
            GL20.glUseProgram(one);
            GL20.glUniform2f(oneWeight, colour, opacity);
            pass.quad(picture, 1F, 1F);
        } finally {
            GL20.glUseProgram(before);
        }
    }

    /** The programs for this colour function; null when they cannot be made (then the colours are corrected on their own). */
    private static Graded graded(String source) {
        if (GRADED.containsKey(source)) return GRADED.get(source);
        int before = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        Graded made = null;
        try {
            Graded g = new Graded();
            g.one = link("#version 120\n" + source + GRADED_ONE);
            g.mix = link("#version 120\n" + source + GRADED_MIX);
            g.oneWeight = GL20.glGetUniformLocation(g.one, "weight");
            g.mixWeight = GL20.glGetUniformLocation(g.mix, "weight");
            GL20.glUseProgram(g.one);
            GL20.glUniform1i(GL20.glGetUniformLocation(g.one, "picture"), 0);
            GL20.glUseProgram(g.mix);
            GL20.glUniform1i(GL20.glGetUniformLocation(g.mix, "picture"), 0);
            GL20.glUniform1i(GL20.glGetUniformLocation(g.mix, "second"), 1);
            made = g;
        } catch (Throwable t) {
            MotionBlur.report("blur shaders with colour correction unavailable", t);
        } finally {
            GL20.glUseProgram(before);
        }
        GRADED.put(source, made);
        return made;
    }

    static boolean canGrade(String source) {
        return source != null && ready() && graded(source) != null;
    }

    /** The picture bound to unit 0, corrected, over the whole target. */
    static void gradedQuad(BlurRenderer.Pass pass, int picture, float opacity) {
        Graded g = graded(BlurRenderer.source);
        int before = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        try {
            GL20.glUseProgram(g.one);
            GL20.glUniform2f(g.oneWeight, 1F, opacity);
            BlurRenderer.uniforms.accept(g.one);
            pass.quad(picture, 1F, 1F);
        } finally {
            GL20.glUseProgram(before);
        }
    }

    /** The picture, corrected, and the history over it. */
    static void gradedQuad(BlurRenderer.Pass pass, int picture, int history, float keep, boolean phosphor) {
        Graded g = graded(BlurRenderer.source);
        int before = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        int bound = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, history);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL20.glUseProgram(g.mix);
            GL20.glUniform2f(g.mixWeight, keep, phosphor ? 1F : 0F);
            BlurRenderer.uniforms.accept(g.mix);
            pass.quad(picture, 1F, 1F);
        } finally {
            GL20.glUseProgram(before);
            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, bound);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
        }
    }

    /** The weighted sum of two pictures (all four channels) over the whole target. */
    static void quad(BlurRenderer.Pass pass, int first, float firstWeight, int second, float secondWeight) {
        int before = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        GL13.glActiveTexture(GL13.GL_TEXTURE1);
        int bound = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, second);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
            GL20.glUseProgram(two);
            GL20.glUniform2f(twoWeight, firstWeight, secondWeight);
            pass.quad(first, 1F, 1F);
        } finally {
            GL20.glUseProgram(before);
            GL13.glActiveTexture(GL13.GL_TEXTURE1);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, bound);
            GL13.glActiveTexture(GL13.GL_TEXTURE0);
        }
    }

    private static int link(String fragment) {
        int vertexShader = shader(GL20.GL_VERTEX_SHADER, VERTEX), fragmentShader = shader(GL20.GL_FRAGMENT_SHADER, fragment);
        int program = GL20.glCreateProgram();
        GL20.glAttachShader(program, vertexShader);
        GL20.glAttachShader(program, fragmentShader);
        GL20.glLinkProgram(program);
        GL20.glDeleteShader(vertexShader);
        GL20.glDeleteShader(fragmentShader);
        if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == 0) throw new IllegalStateException(GL20.glGetProgramInfoLog(program, 1024));
        return program;
    }

    private static int shader(int type, String source) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == 0) throw new IllegalStateException(GL20.glGetShaderInfoLog(shader, 1024));
        return shader;
    }
}
