package dev.cbui.feature.nowplaying;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;

/**
 * Linux: playerctl (MPRIS) is asked once a second instead, see Session.runLinux.
 * Windows: reads what the PC is playing from Windows' media controls (the same list the volume flyout shows: music players,
 * browsers, any app that reports there). Java cannot reach that WinRT API, so one hidden PowerShell process polls it once
 * a second and prints a JSON line only when something changes (track, play state, a seek, or the cover once per track).
 * A daemon thread starts the process and reads its lines, decodes the cover off the game thread and hands it over through
 * {@link #takeCover}; the game thread only uploads the finished picture. The helper also quits by itself when the game
 * process is gone, so a crash never leaves it behind. Commands (play, next, jump) go to it on its input, one a line.
 */
final class MediaHelper {
  /** One snapshot of the current media session; replaced as a whole, never changed. */
  static final class Track {
    final String title, artist, album;
    final boolean playing;
    /** Position (ms) at {@link #at}, and the length (ms, 0 = unknown, e.g. a live stream). */
    final long position, duration, at;
    /** The program it comes from, as a name to show ("" unknown). */
    final String app;
    final boolean canNext, canPrevious, canSeek;

    Track(String title, String artist, String album, boolean playing, long position, long duration, long at,
        String app, boolean canNext, boolean canPrevious, boolean canSeek) {
      this.title = title;
      this.artist = artist;
      this.album = album;
      this.playing = playing;
      this.position = position;
      this.duration = duration;
      this.at = at;
      this.app = app;
      this.canNext = canNext;
      this.canPrevious = canPrevious;
      this.canSeek = canSeek;
    }

    private Track moved(boolean playing, long position) {
      return new Track(title, artist, album, playing, position, duration, System.currentTimeMillis(), app, canNext, canPrevious, canSeek);
    }

    /** Where playback is now (ms), moved on from the last report while playing. */
    long positionNow(long now) {
      long p = position + (playing ? Math.max(0L, now - at) : 0L);
      return duration > 0 ? Math.min(p, duration) : p;
    }
  }

  /** Handed to the game thread instead of a picture when the cover should be dropped. */
  static final Object NO_COVER = new Object();
  static final int COVER_SIZE = 128;
  static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows");
  /** Linux: the desktop's MPRIS players, read once a second with playerctl (when it is installed). */
  static final boolean LINUX = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("linux");

  private static volatile Track track;
  private static final AtomicReference<Object> cover = new AtomicReference<Object>();
  /** Set when the system has no media controls API (older Windows): never started again this run. */
  private static volatile boolean unsupported;

  /** Linux without playerctl, the program this reads the music from. */
  static boolean needsPlayerctl() {
    return LINUX && unsupported;
  }

  private static Session session;
  private static long nextStart;
  private static int failures;
  private static boolean hooked;
  private static volatile boolean spotify;
  /** Test runs: only a program with this in its name is seen (-Dluka.media.only), so real music is left alone. */
  private static final String ONLY = System.getProperty("luka.media.only", "");

  private MediaHelper() {}

  static Track track() {
    return track;
  }

  /** The newest decoded cover ({@link BufferedImage}), {@link #NO_COVER}, or null when nothing changed. */
  static Object takeCover() {
    return cover.getAndSet(null);
  }

  /** Called every tick while wanted: starts the helper if it is not running (never blocks; the start happens on its own thread). */
  static synchronized void start() {
    if (!(WINDOWS || LINUX) || unsupported) return;
    if (session != null && !session.finished) return;
    long now = System.currentTimeMillis();
    if (session != null) {
      // it ended by itself: try again later, waiting longer each time
      session = null;
      failures++;
      nextStart = now + Math.min(120_000L, 5_000L << Math.min(failures, 5));
    }
    if (now < nextStart) return;
    if (!hooked) {
      hooked = true;
      try {
        Runtime.getRuntime().addShutdownHook(new Thread(MediaHelper::stop, "luka-nowplaying-exit"));
      } catch (Throwable ignored) { }
    }
    Session s = new Session();
    session = s;
    Thread t = new Thread(s, "luka-nowplaying");
    t.setDaemon(true);
    t.setPriority(Thread.MIN_PRIORITY);
    t.start();
  }

