use std::collections::{HashMap, VecDeque};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

use tokio::sync::broadcast;
use unicode_casefold::UnicodeCaseFold;
use uuid::Uuid;

use crate::core::error::{AppError, AppResult};
use crate::core::types::{
    ConsolePage, ConsoleQuery, ErrorCard, EventGap, LogLine, LogSource, LogStream, Operation,
    OperationStage, OperationStatus, Seq, ServerState, WsEvent,
};

use super::diag::FailedOperation;
use crate::importer::java::ProbeHistory;

pub const MAX_LINE_BYTES: usize = 16 * 1024;
pub const MAX_CONSOLE_LINES: usize = 20_000;
pub const MAX_CONSOLE_BYTES: usize = 32 * 1024 * 1024;
pub const MAX_EVENT_FRAMES: usize = 10_000;
pub const MAX_EVENT_BYTES: usize = 24 * 1024 * 1024;
pub const SUBSCRIBER_CAPACITY: usize = 256;
const TRUNCATED: &str = " … [已截断]";
const OPERATION_TTL: Duration = Duration::from_secs(24 * 60 * 60);

#[derive(Clone)]
pub struct EventHub {
    epoch: Uuid,
    inner: Arc<Mutex<History>>,
    live: broadcast::Sender<Arc<WsEvent>>,
    java_probes: ProbeHistory,
}

#[derive(Default)]
struct History {
    seq: Seq,
    lines: Ring<Arc<WsEvent>>,
    frames: Ring<Arc<WsEvent>>,
    state: Option<ServerState>,
    #[cfg(windows)]
    recent_error: Option<ErrorCard>,
    last_failure: Option<FailedOperation>,
    operations: HashMap<Uuid, (Operation, Option<Instant>)>,
}

struct Ring<T> {
    rows: VecDeque<(T, usize)>,
    bytes: usize,
}

impl<T> Default for Ring<T> {
    fn default() -> Self {
        Self {
            rows: VecDeque::new(),
            bytes: 0,
        }
    }
}

impl<T> Ring<T> {
    fn push(&mut self, value: T, bytes: usize, rows: usize, capacity: usize) {
        self.rows.push_back((value, bytes));
        self.bytes += bytes;
        while self.rows.len() > rows || self.bytes > capacity {
            self.bytes -= self.rows.pop_front().expect("ring contains new entry").1;
        }
    }
}

pub struct Subscription {
    pub hello: WsEvent,
    /// A single Gap frame, or a contiguous replay preceding the live receiver.
    pub replay: Vec<Arc<WsEvent>>,
    pub receiver: broadcast::Receiver<Arc<WsEvent>>,
}

pub fn event_seq(event: &WsEvent) -> Seq {
    match event {
        WsEvent::Hello { latest_seq, .. } => *latest_seq,
        WsEvent::Console { seq, .. }
        | WsEvent::State { seq, .. }
        | WsEvent::Operation { seq, .. }
        | WsEvent::ErrorCard { seq, .. }
        | WsEvent::Gap { seq, .. } => *seq,
    }
}

fn log_line(event: &WsEvent) -> &LogLine {
    match event {
        WsEvent::Console { data, .. } => data,
        _ => unreachable!("console ring stores only console events"),
    }
}

pub fn line_text(bytes: &[u8], truncated: bool) -> String {
    let bytes = bytes.strip_suffix(b"\r").unwrap_or(bytes);
    let mut text = String::from_utf8_lossy(&bytes[..bytes.len().min(MAX_LINE_BYTES)]).into_owned();
    if truncated || bytes.len() > MAX_LINE_BYTES || text.len() > MAX_LINE_BYTES {
        text.truncate(text.floor_char_boundary((MAX_LINE_BYTES - TRUNCATED.len()).min(text.len())));
        text.push_str(TRUNCATED);
    }
    text
}

impl Default for EventHub {
    fn default() -> Self {
        Self::new()
    }
}

impl EventHub {
    pub fn new() -> Self {
        let (live, _) = broadcast::channel(SUBSCRIBER_CAPACITY);
        Self {
            epoch: Uuid::new_v4(),
            inner: Arc::new(Mutex::new(History::default())),
            live,
            java_probes: ProbeHistory::default(),
        }
    }

    pub(crate) fn java_probes(&self) -> &ProbeHistory {
        &self.java_probes
    }

    pub(crate) fn last_failure(&self) -> Option<FailedOperation> {
        self.inner.lock().unwrap().last_failure.clone()
    }

    pub fn epoch(&self) -> Uuid {
        self.epoch
    }

    pub fn latest_seq(&self) -> Seq {
        self.inner.lock().unwrap().seq
    }

    pub fn state(&self) -> Option<ServerState> {
        self.inner.lock().unwrap().state.clone()
    }

