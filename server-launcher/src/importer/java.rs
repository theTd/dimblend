use std::env;
use std::fs;
use std::path::{Path, PathBuf};
use std::process::Stdio;
use std::time::Duration;

use tokio::process::Command;

use crate::core::paths::{DataPaths, check_no_links, create_private_dirs};
use crate::core::{AppError, AppResult, OperationStage};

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

pub async fn probe(path: &Path) -> bool {
    let output = tokio::time::timeout(
        Duration::from_secs(5),
        command(path)
            .args(["-XshowSettings:properties", "-version"])
            .output(),
    )
    .await;
    let Ok(Ok(output)) = output else {
        return false;
    };
    if !output.status.success() {
        return false;
    }
    let mut version = false;
    let mut bits = false;
    let mut arch = false;
    for bytes in [&output.stderr, &output.stdout] {
        for line in String::from_utf8_lossy(bytes).lines() {
            let Some((key, value)) = line.split_once('=') else {
                continue;
            };
            match key.trim() {
                "java.specification.version" => version = value.trim() == "21",
                "sun.arch.data.model" => bits = value.trim() == "64",
                "os.arch" => {
                    arch = matches!(
                        value.trim().to_ascii_lowercase().as_str(),
                        "amd64" | "x86_64" | "x8664"
                    )
                }
                _ => {}
            }
        }
    }
    version && bits && arch
}

pub async fn find(explicit: Option<&Path>, portable: &Path) -> AppResult<Option<PathBuf>> {
    if let Some(path) = explicit {
        let path = std::path::absolute(path)?;
        return if probe(&path).await {
            Ok(Some(path))
        } else {
            Err(
                AppError::new("JAVA21_REQUIRED", "指定的 Java 必须为 x86-64 Java 21")
                    .with_field("java_path"),
            )
        };
    }
    let mut candidates = vec![java_home(portable)];
    candidates.extend(env::var_os("JAVA_HOME").map(|home| java_home(Path::new(&home))));
    candidates.extend(
        env::var_os("PATH")
            .iter()
            .flat_map(env::split_paths)
            .map(|dir| dir.join(binary())),
    );
    #[cfg(windows)]
    for home in ["ProgramFiles", "ProgramW6432"]
        .into_iter()
        .filter_map(env::var_os)
    {
        let home = PathBuf::from(home);
        candidates.push(java_home(&home.join("Java/jdk-21")));
        candidates.extend(versioned_homes(&home.join("Eclipse Adoptium")));
    }
    #[cfg(unix)]
    candidates.extend(versioned_homes(Path::new("/usr/lib/jvm")));
    let mut seen = std::collections::BTreeSet::new();
    for candidate in candidates {
        if candidate.is_file() && seen.insert(candidate.clone()) {
            let candidate = std::path::absolute(candidate)?;
            if probe(&candidate).await {
                return Ok(Some(candidate));
            }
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
    lock: &serde_json::Value,
    client: &reqwest::Client,
    metrics: &mut RuntimeMetrics,
    progress: &mut (impl FnMut(OperationStage, u64, Option<u64>) + Send),
) -> AppResult<PathBuf> {
    progress(OperationStage::JavaProbe, 0, None);
    if let Some(java) = find(explicit, &paths.java).await? {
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
    if !probe(&java_home(&home)).await {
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
    Ok(java_home(&paths.java))
}
