use std::{
    net::{Ipv4Addr, SocketAddr},
    path::PathBuf,
    sync::{Arc, Mutex},
    time::Duration,
};

use axum::{
    Router,
    body::{Body, Bytes},
    extract::ConnectInfo,
    http::{HeaderMap, Method, Request, StatusCode, header},
    response::Response,
};
use futures_util::{StreamExt, stream};
use http_body_util::BodyExt;
use serde_json::{Value, json};
use tokio::{
    io::{AsyncBufReadExt, AsyncReadExt, AsyncWriteExt, BufReader},
    net::{TcpListener, TcpStream},
    sync::{broadcast, watch},
};
use tower::ServiceExt;
use traintripworld_server_launcher::{
    core::{config::WebConfig, *},
    web::*,
};
use uuid::Uuid;

const AT: &str = "2026-12-09T00:00:00Z";

struct MockBackend {
    diagnostic: PathBuf,
    live: broadcast::Sender<Arc<WsEvent>>,
    upload: Mutex<Vec<Bytes>>,
}

fn success<T: Send + 'static>(value: T) -> BackendFuture<'static, T> {
    Box::pin(async move { Ok(value) })
}

fn server_state() -> ServerState {
    ServerState {
        phase: ServerPhase::Unconfigured,
        revision: 0,
        run_id: None,
        pid: None,
        since: AT.into(),
        crashes_in_window: 0,
        restart_at: None,
        active_operation_id: None,
        setup_complete: false,
        error: None,
        platform: Platform::default(),
    }
}

fn operation(kind: OperationKind) -> Operation {
    Operation {
        id: Uuid::nil(),
        kind,
        status: OperationStatus::Queued,
        stage: OperationStage::Queued,
        completed_bytes: 0,
        total_bytes: None,
        started_at: None,
        finished_at: None,
        error: None,
        result: OperationResult::default(),
    }
}

fn plan(id: Uuid) -> ImportPlan {
    ImportPlan {
        id,
        mode: ImportMode::Setup,
        status: ImportStatus::AwaitUpload,
        version: 1,
        base_revision: 0,
        roots: vec![],
        selected_root: None,
        required: vec![],
        duplicates: vec![],
        diff: vec![],
        warnings: vec![],
        estimates: ImportEstimates::default(),
        expires_at: AT.into(),
    }
}

fn settings() -> Settings {
    Settings {
        game: GameSettings::default(),
        ram_mib: 8192,
        auto_restart: false,
    }
}

fn config(revision: Seq, settings: Settings) -> ConfigView {
    ConfigView {
        revision,
        settings,
        heap: compute_heap_policy(32_768, 16_384),
        locked: Guardrails::default(),
        restart_required: false,
    }
}

macro_rules! operation_method {
    ($name:ident, $kind:ident $(, $param:ident: $type:ty)*) => {
        fn $name(&self, $($param: $type),*) -> BackendFuture<'_, Operation> {
            success(operation(OperationKind::$kind))
        }
    };
}

