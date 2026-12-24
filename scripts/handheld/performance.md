# Performance mod profiles

Under Performance mods, select any combination of Sodium, Lithium, FerriteCore,
ImmediatelyFast, Entity Culling, C2ME, ScalableLux and Chunk HUD. Save to resolve Fabric builds for the selected Minecraft
release. Each profile has its own selections. The existing Sodium preference and
pinned filename remain valid. Fresh profiles do not opt into additional mods.
The existing handheld preset still requests Sodium and Controlify.

Only enabled components missing from the profile are resolved. Modrinth's
listed game versions and Fabric loader tag determine eligibility. A filename
can mention a different patch. For instance, ImmediatelyFast 1.5.6+1.20.4
also lists 1.20.1. Saving validates the project and download URL, SHA-512,
Fabric mod ID and direct version constraints. Fabric performs the final
dependency resolution at launch.

## Single-player flight

C2ME and Chunk HUD default to off. C2ME uses the Fabric project VSNURh3q.
Release builds take priority over beta builds. For versions where C2ME
only publishes alphas, the installer labels the selected alpha explicitly.
Back up the world before trying a new world generation mod.

ScalableLux is an independent, opt-in lighting optimization. The installer
selects a listed Fabric release or beta from project Ps1zyz6x for the selected
Minecraft version. It does not enable C2ME, change shader settings or select
an alpha. For 26.1.2 the tested release is 0.2.0. For 1.20.1 there is no
compatible build. Leave it off on that version. To measure its effect,
keep C2ME and Chunk HUD enabled and toggle only ScalableLux between runs.

Chunk HUD uses the bundled JVM agent independently of incremental backups.
The profile uses Fabric Loader even with just the monitor enabled, so the
agent can match intermediary names on 1.20/1.21 and named classes on 26.x.
Missing measurements display a dash. The top-right panel updates each second.

| Field | Measurement |
| --- | --- |
| GEN/s | Completed biome decoration calls across dimensions, a proxy for new terrain. |
| LOAD/s | Non-null client chunk packet applications, including replacements. |
| Q peak | Largest sampled pending render task count over five 200 ms samples. Sodium takes precedence over vanilla. |
| MSPT | Mean time inside completed MinecraftServer ticks, excluding inter-tick sleep. Turns amber above 50 ms. |

The queue counts render tasks, which can include sorting and multiple sections
of one chunk. The two rates count different stages and need not agree.
For an A/B flight, keep the HUD on and change only C2ME. Restore the same
snapshot before each flight so both runs encounter the same ungenerated terrain.
Use a repeat pass to measure previously generated areas.

Run `scripts/handheld/verify-chunks.sh /absolute/path/to/snapshot-agent.jar`
to exercise the agent without Minecraft. Use VerifyPack with
`-DsodiumOnly=true -DperformanceMods=c2me` to check a C2ME-only mod set.

## Other settings

Entity Culling is opt-in. It skips rendering occluded entities and block
entities. It shares Fabric API with Controlify, including when one of the
two switches is turned off. A local Fabric API takes precedence.

MakeUp Natural retains the Natural 90 lighting, clouds and TAA settings.
Minecraft controls the frame limit. The launcher keeps your selected resolution.
On the first successful MakeUp launch, verified legacy archives are moved to
`.amethyst-legacy-shaders` in the game directory. Natural settings are copied
only if no new settings exist. A Village-only installation needs one download
of the original 9.6b ZIP. Other shader packs are untouched.

The quick settings slider previews
a manual change. Confirm to save or cancel to restore the previous value.
Compare the same view in a loaded village at the same scale, with only
Entity Culling toggled. Check entities as they emerge from behind walls.

## Validation

With Fabric Loader 0.20.1, exercise each subset of the five switches on
1.19.2, 1.20.1, 1.21.1 and 26.1.2. Save, reload the serialized profile, and compare
the selected IDs to the resolved mods. Disabling all managed mods should
restore the base version. Existing Fabric profiles should retain their
original loader when all switches are off. Check the same operations with
Controlify enabled, including adding mods to a previously pinned profile.

Pass the generated fabric.addMods, fabric.modsFolder and fabric.debug.disableModIds
properties to VerifyPack on the loader classpath. For example, to assert that
only Lithium and FerriteCore are selected on a profile without a controller,
use the following command with the generated arguments in the indicated array.

```bash
java -cp "$loader_classpath" "${profile_jvm_args[@]}" \
  -DsodiumOnly=true -DperformanceMods=lithium,ferritecore VerifyPack "$instance" 1.20.1 17
```

## Client measurements

Minecraft 1.20.1 demo, Fabric Loader 0.20.1, Java 21 on Linux x86-64.
Each run restored the same pre-generated demo save and options and launched
a new client. The player remained at spawn. The window used 640 × 360,
fast graphics, 6 chunks of render distance, 5 chunks of simulation distance
and no VSync. Rendering used Mesa llvmpipe with four software threads and
a headless GLFW window. All runs used Sodium 0.5.13. Optional mods were
Lithium 0.11.4, FerriteCore 6.0.1 and ImmediatelyFast 1.5.6.

After 15 seconds in the world, request GC, wait 200 ms and sample used Java
heap. Record the next roughly 20 seconds of client frame intervals and the
integrated server's tick durations. Heap excludes native and graphics memory.
Each row is one run in chronological order. Build and verification tasks
shared the host for some runs, including the second run with all mods.
Small differences in timing are inconclusive. This stationary scene does
not measure fast exploration or a busy HUD. Android GPU performance and
battery usage require separate device tests.

| Additions to Sodium | FPS | Frame p95 (ms) | Tick median (ms) | Tick p95 (ms) | Used heap (MiB) |
| --- | ---: | ---: | ---: | ---: | ---: |
| None | 48.22 | 29.43 | 6.879 | 11.245 | 324 |
| All three | 45.35 | 31.31 | 6.174 | 9.292 | 253 |
| Lithium | 45.23 | 30.38 | 5.984 | 8.987 | 303 |
| FerriteCore | 46.74 | 27.82 | 7.273 | 12.966 | 256 |
| ImmediatelyFast | 44.24 | 32.23 | 7.368 | 11.015 | 330 |
| All three | 38.21 | 42.44 | 7.138 | 14.796 | 251 |
| None | 43.46 | 34.98 | 7.891 | 14.027 | 324 |
| Lithium + FerriteCore | 43.45 | 32.36 | 6.295 | 10.766 | 252 |
| All three | 43.22 | 30.52 | 6.399 | 13.068 | 253 |
