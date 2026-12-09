use std::collections::{BTreeMap, BTreeSet};
use std::io::Read;
use std::path::Path;

use serde::{Deserialize, Serialize};
use uuid::Uuid;

use super::error::{AppError, AppResult};
use super::paths::{check_no_links, conflict_key, open_regular_path, validate_relative_path};
use super::txn::atomic_write;
use super::types::{DiffAction, DiffRow, Platform};

pub const BASELINE_BYTES: &[u8] =
    include_bytes!("../../../docs/traintripworld-server-manifest.json");
pub const MANIFEST_SCHEMA_VERSION: u32 = 1;
pub const MANAGED_ROOTS: [&str; 4] = ["mods", "config", "defaultconfigs", "tacz"];

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BaselineManifest {
    pub schema_version: u32,
    pub platform: Platform,
    pub source_top_level_jars: usize,
    pub include_server: Vec<BaselineJar>,
    pub exclude_client_only: Vec<ExcludedJar>,
    pub needs_verification: Vec<VerificationJar>,
    pub own_dimblend_mods: Vec<OwnMod>,
    pub source_duplicate_top_level_mod_ids: BTreeMap<String, Vec<String>>,
    pub blockers: Vec<serde_json::Value>,
    pub warnings: Vec<serde_json::Value>,
    pub closure: BaselineClosure,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BaselineJar {
    pub file: String,
    pub sha256: String,
    pub mod_ids: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ExcludedJar {
    #[serde(flatten)]
    pub jar: BaselineJar,
    pub reason: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VerificationJar {
    #[serde(flatten)]
    pub jar: BaselineJar,
    pub stage: bool,
    pub reason: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct OwnMod {
    pub mod_id: String,
    pub module: String,
    pub sample: BaselineJar,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct BaselineClosure {
    pub top_level_jars: usize,
    pub nested_jars: usize,
    pub provider_ids_including_platform: usize,
    pub required_server_edges: usize,
    pub missing_required_dependencies: Vec<serde_json::Value>,
    pub duplicate_top_level_mod_ids: BTreeMap<String, Vec<String>>,
}

impl BaselineManifest {
    pub fn embedded() -> AppResult<Self> {
        let baseline: Self = serde_json::from_slice(BASELINE_BYTES)
            .map_err(|_| AppError::new("INTERNAL", "内嵌服务端清单损坏"))?;
        if baseline.schema_version != MANIFEST_SCHEMA_VERSION
            || baseline.platform != Platform::default()
        {
            return Err(AppError::new("PACK_VERSION", "内嵌服务端清单版本不匹配"));
        }
        Ok(baseline)
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ManagedFile {
    pub path: String,
    pub sha256: String,
    pub size_bytes: u64,
    pub mod_ids: Vec<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ManagedManifest {
    pub schema_version: u32,
    pub revision: u64,
    pub platform: Platform,
    pub files: Vec<ManagedFile>,
    pub last_update_id: Option<Uuid>,
}

impl Default for ManagedManifest {
    fn default() -> Self {
        Self {
            schema_version: MANIFEST_SCHEMA_VERSION,
            revision: 0,
            platform: Platform::default(),
            files: Vec::new(),
            last_update_id: None,
        }
    }
}

impl ManagedManifest {
    pub fn load(path: &Path) -> AppResult<Self> {
        check_no_links(path)?;
        if !path.try_exists()? {
            return Ok(Self::default());
        }
        let mut file = open_regular_path(path)?;
        let mut bytes = Vec::new();
        file.read_to_end(&mut bytes)?;
        let mut manifest: Self = serde_json::from_slice(&bytes)
            .map_err(|_| AppError::new("RECOVERY_REQUIRED", "受管文件清单损坏"))?;
        manifest.validate()?;
        manifest
            .files
            .sort_by_cached_key(|entry| conflict_key(&entry.path));
        Ok(manifest)
    }

    pub fn encode(&self) -> AppResult<Vec<u8>> {
        self.validate()?;
        let mut sorted = self.clone();
        sorted
            .files
            .sort_by_cached_key(|entry| conflict_key(&entry.path));
        let mut bytes = serde_json::to_vec_pretty(&sorted)
            .map_err(|_| AppError::new("INTERNAL", "无法编码受管文件清单"))?;
        bytes.push(b'\n');
        Ok(bytes)
    }

    pub fn save(&self, path: &Path) -> AppResult<()> {
        atomic_write(path, &self.encode()?)
    }

    pub fn validate(&self) -> AppResult<()> {
        if self.schema_version != MANIFEST_SCHEMA_VERSION {
            return Err(AppError::new(
                "RECOVERY_REQUIRED",
                "受管文件清单版本不受支持",
            ));
        }
        if self.platform != Platform::default() {
            return Err(AppError::new(
                "PACK_VERSION",
                "受管文件清单的游戏版本不匹配",
            ));
        }
        managed_index(&self.files)?;
        Ok(())
    }
}

pub fn valid_sha256(hash: &str) -> bool {
    hash.len() == 64
        && hash
            .bytes()
            .all(|b| b.is_ascii_digit() || (b'a'..=b'f').contains(&b))
}

pub fn managed_path_key(path: &str) -> AppResult<String> {
    validate_relative_path(path)?;
    if !path
        .split_once('/')
        .is_some_and(|(root, _)| MANAGED_ROOTS.contains(&root))
    {
        return Err(
            AppError::new("INVALID_PATH", "该路径不属于受管更新目录").with_paths(vec![path.into()])
        );
    }
    Ok(conflict_key(path))
}

fn managed_index(files: &[ManagedFile]) -> AppResult<BTreeMap<String, &ManagedFile>> {
    let mut indexed = BTreeMap::new();
    for file in files {
        let key = managed_path_key(&file.path)?;
        if !valid_sha256(&file.sha256) {
            return Err(AppError::new("BAD_REQUEST", "受管文件缺少有效的 SHA-256")
                .with_paths(vec![file.path.clone()]));
        }
        if let Some(previous) = indexed.insert(key, file) {
            return Err(collision(&previous.path, &file.path));
        }
    }
    for (key, file) in &indexed {
        for (index, _) in key.match_indices('/') {
            if let Some(parent) = indexed.get(&key[..index]) {
                return Err(collision(&parent.path, &file.path));
            }
        }
    }
    Ok(indexed)
}

fn collision(first: &str, second: &str) -> AppError {
    AppError::new("FILE_CONFLICT", "路径冲突").with_paths(vec![first.into(), second.into()])
}

/// The observed server tree. A missing hash means the path is a directory or
/// is otherwise occupied by something that must never be overwritten.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct DiskEntry {
    pub path: String,
    pub sha256: Option<String>,
}

/// Build a plan from upserts, explicit removals and directories fully enumerated
/// by a client reimport. Omitted paths outside complete_roots keep their ownership.
pub fn three_way_diff(
    old: &ManagedManifest,
    disk: &[DiskEntry],
    upserts: &[ManagedFile],
    remove: &[String],
    complete_roots: &[&str],
) -> AppResult<Vec<DiffRow>> {
    old.validate()?;
    let old = managed_index(&old.files)?;
    let new = managed_index(upserts)?;
    let mut removed = BTreeMap::new();
    for path in remove {
        let key = managed_path_key(path)?;
        if new.contains_key(&key) || removed.insert(key, path).is_some() {
            return Err(collision(path, path));
        }
    }
    for root in complete_roots {
        if !MANAGED_ROOTS.contains(root) {
            return Err(AppError::new("INVALID_PATH", "未知的受管更新目录"));
        }
    }

    let mut on_disk = BTreeMap::new();
    let mut directory_spellings = BTreeMap::new();
    for entry in disk {
        validate_relative_path(&entry.path)?;
        let key = conflict_key(&entry.path);
        if let Some(other) = on_disk.insert(key, entry) {
            return Err(collision(&other.path, &entry.path));
        }
        for (index, _) in entry.path.match_indices('/') {
            let directory = &entry.path[..index];
            if let Some(other) = directory_spellings.insert(conflict_key(directory), directory)
                && other != directory
            {
                return Err(collision(other, directory));
            }
        }
    }

    let keys: BTreeSet<&str> = old
        .keys()
        .chain(new.keys())
        .map(String::as_str)
        .chain(removed.keys().map(String::as_str))
        .collect();
    let mut diff = Vec::with_capacity(keys.len());
    for key in keys {
        let before = old.get(key).copied();
        let specified = new.get(key).copied();
        let whole_root = complete_roots.contains(&key.split_once('/').expect("validated path").0);
        let deleting = removed.contains_key(key) || (whole_root && specified.is_none());
        let after = if deleting { None } else { specified.or(before) };
        let observed = on_disk.get(key).copied();
        let old_hash = before.map(|file| file.sha256.as_str());
        let new_hash = after.map(|file| file.sha256.as_str());
        let disk_hash = observed.and_then(|entry| entry.sha256.as_deref());
        let path = before
            .map(|file| &file.path)
            .or_else(|| after.map(|file| &file.path))
            .or_else(|| observed.map(|entry| &entry.path))
            .or_else(|| removed.get(key).copied())
            .expect("each planned key has a path");

        let parent_conflict = path.match_indices('/').any(|(index, _)| {
            let spelling = &path[..index];
            let key = conflict_key(spelling);
            let observed = on_disk.get(&key);
            observed.is_some_and(|entry| entry.sha256.is_some() || entry.path != spelling)
                || directory_spellings
                    .get(&key)
                    .is_some_and(|other| *other != spelling)
        });
        let child_prefix = format!("{key}/");
        let occupied_by_children = on_disk
            .range(child_prefix.clone()..)
            .next()
            .is_some_and(|(path, _)| path.starts_with(&child_prefix));
        let conflict = |reason| (DiffAction::Conflict, Some(reason));
        let (action, reason) = match (before, after) {
            (None, _) if observed.is_some() => conflict("UNMANAGED_FILE"),
            (_, Some(_)) if parent_conflict || occupied_by_children => conflict("FILE_CONFLICT"),
            (None, Some(_)) => (DiffAction::Add, None),
            (None, None) => (DiffAction::Keep, None),
            (Some(_), _) if old_hash == new_hash => (DiffAction::Keep, None),
            (Some(_), _) if observed.is_none() => conflict("MANAGED_FILE_MISSING"),
            (Some(_), _)
                if disk_hash != old_hash || observed.is_some_and(|entry| entry.path != *path) =>
            {
                conflict("MANAGED_FILE_CHANGED")
            }
            (Some(_), Some(_)) => (DiffAction::Replace, None),
            (Some(_), None) => (DiffAction::Remove, None),
        };
        diff.push(DiffRow {
            path: path.clone(),
            action,
            old_sha256: old_hash.map(str::to_owned),
            new_sha256: new_hash.map(str::to_owned),
            reason_code: reason.map(str::to_owned),
        });
    }
    Ok(diff)
}
