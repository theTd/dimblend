use std::collections::{HashMap, VecDeque};
use std::ffi::OsString;
use std::io;
use std::net::TcpListener;
use std::path::{Path, PathBuf};
use std::sync::{
    Arc, Mutex, OnceLock,
    atomic::{AtomicBool, Ordering},
};
use std::time::Duration;

use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD};
use rand::{TryRngCore, rngs::OsRng};
use regex::Regex;
use subtle::ConstantTimeEq;
use tokio::{
    io::{AsyncBufReadExt, AsyncRead, AsyncReadExt, AsyncWriteExt, BufReader},
    process::{ChildStdin, Command},
    sync::{Mutex as AsyncMutex, OwnedMutexGuard, mpsc, oneshot},
    task::JoinHandle,
    time::{Instant, MissedTickBehavior, interval, timeout},
};
use uuid::Uuid;

use crate::core::{
    config::{LauncherConfig, compute_heap_policy},
    error::{AppError, AppResult},
    guardrails::Guardrails,
    paths::{DataPaths, open_regular_path},
    properties::{Properties, read_eula},
    txn::recover_journals,
    types::*,
};

use super::{
    backup,
    console::{EventHub, MAX_LINE_BYTES, line_text},
    diag, errors, platform,
};

const ENVIRONMENT_OVERRIDES: &[&str] = &[
    "CLASSPATH",
    "MOD_CLASSES",
    "JAVA_TOOL_OPTIONS",
    "JDK_JAVA_OPTIONS",
    "_JAVA_OPTIONS",
];
const MIB: u64 = 1024 * 1024;

#[derive(Clone)]
pub struct Timings {
    pub boot: Duration,
    pub save_ack: Duration,
    pub stop: Duration,
    pub force_confirmation: Duration,
    pub crash_window: Duration,
    pub crash_delays: [Duration; 2],
    pub freeze_ack: Duration,
    pub flush_ack: Duration,
    pub resume_ack: Duration,
    pub hot_backup: Duration,
    pub stdin: Duration,
    pub poll: Duration,
}

impl Default for Timings {
    fn default() -> Self {
        Self {
            boot: Duration::from_secs(480),
            save_ack: Duration::from_secs(60),
            stop: Duration::from_secs(180),
            force_confirmation: Duration::from_secs(60),
            crash_window: Duration::from_secs(600),
            crash_delays: [Duration::from_secs(10), Duration::from_secs(30)],
            freeze_ack: Duration::from_secs(15),
            flush_ack: Duration::from_secs(120),
            resume_ack: Duration::from_secs(15),
            hot_backup: Duration::from_secs(300),
            stdin: Duration::from_secs(5),
            poll: Duration::from_millis(25),
        }
    }
}

#[derive(Clone, Debug)]
pub struct LaunchSpec {
    pub program: PathBuf,
    pub args: Vec<OsString>,
    pub env: Vec<(OsString, OsString)>,
    pub java_source: Option<diag::JavaSource>,
}

impl LaunchSpec {
    pub fn new(program: impl Into<PathBuf>) -> Self {
        Self {
            program: program.into(),
            args: Vec::new(),
            env: Vec::new(),
            java_source: None,
        }
    }

    pub fn arg(mut self, argument: impl Into<OsString>) -> Self {
        self.args.push(argument.into());
        self
    }

    fn command(&self, server: &Path) -> Command {
        let mut command = Command::new(&self.program);
        command
            .current_dir(server)
            .args(&self.args)
            .envs(self.env.iter().cloned());
        for name in ENVIRONMENT_OVERRIDES {
            command.env_remove(name);
        }
        command
    }
}

/// Preflight and command preparation run on a blocking worker.
pub trait LaunchBuilder: Send + Sync + 'static {
    fn build(&self, paths: &DataPaths, config: &LauncherConfig) -> AppResult<LaunchSpec>;
}

impl<F> LaunchBuilder for F
where
    F: Fn(&DataPaths, &LauncherConfig) -> AppResult<LaunchSpec> + Send + Sync + 'static,
{
    fn build(&self, paths: &DataPaths, config: &LauncherConfig) -> AppResult<LaunchSpec> {
        self(paths, config)
    }
}

/// The callback validates the production recipe and writes fresh JVM arguments.
pub struct ProductionLaunch<F>(pub F);

impl<F> LaunchBuilder for ProductionLaunch<F>
where
    F: Fn(&Path, u64) -> AppResult<()> + Send + Sync + 'static,
{
    fn build(&self, paths: &DataPaths, config: &LauncherConfig) -> AppResult<LaunchSpec> {
        if !read_eula(&paths.server.join("eula.txt"))? {
            return Err(AppError::new("EULA_REQUIRED", "请确认 Minecraft EULA"));
        }
        let properties = Properties::load(&paths.server.join("server.properties"))?;
        Guardrails::verify(&properties)?;
        let port: u16 = properties
            .get("server-port")
            .unwrap_or("25565")
            .parse()
            .ok()
            .filter(|port| *port != 0)
            .ok_or_else(|| {
                AppError::new("INVALID_SETTINGS", "游戏端口不在允许范围内")
                    .with_field("server_port")
            })?;
        let server_ip = properties
            .get("server-ip")
            .filter(|ip| !ip.is_empty())
            .unwrap_or("0.0.0.0");
        let ip: std::net::IpAddr = server_ip.parse().map_err(|_| {
            AppError::new("INVALID_SETTINGS", "游戏监听地址必须为空或为 IP 地址")
                .with_field("server_ip")
        })?;
        let socket = TcpListener::bind((ip, port)).map_err(|error| {
            if error.kind() == io::ErrorKind::AddrInUse {
                AppError::new("PORT_IN_USE", format!("游戏端口 {port} 已占用"))
                    .with_field("server_port")
            } else {
                error.into()
            }
        })?;
        let mut system = sysinfo::System::new();
        system.refresh_memory();
        let (total, available) = crate::core::effective_system_memory(&system);
        compute_heap_policy(total / MIB, available / MIB).validate_ram(config.server.ram_mib)?;
        backup::check_backup_space(&paths.server, 0)?;
        let (program, source) = find_java(paths, config)?;
        (self.0)(&paths.server, config.server.ram_mib)?;
        open_regular_path(&paths.server.join("server.args"))?;
        drop(socket);
        let mut spec = LaunchSpec::new(program).arg("@server.args");
        spec.java_source = Some(source);
        Ok(spec)
    }
}

fn production_argfile(server: &Path, ram: u64) -> AppResult<()> {
    let runtime = crate::importer::jvm_args::production_runtime(server)?;
    crate::importer::jvm_args::write_argfile(server, &runtime, ram)?;
    Ok(())
}

fn find_java(paths: &DataPaths, config: &LauncherConfig) -> AppResult<(PathBuf, diag::JavaSource)> {
    use diag::JavaSource::*;
    let name = if cfg!(windows) { "java.exe" } else { "java" };
    let mut candidates = Vec::new();
    if let Some(path) = &config.server.java_path {
        if let Ok(path) = std::path::absolute(path) {
            candidates.push((path, Configured));
        }
    } else {
        candidates.push((paths.java.join("bin").join(name), Portable));
        if let Some(home) = std::env::var_os("JAVA_HOME") {
            candidates.push((PathBuf::from(home).join("bin").join(name), JavaHome));
        }
        if let Some(path) = std::env::var_os("PATH") {
            candidates.extend(
                std::env::split_paths(&path)
                    .filter(|path| path.is_absolute())
                    .map(|path| (path.join(name), Path)),
            );
        }
        if cfg!(windows) {
            if let Some(programs) = std::env::var_os("ProgramFiles") {
                let programs = PathBuf::from(programs);
                candidates.push((programs.join("Java/jdk-21/bin").join(name), System));
                java_directories(&programs.join("Eclipse Adoptium"), name, &mut candidates);
            }
        } else {
            java_directories(std::path::Path::new("/usr/lib/jvm"), name, &mut candidates);
        }
    }
    let mut probed = std::collections::HashSet::new();
    for (path, source) in candidates {
        if matches!(source, Portable) && open_regular_path(&path).is_err() {
            continue;
        }
        let Ok(path) = path.canonicalize() else {
            continue;
        };
        if path.is_file()
            && probed.insert(path.clone())
            && tokio::runtime::Handle::current().block_on(probe_java(&path, &paths.server))
        {
            return Ok((path, source));
        }
    }
    Err(AppError::new(
        "JAVA21_REQUIRED",
        "未找到可用的 64 位 Java 21",
    ))
}

