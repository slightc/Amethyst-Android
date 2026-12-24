package net.kdt.pojavlaunch.modloaders;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.kdt.pojavlaunch.Tools;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** One consistent snapshot. Do not replace a working cache with a partial API response. */
public final class HandheldCatalog {
    static final String API = "fabric-api", YACL = "yet_another_config_lib_v3",
            IRIS = "iris", SODIUM = "sodium", CONTROL = "controlify", MENU = "modmenu";
    // Append new projects to keep the bit positions in existing cache filenames stable.
    static final String[] ORDER = {API, YACL, SODIUM, CONTROL, MENU, "lithium", "ferritecore", "immediatelyfast", IRIS, "entityculling", "c2me", "scalablelux"};
    private static final String[] PROJECTS = {"P7dR8mSH", "1eAoo2KR", "AANobbMI", "DOUdJVEm", "mOgUt4GM", "gvQqBUqZ", "uXXizFIs", "5ZwdcRci", "YL57xq9U", "NNAgCjsB", "VSNURh3q", "Ps1zyz6x"};
    private static final String[] SLUGS = {"fabric-api", "yacl", "sodium", "controlify", "mOgUt4GM", "lithium", "ferrite-core", "immediatelyfast", IRIS, "entityculling", "c2me-fabric", "scalablelux"};
    private static final String[] LABELS = {"Fabric API", "YACL", "Sodium", "Controlify", "Mod Menu", "Lithium", "FerriteCore", "ImmediatelyFast", "Iris", "Entity Culling", "C2ME", "ScalableLux"};
    private static final String META = "https://meta.fabricmc.net/v2/versions/";
    private static final String MODRINTH = "https://api.modrinth.com/v2/project/";
    static final String CDN = "https://cdn.modrinth.com/data/";
    static final String GAME = "[0-9]+\\.[0-9]+(?:\\.[0-9]+)?";
    private static final long TTL = TimeUnit.HOURS.toMillis(6);
    private final Map<String, HandheldPack> games = new LinkedHashMap<>();
    public final boolean stale;

    static final Set<String> PRESET = Collections.unmodifiableSet(
            new LinkedHashSet<>(Arrays.asList(API, YACL, SODIUM, CONTROL, MENU)));

    public List<HandheldPack> presets() {
        List<HandheldPack> result = new ArrayList<>();
        for (HandheldPack pack : games.values()) if (pack.available(PRESET)) result.add(pack);
        return result;
    }

    HandheldPack forProfile(String game, Set<String> requested) throws IOException {
        HandheldPack pack = games.get(game);
        if (pack == null) throw new IOException("No Fabric release for Minecraft " + game);
        for (String id : requested) {
            if (!MENU.equals(id) && !pack.available(Collections.singleton(id))) {
                throw new IOException("No compatible " + LABELS[Arrays.asList(ORDER).indexOf(id)]
                        + " for Minecraft " + game);
            }
        }
        return pack;
    }

    static final class Release {
        final String id, label, key, filename, url, sha512, version, published;
        final boolean beta, single, alpha;
        final Map<String, String> required = new LinkedHashMap<>();

        Release(int i, JsonObject item) throws IOException {
            id = ORDER[i];
            label = LABELS[i];
            key = item.get("id").getAsString();
            published = item.get("date_published").getAsString();
            alpha = "alpha".equals(item.get("version_type").getAsString());
            beta = alpha || "beta".equals(item.get("version_type").getAsString());
            single = item.getAsJsonArray("game_versions").size() == 1;
            String rawVersion = item.get("version_number").getAsString();
            version = id.equals("c2me") ? rawVersion : item.get("version_number").getAsString().replaceFirst("^mc[0-9.]+-", "")
                    .split("\\+", 2)[0].replaceFirst("-fabric$", "");
            JsonObject file = item.getAsJsonObject("file");
            url = file.get("url").getAsString();
            sha512 = file.getAsJsonObject("hashes").get("sha512").getAsString();
            String prefix = CDN + PROJECTS[i] + "/versions/" + key + "/";
            if (!key.matches("[a-zA-Z0-9]+") || !sha512.matches("[a-f0-9]{128}") || !url.startsWith(prefix)
                    || !url.substring(prefix.length()).matches("(?:[a-zA-Z0-9_+.=-]|%2[Bb])+\\.jar")) {
                throw new IOException("Invalid Modrinth file for " + label);
            }
            filename = url.substring(prefix.length()).replace("%2B", "+").replace("%2b", "+");
            for (JsonElement element : item.getAsJsonArray("dependencies")) {
                JsonObject dep = element.getAsJsonObject();
                if (!"required".equals(dep.get("dependency_type").getAsString())) continue;
                if (dep.get("project_id").isJsonNull()) throw new IOException("Unknown dependency");
                int index = java.util.Arrays.asList(PROJECTS).indexOf(dep.get("project_id").getAsString());
                if (index < 0) throw new IOException("Unsupported required project");
                required.put(ORDER[index], dep.get("version_id").isJsonNull() ? null : dep.get("version_id").getAsString());
            }
        }

        String description() {
            if (alpha) return label + " " + version + " (Alpha)";
            return label + " " + version + (beta && !version.contains("beta") ? " Beta" : "");
        }
    }

