package dev.cbui.gui.servers;

import dev.cbui.gui.onyx.Onyx;
import dev.cbui.Cbui;
import dev.cbui.font.Fonts;
import dev.cbui.font.LukaFontRenderer;
import dev.cbui.gui.UiWidgets;
import dev.cbui.mixin.ServerSelectionListAccessor;
import dev.cbui.render.Draw;
import dev.cbui.social.ServerFriends;
import dev.luka.compat.GlStateManager;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.PositionedSoundRecord;
import net.minecraft.client.gui.GuiMultiplayer;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.ServerListEntryLanDetected;
import net.minecraft.client.gui.ServerListEntryNormal;
import net.minecraft.client.gui.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * luka's multiplayer server list (a compact grid server list, server list categories, or
 * both). Lives inside the vanilla multiplayer screen (ServerGridMultiplayerMixin) and draws the server area itself:
 * a grid of server tiles that fills the screen's width (or the vanilla single column), and category tabs in the header.
 * Each tile is drawn by the vanilla entry, so the ping, the icon, the player count, the hover tooltips, the join arrow
 * and the luka friends marker all work as before; the vanilla buttons below (Join, Edit, Delete, Add, ...) are untouched.
 *
 * Categories: "+" makes one; right-click a server (or drag it onto a tab) to put it in categories; right-click a tab to
 * rename, move or delete it. Stored by {@link ServerCategories}, never in servers.dat.
 */
public final class ServerGrid {
  /** What the mixin gives the grid: the screen's own buttons. */
  public interface Host {
    /** Runs the vanilla button with this id (1 join, 7 edit, 2 delete), if it is enabled. */
    void press(int buttonId);
  }

  private static final int TILE_H = 36, MIN_W = 200, MAX_W = 305, LIST_W = 305;
  private static final int ACCENT = 0xFFFFFFFF, MUTED = 0xFF9AA2AF;
  /** 1.7.10 draws no move arrows on the server icons (they came with 1.8): shift + arrow keys move instead. */
  private static final boolean MOVE_ARROWS = false;
  private static final int BTN_JOIN = 1, BTN_EDIT = 7, BTN_DELETE = 2;

  private static final class Tile {
    final int index;
    final net.minecraft.client.gui.GuiListExtended$IGuiListEntry entry;
    final ServerData data;
    int x, cy;

    Tile(int index, net.minecraft.client.gui.GuiListExtended$IGuiListEntry entry, ServerData data) {
      this.index = index;
      this.entry = entry;
      this.data = data;
    }
  }

  private static final class Hit {
    final float x, y, w, h;
    final String tab; // header tab: category name, "" for all servers, null for other buttons
    final Runnable left, right;

    Hit(float x, float y, float w, float h, String tab, Runnable left, Runnable right) {
      this.x = x;
      this.y = y;
      this.w = w;
      this.h = h;
      this.tab = tab;
      this.left = left;
      this.right = right;
    }

    boolean inside(int mx, int my) {
      return Draw.inside(mx, my, x, y, w, h);
    }
  }

  private static final class Item {
    final String label;
    final Boolean checked; // null: a plain action
    final boolean title, keepOpen;
    final Runnable action;

    Item(String label, Boolean checked, boolean title, boolean keepOpen, Runnable action) {
      this.label = label;
      this.checked = checked;
      this.title = title;
      this.keepOpen = keepOpen;
      this.action = action;
    }
  }

  private final GuiMultiplayer owner;
  private final Host host;
  private final Minecraft mc = Minecraft.getMinecraft();
  private ServerSelectionList list;
  private int width, height, top, bottom;

  private final List<Tile> tiles = new ArrayList<Tile>();
  private final List<Hit> header = new ArrayList<Hit>();
  private int cols = 1, cellW = LIST_W, gapX, gapY, left, total, contentH, scanY = -1;
  private float scroll;
  private float tabScroll, tabOverflow;
  private boolean revealTab = true;

  // scroll bar drag
  private boolean barDrag;
  private float barGrab;
  // tile drag (onto a category tab)
  private Tile pressed;
  private int pressX, pressY;
  private boolean dragging;

  // right-click menu
  private List<Item> menu;
  private float menuX, menuY, menuW;
  // name box (new / rename category)
  private GuiTextField field;
  private String renaming;
  private String addAfter; // server address to put into the new category
  private String fieldError = "";

  private String note = "";
  private long noteUntil;

  public ServerGrid(GuiMultiplayer owner, Host host) {
    this.owner = owner;
    this.host = host;
  }

  /** Off with -Dluka.vanillaServerList=true (the plain vanilla list). */
  public static boolean enabled() {
    return !Boolean.getBoolean("luka.vanillaServerList");
  }

