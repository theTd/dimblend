use std::collections::HashMap;
use std::fs;
use std::io::Read;
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex, MutexGuard};
use std::time::{Duration, Instant};

use tokio::sync::Mutex as AsyncMutex;
use uuid::Uuid;

use crate::core::{
    AppError, AppResult, BackupEntry, BackupKind, BackupList, BackupRequest, CommandReceipt,
    ConfigView, ConfirmToken, ConsolePage, ConsoleQuery, DataDirLock, DataPaths, DiffRow,
    Difficulty, GameSettings, Guardrails, ImportMode, ImportPlan, ImportSource,
    ImportStatus, JavaStatus, LauncherConfig, LogSource, LogStream, ManagedManifest, Operation,
    OperationKind, OperationResult, OperationStage, OperationStatus, PickKind, PlanPatchRequest,
    PlanRequest, PlanVersionRequest, Properties, Seq, ServerPhase, ServerState, SessionMode,
    Settings, SetupRequest, SetupRuntimeRequest, SetupStep, SetupView,
    config::WebConfig,
    manifest::valid_sha256,
    paths::{check_no_links, normalize_absolute, open_regular_path, strip_verbatim_prefix},
    txn::{FileChange, FileReplacement, PreparedTransaction, sha256_file},
};
use crate::importer::ImportManager;
use crate::process::{
    EventHub, LaunchBuilder, Supervisor, SupervisorOptions, Timings,
    backup::list_world_backups,
    diag::{DiagnosticContext, open_diagnostic},
};
use crate::web::{
    Auth, BackendFuture, PasswordStore, SessionId, UploadReceipt, UploadStream, WebBackend,
    WsHelloPayload, WsSubscription,
    headless::{IpcReply, IpcRequest},
};

pub use crate::core::config::host_heap_policy;
const PROGRESS_EMIT_INTERVAL: Duration = Duration::from_millis(100);

pub type NativePicker =
    Arc<dyn Fn(PickKind) -> BackendFuture<'static, Option<PathBuf>> + Send + Sync>;
pub type BrowserLauncher = Arc<dyn Fn(&str) -> AppResult<()> + Send + Sync>;

#[derive(Default, Clone)]
pub struct AppOptions {
    pub web_config: Option<WebConfig>,
    pub launch: Option<Arc<dyn LaunchBuilder>>,
    pub timings: Option<Timings>,
    pub picker: Option<NativePicker>,
    pub browser: Option<BrowserLauncher>,
}

#[derive(Default, Clone)]
struct WizardSession {
    plan_id: Option<Uuid>,
    runtime_op_id: Option<Uuid>,
}

pub struct AppState {
    paths: DataPaths,
    _lock: DataDirLock,
    events: EventHub,
    operation_lock: Arc<AsyncMutex<()>>,
    config_lock: Arc<Mutex<()>>,
    web_config: Arc<Mutex<WebConfig>>,
    importer: Arc<ImportManager>,
    supervisor: Supervisor,
    wizard: Arc<Mutex<HashMap<SessionId, WizardSession>>>,
    app_active_op: Arc<Mutex<Option<Uuid>>>,
    restart_required_run: Mutex<Option<Uuid>>,
    last_diff: Arc<Mutex<Vec<DiffRow>>>,
    picker: Option<NativePicker>,
    browser: Option<BrowserLauncher>,
}

impl AppState {
    pub fn open(paths: DataPaths, options: AppOptions) -> AppResult<Arc<Self>> {
        paths.create_layout()?;
        let lock = DataDirLock::acquire(&paths)?;
        Self::with_lock(paths, lock, options)
    }

    pub fn with_lock(
        paths: DataPaths,
        lock: DataDirLock,
        options: AppOptions,
    ) -> AppResult<Arc<Self>> {
        paths.create_layout()?;
        let initial_cfg = LauncherConfig::load(&paths.config).unwrap_or_default();
        let web_cfg = options.web_config.unwrap_or(initial_cfg.web);

        let events = EventHub::new();
        let operation_lock = Arc::new(AsyncMutex::new(()));
        let importer = Arc::new(
            ImportManager::with_operation_lock(paths.clone(), operation_lock.clone())?
                .with_java_probes(events.java_probes().clone()),
        );

        let mut sup_opts = SupervisorOptions {
            operation_lock: operation_lock.clone(),
            ..SupervisorOptions::default()
        };
        if let Some(launch) = options.launch {
            sup_opts.launch = launch;
        }
        if let Some(timings) = options.timings {
            sup_opts.timings = timings;
        }
        let supervisor = Supervisor::with_options(paths.clone(), events.clone(), sup_opts)?;

        Ok(Arc::new(Self {
            paths,
            _lock: lock,
            events,
            operation_lock,
            config_lock: Arc::new(Mutex::new(())),
            web_config: Arc::new(Mutex::new(web_cfg)),
            importer,
            supervisor,
            wizard: Arc::default(),
            app_active_op: Arc::default(),
            restart_required_run: Mutex::default(),
            last_diff: Arc::default(),
            picker: options.picker,
            browser: options.browser,
        }))
    }

    pub fn java_status(&self) -> AppResult<JavaStatus> {
        let configured = LauncherConfig::load(&self.paths.config)?.server.java_path;
        Ok(self.events.java_probes().status(configured))
    }

    pub fn paths(&self) -> &DataPaths {
        &self.paths
    }

    pub fn lock_guard(&self) -> &DataDirLock {
        &self._lock
    }

    pub fn data_lock(&self) -> &DataDirLock {
        &self._lock
    }

    pub fn events(&self) -> &EventHub {
        &self.events
    }

    pub fn supervisor(&self) -> &Supervisor {
        &self.supervisor
    }

    pub fn importer(&self) -> &ImportManager {
        &self.importer
    }

    pub fn password_store(&self) -> PasswordStore {
        let paths = self.paths.clone();
        let config_lock = self.config_lock.clone();
        let web_config = self.web_config.clone();
        Arc::new(move |phc: Option<&str>| {
            let _guard = lock(&config_lock);
            let mut config = LauncherConfig::load(&paths.config)?;
            let mut web = lock(&web_config);
            web.password_phc = phc.map(str::to_owned);
            if !web.bind.is_loopback() || web.public_origin.is_some() || web.password_phc.is_some()
            {
                web.mode = SessionMode::Remote;
            }
            config.web = web.clone();
            config.save(&paths.config)
        })
    }

