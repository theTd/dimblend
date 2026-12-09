use std::fs;
use std::io::{self, BufRead, Read, Write};
use std::path::Path;
use std::sync::Arc;
use std::time::Duration;

use tempfile::TempDir;
use tokio::time::{Instant, sleep, timeout};
use traintripworld_server_launcher::{
    core::{AppError, DataPaths, LauncherConfig, types::*},
    process::{
        EventHub, LaunchSpec, Supervisor, SupervisorOptions, Timings,
        backup::list_world_backups,
        console::{
            MAX_CONSOLE_BYTES, MAX_CONSOLE_LINES, MAX_EVENT_FRAMES, MAX_LINE_BYTES, event_seq,
        },
        diag::{DiagnosticContext, open_diagnostic},
        errors::{RunErrors, match_error},
        platform::{
            ProcessKind, RunMarker, read_run_marker, spawn_isolated, start_token, write_run_marker,
        },
    },
};
use uuid::Uuid;

const CLIENT_CLASS_LOG: &str =
    "Attempted to load class net.minecraft.client.Minecraft for invalid dist DEDICATED_SERVER";

#[test]
#[ignore = "started as the fake JVM by the process contract"]
fn fixture_child() {
    let Ok(mode) = std::env::var("TTW_PROCESS_FIXTURE") else {
        return;
    };
    if mode == "descendant" {
        fs::write("descendant.pid", std::process::id().to_string()).unwrap();
        let limit = std::time::Instant::now() + Duration::from_secs(10);
        while !Path::new("finish-stop").exists() && std::time::Instant::now() < limit {
            std::thread::sleep(Duration::from_millis(5));
        }
        std::process::exit(0);
    }
    let log = |message: &str| {
        println!(
            "[0812月2026 12:34:56.123] [Server thread/INFO] [net.minecraft.server.MinecraftServer/]: {message}"
        );
        io::stdout().flush().unwrap();
    };
    let done = r#"Done (0.123s)! For help, type "help""#;
    log(done); // Out of order.
    log("Starting minecraft server version 1.21.1");
    log(&format!("<player> {done}")); // Chat cannot satisfy the boot gate.
    if matches!(
        mode.as_str(),
        "client-class-benign" | "client-class-boot-crash"
    ) {
        println!("{CLIENT_CLASS_LOG}");
        io::stdout().flush().unwrap();
    }
    if mode == "client-class-boot-crash" {
        println!("Caused by: InvalidDist");
        io::stdout().flush().unwrap();
        std::process::exit(12);
    }
    if mode == "gated" {
        while !Path::new("boot-ready").exists() {
            std::thread::sleep(Duration::from_millis(5));
        }
    }
    if mode != "no-boot" {
        println!("\u{1b}[32m[12:34:56] [Server thread/INFO]: {done}\u{1b}[0m");
        io::stdout().flush().unwrap();
    }
    if mode == "crash" && !Path::new("stay-up").exists() {
        eprintln!(
            "[12:34:57] [main/WARN] [mixin/]: Error loading class: optional (java.lang.ClassNotFoundException: optional)"
        );
        eprintln!("java.lang.NoClassDefFoundError: example/Required");
        eprintln!("Caused by: java.lang.ClassNotFoundException: example.Required");
        io::stderr().flush().unwrap();
        std::process::exit(12);
    }

    let mut save_on_attempts = 0;
    for command in io::stdin().lock().lines() {
        let Ok(command) = command else { break };
        writeln!(
            fs::OpenOptions::new()
                .append(true)
                .create(true)
                .open("commands.txt")
                .unwrap(),
            "{command}"
        )
        .unwrap();
        match command.as_str() {
            "crash-fixture" if mode == "client-class-runtime-crash" => {
                eprintln!("{CLIENT_CLASS_LOG}\nCaused by: InvalidDist");
                io::stderr().flush().unwrap();
                std::process::exit(12);
            }
            "reload" if mode == "client-class-benign" => log("Reload failed; keeping old data"),
            "save-all" if mode != "no-save" => log("Saved the game"),
            "save-off" => log("Automatic saving is now disabled"),
            "save-all flush" => {
                if mode == "unstable" {
                    fs::remove_file("world/level.dat").unwrap();
                }
                log("ThreadedAnvilChunkStorage: All dimensions are saved");
                log("Saved the game");
            }
            "save-on" => {
                save_on_attempts += 1;
                if mode != "no-resume" || save_on_attempts > 1 {
                    log("Automatic saving is now enabled");
                }
            }
            "stop" => {
                log("Stopping server");
                if mode == "stall" {
                    let mut child = std::process::Command::new(std::env::current_exe().unwrap())
                        .args(["--ignored", "--exact", "fixture_child", "--nocapture"])
                        .env("TTW_PROCESS_FIXTURE", "descendant")
                        .spawn()
                        .unwrap();
                    while !Path::new("finish-stop").exists() {
                        std::thread::sleep(Duration::from_millis(5));
                    }
                    child.wait().unwrap();
                }
                log("ThreadedAnvilChunkStorage: All dimensions are saved");
                std::process::exit(0);
            }
            _ => {}
        }
    }
}

