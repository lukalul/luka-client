package dev.subframe;

/**
 * Finds the packets a jump to a moment can leave out, because a later packet before that moment made them pointless: old
 * worlds, chunks that were unloaded or sent again, everything about entities that are gone, moves before an entity's last
 * teleport, sounds, and all but the last of values that replace each other (scores, signs, time, health). What is left
 * ends in the same world. Used when a clip is saved, when a recording is read (the part before the take) and when the
 * viewer jumps; the last {@link #TAIL} ticks before a take stay complete, so what is still moving or sounding does.
 *
 * <p>Two passes over the same packets in order: {@link #scan} until it says stop, then {@link #drop}.
 */
final class PacketFold {
    static final int TAIL = 200;
    /** Minecraft 1.7.10 writes entity ids and positions differently. */
    private static final boolean OLD = Recorder.MAGIC == 0x53463137;

    private static final int DESTROY = 1, TELEPORT = 2, HEAD = 3, VELOCITY = 4, EQUIP = 5, CHUNK = 6, SIGN = 7, TILE = 8, TEAM = 9,
            SCORE = 10, ONCE = 11, INVENTORY = 12;

    /** For checks: every packet is kept, to compare with. */
    private static final boolean OFF = Boolean.getBoolean("subframe.noFold");

    private final int to, foldTo;
    private final boolean worlds;
    /** The packets go into a world that already has entities: their removals have to reach it. */
    boolean live;
    private final Last last = new Last();
    private int dim = Integer.MIN_VALUE, join = -1, cut = -1, firstJoin = -1;
    private byte[] b;
    private int p, lim;

    /** @param toTick the moment jumped to; {@code tail} ticks before it stay complete; {@code worlds}: old worlds go too */
    PacketFold(int toTick, int tail, boolean worlds) {
        to = toTick;
        foldTo = toTick - tail;
        this.worlds = worlds;
    }

    /** First pass; false when the packet is past the moment and nothing after it matters. */
    boolean scan(int i, int tick, int id, byte[] d, int o, int n) {
        if (tick > to) {
            return false;
        }
        if (id == 0x01 && n >= 6) {
            dim = d[o + 5];
            join = cut = i;
            if (firstJoin < 0) {
                firstJoin = i;
            }
            last.clear();
        } else if (id == 0x07 && n >= 4) {
            int to = int32(d, o);
            if (to != dim) {
                cut = i;
                last.clear();
            }
            dim = to;
        }
        if (tick < foldTo) {
            b = d;
            p = o;
            lim = o + n;
            try {
                see(i, id);
            } catch (IndexOutOfBoundsException shorter) {
                // not the packet it looks like: it is kept
            }
        }
        return true;
    }

    /** Second pass: true when the packet can be left out. */
    boolean drop(int i, int tick, int id, byte[] d, int o, int n) {
        if (OFF) {
            return false;
        }
        if (worlds && i < cut) {
            return i != firstJoin && !keptBeforeCut(id, i < join);
        }
        if (i < cut || tick >= foldTo) {
            return false;
        }
        if (leavesNothing(id)) {
            return true;
        }
        b = d;
        p = o;
        lim = o + n;
        try {
            return dead(i, id);
        } catch (IndexOutOfBoundsException shorter) {
            return false;
        }
    }

    /** Packets that change nothing that lasts. */
    static boolean leavesNothing(int id) {
        switch (id) {
            case 0x00: // keep-alive
            case 0x0B: // arm swing and other animations
            case 0x0D: // item pick-up animation
            case 0x25: // block break progress
            case 0x28: // world event (sounds, particles)
            case 0x29: // sound
            case 0x2A: // particles
            case 0x2C: // lightning
            case 0x32: // transaction confirm
            case 0x37: // statistics
            case 0x3A: // tab completion
            case 0x42: // combat event
            case 0x45: // title
                return true;
            default:
                return false;
        }
    }

    /** What outlives a new world; the second group only when nobody joined again since. */
    static boolean keptBeforeCut(int id, boolean beforeJoin) {
        switch (id) {
            case 0x38: // player list
            case 0x3F: // plugin message
            case 0x41: // server difficulty
            case 0x47: // tab header and footer
            case 0x48: // resource pack
                return true;
            case 0x01: // join game
            case 0x06: // health
            case 0x09: // held slot
            case 0x1F: // experience
            case 0x2F: // set slot
            case 0x30: // window items
            case 0x39: // abilities
            case 0x3B: // scoreboard objective
            case 0x3C: // score
            case 0x3D: // scoreboard display
            case 0x3E: // teams
                return !beforeJoin;
            default:
                return false;
        }
    }

