// 拖放区（UI_SPEC §6.1.2 七态）：空闲 / 拖入 / 无效 / 传输 / 识别 / 成功 / 失败
import { el, icon, clear, fmtBytes } from './ui-kit.js';

const hasDirectory = () => 'webkitdirectory' in document.createElement('input');

export function createDropzone(cfg) {
  const local = !!cfg.local;
  const kind = cfg.kind || 'client';
  const folderAllowed = cfg.folderAllowed !== false;
  const root = el('div', { class: 'dropzone' });

  let state = 'idle';
  let busy = null;
  let dragDepth = 0;
  let errorNodes = [];
  let invalidMessage = '只能放一个文件夹或一个 .zip 文件';

  const folderInput = el('input', {
    type: 'file', hidden: true, multiple: true, webkitdirectory: true,
    on: { change: () => { const files = Array.from(folderInput.files || []); folderInput.value = ''; if (files.length) cfg.onTreeFiles(files); } },
  });
  const zipInput = el('input', {
    type: 'file', hidden: true, accept: '.zip,application/zip',
    on: { change: () => { const f = zipInput.files && zipInput.files[0]; zipInput.value = ''; if (f) cfg.onZip(f); } },
  });

  let pathInput = null;
  const pathWrap = el('div', { class: 'dz-path', hidden: true }, [
    el('input', { class: 'input', type: 'text', placeholder: '例如 D:\\TrainTripWorld', 'aria-label': '客户端文件夹路径', ref: (n) => { pathInput = n; } }),
    el('button', {
      class: 'btn btn-secondary btn-sm', type: 'button',
      on: { click: () => { const v = pathInput.value.trim(); if (v && cfg.onPath) cfg.onPath(v); } },
    }, '使用这个路径'),
  ]);

  function showPath() {
    pathWrap.hidden = false;
    if (pathInput) pathInput.focus();
  }

  function idleView() {
    const title = kind === 'update' ? '把新版本拖到这里'
      : kind === 'server' || cfg.method === 'server' ? '把服务器包 .zip 拖到这里'
        : '把客户端文件夹或 .zip 拖到这里';
    const buttons = [];
    if (folderAllowed && cfg.method !== 'server') {
      if (local && cfg.onPickFolder) {
        buttons.push(el('button', { class: 'btn btn-secondary', type: 'button', on: { click: () => cfg.onPickFolder() } },
          [icon('folder', 'i'), '选择客户端文件夹…']));
      } else if (hasDirectory()) {
        buttons.push(el('button', { class: 'btn btn-secondary', type: 'button', on: { click: () => folderInput.click() } },
          [icon('folder', 'i'), '选择文件夹…']));
      }
    }
    if (local && cfg.onPickZip) {
      buttons.push(el('button', { class: 'btn btn-secondary', type: 'button', on: { click: () => cfg.onPickZip() } },
        [icon('file-zip', 'i'), '选择 .zip 文件…']));
    } else {
      buttons.push(el('button', { class: 'btn btn-secondary', type: 'button', on: { click: () => zipInput.click() } },
        [icon('file-zip', 'i'), '选择 .zip 文件…']));
    }
    if (!hasDirectory() && !local) {
      return [
        el('div', { class: 'dz-icon' }, icon('upload', 'i-lg')),
        el('div', { class: 'dz-title', text: '这个浏览器不支持直接选文件夹，请先把客户端文件夹压缩成 .zip' }),
        el('div', { class: 'dz-actions' }, buttons),
      ];
    }
    return [
      el('div', { class: 'dz-icon' }, icon('upload', 'i-lg')),
      el('div', { class: 'dz-title', text: title }),
      el('div', { class: 'dz-sub', text: '或者' }),
      el('div', { class: 'dz-actions' }, buttons),
      el('div', { class: 'dz-note', text: '找不到客户端文件夹？在启动器（如 HMCL、PCL）里找到这个整合包，点"打开文件夹"，里面有 mods 文件夹的那一层就是。' }),
      local && cfg.onPath ? el('button', {
        class: 'link-btn', type: 'button', on: { click: showPath },
      }, '或者直接粘贴文件夹路径') : null,
    ];
  }

  function invalidView(message) {
    return [
      el('div', { class: 'dz-icon', vars: { color: 'var(--signal-red-ink)' } }, icon('x', 'i-lg')),
      el('div', { class: 'dz-title', text: message || '只能放一个文件夹或一个 .zip 文件' }),
      el('div', { class: 'dz-actions' }, [
        el('button', { class: 'btn btn-secondary', type: 'button', on: { click: () => setIdle() } }, '重新选择'),
      ]),
    ];
  }

  function busyView() {
    const p = busy || {};
    const pct = p.total ? Math.min(100, Math.round((p.loaded / p.total) * 100)) : 0;
    return [
      el('div', { class: 'dz-file' }, [
        icon('file-zip', 'i'),
        el('span', { class: 'truncate', text: p.fileLabel || '整合包' }),
      ]),
      el('div', { class: 'progress' + (p.indeterminate ? ' is-indeterminate' : '') }, [
        el('div', { class: 'progress-meta' }, [
          el('span', { class: 'progress-stage', text: p.stage || '正在复制文件' }),
          el('span', { class: 'progress-value', text: p.total ? `${fmtBytes(p.loaded)} / ${fmtBytes(p.total)} · ${pct}%` : '' }),
        ]),
        el('div', { class: 'progress-track' }, [el('div', { class: 'progress-fill', vars: { width: p.total ? pct + '%' : '30%' } })]),
      ]),
      p.detail ? el('div', { class: 'dz-note truncate', text: p.detail }) : null,
      p.onCancel ? el('div', { class: 'dz-actions' }, [
        el('button', {
          class: 'btn btn-ghost btn-sm', type: 'button',
          on: { click: p.onCancel },
        }, '取消'),
      ]) : null,
    ];
  }

  function render() {
    root.className = 'dropzone' + (state === 'busy' ? ' is-compact' : '') + (state === 'drag-over' ? ' is-over' : '') + (state === 'drag-invalid' ? ' is-invalid' : '');
    clear(root);
    if (state === 'idle') idleView().forEach((n) => n && root.appendChild(n));
    if (state === 'busy') busyView().forEach((n) => n && root.appendChild(n));
    if (state === 'error') (errorNodes || []).forEach((n) => n && root.appendChild(n));
    if (state === 'drag-over') {
      [el('div', { class: 'dz-icon' }, icon('upload', 'i-lg')), el('div', { class: 'dz-title', text: '松开鼠标，开始导入' })].forEach((n) => root.appendChild(n));
    }
    if (state === 'drag-invalid') invalidView(invalidMessage).forEach((n) => root.appendChild(n));
    root.appendChild(folderInput);
    root.appendChild(zipInput);
    root.appendChild(pathWrap);
  }

  function setState(next, payload) {
    state = next;
    if (next === 'busy') busy = payload || {};
    render();
  }

  function setIdle() {
    state = 'idle';
    render();
  }

  function setBusy(info) {
    state = 'busy';
    busy = info || {};
    render();
  }

  function setProgress(loaded, total) {
    if (!busy) return;
    busy.loaded = loaded;
    busy.total = total;
    render();
  }

  function setError(nodes) {
    state = 'error';
    errorNodes = nodes || [];
    render();
  }

  function setInvalid(message) {
    state = 'drag-invalid';
    invalidMessage = message || '只能放一个文件夹或一个 .zip 文件';
    render();
  }

  function pickKind(dt) {
    const items = Array.from(dt.items || []);
    if (!items.length) {
      const files = Array.from(dt.files || []);
      if (files.length === 1) return { type: files[0].name.toLowerCase().endsWith('.zip') ? 'zip' : 'file', file: files[0] };
      return { type: files.length ? 'invalid' : 'empty' };
    }
    if (items.length > 1) return { type: 'invalid' };
    const item = items[0];
    if (item.kind !== 'file') return { type: 'invalid' };
    const entry = item.webkitGetAsEntry ? item.webkitGetAsEntry() : null;
    if (entry) return { type: entry.isDirectory ? 'dir' : (entry.name.toLowerCase().endsWith('.zip') ? 'zip-entry' : 'file-entry'), entry };
    const file = item.getAsFile();
    return { type: file && file.name.toLowerCase().endsWith('.zip') ? 'zip' : 'file', file };
  }

  root.addEventListener('dragenter', (e) => {
    e.preventDefault();
    dragDepth += 1;
    if (state === 'busy') return;
    const kindInfo = pickKind(e.dataTransfer);
    if (kindInfo.type === 'invalid' || (kindInfo.type === 'file')) {
      setInvalid('只能放一个文件夹或一个 .zip 文件');
    } else {
      state = 'drag-over';
      render();
    }
  });
  root.addEventListener('dragover', (e) => {
    e.preventDefault();
    e.dataTransfer.dropEffect = state === 'drag-invalid' ? 'none' : 'copy';
  });
  root.addEventListener('dragleave', (e) => {
    e.preventDefault();
    dragDepth -= 1;
    if (dragDepth <= 0) {
      dragDepth = 0;
      if (state === 'drag-over' || state === 'drag-invalid') setIdle();
    }
  });
  root.addEventListener('drop', (e) => {
    e.preventDefault();
    dragDepth = 0;
    if (state === 'busy') return;
    const info = pickKind(e.dataTransfer);
    if (info.type === 'invalid' || info.type === 'empty' || info.type === 'file') {
      setInvalid('只能放一个文件夹或一个 .zip 文件');
      return;
    }
    if (info.type === 'dir') {
      if (!folderAllowed || cfg.method === 'server') { setInvalid('这个方式是 .zip 包，请换一个方式再拖文件夹'); return; }
      setIdle();
      if (cfg.onEntry) cfg.onEntry(info.entry);
      return;
    }
    setIdle();
    if (info.type === 'zip-entry') { info.entry.file((f) => cfg.onZip(f)); return; }
    cfg.onZip(info.file);
  });

  if (cfg.desktop) {
    root.addEventListener('ttw-drag-enter', (e) => {
      if (state === 'busy') return;
      if (e.detail.length !== 1) { setInvalid(); return; }
      setState('drag-over');
    });
    root.addEventListener('ttw-drag-leave', () => {
      if (state === 'drag-over' || state === 'drag-invalid') setIdle();
    });
    root.addEventListener('ttw-drag-drop', (e) => {
      if (state === 'busy') return;
      const paths = e.detail;
      if (paths.length !== 1) { setInvalid(); return; }
      if ((!folderAllowed || cfg.method === 'server') && !paths[0].toLowerCase().endsWith('.zip')) {
        setInvalid('请选择服务器包 .zip');
        return;
      }
      setIdle();
      cfg.onPath(paths[0]);
    });
  }

  if (local && cfg.onPath) {
    root.dataset.pathLink = '1';
  }

  render();

  return {
    node: root,
    setState, setIdle, setBusy, setProgress, setError, setInvalid,
    setMethod(method) { cfg.method = method; if (state === 'idle') render(); },
    destroy() { clear(root); },
  };
}
