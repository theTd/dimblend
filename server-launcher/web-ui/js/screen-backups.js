// 备份与安全回档（UI_SPEC §6.4/§7.5）：列表、立即备份、两步确认回档
import { el, icon, mount, fmtBytes, fmtFriendly, fmtFull } from './ui-kit.js';
import { api, waitOperation, unwrapOperationError } from './api-client.js';
import { createStepper } from './ui-stepper.js';
import { toast } from './ui-toast.js';
import { openModal } from './ui-modal.js';
import { uiPhase } from './state-model.js';

const STAGE_LABEL = {
  queued: '排队中', freeze: '保存存档', save_ack: '等待存档落盘', copy: '复制文件',
  archive: '压缩', restore: '恢复文件', finalize: '收尾', done: '完成',
};

export function mountBackups(container, ctx) {
  let items = [];
  let state = ctx.getState();
  let loading = true;
  let busyOp = null;
  let showAll = false;
  let destroyed = false;

  const page = el('div', {}, []);
  container.appendChild(page);

  const progressRow = el('div', { class: 'backup-progress', hidden: true });
  const listBox = el('div', {});
  const summary = el('div', { class: 'backup-summary' });
  const headBtn = el('button', { class: 'btn btn-primary', type: 'button' }, [icon('archive', 'i'), '立即备份']);
  const head = el('div', { class: 'backups-head' }, [
    el('div', {}, [
      el('h1', { class: 'page-title', text: '备份' }),
      el('p', { class: 'page-sub', text: '存档的“时光机”。出问题时，可以把世界恢复到之前某个时间点。' }),
    ]),
    headBtn,
  ]);

  const listCard = el('section', { class: 'card' }, [summary, progressRow, listBox]);
  page.appendChild(head);
  page.appendChild(el('div', { class: 'stack', vars: { gap: 'var(--space-4)' } }, [listCard]));

  headBtn.addEventListener('click', () => openCreate());

  load();

  async function load() {
    loading = true;
    renderList();
    try {
      const payload = await api.get('/backups');
      items = (payload.items || []).slice().sort((a, b) => new Date(b.created_at) - new Date(a.created_at));
      loading = false;
      render();
    } catch (err) {
      loading = false;
      mount(listBox, el('div', { class: 'empty' }, [
        el('div', { class: 'empty-icon' }, [icon('archive', 'i-lg')]),
        el('div', { class: 'empty-title', text: '备份列表读不出来' }),
        el('div', { class: 'empty-sub', text: err.message || '稍后再试一次。' }),
        el('button', { class: 'btn btn-secondary', type: 'button', text: '重试', on: { click: () => load() } }),
      ]));
    }
  }

  function render() {
    renderSummary();
    renderList();
    syncHead();
  }

  function renderSummary() {
    const total = items.reduce((s, b) => s + (b.size_bytes || 0), 0);
    const text = `共 ${items.length} 个备份 · 占用 ${fmtBytes(total)}`;
    summary.textContent = items.length ? text : '还没有备份';
    summary.hidden = loading || items.length === 0;
  }

  function syncHead() {
    const busy = isBusy();
    headBtn.disabled = busy || loading;
    headBtn.title = busy ? '正在备份或回档，完成后再试' : '';
  }

  function isBusy() {
    return !!busyOp || uiPhase(state) === 'busy';
  }

  function renderList() {
    if (loading) {
      mount(listBox, [
        el('div', { class: 'skel skel-line w100' }),
        el('div', { class: 'skel skel-line w100' }),
        el('div', { class: 'skel skel-line w80' }),
      ]);
      return;
    }
    if (!items.length) {
      mount(listBox, el('div', { class: 'empty' }, [
        el('div', { class: 'empty-icon' }, [icon('archive', 'i-lg')]),
        el('div', { class: 'empty-title', text: '还没有备份' }),
        el('div', { class: 'empty-sub', text: '建议在做大改动（比如造大型车站、更新整合包）之前，先点一下“立即备份”。' }),
        el('button', { class: 'btn btn-primary', type: 'button', text: '立即备份', on: { click: () => openCreate() } }),
      ]));
      return;
    }
    const shown = showAll ? items : items.slice(0, 50);
    const table = el('div', { class: 'table-wrap' }, [
      el('table', { class: 'table' }, [
        el('thead', {}, [el('tr', {}, [
          el('th', { text: '时间' }), el('th', { text: '类型' }), el('th', { class: 'right', text: '大小' }),
          el('th', { text: '备注' }), el('th', { text: '操作' }),
        ])]),
        el('tbody', {}, shown.map((b) => row(b))),
      ]),
    ]);
    mount(listBox, [
      table,
      items.length > 50 && !showAll ? el('div', { class: 'row', vars: { 'justify-content': 'center', padding: '12px 0' } }, [
        el('button', { class: 'link-btn', type: 'button', text: `显示全部 ${items.length} 个`, on: { click: () => { showAll = true; renderList(); } } }),
      ]) : null,
    ]);
  }

  function row(b) {
    const kind = b.kind === 'update'
      ? el('span', { class: 'badge badge-blue', text: '更新前自动' })
      : el('span', { class: 'badge', text: '存档备份' });
    const restore = el('button', {
      class: 'btn btn-secondary btn-sm', type: 'button', disabled: !b.restorable || isBusy(),
      title: b.restorable ? '' : '这个备份不能回档', on: { click: () => openRestore(b) },
    }, [icon('rewind', 'i-sm'), '安全回档…']);
    return el('tr', {}, [
      el('td', {}, [el('span', { title: fmtFull(b.created_at), text: fmtFriendly(b.created_at) })]),
      el('td', {}, [kind]),
      el('td', { class: 'right mono', text: fmtBytes(b.size_bytes) }),
      el('td', {}, [el('span', { class: b.label ? '' : 'cell-label', text: b.label || '—' })]),
      el('td', {}, [restore]),
    ]);
  }

  /* ─── 立即备份 ─── */
  function openCreate() {
    if (isBusy()) return;
    const input = el('input', { class: 'input', type: 'text', maxlength: '64', placeholder: '比如：装火车站之前' });
    const count = el('span', { class: 'field-count', text: '0/64' });
    input.addEventListener('input', () => { count.textContent = `${[...input.value].length}/64`; });
    const running = state && ['running', 'starting', 'saving_stop', 'stopping', 'stop_stalled'].includes(state.phase);
    const unstable = (ctx.getCards() || []).some((c) => c.code === 'BACKUP_UNSTABLE');
    const body = [
      el('div', { class: 'field' }, [
        el('label', { class: 'field-label', text: '备注（可选）' }),
        el('div', { class: 'row' }, [input, count]),
      ]),
      running ? el('div', { class: 'field-help', text: '服务器正在运行，会做热备份：先让游戏把存档写到硬盘，再复制，玩家不会掉线。' }) : null,
      unstable ? el('div', { class: 'note note-warn' }, [
        icon('alert-triangle', 'i-sm'),
        el('span', { text: '上次热备份不稳定。如果想更稳妥，可以先停服，再用“离线备份”方式。' }),
      ]) : null,
    ];
    const m = openModal({
      title: '立即备份',
      icon: 'archive',
      small: true,
      body,
      actions: [
        { label: '取消', variant: 'secondary', onClick: (api2) => api2.close() },
        {
          label: '开始备份', variant: 'primary',
          onClick: () => { m.close(); startBackup('auto', input.value.trim()); },
        },
      ],
    });
    setTimeout(() => input.focus(), 0);
  }

  async function startBackup(mode, label) {
    busyOp = { stage: 'queued', completed_bytes: 0, total_bytes: null };
    renderProgress();
    syncHead();
    renderList();
    try {
      const op = await api.post('/backups', { mode, label: label || undefined });
      busyOp = op;
      renderProgress();
      const done = await waitOperation(op.id, (u) => { busyOp = u; renderProgress(); });
      busyOp = null;
      progressRow.hidden = true;
      if (done.status === 'succeeded') {
        await load();
        const entry = (done.result && done.result.entry_id) || null;
        const found = entry ? items.find((b) => b.id === entry) : items[0];
        toast(`备份好了${found ? `（${fmtBytes(found.size_bytes)}）` : ''}`, { tone: 'green' });
      } else {
        const err = unwrapOperationError(done) || {};
        toast(err.message_zh || '备份没有完成', { tone: 'red' });
        mount(progressRow, el('div', { class: 'card', vars: { margin: '0' } }, [
          renderErrorCardLocal(err, mode, label),
        ]));
        progressRow.hidden = false;
      }
      render();
    } catch (err) {
      busyOp = null;
      progressRow.hidden = true;
      toast(err.message || '备份没有开始', { tone: 'red' });
      syncHead(); renderList();
    }
  }

  function renderErrorCardLocal(err, mode, label) {
    // 延迟导入避免循环；这里只需要一个带离线重试的提示块
    const card = el('div', { class: 'stack' }, [
      el('div', { class: 'dz-result is-error' }, [
        el('div', { class: 'dz-result-head' }, [icon('alert-octagon', 'i-lg'), el('div', { class: 'grow' }, [
          el('div', { class: 'dz-result-title', text: '备份没有完成' }),
          el('div', { class: 'field-help', text: err.message_zh || '可以再试一次。' }),
        ])]),
        el('div', { class: 'row' }, [
          el('button', { class: 'btn btn-secondary btn-sm', type: 'button', text: '再试一次', on: { click: () => startBackup(mode, label) } }),
          err.code === 'BACKUP_UNSTABLE' ? el('button', {
            class: 'btn btn-secondary btn-sm', type: 'button', text: '改用离线备份',
            disabled: !(state && ['stopped', 'crash_locked'].includes(state.phase)),
            title: state && state.phase !== 'stopped' ? '离线备份需要先停服' : '',
            on: { click: () => startBackup('offline', label) },
          }) : null,
        ]),
      ]),
    ]);
    return card;
  }

  function renderProgress() {
    if (!busyOp) { progressRow.hidden = true; return; }
    const stageText = STAGE_LABEL[busyOp.stage] || '正在备份';
    const pct = busyOp.total_bytes ? Math.min(100, Math.round(((busyOp.completed_bytes || 0) / busyOp.total_bytes) * 100)) : null;
    const indeterminate = busyOp.total_bytes == null;
    const fill = el('div', { class: 'progress-fill' + (indeterminate ? ' is-indeterminate' : ''), vars: { width: indeterminate ? '30%' : `${pct}%` } });
    mount(progressRow, el('div', { class: 'row', vars: { padding: '12px 16px' } }, [
      el('span', { class: 'spinner' }),
      el('div', { class: 'grow stack', vars: { gap: '4px' } }, [
        el('div', { class: 'card-title', text: '正在备份…' }),
        el('div', { class: 'progress-track' }, [fill]),
      ]),
      el('span', { class: 'cell-label', text: stageText }),
      el('span', { class: 'progress-value', text: busyOp.total_bytes ? `${fmtBytes(busyOp.completed_bytes || 0)} / ${fmtBytes(busyOp.total_bytes)}` : '' }),
    ]));
    progressRow.hidden = false;
  }

  /* ─── 安全回档 ─── */
  function openRestore(backup) {
    if (isBusy()) return;
    const when = fmtFriendly(backup.created_at);
    const online = state && state.players && typeof state.players.online === 'number' ? state.players.online : null;
    let phase = 1;
    let left = 3;
    let checked = false;
    let timer = null;
    const m = openModal({
      title: `回到 ${when} 的存档？`,
      icon: 'rewind',
      wide: true,
      initialFocus: 'cancel',
      body: [
        createStepper([
          { label: '停止服务器', state: 'todo' },
          { label: '自动备份当前存档', state: 'todo' },
          { label: `恢复到 ${when}`, state: 'todo' },
        ], { label: '回档步骤' }).node,
        el('p', { text: '系统会自动先停服并备份当前存档，再恢复到此时间点。' }),
        el('div', { class: 'note note-green' }, [icon('shield-check', 'i-sm'), el('span', { text: '你现在的存档不会丢：回档前会自动存一份“回档前自动”备份。如果回档后后悔了，可以再回档到那一份。' })]),
        el('div', { class: 'note note-warn' }, [icon('alert-triangle', 'i-sm'), el('span', { text: `${when} 之后的建造、物品和进度，在回档后的世界里都会消失。${online ? ` ${online} 位玩家在线，会被断开。` : ''}` })]),
        el('div', { class: 'field-help', text: `这个备份：${fmtBytes(backup.size_bytes)} · ${backup.kind === 'update' ? '更新前自动' : '存档备份'} · ${backup.label || '没有备注'}` }),
      ],
      actions: [
        { label: '取消', variant: 'secondary', onClick: (x) => x.close() },
        { label: '下一步', variant: 'primary', onClick: () => toStep2() },
      ],
      onClose: () => clearInterval(timer),
    });

    function toStep2() {
      if (phase !== 1) return;
      phase = 2;
      left = 3;
      m.setTitle('最后确认');
      m.setClosable(true);
      m.setBody(el('div', { class: 'stack' }, [
        el('p', { text: '最后确认一次。勾选下面的框以后，还需要等 3 秒才能真正点确认。' }),
        el('label', { class: 'check' }, [
          el('input', {
            type: 'checkbox',
            on: { change: (e) => { checked = e.target.checked; sync(); } },
          }),
          el('span', { text: `我明白：回档后 ${when} 之后的进度会消失（当前存档会先自动备份，可以再回来）。` }),
        ]),
      ]));
      sync();
      const back = m.foot.querySelector('[data-cancel="true"]');
      if (back) back.focus({ preventScroll: true });
      timer = setInterval(() => {
        left -= 1;
        if (left <= 0) { clearInterval(timer); timer = null; }
        sync();
      }, 1000);
    }

    function sync() {
      m.setActions([
        { label: '返回', variant: 'secondary', onClick: () => toStep1() },
        {
          label: left > 0 ? `确认回档（${left}）` : '确认回档',
          variant: 'danger',
          disabled: !checked || left > 0,
          onClick: () => { clearInterval(timer); timer = null; execute(backup, m); },
        },
      ]);
    }

    function toStep1() {
      phase = 1;
      clearInterval(timer); timer = null;
      m.setTitle(`回到 ${when} 的存档？`);
      m.setBody(m._step1Body || []);
      m.setActions([
        { label: '取消', variant: 'secondary', onClick: (x) => x.close() },
        { label: '下一步', variant: 'primary', onClick: () => toStep2() },
      ]);
    }
    m._step1Body = m.body ? Array.from(m.body.childNodes) : [];
  }

  async function execute(backup, m) {
    m.setClosable(false);
    m.setTitle('正在回档…');
    const railBox = el('div', {});
    const stageText = el('div', { class: 'field-help', text: '正在停止服务器…' });
    const fill = el('div', { class: 'progress-fill', vars: { width: '8%' } });
    const pctText = el('span', { class: 'progress-value' });
    mount(railBox, [createStepper([
      { label: '停止服务器', state: 'current' },
      { label: '自动备份当前存档', state: 'todo' },
      { label: `恢复到 ${fmtFriendly(backup.created_at)}`, state: 'todo' },
    ]).node]);
    m.setBody([
      railBox,
      el('div', { class: 'progress-meta' }, [el('span', { class: 'progress-stage', text: '正在回档' }), pctText]),
      el('div', { class: 'progress-track' }, [fill]),
      stageText,
      el('div', { class: 'field-help', text: '请不要关闭开服器程序。关掉这个网页没关系。' }),
    ]);
    m.setActions([]);

    function paint(op) {
      const stage = op.stage;
      const stageIdx = ['queued', 'freeze', 'save_ack'].includes(stage) ? 0 : ['copy', 'archive'].includes(stage) ? 1 : stage === 'restore' ? 2 : 3;
      mount(railBox, [createStepper([
        { label: '停止服务器', state: stageIdx > 0 ? 'done' : stageIdx === 0 ? 'current' : 'todo' },
        { label: '自动备份当前存档', state: stageIdx > 1 ? 'done' : stageIdx === 1 ? 'current' : 'todo' },
        { label: `恢复到 ${fmtFriendly(backup.created_at)}`, state: stageIdx > 2 ? 'done' : stageIdx === 2 ? 'current' : 'todo' },
      ]).node]);
      stageText.textContent = STAGE_LABEL[stage] || '正在回档';
      const pct = op.total_bytes ? Math.min(100, Math.round(((op.completed_bytes || 0) / op.total_bytes) * 100)) : 10 + stageIdx * 25;
      fill.style.width = `${pct}%`;
      pctText.textContent = op.total_bytes ? `${fmtBytes(op.completed_bytes || 0)} / ${fmtBytes(op.total_bytes)}` : '';
    }

    try {
      const created = await api.post(`/backups/${backup.id}/restore`, { confirm: true });
      const op = await waitOperation(created.id, paint);
      paint(op);
      if (op.status === 'succeeded') {
        m.setTitle('回档完成');
        m.setBody(el('div', { class: 'note note-green' }, [icon('check-circle', 'i-sm'), el('span', { text: `世界已经回到 ${fmtFriendly(backup.created_at)}。回档前的存档已保存为“回档前自动”备份（${fmtFriendly(new Date().toISOString())}）。` })]));
        m.setActions([
          { label: '稍后再说', variant: 'secondary', onClick: (x) => x.close() },
          {
            label: '启动服务器', variant: 'go',
            onClick: async (x) => {
              x.close();
              try { await api.post('/server/start', {}); toast('正在开服…', { tone: 'blue' }); }
              catch (err) { toast(err.message || '启动失败', { tone: 'red' }); }
            },
          },
        ]);
      } else {
        const err = unwrapOperationError(op) || {};
        const backupStage = ['freeze', 'copy', 'archive'].includes(op.stage);
        m.setTitle('回档没有完成');
        m.setBody(el('div', { class: 'note note-warn' }, [icon('alert-triangle', 'i-sm'), el('span', {
          text: backupStage
            ? '自动备份当前存档失败了，为了安全，回档已取消，存档没有任何改动。'
            : (err.message_zh || '回档没有完成。你回档前的存档已经备份好了，可以在备份页找到“回档前自动”那一份。'),
        })]));
        m.setActions([
          { label: '导出诊断包', variant: 'secondary', onClick: (x) => { x.close(); exportDiagnostics(); } },
          { label: '我知道了', variant: 'primary', onClick: (x) => x.close() },
        ]);
      }
      m.setClosable(true);
      load();
    } catch (err) {
      m.setTitle('回档没有完成');
      m.setBody(el('div', { class: 'note note-warn' }, [icon('alert-triangle', 'i-sm'), el('span', { text: err.message || '请求没有开始。' })]));
      m.setActions([{ label: '我知道了', variant: 'primary', onClick: (x) => x.close() }]);
      m.setClosable(true);
    }
  }

  async function exportDiagnostics() {
    try {
      toast('正在打包诊断包…', { tone: 'blue' });
      const op = await api.post('/diagnostics', {});
      const done = await waitOperation(op.id);
      if (done.status === 'succeeded' && done.result && done.result.download_id) {
        const a = document.createElement('a');
        a.href = `/api/diagnostics/${encodeURIComponent(done.result.download_id)}/file`;
        a.download = `TrainTripWorld-诊断包-${stamp()}.zip`;
        document.body.appendChild(a); a.click(); a.remove();
        toast('诊断包已导出', { tone: 'green' });
      } else {
        toast('诊断包没有生成', { tone: 'red' });
      }
    } catch (err) { toast(err.message || '导出失败', { tone: 'red' }); }
  }

  function stamp() {
    const d = new Date();
    const p = (n) => String(n).padStart(2, '0');
    return `${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}-${p(d.getHours())}${p(d.getMinutes())}`;
  }

  const offState = ctx.onState((s) => { state = s; syncHead(); renderList(); });

  render();

  return () => {
    destroyed = true;
    offState();
    container.textContent = '';
  };
}
