package net.kdt.pojavlaunch.modloaders;

import static net.kdt.pojavlaunch.modloaders.HandheldCatalog.*;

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
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** A game and the candidate Fabric releases that explicitly list that game on Modrinth. */
public final class HandheldPack {
    public static final String DEFAULT_GAME = "1.21.1";
    private static final String DIRECTORY_PREFIX = "./custom_instances/amethyst-handheld-";
    private static final String MARKER = ".amethyst-handheld";
    public final String game;
    final String loader;
    final String versionId;
    private final String directory;
    private final Map<String, List<Release>> choices = new LinkedHashMap<>();

    HandheldPack(String game, String loader) {
        this.game = game;
        this.loader = loader;
        versionId = "fabric-loader-" + loader + "-" + game;
        directory = DIRECTORY_PREFIX + game;
        for (String id : ORDER) choices.put(id, new ArrayList<>());
    }

    void add(Release release) {
        if (CONTROL.equals(release.id) && Controlify26.applies(game)
                && !Controlify26.COMPATIBLE.equals(release.sha512)) return;
        List<Release> options = choices.get(release.id);
        // Some older C2ME lines only ship alpha builds. Never prefer a nightly over a
        // stable/beta artifact explicitly listed for the same Minecraft version.
        if ("c2me".equals(release.id) && !options.isEmpty()) {
            if (release.alpha && !options.get(0).alpha) return;
            if (!release.alpha && options.get(0).alpha) options.clear();
        }
        options.add(release);
    }

    void sort() {
        for (List<Release> list : choices.values()) {
            Collections.sort(list, (a, b) -> a.beta == b.beta ? b.published.compareTo(a.published) : a.beta ? 1 : -1);
        }
    }

    boolean available(Set<String> requested) {
        for (String id : requested) {
            if (!MENU.equals(id) && choices.get(id).isEmpty()) return false;
        }
        return true;
    }

    private List<Release> suggested() {
        List<Release> result = new ArrayList<>();
        boolean menu = false;
        for (String id : ORDER) {
            if (choices.get(id).isEmpty() || (MENU.equals(id) && !menu)) continue;
            Release release = choices.get(id).get(0);
            result.add(release);
            menu |= release.required.containsKey(MENU);
        }
        return result;
    }

    public boolean hasBeta() {
        for (Release mod : suggested()) if (mod.beta) return true;
        return false;
    }

