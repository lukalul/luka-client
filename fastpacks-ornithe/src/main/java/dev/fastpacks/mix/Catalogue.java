package dev.fastpacks.mix;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every part of the game a texture pack can change, and which files (or rectangles of a shared sheet) each one owns.
 *
 * <p>The table is written out by name on purpose: a name that is missing here is a name the game does not load, so junk in
 * packs ("diamond_sword - Copy.png") never shows up as a look. The self test checks the table against the game's own files.</p>
 */
public final class Catalogue {
    private static final String C = "{white,orange,magenta,light_blue,yellow,lime,pink,gray,silver,cyan,purple,blue,brown,green,red,black}";

    /**
     * "# id | label" starts a group, "- id | label" a smaller part; the other lines list files of the part above them.
     * i: items, b: blocks, e: entity, g: gui, t: textures, ~/ = the mcpatcher or optifine folder. {a,b} lists endings.
     * + only in 1.8.9, - only in 1.7.10. [x,y,w,h;...] are the rectangles the game draws ("!" = copied but never drawn).
     * a|b = b is used when a is missing.
     */
    private static final String[] TABLE = {
        "# swords | Swords",
        "- diamond | Diamond sword", "i:diamond_sword",
        "- iron | Iron sword", "i:iron_sword",
        "- gold | Golden sword", "i:gold_sword",
        "- stone | Stone sword", "i:stone_sword",
        "- wood | Wooden sword", "i:wood_sword",

        "# tools | Tools",
        "- diamond | Diamond tools", "i:diamond_{pickaxe,axe,shovel,hoe}",
        "- iron | Iron tools", "i:iron_{pickaxe,axe,shovel,hoe}",
        "- gold | Golden tools", "i:gold_{pickaxe,axe,shovel,hoe}",
        "- stone | Stone tools", "i:stone_{pickaxe,axe,shovel,hoe}",
        "- wood | Wooden tools", "i:wood_{pickaxe,axe,shovel,hoe}",
        "- rod | Fishing rod", "i:fishing_rod_{uncast,cast} i:carrot_on_a_stick",
        "- flint | Flint and steel", "i:flint_and_steel",
        "- shears | Shears", "i:shears",

        "# bow | Bow and arrows",
        "- bow | Bow", "i:bow_{standby,pulling_0,pulling_1,pulling_2}",
        "- arrow | Arrow", "i:arrow e:arrow",

        "# armor | Armor",
        "- diamond | Diamond armor", "i:diamond_{helmet,chestplate,leggings,boots} t:models/armor/diamond_layer_{1,2}",
        "- iron | Iron armor", "i:iron_{helmet,chestplate,leggings,boots} t:models/armor/iron_layer_{1,2}",
        "- gold | Golden armor", "i:gold_{helmet,chestplate,leggings,boots} t:models/armor/gold_layer_{1,2}",
        "- chain | Chain armor", "i:chainmail_{helmet,chestplate,leggings,boots} t:models/armor/chainmail_layer_{1,2}",
        "- leather | Leather armor", "i:leather_{helmet,chestplate,leggings,boots} t:models/armor/leather_layer_{1,2}",
        "i:leather_{helmet,chestplate,leggings,boots}_overlay t:models/armor/leather_layer_{1,2}_overlay",
        "- slots | Empty armor slots", "i:empty_armor_slot_{helmet,chestplate,leggings,boots}",
        "- horse | Horse armor", "i:{diamond,gold,iron}_horse_armor e:horse/armor/horse_armor_{diamond,gold,iron}",

        "# food | Golden apples and food",
        "- gapple | Golden apple", "i:apple_golden",
        "- carrot | Golden carrot", "i:carrot_golden",
        "- meat | Meat and fish", "i:beef_{cooked,raw} i:porkchop_{cooked,raw} i:chicken_{cooked,raw} +i:mutton_{cooked,raw}",
        "+i:rabbit_{cooked,raw} i:fish_cod_{cooked,raw} i:fish_salmon_{cooked,raw} i:fish_{clownfish,pufferfish}_raw",
        "- other | Other food", "i:apple i:bread i:cookie i:melon i:carrot i:potato i:potato_{baked,poisonous} i:pumpkin_pie",
        "i:mushroom_stew +i:rabbit_stew i:cake i:rotten_flesh",

        "# potions | Potions",
        "- splash | Splash potion", "i:potion_bottle_splash",
        "- drink | Drinkable potion", "i:potion_bottle_drinkable",
        "- liquid | Potion liquid", "i:potion_overlay",
        "- bottle | Empty bottle", "i:potion_bottle_empty",

        "# throwables | Pearls and throwables",
        "- pearl | Ender pearl", "i:ender_pearl",
        "- snowball | Snowball", "i:snowball",
        "- egg | Egg", "i:egg",
        "- xpbottle | Bottle o' enchanting", "i:experience_bottle",
        "- eye | Eye of ender", "i:ender_eye",
        "- fireball | Fire charge", "i:fireball",
        "- rocket | Fireworks", "i:fireworks i:fireworks_charge i:fireworks_charge_overlay",

        "# items | Other items",
        "- gems | Ingots and gems", "i:{diamond,emerald,iron_ingot,gold_ingot,gold_nugget,coal,charcoal,quartz,redstone_dust,ruby}",
        "i:{nether_star,glowstone_dust} +i:prismarine_{crystals,shard}",
        "- dyes | Dyes", "i:dye_powder_" + C,
        "- discs | Music discs", "i:record_{11,13,blocks,cat,chirp,far,mall,mellohi,stal,strad,wait,ward}",
        "- books | Books and maps", "i:book_{normal,enchanted,writable,written} i:paper i:map_{empty,filled} i:name_tag",
        "- buckets | Buckets", "i:bucket_{empty,water,lava,milk}",
        "- vehicles | Boat, minecarts, saddle", "i:boat i:minecart_{normal,chest,furnace,hopper,tnt,command_block} i:saddle i:lead",
        "- drops | Mob drops and brewing", "i:{blaze_powder,blaze_rod,bone,feather,ghast_tear,gunpowder,leather,magma_cream,melon_speckled,slimeball}",
        "i:{spider_eye,spider_eye_fermented,string,sugar,nether_wart} +i:rabbit_{foot,hide}",
        "- place | Things to place", "i:{bed,brewing_stand,cauldron,comparator,repeater,door_iron,door_wood,flower_pot,hopper,item_frame,painting,reeds,sign}",
        "+i:door_{acacia,birch,dark_oak,jungle,spruce} +i:wooden_armorstand -i:skull_{creeper,skeleton,steve,wither,zombie}",
        "+i:banner_{base,overlay} +i:barrier",
        "- clock | Clock and compass", "i:clock i:compass",
        "- misc | Everything else", "i:{bowl,brick,clay_ball,flint,netherbrick,quiver,stick,wheat,seeds_melon,seeds_pumpkin,seeds_wheat,spawn_egg,spawn_egg_overlay}",

        "# glint | Enchantment glint", "t:misc/enchanted_item_glint",

        "# hearts | Hearts",
        "- normal | Health hearts", "g:icons[16,0,18,9;52,0,36,9]",
        "- poison | Poison hearts", "g:icons[88,0,36,9]",
        "- wither | Wither hearts", "g:icons[124,0,36,9]",
        "- absorption | Absorption hearts", "g:icons[160,0,18,9;196,0,18,9;232,0,18,9]",
        "- hardcore | Hardcore hearts", "g:icons[16,45,18,9;52,45,126,9;196,45,18,9;232,45,18,9]",
        "- mount | Horse hearts", "g:icons[52,9,18,9;88,9,18,9]",

        "# hunger | Hunger", "g:icons[16,27,18,9;52,27,72,9;133,27,9,9]",
        "# armorbar | Armor bar", "g:icons[16,9,27,9]",
        "# xpbar | XP bar",
        "- xp | XP bar", "g:icons[0,64,182,10]",
        "- jump | Horse jump bar", "g:icons[0,84,182,10]",
        "# hud | Other bars and icons",
        "- air | Air bubbles", "g:icons[16,18,18,9]",
        "- boss | Boss bar", "g:icons[0,74,182,10]",
        "- ping | Connection bars", "g:icons[0,176,20,48]",
        "- effects | Potion effect icons", "g:container/inventory[0,166,140,32;0,198,144,54]",
        "# hotbar | Hotbar", "g:widgets[0,0,182,22;0,22,24,22;!0,44,24,2]",
        "# crosshair | Crosshair", "g:icons[0,0,16,16]",

        "# buttons | Buttons and menus",
        "- buttons | Buttons", "g:widgets[0,46,200,60]",
        "- small | Language and lock buttons", "g:widgets[0,106,20,40;0,146,40,60;!200,0,56,46]",
        "- background | Menu background", "g:options_background",
        "- lists | Pack and server list icons", "g:resource_packs +g:server_selection t:misc/unknown_pack +t:misc/unknown_server",
        "- achievements | Achievements", "g:achievement/achievement_{background,icons}",
        "- book | Book", "g:book<0,0,192,192;0,192,46,26>",
        "- misc | Other menu pictures", "g:demo_background g:stream_indicator +g:spectator_widgets +g:presets/{chaos,delight,drought,isles,luck,madness,water}",

        "# inventory | Inventory and chests",
        "- survival | Inventory", "g:container/inventory[0,0,176,166]",
        "- chest | Chest", "g:container/generic_54<0,0,176,222>",
        "- crafting | Crafting table", "g:container/crafting_table<0,0,176,166>",
        "- furnace | Furnace", "g:container/furnace<0,0,176,166;176,0,25,31>",
        "- enchanting | Enchanting table", "g:container/enchanting_table<0,0,176,166;0,166,108,57;0,223,48,32>",
        "- anvil | Anvil", "g:container/anvil<0,0,176,166;0,166,110,32;176,0,28,21>",
        "- brewing | Brewing stand", "g:container/brewing_stand<0,0,176,166;176,0,21,29>",
        "- hopper | Hopper", "g:container/hopper<0,0,176,133>",
        "- dispenser | Dispenser", "g:container/dispenser<0,0,176,166>",
        "- villager | Villager", "g:container/villager<0,0,176,166;176,0,64,38>",
        "- horse | Horse inventory", "g:container/horse<0,0,176,166;0,166,90,72>",
        "- beacon | Beacon", "g:container/beacon<0,0,230,219;0,219,110,22>",
        "- creative | Creative inventory", "g:container/creative_inventory/tab_{inventory,item_search,items}<0,0,195,136>",
        "g:container/creative_inventory/tabs",
        "- stats | Statistics icons", "g:container/stats_icons",

        "# font | Font",
        "- main | Main font", "~/font/ascii|t:font/ascii",
        "- runes | Enchanting table runes", "~/font/ascii_sga|t:font/ascii_sga",
        "- unicode | Unicode pages", "@unicode",

        "# blocks | Blocks",
        "- ores | Ores", "b:{diamond,gold,iron,coal,redstone,lapis,emerald,quartz}_ore",
        "- metal | Metal and gem blocks", "b:{diamond,gold,iron,coal,redstone,lapis,emerald}_block",
        "- wool | Wool", "b:wool_colored_" + C,
        "- glass | Glass", "b:glass b:glass_" + C + " b:glass_pane_top b:glass_pane_top_" + C,
        "- wood | Planks and logs", "b:planks_{oak,spruce,birch,jungle,acacia,big_oak} b:log_{oak,spruce,birch,jungle,acacia,big_oak}",
        "b:log_{oak,spruce,birch,jungle,acacia,big_oak}_top",
        "- stone | Stone and cobble", "b:{stone,cobblestone,cobblestone_mossy,stone_slab_side,stone_slab_top,bedrock}",
        "b:stonebrick b:stonebrick_{carved,cracked,mossy} +b:stone_{andesite,diorite,granite} +b:stone_{andesite,diorite,granite}_smooth",
        "- brick | Bricks and clay", "b:brick b:clay b:hardened_clay b:hardened_clay_stained_" + C,
        "- grass | Grass and dirt", "b:grass_{top,side,side_overlay,side_snowed} b:dirt +b:coarse_dirt b:dirt_podzol_{side,top}",
        "b:mycelium_{side,top} b:farmland_{dry,wet} t:colormap/grass",
        "- sand | Sand and gravel", "b:sand b:red_sand b:gravel b:sandstone_{bottom,carved,normal,smooth,top}",
        "+b:red_sandstone_{bottom,carved,normal,smooth,top}",
        "- plants | Leaves and plants", "b:leaves_{oak,spruce,birch,jungle,acacia,big_oak} -b:leaves_{oak,spruce,birch,jungle,acacia,big_oak}_opaque",
        "b:sapling_{oak,spruce,birch,jungle,acacia,roofed_oak} b:{tallgrass,fern,deadbush,vine,waterlily,reeds,web} b:cactus_{bottom,side,top}",
        "b:double_plant_{fern,grass,paeonia,rose,syringa}_{bottom,top} b:double_plant_sunflower_{back,bottom,front,top}",
        "b:flower_{allium,blue_orchid,dandelion,houstonia,oxeye_daisy,paeonia,rose,tulip_orange,tulip_pink,tulip_red,tulip_white}",
        "b:mushroom_{brown,red,block_inside,block_skin_brown,block_skin_red,block_skin_stem} t:colormap/foliage",
        "- crops | Crops and pumpkins", "b:wheat_stage_{0,1,2,3,4,5,6,7} b:carrots_stage_{0,1,2,3} b:potatoes_stage_{0,1,2,3} b:cocoa_stage_{0,1,2}",
        "b:melon_{side,top,stem_connected,stem_disconnected} b:pumpkin_{side,top,face_on,face_off,stem_connected,stem_disconnected}",
        "b:hay_block_{side,top}",
        "- water | Water", "b:water_{still,flow}",
        "- lava | Lava", "b:lava_{still,flow}",
        "- fire | Fire", "b:fire_layer_{0,1}",
        "- tnt | TNT", "b:tnt_{side,top,bottom}",
        "- obsidian | Obsidian", "b:obsidian",
        "- nether | Nether", "b:{netherrack,nether_brick,soul_sand,glowstone,portal} b:nether_wart_stage_{0,1,2}",
        "b:quartz_block_{bottom,chiseled,chiseled_top,lines,lines_top,side,top}",
        "- end | End", "b:end_stone b:endframe_{eye,side,top} b:dragon_egg e:end_portal",
        "+- ocean | Prismarine and sponge", "b:prismarine_{bricks,dark,rough} b:sea_lantern",
        "- ice | Snow and ice", "b:{snow,ice,ice_packed}",
        "- home | Beds, doors, chests", "b:bed_{feet_end,feet_side,feet_top,head_end,head_side,head_top} b:door_{wood,iron}_{lower,upper}",
        "+b:door_{acacia,birch,dark_oak,jungle,spruce}_{lower,upper} b:trapdoor +b:iron_trapdoor b:ladder",
        "e:chest/{normal,normal_double,trapped,trapped_double,christmas,christmas_double,ender} e:sign",
        "- work | Crafting table, furnace, anvil", "b:crafting_table_{front,side,top} b:furnace_{front_off,front_on,side,top} b:anvil_base",
        "b:anvil_top_damaged_{0,1,2} b:enchanting_table_{bottom,side,top} e:enchanting_table_book b:brewing_stand b:brewing_stand_base",
        "b:cauldron_{bottom,inner,side,top} b:bookshelf b:jukebox_{side,top}",
        "- redstone | Redstone", "b:redstone_dust_{cross,cross_overlay,line,line_overlay} b:redstone_torch_{on,off} b:repeater_{on,off} b:comparator_{on,off}",
        "b:redstone_lamp_{on,off} b:piston_{bottom,inner,side,top_normal,top_sticky} b:dispenser_front_{horizontal,vertical}",
        "b:dropper_front_{horizontal,vertical} b:hopper_{inside,outside,top} b:daylight_detector_{side,top} +b:daylight_detector_inverted_top",
        "b:lever b:trip_wire b:trip_wire_source b:noteblock b:command_block",
        "b:rail_{activator,activator_powered,detector,detector_powered,golden,golden_powered,normal,normal_turned}",
        "- beacon | Beacon", "b:beacon e:beacon_beam",
        "- destroy | Breaking animation", "b:destroy_stage_{0,1,2,3,4,5,6,7,8,9}",
        "- misc | Everything else", "b:{torch_on,iron_bars,mob_spawner,flower_pot,itemframe_background,sponge} +b:sponge_wet +b:slime b:cake_{bottom,inner,side,top}",

        "# sky | Sky",
        "- world | Overworld sky", "@sky0",
        "- end | End sky", "@sky1 t:environment/end_sky",
        "- clouds | Clouds", "t:environment/clouds",
        "- rain | Rain", "t:environment/rain",
        "- snow | Snow", "t:environment/snow",
        "# sunmoon | Sun and moon",
        "- sun | Sun", "~/sky/world0/sun|t:environment/sun",
        "- moon | Moon", "~/sky/world0/moon_phases|t:environment/moon_phases",

        "# particles | Particles",
        "- sharpness | Sharpness particles", "t:particle/particles[32,64,16,16]",
        "- crit | Crit particles", "t:particle/particles[16,64,16,16]",
        "- potion | Potion particles", "t:particle/particles[0,128,128,32]",
        "- bobber | Fishing bobber", "t:particle/particles[16,32,16,16]",
        "- smoke | Smoke, clouds and dust", "t:particle/particles[0,0,128,16]",
        "- fire | Flames and lava", "t:particle/particles[0,48,32,16]",
        "- hearts | Hearts and villagers", "t:particle/particles[0,80,64,16]",
        "- water | Water, bubbles and rain", "t:particle/particles[0,16,128,16;0,32,16,16;0,96,32,16;0,112,48,16]",
        "- fireworks | Firework sparks", "t:particle/particles[0,160,128,16;64,32,64,64]",
        "- enchant | Enchanting letters", "t:particle/particles[16,224,240,16;0,240,176,16]",
        "- note | Notes", "t:particle/particles[0,64,16,16]",
        "- explosion | Explosion", "e:explosion",
        "- footprint | Footprint", "t:particle/footprint",

        "# mobs | Mobs and entities",
        "- player | Default player skins", "e:steve +e:alex",
        "- zombie | Zombies", "e:zombie/zombie e:zombie/zombie_villager e:zombie_pigman",
        "- skeleton | Skeletons", "e:skeleton/skeleton e:skeleton/wither_skeleton",
        "- creeper | Creeper", "e:creeper/creeper e:creeper/creeper_armor",
        "- spider | Spiders", "e:spider/spider e:spider/cave_spider e:spider_eyes",
        "- ender | Enderman", "e:enderman/enderman e:enderman/enderman_eyes +e:endermite",
        "- slime | Slimes", "e:slime/slime e:slime/magmacube",
        "- nether | Blaze and ghast", "e:blaze e:ghast/ghast e:ghast/ghast_shooting",
        "- villager | Villagers and witch", "e:villager/{villager,butcher,farmer,librarian,priest,smith} e:witch",
        "- farm | Farm animals", "e:cow/cow e:cow/mooshroom e:pig/pig e:pig/pig_saddle e:sheep/sheep e:sheep/sheep_fur e:chicken",
        "+e:rabbit/{black,brown,caerbannog,gold,salt,toast,white,white_splotched}",
        "- pets | Wolves and cats", "e:wolf/{wolf,wolf_angry,wolf_collar,wolf_tame} e:cat/{black,ocelot,red,siamese}",
        "- horse | Horses", "e:horse/{donkey,mule,horse_black,horse_brown,horse_chestnut,horse_creamy,horse_darkbrown,horse_gray,horse_white,horse_skeleton,horse_zombie}",
        "e:horse/horse_markings_{blackdots,white,whitedots,whitefield}",
        "- small | Squid, bat, silverfish, guardian", "e:squid e:bat e:silverfish +e:guardian +e:guardian_elder +e:guardian_beam",
        "- golem | Golems", "e:iron_golem e:snowman",
        "- boss | Dragon and wither", "e:enderdragon/{dragon,dragon_exploding,dragon_eyes} e:wither/{wither,wither_armor,wither_invulnerable} e:endercrystal/{endercrystal,endercrystal_beam}",
        "- xporb | XP orb", "e:experience_orb",
        "- object | Boat, minecart, armor stand", "e:boat e:minecart e:lead_knot +e:armorstand/wood",
        "- painting | Paintings", "t:painting/paintings_kristoffer_zetterstrand",
        "+- banner | Banners", "e:banner_base e:banner/{base,border,bricks,circle,creeper,cross,curly_border,diagonal_left,diagonal_right,diagonal_up_left}",
        "e:banner/{diagonal_up_right,flower,gradient,gradient_up,half_horizontal,half_horizontal_bottom,half_vertical,half_vertical_right,mojang}",
        "e:banner/{rhombus,skull,small_stripes,square_bottom_left,square_bottom_right,square_top_left,square_top_right,straight_cross}",
        "e:banner/{stripe_bottom,stripe_center,stripe_downleft,stripe_downright,stripe_left,stripe_middle,stripe_right,stripe_top}",
        "e:banner/{triangle_bottom,triangle_top,triangles_bottom,triangles_top}",

        "# title | Title screen",
        "- panorama | Background", "g:title/background/panorama_{0,1,2,3,4,5}",
        "- logo | Minecraft logo", "g:title/minecraft",
        "- mojang | Loading logo", "g:title/mojang",

        "# overlays | Screen effects",
        "- pumpkin | Pumpkin on the head", "t:misc/pumpkinblur",
        "- vignette | Dark screen edges", "t:misc/vignette",
        "- underwater | Underwater", "t:misc/underwater",
        "- shadow | Entity shadow", "t:misc/shadow",
        "+- border | World border", "t:misc/forcefield",
        "- map | Map", "t:map/map_background t:map/map_icons",
        "- dither | Dither pattern", "t:effect/dither",

        "# colours | Colours and light",
        "- light | Light colours", "~/lightmap/world{0,1,-1}",
        "- custom | Custom colours", "@colours",

        "# sounds | Sounds",
        "- blocks | Digging and steps", "@sounds/dig/ @sounds/step/ @sounds/tile/ @sounds/fire/ @sounds/liquid/ @sounds/portal/ @sounds/minecart/",
        "- mobs | Mobs", "@sounds/mob/",
        "- music | Music and discs", "@sounds/music/ @sounds/records/",
        "- weather | Weather and caves", "@sounds/ambient/",
        "- player | Hits, items and clicks", "@sounds/damage/ @sounds/random/ @sounds/note/ @sounds/fireworks/ @sounds/enchant/ @sounds/entity/ @sounds/item/ @sounds/gui/",
        "@sounds.json @sounds/",

        "# texts | Texts and shaders",
        "- lang | Languages", "@lang/",
        "- texts | Splashes, credits, end poem", "@texts/",
        "- shaders | Screen shaders", "@shaders/",
    };

