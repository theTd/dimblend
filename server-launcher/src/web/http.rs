use std::{
    net::{IpAddr, Ipv4Addr, SocketAddr},
    sync::Arc,
    time::Duration,
};

use axum::{
    Extension, Json, Router,
    body::{Body, Bytes, to_bytes},
    extract::{
        ConnectInfo, DefaultBodyLimit, FromRequest, Path, Query, Request, State,
        rejection::PathRejection,
    },
    http::{HeaderMap, HeaderValue, Method, StatusCode, Uri, header},
    middleware::{self, Next},
    response::{IntoResponse, Response},
    routing::{get, post},
};
use futures_util::{StreamExt, stream};
use serde::{Serialize, de::DeserializeOwned};
use subtle::ConstantTimeEq;
use tokio::{io::AsyncReadExt, sync::watch};
use uuid::Uuid;

use crate::core::*;

use super::{
    assets,
    auth::{Auth, Authorized, local_only},
    backend::{SessionId, UploadStream, WebBackend},
    ws,
};

const JSON_LIMIT: usize = 64 * 1024;
const PLAN_LIMIT: usize = 16 * 1024 * 1024;
const MAX_PLAN_FILES: usize = 200_000;

#[derive(Clone)]
pub struct WebState {
    pub auth: Auth,
    pub backend: Arc<dyn WebBackend>,
    pub(crate) shutdown: watch::Receiver<bool>,
    pub(crate) websockets: watch::Sender<usize>,
}

impl WebState {
    pub fn new(auth: Auth, backend: Arc<dyn WebBackend>, shutdown: watch::Receiver<bool>) -> Self {
        Self {
            auth,
            backend,
            shutdown,
            websockets: watch::channel(0).0,
        }
    }
}

pub fn router(state: WebState) -> Router {
    Router::new()
        .route("/", get(index))
        .route("/assets/{*file}", get(static_file))
        .route("/css/{*file}", get(static_file))
        .route("/js/{*file}", get(static_file))
        .route("/favicon.svg", get(favicon))
        .route("/ws", get(ws::upgrade))
        .route("/api/auth/session", get(session_gate))
        .route("/api/auth/bootstrap", post(bootstrap))
        .route("/api/auth/setup", post(auth_setup))
        .route("/api/auth/login", post(login))
        .route("/api/auth/logout", post(logout))
        .route("/api/status", get(status))
        .route("/api/config", get(get_config).patch(patch_config))
        .route("/api/config/java", get(get_java).post(redetect_java))
        .route("/api/import/pick", post(pick_import))
        .route("/api/import/plan", post(create_plan))
        .route(
            "/api/import/plans/{id}",
            get(get_plan).patch(patch_plan).delete(delete_plan),
        )
        .route("/api/import/plans/{id}/claim", post(claim_plan))
        .route(
            "/api/import/plans/{id}/files/{file_id}",
            axum::routing::put(put_file),
        )
        .route("/api/import/plans/{id}/inspect", post(inspect_plan))
        .route("/api/setup", get(get_setup).post(commit_setup))
        .route("/api/setup/runtime", post(setup_runtime))
        .route("/api/updates", post(commit_update))
        .route("/api/server/start", post(start_server))
        .route("/api/server/stop", post(stop_server))
        .route("/api/server/restart", post(restart_server))
        .route("/api/server/force-stop/prepare", post(prepare_force_stop))
        .route("/api/server/force-stop", post(confirm_force_stop))
        .route("/api/server/resume-saves", post(resume_saves))
        .route("/api/console/commands", post(submit_command))
        .route("/api/console", get(query_console))
        .route("/api/operations/{id}", get(get_operation))
        .route("/api/backups", get(list_backups).post(create_backup))
        .route("/api/backups/{id}/restore", post(restore_backup))
        .route("/api/diagnostics", post(create_diagnostics))
        .route("/api/diagnostics/{id}/file", get(diagnostic_file))
        .fallback(not_found)
        .method_not_allowed_fallback(method_not_allowed)
        .layer(DefaultBodyLimit::max(JSON_LIMIT))
        .layer(middleware::from_fn_with_state(state.clone(), barrier))
        .with_state(state)
}

#[derive(Clone)]
pub(crate) struct RequestContext {
    pub(crate) request_id: Uuid,
    pub(crate) session: Option<Authorized>,
    peer: IpAddr,
    local_socket: Option<SessionId>,
}

/// Added by the owner-only socket adapter after accepting a local connection.
#[derive(Clone, Copy)]
pub(super) struct LocalSocketSession(pub SessionId);

