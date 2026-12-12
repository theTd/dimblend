use std::fs::{self, File};
use std::io::{self, BufRead, BufReader, Read, Write};
use std::path::{Path, PathBuf};
use std::sync::OnceLock;
use std::time::{Duration, SystemTime};

use regex::{Regex, RegexSet};
use serde::{Deserialize, Serialize};
use uuid::Uuid;
use zip::{CompressionMethod, ZipArchive, ZipWriter, write::SimpleFileOptions};

use crate::core::{
    config::LauncherConfig,
    error::{AppError, AppResult},
    paths::{
        DataPaths, check_no_links, create_private_dirs, disk_reserve_bytes, disk_space,
        is_link_or_reparse, open_regular_path,
    },
    properties::Properties,
    types::{DiffRow, HeapPolicy, OperationStage},
};

use crate::importer::java::{MAX_TRACE_ENTRIES, ProbeOutcome, ProbeTrace};

pub use crate::core::JavaSource;

pub const DOWNLOAD_TTL: Duration = Duration::from_secs(30 * 60);
const MAX_LOG_BYTES: usize = 8 * 1024 * 1024;
const MAX_TOTAL_BYTES: usize = 64 * 1024 * 1024;
const MAX_RECORD_BYTES: usize = 64 * 1024;
const REDACTED: &str = "[已脱敏]";
const OMIT_SENSITIVE: &str = "[已删除凭据行]";

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub(crate) struct FailedOperation {
    pub code: String,
    pub message_zh: String,
    pub phase: OperationStage,
    pub timestamp: String,
}

#[derive(Debug, Clone, Default)]
pub struct DiagnosticContext {
    pub java_major: Option<u8>,
    pub java_source: Option<JavaSource>,
    pub manifest_diff: Vec<DiffRow>,
    pub(crate) java_trace: Vec<ProbeTrace>,
    pub(crate) last_failure: Option<FailedOperation>,
}

#[derive(Serialize)]
struct IndexNote {
    entry: String,
    truncated: bool,
    redactions: usize,
    error: Option<String>,
}

struct Redactor {
    local_names: Vec<Regex>,
}

impl Redactor {
    fn new(paths: &DataPaths) -> Self {
        let mut values: Vec<_> = [
            "USER",
            "USERNAME",
            "HOME",
            "USERPROFILE",
            "COMPUTERNAME",
            "HOSTNAME",
        ]
        .into_iter()
        .filter_map(|name| std::env::var(name).ok())
        .collect();
        if let Some(home) = directories::BaseDirs::new() {
            values.push(home.home_dir().to_string_lossy().into_owned());
            if let Some(name) = home.home_dir().file_name().and_then(|name| name.to_str()) {
                values.push(name.into());
            }
        }
        values.push(paths.root.to_string_lossy().into_owned());
        if let Some(host) = sysinfo::System::host_name() {
            values.push(host);
        }
        values.sort_by_key(|value| std::cmp::Reverse(value.len()));
        values.dedup();
        let local_names = values
            .into_iter()
            .filter(|value| !value.is_empty())
            .map(|value| {
                let pattern = regex::escape(&value);
                let pattern = if value.contains(['/', '\\']) {
                    pattern
                } else {
                    format!(r"\b{pattern}\b")
                };
                Regex::new(&format!("(?i){pattern}")).expect("escaped local identity")
            })
            .collect();
        Self { local_names }
    }

