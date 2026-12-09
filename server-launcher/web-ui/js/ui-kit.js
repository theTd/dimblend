// 共享 UI 原语：DOM 构建器 + 展示格式化（不引入任何框架）
export const SVG_NS = 'http://www.w3.org/2000/svg';

function append(node, children) {
  if (children == null) return;
  if (Array.isArray(children)) { children.forEach((c) => append(node, c)); return; }
  if (typeof children === 'string' || typeof children === 'number') {
    node.appendChild(document.createTextNode(String(children)));
    return;
  }
  if (children instanceof Node) node.appendChild(children);
}

export function el(tag, props, children) {
  const node = document.createElement(tag);
  let value = null;
  if (props) {
    for (const key of Object.keys(props)) {
      const v = props[key];
      if (v == null || v === false) continue;
      if (key === 'class') node.className = v;
      else if (key === 'text') node.textContent = v;
      else if (key === 'value') value = v;
      else if (key === 'on') {
        for (const ev of Object.keys(v)) node.addEventListener(ev, v[ev]);
      } else if (key === 'vars') {
        for (const name of Object.keys(v)) node.style.setProperty(name, v[name]);
      } else if (key === 'dataset') Object.assign(node.dataset, v);
      else if (key === 'ref') v(node);
      else node.setAttribute(key, v === true ? '' : String(v));
    }
  }
  append(node, children);
  if (value != null) node.value = value;
  return node;
}

export function icon(name, cls) {
  const svg = document.createElementNS(SVG_NS, 'svg');
  svg.setAttribute('class', cls || 'i');
  svg.setAttribute('aria-hidden', 'true');
  svg.setAttribute('focusable', 'false');
  const use = document.createElementNS(SVG_NS, 'use');
  use.setAttribute('href', '#i-' + name);
  svg.appendChild(use);
  return svg;
}

export function clear(node) {
  while (node && node.firstChild) node.removeChild(node.firstChild);
  return node;
}

export function mount(parent, children) {
  clear(parent);
  append(parent, children);
  return parent;
}

export function frag(children) {
  const f = document.createDocumentFragment();
  append(f, children);
  return f;
}

export const pad2 = (n) => String(n).padStart(2, '0');

export function fmtBytes(bytes) {
  const n = Number(bytes) || 0;
  if (n < 1024) return `${n} B`;
  const units = ['KB', 'MB', 'GB', 'TB'];
  let v = n / 1024;
  let i = 0;
  while (v >= 1024 && i < units.length - 1) { v /= 1024; i += 1; }
  return `${v >= 100 ? Math.round(v) : v.toFixed(1)} ${units[i]}`;
}

export function fmtMib(mib) {
  const gb = (Number(mib) || 0) / 1024;
  return `${gb >= 10 ? Math.round(gb * 10) / 10 : gb.toFixed(1).replace(/\.0$/, '')} GB`;
}

export function fmtDuration(seconds) {
  const s = Math.max(0, Math.floor(Number(seconds) || 0));
  if (s < 60) return `${s} 秒`;
  const m = Math.floor(s / 60);
  if (m < 60) return s % 60 && m < 10 ? `${m} 分 ${s % 60} 秒` : `${m} 分`;
  const h = Math.floor(m / 60);
  if (h < 24) return `${h} 小时 ${m % 60} 分`;
  return `${Math.floor(h / 24)} 天 ${h % 24} 小时`;
}

export function asDate(iso) {
  const d = iso ? new Date(iso) : new Date();
  return Number.isNaN(d.getTime()) ? new Date() : d;
}

export function fmtClock(iso) {
  const d = asDate(iso);
  return `${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
}

export function fmtLogTime(iso) {
  const d = asDate(iso);
  return `${pad2(d.getHours())}:${pad2(d.getMinutes())}:${pad2(d.getSeconds())}`;
}

export function fmtFull(iso) {
  const d = asDate(iso);
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())} ${pad2(d.getHours())}:${pad2(d.getMinutes())}:${pad2(d.getSeconds())}`;
}

export function fmtFriendly(iso) {
  const d = asDate(iso);
  const now = new Date();
  const sameDay = (a, b) => a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate();
  const yesterday = new Date(now.getTime() - 86400000);
  const clock = `${pad2(d.getHours())}:${pad2(d.getMinutes())}`;
  if (sameDay(d, now)) return `今天 ${clock}`;
  if (sameDay(d, yesterday)) return `昨天 ${clock}`;
  if (d.getFullYear() === now.getFullYear()) return `${d.getMonth() + 1}月${d.getDate()}日 ${clock}`;
  return `${d.getFullYear()}年${d.getMonth() + 1}月${d.getDate()}日 ${clock}`;
}

export function fmtMonthDay(iso) {
  const d = asDate(iso);
  return `${d.getMonth() + 1}月${d.getDate()}日`;
}

export function fmtAgo(iso) {
  const ms = Date.now() - asDate(iso).getTime();
  if (ms < 60000) return '刚刚';
  const m = Math.floor(ms / 60000);
  if (m < 60) return `${m} 分钟前`;
  if (m < 1440) return `${Math.floor(m / 60)} 小时前`;
  return fmtFriendly(iso);
}

export function shortSha(sha) {
  return sha ? String(sha).slice(0, 12) : '—';
}

export function count(n) {
  return Number(n || 0).toLocaleString('zh-CN');
}
