// 应用入口：门禁、外壳、路由、WS 分发、状态栏与横幅
import { el, icon, clear, mount } from './ui-kit.js';
import { api, desktop, invokeDesktop, setCsrf, onUnauthorized, waitOperation, operationApiError } from './api-client.js';
import { createSocket } from './state-socket.js';
import { mountAuth } from './screen-auth.js';
import { mountSetup } from './screen-setup.js';
import { mountDashboard } from './screen-dashboard.js';
import { mountSettings } from './screen-settings.js';
import { mountBackups } from './screen-backups.js';
import { mountUpdate } from './screen-update.js';
import { toast } from './ui-toast.js';
import { openModal, closeModal } from './ui-modal.js';
import { uiPhase, phaseInfo, statusSubtext, phaseActions, serverPort, fmtAddr, playerCap } from './state-model.js';

const app = document.getElementById('app');
const gateRoot = document.createElement('div');
const statusbar = document.getElementById('statusbar');
const mstatus = document.getElementById('mstatus');
const banners = document.getElementById('banners');
const main = document.getElementById('main');
const sideNav = document.getElementById('side-nav');
const tabbar = document.getElementById('tabbar');
const closeTip = desktop
  ? '关闭这个窗口不会关闭服务器。服务器会在右下角托盘里继续运行。'
  : '关闭这个网页不会关闭服务器。';
document.getElementById('side-close-tip').textContent = closeTip;

let session = null;
let state = null;
let config = null;
let cards = [];
let consoleLines = [];
let connected = false;
let ws = null;
let shellReady = false;
let currentRoute = '';
let currentCleanup = null;
let unsaved = { dirty: false, handlers: null };
let gateCleanup = null;
let pendingPlanId = null;
let pendingClaim = null;
let claimError = '';
let dismissed = new Set();
let pollTimer = null;
let firstStartShown = false;
let everConnected = false;
let desktopReady = false;
let handlingImport = false;

const stateL = new Set();
const cardL = new Set();
const consoleL = new Set();
const configL = new Set();

const ctx = {
  mode: 'local',
  desktop,
  config: null,
  getState: () => state,
  onState(fn) { stateL.add(fn); return () => stateL.delete(fn); },
  getCards: () => cards,
  onCards(fn) { cardL.add(fn); return () => cardL.delete(fn); },
  dismissCard(code) { dismissed.add(code); cards = cards.filter((c) => c.code !== code); emitCards(); },
  getConfig: () => config,
  setConfig(c) { config = c; ctx.config = c; configL.forEach((fn) => fn(c)); renderBanners(); },
  onConfig(fn) { configL.add(fn); return () => configL.delete(fn); },
  getSession: () => session,
  getConsoleLines: () => consoleLines,
  registerConsole(fn) { consoleL.add(fn); return () => consoleL.delete(fn); },
  unregisterConsole(fn) { consoleL.delete(fn); },
  isConnected: () => connected,
  go: (destination) => {
    if (!destination) return;
    if (shellReady) { navigate(destination); return; }
    location.hash = destination;
    if (session && session.auth === 'authenticated') enterShell();
  },
  setUnsaved(dirty, handlers) { unsaved = { dirty, handlers }; },
  onLoggedOut: () => expireSession(),
  refreshConfig: async () => { try { ctx.setConfig(await api.get('/config')); } catch { /* 忽略 */ } },
  initialPlanId: null,
};

if (desktop) {
  installDesktopEvents().catch(showDesktopError);
} else {
  boot();
}

async function installDesktopEvents() {
  const { listen } = window.__TAURI__.event;
  await Promise.all([
    ...['enter', 'drop', 'leave'].map((kind) => listen(`ttw-drag-${kind}`, ({ payload }) => {
      const dropzone = document.querySelector('.dropzone:not([hidden])');
      dropzone?.dispatchEvent(new CustomEvent(`ttw-drag-${kind}`, { detail: payload }));
    })),
    listen('ttw-import-available', () => { if (desktopReady) handleDesktopImports(); }),
  ]);
  document.addEventListener('click', openDesktopLink);
  document.addEventListener('auxclick', openDesktopLink);
  await bootDesktop();
}

function openDesktopLink(event) {
  const link = event.target.closest?.('a[target="_blank"]');
  if (!link) return;
  event.preventDefault();
  invokeDesktop('ttw_open_external', { url: link.href }).catch((err) => toast(err.message, { tone: 'red' }));
}

