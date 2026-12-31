package dev.customsky;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.biome.BiomeGenBase;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * One skybox layer from a {@code sky<i>.properties} file. Fade curve, rotation and path rules are ported from
 * legacy-custom-sky and MCPatcher's Better Skies (both MIT, see LICENSE-customsky.txt).
 */
final class SkyLayer {
    private static final int TICKS_PER_DAY = 24000;
    private static final double TOD_OFFSET = -0.25;

    final ResourceLocation texture;
    /** What the bottom face shows (see CustomSky.bottomTexel); set when loaded. */
    float[] bottomTexel;
    /** Half a pixel of the picture: a side is read up to the middle of its last pixels, or its neighbour in the picture shows as a line along the edge. */
    double edgeU, edgeV;
    /** The picture's two main colours and how strong they are (see CustomSky.colours); null for a grey one. */
    int[] colours;
    /** When the layer was last drawn, in nanoseconds; 0 for never. */
    long drawn;
    final BlendMode blend;
    final boolean rotate;
    final float speed;
    final float axisX, axisY, axisZ;
    private final double a, b, c;

    // OptiFine conditions. All precomputed at load; an invalid value leaves the property unset (logged once per load).
    /** {@code weather}: which of clear, rain and thunder the layer shows in (default clear only). */
    private boolean weatherClear = true, weatherRain, weatherThunder;
    /** {@code biomes}: indexed by biome id; null for every biome. */
    private boolean[] biomes;
    /** {@code heights}: inclusive player Y ranges as low/high pairs; null for every height. */
    private int[] heights;
    /** {@code transition}: seconds a biome/height change takes to fade the layer fully in or out. */
    private float transition = 1.0F;
    /** {@code days}/{@code daysLoop}: indexed by day of the loop; null for every day. */
    private boolean[] days;
    /** World tick (mod 24000) the layer's day starts at: its startFadeIn, so a night layer keeps one day across midnight. */
    private long dayStart;
    /** Smoothed biome/height factor; negative until the first frame (and after a world change) so it starts settled. */
    private float position = -1.0F;

    private SkyLayer(ResourceLocation texture, double a, double b, double c, BlendMode blend, boolean rotate, float speed, float[] axis) {
        this.texture = texture;
        this.a = a;
        this.b = b;
        this.c = c;
        this.blend = blend;
        this.rotate = rotate;
        this.speed = speed;
        this.axisX = axis[0];
        this.axisY = axis[1];
        this.axisZ = axis[2];
    }

    /** Returns null when the file does not describe a valid layer. */
    static SkyLayer parse(Properties props, String propertiesPath, String defaultSource) {
        int startFadeIn = parseTime(props.getProperty("startFadeIn"));
        int endFadeIn = parseTime(props.getProperty("endFadeIn"));
        int endFadeOut = parseTime(props.getProperty("endFadeOut"));
        // No fade times at all: the layer is always there.
        if (blank(props, "startFadeIn") && blank(props, "endFadeIn") && blank(props, "startFadeOut") && blank(props, "endFadeOut")) {
            return build(props, propertiesPath, defaultSource, 0.0, 0.0, 1.0, TICKS_PER_DAY / 4);
        }
        if (startFadeIn < 0 || endFadeIn < 0 || endFadeOut < 0) return null;
        // There is no need for startFadeOut: it is determined by the other three.
        while (endFadeIn <= startFadeIn) endFadeIn += TICKS_PER_DAY;
        while (endFadeOut <= endFadeIn) endFadeOut += TICKS_PER_DAY;
        if (endFadeOut - startFadeIn >= TICKS_PER_DAY) return null;

        // f(x) = a cos x + b sin x + c, with f(startFadeIn)=0, f(endFadeIn)=1, f(endFadeOut)=0.
        double s0 = normalize(startFadeIn, TOD_OFFSET);
        double s1 = normalize(endFadeIn, TOD_OFFSET);
        double e1 = normalize(endFadeOut, TOD_OFFSET);
        double det = Math.cos(s0) * Math.sin(s1) + Math.cos(e1) * Math.sin(s0) + Math.cos(s1) * Math.sin(e1)
                - Math.cos(s0) * Math.sin(e1) - Math.cos(s1) * Math.sin(s0) - Math.cos(e1) * Math.sin(s1);
        if (det == 0.0) return null;
        double a = (Math.sin(e1) - Math.sin(s0)) / det;
        double b = (Math.cos(s0) - Math.cos(e1)) / det;
        double c = (Math.cos(e1) * Math.sin(s0) - Math.cos(s0) * Math.sin(e1)) / det;
        return build(props, propertiesPath, defaultSource, a, b, c, startFadeIn);
    }

