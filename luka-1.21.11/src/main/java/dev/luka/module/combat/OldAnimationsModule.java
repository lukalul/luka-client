package dev.luka.module.combat;

import dev.luka.module.Module;
import dev.luka.setting.Setting;
import net.minecraft.world.InteractionHand;

/**
 * 1.7 style animations, as far as 1.21.11 allows. Block Hitting: an attack press while you block, eat or drink swings your arm
 * (client-side only, nothing is sent), and in first person the swing is laid over the use pose the way 1.7 did it (sword block
 * + swing = the blockhit animation). Health Flashing: the hearts blink from the damage cooldown like 1.7.
 *
 * <p>Not ported: the 1.7 glint (a shader/texture matter in 1.21.11), 1.7 item positions in first and third person (1.21.11 takes
 * them from the item model files: a 1.7 resource pack does this better than code), smooth sneaking (1.21.11 already lowers the
 * camera smoothly) and always swing (1.21.11 already swings on every attack click).
 */
public final class OldAnimationsModule extends Module {
    private final Setting.Toggle blockHitting = add(new Setting.Toggle("Block Hitting", true, "Swings your arm even if you're using an item."));
    private final Setting.Toggle healthFlashing = add(new Setting.Toggle("Health Flashing", true,
            "Your hearts blink the way they did in 1.7 after you take damage."));

    private static OldAnimationsModule instance;

    public OldAnimationsModule() {
        super("Old Animations", "VISUALS", "1.7 style block hitting and heart flashing", true);
        instance = this;
    }

    private static OldAnimationsModule active() {
        OldAnimationsModule m = instance;
        return m != null && m.enabled() ? m : null;
    }

    @Override
    public boolean onKey(int code) {
        if (!enabled() || !blockHitting.on() || mc.player == null || mc.screen != null) return false;
        if (!mc.player.isUsingItem() || !Combat.isAttackKey(code)) return false;
        swing();
        return false;
    }

    @Override
    public void tick() {
        // holding attack on a block while using an item keeps swinging, like 1.7 mining with a blocked sword
        if (!enabled() || !blockHitting.on() || mc.player == null || mc.screen != null) return;
        try {
            if (!mc.player.isUsingItem() || !mc.options.keyAttack.isDown()) return;
            if (mc.hitResult == null || mc.hitResult.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) return;
            if (!mc.player.swinging) swing();
        } catch (Throwable t) {
            dev.luka.Luka.report("old animations swing", t);
        }
    }

    private void swing() {
        try {
            mc.player.swing(InteractionHand.MAIN_HAND, false); // LivingEntity's: client-side only, no packet
        } catch (Throwable t) {
            dev.luka.Luka.report("old animations swing", t);
        }
    }

    /** First person: whether to lay the swing over the use pose of this hand. */
    public static boolean blockHitPose(net.minecraft.world.entity.player.Player player, float swing) {
        OldAnimationsModule m = active();
        if (m == null || !m.blockHitting.on() || swing <= 0f || player == null) return false;
        return player.isUsingItem();
    }

    /** Hud hearts: the 1.7 blink from the damage cooldown. */
    public static boolean blink(boolean vanilla) {
        OldAnimationsModule m = active();
        if (m == null || !m.healthFlashing.on()) return vanilla;
        var p = m.mc.player;
        if (p == null) return vanilla;
        int timer = p.invulnerableTime;
        return timer >= 10 && (timer / 3) % 2 == 1;
    }
}