    #[cfg(windows)]
    pub fn tray_status(&self) -> (crate::core::ServerPhase, Option<ErrorCard>) {
        let history = self.inner.lock().unwrap();
        let state = history
            .state
            .as_ref()
            .expect("supervisor publishes initial state");
        (
            state.phase,
            history.recent_error.clone().or_else(|| state.error.clone()),
        )
    }

    pub fn operation(&self, id: Uuid) -> Option<Operation> {
        let mut history = self.inner.lock().unwrap();
        history.prune_operations();
        history.operations.get(&id).map(|(op, _)| op.clone())
    }

    pub fn publish_state(&self, state: ServerState) -> Seq {
        self.publish(|seq, at| WsEvent::State {
            seq,
            at,
            data: state,
        })
    }

    pub fn publish_operation(&self, operation: Operation) -> Seq {
        self.publish(|seq, at| WsEvent::Operation {
            seq,
            at,
            data: operation,
        })
    }

    pub fn publish_error(&self, card: ErrorCard) -> Seq {
        self.publish(|seq, at| WsEvent::ErrorCard {
            seq,
            at,
            data: card,
        })
    }

    pub fn push_line(
        &self,
        source: LogSource,
        stream: LogStream,
        run_id: Option<Uuid>,
        operation_id: Option<Uuid>,
        bytes: &[u8],
    ) -> Seq {
        self.push_line_with_truncation(source, stream, run_id, operation_id, bytes, false)
    }

    pub(crate) fn push_line_with_truncation(
        &self,
        source: LogSource,
        stream: LogStream,
        run_id: Option<Uuid>,
        operation_id: Option<Uuid>,
        bytes: &[u8],
        truncated: bool,
    ) -> Seq {
        let text = line_text(bytes, truncated);
        self.publish(|seq, at| WsEvent::Console {
            seq,
            data: LogLine {
                seq,
                at: at.clone(),
                run_id,
                operation_id,
                source,
                stream,
                text,
            },
            at,
        })
    }

    fn publish(&self, build: impl FnOnce(Seq, String) -> WsEvent) -> Seq {
        let mut history = self.inner.lock().unwrap();
        history.seq = history
            .seq
            .checked_add(1)
            .expect("event sequence exhausted");
        let seq = history.seq;
        let event = Arc::new(build(seq, super::now()));
        match event.as_ref() {
            WsEvent::State { data, .. } => history.state = Some(data.clone()),
            WsEvent::Operation { data, at, .. } => {
                if data.status == OperationStatus::Failed
                    && let Some(failure) = &data.error
                {
                    let phase = if data.stage == OperationStage::Done {
                        history
                            .operations
                            .get(&data.id)
                            .map_or(data.stage, |(previous, _)| previous.stage)
                    } else {
                        data.stage
                    };
                    history.last_failure = Some(FailedOperation {
                        code: failure.error.code.clone(),
                        message_zh: failure.error.message_zh.clone(),
                        phase,
                        timestamp: data.finished_at.clone().unwrap_or_else(|| at.clone()),
                    });
                }
                #[cfg(windows)]
                if let Some(failure) = &data.error {
                    let error = &failure.error;
                    history.recent_error = Some(super::errors::structured_card(&AppError {
                        code: error.code.clone(),
                        message_zh: error.message_zh.clone(),
                        details: Box::new(error.details.clone()),
                    }));
                }
                history.prune_operations();
                let expires = (!matches!(
                    data.status,
                    OperationStatus::Queued | OperationStatus::Running
                ))
                .then(|| Instant::now() + OPERATION_TTL);
                history.operations.insert(data.id, (data.clone(), expires));
            }
            WsEvent::Console { data, .. } => {
                let bytes =
                    std::mem::size_of::<WsEvent>() + data.text.capacity() + 2 * data.at.len();
                history
                    .lines
                    .push(event.clone(), bytes, MAX_CONSOLE_LINES, MAX_CONSOLE_BYTES);
            }
            #[cfg(windows)]
            WsEvent::ErrorCard { data, .. } => history.recent_error = Some(data.clone()),
            _ => {}
        }
        let bytes = serde_json::to_vec(event.as_ref())
            .expect("wire event serializes")
            .len();
        history
            .frames
            .push(event.clone(), bytes, MAX_EVENT_FRAMES, MAX_EVENT_BYTES);
        // Keep sending under the sequence lock to preserve ordering across both pipes.
        let _ = self.live.send(event);
        seq
    }

