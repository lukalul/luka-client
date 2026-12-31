package dev.customsky;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Random;
import net.minecraft.block.material.Material;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.potion.Potion;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/**
 * A moving sky made by a shader: nebula, aurora, galaxy or two plain colours. Working one out for every pixel of every frame costs
 * milliseconds, so it is painted ahead of time instead, onto the six sides of a box, one small tile after the other. Three
 * boxes take turns: the frame blends from the one before to the one after, while the third is painted for the next step.
 * A frame then costs three texture reads, whatever the painting costs: the two pictures, and a map that says which star is
 * near, so only the few pixels at a star do more.
 *
 * <p>Set through system properties, read five times a second, so the settings screen needs no link to this mod:
 * {@code luka.skyShader} (off, nebula, aurora, galaxy, gradient, mine, picture), {@code .color} (hex, auto, or pack: the main colour of the
 * resource pack's sky), {@code .second} (hex, or auto), {@code .ground} (hex, laid under everything), {@code .cycle} (true: the
 * colours wander), {@code .speed}, {@code .size}, {@code .brightness}, {@code .strength}, {@code .stars} and {@code .turn}
 * (percent), {@code .starColor} (hex), {@code .when} (always, night, day), {@code .pack} (replace, mix, keep: what happens to a
 * sky the resource pack brings), {@code .end}, {@code .sun} and {@code .fog} (true, false). For mine {@code .mine}: eight
 * colours (hex) and eight percentages, in the order of the uniforms in sky_paint.frag. For picture {@code .picture} (the
 * file) and {@code .fit} (auto, around, box, drawing).
 */
public final class ShaderSky {
    private static final Logger LOG = LogManager.getLogger("CustomSky");
    private static final String[] LOOKS = {"nebula", "aurora", "galaxy", "gradient", "mine", "picture"};
    private static final int[] TONES = {0x7A4DFF, 0x33FF99, 0x7A4DFF, 0xFF9458, 0x7A4DFF, 0x7A4DFF};
    /** The second colour when none is chosen; -1: hues beside the first, worked out by the shader. */
    private static final int[] SECONDS = {-1, -1, -1, 0x232A6B, -1, -1};
    /** Seconds between two paintings: an aurora moves fast, a galaxy hardly at all. */
    private static final double[] STEP = {2.0, 0.7, 4.0, 2.0, 2.0, 1.2};
    /** How far the picture's own time moves in a second at 100 % speed. */
    private static final double[] PACE = {0.020, 0.10, 0.012, 0.020, 0.020, 0.0};
    /** Pixels along one side of the box, and of a tile. The outer {@link #RIM} pixels repeat the neighbouring side. */
    private static final int SIDE = 768, TILE = 128, RIM = 2, TILES = 6 * (SIDE / TILE) * (SIDE / TILE);
    /** A new look is painted this fast, then fades in. */
    private static final double FIRST = 0.35, FADE = 0.8;
    private static final long READ_NANOS = 200_000_000L, IDLE_NANOS = 5_000_000_000L;

    private static boolean broken;
    private static int paint, show;
    private static int uCorner, uAcross, uDown, uTone, uSecond, uOwn, uGround, uTime, uScale, uLook;
    private static int uMineA, uMineB, uPicture, uHow;
    private static final String[] MINE_COLOURS = {"mineTop", "mineLow", "mineCloud", "mineShade", "mineLights", "mineTips", "mineBand", "mineGlow"};
    private static final int[] MINE_PLACES = new int[8];
    private static int uBefore, uAfter, uBlend, uStrength, uClock, uPixel, uStars, uBright, uStarLight, uMixing;
    private static final int[] TEXTURES = new int[3], TARGETS = new int[3];

    /** Pixels of the star map along one side of the box. */
    private static final int STARS = 384;
    private static int starMap;
    private static boolean crowded;

