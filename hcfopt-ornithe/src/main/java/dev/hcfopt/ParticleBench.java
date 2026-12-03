package dev.hcfopt;

import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.util.EnumParticleTypes;

import java.util.Random;

/**
 * Rig only: a repeatable fight-like particle load (luka's own test code). Each client tick every source sprays crit,
 * magic crit and potion swirl particles from a fixed seed through the game's own spawn path, as hits and splash potions
 * do. Started from the rig with {@code callstatic dev.hcfopt.ParticleBench add X Y Z PERTICK}; {@code clear} stops it.
 * {@code stats} reports live particles and the per-tick particle update time.
 */
public final class ParticleBench {
    private static double[] sources = new double[0];
    private static int[] rates = new int[0];
    private static Random random = new Random(42);
    /** Particle update time (EffectRenderer.updateEffects) since the last reset, rig counter. */
    public static long updateNanos;
    public static int updates;

    private ParticleBench() { }

    public static String add(String x, String y, String z, String perTick) {
        int n = rates.length;
        double[] s = new double[(n + 1) * 3];
        System.arraycopy(sources, 0, s, 0, n * 3);
        // "~d" = relative to the player; y "top" = on the highest block there
        Minecraft mc = Minecraft.getMinecraft();
        s[n * 3] = coordinate(x, mc.thePlayer.posX);
        s[n * 3 + 2] = coordinate(z, mc.thePlayer.posZ);
        if (y.equals("top")) {
            int px = (int) Math.floor(s[n * 3]), pz = (int) Math.floor(s[n * 3 + 2]);
            s[n * 3 + 1] = mc.theWorld.getHeight(new net.minecraft.util.BlockPos(px, 0, pz)).getY() + 0.2;
        } else s[n * 3 + 1] = coordinate(y, mc.thePlayer.posY);
        int[] r = new int[n + 1];
        System.arraycopy(rates, 0, r, 0, n);
        r[n] = Integer.parseInt(perTick);
        sources = s;
        rates = r;
        random = new Random(42);
        return "sources=" + r.length + " at " + s[n * 3] + " " + s[n * 3 + 1] + " " + s[n * 3 + 2];
    }

    private static double coordinate(String value, double player) {
        return value.startsWith("~") ? player + (value.length() > 1 ? Double.parseDouble(value.substring(1)) : 0) : Double.parseDouble(value);
    }

    public static String clear() {
        sources = new double[0];
        rates = new int[0];
        return "sources=0";
    }

    public static String reset() {
        updateNanos = 0;
        updates = 0;
        random = new Random(42);
        return "reset";
    }

    public static String stats() {
        Minecraft mc = Minecraft.getMinecraft();
        String live = mc.effectRenderer == null ? "?" : mc.effectRenderer.getStatistics();
        return "live=" + live + " updates=" + updates + " updateUs=" + (updates == 0 ? 0 : updateNanos / 1000 / updates)
                + " " + ParticleCollisions.stats();
    }

    static void tick() {
        int[] r = rates;
        if (r.length == 0) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.theWorld == null || mc.effectRenderer == null || mc.isGamePaused()) return;
        double[] s = sources;
        Random rnd = random;
        for (int i = 0; i < r.length; i++) {
            for (int k = 0; k < r[i]; k++) {
                int kind = k % 4;
                double x = s[i * 3] + (rnd.nextDouble() - 0.5) * 0.8, y = s[i * 3 + 1] + rnd.nextDouble() * 1.8, z = s[i * 3 + 2] + (rnd.nextDouble() - 0.5) * 0.8;
                double vx = rnd.nextDouble() * 2 - 1, vy = rnd.nextDouble() * 2 - 1 + 0.2, vz = rnd.nextDouble() * 2 - 1;
                EnumParticleTypes type = kind == 0 ? EnumParticleTypes.CRIT : kind == 1 ? EnumParticleTypes.CRIT_MAGIC
                        : kind == 2 ? EnumParticleTypes.SPELL_MOB : EnumParticleTypes.SPELL;
                if (kind == 2) {
                    vx = 0.9;
                    vy = 0.2;
                    vz = 0.3;
                }
                EntityFX fx = mc.effectRenderer.spawnEffectParticle(type.getParticleID(), x, y, z, vx * 0.6, vy * 0.6, vz * 0.6);
                if (fx != null && kind == 3) fx.setRBGColorF(0.9f, 0.3f, 0.3f);
            }
        }
    }
}
