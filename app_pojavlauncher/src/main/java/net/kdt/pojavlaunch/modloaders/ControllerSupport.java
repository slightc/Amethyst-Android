package net.kdt.pojavlaunch.modloaders;

import static net.kdt.pojavlaunch.modloaders.HandheldCatalog.*;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.tasks.AsyncMinecraftDownloader;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Attach jars to one launch, without copying mods into a shared .minecraft directory. */
public final class ControllerSupport {
    private static final Pattern FABRIC = Pattern.compile("fabric-loader-([0-9.]+)-(" + GAME + ")");

    private ControllerSupport() {}

    static File storage() {
        return new File(Tools.DIR_DATA, "handheld-jars");
    }

    public static boolean supports(String version) {
        return version != null && (version.matches(GAME) || FABRIC.matcher(version).matches()
                || MinecraftProfile.LATEST_RELEASE.equals(version));
    }

    public static String base(MinecraftProfile profile) {
        return profile.controllerBaseVersion != null ? profile.controllerBaseVersion : profile.lastVersionId;
    }

    public static boolean enabled(MinecraftProfile profile) {
        if (profile.controllerSupport != null) return profile.controllerSupport;
        if (HandheldPack.isHandheld(profile)) return true;
        if (profile.lastVersionId == null || !FABRIC.matcher(profile.lastVersionId).matches()) return false;
        File[] existing = new File(Tools.getGameDirPath(profile), "mods").listFiles(file ->
                file.getName().matches("(?i)controlify(?:[-+_].*)?\\.jar"));
        return existing != null && existing.length > 0;
    }

    static Map<String, FabricRequirements> present(File directory) throws IOException {
        Map<String, FabricRequirements> result = new LinkedHashMap<>();
        File[] files = directory.listFiles(file -> file.isFile() && !file.isHidden() && file.getName().endsWith(".jar"));
        if (files == null) return result;
        for (File file : files) {
            FabricRequirements meta;
            try {
                meta = FabricRequirements.read(file);
            } catch (IOException ignored) {
                // Unrelated, non-Fabric jars must never be changed.
                continue;
            }
            if (meta == null) continue;
            if ("midnightcontrols".equals(meta.id) || "controllable".equals(meta.id)) {
                throw new IOException("Controlify conflicts with " + file.getName());
            }
            if (Arrays.asList(ORDER).contains(meta.id) && result.put(meta.id, meta) != null) {
                throw new IOException("Duplicate Fabric mod: " + meta.id);
            }
        }
        return result;
    }

    /** The caller owns a draft. No changes are published if metadata, validation or a download fails. */
    public static String enable(MinecraftProfile draft, HandheldPack.Progress progress) throws IOException {
        String original = draft.lastVersionId;
        String version = AsyncMinecraftDownloader.normalizeVersionId(original);
        Matcher fabric = FABRIC.matcher(version);
        boolean modded = fabric.matches();
        String game = modded ? fabric.group(2) : version;
        if (!game.matches(GAME)) throw new IOException("Select a Minecraft release or Fabric version");
        Map<String, FabricRequirements> installed = modded
                ? present(new File(Tools.getGameDirPath(draft), "mods")) : new LinkedHashMap<>();
        List<String> files = new ArrayList<>();
        StringBuilder result = new StringBuilder();
        String effective = version;
        if (!installed.containsKey(CONTROL)) {
            progress.update(0, "Fabric + Controlify");
            HandheldPack pack = HandheldCatalog.load(false).controller(game);
            pack.installLoader();
            effective = pack.versionId;
            for (Map.Entry<Release, File> entry : pack.resolve(false, installed, progress).entrySet()) {
                files.add(entry.getValue().getName());
                if (entry.getKey().beta) result.append(entry.getKey().description()).append(' ');
            }
        }
        draft.controllerBaseVersion = original;
        draft.lastVersionId = effective;
        draft.controllerJars = files.toArray(new String[0]);
        draft.controllerSupport = true;
        return result.toString().trim();
    }

    public static void disable(MinecraftProfile profile) {
        profile.lastVersionId = base(profile);
        profile.controllerBaseVersion = null;
        profile.controllerJars = null;
        profile.controllerSupport = false;
    }

    public static boolean isolated(MinecraftProfile profile) {
        return Boolean.TRUE.equals(profile.controllerSupport) && profile.controllerBaseVersion != null
                && !FABRIC.matcher(profile.controllerBaseVersion).matches();
    }

    public static void addArguments(MinecraftProfile profile, List<String> args) throws IOException {
        if (profile.lastVersionId == null || !FABRIC.matcher(profile.lastVersionId).matches()) return;
        if (Boolean.FALSE.equals(profile.controllerSupport)) {
            // v4/v5 and manually installed Controlify jars stay in place for other profiles.
            args.add("-Dfabric.debug.disableModIds=controlify");
            return;
        }
        if (!Boolean.TRUE.equals(profile.controllerSupport) || profile.controllerJars == null) return;
        if (isolated(profile)) {
            // Vanilla may share its game directory with other versions. Do not load their mods.
            args.add("-Dfabric.modsFolder=" + new File(storage(), "empty").getAbsolutePath());
        }
        List<String> paths = new ArrayList<>();
        for (String name : profile.controllerJars) {
            if (!name.matches("[a-f0-9]{128}\\.jar")) throw new IOException("Invalid controller artifact");
            File file = new File(storage(), name);
            if (!file.isFile()) throw new IOException("Missing " + name + ". Re-enable controller support.");
            paths.add(file.getAbsolutePath());
        }
        if (!paths.isEmpty()) args.add("-Dfabric.addMods=" + String.join(File.pathSeparator, paths));
    }
}
