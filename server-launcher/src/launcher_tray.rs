use std::{
    path::{Path, PathBuf},
    sync::{Arc, Mutex, MutexGuard},
    time::Duration,
};

use rfd::{FileDialog, MessageButtons, MessageDialog, MessageDialogResult, MessageLevel};
use serde::Serialize;
use tauri::{
    AppHandle, DragDropEvent, Emitter, Manager, RunEvent, State, WebviewUrl, WebviewWindowBuilder,
    WindowEvent,
    ipc::Channel,
    menu::{Menu, MenuItem, PredefinedMenuItem},
    tray::{MouseButton, MouseButtonState, TrayIcon, TrayIconBuilder, TrayIconEvent},
    webview::NewWindowResponse,
};
use tokio::{
    sync::{OwnedMutexGuard, mpsc, oneshot, watch},
    task::JoinSet,
};
use traintripworld_server_launcher::{
    app::{AppOptions, AppState, NativePicker},
    core::{
        AppError, AppResult, DataDirLock, DataPaths, ImportMode, ImportSource, LauncherConfig,
        PickKind, PlanRequest, Seq, ServerPhase, config::WebConfig, paths::default_data_dir,
    },
    web::{
        Auth, SessionId, WebBackend, WebEndpoint, WebState,
        headless::{Cli, IpcListener, IpcReply, IpcRequest, ShutdownSignal, forward_ipc},
        socket_transport::{RpcRequest, RpcResponse, SocketClient, SocketTransport},
        tray_state::{RunningStatus, TrayState},
        tray_win::{
            GIB, PICKER_WARN_BYTES, acquire_launcher_instance, fixed_drives, launch_browser_url,
            open_folder, open_log_dir, resolve_launcher_location, save_launcher_location,
            validate_selected_location, windows_ui_path,
        },
    },
};
use uuid::Uuid;
use windows_sys::Win32::{
    Foundation::{HWND, LPARAM, LRESULT, WPARAM},
    System::Threading::GetCurrentThreadId,
    UI::{
        Shell::{DefSubclassProc, RemoveWindowSubclass, SetWindowSubclass},
        WindowsAndMessaging::{
            FindWindowExW, GetWindowThreadProcessId, PostQuitMessage, WM_ENDSESSION,
        },
    },
};

use super::{init_launcher_logging, initial_import_path, wait_until_stopped};

const TITLE: &str = "TrainTripWorld 开服器";
const MAIN: &str = "main";
const SESSION_END_WAIT: Duration = Duration::from_secs(4);

type LockedPaths = (DataPaths, DataDirLock);

#[derive(Clone)]
struct Live {
    paths: DataPaths,
    app: Arc<AppState>,
    auth: Auth,
    client: SocketClient,
    session: SessionId,
}

#[derive(Clone, Copy, Serialize)]
#[serde(rename_all = "snake_case")]
struct ForwardedImport {
    operation_id: Uuid,
    mode: ImportMode,
}

#[derive(Default)]
struct Desktop {
    tray: Mutex<TrayState>,
    logs: Mutex<Option<PathBuf>>,
    log_warning: Mutex<Option<String>>,
    backend: Mutex<Option<Arc<AppState>>>,
    live: Mutex<Option<Live>>,
    imports: Mutex<Vec<ForwardedImport>>,
    subscription: Mutex<Option<(u32, oneshot::Sender<()>)>>,
    relocation: Mutex<Option<(OwnedMutexGuard<()>, DataDirLock)>>,
}

impl Desktop {
    fn live(&self) -> AppResult<Live> {
        lock(&self.live).clone().ok_or_else(|| {
            AppError::new("INTERNAL", "本机服务尚未就绪，请查看托盘里的状态与异常详情")
        })
    }
}

#[derive(Clone)]
struct Tray {
    icon: TrayIcon,
    status: MenuItem<tauri::Wry>,
    detail: MenuItem<tauri::Wry>,
    retry: MenuItem<tauri::Wry>,
    open: MenuItem<tauri::Wry>,
    logs: MenuItem<tauri::Wry>,
    relocate: MenuItem<tauri::Wry>,
    quit: MenuItem<tauri::Wry>,
}

impl Tray {
    fn refresh(&self, desktop: &Desktop) {
        let (tip, status, detail, retry, available, quitting) = {
            let state = lock(&desktop.tray);
            let (status, detail) = state.menu_status();
            (
                state.tooltip(),
                status,
                detail,
                state.can_retry(),
                state.panel_available(),
                matches!(*state, TrayState::ShuttingDown(_)),
            )
        };
        let has_logs = lock(&desktop.logs).is_some();
        let _ = self.icon.set_tooltip(Some(tip));
        let _ = self.status.set_text(status);
        let _ = self.detail.set_text(detail);
        let _ = self.retry.set_enabled(retry);
        let _ = self.open.set_enabled(available);
        let _ = self.logs.set_enabled(has_logs);
        let _ = self.relocate.set_enabled(available && !quitting);
        let _ = self.quit.set_enabled(!quitting);
    }
}

