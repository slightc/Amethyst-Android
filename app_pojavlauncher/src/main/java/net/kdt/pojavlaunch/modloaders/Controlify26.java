package net.kdt.pojavlaunch.modloaders;

import net.kdt.pojavlaunch.Logger;
import net.kdt.pojavlaunch.Tools;

import java.io.File;
import java.io.IOException;
import java.util.List;

/**
 * Use upstream Controlify 4.1 on 26.1.2. It reads schema 17, whereas 4.0 and
 * 3.5.3 cannot. The native bridge supplements SDL3 without changing mod jars.
 */
final class Controlify26 {
    static final String COMPATIBLE = "ccc49e933a12a44835c2c2edb1a3688c74c1550946256c0ad1ab507f9d72255d"
            + "ee2b06a95bc3e5971b098a5ce58e41c48402fdbbb3227c5a63e01ad09accbe47";
    private static final String URL = HandheldCatalog.CDN
            + "DOUdJVEm/versions/SCWZM65N/controlify-4.1.0%2Bmc26.1.2-universal.jar";
    private static final String[] INCOMPATIBLE = {
            "c2e7710a25a0d7a2a12c808b34b744e14f10dfb68843d63d35861484266dc25a"
                    + "b6972cf0755d630badf7d3241c286ccf77260a9c5fca0de27942b490b7f140b3",
            "dd36150413549d9586ac5e952ca07c2adc3edcaa76348beb90fb089f6106caaa"
                    + "33d7c647a4e629907d777f9faad4b852fc1799063c0bd9bea406ec5be35ba1b3",
            "1ae4cf5178f023916551a00a5eb07ee728b72f6eab5ce3a721502363afc5aef6"
                    + "7aeda0ed306db285f5682b90daf79e1e3e10709378d29370c54e1cef657d5f58"
    };

    private Controlify26() {}

    static boolean applies(String game) {
        return "26.1.2".equals(game);
    }

    private static File compatible() throws IOException {
        return HandheldPack.verifiedArtifact(URL, COMPATIBLE, "Controlify 4.1.0");
    }

    static void configureSdl(List<String> args) throws IOException {
        File bridge = new File(Tools.NATIVE_LIB_DIR, "libamethyst_controlify.so");
        if (!bridge.isFile()) throw new IOException("Missing Controlify SDL bridge: " + bridge);
        args.add("-Ddev.isxander.sdl.library=" + bridge.getAbsolutePath());
        Logger.appendToLog("Amethyst: Controlify 4.x SDL bridge enabled for Minecraft 26.1.2");
    }

    /** Cached profile files are named by SHA-512. Leave other versions and mods alone. */
    static File forLaunch(File jar) throws IOException {
        for (String hash : INCOMPATIBLE) {
            if (jar.getName().equals(hash + ".jar")) return compatible();
        }
        return jar;
    }

    /** Old one-click presets store mods in the instance. Substitute only known
     * upstream binaries for this launch, without renaming or deleting user files. */
    static void includePreset(File directory, List<String> args, List<String> paths) throws IOException {
        File[] jars = directory.listFiles(f -> f.isFile() && !f.isHidden() && f.getName().endsWith(".jar"));
        if (jars == null) return;
        for (File jar : jars) {
            String name = jar.getName();
            if (!name.startsWith("controlify-3.5.3+") && !name.startsWith("controlify-4.0.0")) continue;
            for (String hash : INCOMPATIBLE) {
                if (!HandheldPack.matchesSha512(jar, hash)) continue;
                File compatible = compatible();
                args.add("-Dfabric.modsFolder=" + new File(ProfileMods.storage(), "empty").getAbsolutePath());
                for (File file : jars) {
                    String path = (file.equals(jar) ? compatible : file).getAbsolutePath();
                    if (path.indexOf(File.pathSeparatorChar) >= 0)
                        throw new IOException("Invalid Fabric mod path: " + path);
                    paths.add(path);
                }
                return;
            }
        }
    }
}
