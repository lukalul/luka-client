package dev.luka.module.render;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.MappingResolver;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.state.GuiRenderState;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;

/**
 * Part of "Fast inventory items" (2026-12-03). 1.21.11 puts every GUI item, text and element on a layer above the highest
 * earlier one it overlaps (GuiRenderState.navigateToAboveHighestElementWithIntersectingBounds): it walks the layer chain
 * from the top down and checks every element of each layer. A container screen builds a long chain (an item's count text
 * goes one layer above the item, and so on), so with a double chest and a full inventory that walk was ~20 % of the
 * render thread.
 *
 * Here every element added to a layer (GuiRenderState.Node.submit*) also goes into a grid of 32-unit cells kept per layer
 * chain, with its layer's height in the chain. Finding the place for a new element = the highest layer among the
 * elements in the cells it touches that really overlap it (the same exact overlap test), then the same step up as the
 * game. Same layers, same picture. Decided once per frame (at the GUI state's reset), so a frame is never half indexed.
 * Render thread only.
 */
public final class GuiLayerIndex {
    private GuiLayerIndex() { }

    /** Added to GuiRenderState.Node by GuiNodeMixin. */
    public interface NodeInfo {
        int luka$depth();
        void luka$setDepth(int depth);
        Object luka$root();
        void luka$setRoot(Object root);
    }

    private static final int CELL = 5;        // 32 GUI units
    private static final int MASK = 63;       // 64 x 64 cells, wrapped (wrapping only adds candidates)
    private static final int MAX_CELLS = 64;  // rectangles touching more cells than this are kept in a plain list

    private static boolean active;
    private static boolean broken;
    private static MethodHandle getParent, setCurrent;
    private static final IdentityHashMap<Object, Chain> CHAINS = new IdentityHashMap<>();
    private static final ArrayList<Chain> POOL = new ArrayList<>();

    /** One layer chain (a stratum): its layers by height and a grid of its elements. */
    private static final class Chain {
        final ArrayList<Object> nodes = new ArrayList<>();
        final int[] head = new int[64 * 64];
        int[] next = new int[512], which = new int[512], cellOf = new int[512];
        int entries;
        ScreenRectangle[] rects = new ScreenRectangle[128];
        int[] depth = new int[128];
        int count;
        int[] big = new int[16];
        int bigs;

        Chain() { Arrays.fill(head, -1); }

        void clear() {
            for (int i = 0; i < entries; i++) head[cellOf[i]] = -1;
            Arrays.fill(rects, 0, count, null);
            nodes.clear();
            entries = 0; count = 0; bigs = 0;
        }

        void add(ScreenRectangle r, int d) {
            if (count == rects.length) { rects = Arrays.copyOf(rects, count * 2); depth = Arrays.copyOf(depth, count * 2); }
            int id = count++;
            rects[id] = r;
            depth[id] = d;
            int x0 = (Math.min(r.left(), r.right()) - 1) >> CELL, x1 = (Math.max(r.left(), r.right()) + 1) >> CELL;
            int y0 = (Math.min(r.top(), r.bottom()) - 1) >> CELL, y1 = (Math.max(r.top(), r.bottom()) + 1) >> CELL;
            if ((long) (x1 - x0 + 1) * (y1 - y0 + 1) > MAX_CELLS) {
                if (bigs == big.length) big = Arrays.copyOf(big, bigs * 2);
                big[bigs++] = id;
                return;
            }
            for (int cy = y0; cy <= y1; cy++) {
                for (int cx = x0; cx <= x1; cx++) {
                    int cell = (cy & MASK) << 6 | (cx & MASK);
                    if (entries == next.length) {
                        next = Arrays.copyOf(next, entries * 2); which = Arrays.copyOf(which, entries * 2); cellOf = Arrays.copyOf(cellOf, entries * 2);
                    }
                    cellOf[entries] = cell;
                    next[entries] = head[cell];
                    which[entries] = id;
                    head[cell] = entries++;
                }
            }
        }

