use std::fs;
use std::io::{self, Read};
use std::path::{Path, PathBuf};
use std::process::Stdio;

use serde::{Deserialize, Serialize};
use tokio::process::{Child, Command};
use uuid::Uuid;

use crate::core::{
    error::{AppError, AppResult},
    paths::{DataPaths, check_no_links, open_regular_path},
    txn::atomic_write,
};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct RunMarker {
    pub run_id: Uuid,
    pub pid: u32,
    pub start_token: String,
}

fn marker_path(paths: &DataPaths) -> PathBuf {
    paths.staging.join("active-run.json")
}

fn intent_path(paths: &DataPaths) -> PathBuf {
    paths.staging.join("active-run.pending")
}

pub(crate) fn read_launch_intent(paths: &DataPaths) -> AppResult<Option<Uuid>> {
    let path = intent_path(paths);
    check_no_links(&path)?;
    if !path.try_exists()? {
        return Ok(None);
    }
    let mut id = String::new();
    open_regular_path(&path)?.take(37).read_to_string(&mut id)?;
    Uuid::parse_str(&id)
        .map(Some)
        .map_err(|_| AppError::new("RECOVERY_REQUIRED", "上次启动意向无法读取"))
}

fn clear_launch_intent(paths: &DataPaths, run_id: Uuid) -> AppResult<()> {
    match read_launch_intent(paths)? {
        Some(id) if id == run_id => Ok(fs::remove_file(intent_path(paths))?),
        Some(_) => Err(AppError::new("RECOVERY_REQUIRED", "启动意向已变更")),
        None => Ok(()),
    }
}

pub fn read_run_marker(paths: &DataPaths) -> AppResult<Option<RunMarker>> {
    let path = marker_path(paths);
    check_no_links(&path)?;
    if !path.try_exists()? {
        return Ok(None);
    }
    let mut bytes = Vec::new();
    open_regular_path(&path)?
        .take(4096)
        .read_to_end(&mut bytes)?;
    let marker: RunMarker = serde_json::from_slice(&bytes)
        .map_err(|_| AppError::new("RECOVERY_REQUIRED", "上次运行标记无法读取"))?;
    validate_pid(marker.pid)?;
    if marker.start_token.is_empty() {
        return Err(AppError::new(
            "RECOVERY_REQUIRED",
            "上次运行标记缺少启动标识",
        ));
    }
    Ok(Some(marker))
}

pub fn write_run_marker(paths: &DataPaths, marker: &RunMarker) -> AppResult<()> {
    let bytes =
        serde_json::to_vec(marker).map_err(|_| AppError::new("INTERNAL", "无法编码运行标记"))?;
    atomic_write(&marker_path(paths), &bytes)
}

pub fn clear_run_marker(paths: &DataPaths, run_id: Uuid) -> AppResult<()> {
    match read_run_marker(paths)? {
        Some(marker) if marker.run_id == run_id => {
            clear_launch_intent(paths, run_id)?;
            fs::remove_file(marker_path(paths))?;
            Ok(())
        }
        Some(_) => Err(AppError::new("RECOVERY_REQUIRED", "运行标记已变更")),
        None => clear_launch_intent(paths, run_id),
    }
}

pub fn start_token(pid: u32) -> AppResult<Option<String>> {
    validate_pid(pid)?;
    native::start_token(pid).map_err(|_| AppError::new("RECOVERY_REQUIRED", "无法确认进程启动标识"))
}

pub fn marker_is_live(marker: &RunMarker) -> AppResult<bool> {
    Ok(start_token(marker.pid)?.as_deref() == Some(marker.start_token.as_str()))
}

fn validate_pid(pid: u32) -> AppResult<()> {
    if !(2..=i32::MAX as u32).contains(&pid) {
        return Err(AppError::new(
            "RECOVERY_REQUIRED",
            "上次运行标记的进程编号无效",
        ));
    }
    Ok(())
}

#[derive(Clone, Copy)]
pub enum ProcessKind {
    Game,
    Installer,
}

pub struct IsolatedChild {
    pub child: Child,
    tree: native::Tree,
}

impl IsolatedChild {
    /// The caller authorizes termination of this exact child tree. The game
    /// supervisor invokes this only after consuming its run-bound confirmation.
    pub fn terminate_process_tree(&mut self) -> io::Result<bool> {
        if self.child.try_wait()?.is_some() {
            return Ok(false);
        }
        self.tree.terminate()?;
        Ok(true)
    }
}

pub fn spawn_isolated(command: &mut Command, kind: ProcessKind) -> io::Result<IsolatedChild> {
    spawn_with(command, kind, |_| Ok(()))
}

