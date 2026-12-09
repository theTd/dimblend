use std::{
    collections::{HashMap, VecDeque},
    io::Read,
    net::{IpAddr, Ipv4Addr, SocketAddr},
    path::Path,
    sync::{Arc, Mutex, MutexGuard},
    time::Duration,
};

use argon2::{
    Algorithm, Argon2, Params, Version,
    password_hash::{PasswordHash, PasswordHasher, PasswordVerifier, SaltString},
};
use axum::http::{HeaderValue, uri::Authority};
use axum_server::tls_rustls::RustlsConfig;
use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD};
use rand::{TryRngCore, rngs::OsRng};
use rustls::pki_types::{CertificateDer, ServerName, pem::PemObject};
use sha2::{Digest, Sha256};
use subtle::ConstantTimeEq;
use tokio::{
    sync::{Semaphore, watch},
    time::Instant,
};
use uuid::Uuid;

use crate::core::{
    AppError, AppResult, AuthState, DataPaths, SessionGate, SessionMode,
    config::WebConfig,
    paths::{check_no_links, open_regular_path},
    txn::atomic_write,
};

use super::backend::{SessionContext, SessionId};

const BOOTSTRAP_TTL: Duration = Duration::from_secs(60);
const SETUP_TTL: Duration = Duration::from_secs(15 * 60);
const IDLE_TTL: Duration = Duration::from_secs(60 * 60);
const SESSION_TTL: Duration = Duration::from_secs(12 * 60 * 60);
const PEER_WINDOW: Duration = Duration::from_secs(5 * 60);
const GLOBAL_WINDOW: Duration = Duration::from_secs(60);
type TokenHash = [u8; 32];

#[derive(Clone)]
pub struct WebEndpoint {
    mode: SessionMode,
    bind: SocketAddr,
    origin: String,
    host: String,
    authority: Authority,
    pub(crate) csp: HeaderValue,
}

impl WebEndpoint {
    /// Pass the selected interface address when binding to a wildcard and no
    /// public origin was configured.
    pub fn from_config(config: &WebConfig, selected_ip: Option<IpAddr>) -> AppResult<Self> {
        if config.port == 0 {
            return Err(invalid_origin());
        }
        let mode =
            if config.bind != IpAddr::from(Ipv4Addr::LOCALHOST) || config.public_origin.is_some() {
                SessionMode::Remote
            } else {
                config.mode
            };
        let scheme = if mode == SessionMode::Local {
            "http"
        } else {
            "https"
        };
        let default = if config.bind.is_unspecified() {
            selected_ip.filter(|ip| !ip.is_unspecified() && !ip.is_loopback())
        } else {
            Some(config.bind)
        };
        let origin = match &config.public_origin {
            Some(origin) => origin.clone(),
            None => format!(
                "{scheme}://{}",
                SocketAddr::new(default.ok_or_else(invalid_origin)?, config.port)
            ),
        };
        let authority: Authority = origin
            .strip_prefix(&format!("{scheme}://"))
            .and_then(|value| value.parse().ok())
            .filter(|value: &Authority| !value.as_str().contains('@'))
            .ok_or_else(invalid_origin)?;
        if authority.host().len() != authority.as_str().len() && authority.port_u16().is_none() {
            return Err(invalid_origin());
        }
        let url = reqwest::Url::parse(&origin).map_err(|_| invalid_origin())?;
        if url.path() != "/"
            || url.query().is_some()
            || url.fragment().is_some()
            || url.host_str().is_none()
        {
            return Err(invalid_origin());
        }
        let origin = url.origin().ascii_serialization();
        let (_, canonical_authority) = origin.split_once("://").ok_or_else(invalid_origin)?;
        let authority: Authority = canonical_authority.parse().map_err(|_| invalid_origin())?;
        let host = authority
            .host()
            .trim_start_matches('[')
            .trim_end_matches(']')
            .to_owned();
        if mode == SessionMode::Remote && host.parse::<IpAddr>().is_ok_and(|ip| ip.is_unspecified())
        {
            return Err(invalid_origin());
        }
        let ws_scheme = if mode == SessionMode::Local {
            "ws"
        } else {
            "wss"
        };
        let csp = HeaderValue::from_str(&format!(
            "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self'; \
             connect-src 'self' {ws_scheme}://{authority}; frame-ancestors 'none'; \
             base-uri 'none'; form-action 'self'",
        ))
        .map_err(|_| invalid_origin())?;
        Ok(Self {
            mode,
            bind: SocketAddr::new(config.bind, config.port),
            origin,
            host,
            authority,
            csp,
        })
    }

