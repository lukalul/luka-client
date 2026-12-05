package dev.fastpacks.pack;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

/**
 * Opens pack zips that new Java refuses ("invalid CEN header ..."). Some protected ("bypass") packs put broken bytes in the
 * zip's index: file names or comments that are not valid text, junk extra fields, fake encrypted entries. Old Java (and
 * clients on it) never checked those, Java 17+/21 refuses the whole zip, so the pack silently does not load.
 *
 * When the normal open fails, this writes a copy of the zip with only the index rebuilt (comments and extra fields dropped,
 * broken names turned into readable text, unreadable entries left out; the file data is copied unchanged) into
 * {@code <game>/fastpacks/fixed/} and opens that. The copy is made once per pack version and reused.
 */
public final class SafeZips {
    private static final int EOCD = 0x06054b50, CEN = 0x02014b50, CENHDR = 46, ENDHDR = 22;
    private static final Logger LOG = LogManager.getLogger("FastPacks");
    private static final Object LOCK = new Object();
    private static volatile File dirOverride;
    private static final java.util.Set<String> LOGGED = java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    private SafeZips() {}

    /** Same as {@code new ZipFile(file)}, but repairs a zip that new Java rejects. */
    public static ZipFile open(File file) throws IOException {
        try {
            return new ZipFile(file);
        } catch (ZipException first) {
            try {
                File fixed = fixedCopy(file);
                ZipFile zip = new ZipFile(fixed);
                if (LOGGED.add(file.getAbsolutePath()))
                    LOG.info("Opened pack {} through a repaired copy ({})", file.getName(), first.getMessage());
                return zip;
            } catch (Throwable t) {
                first.addSuppressed(t);
                throw first;
            }
        }
    }

    /** For tests: where repaired copies go (null = the game folder). */
    public static void setDirectory(File dir) { dirOverride = dir; }

    private static File directory() {
        File dir = dirOverride;
        if (dir != null) return dir;
        try {
            return net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("fastpacks").resolve("fixed").toFile();
        } catch (Throwable t) {
            return new File("fastpacks", "fixed");
        }
    }

    static File fixedCopy(File file) throws IOException {
        String pathKey = hex(file.getAbsolutePath()).substring(0, 16);
        String name = pathKey + "_" + hex(file.length() + ":" + file.lastModified()).substring(0, 16) + ".zip";
        synchronized (LOCK) {
            File dir = directory();
            File out = new File(dir, name);
            if (out.isFile()) return out;
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("cannot make " + dir);
            File[] old = dir.listFiles((d, n) -> n.startsWith(pathKey + "_"));
            if (old != null) for (File f : old) f.delete();
            File tmp = new File(dir, name + ".tmp");
            try {
                rebuild(file, tmp);
            } catch (IOException | RuntimeException e) {
                tmp.delete();
                throw e;
            }
            Files.move(tmp.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return out;
        }
    }

    /** Copies everything before the zip index, then writes a clean index and end record. */
    static void rebuild(File src, File dst) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(src, "r")) {
            long len = in.length();
            if (len < ENDHDR) throw new ZipException("too short");
            int tailLen = (int) Math.min(len, ENDHDR + 0xFFFF);
            byte[] tail = new byte[tailLen];
            in.seek(len - tailLen);
            in.readFully(tail);
            ByteBuffer t = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN);
            long endPos = -1, cenSize = 0, cenOff = 0;
            for (int i = tailLen - ENDHDR; i >= 0; i--) {
                if (t.getInt(i) != EOCD) continue;
                long pos = len - tailLen + i;
                long size = t.getInt(i + 12) & 0xFFFFFFFFL, off = t.getInt(i + 16) & 0xFFFFFFFFL;
                if (size == 0xFFFFFFFFL || off == 0xFFFFFFFFL) throw new ZipException("zip64 is not repaired");
                if (size <= pos && off <= pos - size) { endPos = pos; cenSize = size; cenOff = off; break; }
            }
            if (endPos < 0) throw new ZipException("no end record");
            long cenStart = endPos - cenSize;
            if (cenSize > Integer.MAX_VALUE / 2) throw new ZipException("index too big");
            byte[] cen = new byte[(int) cenSize];
            in.seek(cenStart);
            in.readFully(cen);
            ByteBuffer c = ByteBuffer.wrap(cen).order(ByteOrder.LITTLE_ENDIAN);

