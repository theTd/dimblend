use std::sync::OnceLock;

use regex::Regex;
use serde::Deserialize;

use crate::core::{
    error::AppError,
    types::{ErrorCard, Seq, Severity},
};

#[derive(Deserialize)]
struct RuleSpec {
    code: String,
    priority: u16,
    pattern: String,
    title_zh: String,
    action_zh: String,
}

struct Rule {
    spec: RuleSpec,
    pattern: Regex,
}

fn rules() -> &'static [Rule] {
    static RULES: OnceLock<Vec<Rule>> = OnceLock::new();
    RULES.get_or_init(|| {
        let mut specs: Vec<RuleSpec> =
            serde_json::from_str(include_str!("../../contracts/error-rules.json"))
                .expect("embedded error rule schema");
        specs.sort_by_key(|spec| spec.priority);
        specs
            .into_iter()
            .map(|spec| Rule {
                pattern: Regex::new(&spec.pattern).expect("embedded error rule regex"),
                spec,
            })
            .collect()
    })
}

fn ansi() -> &'static Regex {
    static ANSI: OnceLock<Regex> = OnceLock::new();
    ANSI.get_or_init(|| {
        Regex::new(r"\x1b(?:\[[0-?]*[ -/]*[@-~]|\][^\x07\x1b]*(?:\x07|\x1b\\))").unwrap()
    })
}

pub fn strip_ansi(line: &str) -> std::borrow::Cow<'_, str> {
    ansi().replace_all(line, "")
}

fn rule_card(rule: &Rule, evidence_line_seq: Option<Seq>) -> ErrorCard {
    ErrorCard {
        code: rule.spec.code.clone(),
        title_zh: rule.spec.title_zh.clone(),
        action_zh: rule.spec.action_zh.clone(),
        severity: Severity::Error,
        evidence_line_seq,
    }
}

pub fn match_error(line: &str, seq: Seq) -> Option<ErrorCard> {
    let line = strip_ansi(line);
    let rule = rules().iter().find(|rule| rule.pattern.is_match(&line))?;
    (rule.spec.code != "BENIGN_OPTIONAL_MIXIN_WARN").then(|| rule_card(rule, Some(seq)))
}

/// Sequence order determines the primary cause across both pipes. Runtime
/// operation errors can also be shown while the JVM is still running.
#[derive(Default)]
pub struct RunErrors {
    primary: Option<ErrorCard>,
    live: Option<ErrorCard>,
}

impl RunErrors {
    pub fn observe(&mut self, line: &str, seq: Seq, ready: bool) {
        let precedes = |card: Option<&ErrorCard>| {
            card.and_then(|card| card.evidence_line_seq)
                .is_none_or(|earlier| seq < earlier)
        };
        let primary = precedes(self.primary.as_ref());
        let live = ready && precedes(self.live.as_ref());
        if (primary || live)
            && let Some(card) = match_error(line, seq)
        {
            if live
                && matches!(
                    card.code.as_str(),
                    "RELOAD_FAILED"
                        | "SAVE_FAILED"
                        | "ROTATING_DIMENSION"
                        | "OUT_OF_MEMORY"
                        | "DISK_FULL"
                )
            {
                self.live = Some(card.clone());
            }
            if primary {
                self.primary = Some(card);
            }
        }
    }

    pub fn primary(&self) -> Option<&ErrorCard> {
        self.primary.as_ref()
    }

    pub fn live(&self) -> Option<&ErrorCard> {
        self.live.as_ref()
    }
}

pub fn card_for(code: &str, evidence_line_seq: Option<Seq>) -> ErrorCard {
    if let Some(rule) = rules().iter().find(|rule| rule.spec.code == code) {
        return rule_card(rule, evidence_line_seq);
    }
    let (title, action) = match code {
        "BOOT_TIMEOUT" => ("服务器启动超时", "查看控制台的启动进度及首次异常。"),
        "SAVE_ACK_TIMEOUT" => ("保存确认超时", "正在继续停服，请检查控制台及刷盘进度。"),
        "SAVE_RESUME_FAILED" => (
            "无法确认自动保存已恢复",
            "请重试恢复自动保存，或正常停止服务器。",
        ),
        "FORCED_STOP" => ("服务器已强制结束", "本次停服未经刷盘确认，请检查世界存档。"),
        "BACKUP_UNSTABLE" => (
            "无法确认世界备份一致",
            "检查控制台和磁盘状态，或停服后重试备份。",
        ),
        "RECOVERY_REQUIRED" => (
            "需要等待上次运行恢复",
            "确认上次服务器已正常退出，再查看面板状态。",
        ),
        "GUARDRAIL" => ("服务器保护设置不符", "恢复锁定值后重新启动。"),
        "RAM_INSUFFICIENT" => ("可分配内存不足", "释放主机内存或调整服务器堆大小。"),
        _ => ("启动器操作失败", "查看控制台和操作详情。"),
    };
    ErrorCard {
        code: code.into(),
        title_zh: title.into(),
        action_zh: action.into(),
        severity: Severity::Error,
        evidence_line_seq,
    }
}

pub fn structured_card(error: &AppError) -> ErrorCard {
    error.details.card.clone().unwrap_or_else(|| {
        let mut card = card_for(&error.code, None);
        if card.title_zh == "启动器操作失败" {
            card.title_zh.clone_from(&error.message_zh);
        }
        card
    })
}