    /// Create an unclaimed local import plan for CLI `--import` / EXE drag-and-drop
    /// and return `(operation_id, panel_claim_url)`.
    pub async fn create_cli_import(&self, auth: &Auth, path: PathBuf) -> AppResult<(Uuid, String)> {
        self.ensure_recovered()?;
        let mode = if self.is_setup_complete()? {
            ImportMode::Update
        } else {
            ImportMode::Setup
        };
        let importer = self.importer.clone();
        let req = PlanRequest {
            mode,
            source: ImportSource::LocalPath {
                path: path.to_string_lossy().into_owned(),
            },
            root: None,
        };
        let (plan, claim_token) =
            tokio::task::spawn_blocking(move || importer.create_unclaimed(req))
                .await
                .map_err(|_| internal_worker_error())??;
        self.record_diff(&plan.diff);

        let mut op = new_op(OperationKind::Plan, OperationStage::Done);
        op.status = OperationStatus::Succeeded;
        op.finished_at = Some(crate::process::now());
        op.result.plan_id = Some(plan.id);
        self.events.publish_operation(op.clone());

        let url = match auth.endpoint().mode() {
            SessionMode::Local => {
                let base = auth.bootstrap_url()?;
                format!("{base}&plan={}&claim={claim_token}", plan.id)
            }
            SessionMode::Remote => {
                format!(
                    "{}/#plan={}&claim={claim_token}",
                    auth.endpoint().origin(),
                    plan.id
                )
            }
        };
        Ok((op.id, url))
    }

    pub async fn handle_ipc(&self, auth: &Auth, request: IpcRequest) -> IpcReply {
        match request {
            IpcRequest::Focus => {
                if let Some(browser) = &self.browser {
                    match browser("") {
                        Ok(()) => IpcReply::Accepted {
                            operation_id: None,
                            panel_url: None,
                            setup_code: None,
                        },
                        Err(err) => err.into(),
                    }
                } else {
                    let url = match auth.endpoint().mode() {
                        SessionMode::Local => match auth.bootstrap_url() {
                            Ok(url) => url,
                            Err(err) => return err.into(),
                        },
                        SessionMode::Remote => auth.endpoint().origin().to_owned(),
                    };
                    IpcReply::Accepted {
                        operation_id: None,
                        panel_url: Some(url),
                        setup_code: None,
                    }
                }
            }
            IpcRequest::Import { path } => match self.create_cli_import(auth, path).await {
                Ok((op_id, url)) => {
                    if let Some(browser) = &self.browser {
                        let _ = browser(&url);
                    }
                    IpcReply::Accepted {
                        operation_id: Some(op_id),
                        panel_url: Some(url),
                        setup_code: None,
                    }
                }
                Err(err) => err.into(),
            },
            IpcRequest::ResetPassword => match auth.reset_password() {
                Ok(code) => IpcReply::Accepted {
                    operation_id: None,
                    panel_url: Some(auth.endpoint().origin().to_owned()),
                    setup_code: Some(code),
                },
                Err(err) => err.into(),
            },
        }
    }

    /// Gracefully stop any running Minecraft server without implicit SIGKILL.
    /// Returns `Ok(true)` when safe to terminate the daemon, or `Ok(false)` if stop
    /// stalled (`StopStalled`), in which case DESIGN §8.1 mandates keeping the web
    /// panel alive so the administrator can inspect logs or confirm force-stop.
    pub async fn request_graceful_shutdown(&self) -> AppResult<bool> {
        loop {
            let has_app_op = lock(&self.app_active_op).is_some();
            if !has_app_op {
                break;
            }
            tokio::time::sleep(Duration::from_millis(50)).await;
        }

        let phase = self.supervisor.state().phase;
        if matches!(
            phase,
            ServerPhase::Running | ServerPhase::Starting | ServerPhase::RestartWait
        ) {
            let _ = self.supervisor.stop().await;
        }

        loop {
            let current = self.supervisor.state().phase;
            match current {
                ServerPhase::Unconfigured
                | ServerPhase::Stopped
                | ServerPhase::CrashLocked
                | ServerPhase::RecoveryRequired => return Ok(true),
                ServerPhase::StopStalled => {
                    self.events.push_line(
                        LogSource::Launcher,
                        LogStream::System,
                        self.supervisor.state().run_id,
                        self.supervisor.state().active_operation_id,
                        "收到退出请求但服务器关闭超时（stop_stalled）；保留管理面板等待正常退出或管理员确认强制结束".as_bytes(),
                    );
                    return Ok(false);
                }
                ServerPhase::Starting
                | ServerPhase::Running
                | ServerPhase::SavingStop
                | ServerPhase::Stopping
                | ServerPhase::RestartWait => {
                    tokio::time::sleep(Duration::from_millis(50)).await;
                }
            }
        }
    }

    fn ensure_recovered(&self) -> AppResult<()> {
        if self.supervisor.state().phase == ServerPhase::RecoveryRequired {
            return Err(AppError::new(
                "RECOVERY_REQUIRED",
                "数据目录存在未完成恢复的运行或事务，请先恢复或导出诊断包",
            ));
        }
        Ok(())
    }

    fn is_setup_complete(&self) -> AppResult<bool> {
        Ok(LauncherConfig::load(&self.paths.config)?.setup_complete)
    }

    fn current_state(&self) -> ServerState {
        let mut state = self.supervisor.state();
        if state.active_operation_id.is_none() {
            state.active_operation_id = *lock(&self.app_active_op);
        }
        state
    }

    fn active_operation_id(&self) -> Option<Uuid> {
        self.supervisor
            .state()
            .active_operation_id
            .or_else(|| *lock(&self.app_active_op))
    }

    fn state_conflict(&self, message_zh: &'static str) -> AppError {
        let mut error = AppError::new("STATE_CONFLICT", message_zh);
        error.details.operation_id = self.active_operation_id();
        error
    }

    fn begin_exclusive_op(
        &self,
        kind: OperationKind,
        stage: OperationStage,
    ) -> AppResult<Operation> {
        self.ensure_recovered()?;
        let mut active = lock(&self.app_active_op);
        if active.is_some()
            || self.supervisor.state().active_operation_id.is_some()
            || self.operation_lock.try_lock().is_err()
        {
            drop(active);
            return Err(self.state_conflict("已有互斥运维操作正在进行中"));
        }
        let op = new_op(kind, stage);
        *active = Some(op.id);
        drop(active);
        self.events.publish_operation(op.clone());
        Ok(op)
    }

    fn ensure_no_app_op(&self) -> AppResult<()> {
        self.ensure_recovered()?;
        if let Some(op_id) = *lock(&self.app_active_op) {
            let mut error = AppError::new("STATE_CONFLICT", "已有互斥运维操作正在进行中");
            error.details.operation_id = Some(op_id);
            return Err(error);
        }
        Ok(())
    }

    fn record_diff(&self, diff: &[DiffRow]) {
        if !diff.is_empty() {
            *lock(&self.last_diff) = diff.to_vec();
        }
    }

