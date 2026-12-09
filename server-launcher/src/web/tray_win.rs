use std::{
    io,
    net::Ipv4Addr,
    os::windows::{
        ffi::OsStrExt,
        io::{AsRawHandle, FromRawHandle, OwnedHandle},
    },
    path::Path,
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
        ERROR_FILE_NOT_FOUND, ERROR_INSUFFICIENT_BUFFER, ERROR_NO_DATA, ERROR_PIPE_BUSY,
        ERROR_PIPE_NOT_CONNECTED, HANDLE, LocalFree,
    },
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
    UI::{Shell::ShellExecuteW, WindowsAndMessaging::SW_SHOWNORMAL},
};

use crate::core::{AppError, AppResult, DataDirLock, DataPaths};

use super::{
    headless::{IpcCall, IpcReply, IpcRequest, receive_ipc, send_ipc},
    ws::wait_for_shutdown,
};

pub fn launch_browser_url(url: &str) -> AppResult<()> {
    shell_open(&wide(url), "无法打开默认浏览器")
}

pub fn open_log_dir(path: &Path) -> AppResult<()> {
    let directory = windows_ui_path(path);
    let mut directory: Vec<_> = directory.as_os_str().encode_wide().collect();
    directory.push(0);
    shell_open(&directory, "无法打开日志目录")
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
