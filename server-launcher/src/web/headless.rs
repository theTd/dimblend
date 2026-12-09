use std::{
    io,
    net::{IpAddr, Ipv4Addr, SocketAddr, TcpListener},
    path::{Path, PathBuf},
    time::Duration,
};

use axum_server::Handle;
use clap::Parser;
use serde::{Deserialize, Serialize, de::DeserializeOwned};
use tokio::{
    io::{AsyncRead, AsyncReadExt, AsyncWrite, AsyncWriteExt},
    sync::{mpsc, oneshot},
    time,
};
use uuid::Uuid;

use crate::core::{
    AppError, AppResult, DataPaths, SessionMode, config::WebConfig, paths::normalize_absolute,
};

use super::{
    Auth, WebEndpoint, WebState,
    auth::{PanelTls, prepare_tls},
    router,
    ws::wait_for_shutdown,
};

#[derive(Parser)]
#[command(name = "traintripworld-server-launcher", version)]
pub struct Cli {
    #[arg(long)]
    pub data_dir: Option<PathBuf>,
    #[arg(long)]
    pub bind: Option<IpAddr>,
    #[arg(long)]
    pub port: Option<u16>,
    #[arg(long)]
    pub public_origin: Option<String>,
    #[arg(long, requires = "tls_key")]
    pub tls_cert: Option<PathBuf>,
    #[arg(long, requires = "tls_cert")]
    pub tls_key: Option<PathBuf>,
    #[arg(long)]
    pub no_tray: bool,
    #[arg(long)]
    pub remote: bool,
    #[arg(long, value_name = "PATH", conflicts_with_all = ["path", "reset_password"])]
    pub import: Option<PathBuf>,
    #[arg(value_name = "PATH", conflicts_with = "reset_password")]
    pub path: Option<PathBuf>,
    #[arg(long)]
    pub reset_password: bool,
}

impl Cli {
    pub fn ipc_request(&self) -> AppResult<IpcRequest> {
        if self.reset_password {
            Ok(IpcRequest::ResetPassword)
        } else if let Some(path) = self.import.as_ref().or(self.path.as_ref()) {
            Ok(IpcRequest::Import {
                path: normalize_absolute(path)?,
            })
        } else {
            Ok(IpcRequest::Focus)
        }
    }

    pub fn web_config(&self, mut config: WebConfig) -> AppResult<(WebConfig, WebEndpoint)> {
        if let Some(bind) = self.bind {
            config.bind = bind;
        }
        if let Some(port) = self.port {
            config.port = port;
        }
        if let Some(origin) = &self.public_origin {
            config.public_origin = Some(origin.clone());
        }
        if self.remote {
            config.mode = SessionMode::Remote;
        }
        let selected_ip = if config.bind.is_unspecified() && config.public_origin.is_none() {
            let mut addresses = interface_ipv4_addresses()?;
            addresses.sort_unstable();
            addresses
                .into_iter()
                .find(|ip| !ip.is_loopback() && !ip.is_unspecified())
                .map(IpAddr::V4)
        } else {
            None
        };
        let endpoint = WebEndpoint::from_config(&config, selected_ip)?;
        config.mode = endpoint.mode();
        if self.tls_cert.is_some() && config.mode != SessionMode::Remote {
            return Err(AppError::new(
                "INVALID_SETTINGS",
                "TLS 证书参数要求远程面板模式",
            ));
        }
        Ok((config, endpoint))
    }

    pub fn tls_files(&self) -> Option<(&Path, &Path)> {
        self.tls_cert.as_deref().zip(self.tls_key.as_deref())
    }
}

#[cfg(unix)]
fn interface_ipv4_addresses() -> io::Result<Vec<Ipv4Addr>> {
    let mut addresses = Vec::new();
    let mut first = std::ptr::null_mut();
    // getifaddrs returns a linked list valid until freeifaddrs(first).
    unsafe {
        if libc::getifaddrs(&mut first) != 0 {
            return Err(io::Error::last_os_error());
        }
        let mut current = first;
        while let Some(entry) = current.as_ref() {
            if !entry.ifa_addr.is_null()
                && i32::from((*entry.ifa_addr).sa_family) == libc::AF_INET
                && entry.ifa_flags & libc::IFF_UP as u32 != 0
            {
                let address = (*entry.ifa_addr.cast::<libc::sockaddr_in>()).sin_addr;
                addresses.push(Ipv4Addr::from(address.s_addr.to_ne_bytes()));
            }
            current = entry.ifa_next;
        }
        libc::freeifaddrs(first);
    }
    Ok(addresses)
}