    fn line(&self, line: &str) -> String {
        // Omitting a credential-bearing record also covers quoted, escaped,
        // whitespace-separated and structured values without guessing their end.
        static SENSITIVE: OnceLock<RegexSet> = OnceLock::new();
        let sensitive = SENSITIVE.get_or_init(|| RegexSet::new([
            r#"(?i)(?:\b[a-z0-9_.-]*(?:password|passwd|pwd|secret|token|csrf|cookies?|session[_-]?id|api[_-]?key|tls[_-]?key|private[_-]?key|authorization|credentials?|phc)[a-z0-9_.-]*\b["']?\s*(?:[:=]|\s)|--(?:username|uuid)\b)"#,
            r"(?i)\$argon2(?:id|i|d)\$|\$scrypt\$|\$2[aby]\$|<\s*/?\s*access[-_]?token\s*>",
            r"(?i)\b(?:Bearer|Basic)\s+[a-z0-9_+/=-]{4,}",
            r"\beyJ[A-Za-z0-9_-]*\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]*",
            r#"(?i)\b(?:java command|command line|jvm args|java_tool_options|jdk_java_options|_java_options|environment variables|VM Arguments)\s*[:=]"#,
            r#"(?i)\b(?:username|user(?:[._-](?:name|home))?|hostname|rcon[._-](?:ip|address|host)|computername|host|server-ip)\b["']?\s*[:=]"#,
        ]).expect("diagnostic secret patterns"));
        let clean = super::errors::strip_ansi(line);
        let clean: String = clean
            .chars()
            .filter(|c| !c.is_control() || *c == '\t')
            .collect();
        if sensitive.is_match(&clean) {
            return OMIT_SENSITIVE.into();
        }
        static IDENTIFIERS: OnceLock<Regex> = OnceLock::new();
        let identifiers = IDENTIFIERS.get_or_init(|| Regex::new(concat!(
            r#"(?i)\b(?:[a-z][a-z0-9+.-]*://|www\.)[^\s<>"']+"#,
            r#"|(?:\\\\\?\\)?\b[a-z]:[\\/][^\r\n<>"]*"#,
            r#"|/(?:home|Users)/[^\\/\s"'<>,;)]+"#,
            r#"|/root(?:/|\b)|\\\\[a-z0-9_.-]+\\[^\r\n<>"]+"#,
            r"|\b(?:\d{1,3}\.){3}\d{1,3}\b",
            r"|(?:[0-9a-f]{0,4}:){2,}[0-9a-f]{0,4}(?:%[a-z0-9_.-]+)?",
            r"|\b(?:[a-z0-9-]+\.)+(?:local|localhost|lan|internal|localdomain|home|corp|intranet|private|test|invalid|onion|ts\.net)\b",
            r"|\b[a-z0-9][a-z0-9.-]*:\d{2,5}\b",
            r"|(?:^|\s)<[a-z0-9_]{1,16}>",
            r"|\b[a-z0-9_]{1,16}(?: joined the game| left the game| lost connection:|\[/)",
            r"|\bUUID of player [a-z0-9_]{1,16} is [a-z0-9-]+"
        )).expect("diagnostic identity patterns"));
        let mut clean = identifiers.replace_all(&clean, REDACTED).into_owned();
        for value in &self.local_names {
            clean = value.replace_all(&clean, REDACTED).into_owned();
        }
        clean
    }
}

#[derive(Default)]
struct RedactionState {
    pem: bool,
    access_token: bool,
    system_dump: bool,
}

impl RedactionState {
    fn line(&mut self, redactor: &Redactor, original: &str) -> Option<String> {
        let line = super::errors::strip_ansi(original);
        if line.contains("-----BEGIN ") {
            self.pem = !line.contains("-----END ");
            return Some(REDACTED.into());
        }
        if self.pem {
            self.pem = !line.contains("-----END ");
            return None;
        }
        let lower = line.to_ascii_lowercase();
        if lower.contains("<accesstoken>") {
            self.access_token =
                !lower.contains("</accesstoken>") && lower.trim_end().ends_with("<accesstoken>");
            return Some(REDACTED.into());
        }
        if self.access_token {
            self.access_token = !lower.contains("</accesstoken>");
            return None;
        }
        // HotSpot writes raw command lines and process environment under these
        // headings. Their values are free-form, so omit the whole paragraph.
        if ["environment variables:", "vm arguments:", "command line:"]
            .iter()
            .any(|prefix| lower.trim_start().starts_with(*prefix))
        {
            self.system_dump = true;
            return Some(REDACTED.into());
        }
        if self.system_dump {
            self.system_dump = !line.trim().is_empty();
            return None;
        }
        Some(redactor.line(original))
    }
}