        /** The highest layer with an element overlapping q, or -1. */
        int highest(ScreenRectangle q) {
            int best = -1;
            for (int i = 0; i < bigs; i++) { int id = big[i]; if (depth[id] > best && rects[id].intersects(q)) best = depth[id]; }
            int x0 = (Math.min(q.left(), q.right()) - 1) >> CELL, x1 = (Math.max(q.left(), q.right()) + 1) >> CELL;
            int y0 = (Math.min(q.top(), q.bottom()) - 1) >> CELL, y1 = (Math.max(q.top(), q.bottom()) + 1) >> CELL;
            if ((long) (x1 - x0 + 1) * (y1 - y0 + 1) > MAX_CELLS) {
                for (int id = 0; id < count; id++) if (depth[id] > best && rects[id].intersects(q)) best = depth[id];
                return best;
            }
            for (int cy = y0; cy <= y1; cy++) {
                for (int cx = x0; cx <= x1; cx++) {
                    for (int e = head[(cy & MASK) << 6 | (cx & MASK)]; e != -1; e = next[e]) {
                        int id = which[e];
                        if (depth[id] > best && rects[id].intersects(q)) best = depth[id];
                    }
                }
            }
            return best;
        }
    }

    private static boolean handles(Object node) {
        if (getParent != null) return true;
        if (broken) return false;
        try {
            MappingResolver m = FabricLoader.getInstance().getMappingResolver();
            String nodeI = "net.minecraft.class_11246$class_11276", stateI = "net.minecraft.class_11246";
            String nodeDesc = "Lnet/minecraft/class_11246$class_11276;";
            Field parent = node.getClass().getDeclaredField(m.mapFieldName("intermediary", nodeI, "field_60047", nodeDesc));
            Field current = GuiRenderState.class.getDeclaredField(m.mapFieldName("intermediary", stateI, "field_60044", nodeDesc));
            parent.setAccessible(true);
            current.setAccessible(true);
            if (parent.getType() != node.getClass() || current.getType() != node.getClass()) throw new IllegalStateException("field types");
            MethodHandles.Lookup l = MethodHandles.lookup();
            getParent = l.unreflectGetter(parent);
            setCurrent = l.unreflectSetter(current);
            return true;
        } catch (Throwable t) {
            broken = true;
            dev.luka.Luka.report("gui layer index", t);
            return false;
        }
    }

    /** GuiRenderState.Node constructor: its height and chain (a node without parent starts a chain). */
    public static void nodeMade(Object node) {
        if (!active || !handles(node)) return;
        try {
            Object parent = getParent.invoke(node);
            NodeInfo n = (NodeInfo) node;
            if (parent == null) {
                n.luka$setDepth(0);
                n.luka$setRoot(node);
                Chain c = POOL.isEmpty() ? new Chain() : POOL.remove(POOL.size() - 1);
                c.nodes.add(node);
                CHAINS.put(node, c);
            } else {
                NodeInfo p = (NodeInfo) parent;
                Object root = p.luka$root();
                Chain c = root == null ? null : CHAINS.get(root);
                n.luka$setRoot(c == null ? null : root);
                n.luka$setDepth(p.luka$depth() + 1);
                if (c != null) {
                    if (c.nodes.size() == p.luka$depth() + 1) c.nodes.add(node);
                    else { CHAINS.remove(root); n.luka$setRoot(null); } // not a plain chain: leave it to the game
                }
            }
        } catch (Throwable t) {
            broken = true;
            dev.luka.Luka.report("gui layer index", t);
        }
    }

    /** GuiRenderState.Node.submit* (items, texts, elements, pictures): the element joins its chain's grid. */
    public static void added(Object node, ScreenRectangle bounds) {
        if (!active || bounds == null) return;
        NodeInfo n = (NodeInfo) node;
        Object root = n.luka$root();
        if (root == null) return;
        Chain c = CHAINS.get(root);
        if (c != null) c.add(bounds, n.luka$depth());
    }

    /**
     * GuiRenderState.navigateToAboveHighestElementWithIntersectingBounds with the last stratum's root: true when done
     * (current set, stepped up as the game does); false = let the game walk the chain.
     */
    public static boolean navigate(GuiRenderState state, Object root, ScreenRectangle rect) {
        if (!active || broken || root == null) return false;
        Chain c = CHAINS.get(root);
        if (c == null || ((NodeInfo) root).luka$root() != root) return false;
        int d = c.highest(rect);
        try {
            setCurrent.invoke(state, c.nodes.get(Math.max(d, 0)));
        } catch (Throwable t) {
            broken = true;
            dev.luka.Luka.report("gui layer index", t);
            return false;
        }
        if (d >= 0) state.up();
        return true;
    }

    /** GuiRenderState.reset (start of a GUI frame): chains handed back; indexing on or off for the whole frame. */
    public static void reset() {
        if (!CHAINS.isEmpty()) {
            for (Chain c : CHAINS.values()) { c.clear(); if (POOL.size() < 16) POOL.add(c); }
            CHAINS.clear();
        }
        active = RenderTweaks.fastGuiItems() && !broken;
    }
}