    fn set_wizard_plan(&self, session_id: SessionId, plan_id: Option<Uuid>) {
        let mut wizard = lock(&self.wizard);
        let entry = wizard.entry(session_id).or_default();
        if entry.plan_id != plan_id {
            entry.plan_id = plan_id;
            entry.runtime_op_id = None;
        }
    }

    fn set_wizard_runtime_op(&self, session_id: SessionId, op_id: Option<Uuid>) {
        let mut wizard = lock(&self.wizard);
        wizard.entry(session_id).or_default().runtime_op_id = op_id;
    }

    fn ensure_web_config_seeded(&self) -> AppResult<()> {
        let _guard = lock(&self.config_lock);
        check_no_links(&self.paths.config)?;
        if !self.paths.config.try_exists()? {
            let web = lock(&self.web_config).clone();
            if web != WebConfig::default() {
                let initial = LauncherConfig {
                    web,
                    ..LauncherConfig::default()
                };
                initial.save(&self.paths.config)?;
            }
        }
        Ok(())
    }

    fn build_config_view(&self) -> AppResult<ConfigView> {
        let config = LauncherConfig::load(&self.paths.config)?;
        let game = read_game_settings(&self.paths.server)?;
        let state = self.supervisor.state();
        let active_run = matches!(
            state.phase,
            ServerPhase::Starting
                | ServerPhase::Running
                | ServerPhase::SavingStop
                | ServerPhase::Stopping
                | ServerPhase::StopStalled
        )
        .then_some(state.run_id)
        .flatten();

        let mut restart_marker = lock(&self.restart_required_run);
        if restart_marker.is_some() && *restart_marker != active_run {
            *restart_marker = None;
        }
        let restart_required = active_run.is_some() && *restart_marker == active_run;
        drop(restart_marker);

        let heap = host_heap_policy(state.pid);
        let ram_mib = if !config.setup_complete {
            heap.recommended_mib.unwrap_or(config.server.ram_mib)
        } else {
            config.server.ram_mib
        };

        Ok(ConfigView {
            revision: config.revision,
            settings: Settings {
                game,
                ram_mib,
                auto_restart: config.server.auto_restart,
            },
            heap,
            locked: Guardrails::default(),
            restart_required,
        })
    }
}