/// Track redaction state before the retained tail, so a PEM or JVM environment
/// block that begins before the cutoff cannot expose its continuation.
fn redact_log(file: File, redactor: &Redactor, cap: usize) -> io::Result<(Vec<u8>, bool, usize)> {
    let size = file.metadata()?.len();
    let skip = size.saturating_sub(cap as u64);
    let mut reader = BufReader::new(file.take(size));
    let mut retained = Vec::new();
    let mut record = Vec::with_capacity(4096);
    let mut state = RedactionState::default();
    let mut offset = 0_u64;
    let mut redactions = 0;
    let mut truncated = skip > 0;
    loop {
        record.clear();
        let read = reader
            .by_ref()
            .take((MAX_RECORD_BYTES + 1) as u64)
            .read_until(b'\n', &mut record)?;
        if read == 0 {
            break;
        }
        let keep = offset >= skip;
        offset += read as u64;
        if read > MAX_RECORD_BYTES {
            // Treat an oversized record, and the rest of the file, as opaque.
            // It may contain the beginning of a multiline credential.
            truncated = true;
            break;
        }
        let original = String::from_utf8_lossy(&record);
        let original = original.trim_end_matches(['\r', '\n']);
        let redacted = state.line(redactor, original);
        if !keep {
            continue;
        }
        redactions += usize::from(redacted.as_deref() != Some(original));
        if let Some(line) = redacted {
            if retained.len() + line.len() + 1 > cap {
                truncated = true;
                break;
            }
            retained.extend_from_slice(line.as_bytes());
            retained.push(b'\n');
        }
    }
    Ok((retained, truncated, redactions))
}

fn recent(directory: &Path, filter: impl Fn(&str) -> bool) -> AppResult<Vec<PathBuf>> {
    check_no_links(directory)?;
    if !directory.try_exists()? {
        return Ok(Vec::new());
    }
    let mut entries = Vec::new();
    for entry in fs::read_dir(directory)? {
        let entry = entry?;
        let metadata = fs::symlink_metadata(entry.path())?;
        if metadata.is_file()
            && !is_link_or_reparse(&metadata)
            && entry.file_name().to_str().is_some_and(&filter)
        {
            entries.push((metadata.modified()?, entry.file_name(), entry.path()));
        }
    }
    entries.sort_by(|a, b| b.0.cmp(&a.0).then_with(|| a.1.cmp(&b.1)));
    Ok(entries
        .into_iter()
        .take(3)
        .map(|(_, _, path)| path)
        .collect())
}

struct Export {
    writer: ZipWriter<File>,
    redactor: Redactor,
    remaining: usize,
    notes: Vec<IndexNote>,
}

impl Export {
    fn note(&mut self, entry: &str, truncated: bool, redactions: usize, error: Option<String>) {
        self.notes.push(IndexNote {
            entry: entry.into(),
            truncated,
            redactions,
            error,
        });
    }

    fn write(&mut self, entry: &str, content: &[u8]) -> AppResult<()> {
        if content.len() > self.remaining {
            return Err(AppError::new("IMPORT_LIMIT", "诊断包超过大小限制"));
        }
        self.writer
            .start_file(
                entry,
                SimpleFileOptions::default().compression_method(CompressionMethod::Stored),
            )
            .map_err(|_| AppError::new("INTERNAL", "无法写入诊断 ZIP"))?;
        self.writer.write_all(content)?;
        self.remaining -= content.len();
        Ok(())
    }

    fn log(&mut self, name: &str, input: &Path) -> AppResult<()> {
        let cap = self.remaining.saturating_sub(128 * 1024).min(MAX_LOG_BYTES);
        let result =
            open_regular_path(input).and_then(|file| Ok(redact_log(file, &self.redactor, cap)?));
        match result {
            Ok((bytes, truncated, count)) => {
                self.write(name, &bytes)?;
                self.note(name, truncated, count, None);
            }
            Err(_) => self.note(name, false, 0, Some("日志缺失或无法安全读取".into())),
        }
        Ok(())
    }
}

fn properties_view(path: &Path) -> AppResult<Vec<u8>> {
    let mut raw = Vec::new();
    open_regular_path(path)?
        .take(256 * 1024 + 1)
        .read_to_end(&mut raw)?;
    if raw.len() > 256 * 1024 {
        return Err(AppError::new("IMPORT_LIMIT", "服务器设置文件过大"));
    }
    let parsed = Properties::from_bytes(&raw)?;
    let mut output = Properties::default();
    for key in [
        "server-port",
        "max-players",
        "view-distance",
        "simulation-distance",
        "max-tick-time",
        "spawn-protection",
    ] {
        if let Some(value) = parsed.get(key).and_then(|value| value.parse::<u32>().ok()) {
            output.set(key, &value.to_string());
        }
    }
    for key in ["online-mode", "allow-flight", "hardcore", "pvp"] {
        if let Some(value @ ("true" | "false")) = parsed.get(key) {
            output.set(key, value);
        }
    }
    if let Some(value @ ("peaceful" | "easy" | "normal" | "hard" | "0" | "1" | "2" | "3")) =
        parsed.get("difficulty")
    {
        output.set("difficulty", value);
    }
    for (name, value) in [("level-name", "world"), ("level-type", "dimblend:rotating")] {
        if parsed.get(name) == Some(value) {
            output.set(name, value);
        }
    }
    Ok(output.to_bytes())
}

