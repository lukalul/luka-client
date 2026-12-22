package dev.fastpacks.gui;

import dev.cbui.gui.onyx.Onyx;
import dev.fastpacks.FastPacks;
import dev.fastpacks.LiveMix;
import dev.fastpacks.mix.BuildListener;
import dev.fastpacks.mix.BuildOptions;
import dev.fastpacks.mix.BuildResult;
import dev.fastpacks.mix.Look;
import dev.fastpacks.mix.LookListener;
import dev.fastpacks.mix.PackMaker;
import dev.fastpacks.mix.Part;
import dev.fastpacks.mix.Picture;
import dev.fastpacks.mix.PictureListener;
import dev.fastpacks.mix.Recipe;
import dev.fastpacks.mix.Request;
import dev.fastpacks.mix.Texture;
import dev.fastpacks.mix.ThumbListener;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.ResourceLocation;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

/**
 * The Pack Maker: every part a resource pack can change at the left, every different look of the chosen part from all the
 * player's packs at the right. A press picks a look. "Use my mix" puts the result above the chosen packs until it is switched
 * off; "Save as texture pack" writes the same thing as an ordinary pack. Reading and building run on the core's own threads.
 */
public final class PackMakerScreen extends GuiScreen {
    private static final float SIDE = 230, HEAD = 74, CARD_H = 142, PIC_H = 88, GAP = 12, ROW = 30;
    /** Looks whose pictures stay in memory (each is a few small textures). */
    private static final int KEPT = 160;

    static final class Hit {
        final float x, y, w, h;
        final Runnable action;
        Hit(float x, float y, float w, float h, Runnable action) { this.x = x; this.y = y; this.w = w; this.h = h; this.action = action; }
    }

    /** The uploaded pictures of one look; {@code pics} is null while they are being read. */
    private static final class Shown {
        List<Picture> pics;
        final List<ResourceLocation> textures = new ArrayList<ResourceLocation>();
        Request request;
        boolean crosshair;
    }

    /** The part looked at last, for the next time the screen opens. */
    private static String lastPart = "swords";

    private final GuiScreen parent;
    private final ConcurrentLinkedQueue<Runnable> handedOver = new ConcurrentLinkedQueue<Runnable>();
    private final Map<String, Shown> shown = new LinkedHashMap<String, Shown>(64, 0.75f, true);
    private final Set<String> visible = new HashSet<String>();
    private List<Hit> hits = new ArrayList<Hit>();
    private PackMaker maker;
    private Recipe recipe;
    private Part part;
    private Request reading, building;
    private List<Look> looks = Collections.emptyList();
    private int packsDone, packsTotal;
    private boolean finished, waiting, closed, reveal;
    private String search = "", status = "", name;
    private boolean searching = true, statusBad;
    private float px, py, scroll, scrollTo, listH, room = 1, sideScroll, sideScrollTo, sideH, sideRoom = 1;
    private float sideX, sideY, gridX, gridY;
    private long last;

    public PackMakerScreen(GuiScreen parent) {
        this.parent = parent;
    }

    /** Opens the screen at a part ("crosshair", "hearts", ...); an unknown name opens the first one. */
    public static void show(String partId) {
        lastPart = partId;
        Minecraft mc = Minecraft.getMinecraft();
        mc.displayGuiScreen(new PackMakerScreen(mc.currentScreen instanceof PackMakerScreen ? null : mc.currentScreen));
    }

    @Override public void initGui() {
        Keyboard.enableRepeatEvents(true);
        closed = false;
        if (maker != null) return;
        try {
            maker = LiveMix.maker();
            recipe = LiveMix.recipe();
            maker.setPackFolder(mc.getResourcePackRepository().getDirResourcepacks());
            Part first = maker.catalogue().part(lastPart);
            open(first != null ? first : maker.catalogue().groups().get(0));
        } catch (Throwable error) {
            FastPacks.LOG.error("The Pack Maker could not start", error);
            mc.displayGuiScreen(parent);
        }
    }