  public void resize(ServerSelectionList list, int width, int height) {
    this.list = list;
    this.width = width;
    this.height = height;
    this.top = 32;
    this.bottom = height - 64;
    menu = null;
    barDrag = false;
    pressed = null;
    dragging = false;
    if (field != null) openField(renaming, addAfter, field.getText());
  }

  private ServerSelectionListAccessor access() {
    return (ServerSelectionListAccessor) list;
  }

  private int viewH() {
    return bottom - top;
  }

  private int pitch() {
    return TILE_H + gapY;
  }

  // ---------------------------------------------------------------- layout

  private void layout() {
    boolean grid = ServerCategories.grid();
    int avail = width - 28;
    String open = ServerCategories.open();
    if (grid) {
      gapX = 4;
      gapY = 4;
      cols = Math.max(1, (avail + gapX) / (MIN_W + gapX));
      // no more columns than servers shown: a few servers on a wide screen stay centred instead of hugging the left
      int shown = countShown(open);
      if (shown > 0) cols = Math.min(cols, shown);
      cellW = Math.min(MAX_W, (avail - (cols - 1) * gapX) / cols);
    } else {
      gapX = 0;
      gapY = 0;
      cols = 1;
      cellW = Math.min(LIST_W, avail);
    }
    total = cols * cellW + (cols - 1) * gapX;
    left = (width - total) / 2;

    tiles.clear();
    List<ServerListEntryNormal> internet = access().cbui$internet();
    int n = internet.size();
    int k = 0;
    for (int i = 0; i < n; i++) {
      ServerListEntryNormal e = internet.get(i);
      ServerData d = e.getServerData();
      if (open != null && (d == null || !ServerCategories.contains(open, d.serverIP))) continue;
      place(new Tile(i, e, d), k++, 0);
    }
    int rows = (k + cols - 1) / cols;
    contentH = rows * pitch();
    scanY = -1;
    if (open == null) {
      scanY = contentH;
      contentH += TILE_H;
      int base = contentH;
      List<ServerListEntryLanDetected> lan = access().cbui$lan();
      int j = 0;
      for (int i = 0; i < lan.size(); i++) place(new Tile(n + 1 + i, lan.get(i), null), j++, base);
      contentH += (j + cols - 1) / cols * pitch();
    }
    clampScroll();
  }

  private int countShown(String open) {
    List<ServerListEntryNormal> internet = access().cbui$internet();
    int n = 0;
    for (ServerListEntryNormal e : internet) {
      ServerData d = e.getServerData();
      if (open == null || d != null && ServerCategories.contains(open, d.serverIP)) n++;
    }
    return open == null ? Math.max(n, access().cbui$lan().size()) : n;
  }

  private void place(Tile t, int k, int base) {
    t.x = left + (k % cols) * (cellW + gapX);
    t.cy = base + (k / cols) * pitch();
    tiles.add(t);
  }

  private void clampScroll() {
    float max = Math.max(0, contentH + 4 - viewH());
    if (scroll > max) scroll = max;
    if (scroll < 0) scroll = 0;
  }

  private int screenY(Tile t) {
    return top + 4 + t.cy - Math.round(scroll);
  }

  private Tile tileAt(int mx, int my) {
    if (my < top || my >= bottom) return null;
    for (Tile t : tiles) {
      int y = screenY(t);
      if (mx >= t.x && mx < t.x + cellW && my >= y && my < y + TILE_H) return t;
    }
    return null;
  }

  private int selected() {
    return list.m_45423089();
  }

  // ---------------------------------------------------------------- drawing