    private static boolean blank(Properties props, String key) {
        String value = props.getProperty(key);
        return value == null || value.trim().isEmpty();
    }

    private static SkyLayer build(Properties props, String propertiesPath, String defaultSource, double a, double b, double c, int startFadeIn) {
        float speed = parseFloat(props.getProperty("speed"), 1.0F);
        if (speed < 0.0F) return null;
        SkyLayer layer = new SkyLayer(resolveSource(props.getProperty("source"), propertiesPath, defaultSource), a, b, c,
                BlendMode.parse(props.getProperty("blend")), !"false".equalsIgnoreCase(trim(props.getProperty("rotate"))), speed,
                parseAxis(props.getProperty("axis")));
        layer.parseConditions(props, propertiesPath, startFadeIn);
        return layer;
    }

    private static final Logger LOG = LogManager.getLogger("CustomSky");
    private static final int DEFAULT_DAYS_LOOP = 8;

    private void parseConditions(Properties props, String path, int startFadeIn) {
        String weather = trim(props.getProperty("weather"));
        if (weather != null && !weather.isEmpty()) {
            boolean clear = false, rain = false, thunder = false;
            for (String token : weather.toLowerCase(Locale.ROOT).split("[\\s,]+")) {
                if (token.equals("clear")) clear = true;
                else if (token.equals("rain")) rain = true;
                else if (token.equals("thunder")) thunder = true;
                else if (!token.isEmpty()) LOG.warn("{}: unknown weather '{}' ignored", path, token);
            }
            if (clear || rain || thunder) {
                weatherClear = clear;
                weatherRain = rain;
                weatherThunder = thunder;
            } else LOG.warn("{}: weather '{}' has no valid entry, ignored", path, weather);
        }

        String biomeList = trim(props.getProperty("biomes"));
        if (biomeList != null && !biomeList.isEmpty()) {
            boolean[] ids = new boolean[256];
            boolean any = false;
            List<String> unknown = new ArrayList<>();
            for (String token : biomeList.split("[\\s,]+")) {
                if (token.isEmpty()) continue;
                int id = biomeId(token);
                if (id < 0) unknown.add(token);
                else any = ids[id] = true;
            }
            if (!unknown.isEmpty()) LOG.warn("{}: unknown biomes {} ignored", path, unknown);
            if (any) biomes = ids;
            else LOG.warn("{}: biomes '{}' has no known biome, ignored", path, biomeList);
        }

        String heightList = trim(props.getProperty("heights"));
        if (heightList != null && !heightList.isEmpty()) {
            heights = parseRanges(heightList, -4096, 4096);
            if (heights == null) LOG.warn("{}: invalid heights '{}', ignored", path, heightList);
        }

        String transitionText = trim(props.getProperty("transition"));
        if (transitionText != null && !transitionText.isEmpty()) {
            float value = parseFloat(transitionText, Float.NaN);
            if (value >= 0.0F && value <= 3600.0F) transition = value;
            else LOG.warn("{}: invalid transition '{}', using 1", path, transitionText);
        }

        int loop = DEFAULT_DAYS_LOOP;
        String loopText = trim(props.getProperty("daysLoop"));
        if (loopText != null && !loopText.isEmpty()) {
            try {
                int value = Integer.parseInt(loopText);
                if (value >= 1 && value <= 100000) loop = value;
                else LOG.warn("{}: invalid daysLoop '{}', using 8", path, loopText);
            } catch (NumberFormatException e) {
                LOG.warn("{}: invalid daysLoop '{}', using 8", path, loopText);
            }
        }
        String dayList = trim(props.getProperty("days"));
        if (dayList != null && !dayList.isEmpty()) {
            int[] ranges = parseRanges(dayList, 0, Integer.MAX_VALUE);
            if (ranges == null) LOG.warn("{}: invalid days '{}', ignored", path, dayList);
            else {
                boolean[] shown = new boolean[loop];
                boolean any = false;
                for (int i = 0; i < ranges.length; i += 2) {
                    for (int d = ranges[i]; d <= ranges[i + 1] && d < loop; d++) any = shown[d] = true;
                }
                if (any) days = shown;
                else LOG.warn("{}: days '{}' has no day inside daysLoop {}, ignored", path, dayList, loop);
            }
        }
        // startFadeIn is clock time from midnight; world tick 0 is 06:00.
        dayStart = ((startFadeIn - TICKS_PER_DAY / 4) % TICKS_PER_DAY + TICKS_PER_DAY) % TICKS_PER_DAY;
    }

