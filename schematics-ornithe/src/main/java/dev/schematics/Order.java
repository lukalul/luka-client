package dev.schematics;

import java.util.Arrays;

/**
 * Finds out in which order a building is best placed by hand. It walks through the work the way a player would: it stands somewhere,
 * places what can be reached and seen from there, walks on, jumps onto what stands, and climbs on filler blocks only where nothing
 * else leads up. Every block is placed against one that stands already; parts that touch nothing get a bridge of filler blocks. At
 * the end the filler blocks are broken again, from the top down.
 *
 * <p>Plain Java, without the game: {@link Site} says what stands and what belongs where.
 */
public final class Order {
    /** What to do in a step. */
    public static final int PLACE = 0, FILL = 1, BREAK = 2;

    /** How a block behaves: carries others, falls without one below, needs one below, hangs on one side, is put in at the
     * end of a layer, comes with another one (the upper half of a door), runs out where nothing holds it,
     * comes by itself between two others of its kind. */
    static final int SOLID = 1, FALLS = 2, BELOW = 4, SIDE = 8, LATE = 16, WITH_OTHER = 32, FLOWS = 64, FILLS = 128;

    /** For {@link Site#on}: any neighbour; for something in the upper half of its block, and in the lower half. */
    static final int ANY = 63, UPPER = 62, LOWER = 61;

    /** Room around the building for the player and the filler blocks: at the sides and above it. */
    static final int AROUND = 3, ABOVE = 3;
    static final int MOST = 6_000_000;

    /** The building and the ground it stands on, in places counted from the building's own corner. */
    public interface Site {
        int width();
        int height();
        int length();
        /** How far below the building the ground is looked at. */
        int below();
        /** The building's block there, 0 for none. */
        int id(int x, int y, int z);
        /** Which item it is placed with: a change of it costs time. */
        int item(int id);
        int kind(int id);
        /** For {@link #SIDE}: the direction (0 to 5: down, up, north, south, west, east) of the block it hangs on. */
        int side(int id);
        /** The direction (2 to 5) the player has to look when placing it, as stairs turn with the player; -1 when it does not matter. */
        int look(int id);
        /** The neighbours it may be clicked on to come out right: {@link #ANY}, or a bit for each direction; {@link #UPPER} and {@link #LOWER} are for halves. */
        int on(int id);
        /** Whether something that can be stood on is there already. */
        boolean stands(int x, int y, int z);
        /** Whether the building's block is there already. */
        boolean done(int x, int y, int z);
        /** Whether a filler block of an earlier order stands there: it is of use, and broken in the end like the others. */
        boolean filled(int x, int y, int z);
    }

    private static final int[] DX = {0, 0, 0, 0, -1, 1}, DY = {-1, 1, 0, 0, 0, 0}, DZ = {0, 0, -1, 1, 0, 0};
    private static final float REACH = 4.4f, EYE = 1.62f, SWITCH = 5, LATER = 7, FAR = 1e9f;

    private final Site site;
    private final boolean fill;
    private int old;
    /** The box looked at: the building, the ground below, room for the player around. */
    final int w, h, l, up, below;
    private final int[] step = new int[6];
    /** What belongs in each cell (0 nothing), whether filler goes there, and whether it carries something now. */
    private final char[] id;
    private final boolean[] solid, filler, placed;
    /** Cells the player can get to and back from. */
    private final boolean[] walk;
    private int[] queue = new int[4096];

    private int player, last;
    private int lastItem = -1;

    // the answer
    private int[] steps = new int[1024], stand = new int[1024];
    private int count;
    private int fillers, hard, walked, switches, astray;
    private volatile int total = 1, now;
    volatile boolean stop;

    /** @param fill whether filler blocks may be used; without them what cannot be reached is left to the player */
    public Order(Site site, boolean fill) {
        this.site = site;
        this.fill = fill;
        below = Math.max(1, site.below());
        w = site.width() + AROUND * 2;
        l = site.length() + AROUND * 2;
        h = site.height() + below + ABOVE;
        up = w * l;
        long cells = (long) up * h;
        if (cells > MOST) throw new IllegalArgumentException("too large");
        step[0] = -up;
        step[1] = up;
        step[2] = -w;
        step[3] = w;
        step[4] = -1;
        step[5] = 1;
        int n = (int) cells;
        id = new char[n];
        solid = new boolean[n];
        filler = new boolean[n];
        placed = new boolean[n];
        walk = new boolean[n];
    }

    // ---- places

    int cell(int x, int y, int z) {
        return ((y + below) * l + z + AROUND) * w + x + AROUND;
    }

    private int cx(int c) {
        return c % w;
    }

    private int cz(int c) {
        return c / w % l;
    }

    private int cy(int c) {
        return c / up;
    }

    private boolean inside(int x, int y, int z) {
        return x >= 0 && y >= 0 && z >= 0 && x < w && y < h && z < l;
    }

    /** The neighbour in a direction, or -1 outside the box. */
    private int beside(int c, int dir) {
        return inside(cx(c) + DX[dir], cy(c) + DY[dir], cz(c) + DZ[dir]) ? c + step[dir] : -1;
    }

    // ---- the answer

    public int size() {
        return count;
    }

    public int what(int i) {
        return steps[i] >>> 30;
    }

    /** The place of a step in the building, as {x, y, z}; filler can lie beside or below it. */
    public int[] at(int i) {
        return place(steps[i] & 0x3FFFFFFF);
    }

    /** Where the player's feet are best while doing it. */
    public int[] stand(int i) {
        return place(stand[i]);
    }

    private int[] place(int c) {
        return new int[] {cx(c) - AROUND, cy(c) - below, cz(c) - AROUND};
    }

    public int fillers() {
        return fillers;
    }

    /** Blocks for which no place to stand was found: they come in the order of their layers. */
    public int hard() {
        return hard;
    }

    /** Blocks walked, and how often another item is taken: what the order tries to keep low. */
    /** How many blocks have to be placed from a spot where one looks another way than they should stand. */
    public int astray() {
        return astray;
    }

    public int walked() {
        return walked;
    }

    public int switches() {
        return switches;
    }

    /** How far the work is, 0 to 1. */
    public float progress() {
        return Math.min(1, now / (float) total);
    }

    private void add(int what, int c, int from) {
        if (count == steps.length) {
            steps = Arrays.copyOf(steps, count * 2);
            stand = Arrays.copyOf(stand, count * 2);
        }
        steps[count] = c | what << 30;
        stand[count++] = from;
    }