  /** Draws the header tabs and the server area (in place of the vanilla list and title). */
  public void draw(int mouseX, int mouseY, float partialTicks) {
    try {
      layout();
      boolean blocked = menu != null || field != null;

      boolean inList = !blocked && !dragging && !barDrag && mouseY >= top && mouseY < bottom;
      int emx = inList ? mouseX : -9999, emy = inList ? mouseY : -9999;
      int sel = selected();
      UiWidgets.beginClip(0, top, width, viewH());
      try {
        ServerFriends.compact = cols > 1;
        for (Tile t : tiles) {
          int y = screenY(t);
          if (y + TILE_H < top || y > bottom) continue;
          boolean hover = inList && mouseX >= t.x && mouseX < t.x + cellW && mouseY >= y && mouseY < y + TILE_H;
          boolean isSel = t.index == sel;
          if (t.data != null && dev.cbui.gui.onyx.GameSkin.on()) {
            if (!t.data.f_94322754) ping(t, y);
            String tip = ServerTile.draw(t.data, t.x, y, cellW, TILE_H, isSel, hover, emx, emy);
            if (tip != null) owner.m_64437595(tip);
            continue;
          }
          if (isSel) {
            Draw.rounded(t.x, y, t.x + cellW, y + TILE_H, 5, 0x2EFFFFFF);
            UiWidgets.outline(t.x, y, t.x + cellW, y + TILE_H, 0xC8FFFFFF);
          } else {
            Draw.rounded(t.x, y, t.x + cellW, y + TILE_H, 5, hover ? 0x26FFFFFF : cols > 1 ? 0x12FFFFFF : 0x00000000);
          }
          GlStateManager.enableTexture2D();
          GlStateManager.color(1f, 1f, 1f, 1f);
          t.entry.drawEntry(t.index, t.x + 2, y + 2, cellW - 4, TILE_H, Tessellator.instance, emx, emy, hover);
        }
      } finally {
        ServerFriends.compact = false;
      }
      if (ServerTile.iconChanged) {
        ServerTile.iconChanged = false;
        owner.getServerList().saveServerList();
      }
      if (scanY >= 0 && dev.cbui.gui.onyx.GameSkin.on()) {
        Fonts.screen().drawString("Looking for games on your network...", left + 2, top + 8 + scanY - Math.round(scroll), 0xFFB4B9C4);
      } else if (scanY >= 0) {
        int y = top + 4 + scanY - Math.round(scroll);
        net.minecraft.client.gui.GuiListExtended$IGuiListEntry scan = access().cbui$scan();
        if (scan != null && y + TILE_H >= top && y <= bottom) {
          GlStateManager.enableTexture2D();
          GlStateManager.color(1f, 1f, 1f, 1f);
          scan.drawEntry(tiles.size(), left + 2, y, total - 4, TILE_H, Tessellator.instance, emx, emy, false);
        }
      }
      if (tiles.isEmpty() && ServerCategories.open() != null) {
        LukaFontRenderer font = Fonts.screen();
        float cy = top + viewH() / 2f - 12;
        font.drawCenteredWithShadow("No servers in " + ServerCategories.open() + " yet.", width / 2f, cy, 0xFFFFFFFF);
        font.drawCenteredWithShadow("Open All, then right-click a server or drag it onto this tab.", width / 2f, cy + 13, MUTED);
      }
      UiWidgets.endClip();
      GlStateManager.enableTexture2D();
      GlStateManager.color(1f, 1f, 1f, 1f);

      drawBar(mouseX, mouseY);
      drawHeader(mouseX, mouseY, blocked);
      if (!note.isEmpty() && System.currentTimeMillis() < noteUntil) {
        LukaFontRenderer font = Fonts.screen();
        float w = font.getStringWidth(note) + 14;
        Draw.rounded(width / 2f - w / 2, bottom - 20, width / 2f + w / 2, bottom - 6, 3, 0xE0141018);
        font.drawCentered(note, width / 2f, bottom - 17, 0xFFFFFFFF);
      }
      GlStateManager.enableTexture2D();
      GlStateManager.color(1f, 1f, 1f, 1f);
    } catch (Throwable error) {
      Cbui.reportOnce("server list grid", error);
    }
  }

  /** The game's own row starts the ping when it is drawn the first time: drawn once where nothing is let through. */
  private void ping(Tile t, int y) {
    UiWidgets.endClip();
    UiWidgets.beginClip(0, 0, 0, 0);
    t.entry.drawEntry(t.index, t.x + 2, y + 2, cellW - 4, TILE_H, Tessellator.instance, -9999, -9999, false);
    UiWidgets.endClip();
    UiWidgets.beginClip(0, top, width, viewH());
  }

  /** A tab or small button of the header: flat, the open one lit. */
  private static void tab(String label, float x, float y, float w, float h, boolean active, boolean hover) {
    Draw.rounded(x, y, x + w, y + h, 3.4f, active ? 0xFF000000 | Onyx.theme().primary : hover ? 0xF02B2D35 : 0xDC0E0F14);
    Fonts.screen().drawCentered(label, x + w / 2, y + (h - 9) / 2 + 0.5f, active ? Onyx.theme().primaryText : 0xFFF0F1F4);
  }

  private void drawBar(int mouseX, int mouseY) {
    int viewH = viewH();
    if (contentH + 4 <= viewH) return;
    float x = barX();
    float thumb = thumbH();
    float y = top + scroll * (viewH - thumb) / (contentH + 4 - viewH);
    Draw.rounded(x, top + 2, x + 4, bottom - 2, 2, 0x40000000);
    boolean hover = barDrag || Draw.inside(mouseX, mouseY, x - 2, top, 8, viewH);
    Draw.rounded(x, y, x + 4, y + thumb, 2, hover ? 0xD0FFFFFF : 0x80FFFFFF);
  }

