package dev.cbui.feature.shotchat;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * Windows clipboard for screenshots through one hidden PowerShell that stays open (2026-11-30). The game runs Java
 * headless, so Java's own clipboard refuses ("HeadlessException"), and starting a new PowerShell for every Copy took a
 * second or two. This one is started with the first screenshot and then copies a PNG file per line it is sent, at once.
 */
final class ClipboardServer {
  private static final String SCRIPT =
      "$ErrorActionPreference = 'Stop'\n"
          // no progress records: with output redirected they come out as "#< CLIXML" lines ahead of "ready" (2026-12-04)
          + "$ProgressPreference = 'SilentlyContinue'\n"
          + "Add-Type -AssemblyName System.Windows.Forms\n"
          + "Add-Type -AssemblyName System.Drawing\n"
          + "[Console]::Out.WriteLine('ready')\n"
          + "while ($true) {\n"
          + "  $path = [Console]::In.ReadLine()\n"
          + "  if ($path -eq $null) { break }\n"
          + "  try {\n"
          // raw|width|height|file[|dry]: the screenshot's own pixels (BGRA, rows top down), no PNG to encode or decode
          + "    if ($path.StartsWith('raw|')) {\n"
          + "      $p = $path.Split('|')\n"
          + "      $w = [int]$p[1]; $h = [int]$p[2]\n"
          + "      $pixels = [System.IO.File]::ReadAllBytes($p[3])\n"
          + "      $bitmap = New-Object System.Drawing.Bitmap($w, $h, [System.Drawing.Imaging.PixelFormat]::Format32bppRgb)\n"
          + "      $lock = $bitmap.LockBits((New-Object System.Drawing.Rectangle(0, 0, $w, $h)), [System.Drawing.Imaging.ImageLockMode]::WriteOnly, $bitmap.PixelFormat)\n"
          + "      [System.Runtime.InteropServices.Marshal]::Copy($pixels, 0, $lock.Scan0, [Math]::Min($pixels.Length, $lock.Stride * $h))\n"
          + "      $bitmap.UnlockBits($lock)\n"
          + "      if ($p.Length -lt 5) {\n"
          + "        $data = New-Object System.Windows.Forms.DataObject\n"
          + "        $data.SetImage($bitmap)\n"
          + "        [System.Windows.Forms.Clipboard]::SetDataObject($data, $true)\n"
          + "      }\n"
          + "      $bitmap.Dispose()\n"
          + "      [System.IO.File]::Delete($p[3])\n"
          + "      [Console]::Out.WriteLine('ok')\n"
          + "      continue\n"
          + "    }\n"
          + "    $bytes = [System.IO.File]::ReadAllBytes($path)\n"
          + "    $picture = [System.Drawing.Image]::FromStream((New-Object System.IO.MemoryStream(,$bytes)))\n"
          + "    $data = New-Object System.Windows.Forms.DataObject\n"
          + "    $data.SetImage($picture)\n"
          + "    $data.SetData('PNG', $false, (New-Object System.IO.MemoryStream(,$bytes)))\n"
          + "    [System.Windows.Forms.Clipboard]::SetDataObject($data, $true)\n"
          + "    $picture.Dispose()\n"
          + "    [Console]::Out.WriteLine('ok')\n"
          + "  } catch {\n"
          + "    [Console]::Out.WriteLine('error ' + $_.Exception.Message)\n"
          + "  }\n"
          + "}\n";

  private static Process process;
  private static BufferedWriter in;
  private static BufferedReader out;

  private ClipboardServer() {}

  static boolean windows() {
    return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
  }

  /** Starts the helper if it is not running (called with the first screenshot, so the first Copy is fast too). */
  static synchronized void warm() {
    try {
      start();
    } catch (Throwable ignored) {
      // Copy falls back to a one-off PowerShell
    }
  }

