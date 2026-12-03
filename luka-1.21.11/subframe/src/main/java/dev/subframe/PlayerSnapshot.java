package dev.subframe;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * The own player's state at the end of a client tick: what only this client knows (the server never sends the own player's
 * movement, swing, item use, walk animation, hand bob...). Every primitive field of the player and its animation helpers is
 * taken by reflection, plus a few values that need a call to set (position, motion, entity flags, pose, item use, swing).
 * A take stores the field names once and then only the values that changed each tick, so a later game version with other
 * fields still reads the names it knows.
 */
final class PlayerSnapshot {
    /** Fields that are not the player's look or movement, or that only matter to the live connection. */
    private static final Set<String> SKIP = new HashSet<>(Arrays.asList(
            "Entity.id", "Entity.requiresPrecisePosition", "Entity.permanentlyInvulnerable", "Entity.firstTick",
            "Entity.pistonDeltasGameTime", "Entity.needsSync", "Entity.syncPosition", "Entity.syncVelocity", "Entity.noPhysics",
            "Entity.invulnerableTime", "Entity.lastCrystalSoundPlayTick", "Entity.blocksBuilding", "Entity.hasGlowingTag",
            "LivingEntity.lastKineticHitFeedbackTime", "LivingEntity.lastDamageStamp", "LivingEntity.currentImpulseContextResetGraceTime",
            "Player.enchantmentSeed", "Player.lastLevelUpTime", "Player.reducedDebugInfo",
            "LocalPlayer.positionReminder", "LocalPlayer.flashOnSetHealth", "LocalPlayer.autoJumpEnabled", "LocalPlayer.autoJumpTime",
            "LocalPlayer.doLimitedCrafting", "LocalPlayer.showDeathScreen", "LocalPlayer.startedUsingItem", "LocalPlayer.handsBusy",
            "LocalPlayer.xLast", "LocalPlayer.yLast", "LocalPlayer.zLast", "LocalPlayer.yRotLast", "LocalPlayer.xRotLast",
            "LocalPlayer.lastOnGround", "LocalPlayer.lastHorizontalCollision", "LocalPlayer.wasSprinting"));

    /** Values set through calls, after the fields. */
    static final String[] EXTRA = {"x", "y", "z", "dx", "dy", "dz", "flags", "pose", "livingFlags", "useHand", "useLeft",
            "swingHand", "swingType", "swingDuration", "selected"};

    private static final class Slot {
        final String name;
        final int owner; // 0 player, 1 walk animation, 2 swing state, 3 avatar state, 4 hands, 5 abilities
        final Field field;

        Slot(String name, int owner, Field field) {
            this.name = name;
            this.owner = owner;
            this.field = field;
        }
    }

    private static List<Slot> slots;
    private static Field swingStateF, avatarStateF, handsF, abilitiesF, selectedF, useItemF, useRemainingF, usingHandF, currentSwingF;
    private static EntityDataAccessor<Byte> FLAGS, LIVING_FLAGS;
    private static EntityDataAccessor<Pose> POSE;

    @SuppressWarnings("unchecked")
    private static synchronized void init() {
        if (slots != null) {
            return;
        }
        List<Slot> out = new ArrayList<>();
        try {
            avatarStateF = field(net.minecraft.client.player.AbstractClientPlayer.class, "clientAvatarState");
            abilitiesF = field(net.minecraft.world.entity.player.Player.class, "abilities");
            selectedF = field(net.minecraft.world.entity.player.Inventory.class, "selected");
            useItemF = field(LivingEntity.class, "useItem");
            useRemainingF = field(LivingEntity.class, "useItemRemaining");
            usingHandF = field(LocalPlayer.class, "usingItemHand");
            FLAGS = (EntityDataAccessor<Byte>) staticField(Entity.class, "DATA_SHARED_FLAGS_ID");
            POSE = (EntityDataAccessor<Pose>) staticField(Entity.class, "DATA_POSE");
            LIVING_FLAGS = (EntityDataAccessor<Byte>) staticField(LivingEntity.class, "DATA_LIVING_ENTITY_FLAGS");
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("SubFrame: some player state cannot be recorded: " + t);
        }
        for (Class<?> c = LocalPlayer.class; c != null && c != Object.class; c = c.getSuperclass()) {
            addFields(out, c, 0);
        }
        addFields(out, net.minecraft.world.entity.WalkAnimationState.class, 1);
        // 1.21.11: the swing (swinging, swingTime, swingingArm) is plain LivingEntity fields, copied with the player above
        addFields(out, net.minecraft.client.entity.ClientAvatarState.class, 3);
        // 1.21.11 keeps the first-person hand animation in ItemInHandRenderer, which ticks from the restored player
        addFields(out, net.minecraft.world.entity.player.Abilities.class, 5);
        slots = out;
    }