  private float barX() {
    return Math.min(width - 7, left + total + 5);
  }

  private float thumbH() {
    int viewH = viewH();
    return Math.max(24, Math.min(viewH - 4, viewH * (float) viewH / (contentH + 4)));
  }

  private void dragBar(int mouseY) {
    int viewH = viewH();
    float thumb = thumbH();
    float range = viewH - thumb;
    if (range <= 0) return;
    scroll = (mouseY - top - barGrab) * (contentH + 4 - viewH) / range;
    clampScroll();
  }

  private void drawHeader(int mouseX, int mouseY, boolean blocked) {
    header.clear();
    LukaFontRenderer font = Fonts.screen();
    final String open = ServerCategories.open();
    List<String> names = ServerCategories.names();
    // the view switch, top right: grid and list
    final boolean grid = ServerCategories.grid();
    float bx = width - 40, by = 9;
    viewButton(bx, by, true, grid, mouseX, mouseY, blocked);
    viewButton(bx + 17, by, false, !grid, mouseX, mouseY, blocked);

    // the category tabs, centred (scrolled sideways with the wheel when they do not fit)
    List<String> labels = new ArrayList<String>();
    labels.add("All");
    labels.addAll(names);
    float gap = 3, plusW = 16;
    float sum = plusW;
    for (String l : labels) sum += font.getStringWidth(l) + 16 + gap;
    float room = width - 60 - 16;
    tabOverflow = Math.max(0, sum - room);
    if (tabScroll > tabOverflow) tabScroll = tabOverflow;
    float x = sum <= room ? (width - sum) / 2f : 16 - tabScroll;
    UiWidgets.beginClip(0, 0, (int) (room + 16), top);
    try {
      String dropOn = null;
      for (int i = 0; i < labels.size(); i++) {
        final String name = i == 0 ? null : labels.get(i);
        String label = labels.get(i);
        float w = font.getStringWidth(label) + 16;
        boolean active = name == null ? open == null : name.equals(open);
        if (active && revealTab && tabOverflow > 0) {
          // shown from the next frame on
          if (x < 16) tabScroll = Math.max(0, tabScroll - (16 - x) - 8);
          else if (x + w > room + 16 - plusW - gap) tabScroll = Math.min(tabOverflow, tabScroll + (x + w - (room + 16 - plusW - gap)) + 8);
        }
        boolean hover = !blocked && Draw.inside(mouseX, mouseY, x, by, w, 14) && mouseX < room + 16;
        if (dragging && hover && name != null) dropOn = name;
        boolean target = dragging && name != null;
        if (target) Draw.rounded(x - 1, by - 1, x + w + 1, by + 15, 8, hover ? 0x90FFFFFF : 0x40FFFFFF);
        tab(label, x, by, w, 14, active, hover && !dragging);
        Runnable select = new Runnable() {
          @Override public void run() { openTab(name); }
        };
        Runnable menuFor = name == null ? null : new Runnable() {
          @Override public void run() { tabMenu(name); }
        };
        header.add(new Hit(x, by, w, 14, name == null ? "" : name, select, menuFor));
        x += w + gap;
      }
      revealTab = false;
      boolean hoverPlus = !blocked && !dragging && Draw.inside(mouseX, mouseY, x, by, plusW, 14);
      tab("+", x, by, plusW, 14, false, hoverPlus);
      if (hoverPlus) owner.m_64437595("New category");
      header.add(new Hit(x, by, plusW, 14, null, new Runnable() {
        @Override public void run() { openField(null, null, ""); }
      }, null));
    } finally {
      UiWidgets.endClip();
    }
    if (dragging && pressed != null && pressed.data != null) {
      String label = pressed.data.serverName == null ? "" : pressed.data.serverName;
      float w = font.getStringWidth(label) + 12;
      Draw.rounded(mouseX + 6, mouseY - 4, mouseX + 6 + w, mouseY + 9, 3, 0xE8202024);
      font.drawString(label, mouseX + 12, mouseY - 2, 0xFFFFFFFF);
    }
  }

