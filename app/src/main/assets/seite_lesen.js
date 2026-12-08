// Teilen → Homes (owner 2026-12-08): the page the phone loaded, read in its own WebView
// (seite/SeitenLeser.kt). A small readability pass, nothing loaded from elsewhere: the
// title, the main text, the key-value rows (tables, definition lists, label-value pairs,
// the page's JSON-LD of a product, car or offer) and up to six main pictures. The
// answer is one object; the app treats everything in it as foreign text.
(function () {
  var MAX_TEXT = 20000, MAX_PAARE = 80, MAX_BILDER = 6;
  var WEG = 'script,style,noscript,svg,iframe,nav,header,footer,aside,form,button,dialog,template,' +
    '[role=navigation],[role=banner],[role=contentinfo],[role=dialog],[aria-hidden=true],[hidden]';
  var BLOCK = /^(DIV|P|UL|OL|LI|H[1-6]|TABLE|SECTION|ARTICLE|BLOCKQUOTE|PRE|DL|DT|DD|MAIN|FIGURE|FIGCAPTION)$/;

  function sauber(s) { return String(s == null ? '' : s).replace(/\s+/g, ' ').trim(); }
  function zeilen(s) {
    return String(s || '').split('\n').map(sauber).filter(function (z) { return z; }).join('\n');
  }
  function meta(n) {
    var e = document.querySelector('meta[property="' + n + '"],meta[name="' + n + '"]');
    return e ? sauber(e.getAttribute('content')) : '';
  }
  function abs(u) { try { return new URL(u, location.href).href; } catch (e) { return ''; } }

  // JSON-LD: the page's own structured data
  var ld = [];
  document.querySelectorAll('script[type="application/ld+json"]').forEach(function (s) {
    try {
      var j = JSON.parse(s.textContent);
      (Array.isArray(j) ? j : (j['@graph'] || [j])).forEach(function (o) { if (o && typeof o === 'object') ld.push(o); });
    } catch (e) { /* a broken block is none */ }
  });

  // key-value rows
  var paare = [], gesehen = {};
  function paar(k, v) {
    k = sauber(k).replace(/:$/, ''); v = sauber(v);
    var schluessel = k.toLowerCase();
    if (!k || !v || k === v || k.length > 60 || v.length > 200 || gesehen[schluessel] || paare.length >= MAX_PAARE) return;
    gesehen[schluessel] = 1;
    paare.push([k, v]);
  }
  function wert(v) {
    if (typeof v === 'string' || typeof v === 'number' || typeof v === 'boolean') return String(v);
    if (v && typeof v === 'object' && !Array.isArray(v)) {
      if (v.value != null && typeof v.value !== 'object') return v.value + (v.unitText || v.unitCode ? ' ' + (v.unitText || v.unitCode) : '');
      if (typeof v.name === 'string') return v.name;
    }
    return null;
  }
  function flach(o, vor, tiefe) {
    if (!o || typeof o !== 'object' || tiefe > 2) return;
    Object.keys(o).forEach(function (k) {
      if (k.charAt(0) === '@' || /image|url|logo|description|review|potentialAction|sameAs|identifier/i.test(k)) return;
      var v = o[k], w = wert(v);
      if (w != null) paar(vor + k, w);
      else if (v && typeof v === 'object' && !Array.isArray(v)) flach(v, vor + k + ' ', tiefe + 1);
    });
  }
  ld.forEach(function (o) {
    if (/Product|Car|Vehicle|Offer|Accommodation|House|Apartment|Residence|RealEstate|Place/i.test(String(o['@type']))) flach(o, '', 0);
  });
  document.querySelectorAll('tr').forEach(function (tr) {
    var c = tr.querySelectorAll('th,td');
    if (c.length === 2) paar(c[0].innerText, c[1].innerText);
  });
  document.querySelectorAll('dt').forEach(function (dt) {
    var dd = dt.nextElementSibling;
    if (dd && dd.tagName === 'DD') paar(dt.innerText, dd.innerText);
  });
  // label-value rows: at least three siblings of exactly two short parts each
  function zweiteilig(e) {
    if (e.children.length !== 2 || /^(H[1-6]|UL|OL|TABLE|IMG|PICTURE)$/.test(e.children[0].tagName)) return null;
    var k = sauber(e.children[0].innerText), v = sauber(e.children[1].innerText);
    return k && v && k.length <= 40 && v.length <= 80 && /[A-Za-zÄÖÜäöüß]/.test(k) ? [k, v] : null;
  }
  document.querySelectorAll('ul,ol,div,section').forEach(function (liste) {
    if (liste.closest(WEG)) return;
    var reihen = [];
    for (var c = liste.firstElementChild; c; c = c.nextElementSibling) {
      var p = zweiteilig(c);
      if (p) reihen.push(p);
    }
    if (reihen.length >= 3 && reihen.length * 2 >= liste.children.length) reihen.forEach(function (p) { paar(p[0], p[1]); });
  });

  // the main text: the element whose paragraphs carry the most text (a parent counts fully, its parents half and a quarter)
  var punkte = new Map();
  document.querySelectorAll('p,pre,blockquote,li,dd').forEach(function (p) {
    if (p.closest(WEG)) return;
    var n = sauber(p.innerText).length;
    if (n < 25) return;
    var e = p.parentElement, gewicht = 1;
    for (var i = 0; e && i < 3; i++, e = e.parentElement, gewicht /= 2) punkte.set(e, (punkte.get(e) || 0) + n * gewicht);
  });
  var haupt = null, hoechst = 0;
  punkte.forEach(function (n, e) { if (n > hoechst) { haupt = e; hoechst = n; } });
  var rahmen = document.querySelector('article,main,[role=main]');
  if (!haupt || (rahmen && sauber(rahmen.innerText).length > 3 * hoechst)) haupt = rahmen || document.body;

  var text = [], laenge = 0;
  function dazu(s) {
    if (!s || laenge >= MAX_TEXT || text[text.length - 1] === s) return;
    text.push(s);
    laenge += s.length;
  }
  function gehe(e) {
    if (laenge >= MAX_TEXT || e.nodeType !== 1 || e.matches(WEG)) return;
    var t = e.tagName;
    if (/^H[1-6]$/.test(t)) return dazu('#'.repeat(Math.min(+t.charAt(1) + 1, 4)) + ' ' + sauber(e.innerText));
    if (t === 'LI') return dazu('- ' + sauber(e.innerText));
    if (t === 'TABLE' || t === 'DL' || t === 'IMG' || t === 'PICTURE') return;
    var p = zweiteilig(e);
    if (p) return dazu(p[0] + ': ' + p[1]);
    var block = false;
    for (var c = e.firstElementChild; c; c = c.nextElementSibling) if (BLOCK.test(c.tagName)) { block = true; break; }
    if (!block || t === 'P' || t === 'PRE' || t === 'BLOCKQUOTE') return dazu(zeilen(e.innerText));
    for (var k = e.firstElementChild; k; k = k.nextElementSibling) gehe(k);
  }
  gehe(haupt);

  // pictures: the page's own picture, the JSON-LD's, then the biggest loaded ones outside the page's frame
  var bilder = [], bekannt = {};
  function bild(u) {
    u = typeof u === 'string' ? abs(u) : '';
    if (!/^https?:/.test(u) || bekannt[u] || bilder.length >= MAX_BILDER) return;
    bekannt[u] = 1;
    bilder.push(u);
  }
  bild(meta('og:image'));
  ld.forEach(function (o) {
    [].concat(o.image || []).forEach(function (x) { bild(typeof x === 'string' ? x : x && (x.contentUrl || x.url)); });
  });
  Array.prototype.slice.call(document.images)
    .filter(function (i) { return i.naturalWidth >= 300 && i.naturalHeight >= 200 && !i.closest('header,footer,nav,aside'); })
    .sort(function (a, b) { return b.naturalWidth * b.naturalHeight - a.naturalWidth * a.naturalHeight; })
    .forEach(function (i) { bild(i.currentSrc || i.src); });

  var h1 = document.querySelector('h1');
  // a list's items one under the other
  var absaetze = [];
  text.forEach(function (s) {
    var vorher = absaetze.length - 1;
    if (s.charAt(0) === '-' && vorher >= 0 && absaetze[vorher].charAt(0) === '-') absaetze[vorher] += '\n' + s;
    else absaetze.push(s);
  });
  return {
    titel: meta('og:title') || sauber(document.title) || (h1 ? sauber(h1.innerText) : ''),
    name: meta('og:site_name'),
    text: absaetze.join('\n\n').slice(0, MAX_TEXT),
    paare: paare,
    bilder: bilder
  };
})();