impl WebBackend for MockBackend {
    fn status(&self) -> BackendFuture<'_, ServerState> {
        success(server_state())
    }
    fn get_java(&self) -> BackendFuture<'_, JavaStatus> {
        success(JavaStatus {
            path: Some("java".into()),
            major: Some(21),
            source: Some(JavaSource::Path),
            usable: Some(true),
        })
    }
    fn redetect_java(&self) -> BackendFuture<'_, JavaStatus> {
        self.get_java()
    }
    fn get_config(&self) -> BackendFuture<'_, ConfigView> {
        success(config(0, settings()))
    }
    fn patch_config(&self, revision: Seq, settings: Settings) -> BackendFuture<'_, ConfigView> {
        if revision != 0 {
            Box::pin(async { Err(AppError::new("STALE_REVISION", "设置已更新")) })
        } else {
            success(config(1, settings))
        }
    }
    fn get_setup(&self, _session: SessionId) -> BackendFuture<'_, SetupView> {
        success(SetupView {
            complete: false,
            step: SetupStep::Eula,
            plan_id: None,
            operation_id: None,
        })
    }
    operation_method!(pick_import, Pick, _session: SessionId, _mode: ImportMode, _kind: PickKind);
    operation_method!(create_import_plan, Plan, _session: SessionId, _req: PlanRequest);
    fn get_import_plan(&self, _session: SessionId, id: Uuid) -> BackendFuture<'_, ImportPlan> {
        success(plan(id))
    }
    fn claim_import_plan(
        &self,
        _session: SessionId,
        id: Uuid,
        _token: String,
    ) -> BackendFuture<'_, ImportPlan> {
        success(plan(id))
    }
    operation_method!(patch_import_plan, Plan, _session: SessionId, _id: Uuid, _req: PlanPatchRequest);
    fn put_import_file(
        &self,
        _session: SessionId,
        _id: Uuid,
        file_id: String,
        _len: Option<u64>,
        mut body: UploadStream,
    ) -> BackendFuture<'_, UploadReceipt> {
        Box::pin(async move {
            use sha2::{Digest, Sha256};

            let mut chunks = Vec::new();
            let mut sha = Sha256::new();
            let mut size_bytes = 0;
            while let Some(chunk) = body.next().await {
                let chunk = chunk?;
                size_bytes += chunk.len() as u64;
                sha.update(&chunk);
                chunks.push(chunk);
            }
            let mut stored = self.upload.lock().unwrap();
            let already_received = !stored.is_empty() && *stored == chunks;
            *stored = chunks;
            Ok(UploadReceipt {
                file: UploadedFile {
                    id: file_id,
                    size_bytes,
                    sha256: format!("{:x}", sha.finalize()),
                },
                already_received,
            })
        })
    }
    operation_method!(inspect_import_plan, Inspect, _session: SessionId, _id: Uuid, _version: Seq);
    fn delete_import_plan(&self, _session: SessionId, _id: Uuid) -> BackendFuture<'_, ()> {
        success(())
    }

    operation_method!(setup_runtime, PrepareRuntime, _session: SessionId, _req: SetupRuntimeRequest);
    operation_method!(commit_setup, Setup, _session: SessionId, _req: SetupRequest);
    operation_method!(commit_update, Update, _session: SessionId, _req: PlanVersionRequest);
    operation_method!(start_server, Start);
    operation_method!(stop_server, Stop);
    operation_method!(restart_server, Restart);
    fn prepare_force_stop(
        &self,
        _session: SessionId,
        _run: Uuid,
    ) -> BackendFuture<'_, ConfirmToken> {
        success(ConfirmToken {
            token: "test-confirm".into(),
            expires_at: AT.into(),
        })
    }
    operation_method!(confirm_force_stop, ForceStop, _session: SessionId, _run: Uuid, _token: String);
    operation_method!(resume_saves, ResumeSaves, _run: Uuid);

    fn submit_command(&self, _command: String) -> BackendFuture<'_, CommandReceipt> {
        success(CommandReceipt {
            command_id: Uuid::nil(),
            accepted_at: AT.into(),
        })
    }
    fn query_console(&self, _query: ConsoleQuery) -> BackendFuture<'_, ConsolePage> {
        success(ConsolePage {
            lines: vec![],
            next_before: None,
            oldest_seq: None,
            latest_seq: None,
        })
    }
    operation_method!(get_operation, Start, _id: Uuid);
    fn list_backups(&self, _kind: Option<BackupKind>) -> BackendFuture<'_, BackupList> {
        success(BackupList { items: vec![] })
    }
    operation_method!(create_backup, Backup, _req: BackupRequest);
    operation_method!(restore_backup, WorldRestore, _id: Uuid);
    operation_method!(create_diagnostics, Diagnostics);
    fn open_diagnostics_file(
        &self,
        _session: SessionId,
        _id: Uuid,
    ) -> BackendFuture<'_, tokio::fs::File> {
        Box::pin(async { Ok(tokio::fs::File::open(&self.diagnostic).await?) })
    }

    fn subscribe_ws(&self, after: Option<Seq>) -> BackendFuture<'_, WsSubscription> {
        let live = self.live.subscribe();
        let replay = match after {
            None => vec![],
            Some(cursor @ 2..=4) => (cursor + 1..=4).map(state_event).collect(),
            Some(_) => vec![Arc::new(WsEvent::Gap {
                seq: 4,
                at: AT.into(),
                data: EventGap {
                    oldest_seq: 3,
                    latest_seq: 4,
                },
            })],
        };
        success(WsSubscription {
            hello: WsHelloPayload {
                epoch: Uuid::nil(),
                latest_seq: 4,
                oldest_seq: 3,
                state: server_state(),
            },
            replay,
            live,
        })
    }
}

fn state_event(seq: Seq) -> Arc<WsEvent> {
    Arc::new(WsEvent::State {
        seq,
        at: AT.into(),
        data: server_state(),
    })
}

struct Harness {
    _dir: tempfile::TempDir,
    auth: Auth,
    backend: Arc<MockBackend>,
    app: Router,
    stop: watch::Sender<bool>,
    phc: Arc<Mutex<Option<String>>>,
    origin: String,
    host: String,
    peer: SocketAddr,
}

struct Credentials {
    cookie: String,
    csrf: String,
}

impl Harness {
    fn local() -> Self {
        Self::new(WebConfig::default())
    }

    fn remote() -> Self {
        Self::new(WebConfig {
            mode: SessionMode::Remote,
            public_origin: Some("https://panel.example:9443".into()),
            ..WebConfig::default()
        })
    }

    fn new(config: WebConfig) -> Self {
        let dir = tempfile::tempdir().unwrap();
        let diagnostic = dir.path().join("diagnostics.zip");
        let archive = std::fs::File::create(&diagnostic).unwrap();
        zip::ZipWriter::new(archive).finish().unwrap();
        let backend = Arc::new(MockBackend {
            diagnostic,
            live: broadcast::channel(256).0,
            upload: Mutex::default(),
        });
        let endpoint = WebEndpoint::from_config(&config, None).unwrap();
        let origin = endpoint.origin().to_owned();
        let host = origin.split_once("://").unwrap().1.to_owned();
        let phc = Arc::new(Mutex::new(None));
        let stored = phc.clone();
        let auth = Auth::new(
            endpoint,
            config.password_phc,
            Arc::new(move |phc| {
                *stored.lock().unwrap() = phc.map(str::to_owned);
                Ok(())
            }),
        );
        let (stop, rx) = watch::channel(false);
        let app = router(WebState::new(auth.clone(), backend.clone(), rx));
        Self {
            _dir: dir,
            auth,
            backend,
            app,
            stop,
            phc,
            origin,
            host,
            peer: "127.0.0.1:40972".parse().unwrap(),
        }
    }

