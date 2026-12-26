package dev.fastpacks.mix;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A texture being drawn: its frames, what may be changed in it, and every step back and forth. Not safe to use from several
 * threads. Colours are 0xAARRGGBB, not premultiplied.
 *
 * <p>Changes go between {@link #begin} and {@link #end}, which make one step; {@link #restore} takes the unfinished step back,
 * for lines that follow the mouse and sliders that are still moving.</p>
 */
public final class Drawing {
    public static final int MAX_SIDE = 1024;
    /** The most pixels all frames have together. */
    static final int MAX_PIXELS = 8 << 20;
    /** Pixels kept for going back (4 bytes each); the last step always stays. */
    private static final int KEPT = 12 << 20;
    /** {@link #begin} for a change to every frame. */
    public static final int ALL = -1;

    private int width, height;
    private int[][] frames;
    /** Text of the animation file beside the picture, or null. */
    private String animation;
    /** Areas that may be drawn in, in units of {@code unitsWide} x {@code unitsHigh}; null for everything. */
    private final int[][] areas;
    private final int unitsWide, unitsHigh;
    /** The size "1x" means, for {@link #sizes}. */
    private final int plainWidth, plainHeight, longest;
    private boolean[] open;

    private int revision;
    private int[][] before;
    private int beforeFrame, beforeWidth, beforeHeight;
    private String beforeAnimation;
    private final ArrayDeque<Step> done = new ArrayDeque<Step>(), undone = new ArrayDeque<Step>();
    private long state, saved, states;

    /** One step: a rectangle of one frame, or everything. */
    private static final class Step {
        int frame, x, y, w, h;
        int[] was, now;
        int[][] allWas, allNow;
        int widthWas, heightWas, widthNow, heightNow;
        String animationWas, animationNow;
        long from, to;

        int cost() {
            return was != null ? 2 * was.length : allWas.length * allWas[0].length + allNow.length * allNow[0].length;
        }
    }

    private Drawing(int width, int height, int[][] frames, String animation, int[][] areas, int unitsWide, int unitsHigh, int plainWidth, int plainHeight, int longest) {
        this.width = width;
        this.height = height;
        this.frames = frames;
        this.animation = animation;
        this.areas = areas;
        this.unitsWide = unitsWide;
        this.unitsHigh = unitsHigh;
        this.plainWidth = plainWidth;
        this.plainHeight = plainHeight;
        this.longest = longest;
        mask();
    }

    /** The picture of a file (for a sheet its areas of it) made ready for drawing; {@code whole} null gives an empty one. */
    static Drawing of(Texture t, Png whole, String animation, int plainWidth, int plainHeight) {
        if (t.sheet()) {
            int k = whole == null ? 1 : Math.max(1, Math.min(MAX_SIDE / Math.max(t.unitsWide, t.unitsHigh), Math.round(whole.width / 256f)));
            int w = t.unitsWide * k, h = t.unitsHigh * k;
            int[] px = new int[w * h];
            if (whole != null) for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) px[y * w + x] = at(whole, t.left + (x + 0.5) / k, t.top + (y + 0.5) / k);
            Drawing d = new Drawing(w, h, new int[][] {px}, null, t.areas, t.unitsWide, t.unitsHigh, t.unitsWide, t.unitsHigh, MAX_SIDE);
            for (int i = 0; i < px.length; i++) if (!d.open[i]) px[i] = 0;
            return d;
        }
        if (plainWidth <= 0 || plainHeight <= 0) {
            plainWidth = whole == null ? 16 : whole.width;
            plainHeight = whole == null ? 16 : t.strips() && whole.height % whole.width == 0 ? whole.width : whole.height;
        }
        if (whole == null) return new Drawing(plainWidth, plainHeight, new int[][] {new int[plainWidth * plainHeight]}, null, null, 0, 0, plainWidth, plainHeight, limit(t));
        int w = whole.width, h = whole.height, n = 1;
        if (t.strips() && h > w && h % w == 0) {
            n = h / w;
            h = w;
        }
        int[][] frames = new int[n][];
        for (int i = 0; i < n; i++) frames[i] = Arrays.copyOfRange(whole.argb, i * w * h, (i + 1) * w * h);
        int nw = w, nh = h;
        while (Math.max(nw, nh) > MAX_SIDE || (long) nw * nh * n > MAX_PIXELS) {
            nw = Math.max(1, nw / 2);
            nh = Math.max(1, nh / 2);
        }
        if (nw != w) for (int i = 0; i < n; i++) frames[i] = scaled(frames[i], w, h, nw, nh);
        return new Drawing(nw, nh, frames, n > 1 ? animation == null ? "{\"animation\":{}}" : animation : null, null, 0, 0, plainWidth, plainHeight, limit(t));
    }

    private static int limit(Texture t) {
        return t.strips() ? 512 : MAX_SIDE;
    }

    /** The colour of a sheet at a place in 256ths of it. */
    static int at(Png sheet, double x, double y) {
        int sx = Math.max(0, Math.min(sheet.width - 1, (int) (x * sheet.width / 256))), sy = Math.max(0, Math.min(sheet.height - 1, (int) (y * sheet.height / 256)));
        return sheet.argb[sy * sheet.width + sx];
    }

    /** A copy with no steps to go back to. */
    public Drawing copy() {
        return new Drawing(width, height, all(frames), animation, areas, unitsWide, unitsHigh, plainWidth, plainHeight, longest);
    }

    private static int[][] all(int[][] from) {
        int[][] out = new int[from.length][];
        for (int i = 0; i < out.length; i++) out[i] = from[i].clone();
        return out;
    }

    private void mask() {
        open = new boolean[width * height];
        if (areas == null) {
            Arrays.fill(open, true);
            return;
        }
        for (int[] a : areas) for (int y = a[1] * height / unitsHigh; y < (a[1] + a[3]) * height / unitsHigh; y++)
            Arrays.fill(open, y * width + a[0] * width / unitsWide, y * width + (a[0] + a[2]) * width / unitsWide, true);
    }

    // ---- looking at it

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int frames() {
        return frames.length;
    }

    /** Changes with every change of a pixel. */
    public int revision() {
        return revision;
    }

    public boolean inside(int x, int y) {
        return x >= 0 && y >= 0 && x < width && y < height;
    }

    /** False outside the picture and for the parts of a sheet that belong to something else. */
    public boolean editable(int x, int y) {
        return inside(x, y) && open[y * width + x];
    }

    public int pixel(int frame, int x, int y) {
        return inside(x, y) ? frames[frame][y * width + x] : 0;
    }

    /** A frame's pixels row by row. Do not change them. */
    public int[] argb(int frame) {
        return frames[frame];
    }

    public boolean samePixels(Drawing o) {
        return width == o.width && height == o.height && Arrays.deepEquals(frames, o.frames);
    }

    /** Whether no pixel of a frame is seen through. */
    public boolean solid(int frame) {
        for (int c : frames[frame]) if (c >>> 24 != 255) return false;
        return true;
    }

    /** The frame that shows {@code tick} twentieths of a second after the start. */
    public int frameAt(long tick) {
        if (frames.length < 2) return 0;
        int[] line = timeline();
        long all = 0;
        for (int i = 1; i < line.length; i += 2) all += line[i];
        long at = tick % all;
        for (int i = 0; i < line.length; i += 2) {
            at -= line[i + 1];
            if (at < 0) return line[i];
        }
        return 0;
    }

    private int[] timeline;

    String animation() {
        return animation;
    }

    private void animation(String text) {
        animation = text;
        timeline = null;
    }

    /** Frame and ticks in turn, as the animation file says. */
    private int[] timeline() {
        if (timeline != null) return timeline;
        List<Integer> out = new ArrayList<Integer>();
        try {
            JsonObject o = new JsonParser().parse(animation).getAsJsonObject().getAsJsonObject("animation");
            int time = o.has("frametime") ? Math.max(1, o.get("frametime").getAsInt()) : 1;
            JsonArray list = o.has("frames") ? o.getAsJsonArray("frames") : null;
            if (list != null) for (JsonElement e : list) {
                int index = e.isJsonObject() ? e.getAsJsonObject().get("index").getAsInt() : e.getAsInt();
                int own = e.isJsonObject() && e.getAsJsonObject().has("time") ? Math.max(1, e.getAsJsonObject().get("time").getAsInt()) : time;
                if (index < 0 || index >= frames.length) continue;
                out.add(index);
                out.add(own);
            }
            if (out.isEmpty()) for (int i = 0; i < frames.length; i++) {
                out.add(i);
                out.add(time);
            }
        } catch (RuntimeException damaged) {
            out.clear();
            for (int i = 0; i < frames.length; i++) {
                out.add(i);
                out.add(1);
            }
        }
        timeline = new int[out.size()];
        for (int i = 0; i < timeline.length; i++) timeline[i] = out.get(i);
        return timeline;
    }

    /** The colours used most in a frame, the dark ones first; colours that are nearly the same count once. */
    public int[] palette(int frame, int most) {
        final Map<Integer, Integer> count = new HashMap<Integer, Integer>();
        int[] px = frames[frame];
        int step = Math.max(1, px.length / 65536);
        for (int i = 0; i < px.length; i += step) if (px[i] >>> 24 != 0) {
            Integer n = count.get(px[i]);
            count.put(px[i], n == null ? 1 : n + 1);
        }
        List<Integer> all = new ArrayList<Integer>(count.keySet());
        Collections.sort(all, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                int c = Integer.compare(count.get(b), count.get(a));
                return c != 0 ? c : Integer.compare(a, b);
            }
        });
        List<Integer> out = new ArrayList<Integer>();
        // the first round leaves near doubles out, the next ones let them in while there is room
        for (int apart = 20; out.size() < most && apart >= 0; apart -= 10) for (int c : all) {
            if (out.size() >= most) break;
            boolean fits = !out.contains(c);
            for (int i = 0; fits && i < out.size(); i++) fits = distance(c, out.get(i)) >= apart;
            if (fits) out.add(c);
        }
        Collections.sort(out, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                int c = Integer.compare(bright(a), bright(b));
                return c != 0 ? c : Integer.compare(a, b);
            }
        });
        int[] list = new int[out.size()];
        for (int i = 0; i < list.length; i++) list[i] = out.get(i);
        return list;
    }

    private static int distance(int a, int b) {
        int d = 0;
        for (int s = 0; s < 32; s += 8) d += Math.abs((a >>> s & 255) - (b >>> s & 255));
        return d;
    }

    private static int bright(int c) {
        return (c >> 16 & 255) * 3 + (c >> 8 & 255) * 6 + (c & 255);
    }

    // ---- steps

    /** Starts a step that changes this frame, or {@link #ALL} of them. */
    public void begin(int frame) {
        if (before != null) end();
        beforeFrame = frame;
        beforeWidth = width;
        beforeHeight = height;
        beforeAnimation = animation;
        before = frame == ALL ? all(frames) : new int[][] {frames[frame].clone()};
    }

    public boolean busy() {
        return before != null;
    }

    /** Back to how it was at {@link #begin}; the step goes on. */
    public void restore() {
        if (before == null) return;
        if (beforeFrame != ALL) System.arraycopy(before[0], 0, frames[beforeFrame], 0, before[0].length);
        else {
            width = beforeWidth;
            height = beforeHeight;
            animation(beforeAnimation);
            frames = all(before);
            mask();
        }
        revision++;
    }

    /** Leaves the step out, as if it never began. */
    public void cancel() {
        restore();
        before = null;
    }

    /** Ends the step; false when nothing changed. */
    public boolean end() {
        if (before == null) return false;
        int[][] old = before;
        before = null;
        Step s = new Step();
        if (beforeFrame != ALL) {
            int[] a = old[0], b = frames[beforeFrame];
            int x0 = width, y0 = height, x1 = -1, y1 = -1;
            for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) if (a[y * width + x] != b[y * width + x]) {
                x0 = Math.min(x0, x);
                x1 = Math.max(x1, x);
                y0 = Math.min(y0, y);
                y1 = y;
            }
            if (x1 < 0) return false;
            s.frame = beforeFrame;
            s.x = x0;
            s.y = y0;
            s.w = x1 - x0 + 1;
            s.h = y1 - y0 + 1;
            s.was = cut(a, s);
            s.now = cut(b, s);
        } else {
            if (beforeWidth == width && beforeHeight == height && Arrays.deepEquals(old, frames)) return false;
            s.allWas = old;
            s.allNow = all(frames);
            s.widthWas = beforeWidth;
            s.heightWas = beforeHeight;
            s.widthNow = width;
            s.heightNow = height;
            s.animationWas = beforeAnimation;
            s.animationNow = animation;
        }
        s.from = state;
        s.to = state = ++states;
        undone.clear();
        done.push(s);
        long cost = 0;
        int keep = 0;
        for (Step k : done) {
            cost += k.cost();
            if (keep > 0 && cost > KEPT) break;
            keep++;
        }
        while (done.size() > keep) done.removeLast();
        return true;
    }

    private int[] cut(int[] px, Step s) {
        int[] out = new int[s.w * s.h];
        for (int y = 0; y < s.h; y++) System.arraycopy(px, (s.y + y) * width + s.x, out, y * s.w, s.w);
        return out;
    }

    private void put(Step s, boolean back) {
        if (s.was != null) {
            int[] from = back ? s.was : s.now;
            for (int y = 0; y < s.h; y++) System.arraycopy(from, y * s.w, frames[s.frame], (s.y + y) * width + s.x, s.w);
        } else {
            width = back ? s.widthWas : s.widthNow;
            height = back ? s.heightWas : s.heightNow;
            animation(back ? s.animationWas : s.animationNow);
            frames = all(back ? s.allWas : s.allNow);
            mask();
        }
        state = back ? s.from : s.to;
        revision++;
    }

    public boolean canUndo() {
        return !done.isEmpty();
    }

    public boolean canRedo() {
        return !undone.isEmpty();
    }

    /** Takes the last step back; gives the frame it was in, {@link #ALL}, or -2 when there is none. */
    public int undo() {
        if (before != null) end();
        if (done.isEmpty()) return -2;
        Step s = done.pop();
        put(s, true);
        undone.push(s);
        return s.was != null ? s.frame : ALL;
    }

    public int redo() {
        if (before != null) end();
        if (undone.isEmpty()) return -2;
        Step s = undone.pop();
        put(s, false);
        done.push(s);
        return s.was != null ? s.frame : ALL;
    }

    /** Whether something changed since {@link #saved}. */
    public boolean changed() {
        return state != saved;
    }

    public void saved() {
        if (before != null) end();
        saved = state;
    }

    // ---- tools; for a frame, or {@link #ALL} of them

    private void set(int frame, int x, int y, int argb, boolean mirror) {
        int m = width - 1 - x;
        boolean here = editable(x, y), there = mirror && editable(m, y);
        for (int f = frame == ALL ? 0 : frame; f < (frame == ALL ? frames.length : frame + 1); f++) {
            if (here) frames[f][y * width + x] = argb;
            if (there) frames[f][y * width + m] = argb;
        }
    }

    /** A square of {@code size} pixels with (x, y) in its middle. */
    public void dot(int frame, int x, int y, int size, int argb, boolean mirror) {
        int x0 = x - (size - 1) / 2, y0 = y - (size - 1) / 2;
        for (int j = 0; j < size; j++) for (int i = 0; i < size; i++) set(frame, x0 + i, y0 + j, argb, mirror);
        revision++;
    }

    public void line(int frame, int x0, int y0, int x1, int y1, int size, int argb, boolean mirror) {
        int dx = Math.abs(x1 - x0), dy = -Math.abs(y1 - y0), sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1, off = dx + dy;
        // far outside nothing is drawn, and a line across it would take long
        if (dx - dy > 8 * MAX_SIDE) return;
        while (true) {
            dot(frame, x0, y0, size, argb, mirror);
            if (x0 == x1 && y0 == y1) return;
            int twice = 2 * off;
            if (twice >= dy) {
                off += dy;
                x0 += sx;
            }
            if (twice <= dx) {
                off += dx;
                y0 += sy;
            }
        }
    }

    /** A rectangle with these corners, its edges {@code size} thick, or full. */
    public void box(int frame, int x0, int y0, int x1, int y1, int size, int argb, boolean mirror, boolean full) {
        int l = Math.min(x0, x1), r = Math.max(x0, x1), t = Math.min(y0, y1), b = Math.max(y0, y1);
        for (int y = Math.max(0, t); y <= Math.min(height - 1, b); y++) for (int x = Math.max(0, l); x <= Math.min(width - 1, r); x++)
            if (full || x - l < size || r - x < size || y - t < size || b - y < size) set(frame, x, y, argb, mirror);
        revision++;
    }

    /** Fills the area of one colour around (x, y), or ({@code everywhere}) every pixel of that colour. */
    public void fill(int frame, int x, int y, int argb, boolean everywhere) {
        if (frame == ALL) {
            for (int f = 0; f < frames.length; f++) fill(f, x, y, argb, everywhere);
            return;
        }
        if (!editable(x, y)) return;
        int[] px = frames[frame];
        int old = px[y * width + x];
        revision++;
        if (everywhere) {
            for (int i = 0; i < px.length; i++) if (open[i] && same(px[i], old)) px[i] = argb;
            return;
        }
        boolean[] seen = new boolean[px.length];
        int[] queue = new int[px.length];
        int head = 0, tail = 0;
        queue[tail++] = y * width + x;
        seen[y * width + x] = true;
        while (head < tail) {
            int i = queue[head++], cx = i % width;
            px[i] = argb;
            for (int side = 0; side < 4; side++) {
                int n = side == 0 ? cx > 0 ? i - 1 : -1 : side == 1 ? cx < width - 1 ? i + 1 : -1 : side == 2 ? i - width : i + width;
                if (n < 0 || n >= px.length || seen[n] || !open[n] || !same(px[n], old)) continue;
                seen[n] = true;
                queue[tail++] = n;
            }
        }
    }

    /** Two colours that nobody sees are the same. */
    private static boolean same(int a, int b) {
        return a == b || a >>> 24 == 0 && b >>> 24 == 0;
    }

    public void clear(int frame) {
        if (frame == ALL) {
            for (int f = 0; f < frames.length; f++) clear(f);
            return;
        }
        for (int i = 0; i < open.length; i++) if (open[i]) frames[frame][i] = 0;
        revision++;
    }

    /** Every frame gets the pixels of this one. Needs a step for {@link #ALL}. */
    public void repeat(int frame) {
        for (int f = 0; f < frames.length; f++) if (f != frame) for (int i = 0; i < open.length; i++) if (open[i]) frames[f][i] = frames[frame][i];
        revision++;
    }

    /** The areas in pixels: everything, or each area of a sheet. */
    private int[][] rects() {
        if (areas == null) return new int[][] {{0, 0, width, height}};
        int[][] out = new int[areas.length][];
        for (int i = 0; i < out.length; i++) {
            int[] a = areas[i];
            int x = a[0] * width / unitsWide, y = a[1] * height / unitsHigh;
            out[i] = new int[] {x, y, (a[0] + a[2]) * width / unitsWide - x, (a[1] + a[3]) * height / unitsHigh - y};
        }
        return out;
    }

    /** Left and right change places. */
    public void flip(int frame) {
        if (frame == ALL) {
            for (int f = 0; f < frames.length; f++) flip(f);
            return;
        }
        int[] px = frames[frame], old = px.clone();
        for (int[] r : rects()) for (int y = r[1]; y < r[1] + r[3]; y++) for (int x = 0; x < r[2]; x++) px[y * width + r[0] + x] = old[y * width + r[0] + r[2] - 1 - x];
        revision++;
    }

    /** Moves everything; what leaves at one side comes in at the other. */
    public void shift(int frame, int dx, int dy) {
        if (frame == ALL) {
            for (int f = 0; f < frames.length; f++) shift(f, dx, dy);
            return;
        }
        int[] px = frames[frame], old = px.clone();
        for (int[] r : rects()) for (int y = 0; y < r[3]; y++) for (int x = 0; x < r[2]; x++)
            px[(r[1] + Math.floorMod(y + dy, r[3])) * width + r[0] + Math.floorMod(x + dx, r[2])] = old[(r[1] + y) * width + r[0] + x];
        revision++;
    }

    /**
     * Turns every colour of the frames of this step.
     *
     * @param hue degrees added, @param strength 0 grey, 1 as it is, 2 twice as strong, @param light 0 black, 1 as it is, 2 white
     */
    public void recolour(float hue, float strength, float light) {
        float[] hsv = new float[3];
        for (int f = 0; f < frames.length; f++) {
            if (beforeFrame != ALL && f != beforeFrame) continue;
            int[] px = frames[f];
            int last = 0, made = 0;
            for (int i = 0; i < px.length; i++) {
                int c = px[i];
                if (!open[i] || c >>> 24 == 0) continue;
                if (c != last) {
                    last = c;
                    hsv(c, hsv);
                    int n = rgb(hsv[0] + hue, Math.min(1, hsv[1] * strength), hsv[2]);
                    int out = 0;
                    for (int s = 0; s < 24; s += 8) {
                        int v = n >> s & 255;
                        out |= (light <= 1 ? Math.round(v * light) : Math.round(v + (255 - v) * (light - 1))) << s;
                    }
                    made = c & 0xFF000000 | out;
                }
                px[i] = made;
            }
        }
        revision++;
    }

    /** Takes the pixels of another drawing of the same texture, also when it has another size. Needs a step for {@link #ALL}. */
    public void become(Drawing o) {
        width = o.width;
        height = o.height;
        animation(o.animation);
        frames = all(o.frames);
        mask();
        revision++;
    }

    // ---- sizes

    /** The sizes it can have, small to large, as width and height; the one it has is among them. */
    public List<int[]> sizes() {
        List<int[]> out = new ArrayList<int[]>();
        boolean own = false;
        for (int k = 1; Math.max(plainWidth, plainHeight) * k <= longest && (long) plainWidth * k * plainHeight * k * frames.length <= MAX_PIXELS; k *= 2) {
            if (!own && plainWidth * k > width) {
                out.add(new int[] {width, height});
                own = true;
            }
            out.add(new int[] {plainWidth * k, plainHeight * k});
            own |= plainWidth * k == width && plainHeight * k == height;
        }
        if (!own) out.add(new int[] {width, height});
        return out;
    }

    /** "16x", or "64 x 32" when it is not square or has no usual size. */
    public String sizeName() {
        if (areas != null) return width * 16 / unitsWide + "x";
        return width == height ? width + "x" : width + " x " + height;
    }

    /** Larger: every pixel becomes several. Smaller: several become their middle. Needs a step for {@link #ALL}. */
    public void resize(int w, int h) {
        for (int i = 0; i < frames.length; i++) frames[i] = scaled(frames[i], width, height, w, h);
        width = w;
        height = h;
        mask();
        for (int[] f : frames) for (int i = 0; i < f.length; i++) if (!open[i]) f[i] = 0;
        revision++;
    }

    private static int[] scaled(int[] px, int w, int h, int nw, int nh) {
        int[] out = new int[nw * nh];
        // edges stay hard where they were hard
        boolean hard = true;
        for (int i = 0; hard && i < px.length; i++) hard = px[i] >>> 24 == 0 || px[i] >>> 24 == 255;
        for (int y = 0; y < nh; y++) for (int x = 0; x < nw; x++) {
            int x0 = (int) ((long) x * w / nw), y0 = (int) ((long) y * h / nh);
            int c = Previews.average(px, w, x0, y0, Math.max(1, (int) ((long) (x + 1) * w / nw) - x0), Math.max(1, (int) ((long) (y + 1) * h / nh) - y0));
            out[y * nw + x] = !hard ? c : c >>> 24 >= 96 ? c | 0xFF000000 : 0;
        }
        return out;
    }

    // ---- writing it

    /** The whole picture as a file: the frames under each other. */
    byte[] png() {
        int[] all = new int[width * height * frames.length];
        for (int i = 0; i < frames.length; i++) System.arraycopy(frames[i], 0, all, i * width * height, width * height);
        return Png.write(width, height * frames.length, all);
    }

    // ---- colours

    /** Hue 0 to 360, strength and brightness 0 to 1. */
    public static void hsv(int argb, float[] out) {
        float r = (argb >> 16 & 255) / 255f, g = (argb >> 8 & 255) / 255f, b = (argb & 255) / 255f;
        float max = Math.max(r, Math.max(g, b)), d = max - Math.min(r, Math.min(g, b));
        float h = d == 0 ? 0 : max == r ? (g - b) / d : max == g ? 2 + (b - r) / d : 4 + (r - g) / d;
        out[0] = (h * 60 + 360) % 360;
        out[1] = max == 0 ? 0 : d / max;
        out[2] = max;
    }

    /** The solid colour of a hue (any number of degrees), strength and brightness. */
    public static int rgb(float hue, float strength, float bright) {
        float h = (hue % 360 + 360) % 360 / 60, c = bright * strength, x = c * (1 - Math.abs(h % 2 - 1)), m = bright - c;
        float r = h < 1 || h >= 5 ? c : h < 2 || h >= 4 ? x : 0, g = h < 1 ? x : h < 3 ? c : h < 4 ? x : 0, b = h < 2 ? 0 : h < 3 ? x : h < 5 ? c : x;
        return 0xFF000000 | Math.round((r + m) * 255) << 16 | Math.round((g + m) * 255) << 8 | Math.round((b + m) * 255);
    }

    /** A typed colour ("#RRGGBB" or "AARRGGBB", with or without the sign), or null. */
    public static Integer hex(String text) {
        String t = text.trim();
        if (t.startsWith("#")) t = t.substring(1);
        if (!t.matches("[0-9a-fA-F]{6}|[0-9a-fA-F]{8}")) return null;
        long v = Long.parseLong(t, 16);
        return (int) (t.length() == 6 ? v | 0xFF000000L : v);
    }

    public static String hex(int argb) {
        return argb >>> 24 == 255 ? String.format("#%06X", argb & 0xFFFFFF) : String.format("#%08X", argb);
    }
}
