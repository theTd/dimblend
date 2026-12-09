// WebSocket v1 客户端（DESIGN §6）：ttw.v1 子协议、after 游标、指数退避重连
export function createSocket() {
  const listeners = { frame: new Set(), open: new Set(), close: new Set() };
  let ws = null;
  let seq = null;
  let attempt = 0;
  let timer = null;
  let manual = false;
  let open = false;
  let epoch = null;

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
    if (ws && (ws.readyState === WebSocket.OPEN || ws.readyState === WebSocket.CONNECTING)) return;
    const proto = location.protocol === 'https:' ? 'wss:' : 'ws:';
    const url = `${proto}//${location.host}/ws` + (seq == null ? '' : `?after=${seq}`);
    let socket;
    try { socket = new WebSocket(url, ['ttw.v1']); } catch (err) { attempt += 1; emit('close', { attempt }); schedule(); return; }
    ws = socket;
    socket.onopen = () => {
      open = true;
      attempt = 0;
      emit('open', {});
    };
    socket.onmessage = (event) => {
      let frame;
      try { frame = JSON.parse(event.data); } catch { return; }
      if (!frame || typeof frame.type !== 'string') return;
      if (frame.type === 'hello') {
        epoch = frame.epoch;
        if (seq == null) seq = frame.latest_seq;
      } else if (typeof frame.seq === 'number') {
        seq = Math.max(seq || 0, frame.seq);
      }
      emit('frame', frame);
    };
    socket.onclose = (event) => {
      open = false;
      if (ws === socket) ws = null;
      if (manual) return;
      attempt += 1;
      emit('close', { attempt, code: event.code });
      schedule();
    };
    socket.onerror = () => {
      try { socket.close(); } catch { /* 关闭事件会处理重连 */ }
    };
  }

  function reconnectNow() {
    if (manual || open) return;
    clearTimeout(timer);
    connect();
  }

  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible') reconnectNow();
  });
  window.addEventListener('online', reconnectNow);

  return {
    connect() { manual = false; clearTimeout(timer); connect(); },
    close() { manual = true; clearTimeout(timer); if (ws) { try { ws.close(); } catch { /* noop */ } } ws = null; open = false; },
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
