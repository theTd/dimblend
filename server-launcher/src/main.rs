use std::fs::{self, File, OpenOptions};
use std::path::Path;
use std::process::ExitCode;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use clap::Parser;
use tokio::sync::{mpsc, watch};

use traintripworld_server_launcher::app::{AppOptions, AppState};
use traintripworld_server_launcher::core::{
    AppError, AppResult, DataDirLock, DataPaths, LauncherConfig, ServerPhase, SessionMode,
    paths::{check_no_links, normalize_absolute},
};
use traintripworld_server_launcher::web::{
    Auth, WebState,
    headless::{Cli, IpcCall, IpcListener, IpcReply, PanelListener, ShutdownSignal, forward_ipc},
};

const MAX_LAUNCHER_LOG_BYTES: u64 = 4 * 1024 * 1024;

fn main() -> ExitCode {
    let _ = rustls::crypto::ring::default_provider().install_default();
    let cli = Cli::parse();
    match run(cli) {
        Ok(()) => ExitCode::SUCCESS,
        Err(error) => {
            eprintln!("错误 [{}]: {}", error.code, error.message_zh);
            ExitCode::FAILURE
        }
    }
}

fn run(cli: Cli) -> AppResult<()> {
    let runtime = tokio::runtime::Builder::new_multi_thread()
        .enable_all()
        .build()?;
    // Enter the Tokio runtime context before any Tokio I/O, timer, or task creation
    // (including IpcListener::bind, Supervisor, and Auth). Local resources declared
    // below drop in reverse order before `_rt_guard` and `runtime`.
    let _rt_guard = runtime.enter();

    let paths = DataPaths::from_override(cli.data_dir.as_deref())?;
    paths.create_layout()?;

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

    init_launcher_logging(&paths.logs);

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

    let ipc_listener = IpcListener::bind(&paths, &lock)?;
    let panel_listener =
        runtime.block_on(PanelListener::bind(&endpoint, &paths, cli.tls_files()))?;
    let fingerprint = panel_listener.fingerprint().map(str::to_owned);

    let initial_import = if !cli.reset_password {
        cli.import
            .as_ref()
            .or(cli.path.as_ref())
            .map(|p| normalize_absolute(p))
            .transpose()?
    } else {
        None
    };

    // Subscribe before showing the panel entry and keep the subscriptions through shutdown.
    let shutdown_signal = ShutdownSignal::new()?;
    let (_tray_shutdown_tx, tray_shutdown_rx) = mpsc::channel::<()>(2);
    let app_options = AppOptions {
        web_config: Some(web_config.clone()),
        ..AppOptions::default()
    };

    // Auth requires PasswordStore from AppState, while TrayLoop on Windows needs Auth.
    // Build a shared PasswordStore slot or build AppState after TrayLoop using a deferred
    // tray handle on Windows.
    #[cfg(windows)]
    if !cli.no_tray {
        return run_with_windows_tray(
            &runtime,
            paths,
            lock,
            web_config,
            endpoint,
            app_options,
            ipc_listener,
            panel_listener,
            fingerprint,
            initial_import,
            shutdown_signal,
            _tray_shutdown_tx,
            tray_shutdown_rx,
        );
    }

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
        tray_shutdown_rx,
        None,
    ))
}

