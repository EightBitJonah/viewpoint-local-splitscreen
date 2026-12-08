import java.util.ArrayList;
import java.util.List;

// A tiny test helper for tools/test.sh (no JUnit on this machine): check() records PASS/FAIL, done() prints them and
// exits 1 if anything failed. Each test class has its own main and runs on the game's own Java runtime.
final class T {
    private static final List<String> lines = new ArrayList<>();
    private static int failed;

    static void check(String name, boolean ok, Object detail) {
        if (!ok) failed++;
        lines.add((ok ? "PASS  " : "FAIL  ") + name + (detail == null ? "" : "  (" + detail + ")"));
    }

    static void done(String suite) {
        for (String l : lines) System.out.println(suite + ": " + l);
        System.exit(failed == 0 ? 0 : 1);
    }
}
