package dev.schematics;

import java.util.Collection;
import net.minecraft.block.Block;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.IStringSerializable;

/** Block states as numbers (block id and four bits of data), and what turning a building does to each. */
public final class States {
    public static final int TURN = 0, FLIP_X = 1, FLIP_Z = 2;

    /** What each state becomes, plus one; 0 until it is asked for. */
    private static final int[][] CHANGED = new int[3][];
    private static final IBlockState[] STATES = new IBlockState[65536];
    private static int[] alike;

    private States() { }

    static IBlockState state(int id) {
        IBlockState s = STATES[id];
        if (s == null) STATES[id] = s = Block.getStateById(id);
        return s;
    }

    static int id(IBlockState state) {
        return Block.getStateId(state) & 0xFFFF;
    }

    /** The state after a quarter turn to the right, or mirrored east-west (FLIP_X) or north-south (FLIP_Z). */
    static int changed(int how, int id) {
        int[] known = CHANGED[how];
        if (known == null) known = CHANGED[how] = new int[65536];
        if (known[id] == 0) known[id] = 1 + change(how, id);
        return known[id] - 1;
    }

    /** The same number for states that are the same thing to build: an open and a closed door, a leaf about to decay, a crop at any age. */
    static int alike(int id) {
        if (alike == null) alike = new int[65536];
        if (alike[id] == 0) alike[id] = 1 + common(id);
        return alike[id] - 1;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static int change(int how, int id) {
        try {
            IBlockState before = state(id), after = before;
            for (Object o : before.getProperties().keySet()) {
                IProperty property = (IProperty) o;
                Comparable value = before.getValue(property);
                String name = property.getName();
                if (name.equals("rotation") && value instanceof Integer) {
                    int v = (Integer) value;
                    after = after.withProperty(property, (how == TURN ? v + 4 : how == FLIP_X ? 16 - v : 24 - v) & 15);
                } else if (value instanceof Boolean) {
                    // vines: a side of its own for every direction
                    String side = word(how, name);
                    if (side.equals(name)) continue;
                    for (Object other : before.getProperties().keySet()) if (((IProperty) other).getName().equals(side)) after = after.withProperty((IProperty) other, value);
                } else if (value instanceof IStringSerializable) {
                    String old = ((IStringSerializable) value).getName(), now = words(how, name, old);
                    if (now.equals(old)) continue;
                    Comparable found = find(property.getAllowedValues(), now);
                    if (found != null) after = after.withProperty(property, found);
                }
            }
            return id(after);
        } catch (RuntimeException odd) {
            return id;
        }
    }

    @SuppressWarnings("rawtypes")
    private static Comparable find(Collection values, String name) {
        int cut = name.indexOf('_');
        // the game knows south_east, not east_south
        String turned = cut < 0 ? name : name.substring(cut + 1) + '_' + name.substring(0, cut);
        for (Object v : values) if (((IStringSerializable) v).getName().equals(name)) return (Comparable) v;
        for (Object v : values) if (((IStringSerializable) v).getName().equals(turned)) return (Comparable) v;
        return null;
    }

    private static String words(int how, String property, String value) {
        // mirrored, a door has its hinge at the other side
        if (property.equals("hinge")) return how == TURN ? value : value.equals("left") ? "right" : "left";
        StringBuilder out = new StringBuilder();
        for (String w : value.split("_")) out.append(out.length() == 0 ? "" : "_").append(word(how, w));
        return out.toString();
    }

    private static String word(int how, String w) {
        if (how == TURN) {
            switch (w) {
                case "north": return "east";
                case "east": return "south";
                case "south": return "west";
                case "west": return "north";
                case "x": return "z";
                case "z": return "x";
                default: return w;
            }
        }
        if (how == FLIP_X) return w.equals("east") ? "west" : w.equals("west") ? "east" : w;
        return w.equals("north") ? "south" : w.equals("south") ? "north" : w;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static int common(int id) {
        try {
            IBlockState state = state(id);
            for (Object o : state.getProperties().keySet()) {
                IProperty property = (IProperty) o;
                switch (property.getName()) {
                    case "check_decay": case "decayable": case "powered": case "power": case "open": case "triggered":
                    case "enabled": case "occupied": case "explode": case "nodrop": case "disarmed": case "attached":
                    case "age": case "stage": case "moisture": case "has_record": case "has_bottle_0": case "has_bottle_1": case "has_bottle_2":
                        state = state.withProperty(property, (Comparable) property.getAllowedValues().iterator().next());
                        break;
                    default:
                }
            }
            int block = Block.getIdFromBlock(state.getBlock()), data = state.getBlock().getMetaFromState(state), off = block;
            if (block >= 8 && block <= 11 && data != 0) data = 1; // flowing: it finds its own level
            if (block == 175 && data >= 8) data = 8;              // the upper half of a tall flower
            switch (block) {
                case 9: case 8: off = 8; break;          // water, still and flowing
                case 11: case 10: off = 10; break;       // lava
                case 62: off = 61; break;                // a furnace that is burning
                case 74: off = 73; break;                // redstone ore that is lit
                case 75: off = 76; break;                // a redstone torch that is off
                case 94: off = 93; break;                // repeater
                case 124: off = 123; break;              // redstone lamp
                case 150: off = 149; break;              // comparator
                case 178: off = 151; break;              // daylight sensor, turned over
                default:
            }
            return (off & 4095) + (data << 12) & 0xFFFF;
        } catch (RuntimeException odd) {
            return id;
        }
    }
}
