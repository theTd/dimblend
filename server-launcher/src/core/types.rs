use serde::{Deserialize, Deserializer, Serialize};
use uuid::Uuid;

use super::error::{AppError, AppResult, ErrorResponse};
use super::guardrails::Guardrails;

pub type Seq = u64;
pub type Time = String;

macro_rules! wire_enum {
    ($name:ident { $($variant:ident),+ $(,)? }) => {
        #[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
        #[serde(rename_all = "snake_case")]
        pub enum $name { $($variant),+ }
    };
}

wire_enum!(SessionMode { Local, Remote });
wire_enum!(AuthState {
    Required,
    SetupRequired,
    Authenticated
});
wire_enum!(Difficulty {
    Peaceful,
    Easy,
    Normal,
    Hard
});
wire_enum!(GcPreset { G1Balanced });
wire_enum!(Severity { Warning, Error });
wire_enum!(ServerPhase {
    Unconfigured,
    Stopped,
    Starting,
    Running,
    SavingStop,
    Stopping,
    StopStalled,
    RestartWait,
    CrashLocked,
    RecoveryRequired,
});
wire_enum!(OperationKind {
    Plan,
    Pick,
    Inspect,
    PrepareRuntime,
    Setup,
    Update,
    Start,
    Stop,
    Restart,
    ForceStop,
    Backup,
    ResumeSaves,
    WorldRestore,
    UpdateRestore,
    Diagnostics,
});
wire_enum!(OperationStatus {
    Queued,
    Running,
    Succeeded,
    Failed,
    Cancelled
});
wire_enum!(OperationStage {
    Queued,
    Detecting,
    Uploading,
    Validating,
    JavaProbe,
    JavaInstall,
    CacheSeed,
    NeoforgeInstall,
    PreSnapshot,
    Applying,
    Boot,
    SaveAck,
    ExitWait,
    Freeze,
    Copy,
    Archive,
    Restore,
    Redact,
    Finalize,
    Done,
});
wire_enum!(LogSource {
    Server,
    Installer,
    Launcher
});
wire_enum!(LogStream {
    Stdout,
    Stderr,
    System
});
wire_enum!(RootLayout {
    Flat,
    Versions,
    Minecraft,
    DotMinecraft,
    ServerPack
});
wire_enum!(FileMetadata {
    Known,
    Unreadable,
    ClientOnly
});
wire_enum!(DiffAction {
    Add,
    Replace,
    Remove,
    Keep,
    Skip,
    Conflict
});
wire_enum!(ImportMode { Setup, Update });
wire_enum!(ImportStatus {
    Scanning,
    SelectRoot,
    AwaitUpload,
    Inspecting,
    Ready,
    Blocked,
    Applying,
    Applied,
    Cancelled,
});
wire_enum!(BackupKind { World, Update });
wire_enum!(BackupMode { Auto, Offline });
wire_enum!(PickKind { Folder, Zip });
wire_enum!(SetupStep {
    Eula,
    Import,
    Runtime,
    Settings,
    Done
});

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SessionGate {
    pub mode: SessionMode,
    pub auth: AuthState,
    pub csrf: Option<String>,
}

pub const MINECRAFT_VERSION: &str = "1.21.1";
pub const NEOFORGE_VERSION: &str = "21.1.249";
pub const JAVA_MAJOR_VERSION: u8 = 21;
pub const LAUNCH_TARGET: &str = "forgeserver";

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Platform {
    pub minecraft: String,
    pub neoforge: String,
}

