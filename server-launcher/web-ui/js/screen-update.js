// 更新与排障（UI_SPEC §6.5）：离线拖放更新、预览、执行轨道、诊断包、版本、FAQ
import { el, icon, mount, fmtBytes, shortSha } from './ui-kit.js';
import { api, downloadUrl, putPlanFile, waitOperation, sleep, unwrapOperationError, operationApiError } from './api-client.js';
import { createStepper } from './ui-stepper.js';
import { createDropzone } from './ui-dropzone.js';
import { buildHints, collectEntry, collectFiles } from './import-preflight.js';
import { toast } from './ui-toast.js';
import { openModal } from './ui-modal.js';

const UPDATE_STAGES = { queued: 0, exit_wait: 0, save_ack: 0, freeze: 1, pre_snapshot: 1, copy: 1, archive: 1, applying: 2, boot: 3, finalize: 3, done: 3 };

export function mountUpdate(container, ctx) {
  let state = ctx.getState();
  let plan = null;
  let hints = null;
  let busy = null;
  let abort = null;
  let disposed = false;
  let autoStart = !(state && ['stopped', 'crash_locked'].includes(state.phase));

  const page = el('div', { class: 'stack', vars: { gap: 'var(--space-6)' } });
  container.appendChild(page);

  const updateCard = el('section', { class: 'card' });
  const diagCard = el('section', { class: 'card' });
  const versionCard = el('section', { class: 'card' });
  const faqCard = el('section', { class: 'card' });

  page.appendChild(el('div', {}, [
    el('h1', { class: 'page-title', text: '更新与排障' }),
    el('p', { class: 'page-sub', text: '升级整合包、导出诊断包给作者看，都在这里。' }),
  ]));
  page.append(updateCard, diagCard, versionCard, faqCard);

  renderUpdate();
  renderDiag();
  renderVersion();
  renderFaq();
  if (ctx.initialPlanId) {
    const id = ctx.initialPlanId;
    ctx.initialPlanId = null;
    loadPlan(id);
  }

  function renderUpdate() {
    const dropzone = createDropzone({
      kind: 'update',
      local: ctx.mode === 'local',
      desktop: ctx.desktop,
      method: 'client',
      onPickFolder: ctx.desktop ? () => pickNative('folder') : null,
      onPickZip: ctx.desktop ? () => pickNative('zip') : null,
      onEntry: async (entry) => {
        const files = [];
        try {
          await collectEntry(entry, '', files);
          await startTree(files);
        } catch (err) { toast(err.message || '无法读取这个文件夹', { tone: 'red' }); }
      },
      onTreeFiles: (files) => startTree(collectFiles(files)),
      onZip: (file) => uploadZip(file),
      onPath: (path) => startPath(path),
    });
    const area = el('div', {});
    mount(updateCard, [
      el('div', { class: 'card-head' }, [
        el('div', {}, [
          el('div', { class: 'card-title', text: '更新整合包' }),
          el('div', { class: 'card-sub', text: '把新版本的客户端文件夹/.zip，或者作者发的服务器更新包 .zip 拖进来。开服器会先告诉你要改哪些文件，你确认后才会动手。' }),
        ]),
        el('span', { class: 'badge badge-green' }, [icon('shield-check', 'i-sm'), '绝不触碰 world 存档与配置']),
      ]),
      dropzone.node,
      area,
    ]);
    if (busy) {
      dropzone.setBusy({ ...busy, onCancel: abort ? () => abort.abort() : null });
    } else if (plan) renderPlan(area, dropzone);
  }

  function pickNative(kind) {
    (async () => {
      try {
        const op = await api.post('/import/pick', { mode: 'update', kind });
        toast('请在弹出的窗口里选择…', { tone: 'blue' });
        const done = await waitOperation(op.id);
        if (done.status === 'cancelled') { toast('你取消了选择', { tone: 'blue' }); return; }
        if (done.status === 'failed') throw operationApiError(done, '打开选择框失败');
        const id = done.result && done.result.plan_id;
        if (!id) throw new Error('没有拿到导入计划');
        await loadPlan(id);
      } catch (err) { toast(err.message || '导入失败', { tone: 'red' }); }
    })();
  }

  async function startPath(path) {
    try {
      setBusy('正在读取文件夹…', true);
      const op = await api.post('/import/plan', { mode: 'update', source: { kind: 'local_path', path } });
      const id = await planIdOf(op);
      await loadPlan(id);
    } catch (err) { clearBusy(); toast(err.message || '这个路径用不了', { tone: 'red' }); }
  }

  async function startTree(files) {
    if (!files.length) { toast('没有读到文件', { tone: 'red' }); return; }
    abort = new AbortController();
    try {
      const payload = await buildHints(files, { onProgress: (d, t) => setBusy('正在识别更新包…', true, `${d}/${t}`) });
      hints = payload;
      setBusy('正在读取模组信息…', true);
      const op = await api.post('/import/plan', { mode: 'update', source: { kind: 'browser_tree', files: payload.hints } });
      const id = await planIdOf(op);
      await loadPlan(id, payload);
    } catch (err) { clearBusy(); toast(err.message || '识别更新包失败', { tone: 'red' }); }
  }

  async function uploadZip(file) {
    abort = new AbortController();
    try {
      setBusy('正在上传文件', false, file.name);
      const op = await api.post('/import/plan', { mode: 'update', source: { kind: 'upload_zip', name: file.name, size_bytes: file.size } });
      const id = await planIdOf(op);
      const p = await api.get(`/import/plans/${id}`);
      const target = (p.required || []).find((r) => !r.received);
      if (!target) throw new Error('计划里没有需要上传的文件');
      await putPlanFile(id, target.id, file, () => {}, abort.signal);
      await loadPlan(id);
    } catch (err) { clearBusy(); if (err.code !== 'ABORTED') toast(err.message || '上传失败', { tone: 'red' }); }
  }

  async function planIdOf(op) {
    if (op.result && op.result.plan_id) return op.result.plan_id;
    const done = await waitOperation(op.id);
    if (done.status === 'failed') throw operationApiError(done, '导入计划创建失败');
    if (!done.result || !done.result.plan_id) throw new Error('没有拿到导入计划');
    return done.result.plan_id;
  }

  async function loadPlan(id, payload) {
    try {
      let p = await api.get(`/import/plans/${id}`);
      if (p.status === 'await_upload') {
        const missing = (p.required || []).filter((r) => !r.received);
        if (missing.length) {
          if (!payload) throw new Error('这个计划需要上传文件，请重新选择');
          await uploadMissing(p, payload.byPath, (loaded, total) => setBusy('正在上传更新包…', false, `${fmtBytes(loaded)} / ${fmtBytes(total)}`));
          p = await api.get(`/import/plans/${id}`);
        }
        if (p.status === 'await_upload') {
          const inspect = await api.post(`/import/plans/${id}/inspect`, { version: p.version });
          await waitOperation(inspect.id);
          p = await api.get(`/import/plans/${id}`);
        }
      }
      for (let i = 0; i < 40 && (p.status === 'inspecting' || p.status === 'scanning'); i += 1) {
        await sleep(500);
        p = await api.get(`/import/plans/${id}`);
      }
      plan = p;
      clearBusy();
    } catch (err) { clearBusy(); toast(err.message || '读取更新计划失败', { tone: 'red' }); }
  }

  async function uploadMissing(p, byPath, onProgress) {
    const required = (p.required || []).filter((r) => !r.received);
    let total = 0;
    for (const r of p.required || []) total += r.size_bytes || 0;
    let loadedTotal = 0;
    let index = 0;
    const totalReq = required.length;
    async function worker() {
      for (;;) {
        const i = index; index += 1;
        if (i >= totalReq) return;
        const r = required[i];
        const file = byPath.get(r.path);
        if (!file) throw new Error(`浏览器没有读到这个文件：${r.path}`);
        await putPlanFile(p.id, r.id, file, (loaded) => onProgress(loadedTotal + loaded, total), abort.signal);
        loadedTotal += file.size;
      }
    }
    const pool = [];
    for (let i = 0; i < 4; i += 1) pool.push(worker());
    await Promise.all(pool);
  }

  function setBusy(stage, indeterminate, detail) {
    busy = { stage, indeterminate, detail };
    renderUpdate();
  }
  function clearBusy() { busy = null; abort = null; if (!disposed) renderUpdate(); }

  function renderPlan(area, dropzone) {
    if (!plan) return;
    if (plan.status === 'select_root') {
      mount(area, el('div', { class: 'diff-preview' }, [
        el('div', { class: 'diff-title' }, [icon('folder', 'i'), '找到多个可用的客户端文件夹']),
        el('div', { class: 'field-help', text: '选一个用于本次更新，不同实例的模组不会被混在一起。' }),
        el('div', { class: 'stack' }, (plan.roots || []).map((r) => el('button', {
          class: 'btn btn-secondary btn-block', type: 'button',
          on: { click: () => patchPlan({ version: plan.version, root: r.id }) },
        }, `${r.label}（${r.layout}）`))),
      ]));
      dropzone.node.hidden = true;
      return;
    }
    if (plan.status === 'blocked' && plan.duplicates && plan.duplicates.length) {
      renderDuplicates(area, dropzone);
      return;
    }
    const counts = { add: 0, replace: 0, remove: 0, keep: 0, skip: 0, conflict: 0 };
    (plan.diff || []).forEach((r) => { if (counts[r.action] != null) counts[r.action] += 1; });
    const ready = plan.status === 'ready';
    const box = el('div', { class: 'diff-preview' }, [
      el('div', { class: 'diff-title' }, [
        icon(ready ? 'check-circle' : 'alert-octagon', 'i'),
        el('span', { class: 'grow', text: '更新预览' }),
        el('span', { class: 'badge badge-green', text: '还没有改动任何文件' }),
      ]),
      el('div', { class: 'diff-chips' }, [
        counts.add ? el('span', { class: 'badge badge-green', text: `新增 ${counts.add}` }) : null,
        counts.replace ? el('span', { class: 'badge badge-blue', text: `更新 ${counts.replace}` }) : null,
        counts.remove ? el('span', { class: 'badge badge-amber', text: `移除 ${counts.remove}` }) : null,
        counts.conflict ? el('span', { class: 'badge badge-red', text: `冲突 ${counts.conflict}` }) : null,
        el('span', { class: 'badge badge-green' }, [icon('check', 'i-sm'), '不动 world 存档与你的设置']),
      ]),
    ]);
    const addGroup = (title, action, rows) => {
      const g = group(title, action, rows);
      if (g) box.appendChild(g);
    };
    addGroup('新增的文件', 'add', (plan.diff || []).filter((r) => r.action === 'add'));
    addGroup('更新的文件', 'replace', (plan.diff || []).filter((r) => r.action === 'replace'));
    addGroup('移除的文件', 'remove', (plan.diff || []).filter((r) => r.action === 'remove'));
    const conflicts = (plan.diff || []).filter((r) => r.action === 'conflict');
    addGroup('冲突的文件（不会自动覆盖）', 'conflict', conflicts);
    if ((plan.warnings || []).length) {
      box.appendChild(el('div', { class: 'stack' }, plan.warnings.map((w) => el('div', { class: 'note note-warn' }, [
        icon('alert-triangle', 'i-sm'),
        el('span', { text: `${w.message_zh}${w.path ? `（${w.path}）` : ''}` }),
      ]))));
    }

    const backup = el('label', { class: 'check' }, [
      el('input', { type: 'checkbox', checked: true, disabled: true }),
      el('span', { text: '更新前自动备份存档' }),
      el('span', { class: 'field-help', text: '为了安全，这一步不能跳过' }),
    ]);
    const startChk = el('input', { type: 'checkbox', checked: autoStart, on: { change: (e) => { autoStart = e.target.checked; } } });
    const startRow = el('label', { class: 'check' }, [startChk, el('span', { text: '更新完自动启动服务器' })]);
    const cancel = el('button', { class: 'btn btn-ghost', type: 'button', text: '取消', on: { click: () => cancelPlan(dropzone) } });
    const start = el('button', {
      class: 'btn btn-primary', type: 'button', text: '开始更新（会先自动备份）', disabled: !ready || !!busy,
      on: { click: () => beginUpdate() },
    });
    box.append(
      el('div', { class: 'field-help', text: '更新只会替换整合包自带的模组和文件。world 存档、server.properties、白名单、管理员名单、封禁名单、开服器设置和备份永远不会被修改。' }),
      backup, startRow, el('div', { class: 'diff-foot' }, [cancel, start]),
    );
    if (state && ['running', 'starting', 'saving_stop', 'stopping'].includes(state.phase)) {
      box.appendChild(el('div', { class: 'note note-warn' }, [icon('alert-triangle', 'i-sm'), el('span', { text: '更新时会先正常停止服务器，玩家会被断开。' })]));
    }
    if (!ready && !plan.duplicates.length) {
      box.appendChild(el('div', { class: 'field-help', text: '这个计划被后端标记为不可提交。按提示处理后重新拖入一次。' }));
    }
    if (busy) {
      box.appendChild(el('div', { class: 'row' }, [el('span', { class: 'spinner' }), el('span', { class: 'field-help', text: busy.stage + (busy.detail ? ` · ${busy.detail}` : '') })]));
    }
    mount(area, box);
    dropzone.node.hidden = true;
  }

  function group(title, action, rows) {
    if (!rows.length) return null;
    const body = el('div', { class: 'diff-group-body', hidden: true }, rows.slice(0, 200).map((r) => el('div', { class: 'diff-row' }, [
      el('span', { class: 'truncate', text: action === 'replace' ? `${r.path}  ${shortSha(r.old_sha256)} → ${shortSha(r.new_sha256)}` : r.path }),
    ])));
    const head = el('button', {
      class: 'link-btn', type: 'button', 'aria-expanded': 'false',
      on: { click: () => { body.hidden = !body.hidden; head.setAttribute('aria-expanded', String(!body.hidden)); } },
    }, `${title}（${rows.length}）`);
    return el('div', { class: 'diff-groups' }, [head, body]);
  }

  function renderDuplicates(area, dropzone) {
    const picks = [];
    const groups = plan.duplicates.map((dup, gi) => {
      const name = `upd-dup-${gi}`;
      picks[gi] = dup.choices[0];
      return el('div', { class: 'diff-preview' }, [
        el('div', { class: 'diff-title' }, [icon('alert-triangle', 'i'), `重复的模组 ID：${dup.mod_ids.join('、')}`]),
        el('div', { class: 'stack' }, dup.choices.map((c, ci) => el('label', { class: 'check' }, [
          el('input', { type: 'radio', name, value: c, checked: ci === 0, on: { change: () => { picks[gi] = c; } } }),
          el('span', { class: 'mono', text: c }),
        ]))),
      ]);
    });
    mount(area, el('div', { class: 'stack' }, [...groups, el('div', { class: 'row' }, [
      el('button', {
        class: 'btn btn-primary', type: 'button', text: '用这些选择继续',
        on: { click: () => patchPlan({ version: plan.version, duplicate_choices: picks }) },
      }),
    ])]));
    dropzone.node.hidden = true;
  }

  async function patchPlan(body) {
    try {
      const op = await api.patch(`/import/plans/${plan.id}`, body);
      await waitOperation(op.id);
      plan = await api.get(`/import/plans/${plan.id}`);
      renderUpdate();
    } catch (err) { toast(err.message || '选择失败', { tone: 'red' }); }
  }

  async function cancelPlan(dropzone) {
    const id = plan && plan.id;
    plan = null; hints = null;
    if (id) { try { await api.del(`/import/plans/${id}`); } catch { /* 可能已提交 */ } }
    renderUpdate();
  }

  async function beginUpdate() {
    if (!plan) return;
    const m = openModal({
      title: '正在更新…',
      icon: 'download',
      wide: true,
      closable: false,
      body: el('div', { class: 'stack' }, [el('div', { class: 'spinner' })]),
      actions: [],
    });
    const railBox = el('div', {});
    const fill = el('div', { class: 'progress-fill', vars: { width: '8%' } });
    const stageText = el('div', { class: 'field-help', text: '正在准备…' });
    const pctText = el('span', { class: 'progress-value' });
    m.setBody([
      railBox,
      el('div', { class: 'progress-meta' }, [el('span', { class: 'progress-stage', text: '更新进度' }), pctText]),
      el('div', { class: 'progress-track' }, [fill]),
      stageText,
      el('div', { class: 'field-help', text: '可以关掉这个网页，更新会在后台继续。' }),
    ]);
    function paint(op) {
      const idx = UPDATE_STAGES[op.stage] != null ? UPDATE_STAGES[op.stage] : 0;
      const wasRunning = state && !['stopped', 'crash_locked', 'unconfigured'].includes(state.phase);
      mount(railBox, [createStepper([
        { label: '停止服务器', state: idx > 0 ? 'done' : idx === 0 ? 'current' : 'todo', detail: wasRunning ? '' : '本来就没运行' },
        { label: '备份存档', state: idx > 1 ? 'done' : idx === 1 ? 'current' : 'todo' },
        { label: '替换文件', state: idx > 2 ? 'done' : idx === 2 ? 'current' : 'todo' },
        { label: '完成', state: idx >= 3 ? 'done' : 'todo' },
      ]).node]);
      stageText.textContent = ({
        queued: '排队中', exit_wait: '等待服务器退出', save_ack: '保存存档', freeze: '停止自动保存',
        pre_snapshot: '创建更新前快照', copy: '复制文件', archive: '压缩快照', applying: '替换文件',
        boot: '启动服务器', finalize: '收尾', done: '完成',
      })[op.stage] || '正在更新';
      const pct = op.total_bytes ? Math.min(100, Math.round(((op.completed_bytes || 0) / op.total_bytes) * 100)) : 8 + idx * 25;
      fill.style.width = `${pct}%`;
      pctText.textContent = op.total_bytes ? `${fmtBytes(op.completed_bytes || 0)} / ${fmtBytes(op.total_bytes)}` : '';
    }
    paint({ stage: 'queued', completed_bytes: 0, total_bytes: null });
    try {
      if (state && !['stopped', 'crash_locked', 'unconfigured'].includes(state.phase)) {
        const stopOp = await api.post('/server/stop', {});
        const stopped = await waitOperation(stopOp.id, paint);
        if (stopped.status !== 'succeeded') throw operationApiError(stopped, '停止服务器没有完成');
      }
      const created = await api.post('/updates', { plan_id: plan.id, version: plan.version });
      const op = await waitOperation(created.id, paint);
      paint(op);
      m.setClosable(true);
      if (op.status === 'succeeded') {
        m.setTitle('更新完成');
        m.setBody(el('div', { class: 'stack' }, [
          el('div', { class: 'note note-green' }, [icon('check-circle', 'i-sm'), el('span', { text: '更新完成，文件已经替换好了。' })]),
          el('div', { class: 'field-help', text: '更新前的存档备份在备份页可以找到。' }),
        ]));
        m.setActions([
          { label: '去总览看看', variant: 'go', onClick: (x) => { x.close(); ctx.go('#/dashboard'); } },
        ]);
        plan = null;
        renderUpdate();
        if (autoStart) {
          try { await api.post('/server/start', {}); toast('正在开服…', { tone: 'blue' }); } catch { /* 可能已在启动 */ }
        }
      } else {
        const err = unwrapOperationError(op) || {};
        m.setTitle(err.code === 'RECOVERY_REQUIRED' ? '更新中断了' : '更新没有完成，已自动还原');
        m.setBody(el('div', { class: 'stack' }, [
          el('div', { class: 'note note-warn' }, [icon('alert-triangle', 'i-sm'), el('span', { text: err.message_zh || '更新没有完成。' })]),
          el('div', { class: 'field-help', text: err.code === 'RECOVERY_REQUIRED' ? '自动还原没有成功。去备份页用“更新前自动”的备份安全回档。' : '存档没有受影响，已经恢复到更新前的样子。可以重试一次，还不行就导出诊断包发给作者。' }),
        ]));
        m.setActions([
          { label: err.code === 'RECOVERY_REQUIRED' ? '去备份页' : '重试', variant: 'primary', onClick: (x) => { x.close(); if (err.code === 'RECOVERY_REQUIRED') ctx.go('#/backups'); else beginUpdate(); } },
          { label: '导出诊断包', variant: 'secondary', onClick: (x) => { x.close(); exportDiagnostics(); } },
        ]);
        plan = null;
        renderUpdate();
      }
    } catch (err) {
      m.setClosable(true);
      m.setTitle('更新没有开始');
      m.setBody(el('div', { class: 'note note-warn' }, [icon('alert-triangle', 'i-sm'), el('span', { text: err.message || '请求失败。' })]));
      m.setActions([{ label: '我知道了', variant: 'primary', onClick: (x) => x.close() }]);
    }
  }

  /* ─── 诊断包 ─── */
  async function exportDiagnostics(onDone) {
    try {
      const op = await api.post('/diagnostics', {});
      const done = await waitOperation(op.id);
      if (done.status === 'succeeded' && done.result && done.result.download_id) {
        const saved = await downloadUrl(`/diagnostics/${encodeURIComponent(done.result.download_id)}/file`, `TrainTripWorld-诊断包-${stamp()}.zip`);
        if (!saved) return;
        if (onDone) onDone();
        toast('诊断包已导出', { tone: 'green' });
      } else {
        toast('诊断包没有生成', { tone: 'red' });
      }
    } catch (err) { toast(err.message || '导出失败', { tone: 'red' }); }
  }

  function renderDiag() {
    const result = el('div', { class: 'field-help', hidden: true });
    const btn = el('button', { class: 'btn btn-primary btn-lg', type: 'button' }, [icon('stethoscope', 'i-lg'), '一键导出诊断包']);
    btn.addEventListener('click', async () => {
      btn.disabled = true;
      mount(btn, [el('span', { class: 'spinner' }), '正在打包…']);
      await exportDiagnostics(() => {
        result.hidden = false;
        result.textContent = '已导出。把这个文件发给整合包作者，再说一下出问题前你做了什么。';
      });
      btn.disabled = false;
      mount(btn, [icon('stethoscope', 'i-lg'), '再导出一次']);
    });
    mount(diagCard, [
      el('div', { class: 'card-head' }, [el('div', {}, [
        el('div', { class: 'card-title', text: '遇到问题？导出诊断包' }),
        el('div', { class: 'card-sub', text: '一键打包排查问题需要的信息，发给整合包作者，作者就能看到发生了什么。' }),
      ])]),
      el('div', { class: 'diag-grid' }, [
        el('div', {}, [
          el('div', { class: 'field-label', text: '会包含' }),
          el('ul', { class: 'diag-list' }, ['最近的运行日志和崩溃报告', '模组列表和版本', 'Java、系统和内存信息', '服务器设置（已去掉密码）'].map((t) => el('li', {}, [icon('check', 'i-sm'), el('span', { text: t })]))),
        ]),
        el('div', {}, [
          el('div', { class: 'field-label', text: '不会包含' }),
          el('ul', { class: 'diag-list' }, ['存档（world）', '管理密码、安装码', '玩家和你的 IP 地址'].map((t) => el('li', {}, [icon('x', 'i-sm'), el('span', { text: t })]))),
        ]),
      ]),
      btn, result,
    ]);
  }

  /* ─── 版本信息 ─── */
  function renderVersion() {
    const platform = state && state.platform ? state.platform : {};
    mount(versionCard, [
      el('div', { class: 'card-head' }, [el('div', { class: 'card-title', text: '版本信息' })]),
      el('div', { class: 'ver-table' }, [
        verRow('Minecraft', platform.minecraft || '1.21.1'),
        verRow('NeoForge', platform.neoforge || '21.1.249'),
        verRow('页面协议', 'ttw.v1'),
      ]),
      el('div', { class: 'field-help', text: '本机设置可查看 Java 路径。Windows 托盘的「查看状态与异常详情」还会显示数据目录。诊断包记录 Java 探测结果和数据盘容量。' }),
    ]);
  }

  function verRow(key, value) {
    return el('div', { class: 'ver-row' }, [
      el('span', { class: 'ver-key', text: key }),
      el('span', { class: 'ver-val', text: value }),
      el('button', {
        class: 'btn btn-icon btn-ghost btn-sm', type: 'button', 'aria-label': `复制${key}`,
        on: { click: () => copy(value) },
      }, icon('copy', 'i-sm')),
    ]);
  }

  /* ─── FAQ ─── */
  function renderFaq() {
    const items = [
      ['朋友连不上怎么办？', '① 确认服务器状态是“运行中”；② 同一个 Wi-Fi 的朋友，用总览页“同一个 Wi-Fi”那一行地址；③ Windows 第一次开服时如果弹出防火墙提示，要点“允许访问”；④ 外网朋友需要公网 IP 或内网穿透。'],
      ['服务器很卡怎么办？', '先看总览页的内存仪表：如果经常发红，去设置里调高内存；也可以把视距、模拟距离调低一些。'],
      ['怎么让某个人不能进服？', '打开设置里的白名单，然后只把你信任的人加进名单（在控制台输入 whitelist add 玩家名）。'],
    ];
    const nodes = items.map(([q, a]) => {
      const body = el('div', { class: 'field-help', hidden: true, text: a });
      const btn = el('button', {
        class: 'link-btn', type: 'button', 'aria-expanded': 'false',
        on: { click: () => { body.hidden = !body.hidden; btn.setAttribute('aria-expanded', String(!body.hidden)); } },
      }, [el('span', { text: q }), icon('chevron-right', 'i-sm')]);
      return el('div', { class: 'stack' }, [btn, body]);
    });
    mount(faqCard, [
      el('div', { class: 'card-head' }, [el('div', { class: 'card-title', text: '常见问题' })]),
      el('div', { class: 'faq' }, nodes),
    ]);
  }

  async function copy(text) {
    try { await navigator.clipboard.writeText(text); toast('已复制', { tone: 'green' }); }
    catch { toast('这个浏览器不允许写剪贴板', { tone: 'amber' }); }
  }

  function stamp() {
    const d = new Date();
    const p = (n) => String(n).padStart(2, '0');
    return `${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}-${p(d.getHours())}${p(d.getMinutes())}`;
  }

  const offState = ctx.onState((s) => { state = s; renderVersion(); if (plan) renderUpdate(); });

  return () => {
    disposed = true;
    offState();
    if (abort) abort.abort();
    container.textContent = '';
  };
}