fn fixture() -> (TempDir, DataPaths) {
    let target = Path::new(env!("CARGO_MANIFEST_DIR")).join("target");
    fs::create_dir_all(&target).unwrap();
    let dir = tempfile::tempdir_in(target).unwrap();
    let paths = DataPaths::new(dir.path()).unwrap();
    paths.create_layout().unwrap();
    (dir, paths)
}

fn configure(paths: &DataPaths, auto_restart: bool) {
    let mut config = LauncherConfig {
        setup_complete: true,
        ..Default::default()
    };
    config.server.auto_restart = auto_restart;
    config.save(&paths.config).unwrap();
}

fn fixture_spec(mode: &'static str) -> LaunchSpec {
    let mut spec = LaunchSpec::new(std::env::current_exe().unwrap())
        .arg("--ignored")
        .arg("--exact")
        .arg("fixture_child")
        .arg("--nocapture");
    spec.env.push(("TTW_PROCESS_FIXTURE".into(), mode.into()));
    spec
}

fn supervisor(paths: &DataPaths, mode: &'static str, timings: Timings) -> Supervisor {
    Supervisor::with_options(
        paths.clone(),
        EventHub::new(),
        SupervisorOptions {
            launch: Arc::new(move |_: &DataPaths, _: &LauncherConfig| Ok(fixture_spec(mode))),
            timings,
            ..Default::default()
        },
    )
    .unwrap()
}

fn quick() -> Timings {
    Timings {
        boot: Duration::from_secs(5),
        save_ack: Duration::from_millis(180),
        stop: Duration::from_millis(300),
        force_confirmation: Duration::from_millis(350),
        freeze_ack: Duration::from_secs(2),
        flush_ack: Duration::from_secs(2),
        resume_ack: Duration::from_millis(250),
        poll: Duration::from_millis(5),
        ..Default::default()
    }
}

async fn until<T>(mut read: impl FnMut() -> Option<T>) -> T {
    timeout(Duration::from_secs(15), async {
        loop {
            if let Some(value) = read() {
                return value;
            }
            sleep(Duration::from_millis(5)).await;
        }
    })
    .await
    .expect("contract condition timed out")
}

async fn phase(supervisor: &Supervisor, desired: ServerPhase) -> ServerState {
    until(|| {
        let state = supervisor.state();
        (state.phase == desired).then_some(state)
    })
    .await
}

async fn finish(supervisor: &Supervisor, operation: Operation) -> Operation {
    until(|| {
        supervisor.operation(operation.id).filter(|operation| {
            matches!(
                operation.status,
                OperationStatus::Succeeded | OperationStatus::Failed | OperationStatus::Cancelled
            )
        })
    })
    .await
}

async fn succeed(supervisor: &Supervisor, operation: Operation) -> Operation {
    let result = finish(supervisor, operation).await;
    assert_eq!(result.status, OperationStatus::Succeeded, "{result:?}");
    result
}

fn commands(paths: &DataPaths) -> Vec<String> {
    fs::read_to_string(paths.server.join("commands.txt"))
        .unwrap_or_default()
        .lines()
        .map(String::from)
        .collect()
}

