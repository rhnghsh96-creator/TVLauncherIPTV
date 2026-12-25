/*
 * What the lists show and in which order, as Stage does on the Fire TV: each title once (its copies in other languages
 * and qualities behind it), the viewer's languages, hidden categories, sorting, filters, and the scores, genres and
 * people looked up on JustWatch (kept on the TV; asked for in small batches, never while something plays).
 */
var Library = (function () {
  var LANGUAGES = [['english'], ['hindi', 'bollywood'], ['bengali', 'bangla'], ['tamil'], ['telugu'], ['malayalam'], ['kannada'], ['marathi'],
    ['punjabi'], ['gujarati'], ['urdu', 'pakistani', 'pakistan'], ['bhojpuri'], ['odia'], ['assamese'], ['nepali'], ['turkish'], ['arabic'],
    ['spanish'], ['french'], ['german'], ['italian'], ['korean'], ['japanese'], ['chinese'], ['russian'], ['portuguese'],
    ['albanian'], ['polish'], ['dutch'], ['greek'], ['persian'], ['thai'], ['indonesian']];
  // Words in a category's name that tell its language without naming it (networks and services); never used for a title.
  var NETWORKS = [['bengali', 'jalsha', 'aath', 'hoichoi'], ['malayalam', 'asianet', 'surya'], ['tamil', 'vijay'], ['telugu', 'star maa', 'gemini', 'etv'],
    ['marathi', 'pravah'], ['kannada', 'suvarna', 'udaya'], ['urdu', 'hum tv', 'geo ', 'ary ', 'ptv', 'express tv', 'islamic'],
    ['english', 'australian', 'hbo', 'starz', 'apple tv', 'oscar', 'marvel', 'james bond', 'harry potter', 'star wars', 'documentar'],
    ['hindi', 'indian', 'sony', 'star plus', 'star bharat', 'zee tv', 'zee5', 'sab', 'colors', 'jio', 'mx player', 'hotstar', 'voot', 'tvf', 'eros', 'balaji']];
  var ADULT = /adult|xxx|18\s*\+/i;
  var SORTS = ['Recently added', 'Year: newest first', 'Year: oldest first', 'Best rated', 'A to Z', 'Z to A', 'Provider\'s order'];
  var SHORT = ['Newest added', 'Newest year', 'Oldest year', 'Best rated', 'A to Z', 'Z to A', 'Provider\'s'];
  var QUALITIES = ['Any quality', '4K', 'Full HD', 'HD', 'No cinema-camera copies'];
  var RATINGS = ['Any rating', 'IMDb 6 and up', 'IMDb 7 and up', 'IMDb 8 and up', 'Rotten Tomatoes 60% and up', 'Rotten Tomatoes 80% and up'];
  var YEARS = ['Any year', 'This year and last', '2020s', '2010s', '2000s', 'Before 2000'];
  var GENRES = { act: 'Action', ani: 'Animation', cmy: 'Comedy', crm: 'Crime', doc: 'Documentary', drm: 'Drama', fml: 'Family', fnt: 'Fantasy',
    hst: 'History', hrr: 'Horror', msc: 'Music', rly: 'Reality', rma: 'Romance', scf: 'Science fiction', spt: 'Sport', trl: 'Thriller', war: 'War', wsn: 'Western' };

  var data = { films: [], series: [], live: [] }, cats = {}, facts = new WeakMap(), shownCache = {};

  /** The language a name states, as its key, or ''. For a title only what stands in brackets counts; for a category any word. */
  function language(name, category) {
    var low = String(name || '').toLowerCase();
    if (!category) { low = (low.match(/[\[(][^\])]*[\])]/g) || []).join(' '); if (!low) return ''; }
    var dub = low.indexOf('dubbed'), i, j;
    if (dub >= 0) for (i = 0; i < LANGUAGES.length; i++) for (j = 0; j < LANGUAGES[i].length; j++) {
      var at = low.indexOf(LANGUAGES[i][j]);
      if (at >= 0 && dub > at && low.slice(at, dub).trim() === LANGUAGES[i][j]) return LANGUAGES[i][0];
    }
    for (i = 0; i < LANGUAGES.length; i++) for (j = 0; j < LANGUAGES[i].length; j++) if (low.indexOf(LANGUAGES[i][j]) >= 0) return LANGUAGES[i][0];
    if (category) for (i = 0; i < NETWORKS.length; i++) for (j = 1; j < NETWORKS[i].length; j++) if (low.indexOf(NETWORKS[i][j]) >= 0) return NETWORKS[i][0];
    return '';
  }

  /** The quality a name claims: 3 for 4K, 2 Full HD, 1 HD, -1 a copy filmed in a cinema, 0 when it doesn't say. */
  function quality(name) {
    var s = ' ' + name + ' ';
    if (/[([ ](cam|hdcam|ts|telesync)[)\] ]/i.test(s)) return -1;
    if (/\b(4k|uhd|2160p?)\b/i.test(s)) return 3;
    if (/\b(fhd|1080p?)\b/i.test(s)) return 2;
    if (/\b(hd|720p?)\b/i.test(s)) return 1;
    return 0;
  }

  /** What is known of an item from its name and category, worked out once. */
  function of(x) {
    var f = facts.get(x);
    if (f) return f;
    var kind = x.series_id != null ? 'series' : 'films', c = (cats[kind] || {})[x.category_id] || '';
    f = { kind: kind, id: Xtream.identity(x.name), lang: language(x.name, false) || language(c, true), q: quality(x.name) || Math.max(0, quality(c)),
      year: Number(UI.year(x)) || 0, copies: [x], added: UI.added(x) };
    facts.set(x, f);
    return f;
  }

  function set(d) {
    data = d; facts = new WeakMap(); shownCache = {};
    cats = {};
    [['films', d.filmCats], ['series', d.seriesCats], ['live', d.liveCats]].forEach(function (p) {
      cats[p[0]] = {};
      (p[1] || []).forEach(function (c) { cats[p[0]][c.category_id] = c.category_name; });
    });
  }

  // ---- what the viewer has chosen ----
  function langs() { return Store.get('langs', []); }
  function quick() { return Store.get('quickLang', ''); }
  // One language picked in a list's Filter narrows the Films and Series lists only; Home, Encore and Search keep to Settings.
  var inList = false;
  function wanted() { return inList && quick() ? [quick()] : langs(); }
  function hiddenCats(kind) { return Store.get('hidden.' + kind, []); }
  function isAdult(catId, kind) { return ADULT.test((cats[kind] || {})[catId] || ''); }
  /** A category kept out of the lists: hidden in Settings, or for adults unless they are switched on (never for a child). */
  function shut(catId, kind) {
    return hiddenCats(kind).indexOf(String(catId)) >= 0 || (isAdult(catId, kind) && (Profile.kid() || !Store.get('adult', false)));
  }
  function categories(kind) {
    var l = kind === 'films' ? data.filmCats : kind === 'series' ? data.seriesCats : data.liveCats;
    l = (l || []).filter(open_(kind));
    if (kind !== 'live') return l;
    // The viewer's own country's categories first: a provider can list 160 of them, from everywhere.
    var mine = HOME[Profile.country()];
    return !mine ? l : l.filter(function (c) { return mine.test(c.category_name); }).concat(l.filter(function (c) { return !mine.test(c.category_name); }));
  }
  var HOME = { GB: /\bUK\b|united kingdom|british/i, US: /\bUSA?\b|united states|american/i, IN: /\b(IN|india|indian)\b/i, CA: /\bCA\b|canad/i, AU: /\bAU\b|austral/i, IE: /\bIE\b|irish|ireland/i, DE: /\bDE\b|german/i, FR: /\bFR\b|french|france/i, ES: /\bES\b|spain|spanish/i, IT: /\bIT\b|ital/i, NL: /\bNL\b|dutch|netherlands/i, AE: /\b(AE|UAE)\b|emirates|arab/i };

  /** Tells the open categories of a library from the shut ones, reading the viewer's choices once and not per title. */
  function open_(kind) { var known_ = {}; return function (x) { var id = x.category_id; if (known_[id] === undefined) known_[id] = !shut(id, kind); return known_[id]; }; }

  var chans = null, chansFor = '';
  function channels() {
    var key = Profile.id() + '|' + Profile.kid() + '|' + Store.get('adult', false) + '|' + hiddenCats('live').join();
    if (chans && chansFor === key && chans._of === data.live) return chans;
    var ok = open_('live');
    chans = data.live.filter(function (c) { return ok(c) && !/^[^\w]*#{3,}/.test(c.name.replace(/^[A-Z]{2,4}\s*[:|]\s*/, '')); });
    chans._of = data.live; chansFor = key;
    return chans;
  }

  /** The Live TV category to open on: favourites, else that of the channel watched last, else the first. */
  function firstLive() {
    if (Store.favs().some(function (k) { return k.indexOf('live:') === 0; })) return '__fav';
    var last = String(Store.recentLive()[0] || ''), c = last && data.live.filter(function (x) { return String(x.stream_id) === last; })[0], l = categories('live');
    if (c && !shut(c.category_id, 'live')) return String(c.category_id);
    return l[0] ? String(l[0].category_id) : '';
  }

  /** How good a copy is for this viewer, smaller is better: their languages in order, then quality, cinema copies last. */
  // ---- sound: LG's list of what it plays has no TrueHD, and DTS only on some sets; such a copy can be refused, or silent ----
  var sounds = {};
  function loadSounds() { Cache.get('sounds1').then(function (c) { if (c && c.value) sounds = c.value; }); }
  /** 0 surround this TV plays, 1 stereo or not known, 8 a kind it may not play. */
  function soundRank(x) {
    var s = sounds[x.stream_id], c = s ? s.c : '', n = ' ' + x.name + ' ';
    if (/dts|dca|truehd|mlp/.test(c) || (!c && /\b(dts|true-?hd)\b/i.test(n))) return 8;
    if (/^(e?ac-?3)/.test(c) || (s && s.ch > 2) || (!c && /\b(atmos|ddp?\+?5\.1|eac3|ac3|5\.1)\b/i.test(n))) return 0;
    return 1;
  }
  function soundWords(x) {
    var s = sounds[x.stream_id], r = soundRank(x), c = s && s.c ? ({ eac3: 'Dolby Digital Plus', ac3: 'Dolby Digital', aac: 'AAC', dts: 'DTS', dca: 'DTS', truehd: 'TrueHD', mp3: 'MP3' })[s.c] || s.c.toUpperCase() : '';
    return r === 8 ? (c || 'DTS or TrueHD') + ', may be silent here' : c ? c + (s.ch > 2 ? ' ' + (s.ch - 1) + '.1' : '') : r === 0 ? 'Surround' : '';
  }
  /** Asks the provider what sound the copies of a film have (its details, never the film itself). Resolves true when something new is known. */
  function learnSound(copies) {
    var l = copies.filter(function (x) { return x.stream_id != null && !sounds[x.stream_id]; }).slice(0, 6), news = false;
    return l.reduce(function (p, x) {
      return p.then(function () { return Xtream.filmInfo(x.stream_id); }).then(function (r) {
        var a = r && r.info && r.info.audio, c = a && String(a.codec_name || '').toLowerCase();
        sounds[x.stream_id] = c ? { c: c, ch: Number(a.channels) || 0 } : { c: '', ch: 0 };
        if (c) news = true;
      }).catch(function () { });
    }, Promise.resolve()).then(function () { if (l.length) Cache.set('sounds1', sounds); return news; });
  }

  function rank(x) {
    var f = of(x), w = wanted(), l;
    if (!w.length) l = f.lang === 'english' ? 0 : f.lang === '' ? 1 : 2;
    else { l = w.indexOf(f.lang); if (l < 0) l = f.lang === '' ? w.length : 50; }
    return l * 40 + (f.q < 0 ? 9 : 3 - f.q) + soundRank(x) * (f.q < 0 ? 0 : 1.2);
  }

  function langOk(x) {
    var w = wanted();
    if (!w.length) return true;
    var l = of(x).lang;
    return w.indexOf(l) >= 0 || (!l && !(inList && quick()) && Store.get('langUnknown', true));
  }

  /** Each title once: its best copy for this viewer, with the others in of(x).copies. Films a year or more apart stay apart. */
  function fold(list) {
    var by = Object.create(null), out = [];
    list.forEach(function (x) {
      var f = of(x), l = by[f.id] || (by[f.id] = []), g = null;
      for (var i = 0; i < l.length && !g; i++) if (!l[i].year || !f.year || Math.abs(l[i].year - f.year) <= 1) g = l[i];
      if (!g) { g = { year: 0, all: [] }; l.push(g); out.push(g); }
      g.year = g.year || f.year;
      g.all.push(x);
    });
    return out.map(function (g) {
      if (g.all.length > 1) g.all.sort(function (a, b) { return rank(a) - rank(b); });
      var best = g.all[0], f = of(best);
      f.copies = g.all; f.year = f.year || g.year;
      f.added = Math.max.apply(null, g.all.map(function (x) { return UI.added(x); }));
      return best;
    });
  }

  /** The titles of a library (or one category) the viewer may see, each once, in the provider's order. */
  function shown(kind, cat, list) {
    var narrow = !!(list && quick()), key = kind + '|' + (cat || '') + (narrow ? '|' + quick() : '');
    if (shownCache[key]) return shownCache[key];
    var ok = open_(kind), id = String(cat);
    inList = narrow;
    try { return (shownCache[key] = fold(data[kind].filter(function (x) { return (!cat || String(x.category_id) === id) && ok(x) && langOk(x); }))); } finally { inList = false; }
  }

  // ---- scores, genres, people ----
  var knownN = 0, easy = false, known = {}, loaded = false, waiting = [], asked = {}, running = false, dirty = 0;

  function loadKnown() { return Cache.get('scores1').then(function (c) { if (c && c.value) known = c.value; knownN = Object.keys(known).length; loaded = true; }); }
  function scoreKey(x) { var f = of(x); return f.kind[0] + f.id + (f.year || ''); }
  /** What was looked up: {i: IMDb, r: Tomatometer, g: genre keys, y, c: cast, d: director, t: trailer, b: backdrop, p: poster, m: minutes, s: story}. */
  function info(x) { var k = known[scoreKey(x)]; return k && !k.none ? k : null; }
  function imdb(x) { var k = info(x); return k && k.i ? k.i : 0; }
  function score(x) { return imdb(x) || Number(UI.rating(x)) || 0; }
  /** A score to rank by: a 9.2 from two hundred voters is no 9.2. Pulled towards an ordinary 6.3 when few have voted. */
  function worth(x) { var k = info(x); return k && k.i ? ((k.v == null ? 1500 : k.v) * k.i + 3000 * 6.3) / ((k.v == null ? 1500 : k.v) + 3000) : Number(UI.rating(x)) || 0; }
  function tomato(x) { var k = info(x); return k && k.r ? k.r : 0; }
  function genres(x) {
    var k = info(x), out = k && k.g ? k.g.map(function (g) { return GENRES[g] || ''; }).filter(Boolean) : [];
    String(x.genre || '').split(/[,/&|]/).forEach(function (g) { g = g.trim(); if (/^sci/i.test(g)) g = 'Science fiction'; if (g && out.indexOf(g) < 0) out.push(g); });
    return out;
  }
  function facts2(x) {
    var y = of(x).year || (info(x) || {}).y, i = imdb(x), r = tomato(x), p = Number(UI.rating(x));
    return [y || '', i ? 'IMDb ' + i.toFixed(1) : p ? '★ ' + p.toFixed(1) : '', r ? 'RT ' + r + '%' : ''].filter(Boolean).join('  ·  ');
  }
  function fresh(x) { var k = known[scoreKey(x)]; return k && (k.none || !k.i || k.v != null) && (!k.none || Date.now() - k.none < 14 * 86400000); }

  /** Looks titles up, the newest request first; `each` runs after every answer. */
  function lookUp(list, each, soon, slowly) {
    if (slowly) easy = true; else if (soon !== true) easy = false;
    var add = list.filter(function (x) { return !fresh(x) && !asked[scoreKey(x)]; });
    add.forEach(function (x) { asked[scoreKey(x)] = true; });
    var jobs = add.map(function (x) { return { x: x, each: each }; });
    waiting = soon ? jobs.concat(waiting) : waiting.concat(jobs);
    if (!running && waiting.length) { running = true; setTimeout(step, soon ? 0 : 300); }
    return add.length;
  }

  function gql(s) { return JSON.stringify(String(s).slice(0, 80)); }

  function searchName(x) {
    return UI.clean(x.name).replace(/[\[(][^\])]*[\])]/g, ' ').replace(/\b(4k|uhd|fhd|hd|multi|dual audio)\b/gi, ' ').replace(/\s+/g, ' ').trim();
  }

  function step() {
    if (!waiting.length) { running = false; if (dirty) save(); return; }
    if (!loaded || (typeof Player !== 'undefined' && Player.open())) { setTimeout(step, 3000); return; }
    var batch = waiting.splice(0, 8), cc = Profile.country();
    var q = 'query {' + batch.map(function (j, i) {
      return ' q' + i + ': popularTitles(country: ' + cc + ', first: 4, filter: {searchQuery: ' + gql(searchName(j.x)) + ', objectTypes: [' + (of(j.x).kind === 'films' ? 'MOVIE' : 'SHOW') + ']}) { edges { node { content(country: ' + cc
        + ', language: "en") { title originalTitle originalReleaseYear runtime shortDescription posterUrl clips { externalId provider } credits { role name } backdrops(profile: S1440, format: WEBP) { backdropUrl } scoring { tomatoMeter imdbScore imdbVotes } genres { shortName } } } } }';
    }).join('') + ' }';
    Encore.post(q).then(function (r) {
      batch.forEach(function (j, i) {
        var f = of(j.x), hit = null, edges = ((r && r.data && r.data['q' + i]) || {}).edges || [];
        edges.forEach(function (e) {
          var c = e.node.content;
          if (hit || !c) return;
          var same = Xtream.identity(c.title) === f.id || (c.originalTitle && Xtream.identity(c.originalTitle) === f.id);
          if (same && (!f.year || !c.originalReleaseYear || Math.abs(c.originalReleaseYear - f.year) <= (f.kind === 'films' ? 1 : 3))) hit = c;
        });
        if (!r || !r.data) return;
        known[scoreKey(j.x)] = hit ? pack(hit) : { none: Date.now() };
        dirty++; knownN++;
        if (hit && j.each) try { j.each(j.x); } catch (e) { }
      });
      if (dirty > 60) save();
      setTimeout(step, easy ? 2500 : 600);
    }).catch(function () { batch.forEach(function (j) { delete asked[scoreKey(j.x)]; }); setTimeout(step, 20000); });
  }

  function pack(c) {
    var sc = c.scoring || {}, cr = c.credits || [], clip = (c.clips || []).filter(function (k) { return /youtube/i.test(k.provider || ''); })[0];
    var who = function (role, n) { return cr.filter(function (p) { return p.role === role; }).slice(0, n).map(function (p) { return p.name; }); };
    return { i: sc.imdbScore || 0, v: Math.round(sc.imdbVotes || 0), r: sc.tomatoMeter || 0, g: (c.genres || []).map(function (g) { return g.shortName; }), y: c.originalReleaseYear || 0, m: c.runtime || 0,
      s: c.shortDescription || '', c: who('ACTOR', 6), d: who('DIRECTOR', 2), t: clip ? clip.externalId : '', b: (c.backdrops || [])[0] ? c.backdrops[0].backdropUrl : '', p: c.posterUrl || '' };
  }

  function save() { dirty = 0; Cache.set('scores1', known); }
  function picture(k, what) { return !k || !k[what] ? '' : 'https://images.justwatch.com' + k[what].replace('{profile}', 's332').replace('{format}', 'webp'); }

  // ---- sorting and filters ----
  function view(kind) { var v = Store.get('view.' + kind, null) || {}; return { sort: v.sort || 0, q: v.q || 0, r: v.r || 0, y: v.y || 0, g: v.g || '' }; }
  function setView(kind, v) { Store.set('view.' + kind, v); }
  function filtersOn(kind) { var v = view(kind); return (v.q ? 1 : 0) + (v.r ? 1 : 0) + (v.y ? 1 : 0) + (v.g ? 1 : 0) + (quick() ? 1 : 0); }
  function cap(s) { return s.charAt(0).toUpperCase() + s.slice(1); }
  function filterWords(kind) {
    var v = view(kind);
    return [v.q ? QUALITIES[v.q] : '', v.r ? RATINGS[v.r] : '', v.y ? YEARS[v.y] : '', quick() ? cap(quick()) + ' only' : '', v.g].filter(Boolean).join(', ');
  }

  function passes(x, v) {
    if (v.q) { var qs = of(x).copies.map(function (c) { return of(c).q; }); if (v.q === 4 ? qs.every(function (q) { return q < 0; }) : qs.indexOf(4 - v.q) < 0) return false; }
    if (v.r && v.r <= 3 && score(x) < 5 + v.r) return false;
    if (v.r > 3 && tomato(x) < (v.r === 4 ? 60 : 80)) return false;
    if (v.y) {
      var y = of(x).year || (info(x) || {}).y || 0, now = new Date().getFullYear();
      if (!y || !(v.y === 1 ? y >= now - 1 : v.y === 2 ? y >= 2020 : v.y === 3 ? y >= 2010 && y <= 2019 : v.y === 4 ? y >= 2000 && y <= 2009 : y < 2000)) return false;
    }
    return !v.g || genres(x).indexOf(v.g) >= 0;
  }

  function sorted(list, s) {
    var name = function (x) { return UI.clean(x.name).replace(/^(the|a|an) /i, ''); };
    var by = [function (a, b) { return of(b).added - of(a).added; }, function (a, b) { return of(b).year - of(a).year || of(b).added - of(a).added; },
      function (a, b) { return (of(a).year || 9999) - (of(b).year || 9999); }, function (a, b) { return worth(b) - worth(a); },
      null, null, function (a, b) { return (a.num || 0) - (b.num || 0); }][s];
    if (by) return list.slice().sort(by);
    var col = new Intl.Collator('en', { sensitivity: 'base', numeric: true });
    var out = list.map(function (x) { return [name(x), x]; }).sort(function (a, b) { return col.compare(a[0], b[0]); }).map(function (p) { return p[1]; });
    return s === 5 ? out.reverse() : out;
  }

  function list(kind, cat) { var v = view(kind); return sorted(shown(kind, cat, true).filter(function (x) { return passes(x, v); }), v.sort); }

  function languagesFound() {
    var n = {};
    ['films', 'series'].forEach(function (k) { data[k].forEach(function (x) { if (shut(x.category_id, k)) return; var l = of(x).lang; if (l) n[l] = (n[l] || 0) + 1; }); });
    return Object.keys(n).sort(function (a, b) { return n[b] - n[a]; }).map(function (l) { return [l, n[l]]; });
  }

  function genresFound(kind, cat) {
    var n = {};
    shown(kind, cat, true).forEach(function (x) { genres(x).forEach(function (g) { n[g] = (n[g] || 0) + 1; }); });
    return Object.keys(n).filter(function (g) { return n[g] > 1; }).sort();
  }

  /** More like a title: shared genres first, then the same category, never one already seen or disliked. */
  function like(x, skip) {
    var kind = of(x).kind, g = genres(x), mine = of(x).id;
    return shown(kind).map(function (y) {
      if (of(y).id === mine || (skip && skip(y))) return null;
      var same = genres(y).filter(function (z) { return g.indexOf(z) >= 0; }).length, s = same * 2 + (String(y.category_id) === String(x.category_id) ? 1.5 : 0) + score(y) / 5;
      return same || String(y.category_id) === String(x.category_id) ? [s, y] : null;
    }).filter(Boolean).sort(function (a, b) { return b[0] - a[0]; }).slice(0, 24).map(function (p) { return p[1]; });
  }

  /** The provider's other channels showing the same thing: "UK: SKY NEWS HD" and "UKHD | Sky News". Best quality first. */
  function sameChannel(c) {
    var key = function (n) { return n.replace(/^[^:|]{0,14}[:|]\s*/, '').replace(/\b(4k|uhd|fhd|hd|sd|hevc|h265|raw|backup|vip|\d{3,4}p)\b/gi, '').toLowerCase().replace(/[^a-z0-9]/g, ''); }, k = key(c.name);
    if (k.length < 3) return [];
    return channels().filter(function (d) { return String(d.stream_id) !== String(c.stream_id) && key(d.name) === k; }).sort(function (a, b) { return quality(b.name) - quality(a.name); }).slice(0, 20);
  }

  /**
   * The films a film belongs with (every Harry Potter, in order), from Wikidata by its IMDb number; only those the
   * provider has. Kept a month. Resolves {name, films} or null.
   */
  function collection(x) {
    var f = of(x), key = 'set1:' + f.id + (f.year || '');
    var fit = function (v) {
      if (!v || !v.films) return null;
      var used = {}, got = v.films.map(function (m) { var hit = Encore.match({ kind: 'film', title: m[0], year: m[1] }); if (!hit || used[hit.stream_id]) return null; used[hit.stream_id] = true; return hit; }).filter(Boolean);
      return got.length > 1 ? { name: v.name, films: got } : null;
    };
    return Cache.get(key).then(function (c) {
      if (c && Date.now() - c.at < 30 * 86400000) return fit(c.value);
      var cc = Profile.country();
      return Encore.post('query { l: popularTitles(country: ' + cc + ', first: 4, filter: {searchQuery: ' + gql(searchName(x)) + ', objectTypes: [MOVIE]}) { edges { node { content(country: ' + cc + ', language: "en") { title originalReleaseYear externalIds { imdbId } } } } } }').then(function (r) {
        var id = '';
        r.data.l.edges.forEach(function (e) { var t = e.node.content; if (!id && Xtream.identity(t.title) === f.id && (!f.year || Math.abs(t.originalReleaseYear - f.year) <= 1)) id = (t.externalIds || {}).imdbId || ''; });
        if (!/^tt\d+$/.test(id)) { Cache.set(key, {}); return null; }
        var q = 'SELECT ?s ?sLabel ?m ?mLabel (MIN(YEAR(?d)) AS ?y) WHERE { ?f wdt:P345 "' + id + '"; wdt:P179 ?s. ?m wdt:P179 ?s; wdt:P345 ?i. OPTIONAL { ?m wdt:P577 ?d } SERVICE wikibase:label { bd:serviceParam wikibase:language "en,mul" } } GROUP BY ?s ?sLabel ?m ?mLabel ORDER BY ?y LIMIT 120';
        return new Promise(function (ok, no) {
          var h = new XMLHttpRequest();
          h.open('GET', 'https://query.wikidata.org/sparql?format=json&query=' + encodeURIComponent(q), true); h.timeout = 20000;
          h.onload = function () { try { ok(JSON.parse(h.responseText).results.bindings); } catch (e) { no(e); } };
          h.onerror = h.ontimeout = function () { no(new Error('offline')); };
          h.send();
        }).then(function (rows) {
          // A film can be in several series ("Batman in film", "The Dark Knight Trilogy"): the smallest with three or more, else the largest.
          var by = {};
          rows.forEach(function (b) { var s = b.s.value; if (/^Q\d+$/.test(b.mLabel.value)) return; (by[s] = by[s] || { name: b.sLabel.value, films: [] }).films.push([b.mLabel.value, b.y ? Number(b.y.value) : 0]); });
          var all = Object.keys(by).map(function (k) { return by[k]; }).sort(function (a, b) { return a.films.length - b.films.length; });
          var v = all.filter(function (s) { return s.films.length >= 3 && s.films.length <= 40; })[0] || all.pop() || {};
          Cache.set(key, v);
          return fit(v);
        });
      });
    }).catch(function () { return null; });
  }

  return { worth: worth, firstLive: firstLive, rank: rank, loadSounds: loadSounds, learnSound: learnSound, soundWords: soundWords, soundRank: soundRank, knownCount: function () { return Math.floor(knownN / 1500); }, collection: collection, set: set, of: of, language: language, quality: quality, shown: shown, list: list, fold: fold, sorted: sorted, categories: categories, channels: channels, shut: shut, isAdult: isAdult,
    changed: function () { shownCache = {}; facts = new WeakMap(); }, langs: langs, quick: quick, hiddenCats: hiddenCats, languagesFound: languagesFound, genresFound: genresFound,
    view: view, setView: setView, filtersOn: filtersOn, filterWords: filterWords, SORTS: SORTS, SHORT: SHORT, QUALITIES: QUALITIES, RATINGS: RATINGS, YEARS: YEARS, cap: cap,
    loadKnown: loadKnown, lookUp: lookUp, info: info, facts: facts2, score: score, imdb: imdb, tomato: tomato, genres: genres, picture: picture, waiting: function () { return waiting.length; }, like: like, sameChannel: sameChannel };
})();
