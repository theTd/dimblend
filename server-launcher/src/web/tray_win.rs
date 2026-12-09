use std::{
    io,
    net::Ipv4Addr,
    os::windows::io::{AsRawHandle, FromRawHandle, OwnedHandle},
    path::PathBuf,
    ptr::{null, null_mut},
    time::Duration,
};

use sha2::{Digest, Sha256};
use tao::{
    event::Event,
    event_loop::{ControlFlow, EventLoop, EventLoopBuilder, EventLoopProxy},
    platform::run_return::EventLoopExtRunReturn,
};
use tokio::{
    net::windows::named_pipe::{ClientOptions, NamedPipeServer, ServerOptions},
    sync::{mpsc, oneshot, watch},
};
use tray_icon::{
    Icon, TrayIconBuilder,
    menu::{Menu, MenuEvent, MenuItem},
};
use windows_sys::Win32::{
    Foundation::{ERROR_INSUFFICIENT_BUFFER, ERROR_PIPE_BUSY, HANDLE, LocalFree},
    Security::{
        Authorization::{
            ConvertSidToStringSidW, ConvertStringSecurityDescriptorToSecurityDescriptorW,
        },
        GetTokenInformation, SECURITY_ATTRIBUTES, TOKEN_APPCONTAINER_INFORMATION,
        TOKEN_MANDATORY_LABEL, TOKEN_QUERY, TOKEN_USER, TokenAppContainerSid, TokenIntegrityLevel,
        TokenUser,
    },
    Storage::FileSystem::SECURITY_IDENTIFICATION,
    System::{
        Pipes::GetNamedPipeServerProcessId,
        Threading::{
            GetCurrentProcess, OpenProcess, OpenProcessToken, PROCESS_QUERY_LIMITED_INFORMATION,
        },
    },
    UI::{
        Shell::ShellExecuteW,
        WindowsAndMessaging::{CreateIconFromResourceEx, SW_SHOWNORMAL},
    },
};

use crate::core::{AppError, AppResult, DataDirLock, DataPaths, PickKind, SessionMode};

use super::{
    Auth,
    headless::{IpcCall, IpcReply, IpcRequest, receive_ipc, send_ipc},
    ws::wait_for_shutdown,
};

enum TrayEvent {
    Open,
    OpenUrl(String),
    ShutdownRequested,
    DaemonExited,
    Notice(String),
    Pick(PickKind, oneshot::Sender<Option<PathBuf>>),
}

#[derive(Clone)]
pub struct TrayHandle(EventLoopProxy<TrayEvent>);

impl TrayHandle {
    /// Schedules a fresh local bootstrap URL, or opens the HTTPS origin.
    pub fn open_panel(&self) -> AppResult<()> {
        self.send(TrayEvent::Open)
    }

    pub fn open_url(&self, url: String) -> AppResult<()> {
        self.send(TrayEvent::OpenUrl(url))
    }

    pub fn notice(&self, message: String) -> AppResult<()> {
        self.send(TrayEvent::Notice(message))
    }

    pub fn daemon_exited(&self) {
        let _ = self.send(TrayEvent::DaemonExited);
    }

    pub async fn pick(&self, kind: PickKind) -> AppResult<Option<PathBuf>> {
        let (reply, response) = oneshot::channel();
        self.send(TrayEvent::Pick(kind, reply))?;
        response.await.map_err(|_| tray_unavailable())
    }

    fn send(&self, event: TrayEvent) -> AppResult<()> {
        self.0.send_event(event).map_err(|_| tray_unavailable())
    }
}

pub struct TrayLoop {
    events: EventLoop<TrayEvent>,
    auth: Auth,
    shutdown: mpsc::Sender<()>,
}

impl TrayLoop {
    /// Create and run on the main thread. The daemon keeps the returned handle.
    pub fn new(auth: Auth, shutdown: mpsc::Sender<()>) -> (Self, TrayHandle) {
        let events = EventLoopBuilder::with_user_event().build();
        let handle = TrayHandle(events.create_proxy());
        (
            Self {
                events,
                auth,
                shutdown,
            },
            handle,
        )
    }