    /** Whether the layer needs the player's biome or height. */
    boolean usesPosition() {
        return biomes != null || heights != null;
    }

    /**
     * "0-64 100-128 200" as low/high pairs; negative bounds may be written "-64" or "(-64)". Null when any entry is invalid
     * or outside [min, max].
     */
    private static int[] parseRanges(String text, int min, int max) {
        String[] tokens = text.replace(",", " ").trim().split("\\s+");
        int[] out = new int[tokens.length * 2];
        try {
            for (int i = 0; i < tokens.length; i++) {
                String token = tokens[i];
                int split = token.indexOf('-', token.startsWith("-") || token.startsWith("(-") ? token.indexOf('-') + 1 : 0);
                int low, high;
                if (split < 0) low = high = parseBound(token);
                else {
                    low = parseBound(token.substring(0, split));
                    high = parseBound(token.substring(split + 1));
                }
                if (low > high) {
                    int t = low;
                    low = high;
                    high = t;
                }
                if (low < min || high > max) return null;
                out[i * 2] = low;
                out[i * 2 + 1] = high;
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return out;
    }

    private static int parseBound(String text) {
        text = text.trim();
        if (text.startsWith("(") && text.endsWith(")")) text = text.substring(1, text.length() - 1).trim();
        return Integer.parseInt(text);
    }

    /**
     * A biome id from a number, the biome's own name ("Extreme Hills+", "MushroomIsland") or a later registry name
     * ("extreme_hills", "mountains", "minecraft:ice_spikes"); case, spaces and underscores do not matter. -1 if unknown.
     */
    private static int biomeId(String token) {
        String name = token.trim();
        if (name.regionMatches(true, 0, "minecraft:", 0, 10)) name = name.substring(10);
        BiomeGenBase[] all = BiomeGenBase.getBiomeGenArray();
        try {
            int id = Integer.parseInt(name);
            return id >= 0 && id < all.length && id < 256 && all[id] != null ? id : -1;
        } catch (NumberFormatException notNumber) {
            // a name
        }
        String key = biomeKey(name);
        for (BiomeGenBase biome : all) {
            if (biome != null && biome.biomeName != null && biome.biomeID >= 0 && biome.biomeID < 256 && biomeKey(biome.biomeName).equals(key)) {
                return biome.biomeID;
            }
        }
        Integer id = REGISTRY_NAMES.get(key);
        return id != null && id < all.length && all[id] != null ? id : -1;
    }

    private static String biomeKey(String name) {
        StringBuilder out = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char ch = name.charAt(i);
            if (ch != ' ' && ch != '_') out.append(Character.toLowerCase(ch));
        }
        return out.toString();
    }

    /** Registry names from 1.9-1.12, 1.13-1.17 and 1.18+ for the biomes these versions have, by their numeric id. */
    private static final Map<String, Integer> REGISTRY_NAMES = new HashMap<>();

    static {
        String[] table = {
            "0 ocean", "1 plains", "2 desert", "3 extreme_hills mountains windswept_hills", "4 forest", "5 taiga",
            "6 swampland swamp", "7 river", "8 hell nether nether_wastes", "9 sky the_end", "10 frozen_ocean",
            "11 frozen_river", "12 ice_flats snowy_tundra snowy_plains", "13 ice_mountains snowy_mountains",
            "14 mushroom_island mushroom_fields", "15 mushroom_island_shore mushroom_field_shore", "16 beaches beach",
            "17 desert_hills", "18 forest_hills wooded_hills", "19 taiga_hills", "20 smaller_extreme_hills mountain_edge",
            "21 jungle", "22 jungle_hills", "23 jungle_edge sparse_jungle", "24 deep_ocean", "25 stone_beach stone_shore stony_shore",
            "26 cold_beach snowy_beach", "27 birch_forest", "28 birch_forest_hills", "29 roofed_forest dark_forest",
            "30 taiga_cold snowy_taiga", "31 taiga_cold_hills snowy_taiga_hills",
            "32 redwood_taiga giant_tree_taiga old_growth_pine_taiga", "33 redwood_taiga_hills giant_tree_taiga_hills",
            "34 extreme_hills_with_trees wooded_mountains windswept_forest", "35 savanna", "36 savanna_rock savanna_plateau",
            "37 mesa badlands", "38 mesa_rock wooded_badlands_plateau wooded_badlands", "39 mesa_clear_rock badlands_plateau",
            "129 mutated_plains sunflower_plains", "130 mutated_desert desert_lakes",
            "131 mutated_extreme_hills gravelly_mountains windswept_gravelly_hills", "132 mutated_forest flower_forest",
            "133 mutated_taiga taiga_mountains", "134 mutated_swampland swamp_hills", "140 mutated_ice_flats ice_spikes",
            "149 mutated_jungle modified_jungle", "151 mutated_jungle_edge modified_jungle_edge",
            "155 mutated_birch_forest tall_birch_forest old_growth_birch_forest", "156 mutated_birch_forest_hills tall_birch_hills",
            "157 mutated_roofed_forest dark_forest_hills", "158 mutated_taiga_cold snowy_taiga_mountains",
            "160 mutated_redwood_taiga giant_spruce_taiga old_growth_spruce_taiga",
            "161 mutated_redwood_taiga_hills giant_spruce_taiga_hills",
            "162 mutated_extreme_hills_with_trees modified_gravelly_mountains", "163 mutated_savanna shattered_savanna windswept_savanna",
            "164 mutated_savanna_rock shattered_savanna_plateau", "165 mutated_mesa eroded_badlands",
            "166 mutated_mesa_rock modified_wooded_badlands_plateau", "167 mutated_mesa_clear_rock modified_badlands_plateau",
        };
        for (String row : table) {
            String[] parts = row.split(" ");
            Integer id = Integer.valueOf(parts[0]);
            for (int i = 1; i < parts.length; i++) REGISTRY_NAMES.put(biomeKey(parts[i]), id);
        }
    }

    /** {@code ns:path} is absolute, {@code ~/} starts at the pack's mcpatcher/optifine folder, {@code ./} next to the file. */
    private static ResourceLocation resolveSource(String raw, String propertiesPath, String defaultSource) {
        raw = trim(raw);
        if (raw == null || raw.isEmpty()) return new ResourceLocation("minecraft", defaultSource);
        if (raw.indexOf(':') >= 0) return new ResourceLocation(raw);
        if (raw.startsWith("~/")) {
            return new ResourceLocation("minecraft", propertiesPath.substring(0, propertiesPath.indexOf('/') + 1) + raw.substring(2));
        }
        if (raw.startsWith("./")) {
            return new ResourceLocation("minecraft", propertiesPath.substring(0, propertiesPath.lastIndexOf('/') + 1) + raw.substring(2));
        }
        return new ResourceLocation("minecraft", raw);
    }

    private static int parseTime(String text) {
        text = trim(text);
        if (text == null) return -1;
        String[] parts = text.split(":");
        if (parts.length < 2 || parts.length > 3) return -1;
        try {
            int hour = Integer.parseInt(parts[0].trim());
            int minute = Integer.parseInt(parts[1].trim());
            int second = parts.length == 3 ? Integer.parseInt(parts[2].trim()) : 0;
            if (hour < 0 || hour > 23 || minute < 0 || minute > 59 || second < 0 || second > 59) return -1;
            return (int) Math.round((hour * 3600.0 + minute * 60.0 + second) / 86400.0 * TICKS_PER_DAY) % TICKS_PER_DAY;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static float parseFloat(String text, float fallback) {
        text = trim(text);
        if (text == null) return fallback;
        try {
            return Float.parseFloat(text);
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** The file's compass axis (x,y,z) becomes the rotation axis (z,y,-x), normalised because packs write non-unit axes. */
    private static float[] parseAxis(String text) {
        float[] fallback = {1.0F, 0.0F, 0.0F};
        text = trim(text);
        if (text == null) return fallback;
        String[] parts = text.split("\\s+");
        if (parts.length != 3) return fallback;
        float[] xyz = new float[3];
        try {
            for (int i = 0; i < 3; i++) xyz[i] = Float.parseFloat(parts[i]);
        } catch (NumberFormatException e) {
            return fallback;
        }
        float squared = xyz[0] * xyz[0] + xyz[1] * xyz[1] + xyz[2] * xyz[2];
        if (squared < 1.0E-5F) return fallback;
        float inverse = (float) (1.0 / Math.sqrt(squared));
        return new float[] {xyz[2] * inverse, xyz[1] * inverse, -xyz[0] * inverse};
    }

    private static String trim(String text) {
        return text == null ? null : text.trim();
    }

    private static double normalize(double time, double offset) {
        return 2.0 * Math.PI * (time / TICKS_PER_DAY + offset);
    }

    /**
     * The layer's brightness this frame. {@code rain} and {@code thunder} are the world's strengths (thunder already scaled
     * by rain, so thunder &lt;= rain); {@code biome} and {@code y} the player's, sampled a few times a second (biome -1 when
     * unknown); {@code seconds} the time since the last frame; {@code snap} skips the transition (new world).
     */
    float brightness(double worldTime, float rain, float thunder, int biome, int y, float seconds, boolean snap) {
        float place = position(biome, y, seconds, snap);
        if (place <= 0.0F) return 0.0F;
        if (days != null) {
            long day = Math.floorDiv((long) Math.floor(worldTime) - dayStart, (long) TICKS_PER_DAY);
            if (!days[(int) Math.floorMod(day, (long) days.length)]) return 0.0F;
        }
        // OptiFine: clear weighs 1 - rain, rain weighs rain - thunder, thunder weighs thunder; they sum to 1.
        float weather = 0.0F;
        if (weatherClear) weather += 1.0F - rain;
        if (weatherRain) weather += rain - thunder;
        if (weatherThunder) weather += thunder;
        // The time curve overshoots 1 between the fades; clamp it first (as OptiFine's fade is 0..1) so the weather and
        // transition fades show over the whole night, not only once they pull the product under 1.
        double x = normalize(worldTime, 0.0);
        float time = Math.max(0.0F, Math.min(1.0F, (float) (a * Math.cos(x) + b * Math.sin(x) + c)));
        return Math.max(0.0F, Math.min(1.0F, place * weather * time));
    }

    /** How strongly the time of day alone shows this layer, 0 to 1. */
    double shownAt(double worldTime) {
        double x = normalize(worldTime, 0.0);
        return Math.max(0.0, Math.min(1.0, a * Math.cos(x) + b * Math.sin(x) + c));
    }

    /** The biome/height factor, moved toward 0 or 1 linearly over {@code transition} seconds. */
    private float position(int biome, int y, float seconds, boolean snap) {
        if (biomes == null && heights == null) return 1.0F;
        boolean inside = biomes == null || biome >= 0 && biome < biomes.length && biomes[biome];
        if (inside && heights != null) {
            inside = false;
            for (int i = 0; i < heights.length; i += 2) {
                if (y >= heights[i] && y <= heights[i + 1]) {
                    inside = true;
                    break;
                }
            }
        }
        float target = inside ? 1.0F : 0.0F;
        if (snap || position < 0.0F || transition <= 0.0F) position = target;
        else if (position != target) {
            float step = seconds / transition;
            position = target > position ? Math.min(target, position + step) : Math.max(target, position - step);
        }
        return position;
    }
}
