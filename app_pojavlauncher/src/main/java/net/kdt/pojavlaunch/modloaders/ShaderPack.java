package net.kdt.pojavlaunch.modloaders;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.utils.FileUtils;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Properties;
import java.util.zip.ZipFile;

/** Curated Modrinth releases. Only the selected ZIP is fetched, without extracting it. */
public enum ShaderPack {
    MAKEUP("MakeUp Ultra Fast", "9.6b",
            "izsIPI7a/versions/lmC9ppNR/MakeUp-UltraFast-9.6b.zip",
            "a44b5d1fc74d62aae61b91c76ee84d2213547586b79119ab84926b78e30cafd0"
                    + "1ed7ded3451f478fd1634f2e7026e839b828a4eb197ccf4408f599d23dc2dce4"),
    MAKEUP_90("MakeUp · 90 FPS", MAKEUP),
    BSL("BSL", "10.1.10",
            "Q1vvjJYV/versions/7va59jcf/BSL_v10.1.10.zip",
            "006d309d1283ba95da1f8b6f85f882c8558e33c44f32b625b4e68a0002179b76"
                    + "d99181716d20081239e221f78e66787c395828abc81b0f28080e89895db8b277"),
    REIMAGINED("Complementary Reimagined", "r5.10.1",
            "HVnmMxH1/versions/fokAwHpM/ComplementaryReimagined_r5.10.1.zip",
            "0dd864b05e7682b7321111ffce667b7599bf61f8e99a53790a5fd6911cd16809"
                    + "e4b8f381b5d6b316e930e14eafafe1eb8b6e69a99c51459f931078edb224321e");

    public final String label, version;
    private final String url, sha512, filename;

    ShaderPack(String label, String version, String path, String sha512) {
        this.label = label;
        this.version = version;
        this.url = HandheldCatalog.CDN + path;
        this.sha512 = sha512;
        filename = "Amethyst-" + path.substring(path.lastIndexOf('/') + 1);
    }

    // Iris stores options beside each ZIP. Give the fast preset its own name
    // so it never overwrites a user's regular MakeUp settings.
    ShaderPack(String label, ShaderPack original) {
        this.label = label;
        version = original.version;
        url = original.url;
        sha512 = original.sha512;
        filename = "Amethyst-90FPS-" + original.filename.substring("Amethyst-".length());
    }

    public static ShaderPack selected(MinecraftProfile profile) {
        for (ShaderPack pack : values()) if (pack.name().equals(profile.shaderPack)) return pack;
        return MAKEUP;
    }

    private File file(MinecraftProfile profile) {
        return new File(new File(Tools.getGameDirPath(profile), "shaderpacks"), filename);
    }

    public boolean downloaded(MinecraftProfile profile) {
        return file(profile).isFile();
    }

    public boolean inUse(MinecraftProfile profile, Iterable<MinecraftProfile> all) {
        try {
            File target = file(profile).getCanonicalFile();
            for (MinecraftProfile other : all) {
                if (other.shaderSupport && selected(other) == this
                        && target.equals(file(other).getCanonicalFile())) return true;
            }
            return false;
        } catch (IOException unavailable) {
            return true;
        }
    }

    public synchronized void delete(MinecraftProfile profile) throws IOException {
        File target = file(profile);
        if (!target.exists()) return;
        verify(target);
        if (!target.delete()) throw new IOException("Cannot delete " + filename);
        // Keep Iris's per-pack .zip.txt settings.
    }

    private void verify(File target) throws IOException {
        if (!HandheldPack.matchesSha512(target, sha512))
            throw new IOException("SHA-512 mismatch: " + filename);
        try (ZipFile zip = new ZipFile(target)) {
            if (zip.getEntry("shaders/shaders.properties") == null)
                throw new IOException("Invalid shader pack: " + filename);
        }
    }

    synchronized void install(MinecraftProfile profile, String game, HandheldPack.Progress progress)
            throws IOException {
        if (!supports(game)) throw new IOException(label + " " + version + " does not list Minecraft " + game);
        progress.update(95, label + " " + version);
        File target = file(profile);
        if (target.exists()) {
            verify(target);
            return;
        }
        if (this == MAKEUP || this == MAKEUP_90) {
            File cached = (this == MAKEUP ? MAKEUP_90 : MAKEUP).file(profile);
            if (HandheldPack.matchesSha512(cached, sha512)) {
                copyVerified(cached, target);
                return;
            }
        }
        HandheldPack.download(url, target, this::verify);
    }

    private void copyVerified(File source, File target) throws IOException {
        File tmp = File.createTempFile("makeup-", ".part", target.getParentFile());
        try {
            try (FileInputStream in = new FileInputStream(source);
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
            verify(tmp);
            if (!tmp.renameTo(target)) throw new IOException("Cannot install " + filename);
        } finally {
            tmp.delete();
        }
    }

    // Start from MakeUp 9.6b's Shadowless Low, retaining its water and color treatment.
    // Only seed missing settings. In-game changes to this preset survive relaunches.
    private void seedFastOptions(File zip) throws IOException {
        File options = new File(zip.getParentFile(), filename + ".txt");
        if (options.isFile()) return;
        Properties fast = new Properties();
        for (String option : new String[]{"SHADOW_CASTING", "COLORED_SHADOW", "CLOUD_REFLECTION",
                "BLOOM", "MATERIAL_GLOSS", "DOF", "MOTION_BLUR"}) fast.setProperty(option, "false");
        for (String option : new String[]{"AO", "AA_TYPE", "V_CLOUDS", "VOL_LIGHT",
                "SHADOW_DISTANCE_SLIDER"}) fast.setProperty(option, "0");
        fast.setProperty("REFLECTION_SLIDER", "1");
        fast.setProperty("SHADOW_QTY_SLIDER", "1");
        store(options, fast);
    }

    public boolean supports(String game) {
        if (game == null) return false;
        if (game.startsWith("fabric-loader-")) game = game.substring(game.lastIndexOf('-') + 1);
        return game.matches("1[.](1[6-9]|2[01])([.][0-9]+)?|26[.](1([.][12])?|2|3)")
                || (this == BSL && ("26.4".equals(game) || "26.4.1".equals(game)));
    }

    // The game directory can be shared. Apply the saved selection just before launch,
    // without changing any other Iris properties or the individual shader settings.
    synchronized void activate(MinecraftProfile profile) throws IOException {
        File zip = file(profile);
        verify(zip);
        if (this == MAKEUP_90) seedFastOptions(zip);
        File config = new File(Tools.getGameDirPath(profile), "config/iris.properties");
        FileUtils.ensureParentDirectory(config);
        Properties props = new Properties();
        if (config.isFile()) {
            try (FileInputStream in = new FileInputStream(config)) {
                props.load(in);
            }
        }
        if (filename.equals(props.getProperty("shaderPack")) && "true".equals(props.getProperty("enableShaders"))) return;
        props.setProperty("shaderPack", filename);
        props.setProperty("enableShaders", "true");
        store(config, props);
    }

    private static void store(File config, Properties props) throws IOException {
        File temp = File.createTempFile("iris-", ".tmp", config.getParentFile());
        try {
            try (FileOutputStream out = new FileOutputStream(temp)) {
                props.store(out, "Iris");
                out.getFD().sync();
            }
            if (!temp.renameTo(config)) throw new IOException("Cannot update iris.properties");
        } finally {
            temp.delete();
        }
    }
}
