package net.kdt.pojavlaunch.backup;

import java.io.*;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.util.*;
import java.util.zip.*;

/** File operations for one profile. All work runs off the UI thread. */
final class WorldBackups {
    static final class Busy extends IOException {}
    static final class Conflict extends IOException {}
    static final class NoSpace extends IOException {}

    interface Progress {
        void unpacked(int percent);
    }

    interface LockProbe {
        boolean isOpen(File lock) throws IOException;
    }

    static final class Backup {
        final File file;
        final long modified, size;

        final Snapshots.Info snapshot;

        Backup(File file) { this(file, null); }

        Backup(File file, Snapshots.Info snapshot) {
            this.snapshot = snapshot;
            this.file = file;
            modified = file.lastModified();
            size = file.length();
        }

        long addedBytes() {
            return size + (snapshot == null ? 0 : snapshot.added);
        }
    }

    static final class Deletion {
        final long freed;
        final boolean lastSnapshot;

        Deletion(long freed, boolean lastSnapshot) {
            this.freed = Math.max(0, freed);
            this.lastSnapshot = lastSnapshot;
        }
    }

    static final class World {
        final Backup backup;
        final String folder, name;
        final boolean exists;

        World(Backup backup, String folder, String name, boolean exists) {
            this.backup = backup;
            this.folder = folder;
            this.name = name;
            this.exists = exists;
        }
    }

    private final File game, saves;
    final File backups;
    private final LockProbe probe;
    private final byte[] buffer = new byte[65536];

    WorldBackups(File game, LockProbe probe) throws IOException {
        this.game = game.getCanonicalFile();
        saves = child(this.game, "saves");
        backups = child(this.game, "backups");
        this.probe = probe;
    }

    static boolean matches(File game, File requested) throws IOException {
        File expected = new File(game.getCanonicalFile(), "backups");
        return expected.equals(requested.getCanonicalFile()) && expected.equals(expected.getCanonicalFile());
    }

    static File child(File parent, String name) throws IOException {
        if (name.isEmpty() || name.equals(".") || name.equals("..") || name.contains("/")
                || name.contains("\\") || name.indexOf(0) >= 0) throw new IOException("Invalid path");
        File file = new File(parent, name);
        if (!file.getCanonicalFile().equals(file)) throw new IOException("Unexpected link: " + name);
        return file;
    }

