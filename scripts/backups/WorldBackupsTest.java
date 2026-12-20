package net.kdt.pojavlaunch.backup;

import java.io.*;
import java.nio.channels.FileLock;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static net.kdt.pojavlaunch.backup.WorldBackups.*;

/** Run with scripts/backups/test.sh. Uses only disposable profiles and the JDK. */
public class WorldBackupsTest {
    private static int checks;

    private static void check(boolean result, String label) {
        if (!result) throw new AssertionError(label);
        checks++;
    }

    interface Operation { void run() throws IOException; }

    private static void fails(Class<? extends IOException> type, Operation op) throws IOException {
        try {
            op.run();
            throw new AssertionError("Expected " + type);
        } catch (IOException e) {
            if (!type.isInstance(e)) throw e;
            checks++;
        }
    }

    private static byte[] level(String name) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(bytes))) {
            out.writeByte(10); out.writeUTF("");
            out.writeByte(10); out.writeUTF("Data");
            out.writeByte(9); out.writeUTF("Players"); out.writeByte(10); out.writeInt(1);
            out.writeByte(8); out.writeUTF("LevelName"); out.writeUTF("nested");
            out.writeByte(0);
            out.writeByte(8); out.writeUTF("LevelName"); out.writeUTF(name);
            out.writeByte(12); out.writeUTF("modData"); out.writeInt(1); out.writeLong(42);
            out.writeByte(0); out.writeByte(0);
        }
        return bytes.toByteArray();
    }

    private static Backup zip(WorldBackups store, String filename, String root, String extra) throws IOException {
        File file = new File(store.backups, filename);
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(file))) {
            if (!root.isEmpty()) out.putNextEntry(new ZipEntry(root));
            out.putNextEntry(new ZipEntry(root + "level.dat"));
            out.write(level("天空 🌍"));
            out.putNextEntry(new ZipEntry(root + "region/r.0.0.mca"));
            out.write(123);
            out.putNextEntry(new ZipEntry(root + "session.lock"));
            out.write(1);
            if (extra != null) {
                out.putNextEntry(new ZipEntry(extra));
                out.write(2);
            }
        }
        return new Backup(file);
    }

    public static void main(String[] args) throws Exception {
        File game = new File(args[0], "Profile 魔组 + %");
        WorldBackups store = new WorldBackups(game, lock -> false);
        check(store.list().isEmpty(), "empty list");
        check(WorldBackups.matches(game, new File(game, "./saves/../backups/")), "canonical backup folder");
        check(!WorldBackups.matches(game, new File(game, "../other/backups")), "other profile");
        check(!WorldBackups.matches(game, new File(game, "backups/mod")), "nested folder");
        for (String bad : new String[]{"", ".", "..", "../world", "/x", "a\\b", "a:b", "a?", "a\n", "test."})
            check(!validName(bad), "invalid name " + bad);

        Backup item = zip(store, "misleading-other-world.ZIP", "Actual/", null);
        World world = store.inspect(item);
        check(world.folder.equals("Actual") && world.name.equals("天空 🌍") && !world.exists, "ZIP metadata");
        check(store.icon(world) == null, "missing preview is optional");
        List<Integer> progress = new ArrayList<>();
        store.install(world, null, progress::add);
        check(!progress.isEmpty() && progress.get(progress.size() - 1) == 100, "extraction progress");
        for (int i = 1; i < progress.size(); i++)
            check(progress.get(i) > progress.get(i - 1), "increasing progress");
        check(store.list().size() == 1, "no ZIP on recreate");
        Path original = game.toPath().resolve("saves/Actual");
        check(!Files.exists(original.resolve("session.lock")), "stale lock skipped");
        fails(Conflict.class, () -> store.install(world, null));
        fails(Conflict.class, () -> store.install(world, "Actual"));
        fails(Conflict.class, () -> store.install(world, "../outside"));
        store.install(world, "新世界 ✨");
        Path copy = game.toPath().resolve("saves/新世界 ✨");
        check(Arrays.equals(Files.readAllBytes(copy.resolve("level.dat")), level("新世界 ✨")), "only LevelName changed");
        check(Arrays.equals(Files.readAllBytes(original.resolve("level.dat")), level(world.name)), "original intact");
        check(Files.readAllBytes(copy.resolve("region/r.0.0.mca"))[0] == 123, "nested file");

        World replace = store.inspect(item);
        Path unique = original.resolve("old.txt");
        Files.write(unique, "keep me".getBytes(UTF_8));
        WorldBackups editor = new WorldBackups(game, lock -> true);
        fails(Busy.class, () -> editor.install(replace, null));
        try (RandomAccessFile file = new RandomAccessFile(original.resolve("session.lock").toFile(), "rw");
             FileLock ignored = file.getChannel().lock()) {
            fails(Busy.class, () -> store.install(replace, null));
        }
        check(Files.exists(unique), "occupied world intact");
        Backup legacy = zip(store, "2026-12-01_09-30-00_before-restore_Actual.zip", "Actual/", null);
        byte[] before = Files.readAllBytes(item.file.toPath());
        byte[] existing = Files.readAllBytes(legacy.file.toPath());
        for (int repeat = 0; repeat < 3; repeat++) {
            store.install(replace, null);
            check(!Files.exists(unique), "replacement does not merge");
            check(!Files.exists(original.resolve("session.lock")), "no lock carried over");
            check(store.backups.list().length == 2, "no extra files after repeated restores");
            check(Arrays.equals(before, Files.readAllBytes(item.file.toPath())), "selected ZIP unchanged");
            check(Arrays.equals(existing, Files.readAllBytes(legacy.file.toPath())), "legacy ZIP unchanged");
            check(game.list().length == 2, "no saved rollback or temporary directories");
            Files.write(unique, "keep me".getBytes(UTF_8));
        }

        // Force failure between the two renames by moving the verified stage out of reach.
        File hidden = new File(game, "interrupted");
        WorldBackups interrupted = new WorldBackups(game, lock -> {
            File[] stages = game.listFiles(f -> f.getName().startsWith(".world-"));
            check(stages.length == 1 && stages[0].renameTo(hidden), "simulate failed publish");
            return false;
        });
        fails(IOException.class, () -> interrupted.install(replace, null));
        check(Arrays.equals(Files.readAllBytes(unique), "keep me".getBytes(UTF_8)), "rollback restores original");
        check(store.backups.list().length == 2, "rollback creates no ZIP");
        check(hidden.renameTo(new File(args[0], "failed-stage")), "discard test fixture");

        Backup flat = zip(store, "flat.zip", "", null);
        World unnamed = store.inspect(flat);
        fails(Conflict.class, () -> store.install(unnamed, null));
        store.install(unnamed, "Flat");
        check(new File(game, "saves/Flat/level.dat").isFile(), "flat ZIP copy");
        for (String path : new String[]{"Actual/../../outside", "Actual//etc", "Actual/..\\other", "elsewhere/region"}) {
            Backup attack = zip(store, "unsafe.zip", "Actual/", path);
            fails(IOException.class, () -> store.install(store.inspect(attack), null));
            check(Files.exists(unique) && !new File(game, "outside").exists(), "reject " + path);
        }
        File damaged = new File(store.backups, "damaged.zip");
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(damaged))) {
            out.putNextEntry(new ZipEntry("Actual/level.dat"));
            out.write(level("天空 🌍"));
            ZipEntry payload = new ZipEntry("Actual/data");
            payload.setMethod(ZipEntry.STORED);
            byte[] data = "chunk-data-test".getBytes(UTF_8);
            CRC32 crc = new CRC32();
            crc.update(data);
            payload.setSize(data.length);
            payload.setCrc(crc.getValue());
            out.putNextEntry(payload);
            out.write(data);
        }
        byte[] corrupt = Files.readAllBytes(damaged.toPath());
        int pos = new String(corrupt, "ISO-8859-1").indexOf("chunk-data-test");
        corrupt[pos] ^= 1;
        Files.write(damaged.toPath(), corrupt);
        World brokenData = store.inspect(new Backup(damaged));
        fails(ZipException.class, () -> store.install(brokenData, null));
        check(Files.exists(unique), "CRC error leaves old world untouched");
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(damaged))) {
            out.putNextEntry(new ZipEntry("Actual/level.dat"));
            out.write(new byte[]{42, 0});
        }
        fails(IOException.class, () -> store.inspect(new Backup(damaged)));
        File symlink = new File(store.backups, "outside.zip");
        Files.createSymbolicLink(symlink.toPath(), unique);
        fails(IOException.class, () -> store.delete(new Backup(symlink)));
        check(Files.exists(unique), "external link not followed");
        Files.delete(symlink.toPath());
        Backup preview = zip(store, "preview.zip", "Actual/", "Actual/icon.png");
        check(Arrays.equals(store.icon(store.inspect(preview)), new byte[]{2}), "read selected thumbnail");
        check(store.taken("Actual") && !store.taken("Other World"), "copy name collision");
        Backup multi = zip(store, "multi.zip", "Actual/", "Second/level.dat");
        fails(IOException.class, () -> store.inspect(multi));
        Files.createSymbolicLink(original.resolve("link"), copy);
        fails(IOException.class, () -> store.install(replace, null));
        check(Files.exists(unique), "preflight failure leaves old world");
        Files.delete(original.resolve("link"));
        File broken = new File(store.backups, "broken.zip");
        Files.write(broken.toPath(), new byte[]{1, 2, 3});
        fails(IOException.class, () -> store.inspect(new Backup(broken)));
        Backup stale = new Backup(broken);
        Files.write(broken.toPath(), new byte[]{7});
        fails(Conflict.class, () -> store.delete(stale));
        store.delete(new Backup(broken));
        check(!broken.exists() && item.file.exists() && Files.exists(unique), "delete only selected ZIP");
        check(flat.file.setLastModified(10000), "set timestamp");
        new File(store.backups, "other.txt").createNewFile();
        List<Backup> list = store.list();
        check(list.get(list.size()-1).file.equals(flat.file), "newest first");
        for (Backup b : list) check(b.file.getName().toLowerCase(Locale.ROOT).endsWith(".zip"), "only ZIPs");
        Files.createSymbolicLink(game.toPath().resolve("saves/Other"), original);
        fails(IOException.class, () -> store.install(world, "Other"));
        check(game.listFiles(f -> f.getName().startsWith(".")).length == 0, "no staging leftovers");
        System.out.println("PASS: " + checks + " checks");
    }
}
