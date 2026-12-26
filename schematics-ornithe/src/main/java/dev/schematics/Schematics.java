package dev.schematics;

import dev.schematics.gui.SchematicsScreen;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.world.IWorldAccess;
import net.minecraft.world.World;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.input.Keyboard;

/**
 * The building the player has open, and the keys and clicks around it. It only ever draws: it places no blocks and sends nothing.
 * With no building open every hook returns at once.
 */
public final class Schematics {
    public static final Logger LOG = LogManager.getLogger("Schematics");
    /** What the next click on a block does. */
    public static final int NOTHING = 0, PLACE = 1, FIRST = 2, SECOND = 3;

    private static final Minecraft mc = Minecraft.getMinecraft();
    private static final Set<String> told = Collections.synchronizedSet(new HashSet<String>());
    private static ExecutorService worker;
    private static KeyBinding open, show, up, down, lead, skip;
    private static World world;
    private static Building building;
    private static int picking;
    private static boolean held;
    private static BlockPos first, second;
    /** Counts the orders to the worker, so that only the latest one's answer is used. */
    private static int order;
    public static boolean busy;
    public static String problem = "";

    private Schematics() { }

    static void once(String what, Throwable error) {
        if (told.add(what)) LOG.warn("Problem with " + what, error);
    }

    public static File folder() {
        return new File(mc.mcDataDir, "schematics");
    }

    public static void start() {
        try {
            Settings.load();
            open = new KeyBinding("Open Schematics", Keyboard.KEY_NONE, "luka");
            show = new KeyBinding("Show or hide the schematic", Keyboard.KEY_NONE, "luka");
            up = new KeyBinding("Schematic: one layer up", Keyboard.KEY_NONE, "luka");
            down = new KeyBinding("Schematic: one layer down", Keyboard.KEY_NONE, "luka");
            lead = new KeyBinding("Schematic: build guide", Keyboard.KEY_NONE, "luka");
            skip = new KeyBinding("Schematic: skip this step", Keyboard.KEY_NONE, "luka");
            KeyBinding[] mine = {open, show, up, down, lead, skip};
            File options = new File(mc.mcDataDir, "options.txt");
            // the game read its options before these keys existed
            if (options.isFile()) for (String line : Files.readAllLines(options.toPath(), StandardCharsets.UTF_8)) for (KeyBinding key : mine) {
                String name = "key_" + key.getKeyDescription() + ":";
                if (line.startsWith(name)) try {
                    key.setKeyCode(Integer.parseInt(line.substring(name.length()).trim()));
                } catch (NumberFormatException damaged) {
                    // stays unset
                }
            }
            KeyBinding[] old = mc.gameSettings.keyBindings, all = Arrays.copyOf(old, old.length + mine.length);
            System.arraycopy(mine, 0, all, old.length, mine.length);
            mc.gameSettings.keyBindings = all;
            KeyBinding.resetKeyBindingArrayAndHash();
        } catch (IOException | RuntimeException error) {
            LOG.error("Schematics could not start", error);
        }
    }

