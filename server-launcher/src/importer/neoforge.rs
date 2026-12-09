use std::collections::{BTreeMap, BTreeSet};
use std::io::Read;
use std::path::{Path, PathBuf};
use std::process::Stdio;
use std::time::Duration;

use serde_json::Value;
use sha2::{Digest, Sha256};
use tokio::io::{AsyncRead, AsyncReadExt};
use tokio::sync::mpsc;
use tokio::time::{Instant, sleep_until};

use crate::core::paths::{DataPaths, checked_join, create_private_dirs, open_regular_path};
use crate::core::txn::{atomic_write, sha256_file};
use crate::core::{AppError, AppResult, LogStream, OperationStage};

use super::download::{self, Artifact, RuntimeMetrics};
use super::jvm_args::{self, INSTALL_ARGS, REQUIRED_JARS};
use super::zip::{Archive, INSTALLER, MAX_METADATA, disk_preflight};

pub const INSTALLER_SHA256: &str =
    "d88b448eab73cd65bdf1720844a4828262de30a15fc71bd04dd81acc61c5399a";
pub const RUNTIME_LOCK: &str = include_str!("../../contracts/runtime-lock.json");
const RECEIPT: &str = "runtime/neoforge-production.json";

pub(crate) fn lock() -> AppResult<Value> {
    serde_json::from_str(RUNTIME_LOCK).map_err(|_| invalid("固定运行时清单损坏"))
}

fn invalid(message: impl Into<String>) -> AppError {
    AppError::new("PACK_VERSION", message)
}

fn artifact(value: &Value) -> AppResult<Artifact> {
    serde_json::from_value(value.clone()).map_err(|_| invalid("固定运行时构件清单损坏"))
}

pub(crate) fn input_artifacts(lock: &Value) -> AppResult<BTreeMap<String, Artifact>> {
    let mut result = BTreeMap::new();
    let recipe = &lock["neoforge"]["recipe"]["libraries"];
    for file in ["install_profile.json", "version.json"] {
        let libraries = recipe[file]
            .as_array()
            .ok_or_else(|| invalid("缺少安装器库清单"))?;
        for library in libraries {
            let entry = &library["downloads"]["artifact"];
            let path = entry["path"]
                .as_str()
                .ok_or_else(|| invalid("构件缺少 Maven 路径"))?;
            let name = library["name"].as_str().unwrap_or_default();
            if library.get("natives").is_some()
                || name.contains(":client")
                || name.contains(":natives-")
            {
                continue;
            }
            let mut spec = artifact(entry)?;
            spec.mirror_url = mirror(&spec.url);
            result.insert(format!("libraries/{path}"), spec);
        }
    }
    for name in ["server", "server_mappings"] {
        let entry = &lock["minecraft"][name];
        let path = entry["path"]
            .as_str()
            .ok_or_else(|| invalid("缺少原版构件路径"))?;
        let mut spec = artifact(entry)?;
        spec.mirror_url = mirror(&spec.url);
        result.insert(path.into(), spec);
    }
    let installer = artifact(&lock["neoforge"]["installer"])?;
    if installer.sha256.as_deref() != Some(INSTALLER_SHA256) {
        return Err(invalid("安装器 SHA-256 与发布版本不符"));
    }
    result.insert(INSTALLER.into(), installer);
    Ok(result)
}

fn mirror(url: &str) -> Option<String> {
    url.strip_prefix("https://maven.neoforged.net/releases/")
        .map(|path| format!("https://bmclapi2.bangbang93.com/maven/{path}"))
        .or_else(|| {
            url.strip_prefix("https://libraries.minecraft.net/")
                .map(|path| format!("https://bmclapi2.bangbang93.com/maven/{path}"))
        })
        .or_else(|| {
            url.strip_prefix("https://piston-data.mojang.com/")
                .map(|path| format!("https://bmclapi2.bangbang93.com/{path}"))
        })
}

#[derive(Debug, Clone)]
pub(crate) struct RuntimeInstall {
    pub server: PathBuf,
    pub files: BTreeMap<String, PathBuf>,
    pub hashes: BTreeMap<String, String>,
}

