use std::collections::BTreeMap;
use std::fs;
use std::io::{self, Read};
use std::path::{Path, PathBuf};

use serde_json::Value;

use crate::core::manifest::{BaselineManifest, MANAGED_ROOTS, valid_sha256};
use crate::core::paths::{
    check_no_links, checked_join, is_link_or_reparse, open_regular, open_regular_path,
};
use crate::core::txn::atomic_write_with;
use crate::core::{AppError, AppResult, FileHint, ImportMode, Platform, RootCandidate, RootLayout};

use super::filters::{JarMetadata, basename, hint_own, own_filename};
use super::zip::{
    Archive, INSTALLER, MAX_METADATA, PackManifest, PathIndex, bad_archive, copy_sized,
    disk_preflight, limit,
};

#[derive(Debug, Clone)]
pub enum ClientSource {
    LocalTree(PathBuf),
    LocalZip(PathBuf),
    UploadedZip(PathBuf),
    BrowserFiles(Vec<FileHint>),
}

pub(crate) enum Catalog {
    Tree {
        root: PathBuf,
        index: PathIndex,
    },
    Zip(Box<Archive>),
    Browser {
        hints: BTreeMap<String, FileHint>,
        index: PathIndex,
    },
}

#[derive(Debug, Clone)]
pub(crate) struct Candidate {
    pub root: RootCandidate,
    pub ancestors: Vec<String>,
    pub profiles: Vec<String>,
    pub pack: Option<PackManifest>,
}

pub(crate) fn join(root: &str, path: &str) -> String {
    if root.is_empty() {
        path.into()
    } else {
        format!("{root}/{path}")
    }
}

pub(crate) fn relative<'a>(root: &str, path: &'a str) -> Option<&'a str> {
    if root.is_empty() {
        Some(path)
    } else {
        path.strip_prefix(root)?.strip_prefix('/')
    }
}

pub(crate) fn is_mod(path: &str) -> bool {
    path.strip_prefix("mods/")
        .is_some_and(|name| !name.contains('/') && name.to_ascii_lowercase().ends_with(".jar"))
}

pub(crate) fn managed_file(path: &str) -> bool {
    path.split_once('/')
        .is_some_and(|(root, _)| MANAGED_ROOTS.contains(&root) && (root != "mods" || is_mod(path)))
}

pub(crate) fn setup_extra(path: &str) -> bool {
    path.starts_with("moonlight-global-datapacks/")
}

impl Catalog {
    pub fn read(source: &ClientSource) -> AppResult<Self> {
        match source {
            ClientSource::LocalTree(root) => {
                let mut index = PathIndex::default();
                scan_client(root, "", Walk::Root, &mut index)?;
                Ok(Self::Tree {
                    root: root.clone(),
                    index,
                })
            }
            ClientSource::LocalZip(path) | ClientSource::UploadedZip(path) => {
                Ok(Self::Zip(Box::new(Archive::open(path)?)))
            }
            ClientSource::BrowserFiles(files) => {
                let mut index = PathIndex::default();
                let mut hints = BTreeMap::new();
                for hint in files {
                    index.add(&hint.path, Some(hint.size_bytes))?;
                    if hint
                        .sha256
                        .as_deref()
                        .is_some_and(|hash| !valid_sha256(hash))
                    {
                        return Err(AppError::new("BAD_REQUEST", "浏览器文件 SHA-256 无效")
                            .with_paths(vec![hint.path.clone()]));
                    }
                    hints.insert(hint.path.clone(), hint.clone());
                }
                Ok(Self::Browser { hints, index })
            }
        }
    }

    pub fn index(&self) -> &PathIndex {
        match self {
            Self::Tree { index, .. } | Self::Browser { index, .. } => index,
            Self::Zip(archive) => &archive.index,
        }
    }

    pub fn hints(&self) -> Option<&BTreeMap<String, FileHint>> {
        match self {
            Self::Browser { hints, .. } => Some(hints),
            _ => None,
        }
    }

    pub fn read_small(&mut self, path: &str) -> AppResult<Vec<u8>> {
        match self {
            Self::Tree { root, .. } => {
                let file = open_regular(root, path)?;
                let mut bytes = Vec::new();
                file.take(MAX_METADATA + 1).read_to_end(&mut bytes)?;
                if bytes.len() as u64 > MAX_METADATA {
                    return Err(limit());
                }
                Ok(bytes)
            }
            Self::Zip(archive) => archive.read_small(path),
            Self::Browser { .. } => Err(AppError::new("STATE_CONFLICT", "文件尚未上传")),
        }
    }

