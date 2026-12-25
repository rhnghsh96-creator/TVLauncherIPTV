/*
 * Search by description: "90s heist film", "funny French series", "short scary films from 2010 to 2020", "space films
 * rated over 8". The words are read here, on the TV: years, genres, languages, length, rating; whatever is left is
 * looked for in the stories. What the provider has comes from the lists already kept, and from one public list with the
 * same years and genres (JustWatch), whose stories cover titles not looked up yet.
 */
var Describe = (function () {
  var GENRES = [['Action', 'act', 'action', 'adventure'], ['Comedy', 'cmy', 'comedy', 'comedies', 'funny', 'hilarious', 'laugh'], ['Drama', 'drm', 'drama', 'dramas', 'emotional'], ['Thriller', 'trl', 'thriller', 'thrillers', 'tense', 'suspense', 'suspenseful'],
    ['Horror', 'hrr', 'horror', 'scary', 'creepy', 'frightening'], ['Science fiction', 'scf', 'sci-fi', 'scifi', 'science fiction', 'futuristic'], ['Crime', 'crm', 'crime', 'gangster', 'mafia', 'detective', 'murder'], ['Romance', 'rma', 'romance', 'romantic', 'love', 'romcom', 'rom-com'],
    ['Animation', 'ani', 'animation', 'animated', 'cartoon', 'cartoons', 'anime'], ['Documentary', 'doc', 'documentary', 'documentaries'], ['Family', 'fml', 'family', 'kids', 'children'], ['Fantasy', 'fnt', 'fantasy', 'magic'], ['War', 'war', 'war', 'wartime'],
    ['Western', 'wsn', 'western', 'westerns', 'cowboy'], ['History', 'hst', 'history', 'historical', 'period'], ['Music', 'msc', 'musical', 'musicals'], ['Sport', 'spt', 'sport', 'sports', 'football', 'boxing']];
  // Words for a subject, and the words a story uses for it. A subject that is also a genre word is kept in both.
  var SUBJECTS = { heist: ['heist', 'robber', 'rob ', 'robbing', 'thief', 'thieves', 'steal', 'bank job', 'vault'], space: ['space', 'astronaut', 'planet', 'galaxy', 'spaceship', 'mars'], spy: ['spy', 'spies', 'cia', 'mi6', 'secret agent', 'espionage'],
    zombie: ['zombie', 'undead'], vampire: ['vampire'], superhero: ['superhero', 'super hero', 'marvel', 'batman', 'superman', 'avengers', 'powers'], 'time travel': ['time travel', 'time machine', 'back in time', 'time loop', 'future self'], prison: ['prison', 'inmate', 'jail'],
    'serial killer': ['serial killer', 'killings'], court: ['court', 'lawyer', 'trial', 'jury'], christmas: ['christmas', 'santa'], shark: ['shark'], dinosaur: ['dinosaur', 'jurassic'], wedding: ['wedding', 'bride', 'marry'], robot: ['robot', 'android', 'artificial intelligence'],
    football: ['football', 'soccer'], boxing: ['boxer', 'boxing'], mafia: ['mafia', 'mob ', 'mobster', 'crime family', 'gangster'], gangster: ['gangster', 'mob ', 'mafia'], alien: ['alien', 'extraterrestrial'], school: ['school', 'student', 'teacher'], survival: ['surviv', 'stranded'], revenge: ['revenge', 'vengeance', 'avenge'],
    dog: ['dog ', 'dogs', 'puppy'], cooking: ['chef', 'cook', 'restaurant'], racing: ['racing', 'race car', 'racer'], pirate: ['pirate'], detective: ['detective', 'investigat'], 'true story': ['true story', 'real-life', 'real life', 'based on the'] };
  var SKIP = /^(a|an|the|film|films|movie|movies|series|show|shows|tv|about|with|and|or|of|in|from|to|on|some|something|good|great|best|new|old|that|is|are|me|find|watch|like|set|during|top|really|very|any|for|over|under|than|rated|above|based|based|please|i|want|my|its|where|who)$/;

  /** What the words ask for, or null when they describe nothing (a plain title). */
  function parse(text) {
    var t = ' ' + String(text || '').toLowerCase().replace(/[’']/g, '').replace(/[^\p{L}\p{N}.+ -]/gu, ' ').replace(/\s+/g, ' ').trim() + ' ', q = { from: 0, to: 0, genres: [], codes: [], keys: [], lang: '', kind: '', max: 0, min: 0, score: 0, words: [] }, signs = 0, m;
    function take(rx) { var x = rx.exec(t); if (x) { t = t.replace(x[0], ' '); signs++; } return x; }
    if ((m = take(/ (?:from |between )?((?:19|20)\d\d) ?(?:to|and|-) ?((?:19|20)\d\d) /))) { q.from = +m[1]; q.to = +m[2]; }
    else if ((m = take(/ (?:the )?((?:19|20)?\d)0s /))) { var d = Number(m[1]) * 10; if (d < 100) d += d < 30 ? 2000 : 1900; q.from = d; q.to = d + 9; }
    else if ((m = take(/ (?:since|after) ((?:19|20)\d\d) /))) { q.from = +m[1]; q.to = 2100; }
    else if ((m = take(/ before ((?:19|20)\d\d) /))) { q.from = 1900; q.to = +m[1] - 1; }
    else if ((m = take(/ (?:from |in )?((?:19|20)\d\d) /))) { q.from = q.to = +m[1]; }
    if ((m = take(/ (?:rated |imdb |over |above )+(\d(?:\.\d)?)(?: and up| or more|\+)? /))) q.score = +m[1];
    if ((m = take(/ (?:under|less than|max) (\d{2,3}) ?(?:min|mins|minutes|m) /))) q.max = +m[1];
    else if (take(/ (?:under|less than) (?:2|two) hours /)) q.max = 120;
    else if (take(/ short /)) q.max = 95;
    else if (take(/ (?:long|epic) /)) q.min = 150;
    if (/ (series|show|shows|tv) /.test(t)) q.kind = 'series'; else if (/ (film|films|movie|movies) /.test(t)) q.kind = 'films';
    ['english', 'hindi', 'bengali', 'tamil', 'telugu', 'malayalam', 'punjabi', 'spanish', 'french', 'german', 'italian', 'korean', 'japanese', 'chinese', 'turkish', 'polish'].forEach(function (l) { if (t.indexOf(' ' + l + ' ') >= 0) { q.lang = l; t = t.replace(' ' + l + ' ', ' '); signs++; } });
    Object.keys(SUBJECTS).forEach(function (s) { var r = new RegExp(' ' + s + '(?:e?s)? '); if (r.test(t)) { q.keys.push(SUBJECTS[s]); q.words.push(s); t = t.replace(r, function (x) { return / (mafia|gangster|detective|football|boxing)/.test(x) ? x : ' '; }); signs++; } });
    GENRES.forEach(function (g) { g.slice(2).forEach(function (w) { if (t.indexOf(' ' + w + ' ') >= 0) { if (q.genres.indexOf(g[0]) < 0) { q.genres.push(g[0]); q.codes.push(g[1]); signs++; } t = t.replace(' ' + w + ' ', ' '); } }); });
    t.trim().split(' ').forEach(function (w) { if (w.length > 2 && !SKIP.test(w)) { q.keys.push([w]); q.words.push(w); } });
    // A plain title has at most one such word in it ("The War", "Funny Girl"): two make a description, or one with "film" or "series".
    return signs >= 2 || (signs === 1 && (q.kind || q.from || q.max || q.min || q.score)) ? q : null;
  }

  function told(story, keys) { var s = ' ' + String(story || '').toLowerCase() + ' '; return keys.every(function (k) { return k.some(function (w) { return s.indexOf(w) >= 0; }); }); }

  /** The words back, tidied: "Crime · 1990s · about heist". */
  function said(q) {
    var y = !q.from ? '' : q.to - q.from === 9 && q.from % 10 === 0 ? q.from + 's' : q.to >= 2100 ? 'since ' + q.from : q.from <= 1900 ? 'before ' + (q.to + 1) : q.from === q.to ? String(q.from) : q.from + ' to ' + q.to;
    return [q.genres.join(', '), y, q.lang ? Library.cap(q.lang) : '', q.max ? 'under ' + q.max + ' min' : '', q.min ? 'long' : '', q.score ? 'IMDb ' + q.score + ' and up' : '', q.words.length ? 'about ' + q.words.join(' and ') : ''].filter(Boolean).join('  ·  ');
  }

  function fits(x, q, k, story) {
    var f = Library.of(x), y = f.year || (k && k.y) || 0, g = Library.genres(x);
    if (q.kind && f.kind !== q.kind) return false;
    if (q.from && !(y >= q.from && y <= q.to)) return false;
    if (q.lang && f.lang !== q.lang) return false;
    if (!q.genres.every(function (n) { return g.indexOf(n) >= 0; })) return false;
    if (q.max && !(k && k.m && k.m <= q.max)) return false;
    if (q.min && !(k && k.m >= q.min)) return false;
    if (q.score && Library.score(x) < q.score) return false;
    return !q.keys.length || told(x.name + ' ' + (x.plot || '') + ' ' + ((k && k.s) || '') + ' ' + (story || ''), q.keys);
  }

  /** Finds them: `each` gets the list so far, best rated first, then the whole of it is resolved. */
  function find(q, each) {
    var have = {}, out = [];
    function add(x, story, t) {
      var id = Library.of(x).kind + Library.of(x).id;
      if (have[id] || Library.shut(x.category_id, Library.of(x).kind)) return;
      var k = Library.info(x) || (t ? { y: t.year, m: t.runtime, s: t.desc } : null);
      if (t ? (q.kind && Library.of(x).kind !== q.kind) || (q.lang && Library.of(x).lang !== q.lang) || (q.score && t.imdb < q.score) || (q.max && !(t.runtime && t.runtime <= q.max)) || (q.min && t.runtime < q.min) || (q.keys.length && !told(t.title + ' ' + t.desc + ' ' + ((k && k.s) || ''), q.keys)) : !fits(x, q, k, story)) return;
      have[id] = true;
      out.push([t ? t.imdb || Library.score(x) : Library.score(x), x]);
    }
    function list() { return out.sort(function (a, b) { return b[0] - a[0]; }).map(function (o) { return o[1]; }); }
    Library.shown('films').concat(Library.shown('series')).forEach(function (x) { add(x); });
    if (each) each(list());
    if (!q.genres.length && !q.from) return Promise.resolve(list());
    var cc = Profile.country(), f = [q.codes.length ? 'genres: ["' + q.codes.join('", "') + '"]' : '', q.from ? 'releaseYear: {min: ' + Math.max(1900, q.from) + ', max: ' + Math.min(new Date().getFullYear() + 1, q.to) + '}' : '', q.kind ? 'objectTypes: [' + (q.kind === 'films' ? 'MOVIE' : 'SHOW') + ']' : ''].filter(Boolean).join(', ');
    return [0, 100, 200, 300].reduce(function (p, at) {
      return p.then(function (go) {
        if (go === false) return false;
        return Encore.page('sortBy: POPULAR, filter: {' + f + '}', cc, at).then(function (items) {
          Encore.onProvider(items.filter(function (t) { return q.codes.every(function (c) { return t.genres.indexOf(c) >= 0; }); })).forEach(function (h) { add(h.x, '', h.t); });
          if (each) each(list());
          return items.length === 100;
        });
      });
    }, Promise.resolve(true)).catch(function () { }).then(list);
  }

  return { parse: parse, find: find, said: said };
})();