            java.io.ByteArrayOutputStream index = new java.io.ByteArrayOutputStream(cen.length);
            int count = 0, dropped = 0, renamed = 0;
            int pos = 0;
            while (pos + CENHDR <= cen.length && c.getInt(pos) == CEN) {
                int flag = c.getShort(pos + 8) & 0xFFFF, method = c.getShort(pos + 10) & 0xFFFF;
                long csize = c.getInt(pos + 20) & 0xFFFFFFFFL, size = c.getInt(pos + 24) & 0xFFFFFFFFL;
                long loc = c.getInt(pos + 42) & 0xFFFFFFFFL;
                int nlen = c.getShort(pos + 28) & 0xFFFF, elen = c.getShort(pos + 30) & 0xFFFF, clen = c.getShort(pos + 32) & 0xFFFF;
                int next = pos + CENHDR + nlen + elen + clen;
                if (next > cen.length) break;
                byte[] rawName = new byte[nlen];
                System.arraycopy(cen, pos + CENHDR, rawName, 0, nlen);
                boolean zip64 = csize == 0xFFFFFFFFL || size == 0xFFFFFFFFL || loc == 0xFFFFFFFFL;
                if ((flag & 1) != 0 || (method != 0 && method != 8) || zip64 || nlen == 0) {
                    dropped++;
                    pos = next;
                    continue;
                }
                byte[] nameBytes = rawName;
                if (!validUtf8(rawName)) {
                    nameBytes = new String(rawName, StandardCharsets.ISO_8859_1).getBytes(StandardCharsets.UTF_8);
                    if (nameBytes.length > 0xFFFF) { dropped++; pos = next; continue; }
                    renamed++;
                }
                byte[] head = new byte[CENHDR];
                System.arraycopy(cen, pos, head, 0, CENHDR);
                ByteBuffer h = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
                h.putShort(8, (short) (flag | 0x800));
                h.putShort(28, (short) nameBytes.length);
                h.putShort(30, (short) 0);
                h.putShort(32, (short) 0);
                index.write(head);
                index.write(nameBytes);
                count++;
                pos = next;
            }
            if (count == 0) throw new ZipException("no readable entries");
            if (count > 0xFFFF) throw new ZipException("too many entries to repair");
            byte[] newCen = index.toByteArray();
            ByteBuffer end = ByteBuffer.allocate(ENDHDR).order(ByteOrder.LITTLE_ENDIAN);
            end.putInt(EOCD).putShort((short) 0).putShort((short) 0).putShort((short) count).putShort((short) count)
                    .putInt(newCen.length).putInt((int) cenOff).putShort((short) 0);
            try (FileOutputStream out = new FileOutputStream(dst); FileChannel src2 = in.getChannel()) {
                FileChannel dch = out.getChannel();
                long done = 0;
                while (done < cenStart) done += src2.transferTo(done, cenStart - done, dch);
                out.write(newCen);
                out.write(end.array());
            }
            LOG.info("Repaired the zip index of {}: {} entries kept, {} names fixed, {} unreadable left out",
                    src.getName(), count, renamed, dropped);
        }
    }

    private static boolean validUtf8(byte[] b) {
        try {
            StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b));
            return true;
        } catch (CharacterCodingException e) {
            return false;
        }
    }

    private static String hex(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte x : d) sb.append(String.format("%02x", x & 0xFF));
            return sb.toString();
        } catch (Exception e) {
            return String.format("%040x", s.hashCode() & 0xFFFFFFFFL);
        }
    }
}
