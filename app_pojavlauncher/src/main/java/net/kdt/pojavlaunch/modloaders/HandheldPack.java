package net.kdt.pojavlaunch.modloaders;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.utils.DownloadUtils;
import net.kdt.pojavlaunch.utils.FileUtils;
import net.kdt.pojavlaunch.value.launcherprofiles.LauncherProfiles;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Map;

/** Pinned Fabric client preset. The normal game downloader handles the inherited game and libraries. */
public final class HandheldPack {
    private static final String GAME = "1.21.1";
    private static final String LOADER = "0.20.1";
    private static final String VERSION = "fabric-loader-" + LOADER + "-" + GAME;
    private static final String DIRECTORY = "./custom_instances/amethyst-handheld-" + GAME;
    private static final String MARKER = ".amethyst-handheld";
    private static final String CDN = "https://cdn.modrinth.com/data/";

    // Primary Fabric files and SHA-512 digests from the Modrinth version API.
    private static final Mod[] MODS = {
        new Mod("Fabric API", "P7dR8mSH/versions/xAFIszFy/fabric-api-0.116.19%2B1.21.1.jar",
                "f63299c1af20f56938b34cfdd800dceb867906cd02c4c9ff05181c5f2bf4b4511febe4e0ff47541ed22684db560974b4de93952c11cc5ea77165a7c614f26b82"),
        new Mod("YACL", "1eAoo2KR/versions/o3cDn8Vp/yet_another_config_lib_v3-3.8.2%2B1.21.1-fabric.jar",
                "353169f85fa63e73ce9bdd0d4ddce54e3cbc4d71153a93c982f74c68fd93325986663f94fc2f2b10f4427e8b15a0485c608c5587b3840d933204b50ea4cb6d4c"),
        new Mod("Sodium", "AANobbMI/versions/P6SEPTir/sodium-fabric-0.8.15%2Bmc1.21.1.jar",
                "76c151defafcee9aedcdfaee142bc9ca426bd2b2cccd15994e10c5a4ed8d7e0c3e2b38466cd3b4810d125908a091576f6e5e9908be016dc62fb6c23843e4f8a0"),
        new Mod("Controlify", "DOUdJVEm/versions/y9bu5RxH/controlify-3.0.1%2Blts%2B1.21.1-fabric.jar",
                "55fa83d2a332bd8d26624a95043bb38a28028154982ee4a7d7560df380582a68985c13c6c73e55f1047010d7be2c6bb38f1bb67fe5f4eddb2b6c99f04caf25c0")
    };

    private HandheldPack() {}

    public interface Progress {
        void update(int percent, String component);
    }

    public static boolean isHandheld(MinecraftProfile profile) {
        return DIRECTORY.equals(profile.gameDir) && VERSION.equals(profile.lastVersionId)
                && new File(Tools.getGameDirPath(profile), MARKER).isFile();
    }

    /** Run on the download executor. Finished files can be reused after a network interruption. */
    public static void install(Progress progress) throws IOException {
        File instance = new File(Tools.DIR_GAME_HOME, DIRECTORY);
        File marker = new File(instance, MARKER);
        if (!instance.exists()) {
            FileUtils.ensureDirectory(instance);
            if (!marker.createNewFile()) throw new IOException("Cannot mark " + instance);
        } else if (!marker.isFile()) {
            throw new IOException("Directory already in use: " + instance);
        }

        progress.update(0, "Fabric Loader " + LOADER);
        // DIR_HOME_VERSION can still point at demo storage just after switching accounts.
        File versions = new File(Tools.DIR_GAME_HOME, ".minecraft/versions");
        File version = new File(new File(versions, VERSION), VERSION + ".json");
        if (version.exists()) {
            // This file may also be used by a manually installed Fabric profile.
            validateLoader(version);
        } else {
            download(FabriclikeUtils.FABRIC_UTILS.createJsonDownloadUrl(GAME, LOADER),
                    version, HandheldPack::validateLoader);
        }
        File mods = new File(instance, "mods");
        for (int i = 0; i < MODS.length; i++) {
            Mod mod = MODS[i];
            progress.update((i + 1) * 100 / (MODS.length + 1), mod.name);
            File target = new File(mods, mod.filename);
            if (!mod.matches(target)) download(CDN + mod.path, target, mod::validate);
        }
        progress.update(100, "Fabric + Sodium + Controlify");
    }

    /** Publish only after all downloads validate, preserving any edits to an existing profile. */
    public static String registerProfile() {
        LauncherProfiles.load();
        for (Map.Entry<String, MinecraftProfile> entry : LauncherProfiles.mainProfileJson.profiles.entrySet()) {
            if (isHandheld(entry.getValue())) return entry.getKey();
        }
        MinecraftProfile profile = new MinecraftProfile();
        profile.name = "Handheld " + GAME;
        profile.icon = FabriclikeUtils.FABRIC_UTILS.getIconName();
        profile.gameDir = DIRECTORY;
        profile.lastVersionId = VERSION;
        String key = LauncherProfiles.getFreeProfileKey();
        LauncherProfiles.mainProfileJson.profiles.put(key, profile);
        try {
            LauncherProfiles.write();
        } catch (RuntimeException failure) {
            LauncherProfiles.mainProfileJson.profiles.remove(key);
            throw failure;
        }
        return key;
    }

    private interface Validator {
        void check(File file) throws IOException;
    }

    private static void download(String url, File target, Validator validator) throws IOException {
        FileUtils.ensureParentDirectory(target);
        File temp = File.createTempFile("handheld-", ".part", target.getParentFile());
        try {
            try (FileOutputStream output = new FileOutputStream(temp)) {
                DownloadUtils.download(url, output);
            }
            validator.check(temp);
            if (!temp.renameTo(target)) throw new IOException("Cannot install " + target);
        } finally {
            if (temp.exists()) temp.delete();
        }
    }

    private static void validateLoader(File file) throws IOException {
        try (InputStreamReader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
            if (VERSION.equals(json.get("id").getAsString())
                    && GAME.equals(json.get("inheritsFrom").getAsString())
                    && "net.fabricmc.loader.impl.launch.knot.KnotClient".equals(json.get("mainClass").getAsString())) {
                for (JsonElement library : json.getAsJsonArray("libraries")) {
                    if (("net.fabricmc:fabric-loader:" + LOADER).equals(
                            library.getAsJsonObject().get("name").getAsString())) return;
                }
            }
        } catch (RuntimeException e) {
            throw new IOException("Invalid Fabric profile: " + file, e);
        }
        throw new IOException("Unexpected Fabric version: " + file);
    }

    private static final class Mod {
        final String name, path, filename, sha512;

        Mod(String name, String path, String sha512) {
            this.name = name;
            this.path = path;
            this.filename = path.substring(path.lastIndexOf('/') + 1).replace("%2B", "+");
            this.sha512 = sha512;
        }

        void validate(File file) throws IOException {
            if (!matches(file)) throw new IOException("SHA-512 mismatch: " + filename);
        }

        boolean matches(File file) throws IOException {
            if (!file.isFile()) return false;
            try (FileInputStream input = new FileInputStream(file)) {
                MessageDigest digest = MessageDigest.getInstance("SHA-512");
                byte[] buffer = new byte[65536];
                int count;
                while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
                return sha512.equals(String.format(Locale.ROOT, "%0128x", new BigInteger(1, digest.digest())));
            } catch (NoSuchAlgorithmException e) {
                throw new IOException(e);
            }
        }
    }
}
