use std::collections::{HashSet, VecDeque};
use std::env;
use std::ffi::{OsStr, OsString};
use std::fs;
use std::path::{Path, PathBuf};
use std::process::Stdio;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use serde::{Deserialize, Serialize};
use tokio::{io::AsyncReadExt, process::Command};

use crate::core::paths::{
    DataPaths, check_no_links, create_private_dirs, open_regular_path, strip_verbatim_prefix,
};
use crate::core::{AppError, AppResult, JavaSource, OperationStage};
use crate::process::platform::{ProcessKind, spawn_isolated};

use super::download::{self, Artifact, RuntimeMetrics};
use super::zip;

pub const JAVA_ENV_REMOVALS: [&str; 5] = [
    "CLASSPATH",
    "MOD_CLASSES",
    "JAVA_TOOL_OPTIONS",
    "JDK_JAVA_OPTIONS",
    "_JAVA_OPTIONS",
];

fn binary() -> &'static str {
    if cfg!(windows) { "java.exe" } else { "java" }
}

fn java_home(home: &Path) -> PathBuf {
    home.join("bin").join(binary())
}

pub(crate) fn command(java: &Path) -> Command {
    let mut command = Command::new(java);
    for name in JAVA_ENV_REMOVALS {
        command.env_remove(name);
    }
    command.kill_on_drop(true).stdin(Stdio::null());
    #[cfg(windows)]
    command.creation_flags(windows_sys::Win32::System::Threading::CREATE_NO_WINDOW);
    command
}

const PROBE_TIMEOUT: Duration = Duration::from_secs(30);
pub(crate) const MAX_TRACE_ENTRIES: usize = 256;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub(crate) enum ProbeOutcome {
    Missing,
    Unreadable,
    Timeout,
    ProcessError,
    Unsupported,
    Ok,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(deny_unknown_fields)]
pub(crate) struct ProbeTrace {
    pub source: JavaSource,
    pub path_index: Option<usize>,
    pub executable: String,
    pub outcome: ProbeOutcome,
    pub major: Option<u8>,
    pub attempt: u8,
}

#[derive(Clone, Default)]
pub struct ProbeHistory(Arc<Mutex<ProbeState>>);

#[derive(Default)]
struct ProbeState {
    trace: VecDeque<ProbeTrace>,
    latest: Option<ProbeTrace>,
    resolved: Option<PathBuf>,
}

impl ProbeHistory {
    fn record(&self, entry: ProbeTrace) {
        let mut state = self.0.lock().unwrap();
        if !matches!(
            entry.outcome,
            ProbeOutcome::Missing | ProbeOutcome::Unreadable
        ) {
            state.latest = Some(entry.clone());
        }
        if state.trace.len() == MAX_TRACE_ENTRIES {
            state.trace.pop_front();
        }
        let ProbeTrace {
            source,
            path_index,
            executable,
            outcome,
            major,
            attempt,
        } = &entry;
        if matches!(outcome, ProbeOutcome::Timeout | ProbeOutcome::ProcessError) {
            tracing::warn!(?source, ?path_index, %executable, ?outcome, ?major, attempt, "Java probe");
        } else {
            tracing::info!(?source, ?path_index, %executable, ?outcome, ?major, attempt, "Java probe");
        }
        state.trace.push_back(entry);
    }

    pub(crate) fn snapshot(&self) -> (Option<ProbeTrace>, Vec<ProbeTrace>) {
        let state = self.0.lock().unwrap();
        (state.latest.clone(), state.trace.iter().cloned().collect())
    }

    pub(crate) fn status(&self, configured: Option<PathBuf>) -> crate::core::JavaStatus {
        let state = self.0.lock().unwrap();
        crate::core::JavaStatus {
            // Probing works on verbatim paths; the panel shows the DOS spelling.
            path: state
                .resolved
                .clone()
                .or(configured)
                .map(|path| strip_verbatim_prefix(&path)),
            major: state.latest.as_ref().and_then(|probe| probe.major),
            source: state.latest.as_ref().map(|probe| probe.source),
            usable: state
                .latest
                .as_ref()
                .map(|probe| probe.outcome == ProbeOutcome::Ok && state.resolved.is_some()),
        }
    }

    fn resolved(&self, path: Option<PathBuf>) {
        self.0.lock().unwrap().resolved = path;
    }
}

struct Candidate {
    path: PathBuf,
    source: JavaSource,
    path_index: Option<usize>,
}

impl Candidate {
    fn new(path: PathBuf, source: JavaSource) -> Self {
        Self {
            path,
            source,
            path_index: None,
        }
    }

    fn record(
        &self,
        history: &ProbeHistory,
        outcome: ProbeOutcome,
        major: Option<u8>,
        attempt: u8,
    ) {
        history.record(ProbeTrace {
            source: self.source,
            path_index: self.path_index,
            executable: binary().into(),
            outcome,
            major,
            attempt,
        });
    }
}