    // ---- the work

    /** Works out the order for a player whose feet are at this place of the building's own count. False when it was stopped. */
    public boolean run(int px, int py, int pz) {
        if (!plan(px, py, pz)) return false;
        // water kept for the end, where nobody can get to it any more: then rather in between
        if (hard > 0 && poured && id.length <= MOST / 2) {
            Order other = new Order(site, fill);
            other.pour = true;
            if (other.plan(px, py, pz) && other.hard < hard) {
                steps = other.steps;
                stand = other.stand;
                count = other.count;
                fillers = other.fillers;
                hard = other.hard;
                walked = other.walked;
                switches = other.switches;
                astray = other.astray;
            }
        }
        return !stop;
    }

    private boolean plan(int px, int py, int pz) {
        read();
        pools();
        connect();
        parts();
        start(px, py, pz);
        int[] rest = new int[64];
        int left = 0;
        for (int p = nextPart(); p >= 0 && !stop; p = nextPart()) {
            int n = partEnd[p] - partStart[p];
            int[] open = Arrays.copyOfRange(partCells, partStart[p], partEnd[p]);
            n = layer(open, n, partY[p]);
            partDone(p);
            while (left + n > rest.length) rest = Arrays.copyOf(rest, rest.length * 2);
            System.arraycopy(open, 0, rest, left, n);
            left += n;
            // water whose walls stand now
            if (!closed || stop) continue;
            closed = false;
            int some = 0;
            for (int i = 0; i < left; i++) if (pool != null && pool[rest[i]] > 0 && gaps[pool[rest[i]]] == 0) {
                int c = rest[i];
                rest[i] = rest[some];
                rest[some++] = c;
            }
            if (some == 0) continue;
            int[] water = Arrays.copyOf(rest, some);
            // the way into the pool is open now
            reset();
            some = layer(water, some, partY[p]);
            left -= water.length;
            System.arraycopy(rest, water.length, rest, 0, left);
            System.arraycopy(water, 0, rest, left, some);
            left += some;
        }
        // what was waiting for something else; and where there is no way to stand, one is placed anyway, which may open the rest
        for (int tries = 0; left > 0 && !stop; ) {
            int before = left;
            left = layer(rest, left, 0);
            if (left == 0 || left != before) continue;
            if (!pour) {
                // what the building itself leaves open runs out, once all the rest stands
                pour = true;
                continue;
            }
            int c = -1;
            for (int i = 0; i < left; i++) if (c < 0 || touches(rest[i]) && !touches(c)) c = rest[i];
            hard++;
            put(c, player);
            if (++tries < 40) continue;
            for (int i = 0; i < left; i++) if (!placed[rest[i]]) {
                hard++;
                put(rest[i], player);
            }
            left = 0;
        }
        clear();
        now = total;
        return !stop;
    }

    // ---- parts: what hangs together within one layer

    /**
     * The building is worked through in parts, not in whole layers: one tower goes up to where it meets the next, with the player on top
     * of it. A part has to wait for what stands under it, touching or not, or a roof would close over an unfinished room.
     */
    private int parts;

    int partCount() {
        return parts;
    }

    private int[] partOf, partCells, partStart = new int[256], partEnd = new int[256], partY = new int[256], partWaits = new int[256];
    /** The box around each part: x0, z0, x1, z1. */
    private int[][] partBox = new int[256][];
    /** Whether it stands on something; the others hang, and come when something beside or above them is there. */
    private boolean[] partStands = new boolean[256];
    private int[][] above = new int[256][];
    private int[] aboves = new int[256];
    private int[] open = new int[256];
    private int opens;
    private boolean[] opened;