impl RuntimeInstall {
    pub fn verify(&self) -> AppResult<()> {
        for (path, file) in &self.files {
            if sha256_file(file)? != self.hashes[path] {
                return Err(invalid("已验证运行时文件已变更").with_paths(vec![path.clone()]));
            }
        }
        Ok(())
    }
}

fn verify_recipe(archive: &mut Archive, lock: &Value) -> AppResult<()> {
    let recipe = &lock["neoforge"]["recipe"];
    for name in [
        "install_profile.json",
        "version.json",
        "data/win_args.txt",
        "data/unix_args.txt",
    ] {
        let bytes = archive.read_small(name)?;
        let digest = format!("{:x}", Sha256::digest(&bytes));
        if recipe["entry_sha256"][name].as_str() != Some(&digest) {
            return Err(invalid("安装器有效载荷与发行锁不符"));
        }
        if name.ends_with(".json") {
            let value: Value =
                serde_json::from_slice(&bytes).map_err(|_| invalid("安装器 JSON 无效"))?;
            if value["libraries"] != recipe["libraries"][name] {
                return Err(invalid("安装器构件清单与发行锁不符"));
            }
            if name == "install_profile.json" {
                let processors: Vec<_> = value["processors"]
                    .as_array()
                    .into_iter()
                    .flatten()
                    .filter(|p| {
                        p["sides"]
                            .as_array()
                            .is_none_or(|sides| sides.iter().any(|side| side == "server"))
                    })
                    .cloned()
                    .collect();
                if serde_json::to_value(processors).ok().as_ref()
                    != Some(&recipe["server_processors"])
                {
                    return Err(invalid("安装器 server processors 与发行锁不符"));
                }
            }
        }
    }
    Ok(())
}

pub(crate) async fn prepare(
    paths: &DataPaths,
    staging: &Path,
    java: &Path,
    lock: &Value,
    inputs: &BTreeMap<String, Vec<PathBuf>>,
    client: &reqwest::Client,
    metrics: &mut RuntimeMetrics,
    progress: &mut (impl FnMut(OperationStage, u64, Option<u64>) + Send),
    logs: &mut (impl FnMut(LogStream, &str) + Send),
) -> AppResult<RuntimeInstall> {
    let mut specs = input_artifacts(lock)?;
    let installer_spec = specs
        .remove(INSTALLER)
        .ok_or_else(|| invalid("安装器发行锁缺失"))?;
    if let Ok(runtime) = jvm_args::production_runtime(&paths.server) {
        let launch_files = launch_files(runtime);
        if let Some(verified) = reuse_production(paths, &launch_files, lock, metrics)? {
            return Ok(verified);
        }
    }
    let server = staging.join("server");
    create_private_dirs(&server)?;
    let installer = staging.join(INSTALLER);
    seed(
        paths,
        client,
        &installer_spec,
        INSTALLER,
        &installer,
        inputs,
        metrics,
        progress,
    )
    .await?;
    let mut archive = Archive::open(&installer)?;
    verify_recipe(&mut archive, lock)?;
    let platform_file = if cfg!(windows) {
        "win_args.txt"
    } else {
        "unix_args.txt"
    };
    let platform_separator = if cfg!(windows) { ';' } else { ':' };
    let template = archive.read_small(&format!("data/{platform_file}"))?;
    let runtime = jvm_args::parse_runtime(
        std::str::from_utf8(&template).map_err(|_| invalid("安装器 args 非 UTF-8"))?,
        platform_separator,
    )?;
    let launch_files = launch_files(runtime);
    progress(OperationStage::CacheSeed, 0, None);
    for (relative, spec) in &specs {
        let destination = checked_join(&server, relative)?;
        let embedded = format!("maven/{}", relative.trim_start_matches("libraries/"));
        if !spec.matches(&destination)?
            && archive.index.files.get(&embedded) == Some(&spec.size_bytes)
        {
            archive.extract(&embedded, &destination)?;
        }
        seed(
            paths,
            client,
            spec,
            relative,
            &destination,
            inputs,
            metrics,
            progress,
        )
        .await?;
    }
    drop(archive);

    let args_path = server.join(INSTALL_ARGS).join(platform_file);
    let installation_exists = sha256_file(&args_path).ok().as_deref()
        == lock["neoforge"]["recipe"]["entry_sha256"][format!("data/{platform_file}")].as_str()
        && jvm_args::production_runtime(&server).is_ok()
        && verified_staging(staging, &server, &launch_files)?;
    if !installation_exists {
        progress(OperationStage::NeoforgeInstall, 0, None);
        install(java, &installer, &server, staging, logs).await?;
    }
    for name in ["win_args.txt", "unix_args.txt"] {
        let path = format!("{INSTALL_ARGS}/{name}");
        let hash = sha256_file(&checked_join(&server, &path)?)?;
        if lock["neoforge"]["recipe"]["entry_sha256"][format!("data/{name}")].as_str()
            != Some(&hash)
        {
            return Err(invalid("生成的 NeoForge args 与发行锁不符").with_paths(vec![path]));
        }
    }
    jvm_args::production_runtime(&server)?;
    let production_hashes = launch_files
        .iter()
        .map(|path| Ok((path.clone(), sha256_file(&checked_join(&server, path)?)?)))
        .collect::<AppResult<BTreeMap<_, _>>>()?;
    let receipt = staging.join("neoforge-production.json");
    atomic_write(
        &receipt,
        &serde_json::to_vec_pretty(&production_hashes)
            .map_err(|_| invalid("无法编码 NeoForge 运行时校验清单"))?,
    )?;

    let mut files = BTreeMap::new();
    for relative in launch_files.into_iter().chain(specs.into_keys()) {
        files.insert(
            format!("server/{relative}"),
            checked_join(&server, &relative)?,
        );
    }
    files.insert(format!("runtime/installers/{INSTALLER}"), installer);
    files.insert(RECEIPT.into(), receipt);
    let hashes = files
        .iter()
        .map(|(path, file)| Ok((path.clone(), sha256_file(file)?)))
        .collect::<AppResult<_>>()?;
    Ok(RuntimeInstall {
        server,
        files,
        hashes,
    })
}

