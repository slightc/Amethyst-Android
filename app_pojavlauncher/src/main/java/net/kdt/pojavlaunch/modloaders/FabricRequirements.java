package net.kdt.pojavlaunch.modloaders;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Preflight the direct requirements of the selected client mods. Fabric still resolves nested jars. */
final class FabricRequirements {
    final String id;
    final String version;
    private final JsonObject depends, breaks;

    private FabricRequirements(JsonObject json) {
        id = json.get("id").getAsString();
        version = json.get("version").getAsString();
        depends = json.getAsJsonObject("depends");
        breaks = json.getAsJsonObject("breaks");
    }

    static FabricRequirements read(File file) throws IOException {
        try (ZipFile zip = new ZipFile(file)) {
            ZipEntry entry = zip.getEntry("fabric.mod.json");
            if (entry == null) return null;
            if (entry.getSize() > 1024 * 1024) throw new IOException("Oversized fabric.mod.json");
            try (InputStreamReader reader = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
                return new FabricRequirements(JsonParser.parseReader(reader).getAsJsonObject());
            }
        } catch (RuntimeException e) {
            throw new IOException("Invalid Fabric metadata in " + file.getName(), e);
        }
    }

    String conflict(Map<String, String> available) {
        for (Map.Entry<String, String> entry : available.entrySet()) {
            String mod = entry.getKey();
            JsonElement rule = depends == null ? null : depends.get(mod);
            if (rule != null && !matches(entry.getValue(), rule, true)) {
                return id + " " + version + " requires " + mod + " " + rule + " (found " + entry.getValue() + ")";
            }
            // Sodium releases can blacklist Iris even when Iris accepts that Sodium series.
            JsonElement conflict = breaks == null ? null : breaks.get(mod);
            if (conflict != null && ((conflict.isJsonPrimitive() && "*".equals(conflict.getAsString()))
                    || (("iris".equals(mod) || "sodium".equals(mod)) && matches(entry.getValue(), conflict, false)))) {
                return id + " " + version + " conflicts with " + mod;
            }
        }
        return null;
    }

    private static boolean matches(String version, JsonElement rule, boolean unknown) {
        if (rule.isJsonArray()) {
            for (JsonElement alternative : rule.getAsJsonArray()) if (matches(version, alternative, unknown)) return true;
            return false;
        }
        for (String test : rule.getAsString().trim().split("\\s+")) {
            if (test.isEmpty() || test.equals("*")) continue;
            String wanted = test.replaceFirst("^[~^<>=]+", "").split("\\+", 2)[0];
            String actual = version.split("\\+", 2)[0];
            String[] left = actual.split("[-.]", -1);
            String[] right = wanted.split("[-.]", -1);
            int cmp = 0;
            for (int i = 0; i < Math.max(left.length, right.length); i++) {
                if (i < right.length && ("x".equalsIgnoreCase(right[i]) || "*".equals(right[i]))) break;
                String a = i < left.length ? left[i] : "0";
                String b = i < right.length ? right[i] : "0";
                try {
                    cmp = Integer.compare(Integer.parseInt(a), Integer.parseInt(b));
                } catch (NumberFormatException e) {
                    // A bare trailing '-' sorts before a release. Leave other prerelease syntax to Fabric.
                    if (!b.isEmpty()) return unknown;
                    cmp = 1;
                }
                if (cmp != 0) break;
            }
            if (test.startsWith("~") || test.startsWith("^")) {
                if (cmp < 0 || !left[0].equals(right[0])) return false;
                if (test.startsWith("~") && right.length > 1 && (left.length < 2 || !left[1].equals(right[1]))) return false;
            } else if (test.startsWith(">=") ? cmp < 0 : test.startsWith("<=") ? cmp > 0 :
                    test.startsWith(">") ? cmp <= 0 : test.startsWith("<") ? cmp >= 0 : cmp != 0) return false;
        }
        return true;
    }
}
