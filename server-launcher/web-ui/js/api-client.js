// REST 客户端：会话、CSRF、错误模型与上传（DESIGN §6 / §7 请求屏障）
const PREFIX = '/api';
export const desktop = Boolean(window.__TAURI_INTERNALS__);
let csrfToken = null;
let unauthorizedHandler = null;

export class ApiError extends Error {
  constructor(status, payload) {
    const err = (payload && payload.error) || {};
    super(err.message_zh || '请求没有成功');
    this.name = 'ApiError';
    this.status = status;
    this.code = err.code || 'INTERNAL';
    this.requestId = err.request_id || null;
    this.details = err.details || {};
    this.retryAfter = 0;
  }
}

export function setCsrf(token) { csrfToken = token || null; }
export function onUnauthorized(fn) { unauthorizedHandler = fn; }

export async function invokeDesktop(command, args) {
  try {
    return await window.__TAURI__.core.invoke(command, args);
  } catch (error) {
    throw new ApiError(0, { error: typeof error === 'string' ? { message_zh: error } : error });
  }
}

function headersFor(method, body, extra) {
  const h = Object.assign({ Accept: 'application/json' }, extra || {});
  if (body !== undefined) h['Content-Type'] = 'application/json';
  if (method !== 'GET' && method !== 'HEAD') h['X-TTW-Request'] = '1';
  if (csrfToken && method !== 'GET' && method !== 'HEAD') h['X-TTW-CSRF'] = csrfToken;
  return h;
}

async function request(method, path, body, options) {
  const opts = options || {};
  const headers = headersFor(method, body, opts.headers);
  const encoded = body === undefined ? undefined : JSON.stringify(body);
  let status, responseHeaders, text;
  if (desktop) {
    opts.signal?.throwIfAborted();
    const res = await invokeDesktop('ttw_socket_request', {
      request: { method, path: PREFIX + path, headers: Object.entries(headers) }, body: encoded,
    });
    opts.signal?.throwIfAborted();
    ({ status, body: text } = res);
    responseHeaders = new Headers(res.headers.filter(([name, value]) =>
      name.length > 0 && !/[^!#$%&'*+\-.^_`|~0-9A-Za-z]/.test(name) && !/[^\t\x20-\x7e]/.test(value),
    ));
  } else {
    const res = await fetch(PREFIX + path, {
      method, headers, body: encoded, credentials: 'same-origin', cache: 'no-store', signal: opts.signal,
    });
    ({ status, headers: responseHeaders } = res);
    text = await res.text();
  }
  let data = null;
  if (text) {
    try { data = JSON.parse(text); } catch { data = null; }
  }
  if (status < 200 || status >= 300) {
    const err = new ApiError(status, data);
    const retry = responseHeaders.get('Retry-After');
    if (retry) err.retryAfter = parseInt(retry, 10) || 0;
    if (status === 401 && unauthorizedHandler) unauthorizedHandler(err);
    throw err;
  }
  return data;
}

export const api = {
  get(path, options) { return request('GET', path, undefined, options); },
  post(path, body, options) { return request('POST', path, body === undefined ? {} : body, options); },
  patch(path, body, options) { return request('PATCH', path, body, options); },
  put(path, body, options) { return request('PUT', path, body, options); },
  del(path, options) { return request('DELETE', path, undefined, options); },
};

// 单文件上传：PUT + 上传进度（XMLHttpRequest 才有 upload.progress）
export function putPlanFile(planId, fileId, file, onProgress, signal) {
  if (desktop) return Promise.reject(new Error('请用本机文件选择窗口或拖放导入。'));
  return new Promise((resolve, reject) => {
    const xhr = new XMLHttpRequest();
    xhr.open('PUT', `${PREFIX}/import/plans/${planId}/files/${encodeURIComponent(fileId)}`);
    xhr.setRequestHeader('X-TTW-Request', '1');
    xhr.setRequestHeader('Content-Type', 'application/octet-stream');
    if (csrfToken) xhr.setRequestHeader('X-TTW-CSRF', csrfToken);
    xhr.responseType = 'text';
    if (onProgress) {
      xhr.upload.onprogress = (e) => { if (e.lengthComputable) onProgress(e.loaded, e.total); };
    }
    xhr.onload = () => {
      let data = null;
      try { data = JSON.parse(xhr.responseText || 'null'); } catch { data = null; }
      if (xhr.status >= 200 && xhr.status < 300) resolve(data);
      else reject(new ApiError(xhr.status, data));
    };
    xhr.onerror = () => reject(new ApiError(0, { error: { code: 'NETWORK', message_zh: '网络中断了，上传没有完成。' } }));
    xhr.onabort = () => reject(new ApiError(0, { error: { code: 'ABORTED', message_zh: '上传已取消。' } }));
    if (signal) signal.addEventListener('abort', () => xhr.abort());
    xhr.send(file);
  });
}

export async function downloadUrl(path, filename) {
  if (desktop) {
    const match = /^\/diagnostics\/([^/]+)\/file$/.exec(path);
    if (!match) throw new Error('诊断包地址无效');
    return invokeDesktop('ttw_save_diagnostic', { id: decodeURIComponent(match[1]) });
  }
  const a = document.createElement('a');
  a.href = PREFIX + path;
  a.rel = 'noopener';
  a.download = filename || '';
  document.body.appendChild(a);
  a.click();
  a.remove();
  return true;
}

export const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

export function unwrapOperationError(op) {
  if (!op || !op.error) return null;
  return op.error.error || op.error;
}

export function operationApiError(op, fallback) {
  const err = unwrapOperationError(op);
  if (err) return new ApiError(422, { error: err });
  return new ApiError(500, { error: { code: 'INTERNAL', message_zh: fallback || '操作没有完成' } });
}

// 轮询 Operation 直到终态；WS 帧只是加速显示，这里保证一定能等到结果
export async function waitOperation(id, onUpdate, signal) {
  let delay = 400;
  for (;;) {
    const op = await api.get(`/operations/${encodeURIComponent(id)}`, { signal });
    if (onUpdate) onUpdate(op);
    if (op.status === 'succeeded' || op.status === 'failed' || op.status === 'cancelled') return op;
    await sleep(delay);
    delay = Math.min(1500, delay + 200);
    if (signal && signal.aborted) throw new ApiError(0, { error: { code: 'ABORTED', message_zh: '已取消等待。' } });
  }
}
