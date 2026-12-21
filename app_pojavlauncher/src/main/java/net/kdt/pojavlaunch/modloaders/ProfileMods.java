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
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One Fabric loader per profile. Managed jars never enter a shared mods directory. */
public final class ProfileMods {
    private static final Pattern FABRIC = Pattern.compile("fabric-loader-([0-9.]+)-(" + GAME + ")");

    private ProfileMods() {}

    static File storage() {
        return new File(Tools.DIR_DATA, "handheld-jars");
    }

    public static boolean supports(String version) {
        return version != null && (version.matches(GAME) || FABRIC.matcher(version).matches()
                || MinecraftProfile.LATEST_RELEASE.equals(version));
    }

    public static String base(MinecraftProfile profile) {
        return profile.modBaseVersion != null ? profile.modBaseVersion : profile.lastVersionId;
    }

    public static boolean controllerEnabled(MinecraftProfile profile) {
        if (profile.controllerSupport != null) return profile.controllerSupport;
        return HandheldPack.isHandheld(profile) || hasLocalJar(profile, "controlify(?:[-+_].*)?");
    }

    public static boolean sodiumEnabled(MinecraftProfile profile) {
        if (profile.sodiumSupport != null) return profile.sodiumSupport;
        return hasLocalJar(profile, "sodium(?:[-+_](?:fabric|mc|[0-9]).*)?");
    }

    private static boolean hasLocalJar(MinecraftProfile profile, String pattern) {
        String version = base(profile);
        if (version == null || !FABRIC.matcher(version).matches()) return false;
        File[] existing = new File(Tools.getGameDirPath(profile), "mods").listFiles(file ->
                file.isFile() && file.getName().matches("(?i)" + pattern + "\\.jar"));
        return existing != null && existing.length > 0;
    }

    static Map<String, FabricRequirements> present(File directory, boolean controller, boolean sodium)
            throws IOException {
        Map<String, FabricRequirements> result = new LinkedHashMap<>();
        File[] files = directory.listFiles(file -> file.isFile() && !file.isHidden() && file.getName().endsWith(".jar"));
        if (files == null) return result;
        for (File file : files) {
            FabricRequirements meta;
            try {
                meta = FabricRequirements.read(file);
            } catch (IOException ignored) {
                continue;
            }
            if (meta == null) continue;
            if (controller && ("midnightcontrols".equals(meta.id) || "controllable".equals(meta.id))) {
                throw new IOException("Controlify conflicts with " + file.getName());
            }
            if (SODIUM.equals(meta.id) ? !sodium : !controller) continue;
            if (Arrays.asList(ORDER).contains(meta.id) && result.put(meta.id, meta) != null) {
                throw new IOException("Duplicate Fabric mod: " + meta.id);
            }
        }
        return result;
    }

    /** Return true only when the draft needs installation. Switching off is always offline. */
    public static boolean prepare(MinecraftProfile draft, MinecraftProfile original, String version,
                                  boolean controller, boolean sodium) {
        boolean same = original != null && version.equals(base(original))
                && Objects.equals(original.gameDir, draft.gameDir);
        boolean hadController = same && controllerEnabled(original);
        boolean hadSodium = same && sodiumEnabled(original);
        boolean install = (controller && !hadController) || (sodium && !hadSodium);
        boolean keepLoader = same && (controller || sodium);
        draft.lastVersionId = keepLoader ? original.lastVersionId : version;
        draft.modBaseVersion = keepLoader ? original.modBaseVersion : null;
        draft.controllerJars = controller && hadController ? original.controllerJars : null;
        draft.sodiumJar = sodium && hadSodium ? original.sodiumJar : null;
        // Preserve the legacy auto-detection state on unrelated edits.
        draft.controllerSupport = same && controller == hadController
                ? original.controllerSupport : Boolean.valueOf(controller);
        draft.sodiumSupport = same && sodium == hadSodium
                ? original.sodiumSupport : Boolean.valueOf(sodium);
        if (!supports(version)) draft.sodiumSupport = null;
        return install;
    }

