use std::{future::Future, pin::Pin, sync::Arc};

use axum::body::Bytes;
use futures_util::Stream;
use tokio::{fs::File, sync::broadcast};
use uuid::Uuid;

use crate::core::*;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash)]
pub struct SessionId(pub Uuid);

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct SessionContext {
    pub id: SessionId,
    pub is_local_bootstrap: bool,
}

pub type BackendFuture<'a, T> = Pin<Box<dyn Future<Output = AppResult<T>> + Send + 'a>>;
pub type UploadStream = Pin<Box<dyn Stream<Item = AppResult<Bytes>> + Send>>;

pub struct UploadReceipt {
    pub file: UploadedFile,
    pub already_received: bool,
}

pub struct WsHelloPayload {
    pub epoch: Uuid,
    pub latest_seq: Seq,
    pub oldest_seq: Seq,
    pub state: ServerState,
}

impl TryFrom<WsEvent> for WsHelloPayload {
    type Error = AppError;

    fn try_from(event: WsEvent) -> AppResult<Self> {
        match event {
            WsEvent::Hello {
                protocol: 1,
                epoch,
                latest_seq,
                oldest_seq,
                state,
            } => Ok(Self {
                epoch,
                latest_seq,
                oldest_seq,
                state,
            }),
            _ => Err(AppError::new("INTERNAL", "事件流缺少有效的 v1 握手数据")),
        }
    }
}

pub struct WsSubscription {
    pub hello: WsHelloPayload,
    /// Snapshot of (after, hello.latest_seq], or one Gap if the cursor is invalid.
    /// Empty when the client supplied no cursor.
    pub replay: Vec<Arc<WsEvent>>,
    /// Subscribe under the same lock as the snapshot. The live stream starts
    /// strictly after hello.latest_seq; publish with a non-blocking broadcast.
    pub live: broadcast::Receiver<Arc<WsEvent>>,
}

pub trait WebBackend: Send + Sync + 'static {
    fn status(&self) -> BackendFuture<'_, ServerState>;
    fn get_java(&self) -> BackendFuture<'_, JavaStatus>;
    fn redetect_java(&self) -> BackendFuture<'_, JavaStatus>;
    fn get_config(&self) -> BackendFuture<'_, ConfigView>;
    fn patch_config(&self, revision: Seq, settings: Settings) -> BackendFuture<'_, ConfigView>;
    fn get_setup(&self, session_id: SessionId) -> BackendFuture<'_, SetupView>;

    fn pick_import(
        &self,
        session_id: SessionId,
        mode: ImportMode,
        kind: PickKind,
    ) -> BackendFuture<'_, Operation>;
    fn create_import_plan(
        &self,
        session_id: SessionId,
        req: PlanRequest,
    ) -> BackendFuture<'_, Operation>;
    fn get_import_plan(&self, session_id: SessionId, id: Uuid) -> BackendFuture<'_, ImportPlan>;
    fn claim_import_plan(
        &self,
        session_id: SessionId,
        id: Uuid,
        token: String,
    ) -> BackendFuture<'_, ImportPlan>;
    fn patch_import_plan(
        &self,
        session_id: SessionId,
        id: Uuid,
        req: PlanPatchRequest,
    ) -> BackendFuture<'_, Operation>;
    /// Stage the stream and publish only after EOF and length/hash validation.
    fn put_import_file(
        &self,
        session_id: SessionId,
        id: Uuid,
        file_id: String,
        content_len: Option<u64>,
        body_stream: UploadStream,
    ) -> BackendFuture<'_, UploadReceipt>;
    fn inspect_import_plan(
        &self,
        session_id: SessionId,
        id: Uuid,
        version: Seq,
    ) -> BackendFuture<'_, Operation>;
    fn delete_import_plan(&self, session_id: SessionId, id: Uuid) -> BackendFuture<'_, ()>;

    fn setup_runtime(
        &self,
        session_id: SessionId,
        req: SetupRuntimeRequest,
    ) -> BackendFuture<'_, Operation>;
    fn commit_setup(
        &self,
        session_id: SessionId,
        req: SetupRequest,
    ) -> BackendFuture<'_, Operation>;
    fn commit_update(
        &self,
        session_id: SessionId,
        req: PlanVersionRequest,
    ) -> BackendFuture<'_, Operation>;

    fn start_server(&self) -> BackendFuture<'_, Operation>;
    fn stop_server(&self) -> BackendFuture<'_, Operation>;
    fn restart_server(&self) -> BackendFuture<'_, Operation>;
    fn prepare_force_stop(
        &self,
        session_id: SessionId,
        run_id: Uuid,
    ) -> BackendFuture<'_, ConfirmToken>;
    fn confirm_force_stop(
        &self,
        session_id: SessionId,
        run_id: Uuid,
        token: String,
    ) -> BackendFuture<'_, Operation>;
    fn resume_saves(&self, run_id: Uuid) -> BackendFuture<'_, Operation>;

    fn submit_command(&self, command: String) -> BackendFuture<'_, CommandReceipt>;
    fn query_console(&self, query: ConsoleQuery) -> BackendFuture<'_, ConsolePage>;

    fn get_operation(&self, id: Uuid) -> BackendFuture<'_, Operation>;
    fn list_backups(&self, kind: Option<BackupKind>) -> BackendFuture<'_, BackupList>;
    fn create_backup(&self, req: BackupRequest) -> BackendFuture<'_, Operation>;
    fn restore_backup(&self, id: Uuid) -> BackendFuture<'_, Operation>;

    fn create_diagnostics(&self) -> BackendFuture<'_, Operation>;
    /// The daemon verifies the diagnostic's lifetime and opens the approved file.
    fn open_diagnostics_file(&self, session_id: SessionId, id: Uuid) -> BackendFuture<'_, File>;

    fn subscribe_ws(&self, after_seq: Option<Seq>) -> BackendFuture<'_, WsSubscription>;
}