    pub fn query(&self, query: &ConsoleQuery) -> AppResult<ConsolePage> {
        let limit = query.limit.unwrap_or(200);
        if !(1..=500).contains(&limit) {
            return Err(AppError::new("BAD_REQUEST", "日志条数须为 1 至 500").with_field("limit"));
        }
        if query.q.as_ref().is_some_and(|q| q.chars().count() > 128) {
            return Err(AppError::new("BAD_REQUEST", "搜索词最多 128 字符").with_field("q"));
        }
        let folded = query.q.as_ref().map(|q| q.case_fold().collect::<String>());
        // Unicode folding can scan the full ring. Only copy Arc handles under the drain lock.
        let snapshot: Vec<_> = {
            let history = self.inner.lock().unwrap();
            history
                .lines
                .rows
                .iter()
                .map(|(line, _)| Arc::clone(line))
                .collect()
        };
        let mut matches = snapshot
            .iter()
            .rev()
            .map(|row| log_line(row))
            .filter(|line| {
                query.before.is_none_or(|before| line.seq < before)
                    && query.source.is_none_or(|source| line.source == source)
                    && folded.as_ref().is_none_or(|q| {
                        q.is_empty() || line.text.case_fold().collect::<String>().contains(q)
                    })
            });
        let mut lines: Vec<_> = matches.by_ref().take(limit as usize).cloned().collect();
        lines.reverse();
        let next_before = matches
            .next()
            .and_then(|_| lines.first())
            .map(|line| line.seq);
        Ok(ConsolePage {
            lines,
            next_before,
            oldest_seq: snapshot.first().map(|line| event_seq(line)),
            latest_seq: snapshot.last().map(|line| event_seq(line)),
        })
    }

    /// Supply the previous hello epoch when it is available. An out-of-range cursor
    /// also signals a daemon restart or a missed interval.
    pub fn subscribe(
        &self,
        after: Option<Seq>,
        previous_epoch: Option<Uuid>,
    ) -> AppResult<Subscription> {
        let history = self.inner.lock().unwrap();
        let state = history
            .state
            .clone()
            .ok_or_else(|| AppError::new("INTERNAL", "监督器尚未初始化"))?;
        let receiver = self.live.subscribe();
        let bounds = history.bounds();
        let hello = WsEvent::Hello {
            protocol: 1,
            epoch: self.epoch,
            latest_seq: bounds.latest_seq,
            oldest_seq: bounds.oldest_seq,
            state,
        };
        let replay = match after {
            None => Vec::new(),
            Some(after)
                if previous_epoch.is_some_and(|epoch| epoch != self.epoch)
                    || after > bounds.latest_seq
                    || after < bounds.oldest_seq.saturating_sub(1) =>
            {
                vec![Arc::new(gap_event(bounds))]
            }
            Some(after) => history
                .frames
                .rows
                .iter()
                .filter(|(event, _)| event_seq(event) > after)
                .map(|(event, _)| Arc::clone(event))
                .collect(),
        };
        Ok(Subscription {
            hello,
            replay,
            receiver,
        })
    }

    /// A WS adapter can include this boundary when a broadcast receiver lags.
    pub fn gap(&self) -> WsEvent {
        gap_event(self.inner.lock().unwrap().bounds())
    }
}

impl History {
    fn bounds(&self) -> EventGap {
        EventGap {
            oldest_seq: self
                .frames
                .rows
                .front()
                .map_or(self.seq.saturating_add(1), |(event, _)| event_seq(event)),
            latest_seq: self.seq,
        }
    }

    fn prune_operations(&mut self) {
        let now = Instant::now();
        self.operations
            .retain(|_, (_, expires)| expires.is_none_or(|expires| expires > now));
    }
}

fn gap_event(data: EventGap) -> WsEvent {
    WsEvent::Gap {
        seq: data.latest_seq,
        at: super::now(),
        data,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::core::{OperationKind, OperationResult};

    #[test]
    fn diagnostics_keep_failure_phase_across_later_success() {
        let events = EventHub::new();
        let mut operation = Operation {
            id: Uuid::new_v4(),
            kind: OperationKind::PrepareRuntime,
            status: OperationStatus::Running,
            stage: OperationStage::JavaProbe,
            completed_bytes: 0,
            total_bytes: None,
            started_at: Some(super::super::now()),
            finished_at: None,
            error: None,
            result: OperationResult::default(),
        };
        events.publish_operation(operation.clone());
        operation.status = OperationStatus::Failed;
        operation.stage = OperationStage::Done;
        operation.finished_at = Some(super::super::now());
        operation.error =
            Some(AppError::new("JAVA21_REQUIRED", "没有找到 Java 21").into_response(operation.id));
        events.publish_operation(operation.clone());

        operation.id = Uuid::new_v4();
        operation.status = OperationStatus::Succeeded;
        operation.error = None;
        events.publish_operation(operation);
        let failure = events.last_failure().unwrap();
        assert_eq!(failure.code, "JAVA21_REQUIRED");
        assert_eq!(failure.phase, OperationStage::JavaProbe);
        assert_eq!(failure.message_zh, "没有找到 Java 21");
    }
}
