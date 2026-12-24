package net.kdt.pojavlaunch.backup;

import java.lang.instrument.*;
import java.net.*;

/** Keep the transformer's ASM private, even if the game ships another ASM. */
public final class SnapshotAgent {
    public static void premain(String game, Instrumentation instrumentation) {
        try {
            // Android JRE 17 can crash in libinstrument's native path conversion
            // when appending to the bootstrap search path here. The launcher
            // supplies -Xbootclasspath/a instead. Do not patch if it was lost.
            if (SnapshotAgent.class.getClassLoader() != null || SnapshotBridge.class.getClassLoader() != null) {
                System.err.println("[Amethyst] Snapshot bridge unavailable on bootstrap path, retaining ZIP");
                return;
            }
            URL entry = SnapshotAgent.class.getResource("SnapshotAgent.class");
            URL location = ((JarURLConnection) entry.openConnection()).getJarFileURL();
            URL classes = new URL("jar:" + location.toExternalForm() + "!/private/");
            URLClassLoader isolated = new URLClassLoader(new URL[]{classes}, null);
            String monitor = System.getProperty("amethyst.chunks.path");
            if (monitor != null) {
                try {
                    ChunkMetrics.start(monitor);
                    instrumentation.addTransformer((ClassFileTransformer) isolated
                            .loadClass("net.kdt.pojavlaunch.backup.ChunkTransformer").getDeclaredConstructor().newInstance());
                } catch (Exception | LinkageError e) {
                    System.err.println("[Amethyst] Chunk monitor unavailable: " + e);
                }
            }
            if (game == null || game.isEmpty()) return;
            ClassFileTransformer transformer = (ClassFileTransformer) isolated
                    .loadClass("net.kdt.pojavlaunch.backup.SnapshotTransformer").getDeclaredConstructor().newInstance();
            System.setProperty("amethyst.snapshot.game", game);
            instrumentation.addTransformer(transformer);
            System.out.println("[Amethyst] Snapshot agent ready");
        } catch (Exception | LinkageError e) {
            System.err.println("[Amethyst] Cannot enable snapshots, retaining ZIP: " + e);
        }
    }
}
