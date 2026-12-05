package dev.luka.launcher;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JFileChooser;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.text.DefaultCaret;

/**
 * The luka launcher window. The layout follows a classic game launcher (borderless 1152x648 window, header
 * with logo/tabs/account, big launch button, Home/Settings/About pages, side panel, footer, account and login
 * screens) in luka's purple and black. Everything is painted by hand, so every position below is in window pixels.
 */
final class LauncherFrame extends JFrame {
  static final int W = 1152, H = 648;
  static final Color BG = new Color(0x0F0C14);
  static final Color PANEL = new Color(0x17121F);
  static final Color PANEL_LINE = new Color(0x2A2235);
  static final Color PURPLE = new Color(0x9D4EDD);
  static final Color PURPLE_DARK = new Color(0x6C36A9);
  static final Color LIGHT = new Color(0xD9C2FF);
  static final Color TEXT = new Color(0xEFEFEF);
  static final Color MUTED = new Color(0x8C849A);
  static final Color FAINT = new Color(0x5B5368);

  private static final String[] TABS = {"HOME", "MODS", "SETTINGS", "ABOUT"};
  /** Indexes into TABS. */
  private static final int TAB_HOME = 0, TAB_MODS = 1, TAB_SETTINGS = 2, TAB_ABOUT = 3;
  private static final String[] LAUNCH_OPTIONS = {"keep", "hide", "close"};
  /** The ON LAUNCH choices as the SETTINGS page's LAUNCHER box shows them (the box is narrow). */
  private static final String[] LAUNCH_SHORT = {"KEEP OPEN", "HIDE", "CLOSE"};
  /** Warnings on the SETTINGS page (RAM above 75 % of the PC's memory, ignored Java options). */
  static final Color WARN = new Color(0xF2A93B);
  /** Public source of the Vulkan renderer (AGPL-3.0-only); the About page links to it. */
  static final String VULKAN_SOURCE_URL = "https://github.com/lukalul/luka-vulkan";
  static final String VERSION = "2.0.1"; // package-visible: GameRunner reports it with launch telemetry

  /** "26.3 (beta)" for versions luka has just come out on, else the plain version. */
  static String versionName(GameVersion v) {
    return v == GameVersion.V26_3 ? v.id + " (beta)" : v.id;
  }

  private final File root;
  private final Settings settings;
  private final Accounts accounts;
  private final BufferedImage logo = load("/logo.png"), headerImage = load("/header.png"); // luka V2: one mark everywhere (the circle "L")
  private final Font regular, bold;

  private int tab;
  private int overlay; // 0 none, 1 accounts, 2 sign in, 3 what's new
  /** WHAT'S NEW: how far the notes are scrolled, and how far they can be (pixels). */
  private int notesScroll, notesMax;
  private int hover = -1;
  private volatile String status = "Ready";
  private volatile double fraction;
  private volatile boolean running;
  private volatile GameRunner activeRunner;
  private volatile String updateStatus = "Updates off";
  private volatile String syncStatus = "";
  private String loginMessage = "";
  private String deviceCode = "", deviceUrl = "";
  private volatile long copiedAt;
  private volatile boolean loginCancelled;
  private boolean draggingSlider;
  private Point dragStart;

  private final Stage stage = new Stage();
  private final JTextField nameField = new JTextField();
  /** SETTINGS > JAVA ARGUMENTS: extra Java options, saved as "javaArgs" in launcher.properties as the player types. */
  private final JTextField javaArgsField = new JTextField();
  private final JTextArea logArea = new JTextArea();
  private final JScrollPane logScroll;
  private boolean showLog;
  /** MODS: Modrinth browsing (search, results, installed mods); modBusy covers a search and an install alike. */
  private final JTextField modSearchField = new JTextField();
  private volatile java.util.List<Modrinth.Mod> modResults = java.util.Collections.emptyList();
  private volatile java.util.List<Modrinth.Installed> modInstalled = java.util.Collections.emptyList();
  private volatile java.util.Set<String> modInstalledKeys = java.util.Collections.emptySet();
  private volatile String modStatus = "";
  private volatile boolean modBusy;
  private boolean modLoaded;
  private String modVersion = "";
  private int modMode, modScroll, modMaxScroll;
  /** Log lines from other threads (the game prints thousands), added to the log box in batches by {@link #tick}. */
  private final java.util.concurrent.ConcurrentLinkedQueue<String> pendingLog = new java.util.concurrent.ConcurrentLinkedQueue<>();
  private static final int MAX_LOG_CHARS = 200_000;
  private int ticks;
  /** The fixed part of the window (header picture and gradients), painted once instead of every frame. */
  private BufferedImage background;

  /** True when the game opened this window only to pick or add an account: it closes as soon as that is done. */
  private final boolean accountMode;
  /** luka's Discord status (owned by the launcher; the game reports where the player is). */
  private final DiscordPresence discord;

