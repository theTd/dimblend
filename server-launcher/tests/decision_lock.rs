use std::{collections::BTreeMap, fs, path::Path};

use regex::Regex;
use serde::Deserialize;
use serde_json::{Value, json};
use traintripworld_server_launcher::core::{
    AppError, DataDirLock, DataPaths, DiffAction, GameSettings, Guardrails, LauncherConfig,
    PlanRequest, Properties, RestoreRequest, ServerPhase, SetupRuntimeRequest, WsEvent,
    compute_heap_policy,
    config::{G1_BALANCED_FLAGS, initial_heap_mib},
    error::HTTP_ERROR_CODES,
    manifest::{BaselineManifest, DiskEntry, ManagedFile, ManagedManifest, three_way_diff},
    paths::{checked_join, conflict_key, validate_relative_path},
    properties::{read_eula, write_eula},
    txn::{
        FileChange, FileReplacement, PreparedTransaction, atomic_write, recover_journals,
        sha256_file,
    },
    types::{JAVA_MAJOR_VERSION, LAUNCH_TARGET, MINECRAFT_VERSION, NEOFORGE_VERSION},
};

#[test]
fn nine_decisions_match_the_approved_table() {
    let expected = BTreeMap::from([
        (
            "form_factor",
            ("tauri_desktop_local_socket", "是，同日修订"),
        ),
        ("tech_stack", ("rust_embed_tauri_windows", "否，改选")),
        (
            "pack_distribution",
            (
                "轻量启动器，但是允许用户拖拽一个本地客户端来避免多余下载",
                "否，自填原文",
            ),
        ),
        ("update_channel", ("local_only", "否，改选")),
        ("remote_access", ("local_opt_in", "是")),
        ("ops_scope", ("lean_mvp", "否，改选")),
        ("repo_location", ("in_dimblend_subproject", "是")),
        (
            "launcher_ram_floor",
            ("降至 4096 MiB + 低于 6 GB 黄字警告", "1212 确认"),
        ),
        (
            "launcher_data_dir",
            ("首次必选目录（推非 C 盘）+ 手动搬迁", "1212 确认"),
        ),
    ]);
    let mut actual = BTreeMap::new();
    let decisions = include_str!("../DECISIONS.md");
    assert!(decisions.contains("2026-12-09"));
    assert!(decisions.contains("2026-12-12"));
    for line in decisions
        .lines()
        .filter(|line| line.as_bytes().starts_with(&[b'|', b' ', 96]))
    {
        let mut columns = line.split('|').skip(1).map(str::trim);
        let id = columns.next().unwrap().trim_matches('\x60');
        let value = columns.next().unwrap().trim_matches('\x60');
        let default = columns.next().unwrap();
        assert!(
            actual.insert(id, (value, default)).is_none(),
            "duplicate {id}"
        );
    }
    assert_eq!(actual, expected);
}

#[test]
fn desktop_dependencies_and_embedded_frontend_are_target_scoped() {
    let cargo: toml::Value = toml::from_str(include_str!("../Cargo.toml")).unwrap();
    let windows = &cargo["target"]["cfg(windows)"];
    assert!(
        windows["dependencies"]["tauri"]["features"]
            .as_array()
            .unwrap()
            .iter()
            .any(|feature| feature.as_str() == Some("tray-icon"))
    );
    assert!(windows["build-dependencies"].get("tauri-build").is_some());
    for scope in [&cargo, &cargo["target"]["cfg(unix)"]] {
        for table in ["dependencies", "build-dependencies"] {
            assert!(
                scope
                    .get(table)
                    .and_then(|table| table.get("tauri"))
                    .is_none()
            );
            assert!(
                scope
                    .get(table)
                    .and_then(|table| table.get("tauri-build"))
                    .is_none()
            );
        }
    }
    let config: Value = serde_json::from_str(include_str!("../tauri.conf.json")).unwrap();
    assert_eq!(config["build"]["frontendDist"], "web-ui");
    assert!(include_str!("../DECISIONS.md").contains("监听 HTTP TCP 端口数为 0"));
}

