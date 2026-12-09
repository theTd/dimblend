// 状态模型投影（DESIGN State.phase ⇄ UI_SPEC §4.3 视觉状态）
import { fmtDuration } from './ui-kit.js';

export const PHASE_ORDER = {
  not_ready: 1, stopped: 2, starting: 3, running: 4, stopping: 5,
};

export const PHASES = {
  not_ready: { label: '未就绪', tone: 'gray', sig: 'hollow', sub: '还没完成首次设置' },
  stopped: { label: '已停止', tone: 'gray', sig: '', sub: '服务器没有运行' },
  starting: { label: '启动中', tone: 'amber', sig: 'pulse', sub: '正在启动…' },
  running: { label: '运行中', tone: 'green', sig: '', sub: '服务器正在运行' },
  stopping: { label: '正在停止', tone: 'amber', sig: 'pulse', sub: '正在保存存档并关闭…' },
  restarting: { label: '正在重启', tone: 'amber', sig: 'ring', sub: '马上回来' },
  crashed: { label: '已崩溃', tone: 'red', sig: 'tri', sub: '服务器意外关闭了，看下方提示' },
  busy: { label: '维护中', tone: 'blue', sig: 'square', sub: '服务器正在维护，请稍候' },
  unknown: { label: '状态未知', tone: 'gray', sig: 'q', sub: '和管理程序断开了连接' },
};

export function uiPhase(state) {
  if (!state) return 'unknown';
  const p = state.phase;
  if (p === 'unconfigured') return 'not_ready';
  if (p === 'saving_stop' || p === 'stop_stalled') return 'stopping';
  if (p === 'restart_wait') return 'restarting';
  if (p === 'crash_locked') return 'crashed';
  if (p === 'recovery_required') return 'busy';
  return PHASES[p] ? p : 'unknown';
}

export function phaseInfo(key) { return PHASES[key] || PHASES.unknown; }

export function sinceSeconds(state) {
  if (!state || !state.since) return 0;
  const t = new Date(state.since).getTime();
  if (Number.isNaN(t)) return 0;
  return Math.max(0, Math.floor((Date.now() - t) / 1000));
}

export function clockOf(state) {
  const s = sinceSeconds(state);
  const mm = String(Math.floor(s / 60)).padStart(2, '0');
  const ss = String(s % 60).padStart(2, '0');
  return `${mm}:${ss}`;
}

export function playerCap(config) {
  return (config && config.settings && config.settings.game && config.settings.game.max_players) || 20;
}

export function serverPort(config) {
  return (config && config.settings && config.settings.game && config.settings.game.server_port) || 25565;
}

export function fmtAddr(host, port) {
  return port === 25565 ? host : `${host}:${port}`;
}

export function statusSubtext(key, state, info, config) {
  if (key === 'unknown') return PHASES.unknown.sub;
  if (key === 'not_ready') return '还没完成首次设置';
  if (key === 'crashed') {
    if (state && state.restart_at) {
      const left = Math.max(0, Math.round((new Date(state.restart_at).getTime() - Date.now()) / 1000));
      return `服务器崩溃了，${left} 秒后自动重启`;
    }
    return '服务器意外关闭了，看下方提示';
  }
  if (key === 'busy') return '正在维护（回档或更新），完成后可以继续操作';
  if (key === 'starting') return `正在${info.station || '启动'}… 已用 ${clockOf(state)}`;
  if (key === 'running') return `已运行 ${fmtDuration(sinceSeconds(state))} · 最多 ${playerCap(config)} 人`;
  if (key === 'stopping') return `正在保存存档并关闭… 已等待 ${sinceSeconds(state)} 秒`;
  if (key === 'restarting') return '正在重启，马上回来';
  return '服务器没有运行';
}

// 状态栏与控制卡共用的按钮描述；不含强制结束（由调用方按 stop_stalled 单独处理）
export function phaseActions(key, state) {
  if (key === 'stopped' || key === 'crashed') return [{ key: 'start', label: key === 'crashed' ? '重新启动' : '启动服务器', variant: 'go' }];
  if (key === 'starting') {
    const long = sinceSeconds(state) > 300;
    return [{ key: 'stop', label: '停止服务器', variant: 'secondary', disabled: !long, hint: long ? '' : '启动过程中请稍候，或等它启动完再停' }];
  }
  if (key === 'running') return [{ key: 'restart', label: '重启服务器', variant: 'secondary' }, { key: 'stop', label: '停止服务器', variant: 'secondary' }];
  if (key === 'restarting') return [{ key: 'stop', label: '取消自动重启', variant: 'secondary' }];
  return [];
}