fn world(paths: &DataPaths, level: &[u8]) {
    let world = paths.server.join("world");
    fs::create_dir_all(world.join("dimensions/test/empty")).unwrap();
    fs::write(world.join("level.dat"), level).unwrap();
    fs::write(world.join("session.lock"), "excluded").unwrap();
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn process_boot_gate_commands_restart_and_graceful_stop() {
    let (_dir, paths) = fixture();
    let supervisor = supervisor(&paths, "gated", quick());
    assert_eq!(supervisor.state().phase, ServerPhase::Unconfigured);
    assert!(supervisor.start().await.is_err());
    configure(&paths, false);
    assert_eq!(
        supervisor.refresh_config().await.unwrap().phase,
        ServerPhase::Stopped
    );

    let running = supervisor.start().await.unwrap();
    until(|| {
        let lines = supervisor
            .query_console(&ConsoleQuery::default())
            .unwrap()
            .lines;
        lines
            .iter()
            .any(|line| line.text.contains("<player> Done"))
            .then_some(())
    })
    .await;
    assert_eq!(supervisor.state().phase, ServerPhase::Starting);
    assert!(supervisor.command("list".into()).await.is_err());
    let marker = read_run_marker(&paths).unwrap().unwrap();
    assert_eq!(marker.pid, supervisor.state().pid.unwrap());
    assert_eq!(start_token(marker.pid).unwrap(), Some(marker.start_token));
    fs::write(paths.server.join("boot-ready"), []).unwrap();
    succeed(&supervisor, running).await;
    for forbidden in [
        "",
        "\nlist",
        "/STOP",
        "minecraft:stop",
        "execute run save-off",
        "save-all flush",
        "a\tb",
    ] {
        assert_eq!(
            supervisor.command(forbidden.into()).await.unwrap_err().code,
            "BAD_REQUEST"
        );
    }
    assert!(supervisor.command("演".repeat(342)).await.is_err());
    supervisor.command(" /say 世界 ".into()).await.unwrap();
    let held = supervisor.operation_lock();
    let guard = held.lock().await;
    assert!(supervisor.command("list".into()).await.is_err());
    assert!(supervisor.stop().await.is_err());
    drop(guard);

    let restart = supervisor.restart().await.unwrap();
    succeed(&supervisor, restart).await;
    assert_ne!(supervisor.state().run_id, Some(marker.run_id));
    let stop = supervisor.stop().await.unwrap();
    succeed(&supervisor, stop).await;
    assert_eq!(supervisor.state().phase, ServerPhase::Stopped);
    assert_eq!(
        commands(&paths),
        ["say 世界", "save-all", "stop", "save-all", "stop"]
    );
    assert!(read_run_marker(&paths).unwrap().is_none());
    succeed(&supervisor, supervisor.stop().await.unwrap()).await;
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn process_boot_timeout_and_missing_save_ack_take_graceful_path() {
    let (_dir, paths) = fixture();
    configure(&paths, true);
    let server = supervisor(
        &paths,
        "no-boot",
        Timings {
            boot: Duration::from_millis(400),
            ..quick()
        },
    );
    let operation = finish(&server, server.start().await.unwrap()).await;
    assert_eq!(operation.status, OperationStatus::Failed, "{operation:?}");
    assert_eq!(operation.error.unwrap().error.code, "BOOT_TIMEOUT");
    assert_eq!(server.state().phase, ServerPhase::Stopped);
    assert_eq!(commands(&paths), ["save-all", "stop"]);
    drop(server);

    let server = supervisor(&paths, "no-save", quick());
    succeed(&server, server.start().await.unwrap()).await;
    succeed(&server, server.stop().await.unwrap()).await;
    assert_eq!(server.state().error.unwrap().code, "SAVE_ACK_TIMEOUT");
    assert_eq!(commands(&paths), ["save-all", "stop", "save-all", "stop"]);
}

#[tokio::test]
async fn process_stop_cancels_boot_and_pending_automatic_restart() {
    let (_dir, paths) = fixture();
    configure(&paths, true);
    let server = supervisor(&paths, "no-boot", quick());
    let start = server.start().await.unwrap();
    until(|| server.state().pid).await;
    succeed(&server, server.stop().await.unwrap()).await;
    assert_eq!(
        finish(&server, start).await.status,
        OperationStatus::Cancelled
    );
    assert_eq!(commands(&paths), ["save-all", "stop"]);
    drop(server);

    let server = supervisor(&paths, "crash", quick());
    server.start().await.unwrap();
    phase(&server, ServerPhase::RestartWait).await;
    succeed(&server, server.stop().await.unwrap()).await;
    assert_eq!(server.state().phase, ServerPhase::Stopped);
    assert!(server.state().restart_at.is_none());
    assert!(read_run_marker(&paths).unwrap().is_none());
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn process_stalled_stop_requires_current_session_run_and_single_use_token() {
    let (_dir, paths) = fixture();
    configure(&paths, true);
    let server = supervisor(&paths, "stall", quick());
    succeed(&server, server.start().await.unwrap()).await;
    let run = server.state().run_id.unwrap();
    let session = Uuid::new_v4();
    assert!(server.prepare_force_stop(session, run).await.is_err());
    let restart = server.restart().await.unwrap();
    phase(&server, ServerPhase::StopStalled).await;
    let descendant = until(|| {
        fs::read_to_string(paths.server.join("descendant.pid"))
            .ok()
            .and_then(|pid| pid.parse::<u32>().ok())
    })
    .await;
    let descendant_token = start_token(descendant).unwrap().unwrap();
    assert_eq!(commands(&paths), ["save-all", "stop"]);
    assert!(
        server
            .prepare_force_stop(session, Uuid::new_v4())
            .await
            .is_err()
    );
    let expired = server.prepare_force_stop(session, run).await.unwrap();
    sleep(Duration::from_millis(400)).await;
    assert!(
        server
            .confirm_force_stop(session, run, expired.token)
            .await
            .is_err()
    );
    let token = server.prepare_force_stop(session, run).await.unwrap().token;
    assert!(
        server
            .confirm_force_stop(Uuid::new_v4(), run, token.clone())
            .await
            .is_err()
    );
    let operation = server
        .confirm_force_stop(session, run, token.clone())
        .await
        .unwrap();
    assert!(
        server
            .confirm_force_stop(session, run, token)
            .await
            .is_err()
    );
    succeed(&server, operation).await;
    assert_ne!(start_token(descendant).unwrap(), Some(descendant_token));
    assert_eq!(
        finish(&server, restart).await.status,
        OperationStatus::Cancelled
    );
    assert_eq!(server.state().phase, ServerPhase::Stopped);
    assert_eq!(server.state().error.unwrap().code, "FORCED_STOP");
    assert_eq!(server.state().crashes_in_window, 0);

    succeed(&server, server.start().await.unwrap()).await;
    let stop = server.stop().await.unwrap();
    phase(&server, ServerPhase::StopStalled).await;
    fs::write(paths.server.join("finish-stop"), []).unwrap();
    succeed(&server, stop).await;
    assert_eq!(server.state().phase, ServerPhase::Stopped);
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn process_crash_retry_delays_lockout_and_manual_reset() {
    let (_dir, paths) = fixture();
    configure(&paths, true);
    assert_eq!(
        Timings::default().crash_delays,
        [Duration::from_secs(10), Duration::from_secs(30)]
    );
    let delays = [Duration::from_millis(220), Duration::from_millis(480)];
    let server = supervisor(
        &paths,
        "crash",
        Timings {
            crash_delays: delays,
            ..quick()
        },
    );
    server.start().await.unwrap();
    let first = until(|| {
        let state = server.state();
        (state.phase == ServerPhase::RestartWait && state.crashes_in_window == 1).then_some(state)
    })
    .await;
    assert!(first.restart_at.is_some());
    assert!(server.start().await.is_err());
    let first_seen = Instant::now();
    until(|| {
        let state = server.state();
        (state.phase == ServerPhase::RestartWait && state.crashes_in_window == 2).then_some(())
    })
    .await;
    assert!(first_seen.elapsed() >= delays[0] - Duration::from_millis(25));
    let second_seen = Instant::now();
    let locked = phase(&server, ServerPhase::CrashLocked).await;
    assert!(second_seen.elapsed() >= delays[1] - Duration::from_millis(25));
    assert_eq!(locked.crashes_in_window, 3);
    assert_eq!(locked.error.as_ref().unwrap().code, "CRASH_LOOP");
    let evidence = locked.error.unwrap().evidence_line_seq.unwrap();
    let lines = server
        .query_console(&ConsoleQuery::default())
        .unwrap()
        .lines;
    assert!(
        lines
            .iter()
            .any(|line| line.seq == evidence && line.text.contains("NoClassDefFoundError"))
    );
    fs::write(paths.server.join("stay-up"), []).unwrap();
    succeed(&server, server.start().await.unwrap()).await;
    assert_eq!(server.state().crashes_in_window, 0);
    succeed(&server, server.stop().await.unwrap()).await;
}

#[tokio::test]
async fn process_recovery_waits_on_exact_orphan_identity_and_preflight_failure_does_not_restart() {
    let (_dir, paths) = fixture();
    configure(&paths, true);
    let spec = fixture_spec("normal");
    let mut command = tokio::process::Command::new(spec.program);
    command
        .args(spec.args)
        .envs(spec.env)
        .current_dir(&paths.server);
    let mut orphan = spawn_isolated(&mut command, ProcessKind::Game).unwrap();
    let pid = orphan.child.id().unwrap();
    let run_id = Uuid::new_v4();
    let marker = RunMarker {
        run_id,
        pid,
        start_token: start_token(pid).unwrap().unwrap(),
    };
    write_run_marker(&paths, &marker).unwrap();
    let server = supervisor(&paths, "normal", quick());
    assert_eq!(server.state().phase, ServerPhase::RecoveryRequired);
    assert!(server.start().await.is_err());
    use tokio::io::AsyncWriteExt;
    orphan
        .child
        .stdin
        .as_mut()
        .unwrap()
        .write_all(b"stop\n")
        .await
        .unwrap();
    assert!(orphan.child.wait().await.unwrap().success());
    phase(&server, ServerPhase::Stopped).await;
    assert!(read_run_marker(&paths).unwrap().is_none());
    drop(server);

    let server = Supervisor::with_options(
        paths,
        EventHub::new(),
        SupervisorOptions {
            launch: Arc::new(|_: &DataPaths, _: &LauncherConfig| {
                Err(AppError::new("PORT_IN_USE", "端口占用"))
            }),
            timings: quick(),
            ..Default::default()
        },
    )
    .unwrap();
    let operation = finish(&server, server.start().await.unwrap()).await;
    assert_eq!(operation.error.unwrap().error.code, "PORT_IN_USE");
    assert_eq!(server.state().phase, ServerPhase::Stopped);
    assert_eq!(server.state().crashes_in_window, 0);
}

#[tokio::test]
async fn process_console_pagination_ring_limits_and_reconnect_gap() {
    let (_dir, paths) = fixture();
    let server = supervisor(&paths, "normal", quick());
    let hub = server.events();
    let mut subscribed = hub.subscribe(None, None).unwrap();
    for i in 0..MAX_CONSOLE_LINES + 5 {
        hub.push_line(
            LogSource::Installer,
            LogStream::Stdout,
            None,
            None,
            format!("line {i}").as_bytes(),
        );
    }
    assert!(matches!(
        subscribed.receiver.recv().await,
        Err(tokio::sync::broadcast::error::RecvError::Lagged(_))
    ));
    assert!(matches!(
        hub.subscribe(Some(1), None).unwrap().replay[0].as_ref(),
        WsEvent::Gap { .. }
    ));
    assert!(
        matches!(hub.gap(), WsEvent::Gap { data, .. } if data.latest_seq - data.oldest_seq < MAX_EVENT_FRAMES as u64)
    );
    let end = hub.latest_seq();
    let page = hub.query(&ConsoleQuery::default()).unwrap();
    assert_eq!(page.lines.len(), 200);
    assert_eq!(end - page.oldest_seq.unwrap() + 1, MAX_CONSOLE_LINES as u64);
    assert!(page.lines.windows(2).all(|pair| pair[0].seq < pair[1].seq));
    let older = hub
        .query(&ConsoleQuery {
            before: page.next_before,
            ..Default::default()
        })
        .unwrap();
    assert!(
        older.latest_seq == page.latest_seq && older.lines.last().unwrap().seq < page.lines[0].seq
    );

    let first = hub.push_line(
        LogSource::Server,
        LogStream::Stderr,
        None,
        None,
        b"Stra\xC3\x9Fe \xff",
    );
    let second = hub.push_line(
        LogSource::Server,
        LogStream::Stdout,
        None,
        None,
        "STRASSE".as_bytes(),
    );
    let result = hub
        .query(&ConsoleQuery {
            q: Some("strasse".into()),
            source: Some(LogSource::Server),
            ..Default::default()
        })
        .unwrap();
    assert_eq!(
        result.lines.iter().map(|line| line.seq).collect::<Vec<_>>(),
        [first, second]
    );
    assert!(result.lines[0].text.contains('\u{fffd}'));
    assert!(
        hub.query(&ConsoleQuery {
            q: Some("世".repeat(129)),
            ..Default::default()
        })
        .is_err()
    );
    assert!(
        hub.query(&ConsoleQuery {
            limit: Some(0),
            ..Default::default()
        })
        .is_err()
    );
    let replay = hub.subscribe(Some(end), Some(hub.epoch())).unwrap();
    assert_eq!(
        replay
            .replay
            .iter()
            .map(|event| event_seq(event))
            .collect::<Vec<_>>(),
        [first, second]
    );
    assert!(matches!(
        hub.subscribe(Some(end), Some(Uuid::new_v4()))
            .unwrap()
            .replay[0]
            .as_ref(),
        WsEvent::Gap { .. }
    ));

    let line = vec![b'x'; MAX_LINE_BYTES + 1];
    for _ in 0..(MAX_CONSOLE_BYTES / MAX_LINE_BYTES + 10) {
        hub.push_line(LogSource::Server, LogStream::Stdout, None, None, &line);
    }
    let page = hub.query(&ConsoleQuery::default()).unwrap();
    assert!(
        page.latest_seq.unwrap() - page.oldest_seq.unwrap()
            < (MAX_CONSOLE_BYTES / MAX_LINE_BYTES) as u64
    );
    assert!(
        page.lines
            .iter()
            .all(|line| line.text.len() <= MAX_LINE_BYTES && line.text.ends_with("[已截断]"))
    );
}

#[test]
fn process_error_rules_filter_optional_mixin_and_preserve_first_evidence() {
    let benign = "[21:01:00] [main/WARN] [mixin/]: Error loading class: optional (java.lang.ClassNotFoundException: Foo)";
    assert!(match_error(benign, 1).is_none());
    for (line, code) in [
        ("UnsupportedClassVersionError", "JAVA21_REQUIRED"),
        ("No space left on device", "DISK_FULL"),
        ("FAILED TO BIND TO PORT", "PORT_IN_USE"),
        ("java.lang.OutOfMemoryError", "OUT_OF_MEMORY"),
        ("You need to agree to the EULA", "EULA_REQUIRED"),
        (
            "DuplicateModsFound and ModLoadingException",
            "DUPLICATE_MOD_ID",
        ),
        (
            "Attempted to load class net/minecraft/client/Foo",
            "CLIENT_ONLY_MOD",
        ),
        (
            "Missing or unsupported mandatory dependencies",
            "DEPENDENCY_MISSING",
        ),
        ("duplicate payload registered", "MOD_LOAD_FAILED"),
        ("Reload failed; keeping old data", "RELOAD_FAILED"),
        ("Unable to save the game", "SAVE_FAILED"),
        (
            "Unknown dimension 'dimblend:rotating'",
            "ROTATING_DIMENSION",
        ),
        ("CRASH_LOOP", "CRASH_LOOP"),
        ("STOP_STALLED", "STOP_STALLED"),
        ("Encountered an unexpected exception", "SERVER_FAILED"),
    ] {
        let card = match_error(line, 42).unwrap();
        assert_eq!(card.code, code);
        assert_eq!(card.evidence_line_seq, Some(42));
    }
    let mut run = RunErrors::default();
    run.observe(benign, 1, false);
    run.observe("NoClassDefFoundError", 3, false);
    run.observe("Caused by: ClassNotFoundException", 4, false);
    run.observe("Missing or unsupported mandatory dependencies", 2, false);
    assert_eq!(run.primary().unwrap().evidence_line_seq, Some(2));
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn process_caught_client_class_boot_log_leaves_no_error_on_clean_run() {
    let (_dir, paths) = fixture();
    configure(&paths, false);
    let server = supervisor(&paths, "client-class-benign", quick());
    let mut events = server.events().subscribe(None, None).unwrap().receiver;
    succeed(&server, server.start().await.unwrap()).await;
    assert!(phase(&server, ServerPhase::Running).await.error.is_none());
    succeed(&server, server.stop().await.unwrap()).await;
    assert!(phase(&server, ServerPhase::Stopped).await.error.is_none());

    let mut saw_boot_log = false;
    while let Ok(event) = events.try_recv() {
        match event.as_ref() {
            WsEvent::Console { data, .. } if data.text == CLIENT_CLASS_LOG => saw_boot_log = true,
            WsEvent::ErrorCard { data, .. } => panic!("unexpected error card: {data:?}"),
            _ => {}
        }
    }
    assert!(saw_boot_log);
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn process_client_class_crashes_report_the_first_matching_line() {
    for mode in ["client-class-boot-crash", "client-class-runtime-crash"] {
        let (_dir, paths) = fixture();
        configure(&paths, false);
        let server = supervisor(&paths, mode, quick());
        let start = server.start().await.unwrap();
        if mode == "client-class-boot-crash" {
            assert_eq!(finish(&server, start).await.status, OperationStatus::Failed);
        } else {
            succeed(&server, start).await;
            server.command("crash-fixture".into()).await.unwrap();
        }
        let card = until(|| {
            let state = server.state();
            (state.phase == ServerPhase::Stopped)
                .then_some(state.error)
                .flatten()
        })
        .await;
        assert_eq!(card.code, "CLIENT_ONLY_MOD", "{mode}");
        let lines = server
            .query_console(&ConsoleQuery::default())
            .unwrap()
            .lines;
        let evidence = lines
            .iter()
            .find(|line| line.text == CLIENT_CLASS_LOG)
            .unwrap();
        assert_eq!(card.evidence_line_seq, Some(evidence.seq), "{mode}");
    }
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn process_live_reload_error_surfaces_after_a_caught_boot_error() {
    let (_dir, paths) = fixture();
    configure(&paths, false);
    let server = supervisor(&paths, "client-class-benign", quick());
    succeed(&server, server.start().await.unwrap()).await;
    server.command("reload".into()).await.unwrap();
    let card = until(|| server.state().error).await;
    assert_eq!(card.code, "RELOAD_FAILED");
    assert_eq!(server.state().phase, ServerPhase::Running);
    succeed(&server, server.stop().await.unwrap()).await;
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn process_hot_backup_restores_saves_even_when_world_changes_or_ack_is_missing() {
    for mode in ["normal", "unstable", "no-resume"] {
        let (_dir, paths) = fixture();
        configure(&paths, false);
        world(&paths, b"snapshot");
        let server = supervisor(&paths, mode, quick());
        succeed(&server, server.start().await.unwrap()).await;
        let run = server.state().run_id.unwrap();
        let operation = server
            .backup(BackupMode::Auto, Some("备份".into()))
            .await
            .unwrap();
        let done = finish(&server, operation).await;
        assert_eq!(commands(&paths), ["save-off", "save-all flush", "save-on"]);
        let entries = list_world_backups(&paths).unwrap();
        if mode == "normal" {
            assert_eq!(done.status, OperationStatus::Succeeded, "{done:?}");
            assert_eq!(entries[0].id, done.result.entry_id.unwrap());
            let file =
                fs::File::open(paths.world_backups.join(format!("{}.zip", entries[0].id))).unwrap();
            let mut zip = zip::ZipArchive::new(file).unwrap();
            assert!(zip.by_name("session.lock").is_err());
            assert!(zip.by_name("dimensions/test/empty/").unwrap().is_dir());
            let mut value = String::new();
            zip.by_name("level.dat")
                .unwrap()
                .read_to_string(&mut value)
                .unwrap();
            assert_eq!(value, "snapshot");
        } else {
            assert_eq!(done.error.unwrap().error.code, "BACKUP_UNSTABLE");
            assert!(entries.is_empty());
        }
        if mode == "no-resume" {
            assert_eq!(server.state().error.unwrap().code, "SAVE_RESUME_FAILED");
            assert!(server.command("list".into()).await.is_err());
            assert!(server.backup(BackupMode::Auto, None).await.is_err());
            assert!(server.resume_saves(Uuid::new_v4()).await.is_err());
            succeed(&server, server.resume_saves(run).await.unwrap()).await;
            server.command("list".into()).await.unwrap();
            assert_eq!(
                commands(&paths)
                    .iter()
                    .filter(|command| *command == "save-on")
                    .count(),
                2
            );
        }
        succeed(&server, server.stop().await.unwrap()).await;
    }
}

#[tokio::test(flavor = "multi_thread", worker_threads = 2)]
async fn process_rollback_stops_jvm_validates_zip_and_keeps_safety_snapshot() {
    let (_dir, paths) = fixture();
    configure(&paths, true);
    world(&paths, b"original");
    let server = supervisor(&paths, "normal", quick());
    let original = succeed(
        &server,
        server.backup(BackupMode::Offline, None).await.unwrap(),
    )
    .await
    .result
    .entry_id
    .unwrap();
    world(&paths, b"changed");
    fs::write(
        paths.server.join("world/changed.dat"),
        b"keep in safety snapshot",
    )
    .unwrap();
    fs::write(paths.server.join("other.txt"), b"unchanged").unwrap();
    succeed(&server, server.start().await.unwrap()).await;
    succeed(
        &server,
        server.restore_world_backup(original).await.unwrap(),
    )
    .await;
    assert_eq!(server.state().phase, ServerPhase::Stopped);
    assert_eq!(commands(&paths), ["save-all", "stop"]);
    assert_eq!(
        fs::read(paths.server.join("world/level.dat")).unwrap(),
        b"original"
    );
    assert!(!paths.server.join("world/changed.dat").exists());
    assert_eq!(
        fs::read(paths.server.join("other.txt")).unwrap(),
        b"unchanged"
    );
    let entries = list_world_backups(&paths).unwrap();
    assert_eq!(entries.len(), 2);
    let safety = entries.iter().find(|entry| entry.id != original).unwrap();
    let file = fs::File::open(paths.world_backups.join(format!("{}.zip", safety.id))).unwrap();
    let mut zip = zip::ZipArchive::new(file).unwrap();
    assert!(zip.by_name("changed.dat").is_ok());
    drop(zip);

    fs::write(
        paths.world_backups.join(format!("{original}.zip")),
        b"corrupt",
    )
    .unwrap();
    let operation = finish(
        &server,
        server.restore_world_backup(original).await.unwrap(),
    )
    .await;
    assert_eq!(operation.error.unwrap().error.code, "BACKUP_UNSTABLE");
    assert_eq!(
        fs::read(paths.server.join("world/level.dat")).unwrap(),
        b"original"
    );
    assert_eq!(list_world_backups(&paths).unwrap().len(), 2);
}

#[tokio::test]
async fn process_diagnostic_zip_rebuilds_configuration_and_redacts_secrets() {
    let (_dir, paths) = fixture();
    let mut config = LauncherConfig::default();
    config.web.mode = SessionMode::Remote;
    config.web.password_phc = Some("$argon2id$v=19$PLANTED".into());
    config.web.public_origin = Some("https://private.internal/?token=secret-origin".into());
    config.server.java_path = Some("/home/privateuser/java".into());
    config.save(&paths.config).unwrap();
    fs::create_dir_all(paths.server.join("logs")).unwrap();
    fs::write(
        paths.server.join("logs/latest.log"),
        concat!(
            "visible startup evidence\n",
            "Authorization: Bearer header-secret\n",
            "accessToken=tag-secret\n",
            "<accessToken> tag-value\n",
            "<accessToken>\nmultiline-xml-secret\n</accessToken>\n",
            "Cookie: session=secret-cookie\n",
            "CSRF: secret-csrf\n",
            "-----BEGIN PRIVATE KEY-----\nopaque-pem-secret\n-----END PRIVATE KEY-----\n",
            "See /home/privateuser/java and 10.0.0.1, fd12::beef, node.internal\n",
            "VM Arguments:\njava_command: --username privateuser --accessToken secret-arg\n\n",
            "jwt eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiJ0ZXN0In0.C9Z2U3vEt5TkbcaK\n",
        ),
    )
    .unwrap();
    fs::write(paths.server.join("server.properties"), "max-players=12\nenable-rcon=true\nrcon.password=secret-rcon\nmotd=secret-motd\nserver-ip=10.0.0.1\nlevel-type=dimblend:rotating\n").unwrap();
    fs::write(paths.server.join("ops.json"), "secret-ops").unwrap();
    world(&paths, b"secret-world");
    let server = supervisor(&paths, "normal", quick());
    let id = succeed(
        &server,
        server
            .export_diag(DiagnosticContext::default())
            .await
            .unwrap(),
    )
    .await
    .result
    .download_id
    .unwrap();
    let file = open_diagnostic(&paths, id).unwrap();
    let mut zip = zip::ZipArchive::new(file).unwrap();
    let mut contents = String::new();
    for n in 0..zip.len() {
        let mut entry = zip.by_index(n).unwrap();
        assert!(!entry.name().contains("world/") && !entry.name().contains("ops.json"));
        entry.read_to_string(&mut contents).unwrap();
    }
    for secret in [
        "header-secret",
        "tag-secret",
        "tag-value",
        "multiline-xml-secret",
        "secret-cookie",
        "secret-csrf",
        "opaque-pem-secret",
        "privateuser",
        "10.0.0.1",
        "fd12::beef",
        "node.internal",
        "secret-arg",
        "eyJhbGci",
        "secret-rcon",
        "secret-motd",
        "secret-world",
        "secret-ops",
        "PLANTED",
        "secret-origin",
    ] {
        assert!(!contents.contains(secret), "diagnostics leaked {secret}");
    }
    assert!(contents.contains("visible startup evidence"));
    assert!(contents.contains("max-players=12"));
    assert!(contents.contains("redactions"));
}
