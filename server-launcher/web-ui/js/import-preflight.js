// 浏览器导入预检（DESIGN §3.3）：目录清单、剔除无用目录、JAR 元数据片段读取
import { fmtBytes } from './ui-kit.js';

const CONTENT_DIRS = ['mods', 'config', 'defaultconfigs', 'tacz', 'moonlight-global-datapacks', 'libraries'];
const LAYOUT_DIRS = [...CONTENT_DIRS, 'versions', 'instances', 'minecraft', '.minecraft'];
const SKIP_DIRS = ['saves', 'screenshots', 'logs', 'shaderpacks', 'resourcepacks', 'assets', 'pcl', 'crash-reports'];
const INSTALLER_NAME = 'neoforge-21.1.249-installer.jar';

const lower = (s) => String(s).toLowerCase();

function readSlice(file, start, length) {
  return file.slice(start, start + length).arrayBuffer();
}

function u16(view, off) { return view.getUint16(off, true); }
function u32(view, off) { return view.getUint32(off, true); }

async function inflate(bytes) {
  if (typeof DecompressionStream === 'undefined') throw new Error('no-decompression-stream');
  const stream = new DecompressionStream('deflate-raw');
  const writer = stream.writable.getWriter();
  writer.write(new Uint8Array(bytes));
  writer.close();
  const buf = await new Response(stream.readable).arrayBuffer();
  return buf;
}

async function entryText(file, record) {
  const head = await readSlice(file, record.offset, 30);
  const h = new DataView(head);
  if (u32(h, 0) !== 0x04034b50) throw new Error('bad-local-header');
  const nameLen = u16(h, 26);
  const extraLen = u16(h, 28);
  const dataStart = record.offset + 30 + nameLen + extraLen;
  let compressed = await readSlice(file, dataStart, record.compSize);
  if (record.method === 0) return new TextDecoder('utf-8', { fatal: false }).decode(compressed);
  if (record.method === 8) {
    const inflated = await inflate(compressed);
    return new TextDecoder('utf-8', { fatal: false }).decode(inflated);
  }
  throw new Error('unsupported-compression');
}

