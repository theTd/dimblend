use std::collections::{BTreeMap, BTreeSet};
use std::fs::File;
use std::io::{self, Read, Seek, SeekFrom, Write};
use std::path::Path;

use serde::Deserialize;

use crate::core::manifest::{MANAGED_ROOTS, managed_path_key, valid_sha256};
use crate::core::paths::{checked_join, conflict_key, open_regular_path, validate_relative_path};
use crate::core::txn::{atomic_write_with, sha256_file};
use crate::core::{AppError, AppResult, ImportMode, Platform};

pub const GIB: u64 = 1024 * 1024 * 1024;
pub const MAX_ARCHIVE: u64 = 16 * GIB;
pub const MAX_TOTAL: u64 = 32 * GIB;
pub const MAX_FILE: u64 = 4 * GIB;
pub const MAX_ENTRIES: usize = 200_000;
pub const MAX_METADATA: u64 = 2 * 1024 * 1024;
pub const INSTALLER: &str = "neoforge-21.1.249-installer.jar";

pub(crate) fn limit() -> AppError {
    AppError::new("IMPORT_LIMIT", "导入超过文件数、单项或总字节限制")
}

pub(crate) fn bad_archive(error: impl std::fmt::Display) -> AppError {
    AppError::new("BAD_REQUEST", format!("归档无效：{error}"))
}

pub fn disk_preflight(path: &Path, required: u64) -> AppResult<()> {
    crate::core::paths::check_disk_reserve(path, required)
}

#[derive(Default, Debug)]
pub(crate) struct PathIndex {
    pub files: BTreeMap<String, u64>,
    pub dirs: BTreeSet<String>,
    keys: BTreeMap<String, String>,
    entries: usize,
    total: u64,
}

impl PathIndex {
    pub fn add(&mut self, path: &str, size: Option<u64>) -> AppResult<()> {
        validate_relative_path(path)?;
        self.entries += 1;
        if self.entries > MAX_ENTRIES {
            return Err(limit());
        }
        for (index, _) in path.match_indices('/') {
            self.directory(&path[..index])?;
        }
        if let Some(size) = size {
            self.total = self.total.checked_add(size).ok_or_else(limit)?;
            if size > MAX_FILE || self.total > MAX_TOTAL {
                return Err(limit());
            }
            self.spelling(path)?;
            if self.dirs.contains(path) || self.files.insert(path.to_owned(), size).is_some() {
                return Err(collision(path));
            }
        } else {
            self.directory(path)?;
        }
        Ok(())
    }

    fn spelling(&mut self, path: &str) -> AppResult<()> {
        let key = conflict_key(path);
        match self.keys.get(&key) {
            Some(other) if other != path => {
                Err(collision(path).with_paths(vec![other.clone(), path.into()]))
            }
            Some(_) => Ok(()),
            None => {
                self.keys.insert(key, path.into());
                Ok(())
            }
        }
    }

    fn directory(&mut self, path: &str) -> AppResult<()> {
        self.spelling(path)?;
        if self.files.contains_key(path) {
            return Err(collision(path));
        }
        self.dirs.insert(path.into());
        Ok(())
    }
}

fn collision(path: &str) -> AppError {
    AppError::new("FILE_CONFLICT", "输入路径发生名称冲突").with_paths(vec![path.into()])
}

pub(crate) struct Archive {
    zip: ::zip::ZipArchive<File>,
    pub index: PathIndex,
    positions: BTreeMap<String, usize>,
}

