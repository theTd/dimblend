use std::collections::{BTreeMap, BTreeSet};
use std::fs;
use std::io::{self, BufRead, Cursor, Read, Write};
use std::net::{IpAddr, Ipv4Addr, SocketAddr};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::{Duration, SystemTime};

use axum::http::{HeaderMap, HeaderName, StatusCode};
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use tempfile::TempDir;
use tokio::{
    io::{AsyncBufReadExt, AsyncReadExt, AsyncWriteExt, BufReader},
    net::TcpStream,
    sync::watch,
};
use traintripworld_server_launcher::{
    app::{AppOptions, AppState},
    core::{
        BaselineManifest, DataDirLock, DataPaths, DiffAction, FileMetadata, ImportMode,
        ImportSource, ImportStatus, LauncherConfig, PlanRequest, Platform, Properties, RootLayout,
        Seq, config::WebConfig, properties::read_eula, txn::sha256_file,
    },
    importer::{ImportManager, filters::JarMetadata, java, jvm_args},
    process::{LaunchBuilder, LaunchSpec, SupervisorOptions, Timings},
    web::{
        Auth, WebEndpoint, WebState,
        headless::{IpcListener, IpcReply, IpcRequest, PanelListener, forward_ipc},
    },
};
use zip::{ZipArchive, ZipWriter, write::SimpleFileOptions};

const NEOFORGE_WIN_ARGS: &[u8] = include_bytes!("fixtures/neoforge_win_args.bin");
const NEOFORGE_UNIX_ARGS: &[u8] = include_bytes!("fixtures/neoforge_unix_args.bin");

#[test]
#[ignore = "invoked as the fake Minecraft/NeoForge server JVM by real_pack"]
fn fake_jvm_child() {
    if std::env::var_os("TTW_REAL_PACK_JVM").is_none() {
        return;
    }
    fs::create_dir_all("world").unwrap();
    let level_dat = Path::new("world/level.dat");
    if !level_dat.exists() {
        fs::write(level_dat, b"initial-world-data").unwrap();
    }

    let log = |message: &str| {
        println!(
            "[09Dec2026 12:00:00.000] [Server thread/INFO] [net.minecraft.server.MinecraftServer/]: {message}"
        );
        io::stdout().flush().unwrap();
    };

    log("Starting minecraft server version 1.21.1");
    log("Loading 168 mods");
    log(r#"Done (0.050s)! For help, type "help""#);

    for line in io::stdin().lock().lines() {
        let Ok(command) = line else { break };
        writeln!(
            fs::OpenOptions::new()
                .create(true)
                .append(true)
                .open("commands.txt")
                .unwrap(),
            "{command}"
        )
        .unwrap();
        match command.as_str() {
            "save-off" => log("Automatic saving is now disabled"),
            "save-all flush" => {
                log("ThreadedAnvilChunkStorage: All dimensions are saved");
                log("Saved the game");
            }
            "save-on" => log("Automatic saving is now enabled"),
            "save-all" => log("Saved the game"),
            "stop" => {
                log("Stopping server");
                log("ThreadedAnvilChunkStorage: All dimensions are saved");
                std::process::exit(0);
            }
            other => {
                if let Some(rest) = other.strip_prefix("say ") {
                    log(&format!("[Server] {rest}"));
                } else {
                    log(&format!("Executed: {other}"));
                }
            }
        }
    }
}

fn sha256_hex(bytes: &[u8]) -> String {
    format!("{:x}", Sha256::digest(bytes))
}

fn write_bytes(root: &Path, rel: &str, bytes: &[u8]) {
    let full = root.join(rel);
    if let Some(parent) = full.parent() {
        fs::create_dir_all(parent).unwrap();
    }
    fs::write(full, bytes).unwrap();
}

fn make_zip(entries: &[(&str, &[u8])]) -> Vec<u8> {
    let mut writer = ZipWriter::new(Cursor::new(Vec::new()));
    for (path, data) in entries {
        writer
            .start_file(
                *path,
                SimpleFileOptions::default().compression_method(zip::CompressionMethod::Deflated),
            )
            .unwrap();
        writer.write_all(data).unwrap();
    }
    writer.finish().unwrap().into_inner()
}

fn make_mod_jar(mod_id: &str, client_only: bool) -> Vec<u8> {
    let flag = if client_only {
        "clientSideOnly = true\n"
    } else {
        ""
    };
    let toml = format!(
        "modLoader = \"javafml\"\nloaderVersion = \"[4,)\"\nlicense = \"MIT\"\n{flag}[[mods]]\nmodId = \"{mod_id}\"\nversion = \"1.0.0\"\n"
    );
    make_zip(&[("META-INF/neoforge.mods.toml", toml.as_bytes())])
}

async fn ensure_java21_available(paths: &DataPaths) {
    if java::find(None, &paths.java).await.unwrap().is_some() {
        return;
    }
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let stub = paths.java.join("bin/java");
        fs::create_dir_all(stub.parent().unwrap()).unwrap();
        fs::write(
            &stub,
            "#!/bin/sh\necho '    java.specification.version = 21'\necho '    sun.arch.data.model = 64'\necho '    os.arch = amd64'\n",
        )
        .unwrap();
        fs::set_permissions(&stub, fs::Permissions::from_mode(0o700)).unwrap();
    }
    assert!(
        java::find(None, &paths.java).await.unwrap().is_some(),
        "Java 21 (host or portable stub) must be available for ProductionLaunch preflight"
    );
}

fn seed_offline_neoforge_runtime(paths: &DataPaths) {
    let win_rel = format!("{}/win_args.txt", jvm_args::INSTALL_ARGS);
    let unix_rel = format!("{}/unix_args.txt", jvm_args::INSTALL_ARGS);
    write_bytes(&paths.server, &win_rel, NEOFORGE_WIN_ARGS);
    write_bytes(&paths.server, &unix_rel, NEOFORGE_UNIX_ARGS);

    let win_rt = jvm_args::parse_runtime(std::str::from_utf8(NEOFORGE_WIN_ARGS).unwrap(), ';')
        .expect("parse win_args.txt");
    let unix_rt = jvm_args::parse_runtime(std::str::from_utf8(NEOFORGE_UNIX_ARGS).unwrap(), ':')
        .expect("parse unix_args.txt");

    let mut launch_files: BTreeSet<String> = BTreeSet::new();
    for rel in win_rt
        .modules
        .into_iter()
        .chain(win_rt.legacy)
        .chain(unix_rt.modules)
        .chain(unix_rt.legacy)
        .chain(jvm_args::REQUIRED_JARS.map(str::to_owned))
    {
        write_bytes(&paths.server, &rel, b"offline-runtime-jar");
        launch_files.insert(rel);
    }
    launch_files.insert(win_rel);
    launch_files.insert(unix_rel);

    let mut receipt = BTreeMap::new();
    for rel in &launch_files {
        let hash = sha256_file(&paths.server.join(rel)).unwrap();
        receipt.insert(rel.clone(), hash);
    }
    write_bytes(
        &paths.root,
        "runtime/neoforge-production.json",
        &serde_json::to_vec_pretty(&receipt).unwrap(),
    );
}

