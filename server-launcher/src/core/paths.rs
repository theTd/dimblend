use std::env;
use std::ffi::OsStr;
use std::fs::{self, File, Metadata};
use std::io;
use std::path::{Component, Path, PathBuf};

use unicode_casefold::UnicodeCaseFold;
use unicode_normalization::UnicodeNormalization;

use super::error::{AppError, AppResult};

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DataPaths {
    pub root: PathBuf,
    pub config: PathBuf,
    pub manifest: PathBuf,
    pub lock: PathBuf,
    pub runtime: PathBuf,
    pub java: PathBuf,
    pub installers: PathBuf,
    pub installer: PathBuf,
    pub https: PathBuf,
    pub server: PathBuf,
    pub backups: PathBuf,
    pub world_backups: PathBuf,
    pub update_backups: PathBuf,
    pub staging: PathBuf,
    pub imports: PathBuf,
    pub downloads: PathBuf,
    pub journal: PathBuf,
    pub diagnostics: PathBuf,
    pub logs: PathBuf,
}

impl DataPaths {
    pub fn new(root: impl AsRef<Path>) -> AppResult<Self> {
        let root = resolve_existing_prefix(root.as_ref())?;
        let runtime = root.join("runtime");
        let installers = runtime.join("installers");
        let staging = root.join("staging");
        let backups = root.join("backups");
        Ok(Self {
            config: root.join("launcher.toml"),
            manifest: root.join("managed-manifest.json"),
            lock: root.join("launcher.lock"),
            server: root.join("server"),
            logs: root.join("logs"),
            java: runtime.join("jre21"),
            installer: installers.join("neoforge-21.1.249-installer.jar"),
            https: runtime.join("https"),
            world_backups: backups.join("world"),
            update_backups: backups.join("updates"),
            imports: staging.join("imports"),
            downloads: staging.join("downloads"),
            journal: staging.join("journal"),
            diagnostics: staging.join("diagnostics"),
            root,
            runtime,
            installers,
            backups,
            staging,
        })
    }

    pub fn from_override(root: Option<&Path>) -> AppResult<Self> {
        Self::new(match root {
            Some(path) => path.to_owned(),
            None => default_data_dir()?,
        })
    }

    pub fn create_layout(&self) -> AppResult<()> {
        for dir in [
            &self.root,
            &self.server,
            &self.installers,
            &self.https,
            &self.logs,
            &self.world_backups,
            &self.update_backups,
            &self.imports,
            &self.downloads,
            &self.journal,
            &self.diagnostics,
        ] {
            create_private_dirs(dir)?;
        }
        Ok(())
    }

    /// Run under the data directory lock after journal recovery, before accepting imports.
    ///
    /// Cleanup is best effort per entry: a stale handle held by antivirus or the
    /// indexer must never turn the next start into `recovery_required`.
    pub(crate) fn sweep_orphan_staging(&self) -> AppResult<()> {
        check_no_links(&self.imports)?;
        for entry in fs::read_dir(&self.imports)? {
            let entry = match entry {
                Ok(entry) => entry,
                Err(error) => {
                    tracing::warn!(%error, "跳过无法读取的导入暂存条目，下次启动再试");
                    continue;
                }
            };
            let metadata = match fs::symlink_metadata(entry.path()) {
                Ok(metadata) => metadata,
                Err(error) => {
                    tracing::warn!(%error, path = %entry.path().display(), "跳过无法检查的导入暂存条目，下次启动再试");
                    continue;
                }
            };
            if metadata.is_dir() && !is_link_or_reparse(&metadata) {
                if let Err(error) = fs::remove_dir_all(entry.path()) {
                    tracing::warn!(%error, path = %entry.path().display(), "遗留导入暂存目录暂时无法删除，下次启动再试");
                }
            }
        }
        for dir in [&self.staging, &self.imports, &self.downloads] {
            check_no_links(dir)?;
            for name in ["temurin.zip", "temurin.tar.gz"] {
                let path = dir.join(name);
                match fs::symlink_metadata(&path) {
                    Ok(meta) if meta.is_file() && !is_link_or_reparse(&meta) => {
                        if let Err(error) = fs::remove_file(&path) {
                            tracing::warn!(%error, path = %path.display(), "临时下载归档暂时无法删除，下次启动再试");
                        }
                    }
                    Ok(_) => {}
                    Err(error) if error.kind() == io::ErrorKind::NotFound => {}
                    Err(error) => return Err(error.into()),
                }
            }
        }
        Ok(())
    }

