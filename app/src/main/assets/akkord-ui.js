'use strict';
// Akkordos csere: mappa kiválasztása, keresés a két oldalon, mentés új mappába.
(function(){
const PM = 'https://pesmarica.rs', TH = 'https://tacnaharmonija.rs';
const OUT = 'Akkordos';
const N = Akkord.norm;
const cache = new Map();
let files = [], folderName = '', stop = false, lastReq = 0, netErrors = 0;

async function page(url){
  const wait = lastReq + Math.max(1.5, +S.delay || 3) * 1000 - Date.now();
  if (wait > 0) await sleep(wait);
  lastReq = Date.now();
  for (let n = 0; ; n++){
    try { const r = await fetchPage(url); netErrors = 0; return parseDoc(r.html, r.url); }
    catch(e){
      if (/^HTTP 404/.test(e.message)) return null;
      if (n >= 2 || stop){ netErrors++; throw e; }
      await sleep(/429|503/.test(e.message) ? 60000 : 8000);
    }
  }
}
async function cached(url, pick){
  if (!cache.has(url)){
    const d = await page(url);
    cache.set(url, d ? pick(d) : []);
  }
  return cache.get(url);
}
function links(doc, re){
  const out = [], seen = new Set();
  for (const a of doc.querySelectorAll('a[href]')){
    const u = absUrl(a.getAttribute('href'), doc.__base);
    if (!u || seen.has(u)) continue;
    let p; try { p = decodeURIComponent(new URL(u).pathname); } catch(e){ continue; }
    const m = p.match(re); if (!m) continue;
    seen.add(u); out.push({ url: u, text: clean(a.textContent), m });
  }
  return out;
}

// ---- pesmarica.rs
async function pmArtist(artist){
  const n = N(artist); if (!n) return null;
  const first = artist.trim().toUpperCase();
  const letter = /^(DŽ|LJ|NJ)/.test(first) ? first[0] + first[1].toLowerCase() : first[0];
  let loose = null;
  for (const g of [1, 0, 2]){
    const list = await cached(PM + '/Akordi/' + encodeURIComponent(letter) + '/' + g,
      d => links(d, /^\/akordi\/gitara\/\d+\/([^\/]+)\/?$/i).map(l => ({ url: l.url, n: N(l.text || l.m[1]) })));
    const hit = list.find(a => a.n === n);
    if (hit) return hit.url;
    loose = loose || list.find(a => Akkord.sim(a.n, n) > 0.88);
  }
  return loose ? loose.url : null;
}
async function pmSongs(artist){
  const url = await pmArtist(artist);
  if (!url) return [];
  return cached(url, d => links(d, /^\/akordi\/\d+\/([^\/]+?)--([^\/]+)\/?$/i).map(l => ({ url: l.url, title: l.m[2].replace(/-/g, ' ') })));
}
// ---- tacnaharmonija.rs
async function thSongs(artist){
  const slug = N(artist).replace(/ /g, '_'); if (!slug) return [];
  const re = new RegExp('^/' + slug + '/([^/]+)/?$', 'i');
  return cached(TH + '/' + slug + '/', d => links(d, re).map(l => ({ url: l.url, title: l.m[1].replace(/_/g, ' ') })));
}

function titleKey(t){ return N(t.replace(/\([^)]*\)/g, ' ')).replace(/( v?\d)+$/, '').trim(); }
function findTitle(list, title){
  const t = titleKey(title);
  return list.map(s => ({ s, v: Akkord.sim(titleKey(s.title), t) }))
    .filter(x => x.v >= 0.86).sort((a, b) => b.v - a.v).slice(0, 3).map(x => x.s);
}
function artistsOf(artist, title){
  const out = [artist];
  const p = title.match(/\(([^)]*)\)/);
  if (p && /\bft\b|feat/i.test(p[1])) out.push(...p[1].split(/\bft\.?|\bfeat\.?|,| i /i));
  return [...new Set(out.map(clean).filter(x => x.length > 1))];
}

// Az akkordlap szövege a szóközök megtartásával
function rawText(el){
  const hasBr = !!el.querySelector('br');
  let out = '';
  (function walk(n, pre){
    for (const c of n.childNodes){
      if (c.nodeType === 3) out += (pre || !hasBr) ? c.textContent : c.textContent.replace(/\r?\n/g, '');
      else if (c.nodeType === 1){
        if (c.nodeName === 'BR'){ out += '\n'; continue; }
        if (/^(SCRIPT|STYLE|BUTTON|SELECT|FORM|IFRAME|SVG)$/i.test(c.nodeName)) continue;
        const blk = /^(P|DIV|LI|PRE|TR|H\d)$/.test(c.nodeName);
        if (blk && out && !out.endsWith('\n')) out += '\n';
        walk(c, pre || c.nodeName === 'PRE');
        if (blk && !out.endsWith('\n')) out += '\n';
      }
    }
  })(el, el.nodeName === 'PRE');
  return out.replace(/\u00a0/g, ' ');
}
function sheetOf(doc){
  let best = null;
  for (const el of doc.querySelectorAll('pre,div,article,section,td,p,code,main')){
    const t = rawText(el);
    if (t.length > 20000) continue;
    const n = t.split('\n').filter(l => Akkord.chordsOf(l) || /\[[A-H][^\]\s]{0,8}\]/.test(l)).length;
    if (n >= 2 && (!best || n > best.n || (n === best.n && t.length < best.t.length))) best = { n, t };
  }
  return best ? best.t : '';
}

