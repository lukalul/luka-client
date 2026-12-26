package dev.cbui.gui.onyx;

import dev.cbui.Cbui;
import dev.cbui.account.AccountStore;
import dev.cbui.account.MicrosoftAuth;
import dev.cbui.gui.TwoStep;
import dev.luka.compat.GlStateManager;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * The accounts: a click plays as one, below the list a Microsoft account is added (a code to enter on Microsoft's page, as in
 * the launcher) or an offline name. The list is the launcher's own ({@link AccountStore}).
 */
public final class OnyxAccounts extends GuiScreen {
  private static final float PANEL_W = 460, ROW_H = 52, HEAD = 64, FOOT = 142;
  private static final int RED = 0xFFFF6B6B;

  private static final class Hit {
    final float x, y, w, h;
    final Runnable action;
    Hit(float x, float y, float w, float h, Runnable action) { this.x = x; this.y = y; this.w = w; this.h = h; this.action = action; }
  }

  /** The account being signed in again, also while the screen is closed and opened; null when none is. */
  private static volatile String switching;

  private final GuiScreen parent;
  private final ConcurrentLinkedQueue<Runnable> handedOver = new ConcurrentLinkedQueue<>();
  private final TwoStep removeConfirm = new TwoStep();
  private List<Hit> hits = new ArrayList<>();
  private AccountStore store;
  /** The list as drawn: the store's own changes while another thread signs in. */
  private List<AccountStore.Account> accounts = new ArrayList<>();
  private String name = "", message = "";
  private boolean focus, bad;
  private float px, py, scroll, scrollTo, listX, listY, listW, room = 1, content;
  private boolean barHeld;
  private float barGrip;
  private long last;
  /** Microsoft's code and page while someone signs in; the number tells an old try from the present one. */
  private boolean signingIn;
  private String code = "", url = "";
  private volatile int attempt;

  public OnyxAccounts(GuiScreen parent) {
    this.parent = parent;
  }

  // ---- screen

  @Override public void initGui() {
    Keyboard.enableRepeatEvents(true);
    if (store != null) return;
    try {
      store = new AccountStore();
      accounts = new ArrayList<>(store.all());
      // the account in use is in view when the screen opens
      for (int i = 0; i < accounts.size(); i++) if (store.isActive(accounts.get(i))) scroll = scrollTo = Math.max(0, (i - 2) * ROW_H);
    } catch (Throwable error) {
      Cbui.reportOnce("accounts", error);
      mc.displayGuiScreen(parent);
    }
  }

  @Override public void onGuiClosed() {
    Keyboard.enableRepeatEvents(false);
    attempt++;
    signingIn = false;
  }

  @Override public boolean doesGuiPauseGame() {
    return false;
  }

  private void hit(float x, float y, float w, float h, Runnable action) {
    hits.add(new Hit(x, y, w, h, action));
  }

  /** A press inside the list: only what is in view counts. */
  private void rowHit(float x, float y, float w, float h, Runnable action) {
    float y0 = Math.max(y, listY), y1 = Math.min(y + h, listY + room);
    if (y1 > y0) hit(x, y0, w, y1 - y0, action);
  }

  private boolean over(float x, float y, float w, float h) {
    return Onyx.inside(px, py, x, y, w, h);
  }

