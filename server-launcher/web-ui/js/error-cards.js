// 人话报错卡（UI_SPEC §8 + DESIGN §8.3 机器码）：文案目录 + 渲染
import { el, icon, fmtClock } from './ui-kit.js';

const C = {
  PORT_IN_USE: {
    level: 'fatal', title: '端口被占用了，服务器没能启动',
    reason: '这个端口已经被另一个程序用了（很可能是另一个服务器没关）。',
    steps: ['先看看是不是已经开着另一个服务器，关掉它', '或者到设置里把端口改成另一个没被占用的数字'],
    action: { label: '去改端口', kind: 'settings-port' },
  },
  OUT_OF_MEMORY: {
    level: 'fatal', title: '内存不够用，服务器崩溃了',
    reason: '服务器用完了分给它的内存。',
    steps: ['到设置里把内存调高一些', '人多时可以把视距调低一些'],
    action: { label: '调高内存', kind: 'settings-ram' },
  },
  RAM_INSUFFICIENT: {
    level: 'fatal', title: '主机无法分配 4096 MiB 内存',
    reason: '为操作系统预留内存后，这台电脑可分给服务器的内存低于最低要求。',
    steps: ['增加这台电脑的可用物理内存，或换一台能分给服务器至少 4096 MiB 的电脑', '换机后重新打开开服器，再准备运行环境'],
  },
  XMX_EXCEEDS_PHYSICAL: {
    level: 'fatal', title: '分给服务器的内存比电脑实际的还多',
    reason: '设置的内存超过了这台电脑能拿出来的内存。',
    steps: ['到设置里把内存调低到推荐值'],
    action: { label: '去调内存', kind: 'settings-ram' },
  },
  JAVA21_REQUIRED: {
    level: 'fatal', title: 'Java 版本不对',
    reason: '服务器需要 64 位 Java 21，但找到的不是。',
    steps: ['首装时重试「准备运行环境」', '首装完成后请停服，再到本机设置点「重新检测 Java」'],
    action: { label: '导出诊断包', kind: 'diagnostics' },
  },
  JAVA_WRONG_VERSION: {
    level: 'fatal', title: 'Java 版本不对',
    reason: '服务器需要 64 位 Java 21，但找到的不是。',
    steps: ['首装时重试「准备运行环境」', '首装完成后请停服，再到本机设置点「重新检测 Java」'],
    action: { label: '导出诊断包', kind: 'diagnostics' },
  },
  EULA_REQUIRED: {
    level: 'fatal', title: '还没有同意 Minecraft 协议',
    reason: '开服前必须同意 EULA。',
    steps: ['回到首次设置的第一步，勾选同意后再继续'],
    action: { label: '去同意协议', kind: 'setup-eula' },
  },
  EULA_NOT_ACCEPTED: {
    level: 'fatal', title: '还没有同意 Minecraft 协议',
    reason: '开服前必须同意 EULA。',
    steps: ['回到首次设置的第一步，勾选同意后再继续'],
    action: { label: '去同意协议', kind: 'setup-eula' },
  },
  DEPENDENCY_MISSING: {
    level: 'fatal', title: '有模组缺少它需要的前置模组',
    reason: '整合包里有一个模组缺少必须的前置。',
    steps: ['重新拖入一次客户端或更新包，让开服器重新检查', '还不行就导出诊断包发给整合包作者'],
    action: { label: '去更新页', kind: 'update' },
  },
  MOD_MISSING_DEPENDENCY: {
    level: 'fatal', title: '有模组缺少它需要的前置模组',
    reason: '整合包里有一个模组缺少必须的前置。',
    steps: ['重新拖入一次客户端或更新包，让开服器重新检查', '还不行就导出诊断包发给整合包作者'],
    action: { label: '去更新页', kind: 'update' },
  },
  CLIENT_ONLY_MOD: {
    level: 'fatal', title: '有只能在客户端用的模组混进来了',
    reason: '玩家电脑上才能用的模组被放进了服务器，加载它就会崩溃。',
    steps: ['重新拖入一次客户端，开服器会自动剔除它', '或者导出诊断包发给整合包作者，让作者把它加进剔除名单'],
    action: { label: '去更新页', kind: 'update' },
  },
  MOD_VERSION_MISMATCH: {
    level: 'warn', title: '有模组版本和整合包不一致',
    reason: '服务器上的模组版本和整合包要求的版本不一样。',
    steps: ['用同一个版本的整合包重新更新一次'],
    action: { label: '去更新页', kind: 'update' },
  },
  DUPLICATE_MOD_ID: {
    level: 'fatal', title: '有两个模组用了同一个身份',
    reason: '同一个模组 ID 出现了两份内容不同的文件。',
    steps: ['在更新预览里选择要保留的那一份', '不确定的话就导出诊断包发给整合包作者'],
    action: { label: '去更新页', kind: 'update' },
  },
  WORLD_LOAD_FAILED: {
    level: 'fatal', title: '存档读不出来',
    reason: '世界文件可能在上次异常关闭时损坏了。',
    steps: ['到备份页，回档到最近一个正常的备份', '回档前当前存档会自动备份，不用担心'],
    action: { label: '去备份页', kind: 'backups' },
  },
  WORLD_LOCKED: {
    level: 'fatal', title: '存档正在被别的程序使用',
    reason: '另一个服务器或程序正打开着这个存档。',
    steps: ['关掉其它正在运行的服务器或 Minecraft', '实在找不到就重启电脑后再启动'],
    action: { label: '重新启动', kind: 'start' },
  },
  DISK_FULL: {
    level: 'fatal', title: '磁盘满了',
    reason: '数据目录所在的磁盘留不出本次操作所需的空间。',
    steps: ['清理数据盘，腾出空间后重试', '也可以停服后从 Windows 托盘更换数据目录'],
  },
  DISK_LOW: {
    level: 'warn', title: '磁盘快满了',
    reason: '剩下空间不多，存档和备份可能很快存不下。',
    steps: ['删掉一些旧备份'],
    action: { label: '去备份页', kind: 'backups' },
  },
  MEMORY_PRESSURE: {
    level: 'warn', title: '内存快不够了',
    reason: '服务器已经把分配给它的内存用得很满，再多几个人可能会卡。',
    steps: ['到设置里调高内存', '或者把视距、模拟距离调低'],
    action: { label: '调高内存', kind: 'settings-ram' },
  },
  WATCHDOG_TIMEOUT: {
    level: 'fatal', title: '服务器卡住太久，被自动关掉了',
    reason: '有一次运算卡了很久（常见于一次生成很大片地形，或某台机器卡死）。',
    steps: ['直接重新启动通常就好了', '反复出现的话，导出诊断包发给整合包作者'],
    action: { label: '重新启动', kind: 'start' },
  },
  TICKING_ENTITY: {
    level: 'fatal', title: '某个方块或实体出错，让服务器崩溃了',
    reason: '有一个方块或实体在运行时报错了。',
    steps: ['先重新启动试试', '反复崩溃就回档到出问题之前，并导出诊断包发给整合包作者'],
    action: { label: '重新启动', kind: 'start' },
  },
  PERMISSION_DENIED: {
    level: 'fatal', title: '没有权限读写服务器文件',
    reason: '开服器没法写入服务器目录。',
    steps: ['Linux：用安装开服器的同一个用户运行它', 'Windows：别把服务器放在 C:\\Program Files 这类受保护的文件夹'],
    action: { label: '导出诊断包', kind: 'diagnostics' },
  },
  CRASH_LOOP: {
    level: 'fatal', title: '连续崩溃了，已暂停自动重启',
    reason: '为了避免一直重启，开服器先停下来了。',
    steps: ['看看上面其它提示，按提示处理', '处理不了就导出诊断包发给整合包作者'],
    action: { label: '导出诊断包', kind: 'diagnostics' },
  },
  FIRST_START_SLOW: {
    level: 'hint', title: '第一次启动比较慢',
    reason: '需要准备很多文件，通常 2–5 分钟。',
    steps: ['耐心等一下，之后启动会快很多'],
    action: null,
  },
  UNKNOWN_CRASH: { level: 'fatal', title: '服务器意外关闭了', reason: '没能自动判断原因。', steps: ['先重新启动试试', '还不行就导出诊断包发给整合包作者'], action: { label: '导出诊断包', kind: 'diagnostics' } },
  SERVER_FAILED: { level: 'fatal', title: '服务器没能启动', reason: '启动过程中报错了。', steps: ['先重新启动试试', '反复失败就导出诊断包发给整合包作者'], action: { label: '重新启动', kind: 'start' } },
  MOD_LOAD_FAILED: { level: 'fatal', title: '有模组加载失败了', reason: '一个模组在加载时抛出了错误。', steps: ['重新拖入一次整合包更新', '还不行就导出诊断包发给整合包作者'], action: { label: '去更新页', kind: 'update' } },
  SAVE_FAILED: { level: 'fatal', title: '存档没能保存', reason: '写入存档时出错了。', steps: ['先别关服务器，导出诊断包发给整合包作者', '如果磁盘满了，先清理空间再重试'], action: { label: '导出诊断包', kind: 'diagnostics' } },
  RELOAD_FAILED: { level: 'warn', title: '数据包没能重新加载', reason: '服务器保留了旧的数据。', steps: ['看看控制台里的报错，通常是某个数据包写错了'], action: { label: '查看控制台', kind: 'console' } },
  ROTATING_DIMENSION: { level: 'fatal', title: '主世界维度加载失败', reason: 'TrainTripWorld 的旋转维度没能创建。', steps: ['检查 level-type 是否被改动（设置页有锁定说明）', '还不行就导出诊断包发给整合包作者'], action: { label: '去设置页', kind: 'settings' } },
  GUARDRAIL: { level: 'fatal', title: '有保护设置被改动了', reason: 'TrainTripWorld 需要的几个设置不对，服务器没有启动。', steps: ['到设置页保存一次，开服器会把锁定值写回去', '还不行就导出诊断包发给整合包作者'], action: { label: '去设置页', kind: 'settings' } },
  BOOT_TIMEOUT: { level: 'fatal', title: '服务器启动超时了', reason: '等了很久还没看到启动完成的日志。', steps: ['先看看下面的控制台卡在哪一步', '导出诊断包发给整合包作者'], action: { label: '查看控制台', kind: 'console' } },
  BACKUP_UNSTABLE: { level: 'warn', title: '这次热备份没有完成', reason: '备份期间存档有文件在变，为了安全，这次备份被丢弃了。', steps: ['停止服务器后做一次离线备份'], action: { label: '去备份页', kind: 'backups' } },
  RECOVERY_REQUIRED: { level: 'fatal', title: '上次更新或回档没有恢复完成', reason: '开服器在写文件的中途停止了，需要先处理现场。', steps: ['先导出诊断包发给整合包作者', '处理后再启动服务器'], action: { label: '导出诊断包', kind: 'diagnostics' } },
  STOP_STALLED: { level: 'warn', title: '服务器还没关掉', reason: '正常关闭等太久了，可能卡在保存存档上。', steps: ['再等 1–2 分钟，大型存档保存可能比较慢', '确定卡住了再用"强制结束"'], action: null },
  PACK_VERSION: { level: 'fatal', title: '这个整合包版本不对', reason: '识别到的版本和这个开服器需要的版本不一致。', steps: ['把客户端更新到最新，再重新导入'], action: { label: '去更新页', kind: 'update' } },
  JAR_METADATA: { level: 'warn', title: '有个模组文件读不出来', reason: '这个 JAR 的元数据损坏或格式不对。', steps: ['重新下载整合包后再导入一次'], action: { label: '去更新页', kind: 'update' } },
  DEPENDENCY_GRAPH: { level: 'warn', title: '模组之间的依赖需要确认', reason: '有一个模组的前置需要人工确认。', steps: ['重新拖入整合包，按提示选择'], action: { label: '去更新页', kind: 'update' } },
  IMPORT_LIMIT: { level: 'fatal', title: '导入的内容太多了', reason: '文件数量或体积超过了开服器能处理的上限。', steps: ['改用客户端文件夹路径或 .zip 包导入'], action: { label: '去更新页', kind: 'update' } },
  INVALID_PATH: { level: 'fatal', title: '这个文件夹用不了', reason: '路径里有开服器不接受的内容。', steps: ['换一个普通的本地文件夹再试'], action: null },
  STATE_CONFLICT: { level: 'warn', title: '操作没有执行', reason: '服务器正在做别的事情，这次操作被拒绝了。', steps: ['等当前操作完成后再试'], action: null },
  STALE_PLAN: { level: 'warn', title: '导入计划过期了', reason: '这个计划放了太久或已经被处理过。', steps: ['重新拖入一次整合包'], action: null },
  STALE_REVISION: { level: 'warn', title: '设置已经被别的地方改过了', reason: '你看到的内容不是最新的。', steps: ['刷新页面后再保存一次'], action: null },
  AUTH_REQUIRED: { level: 'warn', title: '需要重新登录', reason: '登录状态过期了。', steps: ['重新输入管理密码'], action: null },
  INTERNAL: { level: 'fatal', title: '开服器内部出错了', reason: '这是一个没预料到的问题。', steps: ['重试一次', '还不行就导出诊断包发给整合包作者'], action: { label: '导出诊断包', kind: 'diagnostics' } },
};

