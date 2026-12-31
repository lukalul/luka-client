package dev.cbui.gui.onyx;

import dev.cbui.Cbui;
import dev.cbui.cosmetics.Capes;
import dev.cbui.social.CapeArt;
import dev.cbui.social.LukaNet;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.imageio.ImageIO;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.ScaledResolution;
import dev.luka.compat.GlStateManager;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * Capes, wings and hats in the Onyx look: what the account owns first, then the rest (dimmed), a search field, an all / animated /
 * still filter and the player turning in the preview column (in a world; on the title screen the picture of the chosen item).
 * The Store tab lists what is for sale: a card tries the item on in the preview, "Buy" opens the checkout in the browser.
 * With a cape library in the game folder (luka-cosmetics) another tab lists that library.
 */
public final class OnyxCosmetics extends GuiScreen {
  private static final float W = 1000, H = 600, PREVIEW = 260, CARD_W = 132, CARD_H = 150, GAP = 12, HEAD = 30;
  private static final ExecutorService LOADER = Executors.newFixedThreadPool(2, r -> {
    Thread t = new Thread(r, "luka-cosmetic-thumbs");
    t.setDaemon(true);
    return t;
  });

  private static final class Hit {
    final float x, y, w, h;
    final Runnable action;
    Hit(float x, float y, float w, float h, Runnable action) {
      this.x = x; this.y = y; this.w = w; this.h = h; this.action = action;
    }
  }

  /** One card, whichever list it came from. */
  private static final class Item {
    final String id, name, search, note;
    final boolean animated, owned;
    /** In the Store tab: the price to show ("" elsewhere). */
    String price = "";
    /** The service's picture of an account item (null for the library). */
    final LukaNet.CapeRef ref;
    Item(String id, String name, String note, boolean animated, boolean owned, LukaNet.CapeRef ref) {
      this.id = id; this.name = name; this.note = note; this.animated = animated; this.owned = owned; this.ref = ref;
      this.search = (name + " " + id).toLowerCase(Locale.ROOT);
    }
  }

  private final GuiScreen parent;
  /** 0 capes, 1 wings, 2 the cape library in the game folder, 3 the store, 4 hats. */
  private int tab;
  /** 0 all, 1 animated, 2 still. */
  private int filter;
  private String query = "";
  private boolean focus;
  private List<Item> owned = new ArrayList<>(), others = new ArrayList<>();
  private Object lastSource;
  private String lastKey = "";
  private final Map<String, ResourceLocation> thumbs = new HashMap<>();
  private static final float[] WHOLE = {0, 0, 1, 1};
  /** Animated items: {frames, milliseconds for each}. */
  private final Map<String, int[]> frames = new java.util.concurrent.ConcurrentHashMap<>();
  private final Map<String, BufferedImage> decoded = new ConcurrentHashMap<>();
  private final Set<String> requested = new HashSet<>();
  private List<Hit> hits = new ArrayList<>();
  private float px, py, scroll, scrollTarget, contentH, viewH;
  private final dev.cbui.gui.ScrollGrip bar = new dev.cbui.gui.ScrollGrip();
  private float[] grid = new float[4], preview = new float[4];
  private String hoveredId = "";
  private float spin = 180, spinFrom, dragFrom = Float.NaN;
  private long lastFrame;
  /** The store item shown in the preview (tried on), or "". */
  private String chosen = "";
  /** While wings cannot be worn: the wings tried on in the preview (null = none). */
  private LukaNet.CapeRef peek;
  /** After "Buy": when the checkout was asked for (the store and the owned list are asked again for a few minutes). */
  private long checkoutAt, lastPoll;

  public OnyxCosmetics(GuiScreen parent) {
    this.parent = parent;
  }

  @Override public void initGui() {
    Keyboard.enableRepeatEvents(true);
    Capes.entries(); // starts loading the library
    if (tab == 2 && !Capes.library().isDirectory()) tab = 0;
    LukaNet.refreshCapes();
    LukaNet.refreshStore();
  }

  @Override public void onGuiClosed() {
    clearThumbs();
    Keyboard.enableRepeatEvents(false);
  }

  private void clearThumbs() {
    for (ResourceLocation r : thumbs.values()) mc.getTextureManager().deleteTexture(r);
    thumbs.clear();
    decoded.clear();
    requested.clear();
  }

  private boolean library() {
    return tab == 2;
  }

  private boolean wings() {
    return tab == 1;
  }

  private boolean hats() {
    return tab == 4;
  }

  /** The kind this tab lists ("cape" for the library too). */
  private String kind() {
    return wings() ? "wings" : hats() ? "hat" : "cape";
  }

