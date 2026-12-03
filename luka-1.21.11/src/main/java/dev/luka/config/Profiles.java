package dev.luka.config;

import dev.luka.Luka;
import dev.luka.module.HudModule;
import dev.luka.module.Module;
import dev.luka.module.Modules;
import dev.luka.setting.Setting;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Local profiles, as in 1.8.9's profiles page: whole luka setups (which modules are on, where the boxes are, every
 * setting) kept side by side. The setup in use is always config/luka.json; the others are copies in
 * config/luka-profiles/NAME.json, and config/luka-profiles/active.txt names the one in use ("Default" when missing).
 */
public final class Profiles {
    public static final String DEFAULT = "Default";

    private Profiles() { }

    private static File dir() {
        return new File(Config.file().getParentFile(), "luka-profiles");
    }

    private static File fileOf(String name) {
        return new File(dir(), name + ".json");
    }

    public static String active() {
        try {
            File f = new File(dir(), "active.txt");
            if (f.isFile()) {
                String name = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).trim();
                if (!name.isEmpty()) return name;
            }
        } catch (Exception e) {
            Luka.report("profiles active", e);
        }
        return DEFAULT;
    }

    private static void setActive(String name) throws Exception {
        Files.createDirectories(dir().toPath());
        Files.write(new File(dir(), "active.txt").toPath(), name.getBytes(StandardCharsets.UTF_8));
    }

    /** Every profile: Default first, then the others by name; the active one is listed even before its first copy. */
    public static List<String> list() {
        List<String> out = new ArrayList<>();
        out.add(DEFAULT);
        File[] files = dir().listFiles((d, n) -> n.endsWith(".json"));
        if (files != null) {
            List<String> names = new ArrayList<>();
            for (File f : files) {
                String n = f.getName().substring(0, f.getName().length() - 5);
                if (!n.equalsIgnoreCase(DEFAULT)) names.add(n);
            }
            names.sort(String.CASE_INSENSITIVE_ORDER);
            out.addAll(names);
        }
        String a = active();
        if (!out.contains(a)) out.add(a);
        return out;
    }

    /** Keeps the current setup under the active profile's name, then loads the chosen one (its copy, or defaults if none). */
    public static void switchTo(String name) {
        if (name.equals(active())) return;
        try {
            Config.save();
            Files.createDirectories(dir().toPath());
            Files.copy(Config.file().toPath(), fileOf(active()).toPath(), StandardCopyOption.REPLACE_EXISTING);
            File copy = fileOf(name);
            resetAll();
            if (copy.isFile()) Files.copy(copy.toPath(), Config.file().toPath(), StandardCopyOption.REPLACE_EXISTING);
            else Config.save(); // a profile never saved yet starts from the defaults
            Config.load();
            setActive(name);
        } catch (Exception e) {
            Luka.report("profile switch", e);
        }
    }

    /** A new profile ("Profile 2", "Profile 3"...) starting as a copy of the current setup; it becomes the active one. */
    public static String create() {
        String name;
        int n = 2;
        List<String> have = list();
        do name = "Profile " + n++; while (containsIgnoreCase(have, name));
        try {
            Config.save();
            Files.createDirectories(dir().toPath());
            Files.copy(Config.file().toPath(), fileOf(active()).toPath(), StandardCopyOption.REPLACE_EXISTING);
            Files.copy(Config.file().toPath(), fileOf(name).toPath(), StandardCopyOption.REPLACE_EXISTING);
            setActive(name);
        } catch (Exception e) {
            Luka.report("profile create", e);
        }
        return name;
    }

    /** Letters, digits, spaces, - and _ only (the name is a file name), 1 to 32 long, not "Default". */
    public static boolean validName(String name) {
        return name != null && name.trim().length() == name.length() && !name.isEmpty() && name.length() <= 32
                && name.matches("[A-Za-z0-9 _-]+") && !name.equalsIgnoreCase(DEFAULT) && !name.equalsIgnoreCase("active");
    }

    /** Renames a profile (not Default); false when the new name is not valid or taken. */
    public static boolean rename(String from, String to) {
        if (from.equals(DEFAULT) || !validName(to) || from.equals(to)) return false;
        if (containsIgnoreCase(list(), to) && !from.equalsIgnoreCase(to)) return false;
        try {
            boolean active = from.equals(active());
            File src = fileOf(from);
            if (src.isFile()) Files.move(src.toPath(), fileOf(to).toPath(), StandardCopyOption.REPLACE_EXISTING);
            if (active) setActive(to);
            return true;
        } catch (Exception e) {
            Luka.report("profile rename", e);
            return false;
        }
    }

    /** Deletes a profile's copy (not Default, not the active one). */
    public static void delete(String name) {
        if (name.equals(DEFAULT) || name.equals(active())) return;
        try {
            Files.deleteIfExists(fileOf(name).toPath());
        } catch (Exception e) {
            Luka.report("profile delete", e);
        }
    }

    private static boolean containsIgnoreCase(List<String> list, String name) {
        for (String s : list) if (s.toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    /** Every module back to its defaults before another profile loads (a profile only lists what it saved). */
    private static void resetAll() {
        for (Module m : Modules.all()) {
            m.setEnabled(m.enabledByDefault());
            for (Setting<?> s : m.settings()) s.reset();
            if (m instanceof HudModule h) h.hidden = false;
        }
    }
}