    static void work(Runnable job) {
        if (worker == null) worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override public Thread newThread(Runnable r) {
                Thread t = new Thread(r, "Schematics");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            }
        });
        worker.execute(job);
    }

    // ---- the building

    public static Building building() {
        return building;
    }

    /** Whether the building is drawn; for the card in the mods menu. */
    public static boolean on() {
        return Settings.on;
    }

    public static void on(boolean value) {
        Settings.on = value;
        Settings.save();
    }

    /** Opens a file of the schematics folder in front of the player. */
    public static void load(String file) {
        load(file, false, 0, null, 0, 0);
    }

    static void load(final String file, final boolean mirrored, final int turns, final int[] at, final int layerMode, final int layer) {
        final World in = mc.theWorld;
        if (in == null) return;
        final int mine = ++order;
        busy = true;
        problem = "";
        work(new Runnable() {
            @Override public void run() {
                Building made = null;
                String wrong = "";
                try {
                    Schematic s = Schematic.read(new File(folder(), file));
                    made = new Building(in, s, turned(s, mirrored, turns), mirrored, turns, file);
                } catch (IOException error) {
                    wrong = error.getMessage();
                } catch (OutOfMemoryError error) {
                    wrong = "This building is too large for the memory the game has.";
                } catch (RuntimeException error) {
                    LOG.warn("Reading " + file, error);
                    wrong = "This file is damaged or is not a schematic.";
                }
                final Building b = made;
                final String say = wrong;
                mc.addScheduledTask(new Runnable() {
                    @Override public void run() {
                        if (mine != order || mc.theWorld != in) return;
                        busy = false;
                        problem = say;
                        if (b == null) return;
                        b.layerMode = layerMode;
                        b.layer = Math.max(0, Math.min(b.shape.height - 1, layer));
                        if (at != null) {
                            b.x = at[0];
                            b.y = at[1];
                            b.z = at[2];
                        } else {
                            Settings.on = true;
                            front(b);
                        }
                        use(b);
                    }
                });
            }
        });
    }

    private static Schematic turned(Schematic s, boolean mirrored, int turns) {
        if (mirrored) s = s.changed(States.FLIP_X);
        for (int i = 0; i < turns; i++) s = s.changed(States.TURN);
        return s;
    }

    /** Replaces the building; null takes it away. */
    private static void use(Building b) {
        if (building != null && building != b) building.free();
        stopGuide();
        building = b;
        remember();
        again = true;
    }

    public static void remove() {
        order++;
        busy = false;
        problem = "";
        use(null);
    }

    private static void remember() {
        Building b = building;
        Settings.last = b == null ? "" : where() + "\n" + b.file + "\n" + b.x + "\n" + b.y + "\n" + b.z + "\n" + b.turns + "\n" + b.mirrored + "\n" + b.layerMode + "\n" + b.layer;
        Settings.save();
    }

    /** The world the player is in, as far as the client can tell worlds apart. */
    private static String where() {
        String name = mc.getIntegratedServer() != null ? "world " + mc.getIntegratedServer().getFolderName() : mc.getCurrentServerData() != null ? "server " + mc.getCurrentServerData().serverIP : "?";
        return name + " " + mc.theWorld.provider.getDimensionId();
    }

    /** A quarter turn to the right (States.TURN) or mirrored, around its middle. */
    public static void change(final int how) {
        final Building old = building;
        if (old == null || busy) return;
        // any order of turns and mirrorings is one mirroring at most, then turns
        final boolean mirrored = how == States.TURN ? old.mirrored : !old.mirrored;
        final int turns = (how == States.TURN ? old.turns + 1 : how == States.FLIP_X ? 4 - old.turns : 6 - old.turns) & 3;
        final int mine = ++order;
        busy = true;
        work(new Runnable() {
            @Override public void run() {
                final Building b = new Building(old.world, old.original, turned(old.original, mirrored, turns), mirrored, turns, old.file);
                mc.addScheduledTask(new Runnable() {
                    @Override public void run() {
                        if (mine != order || building != old) return;
                        busy = false;
                        b.x = old.x + old.shape.width / 2 - b.shape.width / 2;
                        b.y = old.y;
                        b.z = old.z + old.shape.length / 2 - b.shape.length / 2;
                        b.layerMode = old.layerMode;
                        b.layer = old.layer;
                        use(b);
                    }
                });
            }
        });
    }

    /** Puts it in front of the player, two blocks away, its middle ahead of them. */
    private static void front(Building b) {
        EntityPlayer p = mc.thePlayer;
        EnumFacing f = p.getHorizontalFacing();
        int px = MathHelper.floor_double(p.posX), pz = MathHelper.floor_double(p.posZ), w = b.shape.width, l = b.shape.length;
        b.x = f == EnumFacing.EAST ? px + 2 : f == EnumFacing.WEST ? px - 1 - w : px - w / 2;
        b.z = f == EnumFacing.SOUTH ? pz + 2 : f == EnumFacing.NORTH ? pz - 1 - l : pz - l / 2;
        b.y = MathHelper.floor_double(p.posY + 0.01);
    }

    public static void toPlayer() {
        if (building == null) return;
        front(building);
        building.moved();
        remember();
        restart();
    }

    /** Moves it as the player sees it: to the right, up, and away from them. */
    public static void move(int right, int up, int away) {
        if (building == null) return;
        EnumFacing f = mc.thePlayer.getHorizontalFacing(), r = f.rotateY();
        building.x += r.getFrontOffsetX() * right + f.getFrontOffsetX() * away;
        building.y += up;
        building.z += r.getFrontOffsetZ() * right + f.getFrontOffsetZ() * away;
        building.moved();
        remember();
        restart();
    }

    public static void layer(int mode, int layer) {
        if (building == null) return;
        building.layerMode = mode;
        building.layer = Math.max(0, Math.min(building.shape.height - 1, layer));
        building.all();
        remember();
    }

    /** After a change to how it looks. */
    public static void look() {
        if (building != null) building.all();
        Settings.save();
    }

    /** The textures or the light of blocks changed. */
    public static void again() {
        if (building != null) building.all();
    }

    // ---- the guide

    private static Guide guide;
    /** Whether the order has to be worked out (again); not at once, for a building that is moved step by step. */
    private static boolean again;
    private static long calm, ended;
    /** What the box on the screen says; null for nothing. */
    private static Object[] says;

    static Guide guide() {
        return guide;
    }

    public static void guide(boolean on) {
        Settings.guide = on;
        Settings.save();
        restart();
        calm = 0;
    }

    /** Works out the order anew, from where the player is now. */
    public static void restart() {
        stopGuide();
        again = true;
        calm = System.currentTimeMillis() + 600;
    }

    /** The filler that is known is that of the building where it stands now. */
    static void fillersHere() {
        Guide.place(where() + "|" + building.file + "|" + building.x + "," + building.y + "," + building.z);
    }

    private static void stopGuide() {
        if (guide != null) guide.stop();
        Lead.forget();
        guide = null;
        says = null;
    }

    /** Leaves out the step to do now, until the others are done. */
    public static void skip() {
        if (guide != null && guide.ready()) guide.skip();
    }

    /** Of the guide, for the menu: how far the thinking is (1 when it leads, 0 without one), and what is wrong. */
    public static float thinking() {
        return guide == null ? 0 : guide.ready() ? 1 : Math.min(0.99f, guide.progress());
    }

    public static String guideProblem() {
        return guide == null ? "" : guide.problem;
    }

    /** Filler blocks still to place. */
    public static int fillersLeft() {
        return guide == null ? 0 : guide.left(Order.FILL);
    }

    /** For the test bot: the step to do now as "what x y z block data feetX feetY feetZ, left to place, fill, break". */
    public static String debug() {
        Guide g = guide;
        if (g == null || !g.ready()) return "waiting " + (g == null ? "" : g.state + " " + g.problem);
        int[] next = new int[1];
        String left = ", " + g.left(0) + " " + g.left(1) + " " + g.left(2) + " hard " + g.hard();
        if (g.next(next) == 0) return "end" + left;
        int[] p = g.at(next[0]), f = g.stand(next[0]);
        int id = g.id(next[0]);
        return g.what(next[0]) + " " + (building.x + p[0]) + " " + (building.y + p[1]) + " " + (building.z + p[2]) + " " + net.minecraft.block.Block.blockRegistry.getNameForObject(net.minecraft.block.Block.getBlockById(id & 4095)) + " " + (id >> 12)
            + " " + (building.x + f[0]) + " " + (building.y + f[1]) + " " + (building.z + f[2]) + left;
    }

    /** For the box on the screen: the item, a line, a smaller line, how much is done (0 to 1),
     * whether something is lacking, and perhaps which way to turn; or null. */
    public static Object[] says() {
        return says;
    }

    private static void lead() {
        if (!Settings.guide || !Settings.on || building == null) {
            if (guide != null) stopGuide();
            again = true;
            return;
        }
        if (guide == null) {
            if (!again || System.currentTimeMillis() < calm) return;
            again = false;
            fillersHere();
            guide = new Guide(building);
        }
        guide.tick();
        if (guide.stranger()) {
            restart();
            return;
        }
        says = Lead.says(building, guide);
        // the last word stays for a moment
        if (says[0] != null || !guide.ready()) ended = 0;
        else if (ended == 0) ended = System.currentTimeMillis();
        else if (System.currentTimeMillis() - ended > 10_000) says = null;
    }

    // ---- picking blocks in the world

    public static int picking() {
        return picking;
    }

    public static void pick(int what) {
        picking = what;
        if (what == FIRST) first = second = null;
        mc.displayGuiScreen(null);
    }

    /** The corners of the part to save, or null. */
    public static BlockPos first() {
        return first;
    }

    public static BlockPos second() {
        return second;
    }

    public static void forgetCorners() {
        first = second = null;
    }

    private static MovingObjectPosition looked() {
        Entity e = mc.getRenderViewEntity();
        MovingObjectPosition hit = e == null ? null : e.rayTrace(128, 1);
        return hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK ? null : hit;
    }

    /** A press of the attack button: true when it was ours, and the game must not hit anything. */
    public static boolean attack() {
        if (picking == NOTHING) return held = false; // a new press, so the one that picked is over
        held = true;
        MovingObjectPosition hit = looked();
        if (hit == null) return true;
        BlockPos at = hit.getBlockPos();
        if (picking == PLACE) {
            picking = NOTHING;
            if (building != null) {
                BlockPos on = at.offset(hit.sideHit);
                building.x = on.getX() - building.shape.width / 2;
                building.y = on.getY();
                building.z = on.getZ() - building.shape.length / 2;
                building.moved();
                remember();
                restart();
            }
            mc.ingameGUI.setRecordPlaying("", false);
        } else if (picking == FIRST) {
            first = at;
            picking = SECOND;
        } else {
            second = at;
            picking = NOTHING;
            mc.ingameGUI.setRecordPlaying("", false);
            mc.displayGuiScreen(new SchematicsScreen(null));
        }
        return true;
    }

    /** The button that picked something is still down: it must not start to break the block. */
    public static boolean held() {
        return held || picking != NOTHING;
    }

    /** A press of the use button: true when it ended the picking. */
    public static boolean use() {
        if (picking == NOTHING) return false;
        picking = NOTHING;
        first = second = null;
        mc.ingameGUI.setRecordPlaying("", false);
        return true;
    }

    // ---- saving

    /** Saves what stands between the two corners. The answer comes on the client thread: null, or what went wrong. */
    public static void saveCorners(String name, final Answer answer) {
        final NBTTagCompound copy;
        try {
            copy = Schematic.copy(mc.theWorld, first, second);
        } catch (IOException error) {
            answer.done(error.getMessage());
            return;
        }
        final File file = new File(folder(), name + ".schematic");
        work(new Runnable() {
            @Override public void run() {
                String wrong = null;
                try {
                    folder().mkdirs();
                    Schematic.write(copy, file);
                } catch (IOException error) {
                    LOG.warn("Saving " + file, error);
                    wrong = "It could not be saved: " + error.getMessage();
                }
                final String say = wrong;
                mc.addScheduledTask(new Runnable() { @Override public void run() { answer.done(say); } });
            }
        });
    }

    public interface Answer {
        void done(String problem);
    }

    /** A file in the schematics folder. */
    public static final class Entry {
        public final String path;
        public final long size, time;

        Entry(String path, long size, long time) {
            this.path = path;
            this.size = size;
            this.time = time;
        }
    }

    public interface Listing {
        void files(List<Entry> files);
    }

    /** Looks through the folder and the folders in it, newest first. */
    public static void list(final Listing to) {
        work(new Runnable() {
            @Override public void run() {
                final List<Entry> found = new ArrayList<Entry>();
                folder().mkdirs();
                walk(folder(), "", 0, found);
                Collections.sort(found, new java.util.Comparator<Entry>() {
                    @Override public int compare(Entry a, Entry b) {
                        return Long.compare(b.time, a.time);
                    }
                });
                mc.addScheduledTask(new Runnable() { @Override public void run() { to.files(found); } });
            }
        });
    }

    private static void walk(File folder, String path, int deep, List<Entry> found) {
        File[] all = folder.listFiles();
        if (all == null || deep > 4) return;
        for (File f : all) {
            if (found.size() >= 5000) return;
            if (f.isDirectory()) walk(f, path + f.getName() + "/", deep + 1, found);
            else if (f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".schematic")) found.add(new Entry(path + f.getName(), f.length(), f.lastModified()));
        }
    }

    // ---- from the game

    public static void tick() {
        if (held && !mc.gameSettings.keyBindAttack.isKeyDown()) held = false;
        if (open == null) return;
        if (mc.theWorld != world) worldChanged();
        if (world == null || mc.thePlayer == null) return;
        if (lead.isPressed() && building != null) guide(!Settings.guide);
        while (skip.isPressed()) skip();
        lead();
        Settings.late(false);
        if (open.isPressed() && mc.currentScreen == null) screen();
        if (show.isPressed() && building != null) on(!Settings.on);
        while (up.isPressed()) step(1);
        while (down.isPressed()) step(-1);
        if (picking != NOTHING && mc.currentScreen == null) mc.ingameGUI.setRecordPlaying(picking == PLACE ? "Left click a block to put the building there. Right click to stop." : picking == FIRST
            ? "Left click the first corner. Right click to stop." : "Left click the opposite corner. Right click to stop.", false);
    }

    private static void step(int by) {
        if (building == null) return;
        // the first press shows the building layer by layer, from where it is
        if (building.layerMode == Building.ALL) layer(Building.ONE, building.layer);
        else layer(building.layerMode, building.layer + by);
    }

    private static void screen() {
        try {
            Class.forName("dev.cbui.gui.onyx.Onyx");
            mc.displayGuiScreen(new SchematicsScreen(null));
        } catch (ClassNotFoundException | LinkageError without) {
            once("the menu: luka's own menu mod is missing", without);
        }
    }

    private static void worldChanged() {
        world = mc.theWorld;
        stopGuide();
        Settings.late(true);
        order++;
        busy = false;
        picking = NOTHING;
        first = second = null;
        if (building != null) building.free();
        building = null;
        if (world == null) return;
        world.addWorldAccess(new Watch());
        String[] l = Settings.last.split("\n");
        if (l.length != 9 || !l[0].equals(where())) return;
        try {
            load(l[1], Boolean.parseBoolean(l[6]), Integer.parseInt(l[5]) & 3, new int[] {Integer.parseInt(l[2]), Integer.parseInt(l[3]), Integer.parseInt(l[4])}, Integer.parseInt(l[7]), Integer.parseInt(l[8]));
        } catch (NumberFormatException damaged) {
            Settings.last = "";
        }
    }

    private static java.lang.invoke.MethodHandle afterPack;
    private static boolean packLooked;

    /** A shader pack drops faint pixels, so with one on, the renderer (asked by name) runs this after the pack's last pass. */
    public static void draw(final float partialTicks) {
        if ((building == null || !Settings.on) && picking == NOTHING && first == null) return;
        if (!packLooked) {
            packLooked = true;
            try {
                afterPack = java.lang.invoke.MethodHandles.publicLookup().unreflect(
                    Class.forName("yt.ren.astatine.shaderpack.ShaderpackApi").getMethod("afterPack", Runnable.class));
            } catch (ReflectiveOperationException | LinkageError none) {
                // another renderer, or an older one: drawn at once
            }
        }
        if (afterPack != null) {
            Runnable late = new Runnable() {
                @Override public void run() {
                    drawNow(partialTicks);
                }
            };
            try {
                if ((boolean) afterPack.invokeExact(late)) return;
            } catch (Throwable broken) {
                afterPack = null;
            }
        }
        drawNow(partialTicks);
    }

    private static void drawNow(float partialTicks) {
        try {
            Entity e = mc.getRenderViewEntity();
            if (e == null || mc.theWorld != world) return;
            double x = e.lastTickPosX + (e.posX - e.lastTickPosX) * partialTicks, y = e.lastTickPosY + (e.posY - e.lastTickPosY) * partialTicks, z = e.lastTickPosZ + (e.posZ - e.lastTickPosZ) * partialTicks;
            if (building != null && Settings.on) {
                building.draw(x, y, z);
                if (guide != null && guide.ready()) Lead.draw(building, guide, x, y, z, partialTicks);
                if (mc.currentScreen instanceof SchematicsScreen || picking == PLACE) Building.lines(building.box(), 0x6FB8FF, x, y, z);
            }
            if (picking != NOTHING || first != null) corners(x, y, z);
        } catch (RuntimeException error) {
            once("drawing", error);
        }
    }

    private static void corners(double x, double y, double z) {
        MovingObjectPosition hit = picking == NOTHING ? null : looked();
        BlockPos at = hit == null ? null : hit.getBlockPos(), to = second != null ? second : at;
        if (at != null) Building.lines(new AxisAlignedBB(at, at.add(1, 1, 1)), 0xFFFFFF, x, y, z);
        if (first == null || to == null) return;
        Building.lines(new AxisAlignedBB(Math.min(first.getX(), to.getX()), Math.min(first.getY(), to.getY()), Math.min(first.getZ(), to.getZ()),
            Math.max(first.getX(), to.getX()) + 1, Math.max(first.getY(), to.getY()) + 1, Math.max(first.getZ(), to.getZ()) + 1), 0x7CE38B, x, y, z);
    }

    /** Hears of every block that changes in the world. */
    private static final class Watch implements IWorldAccess {
        @Override public void markBlockForUpdate(BlockPos p) {
            if (building == null) return;
            building.changed(p.getX(), p.getY(), p.getZ());
            if (building.has(p)) Share.changed(p);
            if (guide != null) guide.changed(p.getX(), p.getY(), p.getZ());
        }

        @Override public void markBlockRangeForRenderUpdate(int x1, int y1, int z1, int x2, int y2, int z2) {
            if (building == null) return;
            building.changed(x1, y1, z1, x2, y2, z2);
            if (guide != null) guide.changed();
        }

        @Override public void notifyLightSet(BlockPos pos) { }
        @Override public void playSound(String name, double x, double y, double z, float volume, float pitch) { }
        @Override public void playSoundToNearExcept(EntityPlayer except, String name, double x, double y, double z, float volume, float pitch) { }
        @Override public void spawnParticle(int id, boolean far, double x, double y, double z, double dx, double dy, double dz, int... more) { }
        @Override public void onEntityAdded(Entity entity) { }
        @Override public void onEntityRemoved(Entity entity) { }
        @Override public void playRecord(String name, BlockPos pos) { }
        @Override public void broadcastSound(int id, BlockPos pos, int data) { }
        @Override public void playAuxSFX(EntityPlayer player, int type, BlockPos pos, int data) { }
        @Override public void sendBlockBreakProgress(int breaker, BlockPos pos, int progress) { }
    }
}