    private void see(int i, int id) {
        switch (id) {
            case 0x13: {
                int n = OLD ? b[p++] & 255 : varint();
                while (n-- > 0) {
                    last.put(DESTROY, OLD ? int32() : varint(), 0, i);
                }
                break;
            }
            case 0x18:
                last.put(TELEPORT, entity(id), 0, i);
                break;
            case 0x19:
                last.put(HEAD, entity(id), 0, i);
                break;
            case 0x12:
                last.put(VELOCITY, entity(id), 0, i);
                break;
            case 0x04: {
                int e = entity(id);
                last.put(EQUIP, e, int16(), i);
                break;
            }
            case 0x21: {
                int x = int32(), z = int32();
                if (b[p] != 0) { // a whole chunk, or its unloading
                    last.put(CHUNK, x, z, i);
                }
                break;
            }
            case 0x26: {
                int n = bulk();
                for (int k = 0; k < n; k++, p += OLD ? 4 : 2) {
                    int x = int32(), z = int32();
                    last.put(CHUNK, x, z, i);
                }
                break;
            }
            case 0x33:
                last.put(SIGN, position(true), 0, i);
                break;
            case 0x35: {
                long at = position(true);
                last.put(TILE, at, b[p], i);
                break;
            }
            case 0x3E: {
                long name = string();
                if (b[p] == 0 || b[p] == 2) {
                    last.put(TEAM, name, 0, i);
                }
                break;
            }
            case 0x3C: {
                long name = string();
                if (b[p++] == 0) {
                    last.put(SCORE, name, string(), i);
                }
                break;
            }
            case 0x30:
                if (b[p] == 0) {
                    last.put(INVENTORY, 0, 0, i);
                }
                break;
            case 0x03: // time
            case 0x06: // health
            case 0x09: // held slot
            case 0x1F: // experience
            case 0x47: // tab header and footer
                last.put(ONCE, id, 0, i);
                break;
            default:
                break;
        }
    }

    private boolean dead(int i, int id) {
        switch (id) {
            case 0x13:
                return !live; // everything these entities did before goes as well
            case 0x14: case 0x15: case 0x16: case 0x17: case 0x18: {
                int e = entity(id);
                return i < last.get(TELEPORT, e, 0) || i < last.get(DESTROY, e, 0);
            }
            case 0x19: {
                int e = entity(id);
                return i < last.get(HEAD, e, 0) || i < last.get(DESTROY, e, 0);
            }
            case 0x12: {
                int e = entity(id);
                return i < last.get(VELOCITY, e, 0) || i < last.get(DESTROY, e, 0);
            }
            case 0x04: {
                int e = entity(id);
                return i < last.get(DESTROY, e, 0) || i < last.get(EQUIP, e, int16());
            }
            case 0x0A: case 0x0C: case 0x0E: case 0x0F: case 0x10: case 0x11: case 0x1A: case 0x1B: case 0x1C: case 0x1D:
            case 0x1E: case 0x20:
                return i < last.get(DESTROY, entity(id), 0);
            case 0x49:
                return !OLD && i < last.get(DESTROY, entity(id), 0);
            case 0x21: {
                int x = int32(), z = int32();
                boolean whole = b[p++] != 0;
                if (whole && int16() == 0) {
                    return false; // an unloading: cheap, and a chunk of a kept packet may need it
                }
                return i < last.get(CHUNK, x, z);
            }
            case 0x26: {
                int n = bulk();
                for (int k = 0; k < n; k++, p += OLD ? 4 : 2) {
                    int x = int32(), z = int32();
                    if (i >= last.get(CHUNK, x, z)) {
                        return false;
                    }
                }
                return n > 0;
            }
            case 0x22: {
                int x = int32(), z = int32();
                return i < last.get(CHUNK, x, z);
            }
            case 0x23:
            case 0x24:
                position(id == 0x24);
                return i < last.get(CHUNK, atX >> 4, atZ >> 4);
            case 0x33: {
                long at = position(true);
                return i < last.get(SIGN, at, 0) || i < last.get(CHUNK, atX >> 4, atZ >> 4);
            }
            case 0x35: {
                long at = position(true);
                return i < last.get(TILE, at, b[p]) || i < last.get(CHUNK, atX >> 4, atZ >> 4);
            }
            case 0x3E: {
                long name = string();
                return b[p] == 2 && i < last.get(TEAM, name, 0);
            }
            case 0x3C: {
                long name = string();
                return b[p++] == 0 && i < last.get(SCORE, name, string());
            }
            case 0x2F:
            case 0x30:
                return b[p] == 0 && i < last.get(INVENTORY, 0, 0);
            case 0x03: case 0x06: case 0x09: case 0x1F: case 0x47:
                return i < last.get(ONCE, id, 0);
            default:
                return false;
        }
    }

