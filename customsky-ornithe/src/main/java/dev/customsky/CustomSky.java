package dev.customsky;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.renderer.texture.SimpleTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureUtil;
import net.minecraft.client.resources.IReloadableResourceManager;
import net.minecraft.client.resources.IResourceManager;
import net.minecraft.client.resources.IResourceManagerReloadListener;
import net.minecraft.entity.Entity;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.biome.BiomeGenBase;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** Loads MCPatcher/OptiFine custom sky layers from resource packs and draws them with plain GL state and the Tessellator. */
public final class CustomSky implements IResourceManagerReloadListener {
    private static final Logger LOG = LogManager.getLogger("CustomSky");
    /** Cera already draws these skies on the OpenGL renderer. */
    private static final boolean ENABLED = !FabricLoader.getInstance().isModLoaded("cera");
    private static final String[] ROOTS = {"mcpatcher", "optifine"};
    private static final int[] WORLDS = {0, 1};
    /** Index gaps tolerated before a world's layer list is considered finished. */
    private static final int MAX_GAP = 8;
    private static final Map<Integer, List<SkyLayer>> LAYERS = new HashMap<>();
    private static final Map<Integer, ResourceLocation> SUNS = new HashMap<>();
    private static final Map<Integer, ResourceLocation> MOONS = new HashMap<>();

    private CustomSky() {
    }

    public static void register() {
        if (!ENABLED) return;
        ((IReloadableResourceManager) Minecraft.getMinecraft().getResourceManager()).registerReloadListener(new CustomSky());
    }

    @Override
    public void onResourceManagerReload(IResourceManager manager) {
        prepare(manager).run();
    }

    /** Reads the layers, on any thread; the result puts them in use and belongs on the client thread. Looked up by the Pack Maker by name. */
    public static Runnable prepare(IResourceManager manager) {
        Map<Integer, List<SkyLayer>> found = new HashMap<>();
        Map<Integer, ResourceLocation> suns = new HashMap<>(), moons = new HashMap<>();
        if (!"false".equals(System.getProperty("luka.customSky"))) for (int world : WORLDS) {
            for (String root : ROOTS) {
                celestial(manager, suns, root, world, "sun.png");
                celestial(manager, moons, root, world, "moon_phases.png");
                List<SkyLayer> layers = load(manager, root, world);
                if (!layers.isEmpty()) {
                    found.put(world, layers);
                    LOG.info("Loaded {} sky layers for world {} from {}", layers.size(), world, root);
                    break;
                }
            }
        }
        return () -> {
            LAYERS.clear();
            SUNS.clear();
            MOONS.clear();
            LAYERS.putAll(found);
            SUNS.putAll(suns);
            MOONS.putAll(moons);
            refreshMissing();
        };
    }

    /**
     * Magenta and black sky after switching packs back and forth (seen on 1.7.10): when a pack is
     * switched away, Minecraft reloads that pack's sky textures, finds no file and keeps its missing texture under their
     * names; switching back "reloads" that missing texture, which does nothing, so the sky stayed magenta until a
     * restart. Any sky texture still held as missing is loaded again here from the packs now enabled.
     */
    private static void refreshMissing() {
        TextureManager textures = Minecraft.getMinecraft().getTextureManager();
        if (textures == null) return;
        List<ResourceLocation> wanted = new ArrayList<>();
        for (List<SkyLayer> layers : LAYERS.values()) for (SkyLayer layer : layers) wanted.add(layer.texture);
        wanted.addAll(SUNS.values());
        wanted.addAll(MOONS.values());
        for (ResourceLocation location : wanted) {
            if (textures.getTexture(location) == TextureUtil.missingTexture) textures.loadTexture(location, new SimpleTexture(location));
        }
    }

    private static void celestial(IResourceManager manager, Map<Integer, ResourceLocation> into, String root, int world, String file) {
        if (into.containsKey(world)) return;
        ResourceLocation location = new ResourceLocation("minecraft", root + "/sky/world" + world + "/" + file);
        try {
            manager.getResource(location).getInputStream().close();
            into.put(world, location);
        } catch (IOException | RuntimeException ignored) {
        }
    }

