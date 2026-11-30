#!/usr/bin/env python3
"""Boot an isolated NeoForge 21.1.249 physical dedicated server and check its console."""

import argparse
from collections import defaultdict
import json
import math
import os
from pathlib import Path, PurePosixPath
import re
import shlex
import shutil
import subprocess
import sys
import tempfile
import time
from zipfile import BadZipFile, ZipFile

from build_server_pack_manifest import (
    DEFAULT_MANIFEST,
    LOCAL_MODS,
    PLATFORM,
    ROOT,
    built_jars,
    inspect_jar,
    jar_paths,
    locked_jars,
    read_manifest,
    sha256,
    stage_jars,
)


NEO = PLATFORM["neoforge"]
MC = PLATFORM["minecraft"]
FML = "4.0.44"
NEOFORM = "20240808.144430"
BOOTSTRAP = "cpw.mods.bootstraplauncher.BootstrapLauncher"
INSTALL_ARGS = Path(f"libraries/net/neoforged/neoforge/{NEO}")
WORKTREE_MODDEV = ROOT / "dimblend/build/moddev"
LOCAL_MODDEV = Path("E:/misc/dimblend/build/moddev")
VERSION_ARGS = {
    "--fml.neoForgeVersion": NEO,
    "--fml.fmlVersion": FML,
    "--fml.mcVersion": MC,
    "--fml.neoFormVersion": NEOFORM,
}
FATAL = re.compile(
    r"NoClassDefFoundError|ClassNotFoundException|VerifyError|LinkageError|"
    r"NoSuch(?:Method|Field)Error|AbstractMethodError|IncompatibleClassChangeError|"
    r"ExceptionInInitializerError|UnsatisfiedLinkError|BootstrapMethodError|"
    r"ClassCircularityError|ClassFormatError|UnsupportedClassVersionError|"
    r"InvalidDist|Attempted to load class net[./]minecraft[./]client|"
    r"MixinApplyError|InvalidMixinException|InvalidInjectionException|"
    r"InjectionError|IllegalClassLoadError|MixinTransformerError|"
    r"ModLoadingException|Minecraft has crashed!|(?:Failed to|Cannot) register payload|"
    r"DuplicateModsFound|duplicate.*(?:mod[ _-]?(?:id|file|s)|payload)|"
    r"Mod .+ is present in multiple files|"
    r"(?:mod[ _-]?ids?|payload).*\bduplicate\b|"
    r"Missing or unsupported mandatory dependenc|"
    r"Failed to start the minecraft server|Encountered an unexpected exception|"
    r"Failed to execute reload|Reload failed; keeping old data|"
    r"Unable to save the game|Unknown dimension ['\"]?dimblend:rotating",
    re.IGNORECASE,
)
BENIGN_OPTIONAL_MIXIN_WARN = re.compile(
    r"\[[^\]]+/WARN\]\s+\[mixin/\]:\s+Error loading class:.*\(java\.lang\.ClassNotFoundException:",
)
START = re.compile(r"\bStarting minecraft server version 1\.21\.1\s*$")
DONE = re.compile(r'\bDone \([0-9.]+s\)! For help, type "help"')
LIST = re.compile(r"There are \d+ of a max of \d+ players online:")


def server_args(tokens, target):
    main = tokens.index(BOOTSTRAP)
    flags = tokens[main + 1:]
    if len(flags) % 2 and flags[-1] in ("nogui", "--nogui"):
        flags = flags[:-1]
    if len(flags) % 2:
        raise ValueError("Unexpected server program arguments")
    parsed = dict(zip(flags[::2], flags[1::2]))
    if parsed.get("--launchTarget") != target or any(
        parsed.get(flag) != version for flag, version in VERSION_ARGS.items()
    ):
        raise ValueError(f"Expected the {target} launch target for NeoForge {NEO} / Minecraft {MC}")
    args = ["--launchTarget", target]
    for flag, version in VERSION_ARGS.items():
        args.extend((flag, version))
    return tokens[:main], [BOOTSTRAP, *args, "nogui"]


def library_args(vm_args, separator, resolve):
    """Translate the installer's module and legacy paths to local absolute paths."""
    rewritten = []
    legacy = []
    module_path = []
    iterator = iter(vm_args)
    for option in iterator:
        if option in ("-p", "--module-path"):
            module_path = [resolve(path) for path in next(iterator, "").split(separator)]
            rewritten.extend(("-p", os.pathsep.join(path.as_posix() for path in module_path)))
        elif option.startswith("-DlegacyClassPath="):
            legacy = [resolve(path) for path in option.partition("=")[2].split(separator)]
        elif not option.startswith(("-DlibraryDirectory=", "-DignoreList=")):
            rewritten.append(option)
    if not legacy or not module_path:
        raise ValueError("Expected module path and legacy classpath from NeoForge server arguments")
    return rewritten, legacy, module_path