    private HandheldCatalog(JsonObject data, boolean stale, Set<String> requested) throws IOException {
        this.stale = stale;
        String loader = data.get("loader").getAsString();
        if (!loader.matches("[0-9]+\\.[0-9]+\\.[0-9]+")) throw new IOException("Invalid Fabric Loader");
        for (JsonElement v : data.getAsJsonArray("games")) {
            String game = v.getAsString();
            if (game.matches(GAME)) games.put(game, new HandheldPack(game, loader));
        }
        for (int i = 0; i < ORDER.length; i++) {
            if (!requested.contains(ORDER[i])) continue;
            for (JsonElement element : data.getAsJsonArray(ORDER[i])) {
                JsonObject item = element.getAsJsonObject();
                Release mod;
                try {
                    mod = new Release(i, item);
                } catch (IOException | RuntimeException ignored) {
                    // One malformed or unsupported release should not hide unrelated game versions.
                    continue;
                }
                for (JsonElement version : item.getAsJsonArray("game_versions")) {
                    HandheldPack pack = games.get(version.getAsString());
                    if (pack != null) pack.add(mod);
                }
            }
        }
        for (HandheldPack pack : games.values()) pack.sort();
        for (HandheldPack pack : games.values()) if (pack.available(requested)) return;
        throw new IOException("No compatible Fabric releases for " + requested);
    }

    private static JsonArray request(String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(10000);
        connection.setReadTimeout(20000);
        connection.setRequestProperty("User-Agent", "slightc/Amethyst-Android (github.com/slightc/Amethyst-Android)");
        try (InputStreamReader reader = new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonArray();
        } finally {
            connection.disconnect();
        }
    }

    private static JsonObject fetch(Set<String> requested) throws IOException {
        JsonObject data = new JsonObject();
        JsonArray games = new JsonArray();
        for (JsonElement v : request(META + "game")) {
            JsonObject game = v.getAsJsonObject();
            if (game.get("stable").getAsBoolean()) games.add(game.get("version"));
        }
        data.add("games", games);
        for (JsonElement v : request(META + "loader")) {
            JsonObject loader = v.getAsJsonObject();
            if (loader.get("stable").getAsBoolean()) {
                data.add("loader", loader.get("version"));
                break;
            }
        }
        for (int i = 0; i < ORDER.length; i++) {
            if (!requested.contains(ORDER[i])) continue;
            JsonArray releases = new JsonArray();
            String url = MODRINTH + SLUGS[i] + "/version?loaders=%5B%22fabric%22%5D";
            for (JsonElement element : request(url)) {
                JsonObject item = element.getAsJsonObject();
                String type = item.get("version_type").getAsString();
                if (!("release".equals(type) || "beta".equals(type)
                        || ("c2me".equals(ORDER[i]) && "alpha".equals(type)))
                        || !PROJECTS[i].equals(item.get("project_id").getAsString())
                        || !"listed".equals(item.get("status").getAsString())
                        || !item.getAsJsonArray("loaders").contains(new com.google.gson.JsonPrimitive("fabric"))) continue;
                for (JsonElement entry : item.getAsJsonArray("files")) {
                    JsonObject file = entry.getAsJsonObject();
                    if (!file.get("primary").getAsBoolean()) continue;
                    JsonObject release = new JsonObject();
                    for (String key : new String[]{"id", "version_number", "game_versions", "version_type",
                            "date_published", "dependencies"}) release.add(key, item.get(key));
                    release.add("file", file);
                    releases.add(release);
                    break;
                }
            }
            if (releases.size() == 0) throw new IOException("Empty response for " + LABELS[i]);
            data.add(ORDER[i], releases);
        }
        return data;
    }

    /** Call only on a worker. The on-disk cache is populated solely from the upstream services. */
    public static HandheldCatalog load(boolean refresh) throws IOException {
        return load(refresh, PRESET);
    }

    // Fetch only requested projects. Keep the two existing offline caches usable.
    static synchronized HandheldCatalog load(boolean refresh, Set<String> requested) throws IOException {
        int mask = 0;
        for (int i = 0; i < ORDER.length; i++) if (requested.contains(ORDER[i])) mask |= 1 << i;
        String filename = requested.equals(PRESET) ? "handheld-online-v1.json"
                : requested.equals(Collections.singleton(SODIUM)) ? "sodium-online-v1.json"
                : "profile-mods-v1-" + mask + ".json";
        File cache = new File(Tools.DIR_CACHE, filename);
        HandheldCatalog cached = null;
        if (cache.isFile()) {
            try (InputStreamReader reader = new InputStreamReader(new FileInputStream(cache), StandardCharsets.UTF_8)) {
                boolean expired = refresh || System.currentTimeMillis() - cache.lastModified() >= TTL;
                cached = new HandheldCatalog(JsonParser.parseReader(reader).getAsJsonObject(), expired, requested);
                if (!expired) return cached;
            } catch (IOException | RuntimeException ignored) {
                // An interrupted or obsolete cache can be rebuilt from the API.
            }
        }
        try {
            JsonObject data = fetch(requested);
            HandheldCatalog catalog = new HandheldCatalog(data, false, requested);
            File temp = new File(cache.getPath() + ".tmp");
            try {
                try (OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(temp), StandardCharsets.UTF_8)) {
                    writer.write(data.toString());
                }
                if (!temp.renameTo(cache)) temp.delete();
            } catch (IOException ignored) {
                temp.delete();
            }
            return catalog;
        } catch (IOException | RuntimeException failure) {
            if (cached != null) return cached;
            throw new IOException("Fabric Meta / Modrinth: " + failure.getMessage(), failure);
        }
    }
}