pub(crate) fn spawn_game(
    command: &mut Command,
    paths: &DataPaths,
    run_id: Uuid,
) -> AppResult<(IsolatedChild, Option<AppError>)> {
    if read_run_marker(paths)?.is_some() || read_launch_intent(paths)?.is_some() {
        return Err(AppError::new(
            "RECOVERY_REQUIRED",
            "上次服务器运行尚未完成恢复",
        ));
    }
    // A crash between exec and storing the child PID must conservatively
    // leave the next daemon blocked even if it cannot identify the child.
    atomic_write(&intent_path(paths), run_id.to_string().as_bytes())?;
    let mut registration_error = None;
    let result = spawn_with(command, ProcessKind::Game, |child| {
        let register = || {
            let pid = child
                .id()
                .ok_or_else(|| io::Error::other("missing child PID"))?;
            let token = native::child_token(pid, child)?;
            write_run_marker(
                paths,
                &RunMarker {
                    run_id,
                    pid,
                    start_token: token,
                },
            )?;
            clear_launch_intent(paths, run_id)
        };
        if let Err(error) = register() {
            registration_error = Some(error);
            #[cfg(windows)]
            return Err(io::Error::other("could not persist run identity"));
        }
        // On Unix the program has already exec'ed. Preserve the child and
        // its pipes so the supervisor can stop it through the normal path.
        Ok(())
    });
    match result {
        Ok(child) => Ok((child, registration_error)),
        Err(error) => {
            clear_launch_intent(paths, run_id)?;
            Err(registration_error.unwrap_or_else(|| {
                let mut result = AppError::from(error);
                if result.code == "INTERNAL" {
                    result.message_zh = "无法创建隔离的服务器进程".into();
                }
                result
            }))
        }
    }
}

fn spawn_with(
    command: &mut Command,
    kind: ProcessKind,
    register: impl FnOnce(&Child) -> io::Result<()>,
) -> io::Result<IsolatedChild> {
    command
        .stdin(Stdio::piped())
        .stdout(Stdio::piped())
        .stderr(Stdio::piped());
    command.kill_on_drop(false);
    native::spawn(command, kind, register)
}

pub fn free_space(path: &Path) -> AppResult<u64> {
    check_no_links(path)?;
    Ok(native::free_space(path)?)
}

#[cfg(unix)]
mod native {
    use super::*;
    use std::ffi::CString;
    use std::os::unix::ffi::OsStrExt;

    pub(super) struct Tree(libc::pid_t);

    impl Tree {
        pub(super) fn terminate(&self) -> io::Result<()> {
            // The caller still owns the unreaped leader.
            if unsafe { libc::killpg(self.0, libc::SIGKILL) } == 0 {
                return Ok(());
            }
            let error = io::Error::last_os_error();
            if error.raw_os_error() == Some(libc::ESRCH) {
                Ok(())
            } else {
                Err(error)
            }
        }
    }

    pub(super) fn spawn(
        command: &mut Command,
        _kind: ProcessKind,
        register: impl FnOnce(&Child) -> io::Result<()>,
    ) -> io::Result<IsolatedChild> {
        unsafe {
            command.pre_exec(|| {
                if libc::setsid() == -1 {
                    return Err(io::Error::last_os_error());
                }
                Ok(())
            });
        }
        let mut child = command.spawn()?;
        let pid = child
            .id()
            .ok_or_else(|| io::Error::other("missing child PID"))?;
        if let Err(error) = register(&child) {
            // Launch never completed registration. Close stdin so the child
            // can exit on EOF. Do not forcibly terminate a game during setup.
            child.stdin.take();
            tokio::spawn(async move {
                let _ = child.wait().await;
            });
            return Err(error);
        }
        Ok(IsolatedChild {
            child,
            tree: Tree(pid as libc::pid_t),
        })
    }

    #[cfg(target_os = "linux")]
    fn identity(pid: u32) -> io::Result<Option<(bool, String)>> {
        let stat = match fs::read_to_string(format!("/proc/{pid}/stat")) {
            Ok(stat) => stat,
            Err(error) if error.kind() == io::ErrorKind::NotFound => {
                // Distinguish absence from an inaccessible or unmounted procfs.
                if unsafe { libc::kill(pid as libc::pid_t, 0) } != 0
                    && io::Error::last_os_error().raw_os_error() == Some(libc::ESRCH)
                {
                    return Ok(None);
                }
                return Err(error);
            }
            Err(error) => return Err(error),
        };
        let (_, fields) = stat.rsplit_once(')').ok_or_else(bad_stat)?;
        let mut fields = fields.split_whitespace();
        let state = fields.next().ok_or_else(bad_stat)?;
        // Field 22 after consuming field 3 (state).
        let started = fields.nth(18).ok_or_else(bad_stat)?;
        let boot = fs::read_to_string("/proc/sys/kernel/random/boot_id")?;
        Ok(Some((
            !matches!(state, "Z" | "X"),
            format!("{}:{started}", boot.trim()),
        )))
    }