    pub fn run(self, fingerprint: Option<&str>) -> AppResult<()> {
        self.run_with_initial_url(fingerprint, None)
    }

    pub fn run_with_initial_url(
        mut self,
        fingerprint: Option<&str>,
        initial_url: Option<String>,
    ) -> AppResult<()> {
        let menu = Menu::new();
        let open = MenuItem::new("打开面板", true, None);
        let exit = MenuItem::new("退出启动器", true, None);
        menu.append_items(&[&open, &exit])
            .map_err(|_| tray_unavailable())?;
        let tray = TrayIconBuilder::new()
            .with_icon(embedded_icon()?)
            .with_tooltip("TrainTripWorld 服务端启动器")
            .with_menu(Box::new(menu))
            .build()
            .map_err(|_| tray_unavailable())?;
        let proxy = self.events.create_proxy();
        let open = open.id().clone();
        let exit = exit.id().clone();
        MenuEvent::set_event_handler(Some(move |event: MenuEvent| {
            if event.id == open {
                let _ = proxy.send_event(TrayEvent::Open);
            } else if event.id == exit {
                let _ = proxy.send_event(TrayEvent::ShutdownRequested);
            }
        }));

        let proxy = self.events.create_proxy();
        if self.auth.endpoint().mode() == SessionMode::Remote {
            let mut message = format!("面板入口 {}", self.auth.endpoint().origin());
            if let Some(fingerprint) = fingerprint {
                message.push_str(&format!("\n证书 SHA-256 {fingerprint}"));
            }
            if let Some(code) = self.auth.issue_initial_setup_code()? {
                message.push_str(&format!("\n一次性设置码 {code}"));
            }
            let _ = proxy.send_event(TrayEvent::Notice(message));
        }
        if let Some(url) = initial_url {
            let _ = proxy.send_event(TrayEvent::OpenUrl(url));
        } else {
            let _ = proxy.send_event(TrayEvent::Open);
        }

        self.events.run_return(|event, _, flow| {
            *flow = ControlFlow::Wait;
            match event {
                Event::UserEvent(TrayEvent::Open) => {
                    if let Err(error) = open_panel(&self.auth) {
                        show_notice(&error.message_zh);
                    }
                }
                Event::UserEvent(TrayEvent::OpenUrl(url)) => {
                    if let Err(error) = launch_browser_url(&url) {
                        show_notice(&error.message_zh);
                    }
                }
                Event::UserEvent(TrayEvent::ShutdownRequested) => {
                    let _ = self.shutdown.try_send(());
                }
                Event::UserEvent(TrayEvent::DaemonExited) => *flow = ControlFlow::Exit,
                Event::UserEvent(TrayEvent::Notice(message)) => show_notice(&message),
                Event::UserEvent(TrayEvent::Pick(kind, result)) => {
                    if !result.is_closed() {
                        let dialog = rfd::FileDialog::new();
                        let path = match kind {
                            PickKind::Folder => dialog.set_title("选择客户端目录").pick_folder(),
                            PickKind::Zip => dialog
                                .set_title("选择 ZIP 整合包")
                                .add_filter("ZIP", &["zip"])
                                .pick_file(),
                        };
                        let _ = result.send(path);
                    }
                }
                _ => {}
            }
        });
        drop(tray);
        Ok(())
    }
}

fn show_notice(message: &str) {
    rfd::MessageDialog::new()
        .set_title("TrainTripWorld 服务端启动器")
        .set_description(message)
        .show();
}

fn open_panel(auth: &Auth) -> AppResult<()> {
    let url = match auth.endpoint().mode() {
        SessionMode::Local => auth.bootstrap_url()?,
        SessionMode::Remote => auth.endpoint().origin().to_owned(),
    };
    launch_browser_url(&url)
}

fn launch_browser_url(url: &str) -> AppResult<()> {
    let verb = wide("open");
    let url = wide(url);
    // ShellExecuteW receives NUL-terminated strings. Pass the URL as a single
    // argument to the registered browser, without starting a command shell.
    let result = unsafe {
        ShellExecuteW(
            null_mut(),
            verb.as_ptr(),
            url.as_ptr(),
            null(),
            null(),
            SW_SHOWNORMAL,
        )
    };
    if result as isize <= 32 {
        return Err(AppError::new("INTERNAL", "无法打开默认浏览器"));
    }
    Ok(())
}

