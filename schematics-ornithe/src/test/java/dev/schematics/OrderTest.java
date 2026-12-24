package dev.schematics;

import java.util.Random;

/** Replays the orders that {@link Order} makes and fails on every step a player could not do. */
public final class OrderTest {
    /** A building made in code: 1 to 9 full blocks of that item, 20 torch on the block below, 21 torch on the north side, 30 sand, 40 water, 41 lava,
     * 52 to 55 stairs that look north, south, west, east, 48 to 51 the same upside down, 56 and 57 slabs in the upper and
     * the lower half, 58 to 60 logs that lie along x, along z, and stand. */
    static class Shape implements Order.Site {
        final int w, h, l, below;
        final int[] id;
        boolean ground = true;

        Shape(int w, int h, int l, int below) {
            this.w = w; this.h = h; this.l = l; this.below = below;
            id = new int[w * h * l];
        }

        void set(int x, int y, int z, int to) { id[(y * l + z) * w + x] = to; }
        int get(int x, int y, int z) { return x < 0 || y < 0 || z < 0 || x >= w || y >= h || z >= l ? 0 : id[(y * l + z) * w + x]; }
        void box(int x0, int y0, int z0, int x1, int y1, int z1, int to) {
            for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) set(x, y, z, to);
        }

        @Override public int width() { return w; }
        @Override public int height() { return h; }
        @Override public int length() { return l; }
        @Override public int below() { return below; }
        @Override public int id(int x, int y, int z) { return get(x, y, z); }
        @Override public int item(int id) { return id; }
        @Override public int kind(int id) { return id == 20 ? Order.BELOW : id == 21 ? Order.SIDE : id == 30 ? Order.SOLID | Order.FALLS : id == 40 ? Order.LATE | Order.FLOWS | Order.FILLS : id == 41 ? Order.LATE | Order.FLOWS : Order.SOLID; }
        @Override public int side(int id) { return 2; }
        @Override public int look(int id) { return id >= 48 && id < 56 ? 2 + (id & 3) : -1; }
        @Override public int on(int id) { return id >= 48 && id < 52 || id == 56 ? Order.UPPER : id >= 52 && id < 58 ? Order.LOWER : id == 58 ? 48 : id == 59 ? 12 : id == 60 ? 3 : Order.ANY; }
        @Override public boolean stands(int x, int y, int z) { return ground && y == -below; }
        @Override public boolean done(int x, int y, int z) { return false; }
        @Override public boolean filled(int x, int y, int z) { return false; }
    }

    static int failures;
    private static String only;
    private static final int[][] SIDES = {{0, -1, 0}, {0, 1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
    private static final double[] ROOMS = {0.02, 0.05, 0.1, 0.15, 0.2, 0.3};

    /** How far one can look beside the best point of a face and still place the block: 0 to 0.3 of a block, -1 when no face can be hit. */
    static double room(boolean[] solid, int W, int L, int[] cell, int[] feet) {
        double best = -1;
        for (int lean = 0; lean < 5; lean++) {
            int[] to = lean == 0 ? new int[3] : SIDES[lean + 1];
            if (lean > 0 && (cell[1] >= feet[1] || solid[((feet[1] * L + feet[2] + to[2]) * W + feet[0] + to[0])])) continue;
            double[] eye = {feet[0] + 0.5 + to[0] * 0.75, feet[1] + (lean > 0 ? 1.54 : 1.62), feet[2] + 0.5 + to[2] * 0.75};
            for (int[] v : SIDES) {
                int[] o = {cell[0] + v[0], cell[1] + v[1], cell[2] + v[2]};
                if (!solid[(o[1] * L + o[2]) * W + o[0]]) continue;
                int n = v[0] != 0 ? 0 : v[1] != 0 ? 1 : 2, a = (n + 1) % 3, b = (n + 2) % 3;
                if ((cell[n] + 0.5 + v[n] * 0.5 - eye[n]) * v[n] <= 0) continue;
                for (int i = -4; i <= 4; i++) for (int k = -4; k <= 4; k++) {
                    if (!hits(solid, W, L, eye, cell, v, o, n, a, b, i * 0.1, k * 0.1)) continue;
                    double room = 0;
                    for (double r : ROOMS) {
                        if (Math.max(Math.abs(i), Math.abs(k)) * 0.1 + r > 0.5) break;
                        if (!hits(solid, W, L, eye, cell, v, o, n, a, b, i * 0.1 + r, k * 0.1) || !hits(solid, W, L, eye, cell, v, o, n, a, b, i * 0.1 - r, k * 0.1)
                            || !hits(solid, W, L, eye, cell, v, o, n, a, b, i * 0.1, k * 0.1 + r) || !hits(solid, W, L, eye, cell, v, o, n, a, b, i * 0.1, k * 0.1 - r)) break;
                        room = r;
                    }
                    if (room > best) best = room;
                }
            }
        }
        return best;
    }

    private static boolean hits(boolean[] solid, int W, int L, double[] eye, int[] cell, int[] v, int[] o, int n, int a, int b, double da, double db) {
        double[] to = new double[3];
        to[n] = cell[n] + 0.5 + v[n] * 0.501;
        to[a] = cell[a] + 0.5 + da;
        to[b] = cell[b] + 0.5 + db;
        double far = Math.sqrt((to[0] - eye[0]) * (to[0] - eye[0]) + (to[1] - eye[1]) * (to[1] - eye[1]) + (to[2] - eye[2]) * (to[2] - eye[2]));
        if (far > 4.5) return false;
        int steps = (int) (far * 40) + 1;
        for (int i = 0; i <= steps; i++) {
            int x = (int) Math.floor(eye[0] + (to[0] - eye[0]) * i / steps), y = (int) Math.floor(eye[1] + (to[1] - eye[1]) * i / steps), z = (int) Math.floor(eye[2] + (to[2] - eye[2]) * i / steps);
            if (x == o[0] && y == o[1] && z == o[2]) return true;
            if (solid[(y * L + z) * W + x]) return false;
        }
        return false;
    }

    static void fail(String name, String what) {
        failures++;
        if (failures < 40) System.out.println("  FAIL " + name + ": " + what);
    }

    static void check(String name, Shape s, int allowedHard, int allowedFill) {
        if (only != null && !name.contains(only)) return;
        long t = System.nanoTime();
        Order o = new Order(s, true);
        o.run(-2, 1 - s.below, -2);
        double ms = (System.nanoTime() - t) / 1e6;
        int pad = 8, W = s.w + pad * 2, H = s.h + s.below + pad * 2, L = s.l + pad * 2;
        boolean[] solid = new boolean[W * H * L], done = new boolean[s.id.length];
        if (s.ground) for (int z = 0; z < L; z++) for (int x = 0; x < W; x++) solid[(pad * L + z) * W + x] = true;
        int blocks = 0, placed = 0, filled = 0, broken = 0, none = 0, thin = 0, tight = 0;
        boolean look = s.id.length < 30000;
        for (int i : s.id) if (i != 0) blocks++;
        shut.clear();
        for (int i = 0; i < o.size(); i++) {
            int[] p = o.at(i), f = o.stand(i);
            int c = ((p[1] + s.below + pad) * L + p[2] + pad) * W + p[0] + pad, up = W * L, feet = ((f[1] + s.below + pad) * L + f[2] + pad) * W + f[0] + pad;
            if (o.what(i) == Order.BREAK) {
                if (!solid[c]) fail(name, "breaks nothing at step " + i);
                solid[c] = false;
                broken++;
                continue;
            }
            if (solid[c]) fail(name, "already something at step " + i);
            // the middle of a pool fills itself
            int wet = 0;
            for (int k = 2; k < 6; k++) if (s.get(p[0] + SIDES[k][0], p[1], p[2] + SIDES[k][2]) == 40 && done[(p[1] * s.l + p[2] + SIDES[k][2]) * s.w + p[0] + SIDES[k][0]]) wet++;
            boolean itself = wet > 1 && s.get(p[0], p[1], p[2]) == 40;
            boolean near = itself || solid[c - 1] || solid[c + 1] || solid[c - W] || solid[c + W] || solid[c - up] || solid[c + up];
            boolean first = i == 0 && !s.ground;
            if (!near && !first) fail(name, "touches nothing at step " + i + " " + p[0] + "," + p[1] + "," + p[2]);
            int id = s.get(p[0], p[1], p[2]);
            if (o.what(i) == Order.FILL) {
                if (id != 0) fail(name, "filler where a block belongs");
                filled++;
            } else {
                if (id == 0) fail(name, "nothing belongs at step " + i);
                int at = (p[1] * s.l + p[2]) * s.w + p[0];
                if (done[at]) fail(name, "twice");
                done[at] = true;
                placed++;
                if ((id == 20 || id == 30) && !solid[c - up]) fail(name, "nothing below " + id);
                if (id == 21 && !solid[c - W]) fail(name, "nothing beside the torch");
            }
            boolean hard = i >= o.size() - broken(o) - o.hard();
            if (!hard && !first && !itself) {
                boolean jumped = feet == c + up;
                boolean swims = s.get(f[0], f[1], f[2]) == 40 && done[(f[1] * s.l + f[2]) * s.w + f[0]];
                if (!jumped && !swims && !solid[feet - up]) fail(name, "stands on nothing at step " + i);
                if (solid[feet] || solid[feet + up]) fail(name, "stands in a block at step " + i);
                if (!jumped && (feet == c || feet + up == c)) fail(name, "is in the way at step " + i);
                double dx = p[0] - f[0], dy = p[1] + 0.5 - f[1] - 1.62, dz = p[2] - f[2];
                if (Math.sqrt(dx * dx + dy * dy + dz * dz) > 4.5) fail(name, "too far away at step " + i);
                if (look) {
                    double room = room(solid, W, L, new int[] {p[0] + pad, p[1] + s.below + pad, p[2] + pad}, new int[] {f[0] + pad, f[1] + s.below + pad, f[2] + pad});
                    if (room < 0) none++;
                    else if (room < 0.05) thin++;
                    else if (room < 0.1) tight++;
                }
            }
            if (id == 40) water(name, s, o, i, solid, W, L, pad);
            if (id != 20 && id != 21 && id != 40 && id != 41) solid[c] = true;
        }
        if (placed != blocks) fail(name, placed + " of " + blocks + " placed");
        if (filled != broken || filled != o.fillers()) fail(name, "filler left: " + filled + " / " + broken);
        if (o.hard() > allowedHard) fail(name, o.hard() + " without a place to stand");
        // random noise has a few; a building has none
        if (none + thin > (allowedHard > 0 ? blocks / 100 + 1 : 0)) fail(name, none + " blocks cannot be hit, " + thin + " hardly");
        if (filled > allowedFill) fail(name, "too much filler: " + filled);
        if (o.astray() > 0) fail(name, o.astray() + " blocks come out the wrong way");
        System.out.printf("%-22s %7d blocks  filler %4d  hard %3d  walked %6d  item changes %5d  %7.1f ms  aim: none %d, thin %d, tight %d  astray %d%n", name, blocks, filled, o.hard(), o.walked(), o.switches(), ms, none, thin, tight, o.astray());
    }

    /** How many pools were poured at the end of the building, open as they are. */
    static int openPools;
    private static final java.util.HashSet<String> shut = new java.util.HashSet<String>();

    /** Water put down at step i must have all its walls, or be among the last blocks of the building. */
    private static void water(String name, Shape s, Order o, int i, boolean[] solid, int W, int L, int pad) {
        java.util.ArrayDeque<int[]> look = new java.util.ArrayDeque<int[]>();
        java.util.HashSet<String> seen = new java.util.HashSet<String>();
        int[] from = o.at(i);
        if (shut.contains(from[0] + " " + from[1] + " " + from[2])) return;
        look.add(from);
        boolean runs = false;
        while (!look.isEmpty()) {
            int[] c = look.poll();
            if (!seen.add(c[0] + " " + c[1] + " " + c[2])) continue;
            for (int[] v : SIDES) {
                int x = c[0] + v[0], y = c[1] + v[1], z = c[2] + v[2];
                if (s.get(x, y, z) == 40) look.add(new int[] {x, y, z});
                else if (v[1] != 1 && !solid[((y + s.below + pad) * L + z + pad) * W + x + pad]) runs = true;
            }
        }
        // closed once is closed for good
        if (!runs) {
            shut.addAll(seen);
            return;
        }
        openPools++;
        for (int k = i + 1; k < o.size(); k++) {
            int[] p = o.at(k);
            if (o.what(k) == Order.PLACE && s.get(p[0], p[1], p[2]) != 40) {
                fail(name, "water runs out at step " + i + " of " + o.size());
                return;
            }
        }
    }

    private static int broken(Order o) {
        int n = 0;
        for (int i = o.size() - 1; i >= 0 && o.what(i) == Order.BREAK; i--) n++;
        return n;
    }

    public static void main(String[] args) {
        only = args.length > 0 ? args[0] : null;
        Shape s = new Shape(9, 1, 9, 1);
        s.box(0, 0, 0, 8, 0, 8, 1);
        check("floor", s, 0, 0);

        s = new Shape(9, 6, 9, 1);
        s.box(0, 0, 0, 8, 5, 8, 1);
        check("full cube", s, 0, 8);

        s = new Shape(11, 7, 9, 1);
        s.box(0, 0, 0, 10, 6, 8, 1);
        s.box(1, 1, 1, 9, 5, 7, 0);
        s.box(5, 1, 0, 5, 2, 0, 0);
        s.box(2, 2, 8, 4, 3, 8, 2);
        s.box(0, 0, 0, 0, 5, 0, 3);
        s.box(10, 0, 8, 10, 5, 8, 3);
        s.set(3, 1, 3, 20);
        s.set(8, 3, 1, 21);
        check("house", s, 0, 12);

        s = new Shape(1, 30, 1, 1);
        s.box(0, 0, 0, 0, 29, 0, 1);
        check("pole", s, 0, 2);

        s = new Shape(12, 12, 1, 1);
        s.box(0, 0, 0, 11, 11, 0, 1);
        check("wall", s, 0, 14);

        s = new Shape(7, 4, 7, 9);
        s.box(0, 0, 0, 6, 3, 6, 1);
        s.box(1, 1, 1, 5, 3, 5, 0);
        check("in the air", s, 0, 26);

        s = new Shape(13, 9, 13, 1);
        for (int y = 0; y < 9; y++) for (int z = 0; z < 13; z++) for (int x = 0; x < 13; x++) {
            double d = Math.sqrt((x - 6) * (x - 6) + (z - 6) * (z - 6) + y * y * 0.8);
            if (d <= 6.4 && d > 5.3) s.set(x, y, z, 1 + (x + z & 1));
        }
        check("dome, two colours", s, 0, 30);

        s = new Shape(21, 12, 3, 1);
        s.box(0, 0, 0, 2, 11, 2, 1);
        s.box(18, 0, 0, 20, 11, 2, 1);
        s.box(3, 11, 0, 17, 11, 2, 2);
        s.box(10, 7, 1, 10, 10, 1, 3);
        check("arch with a lamp", s, 0, 30);

        s = new Shape(15, 10, 15, 1);
        for (int i = 0; i < 8; i++) s.box(i, i + 1, 0, 14 - i, i + 1, 14, 0 + 1);
        s.box(0, 0, 0, 14, 0, 14, 2);
        check("pyramid", s, 0, 6);

        s = new Shape(5, 3, 5, 1);
        s.box(0, 0, 0, 4, 0, 4, 1);
        s.box(0, 1, 0, 4, 2, 4, 30);
        check("sand", s, 0, 4);

        // a room with a puddle beside the wall, open to the room: the water comes last
        s = new Shape(11, 6, 9, 1);
        s.box(0, 0, 0, 10, 5, 8, 1);
        s.box(1, 1, 1, 9, 4, 7, 0);
        s.box(5, 1, 0, 5, 2, 0, 0);
        s.set(9, 1, 2, 40);
        openPools = 0;
        check("room with water", s, 0, 12);
        if (openPools != 1) fail("room with water", openPools + " open pools");

        // a pool three deep with a floor above it: filled while one can still get to it, never before its walls stand
        s = new Shape(12, 9, 12, 1);
        s.box(0, 0, 0, 11, 3, 11, 1);
        s.box(2, 1, 2, 9, 3, 9, 40);
        s.box(0, 4, 0, 0, 7, 11, 2);
        s.box(11, 4, 0, 11, 7, 11, 2);
        s.box(0, 8, 0, 11, 8, 11, 3);
        openPools = 0;
        check("pool with a roof", s, 0, 30);
        if (openPools != 0) fail("pool with a roof", openPools + " filled too early");

        // a lake: working it out must not take long
        s = new Shape(100, 11, 100, 1);
        s.box(0, 0, 0, 99, 10, 99, 1);
        s.box(2, 1, 2, 97, 10, 97, 40);
        openPools = 0;
        check("lake", s, 0, 40);
        if (openPools != 0) fail("lake", openPools + " filled too early");

        // a ring of lava one deep around a tower
        s = new Shape(15, 8, 15, 1);
        s.box(0, 0, 0, 14, 1, 14, 1);
        s.box(1, 1, 1, 13, 1, 13, 41);
        s.box(4, 1, 4, 10, 7, 10, 2);
        check("lava around a tower", s, 0, 20);

        // a house with a roof of stairs on all four sides: each looks inwards
        s = new Shape(13, 12, 11, 1);
        s.box(0, 0, 0, 12, 4, 10, 1);
        s.box(1, 1, 1, 11, 4, 9, 0);
        s.box(6, 1, 0, 6, 2, 0, 0);
        for (int i = 0; i < 5; i++) {
            s.box(i, 5 + i, i, 12 - i, 5 + i, 10 - i, 1);
            s.box(i, 5 + i, i, 12 - i, 5 + i, i, 53);
            s.box(i, 5 + i, 10 - i, 12 - i, 5 + i, 10 - i, 52);
            s.box(i, 5 + i, i + 1, i, 5 + i, 9 - i, 55);
            s.box(12 - i, 5 + i, i + 1, 12 - i, 5 + i, 9 - i, 54);
        }
        s.box(1, 5, 1, 11, 5, 9, 2);
        check("roof of stairs", s, 0, 40);

        // a cabin of lying logs between posts, with a loft of slabs in the upper half, and stairs upside down under the roof
        s = new Shape(13, 11, 11, 1);
        s.box(0, 0, 0, 12, 0, 10, 1);
        s.box(0, 1, 0, 12, 6, 10, 58);
        s.box(0, 1, 1, 0, 6, 9, 59);
        s.box(12, 1, 1, 12, 6, 9, 59);
        s.box(1, 1, 1, 11, 6, 9, 0);
        for (int x = 0; x <= 12; x += 12) for (int z = 0; z <= 10; z += 10) s.box(x, 1, z, x, 6, z, 60);
        s.box(5, 1, 0, 5, 2, 0, 0);
        s.box(1, 4, 1, 11, 4, 9, 56);
        s.box(10, 4, 1, 11, 4, 3, 0);
        s.box(0, 7, 0, 12, 7, 10, 57);
        check("log cabin", s, 0, 40);

        // a bridge with a rail: stairs upside down along both edges, looking inwards
        s = new Shape(17, 6, 5, 1);
        s.box(0, 0, 0, 1, 2, 4, 1);
        s.box(15, 0, 0, 16, 2, 4, 1);
        s.box(2, 2, 1, 14, 2, 3, 56);
        s.box(2, 2, 0, 14, 2, 0, 49);
        s.box(2, 2, 4, 14, 2, 4, 48);
        check("slab bridge", s, 0, 60);

        // water in a box without a door, open to its inside: it cannot wait for the end
        s = new Shape(7, 6, 7, 1);
        s.box(0, 0, 0, 6, 5, 6, 1);
        s.box(1, 1, 1, 5, 4, 5, 0);
        s.set(3, 1, 3, 40);
        Order shut = new Order(s, true);
        shut.run(-2, 0, -2);
        System.out.println("shut box: hard " + shut.hard() + ", filler " + shut.fillers() + ", " + shut.size() + " steps");
        if (shut.hard() > 0) fail("shut box", shut.hard() + " without a place to stand");

        s = new Shape(9, 3, 9, 1);
        s.ground = false;
        s.box(0, 0, 0, 8, 2, 8, 1);
        check("no ground at all", s, 0, 10);

        Random r = new Random(5);
        for (int k = 0; k < 12; k++) {
            s = new Shape(6 + r.nextInt(12), 4 + r.nextInt(12), 6 + r.nextInt(12), 1 + r.nextInt(3));
            for (int i = 0; i < 5; i++) {
                int x = r.nextInt(s.w), y = r.nextInt(s.h), z = r.nextInt(s.l);
                s.box(x, y, z, Math.min(s.w - 1, x + r.nextInt(6)), Math.min(s.h - 1, y + r.nextInt(6)), Math.min(s.l - 1, z + r.nextInt(6)), 1 + r.nextInt(4));
            }
            check("boxes " + k, s, 0, 80);
        }
        for (int k = 0; k < 4; k++) {
            s = new Shape(14, 14, 14, 1);
            for (int i = 0; i < s.id.length; i++) if (r.nextInt(100) < 8 + k * 14) s.id[i] = 1 + r.nextInt(3);
            check("noise " + (8 + k * 14) + " %", s, 30, 4000);
        }
        s = new Shape(120, 40, 120, 1);
        for (int y = 0; y < 40; y++) for (int z = 0; z < 120; z++) for (int x = 0; x < 120; x++)
            if (y % 8 == 0 || x == 0 || z == 0 || x == 119 || z == 119 || x % 24 == 0 && y % 8 < 7 && z % 12 > 2) s.set(x, y, z, y % 8 == 0 ? 1 : 2 + x / 24 % 3);
        check("tower block", s, 0, 200);
        // half built, with filler blocks of the time before: they are used, and broken in the end
        final Shape tall = new Shape(5, 9, 5, 1) {
            @Override public boolean stands(int x, int y, int z) { return y == -1 || done(x, y, z) || filled(x, y, z); }
            @Override public boolean done(int x, int y, int z) { return get(x, y, z) != 0 && y < 3; }
            @Override public boolean filled(int x, int y, int z) { return x == -1 && z == 2 && y >= 0 && y < 3; }
        };
        tall.box(0, 0, 0, 4, 8, 4, 1);
        Order again = new Order(tall, true);
        again.run(-1, 3, 2);
        int placed = 0, broken = 0, old = 0;
        for (int i = 0; i < again.size(); i++) {
            if (again.what(i) == Order.PLACE) placed++;
            if (again.what(i) == Order.BREAK) broken++;
            if (again.what(i) == Order.BREAK && again.at(i)[0] == -1 && again.at(i)[2] == 2 && again.at(i)[1] < 3) old++;
        }
        if (placed != 150 || old != 3 || broken != again.fillers() + 3) fail("half built", placed + " placed, " + old + " old filler, " + broken + " broken");
        // without filler blocks nothing but the building is placed, all of it
        s = new Shape(7, 4, 7, 9);
        s.box(0, 0, 0, 6, 3, 6, 1);
        Order bare = new Order(s, false);
        bare.run(0, -8, 0);
        placed = 0;
        for (int i = 0; i < bare.size(); i++) if (bare.what(i) == Order.PLACE) placed++; else fail("no filler", "filler used");
        if (placed != 196) fail("no filler", placed + " of 196");
        System.out.println(failures == 0 ? "ORDER OK" : failures + " FAILURES");
        if (failures > 0) System.exit(1);
    }
}