def installer_library(path, library_dir, gradle_cache):
    relative = PurePosixPath(path).relative_to("libraries")
    candidate = library_dir / relative
    if candidate.is_file():
        return candidate
    *group, artifact, version, filename = relative.parts
    cache_dir = gradle_cache.joinpath(".".join(group), artifact, version)
    matches = sorted(cache_dir.glob(f"*/{filename}"))
    if matches:
        return matches[0]
    raise ValueError(f"Missing cached server library {relative} in {library_dir} or {cache_dir}")


def dev_runtime(args):
    if not args.installer.is_file():
        raise ValueError(f"NeoForge installer recipe is missing: {args.installer}; pass --installer")
    with ZipFile(args.installer) as installer:
        tokens = shlex.split(installer.read("data/unix_args.txt").decode("utf-8"), comments=True)
    vm_args, program = server_args(tokens, "forgeserver")
    resolve = lambda path: installer_library(path, args.libraries_dir, args.gradle_cache)
    vm_args, legacy, modules = library_args(vm_args, ":", resolve)

    artifacts = args.moddev_dir / "artifacts"
    patched = artifacts / f"neoforge-{NEO}.jar"
    resources = artifacts / f"neoforge-{NEO}-client-extra-aka-minecraft-resources.jar"
    if not patched.is_file() or not resources.is_file():
        raise ValueError(f"Missing ModDev game artifacts in {artifacts}; prepare :dimblend:prepareServerRun")
    generated = args.moddev_dir / "serverRunProgramArgs.txt"
    if generated.is_file():
        _, program = server_args(
            shlex.split(generated.read_text(encoding="utf-8"), comments=True), "forgeserverdev"
        )
    else:
        program[2] = "forgeserverdev"

    # The merged game and resource JARs are visible to the parent classloader
    # for NeoForgeDevProvider. Bootstrap must not add them to its plugin layer.
    ignored = [path.name for path in [*modules, patched, resources]]
    vm_args.extend(("-cp", os.pathsep.join(path.as_posix() for path in (patched, resources))))
    return vm_args, legacy + [patched, resources], ignored, program


def production_runtime(installation):
    filename = "win_args.txt" if os.name == "nt" else "unix_args.txt"
    argfile = installation / INSTALL_ARGS / filename
    tokens = shlex.split(argfile.read_text(encoding="utf-8"), comments=True)
    vm_args, program = server_args(tokens, "forgeserver")
    vm_args, legacy, modules = library_args(vm_args, os.pathsep, lambda path: installation / path)
    server_version = f"{MC}-{NEOFORM}"
    data_dir = installation / "libraries/net/minecraft/server" / server_version
    required = [
        *modules, *legacy,
        data_dir / f"server-{server_version}-srg.jar",
        data_dir / f"server-{server_version}-extra.jar",
        argfile.parent / f"neoforge-{NEO}-server.jar",
        argfile.parent / f"neoforge-{NEO}-universal.jar",
    ]
    missing = sorted({str(path) for path in required if not path.is_file()})
    if missing:
        raise ValueError("Incomplete production server installation:\n" + "\n".join(missing))
    vm_args.append("-DlibraryDirectory=" + (installation / "libraries").as_posix())
    return vm_args, legacy, [path.name for path in modules], program


def write_argfile(run_dir, runtime, heap):
    vm_args, legacy, ignored, program = runtime
    legacy_file = run_dir / "legacy-classpath.txt"
    legacy_file.write_text("\n".join(path.as_posix() for path in legacy) + "\n", encoding="utf-8")
    tokens = [
        f"-Xmx{heap}",
        "-Djava.awt.headless=true",
        "-Dterminal.jline=false",
        "-Dterminal.ansi=false",
        "-Dfile.encoding=UTF-8",
        "-Duser.language=en",
        "-Duser.country=US",
        *vm_args,
        "-DignoreList=" + ",".join(ignored),
        "-DlegacyClassPath.file=" + legacy_file.name,
        *program,
    ]
    argfile = run_dir / "server.args"
    # Java launcher argument-file syntax, independent of the host shell.
    argfile.write_text("\n".join(json.dumps(token, ensure_ascii=False) for token in tokens) + "\n",
                       encoding="utf-8")
    return argfile