fn java_directories(root: &Path, name: &str, candidates: &mut Vec<(PathBuf, diag::JavaSource)>) {
    if let Ok(entries) = std::fs::read_dir(root) {
        for entry in entries.flatten() {
            if entry.file_name().to_string_lossy().contains("21") {
                candidates.push((
                    entry.path().join("bin").join(name),
                    diag::JavaSource::System,
                ));
            }
        }
    }
}

async fn probe_java(program: &Path, directory: &Path) -> bool {
    let spec = LaunchSpec::new(program)
        .arg("-XshowSettings:properties")
        .arg("-version");
    let Ok(mut process) = platform::spawn_isolated(
        &mut spec.command(directory),
        platform::ProcessKind::Installer,
    ) else {
        return false;
    };
    process.child.stdin.take();
    let mut stdout = process
        .child
        .stdout
        .take()
        .expect("probe stdout")
        .take(128 * 1024);
    let mut stderr = process
        .child
        .stderr
        .take()
        .expect("probe stderr")
        .take(128 * 1024);
    let mut output = Vec::new();
    let mut errors = Vec::new();
    let probe = async {
        tokio::try_join!(
            stdout.read_to_end(&mut output),
            stderr.read_to_end(&mut errors),
            process.child.wait()
        )
        .map(|(_, _, status)| status.success())
    };
    if !matches!(timeout(Duration::from_secs(5), probe).await, Ok(Ok(true))) {
        let _ = process.terminate_process_tree();
        return false;
    }
    output.push(b'\n');
    output.extend(errors);
    let settings = String::from_utf8_lossy(&output);
    let property = |key| {
        settings
            .lines()
            .filter_map(|line| line.split_once('='))
            .find_map(|(name, value)| (name.trim() == key).then(|| value.trim()))
    };
    property("java.specification.version") == Some("21")
        && property("sun.arch.data.model") == Some("64")
        && property("os.arch").is_some_and(|arch| {
            matches!(
                arch.to_ascii_lowercase().as_str(),
                "amd64" | "x86_64" | "x8664"
            )
        })
}

#[derive(Clone)]
pub struct SupervisorOptions {
    pub launch: Arc<dyn LaunchBuilder>,
    pub timings: Timings,
    /// Share with setup, settings and importer commit handlers.
    pub operation_lock: Arc<AsyncMutex<()>>,
}

impl Default for SupervisorOptions {
    fn default() -> Self {
        Self {
            launch: Arc::new(ProductionLaunch(production_argfile)),
            timings: Timings::default(),
            operation_lock: Arc::new(AsyncMutex::new(())),
        }
    }
}

#[derive(Clone)]
pub struct Supervisor {
    paths: Arc<DataPaths>,
    events: EventHub,
    requests: mpsc::Sender<Request>,
    operation_lock: Arc<AsyncMutex<()>>,
}

type Reply<T> = oneshot::Sender<AppResult<T>>;

enum Action {
    Start,
    Stop,
    Restart,
    Force {
        session: Uuid,
        run: Uuid,
        token: String,
    },
    Backup(BackupMode, Option<String>),
    Restore(Uuid),
    Resume(Uuid),
    Diagnostics(diag::DiagnosticContext),
}

enum Request {
    Operation(Action, Reply<Operation>),
    PrepareForce {
        session: Uuid,
        run: Uuid,
        reply: Reply<ConfirmToken>,
    },
    Console(String, Reply<CommandReceipt>),
    Refresh(Reply<ServerState>),
}

impl Supervisor {
    pub fn new(paths: DataPaths, events: EventHub) -> AppResult<Self> {
        Self::with_options(paths, events, SupervisorOptions::default())
    }

    pub fn with_options(
        paths: DataPaths,
        events: EventHub,
        options: SupervisorOptions,
    ) -> AppResult<Self> {
        paths.create_layout()?;
        let paths = Arc::new(paths);
        let (requests, receiver) = mpsc::channel(64);
        let supervisor = Self {
            paths: paths.clone(),
            events: events.clone(),
            requests,
            operation_lock: options.operation_lock.clone(),
        };
        let actor = Actor::new(paths, events, options);
        tokio::spawn(actor.run(receiver));
        Ok(supervisor)
    }

    pub fn events(&self) -> &EventHub {
        &self.events
    }
    pub fn paths(&self) -> &DataPaths {
        &self.paths
    }
    pub fn operation_lock(&self) -> Arc<AsyncMutex<()>> {
        self.operation_lock.clone()
    }

    pub fn state(&self) -> ServerState {
        self.events
            .state()
            .expect("actor publishes initial state before spawning")
    }

    pub fn operation(&self, id: Uuid) -> Option<Operation> {
        self.events.operation(id)
    }
    pub fn query_console(&self, query: &ConsoleQuery) -> AppResult<ConsolePage> {
        self.events.query(query)
    }

    pub async fn refresh_config(&self) -> AppResult<ServerState> {
        self.request(Request::Refresh).await
    }
    pub async fn start(&self) -> AppResult<Operation> {
        self.action(Action::Start).await
    }
    pub async fn stop(&self) -> AppResult<Operation> {
        self.action(Action::Stop).await
    }
    pub async fn restart(&self) -> AppResult<Operation> {
        self.action(Action::Restart).await
    }

    pub async fn prepare_force_stop(&self, session: Uuid, run: Uuid) -> AppResult<ConfirmToken> {
        self.request(|reply| Request::PrepareForce {
            session,
            run,
            reply,
        })
        .await
    }

    pub async fn confirm_force_stop(
        &self,
        session: Uuid,
        run: Uuid,
        token: String,
    ) -> AppResult<Operation> {
        self.action(Action::Force {
            session,
            run,
            token,
        })
        .await
    }

    pub async fn command(&self, command: String) -> AppResult<CommandReceipt> {
        self.request(|reply| Request::Console(command, reply)).await
    }

    pub async fn backup(&self, mode: BackupMode, label: Option<String>) -> AppResult<Operation> {
        self.action(Action::Backup(mode, label)).await
    }

    pub async fn restore_world_backup(&self, id: Uuid) -> AppResult<Operation> {
        self.action(Action::Restore(id)).await
    }
    pub async fn resume_saves(&self, run: Uuid) -> AppResult<Operation> {
        self.action(Action::Resume(run)).await
    }

    pub async fn export_diag(&self, context: diag::DiagnosticContext) -> AppResult<Operation> {
        self.action(Action::Diagnostics(context)).await
    }

    async fn action(&self, action: Action) -> AppResult<Operation> {
        self.request(|reply| Request::Operation(action, reply))
            .await
    }

    async fn request<T>(&self, build: impl FnOnce(Reply<T>) -> Request) -> AppResult<T> {
        let (answer, result) = oneshot::channel();
        self.requests
            .send(build(answer))
            .await
            .map_err(|_| actor_closed())?;
        result.await.map_err(|_| actor_closed())?
    }
}

fn actor_closed() -> AppError {
    AppError::new("INTERNAL", "服务器监督器已关闭")
}

#[derive(Debug, Clone, Copy)]
enum Ack {
    Start,
    Done,
    Saved,
    Stopping,
    Dimensions,
    SaveOff,
    SaveOn,
}

