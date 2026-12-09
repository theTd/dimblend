use std::collections::{BTreeMap, BTreeSet};
use std::io::{Cursor, Read, Seek};
use std::path::Path;

use serde::Deserialize;

use crate::core::manifest::{BaselineJar, BaselineManifest, ManagedFile};
use crate::core::paths::{conflict_key, open_regular_path, validate_relative_path};
use crate::core::{AppError, AppResult, DuplicateGroup, FileHint, FileMetadata, ImportWarning};

use super::zip::MAX_METADATA;

const MAX_DEPTH: usize = 8;
const MAX_NESTED: usize = 256;
const MAX_NESTED_BYTES: u64 = 512 * 1024 * 1024;

#[derive(Clone, Debug, Default)]
pub struct JarMetadata {
    pub top_level_ids: BTreeSet<String>,
    pub nested_ids: BTreeSet<String>,
    pub required: BTreeSet<String>,
    pub client_only: bool,
    pub side_hint: bool,
}

impl JarMetadata {
    pub(crate) fn providers(&self) -> impl Iterator<Item = &String> {
        self.top_level_ids.union(&self.nested_ids)
    }

    pub fn read(path: &Path) -> AppResult<Self> {
        Self::from_reader(open_regular_path(path)?)
    }

    pub fn from_reader(reader: impl Read + Seek) -> AppResult<Self> {
        let mut metadata = Self::default();
        read_jar(reader, 0, &mut Budget::default(), &mut metadata)?;
        Ok(metadata)
    }
}

#[derive(Default)]
struct Budget {
    entries: usize,
    bytes: u64,
}

#[derive(Deserialize)]
struct JarJar {
    jars: Vec<NestedJar>,
}

#[derive(Deserialize)]
struct NestedJar {
    path: String,
}

