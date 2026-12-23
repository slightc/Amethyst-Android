package net.kdt.pojavlaunch.modloaders;

import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.File;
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
import java.util.zip.ZipOutputStream;

/** Derive a separate preset locally from the verified MakeUp Ultra Fast 9.6b archive. */
final class VillageShadows {
    // Pin the uncompressed files because ZIP timestamps and deflate output vary by device.
    private static final String CONTENT_SHA512 =
            "5c81a9caa647ebf056b7bb5643671095586de39338a054a8d6717bd1e62934bd"
            + "670c8f1a38f75396414d89c34455811e912585a933da670bae98bdca2a83cafd";

    private static byte[] patch(String name, byte[] data) {
        if ("shaders/lib/config.glsl".equals(name)) {
            // Keep MakeUp's shadow fade and Iris's projection in sync at the lowest distance.
            String config = new String(data, StandardCharsets.UTF_8)
                    .replace("#define SHADOW_LIMIT 75.0", "#define SHADOW_LIMIT 40.0")
                    .replace("const float shadowDistance = 75.0;", "const float shadowDistance = 40.0;")
                    .replace("const float shadowIntervalSize = 3.0;", "const float shadowIntervalSize = 3.0;\n"
                            + "    const float entityShadowDistanceMul = 0.4;");
            return ("// Amethyst village preset (2026-12-23): shorter near and entity shadow ranges.\n"
                    + config).getBytes(StandardCharsets.UTF_8);
        }
        if ("shaders/shaders.properties".equals(name)) {
            return new String(data, StandardCharsets.UTF_8)
                    .replace("shadow.culling = true", "shadow.culling = true\n"
                            + "# Amethyst village preset (2026-12-23): omit block entities in the shadow pass.\n"
                            + "shadowBlockEntities = false\nshadowLightBlockEntities = false")
                    .getBytes(StandardCharsets.UTF_8);
        }
        return data;
    }

    static void install(File source, File target) throws IOException {
        File tmp = File.createTempFile("village-", ".part", target.getParentFile());
        try {
            try (ZipFile zip = new ZipFile(source);
                 ZipOutputStream out = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))) {
                for (ZipEntry entry : entries(zip).values()) {
                    String name = entry.getName();
                    out.putNextEntry(new ZipEntry(name));
                    out.write(patch(name, read(zip, entry)));
                    out.closeEntry();
                }
            }
            verify(tmp);
            if (!tmp.renameTo(target)) throw new IOException("Cannot install " + target);
        } finally {
            tmp.delete();
        }
    }

    static void verify(File file) throws IOException {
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
