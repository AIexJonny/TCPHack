// F:\TCPHack\tools\build-gov-pdf.mjs
// TCP组织规章制度 —— Markdown 源文件 → 正式 PDF 构建脚本
// 依赖：Node.js 内置模块 + 本机 Microsoft Edge / Google Chrome（零第三方依赖）
// 用法：node tools/build-gov-pdf.mjs <输入.md> <输出.pdf> [--preview <目录>] [--keep-html]

import { readFileSync, writeFileSync, existsSync, mkdirSync, mkdtempSync, rmSync } from 'node:fs';
import { spawn } from 'node:child_process';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';

const NL = String.fromCharCode(10);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

/* ================= 1. 参数解析与浏览器定位 ================= */
const argv = process.argv.slice(2);
const positional = argv.filter((a) => a.charAt(0) !== '-');
const previewIdx = argv.indexOf('--preview');
const previewDir = previewIdx >= 0 ? resolve(argv[previewIdx + 1] || '.') : null;
const keepHtml = argv.indexOf('--keep-html') >= 0;

const inPath = resolve(positional[0] || 'docs/TCP组织规章制度.md');
const outPath = resolve(positional[1] || inPath.replace(/[.]md$/, '') + '.pdf');

const BROWSERS = [
  process.env.EDGE_PATH,
  process.env.CHROME_PATH,
  'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
  'C:/Program Files/Microsoft/Edge/Application/msedge.exe',
  'C:/Program Files/Google/Chrome/Application/chrome.exe',
  'C:/Program Files (x86)/Google/Chrome/Application/chrome.exe',
].filter(Boolean);

function findBrowser() {
  for (const p of BROWSERS) { if (existsSync(p)) return p; }
  throw new Error('未找到 Edge/Chrome，可用环境变量 EDGE_PATH 指定可执行文件路径');
}

/* ================= 2. Markdown 子集解析 ================= */
const esc = (s) => s.split('&').join('&amp;').split('<').join('&lt;').split('>').join('&gt;');

function inline(s) {
  const segs = esc(s).split('**');
  let out = '';
  for (let k = 0; k < segs.length; k++) out += (k % 2 === 1 ? '<strong>' + segs[k] + '</strong>' : segs[k]);
  return out;
}

function isBullet(s) { return (s.charAt(0) === '-' || s.charAt(0) === '*') && s.charAt(1) === ' '; }

function orderedItem(s) {
  let k = 0;
  while (k < s.length) { const c = s.charCodeAt(k); if (c >= 48 && c <= 57) k++; else break; }
  if (k === 0 || s.charAt(k) !== '.' || s.charAt(k + 1) !== ' ') return null;
  return { num: s.slice(0, k), text: s.slice(k + 2).trim() };
}

function cellsOf(line) {
  const parts = line.trim().split('|');
  if (parts.length && parts[0].trim() === '') parts.shift();
  if (parts.length && parts[parts.length - 1].trim() === '') parts.pop();
  return parts.map((p) => p.trim());
}

function isSepRow(line) {
  if (line.charAt(0) !== '|') return false;
  const cells = cellsOf(line);
  if (!cells.length) return false;
  for (const c of cells) {
    if (!c.length) return false;
    let dashes = 0;
    for (const ch of c) { if (ch === '-') dashes++; else if (ch !== ':') return false; }
    if (dashes < 1) return false;
  }
  return true;
}

function isBlockStart(s) {
  if (!s) return true;
  if (s.charAt(0) === '#') return true;
  if (s.charAt(0) === '|') return true;
  if (s.slice(0, 3) === ':::') return true;
  return !!orderedItem(s) || isBullet(s);
}

function splitFront(src) {
  const lines = src.split(NL);
  const meta = {};
  if (lines[0].trim() !== '---') return { meta, lines };
  let i = 1;
  for (; i < lines.length; i++) {
    if (lines[i].trim() === '---') { i++; break; }
    const k = lines[i].indexOf(':');
    if (k > 0) meta[lines[i].slice(0, k).trim()] = lines[i].slice(k + 1).trim();
  }
  return { meta, lines: lines.slice(i) };
}

