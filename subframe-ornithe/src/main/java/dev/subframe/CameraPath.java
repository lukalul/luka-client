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
 * A replay's camera path: keyframes (a moment on the recording's tick clock, a camera eye position and look) that the
 * free camera follows when the path is switched on, along a Catmull-Rom curve through the positions and the look (the
 * yaw unwrapped, so it turns the short way round). Before the first keyframe the camera holds the first one, after the
 * last the last one. Kept beside the recording as {@code <name>.sfr.path.json}, so a seek, a later viewing and a
 * render use it.
 *
 * <p>Times are game ticks (whole and partial) as {@link Recording#gameTimeAt} gives them; the viewer's own clock is in
 * nanoseconds and is turned into ticks through the recorded frames.
 */
public final class CameraPath {
    /** One keyframe: {@code t} in ticks on the recording's clock, the eye position and the look. */
    static final class Key {
        final double t, x, y, z;
        final float yaw, pitch;
        /** The view angle in degrees; 0: the one from the game's options. */
        final float fov;
        /** The recorded entity (its number) the camera keeps looking at; -1: none. */
        final int aim;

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
        return new File(recording.getPath() + ".path.json");
    }

    int size() {
        return keys.size();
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

    /** A keyframe from the file, or null when a field is missing or not a number. */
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
        StringBuilder b = new StringBuilder("{\n  \"keys\": [");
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

    /** Adds a keyframe; one less than half a tick from it is replaced. */
    void add(Key k) {
        for (int i = keys.size() - 1; i >= 0; i--) {
            if (Math.abs(keys.get(i).t - k.t) < 0.5) {
                keys.remove(i);
            }
        }
        keys.add(k);
        Collections.sort(keys, BY_TIME);
    }

    /** The index of the keyframe nearest to {@code t}, if it is within {@code within} ticks; else -1. */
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
     * The camera at {@code t} ticks: {x, y, z, yaw, pitch, view angle (0: the game's)}, held at the first and last keyframes outside them. Null
     * with fewer than two keyframes.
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
        double pitch = catmull(ka.pitch, kb.pitch, kc.pitch, kd.pitch, s);
        return new double[] {
                catmull(ka.x, kb.x, kc.x, kd.x, s),
                catmull(ka.y, kb.y, kc.y, kd.y, s),
                catmull(ka.z, kb.z, kc.z, kd.z, s),
                catmull(yaws[a], yaws[b], yaws[c], yaws[d], s),
                Math.max(-90.0, Math.min(90.0, pitch)),
                angle(kb, kc, s)};
    }

    /** The view angle between two keyframes, easing in and out; one without its own counts as the game's. */
    private static double angle(Key a, Key b, double s) {
        if (a.fov <= 0 && b.fov <= 0) {
            return 0;
        }
        double game = Minecraft.getMinecraft().gameSettings.fovSetting;
        double from = a.fov > 0 ? a.fov : game, to = b.fov > 0 ? b.fov : game;
        return from + (to - from) * s * s * (3 - 2 * s);
    }

    /**
     * {@link #at} with the look turned to the entity a keyframe keeps in view: fully between two keyframes that name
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

    /**
     * While the viewer's controls show and the camera is not following the path: the curve in yellow, each keyframe a
     * small white box with a blue line a block along its look, over everything. Never in a render. Called just
     * before the hand is drawn, with the world's projection and the camera's turn in place.
     */
    public static void drawInWorld(float partialTicks) {
        try {
            draw(partialTicks);
        } catch (Throwable t) {
            SubFrameMod.problem("camera path drawing", t);
        }
    }

    private static void draw(float partialTicks) {
        Replay r = Replay.active;
        if (r == null || !r.isWatching() || r.followsPath() || !ReplayControls.shown(r)) {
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
            GlStateManager.disableBlend();
            GlStateManager.disableAlpha();
            GlStateManager.disableFog();
            GL11.glLineWidth(2.0F);
            if (p.keys.size() >= 2) {
                double a = p.keys.get(0).t, b = p.keys.get(p.keys.size() - 1).t;
                int steps = (int) Math.max(8, Math.min(2000, Math.ceil((b - a) * 2)));
                GL11.glColor4f(1.0F, 0.85F, 0.2F, 1.0F);
                GL11.glBegin(GL11.GL_LINE_STRIP);
                for (int i = 0; i <= steps; i++) {
                    double[] c = p.at(a + (b - a) * i / steps);
                    if (c != null) {
                        GL11.glVertex3f((float) (c[0] - ox), (float) (c[1] - oy), (float) (c[2] - oz));
                    }
                }
                GL11.glEnd();
            }
            for (Key k : p.keys) {
                float cx = (float) (k.x - ox), cy = (float) (k.y - oy), cz = (float) (k.z - oz);
                GL11.glColor4f(1.0F, 1.0F, 1.0F, 1.0F);
                box(cx - 0.15F, cy - 0.15F, cz - 0.15F, cx + 0.15F, cy + 0.15F, cz + 0.15F);
                double yaw = Math.toRadians(k.yaw), pitch = Math.toRadians(k.pitch);
                GL11.glColor4f(0.3F, 0.6F, 1.0F, 1.0F);
                GL11.glBegin(GL11.GL_LINES);
                GL11.glVertex3f(cx, cy, cz);
                GL11.glVertex3f((float) (cx - Math.sin(yaw) * Math.cos(pitch)), (float) (cy - Math.sin(pitch)),
                        (float) (cz + Math.cos(yaw) * Math.cos(pitch)));
                GL11.glEnd();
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

    /** The twelve edges of a box. */
    private static void box(float x0, float y0, float z0, float x1, float y1, float z1) {
        GL11.glBegin(GL11.GL_LINES);
        float[][] c = {{x0, y0, z0}, {x1, y0, z0}, {x1, y0, z1}, {x0, y0, z1}, {x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}};
        int[] edges = {0, 1, 1, 2, 2, 3, 3, 0, 4, 5, 5, 6, 6, 7, 7, 4, 0, 4, 1, 5, 2, 6, 3, 7};
        for (int e : edges) {
            GL11.glVertex3f(c[e][0], c[e][1], c[e][2]);
        }
        GL11.glEnd();
    }
}