    fn request(
        &self,
        method: Method,
        path: &str,
        body: Option<Value>,
        auth: Option<&Credentials>,
    ) -> Request<Body> {
        let read = matches!(method, Method::GET | Method::HEAD);
        let mut request = Request::builder()
            .method(method)
            .uri(path)
            .header(header::HOST, &self.host)
            .extension(ConnectInfo(self.peer));
        if !read {
            request = request
                .header(header::ORIGIN, &self.origin)
                .header("x-ttw-request", "1");
        }
        if let Some(auth) = auth {
            request = request.header(header::COOKIE, &auth.cookie);
            if !read {
                request = request.header("x-ttw-csrf", &auth.csrf);
            }
        }
        let body = match body {
            Some(body) => {
                request = request.header(header::CONTENT_TYPE, "application/json");
                Body::from(body.to_string())
            }
            None => Body::empty(),
        };
        request.body(body).unwrap()
    }

    async fn send(&self, request: Request<Body>) -> Response {
        self.app.clone().oneshot(request).await.unwrap()
    }

    async fn exchange(&self, token: &str) -> Response {
        self.send(self.request(
            Method::POST,
            "/api/auth/bootstrap",
            Some(json!({ "token": token })),
            None,
        ))
        .await
    }

    fn token(&self) -> String {
        self.auth
            .bootstrap_url()
            .unwrap()
            .split_once("#bootstrap=")
            .unwrap()
            .1
            .into()
    }

    async fn bootstrap(&self) -> Credentials {
        credentials(self.exchange(&self.token()).await, false).await
    }

    async fn setup(&self, code: &str, password: &str) -> Response {
        self.send(self.request(
            Method::POST,
            "/api/auth/setup",
            Some(json!({ "code": code, "password": password })),
            None,
        ))
        .await
    }
}

async fn json_body(response: Response) -> Value {
    assert_eq!(
        response.headers()[header::CONTENT_TYPE],
        "application/json; charset=utf-8"
    );
    serde_json::from_slice(&response.into_body().collect().await.unwrap().to_bytes()).unwrap()
}

async fn expect_error(response: Response, status: StatusCode, code: &str) {
    assert_eq!(response.status(), status);
    let request_id = response.headers()["x-request-id"]
        .to_str()
        .unwrap()
        .to_owned();
    Uuid::parse_str(&request_id).unwrap();
    assert_eq!(response.headers()[header::CACHE_CONTROL], "no-store");
    let body = json_body(response).await;
    assert_eq!(body["error"]["code"], code);
    assert_eq!(body["error"]["request_id"], request_id);
    assert!(body["error"]["message_zh"].is_string());
    assert!(body["error"]["details"].is_object());
}

async fn credentials(response: Response, remote: bool) -> Credentials {
    assert_eq!(response.status(), StatusCode::OK);
    let cookie = response.headers()[header::SET_COOKIE]
        .to_str()
        .unwrap()
        .to_owned();
    assert!(cookie.starts_with(if remote {
        "__Host-ttw_session="
    } else {
        "ttw_session="
    }));
    assert!(cookie.contains("; HttpOnly; SameSite=Strict; Path=/"));
    assert_eq!(cookie.contains("; Secure"), remote);
    assert!(!cookie.contains("Domain"));
    let body = json_body(response).await;
    assert_eq!(body["auth"], "authenticated");
    Credentials {
        cookie: cookie.split(';').next().unwrap().to_owned(),
        csrf: body["csrf"].as_str().unwrap().into(),
    }
}

#[tokio::test(start_paused = true)]
async fn web_local_bootstrap_single_use_expiry_and_logout() {
    let h = Harness::local();
    let gate = h
        .send(h.request(Method::GET, "/api/auth/session", None, None))
        .await;
    assert_eq!(
        json_body(gate).await,
        json!({"mode":"local","auth":"required","csrf":null})
    );
    let expired = h.token();
    tokio::time::advance(Duration::from_secs(60)).await;
    expect_error(
        h.exchange(&expired).await,
        StatusCode::UNAUTHORIZED,
        "AUTH_FAILED",
    )
    .await;

    let token = h.token();
    let (first, second) = tokio::join!(h.exchange(&token), h.exchange(&token));
    assert_eq!(first.status(), StatusCode::OK);
    let creds = credentials(first, false).await;
    expect_error(second, StatusCode::UNAUTHORIZED, "AUTH_FAILED").await;

    let logout = h
        .send(h.request(
            Method::POST,
            "/api/auth/logout",
            Some(json!({})),
            Some(&creds),
        ))
        .await;
    assert_eq!(logout.status(), StatusCode::NO_CONTENT);
    assert!(
        logout.headers()[header::SET_COOKIE]
            .to_str()
            .unwrap()
            .contains("Max-Age=0")
    );
    assert!(
        logout
            .into_body()
            .collect()
            .await
            .unwrap()
            .to_bytes()
            .is_empty()
    );
    expect_error(
        h.send(h.request(Method::GET, "/api/status", None, Some(&creds)))
            .await,
        StatusCode::UNAUTHORIZED,
        "AUTH_REQUIRED",
    )
    .await;
}