pub fn run(cli: Result<Cli, String>) -> AppResult<()> {
    let Some(instance) = acquire_launcher_instance()? else {
        let forwarded = cli.as_ref().ok().is_some_and(|cli| {
            resolve_launcher_location(cli.data_dir.as_deref())
                .ok()
                .flatten()
                .and_then(|path| DataPaths::new(path).ok())
                .is_some_and(|paths| contact_existing(cli, &paths).is_ok())
        });
        if !forwarded {
            desktop_notice(
                "已有 TrainTripWorld 开服器正在运行，请从系统托盘打开。".into(),
                MessageLevel::Info,
            );
        }
        return Ok(());
    };
    let first = match cli.as_ref().map(preflight) {
        Ok(Ok(None)) => return Ok(()),
        Ok(Ok(Some(locked))) => Some(locked),
        Ok(Err(error)) => {
            desktop_notice(error.message_zh.clone(), MessageLevel::Error);
            return Err(error);
        }
        Err(_) => None,
    };

    let app = tauri::Builder::default()
        .manage(Desktop::default())
        .invoke_handler(tauri::generate_handler![
            ttw_socket_request,
            ttw_socket_subscribe,
            ttw_socket_unsubscribe,
            ttw_save_diagnostic,
            ttw_save_text,
            ttw_open_external,
            ttw_take_imports,
        ])
        .on_window_event(|window, event| match event {
            WindowEvent::CloseRequested { api, .. } => {
                api.prevent_close();
                let _ = window.hide();
            }
            WindowEvent::DragDrop(event) => match event {
                DragDropEvent::Enter { paths, .. } => {
                    let _ = window.emit("ttw-drag-enter", paths);
                }
                DragDropEvent::Drop { paths, .. } => {
                    let _ = window.emit("ttw-drag-drop", paths);
                }
                DragDropEvent::Leave => {
                    let _ = window.emit("ttw-drag-leave", ());
                }
                _ => {}
            },
            _ => {}
        })
        .setup(move |app| {
            if let Some((paths, _)) = &first {
                *lock(&app.state::<Desktop>().logs) = Some(paths.logs.clone());
            }
            let (retries, retry_rx) = mpsc::channel(1);
            let (quit, quit_rx) = watch::channel(false);
            let tray = create_tray(app.handle(), retries, quit.clone())?;
            tray.refresh(&app.state::<Desktop>());
            app.manage(tray);
            let handle = app.handle().clone();
            tauri::async_runtime::spawn(async move {
                let signals = match ShutdownSignal::new() {
                    Ok(mut signal) => Some(tokio::spawn(async move {
                        signal.recv().await;
                        let _ = quit.send(true);
                    })),
                    Err(error) => {
                        tracing::warn!(%error, "注册系统退出信号失败");
                        None
                    }
                };
                run_worker(handle.clone(), cli, first, retry_rx, quit_rx).await;
                if let Some(signals) = signals {
                    signals.abort();
                }
                handle.exit(0);
            });
            Ok(())
        })
        .build(tauri::generate_context!())
        .map_err(|error| {
            let error = desktop_error("无法初始化 Windows 托盘", error);
            MessageDialog::new()
                .set_title(TITLE)
                .set_level(MessageLevel::Error)
                .set_description(&error.message_zh)
                .show();
            error
        })?;

    let handle = app.handle().clone();
    let desktop = handle.state::<Desktop>();
    let session_end = SessionEndHook::install(&desktop);
    app.run_return(|handle, event| match event {
        RunEvent::ExitRequested {
            code: None, api, ..
        } => api.prevent_exit(),
        RunEvent::Exit => finish_backend(&handle.state::<Desktop>()),
        _ => {}
    });
    finish_backend(&desktop);
    drop(session_end);
    let relaunch = lock(&desktop.relocation).take().is_some();
    drop(instance);
    if relaunch {
        std::process::Command::new(std::env::current_exe()?)
            .env_remove("TTW_SERVER_DATA_DIR")
            .spawn()
            .map_err(|error| {
                let error = desktop_error("位置已保存，但无法重新打开开服器", error);
                desktop_notice(error.message_zh.clone(), MessageLevel::Error);
                error
            })?;
    }
    Ok(())
}

struct SessionEndHook<'a> {
    window: HWND,
    _desktop: &'a Desktop,
}

impl<'a> SessionEndHook<'a> {
    fn install(desktop: &'a Desktop) -> Option<Self> {
        let thread = unsafe { GetCurrentThreadId() };
        let class = windows_sys::w!("Tao Thread Event Target");
        let mut window = std::ptr::null_mut();
        loop {
            // The loop window belongs to the UI thread that built the Tauri app.
            unsafe {
                window = FindWindowExW(std::ptr::null_mut(), window, class, std::ptr::null());
                if window.is_null() {
                    return None;
                }
                if GetWindowThreadProcessId(window, std::ptr::null_mut()) == thread {
                    break;
                }
            }
        }
        // The guard removes the subclass before the borrowed Desktop can be dropped.
        let installed = unsafe {
            SetWindowSubclass(
                window,
                Some(session_end_proc),
                0,
                std::ptr::from_ref(desktop) as usize,
            )
        };
        (installed != 0).then(|| Self {
            window,
            _desktop: desktop,
        })
    }
}