async fn probe_once(path: &Path, directory: Option<&Path>) -> (ProbeOutcome, Option<u8>) {
    let mut command = command(path);
    command.args(["-XshowSettings:properties", "-version"]);
    if let Some(directory) = directory {
        command.current_dir(directory);
    }
    let Ok(mut process) = spawn_isolated(&mut command, ProcessKind::Installer) else {
        return (ProbeOutcome::ProcessError, None);
    };
    process.child.stdin.take();
    let mut stdout = process.child.stdout.take().unwrap().take(128 * 1024);
    let mut stderr = process.child.stderr.take().unwrap().take(128 * 1024);
    let mut output = Vec::new();
    let mut errors = Vec::new();
    let probe = async {
        tokio::try_join!(
            stdout.read_to_end(&mut output),
            stderr.read_to_end(&mut errors),
            process.child.wait()
        )
    };
    match tokio::time::timeout(PROBE_TIMEOUT, probe).await {
        Ok(Ok((_, _, status))) if status.success() => {
            output.push(b'\n');
            output.extend(errors);
            parse_probe(&String::from_utf8_lossy(&output))
        }
        result => {
            let _ = process.terminate_process_tree();
            let _ = process.child.start_kill();
            let _ = process.child.wait().await;
            let outcome = if result.is_err() {
                ProbeOutcome::Timeout
            } else {
                ProbeOutcome::ProcessError
            };
            (outcome, None)
        }
    }
}

fn parse_probe(output: &str) -> (ProbeOutcome, Option<u8>) {
    let property = |key| {
        output
            .lines()
            .filter_map(|line| line.split_once('='))
            .find_map(|(name, value)| (name.trim() == key).then(|| value.trim()))
    };
    let major = property("java.specification.version")
        .and_then(|version| version.strip_prefix("1.").unwrap_or(version).parse().ok());
    let supported = major == Some(21)
        && property("sun.arch.data.model") == Some("64")
        && property("os.arch").is_some_and(|arch| {
            matches!(
                arch.to_ascii_lowercase().as_str(),
                "amd64" | "x86_64" | "x8664"
            )
        });
    (
        if supported {
            ProbeOutcome::Ok
        } else {
            ProbeOutcome::Unsupported
        },
        major,
    )
}

async fn probe_candidate(
    candidate: &Candidate,
    directory: Option<&Path>,
    history: &ProbeHistory,
) -> bool {
    for attempt in 1..=2 {
        let (outcome, major) = probe_once(&candidate.path, directory).await;
        candidate.record(history, outcome, major, attempt);
        if outcome != ProbeOutcome::Timeout {
            return outcome == ProbeOutcome::Ok;
        }
    }
    false
}

pub async fn probe(path: &Path) -> bool {
    let Ok(path) = std::path::absolute(path) else {
        return false;
    };
    probe_candidate(
        &Candidate::new(path, JavaSource::Configured),
        None,
        &ProbeHistory::default(),
    )
    .await
}

fn unquote(value: &OsStr) -> OsString {
    #[cfg(windows)]
    {
        use std::os::windows::ffi::{OsStrExt, OsStringExt};
        let quote = b'"' as u16;
        let wide: Vec<u16> = value.encode_wide().collect();
        if wide.len() >= 2 && wide.first() == Some(&quote) && wide.last() == Some(&quote) {
            return OsString::from_wide(&wide[1..wide.len() - 1]);
        }
    }
    #[cfg(unix)]
    {
        use std::os::unix::ffi::{OsStrExt, OsStringExt};
        let bytes = value.as_bytes();
        if bytes.len() >= 2 && bytes.first() == Some(&b'"') && bytes.last() == Some(&b'"') {
            return OsString::from_vec(bytes[1..bytes.len() - 1].to_vec());
        }
    }
    #[cfg(not(any(windows, unix)))]
    {
        if let Some(inner) = value
            .to_str()
            .and_then(|s| s.strip_prefix('"').and_then(|s| s.strip_suffix('"')))
        {
            return OsString::from(inner);
        }
    }
    value.to_owned()
}

pub async fn find(explicit: Option<&Path>, portable: &Path) -> AppResult<Option<PathBuf>> {
    discover(explicit, portable, None, &ProbeHistory::default())
        .await
        .map(|found| found.map(|(path, _)| path))
}

