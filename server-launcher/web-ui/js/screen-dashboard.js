// 总览与控制台（UI_SPEC §6.2）：状态卡、连接卡、报错卡区、仪表占位、控制台
import { el, icon, clear, mount, fmtMib } from './ui-kit.js';
import { api, waitOperation } from './api-client.js';
import { createStepper } from './ui-stepper.js';
import { createConsoleView } from './console-view.js';
import { renderErrorCard } from './error-cards.js';
import { toast } from './ui-toast.js';
import { openModal, confirmModal } from './ui-modal.js';
import {
  uiPhase, phaseInfo, statusSubtext, phaseActions, sinceSeconds, clockOf,
  serverPort, fmtAddr, playerCap,
} from './state-model.js';

const MILESTONES = ['启动 Java', '加载模组', '准备世界', '可以进服了'];

export function mountDashboard(container, ctx) {
  let state = ctx.getState();
  let cards = ctx.getCards();
  let phaseKey = uiPhase(state);
  let lastCardsKey = '';
  let lastActionKey = '';
  let milestone = { stage: 0, detail: '' };
  let stageSince = Date.now();
  let resumeDone = false;
  let full = null;
  let destroyed = false;
  let timer = null;
  let lastConnected = null;

  const statusBox = el('div', { class: 'stack', vars: { gap: 'var(--space-2)' } });
  const railBox = el('div', {});
  const actionBox = el('div', {});
  const errorBox = el('div', {});
  const connBox = el('div', { class: 'conn-rows' });
  const connFoot = el('div', { class: 'conn-foot' });
  const gauges = el('div', { class: 'dash-gauges' });

  const controlCard = el('section', { class: 'card dash-control col-8' }, [statusBox, railBox, actionBox]);
  const connCard = el('section', { class: 'card col-4' }, [
    el('div', { class: 'card-head' }, [
      el('div', {}, [
        el('div', { class: 'card-title', text: '朋友怎么连' }),
        el('div', { class: 'card-sub', text: '在 Minecraft 的“多人游戏 → 添加服务器”里填下面的地址。' }),
      ]),
    ]),
    connBox,
    connFoot,
  ]);

  let consoleView = null;
  function makeConsole(compact, fullscreen) {
    return createConsoleView({
      compact, fullscreen,
      toast,
      canCommand: () => uiPhase(state) === 'running',
      onCommand: (command) => sendCommand(command),
      registerConsole: ctx.registerConsole,
      unregisterConsole: ctx.unregisterConsole,
      registerState: ctx.onState,
      loadOlder: (before) => api.get(`/console?before=${encodeURIComponent(before)}&limit=200`),
      fetchAround: (seq) => api.get(`/console?before=${encodeURIComponent(seq + 1)}&limit=100`),
      onExpand: () => openFullscreen(),
      onClose: () => closeFullscreen(),
    });
  }

  const consoleWrap = el('div', { class: 'console-wrap col-12' });

  const grid = el('div', { class: 'dash-grid' }, [
    controlCard,
    connCard,
    el('div', { class: 'col-12' }, [errorBox]),
    gauges,
    consoleWrap,
  ]);
  container.appendChild(grid);

  if (matchMedia('(max-width: 767px)').matches) {
    consoleView = makeConsole(true, false);
    consoleView.setLines(ctx.getConsoleLines());
    consoleWrap.appendChild(consoleView.node);
  } else {
    consoleView = makeConsole(false, false);
    consoleView.setLines(ctx.getConsoleLines());
    consoleWrap.appendChild(consoleView.node);
  }

  /* ─── 状态卡 ─── */
  function renderStatus() {
    phaseKey = uiPhase(state);
    const info = phaseInfo(phaseKey);
    const station = state && state.phase === 'starting' ? MILESTONES[Math.min(3, milestone.stage)] : info.station;
    const sub = statusSubtext(phaseKey, state, Object.assign({}, info, { station }));
    const pill = el('span', { class: `pill pill-lg tone-${info.tone}` }, [
      el('span', { class: `sig ${info.sig}`.trim() }),
      info.label,
    ]);
    mount(statusBox, [
      el('div', { class: 'control-line' }, [pill]),
      el('div', { class: 'control-sub', text: sub }),
    ]);
    statusBox.setAttribute('aria-live', phaseKey === 'crashed' ? 'assertive' : 'polite');
    statusBox.setAttribute('aria-label', `服务器状态：${info.label}`);
  }

  function milestoneStations() {
    return MILESTONES.map((label, i) => {
      if (i < milestone.stage) return { label, state: 'done' };
      if (i === milestone.stage) return { label, state: 'current', detail: milestone.detail };
      return { label, state: 'todo' };
    });
  }

  function renderRail() {
    if (!state || state.phase !== 'starting') { clear(railBox); return; }
    const stepper = createStepper(milestoneStations(), { label: '启动里程碑' });
    const sameTooLong = Date.now() - stageSince > 240000;
    const hint = sameTooLong
      ? '这一步比平时久，可以看看下面的控制台有没有报错。'
      : `已用 ${clockOf(state)}。第一次启动通常 2–5 分钟，之后会快很多。`;
    mount(railBox, [
      el('div', { class: 'control-rail' }, [stepper.node]),
      el('div', { class: sameTooLong ? 'note note-warn' : 'control-hint' }, sameTooLong ? [icon('alert-triangle', 'i-sm'), el('span', { text: hint })] : hint),
    ]);
  }

  function actionKeyOf() {
    return [phaseKey, state && state.run_id, state && state.restart_at, resumeDone, phaseKey === 'stopping' ? sinceSeconds(state) : ''].join('|');
  }

  function renderActions() {
    const key = actionKeyOf();
    if (key === lastActionKey) return;
    lastActionKey = key;
    const defs = phaseActions(phaseKey, state);
    const buttons = defs.map((d) => el('button', {
      class: `btn btn-${d.variant === 'go' ? 'go' : d.variant} btn-lg`,
      type: 'button', text: d.label, disabled: !!d.disabled, title: d.hint || '',
      on: { click: () => onAction(d.key) },
    }));
    if (phaseKey === 'crashed') {
      buttons.push(el('button', {
        class: 'btn btn-secondary btn-lg', type: 'button',
        on: { click: () => exportDiagnostics() },
      }, [icon('stethoscope', 'i-lg'), '导出诊断包']));
    }
    if (phaseKey === 'stopping' && state && state.phase === 'stop_stalled') {
      buttons.push(el('button', {
        class: 'btn btn-danger-ghost btn-lg', type: 'button',
        on: { click: () => openForceStop() },
      }, [icon('bolt', 'i-lg'), '强制结束…']));
    }
    if (phaseKey === 'restarting' || (state && state.restart_at)) {
      buttons.push(el('button', {
        class: 'btn btn-secondary btn-lg', type: 'button', text: '取消自动重启',
        on: { click: () => doServer('/server/stop', '已取消自动重启', 'warning') },
      }));
    }
    const notes = [];
    if (phaseKey === 'stopped') notes.push('启动后朋友就能连进来。');
    if (phaseKey === 'running') notes.push('停止会先保存存档，再通知在线玩家并关服，大约需要 10–30 秒。');
    if (phaseKey === 'crashed') notes.push('先看看下面的提示，按提示处理后再启动。');
    if (phaseKey === 'busy') notes.push('正在维护，完成后可以继续操作服务器。');
    if (state && state.phase === 'stop_stalled') notes.push(`服务器 ${sinceSeconds(state)} 秒还没关掉，可能卡住了。`);

    const rows = [];
    if (buttons.length) rows.push(el('div', { class: 'control-actions' }, buttons));
    if (notes.length) rows.push(el('div', { class: 'control-note', text: notes.join(' ') }));
    if (showResume()) {
      rows.push(el('div', { class: 'note note-warn' }, [
        icon('alert-triangle', 'i-sm'),
        el('div', { class: 'grow' }, [
          el('div', { text: '服务器还开着，但自动保存可能没有恢复。' }),
          el('div', { class: 'field-help', text: '点右边可以立刻恢复自动保存，避免之后的世界改动写不进磁盘。' }),
        ]),
        el('button', {
          class: 'btn btn-secondary btn-sm', type: 'button', text: '恢复自动保存',
          on: { click: () => resumeSaves() },
        }),
      ]));
    }
    mount(actionBox, rows);
  }

  function showResume() {
    if (resumeDone || !state || !state.run_id) return false;
    return state.phase === 'running' && !!(state.error && state.error.code === 'SAVE_RESUME_FAILED');
  }

  async function resumeSaves() {
    try {
      const op = await api.post('/server/resume-saves', { run_id: state.run_id });
      resumeDone = true;
      lastActionKey = '';
      renderActions();
      toast('自动保存已恢复', { tone: 'green' });
      if (op && op.id) waitOperation(op.id).catch(() => {});
    } catch (err) { toast(err.message || '恢复自动保存失败', { tone: 'red' }); }
  }

  /* ─── 连接卡 ─── */
  function renderConn() {
    const port = serverPort(ctx.getConfig());
    const local = fmtAddr('127.0.0.1', port);
    const lan = state && (state.lan_ip || (state.platform && state.platform.lan_ip));
    const lanText = lan ? fmtAddr(lan, port) : '在右下角托盘菜单里查看';
    const rows = [
      connRow('同一台电脑', local, '复制本机地址'),
      connRow('同一个 Wi-Fi', lanText, lan ? '复制局域网地址' : null),
      el('div', { class: 'conn-row' }, [
        el('span', { class: 'conn-label', text: '外网朋友' }),
        el('span', { class: 'conn-value', text: '需要公网 IP 或内网穿透' }),
      ]),
    ];
    const help = el('div', { class: 'field-help', hidden: true, text: '外网朋友要连进来，需要你的网络有公网 IP 并做端口映射，或者使用内网穿透工具。这一步和开服器无关，可以搜索“内网穿透”了解。' });
    const toggle = el('button', {
      class: 'link-btn', type: 'button',
      on: { click: () => { help.hidden = !help.hidden; } },
    }, '这是什么？');
    mount(connBox, [...rows, el('div', { class: 'stack' }, [toggle, help])]);

    const max = playerCap(ctx.getConfig());
    const online = state && state.players && typeof state.players.online === 'number' ? state.players.online : null;
    mount(connFoot, [
      el('div', { class: 'row' }, [
        icon('users', 'i-sm'),
        el('span', { text: online != null ? `在线 ${online}/${max}` : `人数上限 ${max} 人` }),
      ]),
      online == null ? el('div', { class: 'field-help', text: '在线人数与名单本版本暂不显示，可以在服务器控制台输入 list 查看。' }) : null,
    ]);
  }

  function connRow(label, value, aria) {
    const btn = aria ? el('button', {
      class: 'btn btn-icon btn-ghost btn-sm', type: 'button', 'aria-label': aria,
      on: { click: () => copy(value) },
    }, icon('copy', 'i-sm')) : null;
    return el('div', { class: 'conn-row' }, [
      el('span', { class: 'conn-label', text: label }),
      el('span', { class: 'conn-value', text: value }),
      btn,
    ]);
  }

  async function copy(text) {
    try {
      await navigator.clipboard.writeText(text);
      toast('地址已复制，发给朋友就能连', { tone: 'green' });
    } catch { toast('这个浏览器不允许写剪贴板', { tone: 'amber' }); }
  }

  /* ─── 仪表（占位，本版本无实时采样） ─── */
  function renderGauges() {
    const heap = (ctx.getConfig() && ctx.getConfig().heap) || {};
    const alloc = heap.recommended_mib || (ctx.getConfig() && ctx.getConfig().settings.ram_mib) || 8192;
    mount(gauges, [
      gauge('memory', '内存', '—', `/ ${fmtMib(alloc)}`, '这是分给服务器的内存，不是整台电脑'),
      gauge('cpu', 'CPU', '—', '', '服务器进程占用（整台电脑 100% 为满）'),
      gauge('disk', '磁盘', '—', '', '服务器所在磁盘，备份也存在这里'),
    ]);
  }

  function gauge(iconName, name, big, unit, foot) {
    return el('section', { class: 'gauge col-4' }, [
      el('div', { class: 'gauge-head' }, [icon(iconName, 'i'), el('span', { text: name })]),
      el('div', { class: 'gauge-num' }, [el('span', { class: 'big', text: big }), unit ? el('span', { class: 'unit', text: unit }) : null]),
      el('div', { class: 'progress-track' }, [el('div', { class: 'progress-fill', vars: { width: '0%' } })]),
      el('div', { class: 'gauge-foot', text: `${foot} · 本版本不提供实时采样` }),
    ]);
  }

  /* ─── 报错卡区 ─── */
  function cardsKey() {
    return cards.map((c) => `${c.code}:${c.evidence_line_seq || ''}:${c.severity || ''}`).join(',');
  }

  function renderCards() {
    const key = cardsKey();
    if (key === lastCardsKey) return;
    lastCardsKey = key;
    const rank = { error: 0, warning: 1, info: 2 };
    const sorted = cards.slice().sort((a, b) => (rank[a.severity] != null ? rank[a.severity] : 1) - (rank[b.severity] != null ? rank[b.severity] : 1));
    const shown = sorted.slice(0, 3);
    const rest = sorted.slice(3);
    const extraBox = el('div', { class: 'stack', hidden: true }, rest.map((c) => renderCard(c)));
    const more = el('button', {
      class: 'link-btn', type: 'button',
      on: { click: () => { extraBox.hidden = !extraBox.hidden; } },
    }, `还有 ${rest.length} 条提示 ▾`);
    mount(errorBox, [
      ...shown.map((c) => renderCard(c)),
      rest.length ? more : null,
      rest.length ? extraBox : null,
    ]);
    errorBox.hidden = sorted.length === 0;
  }

  function renderCard(card) {
    const count = cards.filter((c) => c.code === card.code).length;
    return renderErrorCard(card, {
      count,
      onAction: (kind) => handleCardAction(kind),
      onEvidence: (seq) => focusEvidence(seq),
      onDismiss: (c) => { ctx.dismissCard(c.code); cards = ctx.getCards(); renderCards(); },
    });
  }

  function handleCardAction(kind) {
    if (kind === 'settings-port' || kind === 'settings-ram' || kind === 'settings') ctx.go('#/settings');
    else if (kind === 'update') ctx.go('#/update');
    else if (kind === 'backups') ctx.go('#/backups');
    else if (kind === 'setup-eula') ctx.go('#/setup/1');
    else if (kind === 'start') onAction('start');
    else if (kind === 'diagnostics') exportDiagnostics();
    else if (kind === 'console') openFullscreen();
  }

  /* ─── 服务器动作 ─── */
  function onlineCount() {
    if (state && state.players && typeof state.players.online === 'number') return state.players.online;
    return 0;
  }

  async function onAction(kind) {
    if (kind === 'start') {
      doServer('/server/start', '正在开服…', 'blue');
    } else if (kind === 'stop') {
      const n = onlineCount();
      if (n > 0) {
        const ok = await confirmModal({
          title: '现在停止吗？',
          body: el('div', { class: 'stack' }, [
            el('p', { text: `${n} 位玩家在线，停止后他们会被断开。存档会先保存，不会丢。` }),
          ]),
          confirmLabel: '停止服务器',
        });
        if (!ok) return;
      }
      doServer('/server/stop', '正在保存存档并关闭…', 'blue');
    } else if (kind === 'restart') {
      const n = onlineCount();
      if (n > 0) {
        const ok = await confirmModal({
          title: '现在重启吗？',
          body: el('div', { class: 'stack' }, [
            el('p', { text: `${n} 位玩家在线，重启时他们会掉线，大约 1–3 分钟后可以重新连进来。` }),
          ]),
          confirmLabel: '重启',
        });
        if (!ok) return;
      }
      doServer('/server/restart', '正在重启…', 'blue');
    }
  }

  async function doServer(path, message, tone) {
    try {
      await api.post(path, {});
      toast(message, { tone: tone || 'blue' });
    } catch (err) {
      toast(err.message || '操作没有成功', { tone: 'red' });
    }
  }

  function openForceStop() {
    if (!state || !state.run_id) return;
    api.post('/server/force-stop/prepare', { run_id: state.run_id }).then((prep) => {
      const note = el('div', { class: 'note note-warn' }, [
        icon('alert-triangle', 'i-sm'),
        el('div', { text: '强制结束会立刻关掉服务器进程，最近几分钟内没来得及保存的内容可能会丢失，极少数情况下可能损坏存档。' }),
      ]);
      const m = openModal({
        title: '要强制结束服务器吗？',
        icon: 'alert-triangle',
        iconClass: 'sig-amber',
        body: [
          el('p', { text: `正常关闭已经等了 ${sinceSeconds(state)} 秒还没完成。` }),
          note,
          el('div', { class: 'field-help', text: '强制结束后建议先到备份页确认最近一次备份。' }),
        ],
        initialFocus: 'cancel',
        closable: false,
        actions: [
          { label: '再等等', variant: 'secondary', onClick: (api2) => api2.close() },
          {
            label: '强制结束', variant: 'danger',
            onClick: async (api2) => {
              api2.close();
              try {
                await api.post('/server/force-stop', { run_id: state.run_id, confirm_token: prep.token });
                toast('服务器已强制结束。下次启动时如果有问题，可以到备份页回档。', { tone: 'amber', duration: 9000 });
              } catch (err) { toast(err.message || '强制结束失败', { tone: 'red' }); }
            },
          },
        ],
      });
      m.setClosable(false);
    }).catch((err) => toast(err.message || '无法准备强制结束', { tone: 'red' }));
  }

  async function exportDiagnostics() {
    try {
      toast('正在打包诊断包…', { tone: 'blue' });
      const op = await api.post('/diagnostics', {});
      const done = op.id ? await waitOperation(op.id) : op;
      if (done.status === 'succeeded' && done.result && done.result.download_id) {
        diagnosticsDownload(done.result.download_id);
        toast('诊断包已导出', { tone: 'green' });
      } else {
        toast('诊断包没有生成', { tone: 'red' });
      }
    } catch (err) { toast(err.message || '导出失败', { tone: 'red' }); }
  }

  function diagnosticsDownload(id) {
    const a = document.createElement('a');
    a.href = `/api/diagnostics/${encodeURIComponent(id)}/file`;
    a.download = `TrainTripWorld-诊断包-${stamp()}.zip`;
    document.body.appendChild(a); a.click(); a.remove();
  }

  function stamp() {
    const d = new Date();
    const p = (n) => String(n).padStart(2, '0');
    return `${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}-${p(d.getHours())}${p(d.getMinutes())}`;
  }

  /* ─── 控制台与全屏 ─── */
  function openFullscreen(seq) {
    if (full) return;
    full = makeConsole(false, true);
    document.body.appendChild(full.node);
    full.setLines(ctx.getConsoleLines());
    if (seq != null) full.jumpTo(seq);
  }

  function closeFullscreen() {
    if (!full) return;
    full.destroy();
    full = null;
  }

  function focusEvidence(seq) {
    if (!seq) return;
    if (!full) openFullscreen();
    if (full) setTimeout(() => full.jumpTo(seq), 120);
  }

  async function sendCommand(command) {
    if (command === 'stop') return onAction('stop');
    try {
      await api.post('/console/commands', { command });
    } catch (err) {
      toast(err.message || '指令没有发出去', { tone: 'red' });
    }
  }

  /* ─── 日志驱动里程碑 ─── */
  function onConsole(line) {
    if (!state || state.phase !== 'starting') return;
    const text = line.text || '';
    let stage = milestone.stage;
    let detail = milestone.detail;
    const mMods = text.match(/Loading (\d+) mods/i);
    if (/Starting minecraft server version|ModLauncher|neoforge/i.test(text)) stage = Math.max(stage, 1);
    if (mMods) { stage = Math.max(stage, 2); detail = `已加载 ${mMods[1]} 个模组`; }
    const mSpawn = text.match(/Preparing spawn area[: ]+(\d+)%/i);
    if (mSpawn) { stage = Math.max(stage, 2); detail = `生成出生点 ${mSpawn[1]}%`; }
    if (/Done \(|For help, type "help"/i.test(text)) { stage = 3; detail = ''; }
    if (stage !== milestone.stage) {
      milestone = { stage, detail };
      stageSince = Date.now();
      renderRail();
      renderStatus();
    } else if (detail !== milestone.detail) {
      milestone.detail = detail;
      renderRail();
    }
  }

  /* ─── 状态更新 ─── */
  function onState(next) {
    const prev = state;
    state = next;
    if (!state || !prev || state.run_id !== prev.run_id || !(state.error && state.error.code === 'SAVE_RESUME_FAILED')) {
      resumeDone = false;
    }
    if (state && state.phase === 'starting' && (!prev || prev.phase !== 'starting')) {
      milestone = { stage: 0, detail: '' };
      stageSince = Date.now();
    }
    if (uiPhase(state) === 'running' && prev && uiPhase(prev) === 'starting') {
      toast('服务器开好了！朋友现在可以连进来了', {
        tone: 'green', action: { label: '复制地址', onClick: () => copy(fmtAddr('127.0.0.1', serverPort(ctx.getConfig()))) },
      });
    }
    renderStatus();
    renderRail();
    renderActions();
    renderConn();
    syncConsole();
    cards = ctx.getCards();
    renderCards();
  }

  function syncConsole() {
    const now = !!(ctx.isConnected && ctx.isConnected());
    if (now === lastConnected || !consoleView) return;
    const first = lastConnected === null;
    lastConnected = now;
    if (first && now) return;
    consoleView.setConnected(now);
  }

  const offState = ctx.onState(onState);
  const offCards = ctx.onCards((list) => { cards = list; renderCards(); });
  const offConsole = ctx.registerConsole(onConsole);
  const offConfig = ctx.onConfig ? ctx.onConfig(() => { renderConn(); renderGauges(); }) : () => {};

  renderStatus();
  renderRail();
  renderActions();
  renderConn();
  renderGauges();
  renderCards();
  syncConsole();
  timer = setInterval(() => {
    if (destroyed || !state) return;
    renderStatus();
    if (phaseKey === 'starting') renderRail();
    if (actionKeyOf() !== lastActionKey) renderActions();
  }, 1000);

  return () => {
    destroyed = true;
    offState();
    offCards();
    offConsole();
    offConfig();
    clearInterval(timer);
    closeFullscreen();
    if (consoleView) consoleView.destroy();
    container.textContent = '';
  };
}
