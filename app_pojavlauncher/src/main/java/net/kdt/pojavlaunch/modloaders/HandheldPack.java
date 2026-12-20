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
import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** An immutable selection shared by the picker, downloader and profile registration. */
public final class HandheldPack {
    public static final String DEFAULT_GAME = "1.21.1";
    private static final String DIRECTORY_PREFIX = "./custom_instances/amethyst-handheld-";
    private static final String MARKER = ".amethyst-handheld";
    private static final String CDN = "https://cdn.modrinth.com/data/";

    public final String game;
    private final String loader;
    private final String versionId;
    private final String directory;
    private final List<Mod> mods = new ArrayList<>();

    private HandheldPack(String game, String loader, JsonElement ids, JsonObject releases) {
        this.game = game;
        this.loader = loader;
        versionId = "fabric-loader-" + loader + "-" + game;
        directory = DIRECTORY_PREFIX + game;
        for (JsonElement id : ids.getAsJsonArray()) {
            mods.add(new Mod(releases.getAsJsonObject(id.getAsString())));
        }
    }

    // The catalog is generated and checked by scripts/handheld/refresh.py. Use exact
    // game keys: adjacent Minecraft patch releases can require incompatible APIs.
    public static List<HandheldPack> readCatalog(InputStream input) throws IOException {
        try (InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8)) {
            JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
            String loader = json.get("loader").getAsString();
            JsonObject releases = json.getAsJsonObject("mods");
            List<HandheldPack> packs = new ArrayList<>();
            for (Map.Entry<String, JsonElement> entry : json.getAsJsonObject("games").entrySet()) {
                packs.add(new HandheldPack(entry.getKey(), loader, entry.getValue(), releases));
            }
            if (packs.isEmpty()) throw new IOException("No handheld presets");
            return packs;
        }
    }

    public boolean hasBeta() {
        for (Mod mod : mods) {
            if (mod.version.toLowerCase(Locale.ROOT).contains("beta")) return true;
        }
        return false;
    }

    public String preview() {
        StringBuilder text = new StringBuilder("Fabric Loader ").append(loader);
        for (int i = 0; i < mods.size(); i++) {
            Mod mod = mods.get(i);
            text.append(i % 2 == 0 ? "   ·   " : "\n").append(mod.name).append(' ').append(mod.version);
        }
        return text.toString();
    }

    public interface Progress {
        void update(int percent, String component);
    }

    public static boolean isHandheld(MinecraftProfile profile) {
        if (profile.gameDir == null || !profile.gameDir.startsWith(DIRECTORY_PREFIX)
                || profile.lastVersionId == null) return false;
        String game = profile.gameDir.substring(DIRECTORY_PREFIX.length());
        return game.matches("[0-9]+\\.[0-9]+(\\.[0-9]+)?")
                && profile.lastVersionId.startsWith("fabric-loader-")
                && profile.lastVersionId.endsWith("-" + game)
                && new File(Tools.getGameDirPath(profile), MARKER).isFile();
    }

    /** Run on the download executor. Finished files can be reused after a network interruption. */
    public void install(Progress progress) throws IOException {
        File instance = new File(Tools.DIR_GAME_HOME, directory);
        File marker = new File(instance, MARKER);
        if (!instance.exists()) {
            FileUtils.ensureDirectory(instance);
            if (!marker.createNewFile()) throw new IOException("Cannot mark " + instance);
        } else if (!marker.isFile()) {
            throw new IOException("Directory already in use: " + instance);
        }

        progress.update(0, "Fabric Loader " + loader);
        // DIR_HOME_VERSION can still point at demo storage just after switching accounts.
        File versions = new File(Tools.DIR_GAME_HOME, ".minecraft/versions");
        File version = new File(new File(versions, versionId), versionId + ".json");
        if (version.exists()) {
            // This file may also be used by a manually installed Fabric profile.
            validateLoader(version);
        } else {
            download(FabriclikeUtils.FABRIC_UTILS.createJsonDownloadUrl(game, loader),
                    version, this::validateLoader);
        }
        File modDir = new File(instance, "mods");
        for (int i = 0; i < mods.size(); i++) {
            Mod mod = mods.get(i);
            progress.update((i + 1) * 100 / (mods.size() + 1), mod.name);
            File target = new File(modDir, mod.filename);
            if (!mod.matches(target)) download(CDN + mod.path, target, mod::validate);
        }
        progress.update(100, "Fabric + Sodium + Controlify");
    }

    /** Publish only after all downloads validate, preserving any edits to an existing profile. */
    public String registerProfile() {
        LauncherProfiles.load();
        for (Map.Entry<String, MinecraftProfile> entry : LauncherProfiles.mainProfileJson.profiles.entrySet()) {
            MinecraftProfile current = entry.getValue();
            if (directory.equals(current.gameDir) && versionId.equals(current.lastVersionId)) {
                return entry.getKey();
            }
        }
        MinecraftProfile profile = new MinecraftProfile();
        profile.name = "Handheld " + game;
        profile.icon = FabriclikeUtils.FABRIC_UTILS.getIconName();
        profile.gameDir = directory;
        profile.lastVersionId = versionId;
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

    private void validateLoader(File file) throws IOException {
        try (InputStreamReader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
            if (versionId.equals(json.get("id").getAsString())
                    && game.equals(json.get("inheritsFrom").getAsString())
                    && "net.fabricmc.loader.impl.launch.knot.KnotClient".equals(json.get("mainClass").getAsString())) {
                for (JsonElement library : json.getAsJsonArray("libraries")) {
                    if (("net.fabricmc:fabric-loader:" + loader).equals(
                            library.getAsJsonObject().get("name").getAsString())) return;
                }
            }
        } catch (RuntimeException e) {
            throw new IOException("Invalid Fabric profile: " + file, e);
        }
        throw new IOException("Unexpected Fabric version: " + file);
    }

    private static final class Mod {
        final String name, version, path, filename, sha512;

        Mod(JsonObject data) {
            name = data.get("name").getAsString();
            version = data.get("version").getAsString();
            path = data.get("path").getAsString();
            filename = path.substring(path.lastIndexOf('/') + 1).replace("%2B", "+");
            sha512 = data.get("sha512").getAsString();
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