#[cfg(windows)]
#[allow(clippy::too_many_arguments)]
fn run_with_windows_tray(
    runtime: &tokio::runtime::Runtime,
    paths: DataPaths,
    lock: DataDirLock,
    web_config: traintripworld_server_launcher::core::config::WebConfig,
    endpoint: traintripworld_server_launcher::web::WebEndpoint,
    mut app_options: AppOptions,
    ipc_listener: IpcListener,
    panel_listener: PanelListener,
    fingerprint: Option<String>,
    initial_import: Option<std::path::PathBuf>,
    shutdown_signal: ShutdownSignal,
    tray_shutdown_tx: mpsc::Sender<()>,
    tray_shutdown_rx: mpsc::Receiver<()>,
) -> AppResult<()> {
    use traintripworld_server_launcher::web::{PasswordStore, tray_win::TrayLoop};

    let deferred_store: Arc<Mutex<Option<PasswordStore>>> = Arc::new(Mutex::new(None));
    let store_slot = deferred_store.clone();
    let password_store: PasswordStore = Arc::new(move |phc| {
        let store = store_slot
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .clone()
            .ok_or_else(|| AppError::new("INTERNAL", "配置存储器尚未初始化"))?;
        store(phc)
    });

    let auth = Auth::new(endpoint, web_config.password_phc.clone(), password_store);
    let (tray_loop, tray_handle) = TrayLoop::new(auth.clone(), tray_shutdown_tx);
    app_options = app_options.with_tray(tray_handle.clone());
    let app = AppState::with_lock(paths, lock, app_options)?;
    *deferred_store
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner) = Some(app.password_store());

    let initial_url = if let Some(import_path) = initial_import {
        let (_, url) = runtime.block_on(app.create_cli_import(&auth, import_path))?;
        Some(url)
    } else {
        None
    };

    let exit_tray = tray_handle;
    let daemon = runtime.spawn(run_daemon(
        app,
        auth,
        ipc_listener,
        panel_listener,
        shutdown_signal,
        tray_shutdown_rx,
        Some(Arc::new(move || exit_tray.daemon_exited())),
    ));

    let tray_result = tray_loop.run_with_initial_url(fingerprint.as_deref(), initial_url);
    let daemon_result = runtime
        .block_on(daemon)
        .map_err(|_| AppError::new("INTERNAL", "后台守护任务异常终止"))?;
    tray_result?;
    daemon_result
}

async fn run_daemon(
    app: Arc<AppState>,
    auth: Auth,
    ipc_listener: IpcListener,
    panel_listener: PanelListener,
    mut shutdown_signal: ShutdownSignal,
    mut tray_shutdown_rx: mpsc::Receiver<()>,
    on_exit: Option<Arc<dyn Fn() + Send + Sync>>,
) -> AppResult<()> {
    let (shutdown_tx, shutdown_rx) = watch::channel(false);
    let (ipc_tx, mut ipc_rx) = mpsc::channel::<IpcCall>(16);

    let web_state = WebState::new(auth.clone(), app.clone(), shutdown_rx.clone());
    let mut panel_task = tokio::spawn(panel_listener.serve(web_state));
    let ipc_task = tokio::spawn(ipc_listener.serve(ipc_tx, shutdown_rx));

    let ipc_app = app.clone();
    let ipc_auth = auth.clone();
    let ipc_worker = tokio::spawn(async move {
        while let Some(call) = ipc_rx.recv().await {
            let reply = ipc_app.handle_ipc(&ipc_auth, call.request).await;
            let _ = call.reply.send(reply);
        }
    });

    let mut panel_finished = None;
    let mut stalled_shutdown = false;
    loop {
        tokio::select! {
            res = &mut panel_task => {
                panel_finished = Some(res);
                break;
            }
            _ = shutdown_signal.recv() => {
                tracing::info!("received OS shutdown signal");
                if app.request_graceful_shutdown().await? {
                    break;
                }
                stalled_shutdown = true;
            }
            Some(()) = tray_shutdown_rx.recv() => {
                tracing::info!("received tray quit request");
                if app.request_graceful_shutdown().await? {
                    break;
                }
                stalled_shutdown = true;
            }
            _ = wait_until_stopped(&app), if stalled_shutdown => {
                break;
            }
        }
    }

    let _ = shutdown_tx.send(true);
    let panel_result = match panel_finished {
        Some(res) => res.map_err(|_| AppError::new("INTERNAL", "HTTP 服务任务异常中断"))?,
        None => panel_task
            .await
            .map_err(|_| AppError::new("INTERNAL", "HTTP 服务任务异常中断"))?,
    };
    let _ = ipc_task.await;
    ipc_worker.abort();
    if let Some(notify) = on_exit {
        notify();
    }
    panel_result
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

fn init_launcher_logging(logs_dir: &Path) {
    let log_path = logs_dir.join("launcher.log");
    if check_no_links(&log_path).is_err() {
        return;
    }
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
    if let Ok(file) = options.open(&log_path) {
        let writer = SharedLogFile(Arc::new(Mutex::new(file)));
        let _ = tracing_subscriber::fmt()
            .with_ansi(false)
            .with_target(false)
            .with_writer(move || writer.clone())
            .try_init();
    }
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
