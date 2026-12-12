use std::{
    fs,
    io::{self, Read},
    net::Ipv4Addr,
    os::windows::{
        ffi::OsStrExt,
        io::{AsRawHandle, FromRawHandle, OwnedHandle},
    },
    path::{Component, Path, PathBuf, Prefix},
    ptr::{null, null_mut},
    time::Duration,
};

use sha2::{Digest, Sha256};
use tokio::{
    net::windows::named_pipe::{ClientOptions, NamedPipeClient, NamedPipeServer, ServerOptions},
    sync::{mpsc, watch},
};
use windows_sys::Win32::{
    Foundation::{
        ERROR_ACCESS_DENIED, ERROR_ALREADY_EXISTS, ERROR_FILE_NOT_FOUND, ERROR_INSUFFICIENT_BUFFER,
        ERROR_NO_DATA, ERROR_PIPE_BUSY, ERROR_PIPE_NOT_CONNECTED, GetLastError, HANDLE, LocalFree,
    },
    Security::{
        Authorization::{
            ConvertSidToStringSidW, ConvertStringSecurityDescriptorToSecurityDescriptorW,
        },
        GetTokenInformation, SECURITY_ATTRIBUTES, TOKEN_APPCONTAINER_INFORMATION,
        TOKEN_MANDATORY_LABEL, TOKEN_QUERY, TOKEN_USER, TokenAppContainerSid, TokenIntegrityLevel,
        TokenUser,
    },
    Storage::FileSystem::{
        GetDriveTypeW, GetLogicalDrives, GetVolumeInformationW, SECURITY_IDENTIFICATION,
    },
    System::{
        Pipes::GetNamedPipeServerProcessId,
        Threading::{
            CreateMutexW, GetCurrentProcess, OpenProcess, OpenProcessToken,
            PROCESS_QUERY_LIMITED_INFORMATION,
        },
    },
    UI::{Shell::ShellExecuteW, WindowsAndMessaging::SW_SHOWNORMAL},
};

use serde::{Deserialize, Serialize};

use crate::core::{
    AppError, AppResult, DataDirLock, DataPaths,
    paths::{check_no_links, default_data_dir, disk_space, open_regular_path},
    txn::atomic_write,
};

use super::{
    headless::{IpcCall, IpcReply, IpcRequest, receive_ipc, send_ipc},
    ws::wait_for_shutdown,
};

const INSTANCE_NAME: &str = r"Local\TrainTripWorldServerLauncherSingleInstance";
const DRIVE_FIXED: u32 = 3;
const FILE_PERSISTENT_ACLS: u32 = 8;
pub const GIB: u64 = 1024 * 1024 * 1024;
pub const PICKER_WARN_BYTES: u64 = 8 * GIB;
const PICKER_MIN_BYTES: u64 = 5 * GIB;

pub fn acquire_launcher_instance() -> AppResult<Option<OwnedHandle>> {
    let name = wide(INSTANCE_NAME);
    // The object remains alive for as long as the first launcher keeps its handle.
    let handle = unsafe { CreateMutexW(null(), 0, name.as_ptr()) };
    let error = unsafe { GetLastError() };
    if handle.is_null() {
        // An already running launcher can have a higher integrity level.
        if error == ERROR_ACCESS_DENIED {
            return Ok(None);
        }
        return Err(io::Error::from_raw_os_error(error as i32).into());
    }
    let handle = unsafe { OwnedHandle::from_raw_handle(handle) };
    Ok((error != ERROR_ALREADY_EXISTS).then_some(handle))
}

#[derive(Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
struct LauncherLocation {
    schema_version: u32,
    data_dir: PathBuf,
}

fn location_file() -> AppResult<PathBuf> {
    Ok(default_data_dir()?.with_file_name("launcher-location.toml"))
}

fn pointer_error(path: &Path) -> AppError {
    AppError::new(
        "INVALID_PATH",
        format!("无法读取或写入启动器位置文件 {}", path.display()),
    )
}

