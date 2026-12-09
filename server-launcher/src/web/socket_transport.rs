use std::{io, time::Duration};

use axum::{
    Router,
    body::{Body, Bytes},
    http::{Request, Uri, header},
};
use futures_util::{StreamExt, stream};
use serde::{Deserialize, Serialize, de::DeserializeOwned};
use tokio::{
    io::{self as aio, AsyncRead, AsyncReadExt, AsyncWrite, AsyncWriteExt},
    sync::broadcast,
    task::JoinSet,
    time::timeout,
};
use tower::ServiceExt;

use super::{
    SessionId, WebBackend, WebState, http::LocalSocketSession, router, ws::wait_for_shutdown,
};
use crate::core::{DataDirLock, DataPaths, Seq, WsEvent};

#[cfg(unix)]
use super::headless::unix_ipc::{
    PrivateUnixListener as Listener, connect_private_socket as connect,
};
#[cfg(windows)]
// RPC and single-instance IPC share the disconnect-safe acceptor.
use super::tray_win::{PrivatePipeListener as Listener, connect_private_pipe as connect};
#[cfg(windows)]
type Address = String;
#[cfg(unix)]
type Address = std::path::PathBuf;

const MAX_METADATA: usize = 1024 * 1024;
const MAX_BUFFERED_RESPONSE: usize = 32 * 1024 * 1024;
const CHUNK_SIZE: usize = 64 * 1024;
const FRAME_TIMEOUT: Duration = Duration::from_secs(15);
const MAX_CONNECTIONS: usize = 64;

#[derive(Debug, Serialize, Deserialize)]
pub struct RpcRequest {
    pub method: String,
    pub path: String,
    pub headers: Vec<(String, String)>,
}

#[derive(Debug, Serialize, Deserialize)]
pub struct RpcResponse {
    pub status: u16,
    pub headers: Vec<(String, String)>,
}

#[derive(Serialize, Deserialize)]
#[serde(tag = "type", rename_all = "snake_case")]
enum Message {
    Request { request: RpcRequest, body_len: u64 },
    Subscribe { after_seq: Option<Seq> },
}

/// One request or subscription per connection. JSON metadata uses a big-endian
/// u32 length. Requests then carry body_len raw bytes. Responses carry raw
/// chunks prefixed by u32 lengths and end with a zero-length chunk.
pub struct SocketTransport(Listener);

impl SocketTransport {
    pub fn bind(paths: &DataPaths, _lock: &DataDirLock) -> io::Result<Self> {
        Ok(Self(Listener::bind(address(paths)?)?))
    }

    pub async fn serve(self, state: WebState, session: SessionId) -> io::Result<()> {
        #[cfg(windows)]
        let mut listener = self.0;
        #[cfg(unix)]
        let listener = self.0;

        let mut shutdown = state.shutdown.clone();
        let backend = state.backend.clone();
        let routes = router(state);
        let mut connections = JoinSet::new();
        loop {
            tokio::select! {
                biased;
                _ = wait_for_shutdown(&mut shutdown) => break,
                Some(_) = connections.join_next(), if !connections.is_empty() => {},
                incoming = listener.accept(), if connections.len() < MAX_CONNECTIONS => {
                    let stream = incoming?;
                    let routes = routes.clone();
                    let backend = backend.clone();
                    connections.spawn(async move {
                        if let Err(error) = serve_connection(stream, routes, backend.as_ref(), session).await {
                            tracing::debug!(%error, "本机 RPC 连接结束");
                        }
                    });
                }
            }
        }
        connections.shutdown().await;
        Ok(())
    }
}

#[derive(Clone)]
pub struct SocketClient(Address);

impl SocketClient {
    pub fn for_paths(paths: &DataPaths) -> io::Result<Self> {
        Ok(Self(address(paths)?))
    }

    pub async fn request(
        &self,
        request: RpcRequest,
        body: Bytes,
    ) -> io::Result<(RpcResponse, Vec<u8>)> {
        let mut output = Vec::new();
        let len = body.len() as u64;
        let response = self
            .request_stream(request, &body[..], len, &mut output, MAX_BUFFERED_RESPONSE)
            .await?;
        Ok((response, output))
    }

    /// Stream large uploads and downloads without making a second copy in memory.
    pub async fn request_stream(
        &self,
        request: RpcRequest,
        input: impl AsyncRead + Unpin,
        body_len: u64,
        mut output: impl AsyncWrite + Unpin,
        response_limit: usize,
    ) -> io::Result<RpcResponse> {
        let (mut read, mut write) = aio::split(connect(&self.0).await?);
        write_json(&mut write, &Message::Request { request, body_len }).await?;

        let send = async {
            let sent = aio::copy(&mut input.take(body_len), &mut write).await?;
            if sent != body_len {
                return Err(io::ErrorKind::UnexpectedEof.into());
            }
            Ok::<_, io::Error>(())
        };
        let receive = async {
            let response = read_json(&mut read).await?;
            let mut received = 0usize;
            let mut chunk = vec![0; CHUNK_SIZE];
            loop {
                let len = read.read_u32().await? as usize;
                if len == 0 {
                    return Ok(response);
                }
                if len > CHUNK_SIZE || len > response_limit.saturating_sub(received) {
                    return Err(invalid("RPC response exceeds its limit"));
                }
                read.read_exact(&mut chunk[..len]).await?;
                output.write_all(&chunk[..len]).await?;
                received += len;
            }
        };
        tokio::pin!(send, receive);
        // Validation may reject a request without consuming its body.
        tokio::select! {
            biased;
            result = &mut receive => result,
            result = &mut send => {
                result?;
                receive.await
            }
        }
    }