  private static void start() throws IOException {
    if (process != null && process.isAlive()) return;
    String encoded = Base64.getEncoder().encodeToString(SCRIPT.getBytes(StandardCharsets.UTF_16LE));
    ProcessBuilder pb = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-STA",
        "-WindowStyle", "Hidden", "-ExecutionPolicy", "Bypass", "-EncodedCommand", encoded);
    pb.redirectErrorStream(true);
    process = pb.start();
    in = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
    out = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8));
    // PowerShell may print other lines first ("#< CLIXML" progress records on its first run): wait for "ready"
    String first = out.readLine();
    for (int skipped = 0; first != null && !first.trim().endsWith("ready") && skipped < 20; skipped++) first = out.readLine();
    if (first == null || !first.trim().endsWith("ready")) {
      process.destroy();
      process = null;
      throw new IOException("the clipboard helper did not start");
    }
  }

  /**
   * Copies a picture still in memory (2026-12-04, owner: "screenshots take way too long to copy"). Encoding a full-size
   * PNG in Java, then decoding it again in the helper, took most of a second; the pixels are handed over as they are
   * instead: written to a temporary file in the helper's bitmap layout and turned into the clipboard picture directly.
   * {@code dry} does everything but touch the clipboard (timing tests).
   */
  static void copyPixels(java.awt.image.RenderedImage image, boolean dry) throws IOException {
    int w = image.getWidth(), h = image.getHeight();
    java.awt.image.BufferedImage buffered = image instanceof java.awt.image.BufferedImage ? (java.awt.image.BufferedImage) image : null;
    int[] argb = null;
    if (buffered != null && (buffered.getType() == java.awt.image.BufferedImage.TYPE_INT_RGB || buffered.getType() == java.awt.image.BufferedImage.TYPE_INT_ARGB)
        && buffered.getRaster().getDataBuffer() instanceof java.awt.image.DataBufferInt && buffered.getRaster().getNumDataElements() == 1
        && buffered.getRaster().getDataBuffer().getSize() == w * h) {
      argb = ((java.awt.image.DataBufferInt) buffered.getRaster().getDataBuffer()).getData();
    } else {
      if (buffered == null) {
        buffered = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_RGB);
        buffered.createGraphics().drawRenderedImage(image, new java.awt.geom.AffineTransform());
      }
      argb = buffered.getRGB(0, 0, w, h, null, 0, w);
    }
    File temp = File.createTempFile("luka-shot-", ".bgra");
    temp.deleteOnExit();
    // an int 0xAARRGGBB stored little-endian is the bytes B, G, R, A: the helper's 32-bit bitmap layout
    java.nio.ByteBuffer bytes = java.nio.ByteBuffer.allocateDirect(w * h * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN);
    bytes.asIntBuffer().put(argb, 0, w * h);
    try (java.nio.channels.FileChannel channel = java.nio.channels.FileChannel.open(temp.toPath(),
        java.nio.file.StandardOpenOption.WRITE, java.nio.file.StandardOpenOption.TRUNCATE_EXISTING)) {
      while (bytes.hasRemaining()) channel.write(bytes);
    }
    send("raw|" + w + "|" + h + "|" + temp.getAbsolutePath() + (dry ? "|dry" : ""));
  }

  /** Copies a PNG file to the clipboard. */
  static synchronized void copy(File file) throws IOException {
    send(file.getAbsolutePath());
  }

  private static synchronized void send(String line) throws IOException {
    start();
    in.write(line);
    in.newLine();
    in.flush();
    String answer = out.readLine();
    for (int skipped = 0; answer != null && !answer.trim().equals("ok") && !answer.trim().startsWith("error") && skipped < 20; skipped++) {
      answer = out.readLine(); // stray progress / CLIXML lines
    }
    if (answer == null) {
      process = null;
      throw new IOException("the clipboard helper stopped");
    }
    if (!answer.trim().equals("ok")) throw new IOException(answer.trim().replaceFirst("^error ", ""));
  }
}
