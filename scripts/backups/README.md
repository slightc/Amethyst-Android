# Incremental world backups

The switch in the profile editor is off by default. It affects creation only.
Profiles with the same game directory share their saves and backup history.
Long-press the launcher's game folder button and choose **+ Snapshot** with
the world closed. This works without Fabric, a running game or a region parser.
A compatible Java Edition **Make Backup** operation also goes through this
store. Unsupported method layouts retain the game's own ZIP behavior.
There is no automatic snapshot on exit, on upgrade of the launcher or before
overwriting a world.

The first snapshot reads the current save, independent of old ZIP files. After
the last snapshot of that world is deleted, the next one starts from scratch.
The manager lists both formats even when the switch is off.
All captures are labeled Snapshot.
Added includes the manifest and new packs written at creation. This number
stays fixed after other snapshots are deleted. The header counts all ZIPs
and each snapshot file once. Details also show the current total for this
world's snapshots, excluding ZIPs. Totals are file lengths, excluding
filesystem allocation overhead.

The delete preview reads surviving manifests and ZIP directories on demand.
It estimates the net reduction after rewriting partially shared packs, using
current compressed sizes. Compression differences or concurrent changes can
affect the result. Deletion checks references again under the lock.

Drop an individual snapshot using the manager, never by removing
a pack in a file browser. When moving backups between devices, include the
entire hidden directory under backups, or keep a standalone ZIP.

## Storage

Each world folder has its own pool under
`backups/.amethyst-snapshots-v1/<SHA-256 of folder name>/`.
Each manifest contains the complete directory listing, file sizes, and SHA-256
block IDs in order. Empty files and directories are included. The active
session lock is excluded. SHA-256 checksums detect accidental corruption,
they do not authenticate imported content. A snapshot is published last by
renaming its temporary manifest. Packs contain up to 512 blocks of 32 KiB in
ZIP containers. This is a Java 8 format shared between the Android app and
HotSpot, unrelated to PrimeBackup's on-disk format.

Every creation reads the save in full to detect in-place changes. It avoids
rewriting existing blocks. An unchanged world still costs one manifest.
Deletion walks surviving manifests and copies live blocks from mixed packs
before retiring old packs. Allow temporary free space for this step. A crash
can leave unreferenced packs that are removed on the next successful sweep.
The zero-byte coordination file outside the pools is intentionally stable.
Restoring verifies content in a staging directory before using the existing
world replacement and rollback flow. Keep a separate copy of important saves
while testing. A damaged shared pack can affect multiple snapshots.

## Verification

Run `sh scripts/backups/test.sh` for the disposable ZIP and snapshot tests.
Build `:snapshot_agent:jar` and pass its output as the first argument to
also run the agent under JVM verification.

The transformer looks for a ZIP stream, file tree walk, size calculation,
world directory access and a supported method prologue. The modern path keeps
the original lock check. The older path uses the already-resolved save path.
The fallback remains in the method. Other loaders and mods may change these
patterns. The launcher entry remains available in that case. The agent uses
a private ASM class loader so it need not replace the game's ASM version.

The launcher adds the agent JAR to the existing bootstrap search path before
starting the JVM. Avoid both runtime instrumentation path appends and the
agent manifest's Boot-Class-Path on Android JRE 17.0.19. Both enter the
native path conversion routine that crashed in libinstrument.so on ARM64.
Look for `Snapshot agent ready` at startup and `Incremental backups enabled`
when the game loads a compatible storage class. If the bridge is unavailable
at startup, the agent leaves the game classes alone.