#[tokio::test(start_paused = true)]
async fn web_session_idle_and_absolute_deadlines() {
    let h = Harness::local();
    let idle = h.bootstrap().await;
    tokio::time::advance(Duration::from_secs(3600)).await;
    expect_error(
        h.send(h.request(Method::GET, "/api/status", None, Some(&idle)))
            .await,
        StatusCode::UNAUTHORIZED,
        "AUTH_REQUIRED",
    )
    .await;
    let active = h.bootstrap().await;
    for _ in 0..12 {
        tokio::time::advance(Duration::from_secs(3599)).await;
        assert_eq!(
            h.send(h.request(Method::GET, "/api/status", None, Some(&active)))
                .await
                .status(),
            StatusCode::OK
        );
    }
    tokio::time::advance(Duration::from_secs(12)).await;
    expect_error(
        h.send(h.request(Method::GET, "/api/status", None, Some(&active)))
            .await,
        StatusCode::UNAUTHORIZED,
        "AUTH_REQUIRED",
    )
    .await;
}

#[tokio::test]
async fn web_remote_setup_argon2_login_local_only_and_reset() {
    let h = Harness::remote();
    let gate = h
        .send(h.request(Method::GET, "/api/auth/session", None, None))
        .await;
    assert_eq!(
        json_body(gate).await,
        json!({"mode":"remote","auth":"setup_required","csrf":null})
    );
    let code = h.auth.issue_initial_setup_code().unwrap().unwrap();
    assert_eq!(code.len(), 22);
    assert!(h.auth.issue_initial_setup_code().unwrap().is_none());
    expect_error(
        h.setup(&code, "short").await,
        StatusCode::UNPROCESSABLE_ENTITY,
        "INVALID_SETTINGS",
    )
    .await;
    let password = "远程 panel safe passphrase";
    let setup = credentials(h.setup(&code, password).await, true).await;
    let hash = h.phc.lock().unwrap().clone().unwrap();
    assert!(hash.starts_with("$argon2id$v=19$m=65536,t=3,p=1$"));
    let parsed = argon2::PasswordHash::new(&hash).unwrap();
    let mut salt = [0; 64];
    assert_eq!(
        parsed.salt.unwrap().decode_b64(&mut salt).unwrap().len(),
        16
    );
    assert_eq!(parsed.hash.unwrap().len(), 32);
    expect_error(
        h.setup(&code, password).await,
        StatusCode::UNAUTHORIZED,
        "AUTH_FAILED",
    )
    .await;

    let login = h.request(
        Method::POST,
        "/api/auth/login",
        Some(json!({ "password": password })),
        None,
    );
    let login = credentials(h.send(login).await, true).await;
    assert_ne!(setup.cookie, login.cookie);
    assert_ne!(setup.csrf, login.csrf);
    let pick = h.request(
        Method::POST,
        "/api/import/pick",
        Some(json!({"mode":"setup","kind":"folder"})),
        Some(&login),
    );
    let local = h.request(
        Method::POST,
        "/api/import/plan",
        Some(json!({"mode":"setup","source":{"kind":"local_path","path":"C:\\local"}})),
        Some(&login),
    );
    let java = h.request(Method::GET, "/api/config/java", None, Some(&login));
    let redetect = h.request(
        Method::POST,
        "/api/config/java",
        Some(json!({})),
        Some(&login),
    );
    for req in [pick, local, java, redetect] {
        expect_error(h.send(req).await, StatusCode::FORBIDDEN, "LOCAL_ONLY").await;
    }

    let new_code = h.auth.reset_password().unwrap();
    assert_ne!(new_code, code);
    assert!(h.phc.lock().unwrap().is_none());
    for old in [&login, &setup] {
        expect_error(
            h.send(h.request(Method::GET, "/api/status", None, Some(old)))
                .await,
            StatusCode::UNAUTHORIZED,
            "AUTH_REQUIRED",
        )
        .await;
    }
}

#[tokio::test(start_paused = true)]
async fn web_remote_setup_expiry_and_peer_and_global_limits() {
    let h = Harness::remote();
    let code = h.auth.issue_initial_setup_code().unwrap().unwrap();
    tokio::time::advance(Duration::from_secs(900)).await;
    expect_error(
        h.setup(&code, "test-password-abc").await,
        StatusCode::UNAUTHORIZED,
        "AUTH_FAILED",
    )
    .await;
    for attempt in 0..5 {
        let mut req = h.request(
            Method::POST,
            "/api/auth/login",
            Some(json!({"password":"test-password-abc"})),
            None,
        );
        req.headers_mut().insert(
            "x-forwarded-for",
            format!("192.0.2.{attempt}").parse().unwrap(),
        );
        let response = h.send(req).await;
        if attempt < 4 {
            expect_error(response, StatusCode::UNAUTHORIZED, "SETUP_REQUIRED").await;
        } else {
            assert_eq!(response.headers()[header::RETRY_AFTER], "300");
            expect_error(response, StatusCode::TOO_MANY_REQUESTS, "RATE_LIMITED").await;
        }
    }
    for ip in 1..=26 {
        let mut req = h.request(
            Method::POST,
            "/api/auth/login",
            Some(json!({"password":"x"})),
            None,
        );
        req.extensions_mut()
            .insert(ConnectInfo(SocketAddr::from(([192, 0, 2, ip], 30911))));
        let response = h.send(req).await;
        if ip < 26 {
            assert_eq!(response.status(), StatusCode::UNAUTHORIZED);
        } else {
            assert_eq!(response.headers()[header::RETRY_AFTER], "60");
            expect_error(response, StatusCode::TOO_MANY_REQUESTS, "RATE_LIMITED").await;
        }
    }
    tokio::time::advance(Duration::from_secs(300)).await;
    let mut req = h.request(
        Method::POST,
        "/api/auth/login",
        Some(json!({"password":"x"})),
        None,
    );
    req.extensions_mut()
        .insert(ConnectInfo(SocketAddr::from(([192, 0, 2, 26], 30911))));
    assert_eq!(h.send(req).await.status(), StatusCode::UNAUTHORIZED);
}

