// 认证屏（UI_SPEC §7.1 / §7.2）与本地托盘引导
import { el, icon, clear } from './ui-kit.js';
import { api, ApiError } from './api-client.js';
import { toast } from './ui-toast.js';

function brandMark() {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('class', 'i brand-mark');
  svg.setAttribute('aria-hidden', 'true');
  const use = document.createElementNS('http://www.w3.org/2000/svg', 'use');
  use.setAttribute('href', '#i-train');
  svg.appendChild(use);
  return svg;
}

function field(labelText, control, help, errorNode) {
  return el('div', { class: 'field' }, [
    el('label', { class: 'field-label', text: labelText }),
    control,
    help ? el('div', { class: 'field-help', text: help }) : null,
    errorNode || null,
  ]);
}

function errorLine(message) {
  return el('div', { class: 'field-error', hidden: !message }, [icon('alert-triangle', 'i-sm'), el('span', { text: message || '' })]);
}

function setError(node, message, input) {
  node.hidden = !message;
  node.lastChild.textContent = message || '';
  if (input) {
    input.classList.toggle('is-invalid', !!message);
    if (message) { input.focus(); }
  }
}

function passwordStrength(value) {
  let score = 0;
  if (value.length >= 12) score += 1;
  if (value.length >= 16) score += 1;
  if (/[a-z]/.test(value) && /[A-Z]/.test(value)) score += 1;
  if (/\d/.test(value) && /[^A-Za-z0-9]/.test(value)) score += 1;
  return Math.min(4, score);
}

function strengthRow(value) {
  const score = passwordStrength(value);
  const label = value.length === 0 ? '' : score <= 1 ? '太短' : score === 2 ? '一般' : score === 3 ? '可以' : '很好';
  const bars = el('div', { class: 'auth-strength' }, [1, 2, 3, 4].map((i) => el('span', {
    class: i <= score ? (score <= 1 ? 'on-red' : score === 4 ? 'on-green' : 'on-amber') : '',
  })));
  const text = el('div', { class: 'field-help', text: label });
  return { node: el('div', { class: 'stack' }, [bars, text]), update(v) { const s = passwordStrength(v); bars.querySelectorAll('span').forEach((b, i) => { b.className = i < s ? (s <= 1 ? 'on-red' : s === 4 ? 'on-green' : 'on-amber') : ''; }); text.textContent = v.length === 0 ? '' : s <= 1 ? '太短' : s === 2 ? '一般' : s === 3 ? '可以' : '很好'; } };
}

function shell(children) {
  return el('div', { class: 'auth-shell' }, [
    el('div', { class: 'auth-brand' }, [brandMark(), el('div', { class: 'brand-name', text: 'TrainTripWorld 开服器' })]),
    el('div', { class: 'auth-card' }, children),
  ]);
}

export function mountAuth(container, ctx, kind, extra) {
  clear(container);
  if (kind === 'local') return mountLocal(container, ctx, extra);
  if (kind === 'setup') return mountSetup(container, ctx, extra);
  return mountLogin(container, ctx, extra);
}

function mountLocal(container, ctx, extra) {
  const note = extra && extra.failed ? '这个一次性链接已经用过了或过期了，请从托盘重新打开面板。' : '';
  const view = shell([
    el('div', { class: 'auth-title', text: '请从开服器的托盘打开管理页' }),
    el('div', { class: 'auth-desc', text: '为了安全，这个管理页只能从服务器那台电脑上打开，而且要用开服器生成的一次性链接。' }),
    el('div', { class: 'sunken stack' }, [
      el('div', { class: 'row' }, [icon('info', 'i'), el('span', { text: 'Windows：右键右下角托盘里的开服器图标，点「打开面板」。' })]),
      el('div', { class: 'row' }, [icon('terminal', 'i'), el('span', { text: 'Linux 无界面：在终端里找到开服器打印的网址，用浏览器打开。' })]),
    ]),
    note ? el('div', { class: 'field-error' }, [icon('alert-triangle', 'i-sm'), el('span', { text: note })]) : null,
    el('button', { class: 'btn btn-primary btn-lg btn-block', type: 'button', on: { click: () => location.reload() } }, '重新检测'),
    el('div', { class: 'auth-foot muted', text: '关掉这个网页不会关闭服务器。' }),
  ]);
  container.appendChild(view);
  return () => {};
}