  private static String kindName(String kind) {
    return "wings".equals(kind) ? "Wings" : "hat".equals(kind) ? "Hat" : "Cape";
  }

  /** Width of a picture of that kind for a height of 1. */
  private static float shape(String kind) {
    return "wings".equals(kind) ? 4 / 3f : "hat".equals(kind) ? 1 : 10 / 16f;
  }

  private float shape() {
    return shape(kind());
  }

  /** A cape and wings are seen from behind, a hat from the front. */
  private void face(String kind) {
    spin = "hat".equals(kind) ? 15 : 180;
  }

  /** The service has hats (an older one does not): only then the tab shows. */
  private static boolean hatsKnown() {
    for (LukaNet.CapeEntry c : LukaNet.capes()) if (c.ref.hat != null) return true;
    return false;
  }

  /** Whether this account has every cosmetic there is: the store has nothing left for it. */
  private static boolean ownsAll() {
    if (!LukaNet.capesLoaded() || LukaNet.capes().isEmpty()) return false;
    for (LukaNet.CapeEntry c : LukaNet.capes()) if (!c.owned) return false;
    return true;
  }

  private boolean store() {
    return tab == 3;
  }

  private LukaNet.StoreItem storeItem(String id) {
    for (LukaNet.StoreItem s : LukaNet.storeItems()) if (s.ref.id.equals(id)) return s;
    return null;
  }

  /** "$4.99", "4.99 EUR": the sign in front where the menu font has it (its glyphs stop at U+00FF, so no euro sign). */
  private static String money(String price, String currency) {
    String c = currency == null ? "" : currency.toUpperCase(Locale.ROOT);
    if (c.equals("USD")) return "$" + price;
    if (c.equals("GBP")) return "\u00a3" + price;
    return price + (c.isEmpty() ? "" : " " + c);
  }

  private void setTab(int t) {
    if (t == tab) return;
    tab = t;
    face(kind());
    clearThumbs();
    lastKey = "";
    scroll = scrollTarget = 0;
    if (!library() && !LukaNet.capesLoaded()) LukaNet.refreshCapes();
    if (store()) LukaNet.refreshStore();
  }

  /** The id worn in this tab ("" when none). */
  private String activeId() {
    if (store()) return chosen;
    if (wings()) return LukaNet.selectedWings();
    if (hats()) return LukaNet.selectedHat();
    if (library()) return Capes.selected();
    return LukaNet.capesLoaded() ? LukaNet.selectedCape() : "";
  }

  /** Why the account tabs are empty, or "". */
  private String problem() {
    if (library()) return !Capes.ready() ? "Loading the cape library..." : Capes.entries().isEmpty() ? "No capes in " + Capes.library() : "";
    dev.cbui.feature.online.LukaOnlineModule online = dev.cbui.feature.Features.get(dev.cbui.feature.online.LukaOnlineModule.class);
    if (online != null && !online.userEnabled()) return "Cosmetics come with Luka Online. Switch it on in the luka menu.";
    if (LukaNet.needsMicrosoftAccount()) return "Cosmetics need a Microsoft account. Offline accounts cannot sign in to luka online.";
    if (!LukaNet.connected()) return "Not signed in to luka online (" + LukaNet.status() + "). Your cosmetics show after you sign in.";
    if (store()) {
      if (!LukaNet.storeLoaded()) return LukaNet.storeStatus().isEmpty() ? "Loading the store..." : LukaNet.storeStatus();
      if (!LukaNet.storeOpen()) return "The store opens soon.";
      return "";
    }
    if (LukaNet.capesUnavailable()) return "Cosmetics are not on luka online yet.";
    if (!LukaNet.capesLoaded()) return "Loading cosmetics...";
    return "";
  }

  private String subtitle() {
    if (store()) return LukaNet.storeStatus().isEmpty() ? "Pick something to try it on" : LukaNet.storeStatus();
    String id = activeId();
    String name = "";
    if (library()) {
      Capes.Entry e = Capes.find(id);
      if (e != null) name = e.name;
    } else {
      for (LukaNet.CapeEntry c : LukaNet.capes()) if (c.id.equals(id)) name = c.name;
    }
    if (wings() && !LukaNet.WINGS_WEARABLE) {
      if (peek != null) return "Trying on " + peek.name + ". Wings are coming soon.";
      if (id.isEmpty() || name.isEmpty()) return "Wings are coming soon. Pick one to try it on.";
    }
    String worn = id.isEmpty() || name.isEmpty() ? ("No " + (wings() ? "wings" : kind()) + " on") : "Wearing " + name;
    String action = library() ? "" : LukaNet.lastAction();
    return action.isEmpty() || "...".equals(action) ? worn : worn + "  ·  " + action;
  }

