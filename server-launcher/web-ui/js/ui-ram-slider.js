// 内存滑块（UI_SPEC §6.3.4）：MiB 为单位、256 步长，红/琥珀/绿分区与推荐标记
import { el, icon, fmtMib } from './ui-kit.js';

const GB6 = 6144;
const GB12 = 12288;

function zones(min, max, rec) {
  const greenStart = Math.max(min, Math.min(GB6, max));
  const greenEnd = Math.max(greenStart, Math.min(max, Math.max(greenStart, Math.min(GB12, rec || GB12))));
  const out = [];
  if (greenStart > min) out.push(['amber', min, greenStart]);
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
  const clamp = (value) => Math.min(Math.max(min, max), Math.max(min, value));
  let value = clamp(Number(cfg.value ?? rec ?? min));
  let disabled = !!cfg.disabled || blocked;

  const readBig = el('span', { class: 'big' });
  const readNote = el('div', { class: 'field-help' });
  const fillBar = el('div', { class: 'slider-fill-bar' });
  const input = el('input', {
    type: 'range', class: 'slider', min: String(min), max: String(Math.max(min, max)), step: String(step),
    'aria-label': '给服务器的内存',
  });
  const track = el('div', { class: 'slider-fill-track' });
  const bandRow = el('div', { class: 'slider-bands', 'aria-hidden': 'true' });
  const marker = el('div', { class: 'slider-marker' });
  const status = el('div', { class: 'slider-status', 'aria-live': 'polite' });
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
  ]);

  function paint() {
    const gb = value / 1024;
    readBig.textContent = blocked ? '不可分配' : gb.toFixed(1).replace(/\.0$/, '');
    readBig.nextSibling.textContent = blocked ? '' : ' GB';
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

    status.textContent = '';
    if (blocked) {
      status.appendChild(el('div', { class: 'note note-warn' }, [
        icon('alert-triangle', 'i-sm'),
        el('span', { text: '这台电脑最多可分配 ' + fmtMib(max) + '。开服至少需要 4096 MiB，请增加主机内存或换一台电脑。' }),
      ]));
      return;
    }
    const warnings = [];
    if (value < GB6) warnings.push('分给服务器的内存低于 6 GB，整合包可能较吃紧。建议关闭多余程序，或换一台可分配 6–8 GB 内存的电脑。');
    if (value > heap.available_allowance_mib) warnings.push('当前可用内存偏低，请在启动服务器前关闭多余程序。');
    if (warnings.length) {
      status.appendChild(el('div', { class: 'note note-warn' }, [
        icon('alert-triangle', 'i-sm'),
        el('span', { text: warnings.join(' ') }),
      ]));
    } else if (value <= rec) {
      status.appendChild(el('span', { class: 'sig sig-green' }));
      status.appendChild(el('span', { text: '内存分配在推荐范围内。' }));
    } else {
      status.appendChild(el('span', { class: 'sig sig-amber' }));
      status.appendChild(el('span', { text: '当前分配高于推荐值，会减少电脑可用内存。' }));
    }
  }

  function setValue(next) {
    if (disabled) return;
    value = clamp(Math.round(next / step) * step);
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
    getValue: () => blocked ? null : value,
    setValue: (v) => { value = clamp(v); paint(); },
    setDisabled: (v) => {
      disabled = !!v || blocked;
      input.disabled = disabled;
      useRec.disabled = disabled;
    },
  };
}