impl Drop for SessionEndHook<'_> {
    fn drop(&mut self) {
        // The guard is dropped on the same thread that registered the subclass.
        unsafe { RemoveWindowSubclass(self.window, Some(session_end_proc), 0) };
    }
}

unsafe extern "system" fn session_end_proc(
    window: HWND,
    message: u32,
    wparam: WPARAM,
    lparam: LPARAM,
    _id: usize,
    desktop: usize,
) -> LRESULT {
    if message == WM_ENDSESSION && wparam != 0 {
        // Tao can receive WM_ENDSESSION inside another callback. Handle the stop
        // here and let the outer event loop dispatch Exit after it unwinds.
        finish_backend(unsafe { &*(desktop as *const Desktop) });
        unsafe { PostQuitMessage(0) };
        return 0;
    }
    unsafe { DefSubclassProc(window, message, wparam, lparam) }
}

fn finish_backend(desktop: &Desktop) {
    let Some(app) = lock(&desktop.backend).take() else {
        return;
    };
    // WM_ENDSESSION may arrive during nested UI dispatch. Poll the shutdown
    // future on the background runtime while bounding the UI thread's wait.
    let (done, wait) = std::sync::mpsc::channel();
    let task = tauri::async_runtime::spawn(async move {
        let _ = done.send(app.request_graceful_shutdown().await);
    });
    match wait.recv_timeout(SESSION_END_WAIT) {
        Ok(Ok(true)) => {}
        Ok(Ok(false)) => tracing::warn!("退出时专用服尚未停止"),
        Ok(Err(error)) => tracing::warn!(%error, "退出时无法正常停止专用服"),
        Err(error) => {
            task.abort();
            tracing::warn!(%error, "等待专用服正常退出未完成");
        }
    }
}

fn preflight(cli: &Cli) -> AppResult<Option<LockedPaths>> {
    let paths = match resolve_launcher_location(cli.data_dir.as_deref())? {
        Some(path) => DataPaths::new(path)?,
        None => {
            let import = initial_import_path(cli)?;
            let Some((paths, data_lock)) = choose_first_location(import.as_deref())? else {
                return Ok(None);
            };
            save_launcher_location(&paths.root)?;
            return Ok(Some((paths, data_lock)));
        }
    };
    match DataDirLock::acquire(&paths) {
        Ok(data_lock) => Ok(Some((paths, data_lock))),
        Err(error) if error.code == "STATE_CONFLICT" => {
            if let Err(error) = contact_existing(cli, &paths) {
                desktop_notice(error.message_zh, MessageLevel::Error);
            }
            Ok(None)
        }
        Err(error) => Err(error),
    }
}

fn choose_first_location(import_source: Option<&Path>) -> AppResult<Option<LockedPaths>> {
    let drives = fixed_drives()?;
    let recommended = match drives
        .iter()
        .filter(|drive| drive.root != Path::new("C:\\"))
        .filter(|drive| drive.available.is_some())
        .max_by_key(|drive| drive.available)
    {
        Some(drive) => drive.root.join("TrainTripWorldServer"),
        None => default_data_dir()?,
    };
    let drives_text = drives
        .iter()
        .map(|drive| match (drive.available, drive.total) {
            (Some(free), Some(total)) => format!(
                "{} 可用 {:.1} / {:.1} GiB",
                drive.root.display(),
                free as f64 / GIB as f64,
                total as f64 / GIB as f64
            ),
            _ => format!("{} 无法读取容量", drive.root.display()),
        })
        .collect::<Vec<_>>()
        .join("\n");
    let legacy = default_data_dir()?;
    let legacy_hint = if legacy.join("launcher.toml").is_file() && legacy != recommended {
        format!("\n\n如果要继续旧安装，请选择原目录：{}", legacy.display())
    } else {
        String::new()
    };
    loop {
        const USE: &str = "使用推荐位置";
        const PICK: &str = "选择其他文件夹";
        let answer = MessageDialog::new().set_title("选择开服器数据目录")
            .set_description(format!(
                "请选择专用文件夹。建议使用非 C 盘，至少预留 5 GiB 可用空间。\n\n{}\n\n推荐位置：{}{legacy_hint}",
                drives_text, recommended.display(),
            ))
            .set_buttons(MessageButtons::YesNoCancelCustom(USE.into(), PICK.into(), "退出".into()))
            .show();
        let selected = match answer {
            MessageDialogResult::Yes => accept_location(&recommended, import_source, None),
            MessageDialogResult::No => pick_location(import_source, None),
            MessageDialogResult::Custom(choice) if choice == USE => {
                accept_location(&recommended, import_source, None)
            }
            MessageDialogResult::Custom(choice) if choice == PICK => {
                pick_location(import_source, None)
            }
            _ => return Ok(None),
        };
        if selected.is_some() {
            return Ok(selected);
        }
    }
}