    pub fn stage(&mut self, path: &str, dest: &Path) -> AppResult<()> {
        match self {
            Self::Tree { root, index } => {
                let size = *index
                    .files
                    .get(path)
                    .ok_or_else(|| bad_archive("输入缺少文件"))?;
                let file = open_regular(root, path)?;
                disk_preflight(dest, size)?;
                atomic_write_with(dest, |out| {
                    copy_sized(file, out, size).map_err(io::Error::other)
                })
            }
            Self::Zip(archive) => archive.extract(path, dest),
            Self::Browser { .. } => Err(AppError::new("STATE_CONFLICT", "文件尚未上传")),
        }
    }

    fn metadata(&mut self, path: &str, scratch: &Path) -> AppResult<JarMetadata> {
        if let Self::Tree { root, .. } = self {
            return JarMetadata::from_reader(open_regular(root, path)?);
        }
        let temp = tempfile::tempdir_in(scratch)?;
        let file = temp.path().join("candidate.jar");
        self.stage(path, &file)?;
        JarMetadata::read(&file)
    }
}

#[derive(Clone, Copy)]
enum Walk {
    Root,
    Versions,
    Instances,
    Instance,
    Managed,
    Mods,
    Profile,
}

fn scan_client(root: &Path, prefix: &str, walk: Walk, index: &mut PathIndex) -> AppResult<()> {
    let folder = if prefix.is_empty() {
        root.to_owned()
    } else {
        checked_join(root, prefix)?
    };
    check_no_links(&folder)?;
    for result in fs::read_dir(&folder)? {
        let entry = result?;
        let name = entry
            .file_name()
            .into_string()
            .map_err(|_| AppError::new("INVALID_PATH", "输入路径必须为 UTF-8"))?;
        let name_lower = name.to_ascii_lowercase();
        let path = join(prefix, &name);
        let kind = entry.file_type()?;
        let descend = match walk {
            Walk::Root => match name.as_str() {
                ".minecraft" | "minecraft" => Some(Walk::Root),
                "versions" => Some(Walk::Versions),
                "instances" => Some(Walk::Instances),
                "mods" => Some(Walk::Mods),
                "config" | "defaultconfigs" | "tacz" | "moonlight-global-datapacks" => {
                    Some(Walk::Managed)
                }
                // Library matching uses the pinned coordinates directly.
                _ => None,
            },
            Walk::Versions => Some(Walk::Root),
            Walk::Instances => Some(Walk::Instance),
            Walk::Instance if matches!(name.as_str(), "minecraft" | ".minecraft") => {
                Some(Walk::Root)
            }
            Walk::Managed => Some(Walk::Managed),
            _ => None,
        };
        let retain_file = match walk {
            Walk::Root | Walk::Instance | Walk::Profile => {
                name_lower.ends_with(".json") || name == INSTALLER
            }
            Walk::Mods => name_lower.ends_with(".jar"),
            Walk::Managed => true,
            _ => false,
        };
        if (!retain_file && descend.is_none()) || (kind.is_dir() && descend.is_none()) {
            continue;
        }
        let metadata = fs::symlink_metadata(entry.path())?;
        if is_link_or_reparse(&metadata) || (!metadata.is_file() && !metadata.is_dir()) {
            return Err(
                AppError::new("INVALID_PATH", "输入包含链接或特殊文件").with_paths(vec![path])
            );
        }
        if metadata.is_dir() {
            index.add(&path, None)?;
            // Only declared layout levels can lead to candidate roots. Below
            // an instance already selected by its parent, versions hold markers.
            let descend = if matches!(walk, Walk::Versions) && prefix.matches('/').count() > 1 {
                Walk::Profile
            } else {
                descend.expect("directory selected above")
            };
            scan_client(root, &path, descend, index)?;
        } else if retain_file {
            index.add(&path, Some(metadata.len()))?;
        }
    }
    Ok(())
}

fn direct_dirs(index: &PathIndex, root: &str) -> Vec<String> {
    index
        .dirs
        .iter()
        .filter(|path| relative(root, path).is_some_and(|rel| !rel.contains('/')))
        .cloned()
        .collect()
}