#[test]
fn embedded_baseline_and_runtime_locks_match_the_pack() {
    let baseline = BaselineManifest::embedded().unwrap();
    assert_eq!(baseline.schema_version, 1);
    assert_eq!(baseline.source_top_level_jars, 203);
    assert_eq!(baseline.include_server.len(), 163);
    assert_eq!(baseline.exclude_client_only.len(), 26);
    assert_eq!(baseline.needs_verification.len(), 5);
    assert_eq!(baseline.own_dimblend_mods.len(), 9);
    assert_eq!(baseline.closure.top_level_jars, 173);
    assert_eq!(baseline.closure.nested_jars, 136);
    assert_eq!(baseline.closure.required_server_edges, 623);
    assert!(baseline.closure.duplicate_top_level_mod_ids.is_empty());
    assert!(baseline.closure.missing_required_dependencies.is_empty());
    let staged = baseline
        .needs_verification
        .iter()
        .filter(|entry| entry.stage)
        .flat_map(|entry| entry.jar.mod_ids.iter().map(String::as_str))
        .collect::<Vec<_>>();
    assert_eq!(staged, ["ironchest"]);

    let lock: Value = serde_json::from_str(include_str!("../contracts/runtime-lock.json")).unwrap();
    assert_eq!(lock["schema_version"], 1);
    assert_eq!(
        lock["platform"],
        serde_json::to_value(baseline.platform).unwrap()
    );
    assert_eq!(lock["platform"]["minecraft"], MINECRAFT_VERSION);
    assert_eq!(lock["platform"]["neoforge"], NEOFORGE_VERSION);
    assert_eq!(lock["launch_target"], LAUNCH_TARGET);
    assert_eq!(lock["java_major"], JAVA_MAJOR_VERSION);
    let installer = &lock["neoforge"]["installer"];
    assert_eq!(
        installer["sha256"],
        "d88b448eab73cd65bdf1720844a4828262de30a15fc71bd04dd81acc61c5399a"
    );
    assert_eq!(installer["size_bytes"], 6_972_110);
    let recipe = &lock["neoforge"]["recipe"];
    assert_eq!(recipe["entry_sha256"].as_object().unwrap().len(), 4);
    assert_eq!(
        recipe["libraries"]["install_profile.json"]
            .as_array()
            .unwrap()
            .len(),
        70
    );
    assert_eq!(
        recipe["libraries"]["version.json"]
            .as_array()
            .unwrap()
            .len(),
        47
    );
    assert_eq!(
        lock["minecraft"]["server"]["sha1"],
        "59353fb40c36d304f2035d51e7d6e6baa98dc05c"
    );
    assert_eq!(
        lock["minecraft"]["server_mappings"]["sha1"],
        "03f8985492bda0afc0898465341eb0acef35f570"
    );
    assert_eq!(lock["temurin"]["release"], "jdk-21.0.13.1+2");
    for name in ["windows_x64", "linux_x64", "alpine_linux_x64"] {
        let asset = &lock["temurin"]["assets"][name];
        assert_eq!(asset["sha256"].as_str().unwrap().len(), 64);
        assert!(asset["size_bytes"].as_u64().unwrap() > 40_000_000);
        assert_eq!(
            asset["mirror_url"],
            format!("https://ghfast.top/{}", asset["url"].as_str().unwrap())
        );
    }
}

