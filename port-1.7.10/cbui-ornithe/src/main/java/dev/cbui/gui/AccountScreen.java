package dev.cbui.gui;

import dev.cbui.Cbui;
import dev.cbui.account.AccountStore;
import dev.cbui.account.MicrosoftAuth;
import dev.cbui.font.Fonts;
import dev.cbui.render.Draw;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import org.lwjgl.input.Keyboard;

/**
 * Account switcher: pick an account, add a Microsoft account (device-code sign-in, the same flow as the launcher) or an offline
 * name, remove one. The list is shared with the launcher.
 */
public final class AccountScreen extends GuiScreen {
  private static final int ROW = 22, PANEL_W = 270;
  private final GuiScreen parent;
  private AccountStore store;
  private GuiTextField nameField;
  private volatile String message = "";
  private volatile String deviceCode = "", deviceUrl = "";
  private volatile boolean signingIn;
  private volatile int attempt;
  private int top;
  /** The first account shown: a long list scrolls inside the panel. */
  private int first;
  private boolean draggingBar;
  /** Removing an account takes a second click on its x within 3 s. */
  private final TwoStep removeConfirm = new TwoStep();

  public AccountScreen(GuiScreen parent) {
    this.parent = parent;
  }

  @Override
  public void initGui() {
    try {
      store = new AccountStore();
      Keyboard.enableRepeatEvents(true);
      nameField = new GuiTextField(fontRendererObj, width / 2 - PANEL_W / 2 + 10, 0, PANEL_W - 70, 16);
      nameField.setMaxStringLength(16);
      nameField.setFocused(true);
      showActive();
    } catch (Throwable error) {
      Cbui.reportOnce("account screen", error);
      mc.displayGuiScreen(parent);
    }
  }

  @Override
  public void onGuiClosed() {
    Keyboard.enableRepeatEvents(false);
    attempt++;
  }

  private int panelHeight() {
    return 44 + shown() * ROW + 100;
  }

  /** How many accounts fit into the panel. */
  private int shown() {
    return Math.min(store.all().size(), Math.max(2, (height - 20 - 144) / ROW));
  }

  private int lastFirst() {
    return Math.max(0, store.all().size() - shown());
  }

  private void scrollTo(int row) {
    first = Math.max(0, Math.min(lastFirst(), row));
  }

  /** The account in use is in view when the screen opens. */
  private void showActive() {
    java.util.List<AccountStore.Account> all = store.all();
    for (int i = 0; i < all.size(); i++) if (store.isActive(all.get(i))) scrollTo(i - shown() / 2);
  }

  private boolean overBar(int mouseX, int mouseY) {
    int right = width / 2 + PANEL_W / 2;
    return lastFirst() > 0 && Draw.inside(mouseX, mouseY, right - 8, top + 34, 8, shown() * ROW);
  }

  private void dragBar(int mouseY) {
    int all = store.all().size(), track = shown() * ROW - 3;
    scrollTo(Math.round((mouseY - top - 34) / (float) track * all - shown() / 2f));
  }

  @Override
  public void handleMouseInput() {
    super.handleMouseInput();
    int wheel = org.lwjgl.input.Mouse.getEventDWheel();
    if (wheel != 0 && store != null) scrollTo(first + (wheel > 0 ? -1 : 1));
  }

  @Override
  protected void mouseClickMove(int mouseX, int mouseY, int button, long since) {
    if (draggingBar) dragBar(mouseY);
  }

