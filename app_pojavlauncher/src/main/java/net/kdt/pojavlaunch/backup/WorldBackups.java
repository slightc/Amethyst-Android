package net.kdt.pojavlaunch.backup;

import java.io.*;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.zip.*;

/** File operations for one profile. All work runs off the UI thread. */
final class WorldBackups {
    static final class Busy extends IOException {}
    static final class Conflict extends IOException {}
    static final class NoSpace extends IOException {}

    interface LockProbe {
        boolean isOpen(File lock) throws IOException;
    }

    static final class Backup {
        final File file;
        final long modified, size;

        Backup(File file) {
            this.file = file;
            modified = file.lastModified();
            size = file.length();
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

    private static File child(File parent, String name) throws IOException {
        if (name.isEmpty() || name.equals(".") || name.equals("..") || name.contains("/")
                || name.contains("\\") || name.indexOf(0) >= 0) throw new IOException("Invalid path");
        File file = new File(parent, name);
        if (!file.getCanonicalFile().equals(file)) throw new IOException("Unexpected link: " + name);
        return file;
    }

    private static void mkdir(File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) throw new IOException("Cannot create " + dir);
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
        Collections.sort(result, (a, b) -> Long.compare(b.modified, a.modified));
        return result;
    }

    private File checked(Backup item) throws IOException {
        File file = child(backups, item.file.getName());
        if (!file.equals(item.file) || !file.isFile() || file.length() != item.size
                || file.lastModified() != item.modified) throw new Conflict();
        return file;
    }

    void delete(Backup item) throws IOException {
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
        try (ZipFile zip = new ZipFile(checked(item))) {
            String prefix = root(zip);
            String folder = prefix.isEmpty() ? null : prefix.substring(0, prefix.length() - 1);
            boolean exists = folder != null && child(saves, folder).exists();
            try (InputStream in = zip.getInputStream(zip.getEntry(prefix + "level.dat"))) {
                return new World(item, folder, new LevelData(in).name, exists);
            }
        }
    }

    boolean editing(World world) throws IOException {
        return world.exists && probe.isOpen(child(child(saves, world.folder), "session.lock"));
    }

    static boolean validName(String name) {
        return !name.isEmpty() && name.length() <= 64 && !name.startsWith(".") && !name.endsWith(".")
                && name.equals(name.trim()) && !name.matches("(?s).*[\\p{Cntrl}/\\\\:*?\"<>|].*");
    }

    // null copyName means restore. A flat archive has no authoritative restore target.
    File install(World world, String copyName) throws IOException {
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
            try (ZipFile zip = new ZipFile(checked(world.backup))) {
                String prefix = root(zip);
                if (!prefix.equals(world.folder == null ? "" : world.folder + "/")) throw new Conflict();
                extract(zip, prefix, stage);
            }
            File level = new File(stage, "level.dat");
            LevelData data;
            try (InputStream in = new FileInputStream(level)) {
                data = new LevelData(in);
            }
            if (!world.name.equals(data.name)) throw new Conflict();
            if (!restore) data.writeCopy(level, copyName);

            if (replace) return replace(stage, target);
            if (target.exists() || !stage.renameTo(target)) throw new Conflict();
            return null;
        } finally {
            cleanup(stage);
        }
    }

    private File replace(File stage, File target) throws IOException {
        if (!child(saves, target.getName()).isDirectory() || !child(target, "level.dat").isFile()) throw new Conflict();
        File session = child(target, "session.lock");
        // HotSpot runs in the Android process. A second POSIX lock in this PID
        // cannot tell us whether Minecraft already holds the file.
        if (probe.isOpen(session)) throw new Busy();
        File old = new File(game, ".previous-" + UUID.randomUUID());
        File snapshot;
        try (RandomAccessFile handle = new RandomAccessFile(session, "rw");
             FileLock lock = handle.getChannel().tryLock()) {
            if (lock == null) throw new Busy();
            snapshot = snapshot(target);
            if (!target.renameTo(old)) throw new IOException("Cannot move old world");
            if (!stage.renameTo(target)) {
                if (!old.renameTo(target)) throw new IOException("Original retained at " + old);
                throw new IOException("Cannot install world");
            }
        } catch (OverlappingFileLockException e) {
            throw new Busy();
        }
        cleanup(old);
        return snapshot;
    }

    private void extract(ZipFile zip, String prefix, File stage) throws IOException {
        long remaining = stage.getUsableSpace() - 16L * 1024 * 1024;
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
            if (entry.getSize() < 0 || entry.getSize() > remaining) throw new NoSpace();
            remaining -= entry.getSize();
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
                }
                if (left != 0 || crc.getValue() != entry.getCrc()) throw new ZipException("Corrupt ZIP entry");
            }
        }
    }

    private File snapshot(File target) throws IOException {
        child(game, "backups");
        File temp = File.createTempFile("snapshot-", ".tmp", backups);
        try {
            try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(temp)))) {
                zip.setLevel(Deflater.BEST_SPEED);
                addDirectory(zip, target, target.getName() + "/", 0);
            }
            // Never retire the original if the safety ZIP cannot be read by this manager.
            try (ZipFile check = new ZipFile(temp)) {
                if (!root(check).equals(target.getName() + "/")) throw new IOException("Invalid snapshot");
            }
            String stamp = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(new Date());
            String stem = stamp + "_before-restore_" + target.getName();
            File dest = new File(backups, stem + ".zip");
            for (int i = 2; dest.exists(); i++) dest = new File(backups, stem + "-" + i + ".zip");
            if (!temp.renameTo(dest)) throw new IOException("Cannot save snapshot");
            return dest;
        } finally {
            temp.delete();
        }
    }

    private void addDirectory(ZipOutputStream zip, File dir, String path, int depth) throws IOException {
        File[] files = dir.listFiles();
        if (files == null || depth >= 96) throw new IOException("Unreadable world directory");
        for (File f : files) {
            if (depth == 0 && f.getName().equalsIgnoreCase("session.lock")) continue;
            child(dir, f.getName());
            String name = path + f.getName();
            if (f.isDirectory()) {
                addDirectory(zip, f, name + "/", depth + 1);
            } else {
                if (!f.isFile()) throw new IOException("Unreadable save file");
                zip.putNextEntry(new ZipEntry(name));
                try (InputStream in = new FileInputStream(f)) {
                    int n;
                    while ((n = in.read(buffer)) != -1) zip.write(buffer, 0, n);
                }
                zip.closeEntry();
            }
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
