//! Desktop tray presentation.

use std::path::{Path, PathBuf};

use crate::core::{AppError, ErrorCard, ServerPhase};

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct RunningStatus {
    pub server_phase: ServerPhase,
    pub last_runtime_error: Option<ErrorCard>,
}

#[derive(Debug, PartialEq, Eq)]
pub struct TrayFailure {
    pub code: String,
    pub message_zh: String,
    pub detail: String,
    pub log_dir: Option<PathBuf>,
    pub startup: bool,
    previous_panel: Option<RunningStatus>,
}

#[derive(Debug, Default, PartialEq, Eq)]
pub enum TrayState {
    #[default]
    Starting,
    Running(RunningStatus),
    Error(TrayFailure),
    ShuttingDown(Option<RunningStatus>),
}

impl TrayState {
    pub fn ready(&mut self, running: RunningStatus) {
        if matches!(self, Self::Starting) {
            *self = Self::Running(running);
        }
    }

    pub fn update_server(&mut self, phase: ServerPhase, error: Option<ErrorCard>) {
        if let Self::Running(running) | Self::ShuttingDown(Some(running)) = self {
            running.server_phase = phase;
            if error.is_some() {
                running.last_runtime_error = error;
            }
        }
    }

    pub fn fail(&mut self, error: AppError, detail: &str, log_dir: Option<PathBuf>) -> bool {
        let (startup, previous_panel) = match self {
            Self::Starting => (true, None),
            Self::Running(panel) => (false, Some(panel.clone())),
            Self::Error(_) | Self::ShuttingDown(_) => return false,
        };
        let action = match error.code.as_str() {
            "STATE_CONFLICT" => "检查已有启动器是否响应，确认数据目录无人使用后重试。",
            "INVALID_PATH" => "检查数据目录和导入路径是否存在且可访问。",
            "RECOVERY_REQUIRED" => "检查启动器配置或恢复数据目录后重试。",
            "INVALID_SETTINGS" => "检查面板配置和启动参数后重试。",
            _ => error.details.card.as_ref().map_or(
                "打开日志目录查看 launcher.log，修复异常后重试。",
                |card| card.action_zh.as_str(),
            ),
        };
        let mut detail = format!("{detail}\n处理建议：{action}");
        if let Some(field) = &error.details.field {
            detail.push_str(&format!("\n配置项：{field}"));
        }
        if let Some(paths) = &error.details.paths {
            for path in paths {
                detail.push_str(&format!("\n相关路径：{path}"));
            }
        }
        *self = Self::Error(TrayFailure {
            code: error.code,
            message_zh: error.message_zh,
            detail,
            log_dir,
            startup,
            previous_panel,
        });
        true
    }

    pub fn retry(&mut self) -> bool {
        if self.can_retry() {
            *self = Self::Starting;
            return true;
        }
        false
    }

    pub fn can_retry(&self) -> bool {
        matches!(self, Self::Error(_))
    }

    pub fn shutdown(&mut self) {
        if !matches!(self, Self::ShuttingDown(_)) {
            let panel = match std::mem::take(self) {
                Self::Running(panel) => Some(panel),
                _ => None,
            };
            *self = Self::ShuttingDown(panel);
        }
    }

    pub fn panel_available(&self) -> bool {
        matches!(self, Self::Running(_) | Self::ShuttingDown(Some(_)))
    }

    pub fn menu_status(&self) -> (String, String) {
        match self {
            Self::Starting => ("状态：启动中".into(), "正在准备主窗口".into()),
            Self::Running(panel) => ("状态：运行中".into(), panel.status_line()),
            Self::Error(error) => (
                format!(
                    "状态：{}异常 [{}]",
                    if error.startup { "启动" } else { "运行" },
                    error.code
                ),
                error.message_zh.clone(),
            ),
            Self::ShuttingDown(panel) => (
                "状态：正在退出".into(),
                panel
                    .as_ref()
                    .map_or_else(String::new, RunningStatus::status_line),
            ),
        }
    }

    pub fn tooltip(&self) -> String {
        let status = match self {
            Self::Starting => "启动中".into(),
            Self::Running(panel) => {
                let phase = phase_zh(panel.server_phase);
                let mut summary = format!("运行中 · 专用服：{phase}");
                if let Some(error) = &panel.last_runtime_error {
                    summary.push_str(&format!(" · [{}]", error.code));
                }
                summary
            }
            Self::Error(error) => format!("异常 [{}] {}", error.code, error.message_zh),
            Self::ShuttingDown(_) => "正在退出".into(),
        };
        tooltip_limit(&format!("TrainTripWorld 启动器 · {status}"))
    }

    pub fn details(&self, log_dir: Option<&Path>) -> String {
        let (status, _) = self.menu_status();
        let mut text = status;
        match self {
            Self::Running(panel) | Self::ShuttingDown(Some(panel)) => {
                panel.append_details(&mut text)
            }
            Self::Error(error) => {
                if let Some(panel) = &error.previous_panel {
                    panel.append_details(&mut text);
                } else {
                    text.push_str("\n专用服：尚未读取状态");
                }
                text.push_str(&format!(
                    "\n异常 [{}] {}\n{}",
                    error.code, error.message_zh, error.detail
                ));
            }
            _ => text.push_str("\n专用服：尚未读取状态"),
        }
        let log_dir = log_dir.or(match self {
            Self::Error(error) => error.log_dir.as_deref(),
            _ => None,
        });
        let log = log_dir.map_or_else(
            || "日志文件：无法初始化 launcher.log".into(),
            |dir| format!("日志文件：{}", dir.join("launcher.log").display()),
        );
        text.push_str(&format!("\n{log}"));
        text
    }
}