    private static void addFields(List<Slot> out, Class<?> c, int owner) {
        for (Field f : c.getDeclaredFields()) {
            int m = f.getModifiers();
            if (Modifier.isStatic(m) || !f.getType().isPrimitive()) {
                continue;
            }
            String name = c.getSimpleName() + "." + f.getName();
            if (SKIP.contains(name)) {
                continue;
            }
            try {
                f.setAccessible(true);
                out.add(new Slot(name, owner, f));
            } catch (Throwable ignored) {
                // not reachable: left out
            }
        }
    }

    private static Field field(Class<?> c, String name) throws NoSuchFieldException {
        Field f = c.getDeclaredField(Names.of(name)); // intermediary names in a real 1.21.11 game
        f.setAccessible(true);
        return f;
    }

    private static Object staticField(Class<?> c, String name) throws Exception {
        return field(c, name).get(null);
    }

    /** The names of every value, in order: the fields, then {@link #EXTRA}. */
    static List<String> schema() {
        init();
        List<String> names = new ArrayList<>();
        for (Slot s : slots) {
            names.add(s.name);
        }
        names.addAll(Arrays.asList(EXTRA));
        return names;
    }

    private static Object owner(LocalPlayer p, int owner) throws IllegalAccessException {
        switch (owner) {
            case 0: return p;
            case 1: return p.walkAnimation;
            case 2: return swingStateF == null ? null : swingStateF.get(p);
            case 3: return avatarStateF == null ? null : avatarStateF.get(p);
            case 4: return handsF == null ? null : handsF.get(p);
            case 5: return abilitiesF == null ? null : abilitiesF.get(p);
            default: return null;
        }
    }

    /** Every value as raw bits, in {@link #schema()} order. */
    static long[] capture(LocalPlayer p) {
        init();
        long[] v = new long[slots.size() + EXTRA.length];
        Object[] owners = new Object[6];
        try {
            for (int i = 0; i < 6; i++) {
                owners[i] = owner(p, i);
            }
        } catch (Throwable ignored) {
        }
        for (int i = 0; i < slots.size(); i++) {
            Slot s = slots.get(i);
            Object o = owners[s.owner];
            if (o == null) {
                continue;
            }
            try {
                v[i] = bits(s.field, o);
            } catch (Throwable ignored) {
            }
        }
        int e = slots.size();
        Vec3 dm = p.getDeltaMovement();
        v[e] = Double.doubleToRawLongBits(p.getX());
        v[e + 1] = Double.doubleToRawLongBits(p.getY());
        v[e + 2] = Double.doubleToRawLongBits(p.getZ());
        v[e + 3] = Double.doubleToRawLongBits(dm.x);
        v[e + 4] = Double.doubleToRawLongBits(dm.y);
        v[e + 5] = Double.doubleToRawLongBits(dm.z);
        try {
            v[e + 6] = FLAGS == null ? 0 : p.getEntityData().get(FLAGS);
            v[e + 7] = p.getPose().ordinal();
            v[e + 8] = LIVING_FLAGS == null ? 0 : p.getEntityData().get(LIVING_FLAGS);
        } catch (Throwable ignored) {
        }
        v[e + 9] = p.isUsingItem() ? p.getUsedItemHand().ordinal() : -1;
        v[e + 10] = p.getUseItemRemainingTicks();
        v[e + 11] = -1;
        try {
            // (26.3 recorded its swing object here; 1.21.11 swing fields are copied with the player)
        } catch (Throwable ignored) {
        }
        try {
            v[e + 14] = selectedF.getInt(p.getInventory());
        } catch (Throwable ignored) {
        }
        return v;
    }

    private static long bits(Field f, Object o) throws IllegalAccessException {
        Class<?> t = f.getType();
        if (t == double.class) return Double.doubleToRawLongBits(f.getDouble(o));
        if (t == float.class) return Float.floatToRawIntBits(f.getFloat(o));
        if (t == int.class) return f.getInt(o);
        if (t == long.class) return f.getLong(o);
        if (t == boolean.class) return f.getBoolean(o) ? 1 : 0;
        if (t == short.class) return f.getShort(o);
        if (t == byte.class) return f.getByte(o);
        if (t == char.class) return f.getChar(o);
        return 0;
    }

    private static void set(Field f, Object o, long b) throws IllegalAccessException {
        Class<?> t = f.getType();
        if (t == double.class) f.setDouble(o, Double.longBitsToDouble(b));
        else if (t == float.class) f.setFloat(o, Float.intBitsToFloat((int) b));
        else if (t == int.class) f.setInt(o, (int) b);
        else if (t == long.class) f.setLong(o, b);
        else if (t == boolean.class) f.setBoolean(o, b != 0);
        else if (t == short.class) f.setShort(o, (short) b);
        else if (t == byte.class) f.setByte(o, (byte) b);
        else if (t == char.class) f.setChar(o, (char) b);
    }