async function bootDesktop() {
  try {
    applySession(await api.get('/auth/session'));
    await afterAuth();
    desktopReady = true;
    handleDesktopImports();
  } catch (err) { showDesktopError(err, bootDesktop); }
}

function showDesktopError(err, retry = installDesktopEvents) {
  app.hidden = true;
  document.body.appendChild(gateRoot);
  mount(gateRoot, el('section', { class: 'setup-shell stack' }, [
    el('h1', { class: 'page-title', text: '无法连接本机启动器' }),
    el('p', { text: err.message }),
    el('button', { class: 'btn btn-primary', type: 'button', text: '重试连接', on: { click: retry } }),
  ]));
}

async function handleDesktopImports() {
  if (handlingImport) return;
  handlingImport = true;
  try {
    for (;;) {
      const imports = await invokeDesktop('ttw_take_imports');
      if (!imports.length) break;
      for (const item of imports) {
        try {
          const op = await waitOperation(item.operation_id);
          if (op.status !== 'succeeded') throw operationApiError(op, '导入没有完成');
          if (item.mode === 'setup') {
            if (!shellReady) showSetupGate();
          } else {
            ctx.initialPlanId = op.result.plan_id;
            if (currentRoute === '#/update') remountCurrent();
            else navigate('#/update');
          }
        } catch (err) { toast(err.message, { tone: 'red' }); }
      }
    }
  } catch (err) { toast(err.message, { tone: 'red' }); }
  finally { handlingImport = false; }
}

