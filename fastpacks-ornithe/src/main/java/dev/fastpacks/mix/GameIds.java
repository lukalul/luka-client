package dev.fastpacks.mix;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Which part a block or item name (or its old number) in a pack's rules means. */
final class GameIds {
    // "part: number name, ..."; numbers are the ones both versions use
    private static final String[] BLOCKS = {
        "blocks.beacon: 138 beacon",
        "blocks.brick: 45 brick_block, 82 clay, 108 brick_stairs, 159 stained_hardened_clay, 172 hardened_clay",
        "blocks.crops: 59 wheat, 86 pumpkin, 91 lit_pumpkin, 103 melon_block, 104 pumpkin_stem, 105 melon_stem, 127 cocoa",
        "blocks.crops: 141 carrots, 142 potatoes, 170 hay_block",
        "blocks.end: 119 end_portal, 120 end_portal_frame, 121 end_stone, 122 dragon_egg",
        "blocks.fire: 51 fire",
        "blocks.glass: 20 glass, 95 stained_glass, 102 glass_pane, 160 stained_glass_pane",
        "blocks.grass: 2 grass, 3 dirt, 60 farmland, 110 mycelium",
        "blocks.home: 26 bed, 54 chest, 63 standing_sign, 64 wooden_door, 65 ladder, 68 wall_sign, 71 iron_door, 96 trapdoor",
        "blocks.home: 130 ender_chest, 146 trapped_chest, 167 iron_trapdoor, 193 spruce_door, 194 birch_door, 195 jungle_door",
        "blocks.home: 196 acacia_door, 197 dark_oak_door",
        "blocks.ice: 78 snow_layer, 79 ice, 80 snow, 174 packed_ice",
        "blocks.lava: 10 flowing_lava, 11 lava",
        "blocks.metal: 22 lapis_block, 41 gold_block, 42 iron_block, 57 diamond_block, 133 emerald_block",
        "blocks.metal: 147 light_weighted_pressure_plate, 148 heavy_weighted_pressure_plate, 152 redstone_block, 173 coal_block",
        "blocks.misc: 19 sponge, 50 torch, 52 mob_spawner, 92 cake, 101 iron_bars, 140 flower_pot, 165 slime",
        "blocks.nether: 87 netherrack, 88 soul_sand, 89 glowstone, 90 portal, 112 nether_brick, 113 nether_brick_fence",
        "blocks.nether: 114 nether_brick_stairs, 115 nether_wart, 155 quartz_block, 156 quartz_stairs",
        "blocks.obsidian: 49 obsidian",
        "blocks.ocean: 168 prismarine, 169 sea_lantern",
        "blocks.ores: 14 gold_ore, 15 iron_ore, 16 coal_ore, 21 lapis_ore, 56 diamond_ore, 73 redstone_ore, 74 lit_redstone_ore",
        "blocks.ores: 129 emerald_ore, 153 quartz_ore",
        "blocks.plants: 6 sapling, 18 leaves, 30 web, 31 tallgrass, 32 deadbush, 37 yellow_flower, 38 red_flower",
        "blocks.plants: 39 brown_mushroom, 40 red_mushroom, 81 cactus, 83 reeds, 99 brown_mushroom_block, 100 red_mushroom_block",
        "blocks.plants: 106 vine, 111 waterlily, 161 leaves2, 175 double_plant",
        "blocks.redstone: 23 dispenser, 25 noteblock, 27 golden_rail, 28 detector_rail, 29 sticky_piston, 33 piston, 34 piston_head",
        "blocks.redstone: 36 piston_extension, 55 redstone_wire, 66 rail, 69 lever, 75 unlit_redstone_torch, 76 redstone_torch",
        "blocks.redstone: 93 unpowered_repeater, 94 powered_repeater, 123 redstone_lamp, 124 lit_redstone_lamp, 131 tripwire_hook",
        "blocks.redstone: 132 tripwire, 137 command_block, 149 unpowered_comparator, 150 powered_comparator, 151 daylight_detector",
        "blocks.redstone: 154 hopper, 157 activator_rail, 158 dropper, 178 daylight_detector_inverted",
        "blocks.sand: 12 sand, 13 gravel, 24 sandstone, 128 sandstone_stairs, 179 red_sandstone, 180 red_sandstone_stairs",
        "blocks.sand: 181 double_stone_slab2, 182 stone_slab2",
        "blocks.stone: 1 stone, 4 cobblestone, 7 bedrock, 43 double_stone_slab, 44 stone_slab, 48 mossy_cobblestone",
        "blocks.stone: 67 stone_stairs, 70 stone_pressure_plate, 77 stone_button, 97 monster_egg, 98 stonebrick",
        "blocks.stone: 109 stone_brick_stairs, 139 cobblestone_wall",
        "blocks.tnt: 46 tnt",
        "blocks.water: 8 flowing_water, 9 water",
        "blocks.wood: 5 planks, 17 log, 53 oak_stairs, 72 wooden_pressure_plate, 85 fence, 107 fence_gate",
        "blocks.wood: 125 double_wooden_slab, 126 wooden_slab, 134 spruce_stairs, 135 birch_stairs, 136 jungle_stairs",
        "blocks.wood: 143 wooden_button, 162 log2, 163 acacia_stairs, 164 dark_oak_stairs, 183 spruce_fence_gate",
        "blocks.wood: 184 birch_fence_gate, 185 jungle_fence_gate, 186 dark_oak_fence_gate, 187 acacia_fence_gate",
        "blocks.wood: 188 spruce_fence, 189 birch_fence, 190 jungle_fence, 191 dark_oak_fence, 192 acacia_fence",
        "blocks.wool: 35 wool, 171 carpet",
        "blocks.work: 47 bookshelf, 58 crafting_table, 61 furnace, 62 lit_furnace, 84 jukebox, 116 enchanting_table",
        "blocks.work: 117 brewing_stand, 118 cauldron, 145 anvil",
        "items.place: 166 barrier",
        "mobs.banner: 176 standing_banner, 177 wall_banner",
    };
    private static final String[] ITEMS = {
        "armor.chain: 302 chainmail_helmet, 303 chainmail_chestplate, 304 chainmail_leggings, 305 chainmail_boots",
        "armor.diamond: 310 diamond_helmet, 311 diamond_chestplate, 312 diamond_leggings, 313 diamond_boots",
        "armor.gold: 314 golden_helmet, 315 golden_chestplate, 316 golden_leggings, 317 golden_boots",
        "armor.horse: 417 iron_horse_armor, 418 golden_horse_armor, 419 diamond_horse_armor",
        "armor.iron: 306 iron_helmet, 307 iron_chestplate, 308 iron_leggings, 309 iron_boots",
        "armor.leather: 298 leather_helmet, 299 leather_chestplate, 300 leather_leggings, 301 leather_boots",
        "bow.arrow: 262 arrow",
        "bow.bow: 261 bow",
        "food.carrot: 396 golden_carrot",
        "food.gapple: 322 golden_apple",
        "food.meat: 319 porkchop, 320 cooked_porkchop, 349 fish, 350 cooked_fish, 363 beef, 364 cooked_beef, 365 chicken",
        "food.meat: 366 cooked_chicken, 411 rabbit, 412 cooked_rabbit, 423 mutton, 424 cooked_mutton",
        "food.other: 260 apple, 282 mushroom_stew, 297 bread, 354 cake, 357 cookie, 360 melon, 367 rotten_flesh, 391 carrot",
        "food.other: 392 potato, 393 baked_potato, 394 poisonous_potato, 400 pumpkin_pie, 413 rabbit_stew",
        "items.books: 339 paper, 340 book, 358 filled_map, 386 writable_book, 387 written_book, 395 map, 403 enchanted_book",
        "items.books: 421 name_tag",
        "items.buckets: 325 bucket, 326 water_bucket, 327 lava_bucket, 335 milk_bucket",
        "items.clock: 345 compass, 347 clock",
        "items.discs: 2256 record_13, 2257 record_cat, 2258 record_blocks, 2259 record_chirp, 2260 record_far, 2261 record_mall",
        "items.discs: 2262 record_mellohi, 2263 record_stal, 2264 record_strad, 2265 record_ward, 2266 record_11",
        "items.discs: 2267 record_wait",
        "items.drops: 287 string, 288 feather, 289 gunpowder, 334 leather, 341 slime_ball, 352 bone, 353 sugar, 369 blaze_rod",
        "items.drops: 370 ghast_tear, 372 nether_wart, 375 spider_eye, 376 fermented_spider_eye, 377 blaze_powder",
        "items.drops: 378 magma_cream, 382 speckled_melon, 414 rabbit_foot, 415 rabbit_hide",
        "items.dyes: 351 dye",
        "items.gems: 263 coal, 264 diamond, 265 iron_ingot, 266 gold_ingot, 331 redstone, 348 glowstone_dust, 371 gold_nugget",
        "items.gems: 388 emerald, 399 nether_star, 406 quartz, 409 prismarine_shard, 410 prismarine_crystals",
        "items.misc: 280 stick, 281 bowl, 295 wheat_seeds, 296 wheat, 318 flint, 336 brick, 337 clay_ball, 361 pumpkin_seeds",
        "items.misc: 362 melon_seeds, 383 spawn_egg, 405 netherbrick",
        "items.place: 321 painting, 323 sign, 324 wooden_door, 330 iron_door, 338 reeds, 355 bed, 356 repeater",
        "items.place: 379 brewing_stand, 380 cauldron, 389 item_frame, 390 flower_pot, 397 skull, 404 comparator",
        "items.place: 416 armor_stand, 425 banner, 427 spruce_door, 428 birch_door, 429 jungle_door, 430 acacia_door",
        "items.place: 431 dark_oak_door",
        "items.vehicles: 328 minecart, 329 saddle, 333 boat, 342 chest_minecart, 343 furnace_minecart, 407 tnt_minecart",
        "items.vehicles: 408 hopper_minecart, 420 lead, 422 command_block_minecart",
        "potions: 373 potion",
        "potions.bottle: 374 glass_bottle",
        // the names of the two potion models
        "potions.drink: bottle_drinkable",
        "potions.splash: bottle_splash",
        "swords.diamond: 276 diamond_sword",
        "swords.gold: 283 golden_sword",
        "swords.iron: 267 iron_sword",
        "swords.stone: 272 stone_sword",
        "swords.wood: 268 wooden_sword",
        "throwables.egg: 344 egg",
        "throwables.eye: 381 ender_eye",
        "throwables.fireball: 385 fire_charge",
        "throwables.pearl: 368 ender_pearl",
        "throwables.rocket: 401 fireworks, 402 firework_charge",
        "throwables.snowball: 332 snowball",
        "throwables.xpbottle: 384 experience_bottle",
        "tools.diamond: 277 diamond_shovel, 278 diamond_pickaxe, 279 diamond_axe, 293 diamond_hoe",
        "tools.flint: 259 flint_and_steel",
        "tools.gold: 284 golden_shovel, 285 golden_pickaxe, 286 golden_axe, 294 golden_hoe",
        "tools.iron: 256 iron_shovel, 257 iron_pickaxe, 258 iron_axe, 292 iron_hoe",
        "tools.rod: 346 fishing_rod, 398 carrot_on_a_stick",
        "tools.shears: 359 shears",
        "tools.stone: 273 stone_shovel, 274 stone_pickaxe, 275 stone_axe, 291 stone_hoe",
        "tools.wood: 269 wooden_shovel, 270 wooden_pickaxe, 271 wooden_axe, 290 wooden_hoe",
    };
    private static final Map<String, String> BLOCK = table(BLOCKS), ITEM = table(ITEMS);

