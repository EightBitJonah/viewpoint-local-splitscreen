package jp.viewpointsplit;

import jp.viewpointsplit.core.Split;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;

// A memory line in console.txt every 30 s, every 5 s once the system runs low, so the run-up to an out-of-memory
// kill (earlyoom or the kernel's, which leave no crash log) is in the game's own log: the Java heap, the game's RAM and
// swap, the system's, the GPU's (video memory and GTT, its overflow into system RAM; amdgpu only), the game's own
// isometric chunk textures (IsoChunkTextures.heldMiB, outside Viewpoint's pools), and both Viewpoint copies' pools. Called at the end of each UI frame (Patch_SettingsSync), main thread.
public final class MemLog {
    private static final long EVERY_NANOS = 30_000_000_000L, LOW_EVERY_NANOS = 5_000_000_000L;
    private static final long LOW_MIB = 1536; // system RAM available below this: log more often
    private static final Path GPU = Path.of("/sys/class/drm/card0/device");

    private static long last;
    private static boolean failed;
    private static Method stockPools, chunkTextures;
    private static Path file;
    private static boolean fileFailed;

    private MemLog() {}

    public static void tick() {
        if (failed) return;
        long now = System.nanoTime();
        if (now - last < LOW_EVERY_NANOS) return; // the shortest interval: no file read on the frames in between
        long avail = meminfo("MemAvailable:");
        long every = avail >= 0 && avail < LOW_MIB ? LOW_EVERY_NANOS : EVERY_NANOS;
        if (now - last < every) return;
        last = now;
        try {
            Runtime rt = Runtime.getRuntime();
            long mib = 1 << 20;
            StringBuilder s = new StringBuilder("memory:");
            s.append(" heap ").append((rt.totalMemory() - rt.freeMemory()) / mib).append('/').append(rt.totalMemory() / mib)
                    .append(" of ").append(rt.maxMemory() / mib);
            s.append(" | game rss ").append(status("VmRSS:")).append(" swap ").append(status("VmSwap:"));
            s.append(" | system avail ").append(avail).append(" swap free ").append(meminfo("SwapFree:"))
                    .append(" of ").append(meminfo("SwapTotal:"));
            s.append(" | gpu vram ").append(gpu("mem_info_vram_used")).append('/').append(gpu("mem_info_vram_total"))
                    .append(" gtt ").append(gpu("mem_info_gtt_used")).append('/').append(gpu("mem_info_gtt_total"));
            s.append(" | iso chunk textures ").append(chunkTextures());
            s.append(" | player 2 ").append(Split.state());
            if (avail >= 0 && avail < LOW_MIB) s.append(" | LOW");
            Split.log(s + " (MiB)");
            toFile(s + " (MiB)");
            Split.log("memory pools, player 1:" + stockPools() + Split.secondPools());
        } catch (Throwable t) {
            failed = true;
            Split.log("memory logging off after an error: " + t);
        }
    }

    // Player 1's copy's Pool.report, without the "| memory MiB used/cap:" prefix.
    private static String stockPools() {
        try {
            if (stockPools == null) {
                Method m = Class.forName("viewpoint.platform.Pool", true, Split.class.getClassLoader()).getDeclaredMethod("report");
                m.setAccessible(true);
                stockPools = m;
            }
            String r = (String) stockPools.invoke(null);
            int at = r.indexOf(':');
            return at < 0 ? r : r.substring(at + 1);
        } catch (Throwable t) {
            return " ?";
        }
    }

    // Appends the line, with the time, to this session's file; the first line of a session moves the last session's aside.
    private static void toFile(String line) {
        if (fileFailed) return;
        try {
            if (file == null) {
                Path dir = Path.of(zombie.ZomboidFileSystem.instance.getCacheDir());
                file = dir.resolve("viewpointsplit-memory.txt");
                if (Files.exists(file)) Files.move(file, dir.resolve("viewpointsplit-memory-previous.txt"),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            String stamp = java.time.LocalDateTime.now().withNano(0).toString().replace('T', ' ');
            Files.writeString(file, stamp + " " + line + System.lineSeparator(), java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND);
        } catch (Throwable t) {
            fileFailed = true;
            Split.log("memory file off after an error: " + t);
        }
    }

    // The game's isometric chunk textures (FBORenderChunkManager), MiB, as Viewpoint measures them; -1 if unknown.
    private static long chunkTextures() {
        try {
            if (chunkTextures == null) {
                Method m = Class.forName("viewpoint.game.IsoChunkTextures", true, Split.class.getClassLoader()).getDeclaredMethod("heldMiB");
                m.setAccessible(true);
                chunkTextures = m;
            }
            return ((Number) chunkTextures.invoke(null)).longValue();
        } catch (Throwable t) {
            return -1; // e.g. the render thread changed the chunk map mid-count
        }
    }

    // /proc/meminfo, MiB; -1 if unreadable (not Linux).
    private static long meminfo(String key) { return kib(Path.of("/proc/meminfo"), key); }

    // /proc/self/status, MiB.
    private static long status(String key) { return kib(Path.of("/proc/self/status"), key); }

    private static long kib(Path file, String key) {
        try {
            for (String line : Files.readAllLines(file))
                if (line.startsWith(key)) return Long.parseLong(line.substring(key.length()).trim().split("\\s+")[0]) / 1024;
        } catch (Throwable ignored) {
        }
        return -1;
    }

    // amdgpu's byte counters, MiB; -1 elsewhere.
    private static long gpu(String name) {
        try {
            return Long.parseLong(Files.readString(GPU.resolve(name)).trim()) >> 20;
        } catch (Throwable t) {
            return -1;
        }
    }
}