fn read_location(path: &Path) -> AppResult<Option<PathBuf>> {
    check_no_links(path).map_err(|_| pointer_error(path))?;
    match fs::symlink_metadata(path) {
        Err(error) if error.kind() == io::ErrorKind::NotFound => return Ok(None),
        Err(_) => return Err(pointer_error(path)),
        Ok(_) => {}
    }
    let mut text = String::new();
    open_regular_path(path)
        .map_err(|_| pointer_error(path))?
        .take(64 * 1024 + 1)
        .read_to_string(&mut text)
        .map_err(|_| pointer_error(path))?;
    let location: LauncherLocation = toml::from_str(&text).map_err(|_| pointer_error(path))?;
    if text.len() > 64 * 1024 || location.schema_version != 1 {
        return Err(pointer_error(path));
    }
    let drive = dos_drive_root(&location.data_dir)
        .filter(|drive| fixed_drive(drive))
        .ok_or_else(|| pointer_error(path))?;
    let paths = DataPaths::new(&location.data_dir).map_err(|_| pointer_error(path))?;
    if windows_ui_path(&paths.root) == drive
        || (paths.root.try_exists().map_err(|_| pointer_error(path))? && !paths.root.is_dir())
    {
        return Err(pointer_error(path));
    }
    Ok(Some(location.data_dir))
}

pub fn resolve_launcher_location(cli: Option<&Path>) -> AppResult<Option<PathBuf>> {
    if let Some(path) = cli {
        return Ok(Some(path.to_owned()));
    }
    if let Some(path) = std::env::var_os("TTW_SERVER_DATA_DIR").filter(|path| !path.is_empty()) {
        return Ok(Some(path.into()));
    }
    read_location(&location_file()?)
}

pub fn save_launcher_location(data_dir: &Path) -> AppResult<()> {
    write_location(&location_file()?, data_dir)
}

fn write_location(path: &Path, data_dir: &Path) -> AppResult<()> {
    let location = LauncherLocation {
        schema_version: 1,
        data_dir: windows_ui_path(data_dir),
    };
    let text = toml::to_string(&location).map_err(|_| pointer_error(path))?;
    atomic_write(path, text.as_bytes()).map_err(|_| pointer_error(path))
}

fn dos_drive_root(path: &Path) -> Option<PathBuf> {
    if !path.is_absolute() {
        return None;
    }
    match path.components().next()? {
        Component::Prefix(prefix) => match prefix.kind() {
            Prefix::Disk(letter) => {
                Some(format!("{}:\\", (letter as char).to_ascii_uppercase()).into())
            }
            _ => None,
        },
        _ => None,
    }
}

fn fixed_drive(root: &Path) -> bool {
    let root = wide(&root.to_string_lossy());
    unsafe { GetDriveTypeW(root.as_ptr()) == DRIVE_FIXED }
}

pub struct FixedDrive {
    pub root: PathBuf,
    pub available: Option<u64>,
    pub total: Option<u64>,
}

pub fn fixed_drives() -> AppResult<Vec<FixedDrive>> {
    let mask = unsafe { GetLogicalDrives() };
    if mask == 0 {
        return Err(io::Error::last_os_error().into());
    }
    Ok((0..26)
        .filter(|index| mask & (1 << index) != 0)
        .filter_map(|index| {
            let root = PathBuf::from(format!("{}:\\", char::from(b'A' + index as u8)));
            fixed_drive(&root).then(|| {
                let space = disk_space(&root).ok();
                FixedDrive {
                    root,
                    available: space.map(|(free, _)| free),
                    total: space.map(|(_, total)| total),
                }
            })
        })
        .collect())
}