    private static int look = -1, wantedLook = -1;
    private static int tone = 0x7A4DFF, wantedTone = tone, second = -1, wantedSecond = -1, ground, wantedGround;
    private static int starColour = 0xFFFFFF;
    /** The player's own sky: eight colours, then eight percentages; as it was sent, as wanted and as painted. */
    private static String mineText = "";
    private static int[] wantedMine = new int[16], mine = wantedMine;
    private static final float[] MINE = new float[24];
    private static SkyPicture wantedPicture, picture;
    private static int pictureTexture;
    private static float brightness = 1.0F, cover = 1.0F, starLight = 1.0F;
    /** Degrees a second, and how far it has turned. */
    private static double turnSpeed, turned;
    /** The colours wander: a full round takes {@link #ROUND} seconds. */
    private static boolean cycle, end = true, sun = true, fog = true, dayOnly;
    private static final double ROUND = 90.0;
    private static final int REPLACE = 0, MIX = 1, KEEP = 2;
    private static int pack = REPLACE;
    private static double speed = 1.0, size = 1.0, wantedSize = 1.0;
    private static boolean nightOnly;
    private static long lastRead, lastFrame, lastWanted;

    /** Which boxes are shown (-1: none yet) and which is being painted. */
    private static int before = -1, after = -1, work;
    private static int tilesDone;
    private static double pictureTime, workTime, sinceStep, clock;
    /** The first painting after a change is made in a hurry. */
    private static boolean hurry;
    private static float fade, strength;

    private ShaderSky() {
    }

    /** How much of the game's own sky is covered this frame: 0 for no shader sky, 1 for all of it. */
    public static float strength() {
        return strength;
    }

    /** True when a pack's sky shows through: the shader sky is laid over it as light. */
    static boolean mixes() {
        return pack == MIX && CustomSky.packSky();
    }

    /** Whether the sun and moon are left out. */
    static boolean hidesSun() {
        return !sun && strength > 0.0F;
    }

    private static final float[] FOG = new float[3];

    /** The game's fog colour moved towards the sky's near the horizon, so far hills do not end in a pale band; null for no change. */
    public static float[] fog(float red, float green, float blue) {
        if (!fog || strength <= 0.0F || after < 0) return null;
        float part = 0.9F * strength * (mixes() ? 0.4F : 1.0F);
        for (int i = 0; i < 3; i++) {
            float under = shown(ground >> 16 - 8 * i);
            float light = look == 5 ? exposed(picture.level[i]) : look == 4 ? exposed(mineLevel(i)) : under + (look == 3 ? exposed((float) Math.sqrt(LIT[i])) : (0.6F * LIT[i] + 0.4F * LIT[3 + i]) * HAZE[look]);
            float sky = Math.min(1.0F, brightness * (1.0F - (float) Math.exp(-1.7 * light)));
            float own = i == 0 ? red : i == 1 ? green : blue;
            FOG[i] = own + (sky - own) * part;
        }
        return FOG;
    }

    /** How much of its colour a look shows near the horizon, on average. */
    private static final float[] HAZE = {0.22F, 0.05F, 0.10F, 0.0F, 0.0F, 0.0F};

    /** The horizon of the player's own sky: its low colour with the glow over it. */
    private static float mineLevel(int i) {
        return 1.0F - (1.0F - MINE[3 + i]) * (1.0F - MINE[21 + i] * mine[15] / 100.0F);
    }

    /** Whether {@link #lastFrame} is a time in a recording. */
    private static boolean inReplay;

    /** Once a frame, before the world is drawn: reads the settings, works out the strength and paints some tiles. */
    public static void frame(float partialTicks) {
        long now = System.nanoTime();
        if (now - lastRead >= READ_NANOS) {
            lastRead = now;
            read();
        }
        // in a replay the sky moves with the recording: a video drawn slower or faster than it plays kept its own time
        Object replay = System.getProperties().get("luka.replay.nanos");
        long at = replay instanceof Long ? (Long) replay : now;
        double seconds = inReplay != replay instanceof Long ? 0.0 : Math.max(0.0, Math.min(0.25, (at - lastFrame) / 1.0E9));
        inReplay = replay instanceof Long;
        lastFrame = at;
        float wanted = wantedLook < 0 || broken ? 0.0F : wanted(partialTicks);
        if (wanted <= 0.0F) {
            strength = 0.0F;
            if (after >= 0 && now - lastWanted > IDLE_NANOS) release();
            return;
        }
        lastWanted = now;
        try {
            step(seconds);
        } catch (Throwable error) {
            broken = true;
            strength = 0.0F;
            LOG.warn("The shader sky is off: {}", error.toString());
            return;
        }
        fade = after < 0 ? 0.0F : (float) Math.min(1.0, fade + seconds / FADE);
        strength = cover * wanted * fade * fade * (3.0F - 2.0F * fade);
        turned = (turned + seconds * turnSpeed) % 360.0;
    }