impl Archive {
    pub fn open(path: &Path) -> AppResult<Self> {
        let mut file = open_regular_path(path)?;
        if file.metadata()?.len() > MAX_ARCHIVE {
            return Err(limit());
        }
        let count = central_directory(&mut file, |name, attributes| {
            if attributes & 0x400 != 0 {
                return Err(AppError::new("INVALID_PATH", "ZIP 包含重解析点")
                    .with_paths(vec![String::from_utf8_lossy(name).into_owned()]));
            }
            Ok(())
        })?;
        let mut zip = ::zip::ZipArchive::new(file).map_err(bad_archive)?;
        if zip.len() != count {
            return Err(AppError::new("FILE_CONFLICT", "ZIP 包含重复路径"));
        }
        let mut index = PathIndex::default();
        let mut positions = BTreeMap::new();
        let mut explicit = BTreeSet::new();
        for position in 0..zip.len() {
            let entry = zip.by_index_raw(position).map_err(bad_archive)?;
            let path = std::str::from_utf8(entry.name_raw()).map_err(bad_archive)?;
            let directory = path.ends_with('/');
            let path = path.strip_suffix('/').unwrap_or(path);
            if !explicit.insert(path.to_owned()) {
                return Err(collision(path));
            }
            let kind = entry.unix_mode().unwrap_or(0) & 0o170000;
            if !matches!(
                (directory, kind),
                (_, 0) | (true, 0o040000) | (false, 0o100000)
            ) || (directory && entry.size() != 0)
            {
                return Err(AppError::new("INVALID_PATH", "ZIP 包含链接或特殊文件")
                    .with_paths(vec![path.into()]));
            }
            index.add(path, (!directory).then_some(entry.size()))?;
            if !directory {
                positions.insert(path.into(), position);
            }
        }
        Ok(Self {
            zip,
            index,
            positions,
        })
    }

    pub fn read_small(&mut self, path: &str) -> AppResult<Vec<u8>> {
        self.read_limited(path, MAX_METADATA)
    }

    pub fn read_limited(&mut self, path: &str, maximum: u64) -> AppResult<Vec<u8>> {
        let size = self.size(path)?;
        if size > maximum {
            return Err(limit());
        }
        let mut bytes = Vec::with_capacity(size as usize);
        self.copy(path, &mut bytes)?;
        Ok(bytes)
    }

    pub fn extract(&mut self, path: &str, dest: &Path) -> AppResult<()> {
        let size = self.size(path)?;
        disk_preflight(dest, size)?;
        atomic_write_with(dest, |out| self.copy(path, out).map_err(io::Error::other))
            .map_err(unwrap_stream_error)
    }

    pub fn read_pack(&mut self, path: &str, mode: ImportMode) -> AppResult<PackManifest> {
        let size = self.size(path)?;
        let entry = self
            .zip
            .by_index(self.positions[path])
            .map_err(bad_archive)?;
        let mut input = entry.take(size + 1);
        let pack = PackManifest::from_reader(&mut input, mode)?;
        if input.limit() != 1 {
            return Err(bad_archive("发行包清单长度不符"));
        }
        Ok(pack)
    }

    fn size(&self, path: &str) -> AppResult<u64> {
        self.index.files.get(path).copied().ok_or_else(|| {
            AppError::new("BAD_REQUEST", "归档缺少声明文件").with_paths(vec![path.into()])
        })
    }

    fn copy(&mut self, path: &str, output: &mut impl Write) -> AppResult<()> {
        let size = self.size(path)?;
        let entry = self
            .zip
            .by_index(self.positions[path])
            .map_err(bad_archive)?;
        copy_sized(entry, output, size)
    }
}