    pub fn ensure_import_disjoint(&self, source: &Path) -> AppResult<()> {
        ensure_no_overlap(&self.root, source)
    }
}

pub fn default_data_dir() -> AppResult<PathBuf> {
    #[cfg(windows)]
    let location = env::var_os("LOCALAPPDATA")
        .filter(|path| !path.is_empty())
        .map(|path| {
            PathBuf::from(path)
                .join("TrainTripWorld")
                .join("ServerLauncher")
        });
    #[cfg(unix)]
    let location = env::var_os("XDG_DATA_HOME")
        .map(PathBuf::from)
        .filter(|path| path.is_absolute())
        .or_else(|| directories::BaseDirs::new().map(|dirs| dirs.home_dir().join(".local/share")))
        .map(|path| path.join("traintripworld-server-launcher"));
    location.ok_or_else(|| AppError::new("INVALID_PATH", "无法确定默认数据目录，请指定 --data-dir"))
}

pub fn normalize_absolute(path: &Path) -> AppResult<PathBuf> {
    if path.as_os_str().is_empty() {
        return Err(invalid(path));
    }
    #[cfg(windows)]
    reject_device_namespace(path)?;
    let absolute = std::path::absolute(path)?;
    let mut normalized = PathBuf::new();
    for component in absolute.components() {
        match component {
            Component::ParentDir => {
                check_no_links(&normalized)?;
                normalized.pop();
            }
            Component::CurDir => {}
            Component::Normal(name) => {
                validate_component(name.to_str().ok_or_else(|| invalid(path))?)?;
                normalized.push(name);
            }
            root => normalized.push(root),
        }
    }
    Ok(normalized)
}

#[cfg(windows)]
fn reject_device_namespace(path: &Path) -> AppResult<()> {
    use std::path::Prefix;
    if let Some(Component::Prefix(prefix)) = path.components().next()
        && matches!(prefix.kind(), Prefix::DeviceNS(_) | Prefix::Verbatim(_))
    {
        return Err(invalid(path));
    }
    Ok(())
}

/// Return a relative path preserving its on-disk spelling.
pub fn validate_relative_path(value: &str) -> AppResult<PathBuf> {
    for part in value.split('/') {
        validate_component(part)?;
    }
    Ok(value.split('/').collect())
}

fn validate_component(part: &str) -> AppResult<()> {
    let stem = part
        .split('.')
        .next()
        .unwrap_or_default()
        .trim_end_matches(' ')
        .to_ascii_uppercase();
    let device = matches!(
        stem.as_str(),
        "CON" | "PRN" | "AUX" | "NUL" | "CONIN$" | "CONOUT$"
    ) || ["COM", "LPT"].iter().any(|prefix| {
        stem.strip_prefix(prefix).is_some_and(|suffix| {
            matches!(
                suffix,
                "1" | "2" | "3" | "4" | "5" | "6" | "7" | "8" | "9" | "¹" | "²" | "³"
            )
        })
    });
    if part.is_empty()
        || part.ends_with(['.', ' '])
        || device
        || part
            .chars()
            .any(|c| c.is_control() || matches!(c, '\\' | ':' | '<' | '>' | '"' | '|' | '?' | '*'))
    {
        return Err(invalid(Path::new(part)));
    }
    Ok(())
}