#[test]
fn regex_rules_cover_smoke_failures_and_filter_benign_first() {
    #[derive(Deserialize)]
    #[serde(deny_unknown_fields)]
    struct Rule {
        code: String,
        priority: u32,
        pattern: String,
        title_zh: String,
        action_zh: String,
    }
    let rules: Vec<Rule> =
        serde_json::from_str(include_str!("../contracts/error-rules.json")).unwrap();
    assert!(
        rules
            .windows(2)
            .all(|pair| pair[0].priority < pair[1].priority)
    );
    let patterns = rules
        .iter()
        .map(|rule| {
            assert!(!rule.action_zh.is_empty());
            assert!(!rule.title_zh.is_empty());
            (rule.code.as_str(), Regex::new(&rule.pattern).unwrap())
        })
        .collect::<Vec<_>>();
    let classify = |line: &str| {
        patterns
            .iter()
            .find(|(_, regex)| regex.is_match(line))
            .map(|(code, _)| *code)
    };
    let cases: &[(&str, &[&str])] = &[
        (
            "BENIGN_OPTIONAL_MIXIN_WARN",
            &[
                "[main/WARN] [mixin/]: Error loading class: example (java.lang.ClassNotFoundException: example)",
            ],
        ),
        ("JAVA21_REQUIRED", &["UnsupportedClassVersionError"]),
        ("RAM_INSUFFICIENT", &["RAM_INSUFFICIENT"]),
        (
            "DISK_FULL",
            &[
                "No space left on device",
                "There is not enough space on the disk",
            ],
        ),
        (
            "PORT_IN_USE",
            &[
                "FAILED TO BIND TO PORT",
                "BindException: Address already in use",
            ],
        ),
        (
            "OUT_OF_MEMORY",
            &[
                "OutOfMemoryError",
                "Could not reserve enough space",
                "There is insufficient memory for the Java Runtime Environment",
            ],
        ),
        ("EULA_REQUIRED", &["You need to agree to the EULA"]),
        (
            "DUPLICATE_MOD_ID",
            &[
                "DuplicateModsFound",
                "duplicate mod-id",
                "duplicate mod files",
                "Mod a is present in multiple files",
                "mod IDs are duplicate",
            ],
        ),
        (
            "CLIENT_ONLY_MOD",
            &[
                "InvalidDist",
                "Attempted to load class net/minecraft/client/Minecraft",
                "Attempted to load class net.minecraft.client.Minecraft",
            ],
        ),
        (
            "DEPENDENCY_MISSING",
            &["Missing or unsupported mandatory dependencies"],
        ),
        (
            "MOD_LOAD_FAILED",
            &[
                "NoClassDefFoundError",
                "ClassNotFoundException",
                "VerifyError",
                "LinkageError",
                "NoSuchMethodError",
                "NoSuchFieldError",
                "AbstractMethodError",
                "IncompatibleClassChangeError",
                "ExceptionInInitializerError",
                "UnsatisfiedLinkError",
                "BootstrapMethodError",
                "ClassCircularityError",
                "ClassFormatError",
                "MixinApplyError",
                "InvalidMixinException",
                "InvalidInjectionException",
                "InjectionError",
                "IllegalClassLoadError",
                "MixinTransformerError",
                "ModLoadingException",
                "Failed to register payload",
                "Cannot register payload",
                "duplicate payload",
                "payload is duplicate",
                "[main/ERROR] [mixin/]: Error loading class: example (java.lang.ClassNotFoundException: example)",
            ],
        ),
        (
            "RELOAD_FAILED",
            &[
                "Failed to execute reload",
                "Reload failed; keeping old data",
            ],
        ),
        ("SAVE_FAILED", &["Unable to save the game"]),
        (
            "ROTATING_DIMENSION",
            &[
                "Unknown dimension 'dimblend:rotating'",
                "Unknown dimension dimblend:rotating",
            ],
        ),
        ("CRASH_LOOP", &["CRASH_LOOP"]),
        ("STOP_STALLED", &["STOP_STALLED"]),
        (
            "SERVER_FAILED",
            &[
                "Minecraft has crashed!",
                "Failed to start the minecraft server",
                "Encountered an unexpected exception",
            ],
        ),
    ];
    for (code, examples) in cases {
        for example in *examples {
            assert_eq!(classify(example), Some(*code), "{example}");
        }
    }
    assert_eq!(classify("process exited 137"), None);
}

#[test]
fn wire_contract_rejects_unknown_fields_and_validates_confirmations() {
    for input in [
        json!({"mode":"setup", "source":{"kind":"local_path","path":"mods","other":1}}),
        json!({"mode":"setup", "source":{"kind":"browser_tree","files":[{"path":"mods/file.jar","size_bytes":1,"mtime_ms":0,"other":1}]}}),
        json!({"mode":"setup", "source":{"kind":"upload_zip","name":"test.zip","size_bytes":12},"other":1}),
    ] {
        assert!(serde_json::from_value::<PlanRequest>(input).is_err());
    }
    assert!(serde_json::from_value::<RestoreRequest>(json!({"confirm": false})).is_err());
    assert!(
        serde_json::from_value::<SetupRuntimeRequest>(json!({
            "plan_id": uuid::Uuid::nil(), "version": 3, "eula_accepted": false,
        }))
        .is_err()
    );
    let event: WsEvent = serde_json::from_value(json!({
        "type":"gap", "at":"2026-12-09T00:00:00Z", "seq":3,
        "data":{"oldest_seq":2,"latest_seq":3}
    }))
    .unwrap();
    assert_eq!(serde_json::to_value(event).unwrap()["type"], "gap");
    assert_eq!(
        serde_json::to_value(ServerPhase::RecoveryRequired).unwrap(),
        "recovery_required"
    );
    let error = AppError::new("BAD_HOST", "地址有误").with_field("host");
    assert_eq!(error.http_status(), 421);
    let response = serde_json::to_value(error.into_response(uuid::Uuid::nil())).unwrap();
    assert_eq!(response["error"]["details"], json!({"field":"host"}));
    let design = include_str!("../DESIGN.md");
    let lock_codes = design
        .lines()
        .find_map(|line| {
            line.split_once("典型机器码 \x60")
                .and_then(|(_, codes)| codes.split_once('\x60'))
                .map(|(codes, _)| codes)
        })
        .unwrap();
    for code in lock_codes.split(',') {
        assert!(
            HTTP_ERROR_CODES.iter().any(|(known, _)| *known == code),
            "{code}"
        );
    }
}

