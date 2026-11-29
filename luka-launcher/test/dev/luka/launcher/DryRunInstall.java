package dev.luka.launcher;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Test: installs a version into a test home the way PLAY does (Installer.install, or syncMods when installed), then
 * writes the command the launcher would start the game with. The game is NOT started and assets are not downloaded.
 *   java -Dluka.home=<home> -Dluka.manifest=file:///.../update.json -Dluka.devManifestKey=<test key>
 *        -cp <launcher jar>;<test classes> dev.luka.launcher.DryRunInstall <home> <26.3|1.8.9|1.7.10> <normal|vulkan> <command.txt>
 */
public final class DryRunInstall {
  public static void main(String[] args) throws Exception {
    File root = new File(args[0]);
    root.mkdirs();
    Settings settings = new Settings(new File(root, "launcher.properties"));
    settings.set("mcVersion", args[1]);
    settings.set("renderer", args[2]);
    settings.set("nvOptimize", "false");
    settings.save();
    GameVersion version = settings.version();
    final String[] last = {""};
    Installer.Progress progress = (status, fraction) -> {
      String base = status.replaceAll(" \\d+/\\d+$", "");
      if (!base.equals(last[0])) {
        last[0] = base;
        System.out.println("install> " + status);
      }
    };
    Installer.retireMods(root, version);
    if (!Installer.isInstalled(root, version)) Installer.install(root, version, progress);
    else Installer.syncMods(root, version, false, progress);
    System.out.println("installed " + version.id + " into " + version.home(root) + ": " + Installer.isInstalled(root, version));

    GameRunner.Identity id = new GameRunner.Identity();
    id.name = "Player";
    id.uuid = Accounts.offlineUuid(id.name);
    GameRunner runner = new GameRunner(root, settings, id, System.out::println, (s, f) -> { });
    List<String> command = runner.dryRunCommand();
    int cp = command.indexOf("-cp");
    String[] entries = command.get(cp + 1).split(File.pathSeparator);
    List<String> out = new ArrayList<>();
    out.add("# luka launcher dry run: Minecraft " + version.id + ", renderer " + settings.renderer() + " (NOT started)");
    out.add("# java: " + command.get(0));
    out.add("# class path entries: " + entries.length);
    out.add("# main class: " + command.get(cp + 2));
    out.add("# JVM args (" + (cp - 1) + "):");
    for (int i = 1; i < cp; i++) out.add("  " + command.get(i));
    out.add("# class path:");
    for (String e : entries) out.add("  " + e);
    out.add("# game args:");
    for (int i = cp + 3; i < command.size(); i++) out.add("  " + command.get(i));
    out.add("# full command line:");
    StringBuilder line = new StringBuilder();
    for (String part : command) line.append(line.length() == 0 ? "" : " ").append(part.matches(".*[\\s\"].*") ? "\"" + part.replace("\"", "\\\"") + "\"" : part);
    out.add(line.toString());
    Files.write(new File(args[3]).toPath(), out, StandardCharsets.UTF_8);
    System.out.println("command written to " + args[3] + " (" + entries.length + " class path entries)");
    System.exit(0);
  }
}