  @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
    try {
      for (Runnable r; (r = handedOver.poll()) != null; ) r.run();
      if (mc.theWorld == null && parent instanceof dev.cbui.gui.LukaMainMenu) {
        GlStateManager.disableAlpha();
        ((dev.cbui.gui.LukaMainMenu) parent).drawBackdrop(width, height, partialTicks);
        GlStateManager.enableAlpha();
        drawRect(0, 0, width, height, 0x99000000);
      } else if (mc.theWorld == null) drawGradientRect(0, 0, width, height, 0xFF0B0B0B, 0xFF000000);
      draw(mouseX, mouseY);
    } catch (Throwable error) {
      Onyx.recover();
      Cbui.reportOnce("accounts draw", error);
      mc.displayGuiScreen(parent);
    }
  }

  private void draw(int mouseX, int mouseY) {
    long now = System.currentTimeMillis();
    float dt = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1000f);
    last = now;
    px = Onyx.units(mouseX);
    py = Onyx.units(mouseY);
    boolean blink = (now / 500) % 2 == 0;
    Onyx.begin();
    Onyx.Theme th = Onyx.theme();
    float sw = Onyx.width(), sh = Onyx.height();
    if (mc.theWorld != null) Onyx.rect(0, 0, sw, sh, th.dim);
    hits = new ArrayList<>();
    content = accounts.size() * ROW_H;
    float w = Math.min(PANEL_W, sw - 24);
    float h = Math.max(HEAD + FOOT + 2 * ROW_H, Math.min(Math.min(640, sh - 40), HEAD + FOOT + Math.max(4 * ROW_H, content)));
    float x = (sw - w) / 2, y = (sh - h) / 2;
    Onyx.panel(th, x, y, w, h, th.r);
    hit(x, y, w, h, null);

    boolean back = over(x + 12, y + 14, 160, 32);
    Onyx.backArrow(x + 26, y + 31, back ? th.text : th.muted);
    Onyx.text("Accounts", x + 42, y + 19, 18, true, th.text);
    hit(x + 12, y + 14, 160, 32, this::close);
    Onyx.right(accounts.size() == 1 ? "1 account" : accounts.size() + " accounts", x + w - 20, y + 23, 12.5f, false, th.muted);

    if (signingIn) signIn(th, x, y + HEAD, w, h - HEAD);
    else {
      list(th, x + 10, y + HEAD, w - 20, h - HEAD - FOOT, dt);
      foot(th, x + 20, y + h - FOOT, w - 40, blink);
    }
    Onyx.end();
  }

  private float limit() {
    return Math.max(0, content - room);
  }

  private void list(Onyx.Theme th, float x, float y, float w, float h, float dt) {
    listX = x;
    listY = y;
    listW = w;
    room = h;
    scrollTo = Math.max(0, Math.min(limit(), scrollTo));
    scroll = Math.max(0, Math.min(limit(), scroll + (scrollTo - scroll) * (barHeld ? 1 : Math.min(1, dt * 16))));
    float rows = limit() > 0 ? w - 14 : w;
    Onyx.clip(x, y, w, h);
    boolean inList = over(x, y, rows, h) && !barHeld;
    for (int i = 0; i < accounts.size(); i++) {
      float ry = y + i * ROW_H - scroll;
      if (ry + ROW_H >= y && ry <= y + h) row(th, accounts.get(i), x, ry, rows, inList);
    }
    if (limit() > 0) {
      boolean live = barHeld || over(x + w - 14, y, 14, h);
      Onyx.round(x + w - 7, y, 6, h, 3, Onyx.fade(th.off, 0.5f));
      Onyx.round(x + w - 7, handleTop(), 6, handle(), 3, live ? th.accent : th.muted);
    }
    Onyx.unclip();
  }

  private void row(Onyx.Theme th, final AccountStore.Account a, float x, float y, float w, boolean inList) {
    boolean active = store.isActive(a), hover = inList && over(x, y, w, ROW_H - 4);
    if (active) {
      Onyx.round(x, y, w, ROW_H - 4, th.rs, Onyx.alpha(th.accent, 0x2E));
      Onyx.round(x, y + 14, 3, 20, 1.5f, th.accent);
    } else if (hover) Onyx.round(x, y, w, ROW_H - 4, th.rs, th.selected);
    OnyxFriends.face(a.microsoft() ? dashed(a.uuid) : "", a.name, x + 12, y + 9, 30);
    final boolean busy = switching != null;
    boolean signing = busy && a.microsoft() && a.uuid.equals(switching);
    boolean removable = hover && !active && !busy && accounts.size() > 1;
    float text = w - 56 - (removable ? 96 : 12);
    Onyx.text(Onyx.fit(a.name, 14, true, text), x + 54, y + 7, 14, true, th.text);
    String kind = a.microsoft() ? "Microsoft" : "Offline";
    Onyx.text(signing ? "Signing in..." : kind, x + 54, y + 26, 12, false, th.muted);
    if (active) Onyx.text("In use", x + 54 + Onyx.width(kind, 12, false) + 10, y + 26, 12, true, th.accent);
    if (!busy && !active) rowHit(x, y, w, ROW_H - 4, () -> play(a));
    if (!removable) return;
    final String key = a.type + ":" + a.uuid + ":" + a.name;
    boolean sure = removeConfirm.armed(key), hot = over(x + w - 92, y + 9, 82, 30);
    Onyx.button(th, x + w - 92, y + 9, 82, 30, "", false, hot);
    Onyx.label(sure ? "Remove?" : "Remove", x + w - 92, y + 9, 82, 30, 13, true, sure ? RED : th.text);
    rowHit(x + w - 92, y + 9, 82, 30, () -> {
      if (!removeConfirm.click(key)) return;
      store.remove(a);
      refresh();
      say("Removed " + a.name, false);
    });
  }

  private void foot(Onyx.Theme th, float x, float y, float w, boolean blink) {
    boolean busy = switching != null;
    Onyx.text(Onyx.fit(message.isEmpty() ? "Pick the account you want to play as" : message, 12.5f, false, w), x, y + 8, 12.5f, false, bad && !message.isEmpty() ? RED : th.muted);
    Onyx.button(th, x, y + 34, w, 40, "Add Microsoft account", true, !busy && over(x, y + 34, w, 40));
    if (!busy) hit(x, y + 34, w, 40, this::startMicrosoft);
    float fw = w - 98;
    Onyx.field(th, x, y + 84, fw, 38, name, "Offline name", focus, blink);
    hit(x, y + 84, fw, 38, () -> focus = true);
    Onyx.button(th, x + fw + 8, y + 84, 90, 38, "Add", false, !busy && over(x + fw + 8, y + 84, 90, 38));
    if (!busy) hit(x + fw + 8, y + 84, 90, 38, this::addName);
  }

  /** In place of the list: what to do on Microsoft's page. */
  private void signIn(Onyx.Theme th, float x, float y, float w, float h) {
    float cx = x + w / 2, cy = y + h / 2 - 20;
    if (code.isEmpty()) Onyx.centred("Asking Microsoft for a code...", cx, cy - 30, 15, true, th.text);
    else {
      Onyx.centred("Your browser opened Microsoft's page", cx, cy - 112, 15, true, th.text);
      Onyx.centred(Onyx.fit("If it asks for a code, enter this one. It is on your clipboard.", 12.5f, false, w - 40), cx, cy - 88, 12.5f, false, th.muted);
      Onyx.round(cx - 130, cy - 56, 260, 62, th.rs, th.field);
      Onyx.outline(cx - 130, cy - 56, 260, 62, th.rs, 1, th.line);
      Onyx.centred(code, cx, cy - 41, 28, true, th.text);
      Onyx.centred(Onyx.fit(url, 12, false, w - 40), cx, cy + 18, 12, false, th.muted);
      Onyx.button(th, cx - 130, cy + 46, 126, 38, "Copy code", false, over(cx - 130, cy + 46, 126, 38));
      hit(cx - 130, cy + 46, 126, 38, () -> setClipboardString(code));
      Onyx.button(th, cx + 4, cy + 46, 126, 38, "Open page", false, over(cx + 4, cy + 46, 126, 38));
      hit(cx + 4, cy + 46, 126, 38, this::openPage);
    }
    Onyx.centred(Onyx.fit(message, 12.5f, false, w - 40), cx, cy + 98, 12.5f, false, th.muted);
    float by = y + h - 58;
    Onyx.button(th, x + 20, by, w - 40, 38, "Cancel", false, over(x + 20, by, w - 40, 38));
    hit(x + 20, by, w - 40, 38, this::cancel);
  }

  // ---- the scroll bar

  private float handle() {
    return Math.max(28, room * room / content);
  }

  private float handleTop() {
    return listY + (room - handle()) * scroll / limit();
  }

  private void moveBar(float y) {
    float way = room - handle();
    scrollTo = scroll = way <= 0 ? 0 : Math.max(0, Math.min(limit(), (y - barGrip - listY) * limit() / way));
  }

  // ---- actions

  private void say(String text, boolean problem) {
    message = text == null ? "" : text;
    bad = problem;
  }

  private void refresh() {
    accounts = new ArrayList<>(store.all());
  }

  private void play(final AccountStore.Account a) {
    if (!a.microsoft()) {
      boolean ok = store.switchTo(a);
      refresh();
      say(ok ? "Playing as " + a.name : "Could not switch the account", !ok);
      return;
    }
    switching = a.uuid;
    say("Signing in as " + a.name + "...", false);
    Thread t = new Thread(() -> {
      String answer = "Could not switch the account";
      try {
        answer = store.switchToMicrosoft(a);
      } finally {
        switching = null;
        final String text = answer;
        handedOver.add(() -> {
          refresh();
          say(text, !text.startsWith("Playing as "));
        });
      }
    }, "luka-account-switch");
    t.setDaemon(true);
    t.start();
  }

  private void addName() {
    String wanted = name.trim();
    if (wanted.length() < 3) {
      say("A name needs 3 to 16 letters, numbers or _", true);
      focus = true;
      return;
    }
    AccountStore.Account a = store.addOffline(wanted);
    name = "";
    play(a);
    show(a);
  }

  private void show(AccountStore.Account a) {
    int i = accounts.indexOf(a);
    if (i < 0) return;
    content = accounts.size() * ROW_H;
    scrollTo = Math.max(0, Math.min(limit(), (i + 0.5f) * ROW_H - room / 2));
  }

  private void startMicrosoft() {
    final MicrosoftAuth auth = new MicrosoftAuth(store.clientId(), store.liveFlow());
    final boolean linked = store.liveFlow(); // this flow puts the code in the link, so nothing has to be typed
    final int mine = ++attempt;
    signingIn = true;
    focus = false;
    code = url = "";
    say("", false);
    Thread t = new Thread(() -> {
      try {
        final MicrosoftAuth.Session session = auth.signIn((c, u) -> present(mine, () -> {
          code = c;
          url = u;
          page = linked ? u + "?otc=" + c : u;
          setClipboardString(c);
          openPage();
        }), text -> present(mine, () -> say(text, false)), () -> attempt != mine);
        present(mine, () -> {
          AccountStore.Account a = store.addMicrosoft(session);
          signingIn = false;
          refresh();
          show(a);
          say("Playing as " + a.name, false);
        });
      } catch (Throwable error) {
        present(mine, () -> {
          signingIn = false;
          say(String.valueOf(error.getMessage()), true);
        });
      }
    }, "luka-ms-login");
    t.setDaemon(true);
    t.start();
  }

  /** On the game's thread, unless that sign-in was cancelled meanwhile. */
  private void present(int mine, Runnable what) {
    handedOver.add(() -> { if (attempt == mine) what.run(); });
  }

  private void cancel() {
    attempt++;
    signingIn = false;
    say("Sign-in cancelled", false);
  }

  private String page = "";

  /** The JVM is headless, so java.awt.Desktop is not available: the system opens the address. */
  private void openPage() {
    try {
      String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
      if (os.contains("win")) new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", page).start();
      else if (os.contains("mac")) new ProcessBuilder("open", page).start();
      else new ProcessBuilder("xdg-open", page).start();
    } catch (Throwable ignored) {
      // the address is on screen
    }
  }

  private void close() {
    mc.displayGuiScreen(parent);
  }

  private static String dashed(String uuid) {
    return uuid.length() != 32 ? uuid : uuid.substring(0, 8) + '-' + uuid.substring(8, 12) + '-' + uuid.substring(12, 16) + '-' + uuid.substring(16, 20) + '-' + uuid.substring(20);
  }

  // ---- input

  @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
    if (button != 0) return;
    try {
      px = Onyx.units(mouseX);
      py = Onyx.units(mouseY);
      barHeld = !signingIn && limit() > 0 && over(listX + listW - 14, listY, 14, room);
      if (barHeld) {
        float top = handleTop();
        barGrip = py >= top && py < top + handle() ? py - top : handle() / 2;
        moveBar(py);
        return;
      }
      focus = false;
      for (int i = hits.size() - 1; i >= 0; i--) {
        Hit h = hits.get(i);
        if (!over(h.x, h.y, h.w, h.h)) continue;
        if (h.action == null) return;
        mc.getSoundHandler().playSound(net.minecraft.client.audio.PositionedSoundRecord.createPositionedSoundRecord(new ResourceLocation("gui.button.press"), 1.0f));
        h.action.run();
        return;
      }
      if (!signingIn) close(); // beside the panel
    } catch (Throwable error) {
      Cbui.reportOnce("accounts click", error);
    }
  }

  @Override protected void mouseClickMove(int mouseX, int mouseY, int button, long since) {
    if (barHeld) moveBar(Onyx.units(mouseY));
  }

  @Override protected void mouseReleased(int mouseX, int mouseY, int state) {
    super.mouseReleased(mouseX, mouseY, state);
    if (state >= 0) barHeld = false;
  }

  @Override public void handleMouseInput() {
    super.handleMouseInput();
    int wheel = Mouse.getEventDWheel();
    if (wheel != 0 && !signingIn) scrollTo -= Math.signum(wheel) * ROW_H;
  }

  @Override protected void keyTyped(char c, int key) {
    if (key == Keyboard.KEY_ESCAPE) {
      if (signingIn) cancel();
      else close();
      return;
    }
    if (signingIn) return;
    if (key == Keyboard.KEY_NEXT || key == Keyboard.KEY_PRIOR) scrollTo += (key == Keyboard.KEY_NEXT ? 1 : -1) * room * 0.8f;
    else if (key == Keyboard.KEY_UP || key == Keyboard.KEY_DOWN) scrollTo += (key == Keyboard.KEY_DOWN ? 1 : -1) * ROW_H;
    if (!focus) return;
    if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
      if (switching == null) addName();
    } else if (key == Keyboard.KEY_BACK) {
      if (!name.isEmpty()) name = name.substring(0, name.length() - 1);
    } else {
      String add = key == Keyboard.KEY_V && isCtrlKeyDown() ? getClipboardString() : String.valueOf(c);
      for (int i = 0; i < add.length() && name.length() < 16; i++) {
        char ch = add.charAt(i);
        if (ch >= 'a' && ch <= 'z' || ch >= 'A' && ch <= 'Z' || ch >= '0' && ch <= '9' || ch == '_') name += ch;
      }
    }
  }
}