fn launch_files(runtime: jvm_args::ProductionRuntime) -> BTreeSet<String> {
    runtime
        .modules
        .into_iter()
        .chain(runtime.legacy)
        .chain(REQUIRED_JARS.map(str::to_owned))
        .chain(["win_args.txt", "unix_args.txt"].map(|name| format!("{INSTALL_ARGS}/{name}")))
        .collect()
}

fn read_receipt(path: &Path) -> AppResult<Option<BTreeMap<String, String>>> {
    if !path.try_exists()? {
        return Ok(None);
    }
    let file = open_regular_path(path)?;
    Ok(serde_json::from_reader(file.take(MAX_METADATA)).ok())
}

fn verified_staging(staging: &Path, server: &Path, launch: &BTreeSet<String>) -> AppResult<bool> {
    let Some(hashes) = read_receipt(&staging.join("neoforge-production.json"))? else {
        return Ok(false);
    };
    for path in launch {
        if sha256_file(&checked_join(server, path)?).ok().as_ref() != hashes.get(path)
            || !hashes.contains_key(path)
        {
            return Ok(false);
        }
    }
    Ok(true)
}

fn reuse_production(
    paths: &DataPaths,
    launch_files: &BTreeSet<String>,
    lock: &Value,
    metrics: &mut RuntimeMetrics,
) -> AppResult<Option<RuntimeInstall>> {
    let Some(hashes) = read_receipt(&paths.root.join(RECEIPT))? else {
        return Ok(None);
    };
    for name in ["win_args.txt", "unix_args.txt"] {
        if hashes
            .get(&format!("{INSTALL_ARGS}/{name}"))
            .map(String::as_str)
            != lock["neoforge"]["recipe"]["entry_sha256"][format!("data/{name}")].as_str()
        {
            return Ok(None);
        }
    }
    let mut total = 0;
    let mut files = BTreeMap::new();
    let mut verified = BTreeMap::new();
    for relative in launch_files {
        let file = checked_join(&paths.server, relative)?;
        if !hashes.contains_key(relative)
            || sha256_file(&file).ok().as_ref() != hashes.get(relative)
        {
            return Ok(None);
        }
        total += open_regular_path(&file)?.metadata()?.len();
        let key = format!("server/{relative}");
        files.insert(key.clone(), file);
        verified.insert(key, hashes[relative].clone());
    }
    jvm_args::production_runtime(&paths.server)?;
    metrics.reused_files += launch_files.len() as u64;
    metrics.reused_bytes += total;
    Ok(Some(RuntimeInstall {
        server: paths.server.clone(),
        files,
        hashes: verified,
    }))
}

