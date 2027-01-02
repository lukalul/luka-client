package dev.fastpacks.mix;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Decides what to show of a look and draws the small pictures. */
final class Previews {
    /** The longest side of an assembled picture, and of a single texture. */
    static final int WIDE = 128;
    private static final int SINGLE = 64, SHOWN = 5;
    /** Pictures added to tell two looks apart whose first pictures are equal. */
    static final int EXTRA = 2;
    /** Raise when drawing changes, so cached pictures are made again. */
    private static final int STYLE = 7;

    /** The first pictures of a part, by file name; other parts show their first files. */
    private static final Map<String, String> FEATURED = new HashMap<String, String>();

    static {
        String[] f = {
            "tools", "diamond_pickaxe diamond_axe diamond_shovel iron_pickaxe fishing_rod_uncast",
            "bow", "bow_standby bow_pulling_2 textures/items/arrow",
            "bow.bow", "bow_standby bow_pulling_0 bow_pulling_1 bow_pulling_2",
            "armor", "diamond_helmet diamond_chestplate diamond_layer_1 iron_chestplate iron_layer_1",
            "armor.diamond", "diamond_helmet diamond_chestplate diamond_leggings diamond_boots diamond_layer_1",
            "armor.iron", "iron_helmet iron_chestplate iron_leggings iron_boots iron_layer_1",
            "armor.gold", "gold_helmet gold_chestplate gold_leggings gold_boots gold_layer_1",
            "armor.chain", "chainmail_helmet chainmail_chestplate chainmail_leggings chainmail_boots chainmail_layer_1",
            "armor.leather", "leather_helmet leather_chestplate leather_leggings leather_boots leather_layer_1",
            "food", "apple_golden carrot_golden beef_cooked porkchop_cooked bread",
            "potions", "potion_bottle_splash potion_bottle_drinkable potion_overlay",
            "throwables", "ender_pearl snowball egg experience_bottle ender_eye",
            "items", "textures/items/diamond iron_ingot gold_ingot emerald bucket_lava",
            "items.vehicles", "boat minecart_normal saddle lead",
            "blocks", "stone grass_side cobblestone planks_oak wool_colored_white",
            "blocks.wool", "wool_colored_white wool_colored_red wool_colored_blue wool_colored_green wool_colored_black",
            "blocks.glass", "glass glass_white glass_red glass_blue glass_black",
            "blocks.wood", "planks_oak log_oak planks_spruce log_spruce log_birch",
            "blocks.brick", "brick hardened_clay clay hardened_clay_stained_red hardened_clay_stained_blue",
            "blocks.grass", "grass_top grass_side dirt farmland_wet mycelium_top",
            "blocks.sand", "sand gravel sandstone_normal sandstone_top red_sand",
            "blocks.plants", "leaves_oak tallgrass flower_rose sapling_oak reeds",
            "blocks.crops", "wheat_stage_7 carrots_stage_3 pumpkin_side melon_side hay_block_side",
            "blocks.nether", "netherrack glowstone soul_sand nether_brick quartz_block_side",
            "blocks.home", "textures/entity/chest/normal bed_head_top door_wood_upper trapdoor ladder",
            "blocks.work", "crafting_table_top crafting_table_front furnace_front_off anvil_top_damaged_0 enchanting_table_top",
            "blocks.redstone", "piston_side piston_top_sticky dispenser_front_horizontal redstone_lamp_on rail_normal",
            "blocks.destroy", "destroy_stage_0 destroy_stage_3 destroy_stage_6 destroy_stage_9",
            "sunmoon", "sun moon_phases",
            "particles", "particles explosion",
            "mobs", "steve zombie creeper textures/entity/skeleton/skeleton textures/entity/enderman/enderman",
            "title", "panorama_0 panorama_1 minecraft mojang",
            "title.panorama", "panorama_0 panorama_1 panorama_2 panorama_3",
            "buttons", "widgets options_background achievement_background resource_packs",
            "inventory", "inventory generic_54 crafting_table furnace enchanting_table",
            "overlays", "vignette pumpkinblur underwater map_background",
        };
        for (int i = 0; i < f.length; i += 2) FEATURED.put(f[i], f[i + 1]);
    }

    /** One picture to draw: a file, an arrangement of pieces of a sheet, or a sky at an hour. */
    static final class Shot {
        final String label;
        final PackSource pack;
        final Listing listing;
        /** Path of the file; null for a sky. */
        final String path;
        /** Pieces x, y, w, h, target x, target y in sheet coordinates; null for a whole file. */
        final int[][] cells;
        final int width, height;
        final int world, hour;
        final long key;
        /** See {@link Slot#inverts}. */
        boolean inverts;