fn free_tcp_port() -> u16 {
    std::net::TcpListener::bind((Ipv4Addr::LOCALHOST, 0))
        .unwrap()
        .local_addr()
        .unwrap()
        .port()
}

fn target_temp_dir(prefix: &str) -> TempDir {
    let base = PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("target/test-workdir");
    fs::create_dir_all(&base).unwrap();
    tempfile::Builder::new()
        .prefix(prefix)
        .tempdir_in(base)
        .unwrap()
}

struct ApiClient {
    http: reqwest::Client,
    origin: String,
    cookie: String,
    csrf: String,
}

impl ApiClient {
    async fn bootstrap(addr: SocketAddr, token: &str) -> Self {
        let origin = format!("http://{addr}");
        let http = reqwest::Client::builder()
            .no_proxy()
            .timeout(Duration::from_secs(15))
            .build()
            .unwrap();
        let res = http
            .post(format!("{origin}/api/auth/bootstrap"))
            .header("Origin", &origin)
            .header("X-TTW-Request", "1")
            .json(&json!({ "token": token }))
            .send()
            .await
            .unwrap();
        assert_eq!(res.status(), StatusCode::OK);
        let set_cookie = res.headers()["set-cookie"].to_str().unwrap().to_owned();
        let cookie = set_cookie.split(';').next().unwrap().to_owned();
        let body: Value = res.json().await.unwrap();
        assert_eq!(body["mode"], "local");
        assert_eq!(body["auth"], "authenticated");
        let csrf = body["csrf"].as_str().unwrap().to_owned();
        Self {
            http,
            origin,
            cookie,
            csrf,
        }
    }

    async fn get_json(&self, path: &str) -> Value {
        let res = self
            .http
            .get(format!("{}{path}", self.origin))
            .header("Cookie", &self.cookie)
            .send()
            .await
            .unwrap();
        let status = res.status();
        let text = res.text().await.unwrap();
        assert_eq!(status, StatusCode::OK, "GET {path} failed: {text}");
        serde_json::from_str(&text).unwrap()
    }

    async fn post_json(&self, path: &str, body: Value) -> (StatusCode, Value) {
        let res = self
            .http
            .post(format!("{}{path}", self.origin))
            .header("Origin", &self.origin)
            .header("Cookie", &self.cookie)
            .header("X-TTW-Request", "1")
            .header("X-TTW-CSRF", &self.csrf)
            .json(&body)
            .send()
            .await
            .unwrap();
        let status = res.status();
        let text = res.text().await.unwrap();
        let parsed = serde_json::from_str(&text)
            .unwrap_or_else(|e| panic!("POST {path} ({status}) non-JSON '{text}': {e}"));
        (status, parsed)
    }

    async fn put_bytes(&self, path: &str, bytes: Vec<u8>) -> Value {
        let res = self
            .http
            .put(format!("{}{path}", self.origin))
            .header("Origin", &self.origin)
            .header("Cookie", &self.cookie)
            .header("X-TTW-Request", "1")
            .header("X-TTW-CSRF", &self.csrf)
            .header("Content-Type", "application/octet-stream")
            .header("Content-Length", bytes.len())
            .body(bytes)
            .send()
            .await
            .unwrap();
        let status = res.status();
        let text = res.text().await.unwrap();
        assert!(
            status == StatusCode::OK || status == StatusCode::CREATED,
            "PUT {path} failed ({status}): {text}"
        );
        serde_json::from_str(&text).unwrap()
    }

    async fn wait_op(&self, op_id: &str) -> Value {
        let deadline = tokio::time::Instant::now() + Duration::from_secs(20);
        loop {
            let op = self.get_json(&format!("/api/operations/{op_id}")).await;
            match op["status"].as_str() {
                Some("succeeded" | "failed" | "cancelled") => return op,
                _ => {
                    assert!(
                        tokio::time::Instant::now() < deadline,
                        "operation {op_id} timed out: {op}"
                    );
                    tokio::time::sleep(Duration::from_millis(30)).await;
                }
            }
        }
    }
}

async fn ws_open(addr: SocketAddr, cookie: &str, after: Option<Seq>) -> BufReader<TcpStream> {
    let mut conn = BufReader::new(TcpStream::connect(addr).await.unwrap());
    let query = after.map_or_else(String::new, |seq| format!("?after={seq}"));
    let origin = format!("http://{addr}");
    let opening = format!(
        "GET /ws{query} HTTP/1.1\r\nHost: {addr}\r\nOrigin: {origin}\r\n\
         Upgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\n\
         Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Protocol: ttw.v1\r\n\
         Cookie: {cookie}\r\n\r\n"
    );
    conn.get_mut().write_all(opening.as_bytes()).await.unwrap();
    let mut line = String::new();
    conn.read_line(&mut line).await.unwrap();
    assert!(line.starts_with("HTTP/1.1 101"), "{line}");
    let mut headers = HeaderMap::new();
    loop {
        line.clear();
        assert_ne!(conn.read_line(&mut line).await.unwrap(), 0);
        if line == "\r\n" {
            break;
        }
        let (name, val) = line.split_once(':').unwrap();
        headers.insert(
            HeaderName::from_bytes(name.as_bytes()).unwrap(),
            val.trim().parse().unwrap(),
        );
    }
    assert_eq!(headers["sec-websocket-protocol"], "ttw.v1");
    conn
}