    /**
     * What is shown first: what players change most. The table keeps an order of its own, because a name of a shared sheet
     * means the first part that has it there. Smaller parts that are not named follow after the named ones.
     */
    private static final String[] SHOWN = {
        "swords | diamond iron stone wood gold",
        "tools | diamond iron rod stone wood gold flint shears",
        "bow |",
        "armor |",
        "throwables | pearl fireball snowball egg",
        "food |",
        "potions |",
        "particles | sharpness crit potion bobber explosion",
        "blocks | wool wood stone glass brick obsidian tnt end grass sand ores metal water lava fire destroy work home ice plants",
        "crosshair |",
        "hotbar |",
        "hearts |",
        "hunger |",
        "armorbar |",
        "xpbar |",
        "inventory | survival chest creative",
        "sky |",
        "sunmoon |",
        "glint |",
        "font |",
        "sounds | player blocks",
        "items |",
        "hud | effects",
        "buttons |",
        "overlays |",
        "mobs |",
        "title |",
        "colours |",
        "texts |",
    };

    private static void inOrder(List<Part> parts, String prefix, List<String> names) {
        final Map<String, Integer> place = new HashMap<String, Integer>();
        for (String n : names) place.put(prefix + n, place.size());
        // sorting keeps the order of those that are not named
        Collections.sort(parts, new java.util.Comparator<Part>() {
            @Override public int compare(Part a, Part b) {
                Integer x = place.get(a.id), y = place.get(b.id);
                return Integer.compare(x == null ? Integer.MAX_VALUE : x, y == null ? Integer.MAX_VALUE : y);
            }
        });
    }