/// Inspect on-disk central headers before zip builds its name index. Exact
/// duplicates are otherwise collapsed, and DOS reparse flags are not exposed.
pub(crate) fn central_directory(
    reader: &mut (impl Read + Seek),
    mut header: impl FnMut(&[u8], u32) -> AppResult<()>,
) -> AppResult<usize> {
    let len = reader.seek(SeekFrom::End(0))?;
    let tail_len = len.min(65_557);
    let mut tail = vec![0; tail_len as usize];
    reader.seek(SeekFrom::Start(len - tail_len))?;
    reader.read_exact(&mut tail)?;
    let end = (0..tail.len().saturating_sub(21))
        .rev()
        .find(|&offset| {
            tail[offset..].starts_with(b"PK\x05\x06")
                && offset + 22 + usize::from(le16(&tail[offset + 20..])) == tail.len()
        })
        .ok_or_else(|| bad_archive("ZIP 中央目录结束记录缺失"))?;
    let record = &tail[end..];
    let end_offset = len - tail_len + end as u64;
    if le16(&record[4..]) != 0 || le16(&record[6..]) != 0 {
        return Err(bad_archive("不支持多卷 ZIP"));
    }
    let regular_count = le16(&record[10..]);
    let regular_size = le32(&record[12..]);
    let mut locator = [0; 20];
    if let Some(offset) = end_offset.checked_sub(20) {
        reader.seek(SeekFrom::Start(offset))?;
        reader.read_exact(&mut locator)?;
    }
    let (count, bytes, central_end) = if regular_count == u16::MAX
        || regular_size == u32::MAX
        || le32(&record[16..]) == u32::MAX
        || locator.starts_with(b"PK\x06\x07")
    {
        if !locator.starts_with(b"PK\x06\x07")
            || le32(&locator[4..]) != 0
            || le32(&locator[16..]) != 1
        {
            return Err(bad_archive("ZIP64 定位器无效"));
        }
        let offset = le64(&locator[8..]);
        let mut extended = [0; 56];
        reader.seek(SeekFrom::Start(offset))?;
        reader.read_exact(&mut extended)?;
        if !extended.starts_with(b"PK\x06\x06")
            || le32(&extended[16..]) != 0
            || le32(&extended[20..]) != 0
            || le64(&extended[24..]) != le64(&extended[32..])
            || offset
                .checked_add(12)
                .and_then(|n| n.checked_add(le64(&extended[4..])))
                != Some(end_offset - 20)
        {
            return Err(bad_archive("ZIP64 中央目录记录无效"));
        }
        (le64(&extended[32..]), le64(&extended[40..]), offset)
    } else {
        if le16(&record[8..]) != regular_count {
            return Err(bad_archive("ZIP 项数不一致"));
        }
        (
            u64::from(regular_count),
            u64::from(regular_size),
            end_offset,
        )
    };
    if count > MAX_ENTRIES as u64 {
        return Err(limit());
    }
    let start = central_end
        .checked_sub(bytes)
        .ok_or_else(|| bad_archive("ZIP 中央目录大小无效"))?;
    reader.seek(SeekFrom::Start(start))?;
    let mut position = start;
    let mut name = Vec::new();
    for _ in 0..count {
        let mut fixed = [0; 46];
        reader.read_exact(&mut fixed)?;
        if !fixed.starts_with(b"PK\x01\x02") || le16(&fixed[34..]) != 0 {
            return Err(bad_archive("ZIP 中央目录条目无效"));
        }
        let name_len = usize::from(le16(&fixed[28..]));
        let extra_len = u64::from(le16(&fixed[30..])) + u64::from(le16(&fixed[32..]));
        position = position
            .checked_add(46 + name_len as u64 + extra_len)
            .filter(|&position| position <= central_end)
            .ok_or_else(|| bad_archive("ZIP 中央目录越界"))?;
        name.resize(name_len, 0);
        reader.read_exact(&mut name)?;
        header(&name, le32(&fixed[38..]))?;
        reader.seek(SeekFrom::Start(position))?;
    }
    if position != central_end {
        return Err(bad_archive("ZIP 中央目录项数或长度不一致"));
    }
    reader.seek(SeekFrom::Start(0))?;
    Ok(count as usize)
}

fn le16(bytes: &[u8]) -> u16 {
    u16::from_le_bytes(bytes[..2].try_into().expect("fixed ZIP header"))
}
fn le32(bytes: &[u8]) -> u32 {
    u32::from_le_bytes(bytes[..4].try_into().expect("fixed ZIP header"))
}
fn le64(bytes: &[u8]) -> u64 {
    u64::from_le_bytes(bytes[..8].try_into().expect("fixed ZIP header"))
}

