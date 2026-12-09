use std::collections::BTreeSet;
use std::fs::{self, File};
use std::io::{self, Read, Write};
use std::path::{Path, PathBuf};

use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use uuid::Uuid;

use super::error::{AppError, AppResult};
use super::manifest::valid_sha256;
use super::paths::{
    DataPaths, check_no_links, checked_join, conflict_key, create_private_dirs, is_link_or_reparse,
    open_regular_path, validate_relative_path,
};

const JOURNAL_VERSION: u32 = 1;
const JOURNAL_NAME: &str = "journal.json";

/// Publish an already synchronized file from a .part in the destination directory.
pub fn atomic_write(path: &Path, contents: &[u8]) -> AppResult<()> {
    atomic_write_with(path, |file| file.write_all(contents))
}

pub fn atomic_write_with(
    path: &Path,
    write_contents: impl FnOnce(&mut File) -> io::Result<()>,
) -> AppResult<()> {
    let path = super::paths::normalize_absolute(path)?;
    let parent = path
        .parent()
        .ok_or_else(|| invalid_transaction("原子写入缺少目标目录"))?;
    create_private_dirs(parent)?;
    check_no_links(&path)?;
    write_part(parent, &path, write_contents)
}

#[cfg(not(target_os = "linux"))]
fn write_part(
    parent: &Path,
    path: &Path,
    write_contents: impl FnOnce(&mut File) -> io::Result<()>,
) -> AppResult<()> {
    #[cfg(windows)]
    let _parent = super::paths::pin_directory_path(parent)?;
    let mut part = tempfile::Builder::new()
        .prefix(".ttw-")
        .suffix(".part")
        .tempfile_in(parent)?;
    #[cfg(windows)]
    super::paths::protect_private_file(part.path())?;
    write_contents(part.as_file_mut())?;
    part.as_file().sync_all()?;
    let part = part.into_temp_path();
    durable_move(&part, path, true)
}

#[cfg(target_os = "linux")]
fn write_part(
    parent: &Path,
    path: &Path,
    write_contents: impl FnOnce(&mut File) -> io::Result<()>,
) -> AppResult<()> {
    use std::ffi::CString;
    use std::os::fd::{AsRawFd, FromRawFd};
    use std::os::unix::ffi::OsStrExt;

    let directory = super::paths::open_directory_path(parent)?;
    let dir = directory.as_raw_fd();
    let name = CString::new(entry_name(path)?.as_bytes()).map_err(io::Error::from)?;
    let part = CString::new(format!(".ttw-{}.part", Uuid::new_v4())).expect("ASCII part name");
    // The final path and temporary entry use the same verified parent descriptor.
    let fd = unsafe {
        libc::openat(
            dir,
            part.as_ptr(),
            libc::O_WRONLY | libc::O_CREAT | libc::O_EXCL | libc::O_NOFOLLOW | libc::O_CLOEXEC,
            0o600,
        )
    };
    if fd < 0 {
        return Err(io::Error::last_os_error().into());
    }
    let mut file = unsafe { File::from_raw_fd(fd) };
    let publish = (|| {
        write_contents(&mut file)?;
        file.sync_all()?;
        if unsafe { libc::renameat(dir, part.as_ptr(), dir, name.as_ptr()) } != 0 {
            return Err(io::Error::last_os_error());
        }
        directory.sync_all()
    })();
    if publish.is_err() {
        // If the rename succeeded before a sync error there is no temporary entry.
        unsafe { libc::unlinkat(dir, part.as_ptr(), 0) };
    }
    Ok(publish?)
}

pub fn sha256_file(path: &Path) -> AppResult<String> {
    let mut file = open_regular_path(path)?;
    let mut digest = Sha256::new();
    io::copy(&mut file, &mut digest)?;
    Ok(format!("{:x}", digest.finalize()))
}

fn file_hash(path: &Path) -> AppResult<Option<String>> {
    check_no_links(path)?;
    if path.try_exists()? {
        return sha256_file(path).map(Some);
    }
    Ok(None)
}