    /** The texture to use for the sun or moon; the pack's when it has one and the world has custom sky layers. */
    public static ResourceLocation celestial(ResourceLocation original, boolean sun) {
        WorldClient world = Minecraft.getMinecraft().theWorld;
        if (world == null || !active()) return original;
        ResourceLocation replacement = (sun ? SUNS : MOONS).get(world.provider.getDimensionId());
        return replacement != null ? replacement : original;
    }

    private static List<SkyLayer> load(IResourceManager manager, String root, int world) {
        List<SkyLayer> layers = new ArrayList<>();
        String directory = root + "/sky/world" + world + "/";
        int misses = 0;
        for (int index = 0; misses < MAX_GAP; index++) {
            String path = directory + "sky" + index + ".properties";
            Properties properties = new Properties();
            try (InputStream in = manager.getResource(new ResourceLocation("minecraft", path)).getInputStream()) {
                properties.load(in);
            } catch (IOException e) {
                if (index > 0) misses++;
                continue;
            } catch (RuntimeException e) {
                LOG.warn("Could not read {}: {}", path, e.toString());
                continue;
            }
            misses = 0;
            SkyLayer layer = SkyLayer.parse(properties, path, directory + "sky" + index + ".png");
            if (layer == null) {
                LOG.warn("Skipping invalid sky layer {}", path);
                continue;
            }
            try {
                java.awt.image.BufferedImage picture = picture(manager.getResource(layer.texture).getInputStream());
                layer.bottomTexel = bottomTexel(picture);
                if (picture != null) {
                    layer.edgeU = 0.5 / picture.getWidth();
                    layer.edgeV = 0.5 / picture.getHeight();
                }
                layer.colours = colours(picture);
                layers.add(layer);
            } catch (IOException e) {
                LOG.warn("Skipping sky layer {}: no texture {}", path, layer.texture);
            }
        }
        return layers;
    }

    private static List<SkyLayer> current() {
        WorldClient world = Minecraft.getMinecraft().theWorld;
        if (world == null || LAYERS.isEmpty()) return Collections.emptyList();
        List<SkyLayer> layers = LAYERS.get(world.provider.getDimensionId());
        return layers == null ? Collections.<SkyLayer>emptyList() : layers;
    }

    public static boolean active() {
        return ShaderSky.strength() > 0.0F || !current().isEmpty();
    }

    /** Whether a layer shows this picture and none that does was drawn in the last half second. Asked by name by the pack animations. */
    public static boolean hidden(ResourceLocation picture) {
        boolean known = false;
        long now = System.nanoTime();
        for (List<SkyLayer> layers : LAYERS.values()) for (SkyLayer layer : layers) {
            if (!layer.texture.equals(picture)) continue;
            if (layer.drawn != 0L && now - layer.drawn < 500_000_000L) return false;
            known = true;
        }
        return known;
    }

    /** Whether the resource pack brings a sky for the world the player is in. */
    static boolean packSky() {
        return !current().isEmpty();
    }

    /** For checks: each layer of the pack's sky, how strongly it shows at this hour, and its colours. */
    public static String debug() {
        double time = Minecraft.getMinecraft().theWorld == null ? 0.0 : Minecraft.getMinecraft().theWorld.getWorldTime();
        StringBuilder b = new StringBuilder();
        for (SkyLayer layer : current()) {
            b.append(layer.texture).append(' ').append(Math.round(layer.shownAt(time) * 100.0));
            if (layer.colours != null) for (int c : layer.colours) b.append(' ').append(Integer.toHexString(c));
            b.append("; ");
        }
        return b.toString();
    }