function mountSetup(container, ctx, extra) {
  const codeInput = el('input', {
    class: 'input auth-code', type: 'text', autocomplete: 'one-time-code', spellcheck: 'false',
    maxlength: '64', placeholder: '粘贴终端里的一次性设置码', 'aria-label': '一次性设置码',
  });
  const passInput = el('input', { class: 'input', type: 'password', autocomplete: 'new-password', 'aria-label': '管理密码' });
  const pass2Input = el('input', { class: 'input', type: 'password', autocomplete: 'new-password', 'aria-label': '再输一次管理密码' });
  const eyeBtn = el('button', {
    class: 'btn btn-icon btn-ghost btn-sm', type: 'button', 'aria-label': '显示密码',
    on: {
      click: () => {
        const shown = passInput.type === 'text';
        passInput.type = shown ? 'password' : 'text';
        clear(eyeBtn);
        eyeBtn.appendChild(icon(shown ? 'eye' : 'eye-off', 'i-sm'));
        eyeBtn.setAttribute('aria-label', shown ? '显示密码' : '隐藏密码');
      },
    },
  }, icon('eye', 'i-sm'));
  const passWrap = el('div', { class: 'input-wrap' }, [passInput, eyeBtn]);
  const strength = strengthRow('');
  const err = errorLine('');
  const submit = el('button', { class: 'btn btn-primary btn-lg btn-block', type: 'button', text: '设置并进入' });
  const expiry = errorLine('');

  passInput.addEventListener('input', () => strength.update(passInput.value));

  let lockTimer = null;
  function lock(seconds) {
    let left = seconds;
    submit.disabled = true;
    submit.classList.add('is-busy');
    const tick = () => {
      submit.textContent = `请 ${left} 秒后再试`;
      if (left <= 0) {
        submit.disabled = false;
        submit.classList.remove('is-busy');
        submit.textContent = '设置并进入';
        clearInterval(lockTimer);
      }
      left -= 1;
    };
    tick();
    clearInterval(lockTimer);
    lockTimer = setInterval(tick, 1000);
  }

  submit.addEventListener('click', async () => {
    const code = codeInput.value.trim();
    const password = passInput.value;
    const passBytes = new TextEncoder().encode(password).length;
    if (!code) { setError(err, '请先输入或粘贴终端里显示的一次性设置码', codeInput); return; }
    if (passBytes < 12) { setError(err, '密码至少要 12 个字节，太短容易被猜到', passInput); return; }
    if (passBytes > 128) { setError(err, '密码最多 128 个 UTF-8 字节', passInput); return; }
    if (password !== pass2Input.value) { setError(err, '两次输入的密码不一样', pass2Input); return; }
    setError(err, '');
    submit.disabled = true;
    submit.classList.add('is-busy');
    submit.textContent = '正在设置…';
    try {
      const gate = await api.post('/auth/setup', { code, password });
      toast('密码设置好了');
      submit.classList.remove('is-busy');
      if (ctx.onAuthenticated) ctx.onAuthenticated(gate, 'setup');
    } catch (e) {
      submit.disabled = false;
      submit.classList.remove('is-busy');
      submit.textContent = '设置并进入';
      if (e instanceof ApiError && e.status === 429) {
        const wait = e.retryAfter || 60;
        setError(err, `试错次数太多，请 ${wait} 秒后再试`);
        lock(wait);
        return;
      }
      if (e.code === 'SETUP_REQUIRED' || e.status === 409) setError(err, '设置码已过期。可在服务器运行 --reset-password 生成新设置码。');
      else if (e.code === 'AUTH_FAILED') setError(err, '设置码不对或已过期，请对照终端再检查一遍');
      else setError(err, e.message || '设置没有成功，请再试一次');
    }
  });

  const view = shell([
    el('div', { class: 'auth-title', text: '设置管理密码' }),
    el('div', { class: 'auth-desc', text: '这是第一次从远程打开管理页。为了安全，请先输入服务器终端或托盘提示里显示的一次性设置码，再设置一个管理密码。' }),
    el('div', { class: 'auth-demo', text: '面板入口 https://192.168.1.23:8787\n一次性设置码 xK9mP2vQ8nL4rT7wY1zB3c' }),
    el('div', { class: 'field-help', text: '在服务器的终端/SSH 窗口或启动提示里找到「一次性设置码」（15 分钟内有效）。' }),
    field('一次性设置码', codeInput, '原样粘贴「一次性设置码」后面的字符。'),
    field('管理密码', passWrap, '12–128 位。以后每次从其它设备打开管理页都要输入。', err),
    strength.node,
    field('再输一次', pass2Input),
    expiry,
    submit,
  ]);
  container.appendChild(view);
  setTimeout(() => codeInput.focus(), 30);
  return () => clearInterval(lockTimer);
}

