package dev.luka.module.info;

import dev.luka.Luka;
import dev.luka.module.Modules;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/** What the info mixins call: your own attacks and the damage events the server sends for every entity. */
public final class InfoHooks {
    private InfoHooks() { }

    /** You attacked {@code target} (MultiPlayerGameMode.attack, just before the attack packet goes out). */
    public static void attack(Player player, Entity target) {
        Minecraft mc = Minecraft.getInstance();
        if (player == null || target == null || player != mc.player) return;
        try {
            dev.luka.module.combat.CrosshairModule.attacked();
            dev.luka.module.combat.HitboxesModule.attacked(target);
            ComboModule combo = Modules.get(ComboModule.class);
            if (combo != null) combo.attacked(target);
            ReachModule reach = Modules.get(ReachModule.class);
            if (reach != null) reach.attacked(player, target);
            CooldownsModule cooldowns = Modules.get(CooldownsModule.class);
            if (cooldowns != null) cooldowns.attacked(target);
        } catch (Throwable t) {
            Luka.report("info attack", t);
        }
    }

    /**
     * The server says an entity took damage (ClientPacketListener.handleDamageEvent, main thread). {@code causeId} and
     * {@code directId} are entity ids or -1 (the direct entity is the arrow, the cause the shooter; for a hit both are the
     * attacker).
     */
    public static void damage(int entityId, int causeId, int directId) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        try {
            ComboModule combo = Modules.get(ComboModule.class);
            if (combo != null) combo.damaged(entityId, causeId, directId);
            CooldownsModule cooldowns = Modules.get(CooldownsModule.class);
            if (cooldowns != null) cooldowns.damaged(entityId, causeId);
        } catch (Throwable t) {
            Luka.report("info damage", t);
        }
    }
}
