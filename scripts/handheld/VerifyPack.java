import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.FabricLoaderImpl;
import net.fabricmc.loader.impl.discovery.DirectoryModCandidateFinder;
import net.fabricmc.loader.impl.discovery.ModCandidateImpl;
import net.fabricmc.loader.impl.discovery.ModDiscoverer;
import net.fabricmc.loader.impl.discovery.ModResolver;
import net.fabricmc.loader.impl.game.GameProvider;
import net.fabricmc.loader.impl.launch.knot.Knot;
import net.fabricmc.loader.impl.metadata.BuiltinModMetadata;
import net.fabricmc.loader.impl.metadata.DependencyOverrides;
import net.fabricmc.loader.impl.metadata.VersionOverrides;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Check declared dependencies, including nested jars, without launching Minecraft or executing mods. */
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
                    case "getBuiltinMods" -> List.of(game);
                    default -> throw new UnsupportedOperationException(method.getName());
                }));

        var discoverer = new ModDiscoverer(new VersionOverrides(), new DependencyOverrides(instance.resolve("config")));
        discoverer.addCandidateFinder(new DirectoryModCandidateFinder(instance.resolve("mods"), false));
        var disabled = new HashMap<String, Set<ModCandidateImpl>>();
        var all = discoverer.discoverMods(loader, disabled);
        var resolved = ModResolver.resolve(all, EnvType.CLIENT, disabled);
        var required = new HashSet<>(List.of("java", "minecraft", "fabricloader", "sodium",
                "controlify", "fabric-api", "yet_another_config_lib_v3"));
        if (args.length > 3) required.add("modmenu");
        for (var mod : resolved) required.remove(mod.getId());
        if (!required.isEmpty()) throw new IllegalStateException("Missing " + required);
        System.out.println("Verified " + args[1] + " (" + resolved.size() + " components)");
    }
}
