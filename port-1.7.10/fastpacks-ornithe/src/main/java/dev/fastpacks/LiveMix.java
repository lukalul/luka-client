package dev.fastpacks;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.fastpacks.mix.BuildListener;
import dev.fastpacks.mix.BuildOptions;
import dev.fastpacks.mix.BuildResult;
import dev.fastpacks.mix.Drawn;
import dev.fastpacks.mix.PackMaker;
import dev.fastpacks.mix.Recipe;
import dev.fastpacks.mix.VanillaFiles;
import dev.fastpacks.mixin.ResourcePackEntryInvoker;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.ResourcePackRepository;
import net.minecraft.client.resources.ResourcePackRepository$Entry;

/**
 * The player's own mix (see the mix package) kept on above the chosen resource packs. The mix is a normal pack zip in
 * {@code fastpacks/mix}; {@link #withMix} adds it as the topmost entry whenever the game asks which packs are on, so every
 * reader of that list (the game, custom colours, connected textures) sees it. It is never written to the game's options:
 * switched off, or without this mod, the packs are exactly as they were chosen.
 */
public final class LiveMix {
    private static boolean loaded, on;
    private static String fileName = "";
    /** What the mix in use was built from (see {@link #stamp}). */
    private static String builtFrom = "";
    private static PackMaker maker;
    private static Recipe recipe;
    private static Drawn drawn;
    private static ResourcePackRepository$Entry entry;
    private static File entryFile;

    private LiveMix() { }

    /** Where the built mixes are kept. */
    public static File folder() {
        return new File(Minecraft.getMinecraft().mcDataDir, "fastpacks/mix");
    }

    private static File stateFile() {
        return new File(folder(), "state.json");
    }