def dev_dependencies(manifest, source, paths):
    """Pull only the required closure of the built jars and any developer extras."""
    entries = defaultdict(list)
    for entry in manifest["include_server"]:
        for mod_id in entry["mod_ids"]:
            entries[mod_id].append(entry)

    pending = [inspect_jar(path) for path in paths]
    available = set(PLATFORM)
    requested = set()
    loaded = {}
    while pending:
        for root in pending:
            for archive in root.archives():
                available.update(archive.mods)
                requested.update(dep[1] for dep in archive.required)
        pending = []
        for mod_id in sorted(requested - available):
            if mod_id in available or mod_id not in entries:
                continue
            # Favor a direct provider over a JAR carrying an incidental embedded copy.
            candidates = [(row, inspect_jar(source / row["file"])) for row in entries[mod_id]]
            row, archive = next((pair for pair in candidates if mod_id in pair[1].mods), candidates[0])
            if archive.name not in loaded:
                path = source / archive.name
                if sha256(path) != row["sha256"]:
                    raise ValueError(f"SHA-256 mismatch: {path}")
                loaded[archive.name] = path
                pending.append(archive)
                available.update(mod_id for child in archive.archives() for mod_id in child.mods)
    return list(loaded.values())


def configure_world(run_dir, args):
    (run_dir / "eula.txt").write_text("eula=true\n", encoding="ascii")
    properties = {
        "online-mode": "false",
        "server-ip": "127.0.0.1",
        "server-port": args.port,
        "level-type": args.level_type,
        "level-name": "world",
        "level-seed": 1,
        "enable-rcon": "false",
        "enable-query": "false",
        "spawn-protection": 0,
        "max-tick-time": 120000,
    }
    (run_dir / "server.properties").write_text(
        "".join(f"{key}={value}\n" for key, value in properties.items()), encoding="ascii"
    )


def isolated_environment():
    env = os.environ.copy()
    for key in ("MOD_CLASSES", "CLASSPATH", "JDK_JAVA_OPTIONS", "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS"):
        env.pop(key, None)
    return env


def java21(explicit, env):
    name = "java.exe" if os.name == "nt" else "java"
    candidates = [explicit] if explicit else []
    if not explicit:
        if os.environ.get("JAVA_HOME"):
            candidates.append(Path(os.environ["JAVA_HOME"]) / "bin" / name)
        if os.name == "nt" and os.environ.get("ProgramFiles"):
            candidates.append(Path(os.environ["ProgramFiles"]) / "Java/jdk-21/bin" / name)
        if shutil.which(name):
            candidates.append(Path(shutil.which(name)))
    for path in candidates:
        java = path.resolve()
        if java.is_file():
            probe = subprocess.run([str(java), "-version"], capture_output=True, text=True,
                                   errors="replace", timeout=5, env=env)
            if probe.returncode == 0 and re.search(r'version "21(?:[.+"-])', probe.stderr + probe.stdout):
                return java
    raise ValueError("JDK 21 is required; pass --java /path/to/jdk-21/bin/java")


def dump_threads(java, pid, run_dir, console, env):
    dump_path = run_dir / "thread-dump.log"
    name = "jcmd.exe" if os.name == "nt" else "jcmd"
    jcmd = java.with_name(name)
    if not jcmd.is_file() and shutil.which(name):
        jcmd = Path(shutil.which(name))
    with dump_path.open("wb") as dump:
        try:
            result = subprocess.run([str(jcmd), str(pid), "Thread.print", "-l"],
                                    stdout=dump, stderr=subprocess.STDOUT, cwd=run_dir,
                                    env=env, timeout=5)
            if result.returncode == 0:
                return
        except (OSError, subprocess.TimeoutExpired) as exc:
            dump.write(f"jcmd failed: {exc}\n".encode("utf-8", errors="replace"))
    if os.name != "nt":
        import signal
        try:
            os.kill(pid, signal.SIGQUIT)  # HotSpot writes its fallback dump to the console.
            time.sleep(0.5)
        except ProcessLookupError:
            pass
    with dump_path.open("a", encoding="utf-8") as dump:
        dump.write(f"See console output at {console} for any JVM fallback dump.\n")


def issue_command(process, command, report):
    process.stdin.write((command + "\n").encode("ascii"))
    process.stdin.flush()
    report["commands"].append(command)