#[tokio::test]
async fn web_request_barriers_security_and_static_assets() {
    let h = Harness::local();
    let creds = h.bootstrap().await;
    let get = || h.request(Method::GET, "/api/status", None, Some(&creds));
    let post = || {
        h.request(
            Method::POST,
            "/api/server/start",
            Some(json!({})),
            Some(&creds),
        )
    };
    let mut wrong_host = get();
    wrong_host
        .headers_mut()
        .insert(header::HOST, "127.0.0.1:9999".parse().unwrap());
    let mut double_host = get();
    double_host
        .headers_mut()
        .append(header::HOST, h.host.parse().unwrap());
    for req in [wrong_host, double_host] {
        expect_error(
            h.send(req).await,
            StatusCode::MISDIRECTED_REQUEST,
            "BAD_HOST",
        )
        .await;
    }
    let mut outside = get();
    outside
        .extensions_mut()
        .insert(ConnectInfo(SocketAddr::from(([192, 0, 2, 1], 3000))));
    let mut null_origin = post();
    null_origin
        .headers_mut()
        .insert(header::ORIGIN, "null".parse().unwrap());
    let mut wrong_origin = get();
    wrong_origin
        .headers_mut()
        .insert(header::ORIGIN, "http://other.example".parse().unwrap());
    let mut duplicate_origin = post();
    duplicate_origin
        .headers_mut()
        .append(header::ORIGIN, h.origin.parse().unwrap());
    let mut cross_site = get();
    cross_site
        .headers_mut()
        .insert("sec-fetch-site", "cross-site".parse().unwrap());
    for req in [
        outside,
        null_origin,
        wrong_origin,
        duplicate_origin,
        cross_site,
    ] {
        expect_error(h.send(req).await, StatusCode::FORBIDDEN, "BAD_ORIGIN").await;
    }
    for name in ["x-ttw-request", "x-ttw-csrf"] {
        let mut req = post();
        req.headers_mut().remove(name);
        expect_error(h.send(req).await, StatusCode::FORBIDDEN, "CSRF").await;
    }

    for (path, content_type) in [
        ("/", "text/html; charset=utf-8"),
        ("/assets/css/tokens.css", "text/css; charset=utf-8"),
        ("/assets/js/app.js", "application/javascript; charset=utf-8"),
        ("/assets/favicon.svg", "image/svg+xml"),
        ("/css/tokens.css", "text/css; charset=utf-8"),
        ("/js/app.js", "application/javascript; charset=utf-8"),
        ("/favicon.svg", "image/svg+xml"),
    ] {
        let response = h.send(h.request(Method::GET, path, None, None)).await;
        assert_eq!(response.status(), StatusCode::OK);
        let headers = response.headers();
        assert_eq!(headers[header::CONTENT_TYPE], content_type);
        assert_eq!(headers[header::CACHE_CONTROL], "no-store");
        assert_eq!(headers["referrer-policy"], "no-referrer");
        assert_eq!(headers["x-content-type-options"], "nosniff");
        assert_eq!(
            headers["content-security-policy"].to_str().unwrap(),
            "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self'; connect-src 'self' ws://127.0.0.1:8787; frame-ancestors 'none'; base-uri 'none'; form-action 'self'"
        );
        assert!(
            !response
                .into_body()
                .collect()
                .await
                .unwrap()
                .to_bytes()
                .is_empty()
        );
    }
    expect_error(
        h.send(h.request(Method::GET, "/assets/nope.js", None, None))
            .await,
        StatusCode::NOT_FOUND,
        "NOT_FOUND",
    )
    .await;
    expect_error(
        h.send(h.request(Method::POST, "/api/status", Some(json!({})), Some(&creds)))
            .await,
        StatusCode::METHOD_NOT_ALLOWED,
        "METHOD_NOT_ALLOWED",
    )
    .await;
}

