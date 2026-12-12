mod importer {
    use std::collections::BTreeMap;
    use std::fs;
    use std::io::{self, Cursor, Write};
    use std::path::{Path, PathBuf};

    use futures_util::stream;
    use serde_json::{Value, json};
    use sha2::{Digest, Sha256};
    use tempfile::TempDir;
    use traintripworld_server_launcher::core::manifest::{ManagedFile, ManagedManifest};
    use traintripworld_server_launcher::core::{
        BaselineManifest, DataPaths, DiffAction, FileHint, FileMetadata, ImportMode, ImportSource,
        ImportStatus, PlanPatchRequest, PlanRequest, Platform, RootLayout, ServerPhase,
    };
    use traintripworld_server_launcher::importer::{ClientSource, ImportManager, client, jvm_args};
    use zip::{ZipWriter, write::SimpleFileOptions};

    const OWNER: &str = "session-a";

    fn hash(bytes: &[u8]) -> String {
        format!("{:x}", Sha256::digest(bytes))
    }

    fn write(root: &Path, path: &str, bytes: &[u8]) {
        let full = root.join(path);
        fs::create_dir_all(full.parent().unwrap()).unwrap();
        fs::write(full, bytes).unwrap();
    }

    fn zip(entries: &[(&str, &[u8])]) -> Vec<u8> {
        let mut out = ZipWriter::new(Cursor::new(Vec::new()));
        for (path, data) in entries {
            out.start_file(
                *path,
                SimpleFileOptions::default().compression_method(zip::CompressionMethod::Deflated),
            )
            .unwrap();
            out.write_all(data).unwrap();
        }
        out.finish().unwrap().into_inner()
    }

    fn jar(id: &str, after: &str) -> Vec<u8> {
        let text = format!(
            "modLoader = \"javafml\"\nlicense = \"Test\"\n[[mods]]\nmodId = \"{id}\"\n{after}\n"
        );
        zip(&[("META-INF/neoforge.mods.toml", text.as_bytes())])
    }

    fn nested_jar(id: &str, nested: &[u8]) -> Vec<u8> {
        let text = format!("[[mods]]\nmodId = \"{id}\"\n");
        zip(&[
            ("META-INF/neoforge.mods.toml", text.as_bytes()),
            (
                "META-INF/jarjar/metadata.json",
                br#"{"jars":[{"path":"META-INF/jars/nested.jar"},{"path":"META-INF/jars/nested.jar"}]}"#,
            ),
            ("META-INF/jars/nested.jar", nested),
        ])
    }

    fn own_jars(root: &Path) {
        for own in BaselineManifest::embedded().unwrap().own_dimblend_mods {
            write(
                root,
                &format!("mods/【更新】{}-local.jar", own.module),
                &jar(&own.mod_id, ""),
            );
        }
    }

    fn fixture() -> (TempDir, DataPaths, ImportManager) {
        let temp = tempfile::tempdir().unwrap();
        let paths = DataPaths::new(temp.path().join("data")).unwrap();
        let manager = ImportManager::new(paths.clone()).unwrap();
        (temp, paths, manager)
    }

    fn local(path: &Path, mode: ImportMode) -> PlanRequest {
        PlanRequest {
            mode,
            source: ImportSource::LocalPath {
                path: path.to_string_lossy().into_owned(),
            },
            root: None,
        }
    }

    #[test]
    fn discovers_isolated_pcl_versions_and_prism_in_stable_order() {
        let (temp, _, manager) = fixture();
        let root = temp.path().join("install");
        own_jars(&root.join(".minecraft/versions/TTW"));
        own_jars(&root.join("instances/Prism/minecraft"));
        write(&root, ".minecraft/versions/TTW/TTW.json", br#"{"inheritsFrom":"1.21.1","arguments":{"game":["--fml.neoForgeVersion","21.1.249"]}}"#);
        write(&root, "instances/Prism/mmc-pack.json", br#"{"components":[{"uid":"net.minecraft","version":"1.21.1"},{"uid":"net.neoforged","version":"21.1.249"}]}"#);
        write(
            &root,
            "instances/Prism/minecraft/config/only-prism.cfg",
            b"prism",
        );
        write(&root, ".minecraft/versions/TTW/config/only-pcl.cfg", b"pcl");
        let plan = manager
            .plan(OWNER, local(&root, ImportMode::Setup))
            .unwrap();
        assert_eq!(plan.status, ImportStatus::SelectRoot);
        assert_eq!(
            plan.roots
                .iter()
                .map(|root| (root.id.as_str(), root.layout))
                .collect::<Vec<_>>(),
            [
                (".minecraft/versions/TTW", RootLayout::Versions),
                ("instances/Prism/minecraft", RootLayout::Minecraft),
            ]
        );
        let selected = manager
            .patch(
                OWNER,
                plan.id,
                PlanPatchRequest {
                    version: plan.version,
                    root: Some(plan.roots[1].id.clone()),
                    duplicate_choices: None,
                },
            )
            .unwrap();
        assert_eq!(
            selected.status,
            ImportStatus::Ready,
            "{:?}",
            selected.warnings
        );
        assert!(
            selected
                .diff
                .iter()
                .any(|row| row.path == "config/only-prism.cfg")
        );
        assert!(
            !selected
                .diff
                .iter()
                .any(|row| row.path == "config/only-pcl.cfg")
        );
        assert_eq!(
            manager.get("session-b", plan.id).unwrap_err().code,
            "NOT_FOUND"
        );
    }

    #[test]
    fn flat_client_validates_metadata_and_keeps_only_server_paths() {
        let (temp, _, manager) = fixture();
        let root = temp.path().join("pcl");
        own_jars(&root);
        let dual = jar(
            "dimblend",
            "displayTest = \"IGNORE_ALL_VERSION\"\n[[dependencies.dimblend]]\nmodId = \"client_tool\"\ntype = \"required\"\nside = \"CLIENT\"",
        );
        write(&root, "mods/【更新】dimblend-local.jar", &dual);
        write(
            &root,
            "mods/renamed-client.jar",
            &jar("dimblend_antimoire", ""),
        );
        write(
            &root,
            "mods/nested-client.jar",
            &nested_jar("third_party", &jar("dimblend_antimoire", "")),
        );
        write(&root, "mods/unfamiliar.jar", &jar("unfamiliar", ""));
        write(
            &root,
            "mods/ironchest-1.21-neoforge-16.0.7.jar",
            &jar("ironchest", ""),
        );
        for path in [
            "saves/world/level.dat",
            "logs/latest.log",
            "screenshots/a.png",
            "resourcepacks/a.zip",
            "shaderpacks/a.zip",
            "assets/a.dat",
            "PCL/accounts.json",
            "moonlight-global-datapacks/train/data/file.json",
            "defaultconfigs/a.toml",
            "tacz/a.json",
        ] {
            write(&root, path, b"fixture");
        }
        let plan = manager
            .plan(OWNER, local(&root, ImportMode::Setup))
            .unwrap();
        assert_eq!(plan.status, ImportStatus::Ready, "{:?}", plan.warnings);
        assert_eq!(plan.roots[0].layout, RootLayout::Flat);
        assert_eq!(
            plan.diff
                .iter()
                .filter(|row| row.action == DiffAction::Skip)
                .count(),
            3
        );
        assert!(
            plan.warnings
                .iter()
                .any(|warning| warning.code == "MOD_HASH_CHANGED")
        );
        assert!(
            plan.warnings
                .iter()
                .any(|warning| warning.code == "NEEDS_VERIFICATION")
        );
        assert!(
            plan.diff
                .iter()
                .any(|row| row.path.starts_with("moonlight-global-datapacks/"))
        );
        assert!(plan.diff.iter().all(|row| row.path.starts_with("mods/")
            || row.path.starts_with("moonlight-global-datapacks/")
            || row.path.starts_with("defaultconfigs/")
            || row.path.starts_with("tacz/")));
        write(
            &root,
            "pcl.json",
            br#"{"arguments":{"game":["--fml.mcVersion","1.20.1"]}}"#,
        );
        assert_eq!(
            manager
                .plan(OWNER, local(&root, ImportMode::Setup))
                .unwrap_err()
                .code,
            "PACK_VERSION"
        );
    }

    #[test]
    fn shared_jarjar_providers_do_not_exclude_server_jars() {
        let (temp, _, manager) = fixture();
        let root = temp.path().join("client");
        own_jars(&root);
        let shared = jar("fabric_api_base", "");
        let owo_path = "mods/owo-lib-neoforge-0.12.15.5-beta.1+1.21.jar";
        let sodium_path = "mods/renamed-sodium-new-version.jar";
        write(&root, owo_path, &nested_jar("owo", &shared));
        write(&root, sodium_path, &nested_jar("sodium", &shared));
        write(
            &root,
            "mods/【更新】dimblend-local.jar",
            &jar(
                "dimblend",
                "[[dependencies.dimblend]]\nmodId = \"owo\"\nrequired = true\nside = \"BOTH\"",
            ),
        );

        let plan = manager
            .plan(OWNER, local(&root, ImportMode::Setup))
            .unwrap();
        assert_eq!(plan.status, ImportStatus::Ready, "{:?}", plan.warnings);
        assert!(
            plan.diff
                .iter()
                .any(|row| row.path == owo_path && row.action == DiffAction::Add)
        );
        assert!(
            plan.diff
                .iter()
                .any(|row| row.path == sodium_path && row.action == DiffAction::Skip)
        );
        let client_only: Vec<_> = plan
            .warnings
            .iter()
            .filter(|w| w.code == "CLIENT_ONLY")
            .map(|w| w.path.as_deref().unwrap())
            .collect();
        assert_eq!(client_only, [sodium_path]);

        fs::remove_file(root.join(owo_path)).unwrap();
        let plan = manager
            .plan(OWNER, local(&root, ImportMode::Setup))
            .unwrap();
        assert_eq!(plan.status, ImportStatus::Blocked);
        assert!(
            plan.warnings
                .iter()
                .any(|warning| warning.code == "DEPENDENCY_MISSING")
        );
    }

    #[test]
    fn wrapper_zip_discovery_and_casefold_path_collision() {
        let (temp, _, _) = fixture();
        let data = jar("dimblend", "");
        let archive = temp.path().join("wrapper.zip");
        fs::write(
            &archive,
            zip(&[("wrapper/.minecraft/mods/example.JAR", &data)]),
        )
        .unwrap();
        let roots = client::discover_roots(
            &ClientSource::LocalZip(archive.clone()),
            &BaselineManifest::embedded().unwrap(),
            ImportMode::Setup,
            temp.path(),
        )
        .unwrap();
        assert_eq!(roots[0].id, "wrapper/.minecraft");

        fs::write(
            &archive,
            zip(&[
                ("wrapper/Mods/foo.jar", &data),
                ("wrapper/mods/bar.jar", &data),
            ]),
        )
        .unwrap();
        let error = client::discover_roots(
            &ClientSource::LocalZip(archive),
            &BaselineManifest::embedded().unwrap(),
            ImportMode::Setup,
            temp.path(),
        )
        .unwrap_err();
        assert_eq!(error.code, "FILE_CONFLICT");
    }

    #[test]
    fn duplicate_choice_recalculates_jarjar_dependency_closure() {
        let (temp, _, manager) = fixture();
        let root = temp.path().join("client");
        own_jars(&root);
        write(
            &root,
            "mods/【更新】dimblend-local.jar",
            &jar(
                "dimblend",
                "[[dependencies.dimblend]]\nmodId = \"nested_lib\"\ntype = \"required\"\nside = \"BOTH\"",
            ),
        );
        write(
            &root,
            "mods/alternate.jar",
            &nested_jar("dimblend", &jar("nested_lib", "")),
        );
        let plan = manager
            .plan(OWNER, local(&root, ImportMode::Setup))
            .unwrap();
        assert_eq!(plan.status, ImportStatus::Blocked);
        assert_eq!(plan.duplicates.len(), 1);
        assert_eq!(
            manager.plan_error(OWNER, plan.id).unwrap().unwrap().code,
            "DUPLICATE_MOD_ID"
        );
        let resolved = manager
            .patch(
                OWNER,
                plan.id,
                PlanPatchRequest {
                    version: plan.version,
                    root: None,
                    duplicate_choices: Some(vec!["mods/alternate.jar".into()]),
                },
            )
            .unwrap();
        assert_eq!(
            resolved.status,
            ImportStatus::Ready,
            "{:?}",
            resolved.warnings
        );
        assert!(resolved.duplicates.is_empty());
        fs::remove_file(root.join("mods/alternate.jar")).unwrap();
        let missing = manager
            .plan(OWNER, local(&root, ImportMode::Setup))
            .unwrap();
        assert_eq!(missing.status, ImportStatus::Blocked);
        assert_eq!(
            manager.plan_error(OWNER, missing.id).unwrap().unwrap().code,
            "DEPENDENCY_MISSING"
        );
    }

    fn hint(path: &str, bytes: &[u8], ids: &[&str], metadata: FileMetadata) -> FileHint {
        FileHint {
            path: path.into(),
            size_bytes: bytes.len() as u64,
            mtime_ms: 0,
            mod_ids: Some(ids.iter().map(|id| (*id).into()).collect()),
            metadata: Some(metadata),
            profile_hint: None,
            sha256: Some(hash(bytes)),
        }
    }

    #[tokio::test]
    async fn browser_upload_skips_client_bytes_and_checks_authoritative_metadata() {
        let (_temp, _, manager) = fixture();
        let mut files = Vec::new();
        let mut bytes = BTreeMap::new();
        for own in BaselineManifest::embedded().unwrap().own_dimblend_mods {
            let path = format!("mods/{}.jar", own.module);
            let data = jar(&own.mod_id, "");
            files.push(hint(&path, &data, &[&own.mod_id], FileMetadata::Known));
            bytes.insert(path, data);
        }
        let shared_path = "mods/forgified-fabric-api-0.116.15+2.3.5+1.21.1.jar";
        let shared = jar("fabric_api_base", "");
        // Test a server provider supplied directly, with only its filename matching the baseline.
        files.push(hint(
            shared_path,
            &shared,
            &["fabric_api_base"],
            FileMetadata::Known,
        ));
        bytes.insert(shared_path.into(), shared);
        files.extend([
            hint(
                "mods/renamed-sodium-new-version.jar",
                b"",
                &["sodium"],
                FileMetadata::Known,
            ),
            hint(
                "mods/antimoire.jar",
                b"",
                &["dimblend_antimoire"],
                FileMetadata::Known,
            ),
            hint("mods/client-hint.jar", b"", &[], FileMetadata::ClientOnly),
            hint("saves/secret/level.dat", b"", &[], FileMetadata::Known),
            hint(
                "mods/unregistered.jar",
                b"",
                &["unregistered"],
                FileMetadata::Known,
            ),
        ]);
        let plan = manager
            .plan(
                OWNER,
                PlanRequest {
                    mode: ImportMode::Setup,
                    source: ImportSource::BrowserTree { files },
                    root: None,
                },
            )
            .unwrap();
        assert_eq!(plan.status, ImportStatus::AwaitUpload);
        assert_eq!(plan.required.len(), 10);
        assert!(
            plan.required
                .iter()
                .any(|required| required.path == shared_path)
        );
        for required in &plan.required {
            let data = &bytes[&required.path];
            let bad = manager
                .put_file(
                    OWNER,
                    plan.id,
                    &required.id,
                    Some(0),
                    stream::iter([Ok::<_, io::Error>(data.as_slice())]),
                )
                .await;
            assert_eq!(bad.err().unwrap().code, "BAD_REQUEST");
            let uploaded = manager
                .put_file(
                    OWNER,
                    plan.id,
                    &required.id,
                    required.size_bytes,
                    stream::iter(data.chunks(7).map(Ok::<_, io::Error>)),
                )
                .await
                .unwrap();
            assert!(!uploaded.repeated);
            assert_eq!(uploaded.file.sha256, hash(data));
            let retried = manager
                .put_file(
                    OWNER,
                    plan.id,
                    &required.id,
                    None,
                    stream::iter([Ok::<_, io::Error>(data.as_slice())]),
                )
                .await
                .unwrap();
            assert!(retried.repeated);
        }
        let inspected = manager.inspect(OWNER, plan.id, plan.version).unwrap();
        assert_eq!(
            inspected.status,
            ImportStatus::Ready,
            "{:?}",
            inspected.warnings
        );
        assert!(inspected.version > plan.version);
        assert!(
            inspected
                .diff
                .iter()
                .any(|row| row.path == shared_path && row.action == DiffAction::Add)
        );
    }

    #[tokio::test]
    async fn browser_metadata_cannot_authorize_client_only_jar() {
        let (_temp, _, manager) = fixture();
        let bytes = jar("dimblend_antimoire", "");
        let plan = manager
            .plan(
                OWNER,
                PlanRequest {
                    mode: ImportMode::Setup,
                    source: ImportSource::BrowserTree {
                        files: vec![hint(
                            "mods/dimblend.jar",
                            &bytes,
                            &["dimblend"],
                            FileMetadata::Known,
                        )],
                    },
                    root: None,
                },
            )
            .unwrap();
        let required = &plan.required[0];
        manager
            .put_file(
                OWNER,
                plan.id,
                &required.id,
                required.size_bytes,
                stream::iter([Ok::<_, io::Error>(&bytes)]),
            )
            .await
            .unwrap();
        let inspected = manager.inspect(OWNER, plan.id, plan.version).unwrap();
        assert_eq!(inspected.status, ImportStatus::Blocked);
        assert!(
            inspected
                .warnings
                .iter()
                .any(|warning| warning.code == "CLIENT_ONLY")
        );
        assert_eq!(
            manager.plan_error(OWNER, plan.id).unwrap().unwrap().code,
            "PACK_VERSION"
        );
    }

    #[tokio::test]
    async fn uploaded_archive_and_unclaimed_local_plan_are_bound_to_owner() {
        let (temp, _, manager) = fixture();
        let root = temp.path().join("client");
        own_jars(&root);
        let (local_plan, token) = manager
            .create_unclaimed(local(&root, ImportMode::Setup))
            .unwrap();
        assert_eq!(
            manager.get(OWNER, local_plan.id).unwrap_err().code,
            "NOT_FOUND"
        );
        assert_eq!(
            manager.claim(OWNER, local_plan.id, &token).unwrap().id,
            local_plan.id
        );
        assert_eq!(
            manager
                .claim("session-b", local_plan.id, &token)
                .unwrap_err()
                .code,
            "NOT_FOUND"
        );
        let archive = zip(&[("a/mods/own.jar", &jar("dimblend", ""))]);
        let plan = manager
            .plan(
                OWNER,
                PlanRequest {
                    mode: ImportMode::Setup,
                    source: ImportSource::UploadZip {
                        name: "client.zip".into(),
                        size_bytes: archive.len() as u64,
                    },
                    root: None,
                },
            )
            .unwrap();
        let file = &plan.required[0];
        manager
            .put_file(
                OWNER,
                plan.id,
                &file.id,
                None,
                stream::iter([Ok::<_, io::Error>(&archive)]),
            )
            .await
            .unwrap();
        let inspected = manager.inspect(OWNER, plan.id, plan.version).unwrap();
        assert_eq!(inspected.selected_root.as_deref(), Some("a"));
        assert_eq!(inspected.status, ImportStatus::Blocked);
        assert_eq!(
            manager.plan_error(OWNER, plan.id).unwrap().unwrap().code,
            "DEPENDENCY_MISSING"
        );
    }

    fn pack(
        root: &Path,
        name: &str,
        kind: &str,
        scope: &[&str],
        files: &[(&str, &[u8])],
        remove: &[&str],
    ) -> PathBuf {
        let declarations: Vec<Value> = files.iter().map(|(path, bytes)| {
            json!({ "path": path, "sha256": hash(bytes), "size_bytes": bytes.len() })
        }).collect();
        let manifest = serde_json::to_vec(&json!({
            "schema_version": 1, "kind": kind, "platform": Platform::default(),
            "scope": scope, "files": declarations, "remove": remove,
        }))
        .unwrap();
        let mut entries = files.to_vec();
        entries.push(("ttw-pack.json", &manifest));
        entries.push(("saves/ignored.dat", b"ignored"));
        let archive = root.join(name);
        fs::write(&archive, zip(&entries)).unwrap();
        archive
    }

    #[tokio::test]
    async fn server_pack_accepts_declared_third_party_and_setup_requires_eula() {
        let (temp, paths, manager) = fixture();
        let mut files: Vec<_> = BaselineManifest::embedded()
            .unwrap()
            .own_dimblend_mods
            .into_iter()
            .map(|own| (format!("mods/{}.jar", own.module), jar(&own.mod_id, "")))
            .collect();
        files.push((
            "mods/new-third-party.jar".into(),
            jar("new_third_party", "[[dependencies.new_third_party]]\nmodId = \"nested_provider\"\ntype = \"required\""),
        ));
        files.push((
            "mods/library-container.jar".into(),
            zip(&[
                (
                    "META-INF/MANIFEST.MF",
                    b"Manifest-Version: 1.0\nFMLModType: LIBRARY\n",
                ),
                (
                    "META-INF/jarjar/metadata.json",
                    br#"{"jars":[{"path":"META-INF/jarjar/provider.jar"}]}"#,
                ),
                ("META-INF/jarjar/provider.jar", &jar("nested_provider", "")),
            ]),
        ));
        let files: Vec<_> = files
            .iter()
            .map(|(name, bytes)| (name.as_str(), bytes.as_slice()))
            .collect();
        let archive = pack(
            temp.path(),
            "server.zip",
            "server_pack",
            &["mods", "config", "defaultconfigs", "tacz"],
            &files,
            &[],
        );
        let plan = manager
            .plan(OWNER, local(&archive, ImportMode::Setup))
            .unwrap();
        assert_eq!(plan.status, ImportStatus::Ready, "{:?}", plan.warnings);
        assert_eq!(plan.roots[0].layout, RootLayout::ServerPack);
        assert!(
            plan.diff
                .iter()
                .any(|row| row.path == "mods/new-third-party.jar" && row.action == DiffAction::Add)
        );
        assert!(
            plan.warnings
                .iter()
                .any(|warning| warning.code == "PACK_UNDECLARED")
        );
        assert_eq!(
            manager
                .prepare_runtime(OWNER, plan.id, plan.version, false, |_, _, _| {}, |_, _| {})
                .await
                .unwrap_err()
                .code,
            "EULA_REQUIRED"
        );
        assert!(!paths.server.join("eula.txt").exists());
    }

    fn seed(paths: &DataPaths, entries: &[(&str, &[u8])]) {
        let files = entries
            .iter()
            .map(|(path, bytes)| {
                write(&paths.server, path, bytes);
                ManagedFile {
                    path: (*path).into(),
                    sha256: hash(bytes),
                    size_bytes: bytes.len() as u64,
                    mod_ids: Vec::new(),
                }
            })
            .collect();
        ManagedManifest {
            revision: 1,
            files,
            ..Default::default()
        }
        .save(&paths.manifest)
        .unwrap();
    }

    #[tokio::test]
    async fn update_pack_applies_only_declared_changes_and_reversible_rollback() {
        let (temp, paths, manager) = fixture();
        seed(
            &paths,
            &[
                ("config/replace", b"before"),
                ("config/remove", b"old"),
                ("config/keep", b"retain"),
            ],
        );
        let admin = [
            ("config/admin", &b"admin"[..]),
            ("world/level.dat", &b"world"[..]),
            ("server.properties", &b"server-port=25300"[..]),
            ("ops.json", &b"[]"[..]),
            ("whitelist.json", &b"[]"[..]),
            ("banned-ips.json", &b"[]"[..]),
        ];
        for (path, bytes) in admin {
            write(&paths.server, path, bytes);
        }
        let archive = pack(
            temp.path(),
            "update.zip",
            "update_pack",
            &["config"],
            &[("config/replace", b"after"), ("config/add", b"new")],
            &["config/remove"],
        );
        let plan = manager
            .plan(OWNER, local(&archive, ImportMode::Update))
            .unwrap();
        assert_eq!(plan.status, ImportStatus::Ready, "{:?}", plan.warnings);
        assert_eq!(
            manager
                .apply_update(OWNER, plan.id, plan.version, || ServerPhase::Running)
                .await
                .unwrap_err()
                .code,
            "STATE_CONFLICT"
        );
        let result = manager
            .apply_update(OWNER, plan.id, plan.version, || ServerPhase::Stopped)
            .await
            .unwrap();
        assert_eq!(result.revision, Some(2));
        let id = result.entry_id.unwrap();
        assert!(paths.update_backups.join(format!("{id}.zip")).is_file());
        assert!(paths.update_backups.join(format!("{id}.json")).is_file());
        assert_eq!(
            fs::read(paths.server.join("config/replace")).unwrap(),
            b"after"
        );
        assert!(!paths.server.join("config/remove").exists());
        let restored = manager
            .rollback_update(id, || ServerPhase::CrashLocked)
            .await
            .unwrap();
        assert_eq!(restored.revision, Some(3));
        assert_eq!(
            fs::read(paths.server.join("config/replace")).unwrap(),
            b"before"
        );
        assert_eq!(
            fs::read(paths.server.join("config/remove")).unwrap(),
            b"old"
        );
        assert!(!paths.server.join("config/add").exists());
        assert_eq!(
            manager
                .rollback_update(id, || ServerPhase::Stopped)
                .await
                .unwrap_err()
                .code,
            "STATE_CONFLICT"
        );
        let reapplied = manager
            .rollback_update(restored.entry_id.unwrap(), || ServerPhase::Stopped)
            .await
            .unwrap();
        assert_eq!(reapplied.revision, Some(4));
        assert_eq!(
            fs::read(paths.server.join("config/replace")).unwrap(),
            b"after"
        );
        assert_eq!(
            fs::read(paths.server.join("config/keep")).unwrap(),
            b"retain"
        );
        for (path, bytes) in admin {
            assert_eq!(fs::read(paths.server.join(path)).unwrap(), bytes);
        }
    }

    #[tokio::test]
    async fn updates_recheck_managed_baselines_and_preserve_admin_jars() {
        let (temp, paths, manager) = fixture();
        seed(&paths, &[("config/replace", b"before")]);
        let archive = pack(
            temp.path(),
            "update.zip",
            "update_pack",
            &["config"],
            &[("config/replace", b"after")],
            &[],
        );
        let plan = manager
            .plan(OWNER, local(&archive, ImportMode::Update))
            .unwrap();
        assert_eq!(plan.status, ImportStatus::Ready);
        write(&paths.server, "config/replace", b"administrator edit");
        assert_eq!(
            manager
                .apply_update(OWNER, plan.id, plan.version, || ServerPhase::Stopped)
                .await
                .unwrap_err()
                .code,
            "FILE_CONFLICT"
        );
        assert_eq!(
            fs::read(paths.server.join("config/replace")).unwrap(),
            b"administrator edit"
        );

        let admin = jar("duplicate", "version = \"1\"");
        write(&paths.server, "mods/admin.jar", &admin);
        let incoming = jar("duplicate", "version = \"2\"");
        let archive = pack(
            temp.path(),
            "mods.zip",
            "update_pack",
            &["mods"],
            &[("mods/incoming.jar", &incoming)],
            &[],
        );
        let plan = manager
            .plan(OWNER, local(&archive, ImportMode::Update))
            .unwrap();
        assert_eq!(plan.status, ImportStatus::Blocked);
        assert_eq!(
            plan.duplicates[0].choices,
            ["mods/admin.jar", "mods/incoming.jar"]
        );
        assert_eq!(
            fs::read(paths.server.join("mods/admin.jar")).unwrap(),
            admin
        );
    }

    #[test]
    fn update_pack_rejects_mutual_exclusion_and_false_digest() {
        let (temp, _, manager) = fixture();
        let archive = pack(
            temp.path(),
            "bad.zip",
            "update_pack",
            &["config"],
            &[("config/file", b"bytes")],
            &["config/file"],
        );
        assert!(
            manager
                .plan(OWNER, local(&archive, ImportMode::Update))
                .is_err()
        );

        let manifest = serde_json::to_vec(&json!({
            "schema_version":1, "kind":"update_pack", "platform":Platform::default(), "scope":["config"],
            "files":[{"path":"config/file","sha256":hash(b"other"),"size_bytes":5}],"remove":[]
        })).unwrap();
        fs::write(
            &archive,
            zip(&[("ttw-pack.json", &manifest), ("config/file", b"bytes")]),
        )
        .unwrap();
        assert_eq!(
            manager
                .plan(OWNER, local(&archive, ImportMode::Update))
                .unwrap_err()
                .code,
            "BAD_REQUEST"
        );
    }

    #[test]
    fn java_tokenizer_and_relative_production_argfile() {
        let tokens = jvm_args::tokenize(" # comment\r\n\"double spaced\" 'single\\tquoted' \"a\\\r\n   b\" \"x\\\\y\\\"z\" \"\" tail").unwrap();
        assert_eq!(
            tokens,
            [
                "double spaced",
                "single\tquoted",
                "ab",
                "x\\y\"z",
                "",
                "tail"
            ]
        );
        assert_eq!(
            jvm_args::tokenize("before abc# ignored\n\"unclosed").unwrap(),
            ["before", "unclosed"]
        );
        assert_eq!(
            jvm_args::tokenize("before \"pending\\").unwrap(),
            ["before"]
        );
        assert!(jvm_args::quote("bad\nline").is_err());
        let temp = tempfile::tempdir().unwrap();
        let module = "libraries/fixture with space/module.jar";
        let legacy = "libraries/fixture/lib.jar";
        let args = format!(
            "-p \"{module}\" # module path\n-DlegacyClassPath={legacy}\n{}\n--launchTarget forgeserver\n--fml.neoForgeVersion 21.1.249\n--fml.fmlVersion 4.0.44\n--fml.mcVersion 1.21.1\n--fml.neoFormVersion 20240808.144430\n",
            jvm_args::BOOTSTRAP
        );
        for path in [module, legacy].into_iter().chain(jvm_args::REQUIRED_JARS) {
            write(temp.path(), path, b"test");
        }
        let platform_file = if cfg!(windows) {
            "win_args.txt"
        } else {
            "unix_args.txt"
        };
        write(
            temp.path(),
            &format!("{}/{platform_file}", jvm_args::INSTALL_ARGS),
            args.as_bytes(),
        );
        let runtime = jvm_args::production_runtime(temp.path()).unwrap();
        let argfile = jvm_args::write_argfile(temp.path(), &runtime, 8192).unwrap();
        let launch = jvm_args::tokenize(&fs::read_to_string(argfile).unwrap()).unwrap();
        assert!(launch.contains(&"-Xms4096m".into()));
        assert!(launch.contains(&"-Xmx8192m".into()));
        assert!(launch.contains(&"-XX:+UseG1GC".into()));
        assert!(launch.contains(&"-DignoreList=module.jar".into()));
        assert!(launch.contains(&"-DlibraryDirectory=libraries".into()));
        assert!(launch.contains(&module.into()));
        assert_eq!(launch.last().unwrap(), "nogui");
        assert_eq!(
            fs::read_to_string(temp.path().join("legacy-classpath.txt")).unwrap(),
            format!("{legacy}\n")
        );
        assert!(
            jvm_args::parse_runtime(
                &args.replace("libraries/fixture/lib.jar", "../external.jar"),
                ':'
            )
            .is_err()
        );
    }

    #[tokio::test]
    #[ignore = "requires TTW_IMPORT_SMOKE_SOURCE and the pinned Minecraft runtime inputs"]
    async fn real_neoforge_setup_smoke() {
        use traintripworld_server_launcher::core::{
            GameSettings, LauncherConfig, Properties, Settings,
        };
        let source = PathBuf::from(
            std::env::var_os("TTW_IMPORT_SMOKE_SOURCE")
                .expect("read-only TrainTripWorld client root"),
        );
        let (temp, paths, manager) = fixture();
        let lock: Value =
            serde_json::from_str(traintripworld_server_launcher::importer::neoforge::RUNTIME_LOCK)
                .unwrap();
        let source = if std::env::var_os("TTW_IMPORT_SMOKE_SMALL").is_some() {
            let client = temp.path().join("client");
            own_jars(&client);
            write(
                &client,
                "moonlight-global-datapacks/smoke.txt",
                b"setup-only",
            );
            let installer = traintripworld_server_launcher::importer::zip::INSTALLER;
            write(
                &client,
                installer,
                &fs::read(source.join(installer)).unwrap(),
            );
            for list in lock["neoforge"]["recipe"]["libraries"]
                .as_object()
                .unwrap()
                .values()
            {
                for entry in list.as_array().unwrap() {
                    let maven = entry["downloads"]["artifact"]["path"].as_str().unwrap();
                    let relative = format!("libraries/{maven}");
                    write(
                        &client,
                        &relative,
                        &fs::read(source.join(&relative)).unwrap(),
                    );
                }
            }
            client
        } else {
            source
        };
        if let Some(seed_root) = std::env::var_os("TTW_IMPORT_SMOKE_MOJANG") {
            for name in ["server", "server_mappings"] {
                let path = lock["minecraft"][name]["path"].as_str().unwrap();
                write(
                    &paths.server,
                    path,
                    &fs::read(Path::new(&seed_root).join(path)).unwrap(),
                );
            }
        }
        let plan = manager
            .plan(OWNER, local(Path::new(&source), ImportMode::Setup))
            .unwrap();
        assert_eq!(
            plan.status,
            ImportStatus::Ready,
            "{:?}",
            manager.plan_error(OWNER, plan.id)
        );
        let runtime = manager
            .prepare_runtime(
                OWNER,
                plan.id,
                plan.version,
                true,
                |stage, bytes, total| eprintln!("{stage:?} {bytes} {total:?}"),
                |stream, line| {
                    if stream == traintripworld_server_launcher::core::LogStream::Stderr
                        || line.contains("successfully")
                        || line.contains("OFFLINE MODE")
                    {
                        eprintln!("{stream:?} {line}");
                    }
                },
            )
            .await
            .unwrap();
        assert!(runtime.reused_files > 0);
        if std::env::var_os("TTW_IMPORT_SMOKE_MOJANG").is_some() {
            assert_eq!(runtime.downloaded_bytes, 0);
        }
        let settings = Settings {
            game: GameSettings::default(),
            ram_mib: 4096,
            auto_restart: false,
        };
        manager
            .apply_setup(
                OWNER,
                plan.id,
                plan.version,
                true,
                settings,
                |_, _, _| {},
                |_, _| {},
            )
            .await
            .unwrap();
        let config = LauncherConfig::load(&paths.config).unwrap();
        assert!(config.setup_complete);
        assert_eq!(config.server.ram_mib, 4096);
        assert!(
            config
                .server
                .java_path
                .is_some_and(|path| path.is_absolute() && path.is_file())
        );
        assert!(
            traintripworld_server_launcher::core::properties::read_eula(
                &paths.server.join("eula.txt")
            )
            .unwrap()
        );
        let props = Properties::load(&paths.server.join("server.properties")).unwrap();
        assert_eq!(props.get("level-type"), Some("dimblend:rotating"));
        assert!(paths.server.join("server.args").is_file());
    }
}