#[derive(Debug, Clone)]
pub struct FileChange {
    /// UTF-8, slash-separated path relative to the data directory.
    pub path: String,
    /// None means the destination must be absent.
    pub old_sha256: Option<String>,
    /// None means remove the existing file.
    pub replacement: Option<FileReplacement>,
}

#[derive(Debug, Clone)]
pub enum FileReplacement {
    Bytes(Vec<u8>),
    Staged { path: PathBuf, sha256: String },
}

#[derive(Debug, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
struct FileStep {
    path: String,
    before: Option<String>,
    after: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
struct DirectoryId {
    volume: u64,
    index: u64,
}

#[derive(Debug, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "snake_case", deny_unknown_fields)]
enum Changes {
    Files {
        steps: Vec<FileStep>,
        absent_dirs: Vec<String>,
    },
    World {
        staged: String,
        previous_id: Option<DirectoryId>,
        staged_id: DirectoryId,
    },
}

#[derive(Debug, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
struct Journal {
    schema_version: u32,
    id: Uuid,
    committed: bool,
    changes: Changes,
}

/// The caller holds DataDirLock and serializes writes. Dropping a prepared
/// transaction leaves its journal for recovery, including after a process crash.
pub struct PreparedTransaction {
    root: PathBuf,
    workspace: PathBuf,
    journal: Journal,
}

impl PreparedTransaction {
    pub fn prepare_files(paths: &DataPaths, changes: &[FileChange]) -> AppResult<Self> {
        validate_targets(changes.iter().map(|change| change.path.as_str()))?;
        let mut steps = Vec::with_capacity(changes.len());
        let mut absent_dirs = BTreeSet::new();
        create_private_dirs(&paths.journal)?;
        let volume = directory_id(&paths.journal)?
            .expect("created journal directory")
            .volume;
        let mut workspace = new_workspace(paths)?;
        for (index, change) in changes.iter().enumerate() {
            let target = target_path(&paths.root, &change.path)?;
            collect_absent_dirs(&paths.root, &target, volume, &mut absent_dirs)?;
            if change
                .old_sha256
                .as_ref()
                .is_some_and(|hash| !valid_sha256(hash))
            {
                return Err(invalid_transaction("原文件 SHA-256 无效"));
            }
            if file_hash(&target)? != change.old_sha256 {
                return Err(changed(&change.path));
            }
            let before = if let Some(expected) = &change.old_sha256 {
                let snapshot = step_file(workspace.path(), index, "before");
                copy_for_journal(&target, &snapshot, expected)?;
                Some(expected.clone())
            } else {
                None
            };
            let replacement = step_file(workspace.path(), index, "after");
            let after = match &change.replacement {
                Some(FileReplacement::Bytes(bytes)) => {
                    atomic_write(&replacement, bytes)?;
                    Some(format!("{:x}", Sha256::digest(bytes)))
                }
                Some(FileReplacement::Staged { path, sha256 }) => {
                    copy_for_journal(path, &replacement, sha256)?;
                    Some(sha256.clone())
                }
                None => None,
            };
            steps.push(FileStep {
                path: change.path.clone(),
                before,
                after,
            });
        }
        workspace.publish(
            paths,
            Changes::Files {
                steps,
                absent_dirs: absent_dirs.into_iter().collect(),
            },
        )
    }

    /// The caller has validated the extracted backup and saved the safety
    /// snapshot. The JVM must stay stopped until commit or recovery completes.
    pub fn prepare_world(paths: &DataPaths, staged: &Path) -> AppResult<Self> {
        let staged = super::paths::normalize_absolute(staged)?;
        let relative = staged
            .strip_prefix(&paths.root)
            .map_err(|_| invalid_transaction("回档来源必须位于同一数据目录的 staging 内"))?;
        let relative = relative_text(relative)?;
        validate_world_staging(&relative)?;
        let staged_id =
            directory_id(&staged)?.ok_or_else(|| invalid_transaction("未找到回档暂存目录"))?;
        open_regular_path(&staged.join("level.dat"))?;
        let previous_id = directory_id(&paths.server.join("world"))?;
        let server_id =
            directory_id(&paths.server)?.ok_or_else(|| invalid_transaction("未找到服务端目录"))?;
        let mut workspace = new_workspace(paths)?;
        let volume = directory_id(workspace.path())?
            .expect("created journal directory")
            .volume;
        if staged_id.volume != volume
            || server_id.volume != volume
            || previous_id.is_some_and(|id| id.volume != volume)
        {
            return Err(invalid_transaction("回档目录与事务日志必须在同一卷"));
        }
        workspace.publish(
            paths,
            Changes::World {
                staged: relative,
                previous_id,
                staged_id,
            },
        )
    }