pub(crate) async fn discover(
    explicit: Option<&Path>,
    portable: &Path,
    directory: Option<&Path>,
    history: &ProbeHistory,
) -> AppResult<Option<(PathBuf, JavaSource)>> {
    history.resolved(None);
    let portable_java = java_home(portable);
    if let Some(path) = explicit {
        let path = std::path::absolute(unquote(path.as_os_str()))?;
        // `launcher.toml` keeps the DOS spelling while the cache resolves with a
        // verbatim prefix, so the comparison ignores that prefix only.
        let source = if strip_verbatim_prefix(&path) == strip_verbatim_prefix(&portable_java) {
            JavaSource::Portable
        } else {
            JavaSource::Configured
        };
        let candidate = Candidate::new(path, source);
        match fs::metadata(&candidate.path) {
            Err(error) if error.kind() == std::io::ErrorKind::NotFound => {
                candidate.record(history, ProbeOutcome::Missing, None, 0);
            }
            metadata => {
                if !metadata.is_ok_and(|meta| meta.is_file())
                    || (source == JavaSource::Portable
                        && open_regular_path(&candidate.path).is_err())
                {
                    candidate.record(history, ProbeOutcome::Unreadable, None, 0);
                } else if probe_candidate(&candidate, directory, history).await {
                    history.resolved(Some(candidate.path.clone()));
                    return Ok(Some((candidate.path, source)));
                }
                return Err(AppError::new(
                    "JAVA21_REQUIRED",
                    "配置中的 Java 未通过 64 位 Java 21 探测",
                )
                .with_field("java_path"));
            }
        }
    }
    let mut candidates = vec![Candidate::new(portable_java, JavaSource::Portable)];
    if let Some(home) = env::var_os("JAVA_HOME").map(|value| unquote(&value)) {
        candidates.push(Candidate::new(
            java_home(Path::new(&home)),
            JavaSource::JavaHome,
        ));
    }
    if let Some(value) = env::var_os("PATH") {
        candidates.extend(
            env::split_paths(&value)
                .enumerate()
                .map(|(index, dir)| Candidate {
                    path: PathBuf::from(unquote(dir.as_os_str())).join(binary()),
                    source: JavaSource::Path,
                    path_index: Some(index),
                }),
        );
    }
    #[cfg(windows)]
    for home in ["ProgramFiles", "ProgramW6432"]
        .into_iter()
        .filter_map(env::var_os)
    {
        let home = PathBuf::from(home);
        candidates.push(Candidate::new(
            java_home(&home.join("Java/jdk-21")),
            JavaSource::System,
        ));
        candidates.extend(
            versioned_homes(&home.join("Eclipse Adoptium"))
                .into_iter()
                .map(|path| Candidate::new(path, JavaSource::System)),
        );
    }
    #[cfg(unix)]
    candidates.extend(
        versioned_homes(Path::new("/usr/lib/jvm"))
            .into_iter()
            .map(|path| Candidate::new(path, JavaSource::System)),
    );

    let mut seen = HashSet::new();
    for candidate in candidates {
        if !candidate.path.is_absolute() {
            candidate.record(history, ProbeOutcome::Unreadable, None, 0);
            continue;
        }
        if !seen.insert(candidate.path.clone()) {
            continue;
        }
        match fs::metadata(&candidate.path) {
            Ok(meta) if meta.is_file() => {}
            Err(error) if error.kind() == std::io::ErrorKind::NotFound => {
                candidate.record(history, ProbeOutcome::Missing, None, 0);
                continue;
            }
            _ => {
                candidate.record(history, ProbeOutcome::Unreadable, None, 0);
                continue;
            }
        }
        if candidate.source == JavaSource::Portable && open_regular_path(&candidate.path).is_err() {
            candidate.record(history, ProbeOutcome::Unreadable, None, 0);
            continue;
        }
        if probe_candidate(&candidate, directory, history).await {
            history.resolved(Some(candidate.path.clone()));
            return Ok(Some((candidate.path, candidate.source)));
        }
    }
    Ok(None)
}

fn versioned_homes(root: &Path) -> Vec<PathBuf> {
    let mut matches: Vec<_> = fs::read_dir(root)
        .into_iter()
        .flatten()
        .filter_map(Result::ok)
        .filter(|entry| entry.file_name().to_string_lossy().contains("21"))
        .map(|entry| java_home(&entry.path()))
        .collect();
    matches.sort();
    matches
}