fn pick_location(import_source: Option<&Path>, old: Option<&DataPaths>) -> Option<LockedPaths> {
    loop {
        let mut dialog = FileDialog::new().set_title("选择开服器数据目录");
        if let Some(old) = old {
            dialog = dialog.set_directory(windows_ui_path(&old.root));
        }
        let picked = dialog.pick_folder()?;
        if let Some(paths) = accept_location(&picked, import_source, old) {
            return Some(paths);
        }
    }
}

fn accept_location(
    path: &Path,
    import_source: Option<&Path>,
    old: Option<&DataPaths>,
) -> Option<LockedPaths> {
    let result = validate_selected_location(path, import_source).and_then(|(paths, free)| {
        if let Some(old) = old {
            old.ensure_import_disjoint(path)
                .map_err(|_| AppError::new("INVALID_PATH", "新数据目录须与当前目录完全分开"))?;
        }
        Ok((paths, free))
    });
    match result {
        Ok((paths, free)) => {
            if free < PICKER_WARN_BYTES && MessageDialog::new()
                .set_title(TITLE).set_level(MessageLevel::Warning)
                .set_description(format!("所选磁盘只剩 {:.1} GiB，建议至少保留 8 GiB 给运行环境、存档和备份。仍使用此位置？", free as f64 / GIB as f64))
                .set_buttons(MessageButtons::YesNo).show() != MessageDialogResult::Yes
            {
                return None;
            }
            match DataDirLock::acquire(&paths) {
                Ok(data_lock) => Some((paths, data_lock)),
                Err(error) => {
                    desktop_notice(
                        format!("无法使用所选文件夹。{}", error.message_zh),
                        MessageLevel::Error,
                    );
                    None
                }
            }
        }
        Err(error) => {
            desktop_notice(error.message_zh, MessageLevel::Error);
            None
        }
    }
}

fn relocate_data_dir(handle: &AppHandle, quit: &watch::Sender<bool>) -> AppResult<()> {
    let desktop = handle.state::<Desktop>();
    let live = desktop.live()?;
    let operation = live.app.supervisor().operation_lock();
    let guard = operation.try_lock_owned().map_err(|_| {
        AppError::new(
            "STATE_CONFLICT",
            "请先停服，并等待正在进行的作业完成，再更换数据目录",
        )
    })?;
    let state = live.app.supervisor().state();
    if !matches!(
        state.phase,
        ServerPhase::Unconfigured | ServerPhase::Stopped | ServerPhase::CrashLocked
    ) {
        return Err(AppError::new(
            "STATE_CONFLICT",
            "请先停止服务器，再更换数据目录",
        ));
    }
    let old = &live.paths;
    let has_world = old.server.join("world").try_exists()?;
    if LauncherConfig::load(&old.config)?.setup_complete || has_world {
        const OPEN: &str = "打开旧目录";
        const SWITCH: &str = "选择新目录并重启";
        let old_path = windows_ui_path(&old.root);
        let answer = MessageDialog::new().set_title("手动搬迁服务器")
            .set_description(format!(
                "原目录：{}\n\n开服器会保留旧目录。若要继续原来的服务器，请先打开旧目录，把 server（含 world）、runtime/jre21、backups、launcher.toml 和 managed-manifest.json 复制到新目录，再回来选择新目录。切换后可在设置中重新检测 Java。也可以直接选空目录开始新的服务器。",
                old_path.display(),
            ))
            .set_buttons(MessageButtons::YesNoCancelCustom(OPEN.into(), SWITCH.into(), "取消".into()))
            .show();
        match answer {
            MessageDialogResult::Yes => return open_folder(&old_path),
            MessageDialogResult::Custom(choice) if choice == OPEN => return open_folder(&old_path),
            MessageDialogResult::No => {}
            MessageDialogResult::Custom(choice) if choice == SWITCH => {}
            _ => return Ok(()),
        }
    }
    let Some((new, new_lock)) = pick_location(None, Some(old)) else {
        return Ok(());
    };
    if *quit.borrow() {
        return Ok(());
    }
    let mut relocation = lock(&desktop.relocation);
    save_launcher_location(&new.root)?;
    *relocation = Some((guard, new_lock));
    let _ = quit.send(true);
    Ok(())
}

fn contact_existing(cli: &Cli, paths: &DataPaths) -> AppResult<()> {
    let request = cli.ipc_request()?;
    let runtime = tokio::runtime::Builder::new_current_thread()
        .enable_all()
        .build()?;
    let reply = runtime
        .block_on(forward_ipc(paths, &request))
        .map_err(|error| {
            AppError::new(
                "STATE_CONFLICT",
                format!("数据目录已锁定，无法联系已有启动器（{error}）"),
            )
        })?;
    match reply {
        IpcReply::Rejected { code, message_zh } => Err(AppError::new(code, message_zh)),
        IpcReply::Accepted {
            panel_url,
            setup_code,
            ..
        } => {
            if let Some(code) = setup_code {
                let mut notice = format!("已有开服器正在运行。\n一次性设置码：{code}");
                if let Some(url) = panel_url {
                    notice.push_str(&format!("\n面板入口：{url}"));
                }
                desktop_notice(notice, MessageLevel::Info);
            } else if let Some(url) = panel_url
                && let Err(error) = ttw_open_external(&url)
            {
                desktop_notice(
                    format!("{}\n面板入口：{url}", error.message_zh),
                    MessageLevel::Error,
                );
            }
            Ok(())
        }
    }
}

