import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.FabricLoaderImpl;
import net.fabricmc.loader.impl.discovery.ArgumentModCandidateFinder;
import net.fabricmc.loader.impl.discovery.ClasspathModCandidateFinder;
import net.fabricmc.loader.impl.discovery.DirectoryModCandidateFinder;
import net.fabricmc.loader.impl.discovery.ModCandidateImpl;
import net.fabricmc.loader.impl.discovery.ModDiscoverer;
import net.fabricmc.loader.impl.discovery.ModResolver;
import net.fabricmc.loader.impl.game.GameProvider;
import net.fabricmc.loader.impl.launch.knot.Knot;
import net.fabricmc.loader.impl.metadata.BuiltinModMetadata;
import net.fabricmc.loader.impl.metadata.DependencyOverrides;
import net.fabricmc.loader.impl.metadata.VersionOverrides;

import net.fabricmc.loader.impl.util.Arguments;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Check declared dependencies, including nested jars, without launching Minecraft or executing mods.
 * Run with Fabric Loader and its libraries on the classpath. Arguments are the instance directory,
 * Minecraft version, Java major version and an optional fourth argument to require Mod Menu.
 * Pass the profile's fabric.* JVM properties, plus -DnoSodium=true for controller-only installs
 * or -DsodiumOnly=true to verify standalone Sodium without controller dependencies.
 * For a custom profile, -DperformanceMods=lithium,ferritecore selects the exact expected
 * set of performance mods. Combine with -DsodiumOnly=true for a profile without Controlify.
 * Use -DcontrolifyVersion=4.1.0+mc26.1.2 to check the exact SDL-compatible release.
 * Use -DirisVersion=... -DsodiumVersion=... to check an exact shader pair, or -DnoIris=true.
 * Use -Doff=true to verify that Controlify is disabled in an existing handheld profile.
 */
public class VerifyPack {
    public static void main(String[] args) throws Exception {
        Path instance = Path.of(args[0]).toAbsolutePath();
        // Fabric reads this property when constructing the built-in Java dependency.
        System.setProperty("java.specification.version", args[2]);
        new Knot(EnvType.CLIENT);
        var loader = FabricLoaderImpl.INSTANCE;
        var game = new GameProvider.BuiltinMod(List.of(instance),
                new BuiltinModMetadata.Builder("minecraft", args[1]).build());
        loader.setGameProvider((GameProvider) Proxy.newProxyInstance(VerifyPack.class.getClassLoader(),
                new Class<?>[]{GameProvider.class}, (proxy, method, params) -> switch (method.getName()) {
                    case "getLaunchDirectory" -> instance;
                    case "getArguments" -> new Arguments();
                    case "getBuiltinMods" -> List.of(game);
                    default -> throw new UnsupportedOperationException(method.getName());
                }));

        var discoverer = new ModDiscoverer(new VersionOverrides(), new DependencyOverrides(instance.resolve("config")));
        Path mods = Path.of(System.getProperty("fabric.modsFolder", instance.resolve("mods").toString()));
        discoverer.addCandidateFinder(new ClasspathModCandidateFinder());
        discoverer.addCandidateFinder(new DirectoryModCandidateFinder(mods, false));
        discoverer.addCandidateFinder(new ArgumentModCandidateFinder(false));
        var disabled = new HashMap<String, Set<ModCandidateImpl>>();
        var all = discoverer.discoverMods(loader, disabled);
        var resolved = ModResolver.resolve(all, EnvType.CLIENT, disabled);
        var required = new HashSet<>(List.of("java", "minecraft", "fabricloader", "sodium",
                "controlify", "fabric-api", "yet_another_config_lib_v3"));
        if (args.length > 3) required.add("modmenu");
        var excluded = new HashSet<String>();
        if (Boolean.getBoolean("noSodium")) excluded.add("sodium");
        if (Boolean.getBoolean("off")) excluded.add("controlify");
        if (Boolean.getBoolean("sodiumOnly")) {
            excluded.addAll(List.of("controlify", "fabric-api", "yet_another_config_lib_v3", "modmenu"));
        }
        String performance = System.getProperty("performanceMods");
        if (performance != null) {
            var supported = Set.of("sodium", "lithium", "ferritecore", "immediatelyfast", "entityculling", "c2me", "scalablelux");
            var expected = performance.isEmpty() ? Set.<String>of() : Set.of(performance.split(","));
            if (!supported.containsAll(expected)) throw new IllegalArgumentException(performance);
            excluded.addAll(supported);
            excluded.removeAll(expected);
            required.addAll(expected);
            if (expected.contains("entityculling")) excluded.remove("fabric-api");
        }
        required.removeAll(excluded);
        var versions = new HashMap<String, String>();
        for (String id : List.of("controlify", "iris", "sodium", "entityculling", "c2me", "scalablelux")) {
            String expected = System.getProperty(id + "Version");
            if (expected != null) {
                versions.put(id, expected);
                required.add(id);
            }
        }
        if (Boolean.getBoolean("noIris")) excluded.add("iris");
        for (var mod : resolved) {
            String expected = versions.get(mod.getId());
            if (expected != null && !expected.equals(mod.getVersion().getFriendlyString()))
                throw new IllegalStateException("Expected " + mod.getId() + " " + expected + ", got " + mod.getVersion());
            if (excluded.contains(mod.getId())) throw new IllegalStateException("Unexpected " + mod.getId());
            required.remove(mod.getId());
        }
        if (!required.isEmpty()) throw new IllegalStateException("Missing " + required);
        System.out.println("Verified " + args[1] + " (" + resolved.size() + " components)");
    }
}