  @Override
  public void drawScreen(int mouseX, int mouseY, float partialTicks) {
    try {
      drawGradientRect(0, 0, width, height, 0xB0100C13, 0xE017121C);
      int h = panelHeight();
      int x = width / 2 - PANEL_W / 2;
      top = Math.max(10, height / 2 - h / 2);
      Draw.rounded(x - 1, top - 1, x + PANEL_W + 1, top + h + 1, 8, 0xFF3A2C52);
      Draw.rounded(x, top, x + PANEL_W, top + h, 8, 0xF50B0910);
      Fonts.bold(14).drawString("ACCOUNTS", x + 12, top + 10, 0xFFD9C2FF);
      int y = top + 34;
      scrollTo(first);
      if (!org.lwjgl.input.Mouse.isButtonDown(0)) draggingBar = false;
      for (AccountStore.Account account : new java.util.ArrayList<>(store.all()).subList(first, first + shown())) {
        boolean active = store.isActive(account);
        boolean hover = Draw.inside(mouseX, mouseY, x + 8, y, PANEL_W - 16, ROW - 3);
        Draw.rounded(x + 8, y, x + PANEL_W - 8, y + ROW - 3, 5, active ? 0xFF3B2A57 : hover ? 0xFF2A2037 : 0xFF1B1524);
        if (active) Draw.rect(x + 8, y + 3, x + 10, y + ROW - 6, 0xFF9D4EDD);
        Fonts.regular(13).drawString(account.name, x + 18, y + 3, 0xFFFFFFFF);
        String tag = (account.microsoft() ? "Microsoft" : "Offline") + (active ? " - in use" : "");
        dev.cbui.font.LukaFontRenderer side = Fonts.regular(9);
        if (!removeConfirm.armed(key(account)))
          side.drawString(tag, x + PANEL_W - 34 - side.getStringWidth(tag), y + 6, active ? 0xFFB57BFF : 0xFF8C849A);
        if (store.all().size() > 1 && !active) {
          boolean over = Draw.inside(mouseX, mouseY, x + PANEL_W - 28, y + 2, 14, 14);
          boolean armed = removeConfirm.armed(key(account));
          Fonts.bold(13).drawString("x", x + PANEL_W - 24, y + 3, armed ? 0xFFFF5A6E : over ? 0xFFFF6B8A : 0xFF6F6580);
          if (armed) {
            dev.cbui.font.LukaFontRenderer small = Fonts.bold(9);
            small.drawString("REMOVE?", x + PANEL_W - 30 - small.getStringWidth("REMOVE?"), y + 6, 0xFFFF8A9A);
          }
        }
        y += ROW;
      }
      if (lastFirst() > 0) {
        int all = store.all().size(), track = shown() * ROW - 3, length = Math.max(12, track * shown() / all);
        int from = top + 34 + (track - length) * first / lastFirst();
        Draw.rounded(x + PANEL_W - 5, top + 34, x + PANEL_W - 2, top + 34 + track, 1, 0xFF1B1524);
        Draw.rounded(x + PANEL_W - 5, from, x + PANEL_W - 2, from + length, 1, draggingBar || overBar(mouseX, mouseY) ? 0xFFB574F0 : 0xFF6F6580);
      }
      y += 6;
      if (signingIn) {
        drawSignIn(x, y, mouseX, mouseY);
      } else {
        // add: a name field with ADD for offline accounts, and the Microsoft button
        dev.luka.compat.Compat.setPosition(nameField, dev.luka.compat.Compat.x(nameField), y + 2);
        nameField.drawTextBox();
        if (nameField.getText().isEmpty()) Fonts.regular(10).drawString("Offline name", x + 16, y + 6, 0xFF5E5670);
        boolean addHover = Draw.inside(mouseX, mouseY, x + PANEL_W - 54, y, 46, 20);
        Draw.rounded(x + PANEL_W - 54, y, x + PANEL_W - 8, y + 20, 5, addHover ? 0xFF3A2C52 : 0xFF2A2037);
        Fonts.bold(9).drawCentered("OFFLINE", x + PANEL_W - 31, y + 6, 0xFFD9C2FF);
        boolean msHover = Draw.inside(mouseX, mouseY, x + 8, y + 26, PANEL_W - 16, 20);
        Draw.rounded(x + 8, y + 26, x + PANEL_W - 8, y + 46, 5, msHover ? 0xFFB574F0 : 0xFF9D4EDD);
        Fonts.bold(10).drawCentered("ADD MICROSOFT ACCOUNT", x + PANEL_W / 2, y + 32, 0xFFFFFFFF);
        Fonts.regular(10).drawString(message.isEmpty() ? "Pick an account to play as it" : message, x + 10, y + 52, message.isEmpty() ? 0xFF6F6580 : 0xFFE9DDFB);
      }
      boolean doneHover = Draw.inside(mouseX, mouseY, x + PANEL_W / 2 - 40, top + h - 24, 80, 18);
      Draw.rounded(x + PANEL_W / 2 - 40, top + h - 24, x + PANEL_W / 2 + 40, top + h - 6, 5, doneHover ? 0xFF2F2540 : 0xFF241B33);
      Fonts.bold(10).drawCentered("DONE", x + PANEL_W / 2, top + h - 19, 0xFFD9C2FF);
    } catch (Throwable error) {
      Cbui.reportOnce("account screen draw", error);
      mc.displayGuiScreen(parent);
    }
  }

  private void drawSignIn(int x, int y, int mouseX, int mouseY) {
    String code = deviceCode, url = deviceUrl;
    if (code.isEmpty()) {
      Fonts.regular(11).drawString(message.isEmpty() ? "Contacting Microsoft..." : message, x + 12, y + 8, 0xFFE9DDFB);
    } else {
      Fonts.regular(10).drawString("Open " + url + " and enter:", x + 12, y, 0xFF8C849A);
      dev.cbui.font.LukaFontRenderer big = Fonts.bold(14);
      big.drawString(code, x + PANEL_W / 2f - big.getStringWidth(code) / 2f, y + 16, 0xFFFFFFFF);
      Fonts.regular(9).drawString("The code is on your clipboard. " + message, x + 12, y + 42, 0xFF6F6580);
    }
    boolean over = Draw.inside(mouseX, mouseY, x + PANEL_W - 70, y + 56, 62, 16);
    Draw.rounded(x + PANEL_W - 70, y + 56, x + PANEL_W - 8, y + 72, 5, over ? 0xFF3A2C52 : 0xFF2A2037);
    Fonts.bold(9).drawCentered("CANCEL", x + PANEL_W - 39, y + 60, 0xFFD9C2FF);
  }