function kvRow(line) {
  const k = line.indexOf('：');
  if (k <= 0) return '<p class="kv"><span class="v">' + inline(line) + '</span></p>';
  return '<p class="kv"><span class="k">' + inline(line.slice(0, k)) + '</span><span class="v">' + inline(line.slice(k + 1)) + '</span></p>';
}

function renderFence(kind, buf) {
  const clean = buf.map((l) => l.trim()).filter((l) => l.length);
  if (kind === 'sign') return '<div class="sign">' + clean.map((l) => '<p>' + inline(l) + '</p>').join('') + '</div>';
  if (kind === 'meta') return '<div class="meta">' + clean.map(kvRow).join('') + '</div>';
  return '<div class="note">' + clean.map((l) => '<p>' + inline(l) + '</p>').join('') + '</div>';
}

function renderTable(rows) {
  const head = cellsOf(rows[0]);
  const body = rows.slice(2).map(cellsOf);
  let html = '<table class="data"><thead><tr>';
  for (const h of head) html += '<th>' + inline(h) + '</th>';
  html += '</tr></thead><tbody>';
  for (const r of body) {
    html += '<tr>';
    for (let c = 0; c < head.length; c++) html += '<td>' + inline(r[c] || '') + '</td>';
    html += '</tr>';
  }
  return html + '</tbody></table>';
}

function renderMarkdown(src) {
  const { meta, lines } = splitFront(src);
  const out = [];
  const toc = [];
  let i = 0, fileIdx = 0, open = false;

  const closeFile = () => { if (open) { out.push('</section>'); open = false; } };

  while (i < lines.length) {
    const t = lines[i].trim();
    if (!t) { i++; continue; }

    if (t.slice(0, 3) === ':::') {
      const kind = t.slice(3).trim();
      const buf = [];
      i++;
      while (i < lines.length && lines[i].trim() !== ':::') { buf.push(lines[i]); i++; }
      i++;
      out.push(renderFence(kind, buf));
      continue;
    }

    if (t.charAt(0) === '#') {
      if (t.slice(0, 4) === '####') { out.push('<h4>' + inline(t.slice(4).trim()) + '</h4>'); i++; continue; }
      if (t.slice(0, 3) === '###') { out.push('<h3>' + inline(t.slice(3).trim()) + '</h3>'); i++; continue; }
      if (t.slice(0, 2) === '##') { out.push('<h2>' + inline(t.slice(2).trim()) + '</h2>'); i++; continue; }
      if (t.charAt(1) === ' ') {
        closeFile();
        let title = t.slice(2).trim();
        let id = '';
        const ob = title.lastIndexOf('{');
        if (ob > 0 && title.charAt(title.length - 1) === '}') { id = title.slice(ob + 1, -1).trim(); title = title.slice(0, ob).trim(); }
        toc.push({ id, title });
        out.push('<section class="file" id="file-' + fileIdx + '">');
        out.push('<div class="file-head">' + (id ? '<span class="file-id">' + inline(id) + '</span>' : '') + '<h1>' + inline(title) + '</h1></div>');
        fileIdx++;
        open = true;
        i++;
        continue;
      }
    }

    if (t.charAt(0) === '|') {
      const rows = [];
      while (i < lines.length && lines[i].trim().charAt(0) === '|') { rows.push(lines[i].trim()); i++; }
      if (rows.length >= 2 && isSepRow(rows[1])) out.push(renderTable(rows));
      else out.push('<p>' + inline(rows.join(' ')) + '</p>');
      continue;
    }

    const first = orderedItem(t);
    if (first || isBullet(t)) {
      const ordered = !!first;
      const items = [];
      while (i < lines.length) {
        const rawLine = lines[i];
        const tt = rawLine.trim();
        if (!tt) break;
        if (rawLine.charAt(0) === ' ' && isBullet(tt) && items.length) { items[items.length - 1].subs.push(tt.slice(1).trim()); i++; continue; }
        const o = orderedItem(tt);
        if (ordered && o) { items.push({ num: o.num, text: o.text, subs: [] }); i++; continue; }
        if (!ordered && isBullet(tt)) { items.push({ num: '', text: tt.slice(1).trim(), subs: [] }); i++; continue; }
        break;
      }
      const lis = items.map((it) => {
        const sub = it.subs.length ? '<ul>' + it.subs.map((s) => '<li>' + inline(s) + '</li>').join('') + '</ul>' : '';
        return '<li' + (it.num ? ' value="' + it.num + '"' : '') + '>' + inline(it.text) + sub + '</li>';
      }).join('');
      out.push(ordered ? '<ol>' + lis + '</ol>' : '<ul>' + lis + '</ul>');
      continue;
    }

    const buf = [];
    while (i < lines.length && !isBlockStart(lines[i].trim())) { buf.push(lines[i].trim()); i++; }
    if (buf.length) out.push('<p>' + inline(buf.join('')) + '</p>');
  }
  closeFile();
  return { meta, toc, body: out.join(NL) };
}