function mountLogin(container, ctx) {
  const passInput = el('input', { class: 'input', type: 'password', autocomplete: 'current-password', 'aria-label': '管理密码' });
  const eyeBtn = el('button', {
    class: 'btn btn-icon btn-ghost btn-sm', type: 'button', 'aria-label': '显示密码',
    on: { click: () => {
      const shown = passInput.type === 'text';
      passInput.type = shown ? 'password' : 'text';
      clear(eyeBtn);
      eyeBtn.appendChild(icon(shown ? 'eye' : 'eye-off', 'i-sm'));
      eyeBtn.setAttribute('aria-label', shown ? '显示密码' : '隐藏密码');
    } },
  }, icon('eye', 'i-sm'));
  const wrap = el('div', { class: 'input-wrap' }, [passInput, eyeBtn]);
  const err = errorLine('');
  const submit = el('button', { class: 'btn btn-primary btn-lg btn-block', type: 'button', text: '进入管理页' });
  const forgot = el('div', { class: 'stack', hidden: true }, [
    el('div', { class: 'field-help', text: '在服务器那台电脑上直接打开管理页（不需要密码），到「设置 → 远程管理」重设。Linux 无界面服务器：重启开服器，用终端里新显示的安装码重新设置。' }),
  ]);
  const forgotBtn = el('button', { class: 'link-btn auth-foot', type: 'button', on: { click: () => { forgot.hidden = !forgot.hidden; } } }, '忘记密码？');

  let lockTimer = null;
  function lock(seconds) {
    let left = seconds;
    submit.disabled = true;
    const tick = () => {
      submit.textContent = `请 ${left} 秒后再试`;
      if (left <= 0) { submit.disabled = false; submit.textContent = '进入管理页'; clearInterval(lockTimer); }
      left -= 1;
    };
    tick();
    clearInterval(lockTimer);
    lockTimer = setInterval(tick, 1000);
  }

  async function attempt() {
    if (!passInput.value) { setError(err, '请先输入管理密码', passInput); return; }
    setError(err, '');
    submit.disabled = true;
    submit.classList.add('is-busy');
    submit.textContent = '正在登录…';
    try {
      const gate = await api.post('/auth/login', { password: passInput.value });
      submit.classList.remove('is-busy');
      if (ctx.onAuthenticated) ctx.onAuthenticated(gate, 'login');
    } catch (e) {
      submit.disabled = false;
      submit.classList.remove('is-busy');
      submit.textContent = '进入管理页';
      if (e instanceof ApiError && e.status === 429) {
        setError(err, `试错次数太多，请 ${e.retryAfter || 60} 秒后再试`);
        lock(e.retryAfter || 60);
        return;
      }
      setError(err, e.code === 'AUTH_FAILED' ? '密码不对' : (e.message || '登录没有成功，请再试一次'), passInput);
      passInput.classList.remove('shake');
      void passInput.offsetWidth;
      passInput.classList.add('shake');
    }
  }

  submit.addEventListener('click', attempt);
  passInput.addEventListener('keydown', (e) => { if (e.key === 'Enter') attempt(); });

  const view = shell([
    el('div', { class: 'auth-title', text: '输入管理密码' }),
    el('div', { class: 'auth-desc', text: '这是 TrainTripWorld 服务器的管理页。' }),
    field('管理密码', wrap, null, err),
    submit,
    el('div', { class: 'auth-foot' }, [forgotBtn]),
    forgot,
  ]);
  container.appendChild(view);
  setTimeout(() => passInput.focus(), 30);
  return () => clearInterval(lockTimer);
}