  /** Stops the helper (module off, window gone, game exit) and forgets the current track. */
  static synchronized void stop() {
    if (session == null) {
      if (track != null) clear();
      return;
    }
    Session s = session;
    session = null;
    failures = 0;
    nextStart = 0L;
    s.kill();
    clear();
  }

  // ---- controls: shown at once, and put right by the helper's next report if the program did not follow ----

  static void toggle() {
    Track t = track;
    if (t == null) return;
    track = t.moved(!t.playing, t.positionNow(System.currentTimeMillis()));
    send("toggle", "play-pause");
  }

  static void next() {
    send("next", "next");
  }

  static void previous() {
    send("previous", "previous");
  }

  static void seek(long ms) {
    Track t = track;
    if (t == null || t.duration <= 0) return;
    ms = Math.max(0, Math.min(t.duration, ms));
    track = t.moved(t.playing, ms);
    send("seek " + ms, "position", Double.toString(ms / 1000.0));
  }

  /** Shows and controls Spotify while it runs, whatever else plays. */
  static synchronized void spotifyFirst(boolean on) {
    if (on == spotify) return;
    spotify = on;
    if (WINDOWS) send(on ? "first spotify" : "first any");
  }

  private static synchronized void send(String line, String... linux) {
    Session s = session;
    if (s == null) return;
    if (WINDOWS) {
      s.write(line);
      return;
    }
    if (linux.length == 0) return;
    Thread t = new Thread(() -> {
      try {
        s.playerctl(false, linux);
      } catch (Throwable ignored) {
        // the player went away
      }
    }, "luka-nowplaying-control");
    t.setDaemon(true);
    t.start();
  }

  /** "Spotify" out of what Windows calls a program: "Spotify.exe", "SpotifyAB.SpotifyMusic_zpdnekdrzrea0!Spotify", "Chrome". */
  static String appName(String id) {
    String s = id.substring(id.lastIndexOf('!') + 1);
    if (s.equalsIgnoreCase("App") && id.indexOf('_') > 0) s = id.substring(id.indexOf('.') + 1, id.indexOf('_'));
    if (s.toLowerCase(java.util.Locale.ROOT).endsWith(".exe")) s = s.substring(0, s.length() - 4);
    s = s.substring(Math.max(s.lastIndexOf('\\'), s.lastIndexOf('.')) + 1);
    if (s.equals("308046B0AF4A39CB")) return "Firefox";
    if (s.equalsIgnoreCase("MSEdge")) return "Edge";
    if (s.length() > 24 || s.matches("[0-9A-Fa-f]{8,}")) return "";
    return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
  }

  private static void clear() {
    track = null;
    cover.set(NO_COVER);
  }

  private static final class Session implements Runnable {
    private volatile boolean stopped, finished;
    private Process process;

    synchronized void kill() {
      stopped = true;
      if (process != null) process.destroy();
    }

    synchronized void write(String line) {
      if (process == null || stopped) return;
      try {
        process.getOutputStream().write((line + "\n").getBytes(StandardCharsets.US_ASCII));
        process.getOutputStream().flush();
      } catch (java.io.IOException gone) {
        // it has just ended; the next start shows what plays then
      }
    }

    @Override public void run() {
      if (LINUX) {
        try {
          runLinux();
        } catch (Throwable ignored) {
          // playerctl missing or failing: shows nothing
        } finally {
          if (!stopped) clear();
          finished = true;
        }
        return;
      }
      try {
        File script = writeScript();
        ProcessBuilder pb = new ProcessBuilder(powershell(), "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass",
            "-WindowStyle", "Hidden", "-File", script.getAbsolutePath(), "-Parent", Long.toString(ownPid()), "-First", spotify ? "spotify" : "any", "-Only", ONLY.isEmpty() ? "any" : ONLY);
        pb.redirectErrorStream(true);
        Process p;
        synchronized (this) {
          if (stopped) return;
          p = process = pb.start();
        }
        BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
        String line;
        while (!stopped && (line = in.readLine()) != null) {
          if (line.startsWith("{")) handle(line);
        }
        p.destroy();
      } catch (Throwable ignored) {
        // no PowerShell, blocked by policy, or the pipe closed: shows nothing
      } finally {
        if (!stopped) clear();
        finished = true;
      }
    }