impl RequestContext {
    fn session_id(&self) -> AppResult<SessionId> {
        self.local_socket
            .or_else(|| self.session.as_ref().map(|session| session.context.id))
            .ok_or_else(auth_required)
    }

    fn require_local(&self) -> AppResult<()> {
        if self.local_socket.is_some()
            || self
                .session
                .as_ref()
                .is_some_and(|session| session.context.is_local_bootstrap)
        {
            return Ok(());
        }
        Err(local_only())
    }

    pub(crate) fn error(&self, error: AppError) -> Response {
        error_response(self.request_id, error)
    }
}

async fn barrier(State(state): State<WebState>, mut req: Request, next: Next) -> Response {
    let request_id = Uuid::new_v4();
    let mut response = match authorize(&state.auth, &req, request_id) {
        Ok(context) => {
            req.extensions_mut().insert(context);
            next.run(req).await
        }
        Err(error) => error_response(request_id, error),
    };
    let headers = response.headers_mut();
    headers.insert(
        "x-request-id",
        request_id.to_string().parse().expect("UUID header"),
    );
    headers.insert("content-security-policy", state.auth.endpoint().csp.clone());
    headers.insert("referrer-policy", HeaderValue::from_static("no-referrer"));
    headers.insert(
        "x-content-type-options",
        HeaderValue::from_static("nosniff"),
    );
    headers
        .entry(header::CACHE_CONTROL)
        .or_insert(HeaderValue::from_static("no-store"));
    response
}

fn authorize(auth: &Auth, req: &Request, request_id: Uuid) -> AppResult<RequestContext> {
    if let Some(session) = req.extensions().get::<LocalSocketSession>() {
        return Ok(RequestContext {
            request_id,
            session: None,
            peer: Ipv4Addr::LOCALHOST.into(),
            local_socket: Some(session.0),
        });
    }
    let endpoint = auth.endpoint();
    let headers = req.headers();
    let peer = req
        .extensions()
        .get::<ConnectInfo<SocketAddr>>()
        .map(|peer| peer.0.ip());
    let host_ok = unique(headers, header::HOST.as_str())
        .ok()
        .flatten()
        .is_some_and(|host| endpoint.matches_authority(host));
    let target_ok = req
        .uri()
        .scheme_str()
        .is_none_or(|scheme| scheme == endpoint.scheme())
        && req
            .uri()
            .authority()
            .is_none_or(|authority| endpoint.matches_authority(authority.as_str()));
    if !host_ok || !target_ok {
        return Err(AppError::new("BAD_HOST", "请求主机与面板入口不匹配"));
    }
    let peer = peer
        .ok_or_else(|| AppError::new("BAD_ORIGIN", "无法验证连接来源"))?
        .to_canonical();
    if endpoint.mode() == SessionMode::Local && !peer.is_loopback() {
        return Err(AppError::new("BAD_ORIGIN", "本机面板只接受回环连接"));
    }
    let read = matches!(*req.method(), Method::GET | Method::HEAD | Method::OPTIONS);
    let path = req.uri().path();
    let origin_ok = match unique(headers, header::ORIGIN.as_str()) {
        Ok(Some(origin)) => origin == endpoint.origin(),
        Ok(None) => read && path != "/ws",
        Err(()) => false,
    };
    let same_site = !headers
        .get_all("sec-fetch-site")
        .iter()
        .any(|value| value.as_bytes().eq_ignore_ascii_case(b"cross-site"));
    if !origin_ok || !same_site {
        return Err(AppError::new("BAD_ORIGIN", "请求来源与面板入口不匹配"));
    }
    if !read && unique(headers, "x-ttw-request") != Ok(Some("1")) {
        return Err(csrf_error());
    }
    let credential_entry = req.method() == Method::POST
        && matches!(
            path,
            "/api/auth/bootstrap" | "/api/auth/setup" | "/api/auth/login"
        );
    let public_read = read
        && (matches!(path, "/" | "/api/auth/session" | "/favicon.svg")
            || ["/assets/", "/css/", "/js/"]
                .iter()
                .any(|prefix| path.starts_with(prefix)));
    let session = session_cookie(headers, auth.cookie_name()).and_then(|token| auth.lookup(token));
    if !public_read && !credential_entry {
        let current = session.as_ref().ok_or_else(auth_required)?;
        if !read
            && !unique(headers, "x-ttw-csrf")
                .ok()
                .flatten()
                .is_some_and(|csrf| bool::from(csrf.as_bytes().ct_eq(current.csrf.as_bytes())))
        {
            return Err(csrf_error());
        }
        auth.deadline(current, true).ok_or_else(auth_required)?;
    }

    Ok(RequestContext {
        request_id,
        session,
        peer,
        local_socket: None,
    })
}