async fn ws_json(conn: &mut BufReader<TcpStream>) -> Value {
    tokio::time::timeout(Duration::from_secs(5), async {
        loop {
            let flags = conn.read_u8().await.unwrap();
            let length = conn.read_u8().await.unwrap();
            assert_eq!(length & 128, 0);
            let length = match length {
                126 => conn.read_u16().await.unwrap() as u64,
                127 => conn.read_u64().await.unwrap(),
                n => n as u64,
            };
            let mut bytes = vec![0; length as usize];
            conn.read_exact(&mut bytes).await.unwrap();
            let opcode = flags & 0x0f;
            if opcode == 1 {
                return serde_json::from_slice(&bytes).unwrap();
            }
        }
    })
    .await
    .expect("timed out waiting for WS JSON frame")
}

#[tokio::test]
async fn end_to_end_http_ws_import_setup_run_backup_restore_update_and_diagnostics() {
    let _ = rustls::crypto::ring::default_provider().install_default();

    let temp = target_temp_dir("ttw-e2e-");
    let paths = DataPaths::new(temp.path().join("data")).unwrap();
    ensure_java21_available(&paths).await;
    seed_offline_neoforge_runtime(&paths);

    let port = free_tcp_port();
    let web_config = WebConfig {
        bind: IpAddr::V4(Ipv4Addr::LOCALHOST),
        port,
        ..WebConfig::default()
    };
    let endpoint = WebEndpoint::from_config(&web_config, None).unwrap();
    let panel_listener = PanelListener::bind(&endpoint, &paths, None).await.unwrap();
    let panel_addr = SocketAddr::from((Ipv4Addr::LOCALHOST, port));

    // Build a LaunchBuilder that executes 100% of real ProductionLaunch preflight & argfile
    // generation on every server start, then launches fake_jvm_child as the JVM process.
    let default_launch = SupervisorOptions::default().launch;
    let custom_launch: Arc<dyn LaunchBuilder> =
        Arc::new(move |p: &DataPaths, cfg: &LauncherConfig| {
            let real_spec = default_launch.build(p, cfg)?;
            assert_eq!(
                real_spec.args,
                vec![std::ffi::OsString::from("@server.args")]
            );
            assert!(p.server.join("server.args").is_file());
            assert!(p.server.join("legacy-classpath.txt").is_file());
            let mut fake = LaunchSpec::new(std::env::current_exe()?);
            fake.args = vec![
                "--ignored".into(),
                "--exact".into(),
                "fake_jvm_child".into(),
                "--nocapture".into(),
            ];
            fake.env = vec![("TTW_REAL_PACK_JVM".into(), "1".into())];
            fake.java_source = real_spec.java_source;
            Ok(fake)
        });

    let timings = Timings {
        poll: Duration::from_millis(10),
        ..Timings::default()
    };

    let app = AppState::open(
        paths.clone(),
        AppOptions {
            web_config: Some(web_config.clone()),
            launch: Some(custom_launch),
            timings: Some(timings),
            ..AppOptions::default()
        },
    )
    .unwrap();
    let auth = Auth::new(endpoint, None, app.password_store());
    let (shutdown_tx, shutdown_rx) = watch::channel(false);
    let web_state = WebState::new(auth.clone(), app.clone(), shutdown_rx);
    let server_task = tokio::spawn(panel_listener.serve(web_state));

    // 1. Static assets & strict Content-Security-Policy headers.
    let raw_http = reqwest::Client::builder().no_proxy().build().unwrap();
    let origin = format!("http://{panel_addr}");
    for (asset_path, expected_snippet) in [
        ("/", "TrainTripWorld"),
        ("/assets/css/tokens.css", "--"),
        ("/assets/js/app.js", "api"),
    ] {
        let res = raw_http
            .get(format!("{origin}{asset_path}"))
            .send()
            .await
            .unwrap();
        assert_eq!(res.status(), StatusCode::OK, "GET {asset_path}");
        let csp = res.headers()["content-security-policy"].to_str().unwrap();
        assert!(csp.contains("default-src 'self'"), "unexpected CSP: {csp}");
        assert!(csp.contains("script-src 'self'"), "unexpected CSP: {csp}");
        assert!(
            csp.contains("frame-ancestors 'none'"),
            "unexpected CSP: {csp}"
        );
        assert!(csp.contains("base-uri 'none'"), "unexpected CSP: {csp}");
        assert!(
            !csp.contains("unsafe-inline"),
            "CSP must forbid inline: {csp}"
        );
        assert!(!csp.contains("unsafe-eval"), "CSP must forbid eval: {csp}");
        let body = res.text().await.unwrap();
        assert!(
            body.contains(expected_snippet),
            "asset {asset_path} missing {expected_snippet}"
        );
    }

    // 2. Loopback bootstrap auth.
    let burl = auth.bootstrap_url().unwrap();
    let btoken = burl.split_once("#bootstrap=").unwrap().1.to_owned();
    let client = ApiClient::bootstrap(panel_addr, &btoken).await;

    let setup0 = client.get_json("/api/setup").await;
    assert_eq!(setup0["complete"], false);
    assert_eq!(setup0["step"], "eula");

    // 3. Browser-tree client import plan -> file uploads -> inspect -> prepare runtime -> commit setup.
    let baseline = BaselineManifest::embedded().unwrap();
    let mut upload_files: BTreeMap<String, Vec<u8>> = BTreeMap::new();
    let mut hints = Vec::new();
    for own in &baseline.own_dimblend_mods {
        let rel = format!("mods/【更新】{}-e2e.jar", own.module);
        let bytes = make_mod_jar(&own.mod_id, false);
        hints.push(json!({
            "path": rel,
            "size_bytes": bytes.len(),
            "mtime_ms": 0,
            "mod_ids": [own.mod_id],
            "metadata": FileMetadata::Known,
        }));
        upload_files.insert(rel, bytes);
    }
    let client_only_bytes = make_mod_jar("dimblend_antimoire", true);
    hints.push(json!({
        "path": "mods/dimblend_antimoire-0.3.4.jar",
        "size_bytes": client_only_bytes.len(),
        "mtime_ms": 0,
        "mod_ids": ["dimblend_antimoire"],
        "metadata": FileMetadata::ClientOnly,
    }));
    upload_files.insert(
        "mods/dimblend_antimoire-0.3.4.jar".into(),
        client_only_bytes,
    );

    let cfg_bytes = b"train_speed = 1\n".to_vec();
    hints.push(json!({
        "path": "config/ttw.toml",
        "size_bytes": cfg_bytes.len(),
        "mtime_ms": 0,
    }));
    upload_files.insert("config/ttw.toml".into(), cfg_bytes);

    let extra_bytes = b"global-datapack-v1".to_vec();
    hints.push(json!({
        "path": "moonlight-global-datapacks/pack.txt",
        "size_bytes": extra_bytes.len(),
        "mtime_ms": 0,
    }));
    upload_files.insert("moonlight-global-datapacks/pack.txt".into(), extra_bytes);

    let (status, plan_op) = client
        .post_json(
            "/api/import/plan",
            json!({
                "mode": "setup",
                "source": { "kind": "browser_tree", "files": hints }
            }),
        )
        .await;
    assert_eq!(status, StatusCode::ACCEPTED);
    let plan_done = client.wait_op(plan_op["id"].as_str().unwrap()).await;
    assert_eq!(plan_done["status"], "succeeded", "{plan_done}");
    let plan_id = plan_done["result"]["plan_id"].as_str().unwrap().to_owned();

    let plan_view = client
        .get_json(&format!("/api/import/plans/{plan_id}"))
        .await;
    assert_eq!(plan_view["status"], "await_upload");
    let required = plan_view["required"].as_array().unwrap();
    assert!(
        !required
            .iter()
            .any(|r| r["path"] == "mods/dimblend_antimoire-0.3.4.jar"),
        "client-only mod should not require upload"
    );
    for req in required {
        let file_id = req["id"].as_str().unwrap();
        let rel = req["path"].as_str().unwrap();
        let bytes = upload_files
            .get(rel)
            .unwrap_or_else(|| panic!("unexpected required upload {rel}"))
            .clone();
        let receipt = client
            .put_bytes(
                &format!("/api/import/plans/{plan_id}/files/{file_id}"),
                bytes,
            )
            .await;
        assert_eq!(receipt["id"], file_id);
    }

    let plan_after_upload = client
        .get_json(&format!("/api/import/plans/{plan_id}"))
        .await;
    let (_, inspect_op) = client
        .post_json(
            &format!("/api/import/plans/{plan_id}/inspect"),
            json!({ "version": plan_after_upload["version"] }),
        )
        .await;
    let inspect_done = client.wait_op(inspect_op["id"].as_str().unwrap()).await;
    assert_eq!(inspect_done["status"], "succeeded", "{inspect_done}");

    let ready_plan = client
        .get_json(&format!("/api/import/plans/{plan_id}"))
        .await;
    assert_eq!(ready_plan["status"], "ready");

    let (rt_status, rt_op) = client
        .post_json(
            "/api/setup/runtime",
            json!({
                "eula_accepted": true,
                "plan_id": plan_id,
                "version": ready_plan["version"]
            }),
        )
        .await;
    assert_eq!(rt_status, StatusCode::ACCEPTED, "{rt_op}");
    let rt_done = client.wait_op(rt_op["id"].as_str().unwrap()).await;
    assert_eq!(rt_done["status"], "succeeded", "{rt_done}");
    let setup_mid = client.get_json("/api/setup").await;
    assert_eq!(setup_mid["step"], "settings");

    let cfg_view = client.get_json("/api/config").await;
    let ram_mib = cfg_view["heap"]["recommended_mib"]
        .as_u64()
        .unwrap_or_else(|| cfg_view["heap"]["min_mib"].as_u64().unwrap());
    let mc_port = free_tcp_port();

    let (commit_status, commit_op) = client
        .post_json(
            "/api/setup",
            json!({
                "eula_accepted": true,
                "plan_id": plan_id,
                "version": ready_plan["version"],
                "settings": {
                    "game": {
                        "server_port": mc_port,
                        "motd": "TrainTripWorld E2E",
                        "max_players": 12,
                        "view_distance": 8,
                        "simulation_distance": 6,
                        "difficulty": "normal",
                        "online_mode": true
                    },
                    "ram_mib": ram_mib,
                    "auto_restart": false
                },
                "start_after_setup": false
            }),
        )
        .await;
    let commit_done = client.wait_op(commit_op["id"].as_str().unwrap()).await;
    assert_eq!(commit_status, StatusCode::ACCEPTED, "{commit_op}");
    assert_eq!(commit_done["status"], "succeeded", "{commit_done}");

    assert_eq!(client.get_json("/api/setup").await["complete"], true);
    assert!(read_eula(&paths.server.join("eula.txt")).unwrap());
    let props = Properties::load(&paths.server.join("server.properties")).unwrap();
    assert_eq!(props.get("level-type"), Some("dimblend:rotating"));
    assert_eq!(props.get("allow-flight"), Some("true"));
    assert_eq!(props.get("max-tick-time"), Some("120000"));
    assert_eq!(props.get("spawn-protection"), Some("0"));
    assert_eq!(
        fs::read(paths.server.join("config/ttw.toml")).unwrap(),
        b"train_speed = 1\n"
    );

    // 4. Start server via HTTP -> verify WebSocket v1 hello + console replay + live command.
    let (start_code, start_op) = client.post_json("/api/server/start", json!({})).await;
    assert_eq!(start_code, StatusCode::ACCEPTED);
    let start_done = client.wait_op(start_op["id"].as_str().unwrap()).await;
    assert_eq!(start_done["status"], "succeeded", "{start_done}");
    let running_state = client.get_json("/api/status").await;
    assert_eq!(running_state["phase"], "running");

    let mut ws = ws_open(panel_addr, &client.cookie, Some(0)).await;
    let hello = ws_json(&mut ws).await;
    assert_eq!(hello["type"], "hello");
    assert_eq!(hello["protocol"], 1);
    assert_eq!(hello["state"]["phase"], "running");

    let mut saw_boot_done = false;
    for _ in 0..40 {
        let frame = ws_json(&mut ws).await;
        if frame["type"] == "console"
            && frame["data"]["text"]
                .as_str()
                .is_some_and(|t| t.contains("For help, type \"help\""))
        {
            saw_boot_done = true;
            break;
        }
    }
    assert!(saw_boot_done, "WS after=0 should replay boot console lines");

    let (cmd_status, _) = client
        .post_json("/api/console/commands", json!({ "command": "say hello" }))
        .await;
    assert_eq!(cmd_status, StatusCode::ACCEPTED);

    let mut saw_say = false;
    for _ in 0..30 {
        let frame = ws_json(&mut ws).await;
        if frame["type"] == "console"
            && frame["data"]["text"]
                .as_str()
                .is_some_and(|t| t.contains("[Server] hello"))
        {
            saw_say = true;
            break;
        }
    }
    assert!(saw_say, "WS should stream live command output");

    // 5. Hot backup while server is running.
    let (bk_status, bk_op) = client
        .post_json(
            "/api/backups",
            json!({ "mode": "auto", "label": "车站落成备份" }),
        )
        .await;
    assert_eq!(bk_status, StatusCode::ACCEPTED);
    let bk_done = client.wait_op(bk_op["id"].as_str().unwrap()).await;
    assert_eq!(bk_done["status"], "succeeded", "{bk_done}");
    let world_backup_id = bk_done["result"]["entry_id"].as_str().unwrap().to_owned();

    // 6. Graceful stop -> corrupt world -> atomic world rollback via POST /api/backups/{id}/restore.
    let (_, stop_op) = client.post_json("/api/server/stop", json!({})).await;
    let stop_done = client.wait_op(stop_op["id"].as_str().unwrap()).await;
    assert_eq!(stop_done["status"], "succeeded", "{stop_done}");
    assert_eq!(client.get_json("/api/status").await["phase"], "stopped");

    fs::write(
        paths.server.join("world/level.dat"),
        b"corrupted-world-bytes",
    )
    .unwrap();
    let (_, restore_op) = client
        .post_json(
            &format!("/api/backups/{world_backup_id}/restore"),
            json!({ "confirm": true }),
        )
        .await;
    let restore_done = client.wait_op(restore_op["id"].as_str().unwrap()).await;
    assert_eq!(restore_done["status"], "succeeded", "{restore_done}");
    assert_eq!(
        fs::read(paths.server.join("world/level.dat")).unwrap(),
        b"initial-world-data"
    );

    // 7. Managed update pack + reversible update backup restore (preserving world).
    let updated_cfg = b"train_speed = 2\n";
    let pack_manifest = serde_json::to_vec(&json!({
        "schema_version": 1,
        "kind": "update_pack",
        "platform": Platform::default(),
        "scope": ["config"],
        "files": [{
            "path": "config/ttw.toml",
            "sha256": sha256_hex(updated_cfg),
            "size_bytes": updated_cfg.len()
        }],
        "remove": []
    }))
    .unwrap();
    let update_zip = make_zip(&[
        ("ttw-pack.json", &pack_manifest),
        ("config/ttw.toml", updated_cfg),
    ]);
    let (_, upd_plan_op) = client
        .post_json(
            "/api/import/plan",
            json!({
                "mode": "update",
                "source": {
                    "kind": "upload_zip",
                    "name": "ttw-update.zip",
                    "size_bytes": update_zip.len()
                }
            }),
        )
        .await;
    let upd_plan_done = client.wait_op(upd_plan_op["id"].as_str().unwrap()).await;
    let upd_plan_id = upd_plan_done["result"]["plan_id"]
        .as_str()
        .unwrap()
        .to_owned();
    let upd_plan_init = client
        .get_json(&format!("/api/import/plans/{upd_plan_id}"))
        .await;
    let zip_file_id = upd_plan_init["required"][0]["id"].as_str().unwrap();
    client
        .put_bytes(
            &format!("/api/import/plans/{upd_plan_id}/files/{zip_file_id}"),
            update_zip,
        )
        .await;
    let upd_after_upload = client
        .get_json(&format!("/api/import/plans/{upd_plan_id}"))
        .await;
    let (_, upd_inspect_op) = client
        .post_json(
            &format!("/api/import/plans/{upd_plan_id}/inspect"),
            json!({ "version": upd_after_upload["version"] }),
        )
        .await;
    let upd_inspect_done = client.wait_op(upd_inspect_op["id"].as_str().unwrap()).await;
    assert_eq!(
        upd_inspect_done["status"], "succeeded",
        "{upd_inspect_done}"
    );
    let upd_plan_ready = client
        .get_json(&format!("/api/import/plans/{upd_plan_id}"))
        .await;
    assert_eq!(upd_plan_ready["status"], "ready");

    let (_, apply_upd_op) = client
        .post_json(
            "/api/updates",
            json!({
                "plan_id": upd_plan_id,
                "version": upd_plan_ready["version"]
            }),
        )
        .await;
    let apply_upd_done = client.wait_op(apply_upd_op["id"].as_str().unwrap()).await;
    assert_eq!(apply_upd_done["status"], "succeeded", "{apply_upd_done}");
    assert_eq!(
        fs::read(paths.server.join("config/ttw.toml")).unwrap(),
        b"train_speed = 2\n"
    );

    let backups_list = client.get_json("/api/backups").await;
    let update_backup = backups_list["items"]
        .as_array()
        .unwrap()
        .iter()
        .find(|b| b["kind"] == "update")
        .expect("update backup entry must be listed");
    let update_backup_id = update_backup["id"].as_str().unwrap();

    let (_, rollback_upd_op) = client
        .post_json(
            &format!("/api/backups/{update_backup_id}/restore"),
            json!({ "confirm": true }),
        )
        .await;
    let rollback_upd_done = client
        .wait_op(rollback_upd_op["id"].as_str().unwrap())
        .await;
    assert_eq!(
        rollback_upd_done["status"], "succeeded",
        "{rollback_upd_done}"
    );
    assert_eq!(
        fs::read(paths.server.join("config/ttw.toml")).unwrap(),
        b"train_speed = 1\n"
    );
    assert_eq!(
        fs::read(paths.server.join("world/level.dat")).unwrap(),
        b"initial-world-data"
    );

    // 8. Export & download diagnostic ZIP bundle.
    let (_, diag_op) = client.post_json("/api/diagnostics", json!({})).await;
    let diag_done = client.wait_op(diag_op["id"].as_str().unwrap()).await;
    assert_eq!(diag_done["status"], "succeeded", "{diag_done}");
    let download_id = diag_done["result"]["download_id"].as_str().unwrap();

    let zip_res = client
        .http
        .get(format!("{origin}/api/diagnostics/{download_id}/file"))
        .header("Cookie", &client.cookie)
        .send()
        .await
        .unwrap();
    assert_eq!(zip_res.status(), StatusCode::OK);
    assert_eq!(zip_res.headers()["content-type"], "application/zip");
    let zip_bytes = zip_res.bytes().await.unwrap();
    let mut archive = ZipArchive::new(Cursor::new(zip_bytes.as_ref())).unwrap();
    let mut names = BTreeSet::new();
    for i in 0..archive.len() {
        let mut entry = archive.by_index(i).unwrap();
        let name = entry.name().to_owned();
        assert!(
            !name.starts_with("world/"),
            "diagnostic bundle must never include world data: {name}"
        );
        let mut content = Vec::new();
        entry.read_to_end(&mut content).unwrap();
        let lossy = String::from_utf8_lossy(&content);
        assert!(
            !lossy.contains(&btoken) && !lossy.contains(&client.csrf),
            "diagnostic entry {name} leaked auth tokens"
        );
        names.insert(name);
    }
    for expected in [
        "host-summary.json",
        "diagnostic-index.json",
        "launcher.redacted.toml",
        "server.properties.redacted",
        "manifest-diff.json",
    ] {
        assert!(names.contains(expected), "missing {expected} in {names:?}");
    }

    // Clean shutdown.
    assert!(app.request_graceful_shutdown().await.unwrap());
    let _ = shutdown_tx.send(true);
    drop(ws);
    server_task.await.unwrap().unwrap();
}