    pub fn mode(&self) -> SessionMode {
        self.mode
    }
    pub fn origin(&self) -> &str {
        &self.origin
    }
    pub fn bind_addr(&self) -> SocketAddr {
        self.bind
    }

    pub(crate) fn scheme(&self) -> &'static str {
        if self.mode == SessionMode::Local {
            "http"
        } else {
            "https"
        }
    }

    pub(crate) fn matches_authority(&self, value: &str) -> bool {
        if value.contains('@') {
            return false;
        }
        let Ok(candidate) = value.parse::<Authority>() else {
            return false;
        };
        if candidate.host().len() != candidate.as_str().len() && candidate.port_u16().is_none() {
            return false;
        }
        let default = if self.mode == SessionMode::Local {
            80
        } else {
            443
        };
        candidate.host().eq_ignore_ascii_case(self.authority.host())
            && candidate.port_u16().unwrap_or(default)
                == self.authority.port_u16().unwrap_or(default)
    }
}

fn invalid_origin() -> AppError {
    AppError::new("INVALID_SETTINGS", "面板入口必须使用有效的主机和端口")
        .with_field("public_origin")
}

/// Synchronously commit an auth change using the daemon's shared config writer.
/// The writer must update only the password and return after durable storage.
pub type PasswordStore = Arc<dyn Fn(Option<&str>) -> AppResult<()> + Send + Sync>;

#[derive(Clone)]
pub struct Auth {
    endpoint: WebEndpoint,
    state: Arc<Mutex<AuthStateData>>,
    argon: Arc<Semaphore>,
    store_password: PasswordStore,
}

#[derive(Default)]
struct AuthStateData {
    bootstrap: VecDeque<OneTimeSecret>,
    setup: Option<OneTimeSecret>,
    phc: Option<String>,
    generation: u64,
    sessions: HashMap<TokenHash, Session>,
    failures: VecDeque<(Instant, IpAddr)>,
}

struct OneTimeSecret {
    hash: TokenHash,
    expires: Instant,
}

struct Session {
    context: SessionContext,
    csrf: String,
    created: Instant,
    seen: Instant,
    revoked: watch::Sender<()>,
}

impl Session {
    fn deadline(&self) -> Instant {
        (self.created + SESSION_TTL).min(self.seen + IDLE_TTL)
    }
}

#[derive(Clone)]
pub(crate) struct Authorized {
    pub context: SessionContext,
    pub csrf: String,
    pub revoked: watch::Receiver<()>,
    hash: TokenHash,
}

impl Auth {
    pub fn new(
        endpoint: WebEndpoint,
        password_phc: Option<String>,
        store_password: PasswordStore,
    ) -> Self {
        Self {
            endpoint,
            state: Arc::new(Mutex::new(AuthStateData {
                phc: password_phc,
                ..Default::default()
            })),
            argon: Arc::new(Semaphore::new(2)),
            store_password,
        }
    }

    pub fn endpoint(&self) -> &WebEndpoint {
        &self.endpoint
    }