impl Ack {
    fn parse(text: &str) -> Option<Self> {
        static PREFIX: OnceLock<Regex> = OnceLock::new();
        let prefix = PREFIX.get_or_init(|| {
            Regex::new(concat!(
                r"^\[(?:(?:\d{4}-\d{2}-\d{2}|\d{2}[\p{L}\p{N}.]{3,12}\d{4}) )?",
                r"\d{2}:\d{2}:\d{2}(?:[.,]\d{3})?\] ",
                r"\[Server thread/INFO\](?: \[[A-Za-z0-9_.$/: -]+\])?: (?P<message>.*)$"
            ))
            .unwrap()
        });
        let plain = errors::strip_ansi(text);
        let message = prefix.captures(&plain)?.name("message")?.as_str();
        match message {
            "Starting minecraft server version 1.21.1" => Some(Self::Start),
            "Saved the game" => Some(Self::Saved),
            "Stopping server" => Some(Self::Stopping),
            "ThreadedAnvilChunkStorage: All dimensions are saved" | "All dimensions are saved" => {
                Some(Self::Dimensions)
            }
            "Automatic saving is now disabled"
            | "Saving is already turned off"
            | "Automatic saving is already disabled" => Some(Self::SaveOff),
            "Automatic saving is now enabled"
            | "Saving is already turned on"
            | "Automatic saving is already enabled" => Some(Self::SaveOn),
            _ => {
                static DONE: OnceLock<Regex> = OnceLock::new();
                DONE.get_or_init(|| {
                    Regex::new(r#"^Done \([0-9]+(?:\.[0-9]+)?s\)! For help, type "help"$"#).unwrap()
                })
                .is_match(message)
                .then_some(Self::Done)
            }
        }
    }
}

#[derive(Default)]
struct Observation {
    acks: [Seq; 7],
    flushed_dimensions: Seq,
    errors: errors::RunErrors,
    operation: Option<Uuid>,
}

impl Observation {
    fn ack(&self, ack: Ack) -> Seq {
        self.acks[ack as usize]
    }

    fn record(&mut self, text: &str, seq: Seq, truncated: bool) {
        let ready = self.ack(Ack::Done) != 0;
        self.errors.observe(text, seq, ready);
        if !truncated
            && let Some(ack) = Ack::parse(text)
            && (!matches!(ack, Ack::Done) || self.ack(Ack::Start) != 0)
        {
            if matches!(ack, Ack::Saved) {
                self.flushed_dimensions = self.ack(Ack::Dimensions);
            }
            self.acks[ack as usize] = seq;
        }
    }
}

struct Run {
    process: platform::IsolatedChild,
    stdin: Option<ChildStdin>,
    stdout: JoinHandle<bool>,
    stderr: JoinHandle<bool>,
    observation: Arc<Mutex<Observation>>,
    status: Option<std::process::ExitStatus>,
    ready_since: Option<Instant>,
    published_live_error: bool,
}

impl Run {
    fn new(
        mut process: platform::IsolatedChild,
        run_id: Uuid,
        events: EventHub,
        operation: Option<Uuid>,
    ) -> Self {
        let observation = Arc::new(Mutex::new(Observation {
            operation,
            ..Default::default()
        }));
        let stdout = process.child.stdout.take().expect("stdout is piped");
        let stderr = process.child.stderr.take().expect("stderr is piped");
        let stdout = tokio::spawn(drain(
            stdout,
            LogStream::Stdout,
            run_id,
            events.clone(),
            observation.clone(),
        ));
        let stderr = tokio::spawn(drain(
            stderr,
            LogStream::Stderr,
            run_id,
            events,
            observation.clone(),
        ));
        let stdin = process.child.stdin.take();
        Self {
            process,
            stdin,
            stdout,
            stderr,
            observation,
            status: None,
            ready_since: None,
            published_live_error: false,
        }
    }

    fn ack(&self, ack: Ack) -> Seq {
        self.observation.lock().unwrap().ack(ack)
    }

    fn set_operation(&self, operation: Option<Uuid>) {
        self.observation.lock().unwrap().operation = operation;
    }
}

async fn drain(
    pipe: impl AsyncRead + Unpin,
    stream: LogStream,
    run: Uuid,
    events: EventHub,
    observation: Arc<Mutex<Observation>>,
) -> bool {
    let mut reader = BufReader::new(pipe);
    let mut bytes = Vec::with_capacity(1024);
    let mut truncated = false;
    loop {
        let buffer = match reader.fill_buf().await {
            Ok(buffer) => buffer,
            Err(_) => return false,
        };
        let newline = buffer.iter().position(|byte| *byte == b'\n');
        let size = newline.unwrap_or(buffer.len());
        let keep = size.min(MAX_LINE_BYTES + 1 - bytes.len());
        bytes.extend_from_slice(&buffer[..keep]);
        truncated |= keep < size || bytes.len() > MAX_LINE_BYTES;
        let eof = buffer.is_empty();
        reader.consume(size + usize::from(newline.is_some()));
        if newline.is_some() || (eof && !bytes.is_empty()) {
            let text = line_text(&bytes, truncated);
            let mut observed = observation.lock().unwrap();
            let seq = events.push_line_with_truncation(
                LogSource::Server,
                stream,
                Some(run),
                observed.operation,
                &bytes,
                truncated,
            );
            observed.record(&text, seq, truncated || text.len() >= MAX_LINE_BYTES);
            bytes.clear();
            truncated = false;
        }
        if eof {
            return true;
        }
    }
}

struct Confirmation {
    run: Uuid,
    token: String,
    expires: Instant,
}

struct Active {
    operation: Operation,
    failure: Option<AppError>,
    guard: OwnedMutexGuard<()>,
}

enum Flow {
    Idle,
    Boot(Instant),
    SaveStop {
        cursor: Seq,
        deadline: Instant,
    },
    Exit {
        cursor: Seq,
        deadline: Instant,
        sent_stop: bool,
    },
    RestartAt(Instant),
    HotOff {
        cursor: Seq,
        deadline: Instant,
        overall: Instant,
    },
    HotFlush {
        cursor: Seq,
        deadline: Instant,
        overall: Instant,
    },
    HotCopy {
        deadline: Instant,
        cancel: Arc<AtomicBool>,
    },
    HotOn {
        cursor: Seq,
        deadline: Instant,
        archive: AppResult<backup::PendingBackup>,
    },
    Resume {
        cursor: Seq,
        deadline: Instant,
    },
}

enum Work {
    Build(JoinHandle<AppResult<(LaunchSpec, LauncherConfig)>>),
    Cold(JoinHandle<AppResult<BackupEntry>>),
    CheckHot(JoinHandle<AppResult<()>>),
    Hot(JoinHandle<AppResult<backup::PendingBackup>>),
    Publish(JoinHandle<AppResult<BackupEntry>>),
    ValidateRestore(Uuid, JoinHandle<AppResult<()>>),
    Restore(JoinHandle<AppResult<()>>),
}

struct Actor {
    paths: Arc<DataPaths>,
    events: EventHub,
    options: SupervisorOptions,
    config: LauncherConfig,
    state: ServerState,
    active: Option<Active>,
    flow: Flow,
    work: Option<Work>,
    run: Option<Run>,
    crash_times: VecDeque<Instant>,
    recovery_at: Instant,
    confirmations: HashMap<Uuid, Confirmation>,
    forced: bool,
    resume_blocked: bool,
    backup_label: Option<String>,
    restore_id: Option<Uuid>,
    diagnostics: Option<(Operation, JoinHandle<AppResult<Uuid>>)>,
    java_source: Option<diag::JavaSource>,
}

impl Actor {
    fn new(paths: Arc<DataPaths>, events: EventHub, options: SupervisorOptions) -> Self {
        let mut actor = Self {
            paths,
            events,
            options,
            config: LauncherConfig::default(),
            state: ServerState {
                phase: ServerPhase::Unconfigured,
                revision: 0,
                run_id: None,
                pid: None,
                since: super::now(),
                crashes_in_window: 0,
                restart_at: None,
                active_operation_id: None,
                setup_complete: false,
                error: None,
                platform: Platform::default(),
            },
            active: None,
            flow: Flow::Idle,
            work: None,
            run: None,
            crash_times: VecDeque::new(),
            recovery_at: Instant::now(),
            confirmations: HashMap::new(),
            forced: false,
            resume_blocked: false,
            backup_label: None,
            restore_id: None,
            diagnostics: None,
            java_source: None,
        };
        actor.recover();
        actor
    }

