package net.kdt.pojavlaunch.backup;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.lang.ref.WeakReference;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.concurrent.atomic.AtomicInteger;

/** Bootstrap bridge. Only primitive counters run on game threads. */
public final class ChunkMetrics {
    private static final AtomicInteger generated = new AtomicInteger(), loaded = new AtomicInteger();
    private static volatile boolean hasGeneration, hasLoad;
    private static volatile WeakReference<Object> vanilla, sodium;
    private static long startNanos;
    private static int ticks;
    private static long elapsed;

    public static void generated() { generated.incrementAndGet(); }
    public static void loaded(Object chunk) { if (chunk != null) loaded.incrementAndGet(); }
    public static void beginTick() { startNanos = System.nanoTime(); }

    public static synchronized void endTick() {
        elapsed += System.nanoTime() - startNanos;
        ticks++;
    }

    private static synchronized int tickMicros() {
        int result = ticks == 0 ? -1 : (int) (elapsed / ticks / 1000);
        ticks = 0;
        elapsed = 0;
        return result;
    }

    public static void available(boolean generation) {
        if (generation) hasGeneration = true;
        else hasLoad = true;
    }

    public static void renderer(Object instance, boolean isSodium) {
        if (isSodium) sodium = new WeakReference<>(instance);
        else vanilla = new WeakReference<>(instance);
    }

    private static int queue() {
        Object builder = sodium == null ? null : sodium.get();
        String getter = "getScheduledJobCount";
        if (builder == null) {
            builder = vanilla == null ? null : vanilla.get();
            if (builder == null) return -1;
            getter = builder.getClass().getName().endsWith(".class_846") ? "method_34845" : "getCompileQueueSize";
        }
        try {
            return (int) builder.getClass().getMethod(getter).invoke(builder);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return -1;
        }
    }

    static void start(String file) throws IOException {
        final ByteBuffer page;
        try (RandomAccessFile channel = new RandomAccessFile(file, "rw")) {
            page = channel.getChannel().map(FileChannel.MapMode.READ_WRITE, 0, 24);
        }
        Thread worker = new Thread(() -> {
            long last = System.nanoTime();
            int sequence = 0;
            while (true) {
                int peak = -1;
                for (int i = 0; i < 5; i++) {
                    try { Thread.sleep(200); }
                    catch (InterruptedException stop) { return; }
                    peak = Math.max(peak, queue());
                }
                long now = System.nanoTime();
                double scale = 1e9 / (now - last);
                last = now;
                // Big-endian, shared with ChunkOverlay. Publish only a complete sample.
                page.putInt(0, 0);
                page.putInt(4, hasGeneration ? (int) Math.round(generated.getAndSet(0) * scale) : -1);
                page.putInt(8, hasLoad ? (int) Math.round(loaded.getAndSet(0) * scale) : -1);
                page.putInt(12, peak);
                page.putInt(16, tickMicros());
                page.putInt(20, ++sequence);
                page.putInt(0, sequence);
            }
        }, "Amethyst chunk sampler");
        worker.setDaemon(true);
        worker.start();
    }
}