    /** Only the draft changes. Publish it after every download and validation succeeds. */
    public static String install(MinecraftProfile draft, boolean controller, boolean sodium,
                                 HandheldPack.Progress progress) throws IOException {
        String original = base(draft);
        String version = AsyncMinecraftDownloader.normalizeVersionId(draft.lastVersionId);
        Matcher fabric = FABRIC.matcher(version);
        String game = fabric.matches() ? fabric.group(2) : version;
        if (!game.matches(GAME)) throw new IOException("Select a Minecraft release or Fabric version");
        Map<String, FabricRequirements> installed = FABRIC.matcher(original).matches()
                ? present(new File(Tools.getGameDirPath(draft), "mods"), controller, sodium)
                : new LinkedHashMap<>();
        // Keep the other switch pinned when adding a mod to a working profile.
        List<String> files = new ArrayList<>();
        if (controller && draft.controllerJars != null && !installed.containsKey(CONTROL)) {
            for (String name : draft.controllerJars) {
                if (reuse(installed, name, "Controlify")) files.add(name);
            }
        }
        String sodiumFile = null;
        if (sodium && draft.sodiumJar != null && reuse(installed, draft.sodiumJar, "Sodium")) {
            sodiumFile = draft.sodiumJar;
        }
        boolean needController = controller && !installed.containsKey(CONTROL);
        boolean needSodium = sodium && !installed.containsKey(SODIUM);
        StringBuilder result = new StringBuilder();
        String effective = version;
        if (needController || needSodium) {
            progress.update(0, "Fabric");
            HandheldPack pack = HandheldCatalog.load(false, !needController)
                    .forProfile(game, needController, needSodium);
            pack.installLoader();
            effective = pack.versionId;
            Map<Release, File> downloads = pack.resolve(needController, needSodium, installed, progress);
            for (Map.Entry<Release, File> entry : downloads.entrySet()) {
                Release release = entry.getKey();
                String file = entry.getValue().getName();
                if (SODIUM.equals(release.id)) sodiumFile = file;
                else files.add(file);
                if (release.beta) result.append(release.description()).append(' ');
            }
        }
        draft.modBaseVersion = original;
        draft.lastVersionId = effective;
        draft.controllerJars = controller ? files.toArray(new String[0]) : null;
        draft.controllerSupport = controller;
        draft.sodiumJar = sodiumFile;
        draft.sodiumSupport = sodium;
        return result.toString().trim();
    }

    private static boolean reuse(Map<String, FabricRequirements> installed, String name, String mod)
            throws IOException {
        FabricRequirements meta = FabricRequirements.read(new File(artifactPath(name, mod)));
        if (meta == null) throw new IOException("Invalid " + mod + " artifact");
        if (installed.containsKey(meta.id)) return false;
        installed.put(meta.id, meta);
        return true;
    }

    public static boolean isolated(MinecraftProfile profile) {
        return (Boolean.TRUE.equals(profile.controllerSupport) || Boolean.TRUE.equals(profile.sodiumSupport))
                && profile.modBaseVersion != null && !FABRIC.matcher(profile.modBaseVersion).matches();
    }

    public static void addArguments(MinecraftProfile profile, List<String> args) throws IOException {
        if (profile.incrementalBackups) {
            try {
                File agent = new File(Tools.DIR_DATA, "snapshot-agent.jar");
                File tmp = File.createTempFile("snapshot-agent", ".tmp", agent.getParentFile());
                try {
                    try (java.io.InputStream in = net.kdt.pojavlaunch.lifecycle.ContextExecutor
                            .getApplication().getAssets().open("snapshot-agent.jar");
                         java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) {
                        byte[] buffer = new byte[32768];
                        int n;
                        while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
                        out.getFD().sync();
                    }
                    if (!tmp.renameTo(agent)) throw new IOException("Cannot install snapshot agent");
                    String game = Tools.getGameDirPath(profile).getCanonicalPath();
                    // Keep Cacio's boot path intact. Fabric and other isolated loaders
                    // must also be able to resolve the injected snapshot bridge.
                    String prefix = "-Xbootclasspath/a:";
                    int boot = args.size() - 1;
                    while (boot >= 0 && !args.get(boot).startsWith(prefix)) boot--;
                    if (boot < 0) args.add(prefix + agent);
                    else args.set(boot, args.get(boot) + File.pathSeparator + agent);
                    args.add("-javaagent:" + agent + "=" + game);
                } finally {
                    tmp.delete();
                }
            } catch (IOException | RuntimeException unavailable) {
                android.util.Log.w("WorldBackups", "Keeping vanilla ZIP backups", unavailable);
            }
        }
        if (profile.lastVersionId == null) return;
        Matcher fabric = FABRIC.matcher(profile.lastVersionId);
        if (!fabric.matches()) return;
        if (isolated(profile)) {
            args.add("-Dfabric.modsFolder=" + new File(storage(), "empty").getAbsolutePath());
        } else {
            List<String> disabled = new ArrayList<>();
            if (Boolean.FALSE.equals(profile.controllerSupport)) disabled.add(CONTROL);
            if (Boolean.FALSE.equals(profile.sodiumSupport)) disabled.add(SODIUM);
            if (!disabled.isEmpty()) args.add("-Dfabric.debug.disableModIds=" + String.join(",", disabled));
        }
        List<String> paths = new ArrayList<>();
        if (Boolean.TRUE.equals(profile.controllerSupport) && profile.controllerJars != null) {
            for (String name : profile.controllerJars) {
                File jar = new File(artifactPath(name, "Controlify"));
                paths.add(ControlifyMerchantFix.forLaunch(fabric.group(2), jar).getAbsolutePath());
            }
        }
        if (Boolean.TRUE.equals(profile.sodiumSupport) && profile.sodiumJar != null) {
            paths.add(artifactPath(profile.sodiumJar, "Sodium"));
        }
        if (!paths.isEmpty()) args.add("-Dfabric.addMods=" + String.join(File.pathSeparator, paths));
    }

    private static String artifactPath(String name, String mod) throws IOException {
        if (!name.matches("[a-f0-9]{128}\\.jar")) throw new IOException("Invalid " + mod + " artifact");
        File file = new File(storage(), name);
        if (!file.isFile()) throw new IOException("Missing " + name + ". Re-enable " + mod + ".");
        return file.getAbsolutePath();
    }
}