fn json(value: &impl Serialize) -> AppResult<Vec<u8>> {
    serde_json::to_vec_pretty(value).map_err(|_| AppError::new("INTERNAL", "无法编码诊断数据"))
}

fn manifest_view(rows: &[DiffRow], redactor: &Redactor) -> Vec<DiffRow> {
    rows.iter()
        .map(|row| DiffRow {
            path: redactor.line(&row.path),
            action: row.action,
            old_sha256: row
                .old_sha256
                .as_ref()
                .filter(|hash| crate::core::manifest::valid_sha256(hash))
                .cloned(),
            new_sha256: row
                .new_sha256
                .as_ref()
                .filter(|hash| crate::core::manifest::valid_sha256(hash))
                .cloned(),
            reason_code: row
                .reason_code
                .as_ref()
                .filter(|code| {
                    code.len() <= 64 && code.bytes().all(|b| b.is_ascii_uppercase() || b == b'_')
                })
                .map(|code| redactor.line(code)),
        })
        .collect()
}

pub fn export_diagnostics(paths: &DataPaths, context: &DiagnosticContext) -> AppResult<Uuid> {
    create_private_dirs(&paths.diagnostics)?;
    let id = Uuid::new_v4();
    let part = tempfile::Builder::new()
        .prefix("diag-")
        .suffix(".part")
        .tempfile_in(&paths.diagnostics)?;
    let mut export = Export {
        writer: ZipWriter::new(part.reopen()?),
        redactor: Redactor::new(paths),
        // Reserve room for the ZIP container and the diagnostic index.
        remaining: MAX_TOTAL_BYTES - 64 * 1024,
        notes: Vec::new(),
    };
    export.log("logs/launcher.log", &paths.logs.join("launcher.log"))?;
    export.log("logs/latest.log", &paths.server.join("logs/latest.log"))?;
    for (directory, prefix, suffix) in [
        (paths.server.join("crash-reports"), "crash-reports/", ".txt"),
        (paths.server.clone(), "hs_err/", ".log"),
    ] {
        match recent(&directory, |name| {
            if prefix == "hs_err/" {
                name.strip_prefix("hs_err_pid")
                    .and_then(|name| name.strip_suffix(suffix))
                    .is_some_and(|pid| !pid.is_empty() && pid.bytes().all(|b| b.is_ascii_digit()))
            } else {
                // Vanilla crash reports are text; some environments use .log.
                name.ends_with(".txt") || name.ends_with(".log")
            }
        }) {
            Ok(files) => {
                for (index, file) in files.iter().enumerate() {
                    export.log(&format!("{prefix}{}{suffix}", index + 1), file)?;
                }
            }
            Err(_) => export.note(prefix, false, 0, Some("无法安全列出日志目录".into())),
        }
    }

    let failure = context.last_failure.clone().map(|mut failure| {
        let mut redaction = RedactionState::default();
        failure.message_zh = failure
            .message_zh
            .lines()
            .take(32)
            .filter_map(|line| {
                redaction.line(
                    &export.redactor,
                    &line[..line.floor_char_boundary(line.len().min(2048))],
                )
            })
            .collect::<Vec<_>>()
            .join("\n");
        failure
    });
    export.write("last-failed-operation.json", &json(&failure)?)?;
    export.write("java-probe-trace.json", &json(&context.java_trace)?)?;

    match LauncherConfig::load(&paths.config) {
        Ok(config) => {
            let mut sanitized = format!(
                "schema_version = {}\nsetup_complete = {}\nrevision = {}\n\n[web]\nmode = \"{}\"\nport = {}\n\n[server]\nram_mib = {}\nauto_restart = {}\njava_path_configured = {}\n",
                config.schema_version,
                config.setup_complete,
                config.revision,
                if config.web.mode == crate::core::types::SessionMode::Local {
                    "local"
                } else {
                    "remote"
                },
                config.web.port,
                config.server.ram_mib,
                config.server.auto_restart,
                config.server.java_path.is_some(),
            );
            if let Some(source) = context.java_source {
                let source = serde_json::to_string(&source)
                    .map_err(|_| AppError::new("INTERNAL", "无法编码 Java 来源"))?;
                sanitized.push_str(&format!("java_source = {source}\n"));
            }
            export.write("launcher.redacted.toml", sanitized.as_bytes())?;
            export.note("launcher.redacted.toml", false, 1, None);
        }
        Err(_) => export.note(
            "launcher.redacted.toml",
            false,
            0,
            Some("启动器配置无法解析".into()),
        ),
    }
    match properties_view(&paths.server.join("server.properties")) {
        Ok(bytes) => {
            export.write("server.properties.redacted", &bytes)?;
            export.note("server.properties.redacted", false, 1, None);
        }
        Err(_) => export.note(
            "server.properties.redacted",
            false,
            0,
            Some("服务器设置缺失或无法解析".into()),
        ),
    }

    let rows = manifest_view(&context.manifest_diff, &export.redactor);
    let diff = json(&rows)?;
    if diff.len() <= MAX_LOG_BYTES.min(export.remaining.saturating_sub(8192)) {
        export.write("manifest-diff.json", &diff)?;
    } else {
        export.write("manifest-diff.json", b"[]")?;
        export.note(
            "manifest-diff.json",
            true,
            0,
            Some("差异超出诊断包限额".into()),
        );
    }
    let mut host = sysinfo::System::new();
    host.refresh_memory();
    let (total_ram, available_ram) = crate::core::effective_system_memory(&host);
    let disk = disk_space(&paths.root).ok();
    let summary = json(&serde_json::json!({
        "os": std::env::consts::OS,
        "arch": std::env::consts::ARCH,
        "total_ram_bytes": total_ram,
        "available_ram_bytes": available_ram,
        "disk_free_bytes": disk.map(|(available, _)| available),
        "data_dir_drive": crate::core::paths::drive_letter(&paths.root),
        "total_disk_bytes": disk.map(|(_, total)| total),
        "reserve_bytes": disk.map(|(_, total)| disk_reserve_bytes(total)),
        "heap_policy": crate::core::compute_heap_policy(total_ram / 1_048_576, available_ram / 1_048_576),
        "java_major": context.java_major,
        "java_source": context.java_source,
    }))?;
    export.write("host-summary.json", &summary)?;
    let index = json(&export.notes)?;
    export.write("diagnostic-index.json", &index)?;
    export
        .writer
        .finish()
        .map_err(|_| AppError::new("INTERNAL", "无法完成诊断 ZIP"))?
        .sync_all()?;
    if part.as_file().metadata()?.len() > MAX_TOTAL_BYTES as u64 {
        return Err(AppError::new("IMPORT_LIMIT", "诊断包超过大小限制"));
    }
    part.persist_noclobber(paths.diagnostics.join(format!("{id}.zip")))
        .map_err(|error| error.error)?;
    Ok(id)
}