/* ================= 3. HTML 模板 ================= */
const CSS = [
  '@page { size: A4; }',
  'html { -webkit-print-color-adjust: exact; print-color-adjust: exact; }',
  'body { margin: 0; color: #1B1B1B; font-family: "Noto Serif SC", "Source Han Serif SC", "SimSun", serif; font-size: 10.5pt; line-height: 1.75; }',
  'p { margin: 0 0 5pt; text-align: justify; }',
  '.cover { height: 955px; position: relative; }',
  '.cover-top { display: flex; justify-content: space-between; align-items: flex-end; border-bottom: 2px solid #8C2F39; padding-bottom: 7pt; }',
  '.cover-org { font-family: "Noto Sans SC", "Microsoft YaHei", sans-serif; font-size: 11pt; font-weight: 700; letter-spacing: 2px; color: #8C2F39; }',
  '.cover-secret { font-size: 9.5pt; letter-spacing: 1px; color: #6E6E6E; }',
  '.cover-mid { text-align: center; padding-top: 92px; }',
  '.cover-kicker { font-size: 10pt; letter-spacing: 8px; color: #6E6E6E; }',
  '.cover-title { font-family: "Noto Sans SC", "Microsoft YaHei", sans-serif; font-size: 31pt; font-weight: 700; letter-spacing: 5px; line-height: 1.4; color: #14110F; margin: 16pt 0 0; }',
  '.cover-sub { font-size: 12pt; letter-spacing: 4px; color: #6E6E6E; margin-top: 10pt; }',
  '.cover-rule { width: 60px; height: 3px; background: #8C2F39; margin: 20pt auto; }',
  '.cover-meta { width: 76%; margin: 46px auto 0; border-collapse: collapse; font-size: 10.5pt; }',
  '.cover-meta th { width: 36%; text-align: right; padding: 6pt 14pt 6pt 0; font-weight: 400; color: #6E6E6E; letter-spacing: 2px; }',
  '.cover-meta td { text-align: left; padding: 6pt 0; border-bottom: 1px dotted #D8D0CB; }',
  '.cover-foot { position: absolute; left: 0; right: 0; bottom: 0; text-align: center; font-size: 10pt; letter-spacing: 3px; color: #6E6E6E; }',
  '.toc { break-before: page; }',
  '.toc-h { font-family: "Noto Sans SC", "Microsoft YaHei", sans-serif; font-size: 17pt; font-weight: 700; letter-spacing: 10px; text-align: center; margin: 4pt 0 26pt; padding-bottom: 10pt; border-bottom: 1.5px solid #14110F; }',
  '.toc-list { list-style: none; margin: 0; padding: 0; }',
  '.toc-list li { display: flex; align-items: baseline; padding: 8pt 2pt; border-bottom: 1px solid #EFEAE6; }',
  '.toc-id { font-family: "Noto Sans SC", Consolas, monospace; font-size: 9pt; letter-spacing: 1px; color: #8C2F39; width: 150px; flex: none; }',
  '.toc-name { font-size: 11.5pt; }',
  '.file { break-before: page; }',
  '.file-head { text-align: center; border-bottom: 2px solid #8C2F39; padding-bottom: 10pt; margin-bottom: 18pt; }',
  '.file-id { display: block; font-family: "Noto Sans SC", Consolas, monospace; font-size: 9pt; letter-spacing: 3px; color: #8C2F39; margin-bottom: 7pt; }',
  'h1 { font-family: "Noto Sans SC", "Microsoft YaHei", sans-serif; font-size: 19pt; font-weight: 700; letter-spacing: 3px; color: #14110F; margin: 0; }',
  'h2 { font-family: "Noto Sans SC", "Microsoft YaHei", sans-serif; font-size: 13pt; font-weight: 700; letter-spacing: 3px; text-align: center; margin: 20pt 0 12pt; padding-bottom: 6pt; border-bottom: 1px solid #E3DCD7; break-after: avoid; }',
  'h3 { font-family: "Noto Sans SC", "Microsoft YaHei", sans-serif; font-size: 11pt; font-weight: 700; line-height: 1.5; margin: 13pt 0 6pt; padding-left: 8pt; border-left: 3px solid #8C2F39; break-after: avoid; }',
  'h4 { font-family: "Noto Sans SC", "Microsoft YaHei", sans-serif; font-size: 10.5pt; font-weight: 700; margin: 10pt 0 4pt; color: #14110F; break-after: avoid; }',
  'ol, ul { margin: 0 0 6pt; padding-left: 22pt; }',
  'li { margin: 2pt 0; text-align: justify; }',
  'table.data { width: 100%; border-collapse: collapse; margin: 6pt 0 10pt; font-size: 10pt; }',
  'table.data th { background: #F7F4F1; font-family: "Noto Sans SC", "Microsoft YaHei", sans-serif; font-weight: 700; }',
  'table.data th, table.data td { border: 1px solid #E3DCD7; padding: 4pt 8pt; text-align: left; vertical-align: top; }',
  'table.data th:first-child, table.data td:first-child { width: 1%; white-space: nowrap; }',
  'table.data tr { break-inside: avoid; }',
  '.sign { margin-top: 24pt; text-align: right; }',
  '.sign p { margin: 5pt 0; }',
  '.meta { margin: 0 0 10pt; }',
  '.kv { display: flex; margin: 2pt 0; }',
  '.kv .k { color: #6E6E6E; width: 6em; flex: none; }',
  '.note { margin: 6pt 0 10pt; padding: 8pt 12pt; background: #F7F4F1; border-left: 3px solid #D8D0CB; }',
].join(NL);

