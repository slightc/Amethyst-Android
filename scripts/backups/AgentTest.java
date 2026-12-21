import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.zip.*;

/** No game dependencies. Exercise the actual agent and verifier with both method shapes. */
public class AgentTest {
    static class Storage {
        final Path world;
        Storage(Path world) { this.world = world; }
        void checkLock() { checked = true; }
        boolean checked;

        long save() throws IOException {
            checkLock();
            Path target = world.resolveSibling(".zip");
            try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(target))) {
                Files.walkFileTree(world, new SimpleFileVisitor<Path>() {});
            }
            return Files.size(target);
        }

    }

    static class Legacy {
        final Path world;
        Legacy(Path world) { this.world = world; }
        Path resolve(String id) { return world; }

        long oldSave(String id) throws IOException {
            Path dir = resolve(id);
            Path target = dir.resolveSibling(".zip");
            try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(target))) {
                Files.walkFileTree(dir, new SimpleFileVisitor<Path>() {});
            }
            return Files.size(target);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && args[1].equals("isolated")) {
            // Like a mod loader, don't inherit the launcher application class path.
            URL location = AgentTest.class.getProtectionDomain().getCodeSource().getLocation();
            try (URLClassLoader loader = new URLClassLoader(new URL[]{location}, null)) {
                if (loader.loadClass("net.kdt.pojavlaunch.backup.SnapshotBridge").getClassLoader() != null)
                    throw new AssertionError("bridge must be visible from bootstrap");
                loader.loadClass("AgentTest").getMethod("main", String[].class)
                        .invoke(null, (Object)new String[]{args[0]});
            }
            return;
        }
        Path root = Paths.get(args[0]);
        Storage s = new Storage(root.resolve("saves/旧存档"));
        if (args.length == 2 && args[1].equals("fallback")) {
            Path zip = s.world.resolveSibling(".zip");
            if (s.save() <= 0 || !s.checked || !Files.isRegularFile(zip)) throw new AssertionError("expected ZIP");
            Files.delete(zip);
            System.out.println("PASS: agent without bootstrap path keeps vanilla ZIP");
            return;
        }
        if (s.save() <= 0 || !s.checked || new Legacy(s.world).oldSave("x") <= 0) throw new AssertionError("snapshot hook");
        long count = Files.walk(root.resolve("backups")).filter(f -> f.toString().endsWith(".snap")).count();
        if (count != 2 || Files.exists(s.world.resolveSibling(".zip"))) throw new AssertionError("expected 2 snapshots");
        Storage fallback = new Storage(Files.createDirectories(root.resolve("outside")));
        if (fallback.save() <= 0 || !Files.exists(root.resolve(".zip"))) throw new AssertionError("ZIP fallback");
        System.out.println("PASS: in-game hook, both layouts and original ZIP fallback");
    }
}