    /** What a name found in a pack means: the slot and which of its alternative paths it is. */
    static final class Hit {
        final Slot slot;
        final int alternative;

        Hit(Slot slot, int alternative) {
            this.slot = slot;
            this.alternative = alternative;
        }
    }

    private static final String[] ROOTS = {"mcpatcher/", "optifine/"};
    /** The most dynamic names (sounds, languages) taken from all packs together, so a hostile pack cannot fill the memory. */
    private static final int MAX_DYNAMIC = 60000;
    private static volatile Catalogue v18, v17;

    /** True for 1.8.9, false for 1.7.10. */
    public final boolean modern;
    private final List<Part> groups = new ArrayList<Part>();
    final List<Part> all = new ArrayList<Part>();
    private final Map<String, Part> byId = new HashMap<String, Part>();
    final List<Slot> slots = new ArrayList<Slot>();
    private final Map<String, List<Hit>> byPath = new HashMap<String, List<Hit>>();
    /** Folder prefixes whose files are all taken, longest first within a group. */
    private final LinkedHashMap<String, Part> prefixes = new LinkedHashMap<String, Part>();
    private final Part[] sky = new Part[2];
    private Part unicode, colours;
    private final Map<String, List<Hit>> dynamic = new HashMap<String, List<Hit>>();
    private final Map<Integer, Slot> dynamicById = new HashMap<Integer, Slot>();
    /** Changes whenever the table does, so an old disk cache is not read with new numbers. */
    final int hash;