        Shot(String label, PackSource pack, Listing listing, String path, int[][] cells, int width, int height, int world, int hour, long key) {
            this.label = label;
            this.pack = pack;
            this.listing = listing;
            this.path = path;
            this.cells = cells;
            this.width = width;
            this.height = height;
            this.world = world;
            this.hour = hour;
            this.key = Hash.mix(key, STYLE);
        }
    }

    /** An arrangement: which part it draws, its size and its pieces. */
    private static final class Board {
        final String label;
        final int width, height;
        final int[][] cells;

        Board(String label, int width, int height, int[][] cells) {
            this.label = label;
            this.width = width;
            this.height = height;
            this.cells = cells;
        }
    }

    private static final Map<String, Board> BOARDS = new LinkedHashMap<String, Board>();

    static {
        // icons of 9x9 in a grid: "background x, icon x" as the game stacks them (-1 = none), row by row
        icons("hearts.normal", "Hearts", 3, 0, 0, 16, 52, 16, 61, 16, -1, 25, 70, 25, 79, 25, -1);
        icons("hearts.poison", "Poison hearts", 2, 0, 0, 16, 88, 16, 97, 25, 106, 25, 115);
        icons("hearts.wither", "Wither hearts", 2, 0, 0, 16, 124, 16, 133, 25, 142, 25, 151);
        icons("hearts.absorption", "Absorption hearts", 2, 0, 0, 16, 160, 16, 169, 16, 196, 16, 205, 16, 232, 16, 241);
        icons("hearts.hardcore", "Hardcore hearts", 6, 45, 45, 16, 52, 16, 61, 16, -1, 25, 70, 25, 79, 25, -1,
                16, 88, 16, 97, 25, 106, 25, 115, 16, 160, 16, 169, 16, 124, 16, 133, 25, 142, 25, 151, 16, 196, 16, 205, 16, 232, 16, 241);
        icons("hearts.mount", "Horse hearts", 2, 9, 9, 52, 88, 52, 97, 52, -1, 61, -1);
        icons("hunger", "Hunger", 5, 27, 27, 16, 52, 16, 61, 16, -1, 25, 70, 25, 79, 133, 88, 133, 97, 133, -1, 25, 106, 25, 115);
        icons("armorbar", "Armor bar", 3, 9, 9, 34, -1, 25, -1, 16, -1);
        icons("hud.air", "Air bubbles", 2, 18, 18, 16, -1, 25, -1);
        // bars are 182 wide: cut in half and stacked, empty above full
        for (String[] b : new String[][] {{"xpbar.xp", "XP bar", "64"}, {"xpbar.jump", "Horse jump bar", "84"}, {"hud.boss", "Boss bar", "74"}}) {
            int y = Integer.parseInt(b[2]);
            board(b[0], b[1], 91, 26, 0, y, 91, 5, 0, 0, 91, y, 91, 5, 0, 6, 0, y + 5, 91, 5, 0, 14, 91, y + 5, 91, 5, 0, 20);
        }
        board("hud.ping", "Connection bars", 43, 24, 0, 176, 10, 8, 0, 0, 0, 184, 10, 8, 11, 0, 0, 192, 10, 8, 22, 0, 0, 200, 10, 8, 33, 0,
                0, 208, 10, 8, 0, 8, 0, 216, 10, 8, 11, 8, 10, 176, 10, 8, 22, 8, 10, 184, 10, 8, 33, 8,
                10, 192, 10, 8, 0, 16, 10, 200, 10, 8, 11, 16, 10, 208, 10, 8, 22, 16, 10, 216, 10, 8, 33, 16);
        board("hud.effects", "Potion effect icons", 144, 88, 0, 198, 144, 54, 0, 0, 0, 166, 140, 32, 0, 56);
        board("hotbar", "Hotbar", 93, 48, 0, 0, 91, 22, 1, 1, 0, 22, 24, 22, 0, 0, 91, 0, 91, 22, 1, 25);
        board("crosshair", "Crosshair", 16, 16, 0, 0, 16, 16, 0, 0);
        board("buttons.buttons", "Buttons", 100, 64, 0, 66, 50, 20, 0, 0, 150, 66, 50, 20, 50, 0, 0, 86, 50, 20, 0, 22, 150, 86, 50, 20, 50, 22,
                0, 46, 50, 20, 0, 44, 150, 46, 50, 20, 50, 44);
        board("buttons.small", "Language and lock buttons", 62, 60, 0, 106, 20, 40, 0, 0, 0, 146, 40, 60, 22, 0);
        board("particles.potion", "Potion particles", 128, 32, 0, 128, 128, 32, 0, 0);
        board("particles.smoke", "Smoke, clouds and dust", 64, 32, 0, 0, 64, 16, 0, 0, 64, 0, 64, 16, 0, 16);
        board("particles.water", "Water, bubbles and rain", 64, 64, 0, 16, 64, 16, 0, 48, 64, 16, 64, 16, 0, 32, 0, 32, 16, 16, 0, 0, 0, 96, 32, 16, 16, 0, 0, 112, 48, 16, 0, 16);
        board("particles.fireworks", "Firework sparks", 128, 64, 0, 160, 64, 16, 0, 8, 64, 160, 64, 16, 0, 40, 64, 32, 64, 64, 64, 0);
        board("particles.enchant", "Enchanting letters", 128, 64, 16, 224, 112, 16, 16, 0, 128, 224, 128, 16, 0, 16, 0, 240, 128, 16, 0, 32, 128, 240, 48, 16, 0, 48);
    }

