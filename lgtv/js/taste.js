/*
 * What this viewer likes, worked out mostly from what they do, since few people press Like:
 *   finished it (most), watched a good part, searched for it and then watched it (a strong sign), put it on My List,
 *   liked it; and against: not for me, or stopped in the first minutes and never went back.
 * Each sign counts for the title's genres, people, language, decade and category, less as it gets older. Every title
 * the provider has is then scored by that and by its own ratings. Worked out again whenever a sign changes. All of it
 * stays on the TV.
 */
var Taste = (function () {
  var DAY = 86400000, kept = null;

  function age(at) { return at ? Math.max(0.25, Math.exp(-(Date.now() - at) / (90 * DAY))) : 0.6; }

  /** {title key: {w, why, at}}: every sign added up, with the strongest one's name. */
  function signs() {
    var out = {};
    function add(key, w, why, at) {
      if (!key || !w) return;
      var s = out[key] || (out[key] = { w: 0, why: '', top: 0 });
      s.w += w * age(at);
      if (Math.abs(w) > s.top) { s.top = Math.abs(w); s.why = why; }
    }
    function keyOf(p) { return p.open && p.open.series ? 'series:' + p.open.series : p.key; }
    var eps = {}, sought = Store.get('sought', {}), going = {};
    Store.places().forEach(function (p) {
      var k = keyOf(p), part = p.dur ? p.pos / p.dur : 0;
      going[k] = true;
      if (/^series:/.test(k)) { eps[k] = (eps[k] || 0) + 1; if (eps[k] > 4) return; }
      if (p.done) add(k, 2.2, 'watched', p.at);
      else if (part > 0.3 || p.pos > 1200) add(k, 1.3, 'watched', p.at);
      else if (p.pos > 240 && Date.now() - p.at < 2 * DAY) add(k, 0.5, 'started', p.at);
      else if (p.pos > 120 && part < 0.12 && !/^series:/.test(k) && Date.now() - p.at > 2 * DAY) add(k, -0.8, 'left', p.at);
      if (sought[k] && (p.pos > 300 || p.done)) add(k, 1.8, 'searched for', p.at);
    });
    Store.get('history', []).slice(-200).forEach(function (e) { var k = e.s ? 'series:' + e.s : e.key; if (!going[k] && /^(film|series):/.test(k)) add(k, e.film ? 2 : 0.7, 'watched', e.at); });
    Store.get('watched', []).slice(-200).forEach(function (k) { if (!going[k] && /^(film|series):/.test(k)) add(k, 1, 'watched', 0); });
    Object.keys(sought).forEach(function (k) { add(k, 0.4, 'searched for', sought[k]); });
    Store.favs().forEach(function (k) { if (!/^live:/.test(k)) add(k, 1.2, 'saved', 0); });
    var likes = Store.get('likes', {});
    Object.keys(likes).forEach(function (k) { if (likes[k] > 0) add(k, 3, 'liked', 0); else { out[k] = { w: -3, why: 'disliked', top: 3 }; } });
    return out;
  }

  function title(key) { var i = key.split(':'), d = Stage.data(); return i[0] === 'film' ? Stage.byId(d.films, 'stream_id', i[1]) : i[0] === 'series' ? Stage.byId(d.series, 'series_id', i[1]) : null; }
  function keyFor(x) { return x.series_id != null ? 'series:' + x.series_id : 'film:' + x.stream_id; }
  function people(x) { var k = Library.info(x); return k ? (k.d || []).concat((k.c || []).slice(0, 4)) : []; }
  function hash(s) { var x = 7; for (var i = 0; i < s.length; i++) x = (x * 31 + s.charCodeAt(i)) >>> 0; return x; }

  /** The weights: what the signs say about genres, people and the rest, and the titles they came from. */
  function model() {
    var s = signs(), m = { g: {}, p: {}, l: {}, d: {}, c: {}, from: [], n: 0 };
    function put(o, k, w) { if (k) o[k] = (o[k] || 0) + w; }
    Object.keys(s).forEach(function (key) {
      var x = title(key), w = s[key].w;
      if (!x) return;
      var f = Library.of(x), g = Library.genres(x);
      g.forEach(function (n) { put(m.g, n, w / Math.sqrt(g.length)); });
      people(x).forEach(function (n, i) { put(m.p, n, w * (i < 2 ? 0.8 : 0.5)); });
      put(m.l, f.lang, w); put(m.d, f.year ? Math.floor(f.year / 10) : 0, w); put(m.c, f.kind + x.category_id, w);
      if (w > 0.35) { m.n++; m.from.push({ x: x, id: f.id, w: w, why: s[key].why, g: g }); }
    });
    Store.get('people', []).forEach(function (n) { put(m.p, n, 3); });
    [m.g, m.l, m.d, m.c].forEach(function (o) { var top = 0.001; Object.keys(o).forEach(function (k) { top = Math.max(top, Math.abs(o[k])); }); Object.keys(o).forEach(function (k) { o[k] /= Math.max(top, 2); }); });
    m.from.sort(function (a, b) { return b.w - a.w; });
    m.anyone = Object.keys(m.p).length > 0;
    return m;
  }

  function stamp() { return [Profile.id(), new Date().toDateString(), Library.shown('films').length, Library.shown('series').length, Library.knownCount(), JSON.stringify([Store.get('likes', {}), Store.favs(), Store.get('watched', []).length, Store.get('sought', {}), Store.get('people', [])]), Store.places().map(function (p) { return p.key + (p.done ? 'd' : Math.round(p.pos / 300)); }).join()].join('|'); }

  function rate(x, m, day) {
    var f = Library.of(x), k = Library.info(x), g = Library.genres(x), s = 0, i, p = 0;
    if (m.n && g.length) { for (i = 0; i < g.length; i++) s += m.g[g[i]] || 0; s = 2.4 * s / Math.sqrt(g.length); }
    if (k && m.anyone) {
      if (k.d) for (i = 0; i < k.d.length; i++) p += m.p[k.d[i]] || 0;
      if (k.c) for (i = 0; i < k.c.length && i < 4; i++) p += m.p[k.c[i]] || 0;
      s += Math.max(-1.2, Math.min(1.8, p * 0.5));
    }
    s += 0.6 * (m.l[f.lang] || 0) + 0.3 * (m.d[Math.floor(f.year / 10)] || 0) + 0.7 * (m.c[f.kind + x.category_id] || 0);
    var r = Library.worth(x), known = k && k.i;
    s += r ? (Math.min(9, r) - 6.4) * (known ? 0.9 : 0.25) : -0.7;        // a provider's own stars count little: many are padded
    if (known && !m.n) s += Math.min(1, Math.log10((k.v || 300) / 3000) * 0.5);   // nothing learnt yet: what many people have seen
    return s;
  }

  /** Every unseen title, best first, spread out so that no one genre takes the whole row. */
  function ranked() {
    var st = stamp();
    if (kept && kept.st === st) return kept;
    var m = model(), day = new Date().toDateString(), s = signs(), own = {};
    Object.keys(s).forEach(function (k) { var x = title(k); if (x) own[Library.of(x).kind + Library.of(x).id] = true; });
    var likes = Store.get('likes', {}), all = Library.shown('films').concat(Library.shown('series')).filter(function (x) {
      var k = keyFor(x), f = Library.of(x);
      return !own[f.kind + f.id] && !(likes[k] < 0) && !Store.watchedFast(k) && f.q >= 0;
    }).map(function (x) { return [rate(x, m, day), x]; }).sort(function (a, b) { return b[0] - a[0]; }).slice(0, 400);
    all.forEach(function (p) { p[0] += (hash(Library.of(p[1]).id + day) % 100) / 400; });      // a little different each day
    var out = [], count = {};
    while (all.length && out.length < 120) {
      var best = 0, top = -99;
      for (var i = 0; i < Math.min(60, all.length); i++) { var g = Library.genres(all[i][1])[0] || '?', v = all[i][0] - 0.22 * (count[g] || 0); if (v > top) { top = v; best = i; } }
      var t = all.splice(best, 1)[0][1], g1 = Library.genres(t)[0] || '?';
      count[g1] = (count[g1] || 0) + 1;
      out.push(t);
    }
    kept = { st: st, list: out, m: m };
    return kept;
  }

  /** Why a title is suggested, in a few words. */
  function reason(x) {
    var m = ranked().m, g = Library.genres(x), who = people(x).filter(function (n) { return (m.p[n] || 0) > 1; }).sort(function (a, b) { return m.p[b] - m.p[a]; })[0];
    if (who) return 'With ' + who;
    var near = m.from.filter(function (f) { return f.g.filter(function (n) { return g.indexOf(n) >= 0; }).length >= Math.min(2, f.g.length || 9); })[0];
    if (near) return 'Because you ' + near.why + ' ' + UI.clean(near.x.name).replace(/\s*\([^)]*\)\s*$/, '');
    var like = g.filter(function (n) { return (m.g[n] || 0) > 0.35; })[0];
    return like ? 'You watch a lot of ' + like.toLowerCase() : 'Highly rated';
  }

  return {
    picks: function (n, kind) { return ranked().list.filter(function (x) { return !kind || Library.of(x).kind === kind; }).slice(0, n); },
    reason: reason,
    /** How many titles it has learnt from. */
    known: function () { return ranked().m.n; },
    from: function () { return ranked().m.from; },
    /** Changes whenever the suggestions would. */
    version: function () { return ranked().st; },
    /** A title opened from a search. */
    sought: function (key) { var s = Store.get('sought', {}); s[key] = Date.now(); var k = Object.keys(s).sort(function (a, b) { return s[b] - s[a]; }).slice(0, 80), o = {}; k.forEach(function (i) { o[i] = s[i]; }); Store.set('sought', o); },
    /** The titles behind the signs, so that what is known of them is looked up first. */
    titles: function () { return Object.keys(signs()).map(title).filter(Boolean); }
  };
})();
