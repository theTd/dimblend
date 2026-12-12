use std::collections::{BTreeMap, BTreeSet};
use std::fs;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, MutexGuard};
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use base64::Engine;
use futures_util::{Stream, StreamExt};
use sha2::{Digest, Sha256};
use subtle::ConstantTimeEq;
use tokio::io::AsyncWriteExt;
use uuid::Uuid;

use crate::core::config::LauncherConfig;
use crate::core::manifest::{
    BaselineManifest, MANAGED_ROOTS, ManagedFile, ManagedManifest, three_way_diff,
};
use crate::core::paths::{
    DataPaths, check_no_links, checked_join, conflict_key, create_private_dirs, normalize_absolute,
    open_regular_path, strip_verbatim_prefix,
};
use crate::core::txn::{FileChange, FileReplacement, PreparedTransaction, sha256_file};
use crate::core::{
    AppError, AppResult, DiffAction, DiffRow, Guardrails, ImportMode, ImportPlan, ImportSource,
    ImportStatus, LogStream, OperationResult, OperationStage, PlanPatchRequest, PlanRequest,
    Properties, RequiredFile, ServerPhase, Settings, UploadedFile,
};

use super::client::{self, Candidate, Catalog, ClientSource, is_mod, join, managed_file, relative};
use super::download::{self, RuntimeMetrics};
use super::filters::{
    JarMetadata, check_dependency_closure, classify, preflight_needed, resolve_duplicates, warning,
};
use super::jvm_args;
use super::neoforge::{self, RuntimeInstall};
use super::update;
use super::zip::{INSTALLER, MAX_ARCHIVE, MAX_METADATA, PackManifest, disk_preflight, limit};

const SLIDING_TTL: Duration = Duration::from_secs(30 * 60);
const MAX_TTL: Duration = Duration::from_secs(4 * 3600);
const CLAIM_TTL: Duration = Duration::from_secs(15 * 60);
const UPLOAD_IDLE: Duration = Duration::from_secs(60);
const MAX_UPLOADS: usize = 4;

type PlanHandle = Arc<Mutex<Entry>>;
type Operations = Arc<tokio::sync::Mutex<()>>;

/// Share operation_lock with the supervisor so a stopped-state check and
/// commit cannot race a JVM start or another writer.
pub struct ImportManager {
    paths: DataPaths,
    java_probes: super::java::ProbeHistory,
    baseline: BaselineManifest,
    plans: Mutex<BTreeMap<Uuid, PlanHandle>>,
    operation_lock: Operations,
    reserved_bytes: Arc<Mutex<u64>>,
}

#[derive(Clone)]
enum Input {
    Local(ClientSource),
    Browser(Vec<crate::core::FileHint>),
    Archive { name: String, size: u64 },
}

#[derive(Clone)]
enum Purpose {
    Payload(String),
    Artifact(String),
    Profile,
    Archive,
}

#[derive(Clone)]
struct Upload {
    view: RequiredFile,
    purpose: Purpose,
    path: PathBuf,
}

#[derive(Default, Clone)]
struct Material {
    payload: BTreeMap<String, PathBuf>,
    artifacts: BTreeMap<String, Vec<PathBuf>>,
    profiles: BTreeMap<String, PathBuf>,
    preflight_skips: BTreeMap<String, Vec<String>>,
    complete_roots: Vec<&'static str>,
    pack: Option<PackManifest>,
    artifact_reused_bytes: u64,
    artifact_download_bytes: Option<u64>,
    browser_cached_bytes: u64,
}

#[derive(Default)]
struct Assessment {
    upserts: BTreeMap<String, (ManagedFile, PathBuf)>,
    extras: BTreeMap<String, (ManagedFile, PathBuf)>,
    diff: Vec<DiffRow>,
}

struct Entry {
    view: ImportPlan,
    owner: Option<String>,
    claim: Option<([u8; 32], Instant)>,
    created: Instant,
    expires: Instant,
    staging: PathBuf,
    input: Input,
    root: Option<String>,
    choices: Vec<String>,
    uploads: BTreeMap<String, Upload>,
    upload_ids: BTreeMap<String, String>,
    active_uploads: BTreeSet<String>,
    material: Material,
    base: ManagedManifest,
    error: Option<AppError>,
    prepared: Option<(PathBuf, RuntimeInstall, RuntimeMetrics)>,
}

impl Drop for Entry {
    fn drop(&mut self) {
        // staging is an internally generated UUID directory, never an input path.
        let _ = fs::remove_dir_all(&self.staging);
    }
}

pub struct UploadReceipt {
    pub file: UploadedFile,
    pub repeated: bool,
}

impl ImportManager {
    pub fn new(paths: DataPaths) -> AppResult<Self> {
        Self::with_operation_lock(paths, Arc::new(tokio::sync::Mutex::new(())))
    }

    pub fn with_operation_lock(paths: DataPaths, operation_lock: Operations) -> AppResult<Self> {
        paths.create_layout()?;
        Ok(Self {
            paths,
            java_probes: super::java::ProbeHistory::default(),
            baseline: BaselineManifest::embedded()?,
            plans: Mutex::default(),
            operation_lock,
            reserved_bytes: Arc::default(),
        })
    }

    pub(crate) fn with_java_probes(mut self, probes: super::java::ProbeHistory) -> Self {
        self.java_probes = probes;
        self
    }

    pub fn operation_lock(&self) -> Operations {
        self.operation_lock.clone()
    }

    pub fn create_plan(&self, owner: &str, request: PlanRequest) -> AppResult<ImportPlan> {
        self.create(Some(owner.into()), request)
            .map(|(plan, _)| plan)
    }

    pub fn plan(&self, owner: &str, request: PlanRequest) -> AppResult<ImportPlan> {
        self.create_plan(owner, request)
    }

    pub fn create_unclaimed(&self, request: PlanRequest) -> AppResult<(ImportPlan, String)> {
        if !matches!(request.source, ImportSource::LocalPath { .. }) {
            return Err(AppError::new(
                "LOCAL_ONLY",
                "仅宿主本地输入可创建待认领计划",
            ));
        }
        self.create(None, request)
            .map(|(plan, token)| (plan, token.expect("unclaimed token")))
    }