#[tokio::test]
async fn single_instance_lock_and_ipc_forwarding_with_app_state() {
    let _ = rustls::crypto::ring::default_provider().install_default();

    let temp = target_temp_dir("ttw-ipc-");
    let paths = DataPaths::new(temp.path().join("data")).unwrap();
    let lock = DataDirLock::acquire(&paths).unwrap();
    assert_eq!(
        DataDirLock::acquire(&paths).unwrap_err().code,
        "STATE_CONFLICT"
    );

    let ipc_listener = IpcListener::bind(&paths, &lock).unwrap();
    let web_config = WebConfig {
        bind: IpAddr::V4(Ipv4Addr::UNSPECIFIED),
        port: 39421,
        public_origin: Some("https://127.0.0.1:39421".into()),
        ..WebConfig::default()
    };
    let endpoint = WebEndpoint::from_config(&web_config, None).unwrap();
    let app = AppState::with_lock(
        paths.clone(),
        lock,
        AppOptions {
            web_config: Some(web_config),
            ..AppOptions::default()
        },
    )
    .unwrap();
    let auth = Auth::new(endpoint, None, app.password_store());

    let (shutdown_tx, shutdown_rx) = watch::channel(false);
    let (ipc_tx, mut ipc_rx) = tokio::sync::mpsc::channel(8);
    let ipc_server = tokio::spawn(ipc_listener.serve(ipc_tx, shutdown_rx));
    let worker_app = app.clone();
    let worker_auth = auth.clone();
    let worker = tokio::spawn(async move {
        while let Some(call) = ipc_rx.recv().await {
            let reply = worker_app.handle_ipc(&worker_auth, call.request).await;
            let _ = call.reply.send(reply);
        }
    });

    let focus_reply = forward_ipc(&paths, &IpcRequest::Focus).await.unwrap();
    match focus_reply {
        IpcReply::Accepted { panel_url, .. } => {
            assert_eq!(panel_url.as_deref(), Some("https://127.0.0.1:39421"));
        }
        IpcReply::Rejected { code, message_zh } => {
            panic!("unexpected focus rejection: {code}: {message_zh}")
        }
    }

    let reset_reply = forward_ipc(&paths, &IpcRequest::ResetPassword)
        .await
        .unwrap();
    match reset_reply {
        IpcReply::Accepted { setup_code, .. } => {
            assert!(
                setup_code.as_deref().is_some_and(|c| c.len() >= 20),
                "expected base64url setup code"
            );
        }
        IpcReply::Rejected { code, message_zh } => {
            panic!("unexpected reset rejection: {code}: {message_zh}")
        }
    }

    let _ = shutdown_tx.send(true);
    let _ = ipc_server.await;
    worker.abort();
}

