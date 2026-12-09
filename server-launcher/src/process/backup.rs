use std::collections::{BTreeMap, BTreeSet};
use std::fs::{self, Metadata, OpenOptions};
use std::io::{self, Read, Write};
use std::path::{Path, PathBuf};

use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use uuid::Uuid;
use zip::{CompressionMethod, ZipArchive, ZipWriter, write::SimpleFileOptions};

use crate::core::{
    error::{AppError, AppResult},
    manifest::valid_sha256,
    paths::{
        DataPaths, check_no_links, conflict_key, create_private_dirs, is_link_or_reparse,
        open_regular_path, validate_relative_path,
    },
    txn::{PreparedTransaction, atomic_write, recover_journals},
    types::{BackupEntry, BackupKind},
};

pub const MIN_DISK_RESERVE: u64 = crate::core::paths::MIN_DISK_RESERVE_BYTES;
const MANIFEST_LIMIT: u64 = 128 * 1024 * 1024;
const COPY_BUFFER: usize = 128 * 1024;

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
struct Member {
    path: String,
    size_bytes: u64,
    // Directory records carry no digest.
    sha256: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
struct Index {
    entry: BackupEntry,
    members: Vec<Member>,
    world_absent: bool,
}

#[derive(Debug, PartialEq, Eq)]
struct Stamp {
    size: u64,
    modified: std::time::SystemTime,
    created: Option<std::time::SystemTime>,
    #[cfg(unix)]
    inode: (u64, u64),
}

impl Stamp {
    fn read(metadata: &Metadata) -> AppResult<Self> {
        #[cfg(unix)]
        use std::os::unix::fs::MetadataExt;
        Ok(Self {
            size: metadata.len(),
            modified: metadata.modified()?,
            created: metadata.created().ok(),
            #[cfg(unix)]
            inode: (metadata.dev(), metadata.ino()),
        })
    }
}

pub(crate) struct PendingBackup {
    part: tempfile::NamedTempFile,
    index: Index,
}

fn unstable() -> AppError {
    AppError::new("BACKUP_UNSTABLE", "世界文件缺失、发生变化或超过备份期限")
}

fn invalid_archive() -> AppError {
    AppError::new("BACKUP_UNSTABLE", "世界备份的路径、大小或哈希校验失败")
}

fn zip_error(error: zip::result::ZipError) -> AppError {
    match error {
        zip::result::ZipError::Io(error) => error.into(),
        _ => invalid_archive(),
    }
}

pub(crate) fn check_backup_space(path: &Path, uncompressed_bytes: u64) -> AppResult<()> {
    // Stored entries require payload plus archive/sidecar metadata on top of the disk reserve.
    let required = uncompressed_bytes.saturating_add(64 * 1024 * 1024);
    crate::core::paths::check_disk_reserve(path, required)
        .map_err(|_| AppError::new("DISK_FULL", "数据盘无法容纳备份及预留空间"))
}

pub fn validate_label(label: Option<&str>) -> AppResult<()> {
    if label.is_some_and(|label| label.chars().count() > 64 || label.chars().any(char::is_control))
    {
        return Err(
            AppError::new("BAD_REQUEST", "备份备注最多 64 字符且不可包含控制字符")
                .with_field("label"),
        );
    }
    Ok(())
}

pub(crate) fn check_world(paths: &DataPaths) -> AppResult<()> {
    let world = paths.server.join("world");
    check_no_links(&world)?;
    let file = open_regular_path(&world.join("level.dat")).map_err(|_| unstable())?;
    if file.metadata()?.len() == 0 {
        return Err(unstable());
    }
    check_backup_space(&paths.staging, 0)
}

fn scan_world(
    world: &Path,
    check: &impl Fn() -> AppResult<()>,
) -> AppResult<BTreeMap<String, Option<Stamp>>> {
    let mut entries = BTreeMap::new();
    let mut keys = BTreeSet::new();
    let mut dirs = vec![(String::new(), world.to_owned())];
    while let Some((prefix, directory)) = dirs.pop() {
        check()?;
        #[cfg(windows)]
        let _guard = crate::core::paths::pin_directory_path(&directory)?;
        check_no_links(&directory)?;
        for entry in fs::read_dir(&directory)? {
            check()?;
            let entry = entry?;
            let name = entry.file_name();
            let name = name.to_str().ok_or_else(unstable)?;
            if prefix.is_empty() && name.eq_ignore_ascii_case("session.lock") {
                continue;
            }
            let relative = if prefix.is_empty() {
                name.into()
            } else {
                format!("{prefix}/{name}")
            };
            validate_relative_path(&relative)?;
            if !keys.insert(conflict_key(&relative)) {
                return Err(unstable());
            }
            let meta = fs::symlink_metadata(entry.path())?;
            if is_link_or_reparse(&meta) {
                return Err(unstable());
            }
            let stamp = if meta.is_file() {
                Some(Stamp::read(&meta)?)
            } else if meta.is_dir() {
                dirs.push((relative.clone(), entry.path()));
                None
            } else {
                return Err(unstable());
            };
            entries.insert(relative, stamp);
        }
    }
    Ok(entries)
}

fn hash_copy(
    source: &mut impl Read,
    target: &mut impl Write,
    size: u64,
    check: &impl Fn() -> AppResult<()>,
) -> AppResult<String> {
    let mut buffer = vec![0; COPY_BUFFER];
    let mut remaining = size;
    let mut digest = Sha256::new();
    while remaining > 0 {
        check()?;
        let count = buffer.len().min(remaining.try_into().unwrap_or(usize::MAX));
        let read = source.read(&mut buffer[..count])?;
        if read == 0 {
            return Err(unstable());
        }
        remaining -= read as u64;
        let bytes = &buffer[..read];
        target.write_all(bytes)?;
        digest.update(bytes);
    }
    let mut extra = [0];
    if source.read(&mut extra)? != 0 {
        return Err(unstable());
    }
    check()?;
    Ok(format!("{:x}", digest.finalize()))
}

fn copy_world_member(
    world: &Path,
    relative: &str,
    expected: &Stamp,
    output: &mut impl Write,
    check: &impl Fn() -> AppResult<()>,
) -> AppResult<String> {
    let path = world.join(validate_relative_path(relative)?);
    let mut file = open_regular_path(&path)?;
    if &Stamp::read(&file.metadata()?)? != expected {
        return Err(unstable());
    }
    let hash = hash_copy(&mut file, output, expected.size, check)?;
    if &Stamp::read(&file.metadata()?)? != expected
        || &Stamp::read(&open_regular_path(&path)?.metadata()?)? != expected
    {
        return Err(unstable());
    }
    Ok(hash)
}

pub(crate) fn stage_world_backup(
    paths: &DataPaths,
    label: Option<&str>,
    allow_absent: bool,
    check: impl Fn() -> AppResult<()>,
) -> AppResult<PendingBackup> {
    validate_label(label)?;
    check()?;
    create_private_dirs(&paths.staging)?;
    let world = paths.server.join("world");
    check_no_links(&world)?;
    let world_absent = !world.try_exists()?;
    let entries = if world_absent && allow_absent {
        BTreeMap::new()
    } else {
        check_world(paths)?;
        scan_world(&world, &check)?
    };
    let total = entries
        .values()
        .flatten()
        .try_fold(0_u64, |sum, file| sum.checked_add(file.size))
        .ok_or_else(|| AppError::new("DISK_FULL", "世界备份大小超过支持范围"))?;
    check_backup_space(
        &paths.staging,
        total.saturating_add(entries.len() as u64 * 1024),
    )?;

    let mut part = tempfile::Builder::new()
        .prefix("world-")
        .suffix(".part")
        .tempfile_in(&paths.staging)?;
    let mut writer = ZipWriter::new(part.as_file_mut());
    let options = SimpleFileOptions::default()
        .compression_method(CompressionMethod::Stored)
        .large_file(true);
    let mut members = Vec::with_capacity(entries.len());
    for (path, stamp) in &entries {
        check()?;
        let (size_bytes, sha256) = if let Some(stamp) = stamp {
            writer.start_file(path, options).map_err(zip_error)?;
            (
                stamp.size,
                Some(copy_world_member(&world, path, stamp, &mut writer, &check)?),
            )
        } else {
            writer
                .add_directory(format!("{path}/"), options)
                .map_err(zip_error)?;
            (0, None)
        };
        members.push(Member {
            path: path.clone(),
            size_bytes,
            sha256,
        });
    }
    writer.finish().map_err(zip_error)?.sync_all()?;
    if world_absent {
        if world.try_exists()? {
            return Err(unstable());
        }
    } else {
        for member in &members {
            if let Some(expected) = &member.sha256 {
                let stamp = entries[&member.path].as_ref().expect("file member");
                let hash = copy_world_member(&world, &member.path, stamp, &mut io::sink(), &check)?;
                if &hash != expected {
                    return Err(unstable());
                }
            }
        }
        if scan_world(&world, &check)? != entries {
            return Err(unstable());
        }
    }
    let size_bytes = part.as_file().metadata()?.len();
    let sha256 = hash_copy(
        &mut open_regular_path(part.path())?,
        &mut io::sink(),
        size_bytes,
        &check,
    )?;
    let index = Index {
        entry: BackupEntry {
            id: Uuid::new_v4(),
            kind: BackupKind::World,
            created_at: super::now(),
            size_bytes,
            sha256,
            label: label.unwrap_or("世界备份").into(),
            restorable: !world_absent,
        },
        members,
        world_absent,
    };
    Ok(PendingBackup { part, index })
}

fn archive_path(directory: &Path, id: Uuid) -> PathBuf {
    directory.join(format!("{id}.zip"))
}

fn index_path(directory: &Path, id: Uuid) -> PathBuf {
    directory.join(format!("{id}.json"))
}

impl PendingBackup {
    pub(crate) fn publish(self, paths: &DataPaths) -> AppResult<BackupEntry> {
        create_private_dirs(&paths.world_backups)?;
        let archive = archive_path(&paths.world_backups, self.index.entry.id);
        let index = index_path(&paths.world_backups, self.index.entry.id);
        check_no_links(&archive)?;
        check_no_links(&index)?;
        let bytes = serde_json::to_vec(&self.index).map_err(|_| invalid_archive())?;
        if bytes.len() as u64 >= MANIFEST_LIMIT {
            return Err(invalid_archive());
        }
        // Atomic same-volume publication. The sidecar is the visibility boundary.
        self.part
            .persist_noclobber(&archive)
            .map_err(|error| error.error)?;
        let publish_index = || {
            #[cfg(unix)]
            fs::File::open(&paths.world_backups)?.sync_all()?;
            atomic_write(&index, &bytes)
        };
        if let Err(error) = publish_index() {
            let _ = fs::remove_file(&index);
            let _ = fs::remove_file(&archive);
            return Err(error);
        }
        Ok(self.index.entry)
    }
}

pub fn cold_world_backup(paths: &DataPaths, label: Option<&str>) -> AppResult<BackupEntry> {
    stage_world_backup(paths, label, false, || Ok(()))?.publish(paths)
}

fn read_index(directory: &Path, id: Uuid) -> AppResult<Index> {
    let path = index_path(directory, id);
    check_no_links(&path)?;
    if !path.try_exists()? {
        return Err(AppError::new("NOT_FOUND", "未找到世界备份"));
    }
    let mut bytes = Vec::new();
    open_regular_path(&path)?
        .take(MANIFEST_LIMIT)
        .read_to_end(&mut bytes)?;
    if bytes.len() as u64 >= MANIFEST_LIMIT {
        return Err(invalid_archive());
    }
    let index: Index = serde_json::from_slice(&bytes).map_err(|_| invalid_archive())?;
    if index.entry.id != id
        || index.entry.kind != BackupKind::World
        || !valid_sha256(&index.entry.sha256)
    {
        return Err(invalid_archive());
    }
    Ok(index)
}

pub fn list_world_backups(paths: &DataPaths) -> AppResult<Vec<BackupEntry>> {
    check_no_links(&paths.world_backups)?;
    if !paths.world_backups.try_exists()? {
        return Ok(Vec::new());
    }
    let mut entries = Vec::new();
    for entry in fs::read_dir(&paths.world_backups)? {
        let path = entry?.path();
        if path.extension().and_then(|name| name.to_str()) != Some("json") {
            continue;
        }
        let Some(id) = path
            .file_stem()
            .and_then(|name| name.to_str())
            .and_then(|name| Uuid::parse_str(name).ok())
        else {
            continue;
        };
        if let Ok(mut index) = read_index(&paths.world_backups, id) {
            index.entry.restorable &= open_regular_path(&archive_path(&paths.world_backups, id))
                .and_then(|file| Ok(file.metadata()?.len() == index.entry.size_bytes))
                .unwrap_or(false);
            entries.push(index.entry);
        }
    }
    entries.sort_by(|a, b| {
        b.created_at
            .cmp(&a.created_at)
            .then_with(|| a.id.cmp(&b.id))
    });
    Ok(entries)
}

fn visit_archive(paths: &DataPaths, id: Uuid, destination: Option<&Path>) -> AppResult<()> {
    let index = read_index(&paths.world_backups, id)?;
    if index.world_absent || !index.entry.restorable {
        return Err(invalid_archive());
    }
    let mut keys = BTreeSet::new();
    let mut expected = BTreeMap::new();
    let mut size = 0_u64;
    for member in &index.members {
        validate_relative_path(&member.path)?;
        let key = conflict_key(&member.path);
        if key == "session.lock"
            || !keys.insert(key)
            || member
                .sha256
                .as_ref()
                .is_some_and(|hash| !valid_sha256(hash))
            || (member.sha256.is_none() && member.size_bytes != 0)
        {
            return Err(invalid_archive());
        }
        size = size
            .checked_add(member.size_bytes)
            .ok_or_else(invalid_archive)?;
        expected.insert(member.path.as_str(), member);
    }
    if !expected
        .get("level.dat")
        .is_some_and(|member| member.sha256.is_some() && member.size_bytes > 0)
    {
        return Err(invalid_archive());
    }
    check_backup_space(&paths.staging, size)?;
    let mut file = open_regular_path(&archive_path(&paths.world_backups, id))?;
    if file.metadata()?.len() != index.entry.size_bytes
        || hash_copy(&mut file, &mut io::sink(), index.entry.size_bytes, &|| {
            Ok(())
        })? != index.entry.sha256
    {
        return Err(invalid_archive());
    }
    let mut archive = ZipArchive::new(file).map_err(zip_error)?;
    if archive.len() != expected.len() {
        return Err(invalid_archive());
    }
    for i in 0..archive.len() {
        let mut entry = archive.by_index(i).map_err(zip_error)?;
        let name = std::str::from_utf8(entry.name_raw()).map_err(|_| invalid_archive())?;
        let is_dir = name.ends_with('/');
        let name = if is_dir {
            &name[..name.len() - 1]
        } else {
            name
        };
        let member = expected.remove(name).ok_or_else(invalid_archive)?;
        let entry_type = entry.unix_mode().unwrap_or_default() & 0o170000;
        if is_dir != member.sha256.is_none()
            || entry.size() != member.size_bytes
            || !matches!(
                (is_dir, entry_type),
                (_, 0) | (true, 0o040000) | (false, 0o100000)
            )
        {
            return Err(invalid_archive());
        }
        let path = destination
            .map(|base| validate_relative_path(&member.path).map(|relative| base.join(relative)))
            .transpose()?;
        let Some(expected_hash) = &member.sha256 else {
            if let Some(path) = path {
                create_private_dirs(&path)?;
            }
            continue;
        };
        let hash = if let Some(path) = path {
            create_private_dirs(path.parent().expect("staging member parent"))?;
            let mut output = OpenOptions::new().create_new(true).write(true).open(path)?;
            hash_copy(&mut entry, &mut output, member.size_bytes, &|| Ok(())).and_then(|hash| {
                output.sync_all()?;
                Ok(hash)
            })?
        } else {
            hash_copy(&mut entry, &mut io::sink(), member.size_bytes, &|| Ok(()))?
        };
        if &hash != expected_hash {
            return Err(invalid_archive());
        }
    }
    Ok(())
}

pub(crate) fn validate_restore(paths: &DataPaths, id: Uuid) -> AppResult<()> {
    visit_archive(paths, id, None)
}

pub(crate) fn restore_validated(paths: &DataPaths, id: Uuid) -> AppResult<()> {
    stage_world_backup(paths, Some("回档前安全快照"), true, || Ok(()))?.publish(paths)?;
    let workspace = tempfile::Builder::new()
        .prefix("world-restore-")
        .tempdir_in(&paths.staging)?;
    let staged = workspace.path().join("world");
    create_private_dirs(&staged)?;
    visit_archive(paths, id, Some(&staged))?;
    match PreparedTransaction::prepare_world(paths, &staged).and_then(PreparedTransaction::commit) {
        Err(error) => {
            // Even preparing the transaction can fail after its journal
            // rename. Keep the extracted tree until any recovery finishes.
            if let Err(recovery) = recover_journals(paths) {
                let _ = workspace.keep();
                return Err(recovery);
            }
            Err(error)
        }
        Ok(()) => Ok(()),
    }
}