    /** Runs one playerctl command and returns its first output line (null when it failed or printed nothing). */
    private String playerctl(boolean poll, String... args) throws Exception {
      // -p: the first of these that runs
      String[] cmd = new String[args.length + (spotify ? 3 : 1)];
      cmd[0] = "playerctl";
      if (spotify) {
        cmd[1] = "-p";
        cmd[2] = "spotify,%any";
      }
      System.arraycopy(args, 0, cmd, cmd.length - args.length, args.length);
      ProcessBuilder pb = new ProcessBuilder(cmd);
      pb.redirectErrorStream(false);
      Process p;
      synchronized (this) {
        if (stopped) return null;
        p = pb.start();
        if (poll) process = p;
      }
      try { p.getOutputStream().close(); } catch (Throwable ignored) { }
      BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
      String first = in.readLine();
      while (in.readLine() != null) { /* drain */ }
      if (!p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly();
      return p.exitValue() == 0 ? first : null;
    }

    private void runLinux() throws Exception {
      try {
        if (playerctl(true, "--version") == null) throw new IllegalStateException("no playerctl");
      } catch (Throwable missing) {
        unsupported = true;
        return;
      }
      String lastArt = null;
      while (!stopped) {
        String line = playerctl(true, "metadata", "--format",
            "{{status}}\t{{xesam:title}}\t{{xesam:artist}}\t{{xesam:album}}\t{{position}}\t{{mpris:length}}\t{{mpris:artUrl}}\t{{playerName}}");
        if (stopped) return;
        synchronized (MediaHelper.class) { failures = 0; }
        String[] f = line == null ? new String[0] : line.split("\t", -1);
        if (f.length < 7 || (f[1].trim().isEmpty() && f[2].trim().isEmpty())) {
          if (track != null || lastArt != null) {
            track = null;
            cover.set(NO_COVER);
            lastArt = null;
          }
        } else {
          track = new Track(f[1].trim(), f[2].trim(), f[3].trim(), "Playing".equalsIgnoreCase(f[0].trim()),
              micros(f[4]) / 1000L, micros(f[5]) / 1000L, System.currentTimeMillis(),
              f.length > 7 ? appName(f[7].trim()) : "", true, true, true);
          String art = f[6].trim();
          if (!art.equals(lastArt)) {
            lastArt = art;
            BufferedImage image = art.isEmpty() ? null : decode(fetch(art));
            if (!stopped) cover.set(image != null ? image : NO_COVER);
          }
        }
        Thread.sleep(1000L);
      }
    }

    private void handle(String line) {
      JsonObject o;
      try {
        o = new JsonParser().parse(line).getAsJsonObject();
      } catch (Throwable bad) {
        return;
      }
      if (stopped) return;
      synchronized (MediaHelper.class) { failures = 0; }
      if (o.has("error")) {
        unsupported = true;
        track = null;
        cover.set(NO_COVER);
        return;
      }
      if (o.has("none")) {
        track = null;
        cover.set(NO_COVER);
        return;
      }
      String title = str(o, "title"), artist = str(o, "artist"), album = str(o, "album");
      if (title.isEmpty() && artist.isEmpty()) {
        track = null;
        cover.set(NO_COVER);
        return;
      }
      track = new Track(title, artist, album, o.has("playing") && o.get("playing").getAsBoolean(),
          num(o, "pos"), num(o, "dur"), System.currentTimeMillis(), appName(str(o, "app")), yes(o, "next"), yes(o, "prev"), yes(o, "seek"));
      if (o.has("img")) {
        BufferedImage image = decode(str(o, "img"));
        if (!stopped) cover.set(image != null ? image : NO_COVER);
      } else if (o.has("track")) {
        cover.set(NO_COVER);
      }
    }
  }

