package dev.fastpacks.mix;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** What one pack has for the catalogue, without any picture data: small enough to keep for hundreds of packs. */
final class Listing {
    /** A file that supplies a slot. */
    static final class Item {
        final Slot slot;
        /** Which of the slot's paths. */
        final int alternative;
        final long key;

        Item(Slot slot, int alternative, long key) {
            this.slot = slot;
            this.alternative = alternative;
            this.key = key;
        }

        String path() {
            return slot.paths[alternative];
        }
    }

    /** A layer of a custom sky. */
    static final class Layer {
        final int index;
        final String properties, picture;
        final long key;

        Layer(int index, String properties, String picture, long key) {
            this.index = index;
            this.properties = properties;
            this.picture = picture;
            this.key = key;
        }
    }

    /** A file that is not a look itself but belongs to a part and travels with it. */
    static final class Companion {
        static final int COPY = 0, CTM = 1, CIT = 2, ANIM = 3, MODEL = 4, MOB = 5, NOTE = 6;
        final int kind;
        final Part part;
        /** The file, or the sentence of a note. */
        final String path;

        Companion(int kind, Part part, String path) {
            this.kind = kind;
            this.part = part;
            this.path = path;
        }
    }

    static final Listing EMPTY = new Listing();

    final List<Item> items = new ArrayList<Item>();
    @SuppressWarnings("unchecked")
    final List<Layer>[] sky = new List[] {new ArrayList<Layer>(0), new ArrayList<Layer>(0)};
    final List<Companion> companions = new ArrayList<Companion>(0);
    /** Why the pack cannot be read, or null. */
    String error;

    void write(DataOutput out, int fixedSlots) throws IOException {
        out.writeUTF(error == null ? "" : error.length() > 200 ? error.substring(0, 200) : error);
        out.writeInt(items.size());
        for (Item i : items) {
            boolean dynamic = i.slot.id >= fixedSlots;
            out.writeInt(dynamic ? -1 : i.slot.id);
            if (dynamic) out.writeUTF(i.slot.paths[0]);
            out.writeByte(i.alternative);
            out.writeLong(i.key);
        }
        for (List<Layer> world : sky) {
            out.writeInt(world.size());
            for (Layer l : world) {
                out.writeInt(l.index);
                out.writeUTF(l.properties);
                out.writeUTF(l.picture);
                out.writeLong(l.key);
            }
        }
        out.writeInt(companions.size());
        for (Companion c : companions) {
            out.writeByte(c.kind);
            out.writeInt(c.part.index);
            out.writeUTF(c.path);
        }
    }

    static Listing read(DataInput in, Catalogue catalogue) throws IOException {
        Listing l = new Listing();
        String error = in.readUTF();
        l.error = error.isEmpty() ? null : error;
        for (int n = in.readInt(); n > 0; n--) {
            int id = in.readInt();
            String path = id < 0 ? in.readUTF() : null;
            int alternative = in.readByte();
            long key = in.readLong();
            if (id >= catalogue.slots.size()) throw new IOException("unknown slot");
            if (path != null) {
                List<Catalogue.Hit> hits = catalogue.lookup(path);
                if (hits.isEmpty()) continue;
                l.items.add(new Item(hits.get(0).slot, 0, key));
            } else {
                Slot slot = catalogue.slots.get(id);
                if (alternative < 0 || alternative >= slot.paths.length) throw new IOException("unknown path");
                l.items.add(new Item(slot, alternative, key));
            }
        }
        for (int w = 0; w < 2; w++) for (int n = in.readInt(); n > 0; n--) l.sky[w].add(new Layer(in.readInt(), in.readUTF(), in.readUTF(), in.readLong()));
        for (int n = in.readInt(); n > 0; n--) {
            int kind = in.readByte(), part = in.readInt();
            if (part < 0 || part >= catalogue.all.size()) throw new IOException("unknown part");
            l.companions.add(new Companion(kind, catalogue.all.get(part), in.readUTF()));
        }
        return l;
    }
}