fn admitted_roots(catalog: &Catalog) -> Vec<String> {
    let index = catalog.index();
    let mut bases = vec![String::new()];
    if matches!(catalog, Catalog::Zip(_) | Catalog::Browser { .. })
        && index.files.keys().all(|path| path.contains('/'))
    {
        let mut wrappers = direct_dirs(index, "");
        if matches!(catalog, Catalog::Browser { .. }) {
            wrappers.retain(|path| path != "libraries");
        }
        if wrappers.len() == 1
            && !matches!(
                wrappers[0].as_str(),
                "mods"
                    | "config"
                    | "defaultconfigs"
                    | "tacz"
                    | "libraries"
                    | "versions"
                    | "instances"
                    | "minecraft"
                    | ".minecraft"
            )
        {
            bases.extend(wrappers);
        }
    }
    bases
}

fn root_layout(root: &str) -> RootLayout {
    match basename(root) {
        ".minecraft" => RootLayout::DotMinecraft,
        "minecraft" => RootLayout::Minecraft,
        _ if root
            .rsplit_once('/')
            .is_some_and(|(prefix, _)| basename(prefix) == "versions") =>
        {
            RootLayout::Versions
        }
        _ => RootLayout::Flat,
    }
}

fn selected_layout(catalog: &Catalog, relative: &str) -> RootLayout {
    if let Catalog::Tree { root, .. } = catalog
        && relative.is_empty()
        && let Some(name) = root.file_name().and_then(|name| name.to_str())
    {
        if root
            .parent()
            .and_then(Path::file_name)
            .is_some_and(|name| name == "versions")
        {
            return RootLayout::Versions;
        }
        return root_layout(name);
    }
    root_layout(relative)
}

fn direct_prism_profile(catalog: &Catalog, relative: &str) -> AppResult<()> {
    let Catalog::Tree { root, .. } = catalog else {
        return Ok(());
    };
    if !relative.is_empty()
        || !matches!(
            selected_layout(catalog, relative),
            RootLayout::Minecraft | RootLayout::DotMinecraft
        )
    {
        return Ok(());
    }
    let Some(instance) = root.parent().filter(|parent| {
        parent
            .parent()
            .and_then(Path::file_name)
            .is_some_and(|name| name == "instances")
    }) else {
        return Ok(());
    };
    let profile = instance.join("mmc-pack.json");
    check_no_links(&profile)?;
    if profile.try_exists()? {
        let mut bytes = Vec::new();
        open_regular_path(&profile)?
            .take(MAX_METADATA + 1)
            .read_to_end(&mut bytes)?;
        if bytes.len() as u64 > MAX_METADATA {
            return Err(limit());
        }
        verify_profile(&bytes, "mmc-pack.json")?;
    }
    Ok(())
}

fn locations(base: &str, index: &PathIndex) -> BTreeMap<String, Vec<String>> {
    let dot = join(base, ".minecraft");
    let mut roots = BTreeMap::from([
        (base.into(), vec![base.into()]),
        (dot.clone(), vec![dot.clone(), base.into()]),
        (
            join(base, "minecraft"),
            vec![join(base, "minecraft"), base.into()],
        ),
    ]);
    for game in [base, dot.as_str()] {
        for version in direct_dirs(index, &join(game, "versions")) {
            let mut ancestry = vec![version.clone(), game.to_owned()];
            if game != base {
                ancestry.push(base.into());
            }
            roots.insert(version, ancestry);
        }
    }
    for instance in direct_dirs(index, &join(base, "instances")) {
        for folder in ["minecraft", ".minecraft"] {
            let root = join(&instance, folder);
            roots.insert(root.clone(), vec![root, instance.clone(), base.into()]);
        }
    }
    roots
}

pub(crate) fn profiles(index: &PathIndex, root: &str, ancestors: &[String]) -> Vec<String> {
    let root_name = basename(root);
    index
        .files
        .keys()
        .filter(|path| {
            if ancestors
                .iter()
                .any(|ancestor| *path == &join(ancestor, "mmc-pack.json"))
            {
                return true;
            }
            let Some(relative) = relative(root, path) else {
                return false;
            };
            let Some(stem) = relative.strip_suffix(".json") else {
                return false;
            };
            if stem.starts_with("versions/") {
                let parts: Vec<_> = stem.split('/').collect();
                return parts.len() == 3 && parts[1] == parts[2];
            }
            !stem.contains('/') && (stem == root_name || root_layout(root) != RootLayout::Versions)
        })
        .cloned()
        .collect()
}

fn version_error(path: &str) -> AppError {
    AppError::new(
        "PACK_VERSION",
        "客户端标记的 Minecraft 或 NeoForge 版本不匹配",
    )
    .with_paths(vec![path.into()])
}

