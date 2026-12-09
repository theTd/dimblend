// 轨道站点条（UI_SPEC §5.4）：横向 / 竖向，完成、当前、失败三态
import { el, icon } from './ui-kit.js';

// stations: [{label, detail, state: 'done'|'current'|'todo'|'failed'}]
export function createStepper(stations, opts) {
  const o = opts || {};
  const list = el('ol', {
    class: 'rail' + (o.vertical ? ' rail-vert' : ''),
    role: 'list',
    'aria-label': o.label || '步骤',
  });

  stations.forEach((st, i) => {
    const state = st.state || 'todo';
    const dot = el('span', { class: 'rail-dot', 'aria-hidden': 'true' }, [
      state === 'done' ? icon('check') : state === 'failed' ? icon('x') : null,
    ]);
    const text = el('span', { class: 'rail-text' }, [
      el('span', { class: 'rail-label', text: st.label }),
      st.detail ? el('span', { class: 'rail-detail', text: st.detail }) : null,
    ]);
    const item = el('li', {
      class: `rail-item is-${state}`,
      'aria-current': state === 'current' ? 'step' : null,
      'aria-label': `第 ${i + 1} 步，共 ${stations.length} 步：${st.label}，${
        state === 'done' ? '已完成' : state === 'current' ? '进行中' : state === 'failed' ? '失败' : '未开始'
      }`,
    }, [dot, text]);
    list.appendChild(item);
  });

  return {
    node: list,
    update(next) {
      const items = Array.from(list.children);
      next.forEach((st, i) => {
        const item = items[i];
        if (!item) return;
        item.className = `rail-item is-${st.state || 'todo'}`;
        const dot = item.firstChild;
        dot.textContent = '';
        if (st.state === 'done') dot.appendChild(icon('check'));
        else if (st.state === 'failed') dot.appendChild(icon('x'));
        const label = item.querySelector('.rail-label');
        if (label) label.textContent = st.label;
        let detail = item.querySelector('.rail-detail');
        if (st.detail) {
          if (!detail) {
            detail = el('span', { class: 'rail-detail' });
            item.querySelector('.rail-text').appendChild(detail);
          }
          detail.textContent = st.detail;
        } else if (detail) {
          detail.remove();
        }
      });
    },
  };
}