    private static void read() {
        String name = System.getProperty("luka.skyShader", "off");
        wantedLook = -1;
        for (int i = 0; i < LOOKS.length; i++) if (LOOKS[i].equals(name)) wantedLook = i;
        if (wantedLook == 5) {
            wantedPicture = SkyPicture.get(System.getProperty("luka.skyShader.picture", ""), System.getProperty("luka.skyShader.fit", "auto"));
            if (wantedPicture == null) wantedLook = -1;
        }
        if (wantedLook < 0) return;
        String text = System.getProperty("luka.skyShader.mine", "");
        if (wantedLook == 4 && !text.equals(mineText)) {
            mineText = text;
            wantedMine = numbers(text);
        }
        int[] pair = "pack".equals(System.getProperty("luka.skyShader.color")) ? CustomSky.packColours() : null;
        if (pair != null) {
            wantedTone = pair[0];
            // a sky of one colour gets a paler shade of it, not a colour the pack does not have
            wantedSecond = pair[1] < 0 ? (wantedTone >> 1 & 0x7F7F7F) + 0x7F7F7F : pair[1];
        } else {
            wantedTone = colour("color", TONES[wantedLook]);
            // a chosen first colour brings its own neighbours, unless there is a second one too
            wantedSecond = colour("second", wantedTone == TONES[wantedLook] ? SECONDS[wantedLook] : look3(wantedTone));
        }
        wantedGround = wantedLook >= 4 ? 0 : colour("ground", 0);
        starColour = colour("starColor", 0xFFFFFF);
        speed = percent("speed", 100, 0, 400);
        wantedSize = percent("size", 100, 50, 200);
        brightness = (float) percent("brightness", 100, 20, 200);
        cover = (float) percent("strength", 100, 5, 100);
        starLight = (float) percent("stars", 100, 0, 300);
        turnSpeed = percent("turn", 0, 0, 100) * 2.0;
        cycle = "true".equals(System.getProperty("luka.skyShader.cycle"));
        end = !"false".equals(System.getProperty("luka.skyShader.end"));
        sun = !"false".equals(System.getProperty("luka.skyShader.sun"));
        fog = !"false".equals(System.getProperty("luka.skyShader.fog"));
        String when = System.getProperty("luka.skyShader.when", "always"), shared = System.getProperty("luka.skyShader.pack", "replace");
        nightOnly = "night".equals(when);
        dayOnly = "day".equals(when);
        pack = "mix".equals(shared) ? MIX : "keep".equals(shared) ? KEEP : REPLACE;
    }

    /** Two plain colours need a second one: a darker, cooler one than the first. */
    private static int look3(int first) {
        if (wantedLook != 3) return -1;
        int r = first >> 16 & 255, g = first >> 8 & 255, b = first & 255;
        return r * 35 / 100 << 16 | g * 35 / 100 << 8 | Math.min(255, b * 45 / 100 + 25);
    }

    private static int[] numbers(String text) {
        int[] made = new int[16];
        String[] parts = text.split(",");
        for (int i = 0; i < 16 && i < parts.length; i++) {
            try {
                made[i] = i < 8 ? Integer.parseInt(parts[i], 16) & 0xFFFFFF : Math.max(0, Math.min(100, Integer.parseInt(parts[i])));
            } catch (NumberFormatException wrong) {
                // stays black, or none of it
            }
        }
        return made;
    }

    /** Seconds between two paintings; northern lights in the player's own sky move as fast as an aurora. */
    private static double length() {
        return look == 4 && mine[12] > 0 ? STEP[1] : STEP[look];
    }

    private static int colour(String name, int usual) {
        try {
            return Integer.parseInt(System.getProperty("luka.skyShader." + name, "auto"), 16) & 0xFFFFFF;
        } catch (NumberFormatException auto) {
            return usual;
        }
    }

    private static double percent(String name, int usual, int least, int most) {
        return Math.max(least, Math.min(most, Integer.getInteger("luka.skyShader." + name, usual))) / 100.0;
    }

