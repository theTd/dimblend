use std::{sync::Arc, time::Duration};

use axum::body::Bytes;
use serde_json::{Value, json};
use tokio::{sync::watch, time::timeout};
use traintripworld_server_launcher::{
    app::{AppOptions, AppState},
    core::{DataPaths, LogSource, LogStream, WsEvent, config::WebConfig},
    web::{
        Auth, SessionId, WebEndpoint, WebState,
        socket_transport::{RpcRequest, SocketClient, SocketTransport},
    },
};
use uuid::Uuid;

struct Harness {
    app: Arc<AppState>,
    client: SocketClient,
    quit: watch::Sender<bool>,
    server: tokio::task::JoinHandle<std::io::Result<()>>,
    paths: DataPaths,
    _temp: tempfile::TempDir,
}

impl Harness {
    fn start() -> Self {
        let temp = tempfile::tempdir().unwrap();
        let paths = DataPaths::new(temp.path().join("launcher")).unwrap();
        let app = AppState::open(paths.clone(), AppOptions::default()).unwrap();
        let auth = Auth::new(
            WebEndpoint::from_config(&WebConfig::default(), None).unwrap(),
            None,
            app.password_store(),
        );
        let listener = SocketTransport::bind(&paths, app.data_lock()).unwrap();
        let (quit, shutdown) = watch::channel(false);
        let state = WebState::new(auth, app.clone(), shutdown);
        let server = tokio::spawn(listener.serve(state, SessionId(Uuid::new_v4())));
        let client = SocketClient::for_paths(&paths).unwrap();
        Self {
            app,
            client,
            quit,
            server,
            paths,
            _temp: temp,
        }
    }

    async fn request(
        &self,
        method: &str,
        path: &str,
        content_type: &str,
        body: Bytes,
    ) -> (u16, Value) {
        let (head, body) = timeout(
            Duration::from_secs(5),
            self.client.request(
                RpcRequest {
                    method: method.into(),
                    path: path.into(),
                    headers: vec![("content-type".into(), content_type.into())],
                },
                body,
            ),
        )
        .await
        .unwrap()
        .unwrap();
        assert!(head.headers.iter().any(|(name, _)| name == "x-request-id"));
        (head.status, serde_json::from_slice(&body).unwrap())
    }

    async fn stop(self) {
        self.quit.send(true).unwrap();
        timeout(Duration::from_secs(5), self.server)
            .await
            .unwrap()
            .unwrap()
            .unwrap();
        #[cfg(unix)]
        assert!(!self.paths.runtime.join("rpc.sock").exists());
        #[cfg(windows)]
        assert!(self.client.subscribe(None).await.is_err());
    }
}

#[tokio::test]
async fn owner_socket_dispatches_axum_routes_and_streams_binary_put() {
    let h = Harness::start();
    #[cfg(unix)]
    {
        use std::os::unix::fs::MetadataExt;
        let metadata = std::fs::symlink_metadata(h.paths.runtime.join("rpc.sock")).unwrap();
        assert_eq!(metadata.mode() & 0o777, 0o600);
    }
    #[cfg(windows)]
    assert!(h.paths.root.is_dir());

    for (path, expected) in [
        ("/api/setup", json!({"step": "eula"})),
        ("/api/status", json!({"phase": "unconfigured"})),
        (
            "/api/auth/session",
            json!({"auth": "authenticated", "mode": "local", "csrf": null}),
        ),
    ] {
        let (status, data) = h
            .request("GET", path, "application/json", Bytes::new())
            .await;
        assert_eq!(status, 200);
        for (key, value) in expected.as_object().unwrap() {
            assert_eq!(data[key], *value);
        }
    }

    let (status, error) = h
        .request(
            "POST",
            "/api/setup",
            "application/json",
            Bytes::from_static(b"{}"),
        )
        .await;
    assert_eq!(status, 400);
    assert_eq!(error["error"]["code"], "BAD_REQUEST");

    let bytes = Bytes::from((0..=255).cycle().take(150_000).collect::<Vec<u8>>());
    let input = json!({ "mode": "setup", "source": {
        "kind": "upload_zip", "name": "sample.zip", "size_bytes": bytes.len()
    }});
    let (status, data) = h
        .request(
            "POST",
            "/api/import/plan",
            "application/json",
            Bytes::from(serde_json::to_vec(&input).unwrap()),
        )
        .await;
    assert_eq!(status, 202, "{data}");
    let plan = format!(
        "/api/import/plans/{}",
        data["result"]["plan_id"].as_str().unwrap()
    );
    let (status, data) = h
        .request("GET", &plan, "application/json", Bytes::new())
        .await;
    assert_eq!(status, 200, "{data}");
    let file_id = data["required"][0]["id"].as_str().unwrap();
    let (status, data) = h
        .request(
            "PUT",
            &format!("{plan}/files/{file_id}"),
            "application/octet-stream",
            bytes,
        )
        .await;
    assert_eq!(status, 201, "{data}");
    h.stop().await;
}

#[tokio::test]
async fn owner_socket_streams_hello_replay_live_and_closes_on_shutdown() {
    let h = Harness::start();
    let publish = |text: &[u8]| {
        h.app
            .events()
            .push_line(LogSource::Launcher, LogStream::System, None, None, text)
    };
    let before = publish(b"before subscription");
    let replay = publish(b"replay");
    let mut stream = h.client.subscribe(Some(before)).await.unwrap();
    let greeting = timeout(Duration::from_secs(5), stream.next_event())
        .await
        .unwrap()
        .unwrap();
    assert!(
        matches!(greeting, WsEvent::Hello { protocol: 1, latest_seq, .. } if latest_seq >= replay)
    );
    let frame = timeout(Duration::from_secs(5), stream.next_event())
        .await
        .unwrap()
        .unwrap();
    assert!(matches!(frame, WsEvent::Console { seq, .. } if seq == replay));
    let live = publish(b"live");
    let frame = timeout(Duration::from_secs(5), stream.next_event())
        .await
        .unwrap()
        .unwrap();
    assert!(matches!(frame, WsEvent::Console { seq, .. } if seq == live));
    h.stop().await;
    assert!(
        timeout(Duration::from_secs(5), stream.next_event())
            .await
            .unwrap()
            .is_err()
    );
}