#[derive(Deserialize)]
struct ModDocument {
    #[serde(default)]
    mods: Vec<ModDeclaration>,
    #[serde(default)]
    dependencies: BTreeMap<String, Vec<Dependency>>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct ModDeclaration {
    mod_id: String,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct Dependency {
    mod_id: String,
    mandatory: Option<bool>,
    required: Option<bool>,
    #[serde(rename = "type")]
    kind: Option<String>,
    #[serde(default)]
    side: String,
}

fn metadata_error(error: impl std::fmt::Display) -> AppError {
    AppError::new("JAR_METADATA", format!("JAR 元数据无效：{error}"))
}

fn read_member<R: Read + Seek>(
    archive: &mut ::zip::ZipArchive<R>,
    name: &str,
    limit: u64,
) -> AppResult<Option<Vec<u8>>> {
    let file = match archive.by_name(name) {
        Ok(file) => file,
        Err(::zip::result::ZipError::FileNotFound) => return Ok(None),
        Err(error) => return Err(metadata_error(error)),
    };
    if file.size() > limit {
        return Err(metadata_error("元数据或嵌套 JAR 超过大小限制"));
    }
    let size = file.size();
    let mut bytes = Vec::new();
    file.take(size + 1)
        .read_to_end(&mut bytes)
        .map_err(metadata_error)?;
    if bytes.len() as u64 != size {
        return Err(metadata_error("JAR 文件长度不符"));
    }
    Ok(Some(bytes))
}

fn read_jar(
    mut reader: impl Read + Seek,
    depth: usize,
    budget: &mut Budget,
    metadata: &mut JarMetadata,
) -> AppResult<()> {
    let mut names = BTreeSet::new();
    super::zip::central_directory(&mut reader, |name, _| {
        let key = conflict_key(&String::from_utf8_lossy(name));
        if (key.starts_with("meta-inf/") || key == "fabric.mod.json") && !names.insert(key) {
            return Err(metadata_error("META-INF 名称冲突"));
        }
        Ok(())
    })
    .map_err(metadata_error)?;
    let mut archive = ::zip::ZipArchive::new(reader).map_err(metadata_error)?;
    let mut document = read_member(&mut archive, "META-INF/neoforge.mods.toml", MAX_METADATA)?;
    if document.is_none() {
        document = read_member(&mut archive, "META-INF/mods.toml", MAX_METADATA)?;
    }
    if let Some(bytes) = document {
        let text = std::str::from_utf8(&bytes).map_err(metadata_error)?;
        let raw: toml::Value = toml::from_str(text).map_err(metadata_error)?;
        let document: ModDocument = toml::from_str(text).map_err(metadata_error)?;
        let ids = if depth == 0 {
            &mut metadata.top_level_ids
        } else {
            &mut metadata.nested_ids
        };
        let mut local = BTreeSet::new();
        for declaration in document.mods {
            if !valid_mod_id(&declaration.mod_id) || !local.insert(declaration.mod_id.clone()) {
                return Err(metadata_error("modId 无效或重复"));
            }
            ids.insert(declaration.mod_id);
        }
        for dependencies in document.dependencies.into_values() {
            for dependency in dependencies {
                if dependency.side.eq_ignore_ascii_case("client") {
                    metadata.side_hint = true;
                } else if dependency.kind.as_deref().map_or_else(
                    || dependency.required.or(dependency.mandatory).unwrap_or(true),
                    |kind| kind.eq_ignore_ascii_case("required"),
                ) {
                    metadata.required.insert(dependency.mod_id);
                }
            }
        }
        for table in std::iter::once(&raw).chain(
            raw.get("mods")
                .and_then(toml::Value::as_array)
                .into_iter()
                .flatten(),
        ) {
            metadata.client_only |= table.get("clientSideOnly").and_then(toml::Value::as_bool)
                == Some(true)
                || ["environment", "side"].iter().any(|field| {
                    table
                        .get(*field)
                        .and_then(toml::Value::as_str)
                        .is_some_and(|value| value.eq_ignore_ascii_case("client"))
                });
            metadata.side_hint |= table.get("displayTest").and_then(toml::Value::as_str)
                == Some("IGNORE_ALL_VERSION");
        }
    }
    if let Some(bytes) = read_member(&mut archive, "fabric.mod.json", MAX_METADATA)? {
        let fabric: serde_json::Value = serde_json::from_slice(&bytes).map_err(metadata_error)?;
        metadata.client_only |= fabric["environment"] == "client";
    }
    let Some(bytes) = read_member(&mut archive, "META-INF/jarjar/metadata.json", MAX_METADATA)?
    else {
        return Ok(());
    };
    let jarjar: JarJar = serde_json::from_slice(&bytes).map_err(metadata_error)?;
    let mut paths = BTreeMap::new();
    for nested in jarjar.jars {
        budget.entries += 1;
        if depth >= MAX_DEPTH || budget.entries > MAX_NESTED {
            return Err(metadata_error("JarJar 递归深度或项数超限"));
        }
        validate_relative_path(&nested.path).map_err(metadata_error)?;
        if let Some(previous) = paths.insert(conflict_key(&nested.path), nested.path.clone()) {
            if previous != nested.path {
                return Err(metadata_error("JarJar 内嵌路径拼写冲突"));
            }
            // Different Maven coordinates can point to the same binary.
            continue;
        }
        let nested = read_member(&mut archive, &nested.path, MAX_NESTED_BYTES - budget.bytes)?
            .ok_or_else(|| metadata_error("JarJar 声明的内嵌 JAR 不存在"))?;
        budget.bytes += nested.len() as u64;
        read_jar(Cursor::new(nested), depth + 1, budget, metadata)?;
    }
    Ok(())
}

fn valid_mod_id(id: &str) -> bool {
    (2..=64).contains(&id.len())
        && id.as_bytes()[0].is_ascii_lowercase()
        && id
            .bytes()
            .all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || b == b'_')
}

pub(crate) fn basename(path: &str) -> &str {
    path.rsplit('/').next().unwrap_or(path)
}

fn same_name(left: &str, right: &str) -> bool {
    conflict_key(basename(left)) == conflict_key(basename(right))
}

pub(crate) fn own_filename(baseline: &BaselineManifest, path: &str) -> bool {
    let name = conflict_key(basename(path));
    let mut name = name.as_str();
    while let Some(opening) = name
        .chars()
        .next()
        .filter(|ch| matches!(ch, '[' | '【' | '（' | '('))
    {
        let closing = match opening {
            '[' => ']',
            '【' => '】',
            '（' => '）',
            _ => ')',
        };
        let Some((_, rest)) = name.split_once(closing) else {
            break;
        };
        name = rest.trim_start();
    }
    if name.starts_with("dimblend_antimoire") || name.starts_with("dimblend-antimoire") {
        return false;
    }
    name.starts_with("dimblend-")
        || name.starts_with("dimblend_")
        || baseline
            .own_dimblend_mods
            .iter()
            .any(|own| same_name(path, &own.sample.file))
}

pub(crate) fn hint_own(baseline: &BaselineManifest, hint: &FileHint) -> bool {
    if preflight_excluded(baseline, hint) {
        return false;
    }
    hint.mod_ids.as_ref().is_some_and(|ids| {
        baseline
            .own_dimblend_mods
            .iter()
            .any(|own| ids.contains(&own.mod_id))
    }) || (hint.metadata != Some(FileMetadata::Known) && own_filename(baseline, &hint.path))
}

fn matches_record(
    record: &BaselineJar,
    path: &str,
    hash: Option<&str>,
    ids: impl Iterator<Item = impl AsRef<str>>,
) -> bool {
    matches_identity(record, path, hash)
        || ids
            .into_iter()
            .any(|id| record.mod_ids.iter().any(|other| other == id.as_ref()))
}

fn matches_identity(record: &BaselineJar, path: &str, hash: Option<&str>) -> bool {
    hash == Some(record.sha256.as_str()) || same_name(path, &record.file)
}

fn baseline_client_only(
    baseline: &BaselineManifest,
    path: &str,
    hash: Option<&str>,
    mut top_level_ids: impl Iterator<Item = impl AsRef<str>>,
) -> bool {
    baseline
        .exclude_client_only
        .iter()
        .any(|entry| matches_identity(&entry.jar, path, hash))
        || top_level_ids.any(|id| {
            let id = id.as_ref();
            baseline
                .exclude_client_only
                .iter()
                .any(|entry| entry.jar.mod_ids.iter().any(|other| other == id))
                // Baseline mod_ids contain providers from the whole archive, including JarJar.
                // A provider also advertised by a server entry is ambiguous across versions.
                && !baseline
                    .include_server
                    .iter()
                    .chain(baseline.own_dimblend_mods.iter().map(|own| &own.sample))
                    .chain(
                        baseline
                            .needs_verification
                            .iter()
                            .filter(|entry| entry.stage)
                            .map(|entry| &entry.jar),
                    )
                    .any(|entry| entry.mod_ids.iter().any(|other| other == id))
        })
}

fn antimoire_filename(path: &str) -> bool {
    let name = basename(path).to_ascii_lowercase();
    name.contains("dimblend_antimoire") || name.contains("dimblend-antimoire")
}

pub(crate) fn preflight_excluded(baseline: &BaselineManifest, hint: &FileHint) -> bool {
    let ids = hint.mod_ids.iter().flatten();
    hint.metadata == Some(FileMetadata::ClientOnly)
        || ids.clone().any(|id| id == "dimblend_antimoire")
        || antimoire_filename(&hint.path)
        || baseline_client_only(baseline, &hint.path, hint.sha256.as_deref(), ids.clone())
        || baseline.needs_verification.iter().any(|entry| {
            !entry.stage
                && matches_record(&entry.jar, &hint.path, hint.sha256.as_deref(), ids.clone())
        })
}

pub(crate) fn preflight_needed(
    baseline: &BaselineManifest,
    hint: &FileHint,
    declared: bool,
) -> bool {
    !preflight_excluded(baseline, hint)
        && (declared
            || hint_own(baseline, hint)
            || baseline.needs_verification.iter().any(|entry| {
                entry.stage
                    && matches_record(
                        &entry.jar,
                        &hint.path,
                        hint.sha256.as_deref(),
                        hint.mod_ids.iter().flatten(),
                    )
            })
            || baseline
                .include_server
                .iter()
                .any(|entry| matches_identity(entry, &hint.path, hint.sha256.as_deref())))
}

#[derive(Clone, Debug)]
pub struct JarCandidate {
    pub file: ManagedFile,
    pub metadata: JarMetadata,
    pub baseline_hash: bool,
    pub managed: bool,
    pub admin: bool,
}

pub(crate) fn warning(code: &str, path: Option<&str>, message: impl Into<String>) -> ImportWarning {
    ImportWarning {
        code: code.into(),
        path: path.map(str::to_owned),
        message_zh: message.into(),
    }
}

pub(crate) fn classify(
    baseline: &BaselineManifest,
    mut file: ManagedFile,
    metadata: JarMetadata,
    declared: bool,
    warnings: &mut Vec<ImportWarning>,
) -> Option<JarCandidate> {
    let ids = &metadata.top_level_ids;
    let hash = Some(file.sha256.as_str());
    let path = &file.path;
    let excluded = metadata.client_only
        || ids.contains("dimblend_antimoire")
        || metadata.nested_ids.contains("dimblend_antimoire")
        || antimoire_filename(path)
        || baseline_client_only(baseline, path, hash, ids.iter());
    if excluded {
        warnings.push(warning("CLIENT_ONLY", Some(path), "已跳过客户端专用 JAR"));
        return None;
    }
    let verification = baseline
        .needs_verification
        .iter()
        .find(|entry| matches_record(&entry.jar, path, hash, ids.iter()));
    if let Some(entry) = verification {
        warnings.push(warning("NEEDS_VERIFICATION", Some(path), &entry.reason));
        if !entry.stage {
            return None;
        }
    }
    if ids.is_empty() && metadata.nested_ids.is_empty() {
        warnings.push(warning(
            "JAR_METADATA_UNSUPPORTED",
            Some(path),
            "没有可识别的 NeoForge 模组元数据",
        ));
        return None;
    }
    let own = baseline
        .own_dimblend_mods
        .iter()
        .find(|own| ids.contains(&own.mod_id));
    let record = own
        .map(|own| &own.sample)
        .or_else(|| verification.map(|entry| &entry.jar))
        .or_else(|| {
            baseline
                .include_server
                .iter()
                .find(|entry| hash == Some(&entry.sha256))
        })
        .or_else(|| {
            baseline.include_server.iter().find(|entry| {
                same_name(path, &entry.file) && entry.mod_ids.iter().any(|id| ids.contains(id))
            })
        });
    if record.is_none() && !declared {
        warnings.push(warning(
            "MOD_UNKNOWN",
            Some(path),
            "已跳过未登记的第三方 JAR",
        ));
        return None;
    }
    let baseline_hash = record.is_some_and(|entry| hash == Some(&entry.sha256));
    if record.is_some() && !baseline_hash {
        warnings.push(warning(
            "MOD_HASH_CHANGED",
            Some(path),
            format!(
                "JAR 哈希与基线不同，当前 modId：{}",
                ids.iter().cloned().collect::<Vec<_>>().join(", ")
            ),
        ));
    }
    if metadata.side_hint {
        warnings.push(warning(
            "MOD_SIDE_HINT",
            Some(path),
            "JAR 包含侧别提示，仍保留服务端适用项",
        ));
    }
    file.mod_ids = metadata.providers().cloned().collect();
    Some(JarCandidate {
        file,
        metadata,
        baseline_hash,
        managed: record.is_some(),
        admin: false,
    })
}

pub(crate) fn resolve_duplicates(
    candidates: &[JarCandidate],
    choices: &[String],
) -> AppResult<(Vec<usize>, Vec<DuplicateGroup>)> {
    let mut chosen = BTreeSet::new();
    for path in choices {
        let Some(index) = candidates
            .iter()
            .position(|candidate| candidate.file.path == *path && !candidate.admin)
        else {
            return Err(AppError::new("BAD_REQUEST", "重复项选择不属于当前计划")
                .with_paths(vec![path.clone()]));
        };
        chosen.insert(index);
    }
    let mut hashes = BTreeMap::new();
    let mut active = BTreeSet::new();
    for (index, candidate) in candidates.iter().enumerate() {
        let others = hashes
            .entry(candidate.file.sha256.as_str())
            .or_insert_with(Vec::<usize>::new);
        others.push(index);
    }
    for group in hashes.into_values() {
        let admins: Vec<_> = group
            .iter()
            .copied()
            .filter(|&index| candidates[index].admin)
            .collect();
        if !admins.is_empty() {
            active.extend(admins);
        } else if let Some(&index) = group.iter().max_by_key(|&&index| {
            (
                chosen.contains(&index),
                candidates[index].baseline_hash,
                std::cmp::Reverse(index),
            )
        }) {
            active.insert(index);
        }
    }

    // A single winner must be consistent across every ID advertised by a JAR.
    // Eliminate losing JARs, then recompute the graph before accepting closure.
    loop {
        let mut by_id = BTreeMap::<&str, Vec<usize>>::new();
        for &index in &active {
            for id in &candidates[index].metadata.top_level_ids {
                by_id.entry(id).or_default().push(index);
            }
        }
        let mut winners = BTreeSet::new();
        let mut losers = BTreeSet::new();
        let mut groups = BTreeMap::<Vec<String>, Vec<String>>::new();
        for (id, indices) in by_id.into_iter().filter(|(_, indices)| indices.len() > 1) {
            let unique = |predicate: &dyn Fn(usize) -> bool| {
                let mut matching = indices.iter().copied().filter(|index| predicate(*index));
                matching.next().filter(|_| matching.next().is_none())
            };
            let winner = if indices.iter().any(|&index| candidates[index].admin) {
                None
            } else if indices.iter().any(|index| chosen.contains(index)) {
                unique(&|index| chosen.contains(&index))
            } else {
                unique(&|index| candidates[index].baseline_hash)
                    .or_else(|| unique(&|index| candidates[index].managed))
            };
            if let Some(winner) = winner {
                winners.insert(winner);
                losers.extend(indices.iter().copied().filter(|&index| index != winner));
            }
            let mut paths: Vec<_> = indices
                .iter()
                .map(|&index| candidates[index].file.path.clone())
                .collect();
            paths.sort();
            groups.entry(paths).or_default().push(id.into());
        }
        if losers.is_empty() || losers.iter().any(|index| winners.contains(index)) {
            return Ok((
                active.into_iter().collect(),
                groups
                    .into_iter()
                    .map(|(choices, mod_ids)| DuplicateGroup { mod_ids, choices })
                    .collect(),
            ));
        }
        active.retain(|index| !losers.contains(index));
    }
}

pub fn check_dependency_closure<'a>(
    jars: impl IntoIterator<Item = &'a JarCandidate>,
) -> AppResult<()> {
    let jars: Vec<_> = jars.into_iter().collect();
    let providers: BTreeSet<&str> = ["minecraft", "neoforge"]
        .into_iter()
        .chain(jars.iter().flat_map(|jar| {
            jar.metadata
                .top_level_ids
                .iter()
                .chain(&jar.metadata.nested_ids)
                .map(String::as_str)
        }))
        .collect();
    let mut missing = Vec::new();
    for jar in jars {
        for id in &jar.metadata.required {
            if !providers.contains(id.as_str()) {
                missing.push(format!("{} → {}", jar.file.path, id));
            }
        }
    }
    if missing.is_empty() {
        Ok(())
    } else {
        Err(AppError::new("DEPENDENCY_MISSING", "缺少服务端必需的模组依赖").with_paths(missing))
    }
}
