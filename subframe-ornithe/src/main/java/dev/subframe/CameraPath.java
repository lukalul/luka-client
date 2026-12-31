package dev.subframe;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.entity.Entity;
import org.lwjgl.opengl.GL11;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * A replay's camera points: each a moment on the recording's tick clock, a camera eye position and a look. The free
 * camera moves through them when the path is switched on, along a Catmull-Rom curve through the positions and the look
 * (the yaw unwrapped, so it turns the short way round), or straight from one to the next. Before the first point the
 * camera holds the first one, after the last the last one. Kept beside the recording as its other files ({@link SideFiles}), so a seek, a later viewing and a
 * render use it.
 *
 * <p>Times are game ticks (whole and partial) as {@link Recording#gameTimeAt} gives them; the viewer's own clock is in
 * nanoseconds and is turned into ticks through the recorded frames.
 */
public final class CameraPath {
    /** One camera point: {@code t} in ticks on the recording's clock, the eye position and the look. */
    static final class Key {
        final double t, x, y, z;
        final float yaw, pitch;
        /** The view angle in degrees; 0: the one from the game's options. */
        final float fov;
        /** The recorded entity (its number) the camera keeps looking at; -1: none. */
        final int aim;

        /** The same view at another moment. */
        Key at(double time) {
            return new Key(time, x, y, z, yaw, pitch, fov, aim);
        }

        Key(double t, double x, double y, double z, float yaw, float pitch, float fov, int aim) {
            this.fov = fov;
            this.aim = aim;
            this.t = t;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
            this.pitch = pitch;
        }
    }

    private static final Comparator<Key> BY_TIME = new Comparator<Key>() {
        @Override
        public int compare(Key a, Key b) {
            return Double.compare(a.t, b.t);
        }
    };

    /** In time order. */
    final List<Key> keys = new ArrayList<Key>();

    static File file(File recording) {
        return SideFiles.file(recording, "path.json");
    }

    /** Straight from point to point instead of along a curve. */
    boolean straight;
    /** Whether a video's camera moves along the points; off: the video shows what the player saw. */
    boolean used = true;
    /** The point that is picked in the viewer, or null. */
    Key picked;

    int size() {
        return keys.size();
    }

    // ---- changing it, with a way back ----

    private static final class State {
        final List<Key> keys;
        final boolean straight;

        State(CameraPath p) {
            keys = new ArrayList<Key>(p.keys);
            straight = p.straight;
        }
    }

    private final List<State> undo = new ArrayList<State>(), redo = new ArrayList<State>();

    /** Before a change: how it was goes on the undo list. */
    void remember() {
        undo.add(new State(this));
        if (undo.size() > 100) {
            undo.remove(0);
        }
        redo.clear();
    }

    boolean canUndo() {
        return !undo.isEmpty();
    }

    boolean canRedo() {
        return !redo.isEmpty();
    }

    /** Takes back the last change ({@code again}: makes it once more); false when there is none. */
    boolean undo(boolean again) {
        List<State> from = again ? redo : undo, to = again ? undo : redo;
        if (from.isEmpty()) {
            return false;
        }
        to.add(new State(this));
        State was = from.remove(from.size() - 1);
        keys.clear();
        keys.addAll(was.keys);
        straight = was.straight;
        if (!keys.contains(picked)) {
            picked = null;
        }
        return true;
    }

    /** Puts {@code now} in the place of a point. */
    void put(Key old, Key now) {
        keys.remove(old);
        keys.add(now);
        Collections.sort(keys, BY_TIME);
        if (picked == old) {
            picked = now;
        }
    }

    /** The recording's path (empty when it has none or the file cannot be read). */
    static CameraPath load(File recording) {
        CameraPath p = new CameraPath();
        File f = recording == null ? null : file(recording);
        if (f == null || !f.isFile()) {
            return p;
        }
        try {
            Reader in = new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8);
            try {
                JsonElement root = new JsonParser().parse(in);
                JsonElement list = root.isJsonObject() ? root.getAsJsonObject().get("keys") : null;
                if (root.isJsonObject()) {
                    p.straight = flag(root.getAsJsonObject(), "straight", false);
                    p.used = flag(root.getAsJsonObject(), "used", true);
                }
                if (list != null && list.isJsonArray()) {
                    JsonArray a = list.getAsJsonArray();
                    for (int i = 0; i < a.size(); i++) {
                        Key k = read(a.get(i));
                        if (k != null) {
                            p.keys.add(k);
                        }
                    }
                }
            } finally {
                in.close();
            }
        } catch (Throwable e) {
            SubFrameMod.LOG.warn("Could not read the camera path " + f.getName() + ": " + e);
            p.keys.clear();
        }
        Collections.sort(p.keys, BY_TIME);
        return p;
    }

    /** A camera point from the file, or null when a field is missing or not a number. */
    private static Key read(JsonElement e) {
        if (e == null || !e.isJsonObject()) {
            return null;
        }
        JsonObject o = e.getAsJsonObject();
        double[] v = new double[6];
        String[] names = {"t", "x", "y", "z", "yaw", "pitch"};
        for (int i = 0; i < names.length; i++) {
            JsonElement f = o.get(names[i]);
            if (f == null || !f.isJsonPrimitive() || !f.getAsJsonPrimitive().isNumber()) {
                return null;
            }
            v[i] = f.getAsDouble();
            if (Double.isNaN(v[i]) || Double.isInfinite(v[i])) {
                return null;
            }
        }
        double fov = optional(o, "fov", 0), aim = optional(o, "aim", -1);
        return new Key(v[0], v[1], v[2], v[3], (float) v[4], (float) v[5],
                fov >= 5 && fov <= 130 ? (float) fov : 0, aim >= 0 && aim <= Integer.MAX_VALUE ? (int) aim : -1);
    }

    private static boolean flag(JsonObject o, String name, boolean other) {
        JsonElement f = o.get(name);
        return f != null && f.isJsonPrimitive() && f.getAsJsonPrimitive().isBoolean() ? f.getAsBoolean() : other;
    }

    private static double optional(JsonObject o, String name, double other) {
        JsonElement f = o.get(name);
        return f != null && f.isJsonPrimitive() && f.getAsJsonPrimitive().isNumber() ? f.getAsDouble() : other;
    }

    /** Writes the path beside the recording; an empty path removes the file. */
    void save(File recording) {
        if (recording == null) {
            return;
        }
        File f = file(recording);
        if (keys.isEmpty()) {
            if (f.exists() && !f.delete()) {
                SubFrameMod.LOG.warn("Could not remove the camera path " + f.getName());
            }
            return;
        }
        StringBuilder b = new StringBuilder("{\n");
        if (straight) {
            b.append("  \"straight\": true,\n");
        }
        if (!used) {
            b.append("  \"used\": false,\n");
        }
        b.append("  \"keys\": [");
        for (int i = 0; i < keys.size(); i++) {
            Key k = keys.get(i);
            b.append(i == 0 ? "\n" : ",\n");
            b.append("    {\n");
            b.append("      \"t\": ").append(number(k.t)).append(",\n");
            b.append("      \"x\": ").append(number(k.x)).append(",\n");
            b.append("      \"y\": ").append(number(k.y)).append(",\n");
            b.append("      \"z\": ").append(number(k.z)).append(",\n");
            b.append("      \"yaw\": ").append(number(k.yaw)).append(",\n");
            b.append("      \"pitch\": ").append(number(k.pitch));
            if (k.fov > 0) {
                b.append(",\n      \"fov\": ").append(number(k.fov));
            }
            if (k.aim >= 0) {
                b.append(",\n      \"aim\": ").append(k.aim);
            }
            b.append("\n");
            b.append("    }");
        }
        b.append("\n  ]\n}");
        f.getParentFile().mkdirs();
        File tmp = new File(f.getPath() + ".tmp");
        try {
            Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8);
            try {
                w.write(b.toString());
            } finally {
                w.close();
            }
            if (f.exists() && !f.delete() || !tmp.renameTo(f)) {
                throw new java.io.IOException("could not replace " + f.getName());
            }
        } catch (Exception e) {
            tmp.delete();
            SubFrameMod.LOG.warn("Camera path not saved to " + f.getName() + ": " + e);
        }
    }

    /** A JSON number: the shortest form that reads back the same, never an exponent. */
    private static String number(double v) {
        String s = Double.toString(v);
        return s.indexOf('E') < 0 ? s : new java.math.BigDecimal(s).toPlainString();
    }

    /** The same for a float (the look), as short as the float itself. */
    private static String number(float v) {
        String s = Float.toString(v);
        return s.indexOf('E') < 0 ? s : new java.math.BigDecimal(s).toPlainString();
    }

    /** Adds a camera point; one less than half a tick from it is replaced. */
    void add(Key k) {
        for (int i = keys.size() - 1; i >= 0; i--) {
            if (Math.abs(keys.get(i).t - k.t) < 0.5) {
                keys.remove(i);
            }
        }
        keys.add(k);
        Collections.sort(keys, BY_TIME);
    }

    /** The index of the point nearest to {@code t}, if it is within {@code within} ticks; else -1. */
    int nearest(double t, double within) {
        int best = -1;
        double bestD = Double.MAX_VALUE;
        for (int i = 0; i < keys.size(); i++) {
            double d = Math.abs(keys.get(i).t - t);
            if (d <= within && d < bestD) {
                best = i;
                bestD = d;
            }
        }
        return best;
    }

    private static double catmull(double p0, double p1, double p2, double p3, double s) {
        double s2 = s * s, s3 = s2 * s;
        return 0.5 * (2 * p1 + (p2 - p0) * s + (2 * p0 - 5 * p1 + 4 * p2 - p3) * s2 + (3 * p1 - p0 - 3 * p2 + p3) * s3);
    }

    /**
     * The camera at {@code t} ticks: {x, y, z, yaw, pitch, view angle (0: the game's)}, held at the first and last points outside them. Null
     * with fewer than two points.
     */
    double[] at(double t) {
        int n = keys.size();
        if (n < 2) {
            return null;
        }
        Key first = keys.get(0), last = keys.get(n - 1);
        if (t <= first.t) {
            return new double[] {first.x, first.y, first.z, first.yaw, first.pitch, first.fov};
        }
        if (t >= last.t) {
            return new double[] {last.x, last.y, last.z, last.yaw, last.pitch, last.fov};
        }
        int i = -1;
        for (int j = 0; j + 1 < n; j++) {
            if (t >= keys.get(j).t && t < keys.get(j + 1).t) {
                i = j;
                break;
            }
        }
        if (i < 0) {
            return null;
        }
        // the yaw unwrapped along the keys: each within 180 degrees of the one before
        double[] yaws = new double[n];
        for (int j = 0; j < n; j++) {
            double yaw = keys.get(j).yaw;
            if (j == 0) {
                yaws[j] = yaw;
            } else {
                double d = ((yaw - yaws[j - 1]) % 360.0 + 360.0) % 360.0;
                yaws[j] = yaws[j - 1] + (d > 180.0 ? d - 360.0 : d);
            }
        }
        int a = Math.max(0, i - 1), b = i, c = i + 1, d = Math.min(n - 1, i + 2);
        Key ka = keys.get(a), kb = keys.get(b), kc = keys.get(c), kd = keys.get(d);
        double s = (t - kb.t) / (kc.t - kb.t);
        if (straight) {
            return new double[] {kb.x + (kc.x - kb.x) * s, kb.y + (kc.y - kb.y) * s, kb.z + (kc.z - kb.z) * s,
                    yaws[b] + (yaws[c] - yaws[b]) * s, kb.pitch + (kc.pitch - kb.pitch) * s, angle(kb, kc, s)};
        }
        double pitch = catmull(ka.pitch, kb.pitch, kc.pitch, kd.pitch, s);
        return new double[] {
                catmull(ka.x, kb.x, kc.x, kd.x, s),
                catmull(ka.y, kb.y, kc.y, kd.y, s),
                catmull(ka.z, kb.z, kc.z, kd.z, s),
                catmull(yaws[a], yaws[b], yaws[c], yaws[d], s),
                Math.max(-90.0, Math.min(90.0, pitch)),
                angle(kb, kc, s)};
    }

    /** The view angle between two points, easing in and out; one without its own counts as the game's. */
    private static double angle(Key a, Key b, double s) {
        if (a.fov <= 0 && b.fov <= 0) {
            return 0;
        }
        double game = Minecraft.getMinecraft().gameSettings.fovSetting;
        double from = a.fov > 0 ? a.fov : game, to = b.fov > 0 ? b.fov : game;
        return from + (to - from) * s * s * (3 - 2 * s);
    }

    /**
     * {@link #at} with the look turned to the entity a point keeps in view: fully between two points that name
     * the same one, else turning from the one's look to the other's.
     */
    double[] view(double t, float partial) {
        double[] c = at(t);
        if (c == null) {
            return null;
        }
        int i = 0;
        while (i + 1 < keys.size() && t >= keys.get(i + 1).t) {
            i++;
        }
        Key a = keys.get(i), b = t < a.t || i + 1 >= keys.size() ? a : keys.get(i + 1);
        if (a.aim < 0 && b.aim < 0) {
            return c;
        }
        double[] from = Freecam.lookAt(a.aim, c[0], c[1], c[2], partial);
        double[] to = a.aim == b.aim ? from : Freecam.lookAt(b.aim, c[0], c[1], c[2], partial);
        if (from == null) {
            from = new double[] {c[3], c[4]};
        }
        if (to == null) {
            to = new double[] {c[3], c[4]};
        }
        double s = a == b ? 0 : Math.max(0, Math.min(1, (t - a.t) / (b.t - a.t)));
        s = s * s * (3 - 2 * s);
        double turn = ((to[0] - from[0]) % 360.0 + 540.0) % 360.0 - 180.0;
        c[3] = from[0] + turn * s;
        c[4] = from[1] + (to[1] - from[1]) * s;
        return c;
    }

    // ---- drawn in the world ----

    /** Where each point is in the window (x, y pairs in pixels from the top left), NaN for one behind the camera; for the numbers. */
    static float[] spots = {};
    private static final java.nio.FloatBuffer VIEW = org.lwjgl.BufferUtils.createFloatBuffer(16), SHAPE = org.lwjgl.BufferUtils.createFloatBuffer(16);

    /**
     * While the viewer's controls show and the camera is not moving along the path: the way it takes as a line and a
     * small camera at each point, over everything. Never in a video. Called just before the hand is drawn, with the
     * world's projection and the camera's turn in place.
     */
    public static void drawInWorld(float partialTicks) {
        try {
            spots = NONE;
            draw(partialTicks);
        } catch (Throwable t) {
            SubFrameMod.problem("camera path drawing", t);
        }
    }

    private static final float[] NONE = {};

    /** Notes where the points are in the window, from the matrices the world is drawn with. */
    private static void locate(List<Key> keys, double ox, double oy, double oz, float eye) {
        VIEW.clear();
        SHAPE.clear();
        GL11.glGetFloat(GL11.GL_MODELVIEW_MATRIX, VIEW);
        GL11.glGetFloat(GL11.GL_PROJECTION_MATRIX, SHAPE);
        Minecraft mc = Minecraft.getMinecraft();
        float[] out = new float[keys.size() * 2];
        for (int i = 0; i < keys.size(); i++) {
            Key k = keys.get(i);
            float[] p = {(float) (k.x - ox), (float) (k.y - oy), (float) (k.z - oz), 1};
            p = times(SHAPE, times(VIEW, p));
            // not the one the camera is in, nor one behind it
            boolean front = p[3] > 0.05f && Math.abs(k.x - ox) + Math.abs(k.y - oy - eye) + Math.abs(k.z - oz) >= 0.3;
            out[i * 2] = front ? (p[0] / p[3] + 1) / 2 * mc.displayWidth : Float.NaN;
            out[i * 2 + 1] = front ? (1 - p[1] / p[3]) / 2 * mc.displayHeight : Float.NaN;
        }
        spots = out;
    }

    private static float[] times(java.nio.FloatBuffer m, float[] v) {
        float[] out = new float[4];
        for (int r = 0; r < 4; r++) {
            out[r] = m.get(r) * v[0] + m.get(4 + r) * v[1] + m.get(8 + r) * v[2] + m.get(12 + r) * v[3];
        }
        return out;
    }

    private static void draw(float partialTicks) {
        Replay r = Replay.active;
        if (r == null || !r.isWatching() || r.followsPath() || !ReplayControls.showsWay(r)) {
            return;
        }
        CameraPath p = r.cameraPath();
        if (p.keys.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        Entity view = mc.getRenderViewEntity();
        if (view == null) {
            return;
        }
        double ox = view.lastTickPosX + (view.posX - view.lastTickPosX) * partialTicks;
        double oy = view.lastTickPosY + (view.posY - view.lastTickPosY) * partialTicks;
        double oz = view.lastTickPosZ + (view.posZ - view.lastTickPosZ) * partialTicks;
        locate(p.keys, ox, oy, oz, view.getEyeHeight());

        // what is switched off here is put back as it was (left off, what is drawn after comes out untextured)
        boolean depthWas = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean cullWas = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean blendWas = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean alphaWas = GL11.glIsEnabled(GL11.GL_ALPHA_TEST);
        boolean lightingWas = GL11.glIsEnabled(GL11.GL_LIGHTING);
        boolean fogWas = GL11.glIsEnabled(GL11.GL_FOG);
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        boolean lightmapWas = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
        GlStateManager.disableTexture2D();
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
        boolean textureWas = GL11.glIsEnabled(GL11.GL_TEXTURE_2D);
        GlStateManager.pushMatrix();
        try {
            GlStateManager.disableTexture2D();
            GlStateManager.depthMask(false);
            GlStateManager.disableDepth();
            GlStateManager.disableLighting();
            GlStateManager.disableCull();
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
            GlStateManager.disableAlpha();
            GlStateManager.disableFog();
            // a dark line under each coloured one, so they show against any sky
            int under = Ui.light ? 0xB0FFFFFF : 0x90000000;
            if (p.keys.size() >= 2) {
                double a = p.keys.get(0).t, b = p.keys.get(p.keys.size() - 1).t;
                int steps = (int) Math.max(8, Math.min(1000, Math.ceil(b - a)));
                float[] way = new float[(steps + 1) * 3];
                for (int i = 0; i <= steps; i++) {
                    double[] c = p.at(a + (b - a) * i / steps);
                    way[i * 3] = (float) (c[0] - ox);
                    way[i * 3 + 1] = (float) (c[1] - oy);
                    way[i * 3 + 2] = (float) (c[2] - oz);
                }
                lines(GL11.GL_LINE_STRIP, way, 5, under);
                lines(GL11.GL_LINE_STRIP, way, 2, Ui.ink());
            }
            for (Key k : p.keys) {
                // the camera itself is in the point it was just put at: it would be drawn around the eye
                if (Math.abs(k.x - ox) + Math.abs(k.y - oy - view.getEyeHeight()) + Math.abs(k.z - oz) < 0.3) {
                    continue;
                }
                float[] shape = camera((float) (k.x - ox), (float) (k.y - oy), (float) (k.z - oz), k.yaw, k.pitch, k == p.picked ? 0.8F : 0.6F);
                lines(GL11.GL_LINES, shape, k == p.picked ? 6 : 5, under);
                lines(GL11.GL_LINES, shape, k == p.picked ? 3 : 2, k == p.picked ? 0xFF000000 | Ui.text : Ui.ink());
            }
        } finally {
            GL11.glLineWidth(1.0F);
            GlStateManager.popMatrix();
            GlStateManager.depthMask(true);
            if (depthWas) {
                GlStateManager.enableDepth();
            }
            if (cullWas) {
                GlStateManager.enableCull();
            }
            if (blendWas) {
                GlStateManager.enableBlend();
            }
            if (alphaWas) {
                GlStateManager.enableAlpha();
            }
            if (lightingWas) {
                GlStateManager.enableLighting();
            }
            if (fogWas) {
                GlStateManager.enableFog();
            }
            if (textureWas) {
                GlStateManager.enableTexture2D();
            }
            GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
            if (lightmapWas) {
                GlStateManager.enableTexture2D();
            }
            GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
            // the colour changed behind GlStateManager's back
            GlStateManager.color(0, 0, 0, 0);
            GlStateManager.color(1, 1, 1, 1);
        }
    }

    private static void lines(int mode, float[] p, float width, int argb) {
        GL11.glLineWidth(width);
        GL11.glColor4f((argb >> 16 & 255) / 255F, (argb >> 8 & 255) / 255F, (argb & 255) / 255F, (argb >>> 24) / 255F);
        GL11.glBegin(mode);
        for (int i = 0; i < p.length; i += 3) {
            GL11.glVertex3f(p[i], p[i + 1], p[i + 2]);
        }
        GL11.glEnd();
    }

    /** What a camera there sees, as lines: from the eye to the corners of its picture, with a mark on top. */
    private static float[] camera(float x, float y, float z, float yawDeg, float pitchDeg, float size) {
        double yaw = Math.toRadians(yawDeg), pitch = Math.toRadians(pitchDeg);
        double[] f = {-Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch)};
        double[] s = {-Math.cos(yaw), 0, -Math.sin(yaw)};
        double[] u = {s[1] * f[2] - s[2] * f[1], s[2] * f[0] - s[0] * f[2], s[0] * f[1] - s[1] * f[0]};
        // across, up: four corners, then the mark's three
        float[][] at = {{-0.55F, -0.31F}, {0.55F, -0.31F}, {0.55F, 0.31F}, {-0.55F, 0.31F}, {-0.16F, 0.36F}, {0.16F, 0.36F}, {0, 0.52F}};
        float[][] c = new float[8][];
        for (int i = 0; i < at.length; i++) {
            c[i] = new float[] {
                    (float) (x + (f[0] * 0.8 + s[0] * at[i][0] + u[0] * at[i][1]) * size),
                    (float) (y + (f[1] * 0.8 + s[1] * at[i][0] + u[1] * at[i][1]) * size),
                    (float) (z + (f[2] * 0.8 + s[2] * at[i][0] + u[2] * at[i][1]) * size)};
        }
        c[7] = new float[] {x, y, z};
        int[] edges = {0, 1, 1, 2, 2, 3, 3, 0, 7, 0, 7, 1, 7, 2, 7, 3, 4, 5, 5, 6, 6, 4};
        float[] out = new float[edges.length * 3];
        for (int i = 0; i < edges.length; i++) {
            System.arraycopy(c[edges[i]], 0, out, i * 3, 3);
        }
        return out;
    }
}