    private void parts() {
        partOf = new int[id.length];
        Arrays.fill(partOf, -1);
        partCells = new int[Math.max(16, total + fillers)];
        int n = 0;
        // the part under each column, for what has to wait
        int[] under = new int[up];
        Arrays.fill(under, -1);
        for (int y = 0; y < h; y++) {
            int base = y * up, first = parts;
            for (int s = base; s < base + up; s++) {
                if (partOf[s] >= 0 || placed[s] || id[s] == 0 && !filler[s]) continue;
                if (parts == partStart.length) {
                    int more = parts * 2;
                    partStart = Arrays.copyOf(partStart, more);
                    partEnd = Arrays.copyOf(partEnd, more);
                    partY = Arrays.copyOf(partY, more);
                    partWaits = Arrays.copyOf(partWaits, more);
                    partBox = Arrays.copyOf(partBox, more);
                    partStands = Arrays.copyOf(partStands, more);
                    above = Arrays.copyOf(above, more);
                    aboves = Arrays.copyOf(aboves, more);
                }
                int p = parts++;
                partStart[p] = n;
                partY[p] = y;
                partOf[s] = p;
                if (n == partCells.length) partCells = Arrays.copyOf(partCells, n * 2);
                partCells[n++] = s;
                int[] box = {w, l, 0, 0};
                boolean stands = false;
                for (int i = partStart[p]; i < n; i++) {
                    int c = partCells[i], x = cx(c), z = cz(c);
                    box[0] = Math.min(box[0], x);
                    box[1] = Math.min(box[1], z);
                    box[2] = Math.max(box[2], x);
                    box[3] = Math.max(box[3], z);
                    if (y > 0) stands |= solid[c - up] || partOf[c - up] >= 0 && partStands[partOf[c - up]] && carries(c - up);
                    for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
                        if (x + dx < 0 || x + dx >= w || z + dz < 0 || z + dz >= l) continue;
                        int o = c + dz * w + dx;
                        if (partOf[o] >= 0 || placed[o] || id[o] == 0 && !filler[o]) continue;
                        partOf[o] = p;
                        if (n == partCells.length) partCells = Arrays.copyOf(partCells, n * 2);
                        partCells[n++] = o;
                    }
                }
                partEnd[p] = n;
                partBox[p] = box;
                partStands[p] = stands;
            }
            for (int p = first; p < parts; p++) for (int i = partStart[p]; i < partEnd[p]; i++) {
                int column = partCells[i] - base, u = under[column];
                if (partStands[p] && u >= 0) waits(u, p);
                if (partStands[p]) under[column] = p;
            }
        }
        opened = new boolean[parts];
        for (int p = 0; p < parts; p++) if (partStands[p] && partWaits[p] == 0) opened(p);
    }

    private void waits(int lower, int upper) {
        int k = aboves[lower];
        if (above[lower] == null) above[lower] = new int[4];
        for (int i = k - 1; i >= 0; i--) if (above[lower][i] == upper) return;
        if (k == above[lower].length) above[lower] = Arrays.copyOf(above[lower], k * 2);
        above[lower][k] = upper;
        aboves[lower] = k + 1;
        partWaits[upper]++;
    }

    private void opened(int p) {
        if (opened[p]) return;
        opened[p] = true;
        if (opens == open.length) open = Arrays.copyOf(open, opens * 2);
        open[opens++] = p;
    }

    private void partDone(int p) {
        for (int i = 0; i < aboves[p]; i++) if (--partWaits[above[p][i]] == 0) opened(above[p][i]);
    }

    /** The part to go on with: the one above the last, or the nearest; -1 when there is none left. */
    private int nextPart() {
        int best = -1, x = cx(last), y = cy(last), z = cz(last);
        float least = FAR;
        for (int i = 0; i < opens; i++) {
            int p = open[i];
            int[] b = partBox[p];
            float k = Math.max(0, Math.max(b[0] - x, x - b[2])) + Math.max(0, Math.max(b[1] - z, z - b[3]));
            int dy = partY[p] - y;
            k += dy > 1 ? dy * 3 : dy < 0 ? -dy * 1.5f : 0;
            // small things in a room before its walls grow higher
            k += Math.min(2, (partEnd[p] - partStart[p]) * 0.01f);
            if (k < least) {
                least = k;
                best = i;
            }
        }
        if (best >= 0) {
            int p = open[best];
            open[best] = open[--opens];
            return p;
        }
        // hanging parts that nothing has reached, and parts that wait for each other
        for (int p = 0; p < parts; p++) if (!opened[p]) {
            opened[p] = true;
            return p;
        }
        return -1;
    }

    private void read() {
        int sw = site.width(), sh = site.height(), sl = site.length();
        total = 0;
        for (int y = 0; y < h; y++) for (int z = 0; z < l; z++) for (int x = 0; x < w; x++) {
            int c = (y * l + z) * w + x, bx = x - AROUND, by = y - below, bz = z - AROUND;
            solid[c] = site.stands(bx, by, bz);
            if (site.filled(bx, by, bz)) {
                solid[c] = filler[c] = placed[c] = true;
                old++;
                continue;
            }
            if (bx < 0 || by < 0 || bz < 0 || bx >= sw || by >= sh || bz >= sl) continue;
            int i = site.id(bx, by, bz);
            if (i == 0) continue;
            id[c] = (char) i;
            total++;
            turned |= site.look(i) >= 0 || site.on(i) != ANY;
            if ((site.kind(i) & WITH_OTHER) != 0 || site.done(bx, by, bz)) {
                placed[c] = true;
                now++;
            }
        }
        total = Math.max(1, total);
    }

    /** Water and lava that hang together: which pool a cell is in (0 none), and how many places each still runs out at. */
    private int[] pool, gaps;
    /** Whether water may run out; whether there is any that would; whether a pool was closed since it was looked at last. */
    private boolean pour, poured, closed;

    private void pools() {
        if (pour) return;
        int pools = 0, n;
        for (int s = 0; s < id.length; s++) {
            if (id[s] == 0 || pool != null && pool[s] > 0 || !flows(s)) continue;
            if (pool == null) {
                pool = new int[id.length];
                gaps = new int[16];
            }
            if (++pools == gaps.length) gaps = Arrays.copyOf(gaps, pools * 2);
            pool[s] = pools;
            queue[0] = s;
            n = 1;
            while (n > 0) {
                int c = queue[--n];
                for (int d = 0; d < 6; d++) {
                    int o = beside(c, d);
                    if (o < 0) continue;
                    if (flows(o)) {
                        if (pool[o] > 0) continue;
                        pool[o] = pools;
                        if (n == queue.length) queue = Arrays.copyOf(queue, n * 2);
                        queue[n++] = o;
                    } else if (d != 1 && (!solid[o] || filler[o])) gaps[pools]++;
                }
            }
            if (gaps[pools] > 0) poured = true;
        }
    }

    /** Whether one can swim there, now or once the pool is filled: nothing is missing that holds its water. */
    private boolean swims(int c) {
        return pool[c] > 0 && gaps[pool[c]] == 0 && (site.kind(id[c]) & FILLS) != 0;
    }

    private boolean flows(int c) {
        return id[c] != 0 && (site.kind(id[c]) & FLOWS) != 0;
    }

    /** A block of the building was put down: water beside or above it cannot run out there any more. */
    private void closes(int c) {
        for (int d = 1; d < 6; d++) {
            int o = beside(c, d);
            if (o >= 0 && pool[o] > 0 && --gaps[pool[o]] == 0) closed = true;
        }
    }

    /** Whether some blocks turn with the player; whether that is left aside, because no spot is right for what is left. */
    private boolean turned, anyhow;

    private boolean carries(int c) {
        return filler[c] || id[c] != 0 && (site.kind(id[c]) & SOLID) != 0;
    }

    /** Building something below what stands already: whoever does has to get under it. As dear as this many filler blocks. */
    private static final int HANGING = 4, RING = 8;
    private long[][] ring = new long[RING][1024];
    private final int[] in = new int[RING];
    private int waiting;

    private void push(int price, int at, int c) {
        // what is cheaper than the price now is looked at with it
        int r = Math.max(price, at) & RING - 1;
        if (in[r] == ring[r].length) ring[r] = Arrays.copyOf(ring[r], in[r] * 2);
        ring[r][in[r]++] = (long) at << 32 | c;
        waiting++;
    }

    /**
     * Joins what touches nothing, or only something above it, with as few filler blocks as it takes: a flood from the ground that goes
     * up and sideways through the building for free, through air at a price, and down through the building at another.
     */
    private void connect() {
        int n = id.length;
        int[] cost = new int[n], from = new int[n];
        Arrays.fill(cost, Integer.MAX_VALUE);
        boolean any = false;
        for (int c = 0; c < n; c++) if (solid[c]) {
            // only the surface matters
            boolean edge = false;
            for (int d = 0; d < 6 && !edge; d++) {
                int b = beside(c, d);
                edge = b >= 0 && !solid[b];
            }
            cost[c] = 0;
            from[c] = -1;
            if (!edge) continue;
            push(0, 0, c);
            any = true;
        }
        if (!any) {
            // in the open sky: the lowest layer is where it begins
            for (int c = 0; c < n; c++) if (carries(c)) {
                cost[c] = 0;
                from[c] = -1;
                begin = c;
                push(0, 0, c);
                break;
            }
        }
        for (int price = 0; waiting > 0; price++) {
            int r = price & RING - 1;
            for (int i = 0; i < in[r]; i++) {
                int c = (int) ring[r][i], own = (int) (ring[r][i] >> 32);
                waiting--;
                if (cost[c] != own) continue;
                if (own > 0 && carries(c) && !filler[c] && !carries(from[c])) {
                    // another part: the way that led here becomes filler, and the part is as good as the ground from now on
                    for (int p = from[c]; p >= 0 && cost[p] > 0; p = from[p]) {
                        if (!carries(p)) {
                            filler[p] = true;
                            fillers++;
                            total++;
                        }
                        cost[p] = 0;
                        push(price, 0, p);
                    }
                    own = cost[c] = 0;
                    // all of the part at once, before its other blocks get filler of their own
                    int size = 0;
                    queue[size++] = c;
                    while (size > 0) {
                        int e = queue[--size];
                        for (int d = 1; d < 6; d++) {
                            int o = beside(e, d);
                            if (o < 0 || cost[o] == 0 || !carries(o)) continue;
                            cost[o] = 0;
                            from[o] = e;
                            push(price, 0, o);
                            if (size == queue.length) queue = Arrays.copyOf(queue, size * 2);
                            queue[size++] = o;
                        }
                    }
                }
                for (int d = 0; d < 6; d++) {
                    int o = beside(c, d);
                    if (o < 0) continue;
                    boolean free = carries(o);
                    // through a block that carries nothing no other can be placed
                    if (!free && id[o] != 0) continue;
                    int k = own + (free ? 0 : 1) + (d == 0 ? HANGING : 0);
                    if (k >= cost[o] || k > (fill || free ? 48 : 0)) continue;
                    cost[o] = k;
                    from[o] = c;
                    push(price, k, o);
                }
            }
            in[r] = 0;
        }
        ring = null;
    }

    /** With nothing around to build against: the block that has to be there first. */
    private int begin = -1;

    /** Where the player is when it begins: the free place to stand nearest to where they are now. */
    private void start(int px, int py, int pz) {
        int x = Math.max(0, Math.min(w - 1, px + AROUND)), y = Math.max(1, Math.min(h - 2, py + below)), z = Math.max(0, Math.min(l - 1, pz + AROUND));
        if (begin >= 0) {
            add(PLACE, begin, begin + up);
            placed[begin] = true;
            solid[begin] = true;
            if (pool != null) closes(begin);
            now++;
            player = begin + up;
            last = begin;
            lastItem = site.item(id[begin]);
            flood(player);
            return;
        }
        long best = Long.MAX_VALUE;
        player = -1;
        for (int c = up; c < id.length - up; c++) if (standing(c)) {
            long dx = cx(c) - x, dy = (cy(c) - y) * 2, dz = cz(c) - z, d = dx * dx + dy * dy + dz * dz;
            if (d < best) {
                best = d;
                player = c;
            }
        }
        if (player < 0) player = (y * l + z) * w + x;
        last = player;
        flood(player);
    }

    // ---- standing and walking

    private boolean free(int c) {
        return !solid[c];
    }

    /** Feet here: something below, and room for the body. */
    private boolean standing(int c) {
        return c >= up && c < id.length - up && solid[c - up] && !solid[c] && !solid[c + up];
    }

    /** How many steps there were when the walkable cells were last found from the start; and the layer being worked on. */
    private int fresh = -1, level;

    private void reset() {
        fresh = count;
        Arrays.fill(walk, false);
        flood(player);
    }

    /** Marks everything that can be walked to from here, with steps of one block up or down, so that there is a way back too. */
    private void flood(int from) {
        if (walk[from]) return;
        int head = 0, tail = 0;
        walk[from] = true;
        queue[tail++] = from;
        while (head < tail) {
            int c = queue[head++];
            if (tail + 12 > queue.length) queue = Arrays.copyOf(queue, queue.length * 2);
            for (int d = 2; d < 6; d++) {
                int o = beside(c, d);
                if (o < 0) continue;
                if (standing(o)) {
                    if (!walk[o]) { walk[o] = true; queue[tail++] = o; }
                } else if (o + up < id.length - up && standing(o + up) && free(c + up) && c + 2 * up < id.length && free(c + 2 * up)) {
                    if (!walk[o + up]) { walk[o + up] = true; queue[tail++] = o + up; }
                } else if (o - up >= up && free(o) && free(o + up) && standing(o - up)) {
                    if (!walk[o - up]) { walk[o - up] = true; queue[tail++] = o - up; }
                } else if (pool != null && free(o) && free(o + up)) {
                    // into a pool that holds water: down to its floor, and swimming up again
                    int s = o;
                    while (s - up >= up && free(s - up) && (s == o || swims(s))) s -= up;
                    if (swims(s) && standing(s) && !walk[s]) { walk[s] = true; queue[tail++] = s; }
                }
            }
            if (pool == null || !swims(c)) continue;
            if (placed[c]) {
                // in water that is there already one can stay at any height
                boolean over = false;
                for (int d = 0; d < 6; d++) {
                    int o = beside(c, d);
                    if (o < 0 || o + up >= id.length || !placed[o] || !swims(o) || !free(o + up)) continue;
                    over |= d == 1;
                    if (!walk[o]) { walk[o] = true; queue[tail++] = o; }
                }
                if (over) continue;
            }
            int top = c;
            while (top + 2 * up < id.length && swims(top) && free(top + up)) top += up;
            for (int s = top; s > c; s -= up) for (int d = 2; d < 6; d++) {
                int o = beside(s, d);
                if (tail + 12 > queue.length) queue = Arrays.copyOf(queue, queue.length * 2);
                if (o >= 0 && standing(o) && !walk[o]) { walk[o] = true; queue[tail++] = o; }
            }
        }
    }

    /** After something was put at a cell: who can no longer stand, and where one can stand now. */
    private void settled(int c) {
        walk[c] = false;
        if (c >= up) walk[c - up] = false;
        int on = c + up;
        if (on >= id.length - up || !standing(on)) return;
        for (int d = 2; d < 6; d++) {
            int o = beside(on, d);
            if (o < 0) continue;
            if (walk[o] || o + up < walk.length && walk[o + up] || walk[o - up]) {
                flood(on);
                return;
            }
        }
    }

    // ---- reaching

    /** Whether a block can be placed at a cell by someone standing at another: near enough, and a side to click on is in sight. */
    private boolean reaches(int feet, int c) {
        if (c == feet || c == feet + up) return false;
        if (turned && !anyhow && id[c] != 0) {
            int look = site.look(id[c]), on = site.on(id[c]);
            if (look >= 0 || on != ANY) return faces(feet, c, look, on);
        }
        if (reaches(feet, c, 0, 0)) return true;
        // sneaking, one can lean over the edge of the block one stands on
        int dx = cx(c) - cx(feet), dz = cz(c) - cz(feet);
        if (cy(c) >= cy(feet) || dx == 0 && dz == 0 || Math.abs(dx) + Math.abs(dz) > 2 || cy(feet) - cy(c) > 2) return false;
        int lean = Math.abs(dx) >= Math.abs(dz) ? dx > 0 ? 5 : 4 : dz > 0 ? 3 : 2, o = beside(feet, lean);
        return o >= 0 && !solid[o] && !solid[o + up] && reaches(feet, c, DX[lean] * 0.75f, DZ[lean] * 0.75f);
    }

    /** The same for a block that turns with the player: someone who looks that way while placing it. */
    private boolean faces(int feet, int c, int look, int on) {
        if (!held(c, on)) return false;
        if (faces(feet, c, look, on, 0, 0)) return true;
        int dx = cx(c) - cx(feet), dz = cz(c) - cz(feet), out;
        if (cy(c) >= cy(feet) || cy(feet) - cy(c) > 2) return false;
        // sneaking over the edge and looking back, as for the lowest stairs of a roof
        if (look >= 0) out = look ^ 1;
        else if (dx == 0 && dz == 0 || Math.abs(dx) + Math.abs(dz) > 2) return false;
        else out = Math.abs(dx) >= Math.abs(dz) ? dx > 0 ? 5 : 4 : dz > 0 ? 3 : 2;
        int o = beside(feet, out);
        return o >= 0 && !solid[o] && !solid[o + up] && faces(feet, c, look, on, DX[out] * 0.75f, DZ[out] * 0.75f);
    }

    /** Whether it may be put on the block below, which is all one can click on while jumping. */
    private boolean under(int c) {
        return !turned || anyhow || filler[c] || id[c] == 0 || (site.on(id[c]) & 1) != 0;
    }

    /**
     * The half of a neighbour's side that is there to click on, seen from the cell in the other direction: 1 the upper, -1 the
     * lower, 0 all of it. A slab has one half, and stairs are whole only at their back.
     */
    private int half(int o, int d) {
        if (!turned || d < 2 || filler[o] || id[o] == 0) return 0;
        int on = site.on(id[o]);
        return on != UPPER && on != LOWER || site.look(id[o]) == (d ^ 1) ? 0 : on == UPPER ? 1 : -1;
    }

    /** Whether one of the neighbours it may be clicked on stands. */
    private boolean held(int c, int on) {
        for (int d = 0; d < 6; d++) if ((on >> d & 1) != 0) {
            int o = beside(c, d);
            if (o >= 0 && solid[o]) return true;
        }
        return false;
    }

    private boolean faces(int feet, int c, int look, int on, float offX, float offZ) {
        float ex = cx(feet) + 0.5f + offX, ey = cy(feet) + EYE - (offX != 0 || offZ != 0 ? 0.08f : 0), ez = cz(feet) + 0.5f + offZ;
        float mx = cx(c) + 0.5f - ex, my = cy(c) + 0.5f - ey, mz = cz(c) + 0.5f - ez;
        if (mx * mx + my * my + mz * mz > REACH * REACH) return false;
        for (int d = 0; d < 6; d++) {
            int o = beside(c, d);
            if (o < 0 || !solid[o] || (on >> d & 1) == 0) continue;
            int half = half(o, d);
            for (int at = 0; at < 9; at++) {
                float a = (at % 3 - 1) * 0.35f, b = (at / 3 - 1) * 0.35f;
                float fx = cx(c) + 0.5f + DX[d] * 0.42f + (DX[d] == 0 ? a : 0), fy = cy(c) + 0.5f + DY[d] * 0.42f + (DY[d] == 0 ? DX[d] == 0 ? b : a : 0), fz = cz(c) + 0.5f + DZ[d] * 0.42f + (DZ[d] == 0 ? b : 0);
                // on the side of a block, the half that is clicked decides
                if (d > 1 && (on == UPPER && fy < cy(c) + 0.6f || on == LOWER && fy > cy(c) + 0.4f)) continue;
                if (half > 0 && fy < cy(c) + 0.6f || half < 0 && fy > cy(c) + 0.4f) continue;
                float dx = fx - ex, dy = fy - ey, dz = fz - ez;
                if (dx * DX[d] + dy * DY[d] + dz * DZ[d] <= 0.05f || dx * dx + dy * dy + dz * dz > REACH * REACH) continue;
                if (look >= 0) {
                    // well inside the quarter that counts as this direction
                    float ahead = dx * DX[look] + dz * DZ[look], aside = Math.abs(dx * DZ[look]) + Math.abs(dz * DX[look]);
                    if (ahead < 0.25f || aside * 1.3f > ahead) continue;
                }
                if (sees(ex, ey, ez, fx, fy, fz)) return true;
            }
        }
        return false;
    }

    private boolean reaches(int feet, int c, float offX, float offZ) {
        float ex = cx(feet) + 0.5f + offX, ey = cy(feet) + EYE - (offX != 0 || offZ != 0 ? 0.08f : 0), ez = cz(feet) + 0.5f + offZ;
        int x = cx(c), y = cy(c), z = cz(c);
        float dx = x + 0.5f - ex, dy = y + 0.5f - ey, dz = z + 0.5f - ez;
        if (dx * dx + dy * dy + dz * dz > REACH * REACH) return false;
        for (int d = 0; d < 6; d++) {
            int o = beside(c, d);
            // the side of the neighbour that faces the empty cell must face the eye too
            if (o < 0 || !solid[o]) continue;
            float in = 0.42f;
            float fx = x + 0.5f + DX[d] * in, fy = y + 0.5f + DY[d] * in + half(o, d) * 0.25f, fz = z + 0.5f + DZ[d] * in;
            if ((fx - ex) * DX[d] + (fy - ey) * DY[d] + (fz - ez) * DZ[d] <= 0.05f) continue;
            // the side itself is a little further away than the cell's middle
            float px = fx + DX[d] * 0.08f - ex, py = fy + DY[d] * 0.08f - ey, pz = fz + DZ[d] * 0.08f - ez;
            if (px * px + py * py + pz * pz > 4.45f * 4.45f) continue;
            if (sees(ex, ey, ez, fx, fy, fz)) return true;
        }
        return false;
    }

    private boolean sees(float ax, float ay, float az, float bx, float by, float bz) {
        int x = (int) ax, y = (int) ay, z = (int) az, tx = (int) bx, ty = (int) by, tz = (int) bz;
        float dx = bx - ax, dy = by - ay, dz = bz - az;
        int sx = dx > 0 ? 1 : -1, sy = dy > 0 ? 1 : -1, sz = dz > 0 ? 1 : -1;
        float ux = dx == 0 ? FAR : Math.abs(1 / dx), uy = dy == 0 ? FAR : Math.abs(1 / dy), uz = dz == 0 ? FAR : Math.abs(1 / dz);
        float mx = dx == 0 ? FAR : (dx > 0 ? x + 1 - ax : ax - x) * ux, my = dy == 0 ? FAR : (dy > 0 ? y + 1 - ay : ay - y) * uy, mz = dz == 0 ? FAR : (dz > 0 ? z + 1 - az : az - z) * uz;
        for (int i = 0; i < 24; i++) {
            if (x == tx && y == ty && z == tz) return true;
            if (mx <= my && mx <= mz) { x += sx; mx += ux; }
            else if (my <= mz) { y += sy; my += uy; }
            else { z += sz; mz += uz; }
            if (!inside(x, y, z)) return false;
            if (solid[(y * l + z) * w + x]) return x == tx && y == ty && z == tz;
        }
        return false;
    }

    /** The best place to stand for a cell, seen from where the player is: the one with the shortest walk; -1 when there is none. */
    private int spot(int c, int from) {
        if (low(from) == 0 && reaches(from, c)) return from;
        int x = cx(c), y = cy(c), z = cz(c), px = cx(from), py = cy(from), pz = cz(from), best = -1;
        float least = FAR;
        for (int fy = Math.min(h - 2, y + 3); fy >= Math.max(1, y - 5); fy--) for (int dz = -4; dz <= 4; dz++) {
            int fz = z + dz;
            if (fz < 0 || fz >= l) continue;
            int row = (fy * l + fz) * w;
            for (int fx = Math.max(0, x - 4), end = Math.min(w - 1, x + 4); fx <= end; fx++) {
                if (!walk[row + fx]) continue;
                float k = Math.abs(fx - px) + Math.abs(fz - pz) + Math.abs(fy - py) * 1.5f;
                // not from the far edge of the reach when a nearer place costs next to nothing
                k += 0.15f * (Math.abs(fx - x) + Math.abs(dz));
                k += low(row + fx);
                if (k >= least || !reaches(row + fx, c)) continue;
                least = k;
                best = row + fx;
            }
        }
        return best;
    }

    // ---- one layer

    /** Whether everything a block needs is there: something to place it against, and what it stands or hangs on. */
    private boolean ready(int c) {
        if (placed[c]) return false;
        if (!filler[c]) {
            int kind = site.kind(id[c]);
            if (!pour && (kind & FLOWS) != 0) {
                // from the floor of the pool upwards
                if (gaps[pool[c]] > 0 || c >= up && !placed[c - up] && flows(c - up)) return false;
            }
            if ((kind & (BELOW | FALLS)) != 0) {
                int o = beside(c, 0);
                if (o >= 0 && !solid[o]) return !waits(o);
            }
            if ((kind & SIDE) != 0) {
                int o = beside(c, site.side(id[c]));
                if (o >= 0 && !solid[o]) return !waits(o) && touches(c);
            }
        }
        return touches(c);
    }

    /** Whether something is still to come there that it can stand on. */
    private boolean waits(int c) {
        return !placed[c] && carries(c);
    }

    private boolean touches(int c) {
        for (int d = 0; d < 6; d++) {
            int o = beside(c, d);
            if (o >= 0 && solid[o]) return true;
        }
        return false;
    }

    private int[] heads = new int[0], nexts = new int[0], cells = new int[0];
    private static final int BUCKET = 4;

    /** Places what can be placed of these cells, and returns how many are left, moved to the front. */
    private int layer(int[] open, int n, int y) {
        level = y;
        if (count - fresh > 400) reset();
        int bw = (w + BUCKET - 1) / BUCKET, bl = (l + BUCKET - 1) / BUCKET;
        if (heads.length < bw * bl) heads = new int[bw * bl];
        Arrays.fill(heads, -1);
        if (nexts.length < n) {
            nexts = new int[n + n / 2];
            cells = new int[n + n / 2];
        }
        for (int i = 0; i < n; i++) {
            int c = open[i], b = cz(c) / BUCKET * bw + cx(c) / BUCKET;
            cells[i] = c;
            nexts[i] = heads[b];
            heads[b] = i;
        }
        int left = n;
        while (left > 0 && !stop) {
            int found = next(bw, bl);
            if (found < 0) {
                // blocks that were put down can have opened a way, or closed one
                if (fresh != count) {
                    reset();
                    continue;
                }
                if (turned && !anyhow) {
                    // no filler blocks only to look the other way
                    anyhow = true;
                    continue;
                }
                if (climb(bw, bl)) continue;
                break;
            }
            anyhow = false;
            int c = cells[found], b = cz(c) / BUCKET * bw + cx(c) / BUCKET;
            for (int i = heads[b], p = -1; i >= 0; p = i, i = nexts[i]) if (i == found) {
                if (p < 0) heads[b] = nexts[i];
                else nexts[p] = nexts[i];
                break;
            }
            left--;
            if (!placed[c]) put(c, chosen);
        }
        int k = 0;
        for (int b = 0; b < bw * bl; b++) for (int i = heads[b]; i >= 0; i = nexts[i]) if (!placed[cells[i]]) open[k++] = cells[i];
        return pool == null ? k : filled(open, k);
    }

    /** Water that was left: what is filled by itself by now. */
    private int filled(int[] open, int n) {
        int k = 0;
        for (int i = 0; i < n; i++) if (!placed[open[i]] && fills(open[i])) itself(open[i]);
        for (int i = 0; i < n; i++) if (!placed[open[i]]) open[k++] = open[i];
        return k;
    }

    /** Whether water comes there by itself: there is some on two sides, and it cannot run away downwards. */
    private boolean fills(int c) {
        if (!flows(c) || (site.kind(id[c]) & FILLS) == 0 || !pour && gaps[pool[c]] > 0) return false;
        int wet = 0, under = beside(c, 0);
        if (under < 0 || !solid[under] && !(placed[under] && flows(under))) return false;
        for (int d = 2; d < 6; d++) {
            int o = beside(c, d);
            if (o >= 0 && placed[o] && flows(o)) wet++;
        }
        return wet > 1;
    }

    private int[] wet = new int[256];

    /** Water that comes by itself, and all that follows from it. A step each, in case one does not. */
    private void itself(int c) {
        wet[0] = c;
        for (int n = 1; n > 0; ) {
            c = wet[--n];
            if (!placed[c]) {
                add(PLACE, c, player);
                placed[c] = true;
                now++;
            }
            for (int d = 1; d < 6; d++) {
                int o = beside(c, d);
                if (o < 0 || placed[o] || !fills(o)) continue;
                add(PLACE, o, player);
                placed[o] = true;
                now++;
                if (n == wet.length) wet = Arrays.copyOf(wet, n * 2);
                wet[n++] = o;
            }
        }
    }

    private void put(int c, int from) {
        // jumped, and put under the feet
        if (c == from) from = c + up;
        int what = filler[c] ? FILL : PLACE;
        walked += Math.abs(cx(from) - cx(player)) + Math.abs(cz(from) - cz(player)) + Math.abs(cy(from) - cy(player));
        int item = what == FILL ? -2 : site.item(id[c]);
        if (item != lastItem) switches++;
        if (what == PLACE && turned) {
            int look = site.look(id[c]), on = site.on(id[c]);
            if (from == c + up ? (on & 1) == 0 : (look >= 0 || on != ANY) && !faces(from, c, look, on)) astray++;
        }
        lastItem = item;
        add(what, c, from);
        placed[c] = true;
        now++;
        player = from;
        last = c;
        if (pool != null && pool[c] > 0) itself(c);
        if (!carries(c)) return;
        solid[c] = true;
        if (pool != null && !filler[c]) closes(c);
        for (int d = 0; d < 6; d++) {
            int o = beside(c, d);
            if (o >= 0 && partOf[o] >= 0 && !partStands[partOf[o]]) opened(partOf[o]);
        }
        if (from == c + up) {
            walk[c] = false;
            if (c >= up) walk[c - up] = false;
            flood(from);
        }
        settled(c);
    }

    /** Where the player stands for the cell that {@link #next} found. */
    private int chosen;

    /** The cheapest block to place next, near the last one: little walking, the same item, no holes left behind. */
    private int next(int bw, int bl) {
        int bx = cx(last) / BUCKET, bz = cz(last) / BUCKET, most = Math.max(bw, bl), best = -1, tried = 0;
        float least = FAR;
        for (int r = 0; r <= most; r++) {
            // nothing in a farther ring can be cheaper
            if (best >= 0 && (r - 1) * BUCKET * 0.35f > least) break;
            boolean any = false;
            for (int dz = -r; dz <= r; dz++) {
                int z = bz + dz;
                if (z < 0 || z >= bl) continue;
                int over = Math.abs(dz) == r ? 1 : 2 * r;
                for (int dx = -r; dx <= r; dx += Math.max(1, over)) {
                    int x = bx + dx;
                    if (x < 0 || x >= bw) continue;
                    any = true;
                    for (int i = heads[z * bw + x]; i >= 0; i = nexts[i]) {
                        int c = cells[i];
                        float k = price(c);
                        if (k >= least || !ready(c)) continue;
                        int feet = place(c, k, least);
                        tried++;
                        if (feet < 0) continue;
                        k = priced;
                        if (k >= least) continue;
                        least = k;
                        best = i;
                        chosen = feet;
                    }
                }
            }
            if (!any && r > 0 || tried > 600 && best >= 0) break;
        }
        return best;
    }

    /** What a block costs before the walk is looked at. */
    private float price(int c) {
        int kind = filler[c] ? SOLID : site.kind(id[c]), item = filler[c] ? -2 : site.item(id[c]);
        int dx = Math.abs(cx(c) - cx(last)), dy = Math.abs(cy(c) - cy(last)), dz = Math.abs(cz(c) - cz(last));
        float k = (dx + dz) * 0.35f + dy * 0.5f + (dx > 0 && dz > 0 ? 0.3f : 0);
        if (item != lastItem) k += SWITCH;
        if ((kind & LATE) != 0) k += LATER * 2;
        else if ((kind & SOLID) == 0) k += LATER;
        // one with many neighbours is in a corner that would be left behind
        for (int d = 2; d < 6; d++) {
            int o = beside(c, d);
            if (o < 0 || solid[o] || id[o] == 0 && !filler[o]) k -= 0.12f;
        }
        return k;
    }

    private float priced;

    /** Standing below the layer: whoever does cannot get on top of it any more. */
    private float low(int feet) {
        return Math.max(0, level - cy(feet)) * 2.6f;
    }

    /** Where to stand for it, with the walk added to its price; -1 when it cannot be reached or costs more than the best so far. */
    private int place(int c, float k, float least) {
        int feet = spot(c, player), best = -1;
        if (feet >= 0) {
            float p = k + low(feet) + (feet == player ? 0 : 0.6f + 0.5f * (Math.abs(cx(feet) - cx(player)) + Math.abs(cz(feet) - cz(player)) + Math.abs(cy(feet) - cy(player))));
            if (p < least) {
                least = priced = p;
                best = feet;
            }
        }
        // jumping, with the block put where the feet were
        if (walk[c] && standing(c) && carries(c) && under(c) && c + 2 * up < id.length && free(c + 2 * up) && cy(c) < h - 2) {
            float p = k + 1.8f + 0.5f * (Math.abs(cx(c) - cx(player)) + Math.abs(cz(c) - cz(player)) + Math.abs(cy(c) - cy(player)));
            if (p < least) {
                priced = p;
                best = c;
            }
        }
        return best;
    }

    // ---- filler to get somewhere

    private int[] heap = new int[1024];
    private float[] heapCost = new float[1024];
    private int heaped;
    private float[] dist;
    private int[] via;
    private int[] touched = new int[1024];
    private int touches;

    /**
     * Finds the cheapest way to a place from which one of the cells can be placed, putting filler blocks under the feet or ahead where
     * it needs them, and goes there. False when there is none.
     */
    private boolean climb(int bw, int bl) {
        if (dist == null) {
            dist = new float[id.length];
            via = new int[id.length];
            Arrays.fill(dist, FAR);
        }
        for (int i = 0; i < touches; i++) dist[touched[i]] = FAR;
        touches = 0;
        heaped = 0;
        // towards the nearest of them
        aim = -1;
        for (int b = 0, near = Integer.MAX_VALUE; b < bw * bl; b++) for (int i = heads[b]; i >= 0; i = nexts[i]) {
            int c = cells[i], d = Math.abs(cx(c) - cx(player)) + Math.abs(cz(c) - cz(player)) + 2 * Math.abs(cy(c) - cy(player));
            if (d >= near || !ready(c)) continue;
            near = d;
            aim = c;
        }
        if (aim < 0) return false;
        // a building full of closed rooms has many that no way leads to: less and less time for each
        int most = lost > 30 ? 4000 : 40_000;
        reach(player, 0, -1);
        int goal = -1, tries = 0;
        float least = FAR;
        while (heaped > 0) {
            int c = pop();
            float k = dist[c];
            if (popped != k + ahead(c)) continue;
            if (k > 160 || popped >= least || ++tries > most) break;
            if (c != player && k + low(c) < least && helps(c, bw, bl)) {
                goal = c;
                least = k + low(c);
            }
            for (int d = 2; d < 6; d++) {
                int o = beside(c, d);
                if (o < 0 || o + up >= id.length - up) continue;
                if (standing(o)) reach(o, k + 0.3f, c);
                else if (standing(o + up) && free(c + 2 * up >= id.length ? c : c + 2 * up)) reach(o + up, k + 0.5f, c);
                else if (free(o) && free(o + up)) {
                    // down: a fall costs hearts, and there is no way back
                    int f = o;
                    while (f >= 2 * up && free(f - up)) f -= up;
                    if (standing(f)) {
                        int fall = cy(o) - cy(f);
                        reach(f, k + (fall <= 1 ? 0.4f : 4 + fall * (fall > 3 ? 1.5f : 0.3f)), c);
                    }
                    // a filler block ahead to step on
                    int g = o - up;
                    if (fill && g >= 0 && id[g] == 0 && !solid[g] && solid[c - up]) reach(o, k + 3.2f, c);
                }
            }
            // a filler block under the feet
            if (fill && id[c] == 0 && c + 2 * up < id.length && free(c + 2 * up) && cy(c) < h - 2 && !filler[c]) reach(c + up, k + 2.6f, c);
        }
        if (goal < 0) {
            lost++;
            return false;
        }
        int n = 0;
        int[] way = new int[256];
        for (int c = goal; c >= 0 && c != player; c = via[c]) {
            if (n == way.length) way = Arrays.copyOf(way, n * 2);
            way[n++] = c;
        }
        for (int i = n - 1; i >= 0; i--) {
            int c = way[i], g = c - up;
            // a filler block of this very way stands in it: from here on it is looked at anew
            if (!free(c) || !free(c + up)) return i < n - 1;
            if (!solid[g]) {
                // under the feet when it goes straight up, ahead otherwise
                filler[g] = true;
                fillers++;
                total++;
                put(g, g == player ? g : player);
            }
            player = c;
        }
        reset();
        return true;
    }

    /** Whether one of the open cells can be placed from here. */
    private boolean helps(int feet, int bw, int bl) {
        int x = cx(feet), z = cz(feet), y = cy(feet);
        for (int bz = Math.max(0, z - 4) / BUCKET, ez = Math.min(l - 1, z + 4) / BUCKET; bz <= ez; bz++) for (int bx = Math.max(0, x - 4) / BUCKET, ex = Math.min(w - 1, x + 4) / BUCKET; bx <= ex; bx++)
            for (int i = heads[bz * bw + bx]; i >= 0; i = nexts[i]) {
                int c = cells[i];
                if (Math.abs(cy(c) - y) > 6 || placed[c]) continue;
                // its own cell too: jumped, and put under the feet
                if ((reaches(feet, c) || c == feet && carries(c) && standing(c) && under(c)) && ready(c)) return true;
            }
        return false;
    }

    private float popped;
    private int aim, lost;

    /** At least what is still to walk to the cell aimed at. */
    private float ahead(int c) {
        return 0.28f * Math.max(0, Math.abs(cx(c) - cx(aim)) + Math.abs(cz(c) - cz(aim)) - 5);
    }

    private void reach(int c, float k, int by) {
        if (k >= dist[c]) return;
        if (dist[c] == FAR) {
            if (touches == touched.length) touched = Arrays.copyOf(touched, touches * 2);
            touched[touches++] = c;
        }
        dist[c] = k;
        via[c] = by;
        if (heaped == heap.length) {
            heap = Arrays.copyOf(heap, heaped * 2);
            heapCost = Arrays.copyOf(heapCost, heaped * 2);
        }
        k += ahead(c);
        int i = heaped++;
        while (i > 0 && heapCost[(i - 1) / 2] > k) {
            heap[i] = heap[(i - 1) / 2];
            heapCost[i] = heapCost[(i - 1) / 2];
            i = (i - 1) / 2;
        }
        heap[i] = c;
        heapCost[i] = k;
    }

    private int pop() {
        int c = heap[0];
        popped = heapCost[0];
        int end = heap[--heaped];
        float k = heapCost[heaped];
        int i = 0;
        while (2 * i + 1 < heaped) {
            int s = 2 * i + 1;
            if (s + 1 < heaped && heapCost[s + 1] < heapCost[s]) s++;
            if (heapCost[s] >= k) break;
            heap[i] = heap[s];
            heapCost[i] = heapCost[s];
            i = s;
        }
        heap[i] = end;
        heapCost[i] = k;
        return c;
    }

    // ---- the end

    /** The filler blocks again, from the top down, each time the nearest of its height. */
    private void clear() {
        int[] all = new int[fillers + old];
        int n = 0;
        for (int c = 0; c < filler.length && n < all.length; c++) if (filler[c]) all[n++] = c;
        int at = player;
        for (int end = n; end > 0; ) {
            int y = cy(all[end - 1]), first = end - 1;
            while (first > 0 && cy(all[first - 1]) == y) first--;
            while (end > first) {
                int best = first;
                float least = FAR;
                for (int i = first; i < end; i++) {
                    float d = Math.abs(cx(all[i]) - cx(at)) + Math.abs(cz(all[i]) - cz(at));
                    if (d < least) {
                        least = d;
                        best = i;
                    }
                }
                at = all[best];
                add(BREAK, at, at + up < id.length ? at + up : at);
                all[best] = all[--end];
            }
        }
    }
}