fn embedded_icon() -> AppResult<Icon> {
    let bytes = include_bytes!("../../assets/tray.ico");
    let count = u16::from_le_bytes([bytes[4], bytes[5]]);
    let entry = bytes[6..]
        .chunks_exact(16)
        .take(count.into())
        .find(|entry| entry[0] == 32 && entry[1] == 32)
        .ok_or_else(tray_unavailable)?;
    let len = u32::from_le_bytes(entry[8..12].try_into().expect("ICO entry length"));
    let offset = u32::from_le_bytes(entry[12..16].try_into().expect("ICO entry offset"));
    let image = bytes
        .get(offset as usize..offset as usize + len as usize)
        .ok_or_else(tray_unavailable)?;
    // CreateIconFromResourceEx copies this embedded ICO image; Icon owns HICON.
    let handle =
        unsafe { CreateIconFromResourceEx(image.as_ptr(), len, 1, 0x0003_0000, 32, 32, 0) };
    if handle.is_null() {
        return Err(tray_unavailable());
    }
    Ok(Icon::from_handle(handle as isize))
}

fn tray_unavailable() -> AppError {
    AppError::new("INTERNAL", "无法使用 Windows 托盘")
}

fn wide(value: &str) -> Vec<u16> {
    value.encode_utf16().chain([0]).collect()
}

pub struct IpcListener {
    name: String,
    sddl: String,
    listener: NamedPipeServer,
}

impl IpcListener {
    pub fn bind(paths: &DataPaths, _lock: &DataDirLock) -> io::Result<Self> {
        let name = pipe_name(paths)?;
        let current = unsafe { GetCurrentProcess() };
        let sid = process_sid(current)?;
        let integrity = process_integrity_sid(current)?;
        let app_container = process_appcontainer_sid(current)?;
        let mut sddl = format!("D:P(A;;FA;;;{sid})");
        if let Some(ac_sid) = app_container {
            sddl.push_str(&format!("(A;;FA;;;{ac_sid})"));
        }
        sddl.push_str(&format!("S:(ML;;NW;;;{integrity})"));
        let listener = private_pipe(&name, &sddl, true)?;
        Ok(Self {
            name,
            sddl,
            listener,
        })
    }

    pub async fn serve(
        mut self,
        calls: mpsc::Sender<IpcCall>,
        mut shutdown: watch::Receiver<bool>,
    ) -> io::Result<()> {
        loop {
            tokio::select! {
                _ = wait_for_shutdown(&mut shutdown) => break,
                connected = self.listener.connect() => connected?,
            }
            let next = private_pipe(&self.name, &self.sddl, false)?;
            let connected = std::mem::replace(&mut self.listener, next);
            tokio::select! {
                _ = wait_for_shutdown(&mut shutdown) => break,
                _ = receive_ipc(connected, &calls) => {}
            }
        }
        Ok(())
    }
}

pub async fn forward_ipc(paths: &DataPaths, request: &IpcRequest) -> io::Result<IpcReply> {
    let name = pipe_name(paths)?;
    let stream = tokio::time::timeout(Duration::from_secs(3), async {
        loop {
            match ClientOptions::new()
                .security_qos_flags(SECURITY_IDENTIFICATION)
                .open(&name)
            {
                Err(error) if error.raw_os_error() == Some(ERROR_PIPE_BUSY as i32) => {
                    tokio::time::sleep(Duration::from_millis(50)).await;
                }
                result => break result,
            }
        }
    })
    .await??;
    let mut pid = 0;
    // The peer handle is live and GetNamedPipeServerProcessId writes one DWORD.
    if unsafe { GetNamedPipeServerProcessId(stream.as_raw_handle(), &mut pid) } == 0 {
        return Err(io::Error::last_os_error());
    }
    let raw = unsafe { OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, 0, pid) };
    if raw.is_null() {
        return Err(io::Error::last_os_error());
    }
    // OpenProcess transfers ownership of this handle.
    let process = unsafe { OwnedHandle::from_raw_handle(raw) };
    if process_sid(process.as_raw_handle())? != process_sid(unsafe { GetCurrentProcess() })? {
        return Err(io::Error::new(
            io::ErrorKind::PermissionDenied,
            "IPC peer belongs to another user",
        ));
    }
    send_ipc(stream, request).await
}

