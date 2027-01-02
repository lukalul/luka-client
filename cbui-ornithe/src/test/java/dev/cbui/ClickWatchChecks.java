package dev.cbui;

/** {@link ClickWatch.Judge}: presses Windows saw and the game did not. */
final class ClickWatchChecks {
  private ClickWatchChecks() {}

  private static long now;

  /** One press of 100 ms and 400 ms of quiet, in ticks of 50 ms; seen: the game gets the event one tick after the press. */
  private static boolean press(ClickWatch.Judge j, boolean may, boolean seen) {
    boolean due = false;
    for (int i = 0; i < 10; i++) {
      now += 50;
      due |= j.tick(may, i < 2, seen && i == 1, now);
    }
    return due;
  }

  private static void is(boolean want, boolean got, String what) {
    if (want != got) throw new AssertionError("click watch: " + what);
  }

  static void run() {
    now = 1_000_000;
    ClickWatch.Judge j = new ClickWatch.Judge();
    is(false, press(j, true, false), "one lost press is not enough");
    is(false, press(j, true, false), "two lost presses are not enough");
    is(true, press(j, true, false), "the third lost press in a row is reported");
    for (int i = 0; i < 6; i++) is(false, press(j, true, false), "at most one report a minute");
    now += 60_000;
    is(true, press(j, true, false) | press(j, true, false) | press(j, true, false), "a minute later it is reported again");

    j = new ClickWatch.Judge();
    press(j, true, false);
    press(j, true, false);
    is(false, press(j, true, true), "a press that arrived is fine");
    is(false, press(j, true, false) | press(j, true, false), "and the count starts again");

    j = new ClickWatch.Judge();
    for (int i = 0; i < 5; i++) is(false, press(j, false, false), "nothing is judged while the game is not in front");
    // held down while the game comes to the front (the click that activated it): not a press
    now += 50;
    j.tick(false, true, false, now);
    for (int k = 0; k < 4; k++) {
      for (int i = 0; i < 10; i++) { now += 50; is(false, j.tick(true, true, false, now), "a held button is not a press"); }
      now += 50;
      j.tick(false, true, false, now);
    }
    // the event may come before Windows' state is asked
    j = new ClickWatch.Judge();
    for (int k = 0; k < 5; k++) {
      now += 50; is(false, j.tick(true, false, true, now), "early event");
      for (int i = 0; i < 9; i++) { now += 50; is(false, j.tick(true, i < 1, false, now), "an event one tick early counts"); }
    }
  }
}