#[tokio::test]
async fn web_rest_routes_and_strict_json() {
    let h = Harness::local();
    let creds = h.bootstrap().await;
    let id = Uuid::nil();
    let cases = [
        (Method::GET, "/api/status".into(), None, 200),
        (Method::GET, "/api/config".into(), None, 200),
        (Method::GET, "/api/config/java".into(), None, 200),
        (
            Method::POST,
            "/api/config/java".into(),
            Some(json!({})),
            200,
        ),
        (
            Method::PATCH,
            "/api/config".into(),
            Some(json!({"revision":0,"settings":settings()})),
            200,
        ),
        (
            Method::POST,
            "/api/import/pick".into(),
            Some(json!({"mode":"setup","kind":"folder"})),
            if cfg!(windows) { 202 } else { 403 },
        ),
        (
            Method::POST,
            "/api/import/plan".into(),
            Some(json!({"mode":"setup","source":{"kind":"local_path","path":"pack"}})),
            202,
        ),
        (Method::GET, format!("/api/import/plans/{id}"), None, 200),
        (
            Method::POST,
            format!("/api/import/plans/{id}/claim"),
            Some(json!({"token":"claim"})),
            200,
        ),
        (
            Method::PATCH,
            format!("/api/import/plans/{id}"),
            Some(json!({"version":1})),
            202,
        ),
        (
            Method::POST,
            format!("/api/import/plans/{id}/inspect"),
            Some(json!({"version":1})),
            202,
        ),
        (Method::DELETE, format!("/api/import/plans/{id}"), None, 204),
        (Method::GET, "/api/setup".into(), None, 200),
        (
            Method::POST,
            "/api/setup/runtime".into(),
            Some(json!({"plan_id":id,"version":1,"eula_accepted":true})),
            202,
        ),
        (
            Method::POST,
            "/api/setup".into(),
            Some(json!({"plan_id":id,"version":1,"eula_accepted":true,"settings":settings()})),
            202,
        ),
        (
            Method::POST,
            "/api/updates".into(),
            Some(json!({"plan_id":id,"version":1})),
            202,
        ),
        (
            Method::POST,
            "/api/server/start".into(),
            Some(json!({})),
            202,
        ),
        (
            Method::POST,
            "/api/server/stop".into(),
            Some(json!({})),
            202,
        ),
        (
            Method::POST,
            "/api/server/restart".into(),
            Some(json!({})),
            202,
        ),
        (
            Method::POST,
            "/api/server/force-stop/prepare".into(),
            Some(json!({"run_id":id})),
            200,
        ),
        (
            Method::POST,
            "/api/server/force-stop".into(),
            Some(json!({"run_id":id,"confirm_token":"test-confirm"})),
            202,
        ),
        (
            Method::POST,
            "/api/server/resume-saves".into(),
            Some(json!({"run_id":id})),
            202,
        ),
        (
            Method::POST,
            "/api/console/commands".into(),
            Some(json!({"command":"list"})),
            202,
        ),
        (
            Method::GET,
            "/api/console?before=50&limit=5&q=test&source=server".into(),
            None,
            200,
        ),
        (Method::GET, format!("/api/operations/{id}"), None, 200),
        (Method::GET, "/api/backups?kind=world".into(), None, 200),
        (
            Method::POST,
            "/api/backups".into(),
            Some(json!({"mode":"offline","label":"存档"})),
            202,
        ),
        (
            Method::POST,
            format!("/api/backups/{id}/restore"),
            Some(json!({"confirm":true})),
            202,
        ),
        (
            Method::POST,
            "/api/diagnostics".into(),
            Some(json!({})),
            202,
        ),
    ];
    for (method, path, body, status) in cases {
        let response = h
            .send(h.request(method.clone(), &path, body, Some(&creds)))
            .await;
        assert_eq!(response.status(), status, "{method} {path}");
    }
    for body in [json!({"extra":true}), json!([])] {
        let req = h.request(Method::POST, "/api/server/start", Some(body), Some(&creds));
        expect_error(h.send(req).await, StatusCode::BAD_REQUEST, "BAD_REQUEST").await;
    }
    let req = h.request(
        Method::PATCH,
        "/api/config",
        Some(json!({"revision":99,"settings":settings()})),
        Some(&creds),
    );
    expect_error(h.send(req).await, StatusCode::CONFLICT, "STALE_REVISION").await;
    let large = json!({"mode":"setup","source":{"kind":"local_path","path":"x".repeat(70_000)}});
    let req = h.request(
        Method::POST,
        "/api/import/plan",
        Some(large.clone()),
        Some(&creds),
    );
    assert_eq!(h.send(req).await.status(), StatusCode::ACCEPTED);
    let req = h.request(Method::POST, "/api/server/start", Some(large), Some(&creds));
    expect_error(
        h.send(req).await,
        StatusCode::PAYLOAD_TOO_LARGE,
        "IMPORT_LIMIT",
    )
    .await;
    let req = h.request(Method::POST, "/api/server/start", None, Some(&creds));
    expect_error(
        h.send(req).await,
        StatusCode::UNSUPPORTED_MEDIA_TYPE,
        "UNSUPPORTED_MEDIA_TYPE",
    )
    .await;
}

#[tokio::test]
async fn web_streaming_upload_retry_truncation_and_zip_headers() {
    let h = Harness::local();
    let creds = h.bootstrap().await;
    let id = Uuid::nil();
    let path = format!("/api/import/plans/{id}/files/f-1");
    let chunks = vec![Bytes::from(vec![b'a'; 70_001]), Bytes::from_static(b"tail")];
    for (len, status) in [
        (None, StatusCode::CREATED),
        (Some(70_005), StatusCode::OK),
        (Some(70_006), StatusCode::BAD_REQUEST),
    ] {
        let mut req = h.request(Method::PUT, &path, None, Some(&creds));
        req.headers_mut().insert(
            header::CONTENT_TYPE,
            "application/octet-stream".parse().unwrap(),
        );
        if let Some(len) = len {
            req.headers_mut()
                .insert(header::CONTENT_LENGTH, len.to_string().parse().unwrap());
        }
        *req.body_mut() = Body::from_stream(stream::iter(
            chunks
                .iter()
                .cloned()
                .map(Ok::<_, std::io::Error>)
                .collect::<Vec<_>>(),
        ));
        let response = h.send(req).await;
        assert_eq!(response.status(), status);
        if status.is_success() {
            let body = json_body(response).await;
            assert_eq!(body["id"], "f-1");
            assert_eq!(body["size_bytes"], 70_005);
        }
    }
    assert_eq!(*h.backend.upload.lock().unwrap(), chunks);

    let req = h.request(
        Method::GET,
        &format!("/api/diagnostics/{id}/file"),
        None,
        Some(&creds),
    );
    let response = h.send(req).await;
    assert_eq!(response.status(), StatusCode::OK);
    assert_eq!(response.headers()[header::CONTENT_TYPE], "application/zip");
    assert_eq!(
        response.headers()[header::CONTENT_DISPOSITION],
        format!("attachment; filename=\"ttw-diagnostics-{id}.zip\"")
    );
    let bytes = response.into_body().collect().await.unwrap().to_bytes();
    zip::ZipArchive::new(std::io::Cursor::new(bytes)).unwrap();
}

