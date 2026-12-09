// 实时客户端：浏览器 WebSocket / 桌面 IPC Channel 共用游标与重连逻辑。
import { desktop, invokeDesktop } from './api-client.js';

let nextSubscriptionId = 0;

export function createSocket() {
  const listeners = { frame: new Set(), open: new Set(), close: new Set() };
  let ws = null;
  let seq = null;
  let attempt = 0;
  let timer = null;
  let manual = false;
  let open = false;
  let epoch = null;
  let subscription = null;

  function emit(type, payload) {
    listeners[type].forEach((fn) => { try { fn(payload); } catch (err) { console.error(err); } });
  }

  function schedule() {
    if (manual) return;
    const delays = [1000, 2000, 4000, 8000, 10000];
    const wait = delays[Math.min(attempt - 1, delays.length - 1)];
    clearTimeout(timer);
    timer = setTimeout(connect, wait);
  }

  function connect() {
    if (manual) return;
    if (desktop) { connectDesktop(); return; }
    if (ws && (ws.readyState === WebSocket.OPEN || ws.readyState === WebSocket.CONNECTING)) return;
    const proto = location.protocol === 'https:' ? 'wss:' : 'ws:';
    const url = `${proto}//${location.host}/ws` + (seq == null ? '' : `?after=${seq}`);
    let socket;
    try { socket = new WebSocket(url, ['ttw.v1']); } catch (err) { attempt += 1; emit('close', { attempt }); schedule(); return; }
    ws = socket;
    socket.onopen = markOpen;
    socket.onmessage = (event) => {
      let frame;
      try { frame = JSON.parse(event.data); } catch { return; }
      acceptFrame(frame);
    };
    socket.onclose = (event) => {
      if (ws !== socket) return;
      ws = null;
      disconnected(event.code);
    };
    socket.onerror = () => {
      try { socket.close(); } catch { /* 关闭事件会处理重连 */ }
    };
  }

  function markOpen() {
    open = true;
    attempt = 0;
    emit('open', {});
  }

  function acceptFrame(frame) {
    if (!frame || typeof frame.type !== 'string') return;
    if (frame.type === 'hello') {
      if (seq == null || (epoch != null && epoch !== frame.epoch)) seq = frame.latest_seq;
      epoch = frame.epoch;
    } else if (typeof frame.seq === 'number') {
      seq = Math.max(seq || 0, frame.seq);
    }
    emit('frame', frame);
  }

  function disconnected(code) {
    open = false;
    if (manual) return;
    attempt += 1;
    emit('close', { attempt, code });
    schedule();
  }

  function connectDesktop() {
    if (subscription !== null) return;
    const id = ++nextSubscriptionId;
    subscription = id;
    const onEvent = new window.__TAURI__.core.Channel((frame) => {
      if (subscription !== id) return;
      if (!open && frame.type === 'hello') markOpen();
      acceptFrame(frame);
    });
    const ended = () => {
      if (subscription !== id) return;
      subscription = null;
      disconnected();
    };
    invokeDesktop('ttw_socket_subscribe', { after: seq, subscriptionId: id, onEvent }).then(ended, ended);
  }

  function reconnectNow() {
    if (manual || open) return;
    clearTimeout(timer);
    connect();
  }

  function visibilityChanged() {
    if (document.visibilityState === 'visible') reconnectNow();
  }

  return {
    connect() {
      manual = false;
      document.addEventListener('visibilitychange', visibilityChanged);
      window.addEventListener('online', reconnectNow);
      clearTimeout(timer);
      connect();
    },
    close() {
      manual = true;
      document.removeEventListener('visibilitychange', visibilityChanged);
      window.removeEventListener('online', reconnectNow);
      clearTimeout(timer);
      if (ws) ws.close();
      ws = null;
      if (subscription !== null) {
        invokeDesktop('ttw_socket_unsubscribe', { subscriptionId: subscription }).catch(() => {});
        subscription = null;
      }
      open = false;
    },
    get open() { return open; },
    get seq() { return seq; },
    get epoch() { return epoch; },
    get attempts() { return attempt; },
    on(type, fn) {
      listeners[type].add(fn);
      return () => listeners[type].delete(fn);
    },
  };
}