    pub async fn subscribe(&self, after_seq: Option<Seq>) -> io::Result<EventStream> {
        let mut stream = connect(&self.0).await?;
        write_json(&mut stream, &Message::Subscribe { after_seq }).await?;
        Ok(EventStream(Box::new(stream)))
    }
}

pub struct EventStream(Box<dyn AsyncRead + Unpin + Send>);

impl EventStream {
    pub async fn next_event(&mut self) -> io::Result<WsEvent> {
        read_json(&mut self.0).await
    }
}

#[cfg(windows)]
fn address(paths: &DataPaths) -> io::Result<Address> {
    super::tray_win::pipe_name(paths, true)
}

#[cfg(unix)]
fn address(paths: &DataPaths) -> io::Result<Address> {
    Ok(paths.runtime.join("rpc.sock"))
}

async fn serve_connection(
    stream: impl AsyncRead + AsyncWrite + Unpin + Send + 'static,
    routes: Router,
    backend: &dyn WebBackend,
    session: SessionId,
) -> io::Result<()> {
    let (mut read, mut write) = aio::split(stream);
    match timeout(FRAME_TIMEOUT, read_json(&mut read)).await?? {
        Message::Request { request, body_len } => {
            let uri: Uri = request.path.parse().map_err(io::Error::other)?;
            if uri.scheme().is_some()
                || uri.authority().is_some()
                || !uri.path().starts_with("/api/")
            {
                return Err(invalid("RPC target must be an origin-relative API path"));
            }
            let mut req = Request::builder().method(request.method.as_str()).uri(uri);
            for (name, value) in request.headers {
                if !name.eq_ignore_ascii_case(header::CONTENT_LENGTH.as_str()) {
                    req = req.header(name, value);
                }
            }
            let incoming =
                stream::try_unfold((read, body_len), |(mut read, remaining)| async move {
                    if remaining == 0 {
                        return Ok(None);
                    }
                    let mut chunk = vec![0; remaining.min(CHUNK_SIZE as u64) as usize];
                    timeout(FRAME_TIMEOUT, read.read_exact(&mut chunk)).await??;
                    let left = remaining - chunk.len() as u64;
                    Ok::<_, io::Error>(Some((Bytes::from(chunk), (read, left))))
                });
            let req = req
                .header(header::CONTENT_LENGTH, body_len)
                .extension(LocalSocketSession(session))
                .body(Body::from_stream(incoming))
                .map_err(io::Error::other)?;
            let response = routes.oneshot(req).await.expect("router is infallible");
            let (head, body) = response.into_parts();
            let head = RpcResponse {
                status: head.status.as_u16(),
                headers: head
                    .headers
                    .iter()
                    .map(|(name, value)| {
                        (
                            name.to_string(),
                            String::from_utf8_lossy(value.as_bytes()).into_owned(),
                        )
                    })
                    .collect(),
            };
            write_json(&mut write, &head).await?;
            let mut body = body.into_data_stream();
            while let Some(chunk) = body.next().await {
                for chunk in chunk.map_err(io::Error::other)?.chunks(CHUNK_SIZE) {
                    write.write_u32(chunk.len() as u32).await?;
                    write.write_all(chunk).await?;
                }
            }
            write.write_u32(0).await?;
            write.flush().await
        }
        Message::Subscribe { after_seq } => {
            let subscription = backend
                .subscribe_ws(after_seq)
                .await
                .map_err(io::Error::other)?;
            let hello = subscription.hello;
            let mut replay = subscription.replay.into_iter();
            let mut live = subscription.live;
            let transmit = async {
                write_json(
                    &mut write,
                    &WsEvent::Hello {
                        protocol: 1,
                        epoch: hello.epoch,
                        latest_seq: hello.latest_seq,
                        oldest_seq: hello.oldest_seq,
                        state: hello.state,
                    },
                )
                .await?;
                loop {
                    let event = match replay.next() {
                        Some(event) => event,
                        None => match live.recv().await {
                            Ok(event) => event,
                            Err(broadcast::error::RecvError::Lagged(_)) => {
                                return Err(invalid("event stream fell behind"));
                            }
                            Err(broadcast::error::RecvError::Closed) => return Ok(()),
                        },
                    };
                    write_json(&mut write, event.as_ref()).await?;
                }
            };
            tokio::select! {
                _ = read.read_u8() => Ok(()),
                result = transmit => result,
            }
        }
    }
}

async fn read_json<T: DeserializeOwned>(read: &mut (impl AsyncRead + Unpin)) -> io::Result<T> {
    let len = read.read_u32().await? as usize;
    if len == 0 || len > MAX_METADATA {
        return Err(invalid("invalid RPC frame length"));
    }
    let mut payload = vec![0; len];
    read.read_exact(&mut payload).await?;
    serde_json::from_slice(&payload).map_err(io::Error::other)
}

async fn write_json(
    write: &mut (impl AsyncWrite + Unpin),
    value: &impl Serialize,
) -> io::Result<()> {
    let payload = serde_json::to_vec(value).map_err(io::Error::other)?;
    if payload.len() > MAX_METADATA {
        return Err(invalid("RPC frame exceeds its limit"));
    }
    write.write_u32(payload.len() as u32).await?;
    write.write_all(&payload).await?;
    write.flush().await
}

fn invalid(message: &'static str) -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, message)
}
