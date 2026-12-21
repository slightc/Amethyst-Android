package net.kdt.pojavlaunch.backup;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import static net.kdt.pojavlaunch.backup.WorldBackups.*;
import static net.kdt.pojavlaunch.backup.WorldBackupsTest.*;

public final class SnapshotTest {
    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    interface Operation { void run() throws IOException; }
    static void fails(Operation op) throws IOException {
        try { op.run(); throw new AssertionError("Operation should have failed"); }
        catch (IOException expected) { }
    }

    static long deleteChecked(WorldBackups store, Backup item, boolean last) throws IOException {
        List<Backup> before = store.list();
        long bytes = store.snapshotBytes;
        Deletion preview = store.previewDelete(item);
        check(preview.lastSnapshot == last, "correct last snapshot warning");
        check(item.file.exists() && store.list().size() == before.size()
                && store.snapshotBytes == bytes, "preview is read-only");
        store.delete(item);
        store.list();
        long actual = bytes - store.snapshotBytes;
        check(actual == preview.freed, "estimated " + preview.freed + ", freed " + actual);
        fails(() -> store.previewDelete(item));
        return actual;
    }

    static void run(File game) throws Exception {
        WorldBackups store = new WorldBackups(game, f -> false);
        store.list();
        Backup zip = zip(store, "legacy.zip", "旧存档/", null);
        byte[] originalZip = Files.readAllBytes(zip.file.toPath());
        Deletion zipPreview = store.previewDelete(zip);
        check(!zipPreview.lastSnapshot && zipPreview.freed == originalZip.length, "ZIP estimate");
        store.install(store.inspect(zip), null);
        File world = store.worlds().get(0);
        Path region = world.toPath().resolve("region/r.0.0.mca");
        byte[] data = new byte[18 * 1024 * 1024 + 5];
        new Random(12).nextBytes(data);
        Files.write(region, data);
        Path mod = world.toPath().resolve("mod-data");
        Files.createDirectory(mod);
        Files.createFile(mod.resolve("empty"));
        File bad = new File(world, "link");
        Files.createSymbolicLink(bad.toPath(), zip.file.toPath());
        fails(() -> store.snapshot(world, p -> {}));
        Files.delete(bad.toPath());
        check(store.list().size() == 1, "failed first capture cannot publish");
        fails(() -> new WorldBackups(game, f -> true).snapshot(world, p -> {}));
        Backup first = store.snapshot(world, p -> {});
        check(first.snapshot.first && first.snapshot.added > data.length * 0.95, "first is complete");
        long initial = first.snapshot.added;
        Backup same = store.snapshot(world, p -> {});
        check(!same.snapshot.first && same.snapshot.added == 0, "unchanged writes only a manifest");
        check(same.addedBytes() == same.size && deleteChecked(store, same, false) == same.size,
                "fully shared snapshot only frees its manifest");
        data[98765]++;
        Files.write(region, data);
        Backup middle = store.snapshot(world, p -> {});
        check(middle.snapshot.added < 40000 && middle.snapshot.added > 0, "one changed block");
        data[98765]++;
        data[data.length-1]++;
        Files.write(region, data);
        Files.delete(mod.resolve("empty"));
        Backup latest = store.snapshot(world, p -> {});
        check(store.list().size() == 4 && store.snapshotBytes < initial + 180000, "ZIP + shared physical size");
        check(store.snapshotBytes == first.addedBytes() + middle.addedBytes() + latest.addedBytes(),
                "historical additions include manifests");
        check(deleteChecked(store, middle, false) == middle.addedBytes(), "middle owns its changed block");
        fails(() -> store.delete(middle));
        store.install(store.inspect(first), "Copy");
        byte[] baseline = new byte[data.length];
        new Random(12).nextBytes(baseline);
        Path copy = game.toPath().resolve("saves/Copy");
        check(Arrays.equals(baseline, Files.readAllBytes(copy.resolve("region/r.0.0.mca"))), "old snapshot survived");
        check(!Files.exists(copy.resolve("session.lock")) && Files.exists(copy.resolve("mod-data/empty")), "copy contents");
        Backup other = store.snapshot(copy.toFile(), p -> {});
        check(other.snapshot.first, "world isolation");
        long freed = deleteChecked(store, first, false);
        check(freed > first.size && freed < first.addedBytes() / 10, "retain shared data from first capture");
        for (Backup listed : store.list()) {
            if (listed.file.equals(latest.file)) {
                check(listed.snapshot.poolBytes == first.addedBytes() + latest.addedBytes() - freed,
                        "world total excludes ZIPs and unrelated pools");
                check(listed.addedBytes() == latest.addedBytes(), "deletion keeps historical addition");
            } else if (listed.file.equals(other.file)) {
                check(listed.snapshot.poolBytes == other.addedBytes(), "other world total");
            }
        }
        store.install(store.inspect(zip), null);
        check(Files.size(region) == 1 && store.list().size() == 3, "ZIP restore leaves both snapshots");
        store.install(store.inspect(latest), null);
        check(Arrays.equals(data, Files.readAllBytes(region)) && Files.isDirectory(mod)
                && !Files.exists(mod.resolve("empty")), "latest restores without first or middle");
        Path victim = latest.file.toPath();
        byte[] manifest = Files.readAllBytes(victim);
        manifest[manifest.length-1] ^= 1;
        Files.write(victim, manifest);
        Backup broken = new Backup(latest.file, latest.snapshot);
        fails(() -> store.inspect(broken));
        check(Arrays.equals(data, Files.readAllBytes(region)), "damaged manifest");
        deleteChecked(store, broken, true);
        check(!latest.file.getParentFile().exists() && store.inspect(other).name.equals("Copy"), "last only clears own pool");
        Backup reset = store.snapshot(world, p -> {});
        check(reset.snapshot.first && reset.snapshot.added >= initial - 1000, "fresh baseline after deletion");
        File pack = reset.file.getParentFile().listFiles(f -> f.getName().endsWith(".pack"))[0];
        Files.delete(pack.toPath());
        Files.write(region, new byte[]{33});
        fails(() -> store.install(store.inspect(reset), null));
        check(Files.size(region) == 1 && Files.readAllBytes(region)[0] == 33, "missing pack protects current world");
        deleteChecked(store, reset, true);
        deleteChecked(store, other, true);
        check(store.list().size() == 1 && store.snapshotBytes == 0 && !reset.file.getParentFile().getParentFile().exists(),
                "empty store cleared");
        check(Arrays.equals(originalZip, Files.readAllBytes(zip.file.toPath())), "unchanged ZIP");
        store.install(store.inspect(zip), null);
        check(Files.readAllBytes(region)[0] == 123, "ZIP still restorable");
    }

    public static void main(String[] args) throws Exception {
        run(new File(args[0], "mixed"));
        System.out.println("PASS: snapshot totals, delete estimates, isolation, integrity and ZIP compatibility");
    }
}