impl WebBackend for AppState {
    fn status(&self) -> BackendFuture<'_, ServerState> {
        let state = self.current_state();
        Box::pin(async move { Ok(state) })
    }

    fn get_config(&self) -> BackendFuture<'_, ConfigView> {
        let result = self.build_config_view();
        Box::pin(async move { result })
    }

    fn get_java(&self) -> BackendFuture<'_, JavaStatus> {
        Box::pin(async move { self.java_status() })
    }

    fn redetect_java(&self) -> BackendFuture<'_, JavaStatus> {
        Box::pin(async move {
            self.ensure_recovered()?;
            let _operation = self
                .operation_lock
                .try_lock()
                .map_err(|_| self.state_conflict("已有服务器或安装作业正在执行"))?;
            if !matches!(
                self.supervisor.state().phase,
                ServerPhase::Stopped | ServerPhase::CrashLocked
            ) {
                return Err(self.state_conflict("请先停止服务器，再重新检测 Java"));
            }
            let (java, _) = crate::importer::java::discover(
                None,
                &self.paths.java,
                Some(&self.paths.server),
                self.events.java_probes(),
            )
            .await?
            .ok_or_else(|| {
                AppError::new(
                    "JAVA21_REQUIRED",
                    "未找到可用的 64 位 Java 21，请安装后重试",
                )
            })?;
            // Persist and compare the DOS spelling so a redetect is a no-op when
            // only the verbatim prefix would change.
            let java = strip_verbatim_prefix(&java);
            {
                let _guard = lock(&self.config_lock);
                let mut config = LauncherConfig::load(&self.paths.config)?;
                if config.server.java_path.as_ref() != Some(&java) {
                    config.revision = config
                        .revision
                        .checked_add(1)
                        .ok_or_else(|| AppError::new("INTERNAL", "配置版本号溢出"))?;
                    config.server.java_path = Some(java);
                    config.save(&self.paths.config)?;
                }
            }
            self.supervisor.refresh_config().await?;
            self.java_status()
        })
    }

    fn patch_config(&self, revision: Seq, settings: Settings) -> BackendFuture<'_, ConfigView> {
        Box::pin(async move {
            self.ensure_recovered()?;
            settings.game.validate()?;
            let state = self.supervisor.state();
            let heap = host_heap_policy(state.pid);
            heap.validate_ram(settings.ram_mib)?;

            {
                let _guard = lock(&self.config_lock);
                let mut config = LauncherConfig::load(&self.paths.config)?;
                if !config.setup_complete {
                    return Err(AppError::new(
                        "STATE_CONFLICT",
                        "请先通过首启向导完成初始配置",
                    ));
                }
                if revision != config.revision {
                    let mut error = AppError::new("STALE_REVISION", "配置已被更新，请刷新后重试");
                    error.details.current_revision = Some(config.revision);
                    return Err(error);
                }

                let config_old_hash = self
                    .paths
                    .config
                    .try_exists()?
                    .then(|| sha256_file(&self.paths.config))
                    .transpose()?;
                let props_path = self.paths.server.join("server.properties");
                check_no_links(&props_path)?;
                let props_old_hash = props_path
                    .try_exists()?
                    .then(|| sha256_file(&props_path))
                    .transpose()?;
                let mut props = if props_old_hash.is_some() {
                    Properties::load(&props_path)?
                } else {
                    Properties::default()
                };
                props.set_game_settings(&settings.game)?;
                if props.get("server-ip").is_none() {
                    props.set("server-ip", "");
                }
                Guardrails::enforce(&mut props);

                config.revision = config
                    .revision
                    .checked_add(1)
                    .ok_or_else(|| AppError::new("INTERNAL", "配置版本号溢出"))?;
                config.server.ram_mib = settings.ram_mib;
                config.server.auto_restart = settings.auto_restart;

                let changes = [
                    FileChange {
                        path: "server/server.properties".into(),
                        old_sha256: props_old_hash,
                        replacement: Some(FileReplacement::Bytes(props.to_bytes())),
                    },
                    FileChange {
                        path: "launcher.toml".into(),
                        old_sha256: config_old_hash,
                        replacement: Some(FileReplacement::Bytes(config.encode()?)),
                    },
                ];
                PreparedTransaction::prepare_files(&self.paths, &changes)?.commit()?;
            }

            let refreshed = self.supervisor.refresh_config().await?;
            if matches!(
                refreshed.phase,
                ServerPhase::Starting
                    | ServerPhase::Running
                    | ServerPhase::SavingStop
                    | ServerPhase::Stopping
                    | ServerPhase::StopStalled
            ) && let Some(run_id) = refreshed.run_id
            {
                *lock(&self.restart_required_run) = Some(run_id);
            }
            self.build_config_view()
        })
    }

    fn get_setup(&self, session_id: SessionId) -> BackendFuture<'_, SetupView> {
        let result = (|| {
            if self.is_setup_complete()? {
                return Ok(SetupView {
                    complete: true,
                    step: SetupStep::Done,
                    plan_id: None,
                    operation_id: None,
                });
            }
            let owner = owner_key(session_id);
            let mut wizard = lock(&self.wizard);
            let entry = wizard.entry(session_id).or_default();

            if let Some(pid) = entry.plan_id {
                match self.importer.get(&owner, pid) {
                    Ok(_) => {}
                    Err(_) => {
                        entry.plan_id = None;
                        entry.runtime_op_id = None;
                    }
                }
            }

            let Some(pid) = entry.plan_id else {
                return Ok(SetupView {
                    complete: false,
                    step: SetupStep::Eula,
                    plan_id: None,
                    operation_id: None,
                });
            };

            if self.importer.runtime_ready(&owner, pid).unwrap_or(false) {
                entry.runtime_op_id = None;
                return Ok(SetupView {
                    complete: false,
                    step: SetupStep::Settings,
                    plan_id: Some(pid),
                    operation_id: None,
                });
            }

            if let Some(op_id) = entry.runtime_op_id {
                if let Some(op) = self.events.operation(op_id)
                    && matches!(
                        op.status,
                        OperationStatus::Queued
                            | OperationStatus::Running
                            | OperationStatus::Failed
                    )
                {
                    return Ok(SetupView {
                        complete: false,
                        step: SetupStep::Runtime,
                        plan_id: Some(pid),
                        operation_id: Some(op_id),
                    });
                }
                entry.runtime_op_id = None;
            }

            Ok(SetupView {
                complete: false,
                step: SetupStep::Import,
                plan_id: Some(pid),
                operation_id: None,
            })
        })();
        Box::pin(async move { result })
    }

    fn pick_import(
        &self,
        session_id: SessionId,
        mode: ImportMode,
        kind: PickKind,
    ) -> BackendFuture<'_, Operation> {
        Box::pin(async move {
            self.ensure_recovered()?;
            let Some(picker) = self.picker.clone() else {
                return Err(AppError::new(
                    "LOCAL_ONLY",
                    "当前运行模式不支持原生文件选择器",
                ));
            };
            validate_import_mode(self.is_setup_complete()?, mode)?;

            let op = new_op(OperationKind::Pick, OperationStage::Detecting);
            self.events.publish_operation(op.clone());

            let importer = self.importer.clone();
            let events = self.events.clone();
            let last_diff = self.last_diff.clone();
            let owner = owner_key(session_id);
            let mut tracked = op.clone();
            let wizard_plan = if mode == ImportMode::Setup {
                Some(session_id)
            } else {
                None
            };
            // Spawn native dialog + plan scan without blocking the HTTP thread.
            let wizard_handle = self.wizard_plan_setter(wizard_plan);
            tokio::spawn(async move {
                match picker(kind).await {
                    Ok(None) => {
                        tracked.status = OperationStatus::Cancelled;
                        tracked.stage = OperationStage::Done;
                        tracked.finished_at = Some(crate::process::now());
                        events.publish_operation(tracked);
                    }
                    Ok(Some(path)) => {
                        let req = PlanRequest {
                            mode,
                            source: ImportSource::LocalPath {
                                path: path.to_string_lossy().into_owned(),
                            },
                            root: None,
                        };
                        let res =
                            tokio::task::spawn_blocking(move || importer.create_plan(&owner, req))
                                .await
                                .map_err(|_| internal_worker_error())
                                .and_then(|r| r);
                        match res {
                            Ok(plan) => {
                                if !plan.diff.is_empty() {
                                    *lock(&last_diff) = plan.diff.clone();
                                }
                                wizard_handle(plan.id);
                                finish_op_ok(
                                    &events,
                                    tracked,
                                    OperationResult {
                                        plan_id: Some(plan.id),
                                        ..Default::default()
                                    },
                                );
                            }
                            Err(err) => finish_op_err(&events, tracked, err),
                        }
                    }
                    Err(err) => finish_op_err(&events, tracked, err),
                }
            });

            Ok(op)
        })
    }

    fn create_import_plan(
        &self,
        session_id: SessionId,
        req: PlanRequest,
    ) -> BackendFuture<'_, Operation> {
        Box::pin(async move {
            self.ensure_recovered()?;
            validate_import_mode(self.is_setup_complete()?, req.mode)?;
            preflight_plan_source(&self.paths, &req.source)?;

            let mode = req.mode;
            let is_local = matches!(req.source, ImportSource::LocalPath { .. });
            let owner = owner_key(session_id);
            let importer = self.importer.clone();

            if !is_local {
                let plan = tokio::task::spawn_blocking(move || importer.create_plan(&owner, req))
                    .await
                    .map_err(|_| internal_worker_error())??;
                self.record_diff(&plan.diff);
                if mode == ImportMode::Setup {
                    self.set_wizard_plan(session_id, Some(plan.id));
                }
                let mut op = new_op(OperationKind::Plan, OperationStage::Done);
                op.status = OperationStatus::Succeeded;
                op.finished_at = Some(crate::process::now());
                op.result.plan_id = Some(plan.id);
                self.events.publish_operation(op.clone());
                return Ok(op);
            }

            let op = new_op(OperationKind::Plan, OperationStage::Detecting);
            self.events.publish_operation(op.clone());
            let events = self.events.clone();
            let last_diff = self.last_diff.clone();
            let tracked = op.clone();
            let wizard_handle =
                self.wizard_plan_setter((mode == ImportMode::Setup).then_some(session_id));
            tokio::spawn(async move {
                let res = tokio::task::spawn_blocking(move || importer.create_plan(&owner, req))
                    .await
                    .map_err(|_| internal_worker_error())
                    .and_then(|r| r);
                match res {
                    Ok(plan) => {
                        if !plan.diff.is_empty() {
                            *lock(&last_diff) = plan.diff.clone();
                        }
                        wizard_handle(plan.id);
                        finish_op_ok(
                            &events,
                            tracked,
                            OperationResult {
                                plan_id: Some(plan.id),
                                ..Default::default()
                            },
                        );
                    }
                    Err(err) => finish_op_err(&events, tracked, err),
                }
            });
            Ok(op)
        })
    }

    fn get_import_plan(&self, session_id: SessionId, id: Uuid) -> BackendFuture<'_, ImportPlan> {
        let result = self.importer.get(&owner_key(session_id), id);
        if let Ok(plan) = &result {
            self.record_diff(&plan.diff);
        }
        Box::pin(async move { result })
    }

    fn claim_import_plan(
        &self,
        session_id: SessionId,
        id: Uuid,
        token: String,
    ) -> BackendFuture<'_, ImportPlan> {
        let result = (|| {
            let plan = self.importer.claim(&owner_key(session_id), id, &token)?;
            self.record_diff(&plan.diff);
            if plan.mode == ImportMode::Setup && !self.is_setup_complete()? {
                self.set_wizard_plan(session_id, Some(plan.id));
            }
            Ok(plan)
        })();
        Box::pin(async move { result })
    }

    fn patch_import_plan(
        &self,
        session_id: SessionId,
        id: Uuid,
        req: PlanPatchRequest,
    ) -> BackendFuture<'_, Operation> {
        Box::pin(async move {
            self.ensure_recovered()?;
            let owner = owner_key(session_id);
            let current = self.importer.get(&owner, id)?;
            check_plan_version(&current, req.version)?;
            if !matches!(
                current.status,
                ImportStatus::SelectRoot | ImportStatus::Blocked
            ) {
                return Err(AppError::new(
                    "STATE_CONFLICT",
                    "当前计划状态不支持修改根目录或重复项选择",
                ));
            }

            let op = new_op(OperationKind::Plan, OperationStage::Detecting);
            self.events.publish_operation(op.clone());
            let importer = self.importer.clone();
            let events = self.events.clone();
            let last_diff = self.last_diff.clone();
            let tracked = op.clone();
            tokio::spawn(async move {
                let res = tokio::task::spawn_blocking(move || importer.patch(&owner, id, req))
                    .await
                    .map_err(|_| internal_worker_error())
                    .and_then(|r| r);
                match res {
                    Ok(plan) => {
                        if !plan.diff.is_empty() {
                            *lock(&last_diff) = plan.diff.clone();
                        }
                        finish_op_ok(
                            &events,
                            tracked,
                            OperationResult {
                                plan_id: Some(plan.id),
                                ..Default::default()
                            },
                        );
                    }
                    Err(err) => finish_op_err(&events, tracked, err),
                }
            });
            Ok(op)
        })
    }

    fn put_import_file(
        &self,
        session_id: SessionId,
        id: Uuid,
        file_id: String,
        content_len: Option<u64>,
        body_stream: UploadStream,
    ) -> BackendFuture<'_, UploadReceipt> {
        Box::pin(async move {
            self.ensure_recovered()?;
            let owner = owner_key(session_id);
            let receipt = self
                .importer
                .put_file(&owner, id, &file_id, content_len, body_stream)
                .await?;
            Ok(UploadReceipt {
                file: receipt.file,
                already_received: receipt.repeated,
            })
        })
    }

    fn inspect_import_plan(
        &self,
        session_id: SessionId,
        id: Uuid,
        version: Seq,
    ) -> BackendFuture<'_, Operation> {
        Box::pin(async move {
            self.ensure_recovered()?;
            let owner = owner_key(session_id);
            let current = self.importer.get(&owner, id)?;
            check_plan_version(&current, version)?;
            if current.status != ImportStatus::AwaitUpload
                || current.required.iter().any(|file| !file.received)
            {
                return Err(AppError::new(
                    "STATE_CONFLICT",
                    "仅在待上传文件全部接收后可执行权威检查",
                ));
            }

            let op = new_op(OperationKind::Inspect, OperationStage::Validating);
            self.events.publish_operation(op.clone());
            let importer = self.importer.clone();
            let events = self.events.clone();
            let last_diff = self.last_diff.clone();
            let tracked = op.clone();
            tokio::spawn(async move {
                let res =
                    tokio::task::spawn_blocking(move || importer.inspect(&owner, id, version))
                        .await
                        .map_err(|_| internal_worker_error())
                        .and_then(|r| r);
                match res {
                    Ok(plan) => {
                        if !plan.diff.is_empty() {
                            *lock(&last_diff) = plan.diff.clone();
                        }
                        finish_op_ok(
                            &events,
                            tracked,
                            OperationResult {
                                plan_id: Some(plan.id),
                                ..Default::default()
                            },
                        );
                    }
                    Err(err) => finish_op_err(&events, tracked, err),
                }
            });
            Ok(op)
        })
    }

    fn delete_import_plan(&self, session_id: SessionId, id: Uuid) -> BackendFuture<'_, ()> {
        let result = (|| {
            self.importer.cancel(&owner_key(session_id), id)?;
            let mut wizard = lock(&self.wizard);
            if let Some(entry) = wizard.get_mut(&session_id)
                && entry.plan_id == Some(id)
            {
                entry.plan_id = None;
                entry.runtime_op_id = None;
            }
            Ok(())
        })();
        Box::pin(async move { result })
    }

    fn setup_runtime(
        &self,
        session_id: SessionId,
        req: SetupRuntimeRequest,
    ) -> BackendFuture<'_, Operation> {
        Box::pin(async move {
            self.ensure_recovered()?;
            if !req.eula_accepted {
                return Err(AppError::new("EULA_REQUIRED", "请先同意 Minecraft EULA"));
            }
            if self.is_setup_complete()? {
                return Err(self.state_conflict("服务端已完成首次配置"));
            }
            let owner = owner_key(session_id);
            let plan = self.importer.get(&owner, req.plan_id)?;
            check_plan_version(&plan, req.version)?;
            if plan.mode != ImportMode::Setup || plan.status != ImportStatus::Ready {
                return Err(self.state_conflict("首装计划尚未准备就绪"));
            }

            let op =
                self.begin_exclusive_op(OperationKind::PrepareRuntime, OperationStage::Validating)?;
            self.set_wizard_plan(session_id, Some(req.plan_id));
            self.set_wizard_runtime_op(session_id, Some(op.id));

            let importer = self.importer.clone();
            let events = self.events.clone();
            let app_active = self.app_active_op.clone();
            let tracked = op.clone();
            tokio::spawn(async move {
                let _release = ActiveOpRelease(app_active);
                let mut emitter = ProgressEmitter::new(events.clone(), tracked.clone());
                let log_events = events.clone();
                let op_id = tracked.id;
                let res = importer
                    .prepare_runtime(
                        &owner,
                        req.plan_id,
                        req.version,
                        req.eula_accepted,
                        |stage, completed, total| emitter.update(stage, completed, total),
                        |stream, line| {
                            log_events.push_line(
                                LogSource::Installer,
                                stream,
                                None,
                                Some(op_id),
                                line.as_bytes(),
                            );
                        },
                    )
                    .await;
                let latest = emitter.into_operation();
                match res {
                    Ok(metrics) => finish_op_ok(
                        &events,
                        latest,
                        OperationResult {
                            plan_id: Some(req.plan_id),
                            reused_files: Some(metrics.reused_files),
                            reused_bytes: Some(metrics.reused_bytes),
                            downloaded_bytes: Some(metrics.downloaded_bytes),
                            ..Default::default()
                        },
                    ),
                    Err(err) => finish_op_err(&events, latest, err),
                }
            });
            Ok(op)
        })
    }

    fn commit_setup(
        &self,
        session_id: SessionId,
        req: SetupRequest,
    ) -> BackendFuture<'_, Operation> {
        Box::pin(async move {
            self.ensure_recovered()?;
            if !req.eula_accepted {
                return Err(AppError::new("EULA_REQUIRED", "请先同意 Minecraft EULA"));
            }
            req.settings.game.validate()?;
            if self.is_setup_complete()? {
                return Err(self.state_conflict("服务端已完成首次配置"));
            }
            let owner = owner_key(session_id);
            let plan = self.importer.get(&owner, req.plan_id)?;
            check_plan_version(&plan, req.version)?;
            if plan.mode != ImportMode::Setup || plan.status != ImportStatus::Ready {
                return Err(self.state_conflict("首装计划尚未准备就绪"));
            }
            self.record_diff(&plan.diff);
            self.ensure_web_config_seeded()?;

            let op = self.begin_exclusive_op(OperationKind::Setup, OperationStage::Validating)?;
            let importer = self.importer.clone();
            let supervisor = self.supervisor.clone();
            let events = self.events.clone();
            let app_active = self.app_active_op.clone();
            let wizard_clear = self.wizard_clearer(session_id);
            let start_after = req.start_after_setup.unwrap_or(false);
            let tracked = op.clone();

            tokio::spawn(async move {
                let mut emitter = ProgressEmitter::new(events.clone(), tracked.clone());
                let log_events = events.clone();
                let op_id = tracked.id;
                let setup_res = importer
                    .apply_setup(
                        &owner,
                        req.plan_id,
                        req.version,
                        req.eula_accepted,
                        req.settings,
                        |stage, completed, total| emitter.update(stage, completed, total),
                        |stream, line| {
                            log_events.push_line(
                                LogSource::Installer,
                                stream,
                                None,
                                Some(op_id),
                                line.as_bytes(),
                            );
                        },
                    )
                    .await;

                // Release app_active_op before delegating to Supervisor::start so
                // Supervisor can acquire operation_lock cleanly.
                *lock(&app_active) = None;
                let mut latest = emitter.into_operation();

                match setup_res {
                    Ok(result) => {
                        wizard_clear();
                        let _ = supervisor.refresh_config().await;
                        if !start_after {
                            finish_op_ok(&events, latest, result);
                            return;
                        }
                        latest.stage = OperationStage::Boot;
                        latest.result = result.clone();
                        events.publish_operation(latest.clone());

                        match supervisor.start().await {
                            Ok(start_op) => {
                                let finished = wait_supervisor_op(&supervisor, start_op.id).await;
                                latest.stage = OperationStage::Done;
                                latest.finished_at = Some(crate::process::now());
                                latest.result = result;
                                match finished.status {
                                    OperationStatus::Succeeded => {
                                        latest.status = OperationStatus::Succeeded;
                                    }
                                    OperationStatus::Cancelled => {
                                        latest.status = OperationStatus::Cancelled;
                                    }
                                    _ => {
                                        latest.status = OperationStatus::Failed;
                                        latest.error = finished.error;
                                    }
                                }
                                events.publish_operation(latest);
                            }
                            Err(err) => {
                                latest.result = result;
                                finish_op_err(&events, latest, err);
                            }
                        }
                    }
                    Err(err) => finish_op_err(&events, latest, err),
                }
            });

            Ok(op)
        })
    }

    fn commit_update(
        &self,
        session_id: SessionId,
        req: PlanVersionRequest,
    ) -> BackendFuture<'_, Operation> {
        Box::pin(async move {
            self.ensure_recovered()?;
            if !self.is_setup_complete()? {
                return Err(self.state_conflict("请先完成首启配置再执行受管更新"));
            }
            let phase = self.supervisor.state().phase;
            if !matches!(phase, ServerPhase::Stopped | ServerPhase::CrashLocked) {
                return Err(self.state_conflict("受管更新要求服务器处于停止状态"));
            }
            let owner = owner_key(session_id);
            let plan = self.importer.get(&owner, req.plan_id)?;
            check_plan_version(&plan, req.version)?;
            if plan.mode != ImportMode::Update || plan.status != ImportStatus::Ready {
                return Err(self.state_conflict("更新计划尚未准备就绪"));
            }
            self.record_diff(&plan.diff);

            let op = self.begin_exclusive_op(OperationKind::Update, OperationStage::PreSnapshot)?;
            let importer = self.importer.clone();
            let supervisor = self.supervisor.clone();
            let events = self.events.clone();
            let app_active = self.app_active_op.clone();
            let tracked = op.clone();

            tokio::spawn(async move {
                let _release = ActiveOpRelease(app_active);
                let res = importer
                    .apply_update(&owner, req.plan_id, req.version, || {
                        supervisor.state().phase
                    })
                    .await;
                match res {
                    Ok(result) => finish_op_ok(&events, tracked, result),
                    Err(err) => finish_op_err(&events, tracked, err),
                }
            });
            Ok(op)
        })
    }

    fn start_server(&self) -> BackendFuture<'_, Operation> {
        Box::pin(async move {
            self.ensure_no_app_op()?;
            self.supervisor.start().await
        })
    }

    fn stop_server(&self) -> BackendFuture<'_, Operation> {
        Box::pin(async move {
            self.ensure_no_app_op()?;
            self.supervisor.stop().await
        })
    }

    fn restart_server(&self) -> BackendFuture<'_, Operation> {
        Box::pin(async move {
            self.ensure_no_app_op()?;
            self.supervisor.restart().await
        })
    }

    fn prepare_force_stop(
        &self,
        session_id: SessionId,
        run_id: Uuid,
    ) -> BackendFuture<'_, ConfirmToken> {
        Box::pin(async move {
            self.supervisor
                .prepare_force_stop(session_id.0, run_id)
                .await
        })
    }

    fn confirm_force_stop(
        &self,
        session_id: SessionId,
        run_id: Uuid,
        token: String,
    ) -> BackendFuture<'_, Operation> {
        Box::pin(async move {
            self.supervisor
                .confirm_force_stop(session_id.0, run_id, token)
                .await
        })
    }

    fn resume_saves(&self, run_id: Uuid) -> BackendFuture<'_, Operation> {
        Box::pin(async move {
            self.ensure_no_app_op()?;
            self.supervisor.resume_saves(run_id).await
        })
    }

    fn submit_command(&self, command: String) -> BackendFuture<'_, CommandReceipt> {
        Box::pin(async move {
            self.ensure_no_app_op()?;
            self.supervisor.command(command).await
        })
    }

    fn query_console(&self, query: ConsoleQuery) -> BackendFuture<'_, ConsolePage> {
        let result = self.supervisor.query_console(&query);
        Box::pin(async move { result })
    }

    fn get_operation(&self, id: Uuid) -> BackendFuture<'_, Operation> {
        let result = self
            .events
            .operation(id)
            .ok_or_else(|| AppError::new("NOT_FOUND", "未找到请求的操作记录"));
        Box::pin(async move { result })
    }

    fn list_backups(&self, kind: Option<BackupKind>) -> BackendFuture<'_, BackupList> {
        let paths = self.paths.clone();
        Box::pin(async move {
            let items = tokio::task::spawn_blocking(move || read_all_backups(&paths, kind))
                .await
                .map_err(|_| internal_worker_error())??;
            Ok(BackupList { items })
        })
    }

    fn create_backup(&self, req: BackupRequest) -> BackendFuture<'_, Operation> {
        Box::pin(async move {
            self.ensure_no_app_op()?;
            self.supervisor.backup(req.mode, req.label).await
        })
    }

    fn restore_backup(&self, id: Uuid) -> BackendFuture<'_, Operation> {
        Box::pin(async move {
            self.ensure_no_app_op()?;
            let world_meta = self.paths.world_backups.join(format!("{id}.json"));
            let update_meta = self.paths.update_backups.join(format!("{id}.json"));
            check_no_links(&world_meta)?;
            check_no_links(&update_meta)?;

            if world_meta.try_exists()? {
                return self.supervisor.restore_world_backup(id).await;
            }
            if !update_meta.try_exists()? {
                return Err(AppError::new("NOT_FOUND", "未找到指定的备份归档"));
            }

            let phase = self.supervisor.state().phase;
            if !matches!(phase, ServerPhase::Stopped | ServerPhase::CrashLocked) {
                return Err(self.state_conflict("受管更新回滚要求服务器处于停止状态"));
            }
            let current = ManagedManifest::load(&self.paths.manifest)?;
            if current.last_update_id != Some(id) {
                return Err(AppError::new(
                    "STATE_CONFLICT",
                    "仅可回滚直接前一版受管更新",
                ));
            }

            let op =
                self.begin_exclusive_op(OperationKind::UpdateRestore, OperationStage::Restore)?;
            let importer = self.importer.clone();
            let supervisor = self.supervisor.clone();
            let events = self.events.clone();
            let app_active = self.app_active_op.clone();
            let tracked = op.clone();
            tokio::spawn(async move {
                let _release = ActiveOpRelease(app_active);
                let res = importer
                    .rollback_update(id, || supervisor.state().phase)
                    .await;
                match res {
                    Ok(result) => finish_op_ok(&events, tracked, result),
                    Err(err) => finish_op_err(&events, tracked, err),
                }
            });
            Ok(op)
        })
    }

    fn create_diagnostics(&self) -> BackendFuture<'_, Operation> {
        let context = DiagnosticContext {
            manifest_diff: lock(&self.last_diff).clone(),
            ..Default::default()
        };
        Box::pin(async move { self.supervisor.export_diag(context).await })
    }

    fn open_diagnostics_file(
        &self,
        _session_id: SessionId,
        id: Uuid,
    ) -> BackendFuture<'_, tokio::fs::File> {
        let paths = self.paths.clone();
        Box::pin(async move {
            let file = tokio::task::spawn_blocking(move || open_diagnostic(&paths, id))
                .await
                .map_err(|_| internal_worker_error())??;
            Ok(tokio::fs::File::from_std(file))
        })
    }

    fn subscribe_ws(&self, after_seq: Option<Seq>) -> BackendFuture<'_, WsSubscription> {
        let result = (|| {
            let sub = self.events.subscribe(after_seq, None)?;
            let hello = WsHelloPayload::try_from(sub.hello)?;
            Ok(WsSubscription {
                hello,
                replay: sub.replay,
                live: sub.receiver,
            })
        })();
        Box::pin(async move { result })
    }
}

