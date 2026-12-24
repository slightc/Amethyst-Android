package net.minecraft.server;

import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.util.function.BooleanSupplier;

/**
 * Run in an isolated class path with the built agent on -Xbootclasspath/a and -javaagent,
 * no game or snapshot option, and -Damethyst.chunks.path pointing at a fresh temp file.
 */
public class ChunkMonitorTest {
    public static void main(String[] args) throws Exception {
        if (System.getProperty("amethyst.snapshot.game") != null) throw new AssertionError("Snapshots enabled");
        MinecraftServer server = new MinecraftServer();
        server.tickServer(() -> true);
        net.minecraft.class_2794 generator = new net.minecraft.class_2794();
        net.minecraft.class_631 client = new net.minecraft.class_631();
        for (int i = 0; i < 12; i++) generator.method_12102(null, null, null);
        for (int i = 0; i < 8; i++) client.method_16020(i, 1);
        client.method_16020(-1, 1);
        Object renderer = new net.minecraft.class_846();
        try (RandomAccessFile file = new RandomAccessFile(System.getProperty("amethyst.chunks.path"), "r")) {
            byte[] bytes = new byte[24];
            for (int i = 0; i < 60; i++) {
                Thread.sleep(50);
                file.seek(0);
                file.readFully(bytes);
                ByteBuffer page = ByteBuffer.wrap(bytes);
                if (page.getInt(0) == 0 || page.getInt(0) != page.getInt(20)) continue;
                if (Math.abs(page.getInt(4) - 12) > 1 || page.getInt(8) != 8
                        || page.getInt(12) != 7 || page.getInt(16) < 1000)
                    throw new AssertionError(java.util.Arrays.toString(bytes));
                System.out.println("PASS: generation, client loads, queue and MSPT, " + renderer);
                return;
            }
        }
        throw new AssertionError("No sample");
    }
}

class MinecraftServer {
    void tickServer(BooleanSupplier running) throws InterruptedException {
        if (running.getAsBoolean()) Thread.sleep(3);
    }
}