fn unique<'a>(headers: &'a HeaderMap, name: &str) -> Result<Option<&'a str>, ()> {
    let values = headers.get_all(name);
    let mut values = values.iter();
    let value = values
        .next()
        .map(|header| header.to_str().map_err(|_| ()))
        .transpose()?;
    if values.next().is_some() {
        return Err(());
    }
    Ok(value)
}

fn session_cookie<'a>(headers: &'a HeaderMap, name: &str) -> Option<&'a str> {
    let mut token = None;
    for header in headers.get_all(header::COOKIE) {
        for cookie in header.to_str().ok()?.split(';') {
            if let Some((key, value)) = cookie.trim().split_once('=')
                && key == name
                && token.replace(value).is_some()
            {
                return None;
            }
        }
    }
    token
}

pub(crate) fn auth_required() -> AppError {
    AppError::new("AUTH_REQUIRED", "请先登录面板")
}
fn csrf_error() -> AppError {
    AppError::new("CSRF", "请求缺少有效的防跨站校验头")
}
pub(crate) fn bad_request() -> AppError {
    AppError::new("BAD_REQUEST", "请求参数或 JSON 格式无效")
}

pub(crate) fn check_seq(seq: Seq, field: &'static str) -> AppResult<()> {
    if seq > 9_007_199_254_740_991 {
        return Err(bad_request().with_field(field));
    }
    Ok(())
}
fn missing_resource() -> AppError {
    AppError::new("NOT_FOUND", "找不到请求的资源")
}
fn unsupported_type() -> AppError {
    AppError::new("UNSUPPORTED_MEDIA_TYPE", "请求的内容类型不受支持")
}

fn error_response(request_id: Uuid, error: AppError) -> Response {
    let status = StatusCode::from_u16(error.http_status()).expect("valid status");
    let retry = error.details.retry_after_s;
    let mut response = json_response(status, error.into_response(request_id));
    if let Some(retry) = retry {
        response.headers_mut().insert(
            header::RETRY_AFTER,
            retry.to_string().parse().expect("retry seconds"),
        );
    }
    response
}

fn json_response(status: StatusCode, value: impl Serialize) -> Response {
    let mut response = (status, Json(value)).into_response();
    response.headers_mut().insert(
        header::CONTENT_TYPE,
        HeaderValue::from_static("application/json; charset=utf-8"),
    );
    response
}

fn finish(
    context: &RequestContext,
    status: StatusCode,
    result: AppResult<impl Serialize>,
) -> Response {
    match result {
        Ok(value) => json_response(status, value),
        Err(error) => context.error(error),
    }
}

fn path<T: DeserializeOwned>(value: Result<Path<T>, PathRejection>) -> AppResult<T> {
    value.map(|Path(value)| value).map_err(|_| bad_request())
}

pub(crate) fn query<T: DeserializeOwned>(uri: &axum::http::Uri) -> AppResult<T> {
    Query::try_from_uri(uri)
        .map(|Query(value)| value)
        .map_err(|_| bad_request())
}

async fn json<T: DeserializeOwned>(req: Request) -> AppResult<T> {
    require_type(req.headers(), "application/json")?;
    let bytes = Bytes::from_request(req, &()).await.map_err(|error| {
        if error.status() == StatusCode::PAYLOAD_TOO_LARGE {
            AppError::new("IMPORT_LIMIT", "JSON 请求正文超出大小限制")
        } else {
            bad_request()
        }
    })?;
    if bytes.iter().find(|byte| !byte.is_ascii_whitespace()) != Some(&b'{') {
        return Err(bad_request());
    }
    serde_json::from_slice(&bytes).map_err(|_| bad_request())
}

fn require_type(headers: &HeaderMap, expected: &str) -> AppResult<()> {
    let media_type = unique(headers, header::CONTENT_TYPE.as_str())
        .ok()
        .flatten()
        .and_then(|value| value.split(';').next());
    if !media_type.is_some_and(|value| value.trim().eq_ignore_ascii_case(expected)) {
        return Err(unsupported_type());
    }
    Ok(())
}

async fn not_found(Extension(context): Extension<RequestContext>) -> Response {
    context.error(missing_resource())
}