  /** Owned first (the worn one at the very front), then the rest; both filtered by the search and the filter chips. */
  private void refilter() {
    Object source = library() ? Capes.entries() : store() ? LukaNet.storeItems() : LukaNet.capes();
    String key = tab + "|" + filter + "|" + query.trim().toLowerCase(Locale.ROOT) + "|" + activeId();
    if (source == lastSource && key.equals(lastKey)) return;
    lastSource = source;
    lastKey = key;
    String q = query.trim().toLowerCase(Locale.ROOT), worn = activeId();
    List<Item> all = new ArrayList<>();
    if (library()) {
      for (Capes.Entry e : Capes.entries()) all.add(new Item(e.id, e.name, "In your library", e.frames > 1 && e.motion >= 3.0, true, null));
    } else if (store()) {
      for (LukaNet.StoreItem s : LukaNet.storeItems()) {
        if (!LukaNet.WINGS_WEARABLE && "wings".equals(s.kind)) continue;
        Item e = new Item(s.ref.id, s.ref.name, kindName(s.kind), s.ref.frames > 1, s.owned, s.ref);
        e.price = money(s.price, s.currency);
        all.add(e);
      }
    } else {
      for (LukaNet.CapeEntry c : LukaNet.capes()) {
        if (!c.ref.kind().equals(kind())) continue;
        boolean rank = "rank".equals(c.kind);
        String note = c.owned ? (rank ? "Comes with your rank" : "gift".equals(c.kind) ? "Gift" : "purchase".equals(c.kind) ? "Bought" : "Yours")
            : rank ? "Rank only" : "Not owned";
        all.add(new Item(c.id, c.name, note, c.animated, c.owned, c.ref));
      }
    }
    List<Item> mine = new ArrayList<>(), rest = new ArrayList<>();
    for (Item e : all) {
      if (filter == 1 && !e.animated) continue;
      if (filter == 2 && e.animated) continue;
      if (!q.isEmpty() && !e.search.contains(q)) continue;
      if (!e.owned) rest.add(e);
      else if (e.id.equals(worn) && !store()) mine.add(0, e);
      else mine.add(e);
    }
    // the store lists what can be bought first
    owned = store() ? rest : mine;
    others = store() ? mine : rest;
  }

  // ---- drawing