    async fn run(mut self, mut receiver: mpsc::Receiver<Request>) {
        let mut tick = interval(self.options.timings.poll.max(Duration::from_millis(1)));
        tick.set_missed_tick_behavior(MissedTickBehavior::Skip);
        let mut channel_closed = false;
        loop {
            tokio::select! {
                _ = tick.tick() => self.advance().await,
                request = receiver.recv(), if !channel_closed => match request {
                    Some(request) => self.request(request).await,
                    None => channel_closed = true,
                },
            }
            if channel_closed && self.active.is_none() && self.diagnostics.is_none() {
                if self.run.is_none() {
                    break;
                }
                if self.state.phase == ServerPhase::Running {
                    let _ = self.stop().await;
                }
            }
        }
    }

    async fn request(&mut self, request: Request) {
        match request {
            Request::Operation(action, reply) => {
                let result = match action {
                    Action::Start => self.start(false),
                    Action::Stop => self.stop().await,
                    Action::Restart => self.restart().await,
                    Action::Force {
                        session,
                        run,
                        token,
                    } => self.force(session, run, &token),
                    Action::Backup(mode, label) => self.backup(mode, label),
                    Action::Restore(id) => self.restore(id),
                    Action::Resume(run) => self.resume(run).await,
                    Action::Diagnostics(context) => self.diagnostics(context),
                };
                let _ = reply.send(result);
            }
            Request::PrepareForce {
                session,
                run,
                reply,
            } => {
                let _ = reply.send(self.prepare_force(session, run));
            }
            Request::Console(command, reply) => {
                let _ = reply.send(self.command(&command).await);
            }
            Request::Refresh(reply) => {
                let _ = reply.send(self.refresh().map(|()| self.state.clone()));
            }
        }
    }

    fn phase(&mut self, phase: ServerPhase) {
        if self.state.phase != phase {
            self.state.phase = phase;
            self.state.since = super::now();
        }
        self.publish();
    }

    fn publish(&self) {
        self.events.publish_state(self.state.clone());
    }

    fn error(&mut self, card: ErrorCard) {
        if self.state.error.as_ref() == Some(&card) {
            return;
        }
        self.events.publish_error(card.clone());
        self.state.error = Some(card);
        self.publish();
    }

    fn note(&self, message: &str) {
        self.events.push_line(
            LogSource::Launcher,
            LogStream::System,
            self.state.run_id,
            self.state.active_operation_id,
            message.as_bytes(),
        );
    }

    fn refresh(&mut self) -> AppResult<()> {
        self.config = LauncherConfig::load(&self.paths.config)?;
        self.state.setup_complete = self.config.setup_complete;
        self.state.revision = self.config.revision;
        if matches!(
            self.state.phase,
            ServerPhase::Unconfigured | ServerPhase::Stopped
        ) {
            self.phase(if self.config.setup_complete {
                ServerPhase::Stopped
            } else {
                ServerPhase::Unconfigured
            });
        } else {
            self.publish();
        }
        Ok(())
    }

    fn recover(&mut self) {
        self.recovery_at = Instant::now() + Duration::from_secs(1);
        let result = (|| {
            if let Some(marker) = platform::read_run_marker(&self.paths)? {
                self.state.run_id = Some(marker.run_id);
                self.state.pid = Some(marker.pid);
                if platform::marker_is_live(&marker)? {
                    return Err(AppError::new(
                        "RECOVERY_REQUIRED",
                        "上次运行的服务器仍然存活",
                    ));
                }
                platform::clear_run_marker(&self.paths, marker.run_id)?;
            }
            if platform::read_launch_intent(&self.paths)?.is_some() {
                return Err(AppError::new(
                    "RECOVERY_REQUIRED",
                    "上次启动在记录进程身份前中断",
                ));
            }
            recover_journals(&self.paths)?;
            self.config = LauncherConfig::load(&self.paths.config)?;
            self.state.setup_complete = self.config.setup_complete;
            self.state.revision = self.config.revision;
            Ok(())
        })();
        match result {
            Ok(()) => {
                self.state.run_id = None;
                self.state.pid = None;
                self.state.error = None;
                self.phase(if self.config.setup_complete {
                    ServerPhase::Stopped
                } else {
                    ServerPhase::Unconfigured
                });
            }
            Err(error) if self.state.phase != ServerPhase::RecoveryRequired => {
                self.state.error = Some(errors::structured_card(&error));
                self.phase(ServerPhase::RecoveryRequired);
            }
            Err(_) => {}
        }
    }

    fn conflict(&self) -> AppError {
        let mut error = AppError::new("STATE_CONFLICT", "当前服务器状态不允许此操作");
        error.details.operation_id = self.state.active_operation_id;
        error
    }

    fn begin(&mut self, kind: OperationKind, stage: OperationStage) -> AppResult<Operation> {
        if self.active.is_some() {
            return Err(self.conflict());
        }
        let guard = self
            .options
            .operation_lock
            .clone()
            .try_lock_owned()
            .map_err(|_| self.conflict())?;
        Ok(self.begin_with_guard(kind, stage, guard))
    }

    fn begin_with_guard(
        &mut self,
        kind: OperationKind,
        stage: OperationStage,
        guard: OwnedMutexGuard<()>,
    ) -> Operation {
        let operation = new_operation(kind, stage);
        self.state.active_operation_id = Some(operation.id);
        if let Some(run) = &self.run {
            run.set_operation(Some(operation.id));
        }
        self.events.publish_operation(operation.clone());
        self.active = Some(Active {
            operation: operation.clone(),
            failure: None,
            guard,
        });
        self.publish();
        operation
    }

    fn stage(&mut self, stage: OperationStage) {
        if let Some(active) = &mut self.active {
            active.operation.stage = stage;
            self.events.publish_operation(active.operation.clone());
        }
    }

    fn finish(&mut self, result: AppResult<OperationResult>) {
        if let Some(active) = self.active.take() {
            self.state.active_operation_id = None;
            self.backup_label = None;
            self.restore_id = None;
            if let Some(run) = &self.run {
                run.set_operation(None);
            }
            self.events.publish_operation(finish_operation(
                active.operation,
                active.failure.map_or(result, Err),
            ));
            self.publish();
        }
    }

    fn fail(&mut self, error: AppError) {
        self.error(errors::structured_card(&error));
        self.finish(Err(error));
    }

    fn active_kind(&self) -> Option<OperationKind> {
        self.active.as_ref().map(|active| active.operation.kind)
    }

    fn start(&mut self, automatic: bool) -> AppResult<Operation> {
        if !matches!(
            self.state.phase,
            ServerPhase::Stopped | ServerPhase::CrashLocked | ServerPhase::RestartWait
        ) || (self.state.phase == ServerPhase::RestartWait && !automatic)
        {
            return Err(self.conflict());
        }
        let operation = self.begin(OperationKind::Start, OperationStage::Validating)?;
        if !automatic {
            self.crash_times.clear();
            self.state.crashes_in_window = 0;
        }
        self.launch();
        Ok(operation)
    }