function buildHtml(doc, title) {
  const m = doc.meta;
  const cover = [
    '<section class="cover">',
    '<div class="cover-top"><div class="cover-org">' + esc(m.org || 'TCP · 2b2t.xin 玩家自治组织') + '</div>',
    '<div class="cover-secret">' + esc(m.secret || '') + '</div></div>',
    '<div class="cover-mid">',
    '<div class="cover-kicker">' + esc(m.kicker || 'ORGANIZATION CHARTER') + '</div>',
    '<h1 class="cover-title">' + esc(m.title || title) + '</h1>',
    '<div class="cover-sub">' + esc(m.subtitle || '') + '</div>',
    '<div class="cover-rule"></div>',
    '</div>',
    '<table class="cover-meta"><tbody>',
    '<tr><th>文件编号</th><td>' + esc(m.docId || '') + '</td></tr>',
    '<tr><th>密级</th><td>' + esc(m.secret || '') + '</td></tr>',
    '<tr><th>起草单位</th><td>' + esc(m.author || '') + '</td></tr>',
    '<tr><th>发布日期</th><td>' + esc(m.date || '') + '</td></tr>',
    '<tr><th>文件状态</th><td>' + esc(m.status || '') + '</td></tr>',
    '</tbody></table>',
    '<div class="cover-foot">' + esc(m.footnote || '') + '</div>',
    '</section>',
  ].join(NL);

  const toc = [
    '<section class="toc">',
    '<div class="toc-h">文件目录</div>',
    '<ul class="toc-list">',
    doc.toc.map((t) => '<li><span class="toc-id">' + esc(t.id) + '</span><span class="toc-name">' + esc(t.title) + '</span></li>').join(NL),
    '</ul>',
    '</section>',
  ].join(NL);

  return [
    '<!DOCTYPE html>',
    '<html lang="zh-CN"><head><meta charset="utf-8">',
    '<title>' + esc(title) + '</title>',
    '<style>' + CSS + '</style>',
    '</head><body>',
    cover,
    toc,
    '<main>',
    doc.body,
    '</main>',
    '</body></html>',
  ].join(NL);
}

