package dev.cbui;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import org.spongepowered.asm.mixin.MixinEnvironment;

/**
 * With {@code -Dluka.warm=true} the game only loads its own classes, with everything the mods change in them, and ends before it
 * opens anything: Java remembers what it learned (-XX:AOTMode=record), and the launcher has later starts use it.
 */
public final class Warm implements PreLaunchEntrypoint {
    @Override public void onPreLaunch() {
        if (!Boolean.getBoolean("luka.warm")) return;
        int loaded = 0;
        try {
            java(Warm.class.getResourceAsStream("/assets/cbui/warm.txt"));
            MixinEnvironment.getCurrentEnvironment().audit();
            ClassLoader game = Warm.class.getClassLoader();
            net.minecraft.init.Bootstrap.register();
            for (String name : classes()) try {
                Class.forName(name, false, game);
                loaded++;
            } catch (Throwable other) {
                // not meant for this side or this Java; the real start does not load it either
            }
        } catch (Throwable broken) {
            System.out.println("Warm start: " + broken);
        }
        System.out.println("Warm start: " + loaded + " classes");
        System.exit(0);
    }

    /** Classes of Java itself that a start to the title screen uses. */
    private static void java(InputStream list) throws java.io.IOException {
        BufferedReader in = new BufferedReader(new InputStreamReader(list, StandardCharsets.UTF_8));
        try {
            for (String name; (name = in.readLine()) != null; ) try {
                Class.forName(name, false, null);
            } catch (Throwable other) {
                // another Java: it has no such class
            }
        } finally {
            in.close();
        }
    }

    private static List<String> classes() throws java.io.IOException {
        List<String> names = new ArrayList<String>();
        for (Path root : FabricLoader.getInstance().getModContainer("minecraft").get().getRootPaths()) {
            Stream<Path> files = Files.walk(root);
            try {
                for (Object file : files.toArray()) {
                    String path = root.relativize((Path) file).toString().replace('\\', '/');
                    if (path.startsWith("net/minecraft/") && path.endsWith(".class")) names.add(path.substring(0, path.length() - 6).replace('/', '.'));
                }
            } finally {
                files.close();
            }
        }
        return names;
    }
}