    private int entity(int id) {
        boolean whole = id == 0x1A || id == 0x1B || OLD && id != 0x0B && id != 0x0C && (id < 0x0E || id > 0x11);
        return whole ? int32() : varint();
    }

    /** Goes to a bulk packet's list of chunks; returns how many there are. */
    private int bulk() {
        if (OLD) {
            int n = int16(), size = int32();
            p += 1 + size;
            return n;
        }
        p++;
        return varint();
    }

    private int atX, atZ;

    private long position(boolean shortY) {
        if (OLD) {
            atX = int32();
            int y = shortY ? int16() : b[p++] & 255;
            atZ = int32();
            return ((long) atX << 32 | atZ & 0xFFFFFFFFL) * 1000003L + y;
        }
        long v = (long) int32() << 32 | int32() & 0xFFFFFFFFL;
        atX = (int) (v >> 38);
        atZ = (int) (v << 38 >> 38);
        return v;
    }

    /** A string as a number that tells it from others. */
    private long string() {
        int n = varint();
        if (n < 0 || p + n > lim) {
            throw new IndexOutOfBoundsException();
        }
        long h = 0xcbf29ce484222325L;
        for (int k = 0; k < n; k++) {
            h = (h ^ b[p++]) * 0x100000001b3L;
        }
        return h;
    }

    private int varint() {
        int v = 0;
        for (int s = 0; s < 35; s += 7) {
            byte x = b[p++];
            v |= (x & 127) << s;
            if (x >= 0) {
                return v;
            }
        }
        throw new IndexOutOfBoundsException();
    }

    private int int16() {
        p += 2;
        return b[p - 2] << 8 | b[p - 1] & 255;
    }

    private int int32() {
        p += 4;
        return int32(b, p - 4);
    }

    static int int32(byte[] d, int o) {
        return d[o] << 24 | (d[o + 1] & 255) << 16 | (d[o + 2] & 255) << 8 | d[o + 3] & 255;
    }

    /** The last place something was seen at. */
    private static final class Last {
        private long[] keys = new long[1 << 12];
        private int[] at = new int[1 << 12];
        private int size;

        void clear() {
            if (size > 0) {
                java.util.Arrays.fill(keys, 0);
                size = 0;
            }
        }

        private static long key(int kind, long a, long c) {
            long h = mix(a ^ mix(c * 31 + kind));
            return h == 0 ? 1 : h;
        }

        private static long mix(long h) {
            h = (h ^ h >>> 33) * 0xff51afd7ed558ccdL;
            h = (h ^ h >>> 33) * 0xc4ceb9fe1a85ec53L;
            return h ^ h >>> 33;
        }

        void put(int kind, long a, long c, int i) {
            long k = key(kind, a, c);
            int m = keys.length - 1, s = (int) k & m;
            while (keys[s] != 0 && keys[s] != k) {
                s = s + 1 & m;
            }
            if (keys[s] == 0) {
                keys[s] = k;
                if (++size * 2 > keys.length) {
                    at[s] = i;
                    grow();
                    return;
                }
            }
            at[s] = i;
        }

        /** -1 when it was not seen. */
        int get(int kind, long a, long c) {
            long k = key(kind, a, c);
            int m = keys.length - 1, s = (int) k & m;
            while (keys[s] != 0) {
                if (keys[s] == k) {
                    return at[s];
                }
                s = s + 1 & m;
            }
            return -1;
        }

        private void grow() {
            long[] ok = keys;
            int[] oa = at;
            keys = new long[ok.length * 2];
            at = new int[ok.length * 2];
            int m = keys.length - 1;
            for (int j = 0; j < ok.length; j++) {
                if (ok[j] != 0) {
                    int s = (int) ok[j] & m;
                    while (keys[s] != 0) {
                        s = s + 1 & m;
                    }
                    keys[s] = ok[j];
                    at[s] = oa[j];
                }
            }
        }
    }
}
