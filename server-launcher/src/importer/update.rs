use std::collections::{BTreeMap, BTreeSet};
use std::fs;
use std::io::{self, Read, Write};
use std::path::{Path, PathBuf};

use uuid::Uuid;

use crate::core::manifest::{
    DiskEntry, MANAGED_ROOTS, ManagedFile, ManagedManifest, managed_path_key, three_way_diff,
};
use crate::core::paths::{
    DataPaths, check_no_links, checked_join, conflict_key, is_link_or_reparse, open_regular_path,
};
use crate::core::txn::{
    FileChange, FileReplacement, PreparedTransaction, atomic_write, atomic_write_with, sha256_file,
};
use crate::core::{AppError, AppResult, BackupEntry, BackupKind, DiffAction, DiffRow, ServerPhase};

use super::client::is_mod;
use super::filters::{JarCandidate, JarMetadata, check_dependency_closure, resolve_duplicates};
use super::zip::{Archive, MAX_ARCHIVE, MAX_ENTRIES, MAX_FILE, disk_preflight, limit};

const SNAPSHOT_METADATA_LIMIT: u64 = 128 * 1024 * 1024;

pub(crate) fn replacement_bytes(changes: &[FileChange]) -> AppResult<u64> {
    changes.iter().try_fold(0_u64, |total, change| {
        let size = match &change.replacement {
            Some(FileReplacement::Bytes(bytes)) => bytes.len() as u64,
            Some(FileReplacement::Staged { path, .. }) => {
                open_regular_path(path)?.metadata()?.len()
            }
            None => 0,
        };
        total.checked_add(size).ok_or_else(limit)
    })
}

pub(crate) fn ensure_stopped(phase: ServerPhase) -> AppResult<()> {
    if matches!(phase, ServerPhase::Stopped | ServerPhase::CrashLocked) {
        Ok(())
    } else if phase == ServerPhase::RecoveryRequired {
        Err(AppError::new("RECOVERY_REQUIRED", "数据目录需要先恢复事务"))
    } else {
        Err(AppError::new(
            "STATE_CONFLICT",
            "受管更新要求服务端处于停止状态",
        ))
    }
}

pub(crate) fn disk_entries(server: &Path) -> AppResult<Vec<DiskEntry>> {
    let mut result = Vec::new();
    check_no_links(server)?;
    for entry in fs::read_dir(server)? {
        let entry = entry?;
        let name = entry.file_name().to_string_lossy().into_owned();
        if MANAGED_ROOTS.contains(&conflict_key(&name).as_str()) {
            observed(server, &name, &mut result)?;
        }
    }
    Ok(result)
}

fn observed(server: &Path, path: &str, result: &mut Vec<DiskEntry>) -> AppResult<()> {
    let file = checked_join(server, path)?;
    let info = fs::symlink_metadata(&file)?;
    if is_link_or_reparse(&info) || (!info.is_dir() && !info.is_file()) {
        return Err(AppError::new("INVALID_PATH", "受管目录包含链接或特殊文件")
            .with_paths(vec![path.into()]));
    }
    result.push(DiskEntry {
        path: path.into(),
        sha256: info.is_file().then(|| sha256_file(&file)).transpose()?,
    });
    if info.is_dir() {
        for entry in fs::read_dir(file)? {
            let name = entry?
                .file_name()
                .into_string()
                .map_err(|_| AppError::new("INVALID_PATH", "受管路径必须是 UTF-8"))?;
            observed(server, &format!("{path}/{name}"), result)?;
        }
    }
    Ok(())
}

pub(crate) fn retained_jars(
    server: &Path,
    disk: &[DiskEntry],
    diff: &[DiffRow],
) -> AppResult<Vec<JarCandidate>> {
    let touched: BTreeSet<_> = diff
        .iter()
        .filter(|entry| matches!(entry.action, DiffAction::Replace | DiffAction::Remove))
        .map(|entry| conflict_key(&entry.path))
        .collect();
    disk.iter()
        .filter(|file| {
            is_mod(&conflict_key(&file.path))
                && file.sha256.is_some()
                && !touched.contains(&conflict_key(&file.path))
        })
        .map(|file| {
            let path = checked_join(server, &file.path)?;
            let input = open_regular_path(&path)?;
            let size_bytes = input.metadata()?.len();
            let metadata = JarMetadata::from_reader(input)
                .map_err(|error| error.with_paths(vec![file.path.clone()]))?;
            Ok(JarCandidate {
                file: ManagedFile {
                    path: file.path.clone(),
                    sha256: file.sha256.clone().expect("observed regular file"),
                    size_bytes,
                    mod_ids: metadata.top_level_ids.iter().cloned().collect(),
                },
                metadata,
                baseline_hash: false,
                managed: false,
                admin: true,
            })
        })
        .collect()
}