#[test]
fn portable_paths_reject_traversal_ads_and_reserved_names() {
    for bad in [
        "",
        "/",
        "/mods/test.jar",
        "mods//test.jar",
        "mods/../test.jar",
        "./mods/test.jar",
        "mods/test.jar/",
        "mods\\test.jar",
        "mods/test.jar\0",
        "C:/mods/test.jar",
        "C:mods/file",
        "mods/file:stream",
        "mods/file.",
        "mods/file ",
        "mods/CON.txt",
        "mods/Nul",
        "LPT9.cfg",
        "COM¹.txt",
        "CONIN$",
        "mods/pipe|name",
    ] {
        assert_eq!(
            validate_relative_path(bad).unwrap_err().code,
            "INVALID_PATH",
            "{bad:?}"
        );
    }
    assert!(validate_relative_path("mods/[暮色森林] Mod 1.jar").is_ok());
    assert!(validate_relative_path("config/LPT10.cfg").is_ok());
    assert_eq!(
        conflict_key("Mods/Straße/CAFÉ.jar"),
        conflict_key("mods/STRASSE/cafe\u{301}.jar")
    );
    assert_eq!(conflict_key("mods/σ"), conflict_key("mods/ς"));
}

#[test]
fn path_overlap_is_checked_in_both_directions() {
    let tmp = tempfile::tempdir().unwrap();
    let paths = DataPaths::new(tmp.path().join("launcher")).unwrap();
    paths
        .ensure_import_disjoint(&tmp.path().join("client"))
        .unwrap();
    for source in [
        tmp.path().to_owned(),
        paths.root.clone(),
        paths.root.join("nested/client"),
    ] {
        assert_eq!(
            paths.ensure_import_disjoint(&source).unwrap_err().code,
            "INVALID_PATH"
        );
    }
    assert!(checked_join(&paths.root, "server/mods/keep.jar").is_ok());
}

#[cfg(unix)]
#[test]
fn file_open_rejects_links_in_each_component() {
    use traintripworld_server_launcher::core::paths::open_regular;
    let tmp = tempfile::tempdir().unwrap();
    fs::create_dir(tmp.path().join("real")).unwrap();
    fs::write(tmp.path().join("real/file"), b"read me").unwrap();
    std::os::unix::fs::symlink("real", tmp.path().join("linked")).unwrap();
    std::os::unix::fs::symlink("real/file", tmp.path().join("leaf")).unwrap();
    for path in ["linked/file", "leaf"] {
        assert_eq!(
            checked_join(tmp.path(), path).unwrap_err().code,
            "INVALID_PATH"
        );
        assert!(open_regular(tmp.path(), path).is_err());
    }
    assert!(open_regular(tmp.path(), "real/file").is_ok());
}