    /** The overworld and the End, with open eyes, above water, and without a shader pack: that one draws its own sky. */
    private static float wanted(float partialTicks) {
        Minecraft mc = Minecraft.getMinecraft();
        WorldClient world = mc.theWorld;
        Entity view = mc.getRenderViewEntity();
        if (world == null || view == null || mc.gameSettings.renderDistanceChunks < 4 || CustomSky.shaders()) return 0.0F;
        int dimension = world.provider.getDimensionId();
        if (dimension != 1 && !world.provider.isSurfaceWorld()) return 0.0F;
        if (view instanceof EntityLivingBase && ((EntityLivingBase) view).isPotionActive(Potion.blindness)) return 0.0F;
        if (ActiveRenderInfo.getBlockAtEntityViewpoint(world, view, partialTicks).getMaterial().isLiquid()) return 0.0F;
        if (dimension == 1 && !end || pack == KEEP && CustomSky.packSky()) return 0.0F;
        if (!nightOnly && !dayOnly || dimension == 1) return 1.0F;
        double sun = Math.cos(world.getCelestialAngle(partialTicks) * Math.PI * 2.0);
        double dark = Math.max(0.0, Math.min(1.0, (0.12 - sun) / 0.30));
        return (float) (nightOnly ? dark : 1.0 - dark);
    }

    private static void step(double seconds) {
        if (paint == 0) open();
        clock = (clock + seconds) % 3600.0;
        // while a colour is being dragged the running change is finished first, else the picture would stand still until the end
        if (look != wantedLook || !hurry && (tone != wantedTone || second != wantedSecond || ground != wantedGround || size != wantedSize
                || look == 4 && mine != wantedMine || look == 5 && picture != wantedPicture)) {
            // another look starts anew; another colour or size moves over from the picture on screen
            if (look != wantedLook) {
                before = after = -1;
                fade = 0.0F;
            }
            look = wantedLook;
            if (starMap == 0 || crowded != (look == 2)) scatter(look == 2);
            tone = wantedTone;
            second = wantedSecond;
            ground = wantedGround;
            size = wantedSize;
            mine = wantedMine;
            if (look == 5 && picture != wantedPicture) load(wantedPicture);
            begin(pictureTime + 0.35 * PACE[look] * speed, true);
        }
        double length = hurry ? FIRST : length();
        sinceStep += seconds;
        // one tenth is kept in reserve, so a slow frame does not hold the picture still
        int due = (int) Math.min(TILES, Math.ceil(TILES * sinceStep / (length * 0.9)));
        if (due > tilesDone) paint(due - tilesDone);
        if (tilesDone >= TILES && (sinceStep >= length || after < 0)) turn();
    }

    /** The painted box becomes the next one to blend to, and the oldest is painted over. */
    private static void turn() {
        int oldest = before;
        before = after < 0 ? work : after;
        after = work;
        pictureTime = workTime;
        if (oldest < 0 || oldest == before || oldest == after) oldest = 3 - before - after;
        if (before == after) oldest = (after + 1) % 3;
        work = oldest;
        begin(pictureTime + length() * PACE[look] * speed, false);
    }

    private static void begin(double time, boolean quickly) {
        workTime = time % 4096.0;
        tilesDone = 0;
        sinceStep = 0.0;
        double angle = cycle ? clock % ROUND / ROUND * Math.PI * 2.0 : 0.0;
        light(LIT, 0, tone, angle);
        light(LIT, 3, second < 0 ? tone : second, angle);
        if (look == 4) for (int i = 0; i < 24; i += 3) {
            light(MINE, i, mine[i / 3], angle);
            for (int k = i; k < i + 3; k++) MINE[k] = (float) Math.min(1.0, Math.sqrt(MINE[k]));
        }
        hurry = quickly;
        if (quickly && after >= 0) {
            // the change blends from what is on screen, so nothing jumps
            before = after;
            work = (after + 1) % 3;
        }
    }

    // ---- painting ----

    /** The two colours of the box being painted, as light. */
    private static final float[] LIT = new float[6];

    /** Works a colour out as light, moved round the colour circle by {@code angle}. */
    private static void light(float[] into, int place, int rgb, double angle) {
        double r = linear(rgb >> 16), g = linear(rgb >> 8), b = linear(rgb);
        if (angle != 0.0) {
            double s = Math.sin(angle) * 0.57735, k = Math.cos(angle), grey = (r + g + b) / 3.0;
            double x = grey + (r - grey) * k + (b - g) * s, y = grey + (g - grey) * k + (r - b) * s, z = grey + (b - grey) * k + (g - r) * s;
            r = Math.max(0.0, x);
            g = Math.max(0.0, y);
            b = Math.max(0.0, z);
        }
        into[place] = (float) r;
        into[place + 1] = (float) g;
        into[place + 2] = (float) b;
    }