    #[cfg(target_os = "linux")]
    fn bad_stat() -> io::Error {
        io::Error::new(io::ErrorKind::InvalidData, "invalid /proc stat")
    }

    #[cfg(target_os = "macos")]
    fn identity(pid: u32) -> io::Result<Option<(bool, String)>> {
        let mut info: libc::proc_bsdinfo = unsafe { std::mem::zeroed() };
        let size = std::mem::size_of_val(&info) as libc::c_int;
        let result = unsafe {
            libc::proc_pidinfo(
                pid as _,
                libc::PROC_PIDTBSDINFO,
                0,
                (&mut info as *mut libc::proc_bsdinfo).cast(),
                size,
            )
        };
        if result != size {
            if unsafe { libc::kill(pid as _, 0) } != 0
                && io::Error::last_os_error().raw_os_error() == Some(libc::ESRCH)
            {
                return Ok(None);
            }
            return Err(io::Error::other("process identity unavailable"));
        }
        Ok(Some((
            info.pbi_status != 5,
            format!("{}:{}", info.pbi_start_tvsec, info.pbi_start_tvusec),
        )))
    }

    #[cfg(not(any(target_os = "linux", target_os = "macos")))]
    fn identity(pid: u32) -> io::Result<Option<(bool, String)>> {
        if unsafe { libc::kill(pid as _, 0) } != 0
            && io::Error::last_os_error().raw_os_error() == Some(libc::ESRCH)
        {
            return Ok(None);
        }
        Err(io::Error::new(
            io::ErrorKind::Unsupported,
            "exact process identity unavailable",
        ))
    }

    pub(super) fn start_token(pid: u32) -> io::Result<Option<String>> {
        Ok(identity(pid)?
            .filter(|(alive, _)| *alive)
            .map(|(_, token)| token))
    }

    pub(super) fn child_token(pid: u32, _child: &Child) -> io::Result<String> {
        identity(pid)?
            .map(|(_, token)| token)
            .ok_or_else(|| io::Error::other("child identity unavailable"))
    }

    pub(super) fn free_space(path: &Path) -> io::Result<u64> {
        let path = CString::new(path.as_os_str().as_bytes())?;
        let mut stat = std::mem::MaybeUninit::<libc::statvfs>::uninit();
        if unsafe { libc::statvfs(path.as_ptr(), stat.as_mut_ptr()) } != 0 {
            return Err(io::Error::last_os_error());
        }
        let stat = unsafe { stat.assume_init() };
        Ok((stat.f_bavail as u64).saturating_mul(stat.f_frsize as u64))
    }
}

#[cfg(windows)]
mod native {
    use super::*;
    use std::os::windows::io::{AsRawHandle, FromRawHandle, OwnedHandle};
    use windows_sys::Win32::Foundation::{
        ERROR_INVALID_PARAMETER, FILETIME, HANDLE, INVALID_HANDLE_VALUE, WAIT_OBJECT_0,
        WAIT_TIMEOUT,
    };
    use windows_sys::Win32::Storage::FileSystem::GetDiskFreeSpaceExW;
    use windows_sys::Win32::System::JobObjects::{
        AssignProcessToJobObject, CreateJobObjectW, JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE,
        JOBOBJECT_EXTENDED_LIMIT_INFORMATION, JobObjectExtendedLimitInformation,
        SetInformationJobObject, TerminateJobObject,
    };
    use windows_sys::Win32::System::Threading::*;

    // ToolHelp is not enabled in the crate's fixed Windows feature set. These
    // declarations are the Win32 SDK's THREADENTRY32 and thread-only API.
    #[repr(C)]
    struct ThreadEntry {
        size: u32,
        usage: u32,
        id: u32,
        owner: u32,
        base_priority: i32,
        delta_priority: i32,
        flags: u32,
    }
    #[link(name = "kernel32")]
    unsafe extern "system" {
        fn CreateToolhelp32Snapshot(flags: u32, process_id: u32) -> HANDLE;
        fn Thread32First(snapshot: HANDLE, entry: *mut ThreadEntry) -> i32;
        fn Thread32Next(snapshot: HANDLE, entry: *mut ThreadEntry) -> i32;
    }

    pub(super) struct Tree(OwnedHandle);

    impl Tree {
        pub(super) fn terminate(&self) -> io::Result<()> {
            checked(unsafe { TerminateJobObject(self.0.as_raw_handle(), 1) })
        }
    }

    fn checked(code: i32) -> io::Result<()> {
        if code == 0 {
            Err(io::Error::last_os_error())
        } else {
            Ok(())
        }
    }

    fn own(handle: HANDLE) -> io::Result<OwnedHandle> {
        if handle.is_null() || handle == INVALID_HANDLE_VALUE {
            return Err(io::Error::last_os_error());
        }
        Ok(unsafe { OwnedHandle::from_raw_handle(handle) })
    }