    /** The two main colours of that sky, or null without one (or when it is grey all over). The layers shown at this time of day count. */
    static int[] packColours() {
        SkyLayer best = null;
        double most = 0.0;
        double time = Minecraft.getMinecraft().theWorld == null ? 0.0 : Minecraft.getMinecraft().theWorld.getWorldTime();
        for (SkyLayer layer : current()) {
            // a layer painted over the ones before it hides their colours
            if (layer.blend == BlendMode.REPLACE) most *= 1.0 - layer.shownAt(time);
            if (layer.colours == null) continue;
            // a layer that is not shown now still counts a little, so there are colours at every hour
            double much = layer.colours[2] * (0.001 + layer.shownAt(time));
            // the last of two equal ones covers the others
            if (much >= most) {
                most = much;
                best = layer;
            }
        }
        return best == null ? null : best.colours;
    }

    /** How bright the game's own stars stay: a pack's sky brings its own, a shader sky fades them out. */
    public static float ownStars() {
        return current().isEmpty() ? 1.0F - ShaderSky.strength() : 0.0F;
    }

    /** For comparisons in one running game: "cover=0", "late=0", "skyShader=nebula" and the other names of {@link ShaderSky}. */
    public static String tune(String spec) {
        if (spec.startsWith("skyShader")) {
            System.setProperty("luka." + spec.substring(0, spec.indexOf('=')), spec.substring(spec.indexOf('=') + 1));
            return spec;
        }
        boolean on = !spec.endsWith("=0");
        if (spec.startsWith("cover=")) skipCovered = on;
        else if (spec.startsWith("late=")) drawLate = on;
        return "cover=" + skipCovered + " late=" + drawLate;
    }

    private static volatile boolean skipCovered = true, drawLate = true;

    /** Whether the sky may be drawn after the blocks: only pictures of a pack are worth it, they fill the screen, often several times. */
    public static boolean late() {
        return drawLate && active() && !shaders();
    }

    private static java.lang.invoke.MethodHandle shaders;
    private static boolean shadersLooked;

    /** A shader pack has its own order for the sky. Only the Vulkan renderer has them; it is asked by name. */
    static boolean shaders() {
        if (!shadersLooked) {
            shadersLooked = true;
            String[][] places = {{"dev.lukarender.api.RendererApi", "shaderPackActive"}, {"yt.ren.astatine.shaderpack.Shaderpacks", "isActive"}};
            for (String[] place : places) {
                try {
                    shaders = java.lang.invoke.MethodHandles.publicLookup().unreflect(Class.forName(place[0]).getMethod(place[1]));
                    break;
                } catch (ReflectiveOperationException | LinkageError none) {
                    // the other Vulkan renderer, or the Normal one
                }
            }
        }
        if (shaders == null) return false;
        try {
            return (boolean) shaders.invokeExact();
        } catch (Throwable broken) {
            return true;
        }
    }

    /** This frame's brightness of every layer; the first {@link #from} of them lie under a layer that hides them. */
    private static float[] strengths = new float[0];
    private static int from;
    private static boolean measured;

    /**
     * Works out this frame's layers, once per frame: called where the game's own sky starts. True when a layer without
     * blending covers everything drawn before it, the game's own sky included, so none of that needs drawing.
     */
    public static boolean covers(float partialTicks) {
        if (ShaderSky.strength() >= 1.0F && !ShaderSky.mixes()) return true;
        measure(partialTicks, current());
        return from >= 0 && skipCovered;
    }

    private static void measure(float partialTicks, List<SkyLayer> layers) {
        from = -1;
        measured = true;
        if (layers.isEmpty()) return;
        if (strengths.length < layers.size()) strengths = new float[layers.size()];
        Minecraft mc = Minecraft.getMinecraft();
        WorldClient world = mc.theWorld;
        double worldTime = world.getWorldTime() + partialTicks;
        float rain = world.getRainStrength(partialTicks);
        float thunder = Math.max(0.0F, Math.min(rain, world.getThunderStrength(partialTicks)));
        long now = System.nanoTime();
        boolean snap = lastWorld.get() != world;
        float seconds = snap ? 0.0F : Math.max(0.0F, Math.min(1.0F, (now - lastFrame) / 1.0E9F));
        if (snap) lastWorld = new java.lang.ref.WeakReference<>(world);
        lastFrame = now;
        if (snap || now - lastSample >= SAMPLE_NANOS) {
            lastSample = now;
            samplePosition(mc, world, layers);
        }
        for (int i = 0; i < layers.size(); i++) {
            SkyLayer layer = layers.get(i);
            strengths[i] = layer.brightness(worldTime, rain, thunder, playerBiome, playerY, seconds, snap);
            if (strengths[i] >= VISIBLE && layer.blend.replaces()) from = i;
        }
    }