/* ================= 4. CDP 打印 ================= */
class Cdp {
  constructor(ws) {
    this.ws = ws; this.seq = 0; this.pending = new Map();
    ws.addEventListener('message', (ev) => {
      let msg;
      try { msg = JSON.parse(ev.data); } catch (e) { return; }
      if (msg.id && this.pending.has(msg.id)) {
        const p = this.pending.get(msg.id);
        this.pending.delete(msg.id);
        if (msg.error) p.reject(new Error(msg.error.message)); else p.resolve(msg.result);
      }
    });
  }
  send(method, params, sessionId) {
    const id = ++this.seq;
    return new Promise((resolve, reject) => {
      this.pending.set(id, { resolve, reject });
      const payload = { id, method, params: params || {} };
      if (sessionId) payload.sessionId = sessionId;
      this.ws.send(JSON.stringify(payload));
    });
  }
}

async function launchBrowser(exe) {
  const userDir = mkdtempSync(join(tmpdir(), 'tcp-pdf-'));
  const args = ['--headless=new', '--disable-gpu', '--no-first-run', '--no-default-browser-check',
    '--disable-extensions', '--disable-sync', '--disable-background-networking', '--disable-component-update',
    '--remote-debugging-port=0', '--user-data-dir=' + userDir, 'about:blank'];
  const proc = spawn(exe, args, { stdio: 'ignore', windowsHide: true });
  const portFile = join(userDir, 'DevToolsActivePort');
  const deadline = Date.now() + 30000;
  let port = 0;
  while (Date.now() < deadline) {
    if (existsSync(portFile)) {
      const txt = readFileSync(portFile, 'utf8').split(NL)[0].trim();
      if (txt) { port = Number(txt); break; }
    }
    await sleep(200);
  }
  if (!port) { try { proc.kill(); } catch (e) {} throw new Error('浏览器启动超时（30s）'); }
  return { proc, userDir, port };
}

function fileUrl(p) {
  const BACKSLASH = String.fromCharCode(92);
  return 'file:///' + p.split(BACKSLASH).join('/').split(' ').join('%20');
}

function headerTemplate() {
  return '<div style="width:100%;padding:0 20mm;box-sizing:border-box;font-family:Microsoft YaHei,sans-serif;font-size:8px;color:#8A8A8A;">' +
    '<table style="width:100%;border-collapse:collapse;"><tr>' +
    '<td style="text-align:left;">TCP组织 · 正式规章制度</td>' +
    '<td style="text-align:right;">TCP-2026-GOV-001 ~ 010</td>' +
    '</tr></table></div>';
}

function footerTemplate() {
  return '<div style="width:100%;padding:0 20mm;box-sizing:border-box;font-family:Microsoft YaHei,sans-serif;font-size:8px;color:#8A8A8A;">' +
    '<table style="width:100%;border-collapse:collapse;"><tr>' +
    '<td style="text-align:left;width:33%;">内部 · 全体成员阅</td>' +
    '<td style="text-align:center;width:34%;">TCP组织管理部 · 制度组</td>' +
    '<td style="text-align:right;width:33%;">第 <span class="pageNumber"></span> 页 / 共 <span class="totalPages"></span> 页</td>' +
    '</tr></table></div>';
}