#[test]
fn java_properties_round_trip_comments_continuations_and_escaped_keys() {
    let source = concat!(
        " # 保存原注释\r\n",
        "unknown\\ key : keep\\:a\\=b\\\r\n",
        "  -tail\r\n",
        "! comment with trailing backslash\\\r\n",
        "symbol=\\uD83D\\uDE82\r\n",
        "level-type=dimblend\\:rotating\r\n",
        "odd-at-eof=ok\\"
    );
    let mut props = Properties::parse(source).unwrap();
    assert_eq!(props.to_string(), source);
    assert_eq!(props.get("unknown key"), Some("keep:a=b-tail"));
    assert_eq!(props.get("symbol"), Some("🚂"));
    assert_eq!(props.get("level-type"), Some("dimblend:rotating"));
    props.set("key:= with space", " = a:b");
    let updated = props.to_string();
    assert!(updated.contains("level-type=dimblend\\:rotating\r\n"));
    assert!(updated.contains("key\\:\\=\\ with\\ space=\\ \\= a\\:b"));
    let parsed = Properties::parse(&updated).unwrap();
    assert_eq!(parsed.get("key:= with space"), Some(" = a:b"));
    assert_eq!(parsed.get("odd-at-eof"), Some("ok"));

    let mut legacy = Properties::from_bytes(b"#\xe9\nfoo=caf\xe9").unwrap();
    assert_eq!(legacy.to_bytes(), b"#\xe9\nfoo=caf\xe9");
    legacy.set("added", "火车");
    assert_eq!(
        Properties::from_bytes(&legacy.to_bytes())
            .unwrap()
            .get("added"),
        Some("火车")
    );
}

#[test]
fn guardrails_reject_an_alternate_world_and_eula_requires_acceptance() {
    let mut props =
        Properties::parse("level-name=wrong\nlevel-type=vanilla\nmod.key=retain").unwrap();
    assert_eq!(Guardrails::verify(&props).unwrap_err().code, "GUARDRAIL");
    props.set_game_settings(&GameSettings::default()).unwrap();
    Guardrails::enforce(&mut props);
    Guardrails::verify(&Properties::parse(&props.to_string()).unwrap()).unwrap();
    assert_eq!(props.get("mod.key"), Some("retain"));
    assert!(props.to_string().contains("level-type=dimblend\\:rotating"));
    assert_eq!(props.get("level-name"), Some("world"));

    let tmp = tempfile::tempdir().unwrap();
    let path = tmp.path().join("eula.txt");
    assert!(!read_eula(&path).unwrap());
    assert_eq!(write_eula(&path, false).unwrap_err().code, "EULA_REQUIRED");
    assert!(!path.exists());
    fs::write(&path, b"# existing\r\neula=false\r\n").unwrap();
    write_eula(&path, true).unwrap();
    assert!(read_eula(&path).unwrap());
    assert_eq!(fs::read(&path).unwrap(), b"# existing\r\neula=true\r\n");
}

#[test]
fn config_defaults_heap_bounds_and_exclusive_lock_are_enforced() {
    let tmp = tempfile::tempdir().unwrap();
    let paths = DataPaths::new(tmp.path().join("launcher")).unwrap();
    let lock = DataDirLock::acquire(&paths).unwrap();
    assert_eq!(
        DataDirLock::acquire(&paths).unwrap_err().code,
        "STATE_CONFLICT"
    );
    let mut config = LauncherConfig::load(&paths.config).unwrap();
    assert_eq!(config.web.port, 8787);
    assert_eq!(config.revision, 0);
    config.revision = 2;
    config.save(&paths.config).unwrap();
    assert_eq!(LauncherConfig::load(&paths.config).unwrap().revision, 2);
    assert!(
        !fs::read_to_string(&paths.config)
            .unwrap()
            .contains("password_phc")
    );
    drop(lock);
    DataDirLock::acquire(&paths).unwrap();

    for (total, available, max, allowance, recommended) in [
        (0, 0, 0, 0, None),
        (6143, 6143, 3840, 4864, None),
        (6144, 5120, 4096, 4096, Some(4096)),
        (8191, 4737, 5888, 3584, Some(4096)),
        (8192, 8192, 6144, 7168, Some(6144)),
        (10_923, 10_000, 8192, 8960, Some(8192)),
        (16_384, 9_215, 12_288, 7936, Some(7936)),
        (16_384, 9_216, 12_288, 8192, Some(8192)),
        (20_001, 20_001, 14_848, 18_944, Some(8192)),
        (32_768, 30_000, 24_576, 28_928, Some(8192)),
    ] {
        let policy = compute_heap_policy(total, available);
        assert_eq!((policy.min_mib, policy.step_mib), (4096, 256));
        assert_eq!(policy.available_allowance_mib, allowance);
        assert_eq!((policy.max_mib, policy.recommended_mib), (max, recommended));
    }
    assert_eq!(initial_heap_mib(4096), 2048);
    assert_eq!(initial_heap_mib(8192), 4096);
    assert_eq!(initial_heap_mib(17), 1024);
    assert_eq!(G1_BALANCED_FLAGS.len(), 5);
    let eight_gib_host = compute_heap_policy(8191, 4737);
    assert!(eight_gib_host.low_ram_warning);
    assert!(!compute_heap_policy(8192, 8192).low_ram_warning);
    assert!(!compute_heap_policy(6143, 6143).low_ram_warning);
    eight_gib_host.validate_ram(4096).unwrap();
    eight_gib_host.validate_ram(5888).unwrap();
    assert_eq!(
        eight_gib_host.validate_ram(4097).unwrap_err().code,
        "INVALID_SETTINGS"
    );
    assert_eq!(
        eight_gib_host.validate_ram(6144).unwrap_err().code,
        "INVALID_SETTINGS"
    );
    assert_eq!(
        compute_heap_policy(6143, 6143)
            .validate_ram(4096)
            .unwrap_err()
            .code,
        "RAM_INSUFFICIENT"
    );
    assert_eq!(config.server.ram_mib, 4096);
}

