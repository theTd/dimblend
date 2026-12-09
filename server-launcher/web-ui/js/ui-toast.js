// Toast 回执（UI_SPEC §5.7）：成功/提示自动消失，警告 7 秒，错误不自动消失
import { el, icon, clear } from './ui-kit.js';

const MAX = 3;
const DURATION = { green: 4000, blue: 4000, amber: 7000, red: 0 };
let seq = 0;

function remove(node) {
  if (node._timer) { clearTimeout(node._timer); node._timer = null; }
  if (node.parentNode) node.parentNode.removeChild(node);
}

export function toast(message, opts) {
  const root = document.getElementById('toasts');
  if (!root) return () => {};
  const o = opts || {};
  const tone = o.tone || 'green';
  const id = ++seq;
  const actions = [];
  if (o.action && o.action.label) {
    actions.push(el('button', {
      class: 'link-btn', type: 'button',
      on: { click: () => { dismiss(); if (o.action.onClick) o.action.onClick(); } },
      text: o.action.label,
    }));
  }
  const ico = tone === 'amber' ? 'alert-triangle' : tone === 'red' ? 'alert-octagon' : tone === 'blue' ? 'info' : 'check-circle';
  const node = el('div', {
    class: `toast tone-${tone}`,
    role: tone === 'red' ? 'alert' : 'status',
    dataset: { toast: String(id) },
  }, [
    icon(ico, 'i'),
    el('div', { class: 'toast-text', text: message }),
    ...actions,
    el('button', {
      class: 'btn btn-icon btn-ghost btn-sm', type: 'button', 'aria-label': '关闭提示',
      on: { click: dismiss },
    }, icon('x', 'i-sm')),
  ]);
  function dismiss() { remove(node); }

  root.appendChild(node);
  while (root.children.length > MAX) remove(root.firstChild);

  const duration = o.duration != null ? o.duration : DURATION[tone];
  if (duration > 0) {
    const start = () => { node._timer = setTimeout(dismiss, duration); };
    node.addEventListener('mouseenter', () => { if (node._timer) { clearTimeout(node._timer); node._timer = null; } });
    node.addEventListener('mouseleave', start);
    node.addEventListener('focusin', () => { if (node._timer) { clearTimeout(node._timer); node._timer = null; } });
    start();
  }
  return dismiss;
}

export function clearToasts() {
  const root = document.getElementById('toasts');
  if (root) clear(root);
}