    fn create(
        &self,
        owner: Option<String>,
        request: PlanRequest,
    ) -> AppResult<(ImportPlan, Option<String>)> {
        self.expire();
        let input = match request.source {
            ImportSource::LocalPath { path } => {
                let path = normalize_absolute(Path::new(&path))?;
                self.paths.ensure_import_disjoint(&path)?;
                check_no_links(&path)?;
                if path.is_dir() {
                    Input::Local(ClientSource::LocalTree(path))
                } else {
                    open_regular_path(&path)?;
                    Input::Local(ClientSource::LocalZip(path))
                }
            }
            ImportSource::UploadZip { name, size_bytes } => {
                if size_bytes > MAX_ARCHIVE {
                    return Err(limit());
                }
                crate::core::paths::validate_relative_path(&name)?;
                if name.contains('/') || !name.to_ascii_lowercase().ends_with(".zip") {
                    return Err(AppError::new("BAD_REQUEST", "上传归档须为 ZIP 文件"));
                }
                disk_preflight(&self.paths.imports, size_bytes)?;
                Input::Archive {
                    name,
                    size: size_bytes,
                }
            }
            ImportSource::BrowserTree { files } => Input::Browser(files),
        };
        let base = ManagedManifest::load(&self.paths.manifest)?;
        let id = Uuid::new_v4();
        let staging = self.paths.imports.join(id.to_string());
        create_private_dirs(&staging)?;
        let now = Instant::now();
        let raw_claim: Option<[u8; 32]> = owner.is_none().then(rand::random);
        let token =
            raw_claim.map(|raw| base64::engine::general_purpose::URL_SAFE_NO_PAD.encode(raw));
        let mut entry = Entry {
            view: ImportPlan {
                id,
                mode: request.mode,
                status: ImportStatus::Scanning,
                version: 1,
                base_revision: base.revision,
                roots: Vec::new(),
                selected_root: None,
                required: Vec::new(),
                duplicates: Vec::new(),
                diff: Vec::new(),
                warnings: Vec::new(),
                estimates: Default::default(),
                expires_at: String::new(),
            },
            owner,
            claim: raw_claim.map(|raw| (raw, now + CLAIM_TTL)),
            created: now,
            expires: now,
            staging,
            input,
            root: request.root,
            choices: Vec::new(),
            uploads: BTreeMap::new(),
            upload_ids: BTreeMap::new(),
            active_uploads: BTreeSet::new(),
            material: Material::default(),
            base,
            error: None,
            prepared: None,
        };
        entry.touch();
        self.configure(&mut entry)?;
        let view = entry.view.clone();
        lock(&self.plans).insert(id, Arc::new(Mutex::new(entry)));
        Ok((view, token))
    }

    pub fn get(&self, owner: &str, id: Uuid) -> AppResult<ImportPlan> {
        let handle = self.handle(id)?;
        let mut entry = owned(&handle, owner)?;
        entry.touch();
        Ok(entry.view.clone())
    }

    pub fn plan_error(&self, owner: &str, id: Uuid) -> AppResult<Option<AppError>> {
        let handle = self.handle(id)?;
        let error = owned(&handle, owner)?.error.clone();
        Ok(error)
    }

    pub fn runtime_ready(&self, owner: &str, id: Uuid) -> AppResult<bool> {
        let handle = self.handle(id)?;
        let ready = owned(&handle, owner)?.prepared.is_some();
        Ok(ready)
    }

    pub fn claim(&self, owner: &str, id: Uuid, token: &str) -> AppResult<ImportPlan> {
        let handle = self.handle(id)?;
        let mut entry = lock(&handle);
        let Some((secret, expires)) = entry.claim else {
            return Err(not_found());
        };
        let raw = base64::engine::general_purpose::URL_SAFE_NO_PAD
            .decode(token)
            .map_err(|_| not_found())?;
        if entry.owner.is_some()
            || entry.expired()
            || Instant::now() >= expires
            || secret.as_slice().ct_eq(&raw).unwrap_u8() != 1
        {
            return Err(not_found());
        }
        entry.owner = Some(owner.into());
        entry.claim = None;
        entry.touch();
        Ok(entry.view.clone())
    }

    pub fn cancel(&self, owner: &str, id: Uuid) -> AppResult<()> {
        let handle = self.handle(id)?;
        let mut entry = owned(&handle, owner)?;
        if entry.view.status == ImportStatus::Applying {
            return Err(busy());
        }
        entry.view.status = ImportStatus::Cancelled;
        drop(entry);
        lock(&self.plans).remove(&id);
        Ok(())
    }

    pub fn patch(&self, owner: &str, id: Uuid, patch: PlanPatchRequest) -> AppResult<ImportPlan> {
        let handle = self.handle(id)?;
        let mut entry = owned(&handle, owner)?;
        entry.check_version(patch.version)?;
        if !entry.active_uploads.is_empty() {
            return Err(busy());
        }
        match entry.view.status {
            ImportStatus::SelectRoot => {
                let root = patch
                    .root
                    .ok_or_else(|| AppError::new("BAD_REQUEST", "请选择一个游戏目录"))?;
                if !entry
                    .view
                    .roots
                    .iter()
                    .any(|candidate| candidate.id == root)
                {
                    return Err(AppError::new("BAD_REQUEST", "选择的游戏目录不在当前候选内"));
                }
                entry.root = Some(root);
                entry.choices.clear();
                entry.view.version += 1;
                self.configure(&mut entry)?;
            }
            ImportStatus::Blocked if !entry.view.duplicates.is_empty() => {
                let choices = patch
                    .duplicate_choices
                    .ok_or_else(|| AppError::new("BAD_REQUEST", "请选择要保留的 JAR"))?;
                if choices.is_empty()
                    || choices.iter().any(|path| {
                        !entry
                            .view
                            .duplicates
                            .iter()
                            .any(|group| group.choices.contains(path))
                    })
                {
                    return Err(AppError::new("BAD_REQUEST", "重复项选择不在当前候选内"));
                }
                entry.choices = choices;
                entry.view.version += 1;
                self.assess_entry(&mut entry);
            }
            _ => return Err(busy()),
        }
        entry.touch();
        Ok(entry.view.clone())
    }

    pub fn inspect(&self, owner: &str, id: Uuid, version: u64) -> AppResult<ImportPlan> {
        let handle = self.handle(id)?;
        let mut entry = owned(&handle, owner)?;
        entry.check_version(version)?;
        if entry.view.status != ImportStatus::AwaitUpload
            || !entry.active_uploads.is_empty()
            || entry.uploads.values().any(|upload| !upload.view.received)
        {
            return Err(busy());
        }
        entry.view.version += 1;
        entry.touch();
        if entry
            .uploads
            .values()
            .any(|upload| matches!(upload.purpose, Purpose::Archive))
        {
            if let Err(error) = self.configure(&mut entry) {
                entry.block(error);
            }
        } else {
            self.assess_entry(&mut entry);
        }
        Ok(entry.view.clone())
    }