    @Override public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        closed = true;
        if (reading != null) reading.cancel();
        reading = null;
        for (Shown s : shown.values()) free(s);
        shown.clear();
        maker = null; // the screen may be shown again: it then starts reading anew (the core keeps what it knows)
    }

    @Override public boolean doesGuiPauseGame() {
        return false;
    }

    private void free(Shown s) {
        if (s.request != null) s.request.cancel();
        for (ResourceLocation r : s.textures) mc.getTextureManager().deleteTexture(r);
        s.textures.clear();
    }

    private void open(Part p) {
        if (p == part && reading != null) return;
        part = p;
        lastPart = p.id;
        scroll = scrollTo = 0;
        reveal = true;
        looks = Collections.emptyList();
        packsDone = packsTotal = 0;
        finished = false;
        if (reading != null) reading.cancel();
        reading = maker.looks(p, new LookListener() {
            @Override public void looks(final Part of, final List<Look> list, final int done, final int total, final boolean end) {
                handedOver.add(new Runnable() {
                    @Override public void run() {
                        if (of != part) return;
                        looks = list;
                        packsDone = done;
                        packsTotal = total;
                        finished = end;
                    }
                });
            }
        });
    }

    // ---- choices ----

    private void choose(Look look) {
        if (look == null) recipe.clear(part);
        else recipe.choose(look);
        status = "";
        useDrawn(false); // a drawing lies above every look: the one just picked would not show
        try {
            LiveMix.saveRecipe(recipe);
        } catch (IOException error) {
            say("Your choice could not be saved: " + error.getMessage(), true);
        }
    }

    /** Opens the painter on the open part: on what is in use, or on a look. */
    private void edit(Look look) {
        mc.displayGuiScreen(new PaintScreen(this, part, look));
    }

    /** Uses the textures drawn for the open part, or leaves them out. */
    private void useDrawn(boolean on) {
        try {
            if (LiveMix.drawn().use(part, on)) LiveMix.drawnChanged();
        } catch (IOException error) {
            say("Your choice could not be saved: " + error.getMessage(), true);
        }
    }

    private boolean drawnOn(Part p) {
        for (Texture t : LiveMix.drawn().of(p)) if (LiveMix.drawn().on(t)) return true;
        return false;
    }

    private void say(String text, boolean bad) {
        status = text;
        statusBad = bad;
    }

    private boolean changed() {
        return !LiveMix.built() || !LiveMix.current(recipe);
    }

    /** Builds the choices into a pack: the mix that stays on, or ({@code as} not null) an ordinary pack of that name. */
    private void build(final String as) {
        if (waiting) return;
        if (LiveMix.nothing(recipe)) {
            if (as == null && LiveMix.built()) { LiveMix.use(null, ""); say("Nothing is chosen: your packs show as they are.", false); }
            else say("Pick something first.", true);
            return;
        }
        waiting = true;
        say("Putting it together...", false);
        final String stamp = LiveMix.stamp(recipe);
        BuildListener done = new BuildListener() {
            @Override public void progress(final int now, final int total) {
                handedOver.add(new Runnable() { @Override public void run() { if (waiting && total > 0) say("Putting it together... " + now * 100 / total + "%", false); } });
            }
            @Override public void built(final BuildResult result) {
                LiveMix.onGameThread(new Runnable() { @Override public void run() { finish(as, stamp, result); } });
            }
            @Override public void failed(final IOException error) {
                handedOver.add(new Runnable() { @Override public void run() { waiting = false; say("That did not work: " + error.getMessage(), true); } });
            }
        };
        File target = as == null ? LiveMix.nextFile() : PackMaker.freeFile(mc.getResourcePackRepository().getDirResourcepacks(), as);
        BuildOptions options = LiveMix.options(target, as == null ? LiveMix.MIX : as + ", made with luka's Pack Maker");
        building = LiveMix.maker().build(recipe, options, done);
    }

    private void finish(String as, String stamp, BuildResult result) {
        waiting = false;
        for (String note : result.notes) FastPacks.LOG.info("Pack Maker: {}", note);
        String left = result.notes.isEmpty() ? "" : result.notes.size() == 1 ? "  1 thing was left out (see the log)." : "  " + result.notes.size() + " things were left out (see the log).";
        if (as == null) {
            LiveMix.use(result.file, stamp);
            say("Your mix is on." + left, false);
        } else say("Saved as " + result.file.getName() + " in your resource packs." + left, false);
    }

    // ---- drawing ----

    private void hit(float x, float y, float w, float h, float top, float bottom, Runnable action) {
        float y0 = Math.max(y, top), y1 = Math.min(y + h, bottom);
        if (y1 > y0) hits.add(new Hit(x, y0, w, y1 - y0, action));
    }

    private void hit(float x, float y, float w, float h, Runnable action) {
        hits.add(new Hit(x, y, w, h, action));
    }

    @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        try {
            for (Runnable r; (r = handedOver.poll()) != null; ) r.run();
            if (mc.theWorld == null) drawGradientRect(0, 0, width, height, 0xFF0B0B0B, 0xFF000000);
            draw(mouseX, mouseY);
        } catch (Throwable error) {
            Onyx.recover();
            FastPacks.LOG.error("The Pack Maker screen failed", error);
            mc.displayGuiScreen(parent);
        }
    }

    private void draw(int mouseX, int mouseY) {
        long now = System.currentTimeMillis();
        float dt = last == 0 ? 0 : Math.min(0.1f, (now - last) / 1000f);
        last = now;
        px = Onyx.units(mouseX);
        py = Onyx.units(mouseY);
        scrollTo = Math.max(0, Math.min(Math.max(0, listH - room), scrollTo));
        sideScrollTo = Math.max(0, Math.min(Math.max(0, sideH - sideRoom), sideScrollTo));
        scroll += (scrollTo - scroll) * Math.min(1, dt * 16);
        sideScroll += (sideScrollTo - sideScroll) * Math.min(1, dt * 16);
        boolean blink = (now / 500) % 2 == 0;

        Onyx.begin();
        Onyx.Theme th = Onyx.theme();
        float sw = Onyx.width(), sh = Onyx.height();
        if (mc.theWorld != null) Onyx.rect(0, 0, sw, sh, th.dim);
        float w = Math.max(560, Math.min(1080, sw - 40)), h = Math.max(320, Math.min(640, sh - 40));
        float x = (sw - w) / 2, y = (sh - h) / 2;
        hits = new ArrayList<Hit>();
        Onyx.panel(th, x, y, w, h, th.r);
        hit(x, y, w, h, null);
        side(th, x, y, h);
        Onyx.rect(x + SIDE, y + 1, 1, h - 2, th.line);
        grid(th, x + SIDE + 22, y + 20, w - SIDE - 22 - 28, h - 40, blink);
        if (name != null) nameBox(th, sw, sh, blink);
        Onyx.end();
    }

    private boolean over(float x, float y, float w, float h) {
        return name == null && Onyx.inside(px, py, x, y, w, h);
    }

    private void side(Onyx.Theme th, float x, float y, float h) {
        boolean back = over(x + 12, y + 14, 200, 30);
        Onyx.backArrow(x + 24, y + 30, back ? th.text : th.muted);
        Onyx.text("Pack Maker", x + 38, y + 18, 18, true, th.text);
        hit(x + 12, y + 14, 200, 30, new Runnable() { @Override public void run() { mc.displayGuiScreen(parent); } });
        float top = y + 58, bottom = y + h - 78, nx = x + 12, w = SIDE - 24;
        sideRoom = bottom - top;
        sideX = x;
        sideY = top;
        Onyx.clip(nx, top, w + 6, sideRoom);
        float ry = top - sideScroll;
        for (final Part g : maker.catalogue().groups()) {
            boolean inside = part == g || part.parent == g;
            ry = sideRow(th, g, nx, ry, w, top, bottom, 0);
            if (inside) for (Part child : g.children()) ry = sideRow(th, child, nx, ry, w, top, bottom, 14);
        }
        sideH = ry + sideScroll - top;
        Onyx.unclip();
        bar(th, x + SIDE - 7, top, sideRoom, sideH, sideScroll);

        // the switch: the mix on or off, whatever packs are chosen
        float fy = y + h - 66;
        Onyx.rect(nx + 4, fy, w - 8, 1, th.line);
        boolean built = LiveMix.built(), on = LiveMix.on() && built;
        Onyx.text("My mix", nx + 8, fy + 14, 14, true, th.text);
        Onyx.text(!built ? "Nothing built yet" : on ? "On, above your packs" : "Off", nx + 8, fy + 34, 12, false, th.muted);
        Onyx.toggle(th, nx + w - 46, fy + 20, on ? 1 : 0);
        hit(nx, fy + 6, w, 48, new Runnable() {
            @Override public void run() {
                if (LiveMix.built()) LiveMix.on(!LiveMix.on());
                else build(null);
            }
        });
    }

    private float sideRow(Onyx.Theme th, final Part p, float x, float y, float w, float top, float bottom, float indent) {
        if (reveal && p == part) {
            // the open part and, when there is room, the smaller parts under it stay in sight
            reveal = false;
            float at = y + sideScroll - top, end = at + ROW * (1 + p.children().size());
            if (end - sideScrollTo > sideRoom) sideScrollTo = Math.min(at, end - sideRoom);
            if (at < sideScrollTo) sideScrollTo = at;
        }
        if (y + ROW >= top && y <= bottom) {
            boolean on = p == part, hover = over(x, y, w, ROW) && py >= top && py < bottom;
            if (on) {
                Onyx.round(x, y, w, ROW - 2, th.rs, Onyx.alpha(th.accent, 0x2E));
                Onyx.round(x, y + 7, 3, 14, 1.5f, th.accent);
            } else if (hover) Onyx.round(x, y, w, ROW - 2, th.rs, Onyx.fade(th.selected, 0.7f));
            Onyx.text(Onyx.fit(p.label, 13.5f, on, w - 46 - indent), x + 12 + indent, y + 6, 13.5f, on, on || hover ? th.text : th.muted);
            // a dot: something is picked here (a ring of the same colour: in one of its smaller parts)
            float cx = x + w - (p.children().isEmpty() ? 12 : 30), cy = y + ROW / 2 - 1;
            if (recipe.choice(p) != null || drawnOn(p) && (p.children().isEmpty() || !drawnBelow(p))) Onyx.circle(cx, cy, 3.5f, th.accent);
            else for (Part child : p.children()) if (recipe.choice(child) != null || drawnOn(child)) {
                Onyx.circle(cx, cy, 3.5f, Onyx.fade(th.accent, 0.45f));
                break;
            }
            if (!p.children().isEmpty()) Onyx.chevron(x + w - 13, cy, part == p || part.parent == p ? 1 : 0, th.muted);
        }
        hit(x, y, w, ROW, top, bottom, new Runnable() { @Override public void run() { open(p); } });
        return y + ROW;
    }

    private boolean drawnBelow(Part p) {
        for (Part child : p.children()) if (drawnOn(child)) return true;
        return false;
    }

    /** The looks that match the search. */
    private List<Look> matching() {
        String q = search.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return looks;
        List<Look> out = new ArrayList<Look>();
        for (Look l : looks) {
            boolean fits = title(l).toLowerCase(Locale.ROOT).contains(q);
            for (int i = 0; !fits && i < l.alsoIn.size(); i++) fits = LegacyText.clean(l.alsoIn.get(i)).toLowerCase(Locale.ROOT).contains(q);
            if (fits) out.add(l);
        }
        return out;
    }

    private static String title(Look l) {
        if (l.isDefault) return "Minecraft";
        String n = LegacyText.clean(l.pack.name);
        int slash = Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\'));
        n = n.substring(slash + 1);
        return n.toLowerCase(Locale.ROOT).endsWith(".zip") ? n.substring(0, n.length() - 4).trim() : n.trim();
    }

    private void grid(Onyx.Theme th, float x, float y, float w, float h, boolean blink) {
        String label = part.parent == null ? part.label : part.parent.label + "  ·  " + part.label;
        boolean changed = changed();
        String use = changed ? "Use my mix" : "Mix is up to date";
        float bw = Math.max(156, Onyx.width("Mix is up to date", 14, true) + 30), bx = x + w - bw, saveW = Math.max(176, Onyx.width("Save as texture pack", 14, true) + 30);
        Onyx.button(th, bx, y, bw, 38, use, changed && !LiveMix.nothing(recipe) && !waiting, over(bx, y, bw, 38));
        hit(bx, y, bw, 38, new Runnable() { @Override public void run() { if (changed()) build(null); } });
        float sx = bx - 10 - saveW;
        Onyx.button(th, sx, y, saveW, 38, "Save as texture pack", false, over(sx, y, saveW, 38));
        hit(sx, y, saveW, 38, new Runnable() {
            @Override public void run() {
                if (LiveMix.nothing(recipe)) say("Pick something first.", true);
                else name = recipe.name() == null || recipe.name().isEmpty() ? "My mix" : recipe.name();
            }
        });
        Onyx.text(Onyx.fit(label, 22, true, sx - x - 16), x, y - 2, 22, true, th.text);
        List<Look> list = matching();
        int different = 0;
        for (Look l : looks) if (!l.isDefault) different++;
        String about = !status.isEmpty() ? status : ownCrosshair() ? "The Crosshair mod is on and draws its own. Turn it off to see this one."
            : packsTotal == 0 && !finished ? "Looking at your packs..."
            : (different == 1 ? "1 different look" : different + " different looks") + (finished ? " in your packs" : "  ·  pack " + packsDone + " of " + packsTotal);
        Onyx.text(Onyx.fit(about, 13, false, sx - x - 16), x, y + 27, 13, false, statusBad && !status.isEmpty() ? 0xFFFF8A8A : th.muted);
        float fy = y + 50;
        boolean draws = !editable().isEmpty();
        float fw = draws ? w - 130 : w;
        if (draws) {
            Onyx.button(th, x + w - 120, fy, 120, 36, "Edit texture", false, over(x + w - 120, fy, 120, 36));
            hit(x + w - 120, fy, 120, 36, new Runnable() { @Override public void run() { edit(null); } });
        }
        Onyx.field(th, x, fy, fw, 36, search, "Search your packs", searching && name == null, blink);
        hit(x, fy, fw, 36, new Runnable() { @Override public void run() { searching = true; } });

        float top = y + HEAD + 26;
        room = y + h - top;
        gridX = x;
        gridY = top;
        int cols = Math.max(2, Math.min(5, Math.round((w + GAP) / 200)));
        float cw = (w - GAP * (cols - 1)) / cols;
        // your own drawing has a card of its own, second in the row
        List<Texture> drawn = LiveMix.drawn().of(part);
        int extra = drawn.isEmpty() ? 1 : 2, count = list.size() + extra;
        listH = ((count + cols - 1) / cols) * (CARD_H + GAP) - GAP;
        visible.clear();
        Onyx.clip(x - 4, top, w + 8, room);
        for (int i = 0; i < count; i++) {
            float cx = x + (i % cols) * (cw + GAP), cy = top + (i / cols) * (CARD_H + GAP) - scroll;
            if (cy + CARD_H < top || cy > top + room) continue;
            if (i == 1 && extra == 2) drawnCard(th, drawn, cx, cy, cw, top, top + room);
            else card(th, i == 0 ? null : list.get(i - extra), cx, cy, cw, top, top + room);
        }
        if (finished && list.isEmpty()) Onyx.centred(search.trim().isEmpty() ? "None of your packs changes this." : "No pack matches the search.", x + w / 2, top + CARD_H + 30, 14, false, th.muted);
        Onyx.unclip();
        bar(th, x + w + 10, top, room, listH, scroll);
        trim();
    }

    /** Whether the client's own crosshair hides the pack's. */
    private boolean ownCrosshair() {
        if (!"crosshair".equals(part.id)) return false;
        try {
            Class<?> type = Class.forName("dev.cbui.feature.crosshair.CrosshairModule");
            Object module = Class.forName("dev.cbui.feature.Features").getMethod("get", Class.class).invoke(null, type);
            return module != null && Boolean.TRUE.equals(type.getMethod("enabled").invoke(module));
        } catch (Throwable other) {
            return false;
        }
    }

    /** One look, or (null) the card that leaves the part alone. */
    private void card(Onyx.Theme th, final Look look, float x, float y, float w, float top, float bottom) {
        Recipe.Choice own = recipe.choice(part);
        boolean on = !drawnOn(part) && (look == null ? own == null : own != null && look.matches(own));
        boolean hover = over(x, y, w, CARD_H) && py >= top && py < bottom;
        int fill = on ? Onyx.mix(th.card | 0xFF000000, th.accent, 0.17f) : th.card;
        Onyx.round(x, y, w, CARD_H, th.rs + 2, hover ? Onyx.mix(fill, th.text, 0.06f) : fill);
        if (on || hover) Onyx.outline(x, y, w, CARD_H, th.rs + 2, on ? 2 : 1, on ? th.accent : th.line);
        String title, sub;
        if (look == null) {
            Recipe.Choice from = part.parent == null ? null : recipe.choice(part.parent);
            title = from == null ? "Leave as it is" : "Same as " + part.parent.label;
            sub = from == null ? "From your resource packs" : from.isDefault ? "Minecraft" : LegacyText.clean(from.packName);
            Onyx.centred("—", x + w / 2, y + PIC_H / 2 - 6, 20, true, th.muted);
        } else {
            title = title(look);
            sub = (look.resolution > 0 ? look.resolution + "x" : "") + (look.isDefault ? (look.resolution > 0 ? "  ·  " : "") + "The game's own" : "");
            if (!look.alsoIn.isEmpty()) sub += (sub.isEmpty() ? "" : "  ·  ") + "also in " + look.alsoIn.size() + (look.alsoIn.size() == 1 ? " pack" : " packs");
            if (sub.isEmpty()) sub = look.files + (look.files == 1 ? " file" : " files");
            // a lighter plate: many swords and tools are nearly black
            Onyx.round(x + 8, y + 8, w - 16, PIC_H - 6, th.rs, Onyx.mix(th.panel | 0xFF000000, th.text, th.light ? 0.10f : 0.16f));
            pictures(th, look, x + 14, y + 12, w - 28, PIC_H - 14);
        }
        Onyx.text(Onyx.fit(title, 13.5f, true, w - 24), x + 12, y + PIC_H + 8, 13.5f, true, th.text);
        Onyx.text(Onyx.fit(sub, 12, false, w - 24), x + 12, y + PIC_H + 28, 12, false, th.muted);
        hit(x, y, w, CARD_H, top, bottom, new Runnable() { @Override public void run() { choose(look); } });
        if (hover && look != null && !editable().isEmpty()) editButton(th, x + w - 58, y + 12, top, bottom, look);
    }

    private void editButton(Onyx.Theme th, float x, float y, float top, float bottom, final Look look) {
        boolean hover = over(x, y, 46, 24) && py >= top && py < bottom;
        Onyx.round(x, y, 46, 24, th.rs, hover ? th.primary : Onyx.mix(th.panel | 0xFF000000, th.text, 0.06f));
        Onyx.label("Edit", x, y, 46, 24, 12.5f, true, hover ? th.primaryText : th.text);
        hit(x, y, 46, 24, top, bottom, new Runnable() { @Override public void run() { edit(look); } });
    }

    private Part editableOf;
    private List<Texture> editable = Collections.emptyList();

    /** The textures of the open part that can be drawn on. */
    private List<Texture> editable() {
        if (editableOf != part) {
            editableOf = part;
            editable = maker.textures(part);
        }
        return editable;
    }

    /** What the player drew for this part. */
    private void drawnCard(Onyx.Theme th, List<Texture> drawn, float x, float y, float w, float top, float bottom) {
        boolean on = drawnOn(part), hover = over(x, y, w, CARD_H) && py >= top && py < bottom;
        int fill = on ? Onyx.mix(th.card | 0xFF000000, th.accent, 0.17f) : th.card;
        Onyx.round(x, y, w, CARD_H, th.rs + 2, hover ? Onyx.mix(fill, th.text, 0.06f) : fill);
        if (on || hover) Onyx.outline(x, y, w, CARD_H, th.rs + 2, on ? 2 : 1, on ? th.accent : th.line);
        Onyx.round(x + 8, y + 8, w - 16, PIC_H - 6, th.rs, Onyx.mix(th.panel | 0xFF000000, th.text, th.light ? 0.10f : 0.16f));
        Shown s = drawnPictures(drawn);
        int n = s.textures.size();
        float cell = n == 0 ? 0 : (w - 28 - 6 * (n - 1)) / n;
        for (int i = 0; i < n; i++) picture(s, i, x + 14 + i * (cell + 6), y + 12, cell, PIC_H - 14);
        Onyx.text("Drawn by you", x + 12, y + PIC_H + 8, 13.5f, true, th.text);
        Onyx.text(Onyx.fit(drawn.size() == 1 ? drawn.get(0).label : drawn.size() + " textures", 12, false, w - 24), x + 12, y + PIC_H + 28, 12, false, th.muted);
        hit(x, y, w, CARD_H, top, bottom, new Runnable() { @Override public void run() { status = ""; useDrawn(!drawnOn(part)); } });
        if (hover) editButton(th, x + w - 58, y + 12, top, bottom, null);
    }

    /** Small pictures of the first few drawings of the open part. */
    private Shown drawnPictures(List<Texture> drawn) {
        String key = part.id + "|drawn";
        visible.add(key);
        Shown s = shown.get(key);
        if (s != null) return s;
        final Shown mine = new Shown();
        mine.crosshair = "crosshair".equals(part.id);
        mine.pics = new ArrayList<Picture>();
        shown.put(key, mine);
        List<Texture> few = drawn.subList(0, Math.min(3, drawn.size()));
        mine.request = maker.thumbs(few, null, recipe, LiveMix.below(), LiveMix.drawn().all(few), new ThumbListener() {
            @Override public void thumb(Texture t, final Picture p) {
                handedOver.add(new Runnable() {
                    @Override public void run() {
                        List<Picture> all = new ArrayList<Picture>(mine.pics);
                        all.add(p);
                        upload(mine, Collections.singletonList(p));
                        mine.pics = all;
                    }
                });
            }
        });
        return mine;
    }

    private void pictures(Onyx.Theme th, Look look, float x, float y, float w, float h) {
        // the game's own look has the same id in every part
        String key = part.id + '|' + look.id;
        visible.add(key);
        Shown s = shown.get(key);
        if (s == null) {
            s = new Shown();
            s.crosshair = "crosshair".equals(part.id);
            shown.put(key, s);
            final Shown mine = s;
            s.request = maker.pictures(look, new PictureListener() {
                @Override public void pictures(Look of, final List<Picture> list) {
                    handedOver.add(new Runnable() { @Override public void run() { upload(mine, list); } });
                }
            });
        }
        if (s.pics == null || s.pics.isEmpty()) {
            if (s.pics != null) Onyx.centred(part.hasPictures() ? "No picture" : look.files + (look.files == 1 ? " file" : " files"), x + w / 2, y + h / 2 - 8, 13, false, th.muted);
            return;
        }
        int n = s.pics.size();
        if (n >= 3) {
            // the first (the diamond sword, the health hearts, the sky itself) large, the next four two by two beside it
            Picture first = s.pics.get(0);
            float gap = 5, big = Math.min(w * 0.56f, h * first.width / first.height);
            int columns = n <= 3 ? 1 : 2;
            float small = Math.min((h - gap) / 2 * 1.6f, (w - big - gap * (columns + 1)) / columns), tall = (h - gap) / 2;
            float wide = 0; // no wider than the widest of the small ones needs
            for (int i = 1; i < Math.min(n, 5); i++) {
                Picture p = s.pics.get(i);
                wide = Math.max(wide, p.width * Math.min(small / p.width, tall / p.height));
            }
            float left = x + (w - big - gap * (columns + 1) - wide * columns) / 2;
            picture(s, 0, left, y, big, h);
            for (int i = 1; i < Math.min(n, 5); i++)
                picture(s, i, left + big + 2 * gap + ((i - 1) / 2) * (wide + gap), y + ((i - 1) % 2) * (tall + gap), wide, tall);
            return;
        }
        float gap = 6, cell = (w - gap * (n - 1)) / n, total = gap * (n - 1);
        float[] widths = new float[n];
        for (int i = 0; i < n; i++) {
            Picture p = s.pics.get(i);
            total += widths[i] = p.width * Math.min(cell / p.width, h / p.height);
        }
        float at = x + (w - total) / 2;
        for (int i = 0; i < n; i++) {
            picture(s, i, at, y, widths[i], h);
            at += widths[i] + gap;
        }
    }

    /** Picture {@code i} as large as fits, in the middle of the box. */
    private void picture(Shown s, int i, float x, float y, float w, float h) {
        Picture p = s.pics.get(i);
        float k = Math.min(w / p.width, h / p.height), pw = p.width * k, ph = p.height * k;
        Onyx.image(s.textures.get(i), x + (w - pw) / 2, y + (h - ph) / 2, pw, ph, 0, 0, 1, 1);
    }

    private void upload(Shown s, List<Picture> list) {
        // the screen was closed, or the look scrolled far away, while the pictures were read
        if (closed || !shown.containsValue(s)) return;
        s.pics = list;
        for (Picture p : list) {
            DynamicTexture t = new DynamicTexture(p.width, p.height);
            int[] to = t.getTextureData();
            System.arraycopy(p.argb, 0, to, 0, p.width * p.height);
            // the game inverts what is behind the crosshair by its brightness: black is not seen, however solid it is
            if (s.crosshair) for (int i = 0; i < to.length; i++) {
                int c = to[i], bright = Math.max(c >> 16 & 255, Math.max(c >> 8 & 255, c & 255));
                to[i] = (c >>> 24) * bright / 255 << 24 | 0xFFFFFF;
            }
            t.updateDynamicTexture();
            s.textures.add(mc.getTextureManager().getDynamicTextureLocation("luka-pack-maker", t));
        }
    }

    /** Lets go of the pictures seen longest ago. */
    private void trim() {
        if (shown.size() <= KEPT) return;
        for (Iterator<Map.Entry<String, Shown>> it = shown.entrySet().iterator(); it.hasNext() && shown.size() > KEPT; ) {
            Map.Entry<String, Shown> e = it.next();
            if (visible.contains(e.getKey())) continue;
            free(e.getValue());
            it.remove();
        }
    }

    private void bar(Onyx.Theme th, float x, float y, float room, float all, float at) {
        if (all <= room + 1) return;
        float h = Math.max(30, room * room / all);
        Onyx.round(x, y + (room - h) * at / (all - room), 4, h, 2, Onyx.fade(th.muted, 0.6f));
    }

    private void nameBox(Onyx.Theme th, float sw, float sh, boolean blink) {
        Onyx.rect(0, 0, sw, sh, 0x80000000);
        hit(0, 0, sw, sh, new Runnable() { @Override public void run() { name = null; } });
        float w = 400, h = 160, x = (sw - w) / 2, y = (sh - h) / 2;
        Onyx.panel(th, x, y, w, h, th.r);
        hit(x, y, w, h, new Runnable() { @Override public void run() { } });
        Onyx.text("Name of the texture pack", x + 20, y + 18, 17, true, th.text);
        Onyx.field(th, x + 20, y + 52, w - 40, 38, name, "Name", true, blink);
        float by = y + 106;
        Onyx.button(th, x + w - 120, by, 100, 36, "Save", true, Onyx.inside(px, py, x + w - 120, by, 100, 36));
        hit(x + w - 120, by, 100, 36, new Runnable() { @Override public void run() { saveNamed(); } });
        Onyx.button(th, x + w - 228, by, 100, 36, "Cancel", false, Onyx.inside(px, py, x + w - 228, by, 100, 36));
        hit(x + w - 228, by, 100, 36, new Runnable() { @Override public void run() { name = null; } });
    }

    private void saveNamed() {
        String as = name == null ? "" : name.trim();
        if (as.isEmpty()) return;
        name = null;
        try {
            LiveMix.rename(recipe, as);
        } catch (IOException ignored) {
            // the name is only a suggestion for next time
        }
        build(as);
    }

    // ---- input ----

    @Override protected void mouseClicked(int mouseX, int mouseY, int button) {
        if (button != 0) return;
        px = Onyx.units(mouseX);
        py = Onyx.units(mouseY);
        searching = false;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (!Onyx.inside(px, py, h.x, h.y, h.w, h.h)) continue;
            if (h.action != null) {
                h.action.run();
                LiveMix.clickSound();
            }
            return;
        }
        mc.displayGuiScreen(parent); // beside the panel
    }

    @Override public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel == 0 || name != null) return;
        if (px < gridX - 20) sideScrollTo -= Math.signum(wheel) * 60;
        else scrollTo -= Math.signum(wheel) * 80;
    }

    @Override protected void keyTyped(char c, int key) {
        if (name != null) {
            if (key == Keyboard.KEY_ESCAPE) name = null;
            else if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) saveNamed();
            else if (key == Keyboard.KEY_BACK) { if (!name.isEmpty()) name = name.substring(0, name.length() - 1); }
            else if (c >= 32 && c != 127 && name.length() < 60) name += c;
            return;
        }
        if (key == Keyboard.KEY_ESCAPE) {
            if (!search.isEmpty()) search = "";
            else mc.displayGuiScreen(parent);
        } else if (key == Keyboard.KEY_BACK) {
            if (!search.isEmpty()) search = search.substring(0, search.length() - 1);
            scrollTo = 0;
        } else if (key == Keyboard.KEY_NEXT || key == Keyboard.KEY_PRIOR) scrollTo += (key == Keyboard.KEY_NEXT ? 1 : -1) * room * 0.8f;
        else if (c >= 32 && c != 127 && search.length() < 60) {
            search += c;
            searching = true;
            scrollTo = 0;
        }
    }
}