/// Reading through EOF verifies the ZIP decoder's CRC, even for empty files.
pub(crate) fn copy_sized(
    input: impl Read,
    output: &mut impl Write,
    expected: u64,
) -> AppResult<()> {
    let count = io::copy(&mut input.take(expected + 1), output)?;
    if count != expected {
        return Err(bad_archive("文件长度不符"));
    }
    Ok(())
}

pub fn extract_zip(source: &Path, target: &Path) -> AppResult<()> {
    let mut archive = Archive::open(source)?;
    disk_preflight(target, archive.index.total)?;
    let files: Vec<_> = archive.index.files.keys().cloned().collect();
    for dir in &archive.index.dirs {
        crate::core::paths::create_private_dirs(&checked_join(target, dir)?)?;
    }
    for path in files {
        archive.extract(&path, &checked_join(target, &path)?)?;
    }
    Ok(())
}

/// Runtime archives are digest-verified before extraction. Regular files are
/// staged as they arrive and directory permissions are kept private.
pub fn extract_tar_gz(source: &Path, target: &Path) -> AppResult<()> {
    let file = open_regular_path(source)?;
    if file.metadata()?.len() > MAX_ARCHIVE {
        return Err(limit());
    }
    let mut archive = tar::Archive::new(flate2::read::GzDecoder::new(file));
    let mut index = PathIndex::default();
    let mut explicit = BTreeSet::new();
    let mut links = Vec::new();
    for entry in archive.entries()? {
        let mut entry = entry?;
        let path = entry.path_bytes();
        let path = std::str::from_utf8(&path).map_err(bad_archive)?;
        let kind = entry.header().entry_type();
        let path = if kind.is_dir() {
            path.trim_end_matches('/')
        } else {
            path
        };
        let path = path.to_owned();
        if !explicit.insert(path.clone()) {
            return Err(collision(&path));
        }
        if !kind.is_file() && !kind.is_dir() && !kind.is_symlink() {
            return Err(AppError::new(
                "INVALID_PATH",
                "JRE TAR 包含不受支持的文件类型",
            ));
        }
        index.add(&path, (!kind.is_dir()).then_some(entry.size()))?;
        let dest = checked_join(target, &path)?;
        if kind.is_dir() {
            crate::core::paths::create_private_dirs(&dest)?;
        } else if kind.is_symlink() {
            let link = entry
                .link_name_bytes()
                .ok_or_else(|| bad_archive("缺少链接目标"))?;
            let link = std::str::from_utf8(&link).map_err(bad_archive)?;
            let resolved = resolve_link(&path, link)?;
            links.push((dest, resolved));
        } else {
            let size = entry.size();
            disk_preflight(target, size)?;
            atomic_write_with(&dest, |out| {
                copy_sized(&mut entry, out, size).map_err(io::Error::other)
            })
            .map_err(unwrap_stream_error)?;
            #[cfg(unix)]
            if entry.header().mode()? & 0o111 != 0 {
                use std::os::unix::fs::PermissionsExt;
                std::fs::set_permissions(&dest, std::fs::Permissions::from_mode(0o700))?;
            }
        }
    }
    // Consume gzip's trailer so truncated streams and CRC failures are observed.
    let remaining = MAX_TOTAL - index.total;
    if io::copy(
        &mut archive.into_inner().take(remaining + 1),
        &mut io::sink(),
    )? > remaining
    {
        return Err(limit());
    }
    for (dest, resolved) in links {
        // Flatten only regular internal targets. The staged runtime is later
        // published by the ordinary-file transaction path.
        let source = checked_join(target, &resolved)?;
        let file = open_regular_path(&source)?;
        disk_preflight(target, file.metadata()?.len())?;
        atomic_write_with(&dest, |out| io::copy(&mut &file, out).map(|_| ()))?;
        #[cfg(unix)]
        std::fs::set_permissions(dest, file.metadata()?.permissions())?;
    }
    Ok(())
}

