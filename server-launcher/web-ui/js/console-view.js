// 控制台（UI_SPEC §6.2.5）：环形缓冲、实时追加、搜索高亮、堆栈折叠、指令栏
import { el, icon, clear, fmtLogTime, fmtBytes } from './ui-kit.js';
import { desktop, invokeDesktop } from './api-client.js';

const MAX_LINES = 5000;

function parse(raw) {
  const text = raw.text || '';
  let level = '';
  let msg = text;
  const m = text.match(/^\[[^\]]*\]\s*\[([^\]]+)\/([A-Z]+)\](?::\s*)?/);
  if (m) { level = m[2]; msg = text.slice(m[0].length); } else {
    const m2 = text.match(/^\s*(WARN|ERROR|FATAL|INFO)\b[:\s]*/);
    if (m2) { level = m2[1]; msg = text.slice(m2[0].length); }
  }
  let cls = 'normal';
  if (level === 'ERROR' || level === 'FATAL' || level === 'SEVERE') cls = 'err';
  else if (level === 'WARN' || level === 'WARNING') cls = 'warn';
  else if (/^Done \(/.test(msg) || /For help, type "help"/.test(msg)) cls = 'ok';
  else if (/Starting minecraft server version|Loading Minecraft|Preparing spawn area/.test(msg)) cls = 'info';
  if (text.startsWith('› ')) { cls = 'cmd'; msg = text.slice(2); }
  if (/^\s*(at |\tat |Caused by[: ])/.test(msg)) cls = 'stack';
  return { level, msg, cls };
}