async fn seed(
    paths: &DataPaths,
    client: &reqwest::Client,
    spec: &Artifact,
    relative: &str,
    destination: &Path,
    inputs: &BTreeMap<String, Vec<PathBuf>>,
    metrics: &mut RuntimeMetrics,
    progress: &mut (impl FnMut(OperationStage, u64, Option<u64>) + Send),
) -> AppResult<()> {
    if spec.matches(destination)? {
        metrics.reused(spec.size_bytes);
        return Ok(());
    }
    let cache = if relative == INSTALLER {
        paths.installer.clone()
    } else {
        checked_join(&paths.server, relative)?
    };
    for local in std::iter::once(&cache).chain(inputs.get(relative).into_iter().flatten()) {
        if spec.copy_verified(local, destination)? {
            metrics.reused(spec.size_bytes);
            return Ok(());
        }
    }
    let mut transferred = 0;
    download::download(client, spec, destination, &mut |bytes| {
        transferred += bytes;
        metrics.downloaded_bytes += bytes;
        progress(
            OperationStage::CacheSeed,
            transferred,
            Some(spec.size_bytes),
        );
    })
    .await
}

async fn install(
    java: &Path,
    installer: &Path,
    server: &Path,
    staging: &Path,
    logs: &mut (impl FnMut(LogStream, &str) + Send),
) -> AppResult<()> {
    let home = staging.join("installer-home");
    create_private_dirs(&home)?;
    disk_preflight(server, 512 * 1024 * 1024)?;
    let mut command = super::java::command(java);
    command
        .arg("-Djava.awt.headless=true")
        .arg(format!("-Duser.home={}", java_path(&home).display()))
        .arg("-jar")
        .arg(java_path(installer).as_os_str())
        .arg("--installServer")
        .arg(java_path(server).as_os_str())
        .arg("--offline")
        .current_dir(java_path(staging))
        .stdout(Stdio::piped())
        .stderr(Stdio::piped());
    #[cfg(unix)]
    command.process_group(0);
    let mut child = command.spawn()?;
    let tree = ChildTree::attach(child.id().ok_or_else(|| invalid("安装器进程标识缺失"))?)?;
    let stdout = child
        .stdout
        .take()
        .ok_or_else(|| invalid("安装器 stdout 不可用"))?;
    let stderr = child
        .stderr
        .take()
        .ok_or_else(|| invalid("安装器 stderr 不可用"))?;
    let (send, mut receive) = mpsc::channel(128);
    let stdout_task = tokio::spawn(output(stdout, LogStream::Stdout, send.clone()));
    let stderr_task = tokio::spawn(output(stderr, LogStream::Stderr, send));
    let start = Instant::now();
    let total = start + Duration::from_secs(900);
    let mut idle = start + Duration::from_secs(120);
    let result = loop {
        tokio::select! {
            message = receive.recv() => match message {
                Some((stream, line)) => {
                    idle = Instant::now() + Duration::from_secs(120);
                    if let Some(line) = line { logs(stream, &line); }
                }
                None => {
                    break match tokio::time::timeout_at(idle.min(total), child.wait()).await {
                        Ok(status) => status.map_err(AppError::from),
                        Err(_) => Err(invalid("离线 NeoForge 安装超时")),
                    };
                }
            },
            _ = sleep_until(idle.min(total)) => break Err(invalid("离线 NeoForge 安装超时")),
        }
    };
    if result.is_err() {
        tree.terminate();
        let _ = child.kill().await;
    }
    stdout_task.abort();
    stderr_task.abort();
    if result?.success() && !server.join("server.jar").exists() {
        Ok(())
    } else {
        Err(invalid("NeoForge 离线安装失败或生成了 server starter shim"))
    }
}