    fn lock(&self) -> MutexGuard<'_, AuthStateData> {
        self.state.lock().expect("auth state mutex")
    }

    pub fn bootstrap_url(&self) -> AppResult<String> {
        if self.endpoint.mode != SessionMode::Local {
            return Err(local_only());
        }
        let token = random_secret::<32>()?;
        let mut state = self.lock();
        let now = Instant::now();
        state.bootstrap.retain(|secret| secret.expires > now);
        if state.bootstrap.len() == 64 {
            state.bootstrap.pop_front();
        }
        state.bootstrap.push_back(OneTimeSecret {
            hash: digest(&token),
            expires: now + BOOTSTRAP_TTL,
        });
        Ok(format!("{}/#bootstrap={token}", self.endpoint.origin))
    }

    pub fn issue_initial_setup_code(&self) -> AppResult<Option<String>> {
        let mut state = self.lock();
        if self.endpoint.mode != SessionMode::Remote || state.phc.is_some() || state.setup.is_some()
        {
            return Ok(None);
        }
        let code = random_secret::<16>()?;
        state.setup = Some(OneTimeSecret {
            hash: digest(&code),
            expires: Instant::now() + SETUP_TTL,
        });
        Ok(Some(code))
    }

    /// Called by the same-account IPC handler or with the data-dir lock held.
    pub fn reset_password(&self) -> AppResult<String> {
        if self.endpoint.mode != SessionMode::Remote {
            return Err(AppError::new("STATE_CONFLICT", "当前面板使用本机令牌"));
        }
        let code = random_secret::<16>()?;
        let mut state = self.lock();
        (self.store_password)(None)?;
        state.phc = None;
        state.generation = state.generation.wrapping_add(1);
        state.sessions.clear();
        state.setup = Some(OneTimeSecret {
            hash: digest(&code),
            expires: Instant::now() + SETUP_TTL,
        });
        Ok(code)
    }

    pub fn revoke_sessions(&self) {
        let mut state = self.lock();
        state.generation = state.generation.wrapping_add(1);
        state.sessions.clear();
        state.bootstrap.clear();
        state.setup = None;
    }

    pub(crate) fn gate(&self, session: Option<&Authorized>) -> SessionGate {
        let auth = if session.is_some() {
            AuthState::Authenticated
        } else if self.endpoint.mode == SessionMode::Remote && self.lock().phc.is_none() {
            AuthState::SetupRequired
        } else {
            AuthState::Required
        };
        SessionGate {
            mode: self.endpoint.mode,
            auth,
            csrf: session.map(|value| value.csrf.clone()),
        }
    }

    pub(crate) fn bootstrap(
        &self,
        ip: IpAddr,
        token: &str,
    ) -> AppResult<(SessionGate, HeaderValue)> {
        if self.endpoint.mode != SessionMode::Local {
            return Err(local_only());
        }
        let mut state = self.lock();
        let now = Instant::now();
        state.check_rate(ip, now)?;
        let wanted = digest(token);
        state.bootstrap.retain(|secret| secret.expires > now);
        let Some(index) = state
            .bootstrap
            .iter()
            .position(|secret| bool::from(secret.hash.ct_eq(&wanted)))
        else {
            return Err(state.failed(ip, now));
        };
        let response = self.create_session(&mut state)?;
        state.bootstrap.remove(index);
        Ok(response)
    }

    pub(crate) async fn setup(
        &self,
        ip: IpAddr,
        code: String,
        password: String,
    ) -> AppResult<(SessionGate, HeaderValue)> {
        self.remote_required()?;
        let wanted = digest(&code);
        let generation = {
            let mut state = self.lock();
            let now = Instant::now();
            state.check_rate(ip, now)?;
            if state.phc.is_some() || !state.matches_setup(&wanted, now) {
                return Err(state.failed(ip, now));
            }
            if !valid_password(&password) {
                return Err(AppError::new(
                    "INVALID_SETTINGS",
                    "口令长度必须为 12–128 个 UTF-8 字节",
                )
                .with_field("password"));
            }
            state.generation
        };
        let permit = self
            .argon
            .clone()
            .try_acquire_owned()
            .map_err(|_| rate_limit(1))?;
        let auth = self.clone();
        tokio::task::spawn_blocking(move || {
            let _permit = permit;
            let mut salt_bytes = [0; 16];
            OsRng
                .try_fill_bytes(&mut salt_bytes)
                .map_err(|_| auth_internal())?;
            let salt = SaltString::encode_b64(&salt_bytes).map_err(|_| auth_internal())?;
            let phc = password_engine()
                .hash_password(password.as_bytes(), &salt)
                .map_err(|_| auth_internal())?
                .to_string();
            let mut state = auth.lock();
            let now = Instant::now();
            state.check_rate(ip, now)?;
            if state.generation != generation
                || state.phc.is_some()
                || !state.matches_setup(&wanted, now)
            {
                return Err(state.failed(ip, now));
            }
            (auth.store_password)(Some(&phc))?;
            state.phc = Some(phc);
            state.setup = None;
            state.generation = state.generation.wrapping_add(1);
            state.sessions.clear();
            auth.create_session(&mut state)
        })
        .await
        .map_err(|_| auth_internal())?
    }

    pub(crate) async fn login(
        &self,
        ip: IpAddr,
        password: String,
    ) -> AppResult<(SessionGate, HeaderValue)> {
        self.remote_required()?;
        let (phc, generation) = {
            let mut state = self.lock();
            let now = Instant::now();
            state.check_rate(ip, now)?;
            let Some(phc) = state.phc.clone() else {
                state.failed(ip, now);
                return Err(AppError::new("SETUP_REQUIRED", "请先设置面板口令"));
            };
            if !valid_password(&password) {
                return Err(state.failed(ip, now));
            }
            (phc, state.generation)
        };
        let permit = self
            .argon
            .clone()
            .try_acquire_owned()
            .map_err(|_| rate_limit(1))?;
        let auth = self.clone();
        tokio::task::spawn_blocking(move || {
            let _permit = permit;
            let parsed = PasswordHash::new(&phc).map_err(|_| auth_internal())?;
            // PasswordVerifier uses PHC parameters. Enforce the supported profile
            // before running any work specified by a persisted hash.
            if parsed.algorithm.as_str() != "argon2id"
                || parsed.version != Some(19)
                || parsed.params.get_decimal("m") != Some(65536)
                || parsed.params.get_decimal("t") != Some(3)
                || parsed.params.get_decimal("p") != Some(1)
                || parsed.hash.as_ref().map(|hash| hash.len()) != Some(32)
                || !parsed.salt.is_some_and(|salt| {
                    salt.decode_b64(&mut [0; 64])
                        .is_ok_and(|bytes| bytes.len() == 16)
                })
            {
                return Err(auth_internal());
            }
            let verified = password_engine()
                .verify_password(password.as_bytes(), &parsed)
                .is_ok();
            let mut state = auth.lock();
            let now = Instant::now();
            state.check_rate(ip, now)?;
            if !verified || state.generation != generation {
                return Err(state.failed(ip, now));
            }
            auth.create_session(&mut state)
        })
        .await
        .map_err(|_| auth_internal())?
    }

    fn remote_required(&self) -> AppResult<()> {
        if self.endpoint.mode == SessionMode::Remote {
            Ok(())
        } else {
            Err(AppError::new("AUTH_FAILED", "当前面板使用本机令牌"))
        }
    }

    fn create_session(&self, state: &mut AuthStateData) -> AppResult<(SessionGate, HeaderValue)> {
        let token = random_secret::<32>()?;
        let csrf = random_secret::<32>()?;
        let now = Instant::now();
        state.sessions.retain(|_, session| session.deadline() > now);
        let session = Session {
            context: SessionContext {
                id: SessionId(Uuid::new_v4()),
                is_local_bootstrap: self.endpoint.mode == SessionMode::Local,
            },
            csrf: csrf.clone(),
            created: now,
            seen: now,
            revoked: watch::channel(()).0,
        };
        state.sessions.insert(digest(&token), session);
        Ok((
            SessionGate {
                mode: self.endpoint.mode,
                auth: AuthState::Authenticated,
                csrf: Some(csrf),
            },
            self.cookie(&token, false),
        ))
    }

    pub(crate) fn cookie_name(&self) -> &'static str {
        if self.endpoint.mode == SessionMode::Remote {
            "__Host-ttw_session"
        } else {
            "ttw_session"
        }
    }

    fn cookie(&self, token: &str, clear: bool) -> HeaderValue {
        let secure = if self.endpoint.mode == SessionMode::Remote {
            "; Secure"
        } else {
            ""
        };
        let max_age = if clear { "; Max-Age=0" } else { "" };
        HeaderValue::from_str(&format!(
            "{}={token}; HttpOnly; SameSite=Strict; Path=/{secure}{max_age}",
            self.cookie_name(),
        ))
        .expect("ASCII session cookie")
    }

    pub(crate) fn logout(&self, session: &Authorized) -> HeaderValue {
        self.lock().sessions.remove(&session.hash);
        self.cookie("", true)
    }

    pub(crate) fn lookup(&self, token: &str) -> Option<Authorized> {
        if token.len() != 43 {
            return None;
        }
        let hash = digest(token);
        let mut state = self.lock();
        let session = state.active_session(&hash, Instant::now())?;
        Some(Authorized {
            context: session.context,
            csrf: session.csrf.clone(),
            revoked: session.revoked.subscribe(),
            hash,
        })
    }

    pub(crate) fn deadline(&self, auth: &Authorized, refresh: bool) -> Option<Instant> {
        let now = Instant::now();
        let mut state = self.lock();
        let session = state.active_session(&auth.hash, now)?;
        if refresh {
            session.seen = now;
        }
        Some(session.deadline())
    }
}