    private static final float VISIBLE = 1.0E-4F;

    /** Draws the current world's layers. Leaves blending on and the colour white; the caller restores its blend function. */
    public static void render(float partialTicks) {
        if (ShaderSky.strength() < 1.0F || ShaderSky.mixes()) renderLayers(partialTicks);
        ShaderSky.render();
    }

    private static void renderLayers(float partialTicks) {
        List<SkyLayer> layers = current();
        if (layers.isEmpty()) return;
        if (!measured) measure(partialTicks, layers); // the End's sky, or another mod's changed one
        measured = false;
        Minecraft mc = Minecraft.getMinecraft();
        float angle = mc.theWorld.getCelestialAngle(partialTicks) * 360.0F;
        GlStateManager.disableCull();
        for (int i = skipCovered ? Math.max(from, 0) : 0; i < layers.size() && i < strengths.length; i++) {
            SkyLayer layer = layers.get(i);
            float brightness = strengths[i];
            if (brightness < VISIBLE) continue;
            mc.getTextureManager().bindTexture(layer.texture);
            layer.drawn = lastFrame;
            layer.blend.apply(brightness);
            GlStateManager.pushMatrix();
            // The cube is laid out in world directions. Layer rotation is defined in the frame the sun rotates in.
            GlStateManager.rotate(-90.0F, 0.0F, 1.0F, 0.0F);
            if (layer.rotate) GlStateManager.rotate(angle * layer.speed, layer.axisX, layer.axisY, layer.axisZ);
            GlStateManager.rotate(90.0F, 0.0F, 1.0F, 0.0F);
            edgeU = layer.edgeU;
            edgeV = layer.edgeV;
            drawCube(layer.bottomTexel);
            GlStateManager.popMatrix();
        }
        GlStateManager.enableBlend();
        GlStateManager.enableCull();
        GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
    }

    /** The player's biome and Y for biomes/heights conditions are read at most this often (5 times a second). */
    private static final long SAMPLE_NANOS = 200_000_000L;
    private static java.lang.ref.WeakReference<WorldClient> lastWorld = new java.lang.ref.WeakReference<>(null);
    private static long lastFrame, lastSample;
    private static int playerBiome = -1, playerY;

    private static void samplePosition(Minecraft mc, WorldClient world, List<SkyLayer> layers) {
        boolean needed = false;
        for (SkyLayer layer : layers) needed |= layer.usesPosition();
        if (!needed) return;
        Entity viewer = mc.getRenderViewEntity();
        if (viewer == null) {
            playerBiome = -1;
            return;
        }
        int x = MathHelper.floor_double(viewer.posX), z = MathHelper.floor_double(viewer.posZ);
        playerY = MathHelper.floor_double(viewer.posY);
        try {
            BiomeGenBase biome = world.getBiomeGenForCoords(new BlockPos(x, playerY, z));
            playerBiome = biome != null ? biome.biomeID : -1;
        } catch (RuntimeException e) {
            playerBiome = -1;
        }
    }

    /**
     * How much of the sun (or moon) to draw: 1 above the horizon, fading to 0 as it sinks under it. With vanilla's dark
     * lower sky switched off for a custom sky, nothing else hides it down there (the moon showed under the player).
     */
    public static float celestialFade(boolean sun, float partialTicks) {
        WorldClient world = Minecraft.getMinecraft().theWorld;
        if (world == null || !active()) return 1.0F;
        if (ShaderSky.hidesSun()) return 0.0F;
        double height = Math.cos(world.getCelestialAngle(partialTicks) * Math.PI * 2.0);
        if (!sun) height = -height;
        return (float) Math.max(0.0, Math.min(1.0, (height + 0.05) / 0.2));
    }