pub(crate) fn changed_rows(diff: &[DiffRow]) -> impl Iterator<Item = &DiffRow> {
    diff.iter().filter(|row| {
        matches!(
            row.action,
            DiffAction::Add | DiffAction::Remove | DiffAction::Replace
        )
    })
}

pub(crate) fn update_changes(
    paths: &DataPaths,
    old: &ManagedManifest,
    diff: &[DiffRow],
    incoming: &BTreeMap<String, (ManagedFile, PathBuf)>,
) -> AppResult<(Vec<FileChange>, ManagedManifest)> {
    require_clean_diff(diff)?;
    let mut next = old.clone();
    let mut files: BTreeMap<_, _> = old
        .files
        .iter()
        .cloned()
        .map(|file| (conflict_key(&file.path), file))
        .collect();
    let mut changes = Vec::new();
    for row in changed_rows(diff) {
        let key = conflict_key(&row.path);
        let replacement = if row.action == DiffAction::Remove {
            files.remove(&key);
            None
        } else {
            let (mut file, source) = incoming
                .get(&key)
                .cloned()
                .ok_or_else(|| AppError::new("STALE_PLAN", "受管变更缺少已验证字节"))?;
            file.path = row.path.clone();
            let sha256 = file.sha256.clone();
            files.insert(key, file);
            Some(FileReplacement::Staged {
                path: source,
                sha256,
            })
        };
        changes.push(FileChange {
            path: format!("server/{}", row.path),
            old_sha256: row.old_sha256.clone(),
            replacement,
        });
    }
    next.files = files.into_values().collect();
    if !changes.is_empty() {
        next.revision = old
            .revision
            .checked_add(1)
            .ok_or_else(|| AppError::new("RECOVERY_REQUIRED", "受管清单 revision 溢出"))?;
    }
    // Also enforces the current platform and managed path policy.
    next.validate()?;
    check_no_links(&paths.manifest)?;
    Ok((changes, next))
}

fn require_clean_diff(diff: &[DiffRow]) -> AppResult<()> {
    let conflicts: Vec<_> = diff
        .iter()
        .filter(|row| row.action == DiffAction::Conflict)
        .map(|row| row.path.clone())
        .collect();
    if conflicts.is_empty() {
        Ok(())
    } else {
        Err(
            AppError::new("FILE_CONFLICT", "受管文件与现有服务端文件发生冲突")
                .with_paths(conflicts),
        )
    }
}

pub(crate) fn commit(
    paths: &DataPaths,
    old: &ManagedManifest,
    mut next: ManagedManifest,
    mut changes: Vec<FileChange>,
) -> AppResult<(u64, Option<Uuid>)> {
    if changes.is_empty() {
        return Ok((next.revision, None));
    }
    let id = Uuid::new_v4();
    snapshot(paths, id, old, &changes)?;
    next.last_update_id = Some(id);
    changes.push(manifest_change(paths, &next)?);
    PreparedTransaction::prepare_files(paths, &changes)?.commit()?;
    Ok((next.revision, Some(id)))
}

pub(crate) fn manifest_change(paths: &DataPaths, next: &ManagedManifest) -> AppResult<FileChange> {
    Ok(FileChange {
        path: "managed-manifest.json".into(),
        old_sha256: paths
            .manifest
            .try_exists()?
            .then(|| sha256_file(&paths.manifest))
            .transpose()?,
        replacement: Some(FileReplacement::Bytes(next.encode()?)),
    })
}