fn download_error() -> AppError {
    AppError::new("NOT_FOUND", "诊断包不存在或已过期")
}

fn archive_entry_allowed(name: &str) -> bool {
    matches!(
        name,
        "logs/latest.log"
            | "logs/launcher.log"
            | "last-failed-operation.json"
            | "java-probe-trace.json"
            | "launcher.redacted.toml"
            | "server.properties.redacted"
            | "manifest-diff.json"
            | "host-summary.json"
            | "diagnostic-index.json"
            | "crash-reports/1.txt"
            | "crash-reports/2.txt"
            | "crash-reports/3.txt"
            | "hs_err/1.log"
            | "hs_err/2.log"
            | "hs_err/3.log"
    )
}

pub fn open_diagnostic(paths: &DataPaths, id: Uuid) -> AppResult<File> {
    let file = open_regular_path(&paths.diagnostics.join(format!("{id}.zip")))
        .map_err(|_| download_error())?;
    let metadata = file.metadata()?;
    let age = SystemTime::now()
        .duration_since(metadata.modified()?)
        .map_err(|_| download_error())?;
    if age >= DOWNLOAD_TTL || metadata.len() > MAX_TOTAL_BYTES as u64 {
        return Err(download_error());
    }
    let redactor = Redactor::new(paths);
    let mut archive = ZipArchive::new(file).map_err(|_| download_error())?;
    let mut names = std::collections::BTreeSet::new();
    let mut remaining = MAX_TOTAL_BYTES as u64;
    for n in 0..archive.len() {
        let mut entry = archive.by_index(n).map_err(|_| download_error())?;
        let name = entry.name().to_owned();
        if !archive_entry_allowed(&name)
            || !names.insert(name.clone())
            || entry.is_dir()
            || !matches!(
                entry.unix_mode().unwrap_or_default() & 0o170000,
                0 | 0o100000
            )
            || entry.size() > remaining
            || entry.size() > MAX_LOG_BYTES as u64
        {
            return Err(download_error());
        }
        let mut bytes = Vec::new();
        let size = entry.size();
        entry
            .by_ref()
            .take(size + 1)
            .read_to_end(&mut bytes)
            .map_err(|_| download_error())?;
        if bytes.len() as u64 != size {
            return Err(download_error());
        }
        remaining -= size;
        let text = std::str::from_utf8(&bytes).map_err(|_| download_error())?;
        verify_redacted(&name, text, &redactor)?;
    }
    if ![
        "host-summary.json",
        "diagnostic-index.json",
        "manifest-diff.json",
        "java-probe-trace.json",
        "last-failed-operation.json",
    ]
    .iter()
    .all(|name| names.contains(*name))
    {
        return Err(download_error());
    }
    let mut file = archive.into_inner();
    io::Seek::rewind(&mut file)?;
    Ok(file)
}