impl Default for Platform {
    fn default() -> Self {
        Self {
            minecraft: MINECRAFT_VERSION.into(),
            neoforge: NEOFORGE_VERSION.into(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct GameSettings {
    pub server_port: u16,
    pub motd: String,
    pub max_players: u32,
    pub view_distance: u32,
    pub simulation_distance: u32,
    pub difficulty: Difficulty,
    pub online_mode: bool,
}

impl Default for GameSettings {
    fn default() -> Self {
        Self {
            server_port: 25565,
            motd: "TrainTripWorld".into(),
            max_players: 20,
            view_distance: 8,
            simulation_distance: 6,
            difficulty: Difficulty::Normal,
            online_mode: true,
        }
    }
}

impl GameSettings {
    pub fn validate(&self) -> AppResult<()> {
        for (valid, field) in [
            (self.server_port != 0, "server_port"),
            (
                self.motd.len() <= 256 && !self.motd.chars().any(char::is_control),
                "motd",
            ),
            ((1..=100).contains(&self.max_players), "max_players"),
            ((2..=16).contains(&self.view_distance), "view_distance"),
            (
                (2..=12).contains(&self.simulation_distance),
                "simulation_distance",
            ),
        ] {
            if !valid {
                return Err(
                    AppError::new("INVALID_SETTINGS", "游戏设置超出允许范围").with_field(field)
                );
            }
        }
        Ok(())
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct Settings {
    pub game: GameSettings,
    pub ram_mib: u64,
    pub auto_restart: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct HeapPolicy {
    pub min_mib: u64,
    pub max_mib: u64,
    pub recommended_mib: Option<u64>,
    pub available_allowance_mib: u64,
    pub low_ram_warning: bool,
    pub step_mib: u64,
    pub preset: GcPreset,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ConfigView {
    pub revision: Seq,
    pub settings: Settings,
    pub heap: HeapPolicy,
    pub locked: Guardrails,
    pub restart_required: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum JavaSource {
    Configured,
    Portable,
    JavaHome,
    Path,
    System,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct JavaStatus {
    pub path: Option<std::path::PathBuf>,
    pub major: Option<u8>,
    pub source: Option<JavaSource>,
    pub usable: Option<bool>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ErrorCard {
    pub code: String,
    pub title_zh: String,
    pub action_zh: String,
    pub severity: Severity,
    pub evidence_line_seq: Option<Seq>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ServerState {
    pub phase: ServerPhase,
    pub revision: Seq,
    pub run_id: Option<Uuid>,
    pub pid: Option<u32>,
    pub since: Time,
    pub crashes_in_window: u32,
    pub restart_at: Option<Time>,
    pub active_operation_id: Option<Uuid>,
    pub setup_complete: bool,
    pub error: Option<ErrorCard>,
    pub platform: Platform,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Operation {
    pub id: Uuid,
    pub kind: OperationKind,
    pub status: OperationStatus,
    pub stage: OperationStage,
    pub completed_bytes: u64,
    pub total_bytes: Option<u64>,
    pub started_at: Option<Time>,
    pub finished_at: Option<Time>,
    pub error: Option<ErrorResponse>,
    pub result: OperationResult,
}

macro_rules! optional_fields {
    ($name:ident { $($field:ident: $ty:ty),+ $(,)? }) => {
        #[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
        #[serde(deny_unknown_fields)]
        pub struct $name {
            $(#[serde(skip_serializing_if = "Option::is_none")]
            pub $field: Option<$ty>,)+
        }
    };
}

optional_fields!(OperationResult {
    plan_id: Uuid,
    entry_id: Uuid,
    download_id: Uuid,
    revision: Seq,
    reused_files: u64,
    reused_bytes: u64,
    downloaded_bytes: u64,
});

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct LogLine {
    pub seq: Seq,
    pub at: Time,
    pub run_id: Option<Uuid>,
    pub operation_id: Option<Uuid>,
    pub source: LogSource,
    pub stream: LogStream,
    pub text: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RootCandidate {
    pub id: String,
    pub label: String,
    pub layout: RootLayout,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct FileHint {
    pub path: String,
    pub size_bytes: u64,
    pub mtime_ms: i64,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub mod_ids: Option<Vec<String>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub metadata: Option<FileMetadata>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub profile_hint: Option<Platform>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub sha256: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ImportWarning {
    pub code: String,
    pub path: Option<String>,
    pub message_zh: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DiffRow {
    pub path: String,
    pub action: DiffAction,
    pub old_sha256: Option<String>,
    pub new_sha256: Option<String>,
    pub reason_code: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct RequiredFile {
    pub id: String,
    pub path: String,
    pub size_bytes: Option<u64>,
    pub sha256: Option<String>,
    pub received: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct DuplicateGroup {
    pub mod_ids: Vec<String>,
    pub choices: Vec<String>,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct ImportEstimates {
    pub upload_bytes: Option<u64>,
    pub reused_bytes: u64,
    pub download_bytes: Option<u64>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ImportPlan {
    pub id: Uuid,
    pub mode: ImportMode,
    pub status: ImportStatus,
    pub version: Seq,
    pub base_revision: Seq,
    pub roots: Vec<RootCandidate>,
    pub selected_root: Option<String>,
    pub required: Vec<RequiredFile>,
    pub duplicates: Vec<DuplicateGroup>,
    pub diff: Vec<DiffRow>,
    pub warnings: Vec<ImportWarning>,
    pub estimates: ImportEstimates,
    pub expires_at: Time,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct BackupEntry {
    pub id: Uuid,
    pub kind: BackupKind,
    pub created_at: Time,
    pub size_bytes: u64,
    pub sha256: String,
    pub label: String,
    pub restorable: bool,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ConfirmToken {
    pub token: String,
    pub expires_at: Time,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct EventGap {
    pub oldest_seq: Seq,
    pub latest_seq: Seq,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
pub enum WsEvent {
    Hello {
        protocol: u8,
        epoch: Uuid,
        latest_seq: Seq,
        oldest_seq: Seq,
        state: ServerState,
    },
    State {
        seq: Seq,
        at: Time,
        data: ServerState,
    },
    Operation {
        seq: Seq,
        at: Time,
        data: Operation,
    },
    Console {
        seq: Seq,
        at: Time,
        data: LogLine,
    },
    ErrorCard {
        seq: Seq,
        at: Time,
        data: ErrorCard,
    },
    Gap {
        seq: Seq,
        at: Time,
        data: EventGap,
    },
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "kind", rename_all = "snake_case", deny_unknown_fields)]
pub enum ImportSource {
    LocalPath { path: String },
    UploadZip { name: String, size_bytes: u64 },
    BrowserTree { files: Vec<FileHint> },
}

macro_rules! request {
    ($name:ident { $($(#[$attr:meta])* $field:ident: $ty:ty),* $(,)? }) => {
        #[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
        #[serde(deny_unknown_fields)]
        pub struct $name { $($(#[$attr])* pub $field: $ty),* }
    };
}

request!(EmptyRequest {});
request!(TokenRequest { token: String });
request!(AuthSetupRequest {
    code: String,
    password: String
});
request!(LoginRequest { password: String });
request!(ConfigRequest {
    revision: Seq,
    settings: Settings
});
request!(PickRequest {
    mode: ImportMode,
    kind: PickKind
});
request!(PlanRequest {
    mode: ImportMode,
    source: ImportSource,
    #[serde(skip_serializing_if = "Option::is_none")]
    root: Option<String>,
});
request!(PlanPatchRequest {
    version: Seq,
    #[serde(skip_serializing_if = "Option::is_none")]
    root: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    duplicate_choices: Option<Vec<String>>,
});
request!(VersionRequest { version: Seq });
request!(PlanVersionRequest {
    plan_id: Uuid,
    version: Seq
});
request!(SetupRuntimeRequest {
    plan_id: Uuid,
    version: Seq,
    #[serde(deserialize_with = "require_true")]
    eula_accepted: bool,
});
request!(SetupRequest {
    plan_id: Uuid,
    version: Seq,
    #[serde(deserialize_with = "require_true")]
    eula_accepted: bool,
    settings: Settings,
    #[serde(skip_serializing_if = "Option::is_none")]
    start_after_setup: Option<bool>,
});
request!(RunRequest { run_id: Uuid });
request!(ForceStopRequest {
    run_id: Uuid,
    confirm_token: String
});
request!(CommandRequest { command: String });
request!(BackupRequest {
    mode: BackupMode,
    #[serde(skip_serializing_if = "Option::is_none")]
    label: Option<String>,
});
request!(RestoreRequest {
    #[serde(deserialize_with = "require_true")]
    confirm: bool,
});

fn require_true<'de, D: Deserializer<'de>>(deserializer: D) -> Result<bool, D::Error> {
    if bool::deserialize(deserializer)? {
        Ok(true)
    } else {
        Err(serde::de::Error::custom("expected true"))
    }
}

optional_fields!(ConsoleQuery {
    before: Seq,
    limit: u32,
    q: String,
    source: LogSource
});
optional_fields!(BackupsQuery { kind: BackupKind });
optional_fields!(WsQuery { after: Seq });

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct UploadedFile {
    pub id: String,
    pub size_bytes: u64,
    pub sha256: String,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct SetupView {
    pub complete: bool,
    pub step: SetupStep,
    pub plan_id: Option<Uuid>,
    pub operation_id: Option<Uuid>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct CommandReceipt {
    pub command_id: Uuid,
    pub accepted_at: Time,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ConsolePage {
    pub lines: Vec<LogLine>,
    pub next_before: Option<Seq>,
    pub oldest_seq: Option<Seq>,
    pub latest_seq: Option<Seq>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct BackupList {
    pub items: Vec<BackupEntry>,
}