impl AuthStateData {
    fn active_session(&mut self, hash: &TokenHash, now: Instant) -> Option<&mut Session> {
        if self.sessions.get(hash)?.deadline() <= now {
            self.sessions.remove(hash);
            return None;
        }
        self.sessions.get_mut(hash)
    }

    fn matches_setup(&self, hash: &TokenHash, now: Instant) -> bool {
        self.setup
            .as_ref()
            .is_some_and(|secret| secret.expires > now && bool::from(secret.hash.ct_eq(hash)))
    }

    fn check_rate(&mut self, ip: IpAddr, now: Instant) -> AppResult<()> {
        while self
            .failures
            .front()
            .is_some_and(|(at, _)| *at + PEER_WINDOW <= now)
        {
            self.failures.pop_front();
        }
        let mut peer = self.failures.iter().filter(|(_, source)| *source == ip);
        let first_peer = peer.next();
        let per_ip = first_peer
            .filter(|_| peer.nth(3).is_some())
            .map(|(at, _)| *at + PEER_WINDOW);
        let mut global = self
            .failures
            .iter()
            .filter(|(at, _)| *at + GLOBAL_WINDOW > now);
        let first_global = global.next();
        let overall = first_global
            .filter(|_| global.nth(28).is_some())
            .map(|(at, _)| *at + GLOBAL_WINDOW);
        if let Some(until) = per_ip.into_iter().chain(overall).max() {
            let remaining = until.saturating_duration_since(now);
            return Err(rate_limit(
                remaining.as_secs() + u64::from(remaining.subsec_nanos() != 0),
            ));
        }
        Ok(())
    }

