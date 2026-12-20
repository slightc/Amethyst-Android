package net.kdt.pojavlaunch.backup;

import java.io.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/** Inspect Java Edition level.dat and edit only the modified-UTF payload of Data.LevelName. */
final class LevelData {
    private static final int LIMIT = 32 * 1024 * 1024;
    private final byte[] bytes;
    private final DataInputStream in;
    private int start, end;
    final String name;

    LevelData(InputStream source) throws IOException {
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        try (GZIPInputStream gzip = new GZIPInputStream(source)) {
            byte[] block = new byte[8192];
            int n;
            while ((n = gzip.read(block)) != -1) {
                if (raw.size() + n > LIMIT) throw new IOException("level.dat too large");
                raw.write(block, 0, n);
            }
        }
        bytes = raw.toByteArray();
        in = new DataInputStream(new ByteArrayInputStream(bytes));
        if (in.readUnsignedByte() != 10) throw invalid();
        in.readUTF();
        compound(0, false);
        if (end == 0 || in.available() != 0) throw invalid();
        name = new DataInputStream(new ByteArrayInputStream(bytes, start, end - start)).readUTF();
    }

    void writeCopy(File target, String newName) throws IOException {
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(new FileOutputStream(target)))) {
            out.write(bytes, 0, start);
            out.writeUTF(newName);
            out.write(bytes, end, bytes.length - end);
        }
    }

    private void compound(int depth, boolean data) throws IOException {
        int type;
        while ((type = in.readUnsignedByte()) != 0) {
            String key = in.readUTF();
            if (depth == 0 && type == 10 && key.equals("Data")) {
                compound(1, true);
            } else if (data && key.equals("LevelName")) {
                if (type != 8 || end != 0) throw invalid();
                start = bytes.length - in.available();
                skip(in.readUnsignedShort());
                end = bytes.length - in.available();
            } else {
                payload(type, depth + 1);
            }
        }
    }

    private void payload(int type, int depth) throws IOException {
        if (depth > 128) throw invalid();
        switch (type) {
            case 1: skip(1); break;
            case 2: skip(2); break;
            case 3: case 5: skip(4); break;
            case 4: case 6: skip(8); break;
            case 7: skip(in.readInt()); break;
            case 8: skip(in.readUnsignedShort()); break;
            case 9:
                int child = in.readUnsignedByte();
                int count = in.readInt();
                if (count < 0 || count > in.available()) throw invalid();
                for (int i = 0; i < count; i++) payload(child, depth + 1);
                break;
            case 10: compound(depth, false); break;
            case 11: skip(4L * in.readInt()); break;
            case 12: skip(8L * in.readInt()); break;
            default: throw invalid();
        }
    }

    private void skip(long n) throws IOException {
        if (n < 0 || n > in.available() || in.skipBytes((int) n) != n) throw invalid();
    }

    private static IOException invalid() {
        return new IOException("Invalid level.dat");
    }
}