export function createConsoleView(cfg) {
  const compact = !!cfg.compact;
  let items = [];
  let filter = 'all';
  let source = '';
  let query = '';
  let matches = [];
  let matchIndex = -1;
  let paused = false;
  let pending = 0;
  let oldestSeq = null;
  let lastSeq = -1;
  let loadingOlder = false;

  const body = el('div', { class: 'console-body', tabindex: '0', role: 'log', 'aria-live': 'polite', 'aria-label': '服务器日志' });
  const chips = {};
  const searchInput = el('input', {
    class: 'console-search', type: 'search', placeholder: '搜索日志…', 'aria-label': '搜索日志',
  });
  const hitsLabel = el('span', { class: 'console-hits' });
  const prevBtn = el('button', { class: 'btn btn-icon btn-ghost btn-sm', type: 'button', 'aria-label': '上一个搜索结果', disabled: true, on: { click: () => moveMatch(-1) } }, icon('chevron-right', 'i-sm'));
  const nextBtn = el('button', { class: 'btn btn-icon btn-ghost btn-sm', type: 'button', 'aria-label': '下一个搜索结果', disabled: true, on: { click: () => moveMatch(1) } }, icon('chevron-down', 'i-sm'));
  prevBtn.style.transform = 'rotate(180deg)';
  const pauseBtn = el('button', { class: 'btn btn-icon btn-ghost btn-sm', type: 'button', 'aria-label': '暂停滚动', on: { click: () => togglePause() } }, icon('pause', 'i-sm'));
  const sourceSel = el('select', {
    class: 'console-source', 'aria-label': '日志来源',
    on: { change: () => { source = sourceSel.value; renderTail(); } },
  }, [
    el('option', { value: '', text: '全部来源' }),
    el('option', { value: 'server', text: '服务器' }),
    el('option', { value: 'installer', text: '安装器' }),
    el('option', { value: 'launcher', text: '开服器' }),
  ]);

  const newPill = el('button', {
    class: 'console-newpill', type: 'button', hidden: true,
    on: { click: () => { paused = false; pending = 0; newPill.hidden = true; syncPause(); scrollBottom(); } },
  }, [icon('arrow-down', 'i-sm'), el('span', { text: '回到最新' })]);

  const expandBtn = compact ? el('button', {
    class: 'btn btn-secondary btn-sm', type: 'button', on: { click: () => cfg.onExpand && cfg.onExpand() },
  }, '展开控制台') : null;
  const closeBtn = cfg.fullscreen ? el('button', {
    class: 'btn btn-icon btn-ghost btn-sm', type: 'button', 'aria-label': '关闭控制台', on: { click: () => cfg.onClose && cfg.onClose() },
  }, icon('x', 'i-sm')) : null;

  const bar = el('div', { class: 'console-bar' }, [
    el('span', { class: 'console-title', text: '控制台' }),
    el('div', { class: 'console-filters row' }, [
      chip('all', '全部'), chip('warn', '警告'), chip('error', '错误'),
    ]),
    el('div', { class: 'console-search-wrap' }, [icon('search', 'i-sm'), searchInput]),
    hitsLabel, prevBtn, nextBtn,
    el('div', { class: 'console-tools' }, [sourceSel, pauseBtn, copyBtn(), downloadBtn()]),
    expandBtn, closeBtn,
  ]);

  function chip(key, label) {
    const node = el('button', {
      class: 'chip', type: 'button', 'aria-pressed': key === 'all' ? 'true' : 'false',
      on: { click: () => { filter = key; syncChips(); renderTail(); } },
    }, [el('span', { text: label }), el('span', { class: 'count-badge', hidden: true })]);
    chips[key] = node;
    return node;
  }

  function syncChips() {
    Object.keys(chips).forEach((key) => {
      chips[key].setAttribute('aria-pressed', key === filter ? 'true' : 'false');
      const countNode = chips[key].querySelector('.count-badge');
      if (key === 'all') { countNode.hidden = true; return; }
      const n = items.filter((it) => (key === 'warn' ? it.line.cls === 'warn' : it.line.cls === 'err')).length;
      countNode.hidden = n === 0;
      countNode.textContent = String(n);
    });
  }

  function copyBtn() {
    return el('button', {
      class: 'btn btn-icon btn-ghost btn-sm', type: 'button', 'aria-label': '复制可见日志',
      on: { click: async () => {
        const text = visibleItems().map((it) => `${fmtLogTime(it.line.at)} ${it.line.text}`).join('\n');
        try {
          await navigator.clipboard.writeText(text);
          if (cfg.toast) cfg.toast('已复制 ' + text.split('\n').length + ' 行日志');
        } catch {
          if (cfg.toast) cfg.toast('这个浏览器不允许写剪贴板', { tone: 'amber' });
        }
      } },
    }, icon('copy', 'i-sm'));
  }

  function downloadBtn() {
    return el('button', {
      class: 'btn btn-icon btn-ghost btn-sm', type: 'button', 'aria-label': '下载完整日志',
      on: { click: async () => {
        const text = items.flatMap((it, i) => [`${i + 1}\t${it.line.at || ''}\t${it.line.text}`, ...it.stack]).join('\n');
        const filename = `TrainTripWorld-日志-${new Date().toISOString().slice(0, 19).replace(/[:T]/g, '-')}.txt`;
        if (desktop) {
          try {
            const saved = await invokeDesktop('ttw_save_text', { filename, text });
            cfg.toast?.(saved ? '日志已保存' : '已取消保存日志', { tone: saved ? 'green' : 'blue' });
          } catch (err) {
            cfg.toast?.(err.message || '无法保存日志', { tone: 'red' });
          }
          return;
        }
        const blob = new Blob([text], { type: 'text/plain;charset=utf-8' });
        const a = document.createElement('a');
        a.href = URL.createObjectURL(blob);
        a.download = filename;
        document.body.appendChild(a); a.click(); a.remove();
        setTimeout(() => URL.revokeObjectURL(a.href), 4000);
      } },
    }, icon('download', 'i-sm'));
  }

  const cmdInput = el('input', {
    class: 'console-input', type: 'text', placeholder: '输入服务器指令，例如 list 或 say 大家好（不用打 /）',
    'aria-label': '服务器指令', autocomplete: 'off',
  });
  const cmdSend = el('button', {
    class: 'console-send', type: 'button',
    on: { click: () => submitCommand() },
  }, '发送');
  const hints = ['list', 'say 大家好', 'seed'];
  const cmdBar = el('div', { class: 'console-cmdbar' }, [
    el('div', { class: 'console-cmdrow' }, [
      icon('terminal', 'i-sm'), cmdInput, cmdSend,
    ]),
    el('div', { class: 'console-hints' }, [
      el('span', { text: '常用：' }),
      ...hints.map((h, i) => el('button', {
        type: 'button',
        on: { click: () => { cmdInput.value = h; cmdInput.focus(); } },
      }, (i ? ' · ' : '') + h)),
      el('span', { text: ' 看谁在线 / 广播消息 / 查看种子' }),
    ]),
  ]);

  const root = el('section', {
    class: 'console' + (compact ? ' is-compact' : '') + (cfg.fullscreen ? ' is-fullscreen' : ''),
  }, [bar, body, compact ? null : cmdBar]);

  let history = loadHistory();
  let historyIndex = history.length;

  function loadHistory() {
    try {
      const raw = sessionStorage.getItem('ttw.cmdHistory');
      const arr = raw ? JSON.parse(raw) : [];
      return Array.isArray(arr) ? arr.slice(-50) : [];
    } catch { return []; }
  }
  function saveHistory() {
    try { sessionStorage.setItem('ttw.cmdHistory', JSON.stringify(history.slice(-50))); } catch { /* 隐私模式下忽略 */ }
  }

  function canSend() { return cfg.canCommand ? cfg.canCommand() : false; }

  function syncCommandState() {
    if (compact) return;
    const ok = canSend();
    cmdInput.disabled = !ok;
    cmdSend.disabled = !ok;
    cmdInput.placeholder = ok ? '输入服务器指令，例如 list 或 say 大家好（不用打 /）' : '服务器运行后才能输入指令';
  }

  async function submitCommand() {
    const raw = cmdInput.value.trim();
    if (!raw || !canSend()) return;
    const command = raw.replace(/^\//, '');
    cmdInput.value = '';
    history.push(command);
    history = history.slice(-50);
    historyIndex = history.length;
    saveHistory();
    appendLocal(command);
    if (cfg.onCommand) {
      try { await cfg.onCommand(command); } catch (err) { if (cfg.toast) cfg.toast(err.message || '指令没有发出去', { tone: 'red' }); }
    }
  }

  cmdInput.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') { e.preventDefault(); submitCommand(); return; }
    if (e.key === 'ArrowUp' && history.length) {
      e.preventDefault();
      historyIndex = Math.max(0, historyIndex - 1);
      cmdInput.value = history[historyIndex] || '';
    }
    if (e.key === 'ArrowDown' && history.length) {
      e.preventDefault();
      historyIndex = Math.min(history.length, historyIndex + 1);
      cmdInput.value = historyIndex === history.length ? '' : history[historyIndex] || '';
    }
  });

  searchInput.addEventListener('input', () => {
    query = searchInput.value.trim();
    matchIndex = -1;
    renderTail();
  });
  searchInput.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') { e.preventDefault(); moveMatch(e.shiftKey ? -1 : 1); }
    if (e.key === 'Escape') { e.preventDefault(); searchInput.value = ''; query = ''; renderTail(); }
  });

  function matchesFilter(it) {
    if (source && it.line.source !== source) return false;
    if (filter === 'warn' && it.line.cls !== 'warn') return false;
    if (filter === 'error' && it.line.cls !== 'err') return false;
    return true;
  }
  function visibleItems() { return items.filter(matchesFilter); }

  function makeRow(it) {
    const time = el('span', { class: 'log-time', text: fmtLogTime(it.line.at) });
    const level = it.line.level && (it.line.level === 'WARN' || it.line.level === 'ERROR' || it.line.level === 'FATAL')
      ? el('span', { class: 'log-level', text: it.line.level }) : null;
    const msg = el('span', { class: 'log-msg' });
    paintMessage(msg, it.line.msg);
    const row = el('div', { class: 'log lv-' + it.line.cls, dataset: it.line.seq != null ? { seq: String(it.line.seq) } : {} }, [time, level, msg]);
    it.row = row;
    return row;
  }

  function paintMessage(node, text) {
    node.textContent = '';
    if (!query) { node.textContent = text; return; }
    const hay = text.toLowerCase();
    const needle = query.toLowerCase();
    let idx = hay.indexOf(needle);
    if (idx < 0) { node.textContent = text; return; }
    let at = 0;
    while (idx >= 0) {
      if (idx > at) node.appendChild(document.createTextNode(text.slice(at, idx)));
      node.appendChild(el('mark', { text: text.slice(idx, idx + needle.length) }));
      at = idx + needle.length;
      idx = hay.indexOf(needle, at);
    }
    if (at < text.length) node.appendChild(document.createTextNode(text.slice(at)));
  }

  function makeGroup(it) {
    it.stackEl = null;
    it.toggle = null;
    it.row = null;
    const group = el('div', { class: 'log-group' }, [makeRow(it)]);
    if (it.stack.length) attachStack(group, it);
    return group;
  }

  function attachStack(group, it, live) {
    if (!it.stackEl) {
      it.stackEl = el('div', { class: 'log-stack', hidden: true }, it.stack.map((s) => el('div', { class: 'log lv-stack', text: s })));
      it.toggle = el('button', {
        class: 'log-stack-toggle', type: 'button',
        on: { click: () => {
          it.stackEl.hidden = !it.stackEl.hidden;
          it.toggle.textContent = it.stackEl.hidden ? `▸ 展开 ${it.stack.length} 行错误详情` : `▾ 收起 ${it.stack.length} 行错误详情`;
        } },
      }, `▸ 展开 ${it.stack.length} 行错误详情`);
      group.appendChild(it.toggle);
      group.appendChild(it.stackEl);
    } else {
      if (live && it.stack.length) {
        it.stackEl.appendChild(el('div', { class: 'log lv-stack', text: it.stack[it.stack.length - 1] }));
      }
      if (it.toggle) it.toggle.textContent = it.stackEl.hidden ? `▸ 展开 ${it.stack.length} 行错误详情` : `▾ 收起 ${it.stack.length} 行错误详情`;
    }
  }

  function ingest(line) {
    if (line.seq != null && line.seq <= lastSeq) return false;
    const parsed = parse(line);
    const norm = { seq: line.seq, at: line.at, source: line.source || 'server', stream: line.stream, text: line.text || '', ...parsed };
    if (parsed.cls === 'stack' && items.length) {
      items[items.length - 1].stack.push(norm.text);
      const host = items[items.length - 1];
      if (host.group) attachStack(host.group, host, true);
      return true;
    }
    const it = { line: norm, stack: [] };
    it.group = makeGroup(it);
    items.push(it);
    if (line.seq != null) lastSeq = line.seq;
    if (oldestSeq == null || (line.seq != null && line.seq < oldestSeq)) oldestSeq = line.seq;
    return true;
  }

  function renderTail() {
    const visible = visibleItems();
    const shown = compact ? visible.slice(-6) : visible;
    const frag = document.createDocumentFragment();
    shown.forEach((it) => {
      const group = makeGroup(it);
      it.group = group;
      if (!isMatch(it)) return;
      frag.appendChild(group);
    });
    clear(body);
    if (!shown.length) {
      body.appendChild(el('div', { class: 'console-empty', text: '服务器启动后，这里会实时显示运行日志。' }));
    } else {
      body.appendChild(frag);
    }
    body.appendChild(newPill);
    computeMatches();
    syncChips();
    syncCommandState();
  }

  function isMatch(it) {
    if (!query) return true;
    return it.line.text.toLowerCase().includes(query.toLowerCase());
  }

  // 逐条追加（实时日志）
  function appendLive(line) {
    if (!ingest(line)) return;
    const it = items[items.length - 1];
    if (compact) { renderTail(); scrollBottom(); return; }
    if (!matchesFilter(it) || !isMatch(it)) { syncChips(); return; }
    if (it.row) {
      if (!it.group.parentNode) body.insertBefore(it.group, newPill);
    } else {
      body.insertBefore(it.group, newPill);
    }
    trim();
    if (paused) {
      pending += 1;
      newPill.hidden = false;
      newPill.querySelector('span').textContent = `有 ${pending} 条新日志 · 回到最新`;
    } else {
      scrollBottom();
    }
  }

  function trim() {
    let overflow = items.length - MAX_LINES;
    while (overflow > 0) {
      const it = items.shift();
      if (it && it.group && it.group.parentNode) it.group.parentNode.removeChild(it.group);
      overflow -= 1;
    }
  }

  function setLines(list) {
    items = [];
    lastSeq = -1;
    oldestSeq = null;
    clear(body);
    const sorted = list.slice().sort((a, b) => (a.seq || 0) - (b.seq || 0));
    sorted.forEach((l) => ingest(l));
    renderTail();
    scrollBottom();
  }

  function mergeLines(list) {
    list.forEach((l) => {
      if (l.seq == null || l.seq > lastSeq) {
        if (!ingest(l)) return;
        const it = items[items.length - 1];
        if (it.row && !it.group.parentNode) body.insertBefore(it.group, newPill);
      }
    });
    computeMatches(); syncChips(); trim();
  }

  function appendLocal(command) {
    const line = { seq: null, at: new Date().toISOString(), source: 'launcher', text: '› ' + command };
    const parsed = parse(line);
    const it = { line: { ...line, ...parsed }, stack: [] };
    it.group = makeGroup(it);
    items.push(it);
    body.insertBefore(it.group, newPill);
    scrollBottom();
  }

  function computeMatches() {
    let rows = [];
    if (query) {
      const seen = new Set();
      body.querySelectorAll('.log mark').forEach((m) => {
        const row = m.closest('.log');
        if (row && !seen.has(row)) { seen.add(row); rows.push(row); }
      });
    }
    matches = rows;
    hitsLabel.textContent = query ? `${rows.length ? Math.max(1, matchIndex + 1) : 0}/${rows.length}` : '';
    prevBtn.disabled = rows.length < 2;
    nextBtn.disabled = rows.length < 2;
    matches.forEach((row, i) => row.classList.toggle('is-current', i === matchIndex));
  }

  function moveMatch(delta) {
    if (!matches.length) return;
    matchIndex = (matchIndex + delta + matches.length) % matches.length;
    const row = matches[matchIndex];
    if (row) {
      row.scrollIntoView({ block: 'center' });
      row.classList.add('is-hit');
      setTimeout(() => row.classList.remove('is-hit'), 900);
    }
    hitsLabel.textContent = `${matchIndex + 1}/${matches.length}`;
    matches.forEach((r, i) => r.classList.toggle('is-current', i === matchIndex));
  }

  function scrollBottom() {
    body.scrollTop = body.scrollHeight;
    pending = 0;
    newPill.hidden = true;
  }

  function syncPause() {
    clear(pauseBtn);
    pauseBtn.appendChild(icon(paused ? 'play' : 'pause', 'i-sm'));
    pauseBtn.setAttribute('aria-label', paused ? '恢复滚动' : '暂停滚动');
    pauseBtn.classList.toggle('is-on', paused);
  }

  function togglePause() {
    paused = !paused;
    if (!paused) { pending = 0; newPill.hidden = true; scrollBottom(); }
    syncPause();
  }

  body.addEventListener('scroll', () => {
    const nearBottom = body.scrollHeight - body.scrollTop - body.clientHeight < 40;
    if (nearBottom) {
      if (paused) { paused = false; pending = 0; newPill.hidden = true; syncPause(); }
    } else if (!paused) {
      paused = true;
      syncPause();
    }
    if (body.scrollTop === 0 && cfg.loadOlder) loadOlder();
  });
  body.addEventListener('keydown', (e) => {
    if (e.key === 'End') { e.preventDefault(); paused = false; syncPause(); scrollBottom(); }
    if (e.key === ' ') { e.preventDefault(); togglePause(); }
  });

  async function loadOlder() {
    if (loadingOlder || !oldestSeq || oldestSeq <= 1) return;
    loadingOlder = true;
    try {
      const payload = await cfg.loadOlder(oldestSeq);
      if (payload && payload.lines && payload.lines.length) {
        const prevHeight = body.scrollHeight;
        const sorted = payload.lines.slice().sort((a, b) => (a.seq || 0) - (b.seq || 0));
        sorted.forEach((l) => {
          const parsed = parse(l);
          const it = { line: { ...l, ...parsed }, stack: [] };
          it.group = makeGroup(it);
          items.unshift(it);
          body.insertBefore(it.group, body.firstChild);
          if (l.seq != null && (oldestSeq == null || l.seq < oldestSeq)) oldestSeq = l.seq;
        });
        body.scrollTop = body.scrollHeight - prevHeight;
      }
    } catch (err) {
      if (cfg.toast) cfg.toast('更早的日志加载失败了', { tone: 'amber' });
    } finally {
      loadingOlder = false;
    }
  }

  async function jumpTo(seq) {
    let row = body.querySelector(`.log[data-seq="${seq}"]`);
    if (!row && cfg.fetchAround) {
      try {
        const payload = await cfg.fetchAround(seq);
        if (payload && payload.lines) {
          const sorted = payload.lines.slice().sort((a, b) => (a.seq || 0) - (b.seq || 0));
          sorted.forEach((l) => {
            if (body.querySelector(`.log[data-seq="${l.seq}"]`)) return;
            const parsed = parse(l);
            const it = { line: { ...l, ...parsed }, stack: [] };
            it.group = makeGroup(it);
            items.unshift(it);
            body.insertBefore(it.group, body.firstChild);
            if (l.seq != null && (oldestSeq == null || l.seq < oldestSeq)) oldestSeq = l.seq;
          });
          row = body.querySelector(`.log[data-seq="${seq}"]`);
        }
      } catch { /* 忽略 */ }
    }
    if (row) {
      row.scrollIntoView({ block: 'center' });
      row.classList.add('is-hit');
      setTimeout(() => row.classList.remove('is-hit'), 1400);
    } else if (cfg.toast) {
      cfg.toast('这条日志已经很早，下载完整日志可以查看', { tone: 'blue' });
    }
  }

  syncPause();
  syncChips();
  syncCommandState();
  renderTail();

  if (cfg.registerConsole) cfg.registerConsole(appendLive);
  const offState = cfg.registerState ? cfg.registerState(() => syncCommandState()) : null;

  return {
    node: root,
    append: appendLive,
    setLines,
    mergeLines,
    appendLocal,
    jumpTo,
    scrollBottom,
    setConnected(connected) {
      const text = connected ? '— 已重新连接 —' : '— 连接中断，日志暂停接收 —';
      const line = { seq: null, at: new Date().toISOString(), source: 'launcher', text, stream: 'system' };
      const parsed = parse(line);
      const it = { line: { ...line, ...parsed }, stack: [] };
      it.group = makeGroup(it);
      items.push(it);
      body.insertBefore(it.group, newPill);
      scrollBottom();
    },
    destroy() {
      if (cfg.unregisterConsole) cfg.unregisterConsole(appendLive);
      if (offState) offState();
      if (root.parentNode) root.parentNode.removeChild(root);
    },
  };
}
