package jp.viewpointsplit.view;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import jp.viewpointsplit.core.Split;

// Viewpoint "crashed while drawing" in split-screen (2026-11-18, the user: "my copy of viewpoint crashed"):
//   [Viewpoint] disabled after error while drawing: looks: reading media/textures/shirtdecals/TShirt_HipHop_1.png failed
//   Caused by: UncheckedIOException: looks: reading kept blocks ~/Zomboid/viewpoint-look-blocks/dfcf26f8....blocks
//   Caused by: EOFException
//
// Why: Viewpoint keeps compressed clothing textures on disk ("look blocks", viewpoint.render.LookBlocks). write() runs on
// a background thread and opens the final file with a plain Files.newOutputStream: the file is emptied first, then
// filled. find() opens the same file whenever a copy needs that texture and does not hold it in memory. One copy rarely
// reads what it is writing (it keeps its result in memory), but both copies share the folder: player 2's copy wrote the
// decal's file (22:52:42) while player 1's copy read it (22:52:42.509), got a cut-off file, and Viewpoint switches a
// copy off after any drawing error. The file on disk was complete afterwards (4267 bytes, valid header, 4096 data).
// A cut-off file does not always throw: find() reads the data with readNBytes, which quietly returns fewer bytes.
//
// Fix (Patch_LookBlocksWrite, both copies, while player 2's copy exists): write() is pointed at "<digest>.part"
// (Viewpoint then writes <digest>.part.blocks, which no find() ever opens) and, when it returns, that file is renamed
// onto <digest>.blocks in one atomic step, so a reader sees either no file / the old one, or the whole new one.
// Viewpoint's own size bookkeeping and trimming run unchanged inside write() (the .part file has the final size).
// If write() threw, the partial .part file is deleted. One copy alone (no player 2 this session): untouched.
public final class LookBlocksAtomic {
    private LookBlocksAtomic() {}

    static final String PART = ".part";
    private static final String FOLDER = "viewpoint-look-blocks"; // LookBlocks.FOLDER
    private static final String SUFFIX = ".blocks";
    private static boolean renameFailedSaid;

    /** LookBlocks.write's digest argument: "<digest>.part" while two copies may share the folder. */
    public static String target(String digest) { return target(digest, Split.second() != null); }

    /** target() with "does player 2's copy exist" given (tools/tests). */
    public static String target(String digest, boolean twoCopies) {
        if (digest == null || !twoCopies) return digest;
        return digest + PART;
    }

    /** After LookBlocks.write (its writer thread). digest: the argument as target() left it; failed: write threw. */
    public static void written(String digest, boolean failed) {
        if (digest == null || !digest.endsWith(PART)) return;
        Path folder = new java.io.File(zombie.ZomboidFileSystem.instance.getCacheDir(), FOLDER).toPath();
        try {
            finish(folder, digest, failed);
        } catch (Exception e) {
            if (!renameFailedSaid) {
                renameFailedSaid = true;
                Split.log("could not finish a kept look-blocks file " + digest + ": " + e);
            }
        }
    }

    /**
     * In folder: rename "<digest>.part.blocks" onto "<digest without .part>.blocks" in one atomic step, or delete it if
     * the write failed. digest must end with ".part". Separate from written() so tools/tests can run it on a temporary
     * folder.
     */
    public static void finish(Path folder, String digest, boolean failed) throws java.io.IOException {
        Path part = folder.resolve(digest + SUFFIX);
        Path done = folder.resolve(digest.substring(0, digest.length() - PART.length()) + SUFFIX);
        if (failed) { Files.deleteIfExists(part); return; }
        if (!Files.exists(part)) return; // trimmed away by Viewpoint's own size limit already
        Files.move(part, done, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
}
