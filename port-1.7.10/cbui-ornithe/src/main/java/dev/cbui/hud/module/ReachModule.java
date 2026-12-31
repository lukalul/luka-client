package dev.cbui.hud.module;

import dev.cbui.Cbui;
import dev.cbui.hud.Anchor;
import dev.cbui.hud.Setting;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

/**
 * Display-only: how far your last hit reached, from your eyes to the point the game's aim ray met the target's hit area.
 * Measured when the attack is sent, so every hit of a combo counts; a swing animation that is still running (fast
 * clicking keeps it going) is not what decides it.
 */
public final class ReachModule extends ValueModule {
    private static final String[] EMPTY = {"-", "-.-", "-.--", "-.---"};
    private final Setting.Slider decimals = grouped("Display", add(new Setting.Slider("Decimals", 1, 0, 3, 1,
        "")));
    private final Setting.Slider clearAfter = grouped("Display", add(new Setting.Slider("Clear after", 0, 0, 30, 1,
        "Seconds after the last hit; 0 keeps the last hit shown")));
    private static ReachModule instance;
    private double last = -1;
    private long lastHit;
    private boolean dirty = true;
    private int builtDecimals = -1;

    public ReachModule() { super("Reach", false, Anchor.TOP_CENTER, 0, 49, "blocks", "3.0", new Range(6, .1f, 2, RED, 3, GREEN)); instance = this; }

    /** From PlayerControllerMP.attackEntity, before the game sends the hit. */
    public static void onAttack(EntityPlayer attacker, Entity target) {
        ReachModule module = instance;
        if (module == null || attacker == null || target == null) return;
        try {
            module.attacked(attacker, target);
        } catch (Throwable error) {
            Cbui.reportOnce("Reach", error);
        }
    }

    private void attacked(EntityPlayer attacker, Entity target) {
        if (attacker != mc.thePlayer) return;
        // The click uses the aim found this tick from the player's own position (partial ticks 1), so measure from there.
        Vec3 eyes = attacker.getPosition(1.0F);
        Vec3 hit = null;
        MovingObjectPosition mop = mc.objectMouseOver;
        if (mop != null && mop.entityHit == target && mop.hitVec != null) {
            hit = mop.hitVec;
        } else {
            // attacked some other way: cast the look ray at its hit area the way the game picks a target
            float border = target.getCollisionBorderSize();
            AxisAlignedBB area = target.boundingBox.expand(border, border, border);
            if (area.isVecInside(eyes)) {
                hit = eyes;
            } else {
                Vec3 look = attacker.getLook(1.0F);
                Vec3 end = eyes.addVector(look.xCoord * 6.0, look.yCoord * 6.0, look.zCoord * 6.0);
                MovingObjectPosition at = area.calculateIntercept(eyes, end);
                if (at != null) hit = at.hitVec;
            }
        }
        if (hit == null) return;
        last = eyes.distanceTo(hit);
        lastHit = dev.cbui.render.ReplayClock.hudMillis();
        dirty = true;
    }

    @Override public void tick() {
        if (mc.thePlayer == null) return;
        float clear = clearAfter.get();
        if (clear > 0 && last >= 0 && Math.abs(dev.cbui.render.ReplayClock.hudMillis() - lastHit) > clear * 1000f) {
            last = -1;
            dirty = true;
        }
        int places = Math.round(decimals.get());
        if (places != builtDecimals) {
            builtDecimals = places;
            sampleValue(places == 0 ? "3" : "3." + "000".substring(0, places));
            dirty = true;
        }
        if (dirty) {
            dirty = false;
            if (last < 0) { noValue(EMPTY[places]); return; }
            long scale = places == 0 ? 1 : places == 1 ? 10 : places == 2 ? 100 : 1000;
            long n = Math.round(last * scale);
            String text = Long.toString(n / scale);
            if (places > 0) {
                String frac = Long.toString(scale + n % scale).substring(1);
                text = text + "." + frac;
            }
            value((double) n / scale, text);
        }
    }
}
