package dev.fastpacks.mix;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;

/**
 * What was learnt about the packs, kept between sessions: file lists by path, size and date, fingerprints by contents and
 * the small preview pictures. Everything in it can be made again, so a damaged file is simply dropped.
 */
final class Store {
    private static final int MAGIC = 0x4C4D4958, VERSION = 8;
    private static final int MAX_PRINTS = 160000, MAX_VERDICTS = 100000, MAX_LISTINGS = 2000;
    private static final int MAX_THUMBS = 6000;

    private static final class Known {
        final long size, date;
        final Listing listing;

        Known(long size, long date, Listing listing) {
            this.size = size;
            this.date = date;
            this.listing = listing;
        }
    }

    private final Catalogue catalogue;
    private final File folder, file, thumbs;
    private final Map<String, Known> listings = new LinkedHashMap<String, Known>(64, 0.75f, true);
    private final Map<Long, Print> prints = new LinkedHashMap<Long, Print>(1024, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, Print> eldest) {
            return size() > MAX_PRINTS;
        }
    };
    private final Map<Long, Boolean> verdicts = new HashMap<Long, Boolean>();
    private boolean loaded, dirty;
    private int thumbsWritten;

    Store(Catalogue catalogue, File folder) {
        this.catalogue = catalogue;
        this.folder = folder;
        this.file = new File(folder, catalogue.modern ? "looks-1.8.9.bin" : "looks-1.7.10.bin");
        this.thumbs = new File(folder, "pictures");
    }

    synchronized Listing listing(File pack) {
        load();
        Known k = listings.get(pack.getPath());
        return k != null && k.size == pack.length() && k.date == pack.lastModified() ? k.listing : null;
    }

    synchronized void listing(File pack, long size, long date, Listing listing) {
        load();
        listings.put(pack.getPath(), new Known(size, date, listing));
        dirty = true;
    }

    synchronized Print print(long key) {
        load();
        return prints.get(key);
    }

    synchronized void print(long key, Print print) {
        prints.put(key, print);
        dirty = true;
    }

    synchronized Boolean verdict(long key) {
        return verdicts.get(key);
    }

    synchronized void verdict(long key, boolean same) {
        if (verdicts.size() >= MAX_VERDICTS) verdicts.clear();
        verdicts.put(key, same);
        dirty = true;
    }

    private void load() {
        if (loaded) return;
        loaded = true;
        if (!file.isFile()) return;
        Map<String, Known> l = new LinkedHashMap<String, Known>();
        Map<Long, Print> p = new LinkedHashMap<Long, Print>();
        Map<Long, Boolean> v = new HashMap<Long, Boolean>();
        CheckedInputStream sum = null;
        try {
            sum = new CheckedInputStream(new BufferedInputStream(new FileInputStream(file), 1 << 16), new CRC32());
            DataInputStream in = new DataInputStream(sum);
            if (in.readInt() != MAGIC || in.readInt() != VERSION || in.readInt() != catalogue.hash) return;
            for (int n = count(in, MAX_LISTINGS); n > 0; n--) {
                String path = in.readUTF();
                l.put(path, new Known(in.readLong(), in.readLong(), Listing.read(in, catalogue)));
            }
            for (int n = count(in, MAX_PRINTS); n > 0; n--) {
                long key = in.readLong(), a = in.readLong(), b = in.readLong();
                int w = in.readInt(), h = in.readInt(), fw = in.readInt(), fh = in.readInt(), len = in.readUnsignedShort();
                byte[] coarse = new byte[len];
                in.readFully(coarse);
                p.put(key, w == 0 ? Print.BROKEN : new Print(a, b, w, h, fw, fh, coarse));
            }
            for (int n = count(in, MAX_VERDICTS); n > 0; n--) v.put(in.readLong(), in.readBoolean());
            long expected = sum.getChecksum().getValue();
            if (in.readLong() != expected) return;
            listings.putAll(l);
            prints.putAll(p);
            verdicts.putAll(v);
        } catch (IOException | RuntimeException damaged) {
            // read again from the packs
        } finally {
            if (sum != null) try {
                sum.close();
            } catch (IOException ignored) {
                // only read from
            }
        }
    }

    private static int count(DataInputStream in, int max) throws IOException {
        int n = in.readInt();
        if (n < 0 || n > max) throw new IOException("damaged");
        return n;
    }

    /** Writes what changed; a failure only means the work is done again next time. */
    synchronized void save() {
        if (!dirty) return;
        dirty = false;
        File tmp = new File(folder, file.getName() + ".tmp");
        try {
            Files.createDirectories(folder.toPath());
            try (CheckedOutputStream sum = new CheckedOutputStream(new BufferedOutputStream(new FileOutputStream(tmp), 1 << 16), new CRC32())) {
                DataOutputStream out = new DataOutputStream(sum);
                out.writeInt(MAGIC);
                out.writeInt(VERSION);
                out.writeInt(catalogue.hash);
                int skip = Math.max(0, listings.size() - MAX_LISTINGS);
                out.writeInt(listings.size() - skip);
                for (Map.Entry<String, Known> e : listings.entrySet()) {
                    if (skip-- > 0) continue;
                    out.writeUTF(e.getKey());
                    out.writeLong(e.getValue().size);
                    out.writeLong(e.getValue().date);
                    e.getValue().listing.write(out, catalogue.slots.size());
                }
                out.writeInt(prints.size());
                for (Map.Entry<Long, Print> e : prints.entrySet()) {
                    Print p = e.getValue();
                    out.writeLong(e.getKey());
                    out.writeLong(p.a);
                    out.writeLong(p.b);
                    out.writeInt(p.width);
                    out.writeInt(p.height);
                    out.writeInt(p.fileWidth);
                    out.writeInt(p.fileHeight);
                    out.writeShort(p.coarse.length);
                    out.write(p.coarse);
                }
                out.writeInt(verdicts.size());
                for (Map.Entry<Long, Boolean> e : verdicts.entrySet()) {
                    out.writeLong(e.getKey());
                    out.writeBoolean(e.getValue());
                }
                out.flush();
                long value = sum.getChecksum().getValue();
                out.writeLong(value);
                out.flush();
            }
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            tmp.delete();
        }
    }

    Png thumb(long key) {
        File f = new File(thumbs, Hash.hex(key) + ".png");
        if (!f.isFile() || f.length() > 1 << 18) return null;
        try {
            Png p = Png.read(PackFiles.readAll(new FileInputStream(f), 1 << 18));
            return p.width <= Previews.WIDE && p.height <= Previews.WIDE ? p : null;
        } catch (IOException damaged) {
            return null;
        }
    }

    void thumb(long key, Png picture) {
        File tmp = null;
        try {
            synchronized (this) {
                Files.createDirectories(thumbs.toPath());
                if (thumbsWritten++ % 500 == 0) prune();
            }
            tmp = File.createTempFile("new", ".tmp", thumbs);
            Files.write(tmp.toPath(), Png.write(picture.width, picture.height, picture.argb, 2));
            Files.move(tmp.toPath(), new File(thumbs, Hash.hex(key) + ".png").toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            if (tmp != null) tmp.delete();
        }
    }

    /** Keeps the newest pictures; also clears temporary files of a session that was killed. */
    private void prune() {
        final File[] all = thumbs.listFiles();
        if (all == null) return;
        long old = System.currentTimeMillis() - 3600000L;
        for (File f : all) if (f.getName().endsWith(".tmp") && f.lastModified() < old) f.delete();
        if (all.length <= MAX_THUMBS) return;
        final Map<File, Long> dates = new HashMap<File, Long>();
        for (File f : all) dates.put(f, f.lastModified());
        Arrays.sort(all, new Comparator<File>() {
            @Override
            public int compare(File x, File y) {
                return Long.compare(dates.get(x), dates.get(y));
            }
        });
        for (int i = 0; i < all.length - MAX_THUMBS * 3 / 4; i++) if (all[i].getName().endsWith(".png")) all[i].delete();
    }
}