    /// Apply in order. Pass the new manifest as the last file of an update.
    pub fn apply(&self) -> AppResult<()> {
        match &self.journal.changes {
            Changes::Files { steps, .. } => {
                for (index, step) in steps.iter().enumerate() {
                    self.move_file_step(index, step, false)?;
                }
                Ok(())
            }
            Changes::World {
                staged,
                previous_id,
                staged_id,
            } => self.move_world(staged, *previous_id, *staged_id, false),
        }
    }

    pub fn commit(mut self) -> AppResult<()> {
        if let Err(error) = self.apply() {
            self.rollback()?;
            return Err(error);
        }
        self.journal.committed = true;
        self.write_journal().map_err(recovery_error)?;
        self.cleanup().map_err(recovery_error)
    }

    pub fn rollback(self) -> AppResult<()> {
        self.recover().map_err(recovery_error)
    }

    fn recover(self) -> AppResult<()> {
        if !self.journal.committed {
            match &self.journal.changes {
                Changes::Files { steps, absent_dirs } => {
                    for (index, step) in steps.iter().enumerate().rev() {
                        self.move_file_step(index, step, true)?;
                    }
                    // A new directory is removed only if it is still empty.
                    let mut dirs: Vec<_> = absent_dirs.iter().collect();
                    dirs.sort_by_key(|path| std::cmp::Reverse(path.matches('/').count()));
                    for dir in dirs {
                        let path = checked_join(&self.root, dir)?;
                        match fs::remove_dir(&path) {
                            Ok(()) => sync_parent(&path)?,
                            Err(error)
                                if matches!(
                                    error.kind(),
                                    io::ErrorKind::NotFound | io::ErrorKind::DirectoryNotEmpty
                                ) => {}
                            Err(error) => return Err(error.into()),
                        }
                    }
                }
                Changes::World {
                    staged,
                    previous_id,
                    staged_id,
                } => {
                    self.move_world(staged, *previous_id, *staged_id, true)?;
                }
            }
        }
        self.cleanup()
    }

    fn move_file_step(&self, index: usize, step: &FileStep, undo: bool) -> AppResult<()> {
        let target = target_path(&self.root, &step.path)?;
        if step.before == step.after {
            if !undo && file_hash(&target)? != step.before {
                return Err(changed(&step.path));
            }
            return Ok(());
        }
        let after = step_file(&self.workspace, index, "after");
        let removed = step_file(&self.workspace, index, "removed");
        // A forward rename consumes the replacement or saves the removed file.
        // Without that evidence, recovery leaves this untouched step alone.
        let published = if let Some(expected) = &step.after {
            match file_hash(&after)? {
                Some(hash) if &hash == expected => false,
                None => true,
                Some(_) => return Err(invalid_transaction("事务暂存文件哈希不符")),
            }
        } else {
            match file_hash(&removed)? {
                Some(hash) if Some(&hash) == step.before.as_ref() => true,
                None => false,
                Some(_) => return Err(invalid_transaction("事务移除文件哈希不符")),
            }
        };
        if undo && !published {
            return Ok(());
        }
        let observed = file_hash(&target)?;
        let (from, to, side) = if undo {
            (&step.after, &step.before, "before")
        } else {
            (&step.before, &step.after, "after")
        };
        if (undo || published) && &observed == to {
            return Ok(());
        }
        if (!undo && published) || &observed != from {
            return Err(changed(&step.path));
        }
        if let Some(expected) = to {
            let staged = step_file(&self.workspace, index, side);
            if file_hash(&staged)?.as_ref() != Some(expected) {
                return Err(invalid_transaction("事务副本缺失或哈希不符"));
            }
            create_private_dirs(target.parent().expect("checked relative target"))?;
            sync_created_ancestors(&target, &self.root)?;
            durable_move(&staged, &target, from.is_some())?;
        } else if !undo {
            durable_move(&target, &removed, false)?;
        } else {
            fs::remove_file(&target)?;
            sync_parent(&target)?;
        }
        if file_hash(&target)?.as_ref() != to.as_ref() {
            return Err(changed(&step.path));
        }
        Ok(())
    }

