package net.kdt.pojavlaunch.backup;

import java.io.*;
import java.nio.channels.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;

import static net.kdt.pojavlaunch.backup.WorldBackups.*;

/**
 * Shared by ART and the game JVM. One pool per world folder, no parent snapshot.
 * A snapshot is published by renaming its checksummed manifest AFTER all packs.
 * The hash -> pack index is disposable: rebuild it from ZIP central directories.
 */
final class Snapshots {
    private static final int BLOCK = 32768, PACK = 512, MAGIC = 0x414d5301;
    private static final String ROOT = ".amethyst-snapshots-v1";
    private static final String UUID_NAME = "[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}";
    private static final long RESERVE = 16L << 20;
    private final File backups, root;

    Snapshots(File backups) throws IOException {
        this.backups = backups;
        root = child(backups, ROOT);
    }

    static final class Info {
        final String folder, name;
        final boolean first;
        final long full, added;
        // Filled by list() only. Never persist a pool total in a snapshot.
        long poolBytes;
        Info(String folder, String name, boolean first, long full, long added) {
            this.folder = folder;
            this.name = name;
            this.first = first;
            this.full = full;
            this.added = added;
        }
    }

    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    private static String hex(byte[] hash) {
        String digits = "0123456789abcdef";
        char[] key = new char[hash.length * 2];
        int i = 0;
        for (byte b : hash) {
            key[i++] = digits.charAt((b & 255) >>> 4);
            key[i++] = digits.charAt(b & 15);
        }
        return new String(key);
    }

    private File pool(String folder) throws IOException {
        return child(root, hex(digest().digest(folder.getBytes("UTF-8"))));
    }

    private static File[] files(File dir) throws IOException {
        File[] result = dir.listFiles();
        if (result == null) throw new IOException("Cannot read " + dir);
        return result;
    }

    private static boolean type(File f, String suffix) {
        return f.getName().matches(UUID_NAME + "\\." + suffix);
    }

    // ART and HotSpot can run in the same PID, where POSIX locks alone do not
    // exclude one another. Claim a process-specific marker before the OS lock.
    private static String processKey() throws IOException {
        File stat = new File("/proc/self/stat");
        if (!stat.exists()) return "local";
        try (BufferedReader r = new BufferedReader(new FileReader(stat))) {
            String line = r.readLine();
            if (line == null || !line.contains(") ")) throw new IOException("Missing process identity");
            String[] fields = line.substring(line.lastIndexOf(") ") + 2).split(" ");
            if (fields.length < 20) throw new IOException("Missing process start time");
            return line.substring(0, line.indexOf(' ')) + "-" + fields[19];
        }
    }

    interface Task<T> { T run() throws IOException; }

    private <T> T locked(Task<T> task) throws IOException {
        mkdir(backups);
        File claim = child(backups, ".snapshot-busy-" + processKey());
        if (!claim.createNewFile()) throw new Conflict();
        try (RandomAccessFile gate = new RandomAccessFile(child(backups, ".snapshot.lock"), "rw");
             FileLock lock = gate.getChannel().tryLock()) {
            if (lock == null) throw new Conflict();
            child(backups, ROOT);
            return task.run();
        } catch (OverlappingFileLockException busy) {
            throw new Conflict();
        } finally {
            claim.delete();
        }
    }

    private Info header(DataInputStream in, File dir) throws IOException {
        if (in.readInt() != MAGIC) throw new IOException("Unknown snapshot format");
        String folder = in.readUTF();
        child(backups, folder);
        if (!dir.equals(pool(folder))) throw new IOException("Wrong snapshot pool");
        Info info = new Info(folder, in.readUTF(), in.readBoolean(), in.readLong(), in.readLong());
        if (info.full < 0 || info.added < 0) throw new IOException("Invalid snapshot size");
        return info;
    }