#[cfg(windows)]
fn interface_ipv4_addresses() -> io::Result<Vec<Ipv4Addr>> {
    super::tray_win::interface_ipv4_addresses()
}

pub struct PanelListener {
    listener: TcpListener,
    tls: Option<PanelTls>,
}

impl PanelListener {
    pub async fn bind(
        endpoint: &WebEndpoint,
        paths: &DataPaths,
        tls_files: Option<(&Path, &Path)>,
    ) -> AppResult<Self> {
        Self::from_bound(
            TcpListener::bind(endpoint.bind_addr())?,
            endpoint,
            paths,
            tls_files,
        )
        .await
    }

    pub(super) async fn from_bound(
        listener: TcpListener,
        endpoint: &WebEndpoint,
        paths: &DataPaths,
        tls_files: Option<(&Path, &Path)>,
    ) -> AppResult<Self> {
        listener.set_nonblocking(true)?;
        let tls = match endpoint.mode() {
            SessionMode::Remote => Some(prepare_tls(endpoint, paths, tls_files).await?),
            SessionMode::Local if tls_files.is_none() => None,
            SessionMode::Local => {
                return Err(AppError::new(
                    "INVALID_SETTINGS",
                    "TLS 证书参数要求远程面板模式",
                ));
            }
        };
        Ok(Self { listener, tls })
    }

    pub fn local_addr(&self) -> io::Result<SocketAddr> {
        self.listener.local_addr()
    }

    pub fn fingerprint(&self) -> Option<&str> {
        self.tls.as_ref().map(|tls| tls.fingerprint.as_str())
    }

    pub fn print_entry(&self, auth: &Auth) -> AppResult<()> {
        if let Some(fingerprint) = self.fingerprint() {
            println!("面板入口 {}", auth.endpoint().origin());
            println!("证书 SHA-256 {fingerprint}");
            if let Some(code) = auth.issue_initial_setup_code()? {
                println!("一次性设置码 {code}");
            }
        } else {
            println!("面板入口 {}", auth.bootstrap_url()?);
        }
        Ok(())
    }

    /// The daemon signals this only after its own normal game shutdown flow.
    pub async fn serve(self, state: WebState) -> AppResult<()> {
        let (mode, bind_addr) = (
            state.auth.endpoint().mode(),
            state.auth.endpoint().bind_addr(),
        );
        if self.listener.local_addr()? != bind_addr
            || self.tls.is_some() != (mode == SessionMode::Remote)
        {
            return Err(AppError::new(
                "INVALID_SETTINGS",
                "面板监听配置与认证入口不匹配",
            ));
        }
        let mut shutdown = state.shutdown.clone();
        let mut upgraded = state.websockets.subscribe();
        let service = router(state).into_make_service_with_connect_info::<std::net::SocketAddr>();
        let handle = Handle::new();
        let serve = async {
            if let Some(tls) = self.tls {
                axum_server::from_tcp_rustls(self.listener, tls.config)?
                    .handle(handle.clone())
                    .serve(service)
                    .await
            } else {
                axum_server::from_tcp(self.listener)?
                    .handle(handle.clone())
                    .serve(service)
                    .await
            }
        };
        tokio::pin!(serve);
        tokio::select! {
            result = &mut serve => Ok(result?),
            _ = wait_for_shutdown(&mut shutdown) => {
                handle.graceful_shutdown(Some(Duration::from_secs(5)));
                let result = serve.await;
                // Upgraded sockets outlive the HTTP connection tracked by axum-server.
                let _ = time::timeout(Duration::from_secs(2), upgraded.wait_for(|count| *count == 0)).await;
                Ok(result?)
            }
        }
    }
}

#[cfg(unix)]
pub struct ShutdownSignal {
    interrupt: tokio::signal::unix::Signal,
    terminate: tokio::signal::unix::Signal,
}

#[cfg(unix)]
impl ShutdownSignal {
    pub fn new() -> io::Result<Self> {
        use tokio::signal::unix::{SignalKind, signal};

        Ok(Self {
            interrupt: signal(SignalKind::interrupt())?,
            terminate: signal(SignalKind::terminate())?,
        })
    }