  @Override
  protected void mouseClicked(int mouseX, int mouseY, int button) {
    try {
      draggingBar = button == 0 && overBar(mouseX, mouseY);
      if (draggingBar) dragBar(mouseY);
      if (button != 0 || draggingBar) return;
      int h = panelHeight();
      int x = width / 2 - PANEL_W / 2;
      int y = top + 34;
      if (Draw.inside(mouseX, mouseY, x + PANEL_W / 2 - 40, top + h - 24, 80, 18)) {
        mc.displayGuiScreen(parent);
        return;
      }
      int listBottom = y + shown() * ROW + 6;
      if (signingIn) {
        if (Draw.inside(mouseX, mouseY, x + PANEL_W - 70, listBottom + 56, 62, 16)) {
          attempt++;
          signingIn = false;
          deviceCode = "";
          message = "Sign-in cancelled";
        }
        return;
      }
      for (AccountStore.Account account : new java.util.ArrayList<>(store.all()).subList(first, first + shown())) {
        // while armed the REMOVE? label next to the x confirms too
        int reach = removeConfirm.armed(key(account)) ? 56 : 0;
        if (store.all().size() > 1 && !store.isActive(account) && Draw.inside(mouseX, mouseY, x + PANEL_W - 28 - reach, y + 2, 14 + reach, 14)) {
          if (!removeConfirm.click(key(account))) {
            message = "Click x again to remove " + account.name;
            return;
          }
          store.remove(account);
          message = "Removed " + account.name;
          return;
        }
        if (Draw.inside(mouseX, mouseY, x + 8, y, PANEL_W - 16, ROW - 3)) {
          switchTo(account);
          return;
        }
        y += ROW;
      }
      y += 6;
      if (Draw.inside(mouseX, mouseY, x + PANEL_W - 54, y, 46, 20)) {
        addName();
        return;
      }
      if (Draw.inside(mouseX, mouseY, x + 8, y + 26, PANEL_W - 16, 20)) {
        startMicrosoft();
        return;
      }
      nameField.mouseClicked(mouseX, mouseY, button);
    } catch (Throwable error) {
      Cbui.reportOnce("account screen click", error);
    }
  }

  /** Identifies an account across frames (the store hands out its list anew). */
  private static String key(AccountStore.Account account) {
    return account.type + ":" + account.uuid + ":" + account.name;
  }

  private void switchTo(final AccountStore.Account account) {
    if (!account.microsoft()) {
      message = store.switchTo(account) ? "Playing as " + account.name : "Could not switch the account";
      return;
    }
    message = "Signing in as " + account.name + "...";
    new Thread(() -> message = store.switchToMicrosoft(account), "luka-account-switch").start();
  }

  private void startMicrosoft() {
    final MicrosoftAuth auth = new MicrosoftAuth(store.clientId(), store.liveFlow());
    final int mine = ++attempt;
    signingIn = true;
    deviceCode = "";
    message = "";
    new Thread(() -> {
      try {
        MicrosoftAuth.Session session = auth.signIn((code, url) -> {
          deviceCode = code;
          deviceUrl = url;
          GuiScreen.setClipboardString(code);
          openBrowser(store.liveFlow() ? url + "?otc=" + code : url); // this flow puts the code in the link, so nothing has to be typed
        }, text -> { if (attempt == mine) message = text; }, () -> attempt != mine);
        if (attempt == mine) {
          AccountStore.Account account = store.addMicrosoft(session);
          message = "Playing as " + account.name;
        }
      } catch (Throwable error) {
        if (attempt == mine) message = String.valueOf(error.getMessage());
      } finally {
        if (attempt == mine) {
          deviceCode = "";
          signingIn = false;
        }
      }
    }, "luka-ms-login").start();
  }

  /** The JVM is headless, so java.awt.Desktop is not available: ask the system to open the address. */
  private static void openBrowser(String url) {
    try {
      String os = System.getProperty("os.name", "").toLowerCase();
      if (os.contains("win")) new ProcessBuilder("rundll32", "url.dll,FileProtocolHandler", url).start();
      else if (os.contains("mac")) new ProcessBuilder("open", url).start();
      else new ProcessBuilder("xdg-open", url).start();
    } catch (Throwable ignored) {
      // the address is on screen
    }
  }

  private void addName() {
    String name = nameField.getText().trim().replaceAll("[^A-Za-z0-9_]", "");
    if (name.length() < 3) {
      message = "A name needs 3 to 16 letters, numbers or _";
      return;
    }
    AccountStore.Account account = store.addOffline(name);
    store.switchTo(account);
    nameField.setText("");
    message = "Playing as " + account.name;
  }

  @Override
  protected void keyTyped(char typedChar, int keyCode) {
    if (keyCode == Keyboard.KEY_ESCAPE) {
      mc.displayGuiScreen(parent);
      return;
    }
    if (signingIn) return;
    if (keyCode == Keyboard.KEY_RETURN) {
      addName();
      return;
    }
    nameField.textboxKeyTyped(typedChar, keyCode);
  }

  @Override
  public void updateScreen() {
    if (nameField != null) nameField.updateCursorCounter();
  }

  @Override
  public boolean doesGuiPauseGame() {
    return false;
  }
}
