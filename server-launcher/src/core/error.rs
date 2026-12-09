use std::io;

use serde::{Deserialize, Serialize};
use uuid::Uuid;

use super::types::{ErrorCard, RootCandidate, Seq};

pub type AppResult<T> = Result<T, AppError>;

pub const HTTP_ERROR_CODES: &[(&str, u16)] = &[
    ("BAD_REQUEST", 400),
    ("AUTH_REQUIRED", 401),
    ("AUTH_FAILED", 401),
    ("SETUP_REQUIRED", 401),
    ("BAD_ORIGIN", 403),
    ("CSRF", 403),
    ("LOCAL_ONLY", 403),
    ("NOT_FOUND", 404),
    ("METHOD_NOT_ALLOWED", 405),
    ("STATE_CONFLICT", 409),
    ("STALE_PLAN", 409),
    ("STALE_REVISION", 409),
    ("FILE_CONFLICT", 409),
    ("STOP_STALLED", 409),
    ("CRASH_LOOP", 409),
    ("BACKUP_UNSTABLE", 409),
    ("RECOVERY_REQUIRED", 409),
    ("IMPORT_LIMIT", 413),
    ("UNSUPPORTED_MEDIA_TYPE", 415),
    ("BAD_HOST", 421),
    ("INVALID_PATH", 422),
    ("PACK_VERSION", 422),
    ("JAR_METADATA", 422),
    ("DUPLICATE_MOD_ID", 422),
    ("DEPENDENCY_MISSING", 422),
    ("GUARDRAIL", 422),
    ("INVALID_SETTINGS", 422),
    ("RAM_INSUFFICIENT", 422),
    ("JAVA21_REQUIRED", 422),
    ("EULA_REQUIRED", 422),
    ("RATE_LIMITED", 429),
    ("INTERNAL", 500),
    ("PORT_IN_USE", 409),
    ("BOOT_TIMEOUT", 500),
    ("DISK_FULL", 507),
];

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub struct ErrorDetails {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub field: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub paths: Option<Vec<String>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub card: Option<ErrorCard>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub retry_after_s: Option<u64>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub candidates: Option<Vec<RootCandidate>>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub operation_id: Option<Uuid>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub current_revision: Option<Seq>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, thiserror::Error)]
#[error("{code}: {message_zh}")]
pub struct AppError {
    pub code: String,
    pub message_zh: String,
    pub details: Box<ErrorDetails>,
}

impl AppError {
    pub fn new(code: impl Into<String>, message_zh: impl Into<String>) -> Self {
        Self {
            code: code.into(),
            message_zh: message_zh.into(),
            details: Box::default(),
        }
    }

    pub fn with_field(mut self, field: impl Into<String>) -> Self {
        self.details.field = Some(field.into());
        self
    }

    pub fn with_paths(mut self, paths: Vec<String>) -> Self {
        self.details.paths = Some(paths);
        self
    }

    pub fn http_status(&self) -> u16 {
        HTTP_ERROR_CODES
            .iter()
            .find(|(code, _)| *code == self.code)
            .map_or(500, |(_, status)| *status)
    }

    pub fn into_response(self, request_id: Uuid) -> ErrorResponse {
        ErrorResponse {
            error: ErrorBody {
                code: self.code,
                message_zh: self.message_zh,
                request_id,
                details: *self.details,
            },
        }
    }
}

impl From<io::Error> for AppError {
    fn from(error: io::Error) -> Self {
        if error.kind() == io::ErrorKind::StorageFull {
            return Self::new("DISK_FULL", "数据盘空间不足");
        }
        if error.kind() == io::ErrorKind::AddrInUse {
            return Self::new("PORT_IN_USE", "端口已占用");
        }
        Self::new("INTERNAL", format!("文件操作失败（{}）", error.kind()))
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ErrorResponse {
    pub error: ErrorBody,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct ErrorBody {
    pub code: String,
    pub message_zh: String,
    pub request_id: Uuid,
    pub details: ErrorDetails,
}
