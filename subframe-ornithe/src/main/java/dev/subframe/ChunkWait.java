package dev.subframe;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RegionRenderCacheBuilder;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.renderer.chunk.ChunkRenderDispatcher;

import java.util.Collection;
import java.util.concurrent.BlockingQueue;

/**
 * Chunk meshes are built on background threads, so how many are ready when a frame draws depends on wall
 * time. Offline rendering does not run in the live game's time, so it has to wait until the builders are idle.
 */
final class ChunkWait {
    private static final String[] TO_UPDATE = {"chunksToUpdate", "field_175009_l"};
    private static final String[] DISPATCHER = {"renderDispatcher", "field_174995_M"};
    private static final String[] UPDATES = {"queueChunkUpdates", "field_178519_d"};
    private static final String[] UPLOADS = {"queueChunkUploads", "field_178524_h"};
    private static final String[] FREE = {"queueFreeRenderBuilders", "field_178520_e"};

    private final int totalBuilders;
    private boolean broken;
    private boolean ignoreToUpdate;
    private int lastListSize = -1;
    private int sameListPolls;

    ChunkWait() {
        totalBuilders = freeBuilders();
    }

    private static int freeBuilders() {
        try {
            RenderGlobal rg = Minecraft.getMinecraft().renderGlobal;
            ChunkRenderDispatcher d = Reflect.get(RenderGlobal.class, rg, DISPATCHER);
            BlockingQueue<RegionRenderCacheBuilder> free =
                    Reflect.get(ChunkRenderDispatcher.class, d, FREE);
            return free.size();
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * True when the builders and upload queues are idle and RenderGlobal's list has not changed over many polls, i.e.
     * it holds entries the game never schedules (empty or edge chunks in some clients), so waiting on it is pointless.
     */
    boolean stalled() {
        if (ignoreToUpdate || broken) {
            return false;
        }
        try {
            RenderGlobal rg = Minecraft.getMinecraft().renderGlobal;
            ChunkRenderDispatcher d = Reflect.get(RenderGlobal.class, rg, DISPATCHER);
            Collection<?> toUpdate = Reflect.get(RenderGlobal.class, rg, TO_UPDATE);
            Collection<?> updates = Reflect.get(ChunkRenderDispatcher.class, d, UPDATES);
            Collection<?> uploads = Reflect.get(ChunkRenderDispatcher.class, d, UPLOADS);
            boolean quiet = updates.isEmpty() && uploads.isEmpty() && freeBuilders() >= totalBuilders;
            if (!quiet || toUpdate.size() != lastListSize) {
                lastListSize = toUpdate.size();
                sameListPolls = 0;
                return false;
            }
            return ++sameListPolls > 300;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Stop waiting for the rest of this render: the builders never report idle (another client replaced the chunk code). */
    void disable() {
        broken = true;
    }

    /**
     * Called when waiting timed out. If the builders and upload queues are idle and only RenderGlobal's own list never
     * drains (another client schedules chunks differently), keep waiting for real builds but ignore that list;
     * otherwise stop waiting.
     */
    void giveUp() {
        try {
            RenderGlobal rg = Minecraft.getMinecraft().renderGlobal;
            ChunkRenderDispatcher d = Reflect.get(RenderGlobal.class, rg, DISPATCHER);
            Collection<?> updates = Reflect.get(ChunkRenderDispatcher.class, d, UPDATES);
            Collection<?> uploads = Reflect.get(ChunkRenderDispatcher.class, d, UPLOADS);
            if (updates.isEmpty() && uploads.isEmpty() && freeBuilders() >= totalBuilders && !ignoreToUpdate) {
                ignoreToUpdate = true;
                return;
            }
        } catch (Throwable ignored) {
            // fall through
        }
        broken = true;
    }

    /** What the stuck chunk list looks like and whether one more update pass changes it (for the render log). */
    String probe() {
        try {
            RenderGlobal rg = Minecraft.getMinecraft().renderGlobal;
            Collection<?> toUpdate = Reflect.get(RenderGlobal.class, rg, TO_UPDATE);
            int before = toUpdate.size();
            String first = "-";
            if (!toUpdate.isEmpty()) {
                Object o = toUpdate.iterator().next();
                if (o instanceof net.minecraft.client.renderer.chunk.RenderChunk) {
                    net.minecraft.client.renderer.chunk.RenderChunk rc = (net.minecraft.client.renderer.chunk.RenderChunk) o;
                    first = rc.getPosition() + " needsUpdate=" + rc.isNeedsUpdate() + " class=" + o.getClass().getName();
                } else {
                    first = String.valueOf(o.getClass().getName());
                }
            }
            rg.updateChunks(System.nanoTime() + 50_000_000L);
            ChunkRenderDispatcher d = Reflect.get(RenderGlobal.class, rg, DISPATCHER);
            return "probe: chunksToUpdate " + before + " -> " + toUpdate.size() + " after one more update pass; first=" + first
                    + "; renderGlobal=" + rg.getClass().getName() + " dispatcher=" + d.getClass().getName()
                    + " queueUpdates=" + ((Collection<?>) Reflect.get(ChunkRenderDispatcher.class, d, UPDATES)).size();
        } catch (Throwable t) {
            return "probe failed: " + t;
        }
    }

    /** Queue sizes, for the render log when the wait for chunk builders does not end. */
    String describe() {
        try {
            RenderGlobal rg = Minecraft.getMinecraft().renderGlobal;
            ChunkRenderDispatcher d = Reflect.get(RenderGlobal.class, rg, DISPATCHER);
            Collection<?> toUpdate = Reflect.get(RenderGlobal.class, rg, TO_UPDATE);
            Collection<?> updates = Reflect.get(ChunkRenderDispatcher.class, d, UPDATES);
            Collection<?> uploads = Reflect.get(ChunkRenderDispatcher.class, d, UPLOADS);
            return "chunksToUpdate=" + toUpdate.size() + " queuedUpdates=" + updates.size() + " queuedUploads=" + uploads.size()
                    + " freeBuilders=" + freeBuilders() + "/" + totalBuilders + " broken=" + broken;
        } catch (Throwable t) {
            return "unavailable: " + t;
        }
    }

    /**
     * The Vulkan renderer builds terrain itself, on its own threads, and leaves the vanilla chunk list empty. Its F3 chunk
     * line says where it is: "C: drawn/total,compiled D: distance, B: building, Q: queued, M: memory". "Q" also counts
     * sections out of view, which it builds only once they come into view, so the wait uses "B" (sections being built)
     * and "compiled" (sections finished). Vanilla's line has neither, so this stays off on the normal renderer.
     */
    private boolean vulkanOff;
    private int vulkanTimeouts;
    private int vulkanCompiled = -1, vulkanQueued = -1;
    private int lastBuilding = -1;
    private long buildingSince;

    /** Sections the Vulkan renderer is building right now, or -1 when it is not the renderer (or stopped being waited for). */
    int vulkanPending() {
        if (vulkanOff) {
            return -1;
        }
        try {
            String line = Minecraft.getMinecraft().renderGlobal.getDebugInfoRenders();
            if (line == null || line.isEmpty()) {
                // Vulkan fills the line in only after it was first asked for (vanilla's is never empty): count it as
                // still building until the next draws publish the real numbers
                return 1;
            }
            // read by hand: this runs for every subframe
            int comma = line.indexOf(',', Math.max(0, line.indexOf("C: ")));
            int d = comma < 0 ? -1 : line.indexOf(" D: ", comma);
            int b = d < 0 ? -1 : line.indexOf(", B: ", d);
            int q = b < 0 ? -1 : line.indexOf(", Q: ", b);
            if (q < 0) {
                return -1;
            }
            vulkanCompiled = number(line, comma + 1);
            vulkanQueued = number(line, q + 5);
            return number(line, b + 5);
        } catch (Throwable t) {
            vulkanOff = true;
            return -1;
        }
    }

    private static int number(String line, int at) {
        int n = 0;
        for (char c; at < line.length() && (c = line.charAt(at)) >= '0' && c <= '9'; at++) {
            n = n * 10 + (c - '0');
        }
        return n;
    }

    /**
     * The pause after an extra draw. One changed section is built in well under a millisecond, and a sleep takes at least
     * one (often four), so the first pauses are short and only a long wait sleeps.
     */
    static void pause(int draws) throws InterruptedException {
        if (draws > 40) {
            Thread.sleep(3);
        } else if (draws > 14) {
            Thread.sleep(1);
        } else {
            long until = System.nanoTime() + 200_000L;
            while (System.nanoTime() < until) {
                Thread.yield();
            }
        }
    }

    private static java.lang.reflect.Method flush;
    private static boolean flushLooked;

    /**
     * The Vulkan renderer's own thread gets the game's draws in batches: whenever enough have piled up, or a frame is shown.
     * A render shows few frames, so finished terrain sat there for many draws. This hands over what there is now.
     */
    static void vulkanFlush() {
        if (!flushLooked) {
            flushLooked = true;
            try {
                if (!"false".equals(System.getProperty("subframe.vulkanFlush"))) {
                    flush = Class.forName("yt.ren.astatine.Native").getMethod("flush");
                }
            } catch (Throwable none) {
                flush = null; // another renderer
            }
        }
        if (flush == null || "false".equals(System.getProperty("subframe.vulkanFlush"))) {
            return;
        }
        try {
            flush.invoke(null);
        } catch (Throwable t) {
            flush = null;
        }
    }

    /**
     * Hands the draws over and waits until the Vulkan renderer's thread has worked through them. Its numbers (see
     * vulkanPending) are written by that thread, so without this they could be the ones from before a block changed:
     * "nothing to build" ended the wait too early, and one picture showed the shadow of a new block but not the block.
     */
    static void vulkanSync() {
        vulkanFlush();
        if (!syncLooked) {
            syncLooked = true;
            try {
                Class<?> names = Class.forName("yt.ren.astatine.compat.TextureNames");
                hasTexture = names.getMethod("has", int.class);
                textureHandle = names.getMethod("handle", int.class);
                textureWidth = Class.forName("yt.ren.astatine.Native").getMethod("textureWidth", long.class);
            } catch (Throwable none) {
                textureWidth = null; // another renderer
            }
        }
        if (textureWidth == null) {
            return;
        }
        try {
            // the renderer answers this only when everything before it is done (glGetTexLevelParameteri remembers sizes)
            int texture = Minecraft.getMinecraft().getFramebuffer().framebufferTexture;
            if ((Boolean) hasTexture.invoke(null, texture)) {
                textureWidth.invoke(null, textureHandle.invoke(null, texture));
            }
        } catch (Throwable t) {
            textureWidth = null;
            SubFrameMod.LOG.warn("Waiting for the Vulkan renderer failed", t);
        }
    }

    private static boolean syncLooked;
    private static java.lang.reflect.Method hasTexture, textureHandle, textureWidth;

    /** Sections finished so far, as of the last vulkanPending() call. */
    int vulkanCompiled() {
        return vulkanCompiled;
    }

    /** Sections queued anywhere in view distance, as of the last vulkanPending() call (for the render log). */
    int vulkanQueued() {
        return vulkanQueued;
    }

    private int stallCompiled = -1;

    /** A frame's wait starts: what the stall check compares with is reset. */
    void vulkanWaitStart() {
        lastBuilding = -1;
        stallCompiled = -1;
        buildingSince = System.nanoTime();
    }

    /**
     * True when neither the number of sections being built nor the number finished has moved for 2 s: something is
     * stuck, stop waiting for this frame. (Before 2026-11-28 only the number being built was compared, for 0.5 s: on a
     * slow machine every builder stays busy, that number stays the same while sections keep finishing, and the wait
     * ended at once. Renders on AMD under Linux then drew frames before their blocks were built.)
     */
    boolean vulkanStalled(int building) {
        long now = System.nanoTime();
        if (building != lastBuilding || vulkanCompiled != stallCompiled) {
            lastBuilding = building;
            stallCompiled = vulkanCompiled;
            buildingSince = now;
            return false;
        }
        return now - buildingSince > 2_000_000_000L;
    }

    /**
     * A frame's wait for Vulkan terrain ran out of time. Only waits that finished no section at all count towards giving
     * up (three of them in a row); a slow builder that is still finishing sections is waited for every frame.
     */
    boolean vulkanTimedOut(boolean progressed) {
        vulkanTimeouts = progressed ? 0 : vulkanTimeouts + 1;
        if (vulkanTimeouts >= 3) {
            vulkanOff = true;
        }
        return vulkanOff;
    }

    /** True when nothing is queued, nothing is waiting to upload and every builder is free. */
    boolean idle() {
        if (broken || totalBuilders <= 0) {
            return true;
        }
        try {
            RenderGlobal rg = Minecraft.getMinecraft().renderGlobal;
            ChunkRenderDispatcher d = Reflect.get(RenderGlobal.class, rg, DISPATCHER);
            Collection<?> toUpdate = Reflect.get(RenderGlobal.class, rg, TO_UPDATE);
            Collection<?> updates = Reflect.get(ChunkRenderDispatcher.class, d, UPDATES);
            Collection<?> uploads = Reflect.get(ChunkRenderDispatcher.class, d, UPLOADS);
            return (ignoreToUpdate || toUpdate.isEmpty()) && updates.isEmpty() && uploads.isEmpty() && freeBuilders() >= totalBuilders;
        } catch (Throwable t) {
            SubFrameMod.LOG.warn("Cannot inspect the chunk builder queues, not waiting for chunks: " + t);
            broken = true;
            return true;
        }
    }
}