    public String preview() {
        StringBuilder text = new StringBuilder("Fabric Loader ").append(loader);
        int i = 0;
        for (Release mod : suggested()) {
            text.append(i++ % 2 == 0 ? "   ·   " : "\n").append(mod.description());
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
        return game.matches(GAME) && profile.lastVersionId.startsWith("fabric-loader-")
                && profile.lastVersionId.endsWith("-" + game)
                && new File(Tools.getGameDirPath(profile), MARKER).isFile();
    }

    void installLoader() throws IOException {
        File versions = new File(Tools.DIR_GAME_HOME, ".minecraft/versions");
        File version = new File(new File(versions, versionId), versionId + ".json");
        if (version.exists()) validateLoader(version);
        else download(FabriclikeUtils.FABRIC_UTILS.createJsonDownloadUrl(game, loader), version, this::validateLoader);
    }

    /** Download outside mods/. Never expose rejected candidates to Fabric. */
    private static File artifact(Release mod) throws IOException {
        return verifiedArtifact(mod.url, mod.sha512, mod.filename);
    }

    static File verifiedArtifact(String url, String sha512, String label) throws IOException {
        File target = new File(ProfileMods.storage(), sha512 + ".jar");
        if (!matchesSha512(target, sha512)) {
            download(url, target, file -> {
                if (!matchesSha512(file, sha512)) throw new IOException("SHA-512 mismatch: " + label);
            });
        }
        return target;
    }

    static boolean matches(File file, Release mod) throws IOException {
        return matchesSha512(file, mod.sha512);
    }

    static boolean matchesSha512(File file, String expected) throws IOException {
        if (!file.isFile()) return false;
        try (FileInputStream input = new FileInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-512");
            byte[] buffer = new byte[65536];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
            return expected.equals(String.format(Locale.ROOT, "%0128x", new BigInteger(1, digest.digest())));
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    // A multi-version release may actually depend on the next patch's Fabric API.
    // Probe exact builds and range endpoints before downloading many nearly identical jars.
    private List<Release> candidates(String id) {
        List<Release> ranked = choices.get(id);
        Set<Release> result = new LinkedHashSet<>();
        for (boolean beta : new boolean[]{false, true}) {
            Release newest = null, single = null, named = null, oldest = null;
            for (Release r : ranked) {
                if (r.beta != beta) continue;
                if (newest == null) newest = r;
                if (single == null && r.single) single = r;
                if (named == null && (r.filename.contains("+" + game + ".jar")
                        || r.filename.contains("+" + game + "-fabric"))) named = r;
                oldest = r;
            }
            if (newest != null) result.add(newest);
            if (single != null) result.add(single);
            if (named != null) result.add(named);
            if (oldest != null) result.add(oldest);
        }
        return new ArrayList<>(result);
    }

    // Resolve the pair together: Iris may require a specific Modrinth Sodium release
    // and Sodium's fabric.mod.json may reject that Iris even within a supported series.
    private void resolveShaders(Map<String, String> versions, Map<String, String> pins,
                                Map<Release, File> selected, Progress progress) throws IOException {
        String error = "No compatible Iris + Sodium for Minecraft " + game;
        for (Release iris : choices.get(IRIS)) {
            String pin = iris.required.get(SODIUM);
            if (pin != null) {
                boolean found = false;
                for (Release sodium : choices.get(SODIUM)) if (pin.equals(sodium.key)) found = true;
                if (!found) continue;
            }
            Set<String> others = new LinkedHashSet<>(iris.required.keySet());
            others.remove(SODIUM);
            if (!versions.keySet().containsAll(others)) continue;
            progress.update(25, iris.description());
            File irisFile = artifact(iris);
            FabricRequirements im = FabricRequirements.read(irisFile);
            if (im == null || !IRIS.equals(im.id)) throw new IOException("Invalid Iris artifact");
            Map<String, String> pair = new LinkedHashMap<>(versions);
            pair.put(IRIS, im.version);
            for (Release sodium : choices.get(SODIUM)) {
                if (pin != null && !pin.equals(sodium.key)) continue;
                if (!versions.keySet().containsAll(sodium.required.keySet())) continue;
                progress.update(40, sodium.description());
                File sodiumFile = artifact(sodium);
                FabricRequirements sm = FabricRequirements.read(sodiumFile);
                if (sm == null || !SODIUM.equals(sm.id)) throw new IOException("Invalid Sodium artifact");
                pair.put(SODIUM, sm.version);
                String conflict = im.conflict(pair);
                if (conflict == null) conflict = sm.conflict(pair);
                if (conflict != null) {
                    error = conflict;
                    continue;
                }
                selected.put(iris, irisFile);
                selected.put(sodium, sodiumFile);
                pins.put(IRIS, iris.key);
                pins.put(SODIUM, sodium.key);
                versions.putAll(pair);
                return;
            }
        }
        throw new IOException(error);
    }

    /** Use already installed mods as fixed inputs. Only the returned files need to be added. */
    Map<Release, File> resolve(Set<String> requested,
                               Map<String, FabricRequirements> existing,
                               Progress progress) throws IOException {
        Map<String, String> versions = new LinkedHashMap<>();
        versions.put("minecraft", game);
        versions.put("fabricloader", loader);
        for (FabricRequirements local : existing.values()) versions.put(local.id, local.version);
        Map<Release, File> selected = new LinkedHashMap<>();
        Map<String, String> pins = new LinkedHashMap<>();
        int n = 0;
        for (String id : ORDER) {
            if (requested.contains(IRIS) && SODIUM.equals(id)) {
                resolveShaders(versions, pins, selected, progress);
                continue;
            }
            if (IRIS.equals(id)) continue;
            if (!requested.contains(id) || (MENU.equals(id) && !pins.containsKey(MENU))) continue;
            if (existing.containsKey(id)) continue;
            String error = "No compatible " + id + " for Minecraft " + game;
            int percent = ++n * 90 / requested.size();
            List<Release> options = pins.get(id) == null ? candidates(id) : choices.get(id);
            for (Release mod : options) {
                if (pins.get(id) != null && !mod.key.equals(pins.get(id))) continue;
                boolean compatible = true;
                for (Map.Entry<String, String> dep : mod.required.entrySet()) {
                    if (MENU.equals(dep.getKey())) continue;
                    if (!versions.containsKey(dep.getKey())) compatible = false;
                    if (dep.getValue() != null && !existing.containsKey(dep.getKey())
                            && !dep.getValue().equals(pins.get(dep.getKey()))) compatible = false;
                }
                if (!compatible) continue;
                progress.update(percent, mod.description());
                File file = artifact(mod);
                FabricRequirements meta = FabricRequirements.read(file);
                if (meta == null || !id.equals(meta.id)) throw new IOException("Unexpected mod: " + mod.filename);
                String conflict = meta.conflict(versions);
                if (conflict != null) {
                    error = conflict;
                    continue;
                }
                versions.put(id, meta.version);
                pins.put(id, mod.key);
                if (mod.required.containsKey(MENU)) pins.put(MENU, mod.required.get(MENU));
                selected.put(mod, file);
                break;
            }
            if (!versions.containsKey(id)) throw new IOException(error);
        }
        // Check local mods against the new inputs only. Fabric may already be satisfying
        // local-to-local dependencies with nested jars (e.g. YACL bundled in Controlify).
        versions.keySet().removeAll(existing.keySet());
        for (FabricRequirements local : existing.values()) {
            String conflict = local.conflict(versions);
            if (conflict != null) throw new IOException(conflict);
        }
        return selected;
    }

    /** Keep the existing instance and any extra mods, including v4/v5 installations. */
    public String install(Progress progress) throws IOException {
        File instance = new File(Tools.DIR_GAME_HOME, directory);
        File marker = new File(instance, MARKER);
        if (!instance.exists()) {
            FileUtils.ensureDirectory(instance);
            if (!marker.createNewFile()) throw new IOException("Cannot mark " + instance);
        } else if (!marker.isFile()) {
            throw new IOException("Directory already in use: " + instance);
        }
        progress.update(0, "Fabric Loader " + loader);
        installLoader();
        File mods = new File(instance, "mods");
        FileUtils.ensureDirectory(mods);
        Map<String, FabricRequirements> installed = ProfileMods.present(mods, PRESET);
        // Repair only recognized artifacts inside our own marked instance.
        for (List<Release> releases : choices.values()) {
            for (Release release : releases) {
                File file = new File(mods, release.filename);
                if (!file.isFile() || matches(file, release)) continue;
                installFile(artifact(release), file, release);
                installed.put(release.id, FabricRequirements.read(file));
            }
        }
        Map<Release, File> downloads = resolve(PRESET, installed, progress);
        StringBuilder summary = new StringBuilder();
        for (Map.Entry<Release, File> entry : downloads.entrySet()) {
            Release release = entry.getKey();
            installFile(entry.getValue(), new File(mods, release.filename), release);
            if (release != choices.get(release.id).get(0)) summary.append(release.description()).append("  ");
        }
        progress.update(100, "Fabric + Sodium + Controlify");
        return summary.toString().trim();
    }

    private static void installFile(File source, File target, Release mod) throws IOException {
        File temp = File.createTempFile("handheld-", ".part", target.getParentFile());
        try {
            try (FileInputStream in = new FileInputStream(source); FileOutputStream out = new FileOutputStream(temp)) {
                byte[] buffer = new byte[65536];
                int n;
                while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            }
            if (!matches(temp, mod) || !temp.renameTo(target)) throw new IOException("Cannot install " + target);
        } finally {
            if (temp.exists()) temp.delete();
        }
    }

    /** Publish only after all downloads validate, preserving any edits to an existing profile. */
    public String registerProfile() {
        LauncherProfiles.load();
        for (Map.Entry<String, MinecraftProfile> entry : LauncherProfiles.mainProfileJson.profiles.entrySet()) {
            MinecraftProfile current = entry.getValue();
            if (directory.equals(current.gameDir) && isHandheld(current)) {
                current.lastVersionId = versionId;
                current.controllerSupport = true;
                current.controllerJars = null;
                current.modBaseVersion = null;
                current.sodiumSupport = true;
                current.sodiumJar = null;
                LauncherProfiles.write();
                return entry.getKey();
            }
        }
        MinecraftProfile profile = new MinecraftProfile();
        profile.controllerSupport = true;
        profile.sodiumSupport = true;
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

    interface Validator {
        void check(File file) throws IOException;
    }

    static void download(String url, File target, Validator validator) throws IOException {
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

}