    fn failed(&mut self, ip: IpAddr, now: Instant) -> AppError {
        self.failures.push_back((now, ip));
        AppError::new("AUTH_FAILED", "凭据无效或已过期")
    }
}

fn valid_password(password: &str) -> bool {
    (12..=128).contains(&password.len())
}

fn password_engine() -> Argon2<'static> {
    Argon2::new(
        Algorithm::Argon2id,
        Version::V0x13,
        Params::new(65536, 3, 1, Some(32)).expect("Argon2 profile"),
    )
}

fn auth_internal() -> AppError {
    AppError::new("INTERNAL", "无法完成面板认证")
}

pub(crate) fn local_only() -> AppError {
    AppError::new("LOCAL_ONLY", "此功能仅支持本机入口")
}

fn rate_limit(seconds: u64) -> AppError {
    let mut error = AppError::new("RATE_LIMITED", "认证尝试过于频繁");
    error.details.retry_after_s = Some(seconds);
    error
}

fn random_secret<const N: usize>() -> AppResult<String> {
    let mut bytes = [0; N];
    OsRng
        .try_fill_bytes(&mut bytes)
        .map_err(|_| auth_internal())?;
    Ok(URL_SAFE_NO_PAD.encode(bytes))
}

fn digest(value: &str) -> TokenHash {
    Sha256::digest(value.as_bytes()).into()
}

