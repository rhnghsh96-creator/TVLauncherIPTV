/*
 * Shared pieces of the screens: elements, tiles, rows, and pictures that load only when they come into view
 * (a few at a time, so a page of 300 posters never asks for 300 pictures at once on a TV with little memory).
 */
var UI = (function () {
  function h(tag, cls, text) {
    var e = document.createElement(tag);
    if (cls) e.className = cls;
    if (text != null) e.textContent = text;
    return e;
  }

  function toast(words, ms) {
    var t = document.getElementById('toast');
    t.textContent = words;
    t.classList.add('show');
    clearTimeout(t._t);
    t._t = setTimeout(function () { t.classList.remove('show'); }, ms || 2600);
  }

  // ---- pictures ----
  // Loaded as they come into view, eight at a time. A picture gets nine seconds: some providers list picture
  // servers that never answer, and without a limit a handful of those stopped every other picture. A server that
  // fails to answer three times is left for last. Tiles no longer on the page give up their turn.
  var queue = [], loading = 0, MOST = 8, LIMIT_MS = 9000, silent = {}, dead = {}, errors = {}, base = '';
  var seen = typeof IntersectionObserver !== 'undefined' ? new IntersectionObserver(function (entries) {
    entries.forEach(function (en) {
      if (!en.isIntersecting) return;
      seen.unobserve(en.target);
      ask(en.target);
    });
  }, { rootMargin: '500px 700px' }) : null;

  /** Back online: pictures that failed while the network was away are asked for again. */
  addEventListener('online', function () {
    dead = {}; errors = {}; silent = {};
    Array.prototype.forEach.call(document.querySelectorAll('.bad'), function (b) { if (b._srcs && b._srcs.length) { b.classList.remove('bad'); if (seen) seen.observe(b); else ask(b); } });
  });

  function ask(box) { queue.push(box); pump(); }

  /** A usable address from what a provider sends (a TMDB path, spaces, no scheme), or ''. */
  function fix(src) {
    if (typeof src !== 'string') return '';
    src = src.trim();
    if (!src || /^(null|n\/a|none|undefined|-)$/i.test(src)) return '';
    if (/^\/\//.test(src)) src = (location.protocol === 'http:' ? 'http:' : 'https:') + src;
    else if (/^\/[\w-]+\.(jpe?g|png|webp|svg)$/i.test(src)) src = 'https://image.tmdb.org/t/p/w342' + src;
    else if (/^\/[^/]/.test(src) && base) src = base + src;                 // a path on the provider's own server
    if (/image\.tmdb\.org\/t\/p\/[^/]*\/?$/i.test(src)) return '';           // TMDB's folder with no file: thousands of these
    if (!/^https?:\/\/[^/]+\/./i.test(src)) return '';
    return src.replace(/ /g, '%20').replace(/"/g, '%22').replace(/\\/g, '%5C').replace(/\n|\r/g, '');
  }

  function hostOf(u) { var m = /^https?:\/\/([^/]+)/i.exec(u); return m ? m[1] : ''; }

  /** Loads the first of `srcs` that answers with a picture. Returns a function that gives up. */
  function load(srcs, ok, no) {
    var im = null, timer = 0, over = false, i = 0;
    function stop() { clearTimeout(timer); if (im) { im.onload = im.onerror = null; im.src = ''; im = null; } }
    function next() {
      stop();
      if (over) return;
      while (i < srcs.length && Date.now() - (dead[srcs[i]] || 0) < 60000) i++;
      if (i >= srcs.length) { over = true; no(); return; }
      var u = srcs[i++], host = hostOf(u);
      im = new Image();
      im.onload = function () { silent[host] = 0; over = true; clearTimeout(timer); im = null; ok(u); };
      im.onerror = function () { errors[u] = (errors[u] || 0) + 1; if (errors[u] > 1) dead[u] = Date.now(); next(); };
      timer = setTimeout(function () { silent[host] = (silent[host] || 0) + 1; next(); }, silent[host] >= 3 ? 2500 : LIMIT_MS);
      im.src = u;
    }
    next();
    return function () { if (!over) { over = true; stop(); } };
  }

  function pump() {
    if (queue.length > 1) queue.sort(function (a, b) { return slow(a) - slow(b); });
    while (loading < MOST && queue.length) start(queue.shift());
  }

  function slow(box) { return silent[hostOf(box._srcs[0])] >= 3 ? 1 : 0; }

  var busy = [];
  function start(box) {
    if (!box.isConnected) return;
    loading++;
    var job = { box: box }, done = function () { var k = busy.indexOf(job); if (k >= 0) { busy.splice(k, 1); loading--; } pump(); };
    busy.push(job);
    job.giveUp = load(box._srcs, function (u) { show(box, u); done(); }, function () { box.classList.add('bad'); done(); });
    job.done = done;
  }

  function show(box, u) { box.style.backgroundImage = 'url("' + u + '")'; box.classList.remove('bad'); box.classList.add('has'); }

  /** A new screen was drawn: pictures still loading for the last one give up their places. */
  function tidy() {
    queue = queue.filter(function (b) { return b.isConnected; });
    busy.slice().forEach(function (j) { if (!j.box.isConnected) { j.giveUp(); j.done(); } });
  }

  function several(srcs) {
    var out = [];
    (function add(v) { if (Array.isArray(v)) { v.forEach(add); return; } v = fix(v); if (v && out.indexOf(v) < 0) out.push(v); })(srcs);
    return out;
  }

  /** A picture box: the first of `srcs` that loads; `fallback` letters show until then, and when none does. */
  function art(srcs, cls, fallback) {
    var box = h('div', cls || 'art');
    if (fallback) box.appendChild(h('div', 'initials', fallback));
    box._srcs = several(srcs);
    if (!box._srcs.length) box.classList.add('bad');
    else if (seen) seen.observe(box);
    else setTimeout(function () { ask(box); }, 0);
    return box;
  }

  /** A big picture behind words (hero, title page, welcome): straight away, not in the tiles' queue. */
  function backdrop(box, srcs, then) {
    if (box._giveUp) box._giveUp();                    // a later, better picture: the first one must not land over it
    box._giveUp = load(several(srcs), function (u) { if (box.isConnected || !box.parentNode) { show(box, u); if (then) then(u); } }, function () { });
  }

  function initials(name) {
    return String(name || '?').replace(/^[A-Z]{2,3}\s*[:|\-]\s*/, '').split(/\s+/).slice(0, 2).map(function (w) { return w[0] || ''; }).join('').toUpperCase();
  }

  /** A name without a provider's prefix ("EN| ", "4K - ") and without the year at its end. */
  function clean(name) {
    // "(Hindi) (CAM)", "[Multi-Audio]": what a copy is, not what the title is called.
    return String(name || '').replace(/\s*[\[(](?:[^\])]*\b(?:hindi|english|tamil|telugu|malayalam|kannada|bengali|bangla|marathi|punjabi|gujarati|urdu|korean|japanese|chinese|spanish|french|german|italian|turkish|arabic|multi|dual|audio|dubbed|subbed|subs?|cam|hdcam|hdts|telesync|4k|uhd|fhd|hd|hevc|1080p|720p|2160p|local)\b[^\])]*)[\])]/gi, '').replace(/^\s*[A-Z]{2,3}\s*[|:\-]\s+/, '').replace(/^(4K|FHD|HD|UHD)\s*[|:\-]\s*/i, '').replace(/\s*\((19|20)\d\d\)/, '').replace(/\s+/g, ' ').trim() || String(name || '');
  }

  function year(x) {
    var y = x.year || x.releaseDate || x.releasedate || x.release_date || '';
    var m = String(y).match(/(19|20)\d\d/);
    if (m) return m[0];
    m = String(x.name || '').match(/\((19|20)\d\d\)/);
    return m ? m[0].slice(1, 5) : '';
  }

  function rating(x) {
    var r = parseFloat(x.rating || (x.rating_5based ? x.rating_5based * 2 : 0) || 0);
    return r > 0 && r <= 10 ? r.toFixed(1) : '';
  }

  function added(x) { return Number(x.added || x.last_modified || 0); }

  /** A poster tile: the provider's art, the name, and a line of facts (a year, a score, or what Encore knows). */
  function poster(x, kind, meta, onOk, spare) {
    var t = h('div', 'tile poster');
    t.dataset.id = kind === 'film' ? 'film:' + x.stream_id : 'series:' + x.series_id;
    t.appendChild(art([kind === 'film' ? x.stream_icon : x.cover, x.cover_big, x.movie_image, spare], 'art', initials(x.name)));
    t.appendChild(h('div', 'name', clean(x.name)));
    if (Store.watched(t.dataset.id)) { var w = h('div', 'seen'); w.appendChild(icon('check')); t.firstChild.appendChild(w); }
    var m = meta != null ? meta : [year(x), rating(x) ? '★ ' + rating(x) : ''].filter(Boolean).join('  ·  ');
    t.appendChild(h('div', 'meta', m || ''));
    t._x = x;
    return Nav.make(t, onOk);
  }

  function channel(c, onOk) {
    var t = h('div', 'tile chan');
    t.dataset.id = 'live:' + c.stream_id;
    t.appendChild(art(c.stream_icon, 'logo', initials(c.name)));
    t.appendChild(h('div', 'name', c.name));
    t.appendChild(h('div', 'meta', Store.failing(c.stream_id) ? 'Wasn\'t working earlier' : ''));
    if (Store.failing(c.stream_id)) t.classList.add('failing');
    else if (seenChan) seenChan.observe(t);
    t._x = c;
    if (Store.isFav('live:' + c.stream_id)) t.appendChild(h('div', 'star', '★'));
    return Nav.make(t, onOk);
  }

  // What each channel in view is showing, asked for three at a time.
  var asks = [], asking = 0;
  var seenChan = typeof IntersectionObserver !== 'undefined' ? new IntersectionObserver(function (es) {
    es.forEach(function (e) { if (!e.isIntersecting) return; seenChan.unobserve(e.target); asks.push(e.target); });
    nextAsk();
  }) : null;
  function nextAsk() {
    while (asking < 3 && asks.length) (function (t) {
      if (!t.isConnected) return;
      asking++;
      Player.now(t._x.stream_id, function (w) { asking--; if (w && t.isConnected) t.querySelector('.meta').textContent = w; nextAsk(); });
    })(asks.shift());
  }

  /** A row of tiles with a heading; nothing when the list is empty. Returns the strip. */
  function row(parent, title, items, make, blurb) {
    if (!items || !items.length) return null;
    var r = h('div', 'row');
    var head = h('div', 'row-head');
    head.appendChild(h('div', 'row-title', title));
    if (blurb) head.appendChild(h('div', 'row-blurb', blurb));
    r.appendChild(head);
    var strip = h('div', 'strip');
    items.forEach(function (x) { var t = make(x); if (t) strip.appendChild(t); });
    r.appendChild(strip);
    if (items.length > 5 && typeof LG !== 'undefined') LG.arrows(strip);
    parent.appendChild(r);
    return strip;
  }

  function btn(text, cls, onOk) { return Nav.make(h('div', 'btn' + (cls ? ' ' + cls : ''), text), onOk); }

  // Drawn, not typed: the TV's font lacks many symbols and shows an empty box for them.
  var ICONS = {
    play: '<path d="M8 5l12 7-12 7z" fill="currentColor" stroke="none"/>', tv: '<rect x="3" y="5" width="18" height="12" rx="2"/><path d="M8 21h8"/>',
    prev: '<path d="M15 5l-7 7 7 7"/>', close: '<path d="M6 6l12 12M18 6L6 18"/>', more: '<path d="M5 12h.1M12 12h.1M19 12h.1" stroke-width="3.4"/>', corner: '<rect x="3" y="5" width="18" height="14" rx="2"/><rect x="12" y="12" width="7" height="5" rx="1" fill="currentColor"/>',
    spark: '<path d="M12 3l2 6 6 3-6 3-2 6-2-6-6-3 6-3z" fill="currentColor" stroke="none"/>', film: '<rect x="4" y="4" width="16" height="16" rx="2"/><path d="M8 4v16M16 4v16M4 9h4M4 15h4M16 9h4M16 15h4"/>',
    series: '<rect x="4" y="9" width="16" height="11" rx="2"/><path d="M6 6h12M8 3h8"/>', star: '<path d="M12 3l2.7 5.8 6.3.8-4.6 4.4 1.2 6.3L12 17.2 6.4 20.3l1.2-6.3L3 9.6l6.3-.8z"/>',
    heart: '<path d="M12 20S4 15 4 9.2A4.2 4.2 0 0 1 12 7a4.2 4.2 0 0 1 8 2.2C20 15 12 20 12 20z"/>', heartOn: '<path d="M12 20S4 15 4 9.2A4.2 4.2 0 0 1 12 7a4.2 4.2 0 0 1 8 2.2C20 15 12 20 12 20z" fill="currentColor"/>',
    check: '<path d="M4 12l5 5L20 6"/>', plus: '<path d="M12 5v14M5 12h14"/>', info: '<circle cx="12" cy="12" r="9"/><path d="M12 11v6M12 7.2v.1"/>', next: '<path d="M9 5l7 7-7 7"/>',
    restart: '<path d="M4 12a8 8 0 1 0 2.5-5.8"/><path d="M4 4v5h5"/>', eye: '<path d="M2 12s4-6.5 10-6.5S22 12 22 12s-4 6.5-10 6.5S2 12 2 12z"/><circle cx="12" cy="12" r="2.6"/>', eyeOn: '<path d="M2 12s4-6.5 10-6.5S22 12 22 12s-4 6.5-10 6.5S2 12 2 12z" fill="currentColor"/>',
    layers: '<path d="M12 3l9 5-9 5-9-5z"/><path d="M3 13l9 5 9-5"/>', trailer: '<rect x="3" y="5" width="18" height="14" rx="3"/><path d="M10 9l5 3-5 3z" fill="currentColor"/>', guide: '<rect x="3" y="4" width="18" height="16" rx="2"/><path d="M3 9h18M9 9v11M9 14h12"/>',
    ball: '<circle cx="12" cy="12" r="9"/><path d="M12 7l4 3-1.5 5h-5L8 10z"/>', search: '<circle cx="11" cy="11" r="6.5"/><path d="M16 16l5 5"/>', down: '<path d="M6 9l6 6 6-6"/>'
  };

  function icon(name) {
    var e = h('span', 'icon');
    e.innerHTML = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.9" stroke-linecap="round" stroke-linejoin="round">' + (ICONS[name] || '') + '</svg>';
    return e;
  }

  /** Changes a round button's mark and word (a heart filling in, a plus turning into a tick). */
  function setRound(b, name, label) {
    var g = b.querySelector('.rglyph'); g.innerHTML = ''; g.appendChild(icon(name));
    b.querySelector('.rlabel').textContent = label;
  }

  /** A round button with a drawn mark and a word under it. */
  function roundBtn(glyph, label, onOk) {
    var b = h('div', 'rbtn');
    var g = h('div', 'rglyph'); g.appendChild(icon(glyph)); b.appendChild(g);
    b.appendChild(h('div', 'rlabel', label));
    return Nav.make(b, onOk);
  }

  return { h: h, toast: toast, art: art, backdrop: backdrop, tidy: tidy, clean: clean, fix: fix, setBase: function (b) { base = b || ''; }, initials: initials, year: year, rating: rating, added: added, poster: poster, channel: channel, row: row, btn: btn, icon: icon, setRound: setRound, roundBtn: roundBtn };
})();