    fn launch(&mut self) {
        self.state.error = None;
        self.state.restart_at = None;
        self.state.run_id = Some(Uuid::new_v4());
        self.state.pid = None;
        self.flow = Flow::Idle;
        self.phase(ServerPhase::Starting);
        self.stage(OperationStage::Validating);
        let paths = self.paths.clone();
        let launch = self.options.launch.clone();
        self.work = Some(Work::Build(tokio::task::spawn_blocking(move || {
            let config = LauncherConfig::load(&paths.config)?;
            if !config.setup_complete {
                return Err(AppError::new("SETUP_REQUIRED", "请先完成首启配置"));
            }
            let spec = launch.build(&paths, &config)?;
            Ok((spec, config))
        })));
    }

    async fn stop(&mut self) -> AppResult<Operation> {
        if matches!(
            self.active_kind(),
            Some(OperationKind::Start | OperationKind::Restart)
        ) && self.state.phase == ServerPhase::Starting
        {
            let active = self.active.take().expect("checked start operation");
            self.events
                .publish_operation(cancelled_operation(active.operation));
            let operation =
                self.begin_with_guard(OperationKind::Stop, OperationStage::SaveAck, active.guard);
            if self.run.is_some() {
                self.graceful().await;
            } else {
                // Hold the guard while preflight finishes writing its argfile.
                self.phase(ServerPhase::Stopping);
            }
            return Ok(operation);
        }
        if !matches!(
            self.state.phase,
            ServerPhase::Running
                | ServerPhase::Stopped
                | ServerPhase::RestartWait
                | ServerPhase::CrashLocked
        ) {
            return Err(self.conflict());
        }
        let operation = self.begin(OperationKind::Stop, OperationStage::SaveAck)?;
        if self.state.phase == ServerPhase::Running {
            self.graceful().await;
            Ok(operation)
        } else {
            self.flow = Flow::Idle;
            self.state.restart_at = None;
            if self.state.phase == ServerPhase::RestartWait {
                self.phase(ServerPhase::Stopped);
            }
            self.finish(Ok(OperationResult::default()));
            Ok(self.events.operation(operation.id).expect("published stop"))
        }
    }

    async fn restart(&mut self) -> AppResult<Operation> {
        if !matches!(
            self.state.phase,
            ServerPhase::Stopped | ServerPhase::Running
        ) {
            return Err(self.conflict());
        }
        let operation = self.begin(OperationKind::Restart, OperationStage::SaveAck)?;
        if self.state.phase == ServerPhase::Running {
            self.graceful().await;
        } else {
            self.crash_times.clear();
            self.state.crashes_in_window = 0;
            self.launch();
        }
        Ok(operation)
    }

    async fn graceful(&mut self) {
        self.phase(ServerPhase::SavingStop);
        self.stage(OperationStage::SaveAck);
        match self.send("save-all").await {
            Ok(cursor) => {
                self.flow = Flow::SaveStop {
                    cursor,
                    deadline: Instant::now() + self.options.timings.save_ack,
                }
            }
            Err(error) => {
                self.error(errors::structured_card(&error));
                self.write_stop().await;
            }
        }
    }

    async fn write_stop(&mut self) {
        let result = self.send("stop").await;
        let cursor = match &result {
            Ok(cursor) => *cursor,
            Err(error) => {
                self.error(errors::structured_card(error));
                self.events.latest_seq()
            }
        };
        self.flow = Flow::Exit {
            cursor,
            deadline: Instant::now() + self.options.timings.stop,
            sent_stop: result.is_ok(),
        };
        self.phase(ServerPhase::Stopping);
        self.stage(OperationStage::ExitWait);
    }

    async fn send(&mut self, command: &str) -> AppResult<Seq> {
        let cursor = self.events.latest_seq();
        let stdin = self
            .run
            .as_mut()
            .and_then(|run| run.stdin.as_mut())
            .ok_or_else(|| AppError::new("STATE_CONFLICT", "服务器控制台输入流已关闭"))?;
        let bytes = format!("{command}\n");
        let result = timeout(self.options.timings.stdin, async {
            stdin.write_all(bytes.as_bytes()).await?;
            stdin.flush().await
        })
        .await;
        match result {
            Ok(Ok(())) => Ok(cursor),
            _ => {
                // A partial write must never be concatenated with a later command.
                if let Some(run) = &mut self.run {
                    run.stdin.take();
                }
                Err(AppError::new("INTERNAL", "无法写入服务器控制台命令"))
            }
        }
    }

    async fn command(&mut self, raw: &str) -> AppResult<CommandReceipt> {
        if self.state.phase != ServerPhase::Running || self.active.is_some() || self.resume_blocked
        {
            return Err(self.conflict());
        }
        let _guard = self
            .options
            .operation_lock
            .clone()
            .try_lock_owned()
            .map_err(|_| self.conflict())?;
        let command = validate_command(raw)?;
        let receipt = CommandReceipt {
            command_id: Uuid::new_v4(),
            accepted_at: super::now(),
        };
        if let Err(mut error) = self.send(command).await {
            let seq = self.events.push_line(
                LogSource::Launcher,
                LogStream::System,
                self.state.run_id,
                None,
                format!("控制台命令 {} 写入失败", receipt.command_id).as_bytes(),
            );
            let card = errors::card_for("COMMAND_WRITE_FAILED", Some(seq));
            self.error(card.clone());
            error.details.card = Some(card);
            return Err(error);
        }
        Ok(receipt)
    }

    fn is_force_target(&self, run: Uuid) -> bool {
        self.state.phase == ServerPhase::StopStalled
            && self.state.run_id == Some(run)
            && self.run.as_ref().is_some_and(|run| run.status.is_none())
            && !self.forced
    }

    fn prepare_force(&mut self, session: Uuid, run: Uuid) -> AppResult<ConfirmToken> {
        if !self.is_force_target(run) {
            return Err(self.conflict());
        }
        let now = Instant::now();
        self.confirmations.retain(|_, entry| entry.expires > now);
        if self.confirmations.len() >= 256 && !self.confirmations.contains_key(&session) {
            return Err(AppError::new("RATE_LIMITED", "待确认的强制停服请求过多"));
        }
        let mut bytes = [0; 32];
        OsRng
            .try_fill_bytes(&mut bytes)
            .map_err(|_| AppError::new("INTERNAL", "无法生成确认码"))?;
        let token = URL_SAFE_NO_PAD.encode(bytes);
        let ttl = self.options.timings.force_confirmation;
        self.confirmations.insert(
            session,
            Confirmation {
                run,
                token: token.clone(),
                expires: now + ttl,
            },
        );
        Ok(ConfirmToken {
            token,
            expires_at: super::after(ttl),
        })
    }

    fn force(&mut self, session: Uuid, run: Uuid, token: &str) -> AppResult<Operation> {
        if !self.is_force_target(run) {
            return Err(self.conflict());
        }
        let valid = self.confirmations.get(&session).is_some_and(|entry| {
            entry.run == run
                && entry.expires > Instant::now()
                && bool::from(entry.token.as_bytes().ct_eq(token.as_bytes()))
        });
        if !valid {
            return Err(AppError::new(
                "STATE_CONFLICT",
                "强制停服确认码无效或已过期",
            ));
        }
        self.confirmations.remove(&session);
        let running = self.run.as_mut().expect("checked force target");
        if let Some(status) = running.process.child.try_wait()? {
            running.status = Some(status);
            return Err(self.conflict());
        }
        if !running.process.terminate_process_tree()? {
            return Err(self.conflict());
        }
        self.forced = true;
        self.confirmations.clear();
        let active = self.active.take().expect("stalled stop owns its guard");
        self.events
            .publish_operation(cancelled_operation(active.operation));
        let operation = self.begin_with_guard(
            OperationKind::ForceStop,
            OperationStage::ExitWait,
            active.guard,
        );
        self.phase(ServerPhase::Stopping);
        Ok(operation)
    }

