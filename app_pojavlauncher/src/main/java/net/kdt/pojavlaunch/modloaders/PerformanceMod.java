package net.kdt.pojavlaunch.modloaders;

import net.kdt.pojavlaunch.value.launcherprofiles.MinecraftProfile;

/** Stable Fabric IDs. Sodium retains its existing profile keys for older launchers. */
public enum PerformanceMod {
    SODIUM("sodium", "Sodium"),
    LITHIUM("lithium", "Lithium"),
    FERRITE_CORE("ferritecore", "FerriteCore"),
    IMMEDIATELY_FAST("immediatelyfast", "ImmediatelyFast"),
    ENTITY_CULLING("entityculling", "Entity Culling"),
    C2ME("c2me", "C2ME"),
    SCALABLE_LUX("scalablelux", "ScalableLux"),
    CHUNK_MONITOR("amethyst_chunk_monitor", "Chunk HUD");

    public final String id, label;

    PerformanceMod(String id, String label) {
        this.id = id;
        this.label = label;
    }

    static PerformanceMod find(String id) {
        for (PerformanceMod mod : values()) if (mod.id.equals(id)) return mod;
        return null;
    }

    Boolean setting(MinecraftProfile profile) {
        if (this == SODIUM) return profile.sodiumSupport;
        return profile.performanceMods == null ? null : profile.performanceMods.get(id);
    }

    String jar(MinecraftProfile profile) {
        if (this == SODIUM) return profile.sodiumJar;
        return profile.performanceJars == null ? null : profile.performanceJars.get(id);
    }

    void save(MinecraftProfile profile, Boolean enabled, String file) {
        if (this == SODIUM) {
            profile.sodiumSupport = enabled;
            profile.sodiumJar = file;
            return;
        }
        if (enabled == null) profile.performanceMods.remove(id);
        else profile.performanceMods.put(id, enabled);
        if (file == null) profile.performanceJars.remove(id);
        else profile.performanceJars.put(id, file);
    }
}