    /** The catalogue of a game version: true = 1.8.9, false = 1.7.10. */
    public static Catalogue of(boolean modern) {
        Catalogue c = modern ? v18 : v17;
        if (c == null) {
            synchronized (Catalogue.class) {
                c = modern ? v18 : v17;
                if (c == null) {
                    c = new Catalogue(modern);
                    if (modern) v18 = c;
                    else v17 = c;
                }
            }
        }
        return c;
    }

    private Catalogue(boolean modern) {
        this.modern = modern;
        Part group = null, part = null;
        int h = modern ? 17 : 19;
        for (String line : TABLE) {
            h = h * 31 + line.hashCode();
            boolean group0 = line.startsWith("# "), minor = line.startsWith("- ") || line.startsWith("+- ");
            if (group0 || minor) {
                boolean skip = line.startsWith("+") && !modern;
                String[] head = line.substring(line.indexOf(' ') + 1).split(" \\| ");
                if (group0) group = null;
                part = skip ? null : new Part(group0 ? head[0] : group.id + "." + head[0], head[1], group, all.size());
                if (group0) {
                    group = part;
                    groups.add(part);
                } else if (part != null) group.children.add(part);
                if (part != null) {
                    all.add(part);
                    byId.put(part.id, part);
                }
                continue;
            }
            if (part == null) continue;
            // "everything else" of a group is written after its smaller parts, but belongs to the group
            Part owner = line.startsWith("@sounds.json") ? group : part;
            for (String token : line.split(" ")) for (String name : expand(token)) file(owner, name);
        }
        hash = h;
        List<String> first = new ArrayList<String>();
        for (String line : SHOWN) {
            String[] n = line.split(" \\| ?");
            first.add(n[0]);
            Part g = byId.get(n[0]);
            if (n.length > 1) inOrder(g.children, n[0] + ".", java.util.Arrays.asList(n[1].split(" ")));
        }
        inOrder(groups, "", first);
    }