fn managed(path: &str, digest: char) -> ManagedFile {
    ManagedFile {
        path: path.into(),
        sha256: digest.to_string().repeat(64),
        size_bytes: 1,
        mod_ids: vec![],
    }
}

fn disk(path: &str, digest: char) -> DiskEntry {
    DiskEntry {
        path: path.into(),
        sha256: Some(digest.to_string().repeat(64)),
    }
}

#[test]
fn three_way_diff_protects_admin_files_and_incomplete_update_roots() {
    let old = ManagedManifest {
        files: [
            "mods/unchanged.jar",
            "mods/replace.jar",
            "mods/remove.jar",
            "mods/missing.jar",
            "mods/local-edit.jar",
            "tacz/retained.txt",
        ]
        .map(|path| managed(path, 'a'))
        .to_vec(),
        ..ManagedManifest::default()
    };
    let observed = [
        disk("mods/unchanged.jar", 'a'),
        disk("mods/replace.jar", 'a'),
        disk("mods/remove.jar", 'a'),
        disk("mods/local-edit.jar", 'b'),
        disk("mods/admin.jar", 'b'),
        disk("mods/admin-extra.jar", 'a'),
        disk("tacz/retained.txt", 'b'),
    ];
    let proposed = [
        managed("mods/unchanged.jar", 'a'),
        managed("mods/replace.jar", 'b'),
        managed("mods/local-edit.jar", 'b'),
        managed("mods/add.jar", 'b'),
        managed("mods/admin.jar", 'b'),
    ];
    let rows = three_way_diff(&old, &observed, &proposed, &[], &["mods"]).unwrap();
    let by_path: BTreeMap<_, _> = rows
        .iter()
        .map(|row| (row.path.as_str(), row.action))
        .collect();
    assert_eq!(
        by_path,
        BTreeMap::from([
            ("mods/unchanged.jar", DiffAction::Keep),
            ("mods/replace.jar", DiffAction::Replace),
            ("mods/remove.jar", DiffAction::Remove),
            ("mods/missing.jar", DiffAction::Conflict),
            ("mods/local-edit.jar", DiffAction::Conflict),
            ("mods/add.jar", DiffAction::Add),
            ("mods/admin.jar", DiffAction::Conflict),
            ("tacz/retained.txt", DiffAction::Keep),
        ])
    );
    assert!(
        three_way_diff(
            &old,
            &observed,
            &[managed("mods/Café", 'a'), managed("mods/CAFE\u{301}", 'b')],
            &[],
            &[]
        )
        .is_err()
    );
    assert!(
        three_way_diff(
            &old,
            &observed,
            &[managed("world/level.dat", 'a')],
            &[],
            &[]
        )
        .is_err()
    );
    assert!(
        three_way_diff(
            &old,
            &observed,
            &[managed("mods/admin.jar/child", 'a')],
            &[],
            &[]
        )
        .unwrap()
        .iter()
        .any(|row| row.path == "mods/admin.jar/child" && row.action == DiffAction::Conflict)
    );
    let tmp = tempfile::tempdir().unwrap();
    let manifest_path = tmp.path().join("managed-manifest.json");
    old.save(&manifest_path).unwrap();
    let restored = ManagedManifest::load(&manifest_path).unwrap();
    assert_eq!(old.encode().unwrap(), restored.encode().unwrap());
}