    pub async fn put_file<B, E>(
        &self,
        owner: &str,
        id: Uuid,
        file_id: &str,
        length: Option<u64>,
        body: impl Stream<Item = Result<B, E>>,
    ) -> AppResult<UploadReceipt>
    where
        B: AsRef<[u8]>,
        E: std::fmt::Display,
    {
        let handle = self.handle(id)?;
        let (upload, mut lease) = {
            let mut entry = owned(&handle, owner)?;
            if entry.view.status != ImportStatus::AwaitUpload {
                return Err(busy());
            }
            let upload = entry.uploads.get(file_id).cloned().ok_or_else(not_found)?;
            if entry.active_uploads.contains(file_id) || entry.active_uploads.len() >= MAX_UPLOADS {
                let mut error = AppError::new("RATE_LIMITED", "当前计划的上传流已达上限");
                error.details.retry_after_s = Some(1);
                return Err(error);
            }
            if length.is_some() && length != upload.view.size_bytes {
                return Err(AppError::new("BAD_REQUEST", "上传长度不符合计划"));
            }
            let expected = upload.view.size_bytes.expect("uploads have sizes");
            {
                let mut reserved = lock(&self.reserved_bytes);
                let total = reserved.checked_add(expected).ok_or_else(limit)?;
                disk_preflight(&entry.staging, total)?;
                *reserved = total;
            }
            entry.active_uploads.insert(file_id.into());
            entry.touch();
            (
                upload,
                UploadLease {
                    handle: handle.clone(),
                    id: file_id.into(),
                    reserved: self.reserved_bytes.clone(),
                    expected,
                },
            )
        };
        let parent = upload.path.parent().expect("upload private parent");
        create_private_dirs(parent)?;
        let temporary = tempfile::Builder::new()
            .prefix(".ttw-")
            .suffix(".part")
            .tempfile_in(parent)?;
        let (file, temporary_path) = temporary.into_parts();
        let mut out = tokio::fs::File::from_std(file);
        let mut body = std::pin::pin!(body);
        let mut size = 0_u64;
        let mut digest = Sha256::new();
        let mut refresh = Instant::now() + Duration::from_secs(15);
        while let Some(next) = tokio::time::timeout(UPLOAD_IDLE, body.next())
            .await
            .map_err(|_| AppError::new("STATE_CONFLICT", "上传空闲超过 60 秒"))?
        {
            let chunk = next.map_err(|_| AppError::new("BAD_REQUEST", "上传流中断"))?;
            let chunk = chunk.as_ref();
            size = size.checked_add(chunk.len() as u64).ok_or_else(limit)?;
            if size > lease.expected {
                return Err(limit());
            }
            if Instant::now() >= refresh {
                owned(&handle, owner)?.touch();
                refresh = Instant::now() + Duration::from_secs(15);
            }
            out.write_all(chunk).await?;
            digest.update(chunk);
        }
        let hash = format!("{:x}", digest.finalize());
        if size != lease.expected
            || upload
                .view
                .sha256
                .as_ref()
                .is_some_and(|expected| *expected != hash)
        {
            return Err(AppError::new(
                "BAD_REQUEST",
                "上传文件长度或 SHA-256 不符合计划",
            ));
        }
        out.sync_all().await?;
        drop(out);
        let mut entry = owned(&handle, owner)?;
        if entry.view.status != ImportStatus::AwaitUpload {
            return Err(busy());
        }
        let repeated = upload.view.received;
        if repeated {
            if sha256_file(&upload.path)? != hash {
                return Err(AppError::new("FILE_CONFLICT", "该文件已上传其他内容"));
            }
        } else {
            check_no_links(&upload.path)?;
            temporary_path
                .persist(&upload.path)
                .map_err(|error| AppError::from(error.error))?;
        }
        let saved = entry.uploads.get_mut(file_id).ok_or_else(not_found)?;
        saved.view.received = true;
        saved.view.sha256 = Some(hash.clone());
        let saved = saved.view.clone();
        let index = entry
            .view
            .required
            .binary_search_by(|file| file.path.cmp(&saved.path))
            .expect("required is refreshed after plan configuration");
        entry.view.required[index] = saved;
        if !repeated && let Some(bytes) = &mut entry.view.estimates.upload_bytes {
            *bytes -= size;
        }
        entry.touch();
        drop(entry);
        lease.release();
        Ok(UploadReceipt {
            file: UploadedFile {
                id: file_id.into(),
                size_bytes: size,
                sha256: hash,
            },
            repeated,
        })
    }

    pub async fn prepare_runtime(
        &self,
        owner: &str,
        id: Uuid,
        version: u64,
        eula_accepted: bool,
        mut progress: impl FnMut(OperationStage, u64, Option<u64>) + Send,
        mut logs: impl FnMut(LogStream, &str) + Send,
    ) -> AppResult<RuntimeMetrics> {
        require_eula(eula_accepted)?;
        let _operation = self.operation_lock.try_lock().map_err(|_| busy())?;
        ensure_unconfigured(&self.paths)?;
        setup_preflight(&self.paths, crate::core::config::HEAP_MIN_MIB)?;
        let job = self.begin(owner, id, version, ImportMode::Setup)?;
        let prepared = self.prepare(&job.handle, &mut progress, &mut logs).await?;
        Ok(prepared.2)
    }