    pub async fn recv(&mut self) {
        tokio::select! {
            _ = self.interrupt.recv() => {}
            _ = self.terminate.recv() => {}
        }
    }
}

#[cfg(windows)]
pub struct ShutdownSignal {
    interrupt: tokio::signal::windows::CtrlC,
    ctrl_break: tokio::signal::windows::CtrlBreak,
    close: tokio::signal::windows::CtrlClose,
    shutdown: tokio::signal::windows::CtrlShutdown,
}

#[cfg(windows)]
impl ShutdownSignal {
    pub fn new() -> io::Result<Self> {
        use tokio::signal::windows::{ctrl_break, ctrl_c, ctrl_close, ctrl_shutdown};

        Ok(Self {
            interrupt: ctrl_c()?,
            ctrl_break: ctrl_break()?,
            close: ctrl_close()?,
            shutdown: ctrl_shutdown()?,
        })
    }

    pub async fn recv(&mut self) {
        tokio::select! {
            _ = self.interrupt.recv() => {}
            _ = self.ctrl_break.recv() => {}
            _ = self.close.recv() => {}
            _ = self.shutdown.recv() => {}
        }
    }
}

#[derive(Serialize, Deserialize)]
#[serde(tag = "command", rename_all = "snake_case", deny_unknown_fields)]
pub enum IpcRequest {
    Focus,
    Import { path: PathBuf },
    ResetPassword,
}

#[derive(Serialize, Deserialize)]
#[serde(tag = "status", rename_all = "snake_case", deny_unknown_fields)]
pub enum IpcReply {
    Accepted {
        operation_id: Option<Uuid>,
        panel_url: Option<String>,
        setup_code: Option<String>,
    },
    Rejected {
        code: String,
        message_zh: String,
    },
}

impl From<AppError> for IpcReply {
    fn from(error: AppError) -> Self {
        Self::Rejected {
            code: error.code,
            message_zh: error.message_zh,
        }
    }
}

pub struct IpcCall {
    pub request: IpcRequest,
    pub reply: oneshot::Sender<IpcReply>,
}

const IPC_LIMIT: usize = 128 * 1024;
const IPC_TIMEOUT: Duration = Duration::from_secs(5);

pub(crate) async fn send_ipc(
    mut connection: impl AsyncRead + AsyncWrite + Unpin,
    request: &IpcRequest,
) -> io::Result<IpcReply> {
    time::timeout(IPC_TIMEOUT, async {
        write_frame(&mut connection, request).await?;
        read_frame(&mut connection).await
    })
    .await?
}

pub(crate) async fn receive_ipc(
    mut connection: impl AsyncRead + AsyncWrite + Unpin,
    calls: &mpsc::Sender<IpcCall>,
) -> io::Result<()> {
    time::timeout(IPC_TIMEOUT, async {
        let request: IpcRequest = read_frame(&mut connection).await?;
        if matches!(&request, IpcRequest::Import { path } if !path.is_absolute()) {
            return Err(io::Error::new(
                io::ErrorKind::InvalidInput,
                "IPC import path must be absolute",
            ));
        }
        let (reply, result) = oneshot::channel();
        calls
            .send(IpcCall { request, reply })
            .await
            .map_err(|_| disconnected())?;
        let result = result.await.map_err(|_| disconnected())?;
        write_frame(&mut connection, &result).await
    })
    .await?
}

fn disconnected() -> io::Error {
    io::Error::new(io::ErrorKind::BrokenPipe, "launcher IPC closed")
}

async fn read_frame<T: DeserializeOwned>(stream: &mut (impl AsyncRead + Unpin)) -> io::Result<T> {
    let length = stream.read_u32().await? as usize;
    if length > IPC_LIMIT {
        return Err(io::Error::new(
            io::ErrorKind::InvalidData,
            "IPC frame too large",
        ));
    }
    let mut bytes = vec![0; length];
    stream.read_exact(&mut bytes).await?;
    serde_json::from_slice(&bytes).map_err(io::Error::from)
}

async fn write_frame(
    stream: &mut (impl AsyncWrite + Unpin),
    value: &impl Serialize,
) -> io::Result<()> {
    let bytes = serde_json::to_vec(value)?;
    if bytes.len() > IPC_LIMIT {
        return Err(io::Error::new(
            io::ErrorKind::InvalidInput,
            "IPC frame too large",
        ));
    }
    stream.write_u32(bytes.len() as u32).await?;
    stream.write_all(&bytes).await?;
    stream.flush().await
}