    private static synchronized void load() {
        if (loaded) return;
        loaded = true;
        File f = stateFile();
        if (!f.isFile()) return;
        try {
            JsonObject o = new JsonParser().parse(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)).getAsJsonObject();
            on = o.has("on") && o.get("on").getAsBoolean();
            builtFrom = o.has("from") ? o.get("from").getAsString() : "";
            // a bare name only: the state file never points outside the folder
            fileName = o.has("file") ? new File(o.get("file").getAsString()).getName() : "";
        } catch (Throwable broken) {
            on = false;
            fileName = "";
        }
        // built packs of earlier sessions (the game keeps the one in use open, so they cannot go when they are replaced)
        File[] old = folder().listFiles();
        if (old != null) for (File zip : old)
            if (zip.getName().startsWith("mix-") && zip.getName().endsWith(".zip") && !zip.getName().equals(fileName)) zip.delete();
    }

    private static synchronized void save() {
        JsonObject o = new JsonObject();
        o.addProperty("on", on);
        o.addProperty("file", fileName);
        o.addProperty("from", builtFrom);
        try {
            folder().mkdirs();
            File tmp = new File(folder(), "state.json.tmp");
            Files.write(tmp.toPath(), o.toString().getBytes(StandardCharsets.UTF_8));
            Files.move(tmp.toPath(), stateFile().toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (Throwable error) {
            FastPacks.reportOnce("mix state", error);
        }
    }

    /** Whether the mix is switched on. */
    public static boolean on() {
        load();
        return on;
    }

    /** Whether a built mix exists. */
    public static boolean built() {
        load();
        return !fileName.isEmpty() && new File(folder(), fileName).isFile();
    }

    /** A new file for a build: the one in use stays open in the game and cannot be replaced. */
    public static File nextFile() {
        folder().mkdirs();
        File f;
        int n = 1;
        do f = new File(folder(), "mix-" + Long.toString(System.currentTimeMillis(), 36) + "-" + n++ + ".zip"); while (f.exists());
        return f;
    }

    /** Uses {@code zip} (from {@link #nextFile}) from now on, or no mix at all when null; reloads the game's resources. Client thread only. */
    public static void use(File zip, String stamp) {
        set(zip, stamp);
        on = zip != null;
        save();
        Minecraft.getMinecraft().refreshResources();
    }

    private static void set(File zip, String stamp) {
        load();
        fileName = zip == null ? "" : zip.getName();
        builtFrom = stamp;
        checkedAt = 0;
        save();
    }

    /** The switch: the game's resources are reloaded when it changes something. Client thread only. */
    public static void on(boolean value) {
        load();
        if (on == value) return;
        on = value;
        save();
        if (built()) Minecraft.getMinecraft().refreshResources();
    }

    /** The chosen packs with the mix as the last (strongest) one; {@code chosen} itself while there is none. */
    public static List<ResourcePackRepository$Entry> withMix(ResourcePackRepository owner, List<ResourcePackRepository$Entry> chosen) {
        if (!on() || !built()) return chosen;
        try {
            File file = new File(folder(), fileName);
            if (entry == null || !file.equals(entryFile)) {
                ResourcePackRepository$Entry made = ResourcePackEntryInvoker.fastpacks$create(owner, file);
                made.updateResourcePack();
                entry = made;
                entryFile = file;
            }
            List<ResourcePackRepository$Entry> all = new ArrayList<ResourcePackRepository$Entry>(chosen.size() + 1);
            all.addAll(chosen);
            all.add(entry);
            return all;
        } catch (Throwable error) {
            FastPacks.reportOnce("mix pack", error);
            return chosen;
        }
    }

    // ---- the choices, and building them ----

    /** One for the whole game: it remembers what is in the packs, so the screen opens at once the next time. */
    public static synchronized PackMaker maker() {
        if (maker == null) maker = new PackMaker(MODERN, new File(Minecraft.getMinecraft().mcDataDir, "fastpacks/mix-cache"), VanillaFiles.of(Minecraft.class));
        return maker;
    }

    /** The textures the player drew. Client thread only. */
    public static Drawn drawn() {
        if (drawn == null) drawn = new Drawn(maker().catalogue(), new File(folder(), "drawn"));
        return drawn;
    }

    /** To call after a drawing was saved, removed or switched: the built mix may not fit any more. */
    public static void drawnChanged() {
        checkedAt = 0;
    }

    /** Whether a mix would have nothing in it. */
    public static boolean nothing(Recipe r) {
        return r.isEmpty() && drawn().on().isEmpty();
    }

    /** What a build of the mix needs besides the choices. */
    public static BuildOptions options(File target, String description) {
        BuildOptions o = new BuildOptions(target);
        o.description = description;
        o.below = below();
        o.drawn = drawn().on();
        return o;
    }

    /** Gets the end of {@link #rebuild}, on the client thread. */
    public interface Done {
        /** @param problem null when it worked, @param left what had to be left out */
        void done(String problem, List<String> left);
    }

    private static boolean rebuilding, again;

    /** Builds the mix from the choices and drawings and switches it on; without any, the mix goes. Client thread only. */
    public static void rebuild(final Done done) {
        if (rebuilding) {
            // one more after it, with everything that changed meanwhile
            again = true;
            waiting = done;
            return;
        }
        if (nothing(recipe())) {
            if (built()) use(null, "");
            done.done(null, Collections.<String>emptyList());
            return;
        }
        rebuilding = true;
        final String stamp = stamp(recipe());
        maker().build(recipe(), options(nextFile(), MIX), new BuildListener() {
            @Override public void progress(int now, int total) { }
            @Override public void built(final BuildResult result) {
                onGameThread(new Runnable() {
                    @Override public void run() {
                        if (next()) return;
                        for (String note : result.notes) FastPacks.LOG.info("Pack Maker: {}", note);
                        use(result.file, stamp);
                        done.done(null, result.notes);
                    }
                });
            }
            @Override public void failed(final IOException error) {
                onGameThread(new Runnable() { @Override public void run() { if (!next()) done.done(String.valueOf(error.getMessage()), Collections.<String>emptyList()); } });
            }
        });
    }

    private static Done waiting;

    private static boolean next() {
        rebuilding = false;
        if (!again) return false;
        again = false;
        rebuild(waiting);
        return true;
    }

    public static final String MIX = "My mix, made with luka's Pack Maker";

    private static File recipeFile() {
        return new File(folder(), "recipe.json");
    }

    /** The player's choices. Client thread only. */
    public static Recipe recipe() {
        if (recipe == null) {
            try {
                recipe = Recipe.load(recipeFile());
            } catch (IOException broken) {
                FastPacks.LOG.warn("The Pack Maker's choices could not be read: {}", broken.toString());
                // kept beside it, so a file damaged by hand can be repaired
                recipeFile().renameTo(new File(folder(), "recipe.broken.json"));
                recipe = new Recipe();
            }
        }
        return recipe;
    }

    public static void saveRecipe(Recipe r) throws IOException {
        folder().mkdirs();
        r.save(recipeFile());
        checkedAt = 0;
    }

    /** Keeps the name last used for "Save as texture pack"; a name alone does not make the built mix out of date. */
    public static void rename(Recipe r, String name) throws IOException {
        boolean fits = built() && stamp(r).equals(builtFrom);
        r.name(name);
        saveRecipe(r);
        if (fits) {
            builtFrom = stamp(r);
            save();
        }
    }

    /** The chosen packs' files, strongest first, without the mix. */
    public static List<File> below() {
        List<File> out = new ArrayList<File>();
        try {
            for (Object o : Minecraft.getMinecraft().getResourcePackRepository().getRepositoryEntries()) {
                if (o == entry) continue;
                File f = ((ResourcePackEntryInvoker) o).fastpacks$file();
                if (f != null) out.add(f);
            }
        } catch (Throwable error) {
            FastPacks.reportOnce("packs below the mix", error);
        }
        Collections.reverse(out);
        return out;
    }

    /** Names a set of choices together with the packs below: the same again means the built mix still fits. */
    public static String stamp(Recipe r) {
        return stamp(r, below());
    }

    private static String stamp(Recipe r, List<File> below) {
        try {
            MessageDigest sha = MessageDigest.getInstance("SHA-1");
            File saved = recipeFile();
            if (saved.isFile()) sha.update(Files.readAllBytes(saved.toPath()));
            sha.update(drawn().stamp().getBytes(StandardCharsets.UTF_8));
            for (File f : below) sha.update((f.getPath() + '|' + f.lastModified() + '\n').getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : sha.digest()) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (Exception error) {
            return "";
        }
    }

    private static long checkedAt;
    private static boolean checked;

    /** Whether the built mix is what these choices give (asked every frame, looked up twice a second). */
    public static boolean current(Recipe r) {
        long now = System.currentTimeMillis();
        if (now - checkedAt > 500) {
            checkedAt = now;
            checked = stamp(r).equals(builtFrom);
        }
        return checked;
    }

    /**
     * The chosen packs are about to change to {@code below} (strongest first): hearts, hotbar and crosshair share one picture
     * with their neighbours, so a mix that is on is built again on them first. {@code then} runs on the client thread either way.
     */
    public static void chosen(List<File> below, final Runnable then) {
        if (!on() || !built()) { then.run(); return; }
        final String stamp = stamp(recipe(), below);
        if (stamp.equals(builtFrom) || nothing(recipe())) { then.run(); return; }
        BuildOptions options = options(nextFile(), MIX);
        options.below = below;
        maker().build(recipe(), options, new BuildListener() {
            @Override public void progress(int done, int total) { }
            @Override public void built(final BuildResult result) {
                onGameThread(new Runnable() { @Override public void run() { set(result.file, stamp); then.run(); } });
            }
            @Override public void failed(IOException error) {
                FastPacks.LOG.warn("The mix could not be built on the new packs, the old one stays: {}", error.toString());
                onGameThread(then);
            }
        });
    }

    // ---- what differs between the game versions ----

    private static final boolean MODERN = false;

    public static void onGameThread(Runnable run) {
        Minecraft.getMinecraft().addScheduledTask(run);
    }

    public static void clickSound() {
        Minecraft mc = Minecraft.getMinecraft();
        mc.getSoundHandler().playSound(net.minecraft.client.audio.PositionedSoundRecord.createPositionedSoundRecord(new net.minecraft.util.ResourceLocation("gui.button.press"), 1.0F));
    }
}