fn change(root: &Path, path: &str, content: Option<&[u8]>) -> FileChange {
    let target = root.join(path);
    FileChange {
        path: path.into(),
        old_sha256: target.exists().then(|| sha256_file(&target).unwrap()),
        replacement: content.map(|bytes| FileReplacement::Bytes(bytes.to_vec())),
    }
}

#[test]
fn journal_recovers_partial_and_full_file_publication() {
    for with_conflict in [false, true] {
        let tmp = tempfile::tempdir().unwrap();
        let paths = DataPaths::new(tmp.path().join("launcher")).unwrap();
        paths.create_layout().unwrap();
        let _lock = DataDirLock::acquire(&paths).unwrap();
        let existing = paths.server.join("config/old");
        let removed = paths.server.join("config/retired");
        let added = paths.server.join("mods/new/deep/file");
        atomic_write(&existing, b"before").unwrap();
        atomic_write(&removed, b"old bytes").unwrap();
        let changes = [
            change(&paths.root, "server/config/old", Some(b"after")),
            change(&paths.root, "server/config/retired", None),
            change(&paths.root, "server/mods/new/deep/file", Some(b"new")),
        ];
        let transaction = PreparedTransaction::prepare_files(&paths, &changes).unwrap();
        if with_conflict {
            // An administrator created the destination after planning.
            atomic_write(&added, b"new").unwrap();
            assert_eq!(transaction.apply().unwrap_err().code, "FILE_CONFLICT");
        } else {
            transaction.apply().unwrap();
            transaction.apply().unwrap();
        }
        assert_eq!(fs::read(&existing).unwrap(), b"after");
        assert!(!removed.exists());
        drop(transaction);
        recover_journals(&paths).unwrap();
        recover_journals(&paths).unwrap();
        assert_eq!(fs::read(&existing).unwrap(), b"before");
        assert_eq!(fs::read(&removed).unwrap(), b"old bytes");
        if with_conflict {
            assert_eq!(fs::read(&added).unwrap(), b"new");
        } else {
            assert!(!paths.server.join("mods").exists());
        }
        assert_eq!(fs::read_dir(&paths.journal).unwrap().count(), 0);
    }
}

#[test]
fn journal_recovers_and_commits_world_renames() {
    let tmp = tempfile::tempdir().unwrap();
    let paths = DataPaths::new(tmp.path().join("launcher")).unwrap();
    paths.create_layout().unwrap();
    let _lock = DataDirLock::acquire(&paths).unwrap();
    let world = paths.server.join("world");
    let staged = paths.imports.join("restore/world");
    atomic_write(&world.join("level.dat"), b"previous").unwrap();
    atomic_write(&staged.join("level.dat"), b"backup").unwrap();
    let transaction = PreparedTransaction::prepare_world(&paths, &staged).unwrap();
    transaction.apply().unwrap();
    drop(transaction);
    assert_eq!(fs::read(world.join("level.dat")).unwrap(), b"backup");
    recover_journals(&paths).unwrap();
    assert_eq!(fs::read(world.join("level.dat")).unwrap(), b"previous");
    assert_eq!(fs::read(staged.join("level.dat")).unwrap(), b"backup");

    // Simulate power loss after the first rename and before installing staged world.
    let transaction = PreparedTransaction::prepare_world(&paths, &staged).unwrap();
    let journal = fs::read_dir(&paths.journal)
        .unwrap()
        .next()
        .unwrap()
        .unwrap()
        .path();
    fs::rename(&world, journal.join("world.previous")).unwrap();
    drop(transaction);
    recover_journals(&paths).unwrap();
    assert_eq!(fs::read(world.join("level.dat")).unwrap(), b"previous");

    PreparedTransaction::prepare_world(&paths, &staged)
        .unwrap()
        .commit()
        .unwrap();
    recover_journals(&paths).unwrap();
    assert_eq!(fs::read(world.join("level.dat")).unwrap(), b"backup");
    assert!(!staged.exists());
    assert_eq!(fs::read_dir(&paths.journal).unwrap().count(), 0);
}