fn create_tray(
    app: &AppHandle,
    retries: mpsc::Sender<()>,
    quit: watch::Sender<bool>,
) -> tauri::Result<Tray> {
    let status = MenuItem::with_id(app, "status", "状态：启动中", false, None::<&str>)?;
    let detail = MenuItem::with_id(app, "detail", "正在准备主窗口", false, None::<&str>)?;
    let open = MenuItem::with_id(app, "open", "打开主窗口", false, None::<&str>)?;
    let details = MenuItem::with_id(app, "details", "查看状态与异常详情", true, None::<&str>)?;
    let retry = MenuItem::with_id(app, "retry", "重试启动", false, None::<&str>)?;
    let logs = MenuItem::with_id(app, "logs", "打开日志目录", false, None::<&str>)?;
    let relocate = MenuItem::with_id(app, "relocate", "更换数据目录…", false, None::<&str>)?;
    let exit = MenuItem::with_id(app, "exit", "退出启动器", true, None::<&str>)?;
    let separator = PredefinedMenuItem::separator(app)?;
    let menu = Menu::with_items(
        app,
        &[
            &status, &detail, &separator, &open, &details, &retry, &logs, &relocate, &exit,
        ],
    )?;
    let icon = match app.default_window_icon() {
        Some(icon) => icon.clone(),
        None => tauri::image::Image::from_bytes(include_bytes!("../assets/tray.ico"))?,
    };
    let builder = TrayIconBuilder::new()
        .icon(icon)
        .tooltip("TrainTripWorld 启动器 · 启动中")
        .menu(&menu)
        .show_menu_on_left_click(false)
        .on_menu_event(move |handle, event| match event.id().as_ref() {
            "open" => focus_or_details(handle),
            "details" => show_details(handle),
            "retry" => {
                let _ = retries.try_send(());
            }
            "logs" => {
                let logs = lock(&handle.state::<Desktop>().logs).clone();
                if let Some(logs) = logs
                    && let Err(error) = open_log_dir(&logs)
                {
                    show_message(error.message_zh, MessageLevel::Error);
                }
            }
            "relocate" => {
                let handle = handle.clone();
                let quit = quit.clone();
                tauri::async_runtime::spawn_blocking(move || {
                    if let Err(error) = relocate_data_dir(&handle, &quit) {
                        desktop_notice(error.message_zh, MessageLevel::Error);
                    }
                });
            }
            "exit" => {
                let _ = quit.send(true);
            }
            _ => {}
        })
        .on_tray_icon_event(|tray, event| {
            if matches!(
                event,
                TrayIconEvent::Click {
                    button: MouseButton::Left,
                    button_state: MouseButtonState::Up,
                    ..
                } | TrayIconEvent::DoubleClick {
                    button: MouseButton::Left,
                    ..
                }
            ) {
                focus_or_details(tray.app_handle());
            }
        });
    Ok(Tray {
        icon: builder.build(app)?,
        status,
        detail,
        retry,
        open,
        logs,
        relocate,
        quit: exit,
    })
}

fn show_message(text: String, level: MessageLevel) {
    tauri::async_runtime::spawn_blocking(move || desktop_notice(text, level));
}

fn desktop_notice(text: String, level: MessageLevel) {
    MessageDialog::new()
        .set_title(TITLE)
        .set_level(level)
        .set_description(text)
        .show();
}

fn show_details(handle: &AppHandle) {
    let desktop = handle.state::<Desktop>();
    let logs = lock(&desktop.logs).clone();
    let (mut detail, failed) = {
        let state = lock(&desktop.tray);
        (
            state.details(logs.as_deref()),
            matches!(*state, TrayState::Error(_)),
        )
    };
    if let Some(root) = logs.as_deref().and_then(Path::parent) {
        detail.push_str(&format!("\n数据目录：{}", windows_ui_path(root).display()));
    }
    if let Ok(live) = desktop.live() {
        match live.app.java_status() {
            Ok(java) => {
                let version = java
                    .major
                    .map_or_else(|| "尚未检测到版本".into(), |major| format!("版本 {major}"));
                let path = java.path.as_deref().map(windows_ui_path);
                let status = match java.usable {
                    Some(true) => "（检测通过）",
                    Some(false) => "（检测未通过）",
                    None => "",
                };
                detail.push_str(&format!("\nJava：{version}{status}"));
                if let Some(path) = path {
                    detail.push_str(&format!("\nJava 路径：{}", path.display()));
                }
            }
            Err(_) => detail.push_str("\nJava：配置无法读取"),
        }
    }
    if let Some(warning) = lock(&desktop.log_warning).as_deref() {
        detail.push_str(&format!("\n日志警告：{warning}"));
    }
    show_message(
        detail,
        if failed {
            MessageLevel::Error
        } else {
            MessageLevel::Info
        },
    );
}

fn focus_or_details(handle: &AppHandle) {
    if focus_window(handle).is_err() {
        show_details(handle);
    }
}

