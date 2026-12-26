package dev.fastpacks.mix;

import dev.fastpacks.pack.ExtraPacks;
import dev.fastpacks.pack.NestedPacks;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.PriorityBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Finds every different look of every part of the game in the player's packs and builds chosen ones into a pack of their
 * own. All work happens on a few background threads; every method except {@link #buildNow} returns at once.
 */
public final class PackMaker implements AutoCloseable {
    private static final long PAUSE = 100_000_000L;
    /** Pictures for the tiles on screen come before reading more packs. */
    private static final int BUILD = 0, PICTURES = 1, LOOKS = 2, SAVE = 3;

    private final Catalogue catalogue;
    private final Store store;
    private final Reader reader;
    private final Scanner scanner;
    private final ThreadPoolExecutor workers;
    private final AtomicLong order = new AtomicLong();

    private final Object lock = new Object();
    private File folder;
    private List<PackSource> packs = Collections.emptyList();
    private boolean listed = true;
    /** Folder packs have no single date that shows a change, so they are listed once after each {@code setPack...} call. */
    private Map<String, Listing> folders = new HashMap<String, Listing>();

    /**
     * @param modern true for 1.8.9, false for 1.7.10
     * @param cacheFolder where file lists, fingerprints and small pictures are kept; may be deleted at any time
     * @param vanilla the plain game's files, or null when they cannot be read (there is no "Default" look then)
     */
    public PackMaker(boolean modern, File cacheFolder, VanillaFiles vanilla) {
        catalogue = Catalogue.of(modern);
        store = new Store(catalogue, cacheFolder.getAbsoluteFile());
        reader = new Reader(catalogue, store, vanilla);
        scanner = new Scanner(catalogue, new Rules(catalogue), new Models(catalogue, vanilla));
        int threads = Math.max(1, Math.min(3, Runtime.getRuntime().availableProcessors() / 3));
        final AtomicInteger n = new AtomicInteger();
        workers = new ThreadPoolExecutor(threads, threads, 20, TimeUnit.SECONDS, new PriorityBlockingQueue<Runnable>(), new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "PackMaker-" + n.incrementAndGet());
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            }
        });
        workers.allowCoreThreadTimeOut(true);
    }

    /** A piece of work with its place in the queue. */
    private final class Task implements Runnable, Comparable<Task> {
        private final int kind;
        private final long number = order.incrementAndGet();
        private final Runnable work;

        Task(int kind, Runnable work) {
            this.kind = kind;
            this.work = work;
        }

        @Override
        public void run() {
            try {
                work.run();
            } catch (RuntimeException | StackOverflowError | OutOfMemoryError e) {
                // one broken pack must not end the thread; whoever waits is told by its own finally block
                org.apache.logging.log4j.LogManager.getLogger("FastPacks").warn("Pack Maker: {}", e.toString());
            }
        }

        @Override
        public int compareTo(Task o) {
            return kind != o.kind ? Integer.compare(kind, o.kind) : Long.compare(number, o.number);
        }
    }

    private boolean submit(int kind, Runnable work) {
        try {
            workers.execute(new Task(kind, work));
            return true;
        } catch (java.util.concurrent.RejectedExecutionException closed) {
            return false;
        }
    }

    public Catalogue catalogue() {
        return catalogue;
    }

    /** Uses every pack of the game's pack folder, its sub-folders and the extra folders. Read again at the next request. */
    public void setPackFolder(File resourcePacks) {
        synchronized (lock) {
            folder = resourcePacks.getAbsoluteFile();
            listed = false;
            folders = new HashMap<String, Listing>();
        }
    }

    /** Uses exactly these packs, in this order. */
    public void setPacks(List<PackSource> list) {
        synchronized (lock) {
            packs = Collections.unmodifiableList(new ArrayList<PackSource>(list));
            listed = true;
            folders = new HashMap<String, Listing>();
        }
    }

    /** The packs in use; lists the folder when that has not happened yet, so not for the game thread. */
    List<PackSource> packs() {
        synchronized (lock) {
            if (!listed) {
                listed = true;
                packs = Collections.unmodifiableList(find(folder));
            }
            return packs;
        }
    }

    private static List<PackSource> find(File root) {
        List<File> files = new ArrayList<File>();
        File[] top = root.listFiles();
        if (top != null) for (File f : top) {
            if (f.isFile() ? f.getName().toLowerCase(Locale.ROOT).endsWith(".zip") : NestedPacks.isPackDirectory(f)) files.add(f);
        }
        NestedPacks.collect(root, files);
        ExtraPacks.collect(root, files);
        List<PackSource> out = new ArrayList<PackSource>();
        for (File f : files) out.add(new PackSource(f, name(f)));
        Collections.sort(out, new Comparator<PackSource>() {
            @Override
            public int compare(PackSource x, PackSource y) {
                int c = x.name.compareToIgnoreCase(y.name);
                return c != 0 ? c : x.file.compareTo(y.file);
            }
        });
        return out;
    }

    private static String name(File f) {
        String n = f.getName();
        return n.toLowerCase(Locale.ROOT).endsWith(".zip") ? n.substring(0, n.length() - 4) : n;
    }

    Listing listing(PackSource pack) {
        boolean dir = pack.file.isDirectory();
        Map<String, Listing> seen;
        synchronized (lock) {
            seen = folders;
        }
        if (dir) synchronized (seen) {
            Listing l = seen.get(pack.file.getPath());
            if (l != null) return l;
        }
        else {
            Listing l = store.listing(pack.file);
            if (l != null) return l;
        }
        // read before the pack is, so a pack changed meanwhile is read again next time
        long size = pack.file.length(), date = pack.file.lastModified();
        Listing l = scanner.scan(pack.file);
        if (dir) synchronized (seen) {
            seen.put(pack.file.getPath(), l);
        }
        else if (pack.file.isFile()) store.listing(pack.file, size, date, l);
        return l;
    }

    /** What a pack has for a part; its prints may be incomplete once the request is cancelled. */
    Grouper.Found found(PackSource pack, Part part, Request request) {
        Listing listing = listing(pack);
        List<Listing.Item> wanted = new ArrayList<Listing.Item>();
        for (Listing.Item i : listing.items) if (part.covers(i.slot.part)) wanted.add(i);
        Grouper.Found f = new Grouper.Found(pack, listing, reader.prints(pack, listing, wanted, request));
        for (int world = 0; world < 2; world++) if (part.covers(catalogue.sky(world))) {
            List<Print> prints = reader.prints(pack, listing.sky[world], request);
            for (int i = 0; i < prints.size(); i++) if (prints.get(i).usable()) {
                f.layers.add(listing.sky[world].get(i));
                f.layerPrints.add(prints.get(i));
                f.layerWorlds.add(world);
            }
        }
        return f;
    }

    /** Looks for every different look of a part; the listener gets the growing list. */
    public Request looks(Part part, LookListener listener) {
        if (part == null) throw new NullPointerException("part");
        Request request = new Request();
        final Search search = new Search(part, listener, request);
        if (!submit(LOOKS, new Runnable() {
            @Override
            public void run() {
                search.start();
            }
        })) request.cancel();
        return request;
    }

    /** One running {@link #looks} request: packs are read in any order and added in list order. */
    private final class Search {
        private final Part part;
        private final LookListener listener;
        private final Request request;
        private final Grouper grouper;
        private final Map<Integer, Grouper.Found> waiting = new HashMap<Integer, Grouper.Found>();
        private int next, total;
        private long told;

        Search(Part part, LookListener listener, Request request) {
            this.part = part;
            this.listener = listener;
            this.request = request;
            this.grouper = new Grouper(part, catalogue, reader);
        }

        void start() {
            if (request.cancelled()) return;
            final List<PackSource> list = packs();
            total = list.size();
            synchronized (this) {
                tell(total == 0);
            }
            for (int i = 0; i < total; i++) {
                final int at = i;
                submit(LOOKS, new Runnable() {
                    @Override
                    public void run() {
                        if (request.cancelled()) return;
                        Grouper.Found f = null;
                        try {
                            f = found(list.get(at), part, request);
                        } finally {
                            done(at, f);
                        }
                    }
                });
            }
        }

        private synchronized void done(int at, Grouper.Found f) {
            if (request.cancelled()) return;
            waiting.put(at, f);
            while (waiting.containsKey(next)) {
                Grouper.Found n = waiting.remove(next++);
                if (n != null) try {
                    grouper.add(n);
                } catch (RuntimeException | OutOfMemoryError e) {
                    // the search still has to end, only without this pack
                    org.apache.logging.log4j.LogManager.getLogger("FastPacks").warn("Pack Maker: {} skipped: {}", n.pack.name, e.toString());
                }
            }
            if (next == total || System.nanoTime() - told > PAUSE) tell(next == total);
        }

        private void tell(boolean finished) {
            if (request.cancelled()) return;
            if (finished) request.finish();
            lastBefore = grouper.before;
            List<Look> now = grouper.looks();
            listener.looks(part, now, next, total, finished);
            told = System.nanoTime();
            if (finished) saveSoon();
        }
    }

    /** How many packs had something for the last finished part, for measuring. */
    volatile int lastBefore;

    private void saveSoon() {
        submit(SAVE, new Runnable() {
            @Override
            public void run() {
                store.save();
            }
        });
    }

    /** Draws the small pictures of a look. */
    public Request pictures(final Look look, final PictureListener listener) {
        final Request request = new Request();
        submit(PICTURES, new Runnable() {
            @Override
            public void run() {
                if (request.cancelled()) return;
                List<Picture> pictures = Collections.emptyList();
                try {
                    pictures = Previews.draw(look.shots, reader, store, request);
                } finally {
                    if (!request.cancelled()) {
                        request.finish();
                        listener.pictures(look, pictures);
                    }
                }
            }
        });
        return request;
    }

    /** The textures of a part that can be drawn: its own and those of its smaller parts. */
    public List<Texture> textures(Part part) {
        List<Texture> out = new ArrayList<Texture>();
        for (Part p : catalogue.all) if (part.covers(p)) for (Slot s : p.own) {
            Texture t = Texture.of(s, catalogue);
            if (t != null) out.add(t);
        }
        return out;
    }

    /** The smaller parts whose look this one can wear, the same kind of thing first; empty when there is none. */
    public List<Part> lenders(Part part) {
        List<Part> out = new ArrayList<Part>(), others = new ArrayList<Part>();
        if (part.parent == null) return out;
        List<Texture> own = textures(part);
        if (!own.isEmpty()) for (Part p : catalogue.all) if (p.parent != null && Lend.pairs(own, textures(p)) != null) (p.parent == part.parent ? out : others).add(p);
        out.addAll(others);
        return out;
    }

    /** For every texture of a part the one it gets from a lender. */
    public Map<Texture, Texture> lent(Part part, Part lender) {
        Map<Texture, Texture> pairs = Lend.pairs(textures(part), textures(lender));
        if (pairs == null) throw new IllegalArgumentException(lender + " does not fit " + part);
        return pairs;
    }

    /**
     * Reads a texture to draw on.
     *
     * @param look the look to start from, or null for the player's own drawing, else what is in use
     * @param below the packs that are on, strongest first
     */
    public Request open(final Texture texture, final Look look, Recipe recipe, final List<File> below, final List<Drawn.Item> drawn, final OriginalListener listener) {
        final Request request = new Request();
        final Recipe own = recipe.copy();
        submit(PICTURES, new Runnable() {
            @Override
            public void run() {
                if (request.cancelled()) return;
                Original o = null;
                IOException error = null;
                try (Origins origins = new Origins(PackMaker.this, reader, own, below, drawn)) {
                    o = origins.original(texture, look);
                } catch (IOException e) {
                    error = e;
                } catch (RuntimeException | OutOfMemoryError e) {
                    error = new IOException("the texture could not be read: " + e, e);
                }
                if (request.cancelled()) return;
                request.finish();
                if (error == null) listener.opened(o);
                else listener.failed(error);
            }
        });
        return request;
    }

    /** Small pictures of textures as they look now, or in {@code look} when it is not null. */
    public Request thumbs(final List<Texture> textures, final Look look, Recipe recipe, final List<File> below, final List<Drawn.Item> drawn, final ThumbListener listener) {
        final Request request = new Request();
        final Recipe own = recipe.copy();
        submit(LOOKS, new Runnable() {
            @Override
            public void run() {
                try (Origins origins = new Origins(PackMaker.this, reader, own, below, drawn)) {
                    for (Texture t : textures) {
                        if (request.cancelled()) return;
                        Picture p = origins.thumb(t, look);
                        if (p != null) listener.thumb(t, p);
                    }
                }
                request.finish();
            }
        });
        return request;
    }

    /** Builds the chosen looks into a pack in the background. */
    public Request build(Recipe recipe, final BuildOptions options, final BuildListener listener) {
        final Request request = new Request();
        final Recipe own = recipe.copy();
        submit(BUILD, new Runnable() {
            @Override
            public void run() {
                BuildResult result = null;
                IOException error = null;
                try {
                    result = new MixBuilder(PackMaker.this, reader, scanner, store).build(own, options, listener, request);
                } catch (IOException e) {
                    error = e;
                } catch (RuntimeException | OutOfMemoryError e) {
                    error = new IOException("the mix could not be built: " + e, e);
                }
                request.finish();
                if (error == null) listener.built(result);
                else if (!request.cancelled()) listener.failed(error);
                saveSoon();
            }
        });
        return request;
    }

    /** Builds on the calling thread; may take seconds. */
    public BuildResult buildNow(Recipe recipe, BuildOptions options) throws IOException {
        return new MixBuilder(this, reader, scanner, store).build(recipe.copy(), options, null, null);
    }

    /**
     * A file for a new pack: the name made safe for Windows, numbered when it is taken. The file is not created.
     */
    public static File freeFile(File folder, String name) {
        StringBuilder b = new StringBuilder();
        String raw = name == null ? "" : name;
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            // the game reads the paragraph sign in pack names as a colour, so it stays
            if (c < 32 || c == 127 || "\\/:*?\"<>|".indexOf(c) >= 0 || Character.isSurrogate(c)) continue;
            b.append(c);
        }
        String clean = b.toString().trim();
        if (clean.toLowerCase(Locale.ROOT).endsWith(".zip")) clean = clean.substring(0, clean.length() - 4);
        if (clean.length() > 80) clean = clean.substring(0, 80);
        while (clean.endsWith(".") || clean.endsWith(" ")) clean = clean.substring(0, clean.length() - 1);
        if (clean.isEmpty()) clean = "My mix";
        String device = clean.toUpperCase(Locale.ROOT).split("\\.", 2)[0].trim();
        if (Arrays.asList("CON", "PRN", "AUX", "NUL", "CONIN$", "CONOUT$").contains(device) || device.matches("(COM|LPT)[0-9\u00b9\u00b2\u00b3]")) clean = "_" + clean;
        File f = new File(folder, clean + ".zip");
        for (int n = 2; f.exists() || new File(folder, f.getName().substring(0, f.getName().length() - 4)).exists(); n++) f = new File(folder, clean + " " + n + ".zip");
        return f;
    }

    /** Stops all work. What was learnt so far is written on the way out. */
    @Override
    public void close() {
        workers.getQueue().clear();
        saveSoon();
        workers.shutdown();
    }
}