async fn method_not_allowed(Extension(context): Extension<RequestContext>) -> Response {
    context.error(AppError::new(
        "METHOD_NOT_ALLOWED",
        "此路径不支持该请求方法",
    ))
}

async fn index(Extension(context): Extension<RequestContext>) -> Response {
    assets::index().unwrap_or_else(|| context.error(missing_resource()))
}

async fn static_file(
    Extension(context): Extension<RequestContext>,
    uri: Uri,
    file: Result<Path<String>, PathRejection>,
) -> Response {
    match path(file) {
        Ok(file) => {
            let file = match uri.path().split('/').nth(1) {
                Some("css") => format!("css/{file}"),
                Some("js") => format!("js/{file}"),
                _ => file,
            };
            assets::static_file(&file).unwrap_or_else(|| context.error(missing_resource()))
        }
        Err(error) => context.error(error),
    }
}

async fn favicon(Extension(context): Extension<RequestContext>) -> Response {
    assets::static_file("favicon.svg").unwrap_or_else(|| context.error(missing_resource()))
}

async fn session_gate(
    State(state): State<WebState>,
    Extension(context): Extension<RequestContext>,
) -> Response {
    if context.local_socket.is_some() {
        return json_response(
            StatusCode::OK,
            SessionGate {
                mode: SessionMode::Local,
                auth: AuthState::Authenticated,
                csrf: None,
            },
        );
    }
    json_response(StatusCode::OK, state.auth.gate(context.session.as_ref()))
}

fn with_cookie(gate: SessionGate, cookie: HeaderValue) -> Response {
    let mut response = json_response(StatusCode::OK, gate);
    response.headers_mut().insert(header::SET_COOKIE, cookie);
    response
}

async fn bootstrap(
    State(state): State<WebState>,
    Extension(context): Extension<RequestContext>,
    req: Request,
) -> Response {
    match async {
        let body: TokenRequest = json(req).await?;
        state.auth.bootstrap(context.peer, &body.token)
    }
    .await
    {
        Ok((gate, cookie)) => with_cookie(gate, cookie),
        Err(error) => context.error(error),
    }
}

async fn auth_setup(
    State(state): State<WebState>,
    Extension(context): Extension<RequestContext>,
    req: Request,
) -> Response {
    match async {
        let body: AuthSetupRequest = json(req).await?;
        state
            .auth
            .setup(context.peer, body.code, body.password)
            .await
    }
    .await
    {
        Ok((gate, cookie)) => with_cookie(gate, cookie),
        Err(error) => context.error(error),
    }
}

async fn login(
    State(state): State<WebState>,
    Extension(context): Extension<RequestContext>,
    req: Request,
) -> Response {
    match async {
        let body: LoginRequest = json(req).await?;
        state.auth.login(context.peer, body.password).await
    }
    .await
    {
        Ok((gate, cookie)) => with_cookie(gate, cookie),
        Err(error) => context.error(error),
    }
}

async fn logout(
    State(state): State<WebState>,
    Extension(context): Extension<RequestContext>,
    req: Request,
) -> Response {
    if let Err(error) = json::<EmptyRequest>(req).await {
        return context.error(error);
    }
    let Some(session) = &context.session else {
        return context.error(auth_required());
    };
    (
        StatusCode::NO_CONTENT,
        [(header::SET_COOKIE, state.auth.logout(session))],
    )
        .into_response()
}

// The extractor and wire DTO remain visible at each route declaration. The
// backend owns operation scheduling, revision checks and resource ownership.
macro_rules! endpoint {
    ($name:ident $status:ident ($state:ident, $context:ident $(, $arg:ident: $ty:ty)*) $body:block) => {
        async fn $name(State($state): State<WebState>, Extension($context): Extension<RequestContext>, $($arg: $ty),*) -> Response {
            let result = (async $body).await;
            finish(&$context, StatusCode::$status, result)
        }
    };
}

