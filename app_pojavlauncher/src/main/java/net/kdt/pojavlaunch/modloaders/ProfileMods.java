package net.kdt.pojavlaunch.modloaders;

import static net.kdt.pojavlaunch.modloaders.HandheldCatalog.*;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.tasks.AsyncMinecraftDownloader;
import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Set;
import java.util.LinkedHashSet;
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

    public static boolean enabled(MinecraftProfile profile, PerformanceMod mod) {
        Boolean value = mod.setting(profile);
        if (value != null) return value;
        if (mod == PerformanceMod.CHUNK_MONITOR) return false;
        return hasLocalJar(profile, mod.id + "(?:[-+_](?:fabric|mc|[0-9]).*)?");
    }

    private static boolean hasLocalJar(MinecraftProfile profile, String pattern) {
        String version = base(profile);
        if (version == null || !FABRIC.matcher(version).matches()) return false;
        File[] existing = new File(Tools.getGameDirPath(profile), "mods").listFiles(file ->
                file.isFile() && file.getName().matches("(?i)" + pattern + "\\.jar"));
        return existing != null && existing.length > 0;
    }

    static Map<String, FabricRequirements> present(File directory, Set<String> requested)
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
            if (requested.contains(CONTROL) && ("midnightcontrols".equals(meta.id) || "controllable".equals(meta.id))) {
                throw new IOException("Controlify conflicts with " + file.getName());
            }
            if (Arrays.asList(ORDER).contains(meta.id) && !requested.contains(meta.id)) continue;
            if (result.put(meta.id, meta) != null && requested.contains(meta.id)) {
                throw new IOException("Duplicate Fabric mod: " + meta.id);
            }
        }
        return result;
    }

    /** Return true only when the draft needs installation. Switching off is always offline. */
    public static boolean prepare(MinecraftProfile draft, MinecraftProfile original, String version,
                                  boolean controller, Set<PerformanceMod> selected) {
        boolean same = original != null && version.equals(base(original))
                && Objects.equals(original.gameDir, draft.gameDir);
        boolean hadController = same && controllerEnabled(original);
        boolean install = controller && !hadController;
        if (!same || !selected.contains(PerformanceMod.ENTITY_CULLING)) draft.performanceJars.remove(API);
        if (!same) {
            draft.irisJar = null;
            draft.shaderSodiumJar = null;
        }
        if (draft.shaderSupport) {
            install |= !same || !original.shaderSupport || !Objects.equals(draft.shaderPack, original.shaderPack)
                    || !ShaderPack.selected(draft).downloaded(draft)
                    || !cached(draft.irisJar) || !cached(draft.shaderSodiumJar);
        }
        boolean keepLoader = same && (controller || draft.shaderSupport || !selected.isEmpty());
        draft.lastVersionId = keepLoader ? original.lastVersionId : version;
        draft.modBaseVersion = keepLoader ? original.modBaseVersion : null;
        draft.controllerJars = controller && hadController ? original.controllerJars : null;
        draft.controllerSupport = same && controller == hadController
                ? original.controllerSupport : Boolean.valueOf(controller);
        for (PerformanceMod mod : PerformanceMod.values()) {
            boolean want = selected.contains(mod);
            boolean had = same && enabled(original, mod);
            install |= want && !had;
            // Preserve automatic detection on unrelated edits to legacy profiles.
            Boolean setting = same && want == had ? mod.setting(original) : Boolean.valueOf(want);
            mod.save(draft, supports(version) ? setting : null, want && had ? mod.jar(original) : null);
        }
        return install;
    }

    /** Only the draft changes. Publish it after every download and validation succeeds. */
    public static String install(MinecraftProfile draft, boolean controller, Set<PerformanceMod> selected,
                                 HandheldPack.Progress progress) throws IOException {
        String original = base(draft);
        String version = AsyncMinecraftDownloader.normalizeVersionId(draft.lastVersionId);
        Matcher fabric = FABRIC.matcher(version);
        String game = fabric.matches() ? fabric.group(2) : version;
        if (!game.matches(GAME)) throw new IOException("Select a Minecraft release or Fabric version");
        Set<String> requested = new LinkedHashSet<>();
        boolean culling = selected.contains(PerformanceMod.ENTITY_CULLING);
        if (culling) requested.add(API);
        if (controller) requested.addAll(Arrays.asList(API, YACL, CONTROL, MENU));
        // The bundled monitor uses Fabric's intermediary names on obfuscated releases.
        // It needs a loader there, but no third-party mod or download of its own.
        boolean monitor = selected.contains(PerformanceMod.CHUNK_MONITOR);
        if (monitor && !game.matches("1\\.(20|21)(\\.[0-9]+)?|26\\.[1-4](\\.[0-9]+)?"))
            throw new IOException("Chunk HUD: unsupported Minecraft " + game);
        for (PerformanceMod mod : selected) if (mod != PerformanceMod.CHUNK_MONITOR) requested.add(mod.id);
        Map<String, FabricRequirements> installed = FABRIC.matcher(original).matches()
                ? present(new File(Tools.getGameDirPath(draft), "mods"), requested)
                : new LinkedHashMap<>();
        // A local Fabric API takes precedence over previously managed copies.
        if (installed.containsKey(API)) draft.performanceJars.remove(API);
        if (draft.shaderSupport) {
            // Use a private pair even for a Fabric instance with its own Sodium jar.
            installed.remove(SODIUM);
            installed.remove(IRIS);
        }
        // Keep working components pinned when adding a mod to an existing profile.
        List<String> files = new ArrayList<>();
        if (controller && draft.controllerJars != null && !installed.containsKey(CONTROL)) {
            for (String name : draft.controllerJars) {
                boolean hadApi = installed.containsKey(API);
                if (reuse(installed, name, "Controlify")) files.add(name);
                if (culling && !hadApi && installed.containsKey(API)) draft.performanceJars.put(API, name);
            }
        }
        // Entity Culling and Controlify share Fabric API. Keep its pin when either is switched off.
        String api = draft.performanceJars.get(API);
        if (culling && !installed.containsKey(API) && cached(api)) {
            reuse(installed, api, "Fabric API");
            if (!installed.containsKey(API)) throw new IOException("Invalid Fabric API artifact");
            if (controller) files.add(api);
        }
        for (PerformanceMod mod : selected) {
            if (draft.shaderSupport && mod == PerformanceMod.SODIUM) continue;
            String pinned = mod.jar(draft);
            if (installed.containsKey(mod.id)) pinned = null;
            if (pinned != null) {
                reuse(installed, pinned, mod.label);
                if (!installed.containsKey(mod.id)) throw new IOException("Wrong artifact for " + mod.label);
            }
            mod.save(draft, true, pinned);
        }

        Set<String> missing = new LinkedHashSet<>();
        if (culling && !installed.containsKey(API)) missing.add(API);
        if (controller && !installed.containsKey(CONTROL)) missing.addAll(Arrays.asList(API, YACL, CONTROL, MENU));
        if (draft.shaderSupport) {
            if (fabric.matches() && cached(draft.irisJar) && cached(draft.shaderSodiumJar)) {
                reuse(installed, draft.irisJar, "Iris");
                reuse(installed, draft.shaderSodiumJar, "Sodium");
                if (!installed.containsKey(IRIS) || !installed.containsKey(SODIUM))
                    throw new IOException("Invalid shader dependencies");
            } else {
                missing.add(IRIS);
                missing.add(SODIUM);
            }
        }
        for (PerformanceMod mod : selected)
            if (mod != PerformanceMod.CHUNK_MONITOR && !installed.containsKey(mod.id)) missing.add(mod.id);
        StringBuilder result = new StringBuilder();
        String effective = version;
        if (!missing.isEmpty() || (monitor && !fabric.matches())) {
            progress.update(0, "Fabric");
            HandheldPack pack = HandheldCatalog.load(false, missing).forProfile(game, missing);
            pack.installLoader();
            effective = pack.versionId;
            Map<Release, File> downloads = pack.resolve(missing, installed, progress);
            for (Map.Entry<Release, File> entry : downloads.entrySet()) {
                Release release = entry.getKey();
                String file = entry.getValue().getName();
                PerformanceMod mod = PerformanceMod.find(release.id);
                if (culling && API.equals(release.id)) draft.performanceJars.put(API, file);
                if (IRIS.equals(release.id)) draft.irisJar = file;
                else if (draft.shaderSupport && mod == PerformanceMod.SODIUM) draft.shaderSodiumJar = file;
                else if (mod != null) mod.save(draft, true, file);
                else files.add(file);
                if (release.beta) result.append(release.description()).append(' ');
            }
        }
        if (draft.shaderSupport) {
            ShaderPack.selected(draft).install(draft, game, progress);
            if (selected.contains(PerformanceMod.SODIUM) && draft.sodiumJar == null
                    && !hasLocalJar(draft, "sodium(?:[-+_].*)?")) {
                PerformanceMod.SODIUM.save(draft, true, draft.shaderSodiumJar);
            }
        }
        draft.modBaseVersion = original;
        draft.lastVersionId = effective;
        draft.controllerJars = controller ? files.toArray(new String[0]) : null;
        draft.controllerSupport = controller;
        return result.toString().trim();
    }

    private static boolean cached(String name) {
        return name != null && name.matches("[a-f0-9]{128}[.]jar") && new File(storage(), name).isFile();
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
        if (profile.modBaseVersion == null || FABRIC.matcher(profile.modBaseVersion).matches()) return false;
        if (profile.shaderSupport || Boolean.TRUE.equals(profile.controllerSupport)) return true;
        for (PerformanceMod mod : PerformanceMod.values()) if (Boolean.TRUE.equals(mod.setting(profile))) return true;
        return false;
    }

    public static void addArguments(MinecraftProfile profile, List<String> args) throws IOException {
        boolean monitor = Boolean.TRUE.equals(PerformanceMod.CHUNK_MONITOR.setting(profile));
        if (profile.incrementalBackups || monitor) {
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
                    if (monitor) net.kdt.pojavlaunch.prefs.ChunkOverlay.configure(args);
                    args.add("-javaagent:" + agent + (profile.incrementalBackups ? "=" + game : ""));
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
            for (PerformanceMod mod : PerformanceMod.values()) {
                if (profile.shaderSupport && mod == PerformanceMod.SODIUM) continue;
                if (mod != PerformanceMod.CHUNK_MONITOR && Boolean.FALSE.equals(mod.setting(profile))) disabled.add(mod.id);
            }
            if (!disabled.isEmpty()) args.add("-Dfabric.debug.disableModIds=" + String.join(",", disabled));
        }
        List<String> paths = new ArrayList<>();
        if (Boolean.TRUE.equals(profile.controllerSupport) && profile.controllerJars != null) {
            for (String name : profile.controllerJars) {
                File jar = new File(artifactPath(name, "Controlify"));
                if (Controlify26.applies(fabric.group(2))) jar = Controlify26.forLaunch(jar);
                paths.add(ControlifyMerchantFix.forLaunch(fabric.group(2), jar).getAbsolutePath());
            }
        }
        String api = profile.performanceJars == null ? null : profile.performanceJars.get(API);
        if (api != null && Boolean.TRUE.equals(PerformanceMod.ENTITY_CULLING.setting(profile))) {
            String path = artifactPath(api, "Fabric API");
            if (!paths.contains(path)) paths.add(path);
        }
        for (PerformanceMod mod : PerformanceMod.values()) {
            if (profile.shaderSupport && mod == PerformanceMod.SODIUM) continue;
            if (Boolean.TRUE.equals(mod.setting(profile)) && mod.jar(profile) != null)
                paths.add(artifactPath(mod.jar(profile), mod.label));
        }
        boolean controlify26 = Controlify26.applies(fabric.group(2)) && controllerEnabled(profile);
        if (controlify26) Controlify26.configureSdl(args);
        if (profile.shaderSupport) {
            paths.add(artifactPath(profile.shaderSodiumJar, "Sodium"));
            paths.add(artifactPath(profile.irisJar, "Iris"));
        }
        boolean preset = controlify26 && HandheldPack.isHandheld(profile);
        if (!isolated(profile) && (profile.shaderSupport || preset))
            includeLocalMods(profile, preset, args, paths);
        if (profile.shaderSupport) ShaderPack.selected(profile).activate(profile);
        if (!paths.isEmpty()) args.add("-Dfabric.addMods=" + String.join(File.pathSeparator, paths));
    }

    // If a local mod must be replaced, pass the other jars to Fabric explicitly.
    // Never move or delete files owned by an instance or another launcher.
    private static void includeLocalMods(MinecraftProfile profile, boolean preset,
                                         List<String> args, List<String> paths) throws IOException {
        File dir = new File(Tools.getGameDirPath(profile), "mods");
        File[] jars = dir.listFiles(f -> f.isFile() && !f.isHidden() && f.getName().endsWith(".jar"));
        if (jars == null) return;
        List<String> local = new ArrayList<>();
        boolean changed = false;
        for (File jar : jars) {
            if (profile.shaderSupport) {
                FabricRequirements meta;
                try { meta = FabricRequirements.read(jar); }
                catch (IOException ignored) { meta = null; }
                if (meta != null && (SODIUM.equals(meta.id) || IRIS.equals(meta.id))) {
                    changed = true;
                    continue;
                }
            }
            File file = preset ? Controlify26.presetJar(jar) : jar;
            changed |= !file.equals(jar);
            local.add(file.getAbsolutePath());
        }
        if (!changed) return;
        for (String path : local) {
            if (path.indexOf(File.pathSeparatorChar) >= 0)
                throw new IOException("Invalid Fabric mod path: " + path);
        }
        args.add("-Dfabric.modsFolder=" + new File(storage(), "empty").getAbsolutePath());
        paths.addAll(local);
    }

    private static String artifactPath(String name, String mod) throws IOException {
        if (name == null || !name.matches("[a-f0-9]{128}\\.jar")) throw new IOException("Invalid " + mod + " artifact");
        File file = new File(storage(), name);
        if (!file.isFile()) throw new IOException("Missing " + name + ". Re-enable " + mod + ".");
        return file.getAbsolutePath();
    }
}
