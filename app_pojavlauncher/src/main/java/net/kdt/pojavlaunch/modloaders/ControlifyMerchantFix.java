package net.kdt.pojavlaunch.modloaders;

import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Enumeration;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Private launch copy for the broken mouseScrolled(DDD)Z mixin in Modrinth gYWWawgz. */
final class ControlifyMerchantFix {
    private static final String SHA512 =
            "0e239c6622957479a9f59266dc2295950698403e25e01f33192b038cab5c9e2d" +
            "2985bc76fa0d13351116b6a6e93d8791756996cd32221f4a01fbb6d7b7133403";
    private static final String MIXIN =
            "dev/isxander/controlify/mixins/feature/screenop/vanilla/MerchantScreenMixin.class";
    // Both accumulateScrolling and resetAccumulatedScroll use CONSTANT_Integer #37.
    // MC 1.20.1 has x, y, amount. The scroll amount is double ordinal 2, not 3.
    private static final int ORDINAL_OFFSET = 0x34f;
    private static final int MIXIN_SIZE = 2004;
    private static final long PATCHED_CRC = 0xb1992c82L;

    private ControlifyMerchantFix() {}

    static File forLaunch(String game, File source) throws IOException {
        if (!"1.20.1".equals(game) || !source.getName().equals(SHA512 + ".jar")) return source;
        if (!HandheldPack.matchesSha512(source, SHA512)) {
            throw new IOException("Invalid Controlify 2.1.2 download. Re-enable controller support.");
        }

        File fixed = new File(source.getParentFile(), SHA512 + "-merchant-v1.jar");
        if (valid(fixed)) return fixed;
        File temp = File.createTempFile("merchant-", ".part", source.getParentFile());
        try {
            writeCopy(source, temp);
            if (!valid(temp) || !temp.renameTo(fixed)) {
                throw new IOException("Cannot prepare Controlify merchant screen fix");
            }
            return fixed;
        } finally {
            temp.delete();
        }
    }

    private static boolean valid(File file) {
        if (!file.isFile()) return false;
        try (ZipFile jar = new ZipFile(file)) {
            ZipEntry mixin = jar.getEntry(MIXIN);
            if (mixin == null || mixin.getSize() != MIXIN_SIZE) return false;
            byte[] bytes = new byte[(int) mixin.getSize()];
            try (DataInputStream in = new DataInputStream(jar.getInputStream(mixin))) {
                in.readFully(bytes);
            }
            CRC32 crc = new CRC32();
            crc.update(bytes);
            return crc.getValue() == PATCHED_CRC;
        } catch (IOException ignored) {
            return false;
        }
    }

    private static void writeCopy(File source, File output) throws IOException {
        try (ZipFile jar = new ZipFile(source);
             ZipOutputStream out = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(output)))) {
            out.setLevel(1);
            byte[] buffer = new byte[65536];
            Enumeration<? extends ZipEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                out.putNextEntry(new ZipEntry(entry.getName()));
                try (DataInputStream in = new DataInputStream(jar.getInputStream(entry))) {
                    if (MIXIN.equals(entry.getName())) {
                        if (entry.getSize() != MIXIN_SIZE) throw new IOException("Unexpected Controlify mixin size");
                        in.readFully(buffer, 0, MIXIN_SIZE);
                        if (buffer[ORDINAL_OFFSET] != 3) throw new IOException("Unexpected Controlify scroll ordinal");
                        buffer[ORDINAL_OFFSET] = 2;
                        out.write(buffer, 0, MIXIN_SIZE);
                    } else {
                        int n;
                        while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                    }
                }
                out.closeEntry();
            }
        }
    }
}