endpoint!(status OK (state, context) { state.backend.status().await });
endpoint!(get_config OK (state, context) { state.backend.get_config().await });
endpoint!(get_java OK (state, context) {
    context.require_local()?;
    state.backend.get_java().await
});
endpoint!(redetect_java OK (state, context, req: Request) {
    context.require_local()?;
    let _: EmptyRequest = json(req).await?;
    state.backend.redetect_java().await
});
endpoint!(patch_config OK (state, context, req: Request) {
    let body: ConfigRequest = json(req).await?;
    check_seq(body.revision, "revision")?;
    body.settings.game.validate()?;
    state.backend.patch_config(body.revision, body.settings).await
});
endpoint!(pick_import ACCEPTED (state, context, req: Request) {
    context.require_local()?;
    if !cfg!(windows) { return Err(local_only()); }
    let body: PickRequest = json(req).await?;
    state.backend.pick_import(context.session_id()?, body.mode, body.kind).await
});
endpoint!(create_plan ACCEPTED (state, context, req: Request) {
    let mut req = req;
    DefaultBodyLimit::max(PLAN_LIMIT).apply(&mut req);
    let body: PlanRequest = json(req).await?;
    match &body.source {
        ImportSource::LocalPath { .. } => context.require_local()?,
        ImportSource::BrowserTree { files } if files.len() > MAX_PLAN_FILES => {
            return Err(AppError::new("IMPORT_LIMIT", "文件清单超出允许的条目数"));
        }
        _ => {}
    }
    state.backend.create_import_plan(context.session_id()?, body).await
});
endpoint!(get_plan OK (state, context, id: Result<Path<Uuid>, PathRejection>) {
    state.backend.get_import_plan(context.session_id()?, path(id)?).await
});
endpoint!(claim_plan OK (state, context, id: Result<Path<Uuid>, PathRejection>, req: Request) {
    let body: TokenRequest = json(req).await?;
    state.backend.claim_import_plan(context.session_id()?, path(id)?, body.token).await
});
endpoint!(patch_plan ACCEPTED (state, context, id: Result<Path<Uuid>, PathRejection>, req: Request) {
    let body: PlanPatchRequest = json(req).await?;
    check_seq(body.version, "version")?;
    state.backend.patch_import_plan(context.session_id()?, path(id)?, body).await
});
endpoint!(inspect_plan ACCEPTED (state, context, id: Result<Path<Uuid>, PathRejection>, req: Request) {
    let body: VersionRequest = json(req).await?;
    check_seq(body.version, "version")?;
    state.backend.inspect_import_plan(context.session_id()?, path(id)?, body.version).await
});

async fn delete_plan(
    State(state): State<WebState>,
    Extension(context): Extension<RequestContext>,
    id: Result<Path<Uuid>, PathRejection>,
    req: Request,
) -> Response {
    match async {
        to_bytes(req.into_body(), 0)
            .await
            .map_err(|_| bad_request())?;
        state
            .backend
            .delete_import_plan(context.session_id()?, path(id)?)
            .await
    }
    .await
    {
        Ok(()) => StatusCode::NO_CONTENT.into_response(),
        Err(error) => context.error(error),
    }
}

async fn put_file(
    State(state): State<WebState>,
    Extension(context): Extension<RequestContext>,
    ids: Result<Path<(Uuid, String)>, PathRejection>,
    req: Request,
) -> Response {
    match async {
        require_type(req.headers(), "application/octet-stream")?;
        let len = unique(req.headers(), header::CONTENT_LENGTH.as_str())
            .map_err(|_| bad_request())?
            .map(|value| {
                if value.is_empty() || !value.bytes().all(|byte| byte.is_ascii_digit()) {
                    return Err(bad_request());
                }
                value.parse::<u64>().map_err(|_| bad_request())
            })
            .transpose()?;
        let (id, file_id) = path(ids)?;
        state
            .backend
            .put_import_file(
                context.session_id()?,
                id,
                file_id,
                len,
                upload(req.into_body(), len),
            )
            .await
    }
    .await
    {
        Ok(receipt) => json_response(
            if receipt.already_received {
                StatusCode::OK
            } else {
                StatusCode::CREATED
            },
            receipt.file,
        ),
        Err(error) => context.error(error),
    }
}

fn upload(body: Body, declared: Option<u64>) -> UploadStream {
    Box::pin(stream::unfold(
        Some((body.into_data_stream(), 0u64)),
        move |state| async move {
            let (mut stream, seen) = state?;
            let next = tokio::time::timeout(Duration::from_secs(60), stream.next()).await;
            match next {
                Ok(Some(Ok(chunk))) => {
                    let total = seen.saturating_add(chunk.len() as u64);
                    if declared.is_some_and(|len| total > len) {
                        return Some((Err(bad_request().with_field("content-length")), None));
                    }
                    Some((Ok(chunk), Some((stream, total))))
                }
                Ok(None) if declared.is_none_or(|len| len == seen) => None,
                Ok(_) => Some((Err(bad_request().with_field("content-length")), None)),
                Err(_) => Some((Err(AppError::new("BAD_REQUEST", "上传连接空闲超时")), None)),
            }
        },
    ))
}