    pub async fn apply_setup(
        &self,
        owner: &str,
        id: Uuid,
        version: u64,
        eula_accepted: bool,
        settings: Settings,
        mut progress: impl FnMut(OperationStage, u64, Option<u64>) + Send,
        mut logs: impl FnMut(LogStream, &str) + Send,
    ) -> AppResult<OperationResult> {
        require_eula(eula_accepted)?;
        settings.game.validate()?;
        let _operation = self.operation_lock.try_lock().map_err(|_| busy())?;
        ensure_unconfigured(&self.paths)?;
        setup_preflight(&self.paths, settings.ram_mib)?;
        let mut job = self.begin(owner, id, version, ImportMode::Setup)?;
        self.confirm(&job.handle)?;
        let (java, runtime, metrics) = self.prepare(&job.handle, &mut progress, &mut logs).await?;
        let assessed = self.confirm(&job.handle)?;
        runtime.verify()?;
        let entry = lock(&job.handle);
        let managed_diff: Vec<_> = assessed
            .diff
            .iter()
            .filter(|row| managed_file(&row.path))
            .cloned()
            .collect();
        let (mut changes, next) =
            update::update_changes(&self.paths, &entry.base, &managed_diff, &assessed.upserts)?;
        let config_hash = self
            .paths
            .config
            .try_exists()?
            .then(|| sha256_file(&self.paths.config))
            .transpose()?;
        let mut config = LauncherConfig::load(&self.paths.config)?;
        config.setup_complete = true;
        config.revision += 1;
        // Persist the executable the probe actually resolved so later starts skip
        // discovery, using the DOS spelling the panel shows and returns.
        config.server.java_path = Some(strip_verbatim_prefix(&java));
        config.server.ram_mib = settings.ram_mib;
        config.server.auto_restart = settings.auto_restart;
        let mut props = Properties::default();
        props.set_game_settings(&settings.game)?;
        props.set("server-ip", "");
        Guardrails::enforce(&mut props);
        for (_, (file, path)) in assessed.extras {
            changes.push(staged_change(
                format!("server/{}", file.path),
                path,
                file.sha256,
                None,
            ));
        }
        for (path, file) in runtime.files {
            let disk = checked_join(&self.paths.root, &path)?;
            let hash = runtime.hashes[&path].clone();
            let old = disk.try_exists()?.then(|| sha256_file(&disk)).transpose()?;
            if old.as_ref() != Some(&hash) {
                // Only the launcher installer cache and fixed runtime receipt
                // may be replaced here. Other occupants are a setup collision.
                if old.is_some() && !path.starts_with("runtime/") {
                    return Err(AppError::new("FILE_CONFLICT", "首装运行时目标已存在")
                        .with_paths(vec![path]));
                }
                changes.push(staged_change(path, file, hash, old));
            }
        }
        let production = jvm_args::production_runtime(&runtime.server)?;
        let args_dir = entry.staging.join("launch-args");
        jvm_args::write_argfile(&args_dir, &production, settings.ram_mib)?;
        for name in ["server.args", "legacy-classpath.txt"] {
            let path = args_dir.join(name);
            changes.push(staged_change(
                format!("server/{name}"),
                path.clone(),
                sha256_file(&path)?,
                None,
            ));
        }
        drop(entry);
        changes.extend([
            bytes_change("server/eula.txt", b"eula=true\n".to_vec(), None),
            bytes_change("server/server.properties", props.to_bytes(), None),
            update::manifest_change(&self.paths, &next)?,
            bytes_change("launcher.toml", config.encode()?, config_hash),
        ]);
        disk_preflight(&self.paths.journal, update::replacement_bytes(&changes)?)?;
        progress(OperationStage::Applying, 0, None);
        PreparedTransaction::prepare_files(&self.paths, &changes)?.commit()?;
        job.applied();
        Ok(OperationResult {
            plan_id: Some(id),
            revision: Some(next.revision),
            reused_files: Some(metrics.reused_files),
            reused_bytes: Some(metrics.reused_bytes),
            downloaded_bytes: Some(metrics.downloaded_bytes),
            ..Default::default()
        })
    }

    pub async fn apply_update(
        &self,
        owner: &str,
        id: Uuid,
        version: u64,
        phase: impl FnOnce() -> ServerPhase,
    ) -> AppResult<OperationResult> {
        let _operation = self.operation_lock.try_lock().map_err(|_| busy())?;
        update::ensure_stopped(phase())?;
        let mut job = self.begin(owner, id, version, ImportMode::Update)?;
        let assessed = self.confirm(&job.handle)?;
        let base = lock(&job.handle).base.clone();
        let (changes, next) =
            update::update_changes(&self.paths, &base, &assessed.diff, &assessed.upserts)?;
        let (revision, entry_id) = update::commit(&self.paths, &base, next, changes)?;
        job.applied();
        Ok(OperationResult {
            plan_id: Some(id),
            entry_id,
            revision: Some(revision),
            ..Default::default()
        })
    }

    pub async fn rollback_update(
        &self,
        id: Uuid,
        phase: impl FnOnce() -> ServerPhase,
    ) -> AppResult<OperationResult> {
        let _operation = self.operation_lock.try_lock().map_err(|_| busy())?;
        update::ensure_stopped(phase())?;
        let (revision, entry_id) = update::rollback(&self.paths, id)?;
        Ok(OperationResult {
            entry_id,
            revision: Some(revision),
            ..Default::default()
        })
    }

    fn begin(&self, owner: &str, id: Uuid, version: u64, mode: ImportMode) -> AppResult<Job> {
        let handle = self.handle(id)?;
        {
            let mut entry = owned(&handle, owner)?;
            entry.check_version(version)?;
            if entry.view.status != ImportStatus::Ready || entry.view.mode != mode {
                return Err(busy());
            }
            entry.touch();
            entry.view.status = ImportStatus::Applying;
        }
        Ok(Job {
            handle,
            applied: false,
        })
    }

    async fn prepare(
        &self,
        handle: &PlanHandle,
        progress: &mut (impl FnMut(OperationStage, u64, Option<u64>) + Send),
        logs: &mut (impl FnMut(LogStream, &str) + Send),
    ) -> AppResult<(PathBuf, RuntimeInstall, RuntimeMetrics)> {
        let (root, inputs) = {
            let entry = lock(handle);
            if let Some(prepared) = &entry.prepared
                && prepared.0.is_file()
            {
                prepared.1.verify()?;
                return Ok(prepared.clone());
            }
            (
                entry.staging.join("install"),
                entry.material.artifacts.clone(),
            )
        };
        create_private_dirs(&root)?;
        let config = LauncherConfig::load(&self.paths.config)?;
        let lockfile = neoforge::lock()?;
        let http = download::client()?;
        let mut metrics = RuntimeMetrics::default();
        let java = super::java::prepare(
            &self.paths,
            &root,
            config.server.java_path.as_deref(),
            &self.java_probes,
            &lockfile,
            &http,
            &mut metrics,
            progress,
        )
        .await?;
        let runtime = neoforge::prepare(
            &self.paths,
            &root,
            &java,
            &lockfile,
            &inputs,
            &http,
            &mut metrics,
            progress,
            logs,
        )
        .await?;
        let prepared = (java, runtime, metrics);
        lock(handle).prepared = Some(prepared.clone());
        Ok(prepared)
    }

    fn handle(&self, id: Uuid) -> AppResult<PlanHandle> {
        lock(&self.plans).get(&id).cloned().ok_or_else(not_found)
    }

    pub fn expire(&self) {
        lock(&self.plans).retain(|_, handle| {
            let entry = lock(handle);
            !entry.expired() || !entry.active_uploads.is_empty()
        });
    }

