package dev.luka.module.render;

/**
 * Which Sound Tweaks slider each 26.x sound event belongs to. The sliders are the 1.8.9 ones; the names are 26.x sound
 * event ids (without "minecraft:"). Hurt and death sounds leave their creature's family for the hurt sliders; the narrow
 * creature groups win over Creature voices.
 */
public final class SoundGroups {
    public static final String PLAYERS_HURT = "Players getting hurt";
    public static final String MOBS_HURT = "Mobs getting hurt";
    public static final String BOW = "Bow and arrow";
    public static final String DING = "Arrow hit ding";
    public static final String BLASTS = "Blasts and fuses";
    public static final String STEPS = "Footsteps";
    public static final String DIGGING = "Mining and building";
    public static final String LIQUIDS = "Water and lava";
    public static final String FIRE = "Fire and sizzling";
    public static final String WEATHER = "Weather and caves";
    public static final String PORTALS = "Nether portals";
    public static final String CONTAINERS = "Chests and doors";
    public static final String REDSTONE = "Redstone parts";
    public static final String MENU = "Menu clicks";
    public static final String ANVILS = "Anvils";
    public static final String EATING = "Eating and drinking";
    public static final String POTIONS = "Splash potions";
    public static final String PICKUPS = "Item pickups";
    public static final String BROKEN = "Broken tools";
    public static final String XP = "Experience";
    public static final String FIREWORKS = "Fireworks";
    public static final String MINECARTS = "Minecarts";
    public static final String NOTES = "Note blocks";
    public static final String CREATURES = "Creature voices";
    public static final String VILLAGERS = "Villagers";
    public static final String ENDERMEN = "Endermen";
    public static final String BOSSES = "Bosses";
    public static final String MUSIC = "Background music";
    public static final String RECORDS = "Jukebox records";

    private SoundGroups() { }

    /** The built-in name to slider-label table for names a plain table can place. */
    public static NameTable<String> table() {
        NameTable<String> t = new NameTable<>();
        // combat
        t.startingWith("entity.player.hurt", PLAYERS_HURT);
        t.whole("entity.player.death", PLAYERS_HURT);
        t.whole("entity.player.small_fall", PLAYERS_HURT);
        t.whole("entity.player.big_fall", PLAYERS_HURT);
        t.startingWith("entity.player.attack.", PLAYERS_HURT);
        t.whole("entity.generic.hurt", MOBS_HURT);
        t.whole("entity.generic.death", MOBS_HURT);
        t.whole("entity.generic.small_fall", MOBS_HURT);
        t.whole("entity.generic.big_fall", MOBS_HURT);
        t.whole("entity.arrow.shoot", BOW);
        t.whole("entity.arrow.hit", BOW);
        t.startingWith("item.crossbow.", BOW);
        t.whole("entity.arrow.hit_player", DING);
        t.whole("entity.generic.explode", BLASTS);
        t.whole("entity.tnt.primed", BLASTS);
        t.whole("entity.creeper.primed", BLASTS);
        // world
        t.startingWith("block.water.", LIQUIDS);
        t.startingWith("block.lava.", LIQUIDS);
        t.startingWith("block.bubble_column.", LIQUIDS);
        t.startingWith("item.bucket.", LIQUIDS);
        t.whole("entity.generic.splash", LIQUIDS);
        t.whole("entity.generic.swim", LIQUIDS);
        t.startingWith("entity.player.splash", LIQUIDS);
        t.whole("entity.player.swim", LIQUIDS);
        t.startingWith("block.fire.", FIRE);
        t.whole("item.flintandsteel.use", FIRE);
        t.whole("item.firecharge.use", FIRE);
        t.whole("entity.generic.extinguish_fire", FIRE);
        t.whole("block.lava.extinguish", FIRE);
        t.whole("entity.generic.burn", FIRE);
        t.startingWith("weather.", WEATHER);
        t.startingWith("ambient.", WEATHER);
        t.startingWith("entity.lightning_bolt.", WEATHER);
        t.startingWith("block.portal.", PORTALS);
        // blocks and items
        t.startingWith("block.chest.", CONTAINERS);
        t.startingWith("block.ender_chest.", CONTAINERS);
        t.startingWith("block.barrel.", CONTAINERS);
        t.startingWith("block.shulker_box.", CONTAINERS);
        t.startingWith("block.piston.", REDSTONE);
        t.whole("block.lever.click", REDSTONE);
        t.startingWith("block.comparator.", REDSTONE);
        t.startingWith("block.tripwire.", REDSTONE);
        t.startingWith("block.dispenser.", REDSTONE);
        t.startingWith("ui.", MENU);
        t.startingWith("block.anvil.", ANVILS);
        t.whole("entity.generic.eat", EATING);
        t.whole("entity.generic.drink", EATING);
        t.whole("entity.player.burp", EATING);
        t.whole("item.honey_bottle.drink", EATING);
        t.startingWith("entity.splash_potion.", POTIONS);
        t.startingWith("entity.lingering_potion.", POTIONS);
        t.whole("entity.item.pickup", PICKUPS);
        t.whole("entity.item.break", BROKEN);
        t.whole("entity.experience_orb.pickup", XP);
        t.whole("entity.player.levelup", XP);
        t.whole("entity.experience_bottle.throw", XP);
        t.startingWith("entity.firework_rocket.", FIREWORKS);
        t.startingWith("entity.minecart.", MINECARTS);
        t.startingWith("block.note_block.", NOTES);
        // creatures: the narrower families are longer starts, so they beat "entity."
        t.startingWith("entity.", CREATURES);
        t.startingWith("entity.villager.", VILLAGERS);
        t.startingWith("entity.wandering_trader.", VILLAGERS);
        t.startingWith("entity.enderman.", ENDERMEN);
        t.startingWith("entity.ender_dragon.", BOSSES);
        t.startingWith("entity.wither.", BOSSES);
        // music
        t.startingWith("music.", MUSIC);
        t.startingWith("music_disc.", RECORDS);
        return t;
    }

    /** The slider label for a sound name (no namespace, lower case), or null when no slider covers it. */
    public static String groupFor(NameTable<String> table, String name) {
        String hit = table.find(name);
        // block sounds come as block.<kind>.<what>: steps, mining and building, and doors / gates / buttons / plates
        if (name.startsWith("block.") && (hit == null || hit == CREATURES)) {
            if (name.endsWith(".step") || name.endsWith(".fall")) return STEPS;
            if (name.endsWith(".break") || name.endsWith(".place") || name.endsWith(".hit")) return DIGGING;
            if (name.contains("door.") || name.contains("fence_gate.")) return CONTAINERS;
            if (name.contains("button.") || name.contains("pressure_plate.")) return REDSTONE;
        }
        // hurt and death sounds of ordinary creatures (bosses keep theirs, players have their own slider)
        if (name.startsWith("entity.") && hit != PLAYERS_HURT && hit != BOSSES && !name.startsWith("entity.player.")
                && (name.endsWith(".death") || name.endsWith(".hurt") || name.contains(".hurt_"))) {
            return MOBS_HURT;
        }
        return hit;
    }
}