async function boot() {
  const hash = location.hash || '';
  const params = new URLSearchParams(hash.replace(/^#/, ''));
  const bootstrap = params.get('bootstrap');
  const planId = params.get('plan');
  const claim = params.get('claim');
  const hasTransfer = !!(bootstrap || (planId && claim));
  if (hasTransfer) history.replaceState(null, '', location.pathname + location.search);
  if (planId && claim) pendingClaim = { id: planId, token: claim };

  app.hidden = true;
  try {
    session = await api.get('/auth/session');
    if (bootstrap) {
      try {
        session = await api.post('/auth/bootstrap', { token: bootstrap });
      } catch (err) {
        session = await api.get('/auth/session');
        showAuth('local', { failed: true });
        return;
      }
      applySession(session);
      setCsrf(session.csrf);
    }
    if (planId && claim && session && session.auth === 'authenticated') {
      await claimPending();
    }
    ctx.mode = session && session.mode ? session.mode : 'local';
    if (session && session.auth === 'authenticated') {
      setCsrf(session.csrf);
      await afterAuth();
      return;
    }
    const kind = session && session.mode === 'remote' ? (session.auth === 'setup_required' ? 'setup' : 'login') : 'local';
    showAuth(kind, { failed: !!bootstrap });
  } catch (err) {
    showAuth('local', { failed: false });
  }
}

function applySession(next) {
  session = next;
  ctx.mode = next.mode;
}

async function claimPending() {
  if (!pendingClaim) return;
  const c = pendingClaim;
  pendingClaim = null;
  try {
    const plan = await api.post(`/import/plans/${encodeURIComponent(c.id)}/claim`, { token: c.token });
    pendingPlanId = plan.id;
  } catch (err) { claimError = err.message || '这个导入链接已经失效了'; }
}

async function afterAuth() {
  if (gateCleanup) { gateCleanup(); gateCleanup = null; }
  if (gateRoot.parentNode) gateRoot.remove();
  app.hidden = true;
  if (session && session.auth === 'authenticated' && pendingClaim) await claimPending();
  try { config = await api.get('/config'); ctx.config = config; } catch { /* 由向导处理 */ }
  let setup;
  try { setup = await api.get('/setup'); } catch (err) {
    if (desktop) throw err;
    setup = { complete: true, step: 'done' };
  }
  if (!setup.complete) {
    showSetupGate();
    return;
  }
  await enterShell();
  if (claimError) { toast(claimError, { tone: 'red' }); claimError = ''; }
}

function showAuth(kind, extra) {
  gateRoot.textContent = '';
  document.body.appendChild(gateRoot);
  app.hidden = true;
  gateCleanup = mountAuth(gateRoot, {
    getSession: () => session,
    onAuthenticated: (next) => {
      applySession(next);
      setCsrf(next.csrf);
      afterAuth();
    },
    go: (destination) => navigate(destination, true),
  }, kind, extra || {});
}

function showSetupGate() {
  gateRoot.textContent = '';
  document.body.appendChild(gateRoot);
  app.hidden = true;
  if (gateCleanup) gateCleanup();
  gateCleanup = mountSetup(gateRoot, ctx);
}

async function enterShell() {
  if (gateCleanup) { gateCleanup(); gateCleanup = null; }
  if (gateRoot.parentNode) gateRoot.remove();
  app.hidden = false;
  shellReady = true;
  const [st, cfg, log] = await Promise.all([
    api.get('/status').catch(() => null),
    api.get('/config').catch(() => null),
    api.get('/console?limit=200').catch(() => null),
  ]);
  if (st) state = st;
  if (cfg) { config = cfg; ctx.config = cfg; }
  if (log && log.lines) consoleLines = log.lines;
  if (state && state.error) addCard(state.error);
  const hadInitialPlan = !!pendingPlanId;
  ctx.initialPlanId = pendingPlanId;
  if (pendingPlanId) pendingPlanId = null;
  if (hadInitialPlan && (!location.hash || !location.hash.startsWith('#/update'))) {
    location.hash = '#/update';
  }
  renderStatus();
  renderBanners();
  updateVersion();
  connect();
  route();
  // WS 断线时的兜底轮询
  clearInterval(pollTimer);
  pollTimer = setInterval(async () => {
    if (connected) return;
    try {
      const s = await api.get('/status');
      if (s) updateState(s);
    } catch { /* 忽略 */ }
  }, 5000);
}

function connect() {
  if (ws) ws.close();
  ws = createSocket();
  ws.on('frame', onFrame);
  ws.on('open', () => {
    if (connected) return;
    const first = !everConnected;
    everConnected = true;
    connected = true;
    renderStatus(); renderBanners(); stateL.forEach((fn) => fn(state));
    if (!first) toast('已重新连接', { tone: 'green', duration: 2000 });
  });
  ws.on('close', () => {
    connected = false;
    renderStatus(); renderBanners(); stateL.forEach((fn) => fn(state));
  });
  ws.connect();
}

function onFrame(frame) {
  if (frame.type === 'hello') {
    if (frame.state) updateState(frame.state);
    return;
  }
  if (frame.type === 'state') { updateState(frame.data); return; }
  if (frame.type === 'console') {
    consoleLines.push(frame.data);
    if (consoleLines.length > 5000) consoleLines = consoleLines.slice(-5000);
    consoleL.forEach((fn) => { try { fn(frame.data); } catch { /* 单屏异常不影响其它 */ } });
    return;
  }
  if (frame.type === 'error_card') { addCard(frame.data); return; }
  if (frame.type === 'gap') {
    resync();
    return;
  }
}

async function resync() {
  try {
    const [st, cfg, log] = await Promise.all([api.get('/status'), api.get('/config'), api.get('/console?limit=200')]);
    updateState(st);
    ctx.setConfig(cfg);
    if (log && log.lines) {
      consoleLines = log.lines;
      toast('连接恢复，日志已补齐', { tone: 'blue' });
      if (currentRoute === '#/dashboard' || currentRoute === '') remountCurrent();
    }
  } catch { /* 下一次轮询再试 */ }
}

function updateState(next) {
  if (!next) return;
  state = next;
  if (!state.error) dismissed.clear();
  if (state.error && !dismissed.has(state.error.code)) addCard(state.error);
  renderStatus();
  renderBanners();
  updateVersion();
  stateL.forEach((fn) => { try { fn(state); } catch { /* 忽略单屏异常 */ } });
}

function addCard(card) {
  if (!card || !card.code) return;
  if (dismissed.has(card.code)) return;
  const idx = cards.findIndex((c) => c.code === card.code);
  if (idx >= 0) cards[idx] = Object.assign({}, cards[idx], card);
  else cards.unshift(Object.assign({}, card));
  if (cards.length > 20) cards = cards.slice(0, 20);
  emitCards();
}

function emitCards() { cardL.forEach((fn) => { try { fn(cards); } catch { /* 忽略 */ } }); }

/* ─── 路由 ─── */
window.addEventListener('hashchange', () => route());
document.addEventListener('click', (e) => {
  const a = e.target.closest && e.target.closest('a[data-nav]');
  if (!a) return;
  e.preventDefault();
  navigate(a.getAttribute('href'));
});

function parseRoute() {
  const hash = location.hash || '#/dashboard';
  const m = hash.match(/^#\/setup\/(\d)/);
  if (m) return { name: 'setup', step: Number(m[1]) };
  if (hash.startsWith('#/settings')) return { name: 'settings' };
  if (hash.startsWith('#/backups')) return { name: 'backups' };
  if (hash.startsWith('#/update')) return { name: 'update' };
  return { name: 'dashboard' };
}

function navigate(destination, force) {
  if (!shellReady) return;
  const next = destination || '#/dashboard';
  if (unsaved.dirty && next !== currentRoute && !force) { askLeave(next); return; }
  if (location.hash === next && currentRoute === next) return;
  location.hash = next;
  route();
}

function route() {
  if (!shellReady) return;
  const target = parseRoute();
  const hash = target.name === 'dashboard' ? '#/dashboard' : `#/${target.name}`;
  if (target.name === 'setup') { location.hash = '#/dashboard'; return; }
  if (currentRoute === hash) return;
  currentRoute = hash;
  if (currentCleanup) { try { currentCleanup(); } catch { /* 忽略 */ } currentCleanup = null; }
  main.textContent = '';
  const screens = { dashboard: mountDashboard, settings: mountSettings, backups: mountBackups, update: mountUpdate };
  currentCleanup = screens[target.name](main, ctx) || null;
  [sideNav, tabbar].forEach((nav) => {
    if (!nav) return;
    nav.querySelectorAll('a[data-nav]').forEach((a) => {
      const key = a.getAttribute('data-nav');
      if (key === target.name) a.setAttribute('aria-current', 'page');
      else a.removeAttribute('aria-current');
    });
  });
  const title = { dashboard: '总览', settings: '设置', backups: '备份', update: '更新与排障' }[target.name] || '总览';
  document.title = `${title} · TrainTripWorld 开服器`;
  main.focus({ preventScroll: true });
}

function remountCurrent() {
  currentRoute = '';
  route();
}

function askLeave(next) {
  const m = openModal({
    title: '有设置还没保存',
    icon: 'info',
    small: true,
    body: el('p', { text: '要先保存吗？' }),
    initialFocus: 'cancel',
    actions: [
      {
        label: '不保存，离开', variant: 'ghost',
        onClick: (x) => { x.close(); unsaved = { dirty: false, handlers: null }; currentRoute = ''; navigate(next, true); },
      },
      {
        label: '保存并离开', variant: 'primary',
        onClick: async (x) => {
          if (unsaved.handlers && unsaved.handlers.save) {
            try { await unsaved.handlers.save(); } catch { /* 校验失败留在本页 */ }
            if (unsaved.dirty) { x.close(); return; }
          }
          x.close();
          navigate(next, true);
        },
      },
    ],
  });
  return m;
}

/* ─── 状态栏 ─── */
function renderStatus() {
  const key = uiPhase(state);
  const info = phaseInfo(key);
  const sub = statusSubtext(key, state, info, config);
  const port = serverPort(config);
  const addr = fmtAddr('127.0.0.1', port);

  const pill = el('span', { class: `pill tone-${info.tone}` }, [
    el('span', { class: `sig ${info.sig}`.trim() }),
    info.label,
  ]);
  const actions = statusActions(key);
  mount(statusbar, [
    el('div', { class: 'statusbar-main' }, [
      pill,
      el('span', { class: 'status-sub', text: sub, title: sub }),
      el('span', { class: 'status-dot-sep' }),
      el('div', { class: 'status-addr' }, [
        el('code', { text: addr }),
        el('button', {
          class: 'btn btn-icon btn-ghost btn-sm', type: 'button', 'aria-label': '复制服务器地址',
          on: { click: () => copyText(addr, '地址已复制，发给朋友就能连') },
        }, icon('copy', 'i-sm')),
      ]),
    ]),
    el('div', { class: 'status-actions' }, actions),
  ]);

  const countText = playerCap(config) ? `最多 ${playerCap(config)} 人` : '';
  mount(mstatus, [
    el('div', { class: 'mstatus-main' }, [pill.cloneNode(true)]),
    el('span', { class: 'mstatus-count', text: countText }),
    el('button', {
      class: 'btn btn-icon btn-ghost btn-sm', type: 'button', 'aria-label': '更多服务器操作',
      on: { click: () => openMobileActions(key) },
    }, icon('more', 'i-sm')),
  ]);
  statusbar.setAttribute('aria-label', `服务器状态：${info.label}`);
}

function statusActions(key) {
  const defs = phaseActions(key, state);
  const nodes = defs.map((d) => el('button', {
    class: `btn btn-${d.variant === 'go' ? 'go' : d.variant} btn-sm`,
    type: 'button', text: d.label, disabled: !!d.disabled, title: d.hint || '',
    on: { click: () => serverAction(d.key) },
  }));
  if (key === 'stopping' && state && state.phase === 'stop_stalled') {
    nodes.push(el('button', {
      class: 'btn btn-danger-ghost btn-sm', type: 'button',
      on: { click: () => forceStopFlow() },
    }, [icon('bolt', 'i-sm'), '强制结束…']));
  }
  return nodes;
}

async function serverAction(kind) {
  const label = { start: '正在开服…', stop: '正在保存存档并关闭…', restart: '正在重启…' }[kind] || '正在处理…';
  try {
    await api.post(`/server/${kind}`, {});
    toast(label, { tone: 'blue' });
  } catch (err) {
    toast(err.message || '操作没有成功', { tone: 'red' });
  }
}

function openMobileActions(key) {
  const port = serverPort(config);
  const defs = phaseActions(key, state);
  const list = el('div', { class: 'action-sheet-list' }, defs.map((d) => el('button', {
    type: 'button', disabled: !!d.disabled,
    on: { click: () => { closeModal(); serverAction(d.key); } },
  }, [icon(d.key === 'start' ? 'play' : d.key === 'restart' ? 'restart' : 'stop', 'i'), el('span', {}, [
    el('span', { text: d.label }),
    d.hint ? el('span', { class: 'desc', text: d.hint }) : null,
  ])])).concat([
    el('button', {
      type: 'button',
      on: { click: () => { closeModal(); copyText(fmtAddr('127.0.0.1', port), '地址已复制'); } },
    }, [icon('copy', 'i'), '复制服务器地址']),
    state && state.phase === 'stop_stalled' ? el('button', {
      type: 'button',
      on: { click: () => { closeModal(); forceStopFlow(); } },
    }, [icon('bolt', 'i'), '强制结束…']) : null,
  ]));
  openModal({ title: '服务器操作', icon: 'more', body: list, actions: [] });
}

async function forceStopFlow() {
  if (!state || !state.run_id) return;
  try {
    const prep = await api.post('/server/force-stop/prepare', { run_id: state.run_id });
    openModal({
      title: '要强制结束服务器吗？',
      icon: 'alert-triangle',
      iconClass: 'sig-amber',
      initialFocus: 'cancel',
      closable: false,
      body: [
        el('p', { text: '正常关闭一直没有完成。强制结束会立刻关掉服务器进程，最近几分钟内没来得及保存的内容可能会丢失，极少数情况下可能损坏存档。' }),
      ],
      actions: [
        { label: '再等等', variant: 'secondary', onClick: (x) => x.close() },
        {
          label: '强制结束', variant: 'danger',
          onClick: async (x) => {
            x.close();
            try {
              await api.post('/server/force-stop', { run_id: state.run_id, confirm_token: prep.token });
              toast('服务器已强制结束。下次启动时如果有问题，可以到备份页回档。', { tone: 'amber', duration: 9000 });
            } catch (err) { toast(err.message || '强制结束失败', { tone: 'red' }); }
          },
        },
      ],
    });
  } catch (err) { toast(err.message || '无法准备强制结束', { tone: 'red' }); }
}

async function copyText(text, message) {
  try { await navigator.clipboard.writeText(text); toast(message || '已复制', { tone: 'green' }); }
  catch { toast('这个浏览器不允许写剪贴板', { tone: 'amber' }); }
}

/* ─── 横幅 ─── */
function renderBanners() {
  const key = uiPhase(state);
  const list = [];
  if (shellReady && !connected) {
    list.push(banner('red', 'wifi-off', '和管理程序的连接断开了，正在自动重连…', null));
  }
  if (config && config.restart_required && key === 'running') {
    list.push(banner('amber', 'info', '设置已修改，重启后生效', el('button', {
      class: 'btn btn-secondary btn-sm', type: 'button', text: '现在重启',
      on: { click: () => serverAction('restart') },
    })));
  }
  if (localStorage.getItem('ttw.trayTipDismissed') !== '1') {
    list.push(banner('blue', 'info', closeTip, el('button', {
      class: 'btn btn-ghost btn-sm', type: 'button', text: '知道了',
      on: { click: () => { localStorage.setItem('ttw.trayTipDismissed', '1'); renderBanners(); } },
    })));
  }
  if (key === 'starting' && !firstStartShown && localStorage.getItem('ttw.firstStartShown') !== '1') {
    firstStartShown = true;
    list.push(banner('blue', 'info', '第一次启动比较慢，通常 2–5 分钟，这是正常的。', el('button', {
      class: 'btn btn-ghost btn-sm', type: 'button', text: '知道了',
      on: { click: () => { localStorage.setItem('ttw.firstStartShown', '1'); renderBanners(); } },
    })));
  }
  mount(banners, list);
}

function banner(tone, ico, text, action) {
  return el('div', { class: `banner banner-${tone}` }, [
    icon(ico, 'i'), el('span', { class: 'banner-text', text }), action ? el('div', { class: 'banner-actions' }, [action]) : null,
  ]);
}

function updateVersion() {
  const v = document.getElementById('side-version');
  if (!v) return;
  const p = state && state.platform ? state.platform : {};
  v.textContent = `Minecraft ${p.minecraft || '1.21.1'} · NeoForge ${p.neoforge || '21.1.249'}`;
}

function expireSession() {
  if (!session || session.auth !== 'authenticated') return;
  session = Object.assign({}, session, { csrf: null, auth: 'required' });
  setCsrf(null);
  if (ws) ws.close();
  connected = false;
  shellReady = false;
  currentCleanup = null;
  if (pollTimer) clearInterval(pollTimer);
  main.textContent = '';
  const kind = session.mode === 'remote' ? 'login' : 'local';
  showAuth(kind, { failed: false });
  toast('登录已过期', { tone: 'amber' });
}

/* ─── 快捷键 ─── */
document.addEventListener('keydown', (e) => {
  if (!shellReady) return;
  if (e.altKey && !e.ctrlKey && !e.metaKey) {
    const map = { 1: '#/dashboard', 2: '#/settings', 3: '#/backups', 4: '#/update' };
    if (map[e.key]) { e.preventDefault(); navigate(map[e.key]); }
    return;
  }
  if (e.key === '/' && parseRoute().name === 'dashboard') {
    const t = e.target;
    if (t && (t.tagName === 'INPUT' || t.tagName === 'TEXTAREA' || t.tagName === 'SELECT' || t.isContentEditable)) return;
    const input = main.querySelector('.console-input');
    if (input && !input.disabled) { e.preventDefault(); input.focus(); }
  }
});

window.addEventListener('beforeunload', (e) => {
  if (unsaved.dirty) { e.preventDefault(); e.returnValue = ''; }
});

onUnauthorized(() => {
  if (session && session.auth === 'authenticated') expireSession();
});

const helpBtn = document.getElementById('shortcut-help');
if (helpBtn) {
  helpBtn.addEventListener('click', () => {
    openModal({
      title: '快捷键',
      icon: 'keyboard',
      small: true,
      body: el('div', { class: 'stack' }, [
        shortcutRow('Alt + 1', '总览'),
        shortcutRow('Alt + 2', '设置'),
        shortcutRow('Alt + 3', '备份'),
        shortcutRow('Alt + 4', '更新与排障'),
        shortcutRow('/', '把光标放到控制台指令栏'),
        shortcutRow('Ctrl + S', '保存设置（在设置页）'),
        shortcutRow('Esc', '关闭弹窗'),
      ]),
      actions: [{ label: '知道了', variant: 'primary', onClick: (x) => x.close() }],
    });
  });
}

function shortcutRow(keys, label) {
  return el('div', { class: 'row between' }, [
    el('span', { text: label }),
    el('kbd', { text: keys }),
  ]);
}