pub fn conflict_key(value: &str) -> String {
    value.nfc().case_fold().nfc().collect()
}

fn invalid(path: &Path) -> AppError {
    AppError::new("INVALID_PATH", "路径包含不安全的名称、链接或文件类型")
        .with_paths(vec![path.to_string_lossy().into_owned()])
}

pub fn is_link_or_reparse(metadata: &Metadata) -> bool {
    #[cfg(windows)]
    {
        use std::os::windows::fs::MetadataExt;
        use windows_sys::Win32::Storage::FileSystem::FILE_ATTRIBUTE_REPARSE_POINT;
        metadata.file_attributes() & FILE_ATTRIBUTE_REPARSE_POINT != 0
    }
    #[cfg(unix)]
    metadata.file_type().is_symlink()
}

/// Inspect every existing path component. A missing suffix is allowed.
pub fn check_no_links(path: &Path) -> AppResult<()> {
    let mut prefix = PathBuf::new();
    for component in path.components() {
        prefix.push(component);
        if matches!(component, Component::Prefix(_)) {
            continue;
        }
        match fs::symlink_metadata(&prefix) {
            Ok(metadata)
                if is_link_or_reparse(&metadata) || !(metadata.is_file() || metadata.is_dir()) =>
            {
                return Err(invalid(&prefix));
            }
            Ok(_) => {}
            Err(error) if error.kind() == io::ErrorKind::NotFound => break,
            Err(error) => return Err(error.into()),
        }
    }
    Ok(())
}

pub fn checked_join(root: &Path, relative: &str) -> AppResult<PathBuf> {
    let path = root.join(validate_relative_path(relative)?);
    check_no_links(&path)?;
    Ok(path)
}

pub fn open_regular(root: &Path, relative: &str) -> AppResult<File> {
    open_regular_path(&root.join(validate_relative_path(relative)?))
}

pub fn open_regular_path(path: &Path) -> AppResult<File> {
    let absolute = normalize_absolute(path)?;
    let file = open_no_follow(&absolute)?;
    let metadata = file.metadata()?;
    if is_link_or_reparse(&metadata) || !metadata.is_file() {
        return Err(invalid(&absolute));
    }
    Ok(file)
}

#[cfg(unix)]
pub(crate) fn open_directory_path(path: &Path) -> AppResult<File> {
    let file = open_no_follow(&normalize_absolute(path)?)?;
    if !file.metadata()?.is_dir() {
        return Err(invalid(path));
    }
    Ok(file)
}

#[cfg(unix)]
fn open_no_follow(path: &Path) -> AppResult<File> {
    use std::ffi::CString;
    use std::os::fd::{AsRawFd, FromRawFd};
    use std::os::unix::ffi::OsStrExt;

    let mut directory = File::open("/")?;
    let mut parts = path
        .components()
        .filter_map(|part| match part {
            Component::Normal(name) => Some(name),
            _ => None,
        })
        .peekable();
    while let Some(name) = parts.next() {
        let name = CString::new(name.as_bytes()).map_err(|_| invalid(path))?;
        let mut flags = libc::O_RDONLY | libc::O_CLOEXEC | libc::O_NOFOLLOW | libc::O_NONBLOCK;
        if parts.peek().is_some() {
            flags |= libc::O_DIRECTORY;
        }
        // Each name is one checked component relative to an open parent descriptor.
        let fd = unsafe { libc::openat(directory.as_raw_fd(), name.as_ptr(), flags) };
        if fd < 0 {
            let error = io::Error::last_os_error();
            if matches!(error.raw_os_error(), Some(libc::ELOOP | libc::ENOTDIR)) {
                return Err(invalid(path));
            }
            return Err(error.into());
        }
        // openat returned a new descriptor owned by this scope.
        directory = unsafe { File::from_raw_fd(fd) };
    }
    Ok(directory)
}