async function main() {
  const started = Date.now();
  const src = readFileSync(inPath, 'utf8');
  const doc = renderMarkdown(src);
  const title = doc.meta.title || 'TCP组织规章制度';
  const html = buildHtml(doc, title);

  const htmlPath = keepHtml ? outPath.replace(/[.]pdf$/, '') + '.html' : join(tmpdir(), 'tcp-gov-' + Date.now() + '.html');
  writeFileSync(htmlPath, html, 'utf8');

  const exe = findBrowser();
  const { proc, userDir, port } = await launchBrowser(exe);
  let cdp = null;
  try {
    const ver = await (await fetch('http://127.0.0.1:' + port + '/json/version')).json();
    const ws = new WebSocket(ver.webSocketDebuggerUrl);
    await new Promise((res, rej) => {
      ws.addEventListener('open', () => res(1));
      ws.addEventListener('error', () => rej(new Error('无法连接浏览器调试端口')));
      setTimeout(() => rej(new Error('连接调试端口超时')), 15000);
    });
    cdp = new Cdp(ws);

    const { targetId } = await cdp.send('Target.createTarget', { url: 'about:blank' });
    const { sessionId } = await cdp.send('Target.attachToTarget', { targetId, flatten: true });
    await cdp.send('Page.enable', {}, sessionId);
    await cdp.send('Page.navigate', { url: fileUrl(htmlPath) }, sessionId);

    const navDeadline = Date.now() + 30000;
    for (;;) {
      const r = await cdp.send('Runtime.evaluate', { expression: 'document.readyState', returnByValue: true }, sessionId);
      if (r.result && r.result.value === 'complete') break;
      if (Date.now() > navDeadline) throw new Error('页面加载超时');
      await sleep(200);
    }
    await cdp.send('Runtime.evaluate', { expression: 'document.fonts.ready.then(function(){return 1;})', awaitPromise: true, returnByValue: true }, sessionId);

    if (previewDir) {
      mkdirSync(previewDir, { recursive: true });
      await cdp.send('Emulation.setDeviceMetricsOverride', { width: 794, height: 1123, deviceScaleFactor: 1, mobile: false }, sessionId);
      await cdp.send('Emulation.setEmulatedMedia', { media: 'print' }, sessionId);
      const shots = [['cover', 0], ['toc', null]];
      const coverShot = await cdp.send('Page.captureScreenshot', { format: 'png', clip: { x: 0, y: 0, width: 794, height: 1123, scale: 1.4 }, captureBeyondViewport: true }, sessionId);
      writeFileSync(join(previewDir, 'cover.png'), Buffer.from(coverShot.data, 'base64'));
      const ty = await cdp.send('Runtime.evaluate', { expression: '(function(){var e=document.querySelector(".toc");return e?e.getBoundingClientRect().top+window.scrollY:0;})()', returnByValue: true }, sessionId);
      const tocShot = await cdp.send('Page.captureScreenshot', { format: 'png', clip: { x: 0, y: ty.result.value, width: 794, height: 1123, scale: 1.4 }, captureBeyondViewport: true }, sessionId);
      writeFileSync(join(previewDir, 'toc.png'), Buffer.from(tocShot.data, 'base64'));
      const by = await cdp.send('Runtime.evaluate', { expression: '(function(){var e=document.getElementById("file-0");return e?e.getBoundingClientRect().top+window.scrollY:0;})()', returnByValue: true }, sessionId);
      const bodyShot = await cdp.send('Page.captureScreenshot', { format: 'png', clip: { x: 0, y: by.result.value, width: 794, height: 1123, scale: 1.4 }, captureBeyondViewport: true }, sessionId);
      writeFileSync(join(previewDir, 'body.png'), Buffer.from(bodyShot.data, 'base64'));
    }

    const pdf = await cdp.send('Page.printToPDF', {
      printBackground: true,
      displayHeaderFooter: true,
      headerTemplate: headerTemplate(),
      footerTemplate: footerTemplate(),
      paperWidth: 8.268, paperHeight: 11.693,
      marginTop: 0.71, marginBottom: 0.71, marginLeft: 0.79, marginRight: 0.79,
      preferCSSPageSize: false,
    }, sessionId);

    const buf = Buffer.from(pdf.data, 'base64');
    writeFileSync(outPath, buf);
    const pages = (buf.toString('latin1').match(/[/]Type[s]?[ ]*[/]Page[^s]/g) || []).length;

    console.log('输入 : ' + inPath);
    console.log('输出 : ' + outPath);
    console.log('大小 : ' + (buf.length / 1024).toFixed(1) + ' KB');
    console.log('页数 : ' + pages);
    console.log('文件 : ' + doc.toc.length + ' 份 / 章 ' + (doc.body.match(/<h2>/g) || []).length + ' 章 / 条 ' + (doc.body.match(/<h3>/g) || []).length + ' 条');
    console.log('耗时 : ' + ((Date.now() - started) / 1000).toFixed(1) + 's');
    if (keepHtml) console.log('HTML : ' + htmlPath);
    if (previewDir) console.log('预览 : ' + previewDir);
    try { await cdp.send('Browser.close'); } catch (e) {}
  } finally {
    await sleep(600);
    try { proc.kill(); } catch (e) {}
    try { rmSync(userDir, { recursive: true, force: true }); } catch (e) {}
  }
}

main().catch((err) => { console.error('构建失败：' + (err && err.message ? err.message : err)); process.exit(1); });