#[cfg(windows)]
pub use super::tray_win::{IpcListener, forward_ipc};
#[cfg(unix)]
pub use unix_ipc::{IpcListener, forward_ipc};

#[cfg(unix)]
pub(super) mod unix_ipc {
    use std::{
        fs,
        os::unix::fs::{FileTypeExt, MetadataExt, PermissionsExt},
    };
    use tokio::{
        net::{UnixListener, UnixStream},
        sync::watch,
    };

    use crate::core::{DataDirLock, paths::create_private_dirs};

    use super::*;

    pub(in crate::web) struct PrivateUnixListener {
        listener: UnixListener,
        path: PathBuf,
        identity: (u64, u64),
    }

    impl PrivateUnixListener {
        /// The caller holds the daemon lock while replacing a stale socket.
        pub(in crate::web) fn bind(path: PathBuf) -> io::Result<Self> {
            create_private_dirs(path.parent().expect("socket parent")).map_err(io::Error::other)?;
            match socket_metadata(&path) {
                Ok(_) => fs::remove_file(&path)?,
                Err(error) if error.kind() == io::ErrorKind::NotFound => {}
                Err(error) => return Err(error),
            }
            let listener = UnixListener::bind(&path)?;
            let meta = socket_metadata(&path)?;
            let result = Self {
                listener,
                path,
                identity: (meta.dev(), meta.ino()),
            };
            fs::set_permissions(&result.path, fs::Permissions::from_mode(0o600))?;
            Ok(result)
        }

        pub(in crate::web) async fn accept(&self) -> io::Result<UnixStream> {
            loop {
                let (stream, _) = self.listener.accept().await?;
                if is_same_user(&stream).unwrap_or(false) {
                    return Ok(stream);
                }
            }
        }
    }

    pub struct IpcListener(PrivateUnixListener);

    impl IpcListener {
        pub fn bind(paths: &DataPaths, _lock: &DataDirLock) -> io::Result<Self> {
            Ok(Self(PrivateUnixListener::bind(
                paths.root.join("launcher.sock"),
            )?))
        }

        pub async fn serve(
            self,
            calls: mpsc::Sender<IpcCall>,
            mut shutdown: watch::Receiver<bool>,
        ) -> io::Result<()> {
            loop {
                let stream = tokio::select! {
                    _ = wait_for_shutdown(&mut shutdown) => break,
                    incoming = self.0.accept() => incoming?,
                };
                tokio::select! {
                    _ = wait_for_shutdown(&mut shutdown) => break,
                    _ = receive_ipc(stream, &calls) => {}
                }
            }
            Ok(())
        }
    }

    impl Drop for PrivateUnixListener {
        fn drop(&mut self) {
            if socket_metadata(&self.path)
                .is_ok_and(|meta| (meta.dev(), meta.ino()) == self.identity)
            {
                let _ = fs::remove_file(&self.path);
            }
        }
    }

    pub async fn forward_ipc(paths: &DataPaths, request: &IpcRequest) -> io::Result<IpcReply> {
        send_ipc(
            connect_private_socket(&paths.root.join("launcher.sock")).await?,
            request,
        )
        .await
    }

    pub(in crate::web) async fn connect_private_socket(path: &Path) -> io::Result<UnixStream> {
        let metadata = socket_metadata(path)?;
        if metadata.mode() & 0o777 != 0o600 {
            return Err(io::Error::new(
                io::ErrorKind::PermissionDenied,
                "IPC path must have mode 0600",
            ));
        }
        let stream = UnixStream::connect(path).await?;
        if !is_same_user(&stream)? {
            return Err(io::Error::new(
                io::ErrorKind::PermissionDenied,
                "IPC peer belongs to another user",
            ));
        }
        Ok(stream)
    }

    fn socket_metadata(path: &Path) -> io::Result<fs::Metadata> {
        let meta = fs::symlink_metadata(path)?;
        // geteuid has no pointer arguments and is safe to call at any time.
        if !meta.file_type().is_socket() || meta.uid() != unsafe { libc::geteuid() } {
            return Err(io::Error::new(
                io::ErrorKind::PermissionDenied,
                "IPC path must be a same-user socket",
            ));
        }
        Ok(meta)
    }

    fn is_same_user(stream: &UnixStream) -> io::Result<bool> {
        Ok(stream.peer_cred()?.uid() == unsafe { libc::geteuid() })
    }
}