    fn backup(&mut self, mode: BackupMode, label: Option<String>) -> AppResult<Operation> {
        backup::validate_label(label.as_deref())?;
        let hot = self.state.phase == ServerPhase::Running && mode == BackupMode::Auto;
        let cold = matches!(
            self.state.phase,
            ServerPhase::Stopped | ServerPhase::CrashLocked
        );
        if !(hot || cold) || self.resume_blocked {
            return Err(self.conflict());
        }
        let operation = self.begin(OperationKind::Backup, OperationStage::Validating)?;
        let paths = self.paths.clone();
        if hot {
            self.backup_label = label;
            self.work = Some(Work::CheckHot(tokio::task::spawn_blocking(move || {
                backup::check_world(&paths)
            })));
        } else {
            self.stage(OperationStage::Archive);
            self.work = Some(Work::Cold(tokio::task::spawn_blocking(move || {
                backup::cold_world_backup(&paths, label.as_deref())
            })));
        }
        Ok(operation)
    }

    async fn restore_saving(&mut self, archive: AppResult<backup::PendingBackup>) {
        self.stage(OperationStage::SaveAck);
        match self.send("save-on").await {
            Ok(cursor) => {
                self.flow = Flow::HotOn {
                    cursor,
                    deadline: Instant::now() + self.options.timings.resume_ack,
                    archive,
                }
            }
            Err(_) => self.saving_failed(),
        }
    }

    fn saving_failed(&mut self) {
        self.resume_blocked = true;
        let card = errors::card_for("SAVE_RESUME_FAILED", None);
        self.error(card.clone());
        let mut error = AppError::new("BACKUP_UNSTABLE", "无法确认自动保存已恢复");
        error.details.card = Some(card);
        self.finish(Err(error));
    }

    async fn resume(&mut self, run: Uuid) -> AppResult<Operation> {
        if self.state.phase != ServerPhase::Running
            || self.state.run_id != Some(run)
            || !self.resume_blocked
        {
            return Err(self.conflict());
        }
        let operation = self.begin(OperationKind::ResumeSaves, OperationStage::SaveAck)?;
        match self.send("save-on").await {
            Ok(cursor) => {
                self.flow = Flow::Resume {
                    cursor,
                    deadline: Instant::now() + self.options.timings.resume_ack,
                }
            }
            Err(_) => self.saving_failed(),
        }
        Ok(operation)
    }

    fn restore(&mut self, id: Uuid) -> AppResult<Operation> {
        if !matches!(
            self.state.phase,
            ServerPhase::Stopped | ServerPhase::Running | ServerPhase::CrashLocked
        ) {
            return Err(self.conflict());
        }
        let operation = self.begin(OperationKind::WorldRestore, OperationStage::Validating)?;
        let paths = self.paths.clone();
        self.work = Some(Work::ValidateRestore(
            id,
            tokio::task::spawn_blocking(move || backup::validate_restore(&paths, id)),
        ));
        Ok(operation)
    }

    fn apply_restore(&mut self) {
        let id = self.restore_id.expect("validated archive");
        self.stage(OperationStage::PreSnapshot);
        let paths = self.paths.clone();
        self.work = Some(Work::Restore(tokio::task::spawn_blocking(move || {
            backup::restore_validated(&paths, id)
        })));
    }

    fn diagnostics(&mut self, mut context: diag::DiagnosticContext) -> AppResult<Operation> {
        if self.diagnostics.is_some() {
            return Err(self.conflict());
        }
        if context.java_source.is_none() {
            context.java_source = self.java_source.or(self
                .config
                .server
                .java_path
                .as_ref()
                .map(|_| diag::JavaSource::Configured));
        }
        if context.java_major.is_none() && self.java_source.is_some() {
            context.java_major = Some(21);
        }
        let operation = new_operation(OperationKind::Diagnostics, OperationStage::Redact);
        let paths = self.paths.clone();
        let task = tokio::task::spawn_blocking(move || diag::export_diagnostics(&paths, &context));
        self.events.publish_operation(operation.clone());
        self.diagnostics = Some((operation.clone(), task));
        Ok(operation)
    }

    async fn advance(&mut self) {
        if self
            .diagnostics
            .as_ref()
            .is_some_and(|(_, task)| task.is_finished())
        {
            let (operation, task) = self.diagnostics.take().unwrap();
            let result = resolve(task).await.map(|id| OperationResult {
                download_id: Some(id),
                ..Default::default()
            });
            self.events
                .publish_operation(finish_operation(operation, result));
        }
        if self.state.phase == ServerPhase::RecoveryRequired {
            if Instant::now() >= self.recovery_at {
                let lock = self.options.operation_lock.clone();
                if let Ok(_guard) = lock.try_lock() {
                    self.recover();
                }
            }
            return;
        }

        let now = Instant::now();
        self.observe_exit().await;
        self.expire_crashes(now);
        if self.run.as_ref().is_some_and(|run| run.status.is_some()) {
            // Once the leader exits, let both readers consume all buffered
            // output before deciding which error or clean-stop evidence to use.
            return;
        }

        let flow = std::mem::replace(&mut self.flow, Flow::Idle);
        self.flow = match flow {
            Flow::Boot(_) if self.ack(Ack::Done) != 0 => {
                self.run.as_mut().expect("boot has child").ready_since = Some(now);
                self.phase(ServerPhase::Running);
                self.finish(Ok(OperationResult::default()));
                Flow::Idle
            }
            Flow::Boot(deadline) if now >= deadline => {
                let mut error = AppError::new("BOOT_TIMEOUT", "服务器在启动期限内未准备就绪");
                let evidence = self.run.as_ref().and_then(|run| {
                    let observed = run.observation.lock().unwrap();
                    observed.errors.primary()?.evidence_line_seq
                });
                let card = errors::card_for("BOOT_TIMEOUT", evidence);
                error.details.card = Some(card.clone());
                self.error(card);
                self.active
                    .as_mut()
                    .expect("boot owns an operation")
                    .failure = Some(error);
                self.graceful().await;
                return;
            }
            Flow::SaveStop { cursor, deadline }
                if self.ack(Ack::Saved) > cursor || now >= deadline =>
            {
                if self.ack(Ack::Saved) <= cursor {
                    let mut card = errors::card_for("SAVE_ACK_TIMEOUT", None);
                    card.severity = Severity::Warning;
                    self.error(card);
                }
                self.write_stop().await;
                return;
            }
            Flow::Exit {
                cursor,
                deadline,
                sent_stop,
            } if now >= deadline
                && !self.forced
                && self.state.phase != ServerPhase::StopStalled =>
            {
                self.error(errors::card_for("STOP_STALLED", None));
                self.phase(ServerPhase::StopStalled);
                Flow::Exit {
                    cursor,
                    deadline,
                    sent_stop,
                }
            }
            Flow::RestartAt(deadline) if now >= deadline => {
                if self.start(true).is_ok() {
                    return;
                }
                Flow::RestartAt(deadline)
            }
            Flow::HotOff {
                cursor, overall, ..
            } if now < overall && self.ack(Ack::SaveOff) > cursor => {
                match self.send("save-all flush").await {
                    Ok(cursor) => Flow::HotFlush {
                        cursor,
                        deadline: Instant::now() + self.options.timings.flush_ack,
                        overall,
                    },
                    Err(error) => {
                        self.restore_saving(Err(backup_failed(error))).await;
                        return;
                    }
                }
            }
            Flow::HotOff {
                deadline, overall, ..
            }
            | Flow::HotFlush {
                deadline, overall, ..
            } if now >= deadline || now >= overall => {
                self.restore_saving(Err(backup_timeout())).await;
                return;
            }
            Flow::HotFlush {
                cursor, overall, ..
            } if self
                .run
                .as_ref()
                .is_some_and(|run| run.observation.lock().unwrap().flushed_dimensions > cursor) =>
            {
                self.stage(OperationStage::Copy);
                let cancel = Arc::new(AtomicBool::new(false));
                let cancelled = cancel.clone();
                let paths = self.paths.clone();
                let label = self.backup_label.clone();
                self.work = Some(Work::Hot(tokio::task::spawn_blocking(move || {
                    backup::stage_world_backup(&paths, label.as_deref(), false, || {
                        if cancelled.load(Ordering::Relaxed) || Instant::now() >= overall {
                            Err(backup_timeout())
                        } else {
                            Ok(())
                        }
                    })
                    .map_err(backup_failed)
                })));
                Flow::HotCopy {
                    deadline: overall,
                    cancel,
                }
            }
            Flow::HotCopy { deadline, cancel } if now >= deadline => {
                cancel.store(true, Ordering::Relaxed);
                self.work.take();
                self.restore_saving(Err(backup_timeout())).await;
                return;
            }
            Flow::HotOn {
                cursor, archive, ..
            } if self.ack(Ack::SaveOn) > cursor => {
                match archive {
                    Ok(archive) => {
                        self.stage(OperationStage::Finalize);
                        let paths = self.paths.clone();
                        self.work = Some(Work::Publish(tokio::task::spawn_blocking(move || {
                            archive.publish(&paths)
                        })));
                    }
                    Err(error) => self.fail(error),
                }
                Flow::Idle
            }
            Flow::HotOn { deadline, .. } | Flow::Resume { deadline, .. } if now >= deadline => {
                self.saving_failed();
                Flow::Idle
            }
            Flow::Resume { cursor, .. } if self.ack(Ack::SaveOn) > cursor => {
                self.resume_blocked = false;
                if self
                    .state
                    .error
                    .as_ref()
                    .is_some_and(|card| card.code == "SAVE_RESUME_FAILED")
                {
                    self.state.error = None;
                }
                self.finish(Ok(OperationResult::default()));
                Flow::Idle
            }
            flow => flow,
        };
        self.advance_work().await;
    }

