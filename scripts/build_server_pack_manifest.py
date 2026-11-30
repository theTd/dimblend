#!/usr/bin/env python3
"""Lock TrainTripWorld jars and check required NeoForge server dependencies."""

import argparse
from collections import defaultdict
from dataclasses import dataclass, field
import hashlib
import io
import json
from pathlib import Path
import re
import shutil
import sys
from zipfile import BadZipFile, ZipFile

try:
    import tomllib
except ModuleNotFoundError:  # Python 3.10
    tomllib = None


ROOT = Path(__file__).resolve().parents[1]
DEFAULT_MANIFEST = ROOT / "docs/traintripworld-server-manifest.json"
LOCAL_MODS = Path("E:/misc/TrainTripWorld/mods")
PLATFORM = {"minecraft": "1.21.1", "neoforge": "21.1.249"}
OWN_MODULES = {
    "dimblend": "dimblend",
    "dimblend_asyncsave": "dimblend-asyncsave",
    "dimblend_blocks": "dimblend-blocks",
    "dimblend_carwash": "dimblend-carwash",
    "dimblend_craft": "dimblend-craft",
    "dimblend_dragonchase": "dimblend-dragonchase",
    "dimblend_experience": "dimblend-experience",
    "dimblend_radio": "dimblend-radio",
    "dimblend_spyglass": "dimblend-spyglass",
}
CLIENT_ONLY = {
    "ambimod": "Metadata explicitly describes a client-side ambient soundscape.",
    "appleskin": "HUD and tooltip overlay; declared dependencies are CLIENT.",
    "biomnotifier": "Biome notification overlay; declared dependencies are CLIENT.",
    "cfwinfo": "Metadata describes the fuel and water HUD.",
    "createdynlight": "Client dynamic lighting for Create; both builds are excluded.",
    "createjeicompat": "JEI/EMI display integration; only client mixins.",
    "echo_compass_hud": "Echo Compass HUD overlay.",
    "entityculling": "Client visibility culling; both builds are excluded.",
    "extremesoundmuffler": "Metadata explicitly describes standalone client-side sound control.",
    "healthbarbeam": "Metadata describes a replacement heart HUD.",
    "highlighter": "Inventory item highlighting; only client mixins.",
    "loot_journal": "Client pickup notifications; IGNORE_SERVER_VERSION. Fragmentum is separate.",
    "notely": "Metadata explicitly describes a client-side notepad.",
    "nowheel": "Client mouse-wheel control; both builds declare CLIENT dependencies.",
    "obscure_tooltips": "Client tooltip rendering; both SHA-identical builds are excluded.",
    "particular": "Client visual effects; optional renderer integrations.",
    "ponderforkc": "Client-only Ponder scenes for Kaleidoscope Cookery; entrypoint is @OnlyIn(Dist.CLIENT).",
    "sable_xaero_bridge": "Client map overlay; CLIENT dependencies and IGNORE_SERVER_VERSION.",
    "sodium": "Client renderer, including the implementation embedded in this shell.",
    "sodiumdynamiclights": "Client dynamic light renderer backed by Sodium.",
    "tacz_kill_feed": "HUD kill feed; declared dependencies are CLIENT.",
    "visual_keybinder": "Client keybinding UI; CLIENT dependencies and IGNORE_ALL_VERSION.",
}
DEFERRED = {
    "jade": "Jade may supply additional tooltip data from the server.",
    "jei": "Verify server-side JEI behavior with actual clients.",
    "jeresources": "Verify JEI resource displays with actual clients.",
    "sablejade": "Check Jade integration against the retained Sable build.",
}
IRON_CHESTS = "ironchest-1.21-neoforge-16.0.7.jar"
JIJ = "META-INF/jarjar/metadata.json"


@dataclass
class Archive:
    name: str
    mods: dict[str, str] = field(default_factory=dict)
    required: list[tuple[str, str, str]] = field(default_factory=list)
    nested: list["Archive"] = field(default_factory=list)

    def archives(self):
        yield self
        for child in self.nested:
            yield from child.archives()