impl AppState {
    fn wizard_plan_setter(&self, session: Option<SessionId>) -> Box<dyn FnOnce(Uuid) + Send> {
        let Some(session_id) = session else {
            return Box::new(|_| {});
        };
        let wizard = self.wizard.clone();
        Box::new(move |plan_id| {
            let mut map = lock(&wizard);
            let entry = map.entry(session_id).or_default();
            if entry.plan_id != Some(plan_id) {
                entry.plan_id = Some(plan_id);
                entry.runtime_op_id = None;
            }
        })
    }

    fn wizard_clearer(&self, session_id: SessionId) -> Box<dyn FnOnce() + Send> {
        let wizard = self.wizard.clone();
        Box::new(move || {
            lock(&wizard).remove(&session_id);
        })
    }
}

struct ActiveOpRelease(Arc<Mutex<Option<Uuid>>>);

impl Drop for ActiveOpRelease {
    fn drop(&mut self) {
        *lock(&self.0) = None;
    }
}

struct ProgressEmitter {
    events: EventHub,
    operation: Operation,
    last_emit: Instant,
}

impl ProgressEmitter {
    fn new(events: EventHub, operation: Operation) -> Self {
        Self {
            events,
            operation,
            last_emit: Instant::now()
                .checked_sub(PROGRESS_EMIT_INTERVAL)
                .unwrap_or_else(Instant::now),
        }
    }