#[cfg(windows)]
fn open_no_follow(path: &Path) -> AppResult<File> {
    let mut handles = open_pinned_path(path, true)?;
    handles.pop().ok_or_else(|| invalid(path))
}

#[cfg(windows)]
pub(crate) fn pin_directory_path(path: &Path) -> AppResult<Vec<File>> {
    let handles = open_pinned_path(&normalize_absolute(path)?, false)?;
    let directory = handles.last().ok_or_else(|| invalid(path))?;
    if !directory.metadata()?.is_dir() {
        return Err(invalid(path));
    }
    Ok(handles)
}

#[cfg(windows)]
fn open_pinned_path(path: &Path, read_leaf: bool) -> AppResult<Vec<File>> {
    use std::os::windows::fs::OpenOptionsExt;
    use windows_sys::Win32::Storage::FileSystem::{
        FILE_FLAG_BACKUP_SEMANTICS, FILE_FLAG_OPEN_REPARSE_POINT, FILE_READ_ATTRIBUTES,
        FILE_SHARE_READ, FILE_SHARE_WRITE,
    };

    let mut handles = Vec::new();
    let mut prefix = PathBuf::new();
    let mut parts = path.components().peekable();
    while let Some(part) = parts.next() {
        prefix.push(part);
        if matches!(part, Component::Prefix(_) | Component::RootDir) && parts.peek().is_some() {
            continue;
        }
        // Omit FILE_SHARE_DELETE so every verified ancestor is pinned until the leaf is open.
        let mut options = fs::OpenOptions::new();
        if parts.peek().is_none() && read_leaf {
            options.read(true);
        } else {
            options.access_mode(FILE_READ_ATTRIBUTES);
        }
        let file = options
            .share_mode(FILE_SHARE_READ | FILE_SHARE_WRITE)
            .custom_flags(FILE_FLAG_OPEN_REPARSE_POINT | FILE_FLAG_BACKUP_SEMANTICS)
            .open(&prefix)
            .map_err(|error| {
                AppError::from(error).with_paths(vec![prefix.display().to_string()])
            })?;
        let metadata = file.metadata()?;
        if is_link_or_reparse(&metadata) {
            return Err(invalid(&prefix));
        }
        if parts.peek().is_some() && !metadata.is_dir() {
            return Err(invalid(&prefix));
        }
        handles.push(file);
    }
    Ok(handles)
}