  private void viewButton(float x, float y, final boolean gridButton, boolean active, int mouseX, int mouseY, boolean blocked) {
    boolean hover = !blocked && !dragging && Draw.inside(mouseX, mouseY, x, y, 14, 14);
    Draw.rounded(x, y, x + 14, y + 14, 3.4f, active ? 0xFF000000 | Onyx.theme().primary : hover ? 0xF02B2D35 : 0xDC0E0F14);
    int c = active ? Onyx.theme().primaryText : 0xFFF0F1F4;
    if (gridButton) {
      // whole pixels: Draw.rect rounds, half-pixel gaps would close
      int ix = Math.round(x), iy = Math.round(y);
      Draw.rect(ix + 3, iy + 3, ix + 6, iy + 6, c);
      Draw.rect(ix + 8, iy + 3, ix + 11, iy + 6, c);
      Draw.rect(ix + 3, iy + 8, ix + 6, iy + 11, c);
      Draw.rect(ix + 8, iy + 8, ix + 11, iy + 11, c);
    } else {
      int ix = Math.round(x), iy = Math.round(y);
      Draw.rect(ix + 3, iy + 3, ix + 11, iy + 4, c);
      Draw.rect(ix + 3, iy + 6, ix + 11, iy + 7, c);
      Draw.rect(ix + 3, iy + 9, ix + 11, iy + 10, c);
    }
    if (hover) owner.m_64437595(gridButton ? "Grid" : "List");
    header.add(new Hit(x, y, 14, 14, null, new Runnable() {
      @Override public void run() {
        if (ServerCategories.grid() != gridButton) {
          ServerCategories.setGrid(gridButton);
          scroll = 0;
          layout();
          reveal(selected());
        }
      }
    }, null));
  }

  /** Menus and the name box, over the vanilla buttons and tooltips. */
  public void drawOverlay(int mouseX, int mouseY) {
    try {
      if (menu != null) drawMenu(mouseX, mouseY);
      if (field != null) drawField(mouseX, mouseY);
      GlStateManager.enableTexture2D();
      GlStateManager.color(1f, 1f, 1f, 1f);
    } catch (Throwable error) {
      Cbui.reportOnce("server list menu", error);
      menu = null;
      field = null;
    }
  }

  private static final int ITEM_H = 13;

  private void drawMenu(int mouseX, int mouseY) {
    LukaFontRenderer font = Fonts.screen();
    float h = menu.size() * ITEM_H + 4;
    Draw.rounded(menuX, menuY, menuX + menuW, menuY + h, 3.4f, 0xFA121216);
    float y = menuY + 2;
    for (Item item : menu) {
      boolean hover = !item.title && Draw.inside(mouseX, mouseY, menuX, y, menuW, ITEM_H);
      if (hover) Draw.rect(menuX + 2, y, menuX + menuW - 2, y + ITEM_H, 0x30FFFFFF);
      float tx = menuX + 7;
      if (item.checked != null) {
        UiWidgets.outline(tx, y + 3, tx + 7, y + 10, 0xA0FFFFFF);
        if (item.checked) Draw.rect(tx + 1.5f, y + 4.5f, tx + 5.5f, y + 8.5f, ACCENT | 0xFF000000);
        tx += 11;
      }
      font.drawString(item.label, tx, y + 2, item.title ? MUTED : 0xFFFFFFFF);
      y += ITEM_H;
    }
  }

  private void openMenu(List<Item> items, int mx, int my) {
    LukaFontRenderer font = Fonts.screen();
    float w = 60;
    for (Item i : items) w = Math.max(w, font.getStringWidth(i.label) + (i.checked != null ? 25 : 14));
    float h = items.size() * ITEM_H + 4;
    menu = items;
    menuW = w;
    menuX = Math.max(2, Math.min(mx, width - w - 2));
    menuY = Math.max(2, Math.min(my, height - h - 2));
  }

  private void serverMenu(Tile t, int mx, int my) {
    final ServerData d = t.data;
    if (d == null) return;
    List<Item> items = new ArrayList<Item>();
    items.add(new Item(d.serverName == null || d.serverName.isEmpty() ? d.serverIP : d.serverName, null, true, false, null));
    items.add(new Item("Join", null, false, false, new Runnable() {
      @Override public void run() { host.press(BTN_JOIN); }
    }));
    items.add(new Item("Edit", null, false, false, new Runnable() {
      @Override public void run() { host.press(BTN_EDIT); }
    }));
    items.add(new Item("Delete", null, false, false, new Runnable() {
      @Override public void run() { host.press(BTN_DELETE); }
    }));
    items.add(new Item("Categories", null, true, false, null));
    for (final String c : ServerCategories.names()) {
      final boolean in = ServerCategories.contains(c, d.serverIP);
      items.add(new Item(c, in, false, true, new Runnable() {
        @Override public void run() {
          ServerCategories.set(c, d.serverIP, !in);
          serverMenu(findTile(d), Math.round(menuX), Math.round(menuY)); // refresh the ticks
        }
      }));
    }
    items.add(new Item("New category...", null, false, false, new Runnable() {
      @Override public void run() { openField(null, d.serverIP, ""); }
    }));
    openMenu(items, mx, my);
  }