    fn update(&mut self, stage: OperationStage, completed: u64, total: Option<u64>) {
        let stage_changed = self.operation.stage != stage;
        let finished_chunk = total.is_some_and(|t| t > 0 && completed >= t);
        self.operation.stage = stage;
        self.operation.completed_bytes = completed;
        self.operation.total_bytes = total;
        let now = Instant::now();
        if stage_changed
            || finished_chunk
            || now.duration_since(self.last_emit) >= PROGRESS_EMIT_INTERVAL
        {
            self.last_emit = now;
            self.events.publish_operation(self.operation.clone());
        }
    }

    fn into_operation(self) -> Operation {
        self.operation
    }
}

async fn wait_supervisor_op(supervisor: &Supervisor, op_id: Uuid) -> Operation {
    loop {
        if let Some(op) = supervisor.operation(op_id)
            && matches!(
                op.status,
                OperationStatus::Succeeded | OperationStatus::Failed | OperationStatus::Cancelled
            )
        {
            return op;
        }
        tokio::time::sleep(Duration::from_millis(25)).await;
    }
}

fn owner_key(session_id: SessionId) -> String {
    session_id.0.to_string()
}

fn new_op(kind: OperationKind, stage: OperationStage) -> Operation {
    Operation {
        id: Uuid::new_v4(),
        kind,
        status: OperationStatus::Running,
        stage,
        completed_bytes: 0,
        total_bytes: None,
        started_at: Some(crate::process::now()),
        finished_at: None,
        error: None,
        result: OperationResult::default(),
    }
}

