// 设置（UI_SPEC §6.3）：基本信息 / 联机 / 玩法 / 性能 / 稳定性 / 远程只读 / 锁定项 / 保存栏
import { el, icon, clear, mount, fmtMib } from './ui-kit.js';
import { api } from './api-client.js';
import { createRamSlider } from './ui-ram-slider.js';
import { toast } from './ui-toast.js';
import { confirmModal } from './ui-modal.js';
import { serverPort, fmtAddr } from './state-model.js';

export function mountSettings(container, ctx) {
  const initial = snapshot(ctx.getConfig());
  const form = Object.assign({}, initial);
  let revision = ctx.getConfig() ? ctx.getConfig().revision : 0;
  let dirtyCount = 0;
  let saving = false;
  let destroyed = false;
  const errors = new Map();

  const savebar = el('div', { class: 'savebar', hidden: true });
  const page = el('div', { class: 'settings-layout' });
  const header = el('div', {}, [
    el('h1', { class: 'page-title', text: '设置' }),
    el('p', { class: 'page-sub', text: '改完记得点保存。带“重启后生效”标记的项，要重启服务器才会生效。' }),
  ]);
  container.appendChild(page);

  function snapshot(cfg) {
    if (!cfg) return { motd: 'TrainTripWorld', max_players: 20, server_port: 25565, online_mode: true, difficulty: 'normal', view_distance: 8, simulation_distance: 6, ram_mib: 4096, auto_restart: false };
    const g = cfg.settings.game;
    return {
      motd: g.motd, max_players: g.max_players, server_port: g.server_port, online_mode: g.online_mode,
      difficulty: g.difficulty, view_distance: g.view_distance, simulation_distance: g.simulation_distance,
      ram_mib: cfg.settings.ram_mib, auto_restart: cfg.settings.auto_restart,
    };
  }

  const motdInput = el('input', { class: 'input', type: 'text', maxlength: '59', value: form.motd });
  const motdCount = el('span', { class: 'field-count', text: `${[...form.motd].length}/59` });
  const motdPreview = el('div', { class: 'motd-preview', text: form.motd });
  const maxInput = el('input', { class: 'input', type: 'number', min: '1', max: '100', value: String(form.max_players) });
  const portInput = el('input', { class: 'input', type: 'number', min: '1', max: '65535', value: String(form.server_port), vars: { width: '160px' } });
  const portHint = el('div', { class: 'port-hint' });
  const onlineYes = radioCard('online-mode', '正版验证（推荐）', '每个人都要用正版 Minecraft 账号登录才能进。可以防止别人冒充你的名字。');
  const onlineNo = radioCard('online-mode', '离线联机', '不检查正版账号，离线启动器也能进。适合朋友没有正版的情况。');
  const offlineWarn = el('div', { class: 'note note-warn' }, [
    icon('alert-triangle', 'i-sm'),
    el('span', { text: '离线模式下，任何人都能用任意名字进服、冒充别人（包括冒充管理员）。建议同时在控制台用 whitelist add 添加名单。' }),
  ]);
  const diffSeg = el('div', { class: 'seg', role: 'radiogroup', 'aria-label': '难度' });
  const diffButtons = [['peaceful', '和平'], ['easy', '简单'], ['normal', '普通'], ['hard', '困难']].map(([value, label]) => {
    const b = el('button', { type: 'button', role: 'radio', 'aria-checked': form.difficulty === value ? 'true' : 'false', text: label });
    b.addEventListener('click', () => { form.difficulty = value; syncDiff(); markDirty(); });
    diffSeg.appendChild(b);
    return [value, b];
  });
  const autoToggle = el('button', { class: 'toggle', type: 'button', role: 'switch', 'aria-checked': form.auto_restart ? 'true' : 'false' });
  const autoState = el('span', { class: 'toggle-state' });
  const viewRange = rangeField({ min: 2, max: 16, value: form.view_distance, unit: '格区块', bands: [[6, '省资源'], [10, '推荐'], [16, '更远但更卡']], onInput: (v) => { form.view_distance = v; markDirty(); } });
  const simRange = rangeField({ min: 2, max: 12, value: form.simulation_distance, unit: '格区块', bands: [[6, '省资源'], [8, '推荐'], [12, '更远但更卡']], onInput: (v) => { form.simulation_distance = v; markDirty(); } });
  const heap = (ctx.getConfig() && ctx.getConfig().heap) || {
    min_mib: 4096, max_mib: 8192, recommended_mib: 4096, available_allowance_mib: 8192, step_mib: 256,
  };
  const ram = createRamSlider({
    heap, value: form.ram_mib,
    onChange: (v) => { form.ram_mib = v; markDirty(); },
  });
  // 主机内存比配置里存的少时滑块会被夹住（甚至不可用），表单值跟着滑块走。
  form.ram_mib = ram.getValue();

  const javaPath = el('div', { class: 'field-help', text: '正在读取 Java 路径…', vars: { 'overflow-wrap': 'anywhere' } });
  const javaHint = el('div', { class: 'field-help', text: '停服后才能重新检测 Java。', hidden: true });
  const javaProbe = el('button', {
    class: 'btn btn-ghost btn-sm', type: 'button', text: '重新检测 Java', disabled: true,
    on: { click: () => detectJava() },
  });
  let javaLoaded = false;
  let javaProbing = false;

  function javaDetectAvailable() {
    const s = ctx.getState ? ctx.getState() : null;
    return !!s && (s.phase === 'stopped' || s.phase === 'crash_locked');
  }

  function syncJavaProbe() {
    if (destroyed) return;
    const available = javaDetectAvailable();
    javaProbe.disabled = javaProbing || !javaLoaded || !available;
    javaHint.hidden = available || !(ctx.getState && ctx.getState());
  }

  function showJava(java) {
    if (destroyed) return;
    const version = java.major == null ? '版本待检测' : 'Java ' + java.major;
    const probe = java.usable == null ? version : version + (java.usable ? '（检测通过）' : '（检测未通过）');
    javaPath.textContent = probe + ' · ' + (java.path || '尚未配置路径');
    javaLoaded = true;
    syncJavaProbe();
  }

  async function detectJava() {
    if (javaProbing || javaProbe.disabled) return;
    javaProbing = true;
    javaProbe.textContent = '正在检测 Java…';
    syncJavaProbe();
    try {
      showJava(await api.post('/config/java', {}));
      const cfg = await api.get('/config');
      if (destroyed) return;
      if (JSON.stringify(snapshot(cfg)) === JSON.stringify(initial)) {
        revision = cfg.revision;
        ctx.setConfig(cfg);
      }
      toast('已检测到 64 位 Java 21', { tone: 'green' });
    } catch (error) {
      if (!destroyed) toast(error.message || 'Java 检测失败', { tone: 'red' });
      await api.get('/config/java').then(showJava).catch(() => {});
    } finally {
      javaProbing = false;
      javaProbe.textContent = '重新检测 Java';
      syncJavaProbe();
    }
  }

  function radioCard(name, title, desc) {
    return el('label', { class: 'radio-card', 'aria-checked': 'false' }, [
      el('input', { type: 'radio', name }),
      el('span', {}, [el('span', { class: 'radio-card-title', text: title }), el('span', { class: 'radio-card-desc', text: desc })]),
    ]);
  }

  function syncOnline() {
    onlineYes.setAttribute('aria-checked', form.online_mode ? 'true' : 'false');
    onlineNo.setAttribute('aria-checked', form.online_mode ? 'false' : 'true');
    onlineYes.querySelector('input').checked = form.online_mode;
    onlineNo.querySelector('input').checked = !form.online_mode;
    offlineWarn.hidden = form.online_mode;
  }
  onlineYes.addEventListener('click', (e) => { e.preventDefault(); form.online_mode = true; syncOnline(); markDirty(); });
  onlineNo.addEventListener('click', (e) => { e.preventDefault(); form.online_mode = false; syncOnline(); markDirty(); });
  offlineWarn.hidden = true;

  function syncDiff() {
    diffButtons.forEach(([value, b]) => b.setAttribute('aria-checked', form.difficulty === value ? 'true' : 'false'));
  }
  syncDiff();
  syncOnline();

  motdInput.addEventListener('input', () => {
    form.motd = motdInput.value;
    motdCount.textContent = `${[...form.motd].length}/59`;
    motdPreview.textContent = form.motd || '（空）';
    markDirty();
  });
  maxInput.addEventListener('input', () => { form.max_players = Number(maxInput.value); markDirty(); });
  portInput.addEventListener('input', () => { form.server_port = Number(portInput.value); renderPortHint(); markDirty(); });

  autoToggle.addEventListener('click', () => {
    form.auto_restart = !form.auto_restart;
    autoToggle.setAttribute('aria-checked', form.auto_restart ? 'true' : 'false');
    autoState.textContent = form.auto_restart ? '已开启' : '已关闭';
    markDirty();
  });
  autoToggle.setAttribute('aria-checked', form.auto_restart ? 'true' : 'false');
  autoState.textContent = form.auto_restart ? '已开启' : '已关闭';

  function renderPortHint() {
    const lan = lanHost();
    const p = form.server_port;
    const shown = lan ? fmtAddr(lan, p) : (p === 25565 ? '这台电脑的局域网地址' : `这台电脑的局域网地址:${p}`);
    const text = `朋友连接时填：${shown}${p === 25565 && lan ? '（默认端口可以不写）' : ''}`;
    mount(portHint, [
      el('span', { text }),
      lan ? el('button', {
        class: 'btn btn-icon btn-ghost btn-sm', type: 'button', 'aria-label': '复制连接地址',
        on: { click: () => copy(shown) },
      }, icon('copy', 'i-sm')) : null,
    ]);
  }

  function lanHost() {
    const s = ctx.getState();
    return (s && (s.lan_ip || (s.platform && s.platform.lan_ip))) || null;
  }

  function markDirty() {
    const now = snapshotFromForm();
    dirtyCount = Object.keys(initial).filter((k) => String(now[k]) !== String(initial[k])).length;
    savebar.hidden = dirtyCount === 0;
    if (!dirtyCount) {
      savebar.classList.remove('is-error');
      mount(savebar, []);
    } else {
      renderSavebar();
    }
    if (ctx.setUnsaved) ctx.setUnsaved(dirtyCount > 0, { save: () => save(), discard: revert });
  }

  function snapshotFromForm() {
    return {
      motd: motdInput.value, max_players: Number(maxInput.value) || 0, server_port: Number(portInput.value) || 0,
      online_mode: form.online_mode, difficulty: form.difficulty, view_distance: form.view_distance,
      simulation_distance: form.simulation_distance, ram_mib: ram.getValue(), auto_restart: form.auto_restart,
    };
  }

  function ramBlocked() { return ram.getValue() == null; }

  function renderSavebar() {
    const blocked = ramBlocked();
    let message = `你改了 ${dirtyCount} 项设置`;
    if (blocked) message = '这台电脑现在分不出 4096 MiB 内存，先关掉占内存的程序或换一台电脑，才能保存。';
    else if (errors.size) message = `有 ${errors.size} 项需要修改`;
    const msg = el('span', { class: 'savebar-text', text: message });
    if (errors.size || blocked) msg.classList.add('is-error');
    mount(savebar, [
      msg,
      el('button', { class: 'btn btn-ghost', type: 'button', text: '撤销修改', on: { click: () => revert() } }),
      el('button', { class: 'btn btn-primary', type: 'button', text: saving ? '正在保存…' : '保存设置', disabled: saving || blocked, on: { click: () => save() } }),
    ]);
  }

  function validate() {
    errors.clear();
    if (!Number.isInteger(form.server_port) || !(form.server_port >= 1 && form.server_port <= 65535)) errors.set('port', '端口要是 1 到 65535 之间的整数');
    const chars = [...motdInput.value].length;
    if (chars > 59) errors.set('motd', '服务器名称最多 59 个字符');
    if (!(form.max_players >= 1 && form.max_players <= 100)) errors.set('max', '最多玩家数要是 1 到 100 之间的整数');
    portInput.classList.toggle('is-invalid', errors.has('port'));
    motdInput.classList.toggle('is-invalid', errors.has('motd'));
    maxInput.classList.toggle('is-invalid', errors.has('max'));
    return errors.size === 0;
  }

  async function save() {
    if (saving) return;
    if (ramBlocked()) {
      toast('这台电脑现在分不出 4096 MiB 内存，暂时不能保存设置', { tone: 'amber' });
      return;
    }
    if (!validate()) {
      renderSavebar();
      const map = { port: portInput, motd: motdInput, max: maxInput };
      const first = [...errors.keys()][0];
      if (map[first]) { map[first].focus(); map[first].scrollIntoView({ block: 'center' }); }
      return;
    }
    saving = true;
    renderSavebar();
    const s = snapshotFromForm();
    const settings = {
      game: {
        server_port: s.server_port, motd: s.motd, max_players: s.max_players,
        view_distance: s.view_distance, simulation_distance: s.simulation_distance,
        difficulty: s.difficulty, online_mode: s.online_mode,
      },
      ram_mib: s.ram_mib, auto_restart: s.auto_restart,
    };
    try {
      const cfg = await api.patch('/config', { revision, settings });
      revision = cfg.revision;
      ctx.setConfig(cfg);
      Object.assign(initial, snapshot(cfg));
      saving = false;
      dirtyCount = 0;
      errors.clear();
      savebar.hidden = true;
      if (ctx.setUnsaved) ctx.setUnsaved(false, null);
      if (cfg.restart_required) {
        toast('设置已保存', { tone: 'green', action: { label: '现在重启', onClick: () => restartNow() } });
      } else {
        toast(ctx.getState() && ctx.getState().phase === 'running' ? '设置已保存，正在生效' : '设置已保存，下次启动时生效', { tone: 'green' });
      }
      markDirty();
    } catch (err) {
      saving = false;
      renderSavebar();
      const invalidField = err.details && err.details.field;
      if (invalidField === 'server_port') { portInput.classList.add('is-invalid'); errors.set('port', '这个端口被别的程序占用了，换一个，比如 25566'); }
      if (err.details && err.details.current_revision != null) revision = err.details.current_revision;
      renderSavebar();
      toast(err.message || '保存失败了', { tone: 'red' });
    }
  }

  async function restartNow() {
    try {
      await api.post('/server/restart', {});
      toast('正在重启…', { tone: 'blue' });
    } catch (err) { toast(err.message || '重启失败', { tone: 'red' }); }
  }

  function revert() {
    Object.assign(form, initial);
    motdInput.value = initial.motd; maxInput.value = String(initial.max_players);
    portInput.value = String(initial.server_port); viewRange.set(initial.view_distance);
    simRange.set(initial.simulation_distance); ram.setValue(initial.ram_mib);
    form.ram_mib = ram.getValue();
    autoToggle.setAttribute('aria-checked', initial.auto_restart ? 'true' : 'false');
    autoState.textContent = initial.auto_restart ? '已开启' : '已关闭';
    form.online_mode = initial.online_mode; syncOnline(); syncDiff(); renderPortHint();
    motdCount.textContent = `${[...initial.motd].length}/59`;
    motdPreview.textContent = initial.motd;
    errors.clear();
    portInput.classList.remove('is-invalid'); motdInput.classList.remove('is-invalid'); maxInput.classList.remove('is-invalid');
    dirtyCount = 0;
    savebar.hidden = true;
    mount(savebar, []);
    if (ctx.setUnsaved) ctx.setUnsaved(false, null);
  }

  function cards() {
    renderPortHint();
    return [
      card('基本信息', [
        field('服务器名称', [el('div', { class: 'row' }, [motdInput, motdCount])], '朋友在服务器列表里看到的名字。', motdPreview),
        field('最多玩家数', [el('div', { class: 'input-wrap' }, [maxInput, el('span', { class: 'input-suffix', text: '人' })])], '同时在线的人数上限。人越多越吃内存，20 人以内比较稳。'),
      ]),
      card('联机方式', [
        field('端口', [el('div', { class: 'row' }, [portInput, badge('重启后生效')])], '不懂就保持 25565。同一台电脑开多个服务器时，才需要改成不同的数字。', portHint),
        field('正版验证', [el('div', { class: 'row' }, [badge('重启后生效')]), el('div', { class: 'radio-cards' }, [onlineYes, onlineNo]), offlineWarn], ''),
      ]),
      card('玩法', [
        field('难度', [diffSeg], '和平模式不会刷怪。保存后下次启动生效（运行中的服务器不会立刻改变）。'),
      ]),
      card('性能', [
        field('视距', [badge('重启后生效'), viewRange.node], '玩家能看多远。调高会明显增加内存和 CPU 占用。'),
        field('模拟距离', [badge('重启后生效'), simRange.node], '离玩家多远的机器、作物、生物还在运转。列车跑远了停下来，多半跟这个有关；调高会更卡。'),
        field('给服务器的内存', [badge('重启后生效'), ram.node], '这是专门留给服务器的内存。不是越大越好——超过推荐值以后，服务器不会更快，反而会挤占电脑自己用的内存。'),
      ]),
      ...(ctx.mode === 'local' ? [card('Java 运行环境', [javaPath, javaProbe, javaHint])] : []),
      card('稳定性', [
        el('div', { class: 'field' }, [
          el('div', { class: 'row', vars: { 'justify-content': 'space-between' } }, [
            el('span', { class: 'field-label', text: '崩溃后自动重启' }),
            el('div', { class: 'row' }, [autoToggle, autoState]),
          ]),
          el('div', { class: 'field-help', text: '服务器意外关闭时，30 秒后自动重新启动。如果 10 分钟内连续崩溃 3 次，就不再自动重启，并在总览页提醒你。（次数和时间以后端实际策略为准）' }),
        ]),
      ]),
      remoteCard(),
    ];
  }

  function card(title, children) {
    return el('section', { class: 'card' }, [
      el('div', { class: 'card-head' }, [el('div', { class: 'card-title', text: title })]),
      el('div', { class: 'form-col' }, children),
    ]);
  }

  function field(label, controls, help, extra) {
    const nodes = (Array.isArray(controls) ? controls : [controls]).filter(Boolean);
    const badges = nodes.filter((n) => n.classList && n.classList.contains('badge-restart'));
    const rest = nodes.filter((n) => !(n.classList && n.classList.contains('badge-restart')));
    return el('div', { class: 'field setting-field' }, [
      el('div', { class: 'field-label' }, [el('span', { text: label }), ...badges]),
      ...rest,
      help ? el('div', { class: 'field-help', text: help }) : null,
      extra || null,
    ]);
  }

  function badge(text) { return el('span', { class: 'badge-restart', text }); }

  function remoteCard() {
    const session = ctx.getSession ? ctx.getSession() : null;
    const remote = session && session.mode === 'remote';
    if (!remote) {
      return card('远程管理', [
        el('div', { class: 'field' }, [
          el('div', { class: 'row', vars: { 'justify-content': 'space-between' } }, [
            el('span', { class: 'field-label', text: '允许其它电脑或手机打开这个管理页' }),
            el('button', { class: 'toggle', type: 'button', role: 'switch', 'aria-checked': 'false', disabled: true, 'aria-label': '远程管理开关（本版本只读）' }),
          ]),
          el('div', { class: 'field-help', text: '需要远程管理时，在服务器电脑上以 --remote 启动。连接地址和首次设置码会显示在终端。' }),
        ]),
      ]);
    }
    const addr = location.host;
    const row = el('div', { class: 'conn-row' }, [
      el('span', { class: 'conn-label', text: '访问地址' }),
      el('span', { class: 'conn-value', text: `https://${addr}` }),
      el('button', {
        class: 'btn btn-icon btn-ghost btn-sm', type: 'button', 'aria-label': '复制远程访问地址',
        on: { click: () => copy(`https://${addr}`) },
      }, icon('copy', 'i-sm')),
    ]);
    return card('远程管理', [
      el('div', { class: 'field' }, [
        el('div', { class: 'field-label', text: '允许其它电脑或手机打开这个管理页' }),
        el('div', { class: 'note note-green' }, [icon('shield-check', 'i-sm'), el('span', { text: '远程管理已开启（HTTPS）。在服务器电脑上使用 --reset-password 重置密码。' })]),
      ]),
      row,
      el('div', { class: 'row' }, [
        el('span', { class: 'field-help', text: '管理密码：已设置' }),
        el('span', { class: 'grow' }),
        el('button', { class: 'btn btn-secondary btn-sm', type: 'button', text: '退出登录', on: { click: () => logout() } }),
      ]),
    ]);
  }

  async function logout() {
    try {
      await api.post('/auth/logout', {});
    } catch { /* 已失效也继续跳转 */ }
    if (ctx.onLoggedOut) ctx.onLoggedOut();
  }

  function lockedCard() {
    const locked = (ctx.getConfig() && ctx.getConfig().locked) || {};
    const items = [
      ['level-type', locked.level_type || 'dimblend:rotating', 'TrainTripWorld 专用的世界地形。'],
      ['allow-flight', String(locked.allow_flight !== false), '坐列车、飞行器时不会被当成作弊踢出去。'],
      ['max-tick-time', String(locked.max_tick_time || 120000), '生成大片地形时不会被误判为卡死而自动关服。'],
      ['spawn-protection', String(locked.spawn_protection != null ? locked.spawn_protection : 0), '出生点附近大家都能正常建造。'],
    ];
    return el('div', { class: 'lockcard' }, [
      el('div', { class: 'lockcard-head' }, [
        icon('lock', 'i'),
        el('div', { class: 'lockcard-title', text: '已自动锁定整合包保护项' }),
        el('span', { class: 'badge badge-green', text: '无需设置' }),
        el('button', { class: 'btn btn-ghost btn-sm', type: 'button', text: '应用锁定值', on: { click: () => applyLocked() } }),
      ]),
      el('div', { class: 'field-help', text: '这些是 TrainTripWorld 正常运行必须的设置，开服器每次启动都会自动设好，所以这里不能改，也不用担心改坏。' }),
      el('div', { class: 'lock-grid' }, items.map(([key, value, desc]) => el('div', { class: 'kv-item' }, [
        el('div', { class: 'kv-key', text: `${key}=${value}` }),
        el('div', { class: 'kv-desc', text: desc }),
      ]))),
    ]);
  }

  async function applyLocked() {
    const ok = await confirmModal({
      title: '应用锁定值？',
      body: el('p', { text: '会把上面四项保护设置重新写回服务器配置。只有启动时报保护项错误时才需要这样做。' }),
      confirmLabel: '应用',
    });
    if (!ok) return;
    await save();
  }

  async function copy(text) {
    try { await navigator.clipboard.writeText(text); toast('地址已复制', { tone: 'green' }); }
    catch { toast('这个浏览器不允许写剪贴板', { tone: 'amber' }); }
  }

  function onKey(e) {
    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 's') {
      e.preventDefault();
      if (dirtyCount) save();
    }
  }
  document.addEventListener('keydown', onKey);
  const offState = ctx.onState ? ctx.onState(() => syncJavaProbe()) : null;
  mount(page, [header, ...cards(), lockedCard(), savebar]);
  if (ctx.mode === 'local') {
    api.get('/config/java').then(showJava).catch((error) => {
      if (!destroyed) javaPath.textContent = error.message || 'Java 路径读取失败';
    });
    syncJavaProbe();
  }
  renderPortHint();

  return () => {
    destroyed = true;
    document.removeEventListener('keydown', onKey);
    if (offState) offState();
    if (ctx.setUnsaved) ctx.setUnsaved(false, null);
    container.textContent = '';
  };
}

