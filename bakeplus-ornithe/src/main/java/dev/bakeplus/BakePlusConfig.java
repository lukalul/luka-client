package dev.bakeplus;

/** Intentionally tiny: these fields can also be changed by another client-side mod at runtime. */
public final class BakePlusConfig {
    public static boolean staticEndPortals = true;
    public static boolean staticBeacons = true;
    public static boolean staticEnchantingTables = true;
    public static boolean staticMobSpawners = true;

    /** Beacon beams are not drawn past this many blocks. */
    public static volatile double beaconDistance = 48.0D;
    /** A spawner's spinning mob is not drawn past this many blocks (the cage still is). */
    public static volatile double spawnerMobDistance = 16.0D;

    private BakePlusConfig() {
    }

    /**
     * Called by luka (cbui, by name, see keep-shipped.pro) at start and whenever its "Block entity distance" changes, in
     * blocks, 64 = luka's "no limit". The two cutoffs above are the values at 64 and shrink in step with it (32 halves them).
     * Without luka nothing calls this and they stay 48 and 16.
     */
    public static void followLuka(int blockEntityDistance) {
        double scale = blockEntityDistance > 0 && blockEntityDistance < 64 ? blockEntityDistance / 64.0D : 1.0D;
        beaconDistance = 48.0D * scale;
        spawnerMobDistance = 16.0D * scale;
    }
}