fn snapshot(
    paths: &DataPaths,
    id: Uuid,
    old: &ManagedManifest,
    changes: &[FileChange],
) -> AppResult<()> {
    let archive = paths.update_backups.join(format!("{id}.zip"));
    let mut files = Vec::new();
    let mut absent = Vec::new();
    let mut total = 0_u64;
    for change in changes {
        let path = change
            .path
            .strip_prefix("server/")
            .ok_or_else(|| invalid_snapshot("更新快照目标非法"))?;
        managed_path_key(path)?;
        if let Some(expected) = &change.old_sha256 {
            let source = checked_join(&paths.server, path)?;
            if sha256_file(&source)? != *expected {
                return Err(AppError::new("FILE_CONFLICT", "快照源在提交前变更")
                    .with_paths(vec![path.into()]));
            }
            let size = open_regular_path(&source)?.metadata()?.len();
            if size > MAX_FILE {
                return Err(limit());
            }
            total = total.checked_add(size).ok_or_else(super::zip::limit)?;
            files.push((path, source, size, expected));
        } else {
            absent.push(path);
        }
    }
    let old = old.encode()?;
    let absent =
        serde_json::to_vec(&absent).map_err(|_| invalid_snapshot("无法编码快照缺席记录"))?;
    let metadata_bytes = (old.len() + absent.len()) as u64;
    let headers = files
        .iter()
        .map(|(path, _, _, _)| 256 + 2 * path.len() as u64)
        .sum::<u64>()
        + 1024;
    let archive_bytes = total.saturating_add(metadata_bytes).saturating_add(headers);
    if files.len() + 2 > MAX_ENTRIES
        || old.len() as u64 > SNAPSHOT_METADATA_LIMIT
        || absent.len() as u64 > SNAPSHOT_METADATA_LIMIT
        || archive_bytes > MAX_ARCHIVE
    {
        return Err(limit());
    }
    // Stored entries keep the rollback operation predictable for already
    // compressed JARs. Include headers and the transaction journal copy.
    disk_preflight(
        &archive,
        archive_bytes
            .saturating_add(total)
            .saturating_add(replacement_bytes(changes)?),
    )?;
    atomic_write_with(&archive, |output| {
        use sha2::{Digest, Sha256};
        let mut zip = ::zip::ZipWriter::new(output);
        let options = ::zip::write::SimpleFileOptions::default();
        for (name, bytes) in [("managed-manifest.json", &old), ("absent.json", &absent)] {
            zip.start_file(name, options)?;
            zip.write_all(bytes)?;
        }
        for (relative, source, size, expected) in files {
            zip.start_file(
                format!("files/{relative}"),
                options.large_file(size >= u64::from(u32::MAX)),
            )?;
            let mut read = open_regular_path(&source)
                .map_err(io::Error::other)?
                .take(size + 1);
            let mut digest = Sha256::new();
            let mut buffer = [0_u8; 64 * 1024];
            let mut count = 0;
            loop {
                let n = read.read(&mut buffer)?;
                if n == 0 {
                    break;
                }
                count += n as u64;
                digest.update(&buffer[..n]);
                zip.write_all(&buffer[..n])?;
            }
            if count != size || &format!("{:x}", digest.finalize()) != expected {
                return Err(io::Error::other("快照源在读取时变更"));
            }
        }
        zip.finish()?;
        Ok(())
    })?;
    let entry = BackupEntry {
        id,
        kind: BackupKind::Update,
        created_at: super::plan::timestamp(std::time::SystemTime::now()),
        size_bytes: open_regular_path(&archive)?.metadata()?.len(),
        sha256: sha256_file(&archive)?,
        label: "受管更新".into(),
        restorable: true,
    };
    let metadata =
        serde_json::to_vec_pretty(&entry).map_err(|_| invalid_snapshot("无法编码快照信息"))?;
    atomic_write(&paths.update_backups.join(format!("{id}.json")), &metadata)
}

