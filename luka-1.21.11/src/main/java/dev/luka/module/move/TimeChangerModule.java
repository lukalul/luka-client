package dev.luka.module.move;

import dev.luka.Luka;
import dev.luka.module.Module;
import dev.luka.setting.Setting;
import java.time.LocalDate;
import java.util.Arrays;

/**
 * Time Changer: the time of day and the moon the player sees, on the client only. 26.3 drives the sky, sky light, stars
 * and moon phase from the overworld world clock through timelines, so the client's copy of that clock is changed
 * (ClientClockInstanceMixin): the server's day number is kept, only the time within the day (and, if chosen, the day
 * within the 8-day moon cycle) is swapped, by one of three modes: the real sun at the player's location, a fast running
 * day, or a fixed hour that two hold keys can move. The server's own clock and the integrated server are not touched.
 */
public final class TimeChangerModule extends Module {
    private static final String[] MOONS = {
            "Game's own", "Full", "Waning gibbous", "Third quarter", "Waning crescent", "New", "Waxing crescent",
            "First quarter", "Waxing gibbous",
    };
    private static final long MOON_REFRESH_MS = 3_600_000L;
    private static final int MOON_DAYS = 8;
    private static volatile TimeChangerModule instance;

    /** Implemented on the client's clock instances by ClientClockInstanceMixin. */
    public interface OverworldClock {
        void luka$setOverworld(boolean overworld);
    }

    private final Setting.Toggle realSun = add(new Setting.Toggle("Follow real sun", false,
            "Matches the sky to your sun; looks up your rough location online"));
    private final Setting.Slider hour = add(new Setting.Slider("Hour of day", 12, 0, 24, 0.5f,
            "The time shown: 0 midnight, 6 dawn, 12 midday, 18 dusk"));
    private final Setting.Toggle fastDay = add(new Setting.Toggle("Run the day fast", false,
            "Let the day cycle by itself instead of holding one hour"));
    private final Setting.Slider daySpeed = add(new Setting.Slider("Day speed", 10, 0.1f, 100, 0.1f,
            "Times faster than a normal day while the day runs fast"));
    private final Setting.Key later = add(new Setting.Key("Push clock ahead key", 0, "Hold to move the hour later"));
    private final Setting.Key earlier = add(new Setting.Key("Pull clock back key", 0, "Hold to move the hour earlier"));
    private final Setting.Slider keySpeed = add(new Setting.Slider("Hold-key speed", 1, 0.1f, 12, 0.1f,
            "Game hours per second while a clock key is held"));
    private final Setting.Choice moon = add(new Setting.Choice("Moon", MOONS[0], "Which moon to draw", MOONS));
    private final Setting.Toggle realMoon = add(new Setting.Toggle("Use today's real moon phase", false,
            "Draw the moon as it is in the real sky today; overrides Moon"));

    // fixed hour with smooth key movement
    private double exactHour = 12;
    private int heldDirection;
    private long heldSinceNanos;
    private double heldFromHour;

    // fast day
    private double fastTick = -1;
    private long fastLastNanos;

    // real sun
    private final RoughLocation location = new RoughLocation();
    private double[] sunFor;
    private SunTimes sunA;
    private SunTimes sunB;

    // real moon
    private int moonPhase = -1;
    private long moonAt;

    public TimeChangerModule() {
        super("Time Changer", "VISUALS", "Your own time of day and moon, only on your screen", false);
        instance = this;
    }

    // ---- hook ----

    /** The overworld clock's total ticks as this client should see them. */
    public static long totalTicks(long stored) {
        TimeChangerModule m = instance;
        if (m == null || !m.enabled() || m.mc.level == null) return stored;
        try {
            int tick = m.tickOfDay();
            int phase = m.moonPhase();
            if (tick < 0 && phase < 0) return stored;
            long day = Math.floorDiv(stored, (long) SkyMath.DAY_TICKS);
            long inDay = tick < 0 ? Math.floorMod(stored, (long) SkyMath.DAY_TICKS) : tick;
            if (phase >= 0) day = Math.floorDiv(day, (long) MOON_DAYS) * MOON_DAYS + phase;
            return day * SkyMath.DAY_TICKS + inDay;
        } catch (Throwable t) {
            Luka.report("time changer", t);
            return stored;
        }
    }