pub fn validate_selected_location(
    path: &Path,
    import_source: Option<&Path>,
) -> AppResult<(DataPaths, u64)> {
    let root = dos_drive_root(path)
        .filter(|root| fixed_drive(root))
        .ok_or_else(|| AppError::new("INVALID_PATH", "请选择本机固定磁盘上的普通文件夹路径"))?;
    let paths = DataPaths::new(path)?;
    let candidate = windows_ui_path(&paths.root);
    if candidate == root {
        return Err(AppError::new(
            "INVALID_PATH",
            "请在磁盘下选择或新建一个专用文件夹",
        ));
    }
    if let Some(source) = import_source {
        paths.ensure_import_disjoint(source)?;
    }
    let contains_client = fs::read_dir(&candidate)
        .into_iter()
        .flatten()
        .filter_map(Result::ok)
        .any(|child| {
            fs::symlink_metadata(child.path()).is_ok_and(|meta| {
                meta.is_dir()
                    && !crate::core::paths::is_link_or_reparse(&meta)
                    && resembles_client(&child.path())
            })
        });
    if contains_client {
        return Err(AppError::new(
            "INVALID_PATH",
            "数据目录内已有客户端整合包，请另选专用文件夹",
        ));
    }
    for ancestor in candidate
        .ancestors()
        .take_while(|ancestor| ancestor.parent().is_some())
    {
        if resembles_client(ancestor) {
            return Err(AppError::new(
                "INVALID_PATH",
                "数据目录不能位于客户端整合包内，也不能选中客户端整合包目录",
            ));
        }
    }
    let existing = paths
        .root
        .ancestors()
        .find(|dir| dir.is_dir())
        .ok_or_else(|| AppError::new("INVALID_PATH", "无法定位数据目录所在的磁盘"))?;
    if paths.root.try_exists()? && !paths.root.is_dir() {
        return Err(AppError::new("INVALID_PATH", "请选择文件夹"));
    }
    let volume = wide(&root.to_string_lossy());
    let mut flags = 0;
    let has_acl = unsafe {
        GetVolumeInformationW(
            volume.as_ptr(),
            null_mut(),
            0,
            null_mut(),
            null_mut(),
            &mut flags,
            null_mut(),
            0,
        )
    } != 0
        && flags & FILE_PERSISTENT_ACLS != 0;
    if !has_acl {
        return Err(AppError::new(
            "INVALID_PATH",
            "请选择支持文件权限的本机固定磁盘（例如 NTFS）",
        ));
    }
    let (free, _) = disk_space(existing)?;
    if free < PICKER_MIN_BYTES {
        return Err(AppError::new(
            "DISK_FULL",
            format!(
                "所选磁盘剩余 {:.1} GiB，至少需要 5 GiB",
                free as f64 / GIB as f64
            ),
        ));
    }
    Ok((paths, free))
}

fn resembles_client(dir: &Path) -> bool {
    dir.join(".minecraft").is_dir()
        || dir.join("mmc-pack.json").is_file()
        || dir.join("PCL").is_dir()
        || (dir.join("mods").is_dir()
            && !dir.join("server.properties").is_file()
            && (dir.join("versions").is_dir()
                || dir.join("options.txt").is_file()
                || dir.join("resourcepacks").is_dir()
                || dir.join("config").is_dir()))
}

pub fn launch_browser_url(url: &str) -> AppResult<()> {
    shell_open(&wide(url), "无法打开默认浏览器")
}

pub fn open_log_dir(path: &Path) -> AppResult<()> {
    open_folder(path)
}

pub fn open_folder(path: &Path) -> AppResult<()> {
    let directory = windows_ui_path(path);
    let mut directory: Vec<_> = directory.as_os_str().encode_wide().collect();
    directory.push(0);
    shell_open(&directory, "无法在资源管理器中打开文件夹")
}

pub fn windows_ui_path(path: &Path) -> std::path::PathBuf {
    use std::{
        ffi::OsString,
        os::windows::ffi::OsStringExt,
        path::{Component, Prefix},
    };

    let Some(Component::Prefix(prefix)) = path.components().next() else {
        return path.to_owned();
    };
    let mut directory: Vec<_> = path.as_os_str().encode_wide().collect();
    match prefix.kind() {
        Prefix::VerbatimDisk(_) => {
            directory.drain(..4);
        }
        Prefix::VerbatimUNC(_, _) => {
            directory.drain(2..8);
        }
        _ => return path.to_owned(),
    }
    OsString::from_wide(&directory).into()
}

fn shell_open(target: &[u16], message: &str) -> AppResult<()> {
    let verb = wide("open");
    // The NUL-terminated target is passed directly to the Windows shell.
    let result = unsafe {
        ShellExecuteW(
            null_mut(),
            verb.as_ptr(),
            target.as_ptr(),
            null(),
            null(),
            SW_SHOWNORMAL,
        )
    };
    if result as isize <= 32 {
        return Err(AppError::new("INTERNAL", message));
    }
    Ok(())
}
fn wide(value: &str) -> Vec<u16> {
    value.encode_utf16().chain([0]).collect()
}

