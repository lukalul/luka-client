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