fn dir_fingerprint(dir: &Path) -> Vec<(String, bool, u64, Option<SystemTime>)> {
    let mut rows = Vec::new();
    for entry in fs::read_dir(dir).unwrap() {
        let entry = entry.unwrap();
        let meta = fs::symlink_metadata(entry.path()).unwrap();
        rows.push((
            entry.file_name().to_string_lossy().into_owned(),
            meta.is_dir(),
            meta.len(),
            meta.modified().ok(),
        ));
    }
    rows.sort_by(|a, b| a.0.cmp(&b.0));
    rows
}

#[test]
fn readonly_real_traintripworld_pack_discovery_and_filtering() {
    let pack = Path::new(r"E:\misc\TrainTripWorld");
    if !pack.is_dir() {
        eprintln!(
            "skipping real pack test: {} is not present on this host",
            pack.display()
        );
        return;
    }

    let before_root = dir_fingerprint(pack);
    let before_mods = dir_fingerprint(&pack.join("mods"));
    let before_config = dir_fingerprint(&pack.join("config"));

    assert!(pack.join("neoforge-21.1.249-installer.jar").is_file());
    assert!(pack.join("libraries").is_dir());

    let temp = target_temp_dir("ttw-real-pack-");
    let paths = DataPaths::new(temp.path().join("data")).unwrap();
    let manager = ImportManager::new(paths).unwrap();

    let plan = manager
        .plan(
            "real-pack-session",
            PlanRequest {
                mode: ImportMode::Setup,
                source: ImportSource::LocalPath {
                    path: pack.to_string_lossy().into_owned(),
                },
                root: None,
            },
        )
        .unwrap_or_else(|err| panic!("real TrainTripWorld discovery failed: {err:?}"));

    assert_eq!(
        plan.status,
        ImportStatus::Ready,
        "expected Ready plan on real TrainTripWorld pack, got {:?}, warnings={:?}, duplicates={:?}",
        plan.status,
        plan.warnings,
        plan.duplicates
    );
    assert_eq!(plan.roots.len(), 1);
    assert_eq!(plan.roots[0].layout, RootLayout::Flat);
    assert_eq!(
        plan.selected_root.as_deref(),
        Some(plan.roots[0].id.as_str())
    );

    let baseline = BaselineManifest::embedded().unwrap();
    let added: BTreeSet<&str> = plan
        .diff
        .iter()
        .filter(|r| r.action == DiffAction::Add)
        .map(|r| r.path.as_str())
        .collect();
    let skipped: BTreeSet<&str> = plan
        .diff
        .iter()
        .filter(|r| r.action == DiffAction::Skip)
        .map(|r| r.path.as_str())
        .collect();

    let client_only: BTreeSet<_> = plan
        .warnings
        .iter()
        .filter(|w| w.code == "CLIENT_ONLY")
        .filter_map(|w| w.path.as_deref())
        .collect();
    let mut expected_client_only = BTreeSet::new();
    for entry in &baseline.exclude_client_only {
        let path = format!("mods/{}", entry.jar.file);
        if pack.join(&path).is_file() {
            expected_client_only.insert(path);
        }
    }
    expected_client_only.insert("mods/dimblend_antimoire-0.3.4.jar".to_owned());
    for path in &expected_client_only {
        assert!(
            skipped.contains(path.as_str()),
            "expected client-only JAR to be skipped: {path}"
        );
    }
    assert_eq!(
        client_only,
        expected_client_only.iter().map(String::as_str).collect()
    );

    for entry in &baseline.include_server {
        let path = format!("mods/{}", entry.file);
        if pack.join(&path).is_file() {
            assert!(added.contains(path.as_str()), "server JAR missing: {path}");
        }
    }
    for path in [
        "mods/owo-lib-neoforge-0.12.15.5-beta.1+1.21.jar",
        "mods/forgified-fabric-api-0.116.15+2.3.5+1.21.1.jar",
    ] {
        assert!(
            added.contains(path),
            "shared-library provider missing: {path}"
        );
    }
    for entry in &baseline.needs_verification {
        let path = format!("mods/{}", entry.jar.file);
        if pack.join(&path).is_file() {
            let expected = if entry.stage { &added } else { &skipped };
            assert!(
                expected.contains(path.as_str()),
                "unexpected disposition: {path}"
            );
        }
    }

    let added_jars: Vec<_> = added
        .iter()
        .filter(|path| path.starts_with("mods/"))
        .collect();
    let kept_ids: BTreeSet<_> = added_jars
        .iter()
        .flat_map(|path| JarMetadata::read(&pack.join(path)).unwrap().top_level_ids)
        .collect();
    assert_eq!(baseline.own_dimblend_mods.len(), 9);
    for own in &baseline.own_dimblend_mods {
        assert!(
            kept_ids.contains(&own.mod_id),
            "DimBlend mod missing: {}",
            own.mod_id
        );
    }
    let skipped_jars = skipped
        .iter()
        .filter(|path| path.starts_with("mods/"))
        .count();
    let on_disk = before_mods
        .iter()
        .filter(|(name, is_dir, _, _)| !is_dir && name.to_ascii_lowercase().ends_with(".jar"))
        .count();
    assert_eq!(on_disk, added_jars.len() + skipped_jars);
    eprintln!(
        "TrainTripWorld JARs: {on_disk} scanned, {} kept, {skipped_jars} skipped ({} client-only)",
        added_jars.len(),
        client_only.len(),
    );

    // Updated local dimblend builds emit MOD_HASH_CHANGED warnings rather than blocking.
    assert!(
        plan.warnings.iter().any(|w| w.code == "MOD_HASH_CHANGED"),
        "expected MOD_HASH_CHANGED warning for updated local dimblend builds: {:?}",
        plan.warnings
    );

    // Managed server directories (config/, defaultconfigs/, tacz/) must be detected & staged.
    for managed_dir in ["config/", "defaultconfigs/", "tacz/"] {
        assert!(
            added.iter().any(|p| p.starts_with(managed_dir)),
            "expected files under {managed_dir} to be staged"
        );
    }

    // Reused local libraries + bundled NeoForge installer keep runtime download estimate small
    // (only uncached server runtime inputs, well under 100 MiB).
    assert!(
        plan.estimates.reused_bytes > 0
            && plan.estimates.download_bytes.unwrap_or(0) < 100 * 1024 * 1024,
        "expected bundled libraries/installer reuse, estimates={:?}",
        plan.estimates
    );

    // Strict zero-write guarantee on E:\misc\TrainTripWorld.
    assert_eq!(
        before_root,
        dir_fingerprint(pack),
        "root directory modified!"
    );
    assert_eq!(
        before_mods,
        dir_fingerprint(&pack.join("mods")),
        "mods directory modified!"
    );
    assert_eq!(
        before_config,
        dir_fingerprint(&pack.join("config")),
        "config directory modified!"
    );
}

