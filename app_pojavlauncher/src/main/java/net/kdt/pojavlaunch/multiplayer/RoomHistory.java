package net.kdt.pojavlaunch.multiplayer;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

// Only accessed by QuickRoom's serial worker. Invitation codes are credentials.
final class RoomHistory {
    static final int NAME_LIMIT = 40;
    static final class Entry {
        final String code, name;
        final long connectedAt;

        Entry(String code, String name, long connectedAt) {
            this.code = code;
            this.name = name;
            this.connectedAt = connectedAt;
        }

        String maskedCode() {
            return code.substring(0, 6) + "-••••-••••-" + code.substring(code.length() - 4);
        }
    }

    private final Path file;
    private final LinkedHashMap<String, Entry> entries = new LinkedHashMap<>();

    RoomHistory(File privateDirectory) throws IOException {
        if (privateDirectory == null) throw new IOException("Room storage unavailable");
        file = new File(privateDirectory, "terracotta-rooms-v1.tsv").toPath();
        if (Files.notExists(file)) return;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            String[] fields = line.split("\t", 3);
            if (fields.length != 3 || !fields[0].equals(RoomCode.extract(fields[0]))) continue;
            try {
                long time = Long.parseLong(fields[1]);
                String name = cleanName(fields[2]);
                if (time > 0 && !name.isEmpty())
                    entries.put(fields[0], new Entry(fields[0], name, time));
            } catch (NumberFormatException ignored) {
                // One damaged record should not hide the other rooms.
            }
        }
    }

    List<Entry> list() {
        List<Entry> result = new ArrayList<>(entries.values());
        java.util.Collections.reverse(result);
        return result;
    }

    static String cleanName(String input) {
        String name = input.replaceAll("[\\p{Cc}\\p{Z}\\u202A-\\u202E\\u2066-\\u2069]+", " ").trim();
        int length = Math.min(NAME_LIMIT, name.codePointCount(0, name.length()));
        return name.substring(0, name.offsetByCodePoints(0, length)).trim();
    }

    void connected(String invitation, String host, long time) throws IOException {
        String code = RoomCode.extract(invitation);
        if (code == null) throw new IllegalArgumentException("Invalid room");
        Entry previous = entries.remove(code);
        String name = cleanName(host);
        if (previous != null) name = previous.name;
        else if (name.isEmpty()) name = "房间 " + code.substring(code.length() - 4);
        else name = cleanName(name + " 的房间");
        entries.put(code, new Entry(code, name, time));
        save();
    }

    void rename(String code, String input) throws IOException {
        Entry entry = entries.get(code);
        String name = cleanName(input);
        if (entry == null || name.isEmpty()) throw new IllegalArgumentException("Invalid room or name");
        entries.put(code, new Entry(code, name, entry.connectedAt));
        save();
    }

    void delete(String code) throws IOException {
        if (entries.remove(code) != null) save();
    }

    private void save() throws IOException {
        List<String> lines = new ArrayList<>();
        for (Entry entry : entries.values())
            lines.add(entry.code + "\t" + entry.connectedAt + "\t" + entry.name);
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.write(temp, lines, StandardCharsets.UTF_8);
            Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