fn pipe_name(paths: &DataPaths) -> io::Result<String> {
    use std::os::windows::ffi::OsStrExt;

    let canonical = paths.root.canonicalize()?;
    let mut digest = Sha256::new();
    for unit in canonical.as_os_str().encode_wide() {
        digest.update(unit.to_le_bytes());
    }
    Ok(format!(
        r"\\.\pipe\ttw-server-launcher-{:x}",
        digest.finalize()
    ))
}

fn private_pipe(name: &str, sddl_text: &str, first: bool) -> io::Result<NamedPipeServer> {
    let sddl = wide(sddl_text);
    let mut descriptor = null_mut();
    // Conversion allocates a self-relative descriptor released with LocalFree.
    if unsafe {
        ConvertStringSecurityDescriptorToSecurityDescriptorW(
            sddl.as_ptr(),
            1,
            &mut descriptor,
            null_mut(),
        )
    } == 0
    {
        return Err(io::Error::last_os_error());
    }
    let mut attributes = SECURITY_ATTRIBUTES {
        nLength: std::mem::size_of::<SECURITY_ATTRIBUTES>() as u32,
        lpSecurityDescriptor: descriptor,
        bInheritHandle: 0,
    };
    let server = unsafe {
        ServerOptions::new()
            .first_pipe_instance(first)
            .reject_remote_clients(true)
            .create_with_security_attributes_raw(
                name,
                (&mut attributes as *mut SECURITY_ATTRIBUTES).cast(),
            )
    };
    unsafe { LocalFree(descriptor) };
    server
}

fn process_sid(process: HANDLE) -> io::Result<String> {
    let mut raw = null_mut();
    if unsafe { OpenProcessToken(process, TOKEN_QUERY, &mut raw) } == 0 {
        return Err(io::Error::last_os_error());
    }
    // OpenProcessToken transfers ownership, and GetTokenInformation fills the
    // aligned backing buffer with TOKEN_USER followed by the SID it points to.
    let token = unsafe { OwnedHandle::from_raw_handle(raw) };
    let mut size = 0;
    unsafe { GetTokenInformation(token.as_raw_handle(), TokenUser, null_mut(), 0, &mut size) };
    if size == 0 {
        return Err(io::Error::last_os_error());
    }
    let mut storage = vec![0usize; (size as usize).div_ceil(std::mem::size_of::<usize>())];
    if unsafe {
        GetTokenInformation(
            token.as_raw_handle(),
            TokenUser,
            storage.as_mut_ptr().cast(),
            size,
            &mut size,
        )
    } == 0
    {
        return Err(io::Error::last_os_error());
    }
    let user = unsafe { &*storage.as_ptr().cast::<TOKEN_USER>() };
    let mut sid = null_mut();
    if unsafe { ConvertSidToStringSidW(user.User.Sid, &mut sid) } == 0 {
        return Err(io::Error::last_os_error());
    }
    // The Windows SID API supplies a NUL-terminated allocation.
    let mut length = 0;
    while unsafe { *sid.add(length) } != 0 {
        length += 1;
    }
    let result = String::from_utf16_lossy(unsafe { std::slice::from_raw_parts(sid, length) });
    unsafe { LocalFree(sid.cast()) };
    Ok(result)
}