pub(crate) fn rollback(paths: &DataPaths, id: Uuid) -> AppResult<(u64, Option<Uuid>)> {
    let current = ManagedManifest::load(&paths.manifest)?;
    if current.last_update_id != Some(id) {
        return Err(AppError::new(
            "STATE_CONFLICT",
            "仅可回滚直接前一版受管更新",
        ));
    }
    let backup_file = paths.update_backups.join(format!("{id}.zip"));
    let backup_meta = open_regular_path(&paths.update_backups.join(format!("{id}.json")))?;
    let entry: BackupEntry = serde_json::from_reader(backup_meta.take(super::zip::MAX_METADATA))
        .map_err(|_| invalid_snapshot("更新快照信息损坏"))?;
    if entry.id != id
        || entry.kind != BackupKind::Update
        || !entry.restorable
        || entry.size_bytes != open_regular_path(&backup_file)?.metadata()?.len()
        || entry.sha256 != sha256_file(&backup_file)?
    {
        return Err(invalid_snapshot("更新快照哈希或身份不符"));
    }
    let mut archive = Archive::open(&backup_file)?;
    let previous: ManagedManifest = serde_json::from_slice(
        &archive.read_limited("managed-manifest.json", SNAPSHOT_METADATA_LIMIT)?,
    )
    .map_err(|_| invalid_snapshot("更新快照中的受管清单无效"))?;
    previous.validate()?;
    if previous.revision.checked_add(1) != Some(current.revision) {
        return Err(invalid_snapshot("更新快照 revision 与当前清单不连续"));
    }
    let absent: Vec<String> =
        serde_json::from_slice(&archive.read_limited("absent.json", SNAPSHOT_METADATA_LIMIT)?)
            .map_err(|_| invalid_snapshot("更新快照的缺席记录无效"))?;
    let old: BTreeMap<_, _> = previous
        .files
        .iter()
        .map(|file| (conflict_key(&file.path), file))
        .collect();
    let remove: Vec<_> = current
        .files
        .iter()
        .filter(|file| !old.contains_key(&conflict_key(&file.path)))
        .map(|file| file.path.clone())
        .collect();
    if absent.iter().cloned().collect::<BTreeSet<_>>() != remove.iter().cloned().collect()
        || absent.len() != remove.len()
    {
        return Err(invalid_snapshot("更新快照缺席记录与清单不符"));
    }
    let disk = disk_entries(&paths.server)?;
    let diff = three_way_diff(&current, &disk, &previous.files, &remove, &[])?;
    require_clean_diff(&diff)?;
    let staging = tempfile::tempdir_in(&paths.imports)?;
    let mut incoming = BTreeMap::new();
    let mut jars = retained_jars(&paths.server, &disk, &diff)?;
    for row in changed_rows(&diff).filter(|row| row.action != DiffAction::Remove) {
        let key = managed_path_key(&row.path)?;
        let file = old[&key];
        let member = format!("files/{}", file.path);
        let target = checked_join(staging.path(), &file.path)?;
        archive.extract(&member, &target)?;
        if open_regular_path(&target)?.metadata()?.len() != file.size_bytes
            || sha256_file(&target)? != file.sha256
        {
            return Err(
                invalid_snapshot("更新快照的文件校验失败").with_paths(vec![file.path.clone()])
            );
        }
        if is_mod(&file.path) {
            jars.push(JarCandidate {
                file: file.clone(),
                metadata: JarMetadata::read(&target)?,
                baseline_hash: false,
                managed: true,
                admin: false,
            });
        }
        incoming.insert(key, (file.clone(), target));
    }
    verify_jars(&jars)?;
    let (mut changes, mut next) = update_changes(paths, &current, &diff, &incoming)?;
    if changes.is_empty() {
        return Err(invalid_snapshot("快照未包含前一版的文件变更"));
    }
    next.files = previous.files;
    commit(paths, &current, next, std::mem::take(&mut changes))
}

pub(crate) fn verify_jars(jars: &[JarCandidate]) -> AppResult<()> {
    let (_, groups) = resolve_duplicates(jars, &[])?;
    if !groups.is_empty() {
        return Err(
            AppError::new("DUPLICATE_MOD_ID", "服务端已保留的 JAR 存在重复 modId")
                .with_paths(groups.into_iter().flat_map(|group| group.choices).collect()),
        );
    }
    check_dependency_closure(jars)
}

fn invalid_snapshot(message: &str) -> AppError {
    AppError::new("FILE_CONFLICT", message)
}