    fn configure(&self, entry: &mut Entry) -> AppResult<()> {
        let source = match &entry.input {
            Input::Local(source) => source.clone(),
            Input::Browser(files) => ClientSource::BrowserFiles(files.clone()),
            Input::Archive { name, size } => {
                if let Some(upload) = entry
                    .uploads
                    .values()
                    .find(|upload| matches!(upload.purpose, Purpose::Archive))
                {
                    if !upload.view.received {
                        return Err(busy());
                    }
                    ClientSource::UploadedZip(upload.path.clone())
                } else {
                    entry.add_upload(name.clone(), *size, None, Purpose::Archive)?;
                    entry.refresh_required();
                    entry.view.status = ImportStatus::AwaitUpload;
                    return Ok(());
                }
            }
        };
        let mut catalog = Catalog::read(&source)?;
        let roots = client::discover(
            &mut catalog,
            &self.baseline,
            entry.view.mode,
            &entry.staging,
            entry.root.as_deref(),
        )?;
        entry.view.roots = roots
            .iter()
            .map(|candidate| candidate.root.clone())
            .collect();
        let selected = match &entry.root {
            Some(id) => roots
                .iter()
                .find(|candidate| candidate.root.id == *id)
                .ok_or_else(|| AppError::new("BAD_REQUEST", "所选游戏目录不在候选内"))?,
            None if roots.len() == 1 => &roots[0],
            None => {
                entry.view.status = ImportStatus::SelectRoot;
                return Ok(());
            }
        };
        entry.view.selected_root = Some(selected.root.id.clone());
        entry.material = Material {
            pack: selected.pack.clone(),
            ..Material::default()
        };
        entry.view.warnings.clear();
        let prefix = selected.prefix();
        for root in MANAGED_ROOTS {
            if selected.pack.is_none() && catalog.index().dirs.contains(&join(prefix, root)) {
                entry.material.complete_roots.push(root);
            }
        }
        let declared = selected.pack.as_ref().map(|pack| {
            pack.files
                .iter()
                .map(|file| join(prefix, &file.path))
                .collect::<BTreeSet<_>>()
        });
        if let Some(declared) = &declared {
            for path in
                catalog.index().files.keys().filter(|path| {
                    !declared.contains(*path) && **path != join(prefix, "ttw-pack.json")
                })
            {
                entry.view.warnings.push(warning(
                    "PACK_UNDECLARED",
                    Some(path),
                    "跳过发行包清单外文件",
                ));
            }
        }
        let files: Vec<_> = catalog
            .index()
            .files
            .iter()
            .filter_map(|(source, &size)| {
                let path = relative(prefix, source)?;
                if declared
                    .as_ref()
                    .is_some_and(|paths| !paths.contains(source))
                {
                    return None;
                }
                if managed_file(path)
                    || (entry.view.mode == ImportMode::Setup && client::setup_extra(path))
                {
                    Some((source.clone(), path.to_owned(), size))
                } else {
                    None
                }
            })
            .collect();
        let wanted = files.iter().map(|(_, _, size)| size).sum();
        if !matches!(source, ClientSource::BrowserFiles(_)) {
            disk_preflight(&entry.staging, wanted)?;
        }
        for (source_name, path, size) in files {
            if let Some(hint) = catalog.hints().map(|hints| &hints[&source_name])
                && is_mod(&path)
                && !preflight_needed(&self.baseline, hint, false)
            {
                entry
                    .material
                    .preflight_skips
                    .insert(path.clone(), hint.mod_ids.clone().unwrap_or_default());
                entry.view.warnings.push(warning(
                    "MOD_PREFLIGHT_SKIP",
                    Some(&path),
                    "浏览器预检已跳过客户端专用或未知 JAR",
                ));
                continue;
            }
            self.stage(
                entry,
                &mut catalog,
                &source_name,
                size,
                Purpose::Payload(path),
            )?;
        }

        for profile in &selected.profiles {
            let size = catalog.index().files[profile];
            if size <= MAX_METADATA {
                self.stage(entry, &mut catalog, profile, size, Purpose::Profile)?;
            }
        }
        if entry.view.mode == ImportMode::Setup {
            self.stage_artifacts(entry, &mut catalog, &source, selected)?;
        }
        // Verify every declared byte, even for server-pack files unused by this
        // host. Untrusted generated runtime outputs are never installed.
        if let Some(pack) = &selected.pack {
            for file in &pack.files {
                if let Some(staged) = entry.material.payload.get(&file.path) {
                    PackManifest::verify_file(file, staged)?;
                } else {
                    let temp = tempfile::tempdir_in(&entry.staging)?;
                    let target = temp.path().join("verify");
                    catalog.stage(&join(prefix, &file.path), &target)?;
                    PackManifest::verify_file(file, &target)?;
                }
            }
        }
        entry.refresh_required();
        if entry.uploads.values().any(|upload| !upload.view.received) {
            entry.view.status = ImportStatus::AwaitUpload;
        } else {
            self.assess_entry(entry);
        }
        Ok(())
    }

    fn stage_artifacts(
        &self,
        entry: &mut Entry,
        catalog: &mut Catalog,
        source: &ClientSource,
        selected: &Candidate,
    ) -> AppResult<()> {
        let lockfile = neoforge::lock()?;
        let mut reused_bytes = 0u64;
        let mut download_bytes = 0u64;
        for (relative, spec) in neoforge::input_artifacts(&lockfile)? {
            let cache = if relative == INSTALLER {
                self.paths.installer.clone()
            } else {
                checked_join(&self.paths.server, &relative)?
            };
            let cached_ok = spec.matches(&cache)?;
            if let ClientSource::LocalTree(root) = source {
                let mut locations = client::local_artifacts(root, selected, &relative);
                for location in &locations {
                    // Candidates derived from an owning game root must also
                    // be outside the launcher's managed data directory.
                    self.paths.ensure_import_disjoint(location)?;
                }
                let local_ok = cached_ok
                    || locations
                        .iter()
                        .any(|location| spec.matches(location).unwrap_or(false));
                if local_ok {
                    reused_bytes += spec.size_bytes;
                } else {
                    download_bytes += spec.size_bytes;
                }
                entry
                    .material
                    .artifacts
                    .entry(relative)
                    .or_default()
                    .append(&mut locations);
                continue;
            }
            if cached_ok {
                reused_bytes += spec.size_bytes;
                if let Some(artifact) = entry.material.artifacts.get_mut(&relative) {
                    artifact.push(cache);
                }
                continue;
            }
            let mut matched_candidate = false;
            for candidate in selected.artifact_paths(&relative) {
                if selected.pack.as_ref().is_some_and(|pack| {
                    !pack
                        .files
                        .iter()
                        .any(|file| join(selected.prefix(), &file.path) == candidate)
                }) {
                    continue;
                }
                if catalog.index().files.get(&candidate) == Some(&spec.size_bytes) {
                    self.stage(
                        entry,
                        catalog,
                        &candidate,
                        spec.size_bytes,
                        Purpose::Artifact(relative.clone()),
                    )?;
                    matched_candidate = true;
                    if matches!(source, ClientSource::BrowserFiles(_)) {
                        break;
                    }
                }
            }
            if matched_candidate {
                if !matches!(source, ClientSource::BrowserFiles(_)) {
                    reused_bytes += spec.size_bytes;
                }
            } else {
                download_bytes += spec.size_bytes;
            }
        }
        entry.material.artifact_reused_bytes = reused_bytes;
        entry.material.artifact_download_bytes = Some(download_bytes);
        if matches!(source, ClientSource::BrowserFiles(_)) && entry.material.artifacts.is_empty() {
            entry.view.warnings.push(warning(
                "LIBRARIES_UNAVAILABLE",
                None,
                "所选浏览器目录未包含可匹配的运行库，可重选含 libraries 的上层目录或使用宿主路径",
            ));
        }
        Ok(())
    }

