package dev.hcfopt;

/** Small toggle API intended for a future OneConfig/UI adapter and for benchmark ablation. */
public final class HcfOptApi {
    private HcfOptApi() { }

    public static boolean isMasterEnabled() {
        return HcfOptMod.config().masterEnabled;
    }

    public static void setMasterEnabled(boolean enabled) {
        HcfOptMod.config().masterEnabled = enabled;
        TickCull.refresh();
    }

    public static boolean isEnabled(String key) {
        HcfOptConfig c = HcfOptMod.config();
        if ("entityTicks".equals(key)) return c.entityTickThrottling;
        if ("tileTicks".equals(key)) return c.tileTickOptimization;
        if ("tileRenderDistance".equals(key)) return c.tileRenderDistance;
        if ("itemRenderCap".equals(key)) return c.itemRenderCap;
        if ("particleCaps".equals(key)) return c.particleCaps;
        if ("cloudMeshCache".equals(key)) return c.cloudMeshCache;
        if ("tickCulling".equals(key)) return c.tickCulling;
        if ("blockCheckCache".equals(key)) return c.blockCheckCache;
        if ("particleCollisionCache".equals(key)) return c.particleCollisionCache;
        if ("particleFrustumCulling".equals(key)) return c.particleFrustumCulling;
        throw new IllegalArgumentException("Unknown HCFOpt toggle: " + key);
    }

    public static void setEnabled(String key, boolean enabled) {
        HcfOptConfig c = HcfOptMod.config();
        if ("entityTicks".equals(key)) c.entityTickThrottling = enabled;
        else if ("tileTicks".equals(key)) c.tileTickOptimization = enabled;
        else if ("tileRenderDistance".equals(key)) c.tileRenderDistance = enabled;
        else if ("itemRenderCap".equals(key)) c.itemRenderCap = enabled;
        else if ("particleCaps".equals(key)) c.particleCaps = enabled;
        else if ("cloudMeshCache".equals(key)) c.cloudMeshCache = enabled;
        else if ("tickCulling".equals(key)) c.tickCulling = enabled;
        else if ("blockCheckCache".equals(key)) c.blockCheckCache = enabled;
        else if ("particleCollisionCache".equals(key)) c.particleCollisionCache = enabled;
        else if ("particleFrustumCulling".equals(key)) c.particleFrustumCulling = enabled;
        else throw new IllegalArgumentException("Unknown HCFOpt toggle: " + key);
        TickCull.refresh();
    }

    public static void setAllOptimizations(boolean enabled) {
        HcfOptConfig c = HcfOptMod.config();
        c.entityTickThrottling = enabled;
        c.tileTickOptimization = enabled;
        c.tileRenderDistance = enabled;
        c.itemRenderCap = enabled;
        c.particleCaps = enabled;
        c.cloudMeshCache = enabled;
        c.tickCulling = enabled;
        c.blockCheckCache = enabled;
        c.particleCollisionCache = enabled;
        c.particleFrustumCulling = enabled;
        TickCull.refresh();
    }

    // ---- luka's Video Settings > Performance (cbui calls followLuka by name, see keep-shipped.pro) ----
    /** Factor on hcfopt.json's sign/chest/skull/banner render distances; 1 = the file's values as they are. */
    private static volatile double tileScale = 1.0;
    /** luka's "Dropped item distance" in blocks, 0 = not set (hcfopt.json alone). */
    private static volatile int itemDistance;

    /**
     * Called by luka (cbui) at start and whenever its "Block entity distance" or "Dropped item distance" changes, both in
     * blocks, 64 = luka's "no limit". Without luka nothing calls this and hcfopt.json decides alone.
     * Block entities: hcfopt.json's per-type distances are the values at 64 and shrink in step with luka's slider (32 halves
     * them). Dropped items: the cap on drawn items shrinks with the area inside luka's distance ((d/64)^2) and the always-drawn
     * near zone never reaches past it.
     */
    public static void followLuka(int blockEntityDistance, int droppedItemDistance) {
        tileScale = blockEntityDistance > 0 && blockEntityDistance < 64 ? blockEntityDistance / 64.0 : 1.0;
        itemDistance = droppedItemDistance > 0 && droppedItemDistance < 64 ? droppedItemDistance : 0;
    }

    /** luka's "Item stitching": no see-through lines between the pixels of held and dropped items. On without luka. */
    public static void itemStitching(boolean on) {
        ItemShapes.stitched(on);
    }

    static double tileScale() {
        return tileScale;
    }

    /** The drawn-item cap with luka's distance applied. */
    static int itemCap(int configured) {
        int d = itemDistance;
        if (d <= 0) return configured;
        return Math.max(1, (int) Math.round(configured * (d / 64.0) * (d / 64.0)));
    }

    /** The always-drawn near zone with luka's distance applied. */
    static double itemExemption(double configured) {
        int d = itemDistance;
        return d <= 0 ? configured : Math.min(configured, d);
    }
}
