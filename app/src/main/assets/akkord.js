'use strict';
// Akkordos csere – a saját (teljes) szöveg marad az alap, az oldalról csak az akkordok jönnek.
(function (root) {

const CYR = {а:'a',б:'b',в:'v',г:'g',д:'d',ђ:'dj',е:'e',ж:'z',з:'z',и:'i',ј:'j',к:'k',л:'l',љ:'lj',м:'m',н:'n',њ:'nj',о:'o',п:'p',р:'r',с:'s',т:'t',ћ:'c',у:'u',ф:'f',х:'h',ц:'c',ч:'c',џ:'dz',ш:'s'};
function norm(s){
  return (s || '').toLowerCase().replace(/[а-яђјљњћџ]/g, c => CYR[c] || c)
    .replace(/đ/g, 'dj').normalize('NFD').replace(/[\u0300-\u036f]/g, '')
    .replace(/[^a-z0-9]+/g, ' ').trim();
}
function sim(a, b){
  a = a.replace(/ /g, ''); b = b.replace(/ /g, '');
  if (!a || !b) return 0;
  if (a === b) return 1;
  if (a.length < 3 || b.length < 3) return 0;
  const m = new Map();
  for (let i = 0; i < a.length - 1; i++){ const g = a.substr(i, 2); m.set(g, (m.get(g) || 0) + 1); }
  let hit = 0;
  for (let i = 0; i < b.length - 1; i++){ const g = b.substr(i, 2); if (m.get(g) > 0){ hit++; m.set(g, m.get(g) - 1); } }
  return 2 * hit / (a.length + b.length - 2);
}

const CHORD = /^[A-H](#|b|is|es)?(maj|min|mi|m|dim|aug|sus|add|°|ø)?\d{0,2}[+\-]?((sus|add|maj|no|b|#)\d{1,2})*(\/([A-H](#|b|is|es)?|\d{1,2}))?$/;
const FILLER = /^(\||\|\||-+|–|\/|\/\/|x\s?\d|\d\s?x|\(|\)|\.+|N\.?C\.?|:|%)$/i;
const LABEL = /^\s*(intro|uvod|ref(ren|rain)?|strofa|solo|prelaz|bridge|outro|kraj|interludij?|instrumental|verse|chorus|r)\s*\d*\s*[:.]\s*/i;

// Egy sor akkordjai [{pos, ch}], vagy null, ha ez nem akkordsor
function chordsOf(line){
  const lab = line.match(LABEL);
  const start = lab ? lab[0].length : 0;
  const re = /\S+/g; re.lastIndex = start;
  const out = []; let m;
  while ((m = re.exec(line))){
    let t = m[0], p = m.index;
    if (FILLER.test(t)) continue;
    const lead = t.match(/^[(|\[]+/); if (lead){ p += lead[0].length; t = t.slice(lead[0].length); }
    t = t.replace(/[)|,;.\]]+$/, '');
    if (!t) continue;
    const parts = t.split('-').filter(Boolean);
    if (!parts.length || !parts.every(x => CHORD.test(x))) return null;
    out.push({ pos: p, ch: t });
  }
  return out.length ? out : null;
}

// Az oldalról jövő akkordos lap: [{text, n, chords}]
function parseSheet(raw){
  const lines = raw.replace(/\r/g, '').replace(/\u00a0/g, ' ').replace(/\t/g, '    ').split('\n');
  const out = [];
  for (let i = 0; i < lines.length; i++){
    let line = lines[i];
    if (/\[[A-H][^\]\s]{0,8}\]/.test(line)){          // [Am]szöveg alak
      const chords = []; let text = '', last = 0;
      line.replace(/\[([^\]]*)\]/g, (all, ch, at) => {
        text += line.slice(last, at); last = at + all.length;
        if (CHORD.test(ch)) chords.push({ pos: text.length, ch }); else text += all;
      });
      text += line.slice(last);
      out.push({ text: text.trim(), n: norm(text), chords });
      continue;
    }
    const c = chordsOf(line);
    if (!c){
      if (line.trim()) out.push({ text: line.trim(), n: norm(line), chords: [] });
      continue;
    }
    let j = i + 1;
    if (j < lines.length && !lines[j].trim()) j++;
    const next = lines[j];
    if (next !== undefined && next.trim() && !chordsOf(next) && !LABEL.test(next) && !/\[[A-H]/.test(next)){
      const indent = next.length - next.trimStart().length;
      out.push({ text: next.trim(), n: norm(next), chords: c.map(x => ({ pos: Math.max(0, x.pos - indent), ch: x.ch })) });
      i = j;
    } else out.push({ text: '', n: '', chords: c });   // önálló akkordsor (intro, szóló)
  }
  return out;
}

function mapChords(chords, fromLen, text){
  const same = Math.abs(fromLen - text.length) <= 3;
  return chords.map(c => {
    let p = c.pos;
    if (!same && fromLen > 0){
      p = Math.round(c.pos * text.length / fromLen);
      // szó elejére igazítás, ha közel van
      for (let d = 0; d <= 3; d++){
        if (p - d >= 0 && (p - d === 0 || text[p - d - 1] === ' ')){ p -= d; break; }
        if (p + d < text.length && text[p + d - 1] === ' '){ p += d; break; }
      }
    }
    return { pos: p, ch: c.ch };
  });
}
function chordLine(chords){
  let s = '';
  for (const c of chords){
    if (s.length < c.pos) s += ' '.repeat(c.pos - s.length);
    else if (s.length) s += ' ';
    s += c.ch;
  }
  return s;
}

function merge(userText, sheetRaw){
  const sheet = parseSheet(sheetRaw);
  const lyr = sheet.filter(x => x.n);
  // jelöltek: egy sor, vagy két egymást követő sor összevonva
  const cand = lyr.map((x, i) => ({ i, n: x.n, len: x.text.length, chords: x.chords }));
  for (let i = 0; i + 1 < lyr.length; i++){
    const a = lyr[i], b = lyr[i + 1], off = a.text.length + 1;
    cand.push({ i, n: a.n + ' ' + b.n, len: off + b.text.length,
      chords: a.chords.concat(b.chords.map(c => ({ pos: c.pos + off, ch: c.ch }))) });
  }
  const stanzas = [[]];
  for (const l of userText.replace(/\r/g, '').split('\n')){
    const t = l.trim();
    if (!t){ if (stanzas[stanzas.length - 1].length) stanzas.push([]); continue; }
    stanzas[stanzas.length - 1].push({ text: t, n: norm(t), chords: null, how: '' });
  }
  if (!stanzas[stanzas.length - 1].length) stanzas.pop();
  const all = [].concat(...stanzas);

  let last = 0, matched = 0;
  for (const u of all){
    let best = null, score = 0;
    for (const c of cand){
      if (!c.chords.length) continue;
      const s = sim(u.n, c.n);
      if (s < 0.75) continue;
      const v = s - Math.min(Math.abs(c.i - last), 50) * 0.001;
      if (v > score){ score = v; best = c; }
    }
    if (best){ u.chords = mapChords(best.chords, best.len, u.text); u.how = 'egyezés'; last = best.i + 1; matched++; }
  }

  // hiányzó sorok: azonos sorszámú, hasonló sorhosszú versszak akkordjai
  const templates = stanzas.filter(s => s.filter(l => l.how === 'egyezés').length >= Math.ceil(s.length * 0.75));
  let copied = 0;
  for (const st of stanzas){
    if (st.every(l => l.chords)) continue;
    let tpl = null, bestD = 0.35;
    for (const t of templates){
      if (t === st || t.length !== st.length) continue;
      const d = st.reduce((n, l, k) => n + Math.abs(l.text.length - t[k].text.length) / Math.max(l.text.length, t[k].text.length), 0) / st.length;
      if (d < bestD){ bestD = d; tpl = t; }
    }
    if (!tpl) continue;
    st.forEach((l, k) => {
      if (!l.chords && tpl[k].how === 'egyezés'){ l.chords = mapChords(tpl[k].chords, tpl[k].text.length, l.text); l.how = 'másolt'; copied++; }
    });
  }

  const intro = [];
  for (const x of sheet){ if (x.n) break; if (x.chords.length) intro.push(x.chords.map(c => c.ch).join('  ')); }
  const out = [];
  if (intro.length) out.push('Intro: ' + intro.join('  '), '');
  for (const st of stanzas){
    for (const l of st){
      if (l.chords && l.chords.length) out.push(chordLine(l.chords));
      out.push(l.text);
    }
    out.push('');
  }
  const total = all.length, covered = matched + copied;
  return { text: out.join('\n').trim() + '\n', total, matched, copied,
    missing: total - covered,
    coverage: total ? covered / total : 0,
    // legalább két, és a sorok negyede egyezzen – különben valószínűleg másik dal
    ok: matched >= Math.min(2, total) && matched >= total * 0.2 };
}

const api = { norm, sim, chordsOf, parseSheet, merge };
if (typeof module !== 'undefined') module.exports = api; else root.Akkord = api;
})(typeof window !== 'undefined' ? window : globalThis);