def run_server(java, run_dir, argfile, timeout, env, report):
    console = run_dir / "console.log"
    gates = report["gates"]
    with console.open("wb") as output, console.open("rb") as live:
        process = subprocess.Popen([str(java), "@" + argfile.name], cwd=run_dir, env=env,
                                   stdin=subprocess.PIPE, stdout=output, stderr=subprocess.STDOUT)
        deadline = time.monotonic() + timeout
        partial = b""
        saved_dimensions = False
        try:
            while True:
                if time.monotonic() >= deadline and process.poll() is None:
                    report["timed_out"] = True
                    dump_threads(java, process.pid, run_dir, console, env)
                    break
                chunk = live.read(65536)
                finished = process.poll() is not None
                lines = (partial + chunk).split(b"\n")
                partial = lines.pop()
                if finished and not chunk and partial:
                    lines.append(partial)
                for raw in lines:
                    line = raw.decode("utf-8", errors="replace").rstrip("\r")
                    if START.search(line):
                        gates["physical_dedicated_server"] = True
                    if finished or gates["stop_sent"]:
                        continue
                    if gates["physical_dedicated_server"] and not gates["boot_done"] and DONE.search(line):
                        gates["boot_done"] = True
                        issue_command(process, "reload", report)
                    elif gates["boot_done"] and not gates["reload_ack"] and "Reloading!" in line:
                        gates["reload_ack"] = True
                        # 1.21.1 drains the console FIFO on the server thread.
                        # reloadResources managed-blocks on that thread. The
                        # reply confirms it returned and rotating is loaded.
                        issue_command(process, "execute in dimblend:rotating run list", report)
                    elif gates["reload_ack"] and not gates["reload_completed"] and LIST.search(line):
                        gates["reload_completed"] = True
                        issue_command(process, "save-all flush", report)
                    elif gates["reload_completed"]:
                        saved_dimensions |= "All dimensions are saved" in line
                        if saved_dimensions and "Saved the game" in line:
                            gates["save_all_flush"] = True
                            issue_command(process, "stop", report)
                            gates["stop_sent"] = True
                if finished and not chunk:
                    break
                if not chunk:
                    time.sleep(0.1)
        except BrokenPipeError:
            report["error"] = "Server closed stdin before all console commands completed."
        finally:
            if process.poll() is None:
                process.kill()
            report["exit_code"] = process.wait(timeout=5)
            process.stdin.close()


def collect_log_failures(run_dir):
    failures = []
    seen = set()
    for log in (run_dir / "console.log", run_dir / "logs/latest.log"):
        if log.is_file():
            with log.open(encoding="utf-8", errors="replace") as stream:
                for number, line in enumerate(stream, 1):
                    if BENIGN_OPTIONAL_MIXIN_WARN.search(line):
                        continue
                    if FATAL.search(line) and line.strip() not in seen:
                        seen.add(line.strip())
                        failures.append({
                            "log": log.relative_to(run_dir).as_posix(), "line": number, "message": line.strip()
                        })
    return failures