#[cfg(windows)]
pub(crate) fn windows_wide_path(path: &Path) -> Vec<u16> {
    use std::os::windows::ffi::OsStrExt;
    use std::path::Prefix;

    let wide: Vec<_> = path.as_os_str().encode_wide().collect();
    let mut path_wide = Vec::new();
    if let Some(Component::Prefix(prefix)) = path.components().next() {
        match prefix.kind() {
            Prefix::Disk(_) => path_wide.extend(r"\\?\".encode_utf16()),
            Prefix::UNC(_, _) => {
                path_wide.extend(r"\\?\UNC\".encode_utf16());
                path_wide.extend(wide[2..].iter().copied());
                path_wide.push(0);
                return path_wide;
            }
            _ => {}
        }
    }
    path_wide.extend(wide);
    path_wide.push(0);
    path_wide
}

/// `fs::canonicalize` and `std::path::absolute` answer with a verbatim (`\\?\`)
/// path. `launcher.toml` and the panel keep the DOS/UNC spelling instead, so the
/// stored Java executable stays copy-pasteable in Explorer.
pub fn strip_verbatim_prefix(path: &Path) -> PathBuf {
    #[cfg(windows)]
    {
        use std::ffi::OsString;
        use std::os::windows::ffi::{OsStrExt, OsStringExt};
        use std::path::Prefix;

        let Some(Component::Prefix(prefix)) = path.components().next() else {
            return path.to_owned();
        };
        let mut wide: Vec<_> = path.as_os_str().encode_wide().collect();
        match prefix.kind() {
            Prefix::VerbatimDisk(_) => {
                wide.drain(..4);
            }
            Prefix::VerbatimUNC(_, _) => {
                wide.drain(2..8);
            }
            _ => return path.to_owned(),
        }
        OsString::from_wide(&wide).into()
    }
    #[cfg(not(windows))]
    path.to_owned()
}

pub fn ensure_no_overlap(data: &Path, source: &Path) -> AppResult<()> {
    let data = resolve_existing_prefix(data)?;
    let source = resolve_existing_prefix(source)?;
    if contains_path(&data, &source) || contains_path(&source, &data) {
        return Err(AppError::new("INVALID_PATH", "导入来源与数据目录重叠")
            .with_paths(vec![source.to_string_lossy().into_owned()]));
    }
    Ok(())
}

fn contains_path(parent: &Path, child: &Path) -> bool {
    let parent = parent
        .components()
        .map(|part| overlap_key(part.as_os_str()))
        .collect::<Vec<_>>();
    let child = child
        .components()
        .map(|part| overlap_key(part.as_os_str()))
        .collect::<Vec<_>>();
    child.starts_with(&parent)
}

fn overlap_key(part: &OsStr) -> String {
    conflict_key(&part.to_string_lossy())
}

fn resolve_existing_prefix(path: &Path) -> AppResult<PathBuf> {
    let normalized = normalize_absolute(path)?;
    check_no_links(&normalized)?;
    let mut path = normalized.as_path();
    let mut missing = Vec::new();
    loop {
        match fs::canonicalize(path) {
            Ok(mut canonical) => {
                canonical.extend(missing.into_iter().rev());
                return Ok(canonical);
            }
            Err(error) if error.kind() == io::ErrorKind::NotFound => {
                missing.push(path.file_name().ok_or_else(|| invalid(path))?);
                path = path.parent().ok_or_else(|| invalid(path))?;
            }
            Err(error) => return Err(error.into()),
        }
    }
}

/// Windows short-name aliases and native case collisions resolve to the existing spelling.
#[cfg(windows)]
pub fn check_native_spelling(path: &Path) -> AppResult<()> {
    for ancestor in path
        .ancestors()
        .take_while(|ancestor| ancestor.file_name().is_some())
    {
        match fs::canonicalize(ancestor) {
            Ok(canonical) if canonical.file_name() != ancestor.file_name() => {
                return Err(AppError::new("FILE_CONFLICT", "目标卷已有同名或别名文件")
                    .with_paths(vec![ancestor.to_string_lossy().into_owned()]));
            }
            Ok(_) => {}
            Err(error) if error.kind() == io::ErrorKind::NotFound => {}
            Err(error) => return Err(error.into()),
        }
    }
    Ok(())
}

pub fn create_private_dirs(path: &Path) -> AppResult<()> {
    check_no_links(path)?;
    match fs::symlink_metadata(path) {
        Ok(metadata) if metadata.is_dir() => return Ok(()),
        Ok(_) => return Err(invalid(path)),
        Err(error) if error.kind() == io::ErrorKind::NotFound => {}
        Err(error) => return Err(error.into()),
    }
    if let Some(parent) = path
        .parent()
        .filter(|parent| !parent.as_os_str().is_empty())
    {
        create_private_dirs(parent)?;
    }
    match create_private_dir(path) {
        Ok(()) => Ok(()),
        Err(error) if error.kind() == io::ErrorKind::AlreadyExists => {
            check_no_links(path)?;
            if path.is_dir() {
                Ok(())
            } else {
                Err(invalid(path))
            }
        }
        Err(error) => Err(error.into()),
    }
}

#[cfg(unix)]
fn create_private_dir(path: &Path) -> io::Result<()> {
    use std::os::unix::fs::DirBuilderExt;
    fs::DirBuilder::new().mode(0o700).create(path)
}

#[cfg(windows)]
fn create_private_dir(path: &Path) -> io::Result<()> {
    use windows_sys::Win32::Security::SECURITY_ATTRIBUTES;
    use windows_sys::Win32::Storage::FileSystem::CreateDirectoryW;

    let path = windows_wide_path(path);
    with_owner_dacl("D:P(A;OICI;FA;;;OW)", |descriptor| {
        let attributes = SECURITY_ATTRIBUTES {
            nLength: size_of::<SECURITY_ATTRIBUTES>() as u32,
            lpSecurityDescriptor: descriptor,
            bInheritHandle: 0,
        };
        // The descriptor and the NUL-terminated path live through the call.
        if unsafe { CreateDirectoryW(path.as_ptr(), &attributes) } == 0 {
            Err(io::Error::last_os_error())
        } else {
            Ok(())
        }
    })
}

#[cfg(windows)]
pub(crate) fn protect_private_file(path: &Path) -> io::Result<()> {
    use windows_sys::Win32::Security::{
        DACL_SECURITY_INFORMATION, PROTECTED_DACL_SECURITY_INFORMATION, SetFileSecurityW,
    };

    let path = windows_wide_path(path);
    with_owner_dacl("D:P(A;;FA;;;OW)", |descriptor| {
        let flags = DACL_SECURITY_INFORMATION | PROTECTED_DACL_SECURITY_INFORMATION;
        // The descriptor and the NUL-terminated path live through the call.
        if unsafe { SetFileSecurityW(path.as_ptr(), flags, descriptor) } == 0 {
            return Err(io::Error::last_os_error());
        }
        Ok(())
    })
}

#[cfg(windows)]
fn with_owner_dacl(
    sddl: &str,
    use_descriptor: impl FnOnce(windows_sys::Win32::Security::PSECURITY_DESCRIPTOR) -> io::Result<()>,
) -> io::Result<()> {
    use std::ptr;
    use windows_sys::Win32::Foundation::LocalFree;
    use windows_sys::Win32::Security::Authorization::{
        ConvertStringSecurityDescriptorToSecurityDescriptorW, SDDL_REVISION_1,
    };

    let sddl: Vec<u16> = sddl.encode_utf16().chain([0]).collect();
    let mut descriptor = ptr::null_mut();
    // Windows allocates the self-relative descriptor and requires LocalFree.
    unsafe {
        if ConvertStringSecurityDescriptorToSecurityDescriptorW(
            sddl.as_ptr(),
            SDDL_REVISION_1,
            &mut descriptor,
            ptr::null_mut(),
        ) == 0
        {
            return Err(io::Error::last_os_error());
        }
        let result = use_descriptor(descriptor);
        LocalFree(descriptor);
        result
    }
}

pub(crate) fn drive_letter(path: &Path) -> Option<String> {
    #[cfg(windows)]
    if let Some(Component::Prefix(prefix)) = path.components().next() {
        use std::path::Prefix;
        if let Prefix::Disk(letter) | Prefix::VerbatimDisk(letter) = prefix.kind() {
            return Some(format!("{}:", (letter as char).to_ascii_uppercase()));
        }
    }
    let _ = path;
    None
}

pub const MIN_DISK_RESERVE_BYTES: u64 = 1024 * 1024 * 1024;
pub const MAX_DISK_RESERVE_BYTES: u64 = 4 * 1024 * 1024 * 1024;

pub fn disk_reserve_bytes(total_bytes: u64) -> u64 {
    MIN_DISK_RESERVE_BYTES
        .max(total_bytes.div_ceil(20))
        .min(MAX_DISK_RESERVE_BYTES)
}

pub fn check_disk_reserve(path: &Path, required_bytes: u64) -> AppResult<()> {
    let existing = path.ancestors().find(|p| p.is_dir()).unwrap_or(path);
    let (available, total) = disk_space(existing)?;
    let reserve = disk_reserve_bytes(total);
    if required_bytes > available.saturating_sub(reserve) {
        return Err(AppError::new("DISK_FULL", "数据盘可用空间不足"));
    }
    Ok(())
}

#[cfg(windows)]
pub fn disk_space(path: &Path) -> AppResult<(u64, u64)> {
    use windows_sys::Win32::Storage::FileSystem::GetDiskFreeSpaceExW;
    let path = windows_wide_path(path);
    let mut available = 0;
    let mut total = 0;
    // The path is NUL-terminated and both output buffers are valid u64s.
    if unsafe {
        GetDiskFreeSpaceExW(
            path.as_ptr(),
            &mut available,
            &mut total,
            std::ptr::null_mut(),
        )
    } == 0
    {
        return Err(io::Error::last_os_error().into());
    }
    Ok((available, total))
}

#[cfg(unix)]
pub fn disk_space(path: &Path) -> AppResult<(u64, u64)> {
    use std::ffi::CString;
    use std::os::unix::ffi::OsStrExt;
    let path = CString::new(path.as_os_str().as_bytes()).map_err(io::Error::from)?;
    let mut info = std::mem::MaybeUninit::<libc::statvfs>::uninit();
    // statvfs initializes the structure only when it returns success.
    if unsafe { libc::statvfs(path.as_ptr(), info.as_mut_ptr()) } != 0 {
        return Err(io::Error::last_os_error().into());
    }
    let info = unsafe { info.assume_init() };
    let fragment = info.f_frsize as u64;
    Ok((
        (info.f_bavail as u64).saturating_mul(fragment),
        (info.f_blocks as u64).saturating_mul(fragment),
    ))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn orphan_cleanup_removes_import_and_archive_staging_only() {
        let dir = tempfile::tempdir().unwrap();
        let paths = DataPaths::new(dir.path()).unwrap();
        paths.create_layout().unwrap();
        let orphan = paths.imports.join("orphan/install");
        fs::create_dir_all(&orphan).unwrap();
        fs::write(orphan.join("temurin.zip"), b"partial").unwrap();
        let stray = paths.downloads.join("temurin.zip");
        fs::write(&stray, b"partial").unwrap();
        let world = paths.server.join("world");
        fs::create_dir_all(&world).unwrap();
        fs::write(world.join("level.dat"), b"world").unwrap();
        #[cfg(unix)]
        std::os::unix::fs::symlink(&world, paths.imports.join("link")).unwrap();

        paths.sweep_orphan_staging().unwrap();
        paths.sweep_orphan_staging().unwrap();
        assert!(!orphan.exists());
        assert!(!stray.exists());
        assert_eq!(fs::read(world.join("level.dat")).unwrap(), b"world");
    }

    #[cfg(windows)]
    #[test]
    fn verbatim_prefixes_are_stripped_for_display_and_config() {
        for (input, expected) in [
            (
                r"\\?\C:\启动器\runtime\jre21\bin\java.exe",
                r"C:\启动器\runtime\jre21\bin\java.exe",
            ),
            (r"\\?\UNC\host\share\java.exe", r"\\host\share\java.exe"),
            (r"C:\启动器\java.exe", r"C:\启动器\java.exe"),
        ] {
            assert_eq!(
                strip_verbatim_prefix(Path::new(input)).as_os_str(),
                expected
            );
        }
    }

    #[test]
    fn disk_reserve_clamps_between_one_and_four_gib() {
        let gib = 1024 * 1024 * 1024;
        assert_eq!(disk_reserve_bytes(0), gib);
        assert_eq!(disk_reserve_bytes(10 * gib), gib);
        assert_eq!(disk_reserve_bytes(40 * gib), 2 * gib);
        assert_eq!(disk_reserve_bytes(80 * gib), 4 * gib);
        assert_eq!(disk_reserve_bytes(2048 * gib), 4 * gib);
    }
}