    fn stage(
        &self,
        entry: &mut Entry,
        catalog: &mut Catalog,
        name: &str,
        size: u64,
        purpose: Purpose,
    ) -> AppResult<()> {
        let path = if let Some(hints) = catalog.hints() {
            let hint = &hints[name];
            let upload =
                entry.add_upload(name.into(), size, hint.sha256.clone(), purpose.clone())?;
            if !upload.view.received
                && let Some(hash) = &hint.sha256
            {
                // Look up previously verified managed bytes by their digest.
                if let Some(cached) = entry
                    .base
                    .files
                    .iter()
                    .find(|file| file.sha256 == *hash && file.size_bytes == size)
                {
                    let source = checked_join(&self.paths.server, &cached.path)?;
                    let spec = download::Artifact {
                        size_bytes: size,
                        sha256: Some(hash.clone()),
                        sha1: None,
                        url: String::new(),
                        mirror_url: None,
                    };
                    if spec.copy_verified(&source, &upload.path)? {
                        entry
                            .uploads
                            .get_mut(&upload.view.id)
                            .expect("upload exists")
                            .view
                            .received = true;
                        entry.material.browser_cached_bytes += size;
                        entry.view.estimates.reused_bytes += size;
                    }
                }
            }
            upload.path
        } else {
            let path = entry.staging.join("input").join(Uuid::new_v4().to_string());
            catalog.stage(name, &path)?;
            path
        };
        match purpose {
            Purpose::Payload(relative) => {
                entry.material.payload.insert(relative, path);
            }
            Purpose::Artifact(relative) => {
                entry
                    .material
                    .artifacts
                    .entry(relative)
                    .or_default()
                    .push(path);
            }
            Purpose::Profile => {
                entry.material.profiles.insert(name.into(), path);
            }
            Purpose::Archive => unreachable!("archive input uses a separate upload"),
        }
        Ok(())
    }

    fn assess_entry(&self, entry: &mut Entry) {
        entry.view.status = ImportStatus::Inspecting;
        entry.view.duplicates.clear();
        entry.view.diff.clear();
        entry.view.warnings.retain(|warning| {
            matches!(
                warning.code.as_str(),
                "PACK_UNDECLARED" | "MOD_PREFLIGHT_SKIP" | "LIBRARIES_UNAVAILABLE"
            )
        });
        match self.assess(entry) {
            Ok(_) => {
                entry.error = None;
                entry.view.status = ImportStatus::Ready;
            }
            Err(error) => {
                entry.block(error);
            }
        }
    }

    fn confirm(&self, handle: &PlanHandle) -> AppResult<Assessment> {
        let mut entry = lock(handle);
        if ManagedManifest::load(&self.paths.manifest)? != entry.base {
            return Err(AppError::new("STALE_PLAN", "受管清单已变更，请重新建计划"));
        }
        let confirmed = entry.view.clone();
        let assessed = self.assess(&mut entry);
        entry.view = confirmed;
        let result = assessed?;
        if result.diff != entry.view.diff {
            return Err(AppError::new(
                "STALE_PLAN",
                "文件差异在确认后变更，请重新建计划",
            ));
        }
        Ok(result)
    }