  private Tile findTile(ServerData d) {
    for (Tile t : tiles) if (t.data == d) return t;
    // left the open category: rebuild the menu from a stand-in
    return new Tile(-1, null, d);
  }

  private void tabMenu(final String name) {
    List<Item> items = new ArrayList<Item>();
    items.add(new Item(name, null, true, false, null));
    items.add(new Item("Rename...", null, false, false, new Runnable() {
      @Override public void run() { openField(name, null, name); }
    }));
    List<String> names = ServerCategories.names();
    int at = names.indexOf(name);
    if (at > 0) items.add(new Item("Move left", null, false, false, new Runnable() {
      @Override public void run() { ServerCategories.move(name, -1); }
    }));
    if (at >= 0 && at < names.size() - 1) items.add(new Item("Move right", null, false, false, new Runnable() {
      @Override public void run() { ServerCategories.move(name, 1); }
    }));
    items.add(new Item("Delete category", null, false, false, new Runnable() {
      @Override public void run() {
        ServerCategories.delete(name);
        say("Deleted " + name + " (the servers stay in All)");
      }
    }));
    for (Hit h : header) {
      if (name.equals(h.tab)) {
        openMenu(items, Math.round(h.x), Math.round(h.y + h.h + 2));
        return;
      }
    }
    openMenu(items, width / 2, top);
  }

  // ---------------------------------------------------------------- name box

  private float fx, fy;
  private static final float FW = 200, FH = 66;

  private void openField(String renaming, String addAfter, String text) {
    this.renaming = renaming;
    this.addAfter = addAfter;
    this.fieldError = "";
    menu = null;
    fx = (width - FW) / 2f;
    fy = (height - FH) / 2f - 10;
    field = new GuiTextField(mc.fontRendererObj, (int) fx + 10, (int) fy + 24, (int) FW - 20, 14);
    field.setMaxStringLength(24);
    field.setText(text == null ? "" : text);
    field.setFocused(true);
    Keyboard.enableRepeatEvents(true);
  }

  private void closeField() {
    field = null;
    renaming = null;
    addAfter = null;
  }

  private void drawField(int mouseX, int mouseY) {
    Draw.rect(0, 0, width, height, 0x80000000);
    Draw.rounded(fx, fy, fx + FW, fy + FH, 5, 0xFA121216);
    LukaFontRenderer font = Fonts.screen();
    font.drawString(renaming != null ? "Rename category" : "New category", fx + 10, fy + 8, 0xFFFFFFFF);
    GlStateManager.enableTexture2D();
    GlStateManager.color(1f, 1f, 1f, 1f);
    field.drawTextBox();
    if (!fieldError.isEmpty()) font.drawString(fieldError, fx + 10, fy + 46, 0xFFFF6B6B);
    UiWidgets.glassButton("Cancel", fx + FW - 104, fy + FH - 20, 46, 14, Draw.inside(mouseX, mouseY, fx + FW - 104, fy + FH - 20, 46, 14), false, false);
    UiWidgets.glassButton("Done", fx + FW - 54, fy + FH - 20, 44, 14, Draw.inside(mouseX, mouseY, fx + FW - 54, fy + FH - 20, 44, 14), true, false);
  }

  private void confirmField() {
    String text = field.getText().trim();
    if (text.isEmpty()) {
      fieldError = "Type a name";
      return;
    }
    if (renaming != null) {
      if (!ServerCategories.rename(renaming, text)) {
        fieldError = "There is already a category called that";
        return;
      }
      say("Renamed to " + text);
    } else {
      String made = ServerCategories.create(text);
      if (made == null) {
        fieldError = "There is already a category called that";
        return;
      }
      if (addAfter != null) {
        ServerCategories.set(made, addAfter, true);
        say("Made " + made + " and put the server in it");
      } else {
        ServerCategories.setOpen(made);
        scroll = 0;
        say("Made " + made + ": right-click servers in All, or drag them onto the tab");
      }
    }
    closeField();
  }

  // ---------------------------------------------------------------- input

  private void click() {
    mc.getSoundHandler().playSound(PositionedSoundRecord.createPositionedSoundRecord(new ResourceLocation("gui.button.press"), 1.0f));
  }

  private void say(String text) {
    note = text;
    noteUntil = System.currentTimeMillis() + 2500;
  }

  private void openTab(String name) {
    ServerCategories.setOpen(name);
    revealTab = true;
    scroll = 0;
    layout();
    reveal(selected());
  }