    /** The light that shows as this brightness after the shader's own exposure. */
    private static float exposed(float seen) {
        return (float) (-Math.log(1.0 - Math.min(0.985, seen)) / 1.7);
    }

    private static float shown(int channel) {
        return exposed((channel & 255) / 255.0F);
    }

    /** Corner, way across and way down of each side of the box, in the order of the cells of the picture (three columns, two rows). */
    private static final float[][] SIDES = {
            {-1, -1, -1, 2, 0, 0, 0, 0, 2}, {-1, 1, 1, 2, 0, 0, 0, 0, -2}, {1, 1, 1, -2, 0, 0, 0, -2, 0},
            {-1, 1, 1, 0, 0, -2, 0, -2, 0}, {-1, 1, -1, 2, 0, 0, 0, -2, 0}, {1, 1, -1, 0, 0, 2, 0, -2, 0}};

    private static void paint(int count) {
        int target = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM), texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_COLOR_BUFFER_BIT | GL11.GL_DEPTH_BUFFER_BIT | GL11.GL_VIEWPORT_BIT | GL11.GL_SCISSOR_BIT);
        try {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, TARGETS[work]);
            GL11.glViewport(0, 0, SIDE * 3, SIDE * 2);
            GL11.glDisable(GL11.GL_DEPTH_TEST);
            GL11.glDisable(GL11.GL_BLEND);
            GL11.glDisable(GL11.GL_ALPHA_TEST);
            GL11.glDisable(GL11.GL_CULL_FACE);
            GL11.glDisable(GL11.GL_SCISSOR_TEST);
            GL11.glColorMask(true, true, true, true);
            GL11.glDepthMask(false);
            GL20.glUseProgram(paint);
            GL20.glUniform3f(uTone, LIT[0], LIT[1], LIT[2]);
            GL20.glUniform3f(uSecond, LIT[3], LIT[4], LIT[5]);
            GL20.glUniform1f(uOwn, second < 0 ? 0.0F : 1.0F);
            GL20.glUniform3f(uGround, shown(ground >> 16), shown(ground >> 8), shown(ground));
            GL20.glUniform1f(uTime, (float) workTime);
            GL20.glUniform1f(uScale, (float) (1.0 / size));
            GL20.glUniform1f(uLook, look);
            GL20.glUniform1i(uPicture, GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE) - GL13.GL_TEXTURE0);
            if (look == 4) {
                for (int i = 0; i < 8; i++) GL20.glUniform3f(MINE_PLACES[i], MINE[i * 3], MINE[i * 3 + 1], MINE[i * 3 + 2]);
                GL20.glUniform4f(uMineA, mine[8] / 100.0F, mine[9] / 100.0F, mine[10] / 100.0F, mine[11] / 100.0F);
                GL20.glUniform4f(uMineB, mine[12] / 100.0F, mine[13] / 100.0F, mine[14] / 100.0F, mine[15] / 100.0F);
            } else if (look == 5) {
                GL20.glUniform3f(MINE_PLACES[0], picture.top[0], picture.top[1], picture.top[2]);
                GL20.glUniform3f(MINE_PLACES[1], picture.low[0], picture.low[1], picture.low[2]);
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, pictureTexture);
            }
            int along = SIDE / TILE, perSide = along * along;
            for (int n = 0; n < count && tilesDone < TILES; n++, tilesDone++) {
                int side = tilesDone / perSide, tile = tilesDone % perSide;
                float[] s = SIDES[side];
                if (look == 5) GL20.glUniform4f(uHow, picture.kind, picture.height / (float) picture.width, side % 3, side / 3);
                GL20.glUniform3f(uCorner, s[0], s[1], s[2]);
                GL20.glUniform3f(uAcross, s[3], s[4], s[5]);
                GL20.glUniform3f(uDown, s[6], s[7], s[8]);
                int x = tile % along * TILE, y = tile / along * TILE;
                float left = (side % 3 * SIDE + x) / (SIDE * 1.5F) - 1.0F, top = (side / 3 * SIDE + y) / (float) SIDE - 1.0F;
                float right = left + TILE / (SIDE * 1.5F), bottom = top + TILE / (float) SIDE;
                float u0 = inside(x), u1 = inside(x + TILE), v0 = inside(y), v1 = inside(y + TILE);
                GL11.glBegin(GL11.GL_QUADS);
                GL11.glTexCoord2f(u0, v0);
                GL11.glVertex2f(left, top);
                GL11.glTexCoord2f(u1, v0);
                GL11.glVertex2f(right, top);
                GL11.glTexCoord2f(u1, v1);
                GL11.glVertex2f(right, bottom);
                GL11.glTexCoord2f(u0, v1);
                GL11.glVertex2f(left, bottom);
                GL11.glEnd();
            }
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GL20.glUseProgram(program);
            GL11.glPopAttrib();
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target);
        }
    }

    /** Place on a side (0 to 1, a little more on the rim) of a pixel of its cell. */
    private static float inside(int pixel) {
        return (pixel - RIM) / (float) (SIDE - 2 * RIM);
    }

    private static float linear(int channel) {
        float c = (channel & 255) / 255.0F;
        return c * c;
    }

    // ---- showing ----

    /** Draws the sky over what is there. The caller has switched depth writes off; leaves blending on and the colour white. */
    static void render() {
        if (strength <= 0.0F || after < 0) return;
        double length = hurry ? FIRST : length();
        float blend = hurry && before == after ? 1.0F : (float) Math.min(1.0, sinceStep / length);
        // while a change is being painted the picture on screen stands still
        if (hurry) blend = 1.0F;
        Minecraft mc = Minecraft.getMinecraft();
        GlStateManager.disableCull();
        GlStateManager.disableAlpha();
        boolean mixing = mixes();
        if (mixing) {
            // as light on top of the pack's sky: bright stays bright, black adds nothing
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(1, 769, 0, 1);
        } else if (strength >= 1.0F) GlStateManager.disableBlend();
        else {
            GlStateManager.enableBlend();
            GlStateManager.tryBlendFuncSeparate(770, 771, 0, 1);
        }
        GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
        int lightmap = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GlStateManager.bindTexture(TEXTURES[after]);
        GL13.glActiveTexture(GL13.GL_TEXTURE2);
        int third = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, starMap);
        GL13.glActiveTexture(OpenGlHelper.lightmapTexUnit);
        GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
        GlStateManager.bindTexture(TEXTURES[before]);
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        try {
            GL20.glUseProgram(show);
            GL20.glUniform1i(uBefore, 0);
            GL20.glUniform1i(uAfter, 1);
            GL20.glUniform1i(uStars, 2);
            GL20.glUniform1f(uBlend, blend);
            GL20.glUniform1f(uStrength, strength);
            GL20.glUniform1f(uClock, (float) clock);
            GL20.glUniform1f(uBright, brightness);
            GL20.glUniform3f(uStarLight, starLight * (starColour >> 16 & 255) / 255.0F, starLight * (starColour >> 8 & 255) / 255.0F, starLight * (starColour & 255) / 255.0F);
            GL20.glUniform1f(uMixing, mixing ? 1.0F : 0.0F);
            // three quarters of a pixel, in pixels of the star map; no larger than the map has room for
            GL20.glUniform1f(uPixel, (float) Math.min(0.7, 0.75 * STARS * Math.tan(Math.toRadians(mc.gameSettings.fovSetting * 0.5)) / Math.max(1, mc.displayHeight)));
            if (turned != 0.0) {
                GlStateManager.pushMatrix();
                GlStateManager.rotate((float) turned, 0.0F, 1.0F, 0.0F);
            }
            GL11.glBegin(GL11.GL_QUADS);
            for (int side = 0; side < 6; side++) {
                float[] s = SIDES[side];
                corner(s, side, 0, 0);
                corner(s, side, 0, 1);
                corner(s, side, 1, 1);
                corner(s, side, 1, 0);
            }
            GL11.glEnd();
            if (turned != 0.0) GlStateManager.popMatrix();
        } finally {
            GL20.glUseProgram(program);
            GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit);
            GL13.glActiveTexture(GL13.GL_TEXTURE2);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, third);
            GL13.glActiveTexture(OpenGlHelper.lightmapTexUnit);
            GlStateManager.bindTexture(lightmap);
            GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit);
        }
        GlStateManager.enableBlend();
        GlStateManager.enableAlpha();
        GlStateManager.enableCull();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** As far away as a pack's sky (see CustomSky.SCALE). */
    private static final float FAR = 50.0F;

    private static void corner(float[] s, int side, int u, int v) {
        float inner = SIDE - 2 * RIM;
        GL11.glTexCoord2f((side % 3 * SIDE + RIM + u * inner) / (SIDE * 3), (side / 3 * SIDE + RIM + v * inner) / (SIDE * 2));
        GL11.glVertex3f((s[0] + u * s[3] + v * s[6]) * FAR, (s[1] + u * s[4] + v * s[7]) * FAR, (s[2] + u * s[5] + v * s[8]) * FAR);
    }

    // ---- stars ----

    /** Makes the map of the stars: always the same ones, more of the small ones for a galaxy. */
    private static void scatter(boolean crowd) {
        int across = STARS * 3, down = STARS * 2;
        ByteBuffer map = BufferUtils.createByteBuffer(across * down * 4);
        Random random = new Random(7741L);
        for (int side = 0; side < 6; side++) {
            int left = side % 3 * STARS, top = side / 3 * STARS;
            star(map, across, left, top, random, 34, 0.50, 128);
            star(map, across, left, top, random, 94, crowd ? 0.72 : 0.36, 0);
        }
        if (starMap == 0) starMap = GL11.glGenTextures();
        int texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, starMap);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, across, down, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, map);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        crowded = crowd;
    }

    /** One star at most in each cell of a grid. The nine pixels around a star hold the way to it; a pixel holds one star. */
    private static void star(ByteBuffer map, int across, int left, int top, Random random, int cells, double share, int layer) {
        for (int cell = 0; cell < cells * cells; cell++) {
            double x = (cell % cells + 0.2 + 0.6 * random.nextDouble()) / cells * STARS;
            double y = (cell / cells + 0.2 + 0.6 * random.nextDouble()) / cells * STARS;
            int size = random.nextInt(128), colour = random.nextInt(256);
            if (random.nextDouble() > share) continue;
            int column = (int) x, row = (int) y;
            if (column < 1 || row < 1 || column > STARS - 2 || row > STARS - 2) continue;
            boolean room = true;
            for (int n = 0; n < 9; n++) room &= map.getInt(((top + row + n / 3 - 1) * across + left + column + n % 3 - 1) * 4) == 0;
            if (!room) continue;
            for (int n = 0; n < 9; n++) {
                int px = column + n % 3 - 1, py = row + n / 3 - 1, at = ((top + py) * across + left + px) * 4;
                map.put(at, (byte) Math.round((x - px + 1.5) / 4.0 * 255.0));
                map.put(at + 1, (byte) Math.round((y - py + 1.5) / 4.0 * 255.0));
                map.put(at + 2, (byte) (layer + size));
                map.put(at + 3, (byte) colour);
            }
        }
    }

    // ---- programs and pictures ----

    /** Hands the player's picture to the graphics card. */
    private static void load(SkyPicture from) {
        int texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        if (pictureTexture == 0) pictureTexture = GL11.glGenTextures();
        ByteBuffer bytes = BufferUtils.createByteBuffer(from.pixels.length * 4);
        for (int p : from.pixels) bytes.put((byte) (p >> 16)).put((byte) (p >> 8)).put((byte) p).put((byte) 255);
        bytes.flip();
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, pictureTexture);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, from.kind == SkyPicture.AROUND ? GL11.GL_REPEAT : GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, from.width, from.height, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, bytes);
        GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        picture = from;
    }

    private static void open() throws IllegalStateException {
        int made = program("sky_paint");
        uCorner = GL20.glGetUniformLocation(made, "corner");
        uAcross = GL20.glGetUniformLocation(made, "across");
        uDown = GL20.glGetUniformLocation(made, "down");
        uTone = GL20.glGetUniformLocation(made, "tone");
        uSecond = GL20.glGetUniformLocation(made, "second");
        uOwn = GL20.glGetUniformLocation(made, "own");
        uGround = GL20.glGetUniformLocation(made, "ground");
        uTime = GL20.glGetUniformLocation(made, "time");
        uScale = GL20.glGetUniformLocation(made, "scale");
        uLook = GL20.glGetUniformLocation(made, "look");
        for (int i = 0; i < 8; i++) MINE_PLACES[i] = GL20.glGetUniformLocation(made, MINE_COLOURS[i]);
        uMineA = GL20.glGetUniformLocation(made, "mineA");
        uMineB = GL20.glGetUniformLocation(made, "mineB");
        uPicture = GL20.glGetUniformLocation(made, "picture");
        uHow = GL20.glGetUniformLocation(made, "pictureHow");
        show = program("sky_show");
        uBefore = GL20.glGetUniformLocation(show, "before");
        uAfter = GL20.glGetUniformLocation(show, "after");
        uBlend = GL20.glGetUniformLocation(show, "blend");
        uStrength = GL20.glGetUniformLocation(show, "strength");
        uClock = GL20.glGetUniformLocation(show, "clock");
        uPixel = GL20.glGetUniformLocation(show, "pixel");
        uBright = GL20.glGetUniformLocation(show, "bright");
        uStarLight = GL20.glGetUniformLocation(show, "starLight");
        uMixing = GL20.glGetUniformLocation(show, "mixing");
        uStars = GL20.glGetUniformLocation(show, "stars");
        int target = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        int texture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        try {
            for (int i = 0; i < 3; i++) {
                TEXTURES[i] = GL11.glGenTextures();
                GL11.glBindTexture(GL11.GL_TEXTURE_2D, TEXTURES[i]);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, SIDE * 3, SIDE * 2, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
                TARGETS[i] = GL30.glGenFramebuffers();
                GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, TARGETS[i]);
                GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, TEXTURES[i], 0);
                int state = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
                if (state != GL30.GL_FRAMEBUFFER_COMPLETE) throw new IllegalStateException("no picture to paint on (" + state + ")");
            }
        } finally {
            GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, target);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        }
        look = -1;
        paint = made;
        LOG.info("Shader sky ready ({} MB)", (3L * SIDE * 3 * SIDE * 2 + STARS * STARS * 6) * 4 >> 20);
    }

    /** Gives the memory back while the sky is off. */
    private static void release() {
        for (int i = 0; i < 3; i++) {
            if (TARGETS[i] != 0) GL30.glDeleteFramebuffers(TARGETS[i]);
            if (TEXTURES[i] != 0) GlStateManager.deleteTexture(TEXTURES[i]);
            TARGETS[i] = TEXTURES[i] = 0;
        }
        if (pictureTexture != 0) GlStateManager.deleteTexture(pictureTexture);
        pictureTexture = 0;
        picture = null;
        if (starMap != 0) GlStateManager.deleteTexture(starMap);
        starMap = 0;
        if (paint != 0) GL20.glDeleteProgram(paint);
        if (show != 0) GL20.glDeleteProgram(show);
        paint = show = 0;
        before = after = look = -1;
        fade = 0.0F;
    }

    private static int program(String name) {
        int vertex = 0, fragment = 0, made = GL20.glCreateProgram();
        try {
            vertex = shader(GL20.GL_VERTEX_SHADER, name + ".vert");
            fragment = shader(GL20.GL_FRAGMENT_SHADER, name + ".frag");
            GL20.glAttachShader(made, vertex);
            GL20.glAttachShader(made, fragment);
            GL20.glLinkProgram(made);
            if (GL20.glGetProgrami(made, GL20.GL_LINK_STATUS) == 0) throw new IllegalStateException(name + ": " + GL20.glGetProgramInfoLog(made, 2048));
            return made;
        } catch (RuntimeException | IOException error) {
            GL20.glDeleteProgram(made);
            throw error instanceof RuntimeException ? (RuntimeException) error : new IllegalStateException(error);
        } finally {
            if (vertex != 0) GL20.glDeleteShader(vertex);
            if (fragment != 0) GL20.glDeleteShader(fragment);
        }
    }

    private static int shader(int type, String file) throws IOException {
        ByteArrayOutputStream text = new ByteArrayOutputStream();
        try (InputStream in = ShaderSky.class.getResourceAsStream("/assets/customsky/shaders/" + file)) {
            if (in == null) throw new IOException("missing " + file);
            byte[] part = new byte[4096];
            for (int n; (n = in.read(part)) > 0; ) text.write(part, 0, n);
        }
        int made = GL20.glCreateShader(type);
        GL20.glShaderSource(made, text.toString("UTF-8"));
        GL20.glCompileShader(made);
        if (GL20.glGetShaderi(made, GL20.GL_COMPILE_STATUS) == 0) {
            String log = GL20.glGetShaderInfoLog(made, 2048);
            GL20.glDeleteShader(made);
            throw new IllegalStateException(file + ": " + log);
        }
        return made;
    }
}
