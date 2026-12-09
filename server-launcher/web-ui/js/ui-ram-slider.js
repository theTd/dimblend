// 内存滑块（UI_SPEC §6.3.4）：MiB 为单位、256 步长，红/琥珀/绿分区与推荐标记
import { el, icon, fmtMib } from './ui-kit.js';

const GB4 = 4096;
const GB6 = 6144;
const GB12 = 12288;

function zones(min, max, rec) {
  const greenStart = Math.max(min, Math.min(GB6, max));
  const greenEnd = Math.max(greenStart, Math.min(max, Math.max(greenStart, Math.min(GB12, rec || GB12))));
  const redEnd = Math.min(max, Math.max(min, Math.min(GB4, greenStart)));
  const out = [];
  if (redEnd > min) out.push(['red', min, redEnd]);
  if (greenStart > redEnd) out.push(['amber', redEnd, greenStart]);
  if (greenEnd > greenStart) out.push(['green', greenStart, greenEnd]);
  if (max > greenEnd) out.push(['amber', greenEnd, max]);
  return out;
}

export function createRamSlider(cfg) {
  const heap = cfg.heap;
  const min = Number(heap.min_mib);
  const max = Number(heap.max_mib);
  const step = Number(heap.step_mib) || 256;
  const rec = heap.recommended_mib;
  const blocked = max < min || rec == null;
  let value = Math.min(max, Math.max(min, Number(cfg.value != null ? cfg.value : rec || min)));
  let disabled = !!cfg.disabled || blocked;

  const readBig = el('span', { class: 'big' });
  const readNote = el('div', { class: 'field-help' });
  const fillBar = el('div', { class: 'slider-fill-bar' });
  const input = el('input', {
    type: 'range', class: 'slider', min: String(min), max: String(max), step: String(step),
    'aria-label': '给服务器的内存',
  });
  const track = el('div', { class: 'slider-fill-track' });
  const bandRow = el('div', { class: 'slider-bands', 'aria-hidden': 'true' });
  const marker = el('div', { class: 'slider-marker' });
  const status = el('div', { class: 'slider-status' });
  const useRec = el('button', {
    class: 'btn btn-ghost btn-sm', type: 'button',
    on: { click: () => setValue(rec) },
  }, '用推荐值');

  const root = el('div', { class: 'field' }, [
    el('div', { class: 'slider-read' }, [
      el('div', { class: 'row' }, [
        el('div', {}, [readBig, el('span', { class: 'unit', text: '' })]),
      ]),
      el('div', { class: 'grow' }, [readNote]),
      rec != null && !blocked ? useRec : null,
    ]),
    el('div', { class: 'slider-fill' }, [track, fillBar, input]),
    bandRow,
    marker,
    status,
    el('div', { class: 'field-help', text: '这是专门留给服务器的内存。不是越大越好——超过推荐值以后，服务器不会更快，反而会挤占电脑自己用的内存。' }),
    blocked ? renderWarning() : null,
  ]);

  function renderWarning() {
    return el('div', { class: 'note note-warn' }, [
      icon('alert-triangle', 'i-sm'),
      el('span', { text: '这台电脑现在没有足够的内存分给服务器。先关掉一些别的程序，再重新打开这个页面试试。' }),
    ]);
  }

  function paint() {
    const gb = value / 1024;
    readBig.textContent = gb.toFixed(1).replace(/\.0$/, '');
    readBig.nextSibling.textContent = ' GB';
    readNote.textContent = rec != null ? `推荐 ${fmtMib(rec)}` : '';
    const span = Math.max(1, max - min);
    const pct = ((value - min) / span) * 100;
    fillBar.style.width = pct + '%';
    input.style.setProperty('--fill', pct + '%');
    input.value = String(value);
    input.setAttribute('aria-valuetext', `${gb.toFixed(1).replace(/\.0$/, '')} GB`);

    const segs = zones(min, max, rec);
    bandRow.textContent = '';
    segs.forEach(([tone, a, b]) => {
      const w = ((b - a) / span) * 100;
      if (w <= 0) return;
      bandRow.appendChild(el('span', {
        class: 'band-' + tone, vars: { width: w + '%', 'flex-grow': '0' },
      }));
    });

    marker.textContent = '';
    if (rec != null && rec >= min && rec <= max) {
      marker.appendChild(el('span', { text: `推荐 ${fmtMib(rec)}`, vars: { left: ((rec - min) / span) * 100 + '%' } }));
    }

    let dot; let msg;
    if (value < GB4) { dot = 'sig-red'; msg = '太少了，整合包可能根本启动不了。'; }
    else if (value < Math.max(min, Math.min(GB6, max))) { dot = 'sig-amber'; msg = '能跑，但人多或跑远路时可能会卡。'; }
    else if (value <= (rec || GB12)) { dot = 'sig-green'; msg = '刚刚好。'; }
    else { dot = 'sig-amber'; msg = '给太多了，电脑本身会变卡，服务器也不会更快。'; }
    status.textContent = '';
    status.appendChild(el('span', { class: 'sig ' + dot }));
    status.appendChild(el('span', { text: msg }));
  }

  function setValue(next) {
    if (disabled) return;
    value = Math.min(max, Math.max(min, Math.round(next / step) * step));
    paint();
    if (cfg.onChange) cfg.onChange(value);
  }

  input.addEventListener('input', () => { value = Number(input.value); paint(); if (cfg.onChange) cfg.onChange(value); });
  input.addEventListener('keydown', (e) => {
    if (e.key === 'PageUp') { e.preventDefault(); setValue(value + step * 5); }
    if (e.key === 'PageDown') { e.preventDefault(); setValue(value - step * 5); }
  });

  if (disabled) {
    input.disabled = true;
    useRec.disabled = true;
    useRec.setAttribute('aria-disabled', 'true');
  }
  paint();

  return {
    node: root,
    getValue: () => value,
    setValue: (v) => { value = Math.min(max, Math.max(min, v)); paint(); },
    setDisabled: (v) => {
      disabled = !!v || blocked;
      input.disabled = disabled;
      useRec.disabled = disabled;
    },
  };
}
