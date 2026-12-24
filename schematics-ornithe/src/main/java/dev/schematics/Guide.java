package dev.schematics;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.world.World;

/**
 * Leads through a building step by step: what to place next, where to stand for it, where a filler block goes, and at the end which
 * filler blocks to break. The order comes from {@link Order}, worked out on the worker thread from a copy of the world that is made a
 * little each tick. After that it only watches: a step is done when its block stands, whoever placed it.
 */
public final class Guide {
    /** What it is doing: looking at the world, working out the order, leading, or not able to. */
    static final int LOOKING = 0, THINKING = 1, READY = 2, FAILED = 3;
    /** How many of the next steps are shown. */
    static final int SHOWN = 5;
    private static final long LOOK = 1_500_000L;
    private static final int STANDS = 1, DONE = 2, FILLED = 4;

    private final Building b;
    private final World world;
    int state = LOOKING;
    String problem = "";

    // the copy of the world
    private final int below, w, h, l;
    private byte[] seen;
    private int next;

    private Order order;
    private boolean[] done;
    /** How often a block that stood was gone again: one that keeps falling off cannot stand there, and waits until the others are done. */
    private byte[] fell;
    private static final int FALLEN = 3;
    private int waiting, floating;
    /** The steps to show, or -1 when they have to be found again. */
    private int held = -1;
    private final int[] holds = new int[SHOWN];
    /** Steps by their place: an open table of place + 1 and step. */
    private int[] keys, values;
    private int mask;
    /** The first step that is not done and in one of the player's layers, and the layers that was found for. */
    private int own;
    private boolean[] ownOf;
    private int ownMode, ownLayer;
    /** The first step that is not done, and how many of each kind are left. */
    private int at;
    private final int[] left = new int[3];
    private int check;
    private boolean checking;
    /** Filler blocks that stand, as places in the world. */
    private static final Set<BlockPos> fillers = new LinkedHashSet<BlockPos>();
    private static String fillersOf = "";

    /** Whether others placed filler since this guide began. */
    boolean others;

    /** Steps that somebody else is working on: they are skipped. Set by a mod that shares buildings; places in the building. */
    static volatile long[] taken = new long[0];

    Guide(Building b) {
        this.b = b;
        world = b.world;
        w = b.shape.width + Order.AROUND * 2;
        l = b.shape.length + Order.AROUND * 2;
        int deep = Math.max(1, Math.min(12, b.y));
        while (deep > 1 && (long) w * l * (b.shape.height + deep + Order.ABOVE) > Order.MOST) deep--;
        below = deep;
        h = b.shape.height + below + Order.ABOVE;
        if ((long) w * l * h > Order.MOST) {
            state = FAILED;
            problem = "This building is too large for the guide.";
            return;
        }
        seen = new byte[w * l * h];
    }