def metadata_toml(source):
    if tomllib is not None:
        return tomllib.loads(source)

    # Only read the mod IDs, versions and dependency fields on Python 3.10.
    result = {"mods": [], "dependencies": {}}
    fields = {"modId", "version", "mandatory", "type", "side", "versionRange"}
    current = None
    multiline = None
    inline_mods = False
    scalar_value = r'''"(?:[^"\\]|\\.)*"|'[^']*'|true|false'''
    for raw in source.splitlines():
        line = raw.strip()
        if multiline:
            if multiline in line:
                multiline = None
            continue
        if not line or line.startswith("#"):
            continue
        if re.fullmatch(r"mods\s*=\s*\[\s*(?:#.*)?", line):
            inline_mods = True
            continue
        if inline_mods:
            if re.fullmatch(r"\]\s*(?:#.*)?", line):
                inline_mods = False
                continue
            inline = re.fullmatch(r"\{(.*)\}\s*,?\s*(?:#.*)?", line)
            if not inline:
                raise ValueError(f"unsupported inline mod table on Python 3.10: {line}")
            row = {}
            for key, value in re.findall(rf"(\w+)\s*=\s*({scalar_value})", inline[1]):
                if key in fields:
                    row[key] = value[1:-1] if value.startswith("'") else json.loads(value)
            result["mods"].append(row)
            continue
        table = re.fullmatch(
            r"""\[\[(mods|dependencies\.(?:[\w-]+|"[^"]+"|'[^']+'))\]\]\s*(?:#.*)?""",
            line,
        )
        if table:
            name = table[1]
            rows = result["mods"] if name == "mods" else result["dependencies"].setdefault(
                name.partition(".")[2].strip("\"'"), []
            )
            current = {}
            rows.append(current)
        elif line.startswith("["):
            if line.startswith(("[[mods", "[[dependencies", "[dependencies.")):
                raise ValueError(f"unsupported metadata table on Python 3.10: {line}")
            current = None
        else:
            key, sep, value = line.partition("=")
            value = value.strip()
            delimiter = value[:3]
            if delimiter in ('"""', "'''") and delimiter not in value[3:]:
                multiline = delimiter
            if sep and current is not None and key.strip() in fields:
                scalar = re.fullmatch(rf"({scalar_value})\s*(?:#.*)?", value)
                if not scalar:
                    raise ValueError(f"unsupported metadata value on Python 3.10: {line}")
                token = scalar[1]
                current[key.strip()] = token[1:-1] if token.startswith("'") else json.loads(token)
    if inline_mods or multiline:
        raise ValueError("unterminated metadata table or string")
    return result


def inspect_archive(handle, name):
    archive = Archive(name)
    try:
        with ZipFile(handle) as jar:
            names = set(jar.namelist())
            metadata = next((path for path in (
                "META-INF/neoforge.mods.toml", "META-INF/mods.toml"
            ) if path in names), None)
            if metadata:
                data = metadata_toml(jar.read(metadata).decode("utf-8-sig"))
                for mod in data.get("mods", []):
                    mod_id = mod["modId"]
                    if mod_id in archive.mods:
                        raise ValueError(f"duplicate mod ID within a jar: {mod_id}")
                    archive.mods[mod_id] = mod.get("version", "")
                for owner in archive.mods:
                    for dep in data.get("dependencies", {}).get(owner, []):
                        kind = dep.get("type", "required" if dep.get("mandatory", True) else "optional")
                        if kind.lower() == "required" and dep.get("side", "BOTH").upper() != "CLIENT":
                            archive.required.append((owner, dep["modId"], dep.get("versionRange", "")))
            if JIJ in names:
                for entry in json.loads(jar.read(JIJ))["jars"]:
                    child = entry["path"]
                    archive.nested.append(inspect_archive(io.BytesIO(jar.read(child)), f"{name}!/{child}"))
    except (BadZipFile, KeyError, TypeError, ValueError) as exc:
        raise ValueError(f"{name}: {exc}") from exc
    return archive


def inspect_jar(path):
    return inspect_archive(path, path.name)


