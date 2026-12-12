#![cfg_attr(all(windows, not(debug_assertions)), windows_subsystem = "windows")]

use std::fs::{self, File, OpenOptions};
use std::path::{Path, PathBuf};
use std::process::ExitCode;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use clap::Parser;
use tokio::sync::{mpsc, watch};

use traintripworld_server_launcher::app::{AppOptions, AppState};
use traintripworld_server_launcher::core::{
    AppError, AppResult, DataDirLock, DataPaths, LauncherConfig, ServerPhase, SessionMode,
    config::WebConfig,
    paths::{check_no_links, normalize_absolute},
};
use traintripworld_server_launcher::web::{
    Auth, WebEndpoint, WebState,
    headless::{Cli, IpcCall, IpcListener, IpcReply, PanelListener, ShutdownSignal, forward_ipc},
};

#[cfg(windows)]
mod launcher_tray;

const MAX_LAUNCHER_LOG_BYTES: u64 = 4 * 1024 * 1024;

fn main() -> ExitCode {
    let _ = rustls::crypto::ring::default_provider().install_default();
    #[cfg(not(windows))]
    let cli = Cli::parse();
    #[cfg(windows)]
    let cli = {
        use windows_sys::Win32::System::Console::{ATTACH_PARENT_PROCESS, AttachConsole};

        let explicit_cli = std::env::args_os()
            .skip(1)
            .take_while(|arg| arg != "--")
            .any(|arg| arg.to_string_lossy().starts_with('-'));
        if explicit_cli {
            // Attach only to an existing console. Redirected output handles are retained.
            unsafe { AttachConsole(ATTACH_PARENT_PROCESS) };
        }
        match Cli::try_parse() {
            Ok(cli) => cli,
            Err(error) if error.use_stderr() && !explicit_cli => {
                return exit_status(launcher_tray::run(Err(error.to_string())));
            }
            Err(error) => error.exit(),
        }
    };
    exit_status(run(cli))
}

fn exit_status(result: AppResult<()>) -> ExitCode {
    match result {
        Ok(()) => ExitCode::SUCCESS,
        Err(error) => {
            eprintln!("错误 [{}]: {}", error.code, error.message_zh);
            ExitCode::FAILURE
        }
    }
}

fn run(cli: Cli) -> AppResult<()> {
    #[cfg(windows)]
    if !(cli.no_tray
        || cli.remote
        || cli.bind.is_some()
        || cli.reset_password
        || cli.port.is_some())
    {
        return launcher_tray::run(Ok(cli));
    }

    let runtime = tokio::runtime::Builder::new_multi_thread()
        .enable_all()
        .build()?;
    // Enter the Tokio runtime context before any Tokio I/O, timer, or task creation
    // (including IpcListener::bind, Supervisor, and Auth). Local resources declared
    // below drop in reverse order before `_rt_guard` and `runtime`.
    let _rt_guard = runtime.enter();

    #[cfg(windows)]
    let paths = {
        let location = traintripworld_server_launcher::web::tray_win::resolve_launcher_location(
            cli.data_dir.as_deref(),
        )?
        .ok_or_else(|| {
            traintripworld_server_launcher::core::AppError::new(
                "INVALID_PATH",
                "尚未选择数据目录，请指定 --data-dir 或先打开托盘启动器选择位置",
            )
        })?;
        DataPaths::new(location)?
    };
    #[cfg(not(windows))]
    let paths = DataPaths::from_override(cli.data_dir.as_deref())?;

    let lock = match DataDirLock::acquire(&paths) {
        Ok(lock) => lock,
        Err(error) if error.code == "STATE_CONFLICT" => {
            let request = cli.ipc_request()?;
            let reply = runtime
                .block_on(forward_ipc(&paths, &request))
                .map_err(AppError::from)?;
            return handle_forwarded_reply(reply);
        }
        Err(error) => return Err(error),
    };

    paths.create_layout()?;
    let _ = init_launcher_logging(&paths.logs);

    let (web_config, endpoint) = load_web_config(&cli, &paths)?;
    let ipc_listener = IpcListener::bind(&paths, &lock)?;
    let panel_listener =
        runtime.block_on(PanelListener::bind(&endpoint, &paths, cli.tls_files()))?;
    let fingerprint = panel_listener.fingerprint().map(str::to_owned);

    let initial_import = initial_import_path(&cli)?;
    let shutdown_signal = ShutdownSignal::new()?;
    let app_options = AppOptions {
        web_config: Some(web_config.clone()),
        ..AppOptions::default()
    };
    let app = AppState::with_lock(paths, lock, app_options)?;
    let auth = Auth::new(
        endpoint,
        web_config.password_phc.clone(),
        app.password_store(),
    );

    let initial_claim_url = if let Some(import_path) = initial_import {
        let (_, url) = runtime.block_on(app.create_cli_import(&auth, import_path))?;
        Some(url)
    } else {
        None
    };

    if let Some(url) = &initial_claim_url {
        if let Some(fp) = &fingerprint {
            println!("面板入口 {url}");
            println!("证书 SHA-256 {fp}");
            if let Some(code) = auth.issue_initial_setup_code()? {
                println!("一次性设置码 {code}");
            }
        } else {
            println!("面板入口 {url}");
        }
    } else {
        panel_listener.print_entry(&auth)?;
    }

    runtime.block_on(run_daemon(
        app,
        auth,
        ipc_listener,
        panel_listener,
        shutdown_signal,
    ))
}