    /**
     * What to draw for the bottom face of a sky picture: null for the picture itself; {-1} for nothing (empty cell); else
     * the texture coordinate of one texel to stretch over the whole face. Sky overlay packs keep a plain colour there with
     * a credit line or a placeholder (eum3: "original sky by ..." on blue; others black or white); OptiFine hides it under
     * its dark lower sky, so drawing it showed text and black or white blocks under the player (2026-11-30). When most of
     * the cell is one colour, the face is drawn in that colour, so it carries on from the lower sides without the text.
     * "One colour" means within 5 of it per channel (2026-12-06): with 16, the dark starry night bottom of snowfault
     * (starfield03) counted as plain and showed as a flat dark box under the stars. Credit and placeholder cells are exact.
     */
    static float[] bottomTexel(java.awt.image.BufferedImage image) {
        try {
            if (image == null) return null;
            int w = image.getWidth() / 3, h = image.getHeight() / 2;
            if (w < 1 || h < 1) return new float[] {-1};
            int n = 0, alpha = 0;
            int[] argb = new int[256], xs = new int[256], ys = new int[256];
            for (int y = 0; y < 16; y++) {
                for (int x = 0; x < 16; x++) {
                    xs[n] = x * w / 16 + w / 32;
                    ys[n] = y * h / 16 + h / 32;
                    argb[n] = image.getRGB(xs[n], ys[n]);
                    alpha += argb[n] >>> 24;
                    n++;
                }
            }
            if (alpha / n < 20) return new float[] {-1};
            int best = -1, bestCount = 0;
            for (int i = 0; i < n; i += 7) {
                int count = 0;
                for (int j = 0; j < n; j++) if (close(argb[i], argb[j])) count++;
                if (count > bestCount) {
                    bestCount = count;
                    best = i;
                }
            }
            if (bestCount < n * 85 / 100) return null;
            return new float[] {(xs[best] + 0.5F) / image.getWidth(), (ys[best] + 0.5F) / image.getHeight()};
        } catch (Throwable unreadable) {
            return null;
        }
    }

    private static java.awt.image.BufferedImage picture(java.io.InputStream in) {
        try {
            // a change of packs hands over pictures that are unpacked already
            Object ready = in instanceof java.util.function.Supplier ? ((java.util.function.Supplier<?>) in).get() : null;
            if (ready instanceof java.awt.image.BufferedImage) return (java.awt.image.BufferedImage) ready;
            return javax.imageio.ImageIO.read(in);
        } catch (Throwable unreadable) {
            return null;
        } finally {
            try {
                in.close();
            } catch (java.io.IOException ignored) {
            }
        }
    }

    /**
     * The two hues a sky picture is mostly made of, brought to full light, and how strong they are: every sample counts for
     * how colourful it is, sorted into twelve parts of the colour circle. The second is the strongest part that is not right
     * beside the first. Null for a grey picture.
     */
    static int[] colours(java.awt.image.BufferedImage image) {
        if (image == null) return null;
        double[] weight = new double[12], red = new double[12], green = new double[12], blue = new double[12];
        float[] hsb = new float[3];
        int w = image.getWidth(), h = image.getHeight(), across = Math.min(96, w), down = Math.min(64, h);
        for (int y = 0; y < down; y++) {
            for (int x = 0; x < across; x++) {
                int p = image.getRGB((int) ((x + 0.5) * w / across), (int) ((y + 0.5) * h / down));
                int r = p >> 16 & 255, g = p >> 8 & 255, b = p & 255;
                java.awt.Color.RGBtoHSB(r, g, b, hsb);
                double much = hsb[1] * hsb[2] * ((p >>> 24) / 255.0);
                int part = Math.min(11, (int) (hsb[0] * 12));
                weight[part] += much;
                red[part] += r * much;
                green[part] += g * much;
                blue[part] += b * much;
            }
        }
        int first = 0, second = -1;
        for (int i = 1; i < 12; i++) if (weight[i] > weight[first]) first = i;
        if (weight[first] < across * down * 0.004) return null;
        for (int i = 0; i < 12; i++) {
            int apart = Math.min((i - first + 12) % 12, (first - i + 12) % 12);
            if (apart > 1 && weight[i] > weight[first] * 0.06 && (second < 0 || weight[i] > weight[second])) second = i;
        }
        int main = full(red[first], green[first], blue[first]);
        return new int[] {main, second < 0 ? -1 : full(red[second], green[second], blue[second]), (int) (weight[first] * 1000.0 / (across * down))};
    }

