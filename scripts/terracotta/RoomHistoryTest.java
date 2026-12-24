package net.kdt.pojavlaunch.multiplayer;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Collections;
import java.util.List;

public class RoomHistoryTest {
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("terracotta-test").toFile();
        try {
            String a = "U/7ABC-DEF0-12GH-3456";
            String b = "U/8888-9999-2222-3456";
            RoomHistory store = new RoomHistory(dir);
            check(store.list().isEmpty());
            store.connected(a, "Hans", 10);
            store.connected(b, "", 20);
            store.rename(a, "  生存服 🎮\t一号  ");
            List<RoomHistory.Entry> rooms = new RoomHistory(dir).list();
            check(rooms.size() == 2 && rooms.get(0).name.equals("房间 3456"));
            check(rooms.get(1).connectedAt == 10 && rooms.get(1).name.equals("生存服 🎮 一号"));
            check(rooms.get(1).maskedCode().equals("U/7ABC-••••-••••-3456"));
            store.connected("邀请 u/7abcdefOi2gh3456", "NewOwner", 30);
            rooms = new RoomHistory(dir).list();
            check(rooms.size() == 2 && rooms.get(0).code.equals(a));
            check(rooms.get(0).connectedAt == 30 && rooms.get(0).name.equals("生存服 🎮 一号"));
            try {
                store.rename(a, " \n\t　 ");
                throw new AssertionError();
            } catch (IllegalArgumentException expected) {}
            Path data = dir.listFiles()[0].toPath();
            Files.write(data, Collections.singletonList(a + "\tbad\tbad"), StandardCharsets.UTF_8,
                    StandardOpenOption.APPEND);
            store = new RoomHistory(dir);
            check(store.list().get(0).name.equals("生存服 🎮 一号"));
            store.delete(a);
            check(!new String(Files.readAllBytes(data), StandardCharsets.UTF_8).contains(a));
            rooms = new RoomHistory(dir).list();
            check(rooms.size() == 1 && rooms.get(0).code.equals(b));
            store.delete(b);
            check(new RoomHistory(dir).list().isEmpty());
            store.connected(a, "Hans", 40);
            check(new RoomHistory(dir).list().get(0).name.equals("Hans 的房间"));
            System.out.println("Room history persistence, rename, rejoin, masking and deletion passed");
        } finally {
            for (File f : dir.listFiles()) Files.delete(f.toPath());
            Files.delete(dir.toPath());
        }
    }
}
