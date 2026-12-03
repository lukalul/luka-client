package dev.luka.module.info;

import dev.luka.module.HudModule;
import dev.luka.setting.Setting;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * HCF cooldown list (estimated on your side): ender pearl, combat tag and golden apple. Pearls are spotted as they appear,
 * combat tag starts when you attack a player or the server reports a player damaged you, and a golden apple timer starts
 * when one you were eating is used up. Servers can also hand over their own timers ({@link #serverTimer}), which the
 * Apollo work is meant to feed.
 */
public final class CooldownsModule extends HudModule {
    private static final int PEARL = 0, TAG = 1, GAPPLE = 2;
    private static final String[] NAMES = {"Ender Pearl", "Combat Tag", "Golden Apple"};
    private static final String[] SAMPLES = {"Ender Pearl 12.3s", "Combat Tag 24s", "Golden Apple 6.5s"};

    private final Setting.Toggle pearlOn = add(Setting.grouped("Ender pearl", new Setting.Toggle("Ender pearl", true, "Show a timer after you throw an ender pearl")));
    private final Setting.Slider pearlTime = add(Setting.grouped("Ender pearl", new Setting.Slider("Ender pearl time (s)", 16, 1, 60, 1, "How long the server blocks pearls (strafepvp: 16)")));
    private final Setting.Toggle tagOn = add(Setting.grouped("Combat tag", new Setting.Toggle("Combat tag", true, "Show a timer after you hit or get hit by a player")));
    private final Setting.Slider tagTime = add(Setting.grouped("Combat tag", new Setting.Slider("Combat tag time (s)", 30, 1, 120, 1, "How long combat tag lasts on your server")));
    private final Setting.Toggle gappleOn = add(Setting.grouped("Golden apple", new Setting.Toggle("Golden apple", true, "Show a timer after you eat a golden apple")));
    private final Setting.Slider gappleTime = add(Setting.grouped("Golden apple", new Setting.Slider("Golden apple time (s)", 10, 1, 60, 1, "How long the server blocks golden apples")));

    private final OwnPearls pearls = new OwnPearls();
    /** Game tick at which each timer runs out (0: not running). */
    private final long[] endsAt = new long[3];
    /** Timers the server sent by name, with the tick they end. */
    private final Map<String, Long> server = new LinkedHashMap<>();
    private final List<String> rows = new ArrayList<>();
    private long now;
    private Object lastLevel;
    private int prevSlot = -1, prevCount, sinceGappleUse = 100;
    private boolean prevGapple;

    public CooldownsModule() { super("Cooldowns", "HCF timers: pearl, combat tag, golden apple", false, 0.62f, 0.62f); }

    /** A timer from the server (for example through Apollo): shown as "name 12.3s" until it runs out; 0 ticks removes it. */
    public void serverTimer(String name, int ticks) {
        if (name == null || name.isEmpty()) return;
        if (ticks <= 0) server.remove(name);
        else server.put(name, now + ticks);
    }

    void attacked(Entity target) {
        if (enabled() && tagOn.on() && target instanceof Player) start(TAG, tagTime);
    }

    void damaged(int entityId, int causeId) {
        if (!enabled() || !tagOn.on() || mc.player == null || mc.level == null) return;
        if (entityId != mc.player.getId() || causeId < 0 || causeId == entityId) return;
        if (mc.level.getEntity(causeId) instanceof Player) start(TAG, tagTime);
    }

    private void start(int slot, Setting.Slider seconds) { endsAt[slot] = now + Math.round(seconds.get() * 20); }

    @Override
    public void tick() {
        if (mc.level != lastLevel) {
            lastLevel = mc.level;
            reset();
        }
        if (!enabled() || mc.player == null || mc.level == null) {
            rows.clear();
            return;
        }
        now++;
        if (pearls.poll() > 0 && pearlOn.on()) start(PEARL, pearlTime);
        if (gappleOn.on()) pollGapple();

        rows.clear();
        boolean[] on = {pearlOn.on(), tagOn.on(), gappleOn.on()};
        for (int i = 0; i < 3; i++) {
            long left = endsAt[i] - now;
            if (on[i] && left > 0) rows.add(NAMES[i] + " " + format((int) left));
        }
        for (Iterator<Map.Entry<String, Long>> it = server.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, Long> e = it.next();
            long left = e.getValue() - now;
            if (left <= 0) it.remove();
            else rows.add(e.getKey() + " " + format((int) left));
        }
    }

    /**
     * An eat finished when a golden apple was being used in this slot and, within half a second (the server's inventory
     * update can come after you stop using it), the stack in that slot shrank or went away.
     */
    private void pollGapple() {
        ItemStack held = mc.player.getMainHandItem();
        int slot = mc.player.getInventory().getSelectedSlot();
        boolean gapple = held.getItem() == Items.GOLDEN_APPLE || held.getItem() == Items.ENCHANTED_GOLDEN_APPLE;
        if (mc.player.isUsingItem() && gapple) sinceGappleUse = 0;
        else if (sinceGappleUse < 100) sinceGappleUse++;
        if (prevGapple && slot == prevSlot && sinceGappleUse <= 10 && (!gapple || held.getCount() < prevCount)) {
            start(GAPPLE, gappleTime);
            sinceGappleUse = 100;
        }
        prevSlot = slot;
        prevGapple = gapple;
        prevCount = gapple ? held.getCount() : 0;
    }

    private void reset() {
        java.util.Arrays.fill(endsAt, 0);
        server.clear();
        now = 0;
        prevSlot = -1;
        prevCount = 0;
        prevGapple = false;
        sinceGappleUse = 100;
    }

    static String format(int ticks) {
        if (ticks < 200) {
            int tenths = (ticks + 1) / 2;
            return (tenths / 10) + "." + (tenths % 10) + "s";
        }
        return ((ticks + 19) / 20) + "s";
    }

    @Override
    protected boolean visible(boolean editor) { return editor || !rows.isEmpty(); }

    @Override
    protected void draw(GuiGraphics g, boolean editor) {
        List<String> list = rows.isEmpty() && editor ? List.of(SAMPLES) : rows;
        int y = 0, w = textWidth(SAMPLES[0]);
        for (String s : list) {
            text(g, s, 0, y, color());
            w = Math.max(w, textWidth(s));
            y += 10;
        }
        size(w, Math.max(9, y - 1));
    }
}