    private void file(Part part, String name) {
        if (name.startsWith("+") || name.startsWith("-")) {
            if (name.startsWith("+") != modern) return;
            name = name.substring(1);
        }
        if (name.startsWith("@")) {
            if (name.equals("@sky0")) sky[0] = part;
            else if (name.equals("@sky1")) sky[1] = part;
            else if (name.equals("@unicode")) unicode = part;
            else if (name.equals("@colours")) colours = part;
            else prefixes.put(name.substring(1), part);
            return;
        }
        int[][] view = null, copy = null;
        int at = name.indexOf('['), lt = name.indexOf('<');
        if (at > 0 || lt > 0) {
            int cut = at > 0 ? at : lt;
            List<int[]> seen = new ArrayList<int[]>(), copied = new ArrayList<int[]>();
            for (String r : name.substring(cut + 1, name.length() - 1).split(";")) {
                boolean hidden = r.startsWith("!");
                String[] n = (hidden ? r.substring(1) : r).split(",");
                int[] rect = {Integer.parseInt(n[0]), Integer.parseInt(n[1]), Integer.parseInt(n[2]), Integer.parseInt(n[3])};
                copied.add(rect);
                if (!hidden) seen.add(rect);
            }
            view = seen.toArray(new int[0][]);
            if (at > 0) copy = copied.toArray(new int[0][]);
            name = name.substring(0, cut);
        }
        List<String> paths = new ArrayList<String>();
        for (String one : name.split("\\|")) {
            if (one.startsWith("~/")) for (String root : ROOTS) paths.add(root + one.substring(2) + ".png");
            else paths.add(full(one) + ".png");
        }
        Slot slot = new Slot(slots.size(), paths.toArray(new String[0]), part, view, copy);
        slots.add(slot);
        part.own.add(slot);
        for (int i = 0; i < slot.paths.length; i++) hits(byPath, slot.paths[i]).add(new Hit(slot, i));
    }