impl RunningStatus {
    fn status_line(&self) -> String {
        let mut text = format!("专用服：{}", phase_zh(self.server_phase));
        if let Some(error) = &self.last_runtime_error {
            text.push_str(&format!(" · [{}] {}", error.code, error.title_zh));
        }
        text
    }

    fn append_details(&self, text: &mut String) {
        text.push_str(&format!("\n专用服：{}", phase_zh(self.server_phase)));
        if let Some(error) = &self.last_runtime_error {
            text.push_str(&format!(
                "\n最近异常 [{}] {}\n处理建议：{}",
                error.code, error.title_zh, error.action_zh
            ));
        }
    }
}

fn phase_zh(phase: ServerPhase) -> &'static str {
    match phase {
        ServerPhase::Unconfigured => "未配置",
        ServerPhase::Stopped => "已停止",
        ServerPhase::Starting => "启动中",
        ServerPhase::Running => "运行中",
        ServerPhase::SavingStop | ServerPhase::Stopping => "停止中",
        ServerPhase::StopStalled => "停止超时",
        ServerPhase::RestartWait => "等待重启",
        ServerPhase::CrashLocked => "崩溃锁定",
        ServerPhase::RecoveryRequired => "需要恢复",
    }
}

fn tooltip_limit(text: &str) -> String {
    if text.encode_utf16().count() <= 127 {
        return text.to_owned();
    }
    // NOTIFYICONDATAW reserves the 128th UTF-16 unit for NUL.
    let mut remaining = 126;
    let mut short = String::new();
    for ch in text.chars() {
        if ch.len_utf16() > remaining {
            break;
        }
        short.push(ch);
        remaining -= ch.len_utf16();
    }
    short.push('…');
    short
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::process::errors::card_for;

    #[test]
    fn server_phases_runtime_failure_retry_and_shutdown_are_live() {
        let mut state = TrayState::Starting;
        let running = RunningStatus {
            server_phase: ServerPhase::Unconfigured,
            last_runtime_error: None,
        };
        assert!(state.tooltip().contains("启动中"));
        assert!(!state.can_retry());
        state.ready(running.clone());
        assert!(state.tooltip().contains("运行中 · 专用服：未配置"));
        for (phase, zh) in [
            (ServerPhase::Stopped, "已停止"),
            (ServerPhase::Starting, "启动中"),
            (ServerPhase::Running, "运行中"),
            (ServerPhase::SavingStop, "停止中"),
            (ServerPhase::Stopping, "停止中"),
            (ServerPhase::StopStalled, "停止超时"),
            (ServerPhase::RestartWait, "等待重启"),
            (ServerPhase::CrashLocked, "崩溃锁定"),
            (ServerPhase::RecoveryRequired, "需要恢复"),
        ] {
            state.update_server(phase, None);
            assert!(state.menu_status().1.contains(zh));
            assert!(state.tooltip().contains(zh));
        }
        state.update_server(
            ServerPhase::CrashLocked,
            Some(card_for("BOOT_TIMEOUT", None)),
        );
        state.update_server(ServerPhase::Stopped, None);
        assert!(state.details(None).contains("最近异常 [BOOT_TIMEOUT]"));

        assert!(state.fail(
            AppError::new("INTERNAL", "本机服务意外停止"),
            "运行期间停止",
            None
        ));
        assert!(state.menu_status().0.contains("运行异常 [INTERNAL]"));
        assert!(state.details(None).contains("专用服：已停止"));
        assert!(!state.panel_available());
        assert!(state.retry());
        state.ready(running);
        state.shutdown();
        assert_eq!(state.menu_status().0, "状态：正在退出");
        assert!(
            state.panel_available(),
            "a stalled stop keeps the panel usable"
        );
        assert!(!state.fail(AppError::new("INTERNAL", "停止失败"), "退出期间", None));

        let mut error = TrayState::Starting;
        error.fail(
            AppError::new("INVALID_PATH", "数据目录无效"),
            "解析失败",
            None,
        );
        error.shutdown();
        assert_eq!(error, TrayState::ShuttingDown(None));
    }

    #[test]
    fn tooltip_truncates_long_chinese_and_supplementary_characters() {
        let mut state = TrayState::Starting;
        state.fail(
            AppError::new("INVALID_PATH", "无法访问📁".repeat(150)),
            "解析数据目录失败",
            Some(PathBuf::from("test-logs")),
        );
        let tooltip = state.tooltip();
        assert!(tooltip.starts_with("TrainTripWorld 启动器 · 异常 [INVALID_PATH]"));
        assert!(tooltip.ends_with('…'));
        assert!(tooltip.chars().count() <= 127);
        assert!(tooltip.encode_utf16().count() <= 127);
        assert!(!tooltip.contains('�'));
    }
}