    fn move_world(
        &self,
        staged: &str,
        previous_id: Option<DirectoryId>,
        staged_id: DirectoryId,
        undo: bool,
    ) -> AppResult<()> {
        let world = checked_join(&self.root, "server/world")?;
        let staged = checked_join(&self.root, staged)?;
        let previous = self.workspace.join("world.previous");
        let before = (previous_id, Some(staged_id), None);
        let halfway = (None, Some(staged_id), previous_id);
        let after = (Some(staged_id), None, previous_id);
        let state = (
            directory_id(&world)?,
            directory_id(&staged)?,
            directory_id(&previous)?,
        );
        if state != before && state != halfway && state != after {
            return Err(invalid_transaction("世界目录身份与事务日志不符"));
        }
        if undo {
            if state == after {
                durable_move(&world, &staged, false)?;
            }
            if state != before && previous_id.is_some() {
                durable_move(&previous, &world, false)?;
            }
        } else {
            if state == before && previous_id.is_some() {
                durable_move(&world, &previous, false)?;
            }
            if state != after {
                durable_move(&staged, &world, false)?;
            }
        }
        Ok(())
    }

    fn write_journal(&self) -> AppResult<()> {
        let bytes = serde_json::to_vec(&self.journal)
            .map_err(|_| invalid_transaction("无法编码事务日志"))?;
        atomic_write(&self.workspace.join(JOURNAL_NAME), &bytes)
    }

    fn cleanup(self) -> AppResult<()> {
        clean_workspace(&self.workspace)
    }
}

fn sync_created_ancestors(path: &Path, root: &Path) -> AppResult<()> {
    for parent in path
        .ancestors()
        .skip(1)
        .take_while(|parent| *parent != root)
    {
        sync_parent(parent)?;
    }
    Ok(())
}

fn clean_workspace(workspace: &Path) -> AppResult<()> {
    check_no_links(workspace)?;
    fs::remove_dir_all(workspace)?;
    sync_parent(workspace)
}

struct NewWorkspace {
    id: Uuid,
    path: PathBuf,
    directory: Option<tempfile::TempDir>,
}

impl NewWorkspace {
    fn path(&self) -> &Path {
        &self.path
    }