fn load_web_config(cli: &Cli, paths: &DataPaths) -> AppResult<(WebConfig, WebEndpoint)> {
    let mut persisted = LauncherConfig::load(&paths.config)?;
    let (mut web_config, endpoint) = cli.web_config(persisted.web.clone())?;
    if cli.reset_password {
        if endpoint.mode() != SessionMode::Remote {
            return Err(AppError::new("STATE_CONFLICT", "当前面板使用本机令牌"));
        }
        web_config.password_phc = None;
        persisted.web = web_config.clone();
        persisted.save(&paths.config)?;
    }
    Ok((web_config, endpoint))
}

fn initial_import_path(cli: &Cli) -> AppResult<Option<PathBuf>> {
    if cli.reset_password {
        return Ok(None);
    }
    cli.import
        .as_ref()
        .or(cli.path.as_ref())
        .map(|path| normalize_absolute(path))
        .transpose()
}

async fn run_daemon(
    app: Arc<AppState>,
    auth: Auth,
    ipc_listener: IpcListener,
    panel_listener: PanelListener,
    mut shutdown: ShutdownSignal,
) -> AppResult<()> {
    let (shutdown_tx, shutdown_rx) = watch::channel(false);
    let (ipc_tx, mut ipc_rx) = mpsc::channel::<IpcCall>(16);

    let web_state = WebState::new(auth.clone(), app.clone(), shutdown_rx.clone());
    let mut panel_task = tokio::spawn(panel_listener.serve(web_state));
    let ipc_task = tokio::spawn(ipc_listener.serve(ipc_tx, shutdown_rx));

    let ipc_app = app.clone();
    let ipc_worker = tokio::spawn(async move {
        while let Some(call) = ipc_rx.recv().await {
            let reply = ipc_app.handle_ipc(&auth, call.request).await;
            let _ = call.reply.send(reply);
        }
    });

    let mut panel_finished = false;
    let mut stalled_shutdown = false;
    let result = loop {
        tokio::select! {
            res = &mut panel_task => {
                panel_finished = true;
                break panel_task_result(res);
            }
            _ = shutdown.recv() => {
                tracing::info!("收到启动器退出请求");
                match app.request_graceful_shutdown().await {
                    Ok(true) => break Ok(()),
                    Ok(false) => stalled_shutdown = true,
                    Err(error) => break Err(error),
                }
            }
            _ = wait_until_stopped(&app), if stalled_shutdown => {
                break Ok(());
            }
        }
    };

    let _ = shutdown_tx.send(true);
    let panel_result = if panel_finished {
        Ok(())
    } else {
        panel_task_result(panel_task.await)
    };
    let _ = ipc_task.await;
    ipc_worker.abort();
    let _ = ipc_worker.await;
    result.and(panel_result)
}

fn panel_task_result(result: Result<AppResult<()>, tokio::task::JoinError>) -> AppResult<()> {
    result.map_err(|error| {
        tracing::error!(%error, "HTTP 服务任务异常中断");
        AppError::new("INTERNAL", "HTTP 服务任务异常中断")
    })?
}

async fn wait_until_stopped(app: &AppState) {
    loop {
        let phase = app.supervisor().state().phase;
        if matches!(
            phase,
            ServerPhase::Unconfigured
                | ServerPhase::Stopped
                | ServerPhase::CrashLocked
                | ServerPhase::RecoveryRequired
        ) {
            return;
        }
        tokio::time::sleep(Duration::from_millis(100)).await;
    }
}

fn handle_forwarded_reply(reply: IpcReply) -> AppResult<()> {
    match reply {
        IpcReply::Accepted {
            operation_id: _,
            panel_url,
            setup_code,
        } => {
            if let Some(url) = panel_url {
                println!("面板入口 {url}");
            }
            if let Some(code) = setup_code {
                println!("一次性设置码 {code}");
            }
            Ok(())
        }
        IpcReply::Rejected { code, message_zh } => Err(AppError::new(code, message_zh)),
    }
}

fn init_launcher_logging(logs_dir: &Path) -> Option<String> {
    match try_init_launcher_logging(logs_dir) {
        Ok(()) => None,
        Err(error) => {
            let warning = format!("无法写入 launcher.log（{}）", error.message_zh);
            if tracing_subscriber::fmt()
                .with_ansi(false)
                .with_target(false)
                .with_writer(std::io::stderr)
                .try_init()
                .is_err()
            {
                eprintln!("{warning}");
            } else {
                tracing::warn!("{warning}");
            }
            Some(warning)
        }
    }
}

fn try_init_launcher_logging(logs_dir: &Path) -> AppResult<()> {
    let log_path = logs_dir.join("launcher.log");
    check_no_links(&log_path)?;
    if let Ok(meta) = fs::symlink_metadata(&log_path)
        && meta.is_file()
        && meta.len() >= MAX_LAUNCHER_LOG_BYTES
    {
        let rotated = logs_dir.join("launcher.log.1");
        if check_no_links(&rotated).is_ok() {
            let _ = fs::rename(&log_path, &rotated);
        }
    }
    let mut options = OpenOptions::new();
    options.create(true).append(true);
    #[cfg(unix)]
    {
        use std::os::unix::fs::OpenOptionsExt;
        options.mode(0o600);
    }
    let file = options.open(&log_path)?;
    let writer = SharedLogFile(Arc::new(Mutex::new(file)));
    tracing_subscriber::fmt()
        .with_ansi(false)
        .with_target(false)
        .with_writer(move || writer.clone())
        .try_init()
        .map_err(|_| AppError::new("INTERNAL", "无法初始化启动器日志"))
}
#[derive(Clone)]
struct SharedLogFile(Arc<Mutex<File>>);

impl std::io::Write for SharedLogFile {
    fn write(&mut self, buf: &[u8]) -> std::io::Result<usize> {
        let mut guard = self
            .0
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        guard.write(buf)
    }

    fn flush(&mut self) -> std::io::Result<()> {
        let mut guard = self
            .0
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        guard.flush()
    }
}