    long list(List<Backup> items) throws IOException {
        if (!root.exists()) return 0;
        return locked(() -> {
            long size = 0;
            if (!root.exists()) return 0L;
            for (File dir : files(root)) {
                if (!dir.getName().matches("[a-f0-9]{64}") || !dir.isDirectory()
                        || !dir.equals(dir.getCanonicalFile())) continue;
                int start = items.size();
                long before = size;
                for (File f : files(dir)) {
                    if (!f.isFile() || !f.equals(f.getCanonicalFile())) continue;
                    if (type(f, "pack") || type(f, "snap")) size += f.length();
                    if (!type(f, "snap")) continue;
                    try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)))) {
                        items.add(new Backup(f, header(in, dir)));
                    } catch (IOException bad) {
                        // Keep working ZIPs and other worlds accessible, even with a broken header.
                        items.add(new Backup(f, new Info("", f.getName(), false, 0, 0)));
                    }
                }
                for (int i = start; i < items.size(); i++) items.get(i).snapshot.poolBytes = size - before;
            }
            return size;
        });
    }

    private File checked(Backup b) throws IOException {
        File f = b.file, dir = f.getParentFile();
        if (!root.equals(dir.getParentFile()) || !dir.getName().matches("[a-f0-9]{64}")
                || !type(f, "snap") || !f.equals(f.getCanonicalFile()) || !f.isFile()
                || f.length() != b.size || f.lastModified() != b.modified) throw new Conflict();
        return dir;
    }

    private static final class Packs implements Closeable {
        final Map<String, File> index = new HashMap<>();
        final Map<File, ZipFile> open = new LinkedHashMap<File, ZipFile>(8, .75f, true);
        final MessageDigest sha = digest();

        Packs(File dir) throws IOException {
            for (File f : files(dir)) {
                if (!type(f, "pack")) continue;
                child(dir, f.getName());
                try (ZipFile zip = new ZipFile(f)) {
                    Enumeration<? extends ZipEntry> it = zip.entries();
                    while (it.hasMoreElements()) index.put(it.nextElement().getName(), f);
                }
            }
        }

        byte[] read(String key, int expected) throws IOException {
            File f = index.get(key);
            if (f == null) throw new IOException("Missing snapshot block");
            ZipFile zip = open.get(f);
            if (zip == null) {
                if (open.size() >= 8) open.remove(open.keySet().iterator().next()).close();
                open.put(f, zip = new ZipFile(f));
            }
            ZipEntry e = zip.getEntry(key);
            if (e == null || e.getSize() < 1 || e.getSize() > BLOCK
                    || (expected > 0 && e.getSize() != expected)) throw new IOException("Invalid snapshot block");
            byte[] bytes = new byte[(int)e.getSize()];
            try (DataInputStream in = new DataInputStream(zip.getInputStream(e))) {
                in.readFully(bytes);
            }
            if (!key.equals(hex(sha.digest(bytes)))) throw new IOException("Damaged snapshot block");
            return bytes;
        }

        public void close() throws IOException {
            for (ZipFile zip : open.values()) zip.close();
            open.clear();
        }
    }

    private static final class Writer implements Closeable {
        final File dir;
        final List<File> pending = new ArrayList<>();
        FileOutputStream raw;
        ZipOutputStream zip;
        int count;
        long bytes;
        Writer(File dir) { this.dir = dir; }

        void put(String key, byte[] data, int n) throws IOException {
            if (zip == null) {
                if (dir.getUsableSpace() < RESERVE) throw new NoSpace();
                File tmp = child(dir, UUID.randomUUID() + ".tmp");
                pending.add(tmp);
                raw = new FileOutputStream(tmp);
                zip = new ZipOutputStream(new BufferedOutputStream(raw, 65536));
                zip.setLevel(Deflater.BEST_SPEED);
                count = 0;
            }
            ZipEntry entry = new ZipEntry(key);
            // Avoid recompressing high entropy blocks without a run of zero padding.
            int i = 0;
            while (i + 3 < n && (data[i] | data[i+1] | data[i+2] | data[i+3]) != 0) i += 4;
            if (i + 3 >= n && n == BLOCK) {
                CRC32 crc = new CRC32();
                crc.update(data, 0, n);
                entry.setMethod(ZipEntry.STORED);
                entry.setSize(n);
                entry.setCompressedSize(n);
                entry.setCrc(crc.getValue());
            }
            zip.putNextEntry(entry);
            zip.write(data, 0, n);
            zip.closeEntry();
            if (++count == PACK) finish();
        }

        void finish() throws IOException {
            if (zip == null) return;
            zip.finish();
            zip.flush();
            raw.getFD().sync();
            zip.close();
            zip = null;
            File tmp = pending.get(pending.size()-1);
            File pack = child(dir, UUID.randomUUID() + ".pack");
            if (!tmp.renameTo(pack)) throw new IOException("Cannot publish pack");
            pending.set(pending.size()-1, pack);
            bytes += pack.length();
        }

        public void close() throws IOException {
            try { if (zip != null) zip.close(); }
            finally { for (File f : pending) f.delete(); }
        }
    }

    private static void scan(File dir, List<File> paths, int depth) throws IOException {
        if (depth >= 96) throw new IOException("World directory too deep");
        for (File f : files(dir)) {
            if (depth == 0 && f.getName().equalsIgnoreCase("session.lock")) continue;
            child(dir, f.getName());
            if (paths.size() >= 250000) throw new IOException("Too many world entries");
            paths.add(f);
            if (f.isDirectory()) scan(f, paths, depth + 1);
            else if (!f.isFile()) throw new IOException("Invalid world file");
        }
    }

    Backup create(File world, Progress progress) throws IOException {
        return locked(() -> {
            if (!world.equals(world.getCanonicalFile()) || !world.isDirectory()) throw new Conflict();
            String folder = world.getName(), name;
            try (InputStream in = new FileInputStream(child(world, "level.dat"))) {
                name = new LevelData(in).name;
            }
            File dir = pool(folder);
            mkdir(dir);
            boolean first = true;
            for (File f : files(dir)) {
                if (type(f, "snap")) first = false;
                if (type(f, "tmp") && f.isFile()) f.delete();
            }
            if (first) clearPacks(dir);
            List<File> paths = new ArrayList<>();
            scan(world, paths, 0);
            Collections.sort(paths);
            long full = 0;
            for (File f : paths) if (f.isFile()) full += f.length();
            if (full == 0) throw new IOException("Empty world");
            File tmp = child(dir, UUID.randomUUID() + ".tmp");
            File manifest = child(dir, UUID.randomUUID() + ".snap");
            long copied = 0;
            int last = -1;
            MessageDigest sha = digest();
            byte[] bytes = new byte[BLOCK];
            try (Packs existing = new Packs(dir); Writer writer = new Writer(dir)) {
                // Write the body first, then prepend final accounting and checksum the entire manifest.
                File body = child(dir, UUID.randomUUID() + ".tmp");
                try {
                    try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(body)))) {
                        out.writeInt(paths.size());
                        for (File f : paths) {
                            out.writeUTF(f.getPath().substring(world.getPath().length()+1));
                            if (f.isDirectory()) { out.writeLong(-1); continue; }
                            long size = f.length(), stamp = f.lastModified();
                            out.writeLong(size);
                            try (DataInputStream in = new DataInputStream(new FileInputStream(f))) {
                                for (long left = size; left > 0; left -= BLOCK) {
                                    int n = (int)Math.min(BLOCK, left);
                                    in.readFully(bytes, 0, n);
                                    sha.update(bytes, 0, n);
                                    byte[] id = sha.digest();
                                    String key = hex(id);
                                    if (!existing.index.containsKey(key)) {
                                        writer.put(key, bytes, n);
                                        existing.index.put(key, null);
                                    }
                                    out.write(id);
                                    copied += n;
                                    int percent = (int)(99.0 * copied / full);
                                    if (percent != last) progress.unpacked(last = percent);
                                }
                                if (in.read() != -1 || stamp != f.lastModified()) throw new Conflict();
                            }
                        }
                    }
                    if (copied != full) throw new Conflict();
                    writer.finish();
                    MessageDigest checksum = digest();
                    try (FileOutputStream raw = new FileOutputStream(tmp);
                         DataOutputStream out = new DataOutputStream(new DigestOutputStream(new BufferedOutputStream(raw), checksum));
                         InputStream in = new FileInputStream(body)) {
                        out.writeInt(MAGIC);
                        out.writeUTF(folder);
                        out.writeUTF(name);
                        out.writeBoolean(first);
                        out.writeLong(full);
                        out.writeLong(writer.bytes);
                        int n;
                        while ((n = in.read(bytes)) != -1) out.write(bytes, 0, n);
                        out.write(checksum.digest());
                        out.flush();
                        raw.getFD().sync();
                    }
                    if (!tmp.renameTo(manifest)) throw new IOException("Cannot publish snapshot");
                    writer.pending.clear();
                    return new Backup(manifest, new Info(folder, name, first, full, writer.bytes));
                } finally {
                    tmp.delete();
                    body.delete();
                }
            }
        });
    }

    // Parse one manifest in streaming mode. Never swap a live world until the
    // entire manifest and each extracted block have passed integrity checks.
    private Info walk(File f, Set<String> live, File stage, Packs packs, Progress progress) throws IOException {
        MessageDigest checksum = digest();
        try (DataInputStream in = new DataInputStream(new DigestInputStream(
                new BufferedInputStream(new FileInputStream(f)), checksum))) {
            Info info = header(in, f.getParentFile());
            if (stage != null && info.full > stage.getUsableSpace() - RESERVE) throw new NoSpace();
            int count = in.readInt(), last = -1;
            if (count <= 0 || count > 250000) throw new IOException("Invalid file count");
            long copied = 0;
            byte[] hash = new byte[32];
            for (int i = 0; i < count; i++) {
                String relative = in.readUTF();
                long size = in.readLong();
                if (size < -1 || size > info.full - copied) throw new IOException("Invalid file size");
                File dest = stage;
                if (stage != null) {
                    String[] parts = relative.split("/", -1);
                    if (parts.length > 96 || parts[0].equalsIgnoreCase("session.lock")) throw new IOException("Invalid path");
                    for (String part : parts) dest = child(dest, part);
                    if (size == -1) { mkdir(dest); continue; }
                    mkdir(dest.getParentFile());
                    if (!dest.createNewFile()) throw new IOException("Duplicate file");
                }
                try (OutputStream out = stage == null ? null : new FileOutputStream(dest)) {
                    for (long left = size; left > 0; left -= BLOCK) {
                        in.readFully(hash);
                        String key = hex(hash);
                        int n = (int)Math.min(BLOCK, left);
                        if (live != null) live.add(key);
                        copied += n;
                        if (out != null) {
                            out.write(packs.read(key, n));
                            int percent = (int)(100.0 * copied / info.full);
                            if (last != percent) progress.unpacked(last = percent);
                        }
                    }
                }
            }
            byte[] expected = checksum.digest();
            in.readFully(hash);
            if (copied != info.full || !MessageDigest.isEqual(expected, hash) || in.read() != -1)
                throw new IOException("Damaged snapshot manifest");
            return info;
        }
    }

    Info inspect(Backup b) throws IOException {
        return locked(() -> {
            checked(b);
            return walk(b.file, null, null, null, null);
        });
    }

    void extract(World world, File stage, Progress progress) throws IOException {
        locked(() -> {
            try (Packs packs = new Packs(checked(world.backup))) {
                Info info = walk(world.backup.file, null, stage, packs, progress);
                if (!world.folder.equals(info.folder)) throw new Conflict();
            }
            return null;
        });
    }

    private static void clearPacks(File dir) throws IOException {
        for (File f : files(dir)) {
            if ((type(f, "pack") || type(f, "tmp")) && !f.delete())
                throw new IOException("Cannot remove " + f.getName());
        }
    }

    // Preview and deletion use the same surviving manifests and pack selection.
    // Recompute under the lock on confirmation, never reuse a stale preview.
    Deletion previewDelete(Backup b) throws IOException {
        return locked(() -> collect(b, false));
    }

    void delete(Backup b) throws IOException {
        locked(() -> collect(b, true));
    }

    private Deletion collect(Backup b, boolean apply) throws IOException {
        File dir = checked(b);
        Set<String> live = new HashSet<>();
        boolean last = true;
        File[] contents = files(dir);
        for (File f : contents) {
            if (f.equals(b.file) || !type(f, "snap")) continue;
            last = false;
            walk(child(dir, f.getName()), live, null, null, null);
        }
        long freed = b.size;
        if (last) {
            for (File f : contents) {
                if (type(f, "pack")) freed += child(dir, f.getName()).length();
            }
            if (apply) {
                if (!b.file.delete()) throw new Conflict();
                clearPacks(dir);
                dir.delete();
                root.delete(); // Only succeeds if no other world has snapshots.
            }
            return new Deletion(freed, true);
        }

        // Only read ZIP directories for a preview. Mixed packs are repacked into
        // groups of PACK, so account for replacement entries and ZIP footers.
        int rewritten = 0;
        List<File> retire = new ArrayList<>();
        try (Writer writer = apply ? new Writer(dir) : null) {
            try (Packs packs = new Packs(dir)) {
                if (!packs.index.keySet().containsAll(live)) throw new IOException("Incomplete snapshot pool");
                for (File file : contents) {
                    if (!type(file, "pack")) continue;
                    List<String> keep = new ArrayList<>();
                    long retained = 0;
                    try (ZipFile zip = new ZipFile(file)) {
                        Enumeration<? extends ZipEntry> entries = zip.entries();
                        while (entries.hasMoreElements()) {
                            ZipEntry entry = entries.nextElement();
                            String key = entry.getName();
                            if (!live.contains(key) || !file.equals(packs.index.get(key))) continue;
                            keep.add(key);
                            // ASCII block ID in both headers, plus a data descriptor for deflate.
                            retained += entry.getCompressedSize() + 30 + 46 + 2L * key.length()
                                    + (entry.getMethod() == ZipEntry.DEFLATED ? 16 : 0);
                        }
                        if (keep.size() == zip.size()) continue;
                    }
                    freed += file.length() - retained;
                    rewritten += keep.size();
                    if (!apply) continue;
                    for (String key : keep) {
                        byte[] bytes = packs.read(key, -1);
                        writer.put(key, bytes, bytes.length);
                    }
                    retire.add(file);
                }
            }
            if (apply) {
                writer.finish();
                if (!b.file.delete()) throw new Conflict();
                writer.pending.clear();
                for (File f : retire) f.delete(); // Stale packs are collected by the next sweep.
            }
        }
        return new Deletion(freed - 22L * ((rewritten + PACK - 1L) / PACK), false);
    }
}