pub(super) struct PrivatePipeListener {
    name: String,
    sddl: String,
    listener: NamedPipeServer,
}

impl PrivatePipeListener {
    pub(super) fn bind(name: String) -> io::Result<Self> {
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

    pub(super) async fn accept(&mut self) -> io::Result<NamedPipeServer> {
        loop {
            match self.listener.connect().await {
                Ok(()) => {
                    let next = private_pipe(&self.name, &self.sddl, false)?;
                    return Ok(std::mem::replace(&mut self.listener, next));
                }
                Err(error) if client_disconnected(&error) => {
                    tracing::debug!(%error, "客户端在命名管道接收连接前断开");
                    self.listener = private_pipe(&self.name, &self.sddl, false)?;
                }
                Err(error) => return Err(error),
            }
        }
    }
}

fn client_disconnected(error: &io::Error) -> bool {
    matches!(
        error.kind(),
        io::ErrorKind::BrokenPipe
            | io::ErrorKind::ConnectionReset
            | io::ErrorKind::ConnectionAborted
            | io::ErrorKind::NotConnected
    ) || matches!(
        error.raw_os_error().map(|code| code as u32),
        Some(ERROR_NO_DATA | ERROR_PIPE_NOT_CONNECTED)
    )
}

pub struct IpcListener(PrivatePipeListener);

impl IpcListener {
    pub fn bind(paths: &DataPaths, _lock: &DataDirLock) -> io::Result<Self> {
        Ok(Self(PrivatePipeListener::bind(pipe_name(paths, false)?)?))
    }