fn focus_window(handle: &AppHandle) -> AppResult<()> {
    let window = handle
        .get_webview_window(MAIN)
        .ok_or_else(|| AppError::new("INTERNAL", "主窗口尚未就绪"))?;
    window
        .show()
        .and_then(|_| window.unminimize())
        .and_then(|_| window.set_focus())
        .map_err(|error| desktop_error("无法打开主窗口", error))
}

fn create_window(handle: &AppHandle, data_dir: PathBuf) -> AppResult<()> {
    if handle.get_webview_window(MAIN).is_some() {
        return focus_window(handle);
    }

    WebviewWindowBuilder::new(handle, MAIN, WebviewUrl::App("index.html".into()))
        .title(TITLE)
        .inner_size(1160.0, 780.0)
        .min_inner_size(860.0, 600.0)
        .center()
        .data_directory(windows_ui_path(&data_dir))
        .on_navigation(|url| {
            url.scheme() == "http"
                && url.host_str() == Some("tauri.localhost")
                && url.port().is_none()
        })
        .on_new_window(|url, _| {
            if let Err(error) = open_external(&url) {
                show_message(error.message_zh, MessageLevel::Error);
            }
            NewWindowResponse::Deny
        })
        .build()
        .map_err(|error| {
            desktop_error(
                "无法创建主窗口，请检查 Microsoft Edge WebView2 Runtime",
                error,
            )
        })?;
    Ok(())
}

async fn run_worker(
    handle: AppHandle,
    cli: Result<Cli, String>,
    mut first: Option<LockedPaths>,
    mut retry: mpsc::Receiver<()>,
    mut quit: watch::Receiver<bool>,
) {
    let desktop = handle.state::<Desktop>();
    let tray = handle.state::<Tray>();
    let mut live = None;
    let mut logged = false;
    let mut import_pending = true;
    loop {
        if *quit.borrow() {
            return;
        }
        let result = async {
            let cli = cli
                .as_ref()
                .map_err(|detail| AppError::new("INVALID_SETTINGS", detail.clone()))?;
            if live.is_none() {
                let locked = match first.take() {
                    Some(locked) => locked,
                    None => tokio::task::block_in_place(|| preflight(cli))?.ok_or_else(|| {
                        AppError::new("STATE_CONFLICT", "已有启动器接收了请求，请使用已有窗口")
                    })?,
                };
                let (paths, data_lock) = locked;
                *lock(&desktop.logs) = Some(paths.logs.clone());
                paths.create_layout()?;
                if !logged {
                    *lock(&desktop.log_warning) = init_launcher_logging(&paths.logs);
                    logged = true;
                }
                let backend = start_backend(&handle, paths, data_lock, cli)?;
                *lock(&desktop.backend) = Some(backend.app.clone());
                live = Some(backend);
            }
            let backend = live.as_ref().expect("backend started");
            let initial_import = if import_pending {
                import_pending = false;
                initial_import_path(cli)?
            } else {
                None
            };
            run_services(&handle, backend, initial_import, quit.clone()).await
        }
        .await;
        match result {
            Ok(()) => return,
            Err(error) => {
                tracing::error!(%error, "桌面启动器发生异常");
                let logs = lock(&desktop.logs).clone();
                lock(&desktop.tray).fail(error, "启动器主窗口或本机服务发生异常", logs);
                tray.refresh(&desktop);
            }
        }

        tokio::select! {
            _ = async { let _ = quit.wait_for(|quit| *quit).await; } => {
                if let Some(live) = &live {
                    match live.app.request_graceful_shutdown().await {
                        Ok(true) => {}
                        Ok(false) => wait_until_stopped(&live.app).await,
                        Err(error) => {
                            show_message(error.message_zh, MessageLevel::Error);
                            wait_until_stopped(&live.app).await;
                        }
                    }
                }
                return;
            }
            next = retry.recv() => {
                if next.is_none() { return; }
                lock(&desktop.tray).retry();
                tray.refresh(&desktop);
            }
        }
    }
}

fn start_backend(
    handle: &AppHandle,
    paths: DataPaths,
    data_lock: DataDirLock,
    cli: &Cli,
) -> AppResult<Live> {
    if cli.public_origin.is_some() || cli.tls_cert.is_some() {
        return Err(AppError::new(
            "INVALID_SETTINGS",
            "远程面板参数需要同时指定 --remote、--bind 或 --no-tray",
        ));
    }
    let web_config = LauncherConfig::load(&paths.config)?.web;
    // The desktop session has no browser authority. Keep saved HTTP settings
    // available for a later explicit headless invocation.
    let endpoint = WebEndpoint::from_config(&WebConfig::default(), None)?;
    let app = AppState::with_lock(
        paths.clone(),
        data_lock,
        AppOptions {
            web_config: Some(web_config),
            picker: Some(native_picker(handle.clone())),
            ..AppOptions::default()
        },
    )?;
    let auth = Auth::new(endpoint, None, app.password_store());
    Ok(Live {
        client: SocketClient::for_paths(&paths)?,
        session: SessionId(Uuid::new_v4()),
        paths,
        auth,
        app,
    })
}