#[test]
fn journal_blocks_recovery_if_published_file_is_changed() {
    let tmp = tempfile::tempdir().unwrap();
    let paths = DataPaths::new(tmp.path().join("launcher")).unwrap();
    paths.create_layout().unwrap();
    let _lock = DataDirLock::acquire(&paths).unwrap();
    let file = paths.server.join("config/file");
    atomic_write(&file, b"original").unwrap();
    let transaction = PreparedTransaction::prepare_files(
        &paths,
        &[change(&paths.root, "server/config/file", Some(b"after"))],
    )
    .unwrap();
    transaction.apply().unwrap();
    drop(transaction);
    atomic_write(&file, b"administrator").unwrap();
    let error = recover_journals(&paths).unwrap_err();
    assert_eq!(error.code, "RECOVERY_REQUIRED");
    assert_eq!(fs::read(&file).unwrap(), b"administrator");
    assert_eq!(fs::read_dir(&paths.journal).unwrap().count(), 1);
}

#[test]
fn tray_icon_has_small_and_high_dpi_frames() {
    let bytes = include_bytes!("../assets/tray.ico");
    assert_eq!(&bytes[..4], &[0, 0, 1, 0]);
    let entries = u16::from_le_bytes(bytes[4..6].try_into().unwrap()) as usize;
    let mut previous_end = 6 + entries * 16;
    let mut dimensions = Vec::new();
    for entry in bytes[6..previous_end].chunks_exact(16) {
        let size = if entry[0] == 0 {
            256
        } else {
            u16::from(entry[0])
        };
        let len = u32::from_le_bytes(entry[8..12].try_into().unwrap()) as usize;
        let offset = u32::from_le_bytes(entry[12..16].try_into().unwrap()) as usize;
        assert_eq!(entry[0], entry[1]);
        assert_eq!(offset, previous_end);
        previous_end = offset + len;
        if size == 256 {
            assert!(bytes[offset..previous_end].starts_with(b"\x89PNG\r\n\x1a\n"));
        } else {
            assert_eq!(&bytes[offset..offset + 4], &40_u32.to_le_bytes());
        }
        dimensions.push(size);
    }
    assert_eq!(previous_end, bytes.len());
    assert_eq!(dimensions, [16, 20, 24, 32, 48, 64, 256]);
}

#[test]
fn recovery_cleans_a_committed_journal_without_rolling_it_back() {
    let tmp = tempfile::tempdir().unwrap();
    let paths = DataPaths::new(tmp.path().join("launcher")).unwrap();
    paths.create_layout().unwrap();
    let _lock = DataDirLock::acquire(&paths).unwrap();
    atomic_write(&paths.config, b"previous").unwrap();
    let transaction = PreparedTransaction::prepare_files(
        &paths,
        &[change(&paths.root, "launcher.toml", Some(b"new revision"))],
    )
    .unwrap();
    transaction.apply().unwrap();
    drop(transaction);
    let journal = fs::read_dir(&paths.journal)
        .unwrap()
        .next()
        .unwrap()
        .unwrap()
        .path()
        .join("journal.json");
    let mut record: Value = serde_json::from_slice(&fs::read(&journal).unwrap()).unwrap();
    record["committed"] = json!(true);
    atomic_write(&journal, &serde_json::to_vec(&record).unwrap()).unwrap();
    recover_journals(&paths).unwrap();
    assert_eq!(fs::read(&paths.config).unwrap(), b"new revision");
    assert_eq!(fs::read_dir(&paths.journal).unwrap().count(), 0);
}

#[cfg(windows)]
#[test]
fn windows_paths_support_long_names_and_detect_native_aliases() {
    use traintripworld_server_launcher::core::paths::check_native_spelling;

    let tmp = tempfile::tempdir().unwrap();
    let mut path = tmp.path().to_owned();
    for _ in 0..10 {
        path.push("包含空格的服务器目录 with spaces");
    }
    let file = path.join("Example.properties");
    assert!(file.as_os_str().len() > 260);
    atomic_write(&file, b"motd=TrainTripWorld").unwrap();
    assert_eq!(
        Properties::load(&file).unwrap().get("motd"),
        Some("TrainTripWorld")
    );
    let alternate = path.join("example.properties");
    if alternate.exists() {
        assert_eq!(
            check_native_spelling(&alternate).unwrap_err().code,
            "FILE_CONFLICT"
        );
    }
}