    private static int full(double r, double g, double b) {
        double most = Math.max(r, Math.max(g, b));
        return (int) (r / most * 255.0) << 16 | (int) (g / most * 255.0) << 8 | (int) (b / most * 255.0);
    }

    private static boolean close(int p, int q) {
        for (int shift = 0; shift < 32; shift += 8)
            if (Math.abs(((p >>> shift) & 255) - ((q >>> shift) & 255)) > 5) return false;
        return true;
    }

    /**
     * The cube is drawn at half the size packs are made for (100). Its corners are then 87 blocks away instead of 173, inside
     * the 128-block clip distance the game uses for the sky at render distance 4; at the full size the corners were cut off
     * and plain sky showed through as a wedge toward the horizon (seen with the "! Blue 128x" pack). The sky is drawn
     * without fog or depth writes, so the size does not change how it looks.
     */
    private static final double SCALE = 0.5;
    private static double edgeU, edgeV;

    /**
     * A 3x2 texture grid: top row bottom, top, south; bottom row west, north, east. All six faces, the pack's own pictures,
     * as OptiFine and Skyboxify draw it; vanilla's lower sky is switched off while a custom sky is on (cbui
     * SkyHorizonRenderGlobalMixin), so looking down shows the pack's sky, not a dark square. A plain bottom is drawn in its one
     * colour (see bottomTexel).
     */
    private static void drawCube(float[] bottom) {
        Tessellator tessellator = Tessellator.getInstance();
        WorldRenderer buffer = tessellator.getWorldRenderer();
        buffer.begin(7, DefaultVertexFormats.POSITION_TEX);
        if (bottom == null) face(buffer, -100, -100, -100, -100, -100, 100, 100, -100, 100, 100, -100, -100, 0, 0);
        else if (bottom.length == 2) {
            double[][] corners = {{-100, -100}, {-100, 100}, {100, 100}, {100, -100}};
            for (double[] c : corners) buffer.pos(c[0] * SCALE, -100 * SCALE, c[1] * SCALE).tex(bottom[0], bottom[1]).endVertex();
        }
        face(buffer, -100, 100, -100, -100, -100, -100, 100, -100, -100, 100, 100, -100, 1, 1);
        face(buffer, 100, 100, 100, 100, -100, 100, -100, -100, 100, -100, 100, 100, 2, 0);
        face(buffer, -100, 100, 100, -100, 100, -100, 100, 100, -100, 100, 100, 100, 1, 0);
        face(buffer, 100, 100, -100, 100, -100, -100, 100, -100, 100, 100, 100, 100, 2, 1);
        face(buffer, -100, 100, 100, -100, -100, 100, -100, -100, -100, -100, 100, -100, 0, 1);
        tessellator.draw();
    }

    private static void face(WorldRenderer b, double ax, double ay, double az, double bx, double by, double bz, double cx, double cy,
                             double cz, double dx, double dy, double dz, int column, int row) {
        double u0 = column / 3.0 + edgeU, u1 = (column + 1) / 3.0 - edgeU, v0 = row * 0.5 + edgeV, v1 = (row + 1) * 0.5 - edgeV;
        b.pos(ax * SCALE, ay * SCALE, az * SCALE).tex(u0, v0).endVertex();
        b.pos(bx * SCALE, by * SCALE, bz * SCALE).tex(u0, v1).endVertex();
        b.pos(cx * SCALE, cy * SCALE, cz * SCALE).tex(u1, v1).endVertex();
        b.pos(dx * SCALE, dy * SCALE, dz * SCALE).tex(u1, v0).endVertex();
    }
}