def sha256(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def duplicates(archives):
    providers = defaultdict(list)
    for archive in archives:
        for mod_id in archive.mods:
            providers[mod_id].append(archive.name)
    return {mod_id: jars for mod_id, jars in sorted(providers.items()) if len(jars) > 1}


def validate_closure(roots):
    # Traverse every retained container, including nested JarJar containers. ID
    # availability is static. FML still selects embedded versions at boot.
    all_archives = [archive for root in roots for archive in root.archives()]
    provided = set(PLATFORM)
    for archive in all_archives:
        provided.update(archive.mods)
    missing = []
    edges = 0
    for archive in all_archives:
        for owner, dependency, version in archive.required:
            edges += 1
            if dependency not in provided:
                missing.append({
                    "jar": archive.name, "mod_id": owner,
                    "requires": dependency, "version_range": version,
                })
    return {
        "top_level_jars": len(roots),
        "nested_jars": len(all_archives) - len(roots),
        "provider_ids_including_platform": len(provided),
        "required_server_edges": edges,
        "missing_required_dependencies": missing,
        "duplicate_top_level_mod_ids": duplicates(roots),
    }


def jar_paths(source):
    if not source.is_dir():
        raise ValueError(f"Mods directory does not exist: {source}")
    paths = sorted((p for p in source.iterdir() if p.is_file() and p.suffix.lower() == ".jar"),
                   key=lambda p: p.name.casefold())
    if not paths:
        raise ValueError(f"No JARs in {source}")
    return paths


def build_manifest(source):
    include = []
    exclude = []
    deferred = []
    own = {}
    retained = []
    source_archives = []
    for path in jar_paths(source):
        archive = inspect_jar(path)
        source_archives.append(archive)
        mod_ids = sorted({mod_id for item in archive.archives() for mod_id in item.mods})
        record = {"file": path.name, "sha256": sha256(path), "mod_ids": mod_ids}
        top_level = set(archive.mods)
        if top_level and top_level <= CLIENT_ONLY.keys():
            reason = " ".join(CLIENT_ONLY[mod_id] for mod_id in sorted(top_level))
            exclude.append({**record, "reason": reason})
        elif top_level & OWN_MODULES.keys():
            (mod_id,) = top_level
            if mod_id in own:
                raise ValueError(f"Duplicate DimBlend input for {mod_id}")
            own[mod_id] = {"mod_id": mod_id, "module": OWN_MODULES[mod_id], "sample": record}
            retained.append(archive)
        elif path.name == IRON_CHESTS:
            if ("ironchest", "minecraft", "[1.21,1.21.1)") not in archive.required:
                raise ValueError(f"Recheck the documented Iron Chests constraint in {path.name}")
            deferred.append({**record, "stage": True, "reason": "T2-2. FML accepts the 1.21 compatibility alias. Verify runtime loading and registry persistence."})
            retained.append(archive)
        elif top_level & DEFERRED.keys():
            reason = " ".join(DEFERRED[mod_id] for mod_id in sorted(top_level & DEFERRED.keys()))
            deferred.append({**record, "stage": False, "reason": reason})
        else:
            include.append(record)
            retained.append(archive)
    if set(own) != set(OWN_MODULES):
        raise ValueError(f"Missing DimBlend samples: {sorted(OWN_MODULES.keys() - own.keys())}")
    closure = validate_closure(retained)
    blockers = []
    if closure["missing_required_dependencies"]:
        blockers.append("Required server-side provider IDs are missing; see closure.")
    if closure["duplicate_top_level_mod_ids"]:
        blockers.append("Retained inputs have duplicate top-level mod IDs; see closure.")
    return {
        "schema_version": 1,
        "platform": PLATFORM,
        "source_top_level_jars": len(source_archives),
        "include_server": include,
        "exclude_client_only": exclude,
        "needs_verification": deferred,
        "own_dimblend_mods": [own[mod_id] for mod_id in OWN_MODULES],
        "source_duplicate_top_level_mod_ids": duplicates(source_archives),
        "blockers": blockers,
        "warnings": [
            {
                "file": IRON_CHESTS,
                "mod_id": "ironchest",
                "dependency": {"mod_id": "minecraft", "side": "BOTH", "version_range": "[1.21,1.21.1)"},
                "status": "loader_range_accepted_runtime_unverified",
                "reason": "FML 4.0.44 VersionSupportMatrix supplies Minecraft 1.21 as a compatibility alias on 1.21.1. Both physical sides use ModSorter. Verify the actual boot and registry before using an existing world.",
            },
        ] if any(row["file"] == IRON_CHESTS for row in deferred) else [],
        "closure": closure,
    }


def read_manifest(path):
    manifest = json.loads(path.read_text(encoding="utf-8"))
    if manifest["schema_version"] != 1 or manifest["platform"] != PLATFORM:
        raise ValueError("Expected a version 1 manifest for Minecraft 1.21.1 / NeoForge 21.1.249")
    if manifest["blockers"]:
        raise ValueError("Manifest has unresolved blockers: " + "; ".join(manifest["blockers"]))
    return manifest


def locked_jars(manifest, source):
    entries = manifest["include_server"] + [
        row for row in manifest["needs_verification"] if row["stage"]
    ]
    paths = []
    for entry in entries:
        name = entry["file"]
        if Path(name).name != name or any(c in name for c in "/\\:") or not name.lower().endswith(".jar"):
            raise ValueError(f"Expected a top-level JAR filename: {name}")
        path = source / name
        if sha256(path) != entry["sha256"]:
            raise ValueError(f"SHA-256 mismatch: {path}")
        paths.append(path)
    return paths


def built_jars(build_root, manifest):
    entries = {row["mod_id"]: row["module"] for row in manifest["own_dimblend_mods"]}
    if entries != OWN_MODULES or len(manifest["own_dimblend_mods"]) != len(OWN_MODULES):
        raise ValueError("Manifest must name all nine DimBlend modules")
    paths = []
    for mod_id, module in entries.items():
        candidates = [
            path for path in jar_paths(build_root / module / "build/libs")
            if not path.stem.endswith(("-sources", "-javadoc", "-dev", "-plain", "-tests"))
            and mod_id in inspect_jar(path).mods
        ]
        if len(candidates) != 1:
            raise ValueError(f"Expected one built {mod_id} JAR, found {candidates} in {module}/build/libs")
        paths.extend(candidates)
    return paths


def stage_jars(paths, destination):
    paths = list(paths)
    names = [path.name.casefold() for path in paths]
    if len(set(names)) != len(names):
        raise ValueError("Staging inputs have duplicate JAR filenames")
    archives = [inspect_jar(path) for path in paths]
    client_jars = [
        archive.name for root in archives for archive in root.archives()
        if archive.mods.keys() & CLIENT_ONLY.keys()
    ]
    if client_jars:
        raise ValueError(f"Client-only mods in server inputs: {client_jars}")
    closure = validate_closure(archives)
    if closure["missing_required_dependencies"] or closure["duplicate_top_level_mod_ids"]:
        raise ValueError("Staged server dependency closure is invalid: " + json.dumps(closure, ensure_ascii=False))
    destination.mkdir()
    for path in paths:
        shutil.copy2(path, destination / path.name)
    return closure


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source-mods-dir", type=Path, default=LOCAL_MODS)
    parser.add_argument("--manifest", type=Path, default=DEFAULT_MANIFEST)
    parser.add_argument("--build-root", type=Path, default=ROOT)
    action = parser.add_mutually_exclusive_group(required=True)
    action.add_argument("--check", action="store_true", help="Compare the locked snapshot and check closure")
    action.add_argument("--write", action="store_true", help="Generate the manifest from the source JARs")
    action.add_argument("--stage-dir", type=Path, help="Copy locked inputs and built DimBlend JARs into a new directory")
    args = parser.parse_args()
    try:
        source = args.source_mods_dir.resolve()
        if args.write and args.manifest.resolve().is_relative_to(source):
            raise ValueError("Write the manifest outside the source mods directory")
        if args.stage_dir:
            if args.stage_dir.resolve().is_relative_to(source):
                raise ValueError("Staging directory must be outside the source mods directory")
            manifest = read_manifest(args.manifest)
            paths = locked_jars(manifest, source) + built_jars(args.build_root, manifest)
            print(json.dumps(stage_jars(paths, args.stage_dir), ensure_ascii=True, indent=2))
            return 0

        manifest = build_manifest(source)
        summary = {
            "source_top_level_jars": manifest["source_top_level_jars"],
            "include_server": len(manifest["include_server"]),
            "exclude_client_only": len(manifest["exclude_client_only"]),
            "needs_verification": len(manifest["needs_verification"]),
            "own_dimblend_mods": len(manifest["own_dimblend_mods"]),
            "source_duplicate_top_level_mod_ids": list(manifest["source_duplicate_top_level_mod_ids"]),
            **manifest["closure"],
            "blockers": manifest["blockers"],
        }
        print(json.dumps(summary, ensure_ascii=True, indent=2))
        if args.write:
            args.manifest.write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        elif json.loads(args.manifest.read_text(encoding="utf-8")) != manifest:
            raise ValueError(f"Source JAR snapshot or manifest policy has changed: {args.manifest}")
        return int(bool(manifest["blockers"]))
    except (OSError, ValueError, KeyError, TypeError) as exc:
        print(f"Manifest error: {exc}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