  @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
    try {
      if (mc.theWorld == null && parent instanceof dev.cbui.gui.LukaMainMenu) {
        GlStateManager.disableAlpha();
        ((dev.cbui.gui.LukaMainMenu) parent).drawBackdrop(width, height, partialTicks);
        GlStateManager.enableAlpha();
        drawRect(0, 0, width, height, 0x99000000);
      } else if (mc.theWorld == null) drawGradientRect(0, 0, width, height, 0xFF0B0B0B, 0xFF000000);
      else drawGradientRect(0, 0, width, height, 0x80000000, 0xB0000000);
      refilter();
      draw(mouseX, mouseY);
      if (mc.thePlayer != null && mc.theWorld != null) drawPlayer(partialTicks);
    } catch (Throwable error) {
      Onyx.recover();
      Cbui.reportOnce("onyx cosmetics", error);
      mc.displayGuiScreen(parent);
    }
  }

  @Override public void updateScreen() {
    if (parent instanceof dev.cbui.gui.LukaMainMenu) ((dev.cbui.gui.LukaMainMenu) parent).tickBackdrop();
    long now = System.currentTimeMillis();
    // after a checkout: ask again every 10 seconds for 10 minutes, so the purchase shows up without reopening the menu
    if (checkoutAt != 0 && now - checkoutAt < 10 * 60_000L && now - lastPoll > 10_000L) {
      lastPoll = now;
      LukaNet.refreshStore();
      LukaNet.refreshCapes();
    }
  }

  private void hit(float x, float y, float w, float h, Runnable action) {
    hits.add(new Hit(x, y, w, h, action));
  }

  /** A pill in a row of pills; returns its width. */
  private float pill(Onyx.Theme th, float x, float y, String label, boolean on, Runnable action) {
    float w = Onyx.width(label, 13, true) + 28, h = 32;
    boolean over = Onyx.inside(px, py, x, y, w, h);
    Onyx.round(x, y, w, h, h / 2, on ? Onyx.alpha(th.accent, 0x3C) : over ? Onyx.alpha(th.text, 0x22) : th.button);
    Onyx.outline(x, y, w, h, h / 2, 1, on ? Onyx.alpha(th.accent, 0xA0) : th.line);
    Onyx.label(label, x, y, w, h, 13, true, on || over ? th.text : th.muted);
    hit(x, y, w, h, action);
    return w;
  }

  private void draw(int mouseX, int mouseY) {
    long now = System.currentTimeMillis();
    float dt = lastFrame == 0 ? 0 : Math.min(0.1f, (now - lastFrame) / 1000f);
    lastFrame = now;
    px = Onyx.units(mouseX);
    py = Onyx.units(mouseY);
    Onyx.begin();
    Onyx.Theme th = Onyx.theme();
    float sw = Onyx.width(), sh = Onyx.height();
    float w = Math.min(W, sw - 40), h = Math.min(H, sh - 40);
    float x = (sw - w) / 2, y = (sh - h) / 2;
    hits = new ArrayList<>();
    Onyx.panel(th, x, y, w, h, th.r);
    hit(x, y, w, h, null);

    // Header: back, title, what is worn; the search field and "Take off" at the right.
    Onyx.backArrow(x + 23, y + 31, Onyx.inside(px, py, x + 8, y + 16, 30, 30) ? th.text : th.muted);
    hit(x + 8, y + 16, 30, 30, () -> mc.displayGuiScreen(parent));
    Onyx.text("Cosmetics", x + 44, y + 20, 20, true, th.text);
    String problem = problem();
    Onyx.text(Onyx.fit(problem.isEmpty() ? subtitle() : "", 12, false, w * 0.45f), x + 44, y + 46, 12, false, th.muted);
    float offW = 112, fieldW = Math.min(240, w * 0.28f);
    float rx = x + w - 24;
    if (store()) offW = -10; // nothing to take off in the store: the search field moves to the edge
    boolean canOff = !store() && !activeId().isEmpty();
    boolean offOver = canOff && Onyx.inside(px, py, rx - offW, y + 20, offW, 36);
    if (store()) {
      // no button
    } else if (canOff) {
      Onyx.button(th, rx - offW, y + 20, offW, 36, "Take off", false, offOver);
      hit(rx - offW, y + 20, offW, 36, this::takeOff);
    } else {
      Onyx.round(rx - offW, y + 20, offW, 36, th.rs, th.button);
      Onyx.outline(rx - offW, y + 20, offW, 36, th.rs, 1, th.line);
      Onyx.label("Take off", rx - offW, y + 20, offW, 36, 14, true, th.muted);
    }
    float fx = rx - offW - 10 - fieldW;
    Onyx.field(th, fx, y + 20, fieldW, 36, query, "Search", focus, (now / 500) % 2 == 0);
    hit(fx, y + 20, fieldW, 36, () -> focus = true);

    // Tabs at the left, the filter at the right.
    float ty = y + 74, tx = x + 24;
    boolean hasLibrary = Capes.library().isDirectory();
    String[] tabs = {"Capes", "Wings", "Hats", "Store", "Library"};
    int[] ids = {0, 1, 4, 3, 2};
    boolean hasHats = hatsKnown() || hats();
    for (int i = 0; i < tabs.length; i++) {
      final int t = ids[i];
      if (t == 2 && !hasLibrary || t == 4 && !hasHats || t == 3 && tab != 3 && ownsAll()) continue;
      tx += pill(th, tx, ty, tabs[i], tab == t, () -> setTab(t)) + 8;
    }
    String[] chips = {"All", "Animated", "Still"};
    float cx = x + w - 24 - PREVIEW - 20;
    for (int i = chips.length - 1; i >= 0; i--) {
      float cw = Onyx.width(chips[i], 13, true) + 28;
      cx -= cw;
      final int f = i;
      pill(th, cx, ty, chips[i], filter == i, () -> { filter = f; scrollTarget = 0; });
      cx -= 8;
    }

    // The grid: owned, then the rest.
    float gx = x + 24, gy = ty + 32 + 18, gw = w - 48 - PREVIEW - 20, gh = y + h - 24 - gy;
    grid = new float[] {gx, gy, gw, gh};
    viewH = gh;
    int cols = Math.max(1, (int) ((gw + GAP) / (CARD_W + GAP)));
    float cardW = (gw - (cols - 1) * GAP) / cols;
    scrollTarget = Math.max(0, Math.min(Math.max(0, contentH - viewH), scrollTarget));
    scroll += (scrollTarget - scroll) * Math.min(1, dt * 18);
    Onyx.clip(gx, gy, gw, gh);
    float yy = gy - scroll;
    String worn = wings() && !LukaNet.WINGS_WEARABLE && peek != null ? peek.id : activeId();
    hoveredId = "";
    int budget = 3; // thumbnails turned into textures this frame
    if (!problem.isEmpty() && owned.isEmpty() && others.isEmpty()) {
      Onyx.label(Onyx.fit(problem, 14, false, gw - 20), gx, gy + 40, gw, 30, 14, false, th.muted);
    } else if (owned.isEmpty() && others.isEmpty()) {
      Onyx.label(query.trim().isEmpty() ? "Nothing here yet." : "Nothing matches \"" + Onyx.fit(query.trim(), 14, false, 200) + "\".",
          gx, gy + 40, gw, 30, 14, false, th.muted);
    }
    for (int section = 0; section < 2; section++) {
      List<Item> list = section == 0 ? owned : others;
      if (list.isEmpty()) continue;
      String title = store() ? (section == 0 ? "FOR SALE" : "ALREADY YOURS")
          : section == 0 ? (library() ? "IN YOUR LIBRARY" : "YOURS") : "NOT OWNED YET";
      Onyx.text(title + "  " + list.size(), gx + 2, yy + 6, 12, true, th.muted);
      yy += HEAD;
      for (int i = 0; i < list.size(); i++) {
        Item e = list.get(i);
        float cxp = gx + (i % cols) * (cardW + GAP), cyp = yy + (i / cols) * (CARD_H + GAP);
        if (cyp + CARD_H >= gy && cyp <= gy + gh) budget = card(th, e, cxp, cyp, cardW, e.id.equals(worn), budget);
      }
      yy += ((list.size() + cols - 1) / cols) * (CARD_H + GAP) + 10;
    }
    contentH = yy + scroll - gy;
    Onyx.unclip();
    float handle = Math.max(30, viewH * viewH / Math.max(1, contentH));
    float held = bar.place(gx + gw + 1, gy, 14, viewH, handle, scroll, contentH - viewH);
    if (bar.held()) scroll = scrollTarget = held;
    if (contentH > viewH) {
      boolean lit = bar.held() || bar.over(px, py);
      Onyx.round(gx + gw + (lit ? 5 : 6), gy + (viewH - handle) * (scroll / (contentH - viewH)), lit ? 6 : 4, handle, lit ? 3 : 2, Onyx.alpha(th.text, lit ? 0x60 : 0x30));
    }

    // The preview column.
    float vx = x + w - 24 - PREVIEW, vy = ty, vw = PREVIEW, vh = y + h - 24 - ty;
    preview = new float[] {vx, vy, vw, vh};
    Onyx.round(vx, vy, vw, vh, th.rs, Onyx.alpha(th.text, 0x0A));
    Onyx.outline(vx, vy, vw, vh, th.rs, 1, th.line);
    Onyx.text("Preview", vx + 16, vy + 14, 14, true, th.text);
    hit(vx, vy, vw, vh, null);
    if (mc.thePlayer != null && mc.theWorld != null) {
      Onyx.text("Drag to turn", vx + 16, vy + 34, 12, false, th.muted);
      if (Float.isNaN(dragFrom)) spin += dt * 24;
    } else {
      // no player on the title screen: the chosen item's picture
      ResourceLocation pic = thumbs.get(worn);
      if (pic != null) {
        float pw = vw - 40, ph = pw / (store() && storeItem(worn) != null ? shape(storeItem(worn).ref.kind()) : shape());
        if (ph > vh - 120) { pw *= (vh - 120) / ph; ph = vh - 120; }
        float[] c = cell(worn);
        Onyx.image(pic, vx + (vw - pw) / 2, vy + 50, pw, ph, c[0], c[1], c[2], c[3]);
      } else if (!store() || !worn.isEmpty()) {
        Onyx.text(worn.isEmpty() ? ("No " + (wings() ? "wings" : kind()) + " on.") : "Loading...", vx + 16, vy + 38, 12, false, th.muted);
      }
    }
    if (store()) storeDetails(th, vx, vy, vw, vh);
    // the item under the pointer, small, at the foot of the column
    ResourceLocation under = store() || hoveredId.isEmpty() || hoveredId.equals(worn) ? null : thumbs.get(hoveredId);
    if (under != null) {
      float uh = 64, uw = uh * shape();
      Onyx.round(vx + 10, vy + vh - uh - 34, vw - 20, uh + 24, th.rs, Onyx.alpha(th.text, 0x10));
      float[] c = cell(hoveredId);
      Onyx.image(under, vx + 22, vy + vh - uh - 22, uw, uh, c[0], c[1], c[2], c[3]);
      Onyx.text("Under the pointer", vx + 32 + uw, vy + vh - uh / 2 - 30, 12, false, th.muted);
    }
    Onyx.end();
  }

  /** The chosen store item at the foot of the preview: its name and price, and Buy (or Wear when it is owned). */
  private void storeDetails(Onyx.Theme th, float vx, float vy, float vw, float vh) {
    LukaNet.StoreItem s = chosen.isEmpty() ? null : storeItem(chosen);
    float by = vy + vh - 16 - 40;
    if (s == null) {
      Onyx.label("Pick something to try it on.", vx, by - 30, vw, 20, 13, false, th.muted);
      return;
    }
    Onyx.round(vx + 8, by - 58, vw - 16, 108, th.rs, Onyx.alpha(th.panel, 0xE0));
    Onyx.text(Onyx.fit(s.ref.name, 16, true, vw - 110), vx + 16, by - 46, 16, true, th.text);
    Onyx.right(money(s.price, s.currency), vx + vw - 16, by - 45, 16, true, th.text);
    Onyx.text(kindName(s.kind), vx + 16, by - 24, 12, false, th.muted);
    boolean over = Onyx.inside(px, py, vx + 16, by, vw - 32, 40);
    if (s.owned) {
      Onyx.button(th, vx + 16, by, vw - 32, 40, "Owned \u00b7 wear it", false, over);
      final String kind = s.kind;
      final String id = s.ref.id;
      hit(vx + 16, by, vw - 32, 40, () -> {
        setTab("wings".equals(kind) ? 1 : "hat".equals(kind) ? 4 : 0);
        if (wings()) LukaNet.equipWings(id);
        else if (hats()) LukaNet.equipHat(id);
        else { Capes.select(""); LukaNet.equipCape(id); }
      });
    } else {
      Onyx.button(th, vx + 16, by, vw - 32, 40, "Buy", true, over);
      final String id = s.ref.id;
      hit(vx + 16, by, vw - 32, 40, () -> {
        LukaNet.checkout(id);
        checkoutAt = System.currentTimeMillis();
      });
    }
  }

  /** One card: picture, name, note; the worn one outlined. Returns the thumbnail budget left. */
  private int card(Onyx.Theme th, Item e, float x, float y, float w, boolean on, int budget) {
    boolean over = Onyx.inside(px, py, x, y, w, CARD_H) && Onyx.inside(px, py, grid[0], grid[1], grid[2], grid[3]);
    if (over) hoveredId = e.id;
    boolean peeking = wings() && !LukaNet.WINGS_WEARABLE && !e.owned; // wings you own are worn as usual
    if (peeking) on = peek != null && peek.id.equals(e.id);
    boolean open = e.owned || store() || peeking; // shown as it is (no lock, not dimmed)
    Onyx.round(x, y, w, CARD_H, th.rs, on ? th.selected : over && open ? Onyx.alpha(th.text, 0x1C) : th.card);
    Onyx.outline(x, y, w, CARD_H, th.rs, on ? 2 : 1, on ? th.accent : over && open ? Onyx.alpha(th.text, 0x50) : th.line);
    ResourceLocation thumb = thumbs.get(e.id);
    if (thumb == null) budget = load(e, budget);
    thumb = thumbs.get(e.id);
    float ah = CARD_H - 50;
    if (thumb != null) {
      float shape = shape(e.ref == null ? "cape" : e.ref.kind()), iw = Math.min(w - 16, ah * (shape > 1 ? shape : 0.9f * shape)), ih = iw / shape;
      float[] c = cell(e.id);
      Onyx.image(thumb, x + (w - iw) / 2, y + 8 + (ah - ih) / 2, iw, ih, c[0], c[1], c[2], c[3], open ? 0xFFFFFFFF : 0xFF5A5A5A);
    }
    if (!open) lock(x + w - 24, y + 10, th.muted);
    else if (store() && !e.owned) Onyx.right(e.price, x + w - 10, y + CARD_H - 22, 13, true, th.text);
    Onyx.text(Onyx.fit(e.name, 13, true, w - 20), x + 10, y + CARD_H - 40, 13, true, open ? th.text : th.muted);
    String note = peeking ? (on ? "Trying on" : "Coming soon")
        : store() ? (e.owned ? "Owned" : e.note) : on ? "Wearing" : forSale(e) ? "Not owned \u00b7 in the store" : e.note;
    Onyx.text(Onyx.fit(note + (e.animated ? "  ·  animated" : ""), 11, false, w - 20), x + 10, y + CARD_H - 21, 11, false,
        on && !store() ? th.accent : th.muted);
    // only the part inside the list takes a press: a card scrolled out of it lies under the tabs and the filter
    float y0 = Math.max(y, grid[1]), y1 = Math.min(y + CARD_H, grid[1] + grid[3]);
    if (y1 > y0) hit(x, y0, w, y1 - y0, () -> pick(e));
    return budget;
  }

  /** The part of an item's picture that shows now (animated capes hold all their frames in it). */
  private float[] cell(String id) {
    int[] f = frames.get(id);
    return f == null ? WHOLE : CapeArt.cell(f[0], f[1]);
  }

  /** A small padlock, {@code x, y} its top left (14 x 16). */
  private static void lock(float x, float y, int argb) {
    Onyx.outline(x + 3, y, 8, 10, 4, 1.6f, argb);
    Onyx.round(x, y + 6, 14, 10, 2.5f, argb);
  }

  /** Starts loading a card's picture, or turns a loaded one into a texture (a few a frame). */
  private int load(Item e, int budget) {
    BufferedImage image = decoded.get(e.id);
    if (image != null) {
      if (budget <= 0) return budget;
      decoded.remove(e.id);
      ResourceLocation t = mc.getTextureManager().getDynamicTextureLocation("luka_cosmetic", new DynamicTexture(image));
      mc.getTextureManager().bindTexture(t); // smooth when drawn smaller than the picture
      org.lwjgl.opengl.GL11.glTexParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL11.GL_TEXTURE_MIN_FILTER, org.lwjgl.opengl.GL11.GL_LINEAR);
      org.lwjgl.opengl.GL11.glTexParameteri(org.lwjgl.opengl.GL11.GL_TEXTURE_2D, org.lwjgl.opengl.GL11.GL_TEXTURE_MAG_FILTER, org.lwjgl.opengl.GL11.GL_LINEAR);
      thumbs.put(e.id, t);
      return budget - 1;
    }
    if (!requested.add(e.id)) return budget;
    if (e.ref != null) {
      if (e.ref.frames > 1 && e.ref.model == null && e.ref.hat == null) frames.put(e.id, new int[] {e.ref.frames, e.ref.frameMs});
      CapeArt.load(e.ref, decoded, true);
    } else {
      final String id = e.id;
      LOADER.execute(() -> {
        try {
          decoded.put(id, libraryFronts(new File(new File(Capes.library(), "capes"), id), id));
        } catch (Throwable ignored) {
          // no picture: the card stays without one
        }
      });
    }
    return budget;
  }

  /** The fronts of a library cape from its cape.png (the sheet is the 22 x 17 cape area, frames stacked). */
  private BufferedImage libraryFronts(File folder, String id) throws java.io.IOException {
    BufferedImage sheet = ImageIO.read(new File(folder, "cape.png"));
    int w = sheet.getWidth(), fh = sheet.getHeight(), count = 1, ms = 50;
    try (java.io.Reader in = new java.io.InputStreamReader(new java.io.FileInputStream(new File(folder, "cape.json")), java.nio.charset.StandardCharsets.UTF_8)) {
      com.google.gson.JsonObject meta = new com.google.gson.JsonParser().parse(in).getAsJsonObject();
      fh = Math.min(fh, meta.get("fh").getAsInt());
      count = Math.max(1, Math.min(64, Math.min(sheet.getHeight() / fh, meta.get("frames").getAsInt())));
      ms = 50 * Math.max(1, meta.get("frametime").getAsInt());
    } catch (Throwable ignored) {
      // no frame height: the whole sheet is one frame
    }
    if (count > 1) frames.put(id, new int[] {count, ms});
    return CapeArt.fronts(sheet.getRGB(0, 0, w, fh * count, null, 0, w), w, fh, count);
  }

  private boolean forSale(Item e) {
    if (e.owned || library() || store()) return false;
    LukaNet.StoreItem s = storeItem(e.id);
    return s != null && !s.owned;
  }

  private void pick(Item e) {
    if (store()) {
      if (!chosen.equals(e.id) && e.ref != null) face(e.ref.kind());
      chosen = e.id;
      return;
    }
    if (wings() && !LukaNet.WINGS_WEARABLE && !e.owned) {
      peek = e.ref == null || (peek != null && peek.id.equals(e.id)) ? null : e.ref;
      return;
    }
    if (wings()) peek = null;
    if (forSale(e)) {
      setTab(3);
      if (e.ref != null) face(e.ref.kind());
      chosen = e.id;
      return;
    }
    if (!e.owned || e.id.equals(activeId())) return;
    if (wings()) LukaNet.equipWings(e.id);
    else if (hats()) LukaNet.equipHat(e.id);
    else if (library()) Capes.select(e.id);
    else {
      Capes.select(""); // the account cape shows instead of one from the library
      LukaNet.equipCape(e.id);
    }
  }

  private void takeOff() {
    if (wings()) {
      peek = null;
      if (LukaNet.connected() && !LukaNet.selectedWings().isEmpty()) LukaNet.equipWings(null);
    } else if (hats()) {
      if (LukaNet.connected() && !LukaNet.selectedHat().isEmpty()) LukaNet.equipHat(null);
    } else {
      Capes.select("");
      if (!library() && LukaNet.connected() && !LukaNet.selectedCape().isEmpty()) LukaNet.equipCape(null);
    }
  }

  /** The local player in the preview column, turning, the way the inventory draws it; wide wings shrink it to fit. */
  private void drawPlayer(float partialTicks) {
    LukaNet.StoreItem trying = store() && !chosen.isEmpty() ? storeItem(chosen) : null;
    LukaNet.tryOn = trying != null ? trying.ref : wings() && !LukaNet.WINGS_WEARABLE ? peek : null;
    try {
      drawPlayerNow();
    } finally {
      LukaNet.tryOn = null;
    }
  }

  private void drawPlayerNow() {
    float toGui = Onyx.k() / new ScaledResolution(mc, mc.displayWidth, mc.displayHeight).getScaleFactor();
    dev.cbui.cosmetics.CapeLayer.still = true; // the span of tried-on wings counts too
    float span = dev.cbui.cosmetics.WingLayer.span(mc.thePlayer.getUniqueID());
    float hat = dev.cbui.cosmetics.HatLayer.height(mc.thePlayer.getUniqueID());
    dev.cbui.cosmetics.CapeLayer.still = false;
    float fit = span > 0 ? (preview[2] - 30) / span : 1e9f;
    float size = Math.min(Math.min(fit, (preview[3] - 120) / 2.3f), 110);
    // the body (about 1.9 blocks with the head) in the middle of the box, below the title
    float bottom = store() ? preview[3] - 130 : preview[3];
    size = Math.min(size, (bottom - 90) / (2.3f + hat));
    float feet = Math.min(preview[1] + bottom - 30, preview[1] + 30 + (bottom - 30) / 2 + size * (0.95f + hat / 2));
    Previews.player(mc, (preview[0] + preview[2] / 2) * toGui, feet * toGui, size * toGui, spin);
  }

  // ---- input

  @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
    try {
      px = Onyx.units(mouseX);
      py = Onyx.units(mouseY);
      if (button != 0 || bar.press(px, py)) return;
      if (Onyx.inside(px, py, preview[0], preview[1], preview[2], preview[3])) {
        dragFrom = px;
        spinFrom = spin;
      }
      Hit h = null;
      for (int i = hits.size() - 1; i >= 0; i--) {
        Hit c = hits.get(i);
        if (Onyx.inside(px, py, c.x, c.y, c.w, c.h)) { h = c; break; }
      }
      focus = false;
      if (h == null || h.action == null) return;
      mc.getSoundHandler().playSound(net.minecraft.client.audio.PositionedSoundRecord.createPositionedSoundRecord(new ResourceLocation("gui.button.press"), 1.0f));
      h.action.run();
    } catch (Throwable error) {
      Cbui.reportOnce("onyx cosmetics click", error);
    }
  }

  @Override protected void mouseClickMove(int mouseX, int mouseY, int button, long held) {
    bar.drag(Onyx.units(mouseY));
    if (!Float.isNaN(dragFrom)) spin = spinFrom + (Onyx.units(mouseX) - dragFrom) * 1.2f;
  }

  @Override protected void mouseReleased(int mouseX, int mouseY, int state) {
    if (state >= 0) bar.release();
    dragFrom = Float.NaN;
  }

  @Override public void handleMouseInput() {
    super.handleMouseInput();
    if (!Mouse.isButtonDown(0)) dragFrom = Float.NaN;
    int wheel = Mouse.getEventDWheel();
    if (wheel != 0) scrollTarget -= Integer.signum(wheel) * (CARD_H + GAP);
  }

  @Override protected void keyTyped(char c, int key) {
    if (key == Keyboard.KEY_ESCAPE) {
      if (focus && !query.isEmpty()) { query = ""; return; }
      mc.displayGuiScreen(parent);
      return;
    }
    if (key == Keyboard.KEY_NEXT) { scrollTarget += viewH - CARD_H; return; }
    if (key == Keyboard.KEY_PRIOR) { scrollTarget -= viewH - CARD_H; return; }
    // typing goes to the search field even before it is clicked
    if (key == Keyboard.KEY_BACK) { if (!query.isEmpty()) query = query.substring(0, query.length() - 1); focus = true; return; }
    boolean paste = key == Keyboard.KEY_V && GuiScreen.isCtrlKeyDown();
    String add = paste ? GuiScreen.getClipboardString() : String.valueOf(c);
    boolean any = false;
    for (int i = 0; add != null && i < add.length() && query.length() < 40; i++) {
      char ch = add.charAt(i);
      if (ch >= 32 && ch != 127) { query += ch; any = true; }
    }
    if (any) { focus = true; scrollTarget = 0; }
  }

  @Override public boolean doesGuiPauseGame() {
    return false;
  }
}
