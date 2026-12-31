package dev.fastpacks.mix;

import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** What is different between two built mixes, sorted by what the game has to load again for it. */
public final class Changes {
    /** Pictures of their own ({@code textures/gui/icons.png}), also ones beside the plain ones ({@code mcpatcher/sky/...}). */
    public final Set<String> textures = new LinkedHashSet<String>();
    /** Pictures that lie on the sheet of blocks and items ({@code textures/items/apple.png}). */
    public final Set<String> sprites = new LinkedHashSet<String>();
    /** Sound files ({@code sounds/random/bow.ogg}). */
    public final Set<String> sounds = new LinkedHashSet<String>();
    /** Models, connected textures or custom items: the sheet has other pictures on it, or blocks another shape. */
    public boolean sheet;
    /** Files that say how something is coloured or animated. */
    public boolean rules;
    /** Colours that are kept in the blocks of the world. */
    public boolean colours;
    public boolean sky, fonts, language, soundList;
    /** The programs of the graphics card for the views of mobs and the like. */
    public boolean shaders;
    /** Something this class does not know. */
    public boolean everything;

    private Changes() { }

    /** Either file may be null: no mix. */
    public static Changes between(File before, File after) throws IOException {
        return between(sums(before), sums(after));
    }

    /** The files of two lists of packs, by their names in the packs, with a number that tells what is in them. */
    public static Changes between(Map<String, Long> a, Map<String, Long> b) {
        Set<String> names = new TreeSet<String>(a.keySet());
        names.addAll(b.keySet());
        Changes c = new Changes();
        for (String name : names) {
            Long x = a.get(name), y = b.get(name);
            if (x == null || !x.equals(y)) c.add(name);
        }
        return c;
    }

    private static Map<String, Long> sums(File zip) throws IOException {
        if (zip == null) return Collections.emptyMap();
        Map<String, Long> out = new HashMap<String, Long>();
        ZipFile open = new ZipFile(zip);
        try {
            for (Enumeration<? extends ZipEntry> e = open.entries(); e.hasMoreElements(); ) {
                ZipEntry one = e.nextElement();
                if (!one.isDirectory()) out.put(one.getName(), one.getCrc() << 24 ^ one.getSize());
            }
        } finally {
            open.close();
        }
        return out;
    }

    private void add(String name) {
        if (!name.startsWith("assets/")) return; // the pack's own picture and texts
        if (!name.startsWith(PackFiles.ASSETS)) {
            everything = true;
            String path = name.substring(7);
            int end = path.indexOf('/');
            if (end < 0) return;
            path = path.substring(end + 1);
            if (path.endsWith(".png.mcmeta")) path = path.substring(0, path.length() - 7);
            if (path.startsWith("models/") || path.startsWith("blockstates/") || path.startsWith("textures/blocks/") || path.startsWith("textures/items/")) sheet = true;
            else if (path.endsWith(".png")) textures.add(name.substring(7, 7 + end) + ":" + path);
            else if (path.startsWith("sounds/")) sounds.add(name.substring(7, 7 + end) + ":" + path);
            else if (path.equals("sounds.json")) soundList = true;
            else if (path.startsWith("lang/")) language = true;
            return;
        }
        String path = name.substring(PackFiles.ASSETS.length());
        if (path.endsWith(".png.mcmeta")) path = path.substring(0, path.length() - 7);
        if (path.startsWith("textures/blocks/") || path.startsWith("textures/items/")) {
            if (path.endsWith(".png")) sprites.add(path);
            return;
        }
        if (path.endsWith(".png")) textures.add(path);
        if (path.startsWith("textures/colormap/")) rules = colours = true;
        else if (path.startsWith("textures/font/") || path.startsWith("font/")) fonts = true;
        else if (path.startsWith("models/") || path.startsWith("blockstates/")) sheet = true;
        else if (path.startsWith("mcpatcher/") || path.startsWith("optifine/")) {
            String rest = path.substring(path.indexOf('/') + 1);
            if (rest.startsWith("ctm/")) sheet = true;
            else if (rest.startsWith("cit/") || rest.equals("cit.properties")) sheet = rules = true;
            else if (rest.startsWith("sky/")) sky = true;
            else {
                rules = true;
                if (rest.startsWith("font/")) fonts = true;
                if (rest.startsWith("colormap/") || rest.startsWith("color")) colours = true;
            }
        } else if (path.startsWith("sounds/")) sounds.add(path);
        else if (path.equals("sounds.json")) soundList = true;
        else if (path.startsWith("lang/")) language = true;
        else if (path.startsWith("shaders/")) everything = shaders = true;
        else if (!path.startsWith("texts/") && !path.startsWith("textures/")) everything = true;
    }

    /** Whether a picture of its own is another one now. */
    public boolean shows(String domain, String path) {
        return textures.contains(domain.equals("minecraft") ? path : domain + ":" + path);
    }

    @Override
    public String toString() {
        return textures.size() + " pictures, " + sprites.size() + " blocks and items, " + sounds.size() + " sounds" + (sheet ? ", models or connected textures" : "")
                + (rules ? ", rules" : "") + (colours ? ", colours" : "") + (sky ? ", sky" : "") + (fonts ? ", fonts" : "") + (language ? ", language" : "") + (soundList ? ", the list of sounds" : "")
                + (everything ? ", other files" : "");
    }
}