fn finish_op_ok(events: &EventHub, mut op: Operation, result: OperationResult) {
    op.status = OperationStatus::Succeeded;
    op.stage = OperationStage::Done;
    op.finished_at = Some(crate::process::now());
    op.result = result;
    events.publish_operation(op);
}

fn finish_op_err(events: &EventHub, mut op: Operation, error: AppError) {
    op.status = OperationStatus::Failed;
    op.stage = OperationStage::Done;
    op.finished_at = Some(crate::process::now());
    op.error = Some(error.into_response(op.id));
    events.publish_operation(op);
}

fn validate_import_mode(setup_complete: bool, mode: ImportMode) -> AppResult<()> {
    match (setup_complete, mode) {
        (true, ImportMode::Setup) => Err(AppError::new(
            "STATE_CONFLICT",
            "服务端已完成首装，请使用受管更新模式",
        )),
        (false, ImportMode::Update) => Err(AppError::new(
            "STATE_CONFLICT",
            "服务端尚未完成首装，请先完成首启向导",
        )),
        _ => Ok(()),
    }
}

fn preflight_plan_source(paths: &DataPaths, source: &ImportSource) -> AppResult<()> {
    match source {
        ImportSource::LocalPath { path } => {
            let resolved = normalize_absolute(Path::new(path))?;
            paths.ensure_import_disjoint(&resolved)?;
            check_no_links(&resolved)?;
            if !resolved.try_exists()? {
                return Err(AppError::new("INVALID_PATH", "指定的本地导入路径不存在")
                    .with_paths(vec![path.clone()]));
            }
            if !resolved.is_dir() {
                open_regular_path(&resolved)?;
            }
            Ok(())
        }
        ImportSource::UploadZip { name, size_bytes } => {
            if *size_bytes > crate::importer::zip::MAX_ARCHIVE {
                return Err(AppError::new(
                    "IMPORT_LIMIT",
                    "上传归档超过 16 GiB 大小上限",
                ));
            }
            crate::core::paths::validate_relative_path(name)?;
            if name.contains('/') || !name.to_ascii_lowercase().ends_with(".zip") {
                return Err(AppError::new("BAD_REQUEST", "上传归档文件名须以 .zip 结尾"));
            }
            Ok(())
        }
        ImportSource::BrowserTree { .. } => Ok(()),
    }
}