    fn assess(&self, entry: &mut Entry) -> AppResult<Assessment> {
        if ManagedManifest::load(&self.paths.manifest)? != entry.base {
            return Err(AppError::new("STALE_PLAN", "受管清单已变更，请重新建计划"));
        }
        for (name, path) in &entry.material.profiles {
            let mut text = Vec::new();
            open_regular_path(path)?
                .take(MAX_METADATA + 1)
                .read_to_end(&mut text)?;
            if text.len() as u64 > MAX_METADATA {
                return Err(limit());
            }
            client::verify_profile(&text, name)?;
        }
        let mut result = Assessment::default();
        let mut jars = Vec::new();
        let mut skipped = entry.material.preflight_skips.clone();
        for (relative, source) in &entry.material.payload {
            let file = ManagedFile {
                path: relative.clone(),
                sha256: sha256_file(source)?,
                size_bytes: open_regular_path(source)?.metadata()?.len(),
                mod_ids: Vec::new(),
            };
            if let Some(upload) = source
                .file_name()
                .and_then(|id| id.to_str())
                .and_then(|id| entry.uploads.get(id))
                .filter(|upload| upload.path == *source)
                && upload.view.sha256.as_ref() != Some(&file.sha256)
            {
                return Err(AppError::new("STALE_PLAN", "已接收的文件字节发生变更")
                    .with_paths(vec![relative.clone()]));
            }
            if is_mod(relative) {
                let metadata = JarMetadata::read(source)
                    .map_err(|error| error.with_paths(vec![relative.clone()]))?;
                let ids = metadata.providers().cloned().collect();
                if let Some(candidate) = classify(
                    &self.baseline,
                    file,
                    metadata,
                    entry.material.pack.is_some(),
                    &mut entry.view.warnings,
                ) {
                    jars.push(candidate);
                } else {
                    skipped.insert(relative.clone(), ids);
                }
            } else if client::setup_extra(relative) {
                let target = checked_join(&self.paths.server, relative)?;
                if target.try_exists()? {
                    return Err(AppError::new("FILE_CONFLICT", "首装数据包目标已经存在")
                        .with_paths(vec![relative.clone()]));
                }
                result
                    .extras
                    .insert(conflict_key(relative), (file, source.clone()));
            } else {
                result
                    .upserts
                    .insert(conflict_key(relative), (file, source.clone()));
            }
        }
        let own = self.baseline.own_dimblend_mods.iter().any(|own| {
            jars.iter()
                .any(|jar| jar.metadata.top_level_ids.contains(&own.mod_id))
        });
        if entry.material.pack.is_none() && !own {
            return Err(AppError::new(
                "PACK_VERSION",
                "上传的 JAR 未确认客户端游戏目录",
            ));
        }
        let disk = update::disk_entries(&self.paths.server)?;
        let remove = entry
            .material
            .pack
            .as_ref()
            .map_or(&[][..], |pack| pack.remove.as_slice());
        let mut tentative: Vec<_> = result
            .upserts
            .values()
            .map(|(file, _)| file.clone())
            .collect();
        tentative.extend(jars.iter().map(|jar| jar.file.clone()));
        let initial = three_way_diff(
            &entry.base,
            &disk,
            &tentative,
            remove,
            &entry.material.complete_roots,
        )?;
        let new_jars = jars.len();
        let paths: BTreeMap<_, _> = jars
            .iter()
            .map(|jar| (conflict_key(&jar.file.path), jar.file.sha256.clone()))
            .collect();
        let old_jars = update::retained_jars(&self.paths.server, &disk, &initial)?;
        jars.extend(
            old_jars
                .into_iter()
                .filter(|jar| paths.get(&conflict_key(&jar.file.path)) != Some(&jar.file.sha256)),
        );
        let (active, groups) = resolve_duplicates(&jars, &entry.choices)?;
        entry.view.duplicates = groups;
        if !entry.view.duplicates.is_empty() {
            entry.view.diff = initial;
            return Err(
                AppError::new("DUPLICATE_MOD_ID", "多个 JAR 提供同一顶层 modId").with_paths(
                    entry
                        .view
                        .duplicates
                        .iter()
                        .flat_map(|group| group.choices.iter().cloned())
                        .collect(),
                ),
            );
        }
        let selected: BTreeSet<_> = active.iter().copied().collect();
        for (index, jar) in jars.iter().take(new_jars).enumerate() {
            let file = &jar.file;
            if selected.contains(&index) {
                result.upserts.insert(
                    conflict_key(&file.path),
                    (file.clone(), entry.material.payload[&file.path].clone()),
                );
            } else {
                skipped.insert(file.path.clone(), file.mod_ids.clone());
                entry.view.warnings.push(warning(
                    "MOD_DUPLICATE_COPY",
                    Some(&file.path),
                    "已选择该 modId 的另一份 JAR",
                ));
            }
        }
        let included: Vec<_> = result
            .upserts
            .values()
            .map(|(file, _)| file.clone())
            .collect();
        let mut diff = three_way_diff(
            &entry.base,
            &disk,
            &included,
            remove,
            &entry.material.complete_roots,
        )?;
        for row in &mut diff {
            if row.action == DiffAction::Remove
                && !remove
                    .iter()
                    .any(|path| conflict_key(path) == conflict_key(&row.path))
            {
                let old = entry
                    .base
                    .files
                    .iter()
                    .find(|file| file.path == row.path)
                    .expect("remove has prior file");
                let possible = skipped.iter().any(|(path, ids)| {
                    let same_path = conflict_key(path) == conflict_key(&old.path);
                    let same_id = old.mod_ids.iter().any(|id| ids.contains(id));
                    let replaced_id = !old.mod_ids.is_empty()
                        && old.mod_ids.iter().all(|id| {
                            included
                                .iter()
                                .any(|candidate| candidate.mod_ids.contains(id))
                        });
                    (same_path || same_id) && !replaced_id
                });
                if possible {
                    row.action = DiffAction::Conflict;
                    row.reason_code = Some("MOD_SKIPPED_REMOVAL".into());
                }
            }
        }
        diff.extend(result.extras.values().map(|(file, _)| DiffRow {
            path: file.path.clone(),
            action: DiffAction::Add,
            old_sha256: None,
            new_sha256: Some(file.sha256.clone()),
            reason_code: None,
        }));
        diff.extend(
            skipped
                .keys()
                .filter(|path| {
                    !entry
                        .base
                        .files
                        .iter()
                        .any(|file| conflict_key(&file.path) == conflict_key(path))
                })
                .map(|path| DiffRow {
                    path: path.clone(),
                    action: DiffAction::Skip,
                    old_sha256: None,
                    new_sha256: None,
                    reason_code: Some("MOD_SKIPPED".into()),
                }),
        );
        diff.sort_by_cached_key(|row| conflict_key(&row.path));
        entry.view.diff = diff.clone();
        let conflicts: Vec<_> = diff
            .iter()
            .filter(|row| row.action == DiffAction::Conflict)
            .map(|row| row.path.clone())
            .collect();
        if !conflicts.is_empty() {
            return Err(
                AppError::new("FILE_CONFLICT", "导入会覆盖管理员文件或移除被跳过的模组")
                    .with_paths(conflicts),
            );
        }
        let mut final_jars = update::retained_jars(&self.paths.server, &disk, &diff)?;
        for index in active.into_iter().filter(|index| *index < new_jars) {
            let jar = &jars[index];
            if diff.iter().any(|row| {
                conflict_key(&row.path) == conflict_key(&jar.file.path)
                    && matches!(row.action, DiffAction::Add | DiffAction::Replace)
            }) {
                final_jars.push(jar.clone());
            }
        }
        let (_, unresolved) = resolve_duplicates(&final_jars, &[])?;
        if !unresolved.is_empty() {
            entry.view.duplicates = unresolved;
            return Err(AppError::new(
                "DUPLICATE_MOD_ID",
                "保留的管理员或受管 JAR 存在重复顶层 modId",
            ));
        }
        if entry.view.mode == ImportMode::Setup {
            let missing: Vec<_> = self
                .baseline
                .own_dimblend_mods
                .iter()
                .filter(|own| {
                    !final_jars
                        .iter()
                        .any(|jar| jar.metadata.top_level_ids.contains(&own.mod_id))
                })
                .map(|own| own.mod_id.clone())
                .collect();
            if !missing.is_empty() {
                return Err(
                    AppError::new("DEPENDENCY_MISSING", "首装缺少基线 DimBlend 模组")
                        .with_paths(missing),
                );
            }
        }
        check_dependency_closure(&final_jars)?;
        let payload_reused = if matches!(entry.input, Input::Browser(_)) {
            entry.material.browser_cached_bytes
        } else {
            included.iter().map(|file| file.size_bytes).sum::<u64>()
                + result
                    .extras
                    .values()
                    .map(|(file, _)| file.size_bytes)
                    .sum::<u64>()
        };
        entry.view.estimates.reused_bytes = payload_reused + entry.material.artifact_reused_bytes;
        entry.view.estimates.download_bytes = entry.material.artifact_download_bytes;
        result.diff = diff;
        Ok(result)
    }
}