    fn publish(&mut self, paths: &DataPaths, changes: Changes) -> AppResult<PreparedTransaction> {
        let txn = PreparedTransaction {
            root: paths.root.clone(),
            workspace: self.path.clone(),
            journal: Journal {
                schema_version: JOURNAL_VERSION,
                id: self.id,
                committed: false,
                changes,
            },
        };
        // Keep the snapshots even when journal publication returns an ambiguous sync error.
        if let Some(directory) = self.directory.take() {
            let _ = directory.keep();
        }
        txn.write_journal()?;
        Ok(txn)
    }
}

fn new_workspace(paths: &DataPaths) -> AppResult<NewWorkspace> {
    create_private_dirs(&paths.journal)?;
    let id = Uuid::new_v4();
    let directory = tempfile::Builder::new()
        .prefix(&id.to_string())
        .rand_bytes(0)
        .tempdir_in(&paths.journal)?;
    let path = directory.path().to_owned();
    sync_parent(&path)?;
    Ok(NewWorkspace {
        id,
        path,
        directory: Some(directory),
    })
}

fn copy_for_journal(source: &Path, destination: &Path, expected: &str) -> AppResult<()> {
    if !valid_sha256(expected) {
        return Err(invalid_transaction("事务文件 SHA-256 无效"));
    }
    let mut source = open_regular_path(source)?;
    atomic_write_with(destination, |part| io::copy(&mut source, part).map(|_| ()))?;
    if sha256_file(destination)? != expected {
        return Err(invalid_transaction("事务文件的 SHA-256 与预期不符"));
    }
    Ok(())
}

/// Run after taking DataDirLock and confirming no JVM holds the server tree.
pub fn recover_journals(paths: &DataPaths) -> AppResult<()> {
    recover_all(paths).map_err(recovery_error)
}

fn recover_all(paths: &DataPaths) -> AppResult<()> {
    create_private_dirs(&paths.journal)?;
    for entry in fs::read_dir(&paths.journal)? {
        let entry = entry?;
        let name = entry.file_name();
        let Some(id) = name.to_str().and_then(|name| Uuid::parse_str(name).ok()) else {
            continue;
        };
        if name != id.to_string().as_str() {
            return Err(invalid_transaction("事务目录名称无效"));
        }
        let workspace = entry.path();
        if directory_id(&workspace)?.is_none() {
            return Err(invalid_transaction("事务目录缺失"));
        }
        let journal_path = workspace.join(JOURNAL_NAME);
        check_no_links(&journal_path)?;
        if !journal_path.try_exists()? {
            clean_workspace(&workspace)?;
            continue;
        }
        let mut bytes = Vec::new();
        open_regular_path(&journal_path)?.read_to_end(&mut bytes)?;
        let journal: Journal =
            serde_json::from_slice(&bytes).map_err(|_| invalid_transaction("事务日志损坏"))?;
        validate_journal(&journal, id)?;
        PreparedTransaction {
            root: paths.root.clone(),
            workspace,
            journal,
        }
        .recover()?;
    }
    Ok(())
}

fn validate_journal(journal: &Journal, id: Uuid) -> AppResult<()> {
    if journal.schema_version != JOURNAL_VERSION || journal.id != id {
        return Err(invalid_transaction("事务日志的版本或编号不匹配"));
    }
    match &journal.changes {
        Changes::Files { steps, absent_dirs } => {
            validate_targets(steps.iter().map(|step| step.path.as_str()))?;
            for step in steps {
                if [&step.before, &step.after]
                    .into_iter()
                    .flatten()
                    .any(|hash| !valid_sha256(hash))
                {
                    return Err(invalid_transaction("事务日志包含无效的 SHA-256"));
                }
            }
            for dir in absent_dirs {
                validate_relative_path(dir)?;
                if !steps.iter().any(|step| {
                    step.path
                        .strip_prefix(dir)
                        .is_some_and(|tail| tail.starts_with('/'))
                }) {
                    return Err(invalid_transaction("事务日志包含无关的清理目录"));
                }
            }
            Ok(())
        }
        Changes::World { staged, .. } => validate_world_staging(staged),
    }
}

fn validate_world_staging(staged: &str) -> AppResult<()> {
    validate_relative_path(staged)?;
    let key = conflict_key(staged);
    if !key.starts_with("staging/")
        || key == "staging/journal"
        || key.starts_with("staging/journal/")
    {
        return Err(invalid_transaction("回档目录必须来自独立的 staging 任务"));
    }
    Ok(())
}

fn validate_targets<'a>(paths: impl Iterator<Item = &'a str>) -> AppResult<()> {
    let mut keys = BTreeSet::new();
    for path in paths {
        validate_relative_path(path)?;
        let key = conflict_key(path);
        let server_entry = key.split('/').nth(1).unwrap_or_default();
        let is_ban_list = server_entry.starts_with("banned-") && server_entry.ends_with(".json");
        let allowed = matches!(path, "launcher.toml" | "managed-manifest.json")
            || path.starts_with("runtime/")
            || (path.starts_with("server/")
                && !is_ban_list
                && !matches!(
                    server_entry,
                    "world" | "logs" | "crash-reports" | "ops.json" | "whitelist.json"
                ));
        if !allowed || !keys.insert(key) {
            return Err(
                invalid_transaction("事务目标重复或超出允许范围").with_paths(vec![path.into()])
            );
        }
    }
    for key in &keys {
        if key
            .match_indices('/')
            .any(|(index, _)| keys.contains(&key[..index]))
        {
            return Err(invalid_transaction("事务目录与文件目标冲突"));
        }
    }
    Ok(())
}