fn resolve_link(path: &str, target: &str) -> AppResult<String> {
    let mut parts: Vec<_> = path.split('/').collect();
    parts.pop();
    let root_depth = 1;
    for part in target.split('/') {
        match part {
            "." => {}
            ".." if parts.len() > root_depth => {
                parts.pop();
            }
            _ => {
                validate_relative_path(part)?;
                parts.push(part);
            }
        }
    }
    if parts.len() <= root_depth {
        return Err(AppError::new("INVALID_PATH", "JRE 链接越出提取目录"));
    }
    Ok(parts.join("/"))
}

// core::txn converts writer IO errors. Pre- and post-stream checks remain
// structured where possible.
fn unwrap_stream_error(error: AppError) -> AppError {
    if error.code == "INTERNAL" {
        bad_archive(error.message_zh)
    } else {
        error
    }
}

#[derive(Debug, Clone, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct PackFile {
    pub path: String,
    pub sha256: String,
    pub size_bytes: u64,
}

#[derive(Debug, Clone, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct PackManifest {
    pub schema_version: u32,
    pub kind: PackKind,
    pub platform: Platform,
    pub scope: Vec<String>,
    pub files: Vec<PackFile>,
    pub remove: Vec<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum PackKind {
    ServerPack,
    UpdatePack,
}

impl PackManifest {
    pub fn parse(bytes: &[u8], mode: ImportMode) -> AppResult<Self> {
        Self::from_reader(bytes, mode)
    }

    fn from_reader(reader: impl Read, mode: ImportMode) -> AppResult<Self> {
        let value: Self = serde_json::from_reader(reader).map_err(bad_archive)?;
        let expected = match mode {
            ImportMode::Setup => PackKind::ServerPack,
            ImportMode::Update => PackKind::UpdatePack,
        };
        if value.schema_version != 1
            || value.kind != expected
            || value.platform != Platform::default()
        {
            return Err(AppError::new(
                "PACK_VERSION",
                "发行包格式、用途或游戏版本不匹配",
            ));
        }
        let mut scope = BTreeSet::new();
        for item in &value.scope {
            if (!MANAGED_ROOTS.contains(&item.as_str())
                && !(mode == ImportMode::Setup
                    && matches!(
                        item.as_str(),
                        "moonlight-global-datapacks" | "libraries" | INSTALLER
                    )))
                || !scope.insert(item.as_str())
            {
                return Err(AppError::new("INVALID_PATH", "发行包 scope 无效")
                    .with_paths(vec![item.clone()]));
            }
        }
        if scope.is_empty()
            || (mode == ImportMode::Setup
                && (!value.remove.is_empty()
                    || MANAGED_ROOTS.iter().any(|root| !scope.contains(root))))
        {
            return Err(bad_archive("发行包 scope 或 remove 无效"));
        }
        let mut index = PathIndex::default();
        for file in &value.files {
            let root = file
                .path
                .split_once('/')
                .map_or(file.path.as_str(), |(root, _)| root);
            if !scope.contains(root)
                || (root == INSTALLER && file.path != INSTALLER)
                || (!file.path.contains('/') && root != INSTALLER)
                || !valid_sha256(&file.sha256)
            {
                return Err(bad_archive(format!("无效的文件声明：{}", file.path)));
            }
            index.add(&file.path, Some(file.size_bytes))?;
        }
        for path in &value.remove {
            managed_path_key(path)?;
            if !scope.contains(path.split('/').next().unwrap_or_default()) {
                return Err(bad_archive("remove 超出 scope"));
            }
            index.add(path, Some(0))?;
        }
        Ok(value)
    }

    pub fn verify_file(entry: &PackFile, disk: &Path) -> AppResult<()> {
        if open_regular_path(disk)?.metadata()?.len() != entry.size_bytes
            || sha256_file(disk)? != entry.sha256
        {
            return Err(bad_archive("发行包文件校验失败").with_paths(vec![entry.path.clone()]));
        }
        Ok(())
    }
}
