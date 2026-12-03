package dev.luka.perf;

import dev.luka.Luka;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * The F3 screen's text worked out 10 times a second instead of every frame (luka's own, written from the idea only). Every
 * frame vanilla asks each enabled F3 entry to write its lines (positions, chunk and light lookups, memory, targeted block...);
 * here an entry's lines are recorded and replayed for {@value #INTERVAL_MS} ms, then asked for again. What it writes and
 * where it goes is unchanged; only how often it is worked out. The charts (F3 + 1/2/3) are not part of this. Off with
 * {@code -Dluka.liveDebugText=true}.
 */
public final class DebugTextCache {
    private DebugTextCache() { }

    static final boolean OFF = Boolean.getBoolean("luka.liveDebugText");
    private static final long INTERVAL_MS = 100;

    /** One entry's recorded output: kind 0 priority line, 1 line, 2 group lines, 3 group line. */
    private static final class Recording implements DebugScreenDisplayer {
        final List<Object[]> calls = new ArrayList<>();
        DebugScreenDisplayer to;
        long at;

        @Override public void addPriorityLine(String line) { calls.add(new Object[]{0, line}); to.addPriorityLine(line); }
        @Override public void addLine(String line) { calls.add(new Object[]{1, line}); to.addLine(line); }
        @Override public void addToGroup(Identifier group, java.util.Collection<String> lines) {
            List<String> copy = List.copyOf(lines);
            calls.add(new Object[]{2, group, copy});
            to.addToGroup(group, copy);
        }
        @Override public void addToGroup(Identifier group, String line) { calls.add(new Object[]{3, group, line}); to.addToGroup(group, line); }

        @SuppressWarnings("unchecked")
        void replay(DebugScreenDisplayer d) {
            for (Object[] c : calls) {
                switch ((int) c[0]) {
                    case 0 -> d.addPriorityLine((String) c[1]);
                    case 1 -> d.addLine((String) c[1]);
                    case 2 -> d.addToGroup((Identifier) c[1], (java.util.Collection<String>) c[2]);
                    default -> d.addToGroup((Identifier) c[1], (String) c[2]);
                }
            }
        }
    }

    private static final Map<DebugScreenEntry, Recording> RECORDED = new IdentityHashMap<>();
    private static boolean broken;

    /** Instead of {@code entry.display(...)} in DebugScreenOverlay (render thread only). */
    public static void display(DebugScreenEntry entry, DebugScreenDisplayer out, Level level, LevelChunk client, LevelChunk server) {
        if (OFF || broken) {
            entry.display(out, level, client, server);
            return;
        }
        try {
            long now = System.currentTimeMillis();
            Recording r = RECORDED.get(entry);
            if (r != null && now - r.at < INTERVAL_MS && now >= r.at) {
                r.replay(out);
                return;
            }
            Recording fresh = new Recording();
            fresh.to = out;
            fresh.at = now;
            entry.display(fresh, level, client, server);
            fresh.to = null;
            RECORDED.put(entry, fresh);
        } catch (Throwable t) {
            broken = true;
            RECORDED.clear();
            Luka.report("F3 text cache (F3 is worked out every frame from now on)", t);
            entry.display(out, level, client, server);
        }
    }

    /** A new world or a closed F3 starts over (no stale lines from the last place). */
    public static void clear() {
        RECORDED.clear();
    }
}