  LauncherFrame(File root, boolean accountMode) {
    super("luka");
    this.root = root;
    this.accountMode = accountMode;
    final File logFile = new File(root, "launcher.log");
    LogScrub.scrubFile(logFile); // logs written before 1.6.6 could hold the game's session ID
    MicrosoftAuth.log = line -> {
      try {
        java.nio.file.Files.write(logFile.toPath(), (new java.util.Date() + "  " + LogScrub.clean(line) + System.lineSeparator()).getBytes(java.nio.charset.StandardCharsets.UTF_8),
            java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
      } catch (Exception ignored) {
        // logging is optional
      }
    };
    this.settings = new Settings(new File(root, "launcher.properties"));
    this.accounts = new Accounts(new File(root, "accounts.properties"));
    if (accounts.selected() == null) accounts.addOffline(settings.username());
    this.discord = new DiscordPresence(root, settings, accounts, line -> MicrosoftAuth.log.accept(line));
    discord.start();
    regular = font("/Roboto-Regular.ttf");
    bold = font("/Roboto-Bold.ttf");
    setUndecorated(true);
    setResizable(false);
    setBackground(new Color(0x0C0910));
    if (logo != null) setIconImage(logo);
    setDefaultCloseOperation(EXIT_ON_CLOSE);
    stage.setPreferredSize(new Dimension(W, H));
    stage.setLayout(null);
    setContentPane(stage);
    pack();
    setShape(new RoundRectangle2D.Float(0, 0, W, H, 8, 8));
    setLocationRelativeTo(null);

    nameField.setBounds(W / 2 - 141, 330, 283, 38);
    styleField(nameField);
    nameField.setVisible(false);
    stage.add(nameField);
    nameField.addActionListener(e -> offlineSignIn());

    javaArgsField.setBounds(CENTER_X + 24, CENTER_Y + 22 + 123, 432, 26);
    javaArgsField.setBackground(new Color(0x1B1524));
    javaArgsField.setForeground(Color.WHITE);
    javaArgsField.setCaretColor(LIGHT);
    javaArgsField.setFont(regular.deriveFont(12f));
    javaArgsField.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(0x3A2C52), 1), new EmptyBorder(2, 8, 2, 8)));
    javaArgsField.setToolTipText("Extra Java options for the game, separated by spaces, e.g. -XX:+UseG1GC. Memory is set with the RAM slider.");
    javaArgsField.setText(settings.javaArgsText());
    javaArgsField.setVisible(false);
    javaArgsField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
      public void insertUpdate(javax.swing.event.DocumentEvent e) { saveJavaArgs(); }
      public void removeUpdate(javax.swing.event.DocumentEvent e) { saveJavaArgs(); }
      public void changedUpdate(javax.swing.event.DocumentEvent e) { saveJavaArgs(); }
    });
    javaArgsField.addActionListener(e -> stage.requestFocusInWindow());
    stage.add(javaArgsField);

    // MODS > the Modrinth search box (a real field over the hand-painted page, like the Java arguments field)
    modSearchField.setBounds(CENTER_X + 24, CENTER_Y + 22 + 34, 470, 30);
    modSearchField.setBackground(new Color(0x1B1524));
    modSearchField.setForeground(Color.WHITE);
    modSearchField.setCaretColor(LIGHT);
    modSearchField.setFont(regular.deriveFont(13f));
    modSearchField.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(0x3A2C52), 1), new EmptyBorder(2, 10, 2, 10)));
    modSearchField.setToolTipText("Search Modrinth for mods that work with the chosen Minecraft version");
    modSearchField.setVisible(false);
    modSearchField.addActionListener(e -> searchMods());
    stage.add(modSearchField);
    refreshInstalled();

    logArea.setEditable(false);
    logArea.setBackground(new Color(0x0B0910));
    logArea.setForeground(new Color(0xBFB7CC));
    logArea.setFont(new Font("Monospaced", Font.PLAIN, 11));
    ((DefaultCaret) logArea.getCaret()).setUpdatePolicy(DefaultCaret.ALWAYS_UPDATE);
    logScroll = new JScrollPane(logArea);
    logScroll.setBorder(BorderFactory.createLineBorder(PANEL_LINE));
    logScroll.setBounds(24, 285, 744, 298);
    logScroll.setVisible(false);
    stage.add(logScroll);

    if (accountMode) overlay = 1;
    Thread hw = new Thread(LauncherFrame::loadHardware, "hardware-info");
    hw.setDaemon(true);
    hw.start();
    javax.swing.Timer repaint = new javax.swing.Timer(40, e -> tick());
    repaint.start();
    addWindowFocusListener(new java.awt.event.WindowFocusListener() {
      public void windowGainedFocus(java.awt.event.WindowEvent e) { stage.repaint(); }
      public void windowLostFocus(java.awt.event.WindowEvent e) { stage.repaint(); }
    });
    startSync(false);
    checkUpdates();
  }

  // ---- actions ----

  /** In account mode the game is waiting for the account file: quit as soon as the choice is saved. */
  private void done() {
    if (accountMode) SwingUtilities.invokeLater(() -> System.exit(0));
  }

  private void offlineSignIn() {
    String name = nameField.getText().trim().replaceAll("[^A-Za-z0-9_]", "");
    if (name.length() < 3) {
      loginMessage = "Pick a name of 3 to 16 letters, numbers or _";
      return;
    }
    accounts.addOffline(name.length() > 16 ? name.substring(0, 16) : name);
    nameField.setVisible(false);
    overlay = 0;
    loginMessage = "";
    done();
  }

  /** Opens the sign-in page with the code already in it; Desktop first, the system's own opener if that fails. */
  private void openBrowser(String address) {
    MicrosoftAuth.log.accept("opening " + address);
    try {
      Desktop.getDesktop().browse(new java.net.URI(address));
      return;
    } catch (Throwable first) {
      MicrosoftAuth.log.accept("Desktop.browse failed: " + first);
    }
    try {
      if (Platform.windows()) new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", address).start();
      else new ProcessBuilder("xdg-open", address).start();
    } catch (Throwable second) {
      MicrosoftAuth.log.accept((Platform.windows() ? "rundll32" : "xdg-open") + " failed: " + second);
    }
  }

  private void microsoftSignIn() {
    final MicrosoftAuth auth = new MicrosoftAuth(settings.msClientId(), settings.msLiveFlow());
    if (!auth.configured()) {
      loginMessage = "Microsoft sign-in is not available in this build yet. You can still play with a name.";
      return;
    }
    loginCancelled = false;
    deviceCode = "";
    loginMessage = "Contacting Microsoft";
    new Thread(
            () -> {
              try {
                MicrosoftAuth.Session session =
                    auth.signIn(
                        (code, url) -> {
                          deviceCode = code;
                          deviceUrl = url;
                          loginMessage = "Open " + url + " and enter the code";
                          try {
                            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(code), null);
                          } catch (Exception ignored) {
                            // the COPY button still works
                          }
                          openBrowser(settings.msLiveFlow() ? url + "?otc=" + code : url); // with the official app ID the page opens with the code filled in; our own Azure app is refused that shortcut
                        },
                        text -> loginMessage = text,
                        () -> loginCancelled);
                accounts.addMicrosoft(session.name, session.uuid, session.refreshToken);
                deviceCode = "";
                loginMessage = "";
                overlay = 0;
                done();
              } catch (Throwable e) {
                deviceCode = "";
                MicrosoftAuth.log.accept("sign-in failed: " + e);
                loginMessage = String.valueOf(e.getMessage());
              }
            },
            "ms-login")
        .start();
  }

  private void play() {
    if (running) return;
    final Accounts.Account account = accounts.selected();
    if (account == null) {
      overlay = 1;
      return;
    }
    settings.save();
    running = true;
    logArea.setText("");
    new Thread(
            () -> {
              try {
                prepareGame();
                GameRunner.Identity id = new GameRunner.Identity();
                id.name = account.name;
                id.uuid = account.uuid;
                if (account.microsoft()) {
                  setStatus("Signing in", 0.01);
                  MicrosoftAuth auth = new MicrosoftAuth(settings.msClientId(), settings.msLiveFlow());
                  if (!auth.configured()) throw new IOException("Microsoft sign-in is not available in this build yet");
                  MicrosoftAuth.Session session = auth.refresh(account.refreshToken, text -> setStatus(text, 0.01));
                  id.name = session.name;
                  id.uuid = session.uuid;
                  id.accessToken = session.accessToken;
                  id.userType = "msa";
                  account.name = session.name;
                  account.refreshToken = session.refreshToken;
                  accounts.save();
                }
                GameRunner runner = new GameRunner(root, settings, id, this::appendLog, this::setStatus);
                activeRunner = runner;
                final DebugSession debug = debugArmed ? new DebugSession(root) : null;
                if (debug != null) {
                  debugArmed = false;
                  runner.addJvmArg("-Dluka.debug=true");
                  runner.onStart(debug::start);
                  appendLog("Debug mode: recording to " + debug.dir());
                }
                runner.addJvmArg("-Dluka.discordState=" + discord.stateFile.getAbsolutePath());
                final String mcVersion = settings.version().id;
                runner.onStart(process -> discord.gameStarted(process, mcVersion));
                long started = System.currentTimeMillis();
                int code;
                try {
                  code = runner.play();
                } finally {
                  if (debug != null) debug.stop();
                }
                if (debug != null) SwingUtilities.invokeLater(() -> {
                  setVisible(true);
                  sendLogs(true);
                });
                if (code != 0) LogReport.lastConsole = runner.outputTail(); // for SEND LOGS (game/console.txt)
                final boolean blocked = code != 0 && windowsBlocked(runner.gameDir(), started);
                final Diagnosis.Problem early = code != 0 && !blocked ? Diagnosis.explain(runner.gameDir(), started, runner.outputTail()) : null;
                // a known cause that is not Vulkan's (memory, Java arguments, disk) is said as it is, without switching renderer
                if (code != 0 && "vulkan".equals(settings.renderer()) && System.currentTimeMillis() - started < 45000 && !gameGotGoing()
                    && (early == null || early.vulkan)) {
                  settings.set("renderer", "normal");
                  settings.save();
                  activeRunner = null;
                  final Diagnosis.Problem why = early != null ? early : new Diagnosis.Problem("Vulkan could not start on this PC",
                      "The Vulkan renderer stopped before the game window opened. Updating your graphics driver (NVIDIA, AMD or"
                          + " Intel) often fixes it; the Normal renderer works on every PC.", true);
                  SwingUtilities.invokeLater(() -> {
                    setVisible(true);
                    if (blocked) showWindowsBlocked();
                    else showProblem(why, "luka switched you to the Normal renderer. Press PLAY.");
                  });
                  if (!blocked) appendLog(why.title + ": " + why.help);
                  setStatus(blocked ? "Windows blocked the Vulkan renderer, so luka switched to Normal. Press PLAY."
                      : why.title + ", so luka switched to Normal. Press PLAY.", 0);
                  showLog = true;
                  return;
                }
                activeRunner = null;
                final String crash = debug == null && !blocked ? crashOf(runner.gameDir(), code, started) : null;
                final Diagnosis.Problem why = crash != null ? early : null;
                SwingUtilities.invokeLater(() -> {
                  setVisible(true);
                  if (blocked) showWindowsBlocked();
                  else if (why != null) {
                    if (showProblem(why, null)) sendLogs(false, crash);
                  } else if (crash != null) sendLogs(false, crash);
                });
                if (crash != null) appendLog("The game crashed (" + crash + ")");
                if (why != null) {
                  appendLog(why.title + ": " + why.help);
                  setStatus(why.title + " - see the log", 0);
                  showLog = true;
                  return;
                }
                // with Java arguments typed under SETTINGS, those are the first thing to suspect
                boolean ownArgs = !settings.javaArgsText().isEmpty();
                setStatus(code == 0 && crash == null ? "Game closed" : "Game exited (code " + code + ") - see the log"
                    + (ownArgs ? "; try clearing SETTINGS > Java arguments" : ""), 0);
                if (code != 0 && ownArgs) appendLog("The game stopped with Java arguments from SETTINGS in use: clear them if it keeps happening.");
                if (code != 0) showLog = true;
              } catch (Throwable t) {
                appendLog("ERROR: " + t);
                setStatus("Failed: " + t.getMessage(), 0);
                showLog = true;
                SwingUtilities.invokeLater(() -> setVisible(true));
              } finally {
                activeRunner = null;
                running = false;
                try { SettingsBackup.create(root); }
                catch (Exception e) { appendLog("Settings backup failed: " + e.getMessage()); }
                startSync(false);
              }
            },
            "luka-launch")
        .start();
  }

  /** The texture atlas is built after the window exists, so seeing it means Vulkan started and any later failure is something else. */
  /** What every start does first: the update check (a launcher update restarts it), then the install or the mod sync. */
  private void prepareGame() throws Exception {
    String updateUrl = settings.updateUrl();
    if (!updateUrl.isEmpty()) {
      setStatus("Checking for updates", 0.005);
      try {
        Updater.check(root, updateUrl, VERSION, new Updater.Listener() {
          public void status(String text) { updateStatus = text; }
          public void clientId(String id) { }
          public void restart() throws IOException { restartLauncher(); }
        });
      } catch (IOException offline) {
        appendLog("Update check failed: " + offline.getMessage()); // Installer.syncMods decides whether luka may still start
      }
    }
    GameVersion version = settings.version();
    Installer.retireMods(root, version);
    if ("vulkan".equals(settings.renderer()) && !vulkanDriverPresent()) {
      settings.set("renderer", "normal");
      settings.save();
      final Diagnosis.Problem why = Diagnosis.vulkanUnsupported();
      appendLog("This PC has no Vulkan driver, using the Normal renderer. " + why.help);
      SwingUtilities.invokeLater(() -> showProblem(why, "luka started the game with the Normal renderer."));
    }
    if (!Installer.isInstalled(root, version)) {
      Installer.install(root, version, this::setStatus);
    } else {
      Installer.syncMods(root, version, false, this::setStatus);
    }
  }

  /**
   * Why the game that just closed counts as crashed, or null for a normal close (2026-11-30): a crash report or a Java
   * crash file written while it ran (Minecraft writes crash-reports/ for every caught crash; the JVM writes hs_err_pid*.log
   * when it dies), or an exit code other than 0 (a normal quit, the window's close button included, exits with 0).
   */
  static String crashOf(java.io.File gameDir, int code, long started) {
    java.io.File[] reports = new java.io.File(gameDir, "crash-reports").listFiles((d, n) -> n.endsWith(".txt"));
    if (reports != null) for (java.io.File f : reports) if (f.lastModified() >= started - 2000) return "crash report " + f.getName();
    java.io.File[] java = gameDir.listFiles((d, n) -> n.startsWith("hs_err_pid") && n.endsWith(".log"));
    if (java != null) for (java.io.File f : java) if (f.lastModified() >= started - 2000) return "Java crashed, exit code " + code;
    return code != 0 ? "exit code " + code : null;
  }

  /** What Java says when Windows (Smart App Control or an admin's app control policy) refuses to load a DLL. */
  static final String WINDOWS_BLOCK = "Application Control policy has blocked";

  /**
   * True when a crash report written since the start says Windows blocked one of the game's DLLs (2026-11-30 player
   * report P3TD8W37: Smart App Control refused the Vulkan renderer's astatine.dll, which is not code-signed yet).
   */
  static boolean windowsBlocked(java.io.File gameDir, long started) {
    java.io.File[] reports = new java.io.File(gameDir, "crash-reports").listFiles((d, n) -> n.endsWith(".txt"));
    if (reports == null) return false;
    for (java.io.File f : reports) {
      if (f.lastModified() < started - 2000 || f.length() > 4_000_000) continue;
      try {
        if (new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8).contains(WINDOWS_BLOCK)) return true;
      } catch (java.io.IOException unreadable) {
        // not this one
      }
    }
    return false;
  }

  private void showWindowsBlocked() {
    javax.swing.JOptionPane.showMessageDialog(this, "<html><body style='width:360px'>"
        + "<b>Windows blocked luka's Vulkan renderer.</b><br><br>"
        + "Smart App Control (or a policy set by your school or work) only lets signed files run, and the Vulkan "
        + "renderer's file is not signed yet. luka switched you to the <b>Normal</b> renderer, so you can press PLAY and play as usual."
        + "<br><br>To use Vulkan anyway: open <b>Windows Security</b> &gt; <b>App &amp; browser control</b> &gt; "
        + "<b>Smart App Control settings</b> and turn it <b>Off</b>, then pick VULKAN again under RENDERER. "
        + "Note: on many Windows 11 PCs Smart App Control cannot be turned back on without resetting Windows. "
        + "On a school or work PC only its admin can change this.</body></html>",
        "luka - Windows blocked the renderer", javax.swing.JOptionPane.INFORMATION_MESSAGE);
  }

  /**
   * A known problem in plain words (Diagnosis). after: what luka did about it, or null. For a crash (after == null) the
   * dialog offers SEND LOGS as well; returns true when the player picked it.
   */
  private boolean showProblem(Diagnosis.Problem problem, String after) {
    String body = "<html><body style='width:360px'><b>" + html(problem.title) + ".</b><br><br>" + html(problem.help)
        + (after != null ? "<br><br>" + html(after) : "") + "</body></html>";
    if (after != null) {
      javax.swing.JOptionPane.showMessageDialog(this, body, "luka - " + problem.title, javax.swing.JOptionPane.INFORMATION_MESSAGE);
      return false;
    }
    Object[] options = {"OK", "Send logs"};
    int pick = javax.swing.JOptionPane.showOptionDialog(this, body, "luka - " + problem.title, javax.swing.JOptionPane.DEFAULT_OPTION,
        javax.swing.JOptionPane.WARNING_MESSAGE, null, options, options[0]);
    return pick == 1;
  }

  private static String html(String text) {
    return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }

  private boolean gameGotGoing() {
    try {
      java.io.File log = new java.io.File(settings.version().home(root), "game/logs/latest.log");
      return log.isFile() && new String(java.nio.file.Files.readAllBytes(log.toPath()), java.nio.charset.StandardCharsets.ISO_8859_1).contains("Created: ");
    } catch (Exception unreadable) {
      return true;
    }
  }

  private static boolean vulkanDriverPresent() {
    if (Platform.windows()) {
      String windows = System.getenv("SystemRoot");
      return windows == null || new File(windows, "System32/vulkan-1.dll").isFile();
    }
    // the Vulkan loader, where the common distributions put it; an unknown layout is not held against the player
    String[] folders = {"/usr/lib/x86_64-linux-gnu", "/usr/lib64", "/usr/lib", "/lib/x86_64-linux-gnu", "/lib64", "/run/opengl-driver/lib"};
    boolean anyFolder = false;
    for (String folder : folders) {
      File dir = new File(folder);
      if (!dir.isDirectory()) continue;
      anyFolder = true;
      if (new File(dir, "libvulkan.so.1").exists()) return true;
    }
    return !anyFolder;
  }

  /** 1.8.9, 1.7.10 or 26.3. The other versions' files stay where they are, so switching back needs no download. */
  private void chooseVersion(GameVersion value) {
    if (running || value == settings.version()) return;
    // offered by the last list seen (fetched now or saved earlier), or already installed from an earlier run
    if (!Manifests.offers(value, root) && !new File(value.home(root), "installed.json").isFile()) {
      status = "luka for Minecraft " + value.id + " is not out yet.";
      fraction = 0;
      return;
    }
    settings.set("mcVersion", value.id);
    settings.save();
    status = "Minecraft " + versionName(value) + " selected. Press PLAY to use it.";
    fraction = 0;
  }

  private void chooseRenderer(String value) {
    if (running || value.equals(settings.renderer())) return;
    if ("vulkan".equals(value) && !vulkanDriverPresent()) {
      final Diagnosis.Problem why = Diagnosis.vulkanUnsupported();
      status = why.title + ", so luka stays on Normal.";
      fraction = 0;
      appendLog(why.title + ": " + why.help);
      SwingUtilities.invokeLater(() -> showProblem(why, "luka stays on the Normal renderer."));
      return;
    }
    settings.set("renderer", value);
    settings.save();
    status = "vulkan".equals(value)
        ? "Vulkan selected. Press PLAY to use it. Vulkan source code: see About."
        : "Normal selected. Press PLAY to use it.";
    fraction = 0;
  }

  /**
   * SEND LOGS (Settings): the logs luka's team needs, zipped and sent through api.luka.wtf to luka's team on Discord
   * (LogReport). Asks first, with a box for what went wrong; afterwards shows the report id to quote.
   */
  /** SEND LOGS > "Record a debug session first": the next PLAY records GPU, CPU and FPS (DebugSession, cbui DebugRecorder). */
  private volatile boolean debugArmed;

  private void sendLogs() {
    sendLogs(false);
  }

  private void sendLogs(boolean afterDebug) {
    sendLogs(afterDebug, null);
  }

  /** crash: why the game counts as crashed (crashOf), when this is the prompt shown after a crash; null otherwise. */
  private void sendLogs(boolean afterDebug, String crash) {
    javax.swing.JTextArea note = new javax.swing.JTextArea(4, 42);
    note.setLineWrap(true);
    note.setWrapStyleWord(true);
    javax.swing.JPanel panel = new javax.swing.JPanel(new java.awt.BorderLayout(0, 8));
    panel.add(new javax.swing.JLabel("<html><body style='width:330px'>" + (crash != null
        ? "<b>Your game crashed.</b> Send the logs to luka's team so they can see what went wrong and help you? "
            + "You get a report id to quote on luka's Discord. "
        : afterDebug
        ? "The debug session is recorded. Send it now, with a few words on what went wrong. "
        : "Sends luka's team the logs they need to look into a problem. GPU usage or FPS problems: press <b>Record a debug "
            + "session first</b>, then PLAY and play until the problem shows. ")
        + "Untick what you do not want to send. No account details, passwords, game chat, IP or e-mail addresses or "
        + "your PC's user name are ever sent.</body></html>"), java.awt.BorderLayout.NORTH);
    javax.swing.JPanel boxes = new javax.swing.JPanel(new java.awt.GridLayout(0, 1));
    java.util.Map<LogReport.Part, javax.swing.JCheckBox> picks = new java.util.EnumMap<>(LogReport.Part.class);
    for (LogReport.Part part : LogReport.Part.values()) {
      javax.swing.JCheckBox box = new javax.swing.JCheckBox(part.label, true);
      picks.put(part, box);
      boxes.add(box);
    }
    javax.swing.JPanel middle = new javax.swing.JPanel(new java.awt.BorderLayout(0, 6));
    middle.add(boxes, java.awt.BorderLayout.NORTH);
    middle.add(new javax.swing.JLabel(crash != null ? "What were you doing when it crashed? (optional)" : "What went wrong? (optional)"),
        java.awt.BorderLayout.CENTER);
    panel.add(middle, java.awt.BorderLayout.CENTER);
    panel.add(new javax.swing.JScrollPane(note), java.awt.BorderLayout.SOUTH);
    Object[] choices = crash != null ? new Object[] {"SEND LOGS", "Not now"}
        : afterDebug || running ? new Object[] {"SEND", "Cancel"} : new Object[] {"SEND", "Record a debug session first", "Cancel"};
    int answer = javax.swing.JOptionPane.showOptionDialog(this, panel, crash != null ? "luka - your game crashed" : "Send logs to luka",
        javax.swing.JOptionPane.DEFAULT_OPTION,
        javax.swing.JOptionPane.PLAIN_MESSAGE, null, choices, choices[0]);
    if (answer == 1 && choices.length == 3) {
      debugArmed = true;
      setStatus("Debug mode: press PLAY, play until the problem shows, then close the game", 0);
      return;
    }
    if (answer != 0) return;
    final String text = crash != null ? "[Game crashed: " + crash + "]\n" + note.getText() : note.getText();
    final java.util.Set<LogReport.Part> parts = java.util.EnumSet.noneOf(LogReport.Part.class);
    for (java.util.Map.Entry<LogReport.Part, javax.swing.JCheckBox> e : picks.entrySet()) if (e.getValue().isSelected()) parts.add(e.getKey());
    setStatus("Sending logs...", 0);
    new Thread(() -> {
      try {
        String hw = hardware[0] + (hardware[1].isEmpty() ? "" : " | " + hardware[1]);
        LogReport report = new LogReport(root, settings, VERSION, hw);
        byte[] zip = report.build(text, parts);
        String id = LogReport.send(System.getProperty("luka.api", "https://api.luka.wtf"), GameRunner.installId(root),
            LogReport.lukaVersion(root), zip, crash != null, discord.user);
        appendLog("Logs sent as report " + id + " (" + report.included().size() + " files, " + (zip.length >> 10) + " KB)");
        setStatus("Logs sent: report " + id, 0);
        SwingUtilities.invokeLater(() -> javax.swing.JOptionPane.showMessageDialog(this,
            "Sent. Your report id is " + id + ".\nQuote it to luka's team on Discord so they know which report is yours.",
            "Send logs to luka", javax.swing.JOptionPane.INFORMATION_MESSAGE));
      } catch (Exception e) {
        String why = e.getMessage() == null ? e.toString() : e.getMessage();
        appendLog("Could not send the logs: " + why);
        setStatus("Could not send the logs: " + why, 0);
        SwingUtilities.invokeLater(() -> javax.swing.JOptionPane.showMessageDialog(this, "Could not send the logs: " + why,
            "Send logs to luka", javax.swing.JOptionPane.WARNING_MESSAGE));
      }
    }, "luka-send-logs").start();
  }

  private void repair() {
    if (running) return;
    running = true;
    logArea.setText("");
    new Thread(() -> {
      try {
        Installer.repair(root, settings.version(), this::setStatus);
      } catch (Throwable t) {
        appendLog("ERROR: " + t);
        setStatus("Repair failed: " + t.getMessage(), 0);
        showLog = true;
      } finally {
        running = false;
      }
    }, "luka-repair").start();
  }

  /** True while OPTIMIZE RESOURCE PACK works; one pack at a time. */
  private volatile boolean packBusy;

  /**
   * OPTIMIZE RESOURCE PACK (YOUR GAME panel): picks one pack from the chosen version's game/resourcepacks and writes a
   * smaller copy beside it with PackSquash (see PackSquash.java). Optional; nothing is downloaded or run before the
   * player confirms here. It does not block PLAY.
   */
  private void optimizePack() {
    final String title = "Optimize resource packs";
    if (!Platform.windows()) {
      JOptionPane.showMessageDialog(this, "Optimizing resource packs uses PackSquash, which the luka launcher can only run on Windows for now.",
          title, JOptionPane.INFORMATION_MESSAGE);
      return;
    }
    if (packBusy) {
      JOptionPane.showMessageDialog(this, "A resource pack is already being optimized. Wait for it to finish.", title, JOptionPane.INFORMATION_MESSAGE);
      return;
    }
    final File folder = new File(settings.version().home(root), "game" + File.separator + "resourcepacks");
    final List<File> packs = PackSquash.packs(folder);
    if (packs.isEmpty()) {
      Object[] choices = {"OPEN FOLDER", "OK"};
      if (JOptionPane.showOptionDialog(this, "There are no resource packs in " + folder + ".\nPut a pack (a .zip or a folder) there first.",
          title, JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, choices, choices[1]) == 0) open(folder);
      return;
    }
    String[] names = new String[packs.size()];
    for (int i = 0; i < names.length; i++) names[i] = packs.get(i).getName() + (packs.get(i).isDirectory() ? "  (folder)" : "");
    javax.swing.JComboBox<String> pick = new javax.swing.JComboBox<>(names);
    javax.swing.JPanel panel = new javax.swing.JPanel(new java.awt.BorderLayout(0, 10));
    // PackSquash's credit and licence are shown here, where it is offered (luka only runs it as a separate program)
    panel.add(new javax.swing.JLabel("<html><body style='width:360px'>"
        + "Writes a smaller copy of a resource pack, named <b>&lt;pack&gt; (optimized).zip</b>, next to it. The original pack "
        + "is not changed. Smaller packs load faster and use less memory while loading; this does not raise your FPS. "
        + "Textures are recompressed without any loss, so the pack looks the same.<br><br>"
        + "This uses <b>PackSquash " + PackSquash.VERSION + "</b> by ComunidadAylas, free software under the GNU AGPL v3 "
        + "(source: " + PackSquash.SOURCE_URL.replace("https://", "") + "). luka runs it as a separate program and does not "
        + "include its code."
        + (PackSquash.installed(root) ? "" : String.format(java.util.Locale.ROOT,
            " The first time, luka downloads it from PackSquash's GitHub release (%.1f MB, checked before use).", PackSquash.SIZE / 1048576.0))
        + "</body></html>"), java.awt.BorderLayout.NORTH);
    panel.add(pick, java.awt.BorderLayout.CENTER);
    Object[] choices = {"OPTIMIZE", "Cancel"};
    if (JOptionPane.showOptionDialog(this, panel, title, JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, choices, choices[0]) != 0) return;
    final File pack = packs.get(pick.getSelectedIndex());
    final File target = PackSquash.target(pack);
    if (target.exists() && JOptionPane.showConfirmDialog(this, target.getName() + " already exists. Replace it with a new optimized copy?",
        title, JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
    packBusy = true;
    new Thread(() -> {
      try {
        long before = PackSquash.size(pack);
        File done = PackSquash.optimize(root, pack, this::setStatus, this::appendLog);
        long after = done.length();
        String sizes = String.format(java.util.Locale.ROOT, "%.1f MB, was %.1f MB", after / 1048576.0, before / 1048576.0);
        appendLog("Optimized " + pack.getName() + " -> " + done.getName() + " (" + sizes + ")");
        setStatus("Optimized " + pack.getName() + " (" + sizes + ")", 0);
        SwingUtilities.invokeLater(() -> {
          Object[] buttons = {"OPEN FOLDER", "OK"};
          if (JOptionPane.showOptionDialog(this, "Saved as " + done.getName() + " (" + sizes + ").\n"
              + "Choose it in the game under Options > Resource Packs. The original pack is unchanged.",
              title, JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, buttons, buttons[1]) == 0) open(folder);
        });
      } catch (Throwable t) {
        String raw = t.getMessage() == null ? t.toString() : t.getMessage();
        // Smart App Control (or a school/work policy) refuses unsigned programs; PackSquash's is not signed
        // (2026-12-01: checked, the official build carries no signature). Java only says "CreateProcess error=4551".
        boolean blocked = raw.contains(WINDOWS_BLOCK) || raw.contains("error=4551") || raw.contains("error=1260");
        String why = blocked
            ? "Windows did not let PackSquash run. Smart App Control (or a policy set by your school or work) only lets "
                + "signed programs run, and PackSquash's program is not signed by its makers."
            : raw;
        appendLog("Could not optimize " + pack.getName() + ": " + raw);
        setStatus("Could not optimize " + pack.getName(), 0);
        SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(this, "Could not optimize " + pack.getName() + ":\n" + why
            + "\n\nThe original pack is unchanged. SHOW GAME LOG (Settings) has PackSquash's full output.",
            title, JOptionPane.WARNING_MESSAGE));
      } finally {
        packBusy = false;
      }
    }, "luka-packsquash").start();
  }

  // ---- MODS (Modrinth) ----

  /** Fetches the list for the chosen version in the background; an empty box shows the most downloaded mods, as Prism does. */
  private void searchMods() {
    if (modBusy) return;
    final String query = modSearchField.getText().trim(), version = settings.version().id;
    modBusy = true;
    modStatus = "Searching Modrinth...";
    new Thread(() -> {
      try {
        modResults = Modrinth.search(query, version);
        modVersion = version;
        modStatus = modResults.isEmpty() ? "Nothing found for Minecraft " + version + "; try another search." : "";
      } catch (Throwable t) {
        modResults = java.util.Collections.emptyList();
        modStatus = "Could not reach Modrinth: " + t.getMessage();
      } finally {
        modLoaded = true;
        modBusy = false;
      }
    }, "luka-modrinth-search").start();
  }

  /** Downloads the mod and the dependencies it needs, then marks it installed. */
  private void installMod(Modrinth.Mod mod) {
    if (modBusy) return;
    if (gameRunning()) {
      modStatus = "Close the game first: it keeps the mods folder open.";
      return;
    }
    modBusy = true;
    final GameVersion version = settings.version();
    new Thread(() -> {
      try {
        Modrinth.install(version.home(root), mod, version.id, text -> modStatus = text);
        modStatus = mod.title + " installed. It loads the next time you press PLAY.";
      } catch (Throwable t) {
        modStatus = "Could not install " + mod.title + ": " + (t.getMessage() == null ? t.toString() : t.getMessage());
      } finally {
        modBusy = false;
        refreshInstalled();
      }
    }, "luka-modrinth-install").start();
  }

  private void removeMod(Modrinth.Installed mod) {
    if (gameRunning()) {
      modStatus = "Close the game first: it keeps the mods folder open.";
      return;
    }
    try {
      Modrinth.remove(settings.version().home(root), mod);
      modStatus = mod.title + " removed.";
    } catch (Exception e) {
      modStatus = "Could not remove " + mod.title + ": " + e.getMessage();
    }
    refreshInstalled();
  }

  /** A search result that is installed is removed by file name, so this finds the entry the installed list keeps. */
  private void removeMod(Modrinth.Mod mod) {
    for (Modrinth.Installed installed : modInstalled) {
      if (installed.projectId.equals(mod.id) || installed.slug.equals(mod.slug)) {
        removeMod(installed);
        return;
      }
    }
  }

  /** Reads the launcher's own record of Modrinth mods and which of their jars are still in the mods folder. */
  private void refreshInstalled() {
    java.util.List<Modrinth.Installed> mods = Modrinth.installed(settings.version().home(root));
    java.util.Set<String> keys = new java.util.HashSet<>();
    for (Modrinth.Installed mod : mods) {
      keys.add(mod.projectId);
      keys.add(mod.slug);
    }
    modInstalled = mods;
    modInstalledKeys = keys;
  }

  private boolean gameRunning() {
    GameRunner runner = activeRunner;
    return runner != null && runner.isGameRunning();
  }

  private void backUpNow() {
    new Thread(() -> {
      try { syncStatus = "Backed up to " + SettingsBackup.create(root).getName(); }
      catch (Exception e) { syncStatus = "Backup failed: " + e.getMessage(); }
    }, "settings-backup").start();
  }

  private void restoreBackup() {
    if (running) { syncStatus = "Close the game before restoring"; return; }
    List<File> backups = SettingsBackup.list(root);
    if (backups.isEmpty()) { syncStatus = "No backups found"; return; }
    Object choice = JOptionPane.showInputDialog(this, "Choose a backup to restore", "Restore settings",
        JOptionPane.PLAIN_MESSAGE, null, backups.toArray(), backups.get(0));
    if (!(choice instanceof File)) return;
    if (JOptionPane.showConfirmDialog(this, "Restore " + ((File) choice).getName() + "? A safety backup will be made first.",
        "Restore settings", JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) return;
    new Thread(() -> {
      try { SettingsBackup.create(root); SettingsBackup.restore(root, (File) choice); syncStatus = "Settings restored"; }
      catch (Exception e) { syncStatus = "Restore failed: " + e.getMessage(); }
    }, "settings-restore").start();
  }

  private void chooseSyncFolder() {
    if (running) { syncStatus = "Close the game before changing sync"; return; }
    JFileChooser chooser = new JFileChooser(settings.syncFolder().isEmpty() ? root.getParentFile() : new File(settings.syncFolder()));
    chooser.setDialogTitle("Choose sync folder");
    chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
    if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
      settings.set("syncFolder", chooser.getSelectedFile().getAbsolutePath());
      settings.save();
      startSync(true);
    }
  }

  private void startSync(boolean manual) {
    final String folder = settings.syncFolder();
    if (folder.isEmpty()) { if (manual) syncStatus = "Choose a sync folder first"; return; }
    GameRunner game = activeRunner;
    if (running || (game != null && game.isGameRunning())) { if (manual) syncStatus = "Sync waits until the game closes"; return; }
    new Thread(() -> {
      GameRunner current = activeRunner;
      if (running || (current != null && current.isGameRunning())) return;
      try {
        syncStatus = SettingsSync.sync(root, new File(folder), () -> {
          GameRunner launched = activeRunner;
          return !running && (launched == null || !launched.isGameRunning());
        }).toString();
      } catch (java.io.InterruptedIOException stopped) {
        syncStatus = "Sync stopped while game is running";
      } catch (Exception e) { syncStatus = "Sync failed: " + e.getMessage(); }
    }, "settings-sync").start();
  }

  /** Starts the freshly downloaded launcher and closes this one. The game is left alone if it is running. */
  private void restartLauncher() throws IOException {
    GameRunner game = activeRunner;
    if (game != null && game.isGameRunning()) return;
    String app = System.getProperty("luka.app");
    File dist = app == null ? root.getParentFile() : new File(app);
    List<String> command = new ArrayList<>();
    command.add(Platform.javaw(new File(System.getProperty("java.home"))).getPath());
    command.add("-Dluka.updated=1");
    command.add("-Dsun.java2d.d3d=false");
    command.add("-Dluka.home=" + root.getAbsolutePath());
    if (app != null) command.add("-Dluka.app=" + app);
    String manifest = System.getProperty("luka.manifest");
    if (manifest != null) command.add("-Dluka.manifest=" + manifest);
    command.add("-cp");
    command.add(new File(dist, "luka-boot.jar").getPath());
    command.add("dev.luka.launcher.Boot");
    new ProcessBuilder(command).directory(dist).start();
    System.exit(0);
  }

  private void checkUpdates() {
    final String url = settings.updateUrl();
    if (url.isEmpty()) { updateStatus = "Updates off"; return; }
    new Thread(() -> {
      try {
        Updater.check(root, url, VERSION, new Updater.Listener() {
          public void status(String text) { updateStatus = text; }
          public void clientId(String id) {
            if (settings.msClientId().isEmpty()) { settings.set("msClientId", id); settings.save(); }
          }
          public void restart() throws IOException { restartLauncher(); }
        });
        SwingUtilities.invokeLater(this::showNewRelease);
        if (!accountMode) moveToNextLauncher();
      } catch (Exception e) {
        updateStatus = "Update failed: " + e.getMessage();
        appendLog("Update failed: " + e);
      }
    }, "launcher-update").start();
  }

  /**
   * The move to luka's new launcher when the update list offers it (NextLauncher): download and check it quietly, then a
   * one-time notice, the silent install, the new launcher opens and this one closes. Never while a game runs or Play is
   * getting ready; on any failure this launcher simply stays (next try a day later).
   */
  private void moveToNextLauncher() {
    java.util.Map<String, String> entry = NextLauncher.due(root, Updater.lastList());
    if (entry == null) return;
    javax.swing.JDialog notice = null;
    try {
      File installer = NextLauncher.download(root, entry);
      if (running || activeRunner != null) return; // Play started meanwhile: next start
      final javax.swing.JDialog[] shown = new javax.swing.JDialog[1];
      SwingUtilities.invokeAndWait(() -> {
        javax.swing.JOptionPane pane = new javax.swing.JOptionPane("<html><body style='width:340px'>luka has a new launcher. It installs now "
            + "and opens in a few seconds with your accounts, settings and game files. This window then closes.<br><br>"
            + "If anything goes wrong, this launcher stays as it is.</body></html>", javax.swing.JOptionPane.INFORMATION_MESSAGE,
            javax.swing.JOptionPane.DEFAULT_OPTION, null, new Object[0]);
        shown[0] = pane.createDialog(this, "luka - new launcher");
        shown[0].setModal(false);
        shown[0].setVisible(true);
      });
      notice = shown[0];
      updateStatus = "Installing the new launcher";
      appendLog("Moving to the new launcher " + entry.get("version"));
      File exe = NextLauncher.install(root, installer, entry);
      appendLog("New launcher started: " + exe);
      System.exit(0);
    } catch (Exception e) {
      NextLauncher.failed(root, String.valueOf(e.getMessage()));
      appendLog("Could not move to the new launcher (this one stays): " + e);
      updateStatus = "Up to date";
      final javax.swing.JDialog close = notice;
      if (close != null) SwingUtilities.invokeLater(close::dispose);
    }
  }

  /** Shows the release notes once after an update. A brand new install has nothing to compare, so it just remembers the version. */
  private void showNewRelease() {
    List<List<String>> releases = Manifests.changelog();
    if (releases.isEmpty()) return;
    String newest = releases.get(0).get(0), seen = settings.seenChangelog();
    if (newest.equals(seen)) return;
    settings.set("seenChangelog", newest);
    settings.save();
    if (!seen.isEmpty() && overlay == 0) { notesScroll = 0; overlay = 3; }
  }

  private void appendLog(String line) {
    pendingLog.add(line);
  }

  /**
   * Every 40 ms on the Swing thread. Status and progress change on other threads, so the window
   * redraws on this clock, but only when someone can look at it: never while hidden or minimised, never while the game
   * runs and another window (the game) has focus, and 4 times a second when unfocused otherwise. Redrawing the whole
   * window 25 times a second while the game ran cost players hundreds of frames per second.
   */
  private void tick() {
    ticks++;
    if (!pendingLog.isEmpty() && (showLog || ticks % 25 == 0)) flushLog();
    if (!isShowing() || (getExtendedState() & JFrame.ICONIFIED) != 0) return;
    if (!isActive()) {
      GameRunner game = activeRunner;
      if (game != null && game.isGameRunning()) return;
      if (ticks % 6 != 0) return;
    }
    stage.repaint();
  }

  private void flushLog() {
    StringBuilder text = new StringBuilder();
    for (String line; (line = pendingLog.poll()) != null; ) text.append(line).append('\n');
    logArea.append(text.toString());
    javax.swing.text.Document doc = logArea.getDocument();
    int extra = doc.getLength() - MAX_LOG_CHARS;
    if (extra > 0) {
      try {
        int cut = logArea.getText(extra, Math.min(4096, doc.getLength() - extra)).indexOf('\n');
        doc.remove(0, extra + Math.max(cut + 1, 0));
      } catch (javax.swing.text.BadLocationException ignored) {
        // the length was just read on this thread; cannot happen
      }
    }
  }

  private void setStatus(String text, double f) {
    status = text;
    fraction = f;
    if ("Playing".equals(text)) {
      String mode = settings.onLaunch();
      if ("close".equals(mode)) {
        System.exit(0);
      } else if ("hide".equals(mode)) {
        SwingUtilities.invokeLater(() -> setVisible(false));
      }
    }
  }

  // ---- layout constants (window pixels) ----

  private static final int CENTER_X = 24, CENTER_Y = 222, CENTER_W = 744, CENTER_H = 361;
  /** The right-hand column: the version/renderer panel above, YOUR GAME below; it ends 24 px from the window edge. */
  private static final int SIDE_X = 792, SIDE_W = W - 24 - SIDE_X;
  /** PLAY, centred over the page panel below it. */
  private static final int LAUNCH_X = CENTER_X + (CENTER_W - 378) / 2, LAUNCH_Y = 104, LAUNCH_W = 378, LAUNCH_H = 66;

  /** HOME / SETTINGS / ABOUT, centred across the window (2026-12-02, players: the tab bar was not centred). */
  private int[] tabBounds(int i, FontMetrics fm) {
    int total = 0;
    for (int k = 0; k < TABS.length; k++) total += fm.stringWidth(TABS[k]) + (k > 0 ? 24 : 0);
    int x = (W - total) / 2;
    for (int k = 0; k < i; k++) x += 24 + fm.stringWidth(TABS[k]);
    return new int[] {x, 22, fm.stringWidth(TABS[i]), 48};
  }

  // ---- painting and input ----

  private final class Stage extends JPanel {
    private final List<int[]> hits = new ArrayList<>(); // x, y, w, h, id
    private final List<Runnable> actions = new ArrayList<>();

    Stage() {
      setOpaque(false);
      MouseAdapter mouse =
          new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
              int id = hit(e.getX(), e.getY());
              if (id != hover) {
                hover = id;
                setCursor(Cursor.getPredefinedCursor(id >= 0 ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                repaint(); // the clock redraws an unfocused window rarely; hover should still show at once
              }
            }

            @Override
            public void mousePressed(MouseEvent e) {
              dragStart = null; // the window stays where it opens (centred); it used to drag from the top bar
              if (tab == TAB_SETTINGS && overlay == 0 && !showLog && onSlider(e.getX(), e.getY())) {
                draggingSlider = true;
                setRam(e.getX());
              }
            }

            @Override
            public void mouseDragged(MouseEvent e) {
              if (draggingSlider) setRam(e.getX());
              // no window dragging
            }

            @Override
            public void mouseReleased(MouseEvent e) {
              if (draggingSlider) {
                draggingSlider = false;
                settings.save();
                return;
              }
              dragStart = null;
            }

            @Override
            public void mouseClicked(MouseEvent e) {
              int id = hit(e.getX(), e.getY());
              if (id >= 0 && id < actions.size()) actions.get(id).run();
            }
          };
      addMouseListener(mouse);
      addMouseMotionListener(mouse);
      // WHAT'S NEW scrolls (1.9.0 has more notes than fit)
      addMouseWheelListener(e -> {
        if (overlay == 3) {
          notesScroll = Math.max(0, Math.min(notesMax, notesScroll + e.getWheelRotation() * 40));
          repaint();
        } else if (overlay == 0 && tab == TAB_MODS && !showLog) {
          modScroll = Math.max(0, Math.min(modMaxScroll, modScroll + e.getWheelRotation() * 56));
          repaint();
        }
      });
    }

    private int hit(int x, int y) {
      for (int i = hits.size() - 1; i >= 0; i--) {
        int[] h = hits.get(i);
        if (x >= h[0] && y >= h[1] && x < h[0] + h[2] && y < h[1] + h[3]) return h[4];
      }
      return -1;
    }

    /** Registers a clickable rectangle for this frame. */
    private int area(int x, int y, int w, int h, Runnable action) {
      int id = actions.size();
      actions.add(action);
      hits.add(new int[] {x, y, w, h, id});
      return id;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
      hits.clear();
      actions.clear();
      Graphics2D g = (Graphics2D) graphics.create();
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
      g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
      drawBackground(g);
      drawHeader(g);
      drawLaunch(g);
      drawRenderer(g);
      if (!showLog) drawPage(g);
      logScroll.setVisible(showLog && overlay == 0);
      drawSide(g);
      drawFooter(g);
      if (overlay != 0) drawOverlay(g);
      nameField.setVisible(overlay == 2);
      javaArgsField.setVisible(tab == TAB_SETTINGS && overlay == 0 && !showLog);
      modSearchField.setVisible(tab == TAB_MODS && overlay == 0 && !showLog && modMode == 0);
      g.dispose();
    }

    private void drawBackground(Graphics2D target) {
      // at the screen's own scale (Windows display scaling), so the cached picture stays as sharp as before
      double sx = target.getTransform().getScaleX(), sy = target.getTransform().getScaleY();
      int pw = (int) Math.ceil(W * sx), ph = (int) Math.ceil(H * sy);
      if (background == null || background.getWidth() != pw || background.getHeight() != ph) {
        background = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = background.createGraphics();
        g.setRenderingHints(target.getRenderingHints());
        g.scale(sx, sy);
        paintBackground(g);
        g.dispose();
      }
      target.drawImage(background, 0, 0, W, H, null);
    }

    private void paintBackground(Graphics2D g) {
      g.setColor(BG);
      g.fillRect(0, 0, W, H);
      if (headerImage != null) {
        g.drawImage(headerImage, 0, -330, W, W, null);
      }
      g.setPaint(new GradientPaint(0, 0, new Color(15, 12, 20, 70), 0, 330, new Color(15, 12, 20, 255)));
      g.fillRect(0, 0, W, 330);
      g.setColor(BG);
      g.fillRect(0, 330, W, H - 330);
      g.setPaint(new java.awt.RadialGradientPaint(new java.awt.Point(W - 160, H + 40), 620f, new float[] {0f, 1f},
          new Color[] {new Color(0x9D, 0x4E, 0xDD, 46), new Color(0x9D, 0x4E, 0xDD, 0)}));
      g.fillRect(0, 0, W, H);
    }

    private void drawHeader(Graphics2D g) {
      // the logo sits on the tab row: its centre lines up with the tabs and their underline (2026-12-02, owner)
      int logoY = 28;
      if (logo != null) g.drawImage(logo, 24, logoY, 48, 48, null);
      g.setFont(bold.deriveFont(15f));
      FontMetrics fm = g.getFontMetrics();
      for (int i = 0; i < TABS.length; i++) {
        int[] b = tabBounds(i, fm);
        final int tabIndex = i;
        int id = area(b[0] - 12, b[1], b[2] + 24, b[3], () -> {
          tab = tabIndex;
          overlay = 0;
          showLog = false;
        });
        float alpha = tab == i ? 0.95f : id == hover ? 0.9f : 0.5f;
        g.setColor(new Color(1f, 1f, 1f, alpha));
        g.drawString(TABS[i], b[0], 22 + 30);
        if (tab == i) {
          g.setColor(PURPLE);
          g.fillRoundRect(b[0], 22 + 40, b[2], 3, 3, 3);
        }
      }
      // close, minimize, account
      int closeX = W - 24 - 42, minX = closeX - 8 - 42;
      iconButton(g, closeX, 25, 42, true, () -> System.exit(0));
      iconButton(g, minX, 25, 42, false, () -> setState(JFrame.ICONIFIED));
      Accounts.Account account = accounts.selected();
      String name = account == null ? "Sign in" : account.name;
      g.setFont(regular.deriveFont(18f));
      FontMetrics f2 = g.getFontMetrics();
      int w = 24 + 8 + f2.stringWidth(name) + 24;
      int x = minX - 12 - w;
      int id = area(x, 25, w, 42, () -> overlay = 1);
      g.setColor(new Color(1f, 1f, 1f, id == hover ? 0.10f : 0.03f));
      g.fillRoundRect(x, 25, w, 42, 10, 10);
      g.setColor(new Color(1f, 1f, 1f, 0.08f));
      g.drawRoundRect(x, 25, w, 42, 10, 10);
      avatar(g, x + 12, 25 + 9, 24, account == null ? "?" : account.name.substring(0, 1).toUpperCase());
      g.setColor(TEXT);
      g.drawString(name, x + 12 + 24 + 8, 25 + 28);
    }

    private void iconButton(Graphics2D g, int x, int y, int size, boolean close, Runnable action) {
      int id = area(x, y, size, size, action);
      g.setColor(new Color(1f, 1f, 1f, id == hover ? 0.10f : 0.03f));
      g.fillRoundRect(x, y, size, size, 10, 10);
      g.setColor(new Color(1f, 1f, 1f, 0.08f));
      g.drawRoundRect(x, y, size, size, 10, 10);
      g.setColor(new Color(1f, 1f, 1f, 0.55f));
      g.setStroke(new java.awt.BasicStroke(2f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
      int cx = x + size / 2, cy = y + size / 2;
      if (close) {
        g.drawLine(cx - 6, cy - 6, cx + 6, cy + 6);
        g.drawLine(cx - 6, cy + 6, cx + 6, cy - 6);
      } else {
        g.drawLine(cx - 6, cy + 4, cx + 6, cy + 4);
      }
      g.setStroke(new java.awt.BasicStroke(1f));
    }

    private void avatar(Graphics2D g, int x, int y, int size, String letter) {
      g.setPaint(new GradientPaint(x, y, PURPLE, x, y + size, PURPLE_DARK));
      g.fillOval(x, y, size, size);
      g.setColor(Color.WHITE);
      g.setFont(bold.deriveFont(size * 0.55f));
      FontMetrics fm = g.getFontMetrics();
      g.drawString(letter, x + (size - fm.stringWidth(letter)) / 2, y + size / 2 + fm.getAscent() / 2 - 1);
    }

    private void drawLaunch(Graphics2D g) {
      int x = LAUNCH_X, y = LAUNCH_Y, w = LAUNCH_W, h = LAUNCH_H;
      int id = area(x, y, w, h, LauncherFrame.this::play);
      boolean over = id == hover && !running;
      // glow: stacked translucent rounded rects stand in for the blur
      Color glow = running ? new Color(0xAAAAAA) : PURPLE;
      for (int i = 6; i >= 1; i--) {
        g.setColor(new Color(glow.getRed(), glow.getGreen(), glow.getBlue(), over ? 12 : 7));
        g.fillRoundRect(x - i * 2, y - i + 3, w + i * 4, h + i * 2, 20 + i * 2, 20 + i * 2);
      }
      Color top = running ? new Color(0x3A3346) : over ? new Color(0xB574F0) : new Color(0xA45BE6);
      Color bottom = running ? new Color(0x25202E) : over ? new Color(0x7E3BC4) : new Color(0x6C36A9);
      g.setPaint(new GradientPaint(x, y, top, x, y + h, bottom));
      g.fillRoundRect(x, y, w, h, 16, 16);
      g.setColor(new Color(255, 255, 255, over ? 90 : 55));
      g.drawRoundRect(x, y, w - 1, h - 1, 16, 16);
      boolean inGame = activeRunner != null && activeRunner.isGameRunning();
      String title = !running ? "PLAY" : inGame ? "PLAYING" : "GETTING READY";
      g.setFont(bold.deriveFont(25f));
      FontMetrics fm = g.getFontMetrics();
      int tx = x + (w - fm.stringWidth(title)) / 2;
      g.setColor(new Color(0, 0, 0, 70));
      g.drawString(title, tx, y + 35 + 2);
      g.setColor(Color.WHITE);
      g.drawString(title, tx, y + 35);
      g.setFont(regular.deriveFont(12f));
      fm = g.getFontMetrics();
      String sub = "Minecraft " + versionName(settings.version()) + "  -  " + ("vulkan".equals(settings.renderer()) ? "Vulkan" : "Normal");
      g.setColor(new Color(255, 255, 255, 170));
      g.drawString(sub, x + (w - fm.stringWidth(sub)) / 2, y + 54);
      // progress
      if (running || fraction > 0) {
        g.setFont(bold.deriveFont(11f));
        g.setColor(new Color(0xD4D4D4));
        g.drawString(status, x, y + h + 21);
        String percent = Math.round(fraction * 100) + "%";
        g.drawString(percent, x + w - g.getFontMetrics().stringWidth(percent), y + h + 21);
        g.setColor(new Color(0x2B2338));
        g.fillRoundRect(x, y + h + 28, w, 8, 8, 8);
        g.setPaint(new GradientPaint(x, 0, PURPLE, x + w, 0, new Color(0xB57BFF)));
        g.fillRoundRect(x, y + h + 28, Math.max(8, (int) (w * fraction)), 8, 8, 8);
      } else {
        g.setFont(regular.deriveFont(12f));
        g.setColor(FAINT);
        g.drawString(status, x, y + h + 21);
      }
    }

    /** Version and renderer: Normal or Vulkan. Only what the chosen ones need is downloaded, the next time Play is pressed. */
    private void drawRenderer(Graphics2D g) {
      int x = SIDE_X, y = LAUNCH_Y, w = SIDE_W, h = LAUNCH_H;
      panel(g, x, y, w, h);
      // three version buttons and two renderer buttons share the row: the version side gets the larger part
      int inner = w - 32 - 16, verW = (inner * 9 / 16 - 12) / 3, half = verW * 3 + 12, rendW = (inner - half - 6) / 2;
      int segY = y + 28, segH = 30;
      int left = x + 16, right = left + half + 16;
      g.setFont(bold.deriveFont(11f));
      g.setColor(MUTED);
      g.drawString("VERSION", left, y + 19);
      g.drawString("RENDERER", right, y + 19);
      GameVersion version = settings.version();
      boolean vulkan = "vulkan".equals(settings.renderer());
      if (GameVersion.offer1211()) {
        segmentButton(g, left, segY, verW, segH, "1.8.9", version == GameVersion.V1_8_9, () -> chooseVersion(GameVersion.V1_8_9));
        segmentButton(g, left + verW + 6, segY, verW, segH, "1.7.10", version == GameVersion.V1_7_10, () -> chooseVersion(GameVersion.V1_7_10));
        segmentButton(g, left + 2 * (verW + 6), segY, verW, segH, "1.21.11", version == GameVersion.V1_21_11, () -> chooseVersion(GameVersion.V1_21_11));
      } else if (GameVersion.OFFER_26_3) {
        segmentButton(g, left, segY, verW, segH, "1.8.9", version == GameVersion.V1_8_9, () -> chooseVersion(GameVersion.V1_8_9));
        segmentButton(g, left + verW + 6, segY, verW, segH, "1.7.10", version == GameVersion.V1_7_10, () -> chooseVersion(GameVersion.V1_7_10));
        segmentButton(g, left + 2 * (verW + 6), segY, verW, segH, "26.3", version == GameVersion.V26_3, () -> chooseVersion(GameVersion.V26_3));
        betaBadge(g, left + 2 * (verW + 6) + verW, segY);
      } else {
        // two versions share the same width
        int w2 = (half - 6) / 2;
        segmentButton(g, left, segY, w2, segH, "1.8.9", version == GameVersion.V1_8_9, () -> chooseVersion(GameVersion.V1_8_9));
        segmentButton(g, left + w2 + 6, segY, w2, segH, "1.7.10", version == GameVersion.V1_7_10, () -> chooseVersion(GameVersion.V1_7_10));
      }
      segmentButton(g, right, segY, rendW, segH, "NORMAL", !vulkan, () -> chooseRenderer("normal"));
      segmentButton(g, right + rendW + 6, segY, rendW, segH, "VULKAN", vulkan, () -> chooseRenderer("vulkan"));
    }

    private void segmentButton(Graphics2D g, int x, int y, int w, int h, String label, boolean on, Runnable action) {
      int id = area(x, y, w, h, action);
      if (on) {
        g.setPaint(new GradientPaint(x, y, new Color(0xA45BE6), x, y + h, new Color(0x6C36A9)));
      } else {
        g.setColor(id == hover && !running ? new Color(0x2C2240) : new Color(0x201A2C));
      }
      g.fillRoundRect(x, y, w, h, 10, 10);
      g.setColor(on ? new Color(255, 255, 255, 60) : PANEL_LINE);
      g.drawRoundRect(x, y, w, h, 10, 10);
      g.setFont(bold.deriveFont(13f));
      g.setColor(on ? Color.WHITE : new Color(0xA79FB5));
      g.drawString(label, x + (w - g.getFontMetrics().stringWidth(label)) / 2, y + h / 2 + 5);
    }

    /** A small BETA tag over the top-right corner of a button whose right edge is at x. */
    private void betaBadge(Graphics2D g, int right, int top) {
      g.setFont(bold.deriveFont(8.5f));
      String text = "BETA";
      int tw = g.getFontMetrics().stringWidth(text), bw = tw + 8, bh = 12, bx = right - bw + 4, by = top - 7;
      g.setColor(new Color(0xF2A93B));
      g.fillRoundRect(bx, by, bw, bh, 6, 6);
      g.setColor(new Color(0x1A1422));
      g.drawString(text, bx + 4, by + 9);
    }

    private void panel(Graphics2D g, int x, int y, int w, int h) {
      g.setColor(new Color(PANEL.getRed(), PANEL.getGreen(), PANEL.getBlue(), 225));
      g.fillRoundRect(x, y, w, h, 14, 14);
      g.setColor(PANEL_LINE);
      g.drawRoundRect(x, y, w, h, 14, 14);
    }

    private void header(Graphics2D g, int x, int y, String text) {
      g.setColor(new Color(1f, 1f, 1f, 0.25f));
      g.fillRoundRect(x, y + 3, 14, 14, 4, 4);
      g.setFont(bold.deriveFont(13f));
      g.setColor(new Color(0xE9DDFB));
      g.drawString(text, x + 24, y + 15);
    }

    private void drawPage(Graphics2D g) {
      panel(g, CENTER_X, CENTER_Y, CENTER_W, CENTER_H);
      if (tab == TAB_HOME) drawHome(g);
      else if (tab == TAB_MODS) drawMods(g);
      else if (tab == TAB_SETTINGS) drawSettings(g);
      else drawAbout(g);
    }

    private int wrapped(Graphics2D g, String text, int x, int y, int width, int lineHeight) {
      FontMetrics fm = g.getFontMetrics();
      // tighter paragraphs (2026-12-02, players: "divide the line height by 2"): half the gap above the font size, never
      // so tight that a line's descenders touch the next line
      float size = g.getFont().getSize2D();
      lineHeight = Math.max(Math.round(size * 1.15f), Math.round(size + (lineHeight - size) / 2f));
      StringBuilder line = new StringBuilder();
      for (String word : text.split(" ")) {
        String next = line.length() == 0 ? word : line + " " + word;
        if (fm.stringWidth(next) > width && line.length() > 0) {
          g.drawString(line.toString(), x, y);
          y += lineHeight;
          line = new StringBuilder(word);
        } else line = new StringBuilder(next);
      }
      if (line.length() > 0) g.drawString(line.toString(), x, y);
      return y + lineHeight;
    }

    private void drawHome(Graphics2D g) {
      int x = CENTER_X + 24, y = CENTER_Y + 28;
      g.setFont(bold.deriveFont(22f));
      g.setColor(Color.WHITE);
      g.drawString("Welcome to luka", x, y + 14);
      avatar(g, x, y + 30, 30, "l");
      g.setFont(bold.deriveFont(12f));
      g.setColor(LIGHT);
      g.drawString("luka", x + 40, y + 43);
      g.setFont(regular.deriveFont(11f));
      g.setColor(MUTED);
      g.drawString("Minecraft " + versionName(settings.version()) + "  -  client " + clientVersion(), x + 40, y + 57);
      g.setColor(PANEL_LINE);
      g.fillRect(x, y + 72, CENTER_W - 48, 1);
      g.setFont(regular.deriveFont(13f));
      g.setColor(new Color(0xB9B0C6));
      wrapped(
          g,
          "luka is a 1.8.9 client built for HCF: cooldown timers, potion and armour status, a clean HUD editor, motion blur, "
              + "custom sky packs and a long list of performance options. Press PLAY to start it and join a server from the game's "
              + "multiplayer list, and tune memory under SETTINGS. In game, press Right Shift for the luka menu.",
          x, y + 100, CENTER_W - 48, 22);
    }

    private void drawSettings(Graphics2D g) {
      int x = CENTER_X + 24, y = CENTER_Y + 22;
      header(g, x, y, "SETTINGS");
      // ---- left column: how the game starts (memory, Java options, Nvidia), tools, backup and sync ----
      g.setFont(bold.deriveFont(12f));
      g.setColor(MUTED);
      g.drawString("RAM ALLOCATION", x, y + 52);
      int sx = x, sy = y + 70, sw = 360;
      g.setColor(new Color(0x2B2338));
      g.fillRoundRect(sx, sy, sw, 6, 6, 6);
      float p = Math.max(0f, Math.min(1f, (settings.ramMb() - 1024) / 7168f)); // a hand-edited ramMb above 8 GB stays on the track
      g.setPaint(new GradientPaint(sx, 0, PURPLE, sx + sw, 0, new Color(0xB57BFF)));
      g.fillRoundRect(sx, sy, (int) (sw * p), 6, 6, 6);
      g.setColor(Color.WHITE);
      g.fillOval(sx + (int) (sw * p) - 8, sy - 5, 16, 16);
      g.setFont(regular.deriveFont(14f));
      g.setColor(new Color(1f, 1f, 1f, 0.6f));
      g.drawString(String.format("%.1f GB", settings.ramMb() / 1024.0), sx + sw + 18, sy + 8);
      String ramWarning = ramWarning(settings.ramMb());
      if (!ramWarning.isEmpty()) {
        g.setFont(regular.deriveFont(10.5f));
        g.setColor(WARN);
        g.drawString(ellipsize(g, ramWarning, 432), x, y + 94);
      }

      g.setFont(bold.deriveFont(12f));
      g.setColor(MUTED);
      g.drawString("JAVA ARGUMENTS", x, y + 116);
      // the text box itself is javaArgsField (a real field over the page, at y + 123, see placeJavaArgsField)
      String argsWarning = Settings.javaArgsWarning(settings.javaArgsText());
      g.setFont(regular.deriveFont(10f));
      g.setColor(argsWarning.isEmpty() ? FAINT : WARN);
      g.drawString(ellipsize(g, argsWarning.isEmpty() ? "Extra Java options, added at the next Play. Memory is set with the slider above." : argsWarning, 432),
          x, y + 162);

      final boolean nvOn = settings.nvOptimize();
      area(x, y + 170, 432, 34, () -> {
        settings.set("nvOptimize", String.valueOf(!nvOn));
        settings.save();
      });
      g.setColor(nvOn ? PURPLE : new Color(0x241B33));
      g.fillRoundRect(x, y + 174, 16, 16, 5, 5);
      if (nvOn) {
        g.setColor(Color.WHITE);
        g.fillRoundRect(x + 5, y + 179, 6, 6, 3, 3);
      }
      g.setFont(bold.deriveFont(10f));
      g.setColor(new Color(0xCFC6DB));
      g.drawString("OPTIMIZE NVIDIA SETTINGS", x + 24, y + 183);
      g.setFont(regular.deriveFont(10f));
      g.setColor(FAINT);
      g.drawString("Changes Nvidia's present method for luka only. Untick to undo. Applies on the next Play.", x + 24, y + 197);

      // game log toggle
      int lid = area(x, y + 218, 140, 26, () -> showLog = !showLog);
      g.setColor(new Color(1f, 1f, 1f, lid == hover ? 0.12f : 0.06f));
      g.fillRoundRect(x, y + 218, 140, 26, 8, 8);
      g.setFont(bold.deriveFont(10f));
      g.setColor(new Color(0xCFC6DB));
      g.drawString("SHOW GAME LOG", x + 26, y + 235);
      linkButton(g, x + 150, y + 216, 150, "REPAIR GAME FILES", LauncherFrame.this::repair);
      linkButton(g, x + 310, y + 216, 122, "SEND LOGS", LauncherFrame.this::sendLogs);

      g.setFont(bold.deriveFont(10f));
      g.setColor(MUTED);
      g.drawString("BACKUP AND SYNC", x, y + 264);
      linkButton(g, x, y + 272, 112, "BACK UP NOW", LauncherFrame.this::backUpNow);
      linkButton(g, x + 120, y + 272, 92, "RESTORE...", LauncherFrame.this::restoreBackup);
      linkButton(g, x + 220, y + 272, 92, "SYNC NOW", () -> startSync(true));
      linkButton(g, x + 320, y + 272, 112, "SYNC FOLDER", LauncherFrame.this::chooseSyncFolder);
      g.setFont(regular.deriveFont(10f));
      g.setColor(FAINT);
      String syncLine = syncStatus.isEmpty() ? (settings.syncFolder().isEmpty() ? "Sync folder not set" : settings.syncFolder()) : syncStatus;
      g.drawString(ellipsize(g, syncLine, 432), x, y + 318);

      // ---- right column: SYSTEM INFORMATION (read only), then LAUNCHER (on launch, updates, Discord status) ----
      int ix = x + 456, iy = y, iw = CENTER_W - 48 - 456, ih = 110;
      g.setColor(new Color(0x1E1729));
      g.fillRoundRect(ix, iy, iw, ih, 10, 10);
      g.setFont(bold.deriveFont(12f));
      g.setColor(new Color(0xE9DDFB));
      g.drawString("SYSTEM INFORMATION", ix + 16, iy + 26);
      g.setFont(regular.deriveFont(Font.ITALIC, 12f));
      g.setColor(MUTED);
      String cpu = hardware[0].isEmpty() ? System.getenv("PROCESSOR_IDENTIFIER") : hardware[0];
      g.drawString(ellipsize(g, cpu == null ? System.getProperty("os.name", "") : cpu, iw - 32), ix + 16, iy + 46);
      g.drawString(ellipsize(g, System.getProperty("os.arch", "") + "  -  " + System.getProperty("os.name", ""), iw - 32), ix + 16, iy + 64);
      g.drawString(ellipsize(g, totalMemory() + " installed  -  Java " + System.getProperty("java.version"), iw - 32), ix + 16, iy + 82);
      if (!hardware[1].isEmpty()) g.drawString(ellipsize(g, hardware[1], iw - 32), ix + 16, iy + 100);

      int ly = iy + ih + 8, lh = CENTER_H - 22 - 24 - ih - 8;
      g.setColor(new Color(0x1E1729));
      g.fillRoundRect(ix, ly, iw, lh, 10, 10);
      g.setFont(bold.deriveFont(12f));
      g.setColor(new Color(0xE9DDFB));
      g.drawString("LAUNCHER", ix + 16, ly + 24);
      g.setFont(bold.deriveFont(9.5f));
      g.setColor(MUTED);
      g.drawString("WHEN THE GAME STARTS", ix + 16, ly + 44);
      int bw = (iw - 32 - 12) / 3;
      for (int i = 0; i < LAUNCH_OPTIONS.length; i++) {
        final String mode = LAUNCH_OPTIONS[i];
        int bx = ix + 16 + i * (bw + 6), by = ly + 50, bh = 24;
        area(bx, by, bw, bh, () -> {
          settings.set("onLaunch", mode);
          settings.save();
        });
        boolean on = settings.onLaunch().equals(mode);
        g.setColor(on ? PURPLE : new Color(0x241B33));
        g.fillRoundRect(bx, by, bw, bh, 8, 8);
        g.setFont(bold.deriveFont(9.5f));
        g.setColor(on ? Color.WHITE : new Color(0xA79FB5));
        FontMetrics fm = g.getFontMetrics();
        g.drawString(LAUNCH_SHORT[i], bx + (bw - fm.stringWidth(LAUNCH_SHORT[i])) / 2, by + 16);
      }
      g.setFont(regular.deriveFont(10f));
      g.setColor(FAINT);
      g.drawString(ellipsize(g, updateStatus, iw - 32), ix + 16, ly + 92);
      linkButton(g, ix + 16, ly + 98, iw - 32, "CHECK FOR UPDATES", LauncherFrame.this::checkUpdates);
      // Discord status (DiscordPresence): on unless turned off here
      final boolean dcOn = DiscordPresence.enabled(settings);
      area(ix + 12, ly + 136, iw - 24, 58, () -> {
        settings.set("discordStatus", String.valueOf(!dcOn));
        settings.save();
      });
      g.setColor(dcOn ? PURPLE : new Color(0x241B33));
      g.fillRoundRect(ix + 16, ly + 140, 16, 16, 5, 5);
      if (dcOn) {
        g.setColor(Color.WHITE);
        g.fillRoundRect(ix + 21, ly + 145, 6, 6, 3, 3);
      }
      g.setFont(bold.deriveFont(10f));
      g.setColor(new Color(0xCFC6DB));
      g.drawString("DISCORD STATUS", ix + 40, ly + 152);
      g.setFont(regular.deriveFont(10f));
      g.setColor(FAINT);
      wrapped(g, "Shows luka on your Discord profile and shares your Discord name with luka.", ix + 40, ly + 166, iw - 56, 12);
    }

    private String ellipsize(Graphics2D g, String text, int width) {
      if (g.getFontMetrics().stringWidth(text) <= width) return text;
      while (text.length() > 3 && g.getFontMetrics().stringWidth(text + "...") > width) text = text.substring(0, text.length() - 1);
      return text + "...";
    }

    private void drawAbout(Graphics2D g) {
      int x = CENTER_X + 24, y = CENTER_Y + 22;
      header(g, x, y, "ABOUT");
      g.setFont(regular.deriveFont(13f));
      g.setColor(new Color(0xB9B0C6));
      int end = wrapped(
          g,
          "luka launcher starts the luka client for Minecraft 1.8.9 on Fabric (Ornithe). The first press of PLAY downloads Minecraft "
              + "from Mojang, Java from Adoptium, luka's mods from client.luka.wtf, and other mods from Modrinth. Your game, mods "
              + "and settings stay in your own user folder. Sign in with Microsoft or an offline name. luka is free software "
              + "under the GNU GPL v3 or later (github.com/lukalul/luka-client); third-party parts keep their own licences.",
          x + 24, y + 52, CENTER_W - 48 - 48, 20);
      // AGPL source offer for the Vulkan renderer (github.com/lukalul/luka-vulkan); keep it on this page.
      end = wrapped(
          g,
          "luka's Vulkan renderer is free software under the GNU Affero General Public License v3, based on Astatine by "
              + "Ren Karuizawa. Its source code is at " + VULKAN_SOURCE_URL.replace("https://", "") + "."
              // 1.21.11's Vulkan choice is luka's fork of VulkanMod (LGPL v3, served by luka; source published)
              + (GameVersion.offer1211() ? " On 1.21.11, VULKAN is luka's version of VulkanMod by xCollateral (GNU LGPL v3, "
                  + "source at github.com/lukalul/vulkanmod-luka)." : ""),
          x + 24, end + 8, CENTER_W - 48 - 48, 20);
      int row = Math.max(y + 150, end + 24);
      g.setFont(bold.deriveFont(12f));
      g.setColor(MUTED);
      g.drawString("LAUNCHER VERSION", x, row);
      g.drawString("LOCALE", x, row + 26);
      g.setFont(regular.deriveFont(13f));
      g.setColor(new Color(0xA5A5B5));
      g.drawString(VERSION + "  (newest)", x + 140, row);
      g.drawString(java.util.Locale.getDefault().toLanguageTag(), x + 140, row + 26);
      linkButton(g, x, row + 48, 240, "VULKAN RENDERER SOURCE", () -> openBrowser(VULKAN_SOURCE_URL));
      linkButton(g, x + 430, row - 16, 240, "OPEN GAME FOLDER", () -> open(new File(settings.version().home(root), "game")));
      linkButton(g, x + 430, row + 22, 240, "OPEN LAUNCHER FOLDER", () -> open(root));
      if (!Manifests.changelog().isEmpty()) linkButton(g, x + 430, row + 60, 240, "WHAT'S NEW", () -> { notesScroll = 0; overlay = 3; });
    }

    private void linkButton(Graphics2D g, int x, int y, int w, String text, Runnable action) {
      int id = area(x, y, w, 30, action);
      g.setColor(id == hover ? PURPLE : PURPLE_DARK);
      g.fillRoundRect(x, y, w, 30, 8, 8);
      g.setFont(bold.deriveFont(11f));
      g.setColor(Color.WHITE);
      g.drawString(text, x + (w - g.getFontMetrics().stringWidth(text)) / 2, y + 19);
    }

    /**
     * MODS: Modrinth browsing laid out the way Prism Launcher does it: a search box, the mods that fit the chosen
     * version (name, author, downloads) and one INSTALL or REMOVE per row. Nothing is fetched before the page is opened.
     */
    private void drawMods(Graphics2D g) {
      int x = CENTER_X + 24, y = CENTER_Y + 22;
      header(g, x, y, "MODS");
      int bw = 84, iw = 96, bx = CENTER_X + CENTER_W - 24 - iw - 6 - bw;
      segmentButton(g, bx, y - 4, bw, 26, "BROWSE", modMode == 0, () -> {
        modMode = 0;
        modScroll = 0;
      });
      segmentButton(g, bx + bw + 6, y - 4, iw, 26, "INSTALLED", modMode == 1, () -> {
        modMode = 1;
        modScroll = 0;
        refreshInstalled();
      });
      // another Minecraft version has another mod list, so the results are fetched again
      final String version = settings.version().id;
      if (!version.equals(modVersion)) {
        modVersion = version;
        modResults = java.util.Collections.emptyList();
        modScroll = 0;
        modStatus = "";
        modLoaded = false;
        refreshInstalled();
      }
      if (modMode == 0 && !modLoaded && !modBusy) searchMods();
      if (modMode == 0) linkButton(g, x + 476, y + 34, 96, "SEARCH", LauncherFrame.this::searchMods);
      else linkButton(g, x + 476, y + 34, 96, "REFRESH", LauncherFrame.this::refreshInstalled);
      // which version the list is for, on the header line (Prism shows the same above its mod list)
      g.setFont(regular.deriveFont(10.5f));
      g.setColor(FAINT);
      g.drawString("Minecraft " + version + " mods, installed with one press", x + 78, y + 15);
      drawModList(g);
      g.setFont(regular.deriveFont(10.5f));
      g.setColor(modStatus.startsWith("Could not") ? WARN : modBusy ? LIGHT : MUTED);
      g.drawString(ellipsize(g, modStatus, CENTER_W - 48), x, CENTER_Y + CENTER_H - 14);
    }

    private void drawModList(Graphics2D g) {
      int x = CENTER_X + 24, w = CENTER_W - 48, top = CENTER_Y + 22 + 74, bottom = CENTER_Y + CENTER_H - 30;
      final int pitch = 56, count = modMode == 0 ? modResults.size() : modInstalled.size();
      boolean enabled = !modBusy && !gameRunning();
      java.awt.Shape clip = g.getClip();
      g.clipRect(x, top, w, bottom - top);
      for (int i = 0; i < count; i++) {
        int ry = top + i * pitch - modScroll;
        if (ry + 52 <= top || ry >= bottom) continue;
        if (modMode == 0) {
          final Modrinth.Mod mod = modResults.get(i);
          final boolean has = modInstalledKeys.contains(mod.id) || modInstalledKeys.contains(mod.slug);
          modRow(g, x, ry, w, mod.title, mod.description,
              "by " + mod.author + "   -   " + downloads(mod.downloads) + " downloads",
              has ? "REMOVE" : "INSTALL", enabled, () -> {
                if (has) removeMod(mod);
                else installMod(mod);
              });
        } else {
          final Modrinth.Installed mod = modInstalled.get(i);
          modRow(g, x, ry, w, mod.title, mod.versionNumber.isEmpty() ? mod.fileName : "Version " + mod.versionNumber,
              mod.fileName, "REMOVE", enabled, () -> removeMod(mod));
        }
      }
      g.setClip(clip);
      modMaxScroll = Math.max(0, count * pitch - (bottom - top));
      if (count == 0 && !modBusy) {
        g.setFont(regular.deriveFont(11.5f));
        g.setColor(MUTED);
        String text = modMode == 0
            ? (modStatus.isEmpty() ? "Search Modrinth for mods." : modStatus)
            : "No Modrinth mods are installed for this version yet. Press BROWSE to add one.";
        g.drawString(text, x + (w - g.getFontMetrics().stringWidth(text)) / 2, top + 40);
      }
    }

    /** One Modrinth mod: a mark, its name and line, and the INSTALL or REMOVE button. */
    private void modRow(Graphics2D g, int x, int y, int w, String title, String line, String meta, String action,
        boolean enabled, Runnable click) {
      int bw = 76, bx = x + w - bw - 12, by = y + 13;
      int id = area(bx, by, bw, 26, enabled ? click : () -> { });
      g.setColor(new Color(1f, 1f, 1f, 0.03f));
      g.fillRoundRect(x, y, w, 52, 10, 10);
      g.setColor(new Color(1f, 1f, 1f, 0.06f));
      g.drawRoundRect(x, y, w, 52, 10, 10);
      // no pictures are fetched: the first letter on luka's purple stands in for the project's icon
      g.setPaint(new GradientPaint(x + 10, y + 11, PURPLE, x + 10, y + 41, PURPLE_DARK));
      g.fillRoundRect(x + 10, y + 11, 30, 30, 8, 8);
      g.setFont(bold.deriveFont(14f));
      g.setColor(Color.WHITE);
      String letter = title.isEmpty() ? "?" : title.substring(0, 1).toUpperCase(java.util.Locale.ROOT);
      g.drawString(letter, x + 10 + (30 - g.getFontMetrics().stringWidth(letter)) / 2, y + 32);
      g.setFont(bold.deriveFont(12.5f));
      g.setColor(TEXT);
      g.drawString(ellipsize(g, title, w - 180), x + 50, y + 20);
      g.setFont(regular.deriveFont(10.5f));
      g.setColor(MUTED);
      g.drawString(ellipsize(g, line, w - 180), x + 50, y + 35);
      g.setFont(regular.deriveFont(9.5f));
      g.setColor(FAINT);
      g.drawString(ellipsize(g, meta, w - 180), x + 50, y + 47);
      g.setColor(enabled ? (id == hover ? new Color(0xB574F0) : PURPLE) : new Color(0x241B33));
      g.fillRoundRect(bx, by, bw, 26, 8, 8);
      g.setFont(bold.deriveFont(10f));
      g.setColor(enabled ? Color.WHITE : FAINT);
      g.drawString(action, bx + (bw - g.getFontMetrics().stringWidth(action)) / 2, by + 17);
    }

    private String downloads(long count) {
      if (count >= 1000000L) return String.format(java.util.Locale.ROOT, "%.1fM", count / 1000000.0);
      if (count >= 1000L) return String.format(java.util.Locale.ROOT, "%.1fK", count / 1000.0);
      return Long.toString(count);
    }

    private void drawSide(Graphics2D g) {
      panel(g, SIDE_X, CENTER_Y, SIDE_W, CENTER_H);
      header(g, SIDE_X + 16, CENTER_Y + 18, "YOUR GAME");
      boolean vulkan = "vulkan".equals(settings.renderer());
      boolean installed = new File(settings.version().home(root), "installed.json").isFile();
      sideRow(g, CENTER_Y + 62, "Renderer", vulkan ? "Vulkan" : "Normal");
      sideRow(g, CENTER_Y + 96, "Memory", String.format("%.1f GB", settings.ramMb() / 1024.0));
      sideRow(g, CENTER_Y + 130, "Version", versionName(settings.version()));
      sideRow(g, CENTER_Y + 164, "Status", installed ? "Installed" : "Not installed");
      g.setFont(regular.deriveFont(11f));
      g.setColor(FAINT);
      wrapped(g, installed ? "Updates are downloaded when you press Play." : "The first Play downloads the game, Java and the mods. After that it starts straight away.",
          SIDE_X + 16, CENTER_Y + 212, SIDE_W - 32, 16);
      // optional: a smaller copy of one resource pack (PackSquash, asks first; see optimizePack). Held back by the owner
      // (2026-12-01: "don't add that yet"): PackSquash.SHOWN stays false until they say so.
      if (PackSquash.SHOWN) {
        g.setFont(regular.deriveFont(10f));
        g.setColor(FAINT);
        g.drawString("Optional: smaller packs load faster (PackSquash)", SIDE_X + 16, CENTER_Y + CENTER_H - 56);
        linkButton(g, SIDE_X + 16, CENTER_Y + CENTER_H - 46, SIDE_W - 32, packBusy ? "OPTIMIZING RESOURCE PACK..." : "OPTIMIZE RESOURCE PACK",
            LauncherFrame.this::optimizePack);
      }
    }

    private void sideRow(Graphics2D g, int y, String label, String value) {
      g.setFont(regular.deriveFont(12f));
      g.setColor(MUTED);
      g.drawString(label, SIDE_X + 16, y);
      g.setFont(bold.deriveFont(12f));
      g.setColor(TEXT);
      g.drawString(value, SIDE_X + SIDE_W - 16 - g.getFontMetrics().stringWidth(value), y);
      g.setColor(PANEL_LINE);
      g.fillRect(SIDE_X + 16, y + 11, SIDE_W - 32, 1);
    }

    private void drawFooter(Graphics2D g) {
      g.setColor(new Color(0x0A0810));
      g.fillRect(0, H - 41, W, 41);
      // one centred line (2026-12-02, players: the bottom bar was not centred)
      g.setFont(regular.deriveFont(15f));
      g.setColor(new Color(1f, 1f, 1f, 0.16f));
      FontMetrics fm = g.getFontMetrics();
      String name = "luka  " + clientVersion(), sep = "    ·    ", copy = "Not affiliated with Mojang or Microsoft";
      int logoW = logo != null ? 20 : 0;
      int x = (W - (logoW + fm.stringWidth(name) + fm.stringWidth(sep) + fm.stringWidth(copy))) / 2;
      if (logo != null) g.drawImage(logo, x, H - 41 + 14, 12, 12, null);
      x += logoW;
      g.drawString(name, x, H - 41 + 26);
      x += fm.stringWidth(name);
      g.drawString(sep, x, H - 41 + 26);
      x += fm.stringWidth(sep);
      g.drawString(copy, x, H - 41 + 26);
    }

    private void drawOverlay(Graphics2D g) {
      g.setColor(new Color(0x0C0910));
      g.fillRoundRect(0, 0, W, H, 8, 8);
      if (logo != null) g.drawImage(logo, W / 2 - 60, 90, 120, 120, null);
      iconButton(g, W - 24 - 42, 25, 42, true, () -> System.exit(0));
      iconButton(g, W - 24 - 42 - 8 - 42, 25, 42, false, () -> setState(JFrame.ICONIFIED));
      g.setFont(bold.deriveFont(11f));
      g.setColor(new Color(0xA79FB5));
      if (overlay == 3) {
        String title = "WHAT'S NEW";
        g.drawString(title, (W - g.getFontMetrics().stringWidth(title)) / 2, 242);
        int x = W / 2 - 280, top = 258, bottom = H - 110, y = 276 - notesScroll;
        java.awt.Shape clip = g.getClip();
        g.clipRect(0, top, W, bottom - top);
        for (List<String> release : Manifests.changelog()) {
          g.setFont(bold.deriveFont(14f));
          g.setColor(Color.WHITE);
          g.drawString(release.get(0), x, y);
          y += 24;
          g.setFont(regular.deriveFont(13f));
          g.setColor(new Color(0xB9B0C6));
          for (String note : release.subList(1, release.size())) y = wrapped(g, "-  " + note, x, y, 560, 20);
          y += 14;
        }
        g.setClip(clip);
        // how far the wheel may scroll: the notes' full height past the visible area
        notesMax = Math.max(0, y + notesScroll - bottom);
        if (notesMax > 0) {
          g.setFont(regular.deriveFont(10f));
          g.setColor(FAINT);
          String hint = notesScroll < notesMax ? "Scroll for more" : "";
          g.drawString(hint, (W - g.getFontMetrics().stringWidth(hint)) / 2, bottom + 14);
        }
        bigButton(g, W / 2 - 80, H - 86, 160, "CLOSE", () -> overlay = 0);
      } else if (overlay == 1) {
        String title = "SELECT AN ACCOUNT";
        g.drawString(title, (W - g.getFontMetrics().stringWidth(title)) / 2, 242);
        int y = 262;
        for (final Accounts.Account a : accounts.all()) {
          int x = W / 2 - 120;
          int id = area(x, y, 240, 38, () -> {
            accounts.select(a);
            overlay = 0;
            done();
          });
          g.setColor(id == hover ? new Color(0x2A2037) : new Color(0x1B1524));
          g.fillRoundRect(x, y, 240, 38, 10, 10);
          g.setColor(a == accounts.selected() ? PURPLE : PANEL_LINE);
          g.drawRoundRect(x, y, 240, 38, 10, 10);
          avatar(g, x + 8, y + 7, 24, a.name.substring(0, 1).toUpperCase());
          g.setFont(regular.deriveFont(14f));
          g.setColor(new Color(1f, 1f, 1f, 0.85f));
          g.drawString(a.name, x + 42, y + 20);
          g.setFont(regular.deriveFont(10f));
          g.setColor(FAINT);
          g.drawString(a.microsoft() ? "Microsoft account" : "Offline", x + 42, y + 32);
          final Accounts.Account remove = a;
          if (accounts.all().size() > 1) {
            int rid = area(x + 240 - 30, y + 8, 22, 22, () -> accounts.remove(remove));
            g.setColor(rid == hover ? new Color(0xFF6B8A) : FAINT);
            g.setFont(bold.deriveFont(14f));
            g.drawString("x", x + 240 - 23, y + 24);
          }
          y += 46;
        }
        bigButton(g, W / 2 - 120, y + 14, 240, "SIGN IN WITH ANOTHER ACCOUNT", () -> {
          overlay = 2;
          loginMessage = "";
          nameField.setText("");
        });
        backLink(g, accountMode ? "CLOSE" : "BACK", () -> {
          overlay = 0;
          done();
        });
      } else {
        String title = "SIGN IN";
        g.drawString(title, (W - g.getFontMetrics().stringWidth(title)) / 2, 242);
        bigButton(g, W / 2 - 141, 262, 283, "SIGN IN WITH MICROSOFT", this::startMicrosoft);
        g.setFont(bold.deriveFont(10f));
        g.setColor(new Color(0xA79FB5));
        String or = "OR PLAY WITH A NAME (offline, no account check)";
        g.drawString(or, (W - g.getFontMetrics().stringWidth(or)) / 2, 318);
        bigButton(g, W / 2 - 141, 382, 283, "USE THIS NAME", LauncherFrame.this::offlineSignIn);
        if (!deviceCode.isEmpty()) {
          g.setColor(new Color(0x1B1524));
          g.fillRoundRect(W / 2 - 160, 440, 320, 70, 12, 12);
          g.setColor(PURPLE);
          g.drawRoundRect(W / 2 - 160, 440, 320, 70, 12, 12);
          g.setFont(bold.deriveFont(28f));
          g.setColor(Color.WHITE);
          g.drawString(deviceCode, W / 2 - 40 - g.getFontMetrics().stringWidth(deviceCode) / 2, 487);
          final String codeToCopy = deviceCode;
          int cid = area(W / 2 + 92, 462, 56, 26, () -> {
            try {
              Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(codeToCopy), null);
              copiedAt = System.currentTimeMillis();
            } catch (Exception ignored) {
              // the code is on screen
            }
          });
          g.setColor(cid == hover ? new Color(0xB574F0) : PURPLE);
          g.fillRoundRect(W / 2 + 92, 462, 56, 26, 8, 8);
          g.setFont(bold.deriveFont(10f));
          g.setColor(Color.WHITE);
          String copyText = System.currentTimeMillis() - copiedAt < 1500 ? "COPIED" : "COPY";
          g.drawString(copyText, W / 2 + 92 + (56 - g.getFontMetrics().stringWidth(copyText)) / 2, 479);
        }
        g.setFont(regular.deriveFont(12f));
        g.setColor(new Color(0xE0728B));
        if (!loginMessage.isEmpty()) {
          g.setColor(deviceCode.isEmpty() && loginMessage.startsWith("Contacting") ? MUTED : new Color(0xE9DDFB));
          wrapped(g, loginMessage, W / 2 - 200, deviceCode.isEmpty() ? 450 : 530, 400, 16);
        }
        backLink(g, "BACK TO ACCOUNT SELECTOR", () -> {
          loginCancelled = true;
          overlay = 1;
          nameField.setVisible(false);
        });
      }
    }

    private void startMicrosoft() {
      microsoftSignIn();
    }

    private void bigButton(Graphics2D g, int x, int y, int w, String text, Runnable action) {
      int id = area(x, y, w, 38, action);
      g.setPaint(new GradientPaint(x, y, id == hover ? new Color(0xB574F0) : PURPLE, x, y + 38, PURPLE_DARK));
      g.fillRoundRect(x, y, w, 38, 8, 8);
      g.setFont(bold.deriveFont(11f));
      g.setColor(Color.WHITE);
      g.drawString(text, x + (w - g.getFontMetrics().stringWidth(text)) / 2, y + 24);
    }

    private void backLink(Graphics2D g, String text, Runnable action) {
      g.setFont(bold.deriveFont(11f));
      int w = g.getFontMetrics().stringWidth(text);
      int x = (W - w) / 2, y = H - 53;
      int id = area(x - 20, y - 14, w + 40, 24, action);
      g.setColor(id == hover ? new Color(0xE9DDFB) : FAINT);
      g.drawString("<  " + text, x - 12, y);
    }
  }

  private boolean onSlider(int mx, int my) {
    int x = CENTER_X + 24, y = CENTER_Y + 22 + 70;
    return mx >= x - 10 && mx <= x + 370 && my >= y - 12 && my <= y + 20;
  }

  private void setRam(int mx) {
    float p = Math.max(0f, Math.min(1f, (mx - (CENTER_X + 24)) / 360f));
    int mb = 1024 + Math.round(p * 7168 / 512f) * 512;
    settings.set("ramMb", String.valueOf(mb));
  }

  /** {cpu name, graphics card name}, filled in the background (reading them takes a moment). */
  private static final String[] hardware = {"", ""};

  private static String readAll(java.io.InputStream in) throws java.io.IOException {
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    byte[] buffer = new byte[4096];
    int n;
    while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
    return new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
  }

  private static void loadHardware() {
    if (!Platform.windows()) {
      loadHardwareLinux();
      return;
    }
    try {
      Process p = new ProcessBuilder("reg", "query", "HKLM\\HARDWARE\\DESCRIPTION\\System\\CentralProcessor\\0", "/v", "ProcessorNameString").redirectErrorStream(true).start();
      String out = readAll(p.getInputStream());
      p.waitFor();
      int at = out.indexOf("REG_SZ");
      if (at >= 0) hardware[0] = out.substring(at + 6).trim().replaceAll("\\s+", " ");
    } catch (Throwable ignored) {
      // the raw processor id is shown instead
    }
    try {
      Process p = new ProcessBuilder("powershell", "-NoProfile", "-Command", "(Get-CimInstance Win32_VideoController).Name -join '|'").redirectErrorStream(true).start();
      String out = readAll(p.getInputStream()).trim();
      p.waitFor();
      for (String name : out.split("\\|")) {
        String n = name.trim();
        if (!n.isEmpty() && !n.toLowerCase().contains("virtual") && !n.toLowerCase().contains("basic") && !n.toLowerCase().contains("parsec")) {
          hardware[1] = n;
          break;
        }
      }
    } catch (Throwable ignored) {
      // no graphics line
    }
  }

  /** Linux: the processor from /proc/cpuinfo, the graphics card from lspci when it is installed. */
  private static void loadHardwareLinux() {
    try {
      for (String line : java.nio.file.Files.readAllLines(new File("/proc/cpuinfo").toPath(), java.nio.charset.StandardCharsets.UTF_8)) {
        if (line.startsWith("model name")) {
          int colon = line.indexOf(':');
          if (colon > 0) hardware[0] = line.substring(colon + 1).trim().replaceAll("\\s+", " ");
          break;
        }
      }
    } catch (Throwable ignored) {
      // the raw processor id is shown instead
    }
    try {
      Process p = new ProcessBuilder("lspci").redirectErrorStream(true).start();
      String out = readAll(p.getInputStream());
      p.waitFor();
      for (String line : out.split("\n")) {
        if (!line.contains("VGA compatible controller") && !line.contains("3D controller") && !line.contains("Display controller")) continue;
        int colon = line.indexOf(": ");
        if (colon < 0) continue;
        String n = line.substring(colon + 2).trim();
        if (!n.isEmpty() && !n.toLowerCase().contains("virtual")) { hardware[1] = n; break; }
      }
    } catch (Throwable ignored) {
      // lspci is not installed: no graphics line
    }
  }

  private void saveJavaArgs() {
    settings.set("javaArgs", javaArgsField.getText().trim());
    settings.save();
  }

  /** This PC's physical memory in bytes, or 0 when Java cannot tell (read once; painting asks often). */
  private static long physicalMemory = -1;

  private static long physicalMemory() {
    if (physicalMemory < 0) {
      try {
        java.lang.management.OperatingSystemMXBean os = java.lang.management.ManagementFactory.getOperatingSystemMXBean();
        physicalMemory = os instanceof com.sun.management.OperatingSystemMXBean
            ? Math.max(0, ((com.sun.management.OperatingSystemMXBean) os).getTotalPhysicalMemorySize()) : 0;
      } catch (Throwable t) {
        physicalMemory = 0;
      }
    }
    return physicalMemory;
  }

  /** A warning when the RAM slider gives the game more than 75 % of this PC's memory, else "". */
  static String ramWarning(int ramMb) {
    long total = physicalMemory();
    if (total <= 0 || ramMb * 1048576L <= total * 3 / 4) return "";
    return String.format("Over 75%% of this PC's %.1f GB: other programs may run short and the game can stutter.",
        total / 1073741824.0);
  }

  private static String totalMemory() {
    try {
      java.lang.management.OperatingSystemMXBean os = java.lang.management.ManagementFactory.getOperatingSystemMXBean();
      long bytes = ((com.sun.management.OperatingSystemMXBean) os).getTotalPhysicalMemorySize();
      return String.format("%.1f GB", bytes / 1073741824.0);
    } catch (Throwable t) {
      return "unknown memory";
    }
  }

  private static void open(File folder) {
    try {
      folder.mkdirs();
      Desktop.getDesktop().open(folder);
    } catch (Exception ignored) {
      // nothing to open it with
    }
  }

  private void styleField(JTextField field) {
    field.setBackground(new Color(0x1B1524));
    field.setForeground(Color.WHITE);
    field.setCaretColor(LIGHT);
    field.setFont(regular.deriveFont(15f));
    field.setHorizontalAlignment(JTextField.CENTER);
    field.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(new Color(0x3A2C52), 2), new EmptyBorder(4, 10, 4, 10)));
  }

  private Font font(String path) {
    try (InputStream in = LauncherFrame.class.getResourceAsStream(path)) {
      return Font.createFont(Font.TRUETYPE_FONT, in);
    } catch (Exception e) {
      return new Font("SansSerif", Font.PLAIN, 12);
    }
  }

  private static BufferedImage load(String path) {
    try (InputStream in = LauncherFrame.class.getResourceAsStream(path)) {
      return ImageIO.read(in);
    } catch (IOException | IllegalArgumentException e) {
      return null;
    }
  }

  private String clientVersionText;
  private long clientVersionAt;

  /** The luka release in the installed update list (read at most every 5 s; painting asks often), else this launcher's own. */
  private String clientVersion() {
    long now = System.currentTimeMillis();
    if (clientVersionText == null || now - clientVersionAt > 5000) {
      String v = LogReport.lukaVersion(root);
      clientVersionText = v.isEmpty() ? VERSION : v;
      clientVersionAt = now;
    }
    return clientVersionText;
  }
}
