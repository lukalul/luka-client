package dev.luka.module.render;

import dev.luka.module.Module;
import dev.luka.setting.Setting;
import java.io.File;
import java.io.IOException;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.Identifier;

/**
 * A volume mixer on top of vanilla's sound categories: one slider per kind of sound (0..200 %), plus a rules file for single
 * sounds (config/luka-soundtweaks.txt). The factor for a sound name is cached per name and the cache is dropped whenever a
 * slider or the rules change. The hooks are in dev.luka.mixin.render.SoundEngineMixin and ChannelMixin.
 */
public final class SoundTweaks extends Module {
    private static SoundTweaks instance;
    private static final String RULES_PATH = "config" + File.separator + "luka-soundtweaks.txt";
    /** Client ticks between two looks at the rules file (about five seconds). */
    private static final int RULES_POLL_TICKS = 100;
    /** The loudest gain a boosted sound may reach (200 % of a full-volume sound, with room for category volume). */
    public static final float CEILING = 4f;

    private final Map<String, Setting.Slider> byLabel = new HashMap<>();
    private final Setting.Toggle louder = add(new Setting.Toggle("Allow above 100 %", false,
            "Boosted sounds can pass vanilla's loudest; restart a sound to hear it"));
    private final Setting.Slider[] sliders;

    {
        slider(SoundGroups.PLAYERS_HURT, "Damage, attack, fall and death sounds of players.");
        slider(SoundGroups.MOBS_HURT, "Damage and death sounds of animals and monsters.");
        slider(SoundGroups.BOW, "Drawing and releasing a bow or crossbow, arrows landing.");
        slider(SoundGroups.DING, "The chime when your arrow strikes a player.");
        slider(SoundGroups.BLASTS, "Explosions and the hiss before TNT or a creeper goes off.");
        slider(SoundGroups.STEPS, "Walking and running on any surface.");
        slider(SoundGroups.DIGGING, "Breaking, hitting and placing blocks.");
        slider(SoundGroups.LIQUIDS, "Splashing, swimming, buckets and flowing liquids.");
        slider(SoundGroups.FIRE, "Flames, lighting fires, fire charges, things being put out.");
        slider(SoundGroups.WEATHER, "Rain, thunder and eerie cave noises.");
        slider(SoundGroups.PORTALS, "Portal hum and the travel whoosh.");
        slider(SoundGroups.CONTAINERS, "Opening and shutting containers, doors and gates.");
        slider(SoundGroups.REDSTONE, "Pistons, levers, buttons, pressure plates and dispensers.");
        slider(SoundGroups.MENU, "Clicking buttons in menus.");
        slider(SoundGroups.ANVILS, "Using, dropping and breaking anvils.");
        slider(SoundGroups.EATING, "Munching, gulping and the burp after.");
        slider(SoundGroups.POTIONS, "Thrown potions shattering.");
        slider(SoundGroups.PICKUPS, "The pop when you collect an item.");
        slider(SoundGroups.BROKEN, "A tool or piece of armour wearing out.");
        slider(SoundGroups.XP, "XP orbs and levelling up.");
        slider(SoundGroups.FIREWORKS, "Launch, burst and crackle.");
        slider(SoundGroups.MINECARTS, "Rolling carts.");
        slider(SoundGroups.NOTES, "Every note block instrument.");
        slider(SoundGroups.CREATURES, "Idle, attack and step noises of all animals and monsters.");
        slider(SoundGroups.VILLAGERS, "Villager chatter and trading; overrides Creature voices.");
        slider(SoundGroups.ENDERMEN, "Endermen noises; overrides Creature voices.");
        slider(SoundGroups.BOSSES, "Ender dragon and wither; overrides Creature voices.");
        slider(SoundGroups.MUSIC, "The game's soundtrack.");
        slider(SoundGroups.RECORDS, "Music discs.");
        sliders = byLabel.values().toArray(new Setting.Slider[0]);
    }

    private final NameTable<String> groups = SoundGroups.table();
    private volatile NameTable<Float> rules = new NameTable<>();
    private volatile int rulesVersion;
    private final ConcurrentHashMap<String, Float> factors = new ConcurrentHashMap<>();
    private volatile int factorsStamp;
    private int ticksToRulesCheck;
    private long rulesSeenTime = Long.MIN_VALUE;
    private long rulesSeenSize = -1;

    public SoundTweaks() {
        super("SoundTweaks", "UTILITY", "Volume sliders for each kind of sound, plus a rules file for single sounds", true);
        instance = this;
    }

    public static SoundTweaks active() {
        SoundTweaks m = instance;
        return m != null && m.enabled() ? m : null;
    }

    private void slider(String label, String tip) {
        byLabel.put(label, add(new Setting.Slider(label, 100, 0, 200, 5, tip)));
    }

    /** The volume a sound should play at, from vanilla's finished volume. */
    public static float adjust(float vanilla, SoundInstance sound) {
        SoundTweaks m = active();
        if (m == null || sound == null) return vanilla;
        try {
            float f = m.factor(sound);
            if (f == 1f) return vanilla;
            return Math.max(0f, Math.min(m.louder.on() ? CEILING : 1f, vanilla * f));
        } catch (Throwable t) {
            dev.luka.Luka.report("SoundTweaks volume", t);
            return vanilla;
        }
    }

    /** The volume multiplier for a sound (1 = unchanged). */
    private float factor(SoundInstance sound) {
        Identifier id = sound.getIdentifier();
        if (id == null) return 1f;
        String name = id.getPath().toLowerCase(Locale.ROOT);
        int stamp = stamp();
        if (stamp != factorsStamp) {
            factors.clear();
            factorsStamp = stamp;
        }
        Float cached = factors.get(name);
        if (cached != null) return cached;
        float f = compute(name) / 100f;
        factors.put(name, f);
        return f;
    }

    private float compute(String name) {
        Float rule = rules.find(name);
        if (rule != null) return rule;
        String label = SoundGroups.groupFor(groups, name);
        Setting.Slider s = label == null ? null : byLabel.get(label);
        return s == null ? 100f : s.get();
    }

    private int stamp() {
        int h = rulesVersion;
        for (Setting.Slider s : sliders) h = h * 31 + Float.floatToIntBits(s.get());
        return h;
    }

    @Override
    public void tick() {
        if (--ticksToRulesCheck > 0) return;
        ticksToRulesCheck = RULES_POLL_TICKS;
        try {
            checkRules();
        } catch (Throwable error) {
            dev.luka.Luka.report("SoundTweaks rules file", error);
        }
    }

    private void checkRules() throws IOException {
        if (mc.gameDirectory == null) return;
        File file = new File(mc.gameDirectory, RULES_PATH);
        if (!file.isFile()) {
            if (!rules.isEmpty()) {
                rules = new NameTable<>();
                rulesVersion++;
            }
            rulesSeenTime = Long.MIN_VALUE;
            rulesSeenSize = -1;
            File dir = file.getParentFile();
            if (dir != null && !dir.isDirectory()) dir.mkdirs();
            Files.write(file.toPath(), RuleLines.EXPLANATION.getBytes(StandardCharsets.UTF_8));
            return;
        }
        long time = file.lastModified();
        long size = file.length();
        if (time == rulesSeenTime && size == rulesSeenSize) return;
        rulesSeenTime = time;
        rulesSeenSize = size;
        List<String> lines;
        try {
            lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        } catch (MalformedInputException notUtf8) {
            lines = Files.readAllLines(file.toPath(), StandardCharsets.ISO_8859_1);
        }
        rules = RuleLines.parse(lines);
        rulesVersion++;
    }
}