    private static void icons(String part, String label, int columns, int bgRow, int iconRow, int... x) {
        List<int[]> cells = new ArrayList<int[]>();
        int n = x.length / 2;
        for (int i = 0; i < n; i++) for (int k = 0; k < 2; k++) if (x[i * 2 + k] >= 0)
            cells.add(new int[] {x[i * 2 + k], k == 0 ? bgRow : iconRow, 9, 9, i % columns * 10, i / columns * 10});
        BOARDS.put(part, new Board(label, columns * 10 - 1, (n + columns - 1) / columns * 10 - 1, cells.toArray(new int[0][])));
    }

    private static void board(String part, String label, int width, int height, int... n) {
        int[][] cells = new int[n.length / 6][];
        for (int i = 0; i < cells.length; i++) cells[i] = new int[] {n[i * 6], n[i * 6 + 1], n[i * 6 + 2], n[i * 6 + 3], n[i * 6 + 4], n[i * 6 + 5]};
        BOARDS.put(part, new Board(label, width, height, cells));
    }

    /** Null when every arrangement fits its picture and the sheet, else the name of a wrong one; for the self test. */
    static String wrong() {
        for (Map.Entry<String, Board> e : BOARDS.entrySet()) for (int[] c : e.getValue().cells)
            if (c[4] < 0 || c[5] < 0 || c[4] + c[2] > e.getValue().width || c[5] + c[3] > e.getValue().height || c[0] + c[2] > 256 || c[1] + c[3] > 256) return e.getKey();
        return null;
    }

    private Previews() {}

    private static boolean matches(Slot s, String name) {
        return name.indexOf('/') < 0 ? s.name().equals(name) : s.toString().startsWith(name + ".png");
    }

    /** The slots shown first for a part, of those present (null = all). */
    private static List<Slot> chosen(Part part, Set<Integer> present) {
        List<Slot> all = new ArrayList<Slot>(part.own);
        for (Part c : part.children) all.addAll(c.own);
        List<Slot> out = new ArrayList<Slot>();
        String featured = FEATURED.get(part.id);
        if (featured != null) for (String name : featured.split(" ")) for (Slot s : all)
            if (matches(s, name) && s.picture() && (present == null || present.contains(s.id)) && !out.contains(s) && out.size() < SHOWN) out.add(s);
        int most = featured == null ? SHOWN : 1;
        for (Slot s : all) if (out.size() < most && s.picture() && (present == null || present.contains(s.id)) && !out.contains(s)) out.add(s);
        return out;
    }

    static List<Integer> slots(Part part, Catalogue catalogue, Set<Integer> present) {
        List<Integer> out = new ArrayList<Integer>();
        for (Slot s : chosen(part, present)) out.add(s.id);
        if (out.isEmpty() && part.hasPictures()) for (int id : new java.util.TreeSet<Integer>(present)) {
            // unicode pages and colour maps are only known by what packs have
            Slot s = catalogue.slot(id);
            if (s != null && s.picture() && out.size() < SHOWN) out.add(id);
        }
        return out;
    }