// 只读中央目录，不解压整个 JAR
export async function readJarMetadata(file) {
  try {
    if (file.size < 22) throw new Error('too-small');
    const tailLen = Math.min(file.size, 66 * 1024);
    const tail = new DataView(await readSlice(file, file.size - tailLen, tailLen));
    let eocd = -1;
    for (let i = tail.byteLength - 22; i >= 0; i -= 1) {
      if (tail.getUint8(i) === 0x50 && tail.getUint8(i + 1) === 0x4b && tail.getUint8(i + 2) === 0x05 && tail.getUint8(i + 3) === 0x06) { eocd = i; break; }
    }
    if (eocd < 0) throw new Error('no-eocd');
    const count = u16(tail, eocd + 10);
    const cdSize = u32(tail, eocd + 12);
    const cdOffset = u32(tail, eocd + 16);
    if (cdOffset + cdSize > file.size) throw new Error('bad-cd');
    const cdView = new DataView(await readSlice(file, cdOffset, Math.min(cdSize, 8 * 1024 * 1024)));
    let p = 0;
    let neo = null;
    let legacy = null;
    for (let i = 0; i < count && p + 46 <= cdView.byteLength; i += 1) {
      if (u32(cdView, p) !== 0x02014b50) break;
      const method = u16(cdView, p + 10);
      const compSize = u32(cdView, p + 20);
      const nameLen = u16(cdView, p + 28);
      const extraLen = u16(cdView, p + 30);
      const commentLen = u16(cdView, p + 32);
      const offset = u32(cdView, p + 42);
      const nameBytes = new Uint8Array(cdView.buffer, cdView.byteOffset + p + 46, nameLen);
      const name = new TextDecoder('utf-8').decode(nameBytes);
      const record = { method, compSize, offset };
      if (name === 'META-INF/neoforge.mods.toml') neo = record;
      else if (name === 'META-INF/mods.toml') legacy = record;
      p += 46 + nameLen + extraLen + commentLen;
    }
    const target = neo || legacy;
    if (!target) return { mod_ids: [], metadata: 'known' };
    const text = await entryText(file, target);
    if (text.length > 2 * 1024 * 1024) return { mod_ids: [], metadata: 'unreadable' };
    const ids = [];
    let inMod = false;
    for (const line of text.split(/\r?\n/)) {
      const field = line.trimStart();
      if (field.startsWith('[')) inMod = /^\[\[\s*mods\s*\]\]\s*(?:#.*)?$/.test(field);
      if (!inMod) continue;
      const id = field.match(/^modId\s*=\s*["']([a-z][a-z0-9_]+)["']/)?.[1];
      if (id) ids.push(id);
    }
    const clientOnly = /clientSideOnly\s*=\s*true/i.test(text);
    return { mod_ids: ids.slice(0, 16), metadata: clientOnly ? 'client_only' : 'known' };
  } catch {
    return { mod_ids: [], metadata: 'unreadable' };
  }
}

function readTokensHint(tokens) {
  let minecraft = '';
  let neoforge = '';
  for (let i = 0; i < tokens.length; i += 1) {
    if (tokens[i] === '--fml.mcVersion' && tokens[i + 1]) minecraft = String(tokens[i + 1]);
    if (tokens[i] === '--fml.neoForgeVersion' && tokens[i + 1]) neoforge = String(tokens[i + 1]);
  }
  return { minecraft, neoforge };
}

function readProfileHint(text) {
  let minecraft = '';
  let neoforge = '';
  try {
    const json = JSON.parse(text);
    if (json && typeof json === 'object') {
      if (typeof json.minecraft === 'string') minecraft = json.minecraft;
      else if (typeof json.inheritsFrom === 'string') minecraft = json.inheritsFrom;
      else if (typeof json.id === 'string' && /^1\.[0-9.]+$/.test(json.id)) minecraft = json.id;
      if (typeof json.neoforge === 'string') neoforge = json.neoforge;
      if (Array.isArray(json.components)) {
        for (const c of json.components) {
          if (c && c.uid === 'net.minecraft' && typeof c.version === 'string') minecraft = c.version;
          if (c && c.uid === 'net.neoforged' && typeof c.version === 'string') neoforge = c.version;
        }
      }
      if (!neoforge && Array.isArray(json.libraries)) {
        for (const lib of json.libraries) {
          if (lib && typeof lib.name === 'string' && lib.name.startsWith('net.neoforged:neoforge:')) {
            neoforge = lib.name.slice('net.neoforged:neoforge:'.length).split(':')[0] || '';
            break;
          }
        }
      }
      if (json.arguments && Array.isArray(json.arguments.game)) {
        const fromArgs = readTokensHint(json.arguments.game.filter((t) => typeof t === 'string'));
        if (fromArgs.minecraft) minecraft = fromArgs.minecraft;
        if (fromArgs.neoforge) neoforge = fromArgs.neoforge;
      }
    }
  } catch { /* fallback to token scan */ }
  if (!minecraft) {
    const mc = text.match(/--fml\.mcVersion["',\s]+([^\s"',]+)/);
    if (mc) minecraft = mc[1];
  }
  if (!neoforge) {
    const nf = text.match(/--fml\.neoForgeVersion["',\s]+([^\s"',]+)/);
    if (nf) neoforge = nf[1];
  }
  if (!minecraft && !neoforge) return null;
  return { minecraft, neoforge };
}

async function readEntries(reader) {
  const out = [];
  for (;;) {
    const batch = await new Promise((resolve, reject) => reader.readEntries(resolve, reject));
    if (!batch.length) break;
    out.push(...batch);
  }
  return out;
}

export async function collectEntry(entry, prefix, out) {
  if (entry.isFile) {
    const file = await new Promise((resolve, reject) => entry.file(resolve, reject));
    out.push({ file, path: prefix ? `${prefix}/${entry.name}` : entry.name });
    return;
  }
  if (entry.isDirectory) {
    const inManaged = prefix && prefix.split('/').some((s) => CONTENT_DIRS.includes(lower(s)));
    if (!inManaged && SKIP_DIRS.includes(lower(entry.name))) return;
    const children = await readEntries(entry.createReader());
    const next = prefix ? `${prefix}/${entry.name}` : entry.name;
    for (const child of children) await collectEntry(child, next, out);
  }
}

export function collectFiles(fileList) {
  return Array.from(fileList).map((file) => ({ file, path: file.webkitRelativePath || file.name }));
}

export function normalizeTree(files) {
  const list = files.filter((f) => f.path && f.file);
  const firsts = new Set(list.map((f) => f.path.split('/')[0].toLowerCase()));
  if (list.length && firsts.size === 1 && list.every((f) => f.path.includes('/'))) {
    const wrapper = list[0].path.split('/')[0].toLowerCase();
    if (!LAYOUT_DIRS.includes(wrapper) && !SKIP_DIRS.includes(wrapper)) {
      return list.map((f) => ({ file: f.file, path: f.path.split('/').slice(1).join('/') })).filter((f) => f.path);
    }
  }
  return list;
}

function keepPath(path) {
  const segs = path.split('/').filter(Boolean);
  if (!segs.length) return false;
  let walk = 'root';
  for (let i = 0; i < segs.length - 1; i += 1) {
    const seg = lower(segs[i]);
    if (walk !== 'managed' && SKIP_DIRS.includes(seg)) return false;
    if (walk === 'root') {
      if (seg === '.minecraft' || seg === 'minecraft') walk = 'root';
      else if (seg === 'versions') walk = 'versions';
      else if (seg === 'instances') walk = 'instances';
      else if (seg === 'mods') walk = 'mods';
      else if (CONTENT_DIRS.includes(seg)) walk = 'managed';
      else return false;
    } else if (walk === 'versions') {
      walk = i > 2 ? 'profile' : 'root';
    } else if (walk === 'instances') {
      walk = 'instance';
    } else if (walk === 'instance') {
      if (seg === '.minecraft' || seg === 'minecraft') walk = 'root';
      else return false;
    } else if (walk === 'managed') {
      walk = 'managed';
    } else {
      return false;
    }
  }
  const fileName = lower(segs[segs.length - 1]);
  if (walk === 'root' || walk === 'instance' || walk === 'profile') {
    return fileName.endsWith('.json') || fileName === INSTALLER_NAME;
  }
  if (walk === 'mods') return fileName.endsWith('.jar');
  if (walk === 'managed') return true;
  return false;
}

export async function buildHints(files, opts) {
  const o = opts || {};
  const list = normalizeTree(files).filter((f) => keepPath(f.path));
  const hints = [];
  const byPath = new Map();
  const jarJobs = [];
  let skippedBytes = files.reduce((sum, f) => sum + (f.file ? f.file.size : 0), 0);

  for (const item of list) {
    const hint = {
      path: item.path,
      size_bytes: item.file.size,
      mtime_ms: item.file.lastModified || 0,
    };
    hints.push(hint);
    byPath.set(item.path, item.file);
    skippedBytes -= item.file.size;
    const segs = item.path.split('/');
    const isModJar = segs.length >= 2 && lower(segs[segs.length - 2]) === 'mods' && /\.jar$/i.test(item.path);
    if (isModJar && jarJobs.length < (o.maxJars || 400)) jarJobs.push({ hint, file: item.file });
  }

  // 版本提示：根 JSON、mmc-pack.json 与 versions/*/*.json
  const jsonJobs = list.filter((f) => /\.json$/i.test(f.path) && f.file.size < 2 * 1024 * 1024).slice(0, 12);
  for (const job of jsonJobs) {
    try {
      const text = await job.file.text();
      const profile = readProfileHint(text);
      if (profile) {
        const hint = hints.find((h) => h.path === job.path);
        if (hint) hint.profile_hint = profile;
      }
    } catch { /* 版本提示只是加分项 */ }
  }

  let done = 0;
  const concurrency = 4;
  let cursor = 0;
  async function worker() {
    for (;;) {
      const index = cursor;
      cursor += 1;
      if (index >= jarJobs.length) return;
      const job = jarJobs[index];
      const meta = await readJarMetadata(job.file);
      job.hint.mod_ids = meta.mod_ids;
      job.hint.metadata = meta.metadata;
      done += 1;
      if (o.onProgress) o.onProgress(done, jarJobs.length);
    }
  }
  await Promise.all(Array.from({ length: Math.min(concurrency, jarJobs.length || 1) }, worker));

  return {
    hints,
    byPath,
    stats: {
      keptFiles: list.length,
      keptBytes: list.reduce((sum, f) => sum + f.file.size, 0),
      skippedBytes: Math.max(0, skippedBytes),
      unreadableJars: jarJobs.filter((j) => j.hint.metadata === 'unreadable').length,
    },
  };
}

export function summarizeSelection(result) {
  return `已准备 ${result.stats.keptFiles} 个文件（${fmtBytes(result.stats.keptBytes)}），跳过 ${fmtBytes(result.stats.skippedBytes)} 不需要的内容`;
}