pub struct PanelTls {
    pub config: RustlsConfig,
    pub fingerprint: String,
}

pub async fn prepare_tls(
    endpoint: &WebEndpoint,
    paths: &DataPaths,
    custom: Option<(&Path, &Path)>,
) -> AppResult<PanelTls> {
    if endpoint.mode != SessionMode::Remote {
        return Err(invalid_origin());
    }
    // Startup also uses this provider for reqwest. An installer racing another
    // call to prepare_tls will observe the same globally installed provider.
    let _ = rustls::crypto::ring::default_provider().install_default();
    let (certificate, key) = if let Some((certificate, key)) = custom {
        (read_pem(certificate)?, read_pem(key)?)
    } else {
        persistent_pem(endpoint, paths)?
    };
    let leaf = CertificateDer::from_pem_slice(&certificate).map_err(|_| tls_error())?;
    let fingerprint = format!("{:X}", Sha256::digest(leaf.as_ref()));
    let config = RustlsConfig::from_pem(certificate, key)
        .await
        .map_err(|_| tls_error())?;
    let mut http1 = (*config.get_inner()).clone();
    // Use HTTP/1.1 Host and Upgrade consistently with the panel's request barrier.
    http1.alpn_protocols = vec![b"http/1.1".to_vec()];
    Ok(PanelTls {
        config: RustlsConfig::from_config(Arc::new(http1)),
        fingerprint,
    })
}

fn persistent_pem(endpoint: &WebEndpoint, paths: &DataPaths) -> AppResult<(Vec<u8>, Vec<u8>)> {
    let key_path = paths.https.join("key.pem");
    let cert_path = paths.https.join("cert.pem");
    check_no_links(&key_path)?;
    check_no_links(&cert_path)?;
    let key = if key_path.try_exists()? {
        read_pem(&key_path)?
    } else {
        let key = rcgen::KeyPair::generate()
            .map_err(|_| tls_error())?
            .serialize_pem()
            .into_bytes();
        atomic_write(&key_path, &key)?;
        key
    };
    if cert_path.try_exists()? {
        let certificate = read_pem(&cert_path)?;
        let leaf = CertificateDer::from_pem_slice(&certificate).map_err(|_| tls_error())?;
        let parsed = rustls::server::ParsedCertificate::try_from(&leaf).map_err(|_| tls_error())?;
        let name = ServerName::try_from(endpoint.host.as_str()).map_err(|_| tls_error())?;
        if rustls::client::verify_server_name(&parsed, &name).is_ok() {
            return Ok((certificate, key));
        }
    }
    let key_text = std::str::from_utf8(&key).map_err(|_| tls_error())?;
    let signing_key = rcgen::KeyPair::from_pem(key_text).map_err(|_| tls_error())?;
    let certificate = rcgen::CertificateParams::new(vec![endpoint.host.clone()])
        .and_then(|params| params.self_signed(&signing_key))
        .map_err(|_| tls_error())?
        .pem()
        .into_bytes();
    atomic_write(&cert_path, &certificate)?;
    Ok((certificate, key))
}

fn read_pem(path: &Path) -> AppResult<Vec<u8>> {
    const MAX_PEM_BYTES: u64 = 1024 * 1024;
    let mut bytes = Vec::new();
    open_regular_path(path)?
        .take(MAX_PEM_BYTES + 1)
        .read_to_end(&mut bytes)?;
    if bytes.len() as u64 > MAX_PEM_BYTES {
        return Err(tls_error());
    }
    Ok(bytes)
}

fn tls_error() -> AppError {
    AppError::new("INVALID_SETTINGS", "无法加载或生成 HTTPS 证书与私钥")
}
