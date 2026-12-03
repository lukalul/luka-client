package dev.luka.module.render;

import java.lang.reflect.Field;

/**
 * luka's VulkanMod fork (xzx/vulkanmod-luka) draws held and dropped items as GPU instances only while luka does not sort
 * them ("Fast held items"); luka tells it through EntityInstancing.unsortedItems, found by name (absent with Sodium or a
 * stock VulkanMod: then nothing happens). Render thread.
 */
public final class VulkanModLink {
    private VulkanModLink() { }

    private static boolean looked;
    private static Field unsortedItems;
    private static int last = -1;

    /** Called where luka decides whether held items are sorted (BufferSortMixin); writes only on a change. */
    public static void unsortedItems(boolean unsorted) {
        int v = unsorted ? 1 : 0;
        if (v == last) return;
        last = v;
        if (!looked) {
            looked = true;
            try {
                unsortedItems = Class.forName("net.vulkanmod.render.luka.EntityInstancing").getField("unsortedItems");
            } catch (Throwable ignored) {
                unsortedItems = null;
            }
        }
        if (unsortedItems == null) return;
        try {
            unsortedItems.setBoolean(null, unsorted);
        } catch (Throwable ignored) {
        }
    }
}
