package net.kdt.pojavlaunch.modloaders;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Enumeration;
import java.util.Locale;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** One-time migration of archives managed by earlier launcher releases. */
final class LegacyMakeUp {
    private static final String BASE = "MakeUp-UltraFast-9.6b.zip";
    private static final String NATURAL = "Amethyst-Natural90-" + BASE;
    private static final String VILLAGE = "Amethyst-Village90-" + BASE;
    private static final String[] ORIGINALS = {NATURAL, "Amethyst-" + BASE, "Amethyst-90FPS-" + BASE};

    // Pin the uncompressed files because ZIP timestamps and deflate output vary by device.
    private static final String CONTENT_SHA512 =
            "5c81a9caa647ebf056b7bb5643671095586de39338a054a8d6717bd1e62934bd"
            + "670c8f1a38f75396414d89c34455811e912585a933da670bae98bdca2a83cafd";

    private static boolean local(File file) throws IOException {
        return file.isFile() && file.getCanonicalFile().equals(
                new File(file.getParentFile().getCanonicalFile(), file.getName()));
    }

    static boolean reuse(File target, String sha512) throws IOException {
        for (String name : ORIGINALS) {
            File source = new File(target.getParentFile(), name);
            if (local(source) && HandheldPack.matchesSha512(source, sha512)) {
                copy(source, target, sha512);
                return true;
            }
        }
        return false;
    }

    static boolean restoreOptions(File target) throws IOException {
        File source = new File(target.getParentFile(), NATURAL + ".txt");
        if (!local(source)) return false;
        copy(source, target, null);
        return true;
    }

    private static void copy(File source, File target, String sha512) throws IOException {
        File tmp = File.createTempFile("makeup-", ".part", target.getParentFile());
        try {
            try (FileInputStream in = new FileInputStream(source);
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                out.getFD().sync();
            }
            if (sha512 != null && !HandheldPack.matchesSha512(tmp, sha512))
                throw new IOException("MakeUp archive changed during migration");
            if (!target.exists() && !tmp.renameTo(target)) throw new IOException("Cannot install " + target);
        } finally {
            tmp.delete();
        }
    }

    static boolean hasVillage(File target) {
        File old = new File(target.getParentFile(), VILLAGE);
        try {
            if (!local(old)) return false;
            verifyVillage(old);
            return true;
        } catch (IOException invalid) {
            return false;
        }
    }

    // Only retire verified launcher files after the replacement and Iris config are ready.
    // Keep backups outside the shader picker. Never overwrite an existing backup.
    static void retire(File target, String sha512) {
        File dir = target.getParentFile();
        File backup = new File(dir.getParentFile(), ".amethyst-legacy-shaders");
        for (String name : ORIGINALS) {
            File old = new File(dir, name);
            try {
                if (local(old) && HandheldPack.matchesSha512(old, sha512)) archive(old, backup);
            } catch (IOException ignored) {
                // Leave unreadable or modified files alone.
            }
        }
        if (hasVillage(target)) archive(new File(dir, VILLAGE), backup);
    }

    private static void archive(File old, File backup) {
        if (!backup.isDirectory() && !backup.mkdir()) return;
        try {
            if (!backup.getCanonicalFile().equals(new File(backup.getParentFile().getCanonicalFile(),
                    backup.getName()))) return;
            File dest = new File(backup, old.getName());
            if (dest.exists() || !old.renameTo(dest)) return;
            File options = new File(old.getParentFile(), old.getName() + ".txt");
            File saved = new File(backup, options.getName());
            if (local(options) && !saved.exists()) options.renameTo(saved);
        } catch (IOException ignored) {
            // Archiving is optional and must never prevent a successful launch.
        }
    }

    private static void verifyVillage(File file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-512");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
        try (ZipFile zip = new ZipFile(file)) {
            for (ZipEntry entry : entries(zip).values()) {
                byte[] data = read(zip, entry);
                digest.update(entry.getName().getBytes(StandardCharsets.UTF_8));
                digest.update((byte) 0);
                for (int shift = 24; shift >= 0; shift -= 8) digest.update((byte) (data.length >>> shift));
                digest.update(data);
            }
        }
        if (!CONTENT_SHA512.equals(String.format(Locale.ROOT, "%0128x", new BigInteger(1, digest.digest()))))
            throw new IOException("Content mismatch: " + file.getName());
    }

    private static TreeMap<String, ZipEntry> entries(ZipFile zip) throws IOException {
        TreeMap<String, ZipEntry> files = new TreeMap<>();
        long total = 0;
        if (zip.size() != 359) throw new IOException("Unexpected MakeUp entry count");
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            long size = entry.getSize();
            if (size < 0 || size > 131072 || (total += size) > 1048576
                    || files.put(entry.getName(), entry) != null)
                throw new IOException("Invalid MakeUp archive");
        }
        return files;
    }

    private static byte[] read(ZipFile zip, ZipEntry entry) throws IOException {
        byte[] data = new byte[(int) entry.getSize()];
        try (DataInputStream in = new DataInputStream(zip.getInputStream(entry))) {
            in.readFully(data);
            if (in.read() != -1) throw new IOException("Oversized MakeUp entry");
        }
        return data;
    }
}