    fn ack(&self, kind: Ack) -> Seq {
        self.run.as_ref().map_or(0, |run| run.ack(kind))
    }

    async fn advance_work(&mut self) {
        let ready = match &self.work {
            None => false,
            Some(Work::Build(task)) => task.is_finished(),
            Some(Work::Cold(task) | Work::Publish(task)) => task.is_finished(),
            Some(Work::CheckHot(task) | Work::ValidateRestore(_, task) | Work::Restore(task)) => {
                task.is_finished()
            }
            Some(Work::Hot(task)) => task.is_finished(),
        };
        if !ready {
            return;
        }
        match self.work.take().unwrap() {
            Work::Build(task) => {
                let result = resolve(task).await;
                if self.active_kind() == Some(OperationKind::Stop) {
                    self.end_without_child();
                    self.finish(Ok(OperationResult::default()));
                    return;
                }
                match result {
                    Ok((spec, config)) => self.spawn(spec, config).await,
                    Err(error) => {
                        self.end_without_child();
                        self.fail(error);
                    }
                }
            }
            Work::Cold(task) | Work::Publish(task) => match resolve(task).await {
                Ok(entry) => {
                    if let Some(active) = &mut self.active {
                        active.operation.completed_bytes = entry.size_bytes;
                        active.operation.total_bytes = Some(entry.size_bytes);
                    }
                    self.finish(Ok(OperationResult {
                        entry_id: Some(entry.id),
                        ..Default::default()
                    }));
                }
                Err(error) => self.fail(error),
            },
            Work::CheckHot(task) => match resolve(task).await {
                Ok(()) => {
                    self.stage(OperationStage::Freeze);
                    let overall = Instant::now() + self.options.timings.hot_backup;
                    match self.send("save-off").await {
                        Ok(cursor) => {
                            self.flow = Flow::HotOff {
                                cursor,
                                deadline: Instant::now() + self.options.timings.freeze_ack,
                                overall,
                            }
                        }
                        Err(error) => self.restore_saving(Err(backup_failed(error))).await,
                    }
                }
                Err(error) => self.fail(error),
            },
            Work::Hot(task) => {
                self.restore_saving(resolve(task).await.map_err(backup_failed))
                    .await;
            }
            Work::ValidateRestore(id, task) => match resolve(task).await {
                Ok(()) => {
                    self.restore_id = Some(id);
                    if self.state.phase == ServerPhase::Running {
                        self.graceful().await;
                    } else {
                        self.phase(ServerPhase::Stopped);
                        self.apply_restore();
                    }
                }
                Err(error) => self.fail(error),
            },
            Work::Restore(task) => match resolve(task).await {
                Ok(()) => self.finish(Ok(OperationResult::default())),
                Err(error) => {
                    if error.code == "RECOVERY_REQUIRED" {
                        self.phase(ServerPhase::RecoveryRequired);
                    }
                    self.fail(error);
                }
            },
        }
    }

    async fn spawn(&mut self, spec: LaunchSpec, config: LauncherConfig) {
        let run_id = self.state.run_id.expect("allocated launch run");
        match platform::spawn_game(&mut spec.command(&self.paths.server), &self.paths, run_id) {
            Ok((process, registration_error)) => {
                self.state.revision = config.revision;
                self.config = config;
                self.state.pid = process.child.id();
                self.java_source = spec.java_source;
                self.run = Some(Run::new(
                    process,
                    run_id,
                    self.events.clone(),
                    self.state.active_operation_id,
                ));
                self.flow = Flow::Boot(Instant::now() + self.options.timings.boot);
                self.stage(OperationStage::Boot);
                self.publish();
                if let Some(error) = registration_error {
                    self.error(errors::structured_card(&error));
                    self.active
                        .as_mut()
                        .expect("launch owns exclusive operation")
                        .failure = Some(error);
                    self.graceful().await;
                }
            }
            Err(error) => {
                self.end_without_child();
                // If Windows failed between registration and resuming, recovery
                // waits for the registered process to exit before retrying.
                if error.code == "RECOVERY_REQUIRED"
                    || !matches!(platform::read_run_marker(&self.paths), Ok(None))
                    || !matches!(platform::read_launch_intent(&self.paths), Ok(None))
                {
                    self.phase(ServerPhase::RecoveryRequired);
                }
                self.fail(error);
            }
        }
    }

    fn end_without_child(&mut self) {
        self.state.pid = None;
        self.state.run_id = None;
        self.state.restart_at = None;
        self.flow = Flow::Idle;
        self.phase(ServerPhase::Stopped);
    }