    private static final Map<String, String> NUMBERS = new HashMap<String, String>();

    static {
        for (String[] lines : new String[][] {BLOCKS, ITEMS}) for (String line : lines) for (String entry : line.substring(line.indexOf(':') + 1).split(",")) {
            String[] both = entry.trim().split(" ");
            if (both.length == 2) NUMBERS.put(both[0], both[1]);
        }
    }

    /**
     * Whether a block or item in a rule is the one a texture of this name is for: "20" and "glass", "golden_sword" and
     * "gold_sword", "golden_apple" and "apple_golden".
     */
    static boolean means(String token, String texture) {
        String t = clean(token), name = NUMBERS.get(t);
        return words(name == null ? t : name).equals(words(texture));
    }

    private static java.util.Set<String> words(String name) {
        java.util.Set<String> out = new java.util.HashSet<String>();
        for (String w : name.split("_")) out.add(w.equals("golden") ? "gold" : w.equals("wooden") ? "wood" : w);
        return out;
    }

    private GameIds() {}

    private static Map<String, String> table(String[] lines) {
        Map<String, String> out = new HashMap<String, String>();
        for (String line : lines) {
            int colon = line.indexOf(':');
            for (String entry : line.substring(colon + 1).split(",")) for (String key : entry.trim().split(" ")) out.put(key, line.substring(0, colon));
        }
        return out;
    }

    private static String clean(String token) {
        String t = token.trim().toLowerCase(Locale.ROOT);
        if (t.startsWith("minecraft:")) t = t.substring(10);
        int colon = t.indexOf(':');
        return colon > 0 ? t.substring(0, colon) : t;
    }

    static Part block(Catalogue catalogue, String token) {
        String part = BLOCK.get(clean(token));
        return part == null ? null : catalogue.part(part);
    }

    static Part item(Catalogue catalogue, String token) {
        String t = clean(token), part = ITEM.get(t);
        if (part == null) part = BLOCK.get(t);
        return part == null ? null : catalogue.part(part);
    }

    static Part part(Catalogue catalogue, String name) {
        Part p = item(catalogue, name);
        return p != null ? p : block(catalogue, name);
    }
}
