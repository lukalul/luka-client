package dev.cbui.feature.labels;

public final class PingLineChecks {
  private PingLineChecks() {}

  public static void run() {
    same("\u00a7a43 ms", PingLine.text(43, 0xFF55FF55));
    same("\u00a7e120 ms", PingLine.text(120, 0xFFFFFF55));
    same("\u00a7c999 ms", PingLine.text(999, 0xFFFF5555));
    same("\u00a7c1000 ms", PingLine.text(1000, 0xFFFF5555));
    same("\u00a7c43 ms", PingLine.text(43, 0xFFFF5555)); // the limits were moved: not the colour kept from before
    same(null, PingLine.text(0, 0xFF55FF55));
    same(null, PingLine.text(-1, 0xFFAAAAAA));
    if (PingLine.text(43, 0xFF55FF55) != PingLine.text(43, 0xFF55FF55)) throw new AssertionError("made again every frame");
  }

  private static void same(String want, String is) {
    if (want == null ? is != null : !want.equals(is)) throw new AssertionError("ping line: " + is + " instead of " + want);
  }
}