  /** Mouse wheel (from the screen's handleMouseInput, in place of the vanilla list's). */
  public void wheel() {
    int d = Mouse.getEventDWheel();
    if (d == 0 || menu != null || field != null) return;
    int my = height - Mouse.getEventY() * height / mc.displayHeight - 1;
    if (my < top && tabOverflow > 0) {
      tabScroll = Math.max(0, Math.min(tabOverflow, tabScroll - Integer.signum(d) * 30));
      return;
    }
    scroll -= Integer.signum(d) * (pitch() / 2f + 2);
    clampScroll();
  }

  /** A click; true when the grid took it (the vanilla buttons below never get it). */
  public boolean mouseClicked(int mx, int my, int button) {
    try {
      if (field != null) {
        if (Draw.inside(mx, my, fx + FW - 104, fy + FH - 20, 46, 14)) {
          click();
          closeField();
        } else if (Draw.inside(mx, my, fx + FW - 54, fy + FH - 20, 44, 14)) {
          click();
          confirmField();
        } else {
          field.mouseClicked(mx, my, button);
        }
        return true;
      }
      if (menu != null) {
        float y = menuY + 2;
        List<Item> was = menu;
        for (Item item : was) {
          if (!item.title && Draw.inside(mx, my, menuX, y, menuW, ITEM_H)) {
            click();
            if (!item.keepOpen) menu = null;
            if (item.action != null) item.action.run();
            return true;
          }
          y += ITEM_H;
        }
        menu = null;
        return true;
      }
      if (my < top) {
        for (Hit h : header) {
          if (!h.inside(mx, my)) continue;
          if (button == 0 && h.left != null) {
            click();
            h.left.run();
          } else if (button == 1 && h.right != null) {
            h.right.run();
          }
          return true;
        }
        return false;
      }
      if (my >= bottom) return false;
      // the scroll bar
      int viewH = viewH();
      if (contentH + 4 > viewH && mx >= barX() - 3 && mx <= barX() + 7) {
        float thumb = thumbH();
        float ty = top + scroll * (viewH - thumb) / (contentH + 4 - viewH);
        barGrab = my >= ty && my <= ty + thumb ? my - ty : thumb / 2;
        barDrag = true;
        dragBar(my);
        return true;
      }
      Tile t = tileAt(mx, my);
      if (t == null) return true;
      int y = screenY(t);
      int relX = mx - (t.x + 2), relY = my - (y + 2);
      if (button == 1) {
        if (t.data != null) {
          owner.selectServer(t.index);
          serverMenu(t, mx, my);
        }
        return true;
      }
      if (button != 0) return true;
      if (MOVE_ARROWS && t.entry instanceof ServerListEntryNormal && relX >= 0 && relX < 16 && relY >= 0 && relY <= 32 && relY != 16) {
        // the move arrows: move among the servers shown (in a category: past the hidden ones)
        if (!move(t.index, relY < 16, GuiScreen.isShiftKeyDown())) owner.selectServer(t.index);
        return true;
      }
      t.entry.mousePressed(t.index, mx, my, 0, relX, relY);
      pressed = t;
      pressX = mx;
      pressY = my;
      dragging = false;
      return true;
    } catch (Throwable error) {
      Cbui.reportOnce("server list click", error);
      return false;
    }
  }

  /** The mouse moved with a button held (the screen's mouseClickMove). */
  public void mouseDragged(int mx, int my, int button) {
    if (button != 0) return;
    if (barDrag) dragBar(my);
    if (pressed != null && !dragging && Math.abs(mx - pressX) + Math.abs(my - pressY) > 6) dragging = pressed.data != null;
  }

  public void mouseReleased(int mx, int my, int button) {
    if (button != 0) return;
    barDrag = false;
    if (dragging && pressed != null && pressed.data != null) {
      for (Hit h : header) {
        if (h.tab != null && !h.tab.isEmpty() && h.inside(mx, my)) {
          String name = h.tab;
          String server = pressed.data.serverName == null ? pressed.data.serverIP : pressed.data.serverName;
          if (ServerCategories.contains(name, pressed.data.serverIP)) say(server + " is already in " + name);
          else {
            ServerCategories.set(name, pressed.data.serverIP, true);
            say("Put " + server + " in " + name);
          }
          click();
          break;
        }
      }
    }
    pressed = null;
    dragging = false;
  }