    /** The moon phase to show (0 full ... 4 new ... 7), or -1 for the game's own. */
    private int moonPhase() {
        if (realMoon.on()) {
            long now = System.currentTimeMillis();
            if (moonPhase < 0 || now - moonAt > MOON_REFRESH_MS || now < moonAt) {
                moonPhase = SkyMath.realMoonPhase(now);
                moonAt = now;
            }
            return moonPhase;
        }
        return Arrays.asList(MOONS).indexOf(moon.get()) - 1;
    }

    // ---- time of day ----

    /** Tick within the day (0..23999), or -1 to keep the server's time. */
    private int tickOfDay() {
        if (realSun.on()) return sunTick();
        if (fastDay.on()) return fastTick();
        return SkyMath.hourToTick(currentHour());
    }

    private synchronized int fastTick() {
        long now = System.nanoTime();
        double speed = daySpeed.get();
        if (fastTick < 0) fastTick = (System.currentTimeMillis() / 50.0 * speed) % SkyMath.DAY_TICKS;
        else fastTick = (fastTick + (now - fastLastNanos) / 5.0e7 * speed) % SkyMath.DAY_TICKS;
        fastLastNanos = now;
        return (int) fastTick;
    }

    private int sunTick() {
        double[] where = location.latLon();
        if (where == null) return -1;
        long now = System.currentTimeMillis();
        long day = SkyMath.solarDay(now, where[1]);
        SunTimes sun = sun(day, where);
        long half = SunTimes.DAY_MS / 2;
        if (now < sun.noon - half) sun = sun(day - 1, where);
        else if (now >= sun.noon + half) sun = sun(day + 1, where);
        return SkyMath.tickForSun(sun, now);
    }

    /** Sun times for a UTC day, keeping the last two days so a day change does not recompute every frame. */
    private synchronized SunTimes sun(long day, double[] where) {
        if (sunFor != where) {
            sunFor = where;
            sunA = null;
            sunB = null;
        }
        if (sunA != null && sunA.day == day) return sunA;
        if (sunB != null && sunB.day == day) return sunB;
        SunTimes fresh = SunTimes.forDay(day, where[0], where[1]);
        sunB = sunA;
        sunA = fresh;
        return fresh;
    }

    private double currentHour() {
        if (heldDirection != 0) {
            double moved = keySpeed.get() * (System.nanoTime() - heldSinceNanos) / 1.0e9;
            return clampHour(heldFromHour + heldDirection * moved);
        }
        float shown = hour.get();
        if (Math.abs(Math.round(exactHour * 2) / 2.0 - shown) > 0.01) exactHour = shown; // moved in the menu
        return exactHour;
    }

    private static double clampHour(double h) {
        return Math.max(0, Math.min(24, h));
    }

    // ---- keys ----

    @Override
    public void tick() {
        if (!enabled()) {
            release(true);
            return;
        }
        if (realSun.on()) {
            release(false);
            location.refresh(LocalDate.now().toEpochDay());
            return;
        }
        boolean free = mc.screen == null;
        int direction = (free && down(later) ? 1 : 0) - (free && down(earlier) ? 1 : 0);
        if (direction != heldDirection) {
            double h = currentHour();
            exactHour = h;
            heldFromHour = h;
            heldSinceNanos = System.nanoTime();
            boolean released = direction == 0;
            heldDirection = direction;
            hour.set((float) h);
            if (released) saveConfig();
        } else if (direction != 0) {
            exactHour = currentHour();
            hour.set((float) exactHour);
        }
    }

    private void release(boolean save) {
        if (heldDirection == 0) return;
        exactHour = currentHour();
        heldDirection = 0;
        hour.set((float) exactHour);
        if (save) saveConfig();
    }

    private static boolean down(Setting.Key key) {
        return key.code() != 0 && key.isDown();
    }

    private void saveConfig() {
        try {
            dev.luka.config.Config.save();
        } catch (Throwable t) {
            Luka.report("Time Changer save hour", t);
        }
    }
}
