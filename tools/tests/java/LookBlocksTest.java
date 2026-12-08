import java.nio.file.*;

// Look-blocks race fix (view.LookBlocksAtomic): with two copies of Viewpoint, a clothing-texture cache file must appear
// whole or not at all, so a reader never gets a cut-off file (Viewpoint switched itself off on one, 2026-11-18).
public class LookBlocksTest {
    public static void main(String[] a) throws Exception {
        T.check("one copy: the file name is left alone", "abc".equals(jp.viewpointsplit.view.LookBlocksAtomic.target("abc", false)), null);
        T.check("two copies: Viewpoint writes to a .part name", "abc.part".equals(jp.viewpointsplit.view.LookBlocksAtomic.target("abc", true)), null);
        Path dir = Files.createTempDirectory("lookblocks");
        Path part = dir.resolve("abc.part.blocks"), done = dir.resolve("abc.blocks");
        Files.write(done, new byte[] { 1 });                       // an older version already there
        Files.write(part, new byte[] { 7, 7, 7 });
        jp.viewpointsplit.view.LookBlocksAtomic.finish(dir, "abc.part", false);
        T.check("finished write: the whole file replaces the old one under its real name",
                !Files.exists(part) && Files.exists(done) && Files.size(done) == 3, "part " + Files.exists(part) + ", size " + Files.size(done));
        Files.write(part, new byte[] { 9 });
        jp.viewpointsplit.view.LookBlocksAtomic.finish(dir, "abc.part", true);
        T.check("failed write: the partial file is deleted and the last good file kept",
                !Files.exists(part) && Files.size(done) == 3, null);
        jp.viewpointsplit.view.LookBlocksAtomic.finish(dir, "gone.part", false);
        T.check("part file already trimmed away: no error, nothing created", !Files.exists(dir.resolve("gone.blocks")), null);
        T.done("look blocks");
    }
}