fn process_appcontainer_sid(process: HANDLE) -> io::Result<Option<String>> {
    let mut raw = null_mut();
    if unsafe { OpenProcessToken(process, TOKEN_QUERY, &mut raw) } == 0 {
        return Err(io::Error::last_os_error());
    }
    let token = unsafe { OwnedHandle::from_raw_handle(raw) };
    let mut size = 0;
    unsafe {
        GetTokenInformation(
            token.as_raw_handle(),
            TokenAppContainerSid,
            null_mut(),
            0,
            &mut size,
        )
    };
    if size == 0 {
        return Ok(None);
    }
    let mut storage = vec![0usize; (size as usize).div_ceil(std::mem::size_of::<usize>())];
    if unsafe {
        GetTokenInformation(
            token.as_raw_handle(),
            TokenAppContainerSid,
            storage.as_mut_ptr().cast(),
            size,
            &mut size,
        )
    } == 0
    {
        return Ok(None);
    }
    let info = unsafe { &*storage.as_ptr().cast::<TOKEN_APPCONTAINER_INFORMATION>() };
    if info.TokenAppContainer.is_null() {
        return Ok(None);
    }
    let mut sid = null_mut();
    if unsafe { ConvertSidToStringSidW(info.TokenAppContainer, &mut sid) } == 0 {
        return Err(io::Error::last_os_error());
    }
    let mut length = 0;
    while unsafe { *sid.add(length) } != 0 {
        length += 1;
    }
    let result = String::from_utf16_lossy(unsafe { std::slice::from_raw_parts(sid, length) });
    unsafe { LocalFree(sid.cast()) };
    Ok(Some(result))
}

fn process_integrity_sid(process: HANDLE) -> io::Result<String> {
    let mut raw = null_mut();
    if unsafe { OpenProcessToken(process, TOKEN_QUERY, &mut raw) } == 0 {
        return Err(io::Error::last_os_error());
    }
    let token = unsafe { OwnedHandle::from_raw_handle(raw) };
    let mut size = 0;
    unsafe {
        GetTokenInformation(
            token.as_raw_handle(),
            TokenIntegrityLevel,
            null_mut(),
            0,
            &mut size,
        )
    };
    if size == 0 {
        return Err(io::Error::last_os_error());
    }
    let mut storage = vec![0usize; (size as usize).div_ceil(std::mem::size_of::<usize>())];
    if unsafe {
        GetTokenInformation(
            token.as_raw_handle(),
            TokenIntegrityLevel,
            storage.as_mut_ptr().cast(),
            size,
            &mut size,
        )
    } == 0
    {
        return Err(io::Error::last_os_error());
    }
    let label = unsafe { &*storage.as_ptr().cast::<TOKEN_MANDATORY_LABEL>() };
    let mut sid = null_mut();
    if unsafe { ConvertSidToStringSidW(label.Label.Sid, &mut sid) } == 0 {
        return Err(io::Error::last_os_error());
    }
    let mut length = 0;
    while unsafe { *sid.add(length) } != 0 {
        length += 1;
    }
    let result = String::from_utf16_lossy(unsafe { std::slice::from_raw_parts(sid, length) });
    unsafe { LocalFree(sid.cast()) };
    Ok(result)
}

pub(crate) fn interface_ipv4_addresses() -> io::Result<Vec<Ipv4Addr>> {
    // GetIpAddrTable returns a DWORD row count followed by MIB_IPADDRROW
    // records (six DWORDs per row, IPv4 address first in network byte order).
    #[link(name = "iphlpapi")]
    unsafe extern "system" {
        fn GetIpAddrTable(table: *mut u32, size: *mut u32, order: i32) -> u32;
    }

    let mut size = 0;
    let probe = unsafe { GetIpAddrTable(null_mut(), &mut size, 1) };
    if probe != ERROR_INSUFFICIENT_BUFFER {
        return Err(io::Error::from_raw_os_error(probe as i32));
    }
    for _ in 0..3 {
        let mut table = vec![0u32; (size as usize).div_ceil(4)];
        let code = unsafe { GetIpAddrTable(table.as_mut_ptr(), &mut size, 1) };
        match code {
            0 => {
                let count = table[0] as usize;
                return Ok(table[1..]
                    .chunks_exact(6)
                    .take(count)
                    .map(|row| Ipv4Addr::from(row[0].to_ne_bytes()))
                    .collect());
            }
            ERROR_INSUFFICIENT_BUFFER => {}
            _ => return Err(io::Error::from_raw_os_error(code as i32)),
        }
    }
    Err(io::Error::other("network interfaces kept changing"))
}