async fn run_services(
    handle: &AppHandle,
    live: &Live,
    initial_import: Option<PathBuf>,
    mut quit: watch::Receiver<bool>,
) -> AppResult<()> {
    let desktop = handle.state::<Desktop>();
    let tray = handle.state::<Tray>();
    let rpc = SocketTransport::bind(&live.paths, live.app.data_lock())
        .map_err(|error| desktop_error("无法打开本机 RPC 通道", error))?;
    let ipc = IpcListener::bind(&live.paths, live.app.data_lock())
        .map_err(|error| desktop_error("无法打开单实例通信通道", error))?;
    let (shutdown, shutdown_rx) = watch::channel(false);
    let (calls, mut ipc_rx) = mpsc::channel(16);
    let mut services = JoinSet::new();
    let state = WebState::new(live.auth.clone(), live.app.clone(), shutdown_rx.clone());
    services.spawn(rpc.serve(state, live.session));
    services.spawn(ipc.serve(calls, shutdown_rx));
    *lock(&desktop.live) = Some(live.clone());

    let result = async {
        let window_handle = handle.clone();
        let webview_dir = live.paths.runtime.join("webview");
        tokio::task::spawn_blocking(move || create_window(&window_handle, webview_dir)).await
            .map_err(|error| desktop_error("创建主窗口的任务异常终止", error))??;
        let phase = live.app.supervisor().state().phase;
        lock(&desktop.tray).ready(RunningStatus {
            server_phase: phase,
            last_runtime_error: None,
        });
        tray.refresh(&desktop);
        if let Some(path) = initial_import
            && let Err(error) = import_path(handle, live, &path).await
        {
            show_message(error.message_zh, MessageLevel::Error);
        }
        let mut ticks = tokio::time::interval(Duration::from_millis(500));
        let mut last = None;
        let stop = async {
            let _ = quit.wait_for(|quit| *quit).await;
            lock(&desktop.tray).shutdown();
            tray.refresh(&desktop);
            if !live.app.request_graceful_shutdown().await? {
                focus_or_details(handle);
                wait_until_stopped(&live.app).await;
            }
            Ok(())
        };
        tokio::pin!(stop);
        loop {
            tokio::select! {
                result = &mut stop => break result,
                service = services.join_next() => {
                    break Err(desktop_error("本机通信服务异常停止", format!("{service:?}")));
                }
                call = ipc_rx.recv() => {
                    let Some(call) = call else {
                        break Err(AppError::new("INTERNAL", "单实例通信服务异常停止"));
                    };
                    let reply = match call.request {
                        IpcRequest::Focus => focus_window(handle).map(|_| None),
                        IpcRequest::Import { path } => import_path(handle, live, &path).await.map(Some),
                        IpcRequest::ResetPassword => Err(AppError::new("STATE_CONFLICT", "当前启动器使用本机窗口")),
                    };
                    let reply = match reply {
                        Ok(operation_id) => IpcReply::Accepted { operation_id, panel_url: None, setup_code: None },
                        Err(error) => error.into(),
                    };
                    let _ = call.reply.send(reply);
                }
                _ = ticks.tick() => {
                    let state = live.app.supervisor().state();
                    let snapshot = (state.phase, state.error.clone());
                    if last.as_ref() != Some(&snapshot) {
                        lock(&desktop.tray).update_server(state.phase, state.error);
                        tray.refresh(&desktop);
                        last = Some(snapshot);
                    }
                }
            }
        }
    }.await;
    *lock(&desktop.live) = None;
    let _ = shutdown.send(true);
    while services.join_next().await.is_some() {}
    result
}

fn native_picker(handle: AppHandle) -> NativePicker {
    Arc::new(move |kind| {
        let window = handle.get_webview_window(MAIN);
        Box::pin(async move {
            tokio::task::spawn_blocking(move || {
                let mut dialog = FileDialog::new();
                if let Some(window) = &window {
                    dialog = dialog.set_parent(window);
                }
                match kind {
                    PickKind::Folder => dialog.set_title("选择整合包文件夹").pick_folder(),
                    PickKind::Zip => dialog
                        .set_title("选择整合包 ZIP")
                        .add_filter("ZIP", &["zip"])
                        .pick_file(),
                }
            })
            .await
            .map_err(|error| desktop_error("无法打开文件选择窗口", error))
        })
    })
}

async fn import_path(handle: &AppHandle, live: &Live, path: &Path) -> AppResult<Uuid> {
    focus_window(handle)?;
    let mode = if live.app.get_setup(live.session).await?.complete {
        ImportMode::Update
    } else {
        ImportMode::Setup
    };
    let operation = live
        .app
        .create_import_plan(
            live.session,
            PlanRequest {
                mode,
                source: ImportSource::LocalPath {
                    path: path.to_string_lossy().into_owned(),
                },
                root: None,
            },
        )
        .await?;
    lock(&handle.state::<Desktop>().imports).push(ForwardedImport {
        operation_id: operation.id,
        mode,
    });
    let _ = handle.emit_to(MAIN, "ttw-import-available", ());
    Ok(operation.id)
}