    fn main_thread(pid: u32) -> io::Result<OwnedHandle> {
        const TH32CS_SNAPTHREAD: u32 = 0x0000_0004;
        let snapshot = own(unsafe { CreateToolhelp32Snapshot(TH32CS_SNAPTHREAD, 0) })?;
        let mut entry: ThreadEntry = unsafe { std::mem::zeroed() };
        let size = std::mem::size_of_val(&entry) as u32;
        entry.size = size;
        checked(unsafe { Thread32First(snapshot.as_raw_handle(), &mut entry) })?;
        loop {
            if entry.owner == pid {
                return own(unsafe { OpenThread(THREAD_SUSPEND_RESUME, 0, entry.id) });
            }
            entry.size = size;
            checked(unsafe { Thread32Next(snapshot.as_raw_handle(), &mut entry) })?;
        }
    }

    pub(super) fn spawn(
        command: &mut Command,
        kind: ProcessKind,
        register: impl FnOnce(&Child) -> io::Result<()>,
    ) -> io::Result<IsolatedChild> {
        let job = Tree(own(unsafe {
            CreateJobObjectW(std::ptr::null(), std::ptr::null())
        })?);
        if matches!(kind, ProcessKind::Installer) {
            let mut limits: JOBOBJECT_EXTENDED_LIMIT_INFORMATION = unsafe { std::mem::zeroed() };
            limits.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
            checked(unsafe {
                SetInformationJobObject(
                    job.0.as_raw_handle(),
                    JobObjectExtendedLimitInformation,
                    (&limits as *const JOBOBJECT_EXTENDED_LIMIT_INFORMATION).cast(),
                    std::mem::size_of_val(&limits) as u32,
                )
            })?;
        }
        // Suspend the primary thread so it cannot spawn descendants before the
        // Job assignment or start using world files before the marker is durable.
        command.creation_flags(CREATE_SUSPENDED | CREATE_NO_WINDOW);
        let mut child = command.spawn()?;
        let setup = (|| {
            let process = child
                .raw_handle()
                .ok_or_else(|| io::Error::other("missing process handle"))?;
            checked(unsafe { AssignProcessToJobObject(job.0.as_raw_handle(), process) })?;
            let thread = main_thread(
                child
                    .id()
                    .ok_or_else(|| io::Error::other("missing child PID"))?,
            )?;
            register(&child)?;
            if unsafe { ResumeThread(thread.as_raw_handle()) } == u32::MAX {
                return Err(io::Error::last_os_error());
            }
            Ok(())
        })();
        if let Err(error) = setup {
            // The primary thread never ran.
            let _ = child.start_kill();
            tokio::spawn(async move {
                let _ = child.wait().await;
            });
            return Err(error);
        }
        Ok(IsolatedChild { child, tree: job })
    }

    fn token_from_handle(handle: HANDLE) -> io::Result<String> {
        let mut created = FILETIME::default();
        let mut exited = FILETIME::default();
        let mut kernel = FILETIME::default();
        let mut user = FILETIME::default();
        checked(unsafe {
            GetProcessTimes(handle, &mut created, &mut exited, &mut kernel, &mut user)
        })?;
        Ok(
            ((u64::from(created.dwHighDateTime) << 32) | u64::from(created.dwLowDateTime))
                .to_string(),
        )
    }

    pub(super) fn child_token(_pid: u32, child: &Child) -> io::Result<String> {
        token_from_handle(
            child
                .raw_handle()
                .ok_or_else(|| io::Error::other("missing process handle"))?,
        )
    }

    pub(super) fn start_token(pid: u32) -> io::Result<Option<String>> {
        let handle = match own(unsafe {
            OpenProcess(
                PROCESS_QUERY_LIMITED_INFORMATION | PROCESS_SYNCHRONIZE,
                0,
                pid,
            )
        }) {
            Ok(handle) => handle,
            Err(error) if error.raw_os_error() == Some(ERROR_INVALID_PARAMETER as i32) => {
                return Ok(None);
            }
            Err(error) => return Err(error),
        };
        match unsafe { WaitForSingleObject(handle.as_raw_handle(), 0) } {
            WAIT_TIMEOUT => token_from_handle(handle.as_raw_handle()).map(Some),
            WAIT_OBJECT_0 => Ok(None),
            _ => Err(io::Error::last_os_error()),
        }
    }

    pub(super) fn free_space(path: &Path) -> io::Result<u64> {
        let path = crate::core::paths::windows_wide_path(path);
        let mut available = 0;
        checked(unsafe {
            GetDiskFreeSpaceExW(
                path.as_ptr(),
                &mut available,
                std::ptr::null_mut(),
                std::ptr::null_mut(),
            )
        })?;
        Ok(available)
    }
}