pub(crate) fn verify_profile(bytes: &[u8], path: &str) -> AppResult<()> {
    let Ok(json) = serde_json::from_slice::<Value>(bytes) else {
        // Launcher profiles can include plain FML argument hints.
        return verify_fml_text(&String::from_utf8_lossy(bytes), path);
    };
    let platform = Platform::default();
    let valid = |key: &str, wanted: &str| {
        json.get(key)
            .and_then(Value::as_str)
            .is_none_or(|value| value == wanted)
    };
    let mut matches = valid("minecraft", &platform.minecraft)
        && valid("neoforge", &platform.neoforge)
        && valid("inheritsFrom", &platform.minecraft);
    if let Some(id) = json["id"].as_str()
        && id.starts_with("1.")
        && id.bytes().all(|byte| byte.is_ascii_digit() || byte == b'.')
    {
        matches &= id == platform.minecraft;
    }
    for library in json["libraries"].as_array().into_iter().flatten() {
        if let Some(version) = library["name"]
            .as_str()
            .and_then(|name| name.strip_prefix("net.neoforged:neoforge:"))
        {
            matches &= version.split(':').next() == Some(&platform.neoforge);
        }
    }
    if let Some(components) = json["components"].as_array() {
        for component in components {
            let pinned = match component["uid"].as_str() {
                Some("net.minecraft") => &platform.minecraft,
                Some("net.neoforged") => &platform.neoforge,
                _ => continue,
            };
            matches &= component["version"].as_str() == Some(pinned.as_str());
        }
    }
    let tokens = json["arguments"]["game"]
        .as_array()
        .into_iter()
        .flatten()
        .filter_map(Value::as_str)
        .collect::<Vec<_>>();
    verify_tokens(&tokens, path)?;
    verify_fml_text(
        json["minecraftArguments"].as_str().unwrap_or_default(),
        path,
    )?;
    if matches {
        Ok(())
    } else {
        Err(version_error(path))
    }
}

fn verify_fml_text(text: &str, path: &str) -> AppResult<()> {
    let tokens: Vec<_> = text
        .split_ascii_whitespace()
        .map(|token| token.trim_matches(['"', '\'', ',']))
        .collect();
    verify_tokens(&tokens, path)
}

fn verify_tokens(tokens: &[&str], path: &str) -> AppResult<()> {
    let platform = Platform::default();
    for (index, token) in tokens.iter().enumerate() {
        let pinned = match *token {
            "--fml.mcVersion" => &platform.minecraft,
            "--fml.neoForgeVersion" => &platform.neoforge,
            _ => continue,
        };
        if tokens.get(index + 1) != Some(&pinned.as_str()) {
            return Err(version_error(path));
        }
    }
    Ok(())
}