async fn ws_open(
    addr: SocketAddr,
    creds: &Credentials,
    after: Option<Seq>,
) -> BufReader<TcpStream> {
    let mut conn = BufReader::new(TcpStream::connect(addr).await.unwrap());
    let query = after.map_or_else(String::new, |seq| format!("?after={seq}"));
    let origin = format!("http://{addr}");
    let opening = format!(
        "GET /ws{query} HTTP/1.1\r\nHost: {addr}\r\nOrigin: {origin}\r\n\
         Upgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Version: 13\r\n\
         Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Protocol: ttw.v1\r\nCookie: {}\r\n\r\n",
        creds.cookie,
    );
    conn.get_mut().write_all(opening.as_bytes()).await.unwrap();
    let mut line = String::new();
    conn.read_line(&mut line).await.unwrap();
    assert!(line.starts_with("HTTP/1.1 101"), "{line}");
    let mut headers = HeaderMap::new();
    loop {
        line.clear();
        assert_ne!(conn.read_line(&mut line).await.unwrap(), 0);
        if line == "\r\n" {
            break;
        }
        let (name, val) = line.split_once(':').unwrap();
        headers.insert(
            axum::http::HeaderName::from_bytes(name.as_bytes()).unwrap(),
            val.trim().parse().unwrap(),
        );
    }
    assert_eq!(headers["sec-websocket-protocol"], "ttw.v1");
    conn
}

async fn ws_frame(conn: &mut BufReader<TcpStream>) -> (u8, Vec<u8>) {
    tokio::time::timeout(Duration::from_secs(5), async {
        let flags = conn.read_u8().await.unwrap();
        let length = conn.read_u8().await.unwrap();
        assert_eq!(length & 128, 0);
        let length = match length {
            126 => conn.read_u16().await.unwrap() as u64,
            127 => conn.read_u64().await.unwrap(),
            length => length as u64,
        };
        assert!(length <= 256 * 1024);
        let mut bytes = vec![0; length as usize];
        conn.read_exact(&mut bytes).await.unwrap();
        (flags & 15, bytes)
    })
    .await
    .expect("server WS frame")
}

async fn ws_json(conn: &mut BufReader<TcpStream>) -> Value {
    let (opcode, bytes) = ws_frame(conn).await;
    assert_eq!(opcode, 1);
    serde_json::from_slice(&bytes).unwrap()
}

async fn ws_close(conn: &mut BufReader<TcpStream>, expected: u16) {
    let (opcode, bytes) = ws_frame(conn).await;
    assert_eq!(opcode, 8);
    assert_eq!(u16::from_be_bytes([bytes[0], bytes[1]]), expected);
}

#[tokio::test]
async fn web_websocket_hello_replay_gap_and_revocation() {
    let listener = TcpListener::bind((Ipv4Addr::LOCALHOST, 0)).await.unwrap();
    let address = listener.local_addr().unwrap();
    let h = Harness::new(WebConfig {
        port: address.port(),
        ..WebConfig::default()
    });
    let creds = h.bootstrap().await;
    let service = h
        .app
        .clone()
        .into_make_service_with_connect_info::<SocketAddr>();
    let server = tokio::spawn(async move { axum::serve(listener, service).await.unwrap() });

    let mut replay = ws_open(address, &creds, Some(2)).await;
    let hello = ws_json(&mut replay).await;
    assert_eq!(hello["type"], "hello");
    assert_eq!(hello["protocol"], 1);
    assert_eq!(hello["latest_seq"], 4);
    for seq in 3..=4 {
        assert_eq!(ws_json(&mut replay).await["seq"], seq);
    }

    let mut gap = ws_open(address, &creds, Some(1)).await;
    assert_eq!(ws_json(&mut gap).await["type"], "hello");
    let gap_frame = ws_json(&mut gap).await;
    assert_eq!(gap_frame["type"], "gap");
    assert_eq!(gap_frame["data"], json!({"oldest_seq":3, "latest_seq":4}));

    let mut live = ws_open(address, &creds, None).await;
    assert_eq!(ws_json(&mut live).await["type"], "hello");
    h.backend.live.send(state_event(5)).unwrap();
    for conn in [&mut replay, &mut gap, &mut live] {
        assert_eq!(ws_json(conn).await["seq"], 5);
    }

    let logout = h.request(
        Method::POST,
        "/api/auth/logout",
        Some(json!({})),
        Some(&creds),
    );
    assert_eq!(h.send(logout).await.status(), StatusCode::NO_CONTENT);
    ws_close(&mut replay, 1008).await;
    ws_close(&mut gap, 1008).await;
    ws_close(&mut live, 1008).await;

    let fresh = h.bootstrap().await;
    let mut lagged = ws_open(address, &fresh, None).await;
    assert_eq!(ws_json(&mut lagged).await["type"], "hello");
    for seq in 6..300 {
        h.backend.live.send(state_event(seq)).unwrap();
    }
    ws_close(&mut lagged, 1013).await;

    let mut silent = ws_open(address, &fresh, None).await;
    assert_eq!(ws_json(&mut silent).await["type"], "hello");
    tokio::time::pause();
    tokio::time::advance(Duration::from_secs(30)).await;
    tokio::time::resume();
    assert_eq!(ws_frame(&mut silent).await.0, 9);
    tokio::time::pause();
    tokio::time::advance(Duration::from_secs(30)).await;
    tokio::time::resume();
    ws_close(&mut silent, 1008).await;

    let mut live = ws_open(address, &fresh, None).await;
    assert_eq!(ws_json(&mut live).await["type"], "hello");
    h.stop.send(true).unwrap();
    ws_close(&mut live, 1001).await;
    server.abort();
}

