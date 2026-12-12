use std::fs::{File, OpenOptions, TryLockError};
use std::io::{Read, Write};
use std::net::{IpAddr, Ipv4Addr};
use std::path::{Path, PathBuf};

use serde::{Deserialize, Serialize};

use super::error::{AppError, AppResult};
use super::paths::{DataPaths, check_no_links, create_private_dirs, open_regular_path};
use super::txn::atomic_write;
use super::types::{GcPreset, HeapPolicy, SessionMode};

pub const CONFIG_SCHEMA_VERSION: u32 = 1;
pub const DEFAULT_WEB_PORT: u16 = 8787;
pub const HEAP_MIN_MIB: u64 = 4096;
const HEAP_WARNING_MIB: u64 = 6144;
const MIB: u64 = 1024 * 1024;
pub const HEAP_STEP_MIB: u64 = 256;
pub const G1_BALANCED_FLAGS: &[&str] = &[
    "-XX:+UseG1GC",
    "-XX:MaxGCPauseMillis=200",
    "-XX:+ParallelRefProcEnabled",
    "-XX:+DisableExplicitGC",
    "-XX:+ExitOnOutOfMemoryError",
];

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct LauncherConfig {
    pub schema_version: u32,
    pub setup_complete: bool,
    pub revision: u64,
    pub web: WebConfig,
    pub server: ServerConfig,
}

impl Default for LauncherConfig {
    fn default() -> Self {
        Self {
            schema_version: CONFIG_SCHEMA_VERSION,
            setup_complete: false,
            revision: 0,
            web: WebConfig::default(),
            server: ServerConfig::default(),
        }
    }
}

// These types omit Debug because the persisted configuration contains credentials and host paths.
#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct WebConfig {
    pub mode: SessionMode,
    pub bind: IpAddr,
    pub port: u16,
    pub public_origin: Option<String>,
    pub password_phc: Option<String>,
}

impl Default for WebConfig {
    fn default() -> Self {
        Self {
            mode: SessionMode::Local,
            bind: Ipv4Addr::LOCALHOST.into(),
            port: DEFAULT_WEB_PORT,
            public_origin: None,
            password_phc: None,
        }
    }
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ServerConfig {
    pub java_path: Option<PathBuf>,
    pub ram_mib: u64,
    pub auto_restart: bool,
}

impl Default for ServerConfig {
    fn default() -> Self {
        Self {
            java_path: None,
            // Placeholder floor only, pinned by the decision lock. The setup wizard
            // seeds its slider from `HeapPolicy::recommended_mib` instead, so a
            // fresh host never lands on this value.
            ram_mib: HEAP_MIN_MIB,
            auto_restart: false,
        }
    }
}

impl LauncherConfig {
    /// A missing config means the setup wizard has yet to save its first revision.
    pub fn load(path: &Path) -> AppResult<Self> {
        check_no_links(path)?;
        if !path.try_exists()? {
            return Ok(Self::default());
        }
        let mut text = String::new();
        open_regular_path(path)?.read_to_string(&mut text)?;
        let config: Self = toml::from_str(&text)
            .map_err(|_| AppError::new("RECOVERY_REQUIRED", "无法读取启动器配置"))?;
        config.validate()?;
        Ok(config)
    }

    pub fn encode(&self) -> AppResult<Vec<u8>> {
        self.validate()?;
        toml::to_string_pretty(self)
            .map(String::into_bytes)
            .map_err(|_| AppError::new("INTERNAL", "无法编码启动器配置"))
    }

    pub fn save(&self, path: &Path) -> AppResult<()> {
        atomic_write(path, &self.encode()?)
    }

    fn validate(&self) -> AppResult<()> {
        if self.schema_version != CONFIG_SCHEMA_VERSION {
            return Err(AppError::new("RECOVERY_REQUIRED", "启动器配置版本不受支持"));
        }
        if self.web.port == 0 {
            return Err(
                AppError::new("INVALID_SETTINGS", "面板端口必须为 1–65535").with_field("port")
            );
        }
        if self.web.mode == SessionMode::Local
            && (self.web.bind != IpAddr::from(Ipv4Addr::LOCALHOST)
                || self.web.public_origin.is_some())
        {
            return Err(
                AppError::new("INVALID_SETTINGS", "非默认本机入口需要远程口令模式")
                    .with_field("mode"),
            );
        }
        if self.server.ram_mib < HEAP_MIN_MIB || !self.server.ram_mib.is_multiple_of(HEAP_STEP_MIB)
        {
            return Err(
                AppError::new("INVALID_SETTINGS", "服务器内存必须符合堆大小和步长限制")
                    .with_field("ram_mib"),
            );
        }
        Ok(())
    }
}

#[derive(Debug)]
pub struct DataDirLock {
    _file: File,
}

impl DataDirLock {
    pub fn acquire(paths: &DataPaths) -> AppResult<Self> {
        Self::acquire_at(&paths.lock)
    }

