// 首次设置向导（UI_SPEC §6.1 + DESIGN §6 setup 端点）
import { el, icon, mount, fmtBytes } from './ui-kit.js';
import { api, downloadUrl, putPlanFile, waitOperation, sleep, unwrapOperationError, operationApiError } from './api-client.js';
import { createStepper } from './ui-stepper.js';
import { createDropzone } from './ui-dropzone.js';
import { createRamSlider } from './ui-ram-slider.js';
import { buildHints, collectEntry, collectFiles } from './import-preflight.js';
import { renderErrorCard } from './error-cards.js';
import { openModal } from './ui-modal.js';
import { toast } from './ui-toast.js';

const STATION_NAMES = ['同意协议', '导入整合包', '准备运行环境', '确认并开服'];

const RUNTIME_STAGES = {
  queued: 0, detecting: 0, uploading: 0, validating: 0,
  java_probe: 1, java_install: 1, cache_seed: 2, neoforge_install: 2, done: 3,
  pre_snapshot: 2, applying: 2, boot: 3, finalize: 3,
};

export function mountSetup(container, ctx) {
  const S = {
    step: 1,
    eula: false,
    method: 'client',
    plan: null,
    operation: null,
    runtime: null,
    hints: null,
    busy: false,
    abort: null,
    local: ctx.mode === 'local',
  };
  let disposed = false;
  let poll = null;
  let planArea = null;
  let dropzone = null;
  let runtimeBox = null;
  let runtimePrev = null;
  let runtimeNext = null;
  let runtimeFill = null;
  let runtimePct = null;
  let runtimeStageText = null;
  let logTimer = null;
  const rootStack = el('div', { class: 'setup-body' });
  const shell = el('div', { class: 'setup-shell' }, [
    el('div', { class: 'setup-topbar' }, [
      el('div', { class: 'setup-brand' }, [
        icon('train', 'i brand-mark'),
        el('div', { class: 'brand-name', text: 'TrainTripWorld 开服器' }),
      ]),
      el('button', { class: 'link-btn', type: 'button', on: { click: showHelp } }, '需要帮助？'),
    ]),
    rootStack,
  ]);
  container.appendChild(shell);
  renderSkeleton();

  function showHelp() {
    openModal({
      title: '需要帮助？',
      icon: 'info',
      body: [
        faqItem('朋友连不上怎么办？', '① 确认服务器状态是"运行中"；② 同一个 Wi-Fi 的朋友，用总览页"同一个 Wi-Fi"那一行地址；③ Windows 第一次开服时如果弹出防火墙提示，要点"允许访问"；④ 外网朋友需要公网 IP 或内网穿透。'),
        faqItem('服务器很卡怎么办？', '先看总览页的内存仪表：如果经常发红，去设置里调高内存；也可以把视距、模拟距离调低一些。'),
      ],
      actions: [{ label: '知道了', variant: 'primary', onClick: (m) => m.close() }],
    });
  }
  function faqItem(q, a) {
    return el('div', { class: 'stack' }, [el('div', { class: 'card-title', text: q }), el('div', { class: 'field-help', text: a })]);
  }

  function renderSkeleton() {
    mount(rootStack, [
      el('div', { class: 'skel skel-line w100' }),
      el('div', { class: 'card' }, [el('div', { class: 'skel skel-line w60' }), el('div', { class: 'skel skel-line w100' }), el('div', { class: 'skel skel-line w80' })]),
    ]);
  }

  async function init() {
    try {
      const setup = await api.get('/setup');
      S.eula = S.eula || (setup.step !== 'eula' && !ctx.desktop) || ['runtime', 'settings', 'done'].includes(setup.step);
      S.step = ({ eula: 1, import: 2, runtime: 3, settings: 4, done: 4 })[setup.step] || 1;
      if (setup.plan_id) {
        S.plan = await api.get(`/import/plans/${setup.plan_id}`);
        if (!S.eula) S.step = 1;
      }
      if (setup.operation_id) {
        S.step = 3;
        S.operation = await api.get(`/operations/${setup.operation_id}`);
        watchRuntime(setup.operation_id);
      }
      if (S.step === 4) S.eula = true;
      render();
    } catch (err) {
      mount(rootStack, [el('div', { class: 'card' }, [renderErrorCard({ code: err.code || 'INTERNAL', title_zh: err.message }, { onAction: () => init() })])]);
    }
  }

  function stepperState() {
    return STATION_NAMES.map((label, i) => {
      const n = i + 1;
      let state = 'todo';
      if (n < S.step) state = 'done';
      else if (n === S.step) state = 'current';
      if (S.step === 4 && n === 4) state = 'current';
      return { label, state };
    });
  }

  function render() {
    if (disposed) return;
    const stepper = createStepper(stepperState(), { label: '首次设置步骤' });
    const card = el('div', { class: 'setup-main' });
    let actions = [];
    if (S.step === 1) actions = stepEula(card);
    else if (S.step === 2) actions = stepImport(card);
    else if (S.step === 3) actions = stepRuntime(card);
    else actions = stepSettings(card);
    const footer = el('div', { class: 'setup-actions' }, actions);
    card.appendChild(footer);
    mount(rootStack, [stepper.node, card]);
    if (S.step === 2) enableNext(!!(S.plan && S.plan.status === 'ready'));
    if (S.step === 3) syncRuntimeFooter();
  }

  function goStep(n) {
    S.step = n;
    try { history.replaceState(null, '', `#/setup/${n}`); } catch { /* 忽略 */ }
    render();
    const main = container.querySelector('#main') || container;
    if (main && main.focus) main.focus();
  }

  /* ─── 第 1 步：EULA ─── */
  function stepEula(card) {
    const check = el('input', { type: 'checkbox', id: 'eula-check' });
    const next = el('button', {
      class: 'btn btn-primary btn-lg', type: 'button', text: '同意并继续', disabled: true,
      on: { click: () => { S.eula = true; goStep(2); } },
    });
    const note = el('span', { class: 'status-note', text: '请先勾选上面的同意框' });
    check.addEventListener('change', () => {
      next.disabled = !check.checked;
      note.hidden = check.checked;
    });
    mount(card, [
      el('div', {}, [
        el('h1', { class: 'setup-title', text: '欢迎！先花一分钟把服务器开起来' }),
        el('p', { class: 'setup-sub', text: '接下来 4 步，全程不用敲命令。大约需要 3–10 分钟，主要看电脑速度。' }),
      ]),
      el('div', { class: 'sunken stack' }, [
        el('p', { text: '开服前必须同意 Minecraft 最终用户许可协议（EULA）。这是 Mojang 的规定，不同意就不能开服。' }),
        el('p', { text: '同意后，开服器会帮你在服务器文件里写上 eula=true，你不用自己改文件。' }),
        el('p', {}, [
          el('a', { href: 'https://aka.ms/MinecraftEULA', target: '_blank', rel: 'noopener noreferrer' }, [
            '阅读完整协议', icon('external', 'i-sm'),
          ]),
        ]),
      ]),
      el('label', { class: 'check' }, [check, el('span', { text: '我已阅读并同意 Minecraft EULA' })]),
    ]);
    return [
      el('span', { class: 'grow' }),
      el('div', { class: 'setup-actions-right' }, [note, next]),
    ];
  }

  /* ─── 第 2 步：导入 ─── */
  function stepImport(card) {
    const seg = el('div', { class: 'seg', role: 'tablist', 'aria-label': '导入方式' });
    const optClient = el('button', { type: 'button', role: 'tab', 'aria-checked': S.method === 'client' ? 'true' : 'false', text: '用我的客户端（推荐，省流量）' });
    const optServer = el('button', { type: 'button', role: 'tab', 'aria-checked': S.method === 'server' ? 'true' : 'false', text: '我有服务器包 .zip' });
    seg.appendChild(optClient); seg.appendChild(optServer);
    const desc = el('div', { class: 'field-help' });
    planArea = el('div', {});
    const next = el('button', {
      class: 'btn btn-primary btn-lg', type: 'button', text: '下一步：准备运行环境', disabled: true,
      on: { click: () => startRuntime() },
    });
    const note = el('span', { class: 'status-note', text: '先导入整合包' });

    function setMethod(m) {
      S.method = m;
      optClient.setAttribute('aria-checked', m === 'client' ? 'true' : 'false');
      optServer.setAttribute('aria-checked', m === 'server' ? 'true' : 'false');
      desc.textContent = m === 'client'
        ? '直接复用你客户端里的模组、配置、TACZ 枪包和运行库，省去大约 600 MB 下载。只在客户端用的模组（比如光影、小地图、界面美化）会被自动去掉，你什么都不用挑。'
        : '如果整合包作者给了你一个服务器专用的 .zip，选这个。';
      if (dropzone) dropzone.setMethod(m);
    }
    optClient.addEventListener('click', () => setMethod('client'));
    optServer.addEventListener('click', () => setMethod('server'));

    dropzone = createDropzone({
      kind: S.method === 'server' ? 'server' : 'client',
      method: S.method,
      local: S.local,
      desktop: ctx.desktop,
      onPickFolder: ctx.desktop ? () => pickNative('folder') : null,
      onPickZip: ctx.desktop ? () => pickNative('zip') : null,
      onEntry: async (entry) => {
        const files = [];
        try {
          await collectEntry(entry, '', files);
          await startBrowserTree(files);
        } catch (err) { showImportError(err.message || '无法读取这个文件夹'); }
      },
      onTreeFiles: (files) => startBrowserTree(collectFiles(files)),
      onZip: (file) => uploadZip(file),
      onPath: (path) => startLocalPath(path),
    });

    mount(card, [
      el('div', {}, [
        el('h1', { class: 'setup-title', text: '把整合包交给开服器' }),
        el('p', { class: 'setup-sub', text: '用你电脑上已经能玩的 TrainTripWorld 客户端就行，开服器会自己挑出服务器需要的部分。' }),
      ]),
      el('div', { class: 'stack' }, [seg, desc]),
      dropzone.node,
      planArea,
    ]);
    setMethod(S.method);
    if (S.plan) renderPlan(S.plan);
    return [el('span', { class: 'grow' }), el('div', { class: 'setup-actions-right' }, [note, next])];
  }

  function enableNext(on) {
    const btn = rootStack.querySelector('.setup-actions .btn-primary');
    if (btn) btn.disabled = !on;
    const note = rootStack.querySelector('.setup-actions .status-note');
    if (note) note.hidden = on;
  }

  async function pickNative(kind) {
    try {
      const op = await api.post('/import/pick', { mode: 'setup', kind });
      setBusy('正在等待你选择…', true);
      const finished = await waitOperation(op.id, (u) => {
        if (u.status === 'running') setBusy('正在等待你选择…', true);
      });
      if (finished.status === 'cancelled') { dropzone.setIdle(); toast('你取消了选择', { tone: 'blue' }); return; }
      if (finished.status === 'failed') {
        const opErr = unwrapOperationError(finished);
        throw new Error((opErr && opErr.message_zh) || '打开选择框失败了');
      }
      const planId = finished.result && finished.result.plan_id;
      if (!planId) throw new Error('没有拿到导入计划');
      await loadPlan(planId);
    } catch (err) {
      dropzone.setIdle();
      showImportError(err.message || '导入没有成功');
    }
  }

  function setBusy(stage, indeterminate, extra) {
    dropzone.setBusy({
      stage, indeterminate, fileLabel: extra?.label || '整合包', detail: extra?.detail,
      onCancel: S.abort ? () => S.abort.abort() : null,
    });
  }

  async function startLocalPath(path) {
    try {
      setBusy('正在读取文件夹…', true, { label: path });
      const op = await api.post('/import/plan', { mode: 'setup', source: { kind: 'local_path', path } });
      const planId = await waitForPlanId(op);
      await loadPlan(planId);
    } catch (err) { dropzone.setIdle(); showImportError(err.message || '这个路径用不了'); }
  }

  async function waitForPlanId(op) {
    if (op.result && op.result.plan_id) return op.result.plan_id;
    const done = await waitOperation(op.id);
    if (done.status === 'failed') throw operationApiError(done, '导入计划创建失败');
    if (!done.result || !done.result.plan_id) throw new Error('没有拿到导入计划');
    return done.result.plan_id;
  }

  async function startBrowserTree(files) {
    if (!files.length) { showImportError('没有读到文件'); return; }
    S.abort = new AbortController();
    try {
      const hintsPayload = await buildHints(files, {
        onProgress: (done, total) => setBusy('正在识别整合包和筛选模组…', true, { detail: `正在读取模组信息 ${done}/${total}` }),
      });
      S.hints = hintsPayload;
      setBusy('正在识别整合包和筛选模组…', true, { detail: `已整理 ${hintsPayload.stats.keptFiles} 个文件` });
      const op = await api.post('/import/plan', {
        mode: 'setup',
        source: { kind: 'browser_tree', files: hintsPayload.hints },
      });
      const planId = await waitForPlanId(op);
      await loadPlan(planId, hintsPayload);
    } catch (err) {
      dropzone.setIdle();
      showImportError(err.message || '识别整合包失败了');
    }
  }

  async function uploadZip(file) {
    S.abort = new AbortController();
    try {
      setBusy('正在上传文件', false, { label: file.name });
      const op = await api.post('/import/plan', {
        mode: 'setup',
        source: { kind: 'upload_zip', name: file.name, size_bytes: file.size },
      });
      const planId = await waitForPlanId(op);
      const plan = await api.get(`/import/plans/${planId}`);
      const target = (plan.required || []).find((r) => !r.received);
      if (!target) throw new Error('计划里没有需要上传的文件');
      await putPlanFile(planId, target.id, file, (loaded, total) => {
        setBusy('正在上传文件', false, { label: file.name });
        dropzone.setProgress(loaded, total);
      }, S.abort.signal);
      dropzone.setBusy({ stage: '正在校验压缩包…', indeterminate: true, fileLabel: file.name });
      await loadPlan(planId);
    } catch (err) {
      dropzone.setIdle();
      if (err.code !== 'ABORTED') showImportError(err.message || '上传中断了');
    } finally { S.abort = null; }
  }

  async function loadPlan(planId, hints) {
    let plan = await api.get(`/import/plans/${planId}`);
    if (plan.status === 'select_root') { S.plan = plan; renderPlan(plan); return; }
    if (plan.status === 'await_upload' && (plan.required || []).some((r) => !r.received)) {
      setBusy('正在上传文件', false, { label: `${plan.required.length} 个文件` });
      await uploadRequired(plan, hints);
      plan = await api.get(`/import/plans/${planId}`);
    }
    if (plan.status === 'await_upload') {
      const inspect = await api.post(`/import/plans/${planId}/inspect`, { version: plan.version });
      await waitOperation(inspect.id);
      plan = await api.get(`/import/plans/${planId}`);
    }
    for (let i = 0; i < 40 && (plan.status === 'inspecting' || plan.status === 'scanning'); i += 1) {
      await sleep(500);
      plan = await api.get(`/import/plans/${planId}`);
    }
    S.plan = plan;
    renderPlan(plan);
  }

  async function uploadRequired(plan, hints) {
    const required = (plan.required || []).filter((r) => !r.received);
    if (!hints || !hints.byPath) throw new Error('这个来源没有可上传的文件，请重新选择一次');
    let loadedTotal = 0;
    for (const r of plan.required || []) if (r.received) loadedTotal += r.size_bytes || 0;
    let index = 0;
    const total = plan.required.reduce((s, r) => s + (r.size_bytes || 0), 0);
    const pool = [];
    const fileMap = hints.byPath;
    async function worker() {
      for (;;) {
        const i = index; index += 1;
        if (i >= required.length) return;
        const r = required[i];
        const file = fileMap.get(r.path);
        if (!file) throw new Error(`浏览器没有读到这个文件：${r.path}`);
        await putPlanFile(plan.id, r.id, file, (loaded) => {
          dropzone.setProgress(loadedTotal + loaded, total);
        }, S.abort.signal);
        loadedTotal += file.size;
        dropzone.setBusy({ stage: '正在上传文件', fileLabel: file.name, loaded: loadedTotal, total });
        dropzone.setProgress(loadedTotal, total);
      }
    }
    for (let i = 0; i < 4; i += 1) pool.push(worker());
    await Promise.all(pool);
  }

  function renderPlan(plan) {
    if (!planArea) return;
    if (plan.status === 'select_root') {
      const list = el('div', { class: 'stack' }, (plan.roots || []).map((r) => el('button', {
        class: 'btn btn-secondary btn-block', type: 'button',
        on: { click: () => chooseRoot(plan, r.id) },
      }, [icon('folder', 'i'), `${r.label}（${layoutName(r.layout)}）`])));
      mount(planArea, el('div', { class: 'diff-preview' }, [
        el('div', { class: 'diff-title' }, [icon('folder', 'i'), '找到多个可用的客户端文件夹']),
        el('div', { class: 'field-help', text: '选一个给这个服务器用。开服器不会把不同实例的模组混在一起。' }),
        list,
      ]));
      dropzone.setIdle();
      enableNext(false);
      return;
    }
    if (plan.status === 'blocked' && plan.duplicates && plan.duplicates.length) {
      renderDuplicates(plan);
      return;
    }
    const counts = { add: 0, replace: 0, remove: 0, keep: 0, skip: 0, conflict: 0 };
    (plan.diff || []).forEach((row) => { if (counts[row.action] != null) counts[row.action] += 1; });
    const clientOnly = S.hints ? S.hints.hints.filter((h) => h.metadata === 'client_only') : [];
    const est = plan.estimates || {};
    const ready = plan.status === 'ready';
    const box = ready ? el('div', { class: 'dz-result' }) : el('div', { class: 'dz-result is-error' });

    const head = el('div', { class: 'dz-result-head' }, [
      icon(ready ? 'check-circle' : 'alert-octagon', 'i-lg'),
      el('div', { class: 'grow' }, [
        el('div', { class: 'dz-result-title', text: ready ? '已识别 · TrainTripWorld 整合包' : '这个包还不能用' }),
        el('div', { class: 'field-help', text: ready
          ? `已复用 ${fmtBytes(est.reused_bytes || 0)}${est.upload_bytes ? ` · 需要上传 ${fmtBytes(est.upload_bytes)}` : ''}${clientOnly.length ? ` · 自动剔除 ${clientOnly.length} 个纯客户端模组` : ''}`
          : '先处理下面的问题，再试一次。' }),
      ]),
      el('button', { class: 'btn btn-ghost btn-sm', type: 'button', on: { click: () => resetPlan() } }, '换一个'),
    ]);
    box.appendChild(head);

    if (ready || plan.status === 'blocked') {
      const chips = el('div', { class: 'dz-chips' }, [
        counts.add ? el('span', { class: 'badge badge-green', text: `新增 ${counts.add}` }) : null,
        counts.replace ? el('span', { class: 'badge badge-blue', text: `更新 ${counts.replace}` }) : null,
        counts.remove ? el('span', { class: 'badge badge-amber', text: `移除 ${counts.remove}` }) : null,
        counts.conflict ? el('span', { class: 'badge badge-red', text: `冲突 ${counts.conflict}` }) : null,
        el('span', { class: 'badge badge-green' }, [icon('shield-check', 'i-sm'), '不动 world 存档与你的设置']),
      ]);
      box.appendChild(chips);
    }

    const conflicts = (plan.diff || []).filter((r) => r.action === 'conflict');
    if (conflicts.length) {
      box.appendChild(el('div', { class: 'note note-warn' }, [
        icon('alert-triangle', 'i-sm'),
        el('div', {}, [
          el('div', { text: `有 ${conflicts.length} 个文件在服务器上被你改过，开服器不会覆盖它们。` }),
          el('div', { class: 'dz-list' }, conflicts.slice(0, 10).map((c) => el('div', { text: c.path }))),
        ]),
      ]));
    }

    if (clientOnly.length) {
      const list = el('ul', { class: 'dz-list', hidden: true }, clientOnly.slice(0, 10).map((h) => el('li', { text: h.path })));
      const toggle = el('button', { class: 'link-btn', type: 'button', on: { click: () => { list.hidden = !list.hidden; } } }, `查看被剔除的模组（${clientOnly.length}）`);
      box.appendChild(toggle);
      box.appendChild(list);
    }

    if (plan.status === 'blocked' && !plan.duplicates.length) {
      box.appendChild(el('div', { class: 'field-help', text: '这个计划被后端标记为不可提交。按上面的提示处理后重新导入一次。' }));
    }

    planArea.textContent = '';
    planArea.appendChild(box);
    dropzone.setIdle();
    dropzone.node.hidden = true;
    enableNext(ready);
    if (ready) S.eula = true;
  }

  function layoutName(layout) {
    return { flat: '平铺目录', versions: '版本隔离', minecraft: 'Prism 实例', dot_minecraft: '.minecraft 目录', server_pack: '服务端包' }[layout] || layout;
  }

  function chooseRoot(plan, root) {
    patchPlan(plan.id, { version: plan.version, root }).catch((err) => showImportError(err.message || '选择失败'));
  }

  function renderDuplicates(plan) {
    const picks = [];
    const groups = plan.duplicates.map((dup, gi) => {
      const name = `dup-${gi}`;
      const options = dup.choices.map((c, ci) => el('label', { class: 'check' }, [
        el('input', { type: 'radio', name, value: c, checked: ci === 0, on: { change: () => { picks[gi] = c; } } }),
        el('span', { class: 'mono', text: c }),
      ]));
      picks[gi] = dup.choices[0];
      return el('div', { class: 'diff-preview' }, [
        el('div', { class: 'diff-title' }, [icon('alert-triangle', 'i'), `重复的模组 ID：${dup.mod_ids.join('、')}`]),
        el('div', { class: 'field-help', text: '同一个身份有两个不同版本的文件，选一个保留。' }),
        el('div', { class: 'stack' }, options),
      ]);
    });
    const confirm = el('button', {
      class: 'btn btn-primary', type: 'button', text: '用这些选择继续',
      on: { click: () => patchPlan(plan.id, { version: plan.version, duplicate_choices: picks }).catch((err) => showImportError(err.message || '选择失败')) },
    });
    mount(planArea, el('div', { class: 'stack' }, [...groups, el('div', { class: 'row' }, [confirm])]));
    dropzone.setIdle();
    enableNext(false);
  }

  async function patchPlan(planId, body) {
    const op = await api.patch(`/import/plans/${planId}`, body);
    if (op && op.id) await waitOperation(op.id);
    const fresh = await api.get(`/import/plans/${planId}`);
    S.plan = fresh;
    renderPlan(fresh);
  }

  async function resetPlan() {
    const plan = S.plan;
    S.plan = null;
    S.hints = null;
    if (plan) { try { await api.del(`/import/plans/${plan.id}`); } catch { /* 计划可能已提交 */ } }
    if (planArea) planArea.textContent = '';
    if (dropzone) { dropzone.node.hidden = false; dropzone.setIdle(); }
    enableNext(false);
  }

  function showImportError(message) {
    if (!planArea) return;
    const retry = el('button', { class: 'btn btn-primary btn-sm', type: 'button', on: { click: () => { planArea.textContent = ''; dropzone.node.hidden = false; dropzone.setIdle(); } } }, '重新选择');
    mount(planArea, el('div', { class: 'dz-result is-error' }, [
      el('div', { class: 'dz-result-head' }, [icon('alert-octagon', 'i-lg'), el('div', { class: 'grow' }, [
        el('div', { class: 'dz-result-title', text: '导入没有完成' }),
        el('div', { class: 'field-help', text: message }),
      ])]),
      el('div', { class: 'row' }, [retry]),
    ]));
    dropzone.node.hidden = false;
    dropzone.setIdle();
  }

  /* ─── 第 3 步：运行环境 ─── */
  function startRuntime() {
    if (!S.plan) return;
    goStep(3);
    runRuntime();
  }

  async function runRuntime() {
    try {
      const op = await api.post('/setup/runtime', { plan_id: S.plan.id, version: S.plan.version, eula_accepted: true });
      S.operation = op;
      if (S.step === 3) renderRuntimeState();
      watchRuntime(op.id);
    } catch (err) {
      showRuntimeError(err.code || 'INTERNAL', err.message);
    }
  }

  function watchRuntime(operationId) {
    clearInterval(poll);
    let lastKey = '';
    const tick = async () => {
      if (disposed) return;
      try {
        const op = await api.get(`/operations/${operationId}`);
        S.operation = op;
        const key = `${op.status}|${op.stage}`;
        if (!disposed && S.step === 3 && key !== lastKey) {
          lastKey = key;
          renderRuntimeState();
        } else if (!disposed && S.step === 3) {
          updateRuntimeProgress();
        }
        if (op.status === 'succeeded') {
          clearInterval(poll);
          S.eula = true;
          syncRuntimeFooter();
          if (op.kind === 'prepare_runtime' && S.step === 3) toast('运行环境准备好了');
        } else if (op.status === 'failed') {
          clearInterval(poll);
          const opErr = unwrapOperationError(op) || {};
          if (S.step === 3) showRuntimeError(opErr.code || 'INTERNAL', opErr.message_zh || '准备运行环境失败了');
        }
      } catch { /* 轮询失败下一轮再试 */ }
    };
    tick();
    poll = setInterval(tick, 1200);
  }

  function runtimeStageIndex(op) {
    if (!op) return 0;
    if (op.status === 'succeeded') return 3;
    return RUNTIME_STAGES[op.stage] != null ? RUNTIME_STAGES[op.stage] : 0;
  }

  function stepRuntime(card) {
    runtimeBox = el('div', {});
    runtimePrev = el('button', { class: 'btn btn-ghost', type: 'button', text: '上一步', on: { click: () => goStep(2) } });
    runtimeNext = el('button', {
      class: 'btn btn-primary btn-lg', type: 'button', text: '下一步：确认设置',
      on: { click: async () => {
        await ctx.refreshConfig?.();
        if (!disposed && S.step === 3) goStep(4);
      } },
    });
    mount(card, [
      el('div', {}, [
        el('h1', { class: 'setup-title', text: '正在准备运行环境' }),
        el('p', { class: 'setup-sub', text: '开服器会自动装好需要的东西。可以关掉这个网页，准备工作会在后台继续；回来时会接着显示进度。' }),
      ]),
      runtimeBox,
    ]);
    renderRuntimeState();
    return [
      runtimePrev,
      el('span', { class: 'grow' }),
      el('div', { class: 'setup-actions-right' }, [runtimeNext]),
    ];
  }

  function syncRuntimeFooter() {
    if (!runtimePrev || !runtimeNext) return;
    const op = S.operation;
    const done = op && op.status === 'succeeded';
    const failed = op && op.status === 'failed';
    runtimePrev.hidden = !(done || failed);
    runtimeNext.disabled = !done;
  }

  function renderRuntimeState() {
    if (!runtimeBox) return;
    const op = S.operation;
    const idx = runtimeStageIndex(op);
    const failed = op && op.status === 'failed';
    const stations = [
      { label: '复制整合包文件', state: idx > 0 ? 'done' : idx === 0 ? (failed ? 'failed' : 'current') : 'todo', detail: idx > 0 ? reusedText() : '正在把整合包里的文件放进服务器目录' },
      { label: '检查 Java 21', state: idx > 1 ? 'done' : idx === 1 ? (failed ? 'failed' : 'current') : 'todo', detail: idx > 1 ? 'Java 21 已就绪' : idx === 1 ? '正在查找电脑上的 Java…' : '' },
      { label: '安装 NeoForge 服务端', state: idx > 2 ? 'done' : idx === 2 ? (failed ? 'failed' : 'current') : 'todo', detail: idx > 2 ? 'NeoForge 21.1.249 已装好' : idx === 2 ? '正在安装 NeoForge（这一步最久，约 1–3 分钟）' : '' },
      { label: '准备就绪', state: idx >= 3 ? (failed ? 'failed' : 'done') : 'todo', detail: idx >= 3 ? '全部准备好了' : '' },
    ];
    const stepper = createStepper(stations, { vertical: true, label: '运行环境准备步骤' });
    const stageText = stageLabel(op && op.stage);
    runtimeFill = null;
    runtimePct = null;
    runtimeStageText = null;
    const detailPre = el('pre', { class: 'dz-list', hidden: true, text: '正在读取日志…' });
    clearInterval(logTimer);
    logTimer = null;
    const toggle = el('button', {
      class: 'link-btn', type: 'button',
      on: {
        click: async () => {
          detailPre.hidden = !detailPre.hidden;
          if (!detailPre.hidden) {
            const load = async () => {
              try {
                const payload = await api.get('/console?source=installer&limit=120');
                detailPre.textContent = payload.lines.map((l) => l.text).join('\n') || '安装器还没有输出。';
                detailPre.scrollTop = detailPre.scrollHeight;
              } catch { /* 忽略 */ }
            };
            await load();
            clearInterval(logTimer);
            logTimer = setInterval(load, 2500);
          } else {
            clearInterval(logTimer);
            logTimer = null;
          }
        },
      },
    }, '显示详细日志');

    const nodes = [
      el('div', { class: 'card' }, [
        stepper.node,
        op && op.status === 'running' ? el('div', { class: 'progress' }, [
          el('div', { class: 'progress-meta' }, [
            el('span', { class: 'progress-stage', ref: (n) => { runtimeStageText = n; }, text: stageText }),
            el('span', { class: 'progress-value', ref: (n) => { runtimePct = n; } }),
          ]),
          el('div', { class: 'progress-track' }, [el('div', { class: 'progress-fill', ref: (n) => { runtimeFill = n; } })]),
        ]) : null,
        op && op.status === 'succeeded' ? el('div', { class: 'note note-green' }, [icon('check-circle', 'i-sm'), el('span', { text: '运行环境准备好了' })]) : null,
        toggle,
        detailPre,
      ]),
    ];
    if (failed && op.error) {
      const opErr = unwrapOperationError(op) || {};
      const cardData = Object.assign(
        { code: opErr.code || 'INTERNAL', title_zh: opErr.message_zh, severity: 'error' },
        (opErr.details && opErr.details.card) || {},
      );
      nodes.push(renderErrorCard(cardData, {
        onAction: (kind) => runtimeAction(kind),
      }));
      nodes.push(el('div', { class: 'row' }, [
        el('button', { class: 'btn btn-primary', type: 'button', text: '重试', on: { click: () => runRuntime() } }),
      ]));
    }
    mount(runtimeBox, nodes);
    updateRuntimeProgress();
    syncRuntimeFooter();
  }

  function updateRuntimeProgress() {
    const op = S.operation;
    if (!op) return;
    const pct = op.total_bytes ? Math.min(100, Math.round(((op.completed_bytes || 0) / op.total_bytes) * 100)) : 0;
    if (runtimeStageText) runtimeStageText.textContent = stageLabel(op.stage);
    if (runtimePct) runtimePct.textContent = op.total_bytes ? `${fmtBytes(op.completed_bytes || 0)} / ${fmtBytes(op.total_bytes)}` : '';
    if (runtimeFill) {
      runtimeFill.style.width = op.total_bytes ? `${pct}%` : '30%';
      runtimeFill.classList.toggle('is-done', op.status === 'succeeded');
      runtimeFill.classList.toggle('is-failed', op.status === 'failed');
    }
  }

  function runtimeAction(kind) {
    if (kind === 'diagnostics') exportDiagnostics();
    else if (kind === 'settings') goStep(4);
  }

  function reusedText() {
    const plan = S.plan || {};
    const est = plan.estimates || {};
    return est.reused_bytes ? `已复用 ${fmtBytes(est.reused_bytes)} 个模组与配置` : '已复用客户端里的模组与配置';
  }

  function stageLabel(stage) {
    return ({
      queued: '排队中', detecting: '检查整合包', uploading: '复制文件中', validating: '校验文件',
      java_probe: '检查 Java 21', java_install: '安装 Java 21', cache_seed: '复用本地运行库',
      neoforge_install: '安装 NeoForge 服务端', pre_snapshot: '准备更新前备份', applying: '写入文件',
      boot: '启动服务器', save_ack: '保存存档', exit_wait: '等待服务器退出',
      freeze: '暂停保存', copy: '复制文件', archive: '压缩归档', restore: '恢复文件',
      redact: '清理敏感信息', finalize: '收尾', done: '完成',
    })[stage] || '正在处理';
  }

  function showRuntimeError(code, message) {
    if (!runtimeBox) return;
    mount(runtimeBox, el('div', { class: 'card' }, [
      renderErrorCard({ code, title_zh: message, severity: 'error' }, {
        onAction: (kind) => { if (kind === 'diagnostics') exportDiagnostics(); },
      }),
      el('div', { class: 'row' }, [el('button', { class: 'btn btn-primary', type: 'button', text: '重试', on: { click: () => runRuntime() } })]),
    ]));
  }

  /* ─── 第 4 步：确认并开服 ─── */
  function stepSettings(card) {
    const g = Object.assign({}, (ctx.config && ctx.config.settings.game) || {});
    const heap = (ctx.config && ctx.config.heap) || {
      min_mib: 4096, max_mib: 8192, recommended_mib: 4096, available_allowance_mib: 8192, step_mib: 256,
    };
    const ramBlocked = heap.recommended_mib == null || heap.max_mib < heap.min_mib;
    // 首启向导还没有用户选过的内存：从这台电脑的推荐值起步，别落到 4096 MiB 占位值。
    const savedRam = ctx.config && ctx.config.settings ? ctx.config.settings.ram_mib : null;
    const setupComplete = !!(ctx.config && ctx.config.setup_complete);

    const motdInput = el('input', { class: 'input', type: 'text', maxlength: '100', value: g.motd || 'TrainTripWorld' });
    const portInput = el('input', { class: 'input', type: 'number', min: '1', max: '65535', value: String(g.server_port || 25565) });
    const ram = createRamSlider({
      heap,
      value: !setupComplete && heap.recommended_mib != null
        ? heap.recommended_mib
        : (savedRam != null ? savedRam : heap.recommended_mib),
      onChange: () => {},
    });

    const onlineYes = el('label', { class: 'radio-card', 'aria-checked': 'true' }, [
      el('input', { type: 'radio', name: 'online-mode' }),
      el('span', {}, [
        el('span', { class: 'radio-card-title', text: '正版验证（推荐）' }),
        el('span', { class: 'radio-card-desc', text: '每个人都要用正版 Minecraft 账号登录才能进。可以防止别人冒充你的名字。' }),
      ]),
    ]);
    const onlineNo = el('label', { class: 'radio-card', 'aria-checked': 'false' }, [
      el('input', { type: 'radio', name: 'online-mode' }),
      el('span', {}, [
        el('span', { class: 'radio-card-title', text: '离线联机' }),
        el('span', { class: 'radio-card-desc', text: '不检查正版账号，离线启动器也能进。适合朋友没有正版的情况。' }),
      ]),
    ]);
    const offlineWarn = el('div', { class: 'note note-warn', hidden: g.online_mode !== false }, [
      icon('alert-triangle', 'i-sm'),
      el('span', { text: '离线模式下，任何人都能用任意名字进服、冒充别人（包括冒充管理员）。' }),
    ]);
    function setOnline(v) {
      g.online_mode = v;
      onlineYes.setAttribute('aria-checked', v ? 'true' : 'false');
      onlineNo.setAttribute('aria-checked', v ? 'false' : 'true');
      onlineYes.querySelector('input').checked = v;
      onlineNo.querySelector('input').checked = !v;
      offlineWarn.hidden = v;
    }
    onlineYes.addEventListener('click', (e) => { e.preventDefault(); setOnline(true); });
    onlineNo.addEventListener('click', (e) => { e.preventDefault(); setOnline(false); });
    setOnline(g.online_mode !== false);

    const err = el('div', { class: 'field-error', hidden: true }, [icon('alert-triangle', 'i-sm'), el('span', {})]);
    const startBtn = el('button', { class: 'btn btn-go btn-xl btn-block', type: 'button', disabled: ramBlocked }, [icon('play', 'i-lg'), '一键开服']);
    const saveBtn = el('button', { class: 'btn btn-ghost', type: 'button', text: '仅保存配置', disabled: ramBlocked });

    async function submit(startAfter) {
      if (ramBlocked) return;
      const port = Number(portInput.value);
      const motdBytes = new TextEncoder().encode(motdInput.value || '').length;
      if (!port || port < 1 || port > 65535) {
        err.hidden = false; err.lastChild.textContent = '端口要是 1 到 65535 之间的数字'; portInput.focus(); return;
      }
      if (motdBytes > 256) {
        err.hidden = false; err.lastChild.textContent = '服务器名称太长了，最多 256 字节（约 85 个汉字）'; motdInput.focus(); return;
      }
      err.hidden = true;
      startBtn.disabled = true; saveBtn.disabled = true;
      mount(startBtn, [el('span', { class: 'spinner' }), startAfter ? '正在开服…' : '正在保存…']);
      const settings = {
        game: {
          server_port: port,
          motd: motdInput.value || 'TrainTripWorld',
          max_players: Number(g.max_players) || 20,
          view_distance: Number(g.view_distance) || 8,
          simulation_distance: Number(g.simulation_distance) || 6,
          difficulty: g.difficulty || 'normal',
          online_mode: !!g.online_mode,
        },
        ram_mib: ram.getValue(),
        auto_restart: !!(ctx.config && ctx.config.settings.auto_restart),
      };
      try {
        const created = await api.post('/setup', {
          plan_id: S.plan.id, version: S.plan.version, eula_accepted: true, settings,
          start_after_setup: !!startAfter,
        });
        let latest = created;
        while (latest && latest.id && !['succeeded', 'failed', 'cancelled'].includes(latest.status)) {
          if (startAfter && latest.stage === 'boot') break;
          await sleep(250);
          latest = await api.get(`/operations/${encodeURIComponent(latest.id)}`);
        }
        if (latest && latest.status === 'failed') {
          const check = await api.get('/setup').catch(() => null);
          if (!check || !check.complete) throw operationApiError(latest, '保存失败了');
        }
        if (ctx.refreshConfig) await ctx.refreshConfig();
        ctx.go('#/dashboard');
        toast(startAfter ? '正在开服…' : '设置已保存', { tone: 'blue' });
      } catch (e) {
        startBtn.disabled = false; saveBtn.disabled = false;
        mount(startBtn, [icon('play', 'i-lg'), '一键开服']);
        err.hidden = false;
        err.lastChild.textContent = e.message || '保存失败了';
      }
    }
    startBtn.addEventListener('click', () => submit(true));
    saveBtn.addEventListener('click', () => submit(false));

    mount(card, [
      el('div', {}, [
        el('h1', { class: 'setup-title', text: '最后确认一下，就可以开服了' }),
        el('p', { class: 'setup-sub', text: '这些之后都能在「设置」里改。' }),
      ]),
      el('div', { class: 'form-col' }, [
        el('div', { class: 'field' }, [
          el('label', { class: 'field-label', text: '服务器名称' }), motdInput,
          el('div', { class: 'field-help', text: '朋友在服务器列表里看到的名字。' }),
        ]),
        el('div', { class: 'field' }, [
          el('label', { class: 'field-label', text: '端口' }),
          el('div', { class: 'input-wrap' }, [portInput]),
          el('div', { class: 'field-help', text: '不懂就保持 25565。同一台电脑开多个服务器时，才需要改成不同的数字。' }),
        ]),
        el('div', { class: 'field' }, [
          el('label', { class: 'field-label', text: '给服务器的内存' }), ram.node,
        ]),
        el('div', { class: 'field' }, [
          el('label', { class: 'field-label', text: '正版验证' }),
          el('div', { class: 'radio-cards' }, [onlineYes, onlineNo]),
          offlineWarn,
        ]),
        el('div', { class: 'field-help', text: '其它设置可以开服后在「设置」里改。' }),
        err,
      ]),
      el('div', { class: 'stack', vars: { 'align-items': 'center' } }, [
        el('div', { vars: { width: '100%', 'max-width': '360px' } }, [startBtn]),
        saveBtn,
      ]),
    ]);
    return [el('span', { class: 'grow' }), el('button', { class: 'btn btn-ghost', type: 'button', text: '上一步', on: { click: () => goStep(3) } })];
  }

  async function exportDiagnostics() {
    try {
      const op = await api.post('/diagnostics', {});
      toast('正在打包诊断包…', { tone: 'blue' });
      const done = await waitOperation(op.id);
      if (done.status === 'succeeded' && done.result && done.result.download_id) {
        const stamp = new Date().toISOString().slice(0, 16).replace(/[:T]/g, '');
        if (await downloadUrl(`/diagnostics/${encodeURIComponent(done.result.download_id)}/file`, `TrainTripWorld-诊断包-${stamp}.zip`)) {
          toast('诊断包已导出', { tone: 'green' });
        }
      } else {
        toast('诊断包没有生成', { tone: 'red' });
      }
    } catch (err) { toast(err.message || '导出失败了', { tone: 'red' }); }
  }

  init();

  return () => {
    disposed = true;
    clearInterval(poll);
    if (S.abort) S.abort.abort();
  };
}