    static List<Shot> plan(Part part, Catalogue catalogue, Grouper.Found f, List<Slot> extra) {
        List<Shot> out = new ArrayList<Shot>();
        if (!part.hasPictures()) return out;
        Set<Integer> present = new HashSet<Integer>();
        for (Slot s : f.prints.keySet()) present.add(s.id);
        boolean plain = f.pack == Reader.VANILLA;
        for (int world = 0; world < 2; world++) {
            boolean here = f.layerWorlds.contains(world);
            if (!here && !(plain && world == 0 && part.covers(catalogue.sky(0)))) continue;
            long key = Hash.mix(Hash.of(f.pack.path()), f.pack.file.length() * 31 + f.pack.file.lastModified() + world);
            // an end sky has no times of day
            out.add(new Shot(world == 1 ? "End" : "Noon", f.pack, f.listing, null, null, 0, 0, world, 12, Hash.mix(key, 12)));
            if (world == 0) out.add(new Shot("Midnight", f.pack, f.listing, null, null, 0, 0, world, 0, Hash.mix(key, 24)));
        }
        List<Slot> show = new ArrayList<Slot>();
        for (int id : slots(part, catalogue, present)) show.add(catalogue.slot(id));
        // the picture that tells two looks apart comes first, but hearts are known by the health hearts; among the blocks
        // it takes the place of the planks and then the cobblestone, so stone, grass and wool are always there
        int place = show.size() - 2;
        for (Slot s : extra) if (!show.contains(s)) {
            if (part.id.equals("blocks") && place > 0) show.set(place--, s);
            else show.add(!show.isEmpty() && part.id.equals("hearts") ? 1 : 0, s);
        }
        while (show.size() + out.size() > SHOWN) show.remove(show.size() - 1);
        for (Slot s : show) {
            Print p = f.prints.get(s);
            if (p == null) continue;
            String path = f.path(s);
            Board b = s.view == null ? null : BOARDS.get(s.part.id);
            int[][] cells = b != null ? b.cells : s.view == null ? null : new int[][] {{s.view[0][0], s.view[0][1], s.view[0][2], s.view[0][3], 0, 0}};
            long key = Hash.mix(Hash.mix(p.a, p.b), Hash.of(s.toString()));
            // the kind of file matters too: a strip is cut to its first frame
            key = Hash.mix(key, p.fileWidth * 31L + p.fileHeight);
            Shot shot = new Shot(b != null ? b.label : label(s.name()), f.pack, f.listing, path, cells, b != null ? b.width : cells == null ? 0 : cells[0][2],
                    b != null ? b.height : cells == null ? 0 : cells[0][3], 0, 0, key);
            shot.inverts = s.inverts();
            out.add(shot);
        }
        return Collections.unmodifiableList(out);
    }

    private static String label(String name) {
        StringBuilder b = new StringBuilder(name.replace('_', ' '));
        if (b.length() > 0) b.setCharAt(0, Character.toUpperCase(b.charAt(0)));
        return b.toString();
    }

    /** Draws the pictures of a look, from the cache where possible. */
    static List<Picture> draw(List<Shot> shots, Reader reader, Store store, Request request) {
        List<Picture> out = new ArrayList<Picture>();
        Reader.Source source = null;
        try {
            for (Shot s : shots) {
                if (request != null && request.cancelled()) break;
                Png p = store.thumb(s.key);
                if (p == null) {
                    if (source == null) source = reader.new Source(s.pack);
                    try {
                        p = s.path == null ? SkyPainter.paint(reader, source, store, s.listing.sky[s.world], s.hour) : s.cells == null ? single(source.picture(s.path)) : assemble(s.inverts ? Print.inverting(source.picture(s.path)) : source.picture(s.path), s);
                    } catch (IOException | RuntimeException broken) {
                        // the others can still be shown
                        continue;
                    }
                    store.thumb(s.key, p);
                }
                if (s.path == null && !out.isEmpty() && same(out.get(out.size() - 1), p)) continue;
                out.add(new Picture(s.label, p.width, p.height, p.argb));
            }
        } catch (IOException gone) {
            // the pack was moved or deleted
        } finally {
            if (source != null) source.close();
        }
        return Collections.unmodifiableList(out);
    }

    private static boolean same(Picture a, Png b) {
        return a.width == b.width && a.height == b.height && java.util.Arrays.equals(a.argb, b.argb);
    }