    static void mkdir(File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) throw new IOException("Cannot create " + dir);
    }

    long snapshotBytes;

    List<File> worlds() throws IOException {
        child(game, "saves");
        List<File> result = new ArrayList<>();
        File[] dirs = saves.listFiles();
        if (dirs != null) for (File dir : dirs) {
            if (dir.isDirectory() && dir.equals(dir.getCanonicalFile()) && new File(dir, "level.dat").isFile())
                result.add(dir);
        }
        Collections.sort(result);
        return result;
    }

    Backup snapshot(File dir, Progress progress) throws IOException {
        if (!child(game, "saves").equals(dir.getParentFile()) || !dir.isDirectory()
                || !child(saves, dir.getName()).equals(dir)) throw new Conflict();
        File session = child(dir, "session.lock");
        if (probe.isOpen(session)) throw new Busy();
        try (RandomAccessFile handle = new RandomAccessFile(session, "rw");
             FileLock lock = handle.getChannel().tryLock()) {
            if (lock == null) throw new Busy();
            return new Snapshots(child(game, "backups")).create(dir, progress);
        } catch (OverlappingFileLockException locked) {
            throw new Busy();
        }
    }

    List<Backup> list() throws IOException {
        child(game, "backups");
        mkdir(backups);
        File[] files = backups.listFiles();
        if (files == null) throw new IOException("Cannot read backups");
        List<Backup> result = new ArrayList<>();
        for (File file : files) {
            if (file.getName().toLowerCase(Locale.ROOT).endsWith(".zip") && file.isFile()
                    && file.equals(file.getCanonicalFile())) result.add(new Backup(file));
        }
        snapshotBytes = new Snapshots(backups).list(result);
        Collections.sort(result, (a, b) -> Long.compare(b.modified, a.modified));
        return result;
    }

    private File checked(Backup item) throws IOException {
        File file = child(backups, item.file.getName());
        if (!file.equals(item.file) || !file.isFile() || file.length() != item.size
                || file.lastModified() != item.modified) throw new Conflict();
        return file;
    }

    Deletion previewDelete(Backup item) throws IOException {
        if (item.snapshot == null) return new Deletion(checked(item).length(), false);
        return new Snapshots(child(game, "backups")).previewDelete(item);
    }

    void delete(Backup item) throws IOException {
        if (item.snapshot != null) { new Snapshots(child(game, "backups")).delete(item); return; }
        if (!checked(item).delete()) throw new IOException("Cannot delete " + item.file.getName());
    }

    // Infer the original save directory from the ZIP, never from the timestamped filename.
    private static String root(ZipFile zip) throws IOException {
        if (zip.size() > 250000) throw new IOException("Too many entries");
        String root = null;
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            String path = entries.nextElement().getName();
            if (path.equals("level.dat") || (path.endsWith("/level.dat")
                    && path.indexOf('/') == path.lastIndexOf('/') && !path.startsWith("/"))) {
                if (root != null) throw new IOException("Multiple worlds");
                root = path.substring(0, path.length() - "level.dat".length());
            }
        }
        if (root == null) throw new IOException("Missing level.dat");
        return root;
    }

    World inspect(Backup item) throws IOException {
        if (item.snapshot != null) {
            Snapshots.Info info = new Snapshots(child(game, "backups")).inspect(item);
            return new World(item, info.folder, info.name, child(saves, info.folder).exists());
        }
        try (ZipFile zip = new ZipFile(checked(item))) {
            String prefix = root(zip);
            String folder = prefix.isEmpty() ? null : prefix.substring(0, prefix.length() - 1);
            boolean exists = folder != null && child(saves, folder).exists();
            try (InputStream in = zip.getInputStream(zip.getEntry(prefix + "level.dat"))) {
                return new World(item, folder, new LevelData(in).name, exists);
            }
        }
    }

    // Optional Java Edition thumbnail. Never inflate an arbitrary ZIP entry into memory.
    byte[] icon(World world) throws IOException {
        if (world.backup.snapshot != null) return null;
        try (ZipFile zip = new ZipFile(checked(world.backup))) {
            ZipEntry icon = zip.getEntry((world.folder == null ? "" : world.folder + "/") + "icon.png");
            if (icon == null || icon.getSize() <= 0 || icon.getSize() > 256 * 1024) return null;
            byte[] bytes = new byte[(int) icon.getSize()];
            try (DataInputStream in = new DataInputStream(zip.getInputStream(icon))) {
                in.readFully(bytes);
            }
            return bytes;
        }
    }

    boolean editing(World world) throws IOException {
        return world.exists && probe.isOpen(child(child(saves, world.folder), "session.lock"));
    }

    boolean taken(String name) {
        return new File(saves, name).exists();
    }

    static boolean validName(String name) {
        return !name.isEmpty() && name.length() <= 64 && !name.startsWith(".") && !name.endsWith(".")
                && name.equals(name.trim()) && !name.matches("(?s).*[\\p{Cntrl}/\\\\:*?\"<>|].*");
    }

    // null copyName means restore. A flat archive has no authoritative restore target.
    void install(World world, String copyName) throws IOException {
        install(world, copyName, percent -> {});
    }

    void install(World world, String copyName, Progress progress) throws IOException {
        boolean restore = copyName == null;
        if (restore ? world.folder == null : !validName(copyName)) throw new Conflict();
        child(game, "saves");
        mkdir(saves);
        File target = child(saves, restore ? world.folder : copyName);
        boolean replace = restore && world.exists;
        if (target.exists() != replace) throw new Conflict();

        File stage = new File(game, ".world-" + UUID.randomUUID());
        if (!stage.mkdir()) throw new IOException("Cannot stage world");
        try {
            if (world.backup.snapshot != null) {
                new Snapshots(child(game, "backups")).extract(world, stage, progress);
            } else try (ZipFile zip = new ZipFile(checked(world.backup))) {
                String prefix = root(zip);
                if (!prefix.equals(world.folder == null ? "" : world.folder + "/")) throw new Conflict();
                extract(zip, prefix, stage, progress);
            }
            File level = new File(stage, "level.dat");
            LevelData data;
            try (InputStream in = new FileInputStream(level)) {
                data = new LevelData(in);
            }
            if (!world.name.equals(data.name)) throw new Conflict();
            if (!restore) data.writeCopy(level, copyName);

            if (replace) {
                replace(stage, target);
            } else if (target.exists() || !stage.renameTo(target)) {
                throw new Conflict();
            }
        } finally {
            cleanup(stage);
        }
    }

    private void replace(File stage, File target) throws IOException {
        if (!child(saves, target.getName()).isDirectory() || !child(target, "level.dat").isFile()) throw new Conflict();
        File session = child(target, "session.lock");
        // HotSpot runs in the Android process. A second POSIX lock in this PID
        // cannot tell us whether Minecraft already holds the file.
        if (probe.isOpen(session)) throw new Busy();
        // Move the old directory aside only for the commit. Do not create a ZIP or undo history.
        File swap = new File(game, ".replacing-" + UUID.randomUUID());
        File old = new File(swap, target.getName());
        boolean installed = false;
        try (RandomAccessFile handle = new RandomAccessFile(session, "rw");
             FileLock lock = handle.getChannel().tryLock()) {
            if (lock == null) throw new Busy();
            checkTree(target, 0);
            if (!swap.mkdir()) throw new IOException("Cannot prepare world replacement");
            if (!target.renameTo(old)) throw new IOException("Cannot move old world");
            if (target.exists() || !stage.renameTo(target)) {
                if (target.exists() || !old.renameTo(target)) throw new IOException("Original retained at " + old);
                throw new IOException("Cannot install world");
            }
            installed = true;
        } catch (OverlappingFileLockException e) {
            throw new Busy();
        } finally {
            // A failed rollback must leave the original accessible for manual recovery.
            if (installed) cleanup(old);
            swap.delete(); // Only succeeds for an empty container.
        }
    }

    private void extract(ZipFile zip, String prefix, File stage, Progress progress) throws IOException {
        long available = stage.getUsableSpace() - 16L * 1024 * 1024;
        long total = 0, copied = 0;
        int last = -1;
        Enumeration<? extends ZipEntry> sizes = zip.entries();
        while (sizes.hasMoreElements()) {
            ZipEntry entry = sizes.nextElement();
            if (entry.isDirectory() || entry.getName().equalsIgnoreCase(prefix + "session.lock")) continue;
            if (entry.getSize() < 0 || entry.getSize() > available - total) throw new NoSpace();
            total += entry.getSize();
        }
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String path = entry.getName();
            if (!path.startsWith(prefix)) throw new IOException("Unexpected ZIP root");
            String relative = path.substring(prefix.length());
            if (relative.isEmpty() || relative.equalsIgnoreCase("session.lock")) continue;
            if (entry.isDirectory()) relative = relative.substring(0, relative.length() - 1);
            String[] parts = relative.split("/", -1);
            if (parts.length > 96 || parts[0].equalsIgnoreCase("session.lock")) throw new IOException("Invalid entry path");
            File file = stage;
            for (String part : parts) file = child(file, part);
            if (entry.isDirectory()) {
                mkdir(file);
                continue;
            }
            mkdir(file.getParentFile());
            if (!file.createNewFile()) throw new IOException("Duplicate ZIP entry");
            CRC32 crc = new CRC32();
            try (InputStream in = zip.getInputStream(entry); OutputStream out = new FileOutputStream(file)) {
                long left = entry.getSize();
                int n;
                while ((n = in.read(buffer)) != -1) {
                    if ((left -= n) < 0) throw new ZipException("Size mismatch");
                    crc.update(buffer, 0, n);
                    out.write(buffer, 0, n);
                    copied += n;
                    int percent = (int) (100.0 * copied / total);
                    if (percent != last) progress.unpacked(last = percent);
                }
                if (left != 0 || crc.getValue() != entry.getCrc()) throw new ZipException("Corrupt ZIP entry");
            }
        }
    }

    // Refuse to retire a tree containing links or inaccessible directories.
    private static void checkTree(File dir, int depth) throws IOException {
        File[] files = dir.listFiles();
        if (files == null || depth >= 96) throw new IOException("Unreadable world directory");
        for (File file : files) {
            child(dir, file.getName());
            if (file.isDirectory()) checkTree(file, depth + 1);
            else if (!file.isFile()) throw new IOException("Unreadable save file");
        }
    }

    private static void cleanup(File file) {
        if (!file.exists()) return;
        try {
            if (file.equals(file.getCanonicalFile()) && file.isDirectory()) {
                File[] children = file.listFiles();
                if (children != null) for (File child : children) cleanup(child);
            }
            file.delete();
        } catch (IOException ignored) {
            // A leftover staging directory is safer than following an unknown path.
        }
    }
}