fn target_path(root: &Path, path: &str) -> AppResult<PathBuf> {
    let target = checked_join(root, path)?;
    #[cfg(windows)]
    super::paths::check_native_spelling(&target)?;
    Ok(target)
}

fn relative_text(path: &Path) -> AppResult<String> {
    path.iter()
        .map(|part| {
            part.to_str()
                .ok_or_else(|| invalid_transaction("事务路径必须是 UTF-8"))
        })
        .collect::<AppResult<Vec<_>>>()
        .map(|parts| parts.join("/"))
}

fn collect_absent_dirs(
    root: &Path,
    target: &Path,
    volume: u64,
    missing: &mut BTreeSet<String>,
) -> AppResult<()> {
    let mut parent = target.parent().expect("checked relative target");
    loop {
        if let Some(id) = directory_id(parent)? {
            if id.volume != volume {
                return Err(invalid_transaction("事务文件与日志必须在同一卷"));
            }
            return Ok(());
        }
        let relative = parent
            .strip_prefix(root)
            .map_err(|_| invalid_transaction("事务目录越界"))?;
        if relative.as_os_str().is_empty() {
            return Err(invalid_transaction("事务数据目录缺失"));
        }
        missing.insert(relative_text(relative)?);
        parent = parent.parent().expect("nonempty relative parent");
    }
}

fn step_file(workspace: &Path, index: usize, side: &str) -> PathBuf {
    workspace.join(format!("{index}.{side}"))
}

fn changed(path: &str) -> AppError {
    AppError::new("FILE_CONFLICT", "文件已变更，无法安全执行事务").with_paths(vec![path.into()])
}

fn invalid_transaction(message: &str) -> AppError {
    AppError::new("INVALID_PATH", message)
}

fn recovery_error(error: AppError) -> AppError {
    AppError {
        code: "RECOVERY_REQUIRED".into(),
        ..error
    }
}

fn directory_id(path: &Path) -> AppResult<Option<DirectoryId>> {
    check_no_links(path)?;
    let metadata = match fs::symlink_metadata(path) {
        Ok(metadata) => metadata,
        Err(error) if error.kind() == io::ErrorKind::NotFound => return Ok(None),
        Err(error) => return Err(error.into()),
    };
    if !metadata.is_dir() || is_link_or_reparse(&metadata) {
        return Err(invalid_transaction("事务路径不是普通目录"));
    }
    #[cfg(unix)]
    {
        use std::os::unix::fs::MetadataExt;
        Ok(Some(DirectoryId {
            volume: metadata.dev(),
            index: metadata.ino(),
        }))
    }
    #[cfg(windows)]
    {
        use std::os::windows::fs::OpenOptionsExt;
        use std::os::windows::io::AsRawHandle;
        use windows_sys::Win32::Storage::FileSystem::{
            BY_HANDLE_FILE_INFORMATION, FILE_ATTRIBUTE_REPARSE_POINT, FILE_FLAG_BACKUP_SEMANTICS,
            FILE_FLAG_OPEN_REPARSE_POINT, GetFileInformationByHandle,
        };
        let file = fs::OpenOptions::new()
            .read(true)
            .custom_flags(FILE_FLAG_BACKUP_SEMANTICS | FILE_FLAG_OPEN_REPARSE_POINT)
            .open(path)?;
        let mut info = BY_HANDLE_FILE_INFORMATION::default();
        // The directory handle remains open while Win32 fills the information buffer.
        if unsafe { GetFileInformationByHandle(file.as_raw_handle(), &mut info) } == 0 {
            return Err(io::Error::last_os_error().into());
        }
        if info.dwFileAttributes & FILE_ATTRIBUTE_REPARSE_POINT != 0 {
            return Err(invalid_transaction("事务目录是重解析点"));
        }
        Ok(Some(DirectoryId {
            volume: u64::from(info.dwVolumeSerialNumber),
            index: u64::from(info.nFileIndexHigh) << 32 | u64::from(info.nFileIndexLow),
        }))
    }
}