pub(crate) async fn prepare(
    paths: &DataPaths,
    staging: &Path,
    explicit: Option<&Path>,
    history: &ProbeHistory,
    lock: &serde_json::Value,
    client: &reqwest::Client,
    metrics: &mut RuntimeMetrics,
    progress: &mut (impl FnMut(OperationStage, u64, Option<u64>) + Send),
) -> AppResult<PathBuf> {
    progress(OperationStage::JavaProbe, 0, None);
    if let Some((java, _)) = discover(explicit, &paths.java, Some(&paths.server), history).await? {
        return Ok(java);
    }
    if !cfg!(target_arch = "x86_64") {
        return Err(AppError::new(
            "JAVA21_REQUIRED",
            "便携 JRE 仅支持 x86-64 主机",
        ));
    }
    let platform = if cfg!(windows) {
        "windows_x64"
    } else if cfg!(target_env = "musl") || Path::new("/etc/alpine-release").is_file() {
        "alpine_linux_x64"
    } else {
        "linux_x64"
    };
    let spec: Artifact = serde_json::from_value(lock["temurin"]["assets"][platform].clone())
        .map_err(|_| AppError::new("INTERNAL", "Temurin 发行锁无效"))?;
    let bundle = staging.join(if cfg!(windows) {
        "temurin.zip"
    } else {
        "temurin.tar.gz"
    });
    if spec.matches(&bundle)? {
        metrics.reused(spec.size_bytes);
    } else {
        let mut transferred = 0;
        download::download(client, &spec, &bundle, &mut |bytes| {
            transferred += bytes;
            metrics.downloaded_bytes += bytes;
            progress(
                OperationStage::JavaInstall,
                transferred,
                Some(spec.size_bytes),
            );
        })
        .await?;
    }
    let extract = tempfile::tempdir_in(staging)?;
    if cfg!(windows) {
        zip::extract_zip(&bundle, extract.path())?;
    } else {
        zip::extract_tar_gz(&bundle, extract.path())?;
    }
    let mut entries = fs::read_dir(extract.path())?;
    let home = entries
        .next()
        .transpose()?
        .map(|entry| entry.path())
        .filter(|path| path.is_dir() && java_home(path).is_file());
    let home = home
        .filter(|_| entries.next().is_none())
        .ok_or_else(|| AppError::new("JAVA21_REQUIRED", "Temurin 归档目录结构无效"))?;
    let candidate = Candidate::new(java_home(&home), JavaSource::Portable);
    if !probe_candidate(&candidate, Some(&paths.server), history).await {
        return Err(AppError::new(
            "JAVA21_REQUIRED",
            "解包后的 Temurin 未通过 Java 21 探测",
        ));
    }
    create_private_dirs(&paths.runtime)?;
    check_no_links(&paths.java)?;
    // The caller serializes this cache installation with setup operations.
    // Move a previous invalid cache aside instead of deleting it.
    let previous = extract.path().join("previous-runtime");
    let had_previous = paths.java.try_exists()?;
    if had_previous {
        fs::rename(&paths.java, &previous)?;
    }
    if let Err(error) = fs::rename(home, &paths.java) {
        if had_previous {
            fs::rename(previous, &paths.java)?;
        }
        return Err(error.into());
    }
    let installed = java_home(&paths.java);
    history.resolved(Some(installed.clone()));
    Ok(installed)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn removes_only_surrounding_path_quotes() {
        let path = r"C:\Program Files\Java\jdk-21\bin";
        assert_eq!(
            unquote(OsStr::new(&format!("\"{path}\""))),
            OsStr::new(path)
        );
        assert_eq!(unquote(OsStr::new(path)), OsStr::new(path));
    }

    #[test]
    fn reports_probed_major_even_when_version_or_arch_is_rejected() {
        let inspect = |version, arch| {
            parse_probe(&format!(
                "java.specification.version = {version}\nsun.arch.data.model = 64\nos.arch = {arch}"
            ))
        };
        assert_eq!(inspect("21", "AMD64"), (ProbeOutcome::Ok, Some(21)));
        assert_eq!(
            inspect("17", "x86_64"),
            (ProbeOutcome::Unsupported, Some(17))
        );
        assert_eq!(
            inspect("1.8", "x86_64"),
            (ProbeOutcome::Unsupported, Some(8))
        );
        assert_eq!(
            inspect("21", "aarch64"),
            (ProbeOutcome::Unsupported, Some(21))
        );
    }

    #[cfg(unix)]
    #[tokio::test]
    async fn missing_persisted_java_falls_back_and_records_result() {
        use std::os::unix::fs::PermissionsExt;
        let scratch = tempfile::tempdir().unwrap();
        let portable = scratch.path().join("portable");
        let executable = java_home(&portable);
        fs::create_dir_all(executable.parent().unwrap()).unwrap();
        fs::write(&executable, "#!/bin/sh\nprintf 'java.specification.version = 21\nsun.arch.data.model = 64\nos.arch = amd64\n' >&2\n").unwrap();
        fs::set_permissions(&executable, fs::Permissions::from_mode(0o700)).unwrap();
        let history = ProbeHistory::default();
        let found = discover(
            Some(&scratch.path().join("old/java")),
            &portable,
            None,
            &history,
        )
        .await
        .unwrap()
        .unwrap();
        assert_eq!(found, (executable, JavaSource::Portable));
        let (latest, trace) = history.snapshot();
        assert_eq!(trace[0].outcome, ProbeOutcome::Missing);
        assert_eq!(latest.unwrap().major, Some(21));
    }
}
