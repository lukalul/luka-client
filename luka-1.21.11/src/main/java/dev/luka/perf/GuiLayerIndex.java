package dev.luka.perf;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.state.ScreenArea;

/**
 * A faster answer to the question 26.x's GUI asks for every piece it draws: "does this overlap anything already in this
 * layer?" ({@code GuiRenderState.hasIntersection}). Vanilla walks every element of a layer each time, so a frame with n
 * pieces costs about n squared checks; with the HUD, hearts, food, hotbar, luka's HUD boxes and their texts that was about
 * 12 % of the game thread in a duel (2026-11-28 JFR). Here each layer list gets a grid of 32-px cells, filled as the list
 * grows, and a check only looks at the elements in the cells the new piece covers. The answer is exactly vanilla's (the
 * same {@code ScreenRectangle.intersects} on the same elements). {@code -Dluka.vanillaGuiLayers=true} turns it off.
 */
public final class GuiLayerIndex {
    // off unless asked for: the first A/B (2026-11-28) looked slower than vanilla, still to be measured properly
    public static final boolean OFF = !Boolean.getBoolean("luka.fastGuiLayers");
    private static final int CELL = 5; // 32 gui px
    private static final IdentityHashMap<List<?>, Index> INDEX = new IdentityHashMap<>();

    private static final class Index {
        int counted;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE;
        final java.util.HashMap<Long, ArrayList<ScreenRectangle>> cells = new java.util.HashMap<>();
    }

    private GuiLayerIndex() {
    }

    /** GuiRenderState.reset: the layers start over. */
    public static void reset() {
        INDEX.clear();
    }

    /** True when rect overlaps an element of the list (same answer as vanilla's hasIntersection). */
    public static boolean intersects(ScreenRectangle rect, List<? extends ScreenArea> list) {
        if (list == null || list.isEmpty()) {
            return false;
        }
        Index ix = INDEX.get(list);
        if (ix == null) {
            ix = new Index();
            INDEX.put(list, ix);
        }
        int size = list.size();
        if (size < ix.counted) { // the list was cleared and refilled: start again
            ix = new Index();
            INDEX.put(list, ix);
        }
        for (int i = ix.counted; i < size; i++) {
            ScreenRectangle b = list.get(i).bounds();
            if (b == null) {
                continue;
            }
            ix.minX = Math.min(ix.minX, b.left());
            ix.minY = Math.min(ix.minY, b.top());
            ix.maxX = Math.max(ix.maxX, b.right());
            ix.maxY = Math.max(ix.maxY, b.bottom());
            int x0 = b.left() >> CELL, x1 = b.right() >> CELL, y0 = b.top() >> CELL, y1 = b.bottom() >> CELL;
            for (int cx = x0; cx <= x1; cx++) {
                for (int cy = y0; cy <= y1; cy++) {
                    ix.cells.computeIfAbsent(key(cx, cy), k -> new ArrayList<>(4)).add(b);
                }
            }
        }
        ix.counted = size;
        if (ix.minX == Integer.MAX_VALUE || rect.left() >= ix.maxX || rect.right() <= ix.minX || rect.top() >= ix.maxY || rect.bottom() <= ix.minY) {
            return false; // nothing there at all, or the new piece is outside everything in this layer
        }
        int x0 = rect.left() >> CELL, x1 = rect.right() >> CELL, y0 = rect.top() >> CELL, y1 = rect.bottom() >> CELL;
        for (int cx = x0; cx <= x1; cx++) {
            for (int cy = y0; cy <= y1; cy++) {
                ArrayList<ScreenRectangle> in = ix.cells.get(key(cx, cy));
                if (in == null) {
                    continue;
                }
                for (int i = 0, n = in.size(); i < n; i++) {
                    if (in.get(i).intersects(rect)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static long key(int cx, int cy) {
        return ((long) cx << 32) ^ (cy & 0xFFFFFFFFL);
    }
}
