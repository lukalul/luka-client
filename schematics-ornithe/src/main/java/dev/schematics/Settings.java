package dev.schematics;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Properties;
import net.minecraft.client.Minecraft;

/** What the player chose, and where the building stood last (config/luka-schematics.properties). */
public final class Settings {
    public static boolean on = true, wrong = true, extra, held = true;
    /** Whether the player is led through the building step by step, and whether filler blocks are part of that. */
    public static boolean guide, fill = true;
    /** The block to fill with: its name and kind. */
    static String filler = "minecraft:dirt 0";
    /** How solid the blocks to build look, 0.2 to 1. */
    public static float solid = 0.75f;
    /** The last building: its world, file, place, turns, mirroring and layer; empty when none was left standing. */
    static String last = "";
    /** Where the filler blocks stand, and for which building at which place. */
    private static String fillers = "", fillersOf = "";

    private Settings() { }

    private static File file() {
        return new File(Minecraft.getMinecraft().mcDataDir, "config/luka-schematics.properties");
    }

    static void load() {
        if (!file().isFile()) return;
        Properties p = new Properties();
        try {
            InputStream in = new FileInputStream(file());
            try {
                p.load(in);
            } finally {
                in.close();
            }
            on = !"false".equals(p.getProperty("on"));
            wrong = !"false".equals(p.getProperty("wrong"));
            extra = "true".equals(p.getProperty("extra"));
            held = !"false".equals(p.getProperty("held"));
            last = p.getProperty("last", "");
            guide = "true".equals(p.getProperty("guide"));
            fill = !"false".equals(p.getProperty("fill"));
            filler = p.getProperty("filler", filler);
            fillers = p.getProperty("fillers", "");
            fillersOf = p.getProperty("fillersOf", "");
            float f = Float.parseFloat(p.getProperty("solid", "0.75"));
            if (f >= 0.2f && f <= 1) solid = f;
        } catch (IOException | IllegalArgumentException error) {
            Schematics.LOG.warn("The Schematics settings could not be read", error);
        }
    }

    static String[] fillers(String where) {
        return where.equals(fillersOf) && !fillers.isEmpty() ? fillers.split(" ") : new String[0];
    }

    /** Written to the disk by {@link #late}, not with each block. */
    static void fillers(String where, String all) {
        fillersOf = where;
        fillers = all;
        changed = System.currentTimeMillis();
    }

    private static long changed;

    static void late(boolean now) {
        if (changed != 0 && (now || System.currentTimeMillis() - changed > 5000)) save();
    }

    public static void save() {
        changed = 0;
        Properties p = new Properties();
        p.setProperty("on", "" + on);
        p.setProperty("wrong", "" + wrong);
        p.setProperty("extra", "" + extra);
        p.setProperty("held", "" + held);
        p.setProperty("solid", "" + solid);
        p.setProperty("last", last);
        p.setProperty("guide", "" + guide);
        p.setProperty("fill", "" + fill);
        p.setProperty("filler", filler);
        p.setProperty("fillers", fillers);
        p.setProperty("fillersOf", fillersOf);
        try {
            file().getParentFile().mkdirs();
            OutputStream out = new FileOutputStream(file());
            try {
                p.store(out, null);
            } finally {
                out.close();
            }
        } catch (IOException error) {
            Schematics.LOG.warn("The Schematics settings could not be saved", error);
        }
    }
}