fn java_path(path: &Path) -> std::borrow::Cow<'_, Path> {
    // Java's JAR class loader converts the file to a URL. Use DOS or UNC
    // spelling at the JVM boundary, keeping extended paths for Rust I/O.
    #[cfg(windows)]
    if let Some(path) = path.to_str() {
        if let Some(unc) = path.strip_prefix(r"\\?\UNC\") {
            return std::borrow::Cow::Owned(PathBuf::from(format!(r"\\{unc}")));
        }
        if let Some(disk) = path.strip_prefix(r"\\?\") {
            return std::borrow::Cow::Borrowed(Path::new(disk));
        }
    }
    std::borrow::Cow::Borrowed(path)
}

async fn output(
    mut input: impl AsyncRead + Unpin,
    stream: LogStream,
    send: mpsc::Sender<(LogStream, Option<String>)>,
) {
    let mut line = Vec::new();
    let mut buffer = [0; 4096];
    let mut clipped = false;
    while let Ok(count) = input.read(&mut buffer).await {
        if count == 0 {
            break;
        }
        for &byte in &buffer[..count] {
            if byte == b'\n' {
                let mut text = String::from_utf8_lossy(&line)
                    .trim_end_matches('\r')
                    .to_owned();
                if clipped {
                    text.push('…');
                }
                if send.send((stream, Some(text))).await.is_err() {
                    return;
                }
                line.clear();
                clipped = false;
            } else if line.len() < 16 * 1024 {
                line.push(byte);
            } else {
                clipped = true;
            }
        }
        if send.send((stream, None)).await.is_err() {
            return;
        }
    }
    if !line.is_empty() {
        let _ = send
            .send((stream, Some(String::from_utf8_lossy(&line).into_owned())))
            .await;
    }
}

#[cfg(unix)]
struct ChildTree(u32);

#[cfg(unix)]
impl ChildTree {
    fn attach(pid: u32) -> AppResult<Self> {
        Ok(Self(pid))
    }
    fn terminate(&self) {
        // The child runs in its own process group.
        unsafe {
            libc::kill(-(self.0 as i32), libc::SIGKILL);
        }
    }
}

#[cfg(unix)]
impl Drop for ChildTree {
    fn drop(&mut self) {
        self.terminate();
    }
}

#[cfg(windows)]
struct ChildTree(windows_sys::Win32::Foundation::HANDLE);

#[cfg(windows)]
impl ChildTree {
    fn attach(pid: u32) -> AppResult<Self> {
        use std::io;
        use windows_sys::Win32::Foundation::CloseHandle;
        use windows_sys::Win32::System::JobObjects::{
            AssignProcessToJobObject, CreateJobObjectW, JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE,
            JOBOBJECT_EXTENDED_LIMIT_INFORMATION, JobObjectExtendedLimitInformation,
            SetInformationJobObject,
        };
        use windows_sys::Win32::System::Threading::{
            OpenProcess, PROCESS_SET_QUOTA, PROCESS_TERMINATE,
        };
        // The installer starts in a private job and all descendants inherit it.
        unsafe {
            let job = CreateJobObjectW(std::ptr::null(), std::ptr::null());
            if job.is_null() {
                return Err(io::Error::last_os_error().into());
            }
            let job = Self(job);
            let mut info = JOBOBJECT_EXTENDED_LIMIT_INFORMATION::default();
            info.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
            if SetInformationJobObject(
                job.0,
                JobObjectExtendedLimitInformation,
                (&raw const info).cast(),
                size_of::<JOBOBJECT_EXTENDED_LIMIT_INFORMATION>() as u32,
            ) == 0
            {
                return Err(io::Error::last_os_error().into());
            }
            let process = OpenProcess(PROCESS_SET_QUOTA | PROCESS_TERMINATE, 0, pid);
            if process.is_null() {
                return Err(io::Error::last_os_error().into());
            }
            let assigned = AssignProcessToJobObject(job.0, process);
            let error = io::Error::last_os_error();
            CloseHandle(process);
            if assigned == 0 {
                return Err(error.into());
            }
            Ok(job)
        }
    }
    fn terminate(&self) {
        unsafe {
            windows_sys::Win32::System::JobObjects::TerminateJobObject(self.0, 1);
        }
    }
}

#[cfg(windows)]
impl Drop for ChildTree {
    fn drop(&mut self) {
        unsafe {
            windows_sys::Win32::Foundation::CloseHandle(self.0);
        }
    }
}

#[cfg(windows)]
// The job handle is owned and may be closed from any thread.
unsafe impl Send for ChildTree {}