pub(crate) fn discover(
    catalog: &mut Catalog,
    baseline: &BaselineManifest,
    mode: ImportMode,
    scratch: &Path,
    selected: Option<&str>,
) -> AppResult<Vec<Candidate>> {
    let bases = admitted_roots(catalog);
    let mut roots = BTreeMap::new();
    let mut bad_versions = Vec::new();
    for base in &bases {
        let pack_path = join(base, "ttw-pack.json");
        if let Catalog::Zip(archive) = catalog
            && archive.index.files.contains_key(&pack_path)
        {
            let pack = archive.read_pack(&pack_path, mode)?;
            for file in &pack.files {
                if catalog.index().files.get(&join(base, &file.path)) != Some(&file.size_bytes) {
                    return Err(bad_archive("发行包声明文件缺失或大小不符")
                        .with_paths(vec![file.path.clone()]));
                }
            }
            return Ok(vec![Candidate {
                root: root_view(base, RootLayout::ServerPack),
                ancestors: vec![base.clone()],
                profiles: Vec::new(),
                pack: Some(pack),
            }]);
        }
        for (root, ancestors) in locations(base, catalog.index()) {
            let mut jars: Vec<_> = catalog
                .index()
                .files
                .keys()
                .filter(|path| relative(&root, path).is_some_and(is_mod))
                .cloned()
                .collect();
            if jars.is_empty() {
                continue;
            }
            jars.sort_by_key(|path| !own_filename(baseline, path));
            let profiles = profiles(catalog.index(), &root, &ancestors);
            let own = if let Some(hints) = catalog.hints() {
                jars.iter().any(|path| hint_own(baseline, &hints[path]))
            } else {
                let mut own = false;
                for path in &jars {
                    let meta = match catalog.metadata(path, scratch) {
                        Ok(meta) => meta,
                        Err(error) if error.code == "JAR_METADATA" => continue,
                        Err(error) => return Err(error),
                    };
                    if !meta.client_only
                        && baseline
                            .own_dimblend_mods
                            .iter()
                            .any(|entry| meta.top_level_ids.contains(&entry.mod_id))
                    {
                        own = true;
                        break;
                    }
                }
                own
            };
            if !own {
                continue;
            }
            let mut checked = if let Some(hints) = catalog.hints() {
                profiles
                    .iter()
                    .find(|path| {
                        hints[*path].profile_hint.as_ref().is_some_and(|hint| {
                            let pinned = Platform::default();
                            (!hint.minecraft.is_empty() && hint.minecraft != pinned.minecraft)
                                || (!hint.neoforge.is_empty() && hint.neoforge != pinned.neoforge)
                        })
                    })
                    .map_or(Ok(()), |path| Err(version_error(path)))
            } else {
                profiles.iter().try_for_each(|path| {
                    if catalog.index().files[path] > MAX_METADATA {
                        return Ok(());
                    }
                    verify_profile(&catalog.read_small(path)?, path)
                })
            };
            if checked.is_ok() {
                checked = direct_prism_profile(catalog, &root);
            }
            let view = root_view(&root, selected_layout(catalog, &root));
            if let Err(error) = checked {
                if error.code != "PACK_VERSION" || selected == Some(&view.id) {
                    return Err(error);
                }
                bad_versions.push(error);
                continue;
            }
            roots.insert(
                root.clone(),
                Candidate {
                    root: view,
                    ancestors,
                    profiles,
                    pack: None,
                },
            );
        }
    }
    if roots.is_empty() {
        return Err(bad_versions
            .into_iter()
            .next()
            .unwrap_or_else(|| AppError::new("PACK_VERSION", "未找到含 DimBlend 模组的游戏目录")));
    }
    let mut roots: Vec<_> = roots.into_values().collect();
    roots.sort_by(|left, right| left.root.id.cmp(&right.root.id));
    Ok(roots)
}

fn root_view(root: &str, layout: RootLayout) -> RootCandidate {
    let id = if root.is_empty() { "." } else { root };
    RootCandidate {
        id: id.into(),
        label: id.into(),
        layout,
    }
}

pub fn discover_roots(
    source: &ClientSource,
    baseline: &BaselineManifest,
    mode: ImportMode,
    scratch: &Path,
) -> AppResult<Vec<RootCandidate>> {
    let mut catalog = Catalog::read(source)?;
    Ok(discover(&mut catalog, baseline, mode, scratch, None)?
        .into_iter()
        .map(|entry| entry.root)
        .collect())
}

impl Candidate {
    pub fn prefix(&self) -> &str {
        if self.root.id == "." {
            ""
        } else {
            &self.root.id
        }
    }

    pub fn artifact_paths(&self, relative: &str) -> Vec<String> {
        let mut candidates = Vec::new();
        for prefix in &self.ancestors {
            candidates.push(join(prefix, relative));
            if relative == INSTALLER {
                candidates.push(join(
                    prefix,
                    &format!("libraries/net/neoforged/neoforge/21.1.249/{INSTALLER}"),
                ));
            }
        }
        if self.pack.is_none()
            && relative.starts_with("libraries/")
            && !candidates.iter().any(|path| path == relative)
        {
            candidates.push(relative.into());
        }
        candidates
    }
}

// A directory selected directly as a version or Prism instance still has an
// owning game root on disk. Do not probe unrelated parent directories.
pub(crate) fn local_artifacts(
    selected: &Path,
    candidate: &Candidate,
    relative: &str,
) -> Vec<PathBuf> {
    let mut result: Vec<_> = candidate
        .artifact_paths(relative)
        .into_iter()
        .map(|path| selected.join(path))
        .collect();
    let selected_root = selected.join(candidate.prefix());
    let parent = selected_root.parent();
    let owner = parent
        .filter(|path| path.file_name().is_some_and(|name| name == "versions"))
        .and_then(Path::parent);
    let prism = parent
        .and_then(Path::parent)
        .filter(|path| path.file_name().is_some_and(|name| name == "instances"))
        .and_then(Path::parent);
    let shell = parent.filter(|_| {
        selected_root
            .file_name()
            .is_some_and(|name| name == ".minecraft")
    });
    for root in [owner, prism, shell].into_iter().flatten() {
        result.push(root.join(relative));
        if relative == INSTALLER {
            result.push(
                root.join("libraries/net/neoforged/neoforge/21.1.249")
                    .join(INSTALLER),
            );
        }
    }
    result
}