    private static Png single(Png p) {
        // animations are strips of square frames
        int h = p.height > p.width && p.height % p.width == 0 ? p.width : p.height;
        return fit(p.argb, p.width, p.width, h, SINGLE);
    }

    private static Png assemble(Png sheet, Shot s) {
        int scale = Math.max(1, Math.round(sheet.width / 256f));
        int w = s.width * scale, h = s.height * scale;
        int[] out = new int[w * h];
        for (int[] c : s.cells) for (int y = 0; y < c[3] * scale; y++) {
            int sy = Math.min(sheet.height - 1, (int) ((c[1] + (y + 0.5) / scale) * sheet.height / 256));
            int row = (c[5] * scale + y) * w + c[4] * scale;
            for (int x = 0; x < c[2] * scale; x++) {
                int sx = Math.min(sheet.width - 1, (int) ((c[0] + (x + 0.5) / scale) * sheet.width / 256));
                out[row + x] = over(sheet.argb[sy * sheet.width + sx], out[row + x]);
            }
        }
        return fit(out, w, w, h, WIDE);
    }

    /** A drawn area put together as the game shows it; what lies outside the area comes from the sheet around it. */
    static Picture board(Texture t, Drawing d, Png around) {
        Board b = BOARDS.get(t.part.id);
        int scale = Math.max(1, d.width() / t.unitsWide), bw = b == null ? t.unitsWide : b.width, bh = b == null ? t.unitsHigh : b.height;
        int[][] cells = b == null ? new int[][] {{t.left, t.top, bw, bh, 0, 0}} : b.cells;
        int w = bw * scale, h = bh * scale;
        int[] out = new int[w * h];
        for (int[] c : cells) for (int y = 0; y < c[3] * scale; y++) for (int x = 0; x < c[2] * scale; x++) {
            int dx = (c[0] - t.left) * scale + x, dy = (c[1] - t.top) * scale + y, at = (c[5] * scale + y) * w + c[4] * scale + x;
            int v = d.editable(dx, dy) ? d.pixel(0, dx, dy) : around == null || b == null ? 0 : Drawing.at(around, c[0] + (x + 0.5) / scale, c[1] + (y + 0.5) / scale);
            out[at] = over(v, out[at]);
        }
        return new Picture(t.label, w, h, out);
    }

    static int over(int top, int below) {
        int a = top >>> 24, b = below >>> 24;
        if (a == 255 || b == 0) return top;
        if (a == 0) return below;
        int rest = b * (255 - a) / 255, all = a + rest, out = all << 24;
        for (int s = 0; s < 24; s += 8) out |= ((top >> s & 255) * a + (below >> s & 255) * rest) / all << s;
        return out;
    }

    /** The top-left w x h of a picture, averaged down when it is larger than {@code max}; never enlarged. */
    static Png fit(int[] px, int stride, int w, int h, int max) {
        int longest = Math.max(w, h);
        int ow = longest <= max ? w : Math.max(1, Math.round(w * (float) max / longest)), oh = longest <= max ? h : Math.max(1, Math.round(h * (float) max / longest));
        int[] out = new int[ow * oh];
        for (int y = 0; y < oh; y++) for (int x = 0; x < ow; x++)
            out[y * ow + x] = average(px, stride, (int) ((long) x * w / ow), (int) ((long) y * h / oh), Math.max(1, (int) ((long) (x + 1) * w / ow - (long) x * w / ow)),
                    Math.max(1, (int) ((long) (y + 1) * h / oh - (long) y * h / oh)));
        return new Png(ow, oh, out);
    }

    static Png shrink(Png p, int w, int h) {
        int kx = p.width / w, ky = p.height / h;
        int[] out = new int[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) out[y * w + x] = average(p.argb, p.width, x * kx, y * ky, kx, ky);
        return new Png(w, h, out);
    }

    static int average(int[] px, int stride, int x0, int y0, int w, int h) {
        if (w == 1 && h == 1) return px[y0 * stride + x0];
        long a = 0, r = 0, g = 0, b = 0;
        for (int y = y0; y < y0 + h; y++) for (int x = x0; x < x0 + w; x++) {
            int v = px[y * stride + x], al = v >>> 24;
            a += al;
            r += (v >> 16 & 255) * al;
            g += (v >> 8 & 255) * al;
            b += (v & 255) * al;
        }
        if (a == 0) return 0;
        return (int) (a / (w * h)) << 24 | (int) (r / a) << 16 | (int) (g / a) << 8 | (int) (b / a);
    }
}
