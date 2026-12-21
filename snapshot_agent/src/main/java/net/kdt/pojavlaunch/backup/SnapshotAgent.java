package net.kdt.pojavlaunch.backup;

import java.io.File;
import java.lang.instrument.*;
import java.net.*;
import java.util.jar.JarFile;

/** Keep the transformer's ASM private, even if the game ships another ASM. */
public final class SnapshotAgent {
    public static void premain(String game, Instrumentation instrumentation) {
        try {
            URL location = SnapshotAgent.class.getProtectionDomain().getCodeSource().getLocation();
            URL classes = new URL("jar:" + location.toExternalForm() + "!/private/");
            URLClassLoader isolated = new URLClassLoader(new URL[]{classes}, null);
            ClassFileTransformer transformer = (ClassFileTransformer) isolated
                    .loadClass("net.kdt.pojavlaunch.backup.SnapshotTransformer").getDeclaredConstructor().newInstance();
            instrumentation.appendToBootstrapClassLoaderSearch(new JarFile(new File(location.toURI())));
            System.setProperty("amethyst.snapshot.game", game);
            instrumentation.addTransformer(transformer);
        } catch (Exception | LinkageError e) {
            System.err.println("[Amethyst] Cannot enable snapshots, retaining ZIP: " + e);
        }
    }
}