const ALIASES = { PORT_IN_USE: 'PORT_IN_USE', JAVA21_REQUIRED: 'JAVA21_REQUIRED' };

export function lookup(code) {
  if (!code) return null;
  const key = String(code).toUpperCase();
  return C[key] || C[ALIASES[key]] || null;
}

export function severityOf(card) {
  const entry = lookup(card && card.code);
  if (entry) return entry.level;
  return card && card.severity === 'warning' ? 'warn' : 'fatal';
}

const LEVEL_ICON = { fatal: 'alert-octagon', warn: 'alert-triangle', hint: 'info' };

export function renderErrorCard(card, opts) {
  const o = opts || {};
  const entry = lookup(card.code) || {
    level: card.severity === 'warning' ? 'warn' : 'fatal',
    title: card.title_zh || '出错了',
    reason: '',
    steps: [],
    action: card.action_zh ? { label: card.action_zh, kind: 'none' } : null,
  };
  const level = entry.level;
  const wrappers = [];

  const meta = el('div', { class: 'ecard-meta' }, [
    o.count > 1 ? el('span', { class: 'badge badge-red', text: `×${o.count}` }) : null,
    el('span', { text: card.at ? fmtClock(card.at) : '' }),
    level === 'fatal' ? null : el('button', {
      class: 'btn btn-icon btn-ghost btn-sm', type: 'button', 'aria-label': '我知道了',
      on: { click: () => { if (o.onDismiss) o.onDismiss(card); } },
    }, icon('x', 'i-sm')),
  ]);

  const head = el('div', { class: 'ecard-head' }, [
    icon(LEVEL_ICON[level] || 'alert-triangle', 'i-lg'),
    el('div', { class: 'ecard-title' }, [el('h3', { text: entry.title })]),
    meta,
  ]);

  wrappers.push(head);
  if (entry.reason) wrappers.push(el('div', { class: 'ecard-reason', text: entry.reason }));

  if (entry.steps && entry.steps.length) {
    wrappers.push(el('div', { class: 'ecard-solve' }, [
      el('h4', { text: '怎么解决' }),
      el('ol', {}, entry.steps.map((s) => el('li', { text: s }))),
    ]));
  }

  const actions = [];
  if (entry.action) {
    actions.push(el('button', {
      class: 'btn btn-primary btn-sm', type: 'button', text: entry.action.label,
      on: { click: () => { if (o.onAction) o.onAction(entry.action.kind, card); } },
    }));
  }
  if (!entry.action || entry.action.kind !== 'diagnostics') {
    actions.push(el('button', {
      class: 'btn btn-secondary btn-sm', type: 'button',
      on: { click: () => { if (o.onAction) o.onAction('diagnostics', card); } },
    }, [icon('stethoscope', 'i-sm'), '导出诊断包']));
  }
  if (card.evidence_line_seq != null) {
    actions.push(el('button', {
      class: 'btn btn-ghost btn-sm', type: 'button',
      on: { click: () => { if (o.onEvidence) o.onEvidence(card.evidence_line_seq); } },
    }, '查看当时日志'));
  }
  if (actions.length) wrappers.push(el('div', { class: 'ecard-actions' }, actions));

  if (o.rawExcerpt) {
    const pre = el('pre', { hidden: true, text: o.rawExcerpt });
    const toggle = el('button', {
      class: 'link-btn', type: 'button',
      on: {
        click: () => {
          pre.hidden = !pre.hidden;
          toggle.textContent = pre.hidden ? '▸ 查看原始日志（给作者看）' : '▾ 收起原始日志';
        },
      },
    }, '▸ 查看原始日志（给作者看）');
    wrappers.push(el('div', { class: 'ecard-raw' }, [toggle, pre]));
  }

  return el('article', {
    class: `ecard sev-${level}`, role: level === 'fatal' ? 'alert' : 'status',
    dataset: { code: card.code || '' },
  }, wrappers);
}