    private static List<Hit> hits(Map<String, List<Hit>> map, String path) {
        List<Hit> list = map.get(path);
        if (list == null) map.put(path, list = new ArrayList<Hit>(1));
        return list;
    }

    private static String full(String name) {
        switch (name.length() > 1 && name.charAt(1) == ':' ? name.charAt(0) : ' ') {
            case 'i': return "textures/items/" + name.substring(2);
            case 'b': return "textures/blocks/" + name.substring(2);
            case 'e': return "textures/entity/" + name.substring(2);
            case 'g': return "textures/gui/" + name.substring(2);
            case 't': return "textures/" + name.substring(2);
            default: return name;
        }
    }

    private static List<String> expand(String token) {
        int a = token.indexOf('{');
        if (a < 0) return Collections.singletonList(token);
        int b = token.indexOf('}', a);
        List<String> out = new ArrayList<String>();
        for (String s : token.substring(a + 1, b).split(",")) out.addAll(expand(token.substring(0, a) + s + token.substring(b + 1)));
        return out;
    }

    /** The groups, in display order. */
    public List<Part> groups() {
        return Collections.unmodifiableList(groups);
    }

    /** A group or smaller part by its {@link Part#id}, or null. */
    public Part part(String id) {
        return byId.get(id);
    }

    /** Which part draws the custom sky of a world (0 overworld, 1 end). */
    Part sky(int world) {
        return sky[world];
    }