  private static String str(JsonObject o, String key) {
    JsonElement e = o.get(key);
    return e == null || e.isJsonNull() ? "" : e.getAsString().trim();
  }

  private static boolean yes(JsonObject o, String key) {
    JsonElement e = o.get(key);
    return e != null && !e.isJsonNull() && e.getAsBoolean();
  }

  private static long num(JsonObject o, String key) {
    try {
      JsonElement e = o.get(key);
      return e == null || e.isJsonNull() ? 0L : Math.max(0L, e.getAsLong());
    } catch (Throwable bad) {
      return 0L;
    }
  }

  private static long micros(String s) {
    try {
      return Math.max(0L, (long) Double.parseDouble(s.trim()));
    } catch (Throwable bad) {
      return 0L;
    }
  }

  /** A cover from an MPRIS art address (file:// or http(s)://, at most 4 MB); null when it cannot be read. */
  private static byte[] fetch(String address) {
    try {
      java.net.URLConnection c = new java.net.URL(address).openConnection();
      if (!(c instanceof java.net.HttpURLConnection) && !address.startsWith("file:")) return null;
      c.setConnectTimeout(3000);
      c.setReadTimeout(3000);
      try (java.io.InputStream in = c.getInputStream()) {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
          out.write(buf, 0, n);
          if (out.size() > 4 << 20) return null;
        }
        return out.toByteArray();
      }
    } catch (Throwable bad) {
      return null;
    }
  }

  /** Base64 PNG/JPEG to a square COVER_SIZE picture (centre crop, smooth downscale). Null when it is not a picture. */
  private static BufferedImage decode(String base64) {
    try {
      return decode(java.util.Base64.getDecoder().decode(base64));
    } catch (Throwable bad) {
      return null;
    }
  }

  private static BufferedImage decode(byte[] bytes) {
    if (bytes == null) return null;
    try {
      BufferedImage src = ImageIO.read(new ByteArrayInputStream(bytes));
      if (src == null || src.getWidth() <= 0 || src.getHeight() <= 0) return null;
      int side = Math.min(src.getWidth(), src.getHeight());
      BufferedImage img = src.getSubimage((src.getWidth() - side) / 2, (src.getHeight() - side) / 2, side, side);
      // halve while more than twice too big, then one last bilinear step: smooth without AWT's slow scaler
      while (side > COVER_SIZE * 2) {
        side /= 2;
        img = scaled(img, side);
      }
      return scaled(img, COVER_SIZE);
    } catch (Throwable bad) {
      return null;
    }
  }

  private static BufferedImage scaled(BufferedImage src, int side) {
    BufferedImage out = new BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = out.createGraphics();
    try {
      g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
      g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
      g.drawImage(src, 0, 0, side, side, null);
    } finally {
      g.dispose();
    }
    return out;
  }

  private static String powershell() {
    String root = System.getenv("SystemRoot");
    if (root != null) {
      File exe = new File(root, "System32\\WindowsPowerShell\\v1.0\\powershell.exe");
      if (exe.isFile()) return exe.getAbsolutePath();
    }
    return "powershell.exe";
  }

  private static long ownPid() {
    try {
      String name = java.lang.management.ManagementFactory.getRuntimeMXBean().getName();
      return Long.parseLong(name.substring(0, name.indexOf('@')));
    } catch (Throwable unknown) {
      return 0L;
    }
  }

  private static File writeScript() throws java.io.IOException {
    byte[] bytes = SCRIPT.getBytes(StandardCharsets.US_ASCII);
    File file = new File(System.getProperty("java.io.tmpdir"), "luka-nowplaying-" + Integer.toHexString(SCRIPT.hashCode()) + ".ps1");
    if (!file.isFile() || file.length() != bytes.length) Files.write(file.toPath(), bytes);
    return file;
  }

