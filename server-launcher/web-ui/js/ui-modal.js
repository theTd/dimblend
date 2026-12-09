// 弹窗 / 手机底部抽屉（UI_SPEC §5.8）+ 危险操作默认焦点与焦点困束
import { el, icon, clear } from './ui-kit.js';

let active = null;

function focusables(root) {
  return Array.from(root.querySelectorAll(
    'button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'
  )).filter((n) => n.offsetParent !== null || n === document.activeElement);
}

function closeActive() {
  if (!active) return;
  const { root, lastFocus, onClose } = active;
  active = null;
  document.removeEventListener('keydown', onKeydown, true);
  clear(root);
  root.classList.remove('is-open');
  if (lastFocus && typeof lastFocus.focus === 'function') {
    try { lastFocus.focus(); } catch { /* 触发元素可能已被移除 */ }
  }
  if (onClose) onClose();
}

function onKeydown(e) {
  if (!active) return;
  const modal = active.modal;
  if (e.key === 'Escape') {
    if (active.closable) { e.preventDefault(); closeActive(); }
    return;
  }
  if (e.key !== 'Tab') return;
  const list = focusables(modal);
  if (!list.length) return;
  const first = list[0];
  const last = list[list.length - 1];
  if (e.shiftKey && document.activeElement === first) { e.preventDefault(); last.focus(); }
  else if (!e.shiftKey && document.activeElement === last) { e.preventDefault(); first.focus(); }
}

export function closeModal() { closeActive(); }

// cfg: {title, icon, iconClass, body, actions:[{label,variant,onClick,disabled,dataFocus}],
//       wide, small, closable, onClose, initialFocus:'cancel'|'first'}
export function openModal(cfg) {
  closeActive();
  const lastFocus = document.activeElement;
  const root = document.getElementById('modal-root');
  clear(root);
  root.classList.add('is-open');

  const modal = el('div', {
    class: 'modal' + (cfg.wide ? ' modal-wide' : '') + (cfg.small ? ' modal-small' : ''),
    role: 'dialog', 'aria-modal': 'true', 'aria-labelledby': 'modal-title',
  });
  const title = el('h2', { class: 'modal-title', id: 'modal-title', text: cfg.title || '' });
  const head = el('div', { class: 'modal-head' }, [
    cfg.icon ? icon(cfg.icon, 'i-lg ' + (cfg.iconClass || '')) : null,
    title,
    cfg.closable === false ? null : el('button', {
      class: 'btn btn-icon btn-ghost btn-sm modal-close', type: 'button', 'aria-label': '关闭',
      on: { click: () => closeActive() },
    }, icon('x', 'i-sm')),
  ]);
  const body = el('div', { class: 'modal-body' }, cfg.body || []);
  const foot = el('div', { class: 'modal-foot' });

  const api = {
    root, modal, body, foot,
    close: () => closeActive(),
    setTitle(t) { title.textContent = t; },
    setBody(children) { clear(body); (Array.isArray(children) ? children : [children]).forEach((c) => c && body.appendChild(c)); },
    setActions(defs) { buildActions(foot, defs, api); },
    setClosable(v) { api._closable = v; },
  };
  api._closable = cfg.closable !== false;

  buildActions(foot, cfg.actions || [{ label: '关闭', variant: 'secondary', onClick: () => closeActive() }], api);
  modal.appendChild(head);
  modal.appendChild(body);
  modal.appendChild(foot);
  const backdrop = el('div', {
    class: 'modal-backdrop',
    on: { click: () => { if (active && active.closable) closeActive(); } },
  });
  root.appendChild(backdrop);
  root.appendChild(modal);

  active = {
    root, modal, lastFocus,
    onClose: cfg.onClose,
    get closable() { return api._closable; },
  };
  document.addEventListener('keydown', onKeydown, true);

  if (cfg.initialFocus === 'cancel') {
    const cancel = foot.querySelector('[data-cancel="true"]');
    if (cancel) cancel.focus();
    else { const list = focusables(modal); if (list[0]) list[0].focus(); }
  } else {
    const list = focusables(modal);
    if (list[0]) list[0].focus();
  }
  return api;
}

function buildActions(foot, defs, api) {
  clear(foot);
  defs.forEach((def) => {
    if (!def) return;
    const btn = el('button', {
      type: 'button',
      class: `btn ${def.variant === 'primary' ? 'btn-primary' : def.variant === 'danger' ? 'btn-danger' : def.variant === 'go' ? 'btn-go' : 'btn-secondary'}`,
      dataset: def.variant === 'secondary' ? { cancel: 'true' } : {},
      disabled: def.disabled,
      text: def.label,
      on: { click: () => { if (def.onClick) def.onClick(api); } },
    });
    if (def.disabled) btn.disabled = true;
    foot.appendChild(btn);
  });
}

export function confirmModal(cfg) {
  return new Promise((resolve) => {
    openModal({
      title: cfg.title,
      icon: cfg.icon,
      iconClass: cfg.iconClass,
      body: cfg.body,
      small: cfg.small,
      wide: cfg.wide,
      initialFocus: 'cancel',
      onClose: () => resolve(false),
      actions: [
        { label: cfg.cancelLabel || '取消', variant: 'secondary', onClick: (m) => { m.close(); resolve(false); } },
        {
          label: cfg.confirmLabel || '确定', variant: cfg.danger ? 'danger' : 'primary',
          onClick: (m) => { m.close(); resolve(true); },
        },
      ],
    });
  });
}