/* ─── 通用滑块（视距 / 模拟距离） ─── */
function rangeField(cfg) {
  const input = el('input', {
    class: 'slider', type: 'range', min: String(cfg.min), max: String(cfg.max), step: '1', value: String(cfg.value),
    'aria-label': cfg.unit,
  });
  const fill = el('div', { class: 'slider-fill-bar' });
  const read = el('span', { class: 'big', text: String(cfg.value) });
  const readUnit = el('span', { class: 'unit', text: cfg.unit });
  const scale = el('div', { class: 'slider-scale', text: '' });
  const wrap = el('div', { class: 'slider-fill' }, [
    el('div', { class: 'slider-fill-track' }),
    fill,
    input,
  ]);
  const node = el('div', { class: 'stack', vars: { gap: 'var(--space-2)' } }, [
    el('div', { class: 'slider-read' }, [read, readUnit]),
    wrap,
    scale,
  ]);
  function paint() {
    const v = Number(input.value);
    const pct = ((v - cfg.min) / (cfg.max - cfg.min)) * 100;
    fill.style.width = `${pct}%`;
    read.textContent = String(v);
    mount(scale, (cfg.bands || []).map(([to, label]) => el('span', { class: v <= to ? 'is-on' : '', text: label })));
    scale.classList.add('slider-scale');
  }
  input.addEventListener('input', () => { paint(); cfg.onInput(Number(input.value)); });
  paint();
  return {
    node,
    get value() { return Number(input.value); },
    set(v) { input.value = String(v); paint(); },
  };
}
