"""Run with Python 3.10+ and JDK 21 to add supported games and verify every handheld preset.

Existing games keep their pins so a repair never mixes different releases in an instance.
Only metadata goes into the APK. The build itself does not need network access to Modrinth.
"""
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
from concurrent.futures import ThreadPoolExecutor
from urllib.request import Request, urlopen

HERE = Path(__file__).resolve().parent
OUTPUT = HERE.parents[1] / "app_pojavlauncher/src/main/res/raw/handheld_versions.json"
LOADER = "0.20.1"
LOADER_HASH = ("3a9ac4c7ff484c0cd962d54f685dd5384f4120b5acb9c377b92d20c08242ad04"
               "80a1fa7ddfa7d2a1ba2b4c2d297465e954a900bee8ace57caadc55a17a5657e0")
META = "https://meta.fabricmc.net/v2/versions/"
CDN = "https://cdn.modrinth.com/data/"
PROJECTS = {"fabric-api": "Fabric API", "yacl": "YACL", "sodium": "Sodium",
            "controlify": "Controlify", "mOgUt4GM": "Mod Menu"}
# These releases avoid transitive Fabric API and YACL conflicts on older patch versions.
# Only these explicit pins may select a beta. The picker labels those combinations.
OVERRIDES = {
    "1.20": {"controlify": "MSWp1Dsg"},
    "1.20.3": {"controlify": "1sbnpZZs"},
    "1.20.5": {"controlify": "fyZT7z6k", "yacl": "rsM9VY0D"},
    "1.21": {"controlify": "QiCZiPOr", "yacl": "wUxT9toF"},
    "1.21.2": {"controlify": "F88oMi03", "yacl": "TQN6aweQ"},
    "1.21.5": {"sodium": "DA250htH"},
}


def get(url):
    req = Request(url, headers={"User-Agent": "slightc/Amethyst-Android handheld catalog (GitHub)"})
    with urlopen(req, timeout=45) as response:
        return response.read()


def releases(project):
    url = f"https://api.modrinth.com/v2/project/{project}/version?loaders=%5B%22fabric%22%5D"
    items = json.loads(get(url))
    return sorted((v for v in items if "fabric" in v["loaders"] and v["status"] == "listed"),
                  key=lambda v: v["date_published"], reverse=True)


def match(game, projects, locked):
    chosen = []
    for key, items in projects.items():
        if key == "mOgUt4GM" and not any(dep["project_id"] == key and dep["dependency_type"] == "required"
                                        for mod in chosen for dep in mod["dependencies"]):
            continue
        pin = OVERRIDES.get(game, {}).get(key)
        entry = next((v for v in items if game in v["game_versions"] and
                      (v["id"] in locked if locked else
                       v["id"] == pin if pin else v["version_type"] == "release")), None)
        if entry is None:
            if locked or pin:
                raise ValueError(f"Missing pinned {key} for {game}")
            return []
        chosen.append(entry)
    ids = {v["project_id"]: v["id"] for v in chosen}
    for mod in chosen:
        for dep in mod["dependencies"]:
            if dep["dependency_type"] == "required":
                actual = ids.get(dep["project_id"])
                if not actual or dep["version_id"] not in (None, actual):
                    raise ValueError(f"Unresolved {game} dependency: {dep}")
    return chosen


def describe(release, name):
    file = next(f for f in release["files"] if f["primary"])
    path = file["url"].removeprefix(CDN)
    prefix = release["project_id"] + "/versions/" + release["id"] + "/"
    if not path.startswith(prefix) or not re.fullmatch(r"[A-Za-z0-9_.+%-]+\.jar", path[len(prefix):]):
        raise ValueError(path)
    version = re.sub(r"^mc[0-9.]+-", "", release["version_number"]).split("+")[0].removesuffix("-fabric")
    if release["version_type"] != "release" and "beta" not in version.lower():
        version += " Beta"
    return dict(name=name, version=version, path=path, sha512=file["hashes"]["sha512"])


def download(target, url, expected):
    data = get(url)
    if hashlib.sha512(data).hexdigest() != expected:
        raise ValueError(f"SHA-512 mismatch for {target}")
    target.write_bytes(data)


def verify(root, games, mods, pool):
    libs = root / "libs"
    libs.mkdir()
    loader = libs / f"fabric-loader-{LOADER}.jar"
    download(loader, f"https://maven.fabricmc.net/net/fabricmc/fabric-loader/{LOADER}/{loader.name}", LOADER_HASH)
    profile = json.loads(get(META + f"loader/1.21.1/{LOADER}/profile/json"))
    for lib in profile["libraries"]:
        group, artifact, version = lib["name"].split(":")
        if group not in ("org.ow2.asm", "net.fabricmc") or artifact in ("intermediary", "fabric-loader"):
            continue
        name = f"{artifact}-{version}.jar"
        url = f"https://maven.fabricmc.net/{group.replace('.', '/')}/{artifact}/{version}/{name}"
        download(libs / name, url, lib["sha512"])
    cp = str(root) + os.pathsep + str(libs / "*")
    subprocess.run(["javac", "-proc:none", "-cp", cp, "-d", root, HERE / "VerifyPack.java"], check=True)

    def fetch(key):
        mod = mods[key]
        download(root / (key + ".jar"), CDN + mod["path"], mod["sha512"])

    list(pool.map(fetch, mods))
    for game, keys in games.items():
        folder = root / game / "mods"
        folder.mkdir(parents=True)
        for jar in [loader] + [root / (key + ".jar") for key in keys]:
            shutil.copyfile(jar, folder / jar.name)
        number = tuple(map(int, game.split(".")))
        java = "25" if number >= (26,) else "21" if number >= (1, 20, 5) else "17"
        subprocess.run(["java", "-cp", cp, "VerifyPack", folder.parent, game, java]
                       + (["modmenu"] if len(keys) == 5 else []), check=True)


def main():
    old = json.loads(OUTPUT.read_text()) if OUTPUT.exists() else {"games": {}, "mods": {}}
    with ThreadPoolExecutor(6) as pool, tempfile.TemporaryDirectory() as tmp:
        projects = dict(zip(PROJECTS, pool.map(releases, PROJECTS)))
        games, mods = {}, {}
        for item in json.loads(get(META + "game")):
            game = item["version"]
            if not item["stable"] or not re.fullmatch(r"\d+(?:\.\d+){1,2}", game):
                continue
            chosen = match(game, projects, old["games"].get(game))
            if not chosen:
                continue
            games[game] = [v["id"] for v in chosen]
            for release, name in zip(chosen, PROJECTS.values()):
                mods[release["id"]] = describe(release, name)
        if not old["games"].items() <= games.items() or not old["mods"].items() <= mods.items():
            raise ValueError("Existing pins changed. Review before migrating user instances.")
        if "1.21.1" not in games:
            raise ValueError("Missing default preset")
        verify(Path(tmp), games, mods, pool)
    OUTPUT.parent.mkdir(exist_ok=True)
    OUTPUT.write_text(json.dumps(dict(loader=LOADER, games=games, mods=mods), indent=2) + "\n")


if __name__ == "__main__":
    main()