    pub async fn serve(
        mut self,
        calls: mpsc::Sender<IpcCall>,
        mut shutdown: watch::Receiver<bool>,
    ) -> io::Result<()> {
        loop {
            let connected = tokio::select! {
                _ = wait_for_shutdown(&mut shutdown) => break,
                connected = self.0.accept() => connected?,
            };
            tokio::select! {
                _ = wait_for_shutdown(&mut shutdown) => break,
                _ = receive_ipc(connected, &calls) => {}
            }
        }
        Ok(())
    }
}

pub async fn forward_ipc(paths: &DataPaths, request: &IpcRequest) -> io::Result<IpcReply> {
    send_ipc(
        connect_private_pipe(&pipe_name(paths, false)?).await?,
        request,
    )
    .await
}

pub(super) async fn connect_private_pipe(name: &str) -> io::Result<NamedPipeClient> {
    let stream = tokio::time::timeout(Duration::from_secs(3), async {
        loop {
            match ClientOptions::new()
                .security_qos_flags(SECURITY_IDENTIFICATION)
                .open(name)
            {
                Err(error)
                    if matches!(
                        error.raw_os_error().map(|code| code as u32),
                        Some(ERROR_FILE_NOT_FOUND | ERROR_PIPE_BUSY)
                    ) =>
                {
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
    Ok(stream)
}

pub(super) fn pipe_name(paths: &DataPaths, rpc: bool) -> io::Result<String> {
    use std::os::windows::ffi::OsStrExt;

    let canonical = paths.root.canonicalize()?;
    let mut digest = Sha256::new();
    for unit in canonical.as_os_str().encode_wide() {
        digest.update(unit.to_le_bytes());
    }
    let hash = digest.finalize();
    Ok(if rpc {
        format!(r"\\.\pipe\traintripworld-server-launcher-{hash:x}-rpc")
    } else {
        format!(r"\\.\pipe\ttw-server-launcher-{hash:x}")
    })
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

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{
        app::{AppOptions, AppState},
        core::config::WebConfig,
        web::{
            Auth, SessionId, WebEndpoint, WebState,
            socket_transport::{RpcRequest, SocketClient, SocketTransport},
        },
    };

    #[test]
    fn classifies_transient_pipe_accept_errors() {
        for kind in [
            io::ErrorKind::BrokenPipe,
            io::ErrorKind::ConnectionReset,
            io::ErrorKind::ConnectionAborted,
            io::ErrorKind::NotConnected,
        ] {
            assert!(client_disconnected(&io::Error::from(kind)));
        }
        for code in [ERROR_NO_DATA, ERROR_PIPE_NOT_CONNECTED] {
            assert!(client_disconnected(&io::Error::from_raw_os_error(
                code as i32
            )));
        }
        assert!(!client_disconnected(&io::Error::from(
            io::ErrorKind::PermissionDenied
        )));
    }

    #[tokio::test]
    async fn rpc_and_ipc_accept_a_new_client_after_early_disconnect() {
        let temp = tempfile::tempdir().unwrap();
        let paths = DataPaths::new(temp.path()).unwrap();
        let app = AppState::open(paths.clone(), AppOptions::default()).unwrap();
        let rpc = SocketTransport::bind(&paths, app.data_lock()).unwrap();
        let ipc = IpcListener::bind(&paths, app.data_lock()).unwrap();

        // Close the first client before either server calls ConnectNamedPipe.
        for rpc in [true, false] {
            drop(
                ClientOptions::new()
                    .open(pipe_name(&paths, rpc).unwrap())
                    .unwrap(),
            );
        }
        let (quit, shutdown) = watch::channel(false);
        let (calls, mut receiver) = mpsc::channel(1);
        let auth = Auth::new(
            WebEndpoint::from_config(&WebConfig::default(), None).unwrap(),
            None,
            app.password_store(),
        );
        let rpc_server = tokio::spawn(rpc.serve(
            WebState::new(auth, app, shutdown.clone()),
            SessionId(uuid::Uuid::new_v4()),
        ));
        let ipc_server = tokio::spawn(ipc.serve(calls, shutdown));

        tokio::time::timeout(Duration::from_secs(8), async {
            let client = SocketClient::for_paths(&paths).unwrap();
            let (response, _) = client
                .request(
                    RpcRequest {
                        method: "GET".into(),
                        path: "/api/status".into(),
                        headers: Vec::new(),
                    },
                    Default::default(),
                )
                .await
                .unwrap();
            assert_eq!(response.status, 200);

            let respond = async {
                let call = receiver.recv().await.unwrap();
                assert!(matches!(call.request, IpcRequest::Focus));
                assert!(
                    call.reply
                        .send(IpcReply::Accepted {
                            operation_id: None,
                            panel_url: None,
                            setup_code: None,
                        })
                        .is_ok()
                );
            };
            let (reply, ()) = tokio::join!(forward_ipc(&paths, &IpcRequest::Focus), respond);
            assert!(matches!(reply.unwrap(), IpcReply::Accepted { .. }));
        })
        .await
        .unwrap();

        quit.send(true).unwrap();
        rpc_server.await.unwrap().unwrap();
        ipc_server.await.unwrap().unwrap();
    }

    #[test]
    fn launcher_location_round_trips_and_rejects_corrupt_pointers() {
        let dir = tempfile::tempdir().unwrap();
        let pointer = dir.path().join("launcher-location.toml");
        let data = dir.path().join("服务器 数据");
        assert!(read_location(&pointer).unwrap().is_none());
        write_location(&pointer, &data).unwrap();
        assert_eq!(
            read_location(&pointer).unwrap(),
            Some(windows_ui_path(&data))
        );
        fs::write(&pointer, "schema_version = 2\n").unwrap();
        let error = read_location(&pointer).unwrap_err();
        assert_eq!(error.code, "INVALID_PATH");
        assert!(error.message_zh.contains("launcher-location.toml"));
        assert!(dos_drive_root(Path::new(r"\\?\C:\data")).is_none());
        assert!(dos_drive_root(Path::new(r"\\node\share\data")).is_none());
    }

    #[test]
    fn windows_ui_paths_use_dos_and_unc_prefixes() {
        for (input, expected) in [
            (r"\\?\C:\启动器\runtime", r"C:\启动器\runtime"),
            (r"\\?\UNC\host\share\runtime", r"\\host\share\runtime"),
            (r"C:\启动器\runtime", r"C:\启动器\runtime"),
        ] {
            assert_eq!(windows_ui_path(Path::new(input)).as_os_str(), expected);
        }
    }
}
