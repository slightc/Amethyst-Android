package net.kdt.pojavlaunch.backup;

import java.io.*;
import java.nio.file.Path;

/** Called with the game's own session lock already held. Never reopen that lock. */
public final class SnapshotBridge {
    public static long create(Path path) throws IOException {
        if (path == null || !"file".equals(path.getFileSystem().provider().getScheme())) return -1;
        File game = new File(System.getProperty("amethyst.snapshot.game")).getCanonicalFile();
        File world = path.toFile().getCanonicalFile();
        if (!new File(game, "saves").equals(world.getParentFile())) return -1;
        try {
            Snapshots pool = new Snapshots(WorldBackups.child(game, "backups"));
            WorldBackups.Backup b = pool.create(world, percent -> {});
            System.out.println("[Amethyst] Snapshot " + b.file.getName() + " added " + (b.size + b.snapshot.added));
            return b.size + b.snapshot.added;
        } catch (IOException | RuntimeException error) {
            System.err.println("[Amethyst] Snapshot failed, using original ZIP: " + error);
            return -1;
        }
    }
}
