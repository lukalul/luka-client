package dev.luka.module.info;

import dev.luka.setting.Setting;
import net.minecraft.world.entity.Entity;

/**
 * Combo counter: hits you land on the same target in a row. A hit counts when the server reports damage to the entity
 * you just attacked (or damage it says you dealt directly). The count resets when you take damage, when you hit someone
 * else, or when the timeout passes without another hit. Display only.
 */
public final class ComboModule extends ValueHud {
    private final Setting.Slider timeout = add(new Setting.Slider("Timeout (s)", 2, 0.5f, 5, 0.5f, "The combo resets after this many seconds without landing a hit"));

    /** How long after an attack a damage event on that entity still counts as your hit. */
    private static final long CONFIRM_NS = 600_000_000L;

    private int attackedId = Integer.MIN_VALUE, targetId = Integer.MIN_VALUE, combo, shown = -1;
    private long attackedAt, lastHit;

    public ComboModule() {
        super("Combo", "Hits landed in a row on one target", 0.90f, 0.145f, "combo", "0", 50, 1, 0, RED, 3, GREEN);
    }

    void attacked(Entity target) {
        attackedId = target.getId();
        attackedAt = System.nanoTime();
    }

    void damaged(int entityId, int causeId, int directId) {
        if (mc.player == null) return;
        int me = mc.player.getId();
        if (entityId == me) { reset(); return; }
        long now = System.nanoTime();
        boolean mine = (causeId == me && directId == me) || (entityId == attackedId && now - attackedAt < CONFIRM_NS);
        if (!mine) return;
        if (entityId != targetId) combo = 0;
        targetId = entityId;
        combo++;
        lastHit = now;
        attackedId = Integer.MIN_VALUE; // one attack, one hit
    }

    private void reset() {
        combo = 0;
        targetId = Integer.MIN_VALUE;
    }

    @Override
    public void tick() {
        if (mc.player == null) reset();
        else if (combo > 0 && System.nanoTime() - lastHit > (long) (timeout.get() * 1e9)) reset();
        if (combo != shown) {
            shown = combo;
            value(combo);
        }
    }
}