    async fn observe_exit(&mut self) {
        let Some(run) = &mut self.run else { return };
        let wait_result = if run.status.is_none() {
            run.process.child.try_wait()
        } else {
            Ok(run.status)
        };
        match wait_result {
            Ok(status) => run.status = status,
            Err(_) => {
                let card = errors::card_for("SERVER_FAILED", None);
                if self.state.error.as_ref() != Some(&card) {
                    self.error(card);
                }
                return;
            }
        }
        let drained = run.status.is_some() && run.stdout.is_finished() && run.stderr.is_finished();
        if !run.published_live_error {
            let card = run.observation.lock().unwrap().errors.live().cloned();
            if let Some(card) = card {
                run.published_live_error = true;
                self.error(card);
            }
        }
        if !drained {
            return;
        }

        let run_id = self.state.run_id.expect("active run identity");
        let run = self.run.take().expect("drained child");
        let evidence = run.observation.lock().unwrap().errors.primary().cloned();
        let shutting_down = run.ack(Ack::Stopping);
        let dimensions = run.ack(Ack::Dimensions);
        let ready_since = run.ready_since;
        let successful = run.status.is_some_and(|status| status.success());
        let stdout_eof = run.stdout.await.unwrap_or(false);
        let stderr_eof = run.stderr.await.unwrap_or(false);
        let forced = std::mem::take(&mut self.forced);
        let flow = std::mem::replace(&mut self.flow, Flow::Idle);
        let clean = matches!(
            flow,
            Flow::Exit {
                sent_stop: true,
                ..
            }
        ) && successful
            && stdout_eof
            && stderr_eof;
        if clean
            && let Flow::Exit { cursor, .. } = flow
            && (shutting_down <= cursor || dimensions <= cursor)
        {
            self.note("服务器以退出码 0 结束并读完输出，部分停服刷盘日志缺失");
        }
        let active = self.active_kind();
        let publishing = matches!(self.work, Some(Work::Publish(_)));
        if let Flow::HotCopy { cancel, .. } = &flow {
            cancel.store(true, Ordering::Relaxed);
        }
        if !publishing {
            self.work.take();
        }
        self.resume_blocked = false;
        self.confirmations.clear();
        self.end_without_child();
        if let Err(error) = platform::clear_run_marker(&self.paths, run_id) {
            self.phase(ServerPhase::RecoveryRequired);
            self.fail(error);
            return;
        }

        if forced {
            self.error(errors::card_for(
                "FORCED_STOP",
                evidence.and_then(|card| card.evidence_line_seq),
            ));
            self.finish(Ok(OperationResult::default()));
        } else if clean {
            match active {
                Some(OperationKind::Restart) => self.launch(),
                Some(OperationKind::WorldRestore) => self.apply_restore(),
                _ => self.finish(Ok(OperationResult::default())),
            }
        } else if matches!(
            active,
            Some(OperationKind::Stop | OperationKind::WorldRestore | OperationKind::Restart)
        ) && !matches!(flow, Flow::Boot(_))
        {
            self.fail(exit_error(evidence, "服务器未正常停服"));
        } else if self
            .active
            .as_ref()
            .is_some_and(|active| active.failure.is_some())
        {
            if let Some(card) = evidence.as_ref() {
                self.error(card.clone());
            }
            self.finish(Err(exit_error(evidence, "启动超时后服务器异常退出")));
        } else {
            let preflight = ready_since.is_none()
                && evidence.as_ref().is_some_and(|card| {
                    matches!(
                        card.code.as_str(),
                        "JAVA21_REQUIRED"
                            | "DISK_FULL"
                            | "PORT_IN_USE"
                            | "OUT_OF_MEMORY"
                            | "EULA_REQUIRED"
                    )
                });
            let evidence_seq = evidence.as_ref().and_then(|card| card.evidence_line_seq);
            let error = exit_error(evidence, "服务器意外退出");
            self.note("服务器意外退出，控制台输出已收集");
            if publishing {
                self.error(errors::structured_card(&error));
            } else if active == Some(OperationKind::Backup) {
                self.fail(backup_failed(error));
            } else {
                self.fail(error);
            }
            if self.config.server.auto_restart && !preflight {
                self.record_crash(ready_since, evidence_seq);
            }
        }
    }

    fn expire_crashes(&mut self, now: Instant) {
        if self.state.phase == ServerPhase::CrashLocked {
            return;
        }
        if self
            .run
            .as_ref()
            .and_then(|run| run.ready_since)
            .is_some_and(|ready| now - ready >= self.options.timings.crash_window)
        {
            self.crash_times.clear();
        }
        while self
            .crash_times
            .front()
            .is_some_and(|time| now - *time >= self.options.timings.crash_window)
        {
            self.crash_times.pop_front();
        }
        let count = self.crash_times.len() as u32;
        if self.state.crashes_in_window != count {
            self.state.crashes_in_window = count;
            self.publish();
        }
    }

    fn record_crash(&mut self, ready_since: Option<Instant>, evidence_line_seq: Option<Seq>) {
        let now = Instant::now();
        if ready_since.is_some_and(|ready| now - ready >= self.options.timings.crash_window) {
            self.crash_times.clear();
        }
        self.expire_crashes(now);
        self.crash_times.push_back(now);
        self.state.crashes_in_window = self.crash_times.len() as u32;
        if let Some(delay) = self
            .options
            .timings
            .crash_delays
            .get(self.crash_times.len() - 1)
        {
            self.state.restart_at = Some(super::after(*delay));
            self.flow = Flow::RestartAt(now + *delay);
            self.phase(ServerPhase::RestartWait);
        } else {
            self.error(errors::card_for("CRASH_LOOP", evidence_line_seq));
            self.phase(ServerPhase::CrashLocked);
        }
    }
}

async fn resolve<T>(task: JoinHandle<AppResult<T>>) -> AppResult<T> {
    task.await.unwrap_or_else(|_| Err(worker_failed()))
}

fn worker_failed() -> AppError {
    AppError::new("INTERNAL", "后台运维操作中断")
}

fn backup_timeout() -> AppError {
    AppError::new("BACKUP_UNSTABLE", "世界备份超过保存冻结期限")
}

fn backup_failed(mut error: AppError) -> AppError {
    if error.code != "DISK_FULL" && error.code != "BACKUP_UNSTABLE" {
        error.code = "BACKUP_UNSTABLE".into();
        error.message_zh = "无法确认世界备份一致".into();
    }
    error
}

fn exit_error(evidence: Option<ErrorCard>, message: &str) -> AppError {
    let card = evidence.unwrap_or_else(|| errors::card_for("SERVER_FAILED", None));
    let mut error = AppError::new(&card.code, message);
    error.details.card = Some(card);
    error
}

fn new_operation(kind: OperationKind, stage: OperationStage) -> Operation {
    Operation {
        id: Uuid::new_v4(),
        kind,
        status: OperationStatus::Running,
        stage,
        completed_bytes: 0,
        total_bytes: None,
        started_at: Some(super::now()),
        finished_at: None,
        error: None,
        result: OperationResult::default(),
    }
}

fn finish_operation(mut operation: Operation, result: AppResult<OperationResult>) -> Operation {
    operation.finished_at = Some(super::now());
    operation.stage = OperationStage::Done;
    match result {
        Ok(result) => {
            operation.status = OperationStatus::Succeeded;
            operation.result = result;
        }
        Err(error) => {
            operation.status = OperationStatus::Failed;
            operation.error = Some(error.into_response(operation.id));
        }
    }
    operation
}

fn cancelled_operation(mut operation: Operation) -> Operation {
    operation.status = OperationStatus::Cancelled;
    operation.stage = OperationStage::Done;
    operation.finished_at = Some(super::now());
    operation
}

pub fn validate_command(raw: &str) -> AppResult<&str> {
    let trimmed = raw.trim();
    let command = trimmed.strip_prefix('/').unwrap_or(trimmed).trim_start();
    if raw.len() > 1024 || raw.chars().any(char::is_control) || command.is_empty() {
        return Err(AppError::new(
            "BAD_REQUEST",
            "控制台命令须为非空单行且最多 1024 UTF-8 字节",
        )
        .with_field("command"));
    }
    let mut words = command.split_ascii_whitespace();
    let verb = words.next().unwrap_or_default();
    if reserved(verb)
        || (matches!(
            verb.trim_start_matches('/').rsplit(':').next(),
            Some("execute" | "return")
        ) && words
            .zip(command.split_ascii_whitespace().skip(2))
            .any(|(word, next)| word == "run" && reserved(next)))
    {
        return Err(AppError::new("BAD_REQUEST", "此命令由运维操作专用").with_field("command"));
    }
    Ok(command)
}

fn reserved(verb: &str) -> bool {
    let verb = verb
        .trim_start_matches('/')
        .rsplit(':')
        .next()
        .unwrap_or_default()
        .to_ascii_lowercase();
    matches!(
        verb.as_str(),
        "stop" | "restart" | "save-on" | "save-off" | "save-all"
    )
}
