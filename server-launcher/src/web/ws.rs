use std::{sync::Arc, time::Duration};

use axum::{
    Extension,
    extract::{
        State, WebSocketUpgrade,
        ws::{CloseFrame, Message, WebSocket, rejection::WebSocketUpgradeRejection},
    },
    http::Uri,
    response::{IntoResponse, Response},
};
use tokio::{
    sync::{broadcast, mpsc, oneshot, watch},
    time::{self, Instant, MissedTickBehavior},
};

use crate::core::{WsEvent, WsQuery};

use super::{
    auth::Authorized,
    backend::WsSubscription,
    http::{RequestContext, WebState, auth_required, bad_request, check_seq, query},
};

pub const OUTBOUND_CAPACITY: usize = 256;
const PING_INTERVAL: Duration = Duration::from_secs(30);
const PONG_TIMEOUT: Duration = Duration::from_secs(60);
const WRITE_TIMEOUT: Duration = Duration::from_secs(10);
const GONE: u16 = 1001;
const POLICY: u16 = 1008;
const TRY_AGAIN: u16 = 1013;

pub(crate) async fn upgrade(
    State(state): State<WebState>,
    Extension(context): Extension<RequestContext>,
    upgrade: Result<WebSocketUpgrade, WebSocketUpgradeRejection>,
    uri: Uri,
) -> Response {
    let result = async {
        let session = context.session.clone().ok_or_else(auth_required)?;
        let upgrade = upgrade.map_err(|_| bad_request())?.protocols(["ttw.v1"]);
        if upgrade.selected_protocol().is_none() {
            return Err(bad_request().with_field("sec-websocket-protocol"));
        }
        let query: WsQuery = query(&uri)?;
        if let Some(after) = query.after {
            check_seq(after, "after")?;
        }
        let subscription = state.backend.subscribe_ws(query.after).await?;
        let connection = Connection::register(state.websockets.clone());
        Ok(upgrade
            .max_frame_size(1024)
            .max_message_size(1024)
            .on_upgrade(move |socket| async move {
                let _connection = connection;
                serve(socket, state, session, subscription).await;
            })
            .into_response())
    }
    .await;
    result.unwrap_or_else(|error| context.error(error))
}

struct Connection(watch::Sender<usize>);

impl Connection {
    fn register(active: watch::Sender<usize>) -> Self {
        active.send_modify(|count| *count += 1);
        Self(active)
    }
}

impl Drop for Connection {
    fn drop(&mut self) {
        self.0.send_modify(|count| *count -= 1);
    }
}

async fn serve(
    mut socket: WebSocket,
    state: WebState,
    session: Authorized,
    subscription: WsSubscription,
) {
    let WsSubscription {
        hello,
        replay,
        live,
    } = subscription;
    let (tx, rx) = mpsc::channel(OUTBOUND_CAPACITY);
    let (close_tx, close_rx) = oneshot::channel();
    let relay = tokio::spawn(async move {
        let reason = relay_live(live, tx).await;
        let _ = close_tx.send(reason);
    });
    let hello = WsEvent::Hello {
        protocol: 1,
        epoch: hello.epoch,
        latest_seq: hello.latest_seq,
        oldest_seq: hello.oldest_seq,
        state: hello.state,
    };
    let mut shutdown = state.shutdown.clone();
    let mut revoked = session.revoked.clone();
    let reason = tokio::select! {
        biased;
        _ = wait_for_shutdown(&mut shutdown) => Some((GONE, "launcher shutdown")),
        _ = revoked.changed() => Some((POLICY, "session expired")),
        reason = close_rx => Some(reason.unwrap_or((GONE, "event stream ended"))),
        reason = transmit(&mut socket, &state, &session, hello, replay, rx) => reason,
    };
    relay.abort();
    if let Some((code, reason)) = reason {
        let _ = time::timeout(
            Duration::from_secs(1),
            socket.send(Message::Close(Some(CloseFrame {
                code,
                reason: reason.into(),
            }))),
        )
        .await;
    }
}