fn check_plan_version(plan: &ImportPlan, version: Seq) -> AppResult<()> {
    if plan.version == version {
        return Ok(());
    }
    let mut error = AppError::new("STALE_PLAN", "导入计划版本已更改");
    error.details.current_revision = Some(plan.version);
    Err(error)
}

fn read_game_settings(server_dir: &Path) -> AppResult<GameSettings> {
    let props_path = server_dir.join("server.properties");
    check_no_links(&props_path)?;
    if !props_path.try_exists()? {
        return Ok(GameSettings::default());
    }
    let props = Properties::load(&props_path)?;
    let defaults = GameSettings::default();
    let server_port = props
        .get("server-port")
        .and_then(|v| v.parse::<u16>().ok())
        .filter(|&p| p != 0)
        .unwrap_or(defaults.server_port);
    let mut motd: String = props
        .get("motd")
        .unwrap_or(&defaults.motd)
        .chars()
        .filter(|c| !c.is_control())
        .collect();
    if motd.len() > 256 {
        motd.truncate(motd.floor_char_boundary(256));
    }
    let max_players = props
        .get("max-players")
        .and_then(|v| v.parse::<u32>().ok())
        .map_or(defaults.max_players, |n| n.clamp(1, 100));
    let view_distance = props
        .get("view-distance")
        .and_then(|v| v.parse::<u32>().ok())
        .map_or(defaults.view_distance, |n| n.clamp(2, 16));
    let simulation_distance = props
        .get("simulation-distance")
        .and_then(|v| v.parse::<u32>().ok())
        .map_or(defaults.simulation_distance, |n| n.clamp(2, 12));
    let difficulty = match props.get("difficulty") {
        Some("peaceful" | "0") => Difficulty::Peaceful,
        Some("easy" | "1") => Difficulty::Easy,
        Some("hard" | "3") => Difficulty::Hard,
        _ => Difficulty::Normal,
    };
    let online_mode = props
        .get("online-mode")
        .map_or(defaults.online_mode, |v| !v.eq_ignore_ascii_case("false"));
    Ok(GameSettings {
        server_port,
        motd,
        max_players,
        view_distance,
        simulation_distance,
        difficulty,
        online_mode,
    })
}

fn read_all_backups(paths: &DataPaths, kind: Option<BackupKind>) -> AppResult<Vec<BackupEntry>> {
    let mut items = Vec::new();
    if matches!(kind, None | Some(BackupKind::World)) {
        items.extend(list_world_backups(paths)?);
    }
    if matches!(kind, None | Some(BackupKind::Update)) {
        items.extend(list_update_backups(paths)?);
    }
    items.sort_by(|a, b| {
        b.created_at
            .cmp(&a.created_at)
            .then_with(|| a.id.cmp(&b.id))
    });
    Ok(items)
}

fn list_update_backups(paths: &DataPaths) -> AppResult<Vec<BackupEntry>> {
    check_no_links(&paths.update_backups)?;
    if !paths.update_backups.try_exists()? {
        return Ok(Vec::new());
    }
    let current = ManagedManifest::load(&paths.manifest)?;
    let mut entries = Vec::new();
    for item in fs::read_dir(&paths.update_backups)? {
        let path = item?.path();
        if path.extension().and_then(|ext| ext.to_str()) != Some("json") {
            continue;
        }
        let Some(id) = path
            .file_stem()
            .and_then(|stem| stem.to_str())
            .and_then(|stem| Uuid::parse_str(stem).ok())
        else {
            continue;
        };
        let Ok(meta_file) = open_regular_path(&path) else {
            continue;
        };
        let Ok(mut entry) = serde_json::from_reader::<_, BackupEntry>(
            meta_file.take(crate::importer::zip::MAX_METADATA),
        ) else {
            continue;
        };
        if entry.id != id || entry.kind != BackupKind::Update || !valid_sha256(&entry.sha256) {
            continue;
        }
        let archive_path = paths.update_backups.join(format!("{id}.zip"));
        let archive_ok = open_regular_path(&archive_path)
            .and_then(|file| Ok(file.metadata()?.len() == entry.size_bytes))
            .unwrap_or(false);
        entry.restorable = entry.restorable && archive_ok && current.last_update_id == Some(id);
        entries.push(entry);
    }
    Ok(entries)
}

fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex
        .lock()
        .unwrap_or_else(std::sync::PoisonError::into_inner)
}

fn internal_worker_error() -> AppError {
    AppError::new("INTERNAL", "后台工作线程执行中断")
}