fn durable_move(from: &Path, to: &Path, replace: bool) -> AppResult<()> {
    check_no_links(from)?;
    check_no_links(to)?;
    move_entry(from, to, replace)?;
    #[cfg(all(unix, not(target_os = "linux")))]
    {
        sync_parent(to)?;
        if from.parent() != to.parent() {
            sync_parent(from)?;
        }
    }
    Ok(())
}

#[cfg(target_os = "linux")]
fn move_entry(from: &Path, to: &Path, replace: bool) -> AppResult<()> {
    use std::ffi::CString;
    use std::os::fd::AsRawFd;
    use std::os::unix::ffi::OsStrExt;

    let source = super::paths::open_directory_path(entry_parent(from)?)?;
    let destination = super::paths::open_directory_path(entry_parent(to)?)?;
    let from = CString::new(entry_name(from)?.as_bytes()).map_err(io::Error::from)?;
    let to = CString::new(entry_name(to)?.as_bytes()).map_err(io::Error::from)?;
    // Both parent handles are pinned. The rename never follows a leaf link.
    let result = unsafe {
        if replace {
            i64::from(libc::renameat(
                source.as_raw_fd(),
                from.as_ptr(),
                destination.as_raw_fd(),
                to.as_ptr(),
            ))
        } else {
            libc::syscall(
                libc::SYS_renameat2,
                source.as_raw_fd(),
                from.as_ptr(),
                destination.as_raw_fd(),
                to.as_ptr(),
                libc::RENAME_NOREPLACE,
            ) as i64
        }
    };
    if result != 0 {
        return Err(io::Error::last_os_error().into());
    }
    destination.sync_all()?;
    source.sync_all()?;
    Ok(())
}

#[cfg(all(unix, not(target_os = "linux")))]
fn move_entry(from: &Path, to: &Path, replace: bool) -> AppResult<()> {
    if !replace && to.try_exists()? {
        return Err(io::Error::from(io::ErrorKind::AlreadyExists).into());
    }
    fs::rename(from, to)?;
    Ok(())
}

#[cfg(windows)]
fn move_entry(from: &Path, to: &Path, replace: bool) -> AppResult<()> {
    use windows_sys::Win32::Storage::FileSystem::{
        MOVEFILE_REPLACE_EXISTING, MOVEFILE_WRITE_THROUGH, MoveFileExW,
    };
    let _source = super::paths::pin_directory_path(entry_parent(from)?)?;
    let _destination = super::paths::pin_directory_path(entry_parent(to)?)?;
    let from = super::paths::windows_wide_path(from);
    let to = super::paths::windows_wide_path(to);
    let flags = MOVEFILE_WRITE_THROUGH
        | if replace {
            MOVEFILE_REPLACE_EXISTING
        } else {
            0
        };
    // Both strings remain NUL-terminated and alive for the call. Copy fallback is disabled.
    if unsafe { MoveFileExW(from.as_ptr(), to.as_ptr(), flags) } == 0 {
        return Err(io::Error::last_os_error().into());
    }
    Ok(())
}

fn entry_parent(path: &Path) -> AppResult<&Path> {
    path.parent()
        .ok_or_else(|| invalid_transaction("事务条目缺少父目录"))
}

#[cfg(target_os = "linux")]
fn entry_name(path: &Path) -> AppResult<&std::ffi::OsStr> {
    path.file_name()
        .ok_or_else(|| invalid_transaction("事务条目缺少文件名"))
}

fn sync_parent(path: &Path) -> AppResult<()> {
    #[cfg(unix)]
    if let Some(parent) = path.parent() {
        File::open(parent)?.sync_all()?;
    }
    // Win32 lacks a directory fsync equivalent. Renames use MOVEFILE_WRITE_THROUGH.
    #[cfg(windows)]
    let _ = path;
    Ok(())
}