impl Entry {
    fn add_upload(
        &mut self,
        name: String,
        size: u64,
        sha256: Option<String>,
        purpose: Purpose,
    ) -> AppResult<Upload> {
        if let Some(id) = self.upload_ids.get(&name) {
            let existing = &self.uploads[id];
            if existing.view.size_bytes == Some(size) {
                return Ok(existing.clone());
            }
            return Err(AppError::new("STALE_PLAN", "上传文件的声明大小已变更"));
        }
        let id = Uuid::new_v4().to_string();
        let path = checked_join(&self.staging, &format!("upload/{id}"))?;
        let upload = Upload {
            view: RequiredFile {
                id: id.clone(),
                path: name.clone(),
                size_bytes: Some(size),
                sha256,
                received: false,
            },
            purpose,
            path,
        };
        self.upload_ids.insert(name, id.clone());
        self.uploads.insert(id, upload.clone());
        Ok(upload)
    }

    fn refresh_required(&mut self) {
        self.view.required = self
            .uploads
            .values()
            .map(|upload| upload.view.clone())
            .collect();
        self.view.required.sort_by(|a, b| a.path.cmp(&b.path));
        self.view.estimates.upload_bytes = Some(
            self.view
                .required
                .iter()
                .filter(|file| !file.received)
                .filter_map(|file| file.size_bytes)
                .sum(),
        );
    }

    fn touch(&mut self) {
        let now = Instant::now();
        self.expires = (self.created + MAX_TTL).min(now + SLIDING_TTL);
        self.view.expires_at =
            timestamp(SystemTime::now() + self.expires.saturating_duration_since(now));
    }

    fn expired(&self) -> bool {
        self.view.status != ImportStatus::Applying && Instant::now() >= self.expires
    }

    fn check_version(&self, version: u64) -> AppResult<()> {
        if self.view.version == version {
            return Ok(());
        }
        let mut error = AppError::new("STALE_PLAN", "计划版本已更改");
        error.details.current_revision = Some(self.view.version);
        Err(error)
    }

    fn block(&mut self, error: AppError) {
        self.view.status = ImportStatus::Blocked;
        self.view
            .warnings
            .push(warning(&error.code, None, &error.message_zh));
        self.error = Some(error);
    }
}

struct UploadLease {
    handle: PlanHandle,
    id: String,
    reserved: Arc<Mutex<u64>>,
    expected: u64,
}

impl UploadLease {
    fn release(&mut self) {
        let mut entry = lock(&self.handle);
        if entry.active_uploads.remove(&self.id) {
            *lock(&self.reserved) -= self.expected;
        }
    }
}

impl Drop for UploadLease {
    fn drop(&mut self) {
        self.release();
    }
}

struct Job {
    handle: PlanHandle,
    applied: bool,
}

impl Job {
    fn applied(&mut self) {
        self.applied = true;
    }
}

impl Drop for Job {
    fn drop(&mut self) {
        let mut entry = lock(&self.handle);
        entry.touch();
        entry.view.status = if self.applied {
            ImportStatus::Applied
        } else {
            ImportStatus::Ready
        };
    }
}

fn owned<'a>(handle: &'a PlanHandle, owner: &str) -> AppResult<MutexGuard<'a, Entry>> {
    let entry = lock(handle);
    if entry.owner.as_deref() != Some(owner) || entry.view.status == ImportStatus::Cancelled {
        return Err(not_found());
    }
    if entry.expired() {
        return Err(AppError::new("STALE_PLAN", "导入计划已过期"));
    }
    Ok(entry)
}

fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner)
}

fn not_found() -> AppError {
    AppError::new("NOT_FOUND", "未找到导入计划或文件")
}
fn busy() -> AppError {
    AppError::new("STATE_CONFLICT", "当前计划状态不允许此操作")
}

fn require_eula(accepted: bool) -> AppResult<()> {
    if accepted {
        Ok(())
    } else {
        Err(AppError::new("EULA_REQUIRED", "请先同意 Minecraft EULA"))
    }
}

fn setup_preflight(paths: &DataPaths, ram_mib: u64) -> AppResult<()> {
    crate::core::config::host_heap_policy(None).validate_ram(ram_mib)?;
    // Budget for both Java extraction and NeoForge staging before the first download.
    disk_preflight(&paths.root, 1024 * 1024 * 1024)
}

fn ensure_unconfigured(paths: &DataPaths) -> AppResult<()> {
    if LauncherConfig::load(&paths.config)?.setup_complete {
        Err(AppError::new("STATE_CONFLICT", "服务端已经完成首装"))
    } else {
        Ok(())
    }
}

fn staged_change(
    path: String,
    staged: PathBuf,
    sha256: String,
    old_sha256: Option<String>,
) -> FileChange {
    FileChange {
        path,
        old_sha256,
        replacement: Some(FileReplacement::Staged {
            path: staged,
            sha256,
        }),
    }
}

fn bytes_change(path: &str, contents: Vec<u8>, old_sha256: Option<String>) -> FileChange {
    FileChange {
        path: path.into(),
        old_sha256,
        replacement: Some(FileReplacement::Bytes(contents)),
    }
}

/// Convert the Unix day count to a proleptic Gregorian date for the v1 wire format.
pub(crate) fn timestamp(time: SystemTime) -> String {
    let seconds = time
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .as_secs();
    let days = (seconds / 86_400) as i64 + 719_468;
    let era = days.div_euclid(146_097);
    let day_of_era = days.rem_euclid(146_097);
    let year_of_era =
        (day_of_era - day_of_era / 1460 + day_of_era / 36_524 - day_of_era / 146_096) / 365;
    let day_of_year = day_of_era - (365 * year_of_era + year_of_era / 4 - year_of_era / 100);
    let month_index = (5 * day_of_year + 2) / 153;
    let day = day_of_year - (153 * month_index + 2) / 5 + 1;
    let month = if month_index < 10 {
        month_index + 3
    } else {
        month_index - 9
    };
    let year = year_of_era + era * 400 + i64::from(month <= 2);
    format!(
        "{year:04}-{month:02}-{day:02}T{:02}:{:02}:{:02}Z",
        seconds / 3600 % 24,
        seconds / 60 % 60,
        seconds % 60
    )
}