fn verify_redacted(name: &str, text: &str, redactor: &Redactor) -> AppResult<()> {
    if ["logs/", "crash-reports/", "hs_err/"]
        .iter()
        .any(|prefix| name.starts_with(*prefix))
    {
        let mut state = RedactionState::default();
        if text
            .lines()
            .all(|line| state.line(redactor, line).as_deref() == Some(line))
        {
            return Ok(());
        }
        return Err(download_error());
    }
    // A generated JSON/TOML payload is revalidated before serving. Typed
    // values prevent a replaced ZIP member from introducing arbitrary fields.
    let valid = match name {
        "server.properties.redacted" => {
            Properties::parse(text).is_ok()
                && text.lines().all(|line| {
                    let Some((key, value)) = line.split_once('=') else {
                        return false;
                    };
                    match key {
                        "server-port"
                        | "max-players"
                        | "view-distance"
                        | "simulation-distance"
                        | "max-tick-time"
                        | "spawn-protection" => value.parse::<u32>().is_ok(),
                        "online-mode" | "allow-flight" | "hardcore" | "pvp" => {
                            matches!(value, "true" | "false")
                        }
                        "difficulty" => matches!(
                            value,
                            "peaceful" | "easy" | "normal" | "hard" | "0" | "1" | "2" | "3"
                        ),
                        "level-name" => value == "world",
                        "level-type" => {
                            matches!(value, "dimblend:rotating" | "dimblend\\:rotating")
                        }
                        _ => false,
                    }
                })
        }
        "manifest-diff.json" => serde_json::from_str::<Vec<DiffRow>>(text)
            .is_ok_and(|rows| manifest_view(&rows, redactor) == rows),
        "last-failed-operation.json" => serde_json::from_str::<Option<FailedOperation>>(text)
            .is_ok_and(|failure| {
                failure.is_none_or(|failure| {
                    static TIMESTAMP: OnceLock<Regex> = OnceLock::new();
                    let mut state = RedactionState::default();
                    failure.code.len() <= 64
                        && !failure.code.is_empty()
                        && failure.code.bytes().all(|byte| {
                            byte.is_ascii_uppercase() || byte.is_ascii_digit() || byte == b'_'
                        })
                        && TIMESTAMP
                            .get_or_init(|| {
                                Regex::new(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$").unwrap()
                            })
                            .is_match(&failure.timestamp)
                        && failure.message_zh.lines().count() <= 32
                        && failure
                            .message_zh
                            .lines()
                            .all(|line| state.line(redactor, line).as_deref() == Some(line))
                })
            }),
        "java-probe-trace.json" => {
            serde_json::from_str::<Vec<ProbeTrace>>(text).is_ok_and(|entries| {
                entries.len() <= MAX_TRACE_ENTRIES
                    && entries.iter().all(|entry| {
                        matches!(entry.executable.as_str(), "java" | "java.exe")
                            && (entry.source == JavaSource::Path) == entry.path_index.is_some()
                            && match entry.outcome {
                                ProbeOutcome::Missing | ProbeOutcome::Unreadable => {
                                    entry.attempt == 0 && entry.major.is_none()
                                }
                                ProbeOutcome::Ok => {
                                    (1..=2).contains(&entry.attempt) && entry.major == Some(21)
                                }
                                ProbeOutcome::Timeout | ProbeOutcome::ProcessError => {
                                    (1..=2).contains(&entry.attempt) && entry.major.is_none()
                                }
                                ProbeOutcome::Unsupported => (1..=2).contains(&entry.attempt),
                            }
                    })
            })
        }
        "host-summary.json" | "diagnostic-index.json" | "launcher.redacted.toml" => {
            verify_metadata(name, text)
        }
        _ => false,
    };
    if valid { Ok(()) } else { Err(download_error()) }
}

#[allow(
    dead_code,
    reason = "Local deserialization schemas validate allowlisted types without displaying their values"
)]
fn verify_metadata(name: &str, text: &str) -> bool {
    #[derive(Deserialize)]
    #[serde(deny_unknown_fields)]
    struct Host {
        os: String,
        arch: String,
        total_ram_bytes: u64,
        available_ram_bytes: u64,
        disk_free_bytes: Option<u64>,
        data_dir_drive: Option<String>,
        total_disk_bytes: Option<u64>,
        reserve_bytes: Option<u64>,
        heap_policy: HeapPolicy,
        java_major: Option<u8>,
        java_source: Option<JavaSource>,
    }
    #[derive(Deserialize)]
    #[serde(deny_unknown_fields)]
    struct Note {
        entry: String,
        truncated: bool,
        redactions: usize,
        error: Option<String>,
    }
    #[derive(Deserialize)]
    #[serde(deny_unknown_fields)]
    struct Launcher {
        schema_version: u32,
        setup_complete: bool,
        revision: u64,
        web: Web,
        server: Server,
    }
    #[derive(Deserialize)]
    #[serde(deny_unknown_fields)]
    struct Web {
        mode: crate::core::types::SessionMode,
        port: u16,
    }
    #[derive(Deserialize)]
    #[serde(deny_unknown_fields)]
    struct Server {
        ram_mib: u64,
        auto_restart: bool,
        java_path_configured: bool,
        java_source: Option<JavaSource>,
    }
    match name {
        "host-summary.json" => serde_json::from_str::<Host>(text).is_ok_and(|host| {
            host.os == std::env::consts::OS
                && host.arch == std::env::consts::ARCH
                && host
                    .data_dir_drive
                    .as_ref()
                    .is_none_or(|drive| matches!(drive.as_bytes(), [b'A'..=b'Z', b':']))
                && host.total_disk_bytes.map(disk_reserve_bytes) == host.reserve_bytes
                && host.disk_free_bytes.is_some() == host.total_disk_bytes.is_some()
                && host.heap_policy
                    == crate::core::compute_heap_policy(
                        host.total_ram_bytes / 1_048_576,
                        host.available_ram_bytes / 1_048_576,
                    )
        }),
        "diagnostic-index.json" => serde_json::from_str::<Vec<Note>>(text).is_ok_and(|notes| {
            notes.iter().all(|note| {
                let Note {
                    entry,
                    error,
                    truncated: _,
                    redactions: _,
                } = note;
                (archive_entry_allowed(entry)
                    || matches!(entry.as_str(), "crash-reports/" | "hs_err/"))
                    && error.as_deref().is_none_or(|message| {
                        matches!(
                            message,
                            "日志缺失或无法安全读取"
                                | "无法安全列出日志目录"
                                | "启动器配置无法解析"
                                | "服务器设置缺失或无法解析"
                                | "差异超出诊断包限额"
                        )
                    })
            })
        }),
        "launcher.redacted.toml" => toml::from_str::<Launcher>(text).is_ok_and(|launcher| {
            let Launcher {
                schema_version,
                setup_complete: _,
                revision: _,
                web: Web { mode: _, port },
                server:
                    Server {
                        ram_mib,
                        auto_restart: _,
                        java_path_configured: _,
                        java_source: _,
                    },
            } = launcher;
            schema_version == 1 && port != 0 && ram_mib >= crate::core::config::HEAP_MIN_MIB
        }),
        _ => false,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn bundle_includes_validated_launcher_and_probe_evidence() {
        let temp = tempfile::tempdir().unwrap();
        let paths = DataPaths::new(temp.path()).unwrap();
        paths.create_layout().unwrap();
        let mut config = LauncherConfig::default();
        config.server.java_path = Some(r"C:\Users\Hidden User\java.exe".into());
        config.save(&paths.config).unwrap();
        fs::write(
            paths.logs.join("launcher.log"),
            concat!(
                "launcher ready\n",
                "probe from C:\\Users\\Hidden User\\bin\\java.exe\n",
                "Authorization: Bearer launcher-secret\n",
                "peer 192.0.2.42\n",
            ),
        )
        .unwrap();

        let context = DiagnosticContext {
            java_major: Some(17),
            java_source: Some(JavaSource::Path),
            java_trace: vec![ProbeTrace {
                source: JavaSource::Path,
                path_index: Some(2),
                executable: "java.exe".into(),
                outcome: ProbeOutcome::Unsupported,
                major: Some(17),
                attempt: 1,
            }],
            last_failure: Some(FailedOperation {
                code: "JAVA21_REQUIRED".into(),
                message_zh: "请检查 192.0.2.42\naccessToken=last-error-secret".into(),
                phase: OperationStage::JavaProbe,
                timestamp: "2026-12-12T05:30:00Z".into(),
            }),
            ..Default::default()
        };
        let id = export_diagnostics(&paths, &context).unwrap();
        let mut archive = ZipArchive::new(open_diagnostic(&paths, id).unwrap()).unwrap();
        let mut read = |entry: &str| {
            let mut text = String::new();
            archive
                .by_name(entry)
                .unwrap()
                .read_to_string(&mut text)
                .unwrap();
            for private in [
                "Hidden User",
                "launcher-secret",
                "192.0.2.42",
                "last-error-secret",
            ] {
                assert!(!text.contains(private));
            }
            text
        };
        assert!(read("logs/launcher.log").contains("launcher ready"));
        let failure: serde_json::Value =
            serde_json::from_str(&read("last-failed-operation.json")).unwrap();
        assert_eq!(failure["phase"], "java_probe");
        assert_eq!(failure["code"], "JAVA21_REQUIRED");
        let trace: serde_json::Value =
            serde_json::from_str(&read("java-probe-trace.json")).unwrap();
        assert_eq!(trace[0]["major"], 17);
        assert_eq!(trace[0]["source"], "path");
        let host: serde_json::Value = serde_json::from_str(&read("host-summary.json")).unwrap();
        assert_eq!(host["java_major"], 17);
        assert_eq!(host["java_source"], "path");
        assert_eq!(host["heap_policy"]["min_mib"], 4096);
        assert!(host.get("data_dir_drive").is_some());
        assert!(host.get("total_disk_bytes").is_some());
        assert!(host.get("reserve_bytes").is_some());
        let config = read("launcher.redacted.toml");
        assert!(config.contains("java_path_configured = true"));
        assert!(config.contains("java_source = \"path\""));
    }

    #[test]
    fn verifier_rejects_paths_and_secrets_in_new_entries() {
        let temp = tempfile::tempdir().unwrap();
        let paths = DataPaths::new(temp.path()).unwrap();
        let redactor = Redactor::new(&paths);
        for (entry, text) in [
            (
                "logs/launcher.log",
                "Authorization: Bearer fabricated-secret",
            ),
            (
                "last-failed-operation.json",
                r#"{"code":"DISK_FULL","message_zh":"host 192.0.2.1","phase":"validating","timestamp":"2026-12-12T05:30:00Z"}"#,
            ),
            (
                "java-probe-trace.json",
                r#"[{"source":"path","path_index":0,"executable":"C:/Users/probe/java.exe","outcome":"ok","major":21,"attempt":1}]"#,
            ),
        ] {
            assert!(verify_redacted(entry, text, &redactor).is_err(), "{entry}");
        }
    }
}
