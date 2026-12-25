/*
 * What the app keeps on the TV: the account, favourites, where each film or episode was left, and recently
 * watched channels. All in this app's own storage; nothing leaves the TV.
 */
var Store = (function () {
  // Everything but the account belongs to the person watching; the first profile's keys have no name in them.
  var SHARED = { account: 1, profiles: 1, who: 1, failures: 1, refreshHours: 1, pin: 1, oskey: 1, altFrom: 1, altWins: 1, failing: 1, updateAt: 1, autoUpdate: 1 };
  function name(k) { var w = SHARED[k] ? '' : (localStorage.getItem('stage.whoId') || ''); return 'stage.' + (w && w !== 'main' ? w + '.' : '') + k; }
  function get(k, d) {
    try { var v = JSON.parse(localStorage.getItem(name(k))); return v == null ? d : v; } catch (e) { return d; }
  }
  function set(k, v) {
    try { localStorage.setItem(name(k), JSON.stringify(v)); } catch (e) { /* full: the oldest places go first, below */ }
  }

  return {
    account: function () { return get('account', null); },
    setAccount: function (a) { if (a) set('account', a); else localStorage.removeItem('stage.account'); },

    /** Favourites: "live:123", "film:45", "series:67". */
    favs: function () { return get('favs', []); },
    isFav: function (key) { return get('favs', []).indexOf(key) >= 0; },
    toggleFav: function (key) {
      var f = get('favs', []), i = f.indexOf(key);
      if (i >= 0) f.splice(i, 1); else f.unshift(key);
      set('favs', f);
      return i < 0;
    },

    /**
     * Where a film or episode was left: {key, pos, dur, at, name, sub, poster, open}. Watched to 93% counts as
     * finished and leaves Continue Watching. At most 40 are kept, newest first.
     */
    places: function () { return get('places', []); },
    place: function (key) { return get('places', []).filter(function (p) { return p.key === key; })[0] || null; },
    savePlace: function (p) {
      var all = get('places', []).filter(function (x) { return x.key !== p.key; });
      p.at = Date.now();
      p.done = p.dur > 0 && p.pos > p.dur * 0.93;
      all.unshift(p);
      set('places', all.slice(0, 40));
    },
    /**
     * Continue Watching: what was left part way, and the next episode of a series whose last one was finished (`up`).
     * A series shows once, where its newest episode stands.
     */
    unfinished: function () {
      var had = {}, me = this;
      return get('places', []).map(function (p) {
        var s = p.open && p.open.series;
        if (s && had[s]) return null;
        if (!p.done) { if (p.pos <= 60) return null; if (s) had[s] = true; return p; }
        if (!s) return null;
        had[s] = true;
        var n = p.nx;
        if (!n || me.watched(n.key)) return null;
        return { key: n.key, id: n.id, ext: n.ext, kind: 'episode', name: p.name, sub: n.sub, poster: p.poster, open: n.open, pos: 0, dur: 0, at: p.at, up: p.key };
      }).filter(Boolean);
    },
    /** Moves a favourite among its own kind: -1 earlier, 1 later, 0 to the front. */
    moveFav: function (key, step) {
      var f = get('favs', []), kind = key.split(':')[0] + ':', mine = f.filter(function (k) { return k.indexOf(kind) === 0; }), i = mine.indexOf(key);
      if (i < 0) return;
      mine.splice(i, 1);
      mine.splice(step ? Math.max(0, Math.min(mine.length, i + step)) : 0, 0, key);
      set('favs', f.map(function (k) { return k.indexOf(kind) === 0 ? mine.shift() : k; }));
    },
    /** Channels that wouldn't play in the last twelve hours; one that plays again is taken off. */
    failing: function (id) { var t = get('failing', {})[id]; return !!t && Date.now() - t < 12 * 3600000; },
    setFailing: function (id, on) {
      var d = get('failing', {}), out = {};
      if (!on && !d[id]) return;
      Object.keys(d).forEach(function (k) { if (Date.now() - d[k] < 12 * 3600000) out[k] = d[k]; });
      if (on) out[id] = Date.now(); else delete out[id];
      set('failing', out);
    },

    dropPlace: function (key) { set('places', get('places', []).filter(function (p) { return p.key !== key; })); },
    /** Likes: 1 liked, -1 not for me, 0 neither. */
    liked: function (key) { return get('likes', {})[key] || 0; },
    like: function (key, v) { var l = get('likes', {}); if (v) l[key] = v; else delete l[key]; set('likes', l); },
    /** Watched to the end, or marked so by hand (a series: "series:12"). */
    watched: function (key) { var p = this.place(key); return !!(p && p.done) || get('watched', []).indexOf(key) >= 0; },
    /** As watched(), for going through a whole library: the list is read once a second at most. */
    watchedFast: (function () { var at = 0, set = {}; return function (key) { if (Date.now() - at > 1000) { at = Date.now(); set = {}; get('watched', []).forEach(function (k) { set[k] = 1; }); get('places', []).forEach(function (p) { if (p.done) set[p.key] = 1; }); } return !!set[key]; }; })(),
    setWatched: function (key, on) {
      set('watched', get('watched', []).filter(function (k) { return k !== key; }).concat(on ? [key] : []).slice(-2000));
      if (!on) { var p = this.place(key); if (p && p.done) this.dropPlace(key); }
      else this.dropPlace(key);
    },

    /** The last channels played, newest first (at most 12). */
    recentLive: function () { return get('recentLive', []); },
    addRecentLive: function (id) {
      var r = get('recentLive', []).filter(function (x) { return x !== id; });
      r.unshift(id);
      set('recentLive', r.slice(0, 12));
    },

    get: get, set: set
  };
})();