endpoint!(get_setup OK (state, context) { state.backend.get_setup(context.session_id()?).await });
endpoint!(setup_runtime ACCEPTED (state, context, req: Request) {
    let body: SetupRuntimeRequest = json(req).await?;
    check_seq(body.version, "version")?;
    state.backend.setup_runtime(context.session_id()?, body).await
});
endpoint!(commit_setup ACCEPTED (state, context, req: Request) {
    let body: SetupRequest = json(req).await?;
    check_seq(body.version, "version")?;
    body.settings.game.validate()?;
    state.backend.commit_setup(context.session_id()?, body).await
});
endpoint!(commit_update ACCEPTED (state, context, req: Request) {
    let body: PlanVersionRequest = json(req).await?;
    check_seq(body.version, "version")?;
    state.backend.commit_update(context.session_id()?, body).await
});

macro_rules! empty_action {
    ($name:ident) => {
        endpoint!($name ACCEPTED (state, context, req: Request) {
            json::<EmptyRequest>(req).await?;
            state.backend.$name().await
        });
    };
}

empty_action!(start_server);
empty_action!(stop_server);
empty_action!(restart_server);
empty_action!(create_diagnostics);

endpoint!(prepare_force_stop OK (state, context, req: Request) {
    let body: RunRequest = json(req).await?;
    state.backend.prepare_force_stop(context.session_id()?, body.run_id).await
});
endpoint!(confirm_force_stop ACCEPTED (state, context, req: Request) {
    let body: ForceStopRequest = json(req).await?;
    state.backend.confirm_force_stop(context.session_id()?, body.run_id, body.confirm_token).await
});
endpoint!(resume_saves ACCEPTED (state, context, req: Request) {
    let body: RunRequest = json(req).await?;
    state.backend.resume_saves(body.run_id).await
});
endpoint!(submit_command ACCEPTED (state, context, req: Request) {
    let body: CommandRequest = json(req).await?;
    state.backend.submit_command(body.command).await
});
endpoint!(query_console OK (state, context, uri: Uri) {
    let query: ConsoleQuery = query(&uri)?;
    if let Some(before) = query.before {
        check_seq(before, "before")?;
    }
    if query.limit.is_some_and(|limit| !(1..=500).contains(&limit)) {
        return Err(bad_request().with_field("limit"));
    }
    if query.q.as_ref().is_some_and(|value| value.chars().count() > 128) {
        return Err(bad_request().with_field("q"));
    }
    state.backend.query_console(query).await
});
endpoint!(get_operation OK (state, context, id: Result<Path<Uuid>, PathRejection>) {
    state.backend.get_operation(path(id)?).await
});
endpoint!(list_backups OK (state, context, uri: Uri) {
    let query: BackupsQuery = query(&uri)?;
    state.backend.list_backups(query.kind).await
});
endpoint!(create_backup ACCEPTED (state, context, req: Request) {
    let body: BackupRequest = json(req).await?;
    if body.label.as_ref().is_some_and(|label| label.chars().count() > 64) {
        return Err(bad_request().with_field("label"));
    }
    state.backend.create_backup(body).await
});
endpoint!(restore_backup ACCEPTED (state, context, id: Result<Path<Uuid>, PathRejection>, req: Request) {
    json::<RestoreRequest>(req).await?;
    state.backend.restore_backup(path(id)?).await
});

async fn diagnostic_file(
    State(state): State<WebState>,
    Extension(context): Extension<RequestContext>,
    id: Result<Path<Uuid>, PathRejection>,
) -> Response {
    let result: AppResult<_> = async {
        let id = path(id)?;
        let file = state
            .backend
            .open_diagnostics_file(context.session_id()?, id)
            .await?;
        let body = Body::from_stream(stream::try_unfold(file, |mut file| async {
            let mut chunk = vec![0u8; 64 * 1024];
            let size = file.read(&mut chunk).await?;
            if size == 0 {
                return Ok::<_, std::io::Error>(None);
            }
            chunk.truncate(size);
            Ok(Some((chunk, file)))
        }));
        let disposition = format!("attachment; filename=\"ttw-diagnostics-{id}.zip\"");
        Ok((
            [
                (header::CONTENT_TYPE, "application/zip".to_owned()),
                (header::CONTENT_DISPOSITION, disposition),
            ],
            body,
        )
            .into_response())
    }
    .await;
    result.unwrap_or_else(|error| context.error(error))
}
