package dev.cbui.gui;

/**
 * Two-step confirm for actions that cannot be undone (quit, remove a friend or account, reset, all off): the first click arms
 * the action for {@link #WINDOW_MS}, while its button says it wants a second click; a second click within that time runs it.
 * One per screen; arming another action disarms the first.
 */
public final class TwoStep {
  static final long WINDOW_MS = 3000;
  /** The label shown on an armed button. */
  static final String SURE = "Sure? Click again";

  private Object key;
  private long armedAt;

  /** True when this click confirms the action (it was armed less than 3 s ago); otherwise arms it and returns false. */
  public boolean click(Object action) {
    long now = System.currentTimeMillis();
    if (armed(action)) {
      key = null;
      return true;
    }
    key = action;
    armedAt = now;
    return false;
  }

  /** True while the action waits for its second click. */
  public boolean armed(Object action) {
    return key != null && key.equals(action) && System.currentTimeMillis() - armedAt < WINDOW_MS;
  }

  public void reset() {
    key = null;
  }
}
