package dev.luka.launcher;

import java.io.File;

/**
 * The Minecraft versions luka runs on. 1.8.9 keeps its files where they always were, so existing installs are left as
 * they are; any other version gets a folder of its own under the launcher folder (libraries, natives, game folder,
 * renderers, install stamp). Java, the settings, the accounts, the update list and the asset objects are shared.
 */
final class GameVersion {
  static final GameVersion V1_8_9 = new GameVersion("1.8.9", "1.8",
      "https://piston-meta.mojang.com/v1/packages/f6ad102bcaa53b1a58358f16e376d548d44933ec/1.8.json", "classpath.txt", "jvmargs.txt");
  static final GameVersion V1_7_10 = new GameVersion("1.7.10", "1.7.10",
      "https://launchermeta.mojang.com/v1/packages/1863782e33ce7b584fc45b037325a1964e095d3e/1.7.10.json",
      "classpath-1.7.10.txt", "jvmargs-1.7.10.txt");
  /**
   * A modern version: nothing about it is embedded. The install step builds its class path, Java flags, asset index
   * and main class from Mojang's version json and Fabric's loader profile (see Installer.installModern) and keeps them
   * in its folder (classpath.txt, jvmargs.txt, launch.properties).
   */
  static final GameVersion V26_3 = new GameVersion("26.3", "0.20.1");
  /** luka's modern PvP version from 2026-12-02 (owner: 26.3 set aside). Same modern install path as 26.3. */
  static final GameVersion V1_21_11 = new GameVersion("1.21.11", "0.20.1");

  final String id;
  /** Mojang's asset index for this version, and where it is downloaded when the install step has not done so (null when modern). */
  final String assetIndex, assetIndexUrl;
  /** The embedded class path and Java flags this version starts with (null when modern). */
  final String classpathResource, jvmargsResource;
  /** True for versions set up from Mojang's and Fabric's metadata at install time (LWJGL 3, Java 25, no embedded lists). */
  final boolean modern;
  /** The Fabric Loader a modern version installs unless the update list names another ("fabricLoader"). */
  final String fabricLoader;

  private GameVersion(String id, String assetIndex, String assetIndexUrl, String classpathResource, String jvmargsResource) {
    this.id = id;
    this.assetIndex = assetIndex;
    this.assetIndexUrl = assetIndexUrl;
    this.classpathResource = classpathResource;
    this.jvmargsResource = jvmargsResource;
    this.modern = false;
    this.fabricLoader = null;
  }

  private GameVersion(String id, String fabricLoader) {
    this.id = id;
    this.assetIndex = null;
    this.assetIndexUrl = null;
    this.classpathResource = null;
    this.jvmargsResource = null;
    this.modern = true;
    this.fabricLoader = fabricLoader;
  }

  /** Whether the launcher offers 26.3 (VERSION row). Off since luka 1.9.0; the modern-version code stays for the next one. */
  static final boolean OFFER_26_3 = false;
  /** Whether the launcher offers 1.21.11 (VERSION row); on once luka for 1.21.11 is released. */
  static final boolean OFFER_1_21_11 = false;

  /** OFFER_1_21_11, or a launcher started by hand with -Dluka.offer1211=true (install tests before the release). */
  static boolean offer1211() { return OFFER_1_21_11 || Dev.allowed() && Boolean.getBoolean("luka.offer1211"); }

  static GameVersion of(String id) {
    // 26.3 is set aside (owner, 2026-12-02: luka moves to 1.21.11 first): a saved 26.3 choice starts 1.8.9; its files stay
    if (OFFER_26_3 && V26_3.id.equals(id)) return V26_3;
    if (offer1211() && V1_21_11.id.equals(id)) return V1_21_11;
    return V1_7_10.id.equals(id) ? V1_7_10 : V1_8_9;
  }

  /** 1.8.9 is the version the update list's own mod lists are for; the others are listed under "versions". */
  boolean primary() {
    return this == V1_8_9;
  }

  /** Where this version's own files live. */
  File home(File root) {
    return primary() ? root : new File(root, id);
  }

  /** The vanilla client jar, relative to the libraries folder. */
  String clientPath() {
    return "com/mojang/minecraft/" + id + "/minecraft-" + id + "-client.jar";
  }

  @Override
  public String toString() {
    return id;
  }
}