async function findChords(name, text){
  const i = name.indexOf(' - ');
  if (i < 0) return null;
  const artist = name.slice(0, i), title = name.slice(i + 3);
  let best = null;
  for (const [site, get] of [['pesmarica', pmSongs], ['tacnaharmonija', thSongs]]){
    for (const a of artistsOf(artist, title)){
      if (stop) return best;
      try {
        for (const hit of findTitle(await get(a), title)){
          const d = await page(hit.url); if (!d) continue;
          const sheet = sheetOf(d); if (!sheet) continue;
          const r = Akkord.merge(text, sheet);
          if (r.ok && (!best || r.coverage > best.coverage)) best = Object.assign(r, { site, url: hit.url });
          if (best && best.coverage > 0.9) return best;
        }
      } catch(e){
        if (netErrors >= 6) throw new Error('Sok hálózati hiba, próbáld később');
      }
    }
  }
  return best;
}

// ---- felület
window.onFolder = (name, json) => {
  folderName = name; files = JSON.parse(json);
  $('akInfo').textContent = name + ': ' + files.length + ' TXT fájl';
  $('akStart').disabled = !files.length;
};
$('akPick').onclick = () => A.pickFolder && A.pickFolder();
$('akStop').onclick = () => { stop = true; $('akProg').textContent += '  (leállítás…)'; };
$('akStart').onclick = async () => {
  if (running || !files.length) return;
  running = true; stop = false; netErrors = 0;
  const limit = Math.max(0, parseInt($('akLimit').value, 10) || 0);
  $('akStart').disabled = true; $('akPick').disabled = true; show('akStop', true); $('akLog').textContent = '';
  if (A.bgStart) A.bgStart();
  const report = [];
  let full = 0, check = 0, none = 0, skip = 0, done = 0, err = '';
  const log = m => { $('akLog').textContent = (m + '\n' + $('akLog').textContent).slice(0, 6000); };
  const base = OUT + '/' + safeName(folderName);
  for (let k = 0; k < files.length && !stop; k++){
    const f = files[k];
    const dir = f.dir ? base + '/' + f.dir : base;
    const name = f.name.replace(/\.txt$/i, '');
    if (A.existsRel(dir, f.name)){ skip++; continue; }
    if (limit && done >= limit) break;
    done++;
    $('akProg').textContent = (k + 1) + ' / ' + files.length + ' – ' + name;
    if (A.bgProgress) A.bgProgress($('akProg').textContent, k, files.length);
    try {
      const text = A.readDoc(f.id);
      if (!text.trim()) throw new Error('üres vagy nem olvasható fájl');
      const r = await findChords(name, text);
      if (stop && !r){ done--; break; }
      if (r){
        const res = JSON.parse(A.saveRel(dir, f.name, r.text));
        if (!res.ok) throw new Error(res.err);
        const good = r.missing === 0 && r.copied <= r.total / 2;
        good ? full++ : check++;
        const line = (good ? 'KÉSZ' : 'ELLENŐRIZD') + ' | ' + (f.dir ? f.dir + '/' : '') + name + ' | egyező sor ' + r.matched + ', másolt ' + r.copied + ', akkord nélkül ' + r.missing + ' | ' + r.url;
        report.push(line); log((good ? '✓ ' : '? ') + name);
      } else {
        // eredeti szöveg változatlanul; a fájl megléte jelzi, hogy ezt már megnéztük
        const res = JSON.parse(A.saveRel(dir, f.name, text));
        if (!res.ok) throw new Error(res.err);
        none++; report.push('NINCS AKKORD | ' + (f.dir ? f.dir + '/' : '') + name); log('– ' + name);
      }
    } catch(e){
      report.push('HIBA | ' + name + ' | ' + e.message); log('✗ ' + name + ' – ' + e.message);
      if (netErrors >= 6){ err = e.message; break; }
    }
    if (report.length % 10 === 0) writeReport();
  }
  function writeReport(){
    if (report.length) A.saveRel(base, '_jelentes_' + stamp + '.txt', report.join('\n') + '\n');
  }
  writeReport();
  const sum = (err ? err + '. ' : stop ? 'Leállítva. ' : 'Kész. ') + full + ' teljes, ' + check + ' ellenőrizendő, ' + none + ' akkord nélkül' + (skip ? ', ' + skip + ' már megvolt' : '');
  $('akProg').textContent = sum + '\nHely: Documents/' + S.baseFolder + '/' + base;
  running = false; $('akStart').disabled = false; $('akPick').disabled = false; show('akStop', false);
  if (A.bgStop) A.bgStop(sum);
};
let stamp = new Date().toISOString().slice(0, 16).replace(/[-:T]/g, '');
if (QUICK) show('secAk', false);
})();