def report_result(run_dir, report):
    result = "PASS" if report["passed"] else "FAIL"
    checks = ", ".join(f"`{name}` {'pass' if ok else 'fail'}" for name, ok in report["gates"].items())
    markdown = (
        f"## Dedicated server smoke — {result}\n\n"
        f"- `{report['mode']}` mode with target `{report['launch_target']}`\n"
        f"- JVM exit `{report['exit_code']}` · timeout `{report['timed_out']}` · "
        f"{len(report['fatal_log_matches'])} fatal log matches\n"
        f"- {checks}\n"
        f"- Artifacts in `{run_dir}`\n"
    )
    if report.get("error"):
        markdown += f"- {report['error']}\n"
    if report["fatal_log_matches"]:
        first = report["fatal_log_matches"][0]
        markdown += f"- First fatal match at `{first['log']}:{first['line']}` — {first['message']}\n"
    details = json.dumps(report, indent=2, ensure_ascii=True) + "\n"
    (run_dir / "report.json").write_text(details, encoding="utf-8")
    (run_dir / "report.md").write_text(markdown, encoding="utf-8")
    print(details, end="")
    print(markdown)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mode", required=True, choices=("dev", "staged-pack"))
    parser.add_argument("--manifest", type=Path, default=DEFAULT_MANIFEST)
    parser.add_argument("--source-mods-dir", type=Path)
    parser.add_argument("--extra-mods-dir", type=Path, action="append", default=[],
                        help="Additional server-safe JARs in dev mode, or the full dev dependency set without a source pack")
    parser.add_argument("--build-root", type=Path, default=ROOT)
    parser.add_argument("--server-install-dir", type=Path, help="Use a preinstalled production runtime in staged-pack mode")
    parser.add_argument("--moddev-dir", type=Path, help="Directory holding ModDevGradle artifacts and server arguments")
    parser.add_argument("--installer", type=Path, default=LOCAL_MODS.parent / f"neoforge-{NEO}-installer.jar",
                        help="Local installer JAR, read only for its pinned library recipe")
    parser.add_argument("--libraries-dir", type=Path, default=LOCAL_MODS.parent / "libraries")
    parser.add_argument("--gradle-cache", type=Path, default=Path(os.environ.get(
        "GRADLE_USER_HOME", Path.home() / ".gradle"
    )) / "caches/modules-2/files-2.1")
    parser.add_argument("--java", type=Path)
    parser.add_argument("--heap", default="8G")
    parser.add_argument("--timeout", type=float, default=240, help="Hard JVM deadline in seconds, plus bounded dump and kill")
    parser.add_argument("--port", type=int, default=0, help="Port on 127.0.0.1; 0 lets the OS choose")
    parser.add_argument("--level-type", default="minecraft:normal")
    args = parser.parse_args()
    if not (math.isfinite(args.timeout) and args.timeout > 0 and 0 <= args.port <= 65535):
        parser.error("Expected a positive finite timeout and a port in 0..65535.")
    if not re.fullmatch(r"[1-9][0-9]*[kKmMgG]?", args.heap) or not re.fullmatch(r"[a-z0-9_./:-]+", args.level_type):
        parser.error("Expected a Java heap size and a resource location for level-type.")
    if args.mode == "dev" and args.server_install_dir:
        parser.error("--server-install-dir is available in staged-pack mode.")
    if args.mode == "staged-pack" and args.extra_mods_dir:
        parser.error("--extra-mods-dir is available in dev mode.")
    args.moddev_dir = args.moddev_dir or next(
        (directory for directory in (args.build_root / "dimblend/build/moddev", LOCAL_MODDEV)
         if (directory / "artifacts" / f"neoforge-{NEO}.jar").is_file()),
        WORKTREE_MODDEV,
    )
    for name in ("moddev_dir", "installer", "libraries_dir", "gradle_cache"):
        setattr(args, name, getattr(args, name).resolve())

    output_root = ROOT / "build/dedicated-server-smoke"
    if not output_root.resolve().is_relative_to(ROOT):
        parser.error("The smoke output directory must remain inside the worktree.")
    output_root.mkdir(parents=True, exist_ok=True)
    run_dir = Path(tempfile.mkdtemp(prefix=f"{args.mode}-", dir=output_root))
    report = {
        "mode": args.mode,
        "launch_target": "forgeserver" if args.server_install_dir else "forgeserverdev",
        "run_dir": str(run_dir),
        "exit_code": None,
        "timed_out": False,
        "commands": [],
        "gates": dict.fromkeys((
            "physical_dedicated_server", "boot_done", "reload_ack", "reload_completed",
            "save_all_flush", "stop_sent", "clean_exit",
        ), False),
    }
    start = time.monotonic()
    try:
        env = isolated_environment()
        java = java21(args.java, env)
        runtime = (production_runtime(args.server_install_dir.resolve())
                   if args.server_install_dir else dev_runtime(args))
        manifest = read_manifest(args.manifest)
        paths = built_jars(args.build_root, manifest)
        report["dimblend_jars"] = {path.name: sha256(path) for path in paths}
        if args.mode == "staged-pack":
            paths.extend(locked_jars(manifest, args.source_mods_dir or LOCAL_MODS))
        else:
            for directory in args.extra_mods_dir:
                paths.extend(jar_paths(directory))
            source = args.source_mods_dir or (
                LOCAL_MODS if not args.extra_mods_dir and LOCAL_MODS.is_dir() else None
            )
            if source is not None:
                paths.extend(dev_dependencies(manifest, source, paths))
        report["closure"] = stage_jars(paths, run_dir / "mods")
        configure_world(run_dir, args)
        argfile = write_argfile(run_dir, runtime, args.heap)
        report["java"] = str(java)
        report["runtime_source"] = str(args.server_install_dir or args.moddev_dir)
        run_server(java, run_dir, argfile, args.timeout, env, report)
    except (OSError, ValueError, KeyError, TypeError, BadZipFile, subprocess.SubprocessError) as exc:
        report["error"] = str(exc)
    except KeyboardInterrupt:
        report["error"] = "Interrupted."
    report["fatal_log_matches"] = collect_log_failures(run_dir)
    report["gates"]["clean_exit"] = report["exit_code"] == 0
    report["elapsed_seconds"] = round(time.monotonic() - start, 2)
    report["passed"] = (
        all(report["gates"].values()) and not report["timed_out"]
        and not report["fatal_log_matches"] and "error" not in report
    )
    report_result(run_dir, report)
    return 0 if report["passed"] else 1


if __name__ == "__main__":
    sys.exit(main())