    /** Writes the values that differ from {@code prev} (all of them when prev is null). */
    static void writeDelta(DataOutputStream out, long[] prev, long[] now) throws IOException {
        int n = 0;
        for (int i = 0; i < now.length; i++) {
            if (prev == null || prev[i] != now[i]) n++;
        }
        out.writeShort(n);
        for (int i = 0; i < now.length; i++) {
            if (prev == null || prev[i] != now[i]) {
                out.writeShort(i);
                out.writeLong(now[i]);
            }
        }
    }

    /** Playback side: the recording's names mapped onto this game's slots. */
    static final class Reader {
        private final int[] map; // recording index -> local index, or -1
        final long[] values;     // the recording's current values (recording order)
        final boolean[] known;

        Reader(List<String> recorded) {
            init();
            Map<String, Integer> local = new HashMap<>();
            List<String> mine = schema();
            for (int i = 0; i < mine.size(); i++) {
                local.put(mine.get(i), i);
            }
            map = new int[recorded.size()];
            for (int i = 0; i < map.length; i++) {
                Integer j = local.get(recorded.get(i));
                map[i] = j == null ? -1 : j;
            }
            values = new long[recorded.size()];
            known = new boolean[recorded.size()];
        }

        void readDelta(DataInputStream in) throws IOException {
            int n = in.readUnsignedShort();
            for (int k = 0; k < n; k++) {
                int i = in.readUnsignedShort();
                long v = in.readLong();
                if (i < values.length) {
                    values[i] = v;
                    known[i] = true;
                }
            }
        }

        /** Puts every known value onto the player. */
        void apply(LocalPlayer p) {
            init();
            int extra = slots.size();
            long[] local = new long[extra + EXTRA.length];
            boolean[] has = new boolean[local.length];
            for (int i = 0; i < map.length; i++) {
                if (map[i] >= 0 && known[i]) {
                    local[map[i]] = values[i];
                    has[map[i]] = true;
                }
            }
            Object[] owners = new Object[6];
            try {
                for (int i = 0; i < 6; i++) {
                    owners[i] = owner(p, i);
                }
            } catch (Throwable ignored) {
            }
            for (int i = 0; i < extra; i++) {
                Slot s = slots.get(i);
                if (!has[i] || owners[s.owner] == null) {
                    continue;
                }
                try {
                    set(s.field, owners[s.owner], local[i]);
                } catch (Throwable ignored) {
                }
            }
            int e = extra;
            if (has[e] && has[e + 1] && has[e + 2]) {
                // setPos keeps the bounding box, block and chunk positions in step; the old positions are fields already set
                double xo = p.xo, yo = p.yo, zo = p.zo, xOld = p.xOld, yOld = p.yOld, zOld = p.zOld;
                p.setPos(Double.longBitsToDouble(local[e]), Double.longBitsToDouble(local[e + 1]), Double.longBitsToDouble(local[e + 2]));
                p.xo = xo; p.yo = yo; p.zo = zo; p.xOld = xOld; p.yOld = yOld; p.zOld = zOld;
            }
            if (has[e + 3]) {
                p.setDeltaMovement(Double.longBitsToDouble(local[e + 3]), Double.longBitsToDouble(local[e + 4]), Double.longBitsToDouble(local[e + 5]));
            }
            try {
                if (has[e + 6] && FLAGS != null) p.getEntityData().set(FLAGS, (byte) local[e + 6]);
                if (has[e + 7]) {
                    Pose[] poses = Pose.values();
                    int o = (int) local[e + 7];
                    if (o >= 0 && o < poses.length) p.setPose(poses[o]);
                }
                if (has[e + 8] && LIVING_FLAGS != null) p.getEntityData().set(LIVING_FLAGS, (byte) local[e + 8]);
            } catch (Throwable ignored) {
            }
            if (has[e + 9]) {
                try {
                    int hand = (int) local[e + 9];
                    if (hand >= 0) {
                        InteractionHand h = InteractionHand.values()[hand];
                        useItemF.set(p, p.getItemInHand(h));
                        if (usingHandF != null) usingHandF.set(p, h);
                        useRemainingF.setInt(p, (int) local[e + 10]);
                    } else {
                        useItemF.set(p, ItemStack.EMPTY);
                        useRemainingF.setInt(p, 0);
                    }
                } catch (Throwable ignored) {
                }
            }
            if (has[e + 14]) {
                try {
                    selectedF.setInt(p.getInventory(), (int) local[e + 14]);
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