#[tauri::command]
fn ttw_take_imports(desktop: State<'_, Desktop>) -> Vec<ForwardedImport> {
    std::mem::take(&mut *lock(&desktop.imports))
}

#[derive(Serialize)]
struct TextResponse {
    #[serde(flatten)]
    head: RpcResponse,
    body: String,
}

#[tauri::command]
async fn ttw_socket_request(
    desktop: State<'_, Desktop>,
    request: RpcRequest,
    body: Option<String>,
) -> AppResult<TextResponse> {
    let client = desktop.live()?.client;
    let (head, body) = client
        .request(request, body.unwrap_or_default().into())
        .await
        .map_err(|error| desktop_error("本机请求失败", error))?;
    let body = String::from_utf8(body).map_err(|error| desktop_error("本机响应无法解码", error))?;
    Ok(TextResponse { head, body })
}

#[tauri::command]
async fn ttw_socket_subscribe(
    desktop: State<'_, Desktop>,
    after: Option<Seq>,
    subscription_id: u32,
    on_event: Channel<serde_json::Value>,
) -> AppResult<()> {
    let client = desktop.live()?.client;
    let (cancel, mut cancelled) = oneshot::channel();
    *lock(&desktop.subscription) = Some((subscription_id, cancel));
    let listen = async {
        let mut stream = client.subscribe(after).await?;
        loop {
            let event = stream.next_event().await?;
            let frame = serde_json::to_value(event)?;
            on_event.send(frame)?;
        }
        #[allow(unreachable_code)]
        Ok::<_, Box<dyn std::error::Error + Send + Sync>>(())
    };
    let result = tokio::select! {
        _ = &mut cancelled => Ok(()),
        result = listen => result.map_err(|error| desktop_error("本机事件流已断开", error)),
    };
    ttw_socket_unsubscribe(desktop, subscription_id);
    result
}

#[tauri::command]
fn ttw_socket_unsubscribe(desktop: State<'_, Desktop>, subscription_id: u32) {
    let mut slot = lock(&desktop.subscription);
    if slot.as_ref().is_some_and(|(id, _)| *id == subscription_id) {
        slot.take();
    }
}

#[tauri::command]
async fn ttw_save_diagnostic(
    handle: AppHandle,
    desktop: State<'_, Desktop>,
    id: Uuid,
) -> AppResult<bool> {
    let live = desktop.live()?;
    let file = live.app.open_diagnostics_file(live.session, id).await?;
    save_file(
        handle,
        "保存诊断包",
        format!("TrainTripWorld-诊断包-{id}.zip"),
        ("ZIP", "zip"),
        file,
    )
    .await
}

#[tauri::command]
async fn ttw_save_text(handle: AppHandle, filename: String, text: String) -> AppResult<bool> {
    if filename.is_empty() || Path::new(&filename).file_name() != Some(filename.as_ref()) {
        return Err(AppError::new("INVALID_PATH", "日志文件名无效"));
    }
    save_file(
        handle,
        "保存服务器日志",
        filename,
        ("文本文档", "txt"),
        text.as_bytes(),
    )
    .await
}

async fn save_file(
    handle: AppHandle,
    title: &'static str,
    filename: String,
    filter: (&'static str, &'static str),
    mut input: impl tokio::io::AsyncRead + Unpin,
) -> AppResult<bool> {
    use tokio::io::AsyncWriteExt;

    let window = handle.get_webview_window(MAIN);
    let destination = tokio::task::spawn_blocking(move || {
        let mut dialog = FileDialog::new()
            .set_title(title)
            .set_file_name(filename)
            .add_filter(filter.0, &[filter.1]);
        if let Some(window) = &window {
            dialog = dialog.set_parent(window);
        }
        dialog.save_file()
    })
    .await
    .map_err(|error| desktop_error("无法打开保存窗口", error))?;
    let Some(destination) = destination else {
        return Ok(false);
    };
    let parent = destination
        .parent()
        .ok_or_else(|| AppError::new("INVALID_PATH", "请选择保存目录"))?;
    let (output, temp) = tempfile::NamedTempFile::new_in(parent)?.into_parts();
    let mut output = tokio::fs::File::from_std(output);
    tokio::io::copy(&mut input, &mut output).await?;
    output.flush().await?;
    output.sync_all().await?;
    drop(output);
    temp.persist(destination)
        .map_err(|error| AppError::from(error.error))?;
    Ok(true)
}

#[tauri::command]
fn ttw_open_external(url: &str) -> AppResult<()> {
    let url =
        tauri::Url::parse(url).map_err(|_| AppError::new("INVALID_PATH", "外部链接格式无效"))?;
    open_external(&url)
}

fn open_external(url: &tauri::Url) -> AppResult<()> {
    if !matches!(url.scheme(), "http" | "https") || url.host_str().is_none() {
        return Err(AppError::new(
            "INVALID_PATH",
            "外部链接必须使用 HTTP 或 HTTPS",
        ));
    }
    launch_browser_url(url.as_str())
}

fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner)
}

fn desktop_error(message: &str, detail: impl std::fmt::Display) -> AppError {
    AppError::new("INTERNAL", format!("{message}（{detail}）"))
}
