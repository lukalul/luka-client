package dev.subframe;

import java.io.File;
import java.nio.file.Files;

/**
 * Where everything that belongs to a recording lives, so the replay folder itself holds only the recordings:
 *
 * <pre>
 * subframe/my clip.sfr          the recording
 * subframe/data/my clip/        its sound (desktop.opus, mic.opus, audio), render part (range) and camera path (path.json)
 * subframe/Videos/              rendered videos, unless another folder is chosen
 * subframe/logs/
 * </pre>
 *
 * Until 5.1 these files lay beside the recording; they are moved the first time a recording is touched, and once per
 * start for the whole folder.
 */
final class SideFiles {
    static final String FOLDER = "data", VIDEOS = "Videos";

    private SideFiles() {
    }

    private static String base(File recording) {
        return recording.getName().replaceAll("\\.sfr$", "");
    }

    /** The recording's own folder; it exists only when there is something in it. */
    static File folder(File recording) {
        return new File(new File(recording.getParentFile(), FOLDER), base(recording));
    }

    /** One of the recording's files ({@code kind}: "desktop.opus", "range", ...) for reading, wherever it is. */
    static File file(File recording, String kind) {
        File now = new File(folder(recording), kind);
        if (!now.exists()) {
            File old = old(recording, kind);
            if (old.isFile()) {
                now.getParentFile().mkdirs();
                if (!old.renameTo(now)) {
                    return old; // in use: it stays where it is for now
                }
            }
        }
        return now;
    }

    /** The same for writing: its folder exists afterwards. */
    static File toWrite(File recording, String kind) {
        File f = file(recording, kind);
        f.getParentFile().mkdirs();
        return f;
    }

    private static File old(File recording, String kind) {
        boolean afterEnding = kind.equals("range") || kind.equals("path.json");
        return new File(recording.getParentFile(), (afterEnding ? recording.getName() : base(recording)) + "." + kind);
    }

    static void delete(File recording, String kind) {
        File f = file(recording, kind);
        f.delete();
        folder(recording).delete(); // only when nothing is left in it
    }

    static void renamed(File from, File to) {
        for (String k : KINDS) {
            file(from, k); // whatever still lies beside it comes along
        }
        File a = folder(from), b = folder(to);
        if (a.isDirectory() && !a.equals(b) && b.isDirectory()) {
            for (String k : KINDS) {
                new File(b, k).delete(); // left by a recording of that name that was deleted outside the game
            }
            b.delete();
        }
        if (a.isDirectory() && !a.renameTo(b)) {
            for (String k : KINDS) {
                File f = new File(a, k);
                if (f.isFile()) {
                    try {
                        java.nio.file.Files.move(f.toPath(), toWrite(to, k).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    } catch (java.io.IOException e) {
                        SubFrameMod.LOG.warn("[replays] " + k + " of " + from.getName() + " did not move along: " + e);
                    }
                }
            }
            a.delete();
        }
    }

    static void deleted(File recording) {
        for (String k : KINDS) {
            file(recording, k).delete();
        }
        folder(recording).delete();
    }

    private static final String[] KINDS = {"desktop.opus", "mic.opus", "audio", "range", "path.json"};

    /** The folder videos go to when none is chosen. */
    static File videos(File recording) {
        File f = new File(recording.getParentFile(), VIDEOS);
        f.mkdirs();
        return f.isDirectory() ? f : recording.getParentFile();
    }

    /** At the start, on a background thread: moves what still lies beside the recordings and hides the working folders. */
    static void tidyLater(final File dir) {
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(8000); // the game is starting: later is fine
                File[] all = dir.listFiles();
                if (all == null) {
                    return;
                }
                int moved = 0;
                for (File f : all) {
                    String n = f.getName();
                    if (n.endsWith(".sfr") && f.isFile()) {
                        for (String k : KINDS) {
                            if (old(f, k).isFile() && file(f, k).getParentFile().equals(folder(f))) {
                                moved++;
                            }
                        }
                    } else if (n.startsWith(".") && f.isDirectory()) {
                        hide(f);
                    }
                }
                if (moved > 0) {
                    SubFrameMod.LOG.info("Replay folder tidied: " + moved + " files moved to their replay's folder in " + FOLDER);
                }
            } catch (Throwable e) {
                SubFrameMod.LOG.warn("Could not tidy the replay folder: " + e);
            }
        }, "SubFrame tidy");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** Names with a dot in front are hidden everywhere but on Windows. */
    static void hide(File f) {
        try {
            if (Boolean.FALSE.equals(Files.getAttribute(f.toPath(), "dos:hidden"))) {
                Files.setAttribute(f.toPath(), "dos:hidden", true);
            }
        } catch (Exception notWindows) {
            // hidden already, or not that kind of disk
        }
    }
}