    /** What the file at {@code path} (inside assets/minecraft/) is used for; empty when the game does not load it. */
    List<Hit> lookup(String path) {
        List<Hit> fixed = byPath.get(path);
        if (fixed != null) return fixed;
        Part owner = dynamicOwner(path);
        if (owner == null) return Collections.emptyList();
        synchronized (dynamic) {
            List<Hit> known = dynamic.get(path);
            if (known != null) return known;
            if (dynamic.size() >= MAX_DYNAMIC) return Collections.emptyList();
            Slot slot = new Slot(slots.size() + dynamic.size(), new String[] {path}, owner, null, null);
            known = Collections.singletonList(new Hit(slot, 0));
            dynamic.put(path, known);
            dynamicById.put(slot.id, slot);
            return known;
        }
    }

    Slot slot(int id) {
        if (id < slots.size()) return slots.get(id);
        synchronized (dynamic) {
            return dynamicById.get(id);
        }
    }

    /** The part of the texture at {@code path}, or null; for a shared sheet the part of its first rectangle. */
    Part ownerOf(String path) {
        List<Hit> h = byPath.get(path);
        return h == null ? null : h.get(0).slot.part;
    }

    private Part dynamicOwner(String path) {
        if (path.length() > 200) return null;
        String font = "font/unicode_page_";
        int at = path.startsWith("textures/" + font) ? 9 : path.startsWith("mcpatcher/" + font) ? 10 : path.startsWith("optifine/" + font) ? 9 : -1;
        if (at > 0) {
            String page = path.substring(at + font.length());
            return page.length() == 6 && hex(page.charAt(0)) && hex(page.charAt(1)) && page.endsWith(".png") ? unicode : null;
        }
        for (String root : ROOTS) {
            if (!path.startsWith(root)) continue;
            String rest = path.substring(root.length());
            if (rest.equals("color.properties")) return colours;
            if (rest.startsWith("colormap/") && (rest.endsWith(".png") || rest.endsWith(".properties")) && junkFree(rest))
                return colourCompanion(path) == null ? colours : null;
            return null;
        }
        for (Map.Entry<String, Part> e : prefixes.entrySet()) {
            String p = e.getKey();
            if (!path.startsWith(p)) continue;
            if (!p.endsWith("/")) return path.equals(p) ? e.getValue() : null;
            boolean known = p.startsWith("sounds/") ? path.endsWith(".ogg") : p.equals("lang/") ? path.endsWith(".lang")
                    : p.equals("texts/") ? path.endsWith(".txt") : path.endsWith(".json") || path.endsWith(".fsh") || path.endsWith(".vsh");
            return known && junkFree(path) ? e.getValue() : null;
        }
        return null;
    }

    /** The part a colour map clearly belongs to ("colormap/redstone.png"): it travels with that part instead of the colours. */
    Part colourCompanion(String path) {
        for (String root : ROOTS) {
            if (!path.startsWith(root + "colormap/")) continue;
            String name = path.substring(root.length() + 9);
            int dot = name.lastIndexOf('.');
            if (dot > 0) name = name.substring(0, dot);
            if (name.equals("redstone")) return part("blocks.redstone");
            if (name.equals("water") || name.equals("swampwater") || name.startsWith("watercolor")) return part("blocks.water");
            if (name.equals("stem") || name.equals("pumpkinstem") || name.equals("melonstem")) return part("blocks.crops");
            if (name.equals("birch") || name.equals("pine") || name.equals("swampfoliage")) return part("blocks.plants");
            if (name.equals("swampgrass")) return part("blocks.grass");
        }
        return null;
    }

    /** False for the hidden files file managers leave in packs. */
    private static boolean junkFree(String path) {
        return path.charAt(path.lastIndexOf('/') + 1) != '.';
    }

    private static boolean hex(char c) {
        return c >= '0' && c <= '9' || c >= 'a' && c <= 'f';
    }
}