    /** For another building or place nothing of the old filler counts. */
    static void place(String where) {
        if (where.equals(fillersOf)) return;
        fillersOf = where;
        fillers.clear();
        for (String s : Settings.fillers(where)) {
            String[] p = s.split(",");
            if (p.length == 3) try {
                fillers.add(new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])));
            } catch (NumberFormatException damaged) {
                // left out
            }
        }
    }

    static Set<BlockPos> fillers() {
        return fillers;
    }

    static void keepFillers() {
        StringBuilder out = new StringBuilder();
        for (BlockPos p : fillers) out.append(p.getX()).append(',').append(p.getY()).append(',').append(p.getZ()).append(' ');
        Settings.fillers(fillersOf, out.toString().trim());
    }

    void stop() {
        Order o = order;
        if (o != null) o.stop = true;
        seen = null;
    }

    // ---- each tick

    void tick() {
        held = -1;
        if (state == LOOKING) look();
        else if (state == READY && checking) check();
        else if (state == READY && left[Order.PLACE] == 0) proof();
    }

    /** Once nothing is left to place: how many blocks are there but wrong or turned, -1 until all have been looked at. */
    int wrong = -1;
    private int proofAt, found;

    /** Goes through the building over and over, a part of it each tick. */
    private void proof() {
        int cells = b.shape.width * b.shape.height * b.shape.length;
        for (int n = 0, compared = 0; n < 30000 && compared < 1500; n++) {
            if (proofAt >= cells) {
                wrong = found;
                proofAt = found = 0;
                return;
            }
            int x = proofAt % b.shape.width, z = proofAt / b.shape.width % b.shape.length, y = proofAt / (b.shape.width * b.shape.length), id = b.shape.get(x, y, z);
            proofAt++;
            if (id == 0) continue;
            compared++;
            BlockPos pos = new BlockPos(b.x + x, b.y + y, b.z + z);
            if (world.isBlockLoaded(pos, false) && b.compare(id, pos) > Building.MISSING) found++;
        }
    }

    private void look() {
        long end = System.nanoTime() + LOOK;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (; next < seen.length; next++) {
            if ((next & 255) == 0 && System.nanoTime() > end) return;
            int x = next % w - Order.AROUND, z = next / w % l - Order.AROUND, y = next / (w * l) - below;
            if (b.y + y < 0 || b.y + y > 255) continue;
            pos.set(b.x + x, b.y + y, b.z + z);
            IBlockState there = world.getBlockState(pos);
            int flags = Kinds.carries(there.getBlock()) ? STANDS : 0, id = b.shape.get(x, y, z);
            if (id != 0) {
                // a wrong block is in the way until the player breaks it, and is marked as wrong; the order goes around it
                if (b.compare(id, pos) != Building.MISSING) flags |= DONE;
                Kinds.kind(id);
                Kinds.look(id);
                Kinds.on(id);
            } else if (flags != 0 && fillers.contains(pos)) flags |= FILLED;
            seen[next] = (byte) flags;
        }
        state = THINKING;
        EntityPlayerSP p = Minecraft.getMinecraft().thePlayer;
        final int px = MathHelper.floor_double(p.posX) - b.x, py = MathHelper.floor_double(p.posY + 0.01) - b.y, pz = MathHelper.floor_double(p.posZ) - b.z;
        final Order made;
        try {
            made = order = new Order(new Copy(seen, b.shape, w, l, below), Settings.fill);
        } catch (IllegalArgumentException | OutOfMemoryError large) {
            state = FAILED;
            problem = "This building is too large for the guide.";
            return;
        }
        Schematics.work(new Runnable() {
            @Override public void run() {
                String wrong = "";
                int[][] table = null;
                try {
                    if (!made.run(px, py, pz)) return;
                    table = table(made);
                } catch (OutOfMemoryError large) {
                    wrong = "This building is too large for the guide.";
                } catch (RuntimeException error) {
                    Schematics.LOG.warn("Working out the order", error);
                    wrong = "The guide could not work out an order.";
                }
                final String say = wrong;
                final int[][] t = table;
                Minecraft.getMinecraft().addScheduledTask(new Runnable() { @Override public void run() { ready(made, t, say); } });
            }
        });
    }

    private void ready(Order made, int[][] table, String wrong) {
        if (made.stop || made != order) return;
        seen = null;
        if (table == null) {
            state = FAILED;
            problem = wrong;
            order = null;
            return;
        }
        keys = table[0];
        values = table[1];
        mask = keys.length - 1;
        done = new boolean[made.size()];
        fell = new byte[made.size()];
        Arrays.fill(left, 0);
        for (int i = 0; i < made.size(); i++) left[made.what(i)]++;
        at = own = 0;
        state = READY;
        // what was placed while it was thinking
        checking = true;
        check = 0;
    }

    /** What the order asks for, read from the copy. */
    private static final class Copy implements Order.Site {
        private final byte[] seen;
        private final Schematic shape;
        private final int w, l, below;

        Copy(byte[] seen, Schematic shape, int w, int l, int below) {
            this.seen = seen;
            this.shape = shape;
            this.w = w;
            this.l = l;
            this.below = below;
        }

        private boolean has(int x, int y, int z, int flag) {
            return (seen[((y + below) * l + z + Order.AROUND) * w + x + Order.AROUND] & flag) != 0;
        }

        @Override public int width() { return shape.width; }
        @Override public int height() { return shape.height; }
        @Override public int length() { return shape.length; }
        @Override public int below() { return below; }
        @Override public int id(int x, int y, int z) { return shape.get(x, y, z); }
        @Override public int item(int id) { return Needs.key(id); }
        @Override public int kind(int id) { return Kinds.kind(id); }
        @Override public int side(int id) { return Kinds.side(id); }
        @Override public int look(int id) { return Kinds.look(id); }
        @Override public int on(int id) { return Kinds.on(id); }
        @Override public boolean stands(int x, int y, int z) { return has(x, y, z, STANDS); }
        @Override public boolean done(int x, int y, int z) { return has(x, y, z, DONE); }
        @Override public boolean filled(int x, int y, int z) { return has(x, y, z, FILLED); }
    }

    // ---- following

    private int place(int x, int y, int z) {
        return ((y + below) * l + z + Order.AROUND) * w + x + Order.AROUND;
    }

    private static int slot(int key, int mask) {
        int k = key * 0x9E3779B1;
        return (k ^ k >>> 15) & mask;
    }

    /** Each place once, with the step that puts something there: a filler block's breaking is found through it. */
    private int[][] table(Order o) {
        int size = 1024;
        while (size < o.size() * 2) size *= 2;
        int[] k = new int[size], v = new int[size];
        for (int i = 0; i < o.size(); i++) {
            int[] p = o.at(i);
            // the breaking under a key of its own
            int key = place(p[0], p[1], p[2]) * 2 + (o.what(i) == Order.BREAK ? 1 : 0) + 1, s = slot(key, size - 1);
            while (k[s] != 0) s = s + 1 & size - 1;
            k[s] = key;
            v[s] = i;
        }
        return new int[][] {k, v};
    }

    private int step(int place, boolean breaking) {
        int key = place * 2 + (breaking ? 1 : 0) + 1;
        for (int s = slot(key, mask); keys[s] != 0; s = s + 1 & mask) if (keys[s] == key) return values[s];
        return -1;
    }

    void changed(int bx, int by, int bz) {
        if (state != READY) return;
        int x = bx - b.x, y = by - b.y, z = bz - b.z;
        if (x < -Order.AROUND || z < -Order.AROUND || y < -below || x >= w - Order.AROUND || z >= l - Order.AROUND || y >= h - below) return;
        int p = place(x, y, z), a = step(p, false), c = step(p, true);
        if (a >= 0) look(a);
        if (c >= 0) look(c);
    }

    /** A larger part of the world changed or came into view: every step is looked at again, some each tick. */
    void changed() {
        if (state != READY) return;
        checking = true;
        check = 0;
    }

    private void check() {
        for (int n = 0; n < 1500; n++) {
            if (check >= done.length) {
                checking = false;
                return;
            }
            look(check++);
        }
    }

    private BlockPos pos(int step) {
        int[] p = order.at(step);
        return new BlockPos(b.x + p[0], b.y + p[1], b.z + p[2]);
    }

    /** Whether a step puts filler at this place of the world or breaks it. */
    boolean knows(BlockPos p) {
        int x = p.getX() - b.x, y = p.getY() - b.y, z = p.getZ() - b.z;
        if (x < -Order.AROUND || z < -Order.AROUND || y < -below || x >= w - Order.AROUND || z >= l - Order.AROUND || y >= h - below) return true;
        return step(place(x, y, z), true) >= 0;
    }

    /** What others know of a layer, for the part of the world that is not loaded here. */
    void told(int layer, byte[] bits) {
        for (int i = 0, cells = Math.min(bits.length * 8, b.shape.width * b.shape.length); i < cells; i++) {
            int x = i % b.shape.width, z = i / b.shape.width;
            if (b.shape.get(x, layer, z) == 0) continue;
            int step = step(place(x, layer, z), false);
            if (step >= 0 && !world.isBlockLoaded(pos(step), false)) mark(step, Order.PLACE, (bits[i >> 3] >> (i & 7) & 1) != 0);
        }
    }

    /** Looks whether a step is done. */
    private void look(int step) {
        BlockPos pos = pos(step);
        if (!world.isBlockLoaded(pos, false)) return;
        int what = order.what(step);
        boolean now;
        if (what == Order.PLACE) {
            int[] p = order.at(step);
            now = b.compare(b.shape.get(p[0], p[1], p[2]), pos) != Building.MISSING;
        } else {
            Block there = world.getBlockState(pos).getBlock();
            boolean stands = there.getMaterial() != Material.air && !there.getMaterial().isReplaceable();
            if (what == Order.FILL) {
                // once it stood it has done its work, whoever breaks it
                now = stands || done[step];
                if (stands && !done[step] && fillers.add(pos)) keepFillers();
            } else {
                int filled = step(place(pos.getX() - b.x, pos.getY() - b.y, pos.getZ() - b.z), false);
                now = !stands && (filled < 0 || done[filled]);
                if (now && fillers.remove(pos)) keepFillers();
            }
        }
        mark(step, what, now);
    }

    private void mark(int step, int what, boolean now) {
        if (now == done[step]) return;
        held = -1;
        done[step] = now;
        left[what] += now ? -1 : 1;
        if (what == Order.PLACE && !now) {
            wrong = -1;
            proofAt = found = 0;
        }
        if (what == Order.PLACE) {
            if (fell[step] >= FALLEN) waiting += now ? -1 : 1;
            else if (!now && ++fell[step] == FALLEN) waiting++;
        }
        if (!now && step < at) at = step;
        if (!now && step < own) own = step;
    }

    // ---- what to show

    boolean ready() {
        return state == READY;
    }

    float progress() {
        if (state == LOOKING) return seen == null ? 0 : 0.2f * next / seen.length;
        return order == null ? 0 : 0.2f + 0.8f * order.progress();
    }

    int left(int what) {
        return state == READY ? left[what] : 0;
    }

    int all() {
        return done == null ? 0 : done.length;
    }

    int finished() {
        return all() - left(0) - left(1) - left(2);
    }

    int hard() {
        return order == null || state != READY ? 0 : order.hard();
    }

    int what(int step) {
        return order.what(step);
    }

    int[] at(int step) {
        return order.at(step);
    }

    int[] stand(int step) {
        return order.stand(step);
    }

    /** The building's block of a step, or that of the filler. */
    int id(int step) {
        int[] p = order.at(step);
        return order.what(step) == Order.PLACE ? b.shape.get(p[0], p[1], p[2]) : fillerId();
    }

    /** The next steps, the one to do now first; fewer than asked for near the end. Breaking begins when everything stands. */
    int next(int[] into) {
        if (state != READY) return 0;
        // drawn each frame, but looked for once a tick
        if (held < 0) held = find(holds);
        int n = Math.min(held, into.length);
        System.arraycopy(holds, 0, into, 0, n);
        return n;
    }

    private int find(int[] into) {
        while (at < done.length && done[at]) at++;
        if (ownOf != b.only || ownMode != b.layerMode || ownLayer != b.layer) {
            ownOf = b.only;
            ownMode = b.layerMode;
            ownLayer = b.layer;
            own = 0;
        }
        own = Math.max(own, at);
        while (own < done.length && (done[own] || !b.mine(order.at(own)[1]))) own++;
        long[] others = taken;
        floating = 0;
        int n = pick(into, others, false);
        // everybody works on the same few blocks: better help than stand idle
        if (n == 0 && others.length > 0) n = pick(into, new long[0], false);
        return n > 0 || waiting == 0 ? n : pick(into, others, true);
    }

    /** The next steps nobody else is at; with {@code later} those that were put off. */
    private int pick(int[] into, long[] others, boolean later) {
        int n = 0;
        for (int i = later ? 0 : own, tried = 0; i < done.length && n < into.length && tried < 20000; i++) {
            if (done[i] || (fell[i] >= FALLEN) != later) continue;
            // the filler goes only when all that may need it is there
            if (order.what(i) == Order.BREAK && left[Order.PLACE] > waiting) break;
            tried++;
            int[] p = order.at(i);
            if (!b.mine(p[1]) || n == 0 && near(others, p)) continue;
            if (b.shared() && order.what(i) != Order.BREAK && floats(pos(i))) {
                // the layers below are a teammate's and not there yet
                if (++floating >= 64) break;
                continue;
            }
            into[n++] = i;
        }
        return n;
    }

    /** Whether everything stands and there is filler this guide does not lead to. */
    boolean stranger() {
        if (!others || state != READY || checking || left[Order.PLACE] > waiting) return false;
        others = false;
        for (BlockPos p : fillers) if (!knows(p)) return true;
        return false;
    }

    /** Whether the player's next blocks have nothing to be placed against. */
    boolean floating() {
        return floating > 0;
    }

    private boolean floats(BlockPos at) {
        if (!world.isBlockLoaded(at, false)) return false;
        for (EnumFacing f : EnumFacing.values()) {
            Material m = world.getBlockState(at.offset(f)).getBlock().getMaterial();
            if (m != Material.air && !m.isLiquid() && !m.isReplaceable()) return false;
        }
        return true;
    }

    /** Puts a step off until all others are done; a second time does the same again, behind the others that wait. */
    void skip() {
        int[] first = new int[1];
        if (next(first) == 0) return;
        int i = first[0];
        held = -1;
        if (order.what(i) != Order.PLACE) {
            // filler nobody wants to place or break
            done[i] = true;
            left[order.what(i)]--;
        } else if (fell[i] < FALLEN) {
            fell[i] = FALLEN;
            waiting++;
        } else {
            done[i] = true;
            left[Order.PLACE]--;
            waiting--;
        }
    }

    private static boolean near(long[] others, int[] p) {
        for (long o : others) {
            BlockPos q = BlockPos.fromLong(o);
            if (q.getY() == p[1] && Math.abs(q.getX() - p[0]) + Math.abs(q.getZ() - p[2]) <= 3) return true;
        }
        return false;
    }

    // ---- the filler block

    private static String fillerName = "";
    private static ItemStack fillerItem;

    /** The block the player chose to fill with and break again. */
    public static ItemStack filler() {
        if (fillerItem == null || !fillerName.equals(Settings.filler)) {
            fillerName = Settings.filler;
            fillerItem = null;
            int cut = fillerName.lastIndexOf(' ');
            try {
                Item i = Item.getByNameOrId(cut < 0 ? fillerName : fillerName.substring(0, cut));
                if (i instanceof ItemBlock) fillerItem = new ItemStack(i, 1, cut < 0 ? 0 : Integer.parseInt(fillerName.substring(cut + 1)));
            } catch (NumberFormatException damaged) {
                // dirt then
            }
            if (fillerItem == null) fillerItem = new ItemStack(Blocks.dirt);
        }
        return fillerItem;
    }

    private static int fillerId() {
        ItemStack s = filler();
        Block block = ((ItemBlock) s.getItem()).getBlock();
        return Block.getIdFromBlock(block) | (s.getMetadata() & 15) << 12;
    }

    /** Whether a block can be the filler: one that stays where it is put, stands by itself and can be stood on. */
    public static boolean fits(ItemStack s) {
        if (s == null || !(s.getItem() instanceof ItemBlock)) return false;
        Block block = ((ItemBlock) s.getItem()).getBlock();
        return block.isFullCube() && block.getMaterial().isSolid() && !(block instanceof net.minecraft.block.BlockFalling) && !block.hasTileEntity();
    }

    public static void filler(ItemStack s) {
        if (!fits(s)) return;
        Settings.filler = Item.itemRegistry.getNameForObject(s.getItem()) + " " + s.getMetadata();
        Settings.save();
    }
}