async fn relay_live(
    mut source: broadcast::Receiver<Arc<WsEvent>>,
    outbound: mpsc::Sender<Arc<WsEvent>>,
) -> (u16, &'static str) {
    loop {
        match source.recv().await {
            Ok(event) => {
                if outbound.try_send(event).is_err() {
                    return (TRY_AGAIN, "event buffer full");
                }
            }
            Err(broadcast::error::RecvError::Lagged(_)) => return (TRY_AGAIN, "event buffer full"),
            Err(broadcast::error::RecvError::Closed) => return (GONE, "event stream ended"),
        }
    }
}

async fn transmit(
    socket: &mut WebSocket,
    state: &WebState,
    session: &Authorized,
    hello: WsEvent,
    replay: Vec<Arc<WsEvent>>,
    mut live: mpsc::Receiver<Arc<WsEvent>>,
) -> Option<(u16, &'static str)> {
    let Some(deadline) = state.auth.deadline(session, false) else {
        return Some((POLICY, "session expired"));
    };
    let expiration = time::sleep_until(deadline);
    tokio::pin!(expiration);
    let mut heartbeat = time::interval_at(Instant::now() + PING_INTERVAL, PING_INTERVAL);
    heartbeat.set_missed_tick_behavior(MissedTickBehavior::Skip);
    let pong_deadline = time::sleep(PONG_TIMEOUT);
    tokio::pin!(pong_deadline);
    let mut ping_nonce = 0u64;
    let mut awaited_pong = None;
    let mut previous_ping = None;
    if let Err(reason) = send_event(socket, &hello).await {
        return Some(reason);
    }
    let mut replay = replay.into_iter().peekable();
    loop {
        let event = async {
            if replay.peek().is_some() {
                replay.next()
            } else {
                live.recv().await
            }
        };
        tokio::select! {
            biased;
            _ = &mut expiration => {
                let Some(deadline) = state.auth.deadline(session, false) else {
                    return Some((POLICY, "session expired"));
                };
                expiration.as_mut().reset(deadline);
            }
            _ = &mut pong_deadline => return Some((POLICY, "pong timeout")),
            _ = heartbeat.tick() => {
                ping_nonce = ping_nonce.wrapping_add(1);
                let payload = ping_nonce.to_be_bytes();
                previous_ping = awaited_pong.replace(payload);
                if let Err(reason) = send(socket, Message::Ping(payload.to_vec().into())).await {
                    return Some(reason);
                }
            }
            message = socket.recv() => match message {
                Some(Ok(Message::Pong(payload))) => {
                    let matched = if awaited_pong.as_ref().is_some_and(|nonce| payload.as_ref() == nonce) {
                        awaited_pong = None;
                        previous_ping = None;
                        true
                    } else if previous_ping.as_ref().is_some_and(|nonce| payload.as_ref() == nonce) {
                        previous_ping = None;
                        true
                    } else {
                        false
                    };
                    if matched {
                        let Some(deadline) = state.auth.deadline(session, true) else {
                            return Some((POLICY, "session expired"));
                        };
                        pong_deadline.as_mut().reset(Instant::now() + PONG_TIMEOUT);
                        expiration.as_mut().reset(deadline);
                    }
                }
                Some(Ok(Message::Ping(_))) => {}
                Some(Ok(Message::Text(_) | Message::Binary(_))) => {
                    return Some((POLICY, "server events only"));
                }
                Some(Ok(Message::Close(_)) | Err(_)) | None => return None,
            },
            next = event => {
                let event = next?;
                if let Err(reason) = send_event(socket, &event).await { return Some(reason); }
            }
        }
    }
}

async fn send_event(socket: &mut WebSocket, event: &WsEvent) -> Result<(), (u16, &'static str)> {
    let text = serde_json::to_string(event).map_err(|_| (1011, "event encoding failed"))?;
    send(socket, Message::Text(text.into())).await
}

async fn send(socket: &mut WebSocket, message: Message) -> Result<(), (u16, &'static str)> {
    match time::timeout(WRITE_TIMEOUT, socket.send(message)).await {
        Ok(Ok(())) => Ok(()),
        Ok(Err(_)) => Err((GONE, "connection ended")),
        Err(_) => Err((TRY_AGAIN, "client write timed out")),
    }
}

pub(crate) async fn wait_for_shutdown(shutdown: &mut watch::Receiver<bool>) {
    let _ = shutdown.wait_for(|value| *value).await;
}