    pub fn acquire_at(path: &Path) -> AppResult<Self> {
        if let Some(parent) = path
            .parent()
            .filter(|parent| !parent.as_os_str().is_empty())
        {
            create_private_dirs(parent)?;
        }
        check_no_links(path)?;
        let mut options = OpenOptions::new();
        options.read(true).write(true).create(true);
        #[cfg(unix)]
        {
            use std::os::unix::fs::OpenOptionsExt;
            options
                .mode(0o600)
                .custom_flags(libc::O_NOFOLLOW | libc::O_NONBLOCK);
        }
        #[cfg(windows)]
        {
            use std::os::windows::fs::OpenOptionsExt;
            use windows_sys::Win32::Storage::FileSystem::{
                FILE_FLAG_OPEN_REPARSE_POINT, FILE_SHARE_READ, FILE_SHARE_WRITE,
            };
            options
                .share_mode(FILE_SHARE_READ | FILE_SHARE_WRITE)
                .custom_flags(FILE_FLAG_OPEN_REPARSE_POINT);
        }
        let mut file = options.open(path)?;
        let metadata = file.metadata()?;
        if !metadata.is_file() || super::paths::is_link_or_reparse(&metadata) {
            return Err(AppError::new("INVALID_PATH", "启动器锁必须是普通文件"));
        }
        match file.try_lock() {
            Ok(()) => {}
            Err(TryLockError::WouldBlock) => {
                return Err(AppError::new("STATE_CONFLICT", "已有启动器使用此数据目录"));
            }
            Err(TryLockError::Error(error)) => return Err(error.into()),
        }
        // The PID is diagnostic; ownership comes from the retained OS lock handle.
        file.set_len(0)?;
        writeln!(file, "{}", std::process::id())?;
        file.sync_data()?;
        Ok(Self { _file: file })
    }
}

pub fn effective_system_memory(system: &sysinfo::System) -> (u64, u64) {
    let total = system.total_memory();
    let available = system.available_memory();
    #[cfg(target_os = "linux")]
    if let Some(limits) = system.cgroup_limits()
        && limits.total_memory > 0
    {
        return (
            total.min(limits.total_memory),
            available.min(limits.free_memory),
        );
    }
    (total, available)
}

pub fn host_heap_policy(server_pid: Option<u32>) -> HeapPolicy {
    let mut system = sysinfo::System::new();
    system.refresh_memory();
    let (total_bytes, mut available_bytes) = effective_system_memory(&system);
    if let Some(pid) = server_pid {
        let target = sysinfo::Pid::from_u32(pid);
        system.refresh_processes(sysinfo::ProcessesToUpdate::Some(&[target]), true);
        if let Some(process) = system.process(target) {
            available_bytes = available_bytes
                .saturating_add(process.memory())
                .min(total_bytes);
        }
    }
    compute_heap_policy(total_bytes / MIB, available_bytes / MIB)
}

pub fn compute_heap_policy(total_mib: u64, available_mib: u64) -> HeapPolicy {
    let reserve_mib = 2048.max(total_mib.div_ceil(4));
    let max_mib = round_heap_down(total_mib.saturating_sub(reserve_mib));
    let available_allowance_mib = round_heap_down(available_mib.saturating_sub(1024));
    let recommended_mib = (max_mib >= HEAP_MIN_MIB)
        .then(|| max_mib.min(available_allowance_mib.clamp(HEAP_MIN_MIB, 8192)));
    HeapPolicy {
        min_mib: HEAP_MIN_MIB,
        max_mib,
        recommended_mib,
        low_ram_warning: recommended_mib.is_some_and(|selected| {
            selected < HEAP_WARNING_MIB || selected > available_allowance_mib
        }),
        available_allowance_mib,
        step_mib: HEAP_STEP_MIB,
        preset: GcPreset::G1Balanced,
    }
}

fn round_heap_down(mib: u64) -> u64 {
    mib / HEAP_STEP_MIB * HEAP_STEP_MIB
}

impl HeapPolicy {
    pub fn validate_ram(&self, ram_mib: u64) -> AppResult<()> {
        if self.max_mib < self.min_mib {
            return Err(
                AppError::new("RAM_INSUFFICIENT", "主机可分配给服务器的内存不足 4096 MiB")
                    .with_field("ram_mib"),
            );
        }
        if !(self.min_mib..=self.max_mib).contains(&ram_mib)
            || !ram_mib.is_multiple_of(self.step_mib)
        {
            return Err(
                AppError::new("INVALID_SETTINGS", "堆大小超出允许范围或不符合步长")
                    .with_field("ram_mib"),
            );
        }
        Ok(())
    }
}

pub fn initial_heap_mib(ram_mib: u64) -> u64 {
    (ram_mib / 2).clamp(1024, 4096)
}
