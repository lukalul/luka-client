package dev.motionblur;

import java.nio.FloatBuffer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;

/**
 * Eases the held item from one place to another: when it starts or stops blocking, what is left of the way from the place
 * last shown fades out within about a tick. Works on the model matrix, so it does not matter what else moved the item.
 * Adapted from framejob by Z1xus (MIT licence, see META-INF/LICENSE.framejob).
 */
public final class PoseEase {
    /** What is left of the way after one tick. */
    private static final float DECAY = 0.05F;
    /** A longer gap between two frames (a jump in a replay, the item not drawn) is no movement: the item is just there. */
    private static final double GAP = 1.5;
    private static final FloatBuffer BUFFER = BufferUtils.createFloatBuffer(16);

    private final float[] pose = new float[16], shown = new float[16], offset = new float[16], scaleOffset = new float[3];
    private double switchTime, lastTime;
    private boolean wasBlocking, hasShown;

    public void forget() {
        hasShown = false;
    }

    private static PoseEase armed;
    private static boolean armedBlocking;
    private static double armedTime;

    /** The held item is about to be drawn: {@link #applyArmed} eases it once everything that moves the item has run. */
    public void arm(boolean blocking, double time) {
        armed = this;
        armedBlocking = blocking;
        armedTime = time;
    }

    public static void disarm() {
        armed = null;
    }

    /** Right before the item's model is drawn: other mods may place the model differently while blocking. */
    public static void applyArmed() {
        PoseEase ease = armed;
        armed = null;
        if (ease != null) ease.apply(armedBlocking, armedTime);
    }

    /** Puts the eased place on the matrix stack; {@code time} in ticks. */
    public void apply(boolean blocking, double time) {
        BUFFER.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, BUFFER);
        BUFFER.get(pose);
        if (step(blocking, time)) {
            BUFFER.clear();
            BUFFER.put(shown).flip();
            GL11.glLoadIdentity();
            GL11.glMultMatrix(BUFFER);
        }
    }

    /** Works out {@link #shown} from {@link #pose}; false when they are the same. */
    private boolean step(boolean blocking, double time) {
        if (time - lastTime > GAP || time < lastTime - GAP) hasShown = false;
        lastTime = time;
        boolean eased = false;
        if (!hasShown) {
            switchTime = time - 100;
        } else if (blocking != wasBlocking) {
            for (int i = 0; i < 16; i++) offset[i] = shown[i] - pose[i];
            for (int i = 0; i < 3; i++) scaleOffset[i] = length(shown, i * 4) - length(pose, i * 4);
            switchTime = time;
        }
        float weight = (float) Math.pow(DECAY, Math.max(0, time - switchTime));
        if (weight > 0.001F) {
            for (int i = 0; i < 16; i++) shown[i] = pose[i] + offset[i] * weight;
            if (rigid(pose)) makeRigid(weight);
            eased = true;
        } else {
            System.arraycopy(pose, 0, shown, 0, 16);
        }
        wasBlocking = blocking;
        hasShown = true;
        return eased;
    }

    /** For the checks: the place shown for a given one. */
    float[] shownFor(float[] matrix, boolean blocking, double time) {
        System.arraycopy(matrix, 0, pose, 0, 16);
        step(blocking, time);
        return shown.clone();
    }

    private static boolean rigid(float[] m) {
        return Math.abs(cosine(m, 0, 4)) < 0.001F && Math.abs(cosine(m, 0, 8)) < 0.001F && Math.abs(cosine(m, 4, 8)) < 0.001F;
    }

    /** Between two places the item stays an item: right angles and its own size, no shear. */
    private void makeRigid(float weight) {
        float x = length(pose, 0) + scaleOffset[0] * weight, y = length(pose, 4) + scaleOffset[1] * weight, z = length(pose, 8) + scaleOffset[2] * weight;
        // a mirrored matrix stays mirrored
        float side = determinant(pose) < 0 ? -1 : 1;
        float[] m = shown;
        normalize(m, 0);
        float dot = m[0] * m[4] + m[1] * m[5] + m[2] * m[6];
        for (int i = 0; i < 3; i++) m[4 + i] -= m[i] * dot;
        normalize(m, 4);
        m[8] = (m[1] * m[6] - m[2] * m[5]) * side;
        m[9] = (m[2] * m[4] - m[0] * m[6]) * side;
        m[10] = (m[0] * m[5] - m[1] * m[4]) * side;
        for (int i = 0; i < 3; i++) {
            m[i] *= x;
            m[4 + i] *= y;
            m[8 + i] *= z;
        }
    }

    private static float determinant(float[] m) {
        return m[0] * (m[5] * m[10] - m[6] * m[9]) - m[4] * (m[1] * m[10] - m[2] * m[9]) + m[8] * (m[1] * m[6] - m[2] * m[5]);
    }

    private static float cosine(float[] m, int a, int b) {
        return (m[a] * m[b] + m[a + 1] * m[b + 1] + m[a + 2] * m[b + 2]) / (length(m, a) * length(m, b));
    }

    private static float length(float[] m, int column) {
        return (float) Math.sqrt(m[column] * m[column] + m[column + 1] * m[column + 1] + m[column + 2] * m[column + 2]);
    }

    private static void normalize(float[] m, int column) {
        float length = length(m, column);
        for (int i = 0; i < 3; i++) m[column + i] /= length;
    }
}
