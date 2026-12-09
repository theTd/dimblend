use std::io::{self, Read};
use std::path::Path;
use std::time::Duration;

use serde::Deserialize;
use sha1::Sha1;
use sha2::{Digest, Sha256};
use tokio::io::AsyncWriteExt;

use crate::core::paths::{check_no_links, create_private_dirs, open_regular_path};
use crate::core::txn::atomic_write_with;
use crate::core::{AppError, AppResult};

use super::zip::disk_preflight;

#[derive(Clone, Debug, Deserialize)]
pub struct Artifact {
    pub url: String,
    pub mirror_url: Option<String>,
    pub sha256: Option<String>,
    pub sha1: Option<String>,
    #[serde(alias = "size")]
    pub size_bytes: u64,
}

impl Artifact {
    pub fn matches(&self, path: &Path) -> AppResult<bool> {
        check_no_links(path)?;
        if !path.try_exists()? {
            return Ok(false);
        }
        let mut file = open_regular_path(path)?;
        if file.metadata()?.len() != self.size_bytes {
            return Ok(false);
        }
        let mut hashes = Hashes::default();
        let mut buffer = [0_u8; 64 * 1024];
        loop {
            let count = file.read(&mut buffer)?;
            if count == 0 {
                break;
            }
            hashes.update(&buffer[..count]);
        }
        Ok(hashes.matches(self))
    }

    pub fn copy_verified(&self, source: &Path, destination: &Path) -> AppResult<bool> {
        if !self.matches(source)? {
            return Ok(false);
        }
        disk_preflight(destination, self.size_bytes)?;
        let mut input = open_regular_path(source)?;
        // Verify the copied bytes again in case a launcher updated its cache
        // after the initial checksum lookup.
        let mut changed = false;
        let result = atomic_write_with(destination, |output| {
            use std::io::Write;
            let mut hashes = Hashes::default();
            let mut buffer = [0_u8; 64 * 1024];
            let mut count = 0;
            loop {
                let n = input.read(&mut buffer)?;
                if n == 0 {
                    break;
                }
                count += n as u64;
                if count > self.size_bytes {
                    changed = true;
                    return Err(io::ErrorKind::InvalidData.into());
                }
                output.write_all(&buffer[..n])?;
                hashes.update(&buffer[..n]);
            }
            changed = count != self.size_bytes || !hashes.matches(self);
            if changed {
                Err(io::ErrorKind::InvalidData.into())
            } else {
                Ok(())
            }
        });
        match result {
            Ok(()) => Ok(true),
            Err(_) if changed => Ok(false),
            Err(error) => Err(error),
        }
    }
}

#[derive(Default)]
struct Hashes {
    sha256: Sha256,
    sha1: Sha1,
}

impl Hashes {
    fn update(&mut self, bytes: &[u8]) {
        self.sha256.update(bytes);
        self.sha1.update(bytes);
    }

    fn matches(self, spec: &Artifact) -> bool {
        (spec.sha256.is_some() || spec.sha1.is_some())
            && spec
                .sha256
                .as_ref()
                .is_none_or(|value| format!("{:x}", self.sha256.finalize()) == *value)
            && spec
                .sha1
                .as_ref()
                .is_none_or(|value| format!("{:x}", self.sha1.finalize()) == *value)
    }
}

#[derive(Debug, Default, Clone, Copy, PartialEq, Eq)]
pub struct RuntimeMetrics {
    pub reused_files: u64,
    pub reused_bytes: u64,
    pub downloaded_bytes: u64,
}

impl RuntimeMetrics {
    pub(crate) fn reused(&mut self, bytes: u64) {
        self.reused_files += 1;
        self.reused_bytes += bytes;
    }
}

pub fn client() -> AppResult<reqwest::Client> {
    let _ = rustls::crypto::ring::default_provider().install_default();
    reqwest::Client::builder()
        .connect_timeout(Duration::from_secs(15))
        .read_timeout(Duration::from_secs(60))
        .redirect(reqwest::redirect::Policy::limited(8))
        .https_only(true)
        .build()
        .map_err(|_| network("无法初始化下载客户端"))
}

fn network(message: impl Into<String>) -> AppError {
    AppError::new("INTERNAL", message)
}

/// The progress callback receives the count of bytes transferred by each
/// chunk, including bytes from a fallback attempt that subsequently fails.
pub async fn download(
    client: &reqwest::Client,
    spec: &Artifact,
    destination: &Path,
    progress: &mut (impl FnMut(u64) + Send),
) -> AppResult<()> {
    disk_preflight(destination, spec.size_bytes)?;
    let parent = destination
        .parent()
        .ok_or_else(|| network("下载没有暂存目录"))?;
    create_private_dirs(parent)?;
    check_no_links(destination)?;
    let mut last = network("下载未配置来源");
    for url in std::iter::once(spec.url.as_str()).chain(spec.mirror_url.as_deref()) {
        match attempt(client, url, spec, destination, parent, progress).await {
            Ok(()) => return Ok(()),
            Err(error) if error.code == "DISK_FULL" => return Err(error),
            Err(error) => last = error,
        }
    }
    Err(last)
}

async fn attempt(
    client: &reqwest::Client,
    url: &str,
    spec: &Artifact,
    destination: &Path,
    parent: &Path,
    progress: &mut (impl FnMut(u64) + Send),
) -> AppResult<()> {
    let mut response = client
        .get(url)
        .send()
        .await
        .and_then(reqwest::Response::error_for_status)
        .map_err(|error| network(format!("构件下载失败：{}", error.without_url())))?;
    if response
        .content_length()
        .is_some_and(|length| length != spec.size_bytes)
    {
        return Err(network("构件下载长度与发行锁不符"));
    }
    let temporary = tempfile::Builder::new()
        .prefix(".ttw-")
        .suffix(".part")
        .tempfile_in(parent)?;
    let (file, name) = temporary.into_parts();
    let mut output = tokio::fs::File::from_std(file);
    let mut count = 0;
    let mut hashes = Hashes::default();
    while let Some(bytes) = response
        .chunk()
        .await
        .map_err(|error| network(format!("读取构件下载失败：{}", error.without_url())))?
    {
        count += bytes.len() as u64;
        progress(bytes.len() as u64);
        if count > spec.size_bytes {
            return Err(network("构件下载超过发行锁的长度"));
        }
        output.write_all(&bytes).await?;
        hashes.update(&bytes);
    }
    if count != spec.size_bytes || !hashes.matches(spec) {
        return Err(network("构件下载哈希或长度与发行锁不符"));
    }
    output.sync_all().await?;
    drop(output);
    check_no_links(destination)?;
    name.persist(destination)
        .map_err(|error| AppError::from(error.error))?;
    Ok(())
}
