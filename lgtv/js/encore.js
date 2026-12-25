/*
 * Encore inside Stage: what is worth watching, from public lists (JustWatch's popularity and rating lists, as the
 * Fire TV app uses), shown only where the viewer's own provider has the title. So every row is playable.
 *
 * Lists are small (title, year, scores, art) and kept six hours. Matching is by the title's identity (the name
 * without a provider's prefixes, tags and year), checked against the year when the provider names one.
 */
var Encore = (function () {
  var API = 'https://apis.justwatch.com/graphql', IMG = 'https://images.justwatch.com';
  var NODE = ' { edges { node { id objectType content(country: %C, language: "en") { title originalReleaseYear runtime shortDescription posterUrl backdrops(profile: S1440, format: WEBP) { backdropUrl } scoring { tomatoMeter imdbScore imdbVotes } genres { shortName } } } } }';

  // key, title, what it is, the list's filter, group
  var LISTS = [
    ['audience', 'Audience favourites', 'Films rated 8 and up on IMDb', 'sortBy: POPULAR, filter: {objectTypes: [MOVIE], imdbScore: {min: 8}}', 'smart'],
    ['binge', 'Binge-worthy series', 'Series rated 8 and up on IMDb', 'sortBy: POPULAR, filter: {objectTypes: [SHOW], imdbScore: {min: 8}}', 'smart'],
    ['top_m', 'Popular films right now', 'What people are watching this week', 'sortBy: POPULAR, filter: {objectTypes: [MOVIE]}', 'smart'],
    ['top_s', 'Popular series right now', 'What people are watching this week', 'sortBy: POPULAR, filter: {objectTypes: [SHOW]}', 'smart'],
    ['imdb_m', 'IMDb Top 1000 films', 'The highest rated films on IMDb', 'sortBy: IMDB_SCORE, filter: {objectTypes: [MOVIE], imdbVotes: {min: 100000}}', 'smart'],
    ['imdb_s', 'IMDb Top 1000 series', 'The highest rated series on IMDb', 'sortBy: IMDB_SCORE, filter: {objectTypes: [SHOW], imdbVotes: {min: 40000}}', 'smart'],
    ['rt_m', 'Rotten Tomatoes best films', '95% and up on the Tomatometer', 'sortBy: IMDB_SCORE, filter: {objectTypes: [MOVIE], tomatoMeter: {min: 95}, imdbVotes: {min: 50000}}', 'smart'],
    ['cinema', 'In cinemas, already here', 'Popular in cinemas now', 'sortBy: POPULAR, filter: {monetizationTypes: [CINEMA], objectTypes: [MOVIE]}', 'smart'],
    ['funny', 'Something funny', 'Comedies rated 6.8 and up', 'sortBy: POPULAR, filter: {genres: ["cmy"], imdbScore: {min: 6.8}}', 'mood'],
    ['short', 'Something short', 'Films under 95 minutes, rated 6.5 and up', 'sortBy: POPULAR, filter: {objectTypes: [MOVIE], runtime: {max: 95}, imdbScore: {min: 6.5}}', 'mood'],
    ['family', 'For all of us', 'Rated G or PG, 6.8 and up', 'sortBy: POPULAR, filter: {ageCertifications: ["G", "PG", "TV-G", "TV-PG"], imdbScore: {min: 6.8}}', 'mood'],
    ['edge', 'Edge of the seat', 'Thrillers and action, 7 and up', 'sortBy: POPULAR, filter: {genres: ["trl", "act"], imdbScore: {min: 7}}', 'mood'],
    ['date', 'Date night', 'Romance films', 'sortBy: POPULAR, filter: {objectTypes: [MOVIE], genres: ["rma"]}', 'mood'],
    ['mind', 'Mind-benders', 'Sci-fi and thrillers rated 7 and up', 'sortBy: POPULAR, filter: {genres: ["scf", "trl"], imdbScore: {min: 7}}', 'mood'],
    ['epic', 'Long and epic', 'Films of two and a half hours or more', 'sortBy: POPULAR, filter: {objectTypes: [MOVIE], runtime: {min: 150}}', 'mood'],
    ['quick', 'Quick episodes', 'Comedy series, 30 minutes or less', 'sortBy: POPULAR, filter: {objectTypes: [SHOW], runtime: {max: 30}, genres: ["cmy"]}', 'mood'],
    ['g_act', 'Action', '', 'sortBy: POPULAR, filter: {genres: ["act"]}', 'genre'],
    ['g_cmy', 'Comedy', '', 'sortBy: POPULAR, filter: {genres: ["cmy"]}', 'genre'],
    ['g_drm', 'Drama', '', 'sortBy: POPULAR, filter: {genres: ["drm"]}', 'genre'],
    ['g_trl', 'Thriller', '', 'sortBy: POPULAR, filter: {genres: ["trl"]}', 'genre'],
    ['g_scf', 'Science fiction', '', 'sortBy: POPULAR, filter: {genres: ["scf"]}', 'genre'],
    ['g_hrr', 'Horror', '', 'sortBy: POPULAR, filter: {genres: ["hrr"]}', 'genre'],
    ['g_ani', 'Animation', '', 'sortBy: POPULAR, filter: {genres: ["ani"]}', 'genre'],
    ['g_doc', 'Documentary', '', 'sortBy: POPULAR, filter: {genres: ["doc"]}', 'genre'],
    ['g_crm', 'Crime', '', 'sortBy: POPULAR, filter: {genres: ["crm"]}', 'genre'],
    ['g_fml', 'Family', '', 'sortBy: POPULAR, filter: {genres: ["fml"]}', 'genre'],
    ['k_shows', 'Family series', 'Series for all ages', 'sortBy: POPULAR, filter: {objectTypes: [SHOW], genres: ["fml"]}', 'kid'],
    ['k_movies', 'Family film night', 'Films rated U or G', 'sortBy: POPULAR, filter: {objectTypes: [MOVIE], ageCertifications: ["U", "G", "TV-G"]}', 'kid']
  ];

  function post(query, timeoutMs) {
    return new Promise(function (resolve, reject) {
      var x = new XMLHttpRequest();
      x.open('POST', API, true);
      x.setRequestHeader('Content-Type', 'application/json');
      x.timeout = timeoutMs || 15000;
      x.onload = function () { try { resolve(JSON.parse(x.responseText)); } catch (e) { reject(e); } };
      x.onerror = function () { reject(new Error('offline')); };
      x.ontimeout = function () { reject(new Error('slow')); };
      x.send(JSON.stringify({ query: query }));
    });
  }

  function parse(edges) {
    var out = [];
    (edges || []).forEach(function (e) {
      var n = e.node, c = n && n.content;
      if (!c || !c.title) return;
      var sc = c.scoring || {};
      out.push({ id: n.id, kind: n.objectType === 'SHOW' ? 'series' : 'film', title: c.title, year: c.originalReleaseYear || 0, runtime: c.runtime || 0,
        desc: c.shortDescription || '', imdb: sc.imdbScore || 0, votes: sc.imdbVotes || 0, rt: sc.tomatoMeter || 0,
        poster: c.posterUrl ? IMG + c.posterUrl.replace('{profile}', 's332').replace('{format}', 'webp') : '',
        backdrop: c.backdrops && c.backdrops[0] ? IMG + c.backdrops[0].backdropUrl : '',
        genres: (c.genres || []).map(function (g) { return g.shortName; }) });
    });
    return out;
  }

  /** One list for a country, from the cache (six hours) or the network. Resolves with [] when neither answers. */
  function list(key, country) {
    var def = LISTS.filter(function (l) { return l[0] === key; })[0];
    if (!def) return Promise.resolve([]);
    var ck = 'jw2:' + country + ':' + key;
    return Cache.get(ck).then(function (c) {
      if (c && Date.now() - c.at < 6 * 3600000) return c.value;
      var q = 'query { l: popularTitles(country: ' + country + ', first: 100, ' + def[3] + ')' + NODE.replace('%C', country) + ' }';
      return post(q).then(function (r) {
        var items = parse(r && r.data && r.data.l && r.data.l.edges);
        if (items.length) Cache.set(ck, items);
        return items.length ? items : (c ? c.value : []);
      }).catch(function () { return c ? c.value : []; });
    });
  }

  /** One hundred of a public list described by `args`, from `at` on. */
  function page(args, country, at) {
    return post('query { l: popularTitles(country: ' + country + ', first: 100, offset: ' + at + ', ' + args + ')' + NODE.replace('%C', country) + ' }').then(function (r) { return parse(r && r.data && r.data.l && r.data.l.edges); });
  }

  // ---- awards, from Wikidata: every winner with its year ----
  var AWARDS = [['Q102427', 'Oscar, Best Picture', 'film'], ['Q139184', 'BAFTA, Best Film', 'film'], ['Q1011509', 'Golden Globe, Drama', 'film'], ['Q179808', 'Palme d\'Or, Cannes', 'film'], ['Q989438', 'Emmy, Drama Series', 'series'], ['Q2110156', 'Emmy, Comedy Series', 'series']];
  /** Resolves [{x, t, kind, key, won}] for the winners the provider has, the newest first; and how many there are in all. */
  function winners(id) {
    var a = AWARDS.filter(function (w) { return w[0] === id; })[0], ck = 'award1:' + id;
    function fit(l) {
      var used = {}, got = [];
      l.forEach(function (w) {
        var x = match({ kind: a[2], title: w[0], year: a[2] === 'film' ? w[2] : 0 }), k = x && (a[2] === 'film' ? 'film:' + x.stream_id : 'series:' + x.series_id);
        if (x && !used[k]) { used[k] = 1; got.push({ x: x, t: null, kind: a[2], key: k, won: a[2] === 'film' ? w[2] : w[1] }); }
      });
      return { list: got, all: l.length };
    }
    return Cache.get(ck).then(function (c) {
      if (c && Date.now() - c.at < 30 * 86400000) return fit(c.value);
      var q = 'SELECT ?f ?fLabel (MAX(YEAR(?t)) AS ?y) (MIN(YEAR(?r)) AS ?ry) WHERE { ?f p:P166 ?s. ?s ps:P166 wd:' + id + '. ?f wdt:P345 ?i. FILTER(STRSTARTS(?i,"tt")) OPTIONAL { ?s pq:P585 ?t } OPTIONAL { ?f wdt:P577|wdt:P580 ?r } SERVICE wikibase:label { bd:serviceParam wikibase:language "en,mul" } } GROUP BY ?f ?fLabel';
      return new Promise(function (ok, no) {
        var h = new XMLHttpRequest();
        h.open('GET', 'https://query.wikidata.org/sparql?format=json&query=' + encodeURIComponent(q), true); h.timeout = 25000;
        h.onload = function () { try { ok(JSON.parse(h.responseText).results.bindings); } catch (e) { no(e); } };
        h.onerror = h.ontimeout = function () { no(new Error('offline')); };
        h.send();
      }).then(function (rows) {
        var l = rows.map(function (b) { var ry = b.ry ? Number(b.ry.value) : 0; return [b.fLabel.value, b.y ? Number(b.y.value) : ry, ry]; }).filter(function (w) { return !/^Q\d+$/.test(w[0]) && (w[1] || w[2]); });
        l.sort(function (p, r) { return (a[2] === 'film' ? r[2] - p[2] : r[1] - p[1]); });
        if (l.length) Cache.set(ck, l);
        return fit(l);
      }).catch(function () { return c ? fit(c.value) : { list: [], all: 0 }; });
    });
  }

  /** As list(), but going on down the public list until the provider has 60 of it (or 500 have been read). */
  function deep(key, country, each) {
    var def = LISTS.filter(function (l) { return l[0] === key; })[0], ck = 'deep1:' + country + ':' + key, items = [];
    return Cache.get(ck).then(function (c) {
      if (c && Date.now() - c.at < 12 * 3600000) return c.value;
      return (function more(at) {
        return post('query { l: popularTitles(country: ' + country + ', first: 100, offset: ' + at + ', ' + def[3] + ')' + NODE.replace('%C', country) + ' }').then(function (r) {
          var got = parse(r && r.data && r.data.l && r.data.l.edges);
          items = items.concat(got);
          if (each) each(items);
          if (got.length < 100 || at >= 400 || onProvider(items).length >= 60) { if (items.length) Cache.set(ck, items); return items; }
          return more(at + 100);
        });
      })(0).catch(function () { return items.length ? items : c ? c.value : []; });
    });
  }

  /**
   * The hundred best of a kind that the provider has, in order. by: 'imdb', 'rt' or 'pop'; genre: a key like "act", or ''.
   * Goes down the public list a hundred at a time until it has them (or has read 700); kept a day.
   */
  function top(kind, by, genre, country, each) {
    var ck = 'top2:' + [country, kind, by, genre].join(':'), rows = [], used = {};
    var votes = kind === 'film' ? (genre ? 25000 : 100000) : (genre ? 8000 : 30000);
    var f = 'objectTypes: [' + (kind === 'film' ? 'MOVIE' : 'SHOW') + ']' + (genre ? ', genres: ["' + genre + '"]' : '') + (by === 'pop' ? '' : ', imdbVotes: {min: ' + votes + '}') + (by === 'rt' ? ', tomatoMeter: {min: 88}' : '');
    function pick(items) {
      var l = items.slice();
      if (by === 'rt') l.sort(function (a, b) { return b.rt - a.rt || b.imdb - a.imdb; });
      used = {}; rows = [];
      onProvider(l).forEach(function (p) { var id = Xtream.identity(p.x.name) + p.kind; if (!used[id]) { used[id] = 1; rows.push(p); } });
      return rows.slice(0, 100);
    }
    return Cache.get(ck).then(function (c) {
      if (c && Date.now() - c.at < 24 * 3600000) return pick(c.value);
      var items = [];
      return (function more(at) {
        return post('query { l: popularTitles(country: ' + country + ', first: 100, offset: ' + at + ', sortBy: ' + (by === 'pop' ? 'POPULAR' : 'IMDB_SCORE') + ', filter: {' + f + '})' + NODE.replace('%C', country) + ' }').then(function (r) {
          var got = parse(r && r.data && r.data.l && r.data.l.edges);
          items = items.concat(got);
          var l = pick(items);
          if (each) each(l);
          if (got.length < 100 || at >= 600 || (l.length >= 100 && by !== 'rt')) { if (items.length) Cache.set(ck, items); return l; }
          return more(at + 100);
        });
      })(0).catch(function () { return items.length ? pick(items) : c ? pick(c.value) : []; });
    });
  }

  // ---- matching public titles to the provider's catalogue ----
  var index = null;

  function build(data) {
    index = { film: {}, series: {} };
    function put(map, x) {
      var id = Xtream.identity(x.name);
      if (!id) return;
      (map[id] = map[id] || []).push(x);
    }
    data.films.forEach(function (x) { put(index.film, x); });
    data.series.forEach(function (x) { put(index.series, x); });
  }

  function yearIn(name) { var m = String(name || '').match(/\((19|20)\d\d\)/); return m ? Number(m[0].slice(1, 5)) : 0; }

  /** The provider's copy of a public title, or null: the best of the copies (a poster, mp4 before mkv, a year that fits). */
  function match(t) {
    if (!index) return null;
    var cands = index[t.kind][Xtream.identity(t.title)] || [];
    if (!cands.length) return null;
    var fit = cands.filter(function (x) { var y = yearIn(x.name) || Number(UI.year(x)) || 0; return !y || !t.year || Math.abs(y - t.year) <= 1; });
    if (!fit.length) return null;
    fit.sort(function (a, b) {
      var sa = (a.stream_icon || a.cover ? 2 : 0) + (a.container_extension === 'mp4' ? 1 : 0), sb = (b.stream_icon || b.cover ? 2 : 0) + (b.container_extension === 'mp4' ? 1 : 0);
      return sb - sa;
    });
    return fit[0];
  }

  /** The titles of a list that the provider has: [{x, t}] with the provider's entry and the public one. */
  function onProvider(items, seenKeys) {
    var out = [], used = {};
    items.forEach(function (t) {
      var x = match(t);
      if (!x) return;
      var key = (t.kind === 'film' ? 'film:' + x.stream_id : 'series:' + x.series_id);
      if (used[key] || (seenKeys && seenKeys[key])) return;
      used[key] = true;
      out.push({ x: x, t: t, kind: t.kind, key: key });
    });
    return out;
  }

  function facts(t) {
    return [t.year || '', t.imdb ? 'IMDb ' + t.imdb.toFixed(1) : '', t.rt ? 'RT ' + t.rt + '%' : ''].filter(Boolean).join('  ·  ');
  }

  return { LISTS: LISTS, post: post, top: top, deep: deep, page: page, AWARDS: AWARDS, winners: winners, list: list, build: build, match: match, onProvider: onProvider, facts: facts };
})();