  /** The PowerShell side (ASCII only). */
  private static final String SCRIPT = String.join("\r\n",
      "param([int]$Parent = 0, [string]$First = 'any', [string]$Only = 'any')",
      "$ErrorActionPreference = 'Stop'",
      "try { [System.Diagnostics.Process]::GetCurrentProcess().PriorityClass = 'BelowNormal' } catch { }",
      "try {",
      "  Add-Type -AssemblyName System.Runtime.WindowsRuntime",
      "  $null = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType = WindowsRuntime]",
      "  $null = [Windows.Storage.Streams.RandomAccessStreamReference, Windows.Storage.Streams, ContentType = WindowsRuntime]",
      "  $asTask = [System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object { $_.Name -eq 'AsTask' -and $_.IsGenericMethod -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' } | Select-Object -First 1",
      "  function Wait-Op($op, [Type]$type) {",
      "    $task = $asTask.MakeGenericMethod($type).Invoke($null, @($op))",
      "    if (-not $task.Wait(4000)) { return $null }",
      "    return $task.Result",
      "  }",
      "  $openRead = [Windows.Storage.Streams.IRandomAccessStreamReference].GetMethod('OpenReadAsync')",
      "  $sizeProp = [Windows.Storage.Streams.IRandomAccessStream].GetProperty('Size')",
      "  $asRead = [System.IO.WindowsRuntimeStreamExtensions].GetMethod('AsStreamForRead', [Type[]]@([Windows.Storage.Streams.IInputStream]))",
      "  $mgr = Wait-Op ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager]::RequestAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager])",
      "} catch {",
      "  [Console]::Out.WriteLine('{\"error\":\"unsupported\"}'); [Console]::Out.Flush(); exit 2",
      "}",
      "if ($null -eq $mgr) { [Console]::Out.WriteLine('{\"error\":\"unsupported\"}'); [Console]::Out.Flush(); exit 2 }",
      "$parentProc = $null",
      "if ($Parent -gt 0) { try { $parentProc = [System.Diagnostics.Process]::GetProcessById($Parent) } catch { exit 0 } }",
      "$out = New-Object System.IO.StreamWriter([Console]::OpenStandardOutput(), (New-Object System.Text.UTF8Encoding($false)))",
      "$lastKey = $null; $lastState = $null; $sentPos = 0; $sentAt = [DateTime]::UtcNow; $sentPlaying = $false",
      "$coverKey = $null; $coverTries = 0; $quick = 0",
      "$in = New-Object System.IO.StreamReader([Console]::OpenStandardInput())",
      "$read = $in.ReadLineAsync()",
      "function Send($obj) { $out.WriteLine(($obj | ConvertTo-Json -Compress)); $out.Flush() }",
      "while ($true) {",
      "  if ($null -ne $parentProc -and $parentProc.HasExited) { exit 0 }",
      "  try {",
      "    $s = $null",
      "    if ($First -ne 'any') { foreach ($one in $mgr.GetSessions()) { if ([string]$one.SourceAppUserModelId -match $First) { $s = $one; break } } }",
      "    if ($null -eq $s) { $s = $mgr.GetCurrentSession() }",
      "    if ($Only -ne 'any') { $s = $null; foreach ($one in $mgr.GetSessions()) { if ([string]$one.SourceAppUserModelId -match $Only) { $s = $one } } }",
      "    if ($quick -eq 1) { $lastState = '' }",
      "    if ($null -eq $s) {",
      "      if ($lastState -ne 'none') { Send @{ none = $true }; $lastState = 'none'; $lastKey = $null; $coverKey = $null }",
      "    } else {",
      "      $p = Wait-Op ($s.TryGetMediaPropertiesAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])",
      "      $info = $s.GetPlaybackInfo()",
      "      $tl = $s.GetTimelineProperties()",
      "      $title = ''; $artist = ''; $album = ''",
      "      if ($null -ne $p) { $title = [string]$p.Title; $artist = [string]$p.Artist; $album = [string]$p.AlbumTitle; if ($artist -eq '') { $artist = [string]$p.AlbumArtist } }",
      "      $playing = ([string]$info.PlaybackStatus) -eq 'Playing'",
      "      $dur = [long]($tl.EndTime - $tl.StartTime).TotalMilliseconds",
      "      $pos = [long]($tl.Position - $tl.StartTime).TotalMilliseconds",
      "      if ($playing -and $tl.LastUpdatedTime.Year -gt 2000) {",
      "        $ahead = ([DateTimeOffset]::UtcNow - $tl.LastUpdatedTime).TotalMilliseconds",
      "        if ($ahead -gt 0 -and $ahead -lt 86400000) { $pos += [long]$ahead }",
      "      }",
      "      if ($dur -lt 0) { $dur = 0 }",
      "      if ($pos -lt 0) { $pos = 0 }",
      "      if ($dur -gt 0 -and $pos -gt $dur) { $pos = $dur }",
      "      $app = [string]$s.SourceAppUserModelId",
      "      $key = \"$app|$title|$artist|$album\"",
      "      $state = \"$key|$playing|$dur\"",
      "      $expected = $sentPos",
      "      if ($sentPlaying) { $expected += [long]([DateTime]::UtcNow - $sentAt).TotalMilliseconds }",
      "      $img = $null",
      "      if ($key -ne $coverKey) { $coverKey = $key; $coverTries = 0 }",
      "      if ($coverTries -ge 0 -and $coverTries -lt 8 -and $null -ne $p -and $null -ne $p.Thumbnail) {",
      "        $coverTries++",
      "        try {",
      "          $stream = Wait-Op ($openRead.Invoke($p.Thumbnail, $null)) ([Windows.Storage.Streams.IRandomAccessStreamWithContentType])",
      "          $size = 0; if ($null -ne $stream) { $size = [long]$sizeProp.GetValue($stream) }",
      "          if ($size -gt 0 -and $size -lt 4000000) {",
      "            $net = $asRead.Invoke($null, @($stream))",
      "            $ms = New-Object System.IO.MemoryStream",
      "            $net.CopyTo($ms); $net.Dispose()",
      "            if ($ms.Length -gt 0) { $img = [Convert]::ToBase64String($ms.ToArray()); $coverTries = -1 }",
      "          }",
      "        } catch { }",
      "      }",
      "      if ($state -ne $lastState -or $null -ne $img -or [Math]::Abs($pos - $expected) -gt 1500) {",
      "        $msg = @{ title = $title; artist = $artist; album = $album; app = $app; playing = $playing; pos = $pos; dur = $dur; next = $info.Controls.IsNextEnabled; prev = $info.Controls.IsPreviousEnabled; seek = $info.Controls.IsPlaybackPositionEnabled }",
      "        if ($key -ne $lastKey) { $msg.track = $true }",
      "        if ($null -ne $img) { $msg.img = $img }",
      "        Send $msg",
      "        $lastState = $state; $lastKey = $key; $sentPos = $pos; $sentAt = [DateTime]::UtcNow; $sentPlaying = $playing",
      "      }",
      "    }",
      "  } catch { }",
      "  if ($quick -gt 0) { $quick--; $ms = 200 } else { $ms = 1000 }",
      "  if ($read.Wait($ms)) {",
      "    $line = $read.Result",
      "    if ($null -eq $line) { exit 0 }",
      "    $read = $in.ReadLineAsync()",
      "    $a = $line.Split(' ')",
      "    try {",
      "      if ($a[0] -eq 'first') { $First = $a[1] }",
      "      elseif ($null -ne $s) {",
      "        if ($a[0] -eq 'toggle') { $null = Wait-Op ($s.TryTogglePlayPauseAsync()) ([bool]) }",
      "        elseif ($a[0] -eq 'next') { $null = Wait-Op ($s.TrySkipNextAsync()) ([bool]) }",
      "        elseif ($a[0] -eq 'previous') { $null = Wait-Op ($s.TrySkipPreviousAsync()) ([bool]) }",
      "        elseif ($a[0] -eq 'seek') { $null = Wait-Op ($s.TryChangePlaybackPositionAsync($s.GetTimelineProperties().StartTime.Ticks + [long]$a[1] * 10000)) ([bool]) }",
      "      }",
      "    } catch { }",
      "    $quick = 10",
      "  }",
      "}",
      "");
}