#[test]
fn antimoire_without_client_side_only_flag_is_hard_excluded_before_dimblend_prefix_match() {
    let temp = target_temp_dir("ttw-antimoire-");
    let client_dir = temp.path().join("client");
    // Real dimblend_antimoire-0.3.4.jar does NOT set clientSideOnly=true in neoforge.mods.toml.
    let antimoire_jar = make_mod_jar("dimblend_antimoire", false);
    write_bytes(
        &client_dir,
        "mods/【更新】dimblend_antimoire-0.3.4.jar",
        &antimoire_jar,
    );

    let paths = DataPaths::new(temp.path().join("data")).unwrap();
    let manager = ImportManager::new(paths).unwrap();
    let err = manager
        .plan(
            "antimoire-session",
            PlanRequest {
                mode: ImportMode::Setup,
                source: ImportSource::LocalPath {
                    path: client_dir.to_string_lossy().into_owned(),
                },
                root: None,
            },
        )
        .expect_err("folder with only dimblend_antimoire must not be accepted as a server pack");
    assert_eq!(err.code, "PACK_VERSION");
}

#[tokio::test]
async fn real_binary_starts_headless_serves_session_handles_ipc_and_exits_cleanly() {
    use std::process::Stdio;

    #[cfg(windows)]
    use windows_sys::Win32::System::{
        Console::{
            AllocConsole, CTRL_BREAK_EVENT, FreeConsole, GenerateConsoleCtrlEvent, GetConsoleCP,
            GetConsoleWindow,
        },
        Threading::CREATE_NEW_PROCESS_GROUP,
    };
    #[cfg(windows)]
    use windows_sys::Win32::UI::WindowsAndMessaging::{SW_HIDE, ShowWindow};

    let _ = rustls::crypto::ring::default_provider().install_default();

    struct KillOnDrop(Option<tokio::process::Child>);
    impl Drop for KillOnDrop {
        fn drop(&mut self) {
            if let Some(child) = self.0.as_mut() {
                let _ = child.start_kill();
            }
        }
    }

    let temp = target_temp_dir("ttw-bin-launch-");
    let data_dir = temp.path().join("data");
    let port = free_tcp_port();
    let bin = env!("CARGO_BIN_EXE_traintripworld-server-launcher");

    let mut command = tokio::process::Command::new(bin);
    #[cfg(windows)]
    let _console = {
        struct TestConsole(bool);
        impl Drop for TestConsole {
            fn drop(&mut self) {
                if self.0 {
                    // SAFETY: detach only from the console this test allocated.
                    unsafe { FreeConsole() };
                }
            }
        }
        // SAFETY: attach a console only when the test runner started without one.
        let allocated = unsafe {
            if GetConsoleCP() == 0 {
                assert_ne!(AllocConsole(), 0, "{}", io::Error::last_os_error());
                ShowWindow(GetConsoleWindow(), SW_HIDE);
                true
            } else {
                false
            }
        };
        command.creation_flags(CREATE_NEW_PROCESS_GROUP);
        TestConsole(allocated)
    };

    let mut child = command
        .arg("--no-tray")
        .arg("--data-dir")
        .arg(&data_dir)
        .arg("--port")
        .arg(port.to_string())
        .stdin(Stdio::null())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped())
        .spawn()
        .expect("spawn server-launcher binary");

    let stdout = child.stdout.take().expect("piped stdout");
    let stderr = child.stderr.take().expect("piped stderr");
    let stderr_task = tokio::spawn(async move {
        let mut buf = String::new();
        let mut reader = BufReader::new(stderr);
        let _ = reader.read_to_string(&mut buf).await;
        buf
    });

    let mut guard = KillOnDrop(Some(child));

    let expected_prefix = format!("http://127.0.0.1:{port}/#bootstrap=");
    let mut stdout_reader = BufReader::new(stdout);
    let mut captured_stdout = String::new();
    let deadline = tokio::time::Instant::now() + Duration::from_secs(10);
    let bootstrap_url = loop {
        let mut line = String::new();
        let remaining = deadline.saturating_duration_since(tokio::time::Instant::now());
        match tokio::time::timeout(remaining, stdout_reader.read_line(&mut line)).await {
            Ok(Ok(0)) => {
                let status = guard.0.as_mut().unwrap().wait().await.ok();
                let stderr_text = stderr_task.await.unwrap_or_default();
                panic!(
                    "launcher exited before printing bootstrap URL: status={status:?}\nstdout:\n{captured_stdout}\nstderr:\n{stderr_text}"
                );
            }
            Ok(Ok(_)) => {
                captured_stdout.push_str(&line);
                if let Some(pos) = line.find(&expected_prefix) {
                    let url = line[pos..].trim().to_owned();
                    let token = url.strip_prefix(&expected_prefix).unwrap_or("");
                    assert!(
                        token.len() >= 20,
                        "expected non-empty bootstrap token in line: {line:?}"
                    );
                    break url;
                }
            }
            Ok(Err(err)) => panic!("error reading launcher stdout: {err}"),
            Err(_) => {
                if let Some(c) = guard.0.as_mut() {
                    let _ = c.start_kill();
                    let _ = c.wait().await;
                }
                let stderr_text = stderr_task.await.unwrap_or_default();
                panic!(
                    "timed out waiting for bootstrap URL ({expected_prefix}):\nstdout:\n{captured_stdout}\nstderr:\n{stderr_text}"
                );
            }
        }
    };
    assert!(bootstrap_url.starts_with(&expected_prefix));

    // Keep draining stdout so the child never blocks on a full pipe.
    let _stdout_drain = tokio::spawn(async move {
        let mut sink = String::new();
        let _ = stdout_reader.read_to_string(&mut sink).await;
    });

    // Verify GET /api/auth/session responds 200 OK with expected local gate payload.
    let http = reqwest::Client::builder()
        .no_proxy()
        .timeout(Duration::from_secs(5))
        .build()
        .unwrap();
    let session_url = format!("http://127.0.0.1:{port}/api/auth/session");
    let mut last_err = None;
    let mut session_res = None;
    for _ in 0..20 {
        match http.get(&session_url).send().await {
            Ok(res) => {
                session_res = Some(res);
                break;
            }
            Err(err) => {
                last_err = Some(err);
                tokio::time::sleep(Duration::from_millis(50)).await;
            }
        }
    }
    let res = session_res
        .unwrap_or_else(|| panic!("GET {session_url} failed after retries: {last_err:?}"));
    assert_eq!(res.status(), StatusCode::OK);
    let body: Value = res.json().await.unwrap();
    assert_eq!(body["mode"], "local");
    assert_eq!(body["auth"], "required");

    // Verify second-instance IPC forwarding against the live daemon process.
    let second = tokio::time::timeout(
        Duration::from_secs(10),
        tokio::process::Command::new(bin)
            .arg("--no-tray")
            .arg("--data-dir")
            .arg(&data_dir)
            .arg("--port")
            .arg(port.to_string())
            .stdin(Stdio::null())
            .output(),
    )
    .await
    .expect("second-instance IPC launch timed out")
    .expect("spawn second instance");
    let second_stdout = String::from_utf8_lossy(&second.stdout);
    let second_stderr = String::from_utf8_lossy(&second.stderr);
    assert!(
        second.status.success(),
        "second-instance IPC failed: status={:?}\nstdout:\n{second_stdout}\nstderr:\n{second_stderr}",
        second.status
    );
    assert!(
        second_stdout.contains(&expected_prefix),
        "second-instance IPC did not print bootstrap URL: stdout={second_stdout:?}"
    );

    let child = guard.0.as_mut().unwrap();
    let pid = child.id().expect("child pid");
    #[cfg(unix)]
    // SAFETY: signal the launcher child started by this test.
    assert_eq!(unsafe { libc::kill(pid as libc::pid_t, libc::SIGTERM) }, 0);
    #[cfg(windows)]
    // SAFETY: target only the launcher group created for this test in our console.
    assert_ne!(
        unsafe { GenerateConsoleCtrlEvent(CTRL_BREAK_EVENT, pid) },
        0,
        "{}",
        io::Error::last_os_error()
    );

    let status = tokio::time::timeout(Duration::from_secs(10), child.wait())
        .await
        .expect("timed out waiting for graceful launcher shutdown")
        .expect("wait for child");
    let stderr_text = stderr_task.await.unwrap_or_default();
    assert_eq!(status.code(), Some(0), "stderr:\n{stderr_text}");
}