#[tokio::test]
async fn web_https_origin_persistent_certificate_and_graceful_exit() {
    use traintripworld_server_launcher::web::{auth::prepare_tls, headless::PanelListener};

    let port = std::net::TcpListener::bind((Ipv4Addr::LOCALHOST, 0))
        .unwrap()
        .local_addr()
        .unwrap()
        .port();
    let h = Harness::new(WebConfig {
        port,
        public_origin: Some(format!("https://panel.test:{port}")),
        ..WebConfig::default()
    });
    let paths = DataPaths::new(h._dir.path().join("data")).unwrap();
    let listener = PanelListener::bind(h.auth.endpoint(), &paths, None)
        .await
        .unwrap();
    let fingerprint = listener.fingerprint().unwrap().to_owned();
    let custom = prepare_tls(
        h.auth.endpoint(),
        &paths,
        Some((&paths.https.join("cert.pem"), &paths.https.join("key.pem"))),
    )
    .await
    .unwrap();
    assert_eq!(custom.fingerprint, fingerprint);
    let persisted = prepare_tls(h.auth.endpoint(), &paths, None).await.unwrap();
    assert_eq!(persisted.fingerprint, fingerprint);

    let cert = std::fs::read(paths.https.join("cert.pem")).unwrap();
    let client = reqwest::Client::builder()
        .no_proxy()
        .resolve("panel.test", SocketAddr::from((Ipv4Addr::LOCALHOST, port)))
        .add_root_certificate(reqwest::Certificate::from_pem(&cert).unwrap())
        .timeout(Duration::from_secs(5))
        .build()
        .unwrap();
    let state = WebState::new(h.auth.clone(), h.backend.clone(), h.stop.subscribe());
    let server = tokio::spawn(listener.serve(state));
    let response = client
        .get(format!("{}/api/auth/session", h.origin))
        .send()
        .await
        .unwrap();
    assert_eq!(response.status(), StatusCode::OK);
    assert!(
        response.headers()["content-security-policy"]
            .to_str()
            .unwrap()
            .contains(&format!("wss://panel.test:{port}"))
    );
    assert_eq!(
        serde_json::from_str::<Value>(&response.text().await.unwrap()).unwrap()["auth"],
        "setup_required"
    );
    h.stop.send(true).unwrap();
    tokio::time::timeout(Duration::from_secs(6), server)
        .await
        .unwrap()
        .unwrap()
        .unwrap();

    let different_host = WebEndpoint::from_config(
        &WebConfig {
            port,
            public_origin: Some(format!("https://panel2.test:{port}")),
            ..WebConfig::default()
        },
        None,
    )
    .unwrap();
    let changed = prepare_tls(&different_host, &paths, None).await.unwrap();
    assert_ne!(changed.fingerprint, fingerprint);
}

#[cfg(any(unix, windows))]
#[tokio::test]
async fn web_same_user_ipc_forwards_absolute_import_and_stops() {
    use tokio::sync::mpsc;
    use traintripworld_server_launcher::web::headless::{
        IpcListener, IpcReply, IpcRequest, forward_ipc,
    };

    let directory = tempfile::tempdir().unwrap();
    let paths = DataPaths::new(directory.path()).unwrap();
    let lock = DataDirLock::acquire(&paths).unwrap();
    let listener = IpcListener::bind(&paths, &lock).unwrap();
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let metadata = std::fs::metadata(paths.root.join("launcher.sock")).unwrap();
        assert_eq!(metadata.permissions().mode() & 0o777, 0o600);
    }
    let (stop, shutdown) = watch::channel(false);
    let (calls, mut requests) = mpsc::channel(2);
    let server = tokio::spawn(listener.serve(calls, shutdown));
    let path = directory.path().join("客户端 路径.zip");
    let request = IpcRequest::Import { path: path.clone() };
    let reply = async {
        let call = requests.recv().await.unwrap();
        let IpcRequest::Import { path: received } = call.request else {
            panic!("expected import");
        };
        assert_eq!(received, path);
        assert!(
            call.reply
                .send(IpcReply::Accepted {
                    operation_id: Some(Uuid::nil()),
                    panel_url: None,
                    setup_code: None
                })
                .is_ok()
        );
    };
    let (response, ()) = tokio::time::timeout(Duration::from_secs(10), async {
        tokio::join!(forward_ipc(&paths, &request), reply)
    })
    .await
    .unwrap();
    assert!(
        matches!(response.unwrap(), IpcReply::Accepted { operation_id: Some(id), .. } if id.is_nil())
    );
    stop.send(true).unwrap();
    server.await.unwrap().unwrap();
}