  /** A key; true when the grid took it. */
  public boolean keyTyped(char c, int key) {
    try {
      if (field != null) {
        if (key == Keyboard.KEY_ESCAPE) closeField();
        else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) confirmField();
        else {
          field.textboxKeyTyped(c, key);
          fieldError = "";
        }
        return true;
      }
      if (menu != null) {
        if (key == Keyboard.KEY_ESCAPE) menu = null;
        return true;
      }
      if (key == Keyboard.KEY_TAB) {
        List<String> order = new ArrayList<String>();
        order.add(null);
        order.addAll(ServerCategories.names());
        int at = order.indexOf(ServerCategories.open());
        int next = (at + (GuiScreen.isShiftKeyDown() ? order.size() - 1 : 1)) % order.size();
        openTab(order.get(next));
        return true;
      }
      int step;
      if (key == Keyboard.KEY_UP) step = -cols;
      else if (key == Keyboard.KEY_DOWN) step = cols;
      else if (key == Keyboard.KEY_LEFT) step = -1;
      else if (key == Keyboard.KEY_RIGHT) step = 1;
      else return false;
      if (tiles.isEmpty()) return true;
      int sel = selected();
      int at = -1;
      for (int i = 0; i < tiles.size(); i++) if (tiles.get(i).index == sel) at = i;
      if (at >= 0 && GuiScreen.isShiftKeyDown() && tiles.get(at).entry instanceof ServerListEntryNormal) {
        move(sel, step < 0, false);
        return true;
      }
      int to = at < 0 ? 0 : Math.max(0, Math.min(tiles.size() - 1, at + step));
      owner.selectServer(tiles.get(to).index);
      reveal(tiles.get(to).index);
      return true;
    } catch (Throwable error) {
      Cbui.reportOnce("server list keys", error);
      return false;
    }
  }

  public void update() {
    if (field != null) field.updateCursorCounter();
  }

  public void closed() {
    ServerTile.clear();
    Keyboard.enableRepeatEvents(false);
  }

  /** Scrolls so the tile of this list index is in view. */
  private void reveal(int index) {
    for (Tile t : tiles) {
      if (t.index != index) continue;
      int viewH = viewH() - 8;
      if (t.cy < scroll) scroll = t.cy;
      else if (t.cy + TILE_H > scroll + viewH) scroll = t.cy + TILE_H - viewH;
      clampScroll();
      return;
    }
  }

  /**
   * Moves a saved server one place up or down (to the first or last place with shift) among the servers shown, so in a
   * category it passes the servers of other categories. False when it is already there.
   */
  private boolean move(int index, boolean up, boolean toEnd) {
    List<Integer> shown = new ArrayList<Integer>();
    for (Tile t : tiles) if (t.entry instanceof ServerListEntryNormal) shown.add(t.index);
    int pos = shown.indexOf(index);
    if (pos < 0) return false;
    int target = up ? (toEnd ? 0 : pos - 1) : (toEnd ? shown.size() - 1 : pos + 1);
    if (target < 0 || target >= shown.size() || target == pos) return false;
    ServerList servers = owner.getServerList();
    int step = up ? -1 : 1;
    int at = index;
    for (int p = pos; p != target; p += step) {
      int other = shown.get(p + step);
      servers.swapServers(at, other);
      at = other;
    }
    servers.saveServerList();
    list.m_79942674(servers);
    owner.selectServer(at);
    layout();
    reveal(at);
    return true;
  }

  // ---------------------------------------------------------------- vanilla dialogs

  private String editedFrom;
  private ServerData edited;
  private String deleted;
  private int countBefore;

  /** Before the vanilla add / edit / delete dialog's answer is applied. */
  public void beforeConfirm(boolean adding, boolean editing, boolean deleting, boolean result) {
    editedFrom = null;
    edited = null;
    deleted = null;
    countBefore = owner.getServerList().countServers();
    if (!result) return;
    int sel = selected();
    if ((editing || deleting) && sel >= 0 && sel < countBefore) {
      ServerData d = owner.getServerList().getServerData(sel);
      if (d != null) {
        if (editing) {
          edited = d;
          editedFrom = d.serverIP;
        }
        else deleted = d.serverIP;
      }
    }
  }

  /** After it: a server added while a category is open goes into it; an edited address keeps its categories. */
  public void afterConfirm(boolean adding) {
    ServerList servers = owner.getServerList();
    int count = servers.countServers();
    String open = ServerCategories.open();
    if (adding && count > countBefore && open != null) {
      ServerData added = servers.getServerData(count - 1);
      if (added != null) {
        ServerCategories.set(open, added.serverIP, true);
        say("Added to " + open);
      }
    }
    // vanilla edits the saved entry in place
    if (edited != null && editedFrom != null) ServerCategories.readdress(editedFrom, edited.serverIP);
    if (deleted != null) {
      boolean still = false;
      for (int i = 0; i < count; i++) {
        ServerData d = servers.getServerData(i);
        if (d != null && ServerCategories.key(d.serverIP).equals(ServerCategories.key(deleted))) still = true;
      }
      if (!still) ServerCategories.forget(deleted);
    }
    editedFrom = null;
    edited = null;
    deleted = null;
  }
}
