/*
 * Stage for LG webOS: films, series and live channels from the viewer's own IPTV provider, with Encore (what is
 * worth watching, from public lists, shown only where the provider has it).
 *
 * Screens: a welcome while the catalogue loads · Home (a hero of picks, Jump To, Continue Watching, favourites,
 * new this week) · Encore · Live TV · Films · Series · Search · Settings. A page for each film and series.
 * Back goes back; on Home it asks before leaving. The catalogue is kept on the TV and refreshed behind the screen.
 */
(function () {
  var h = UI.h, toast = UI.toast, year = UI.year, rating = UI.rating, added = UI.added;
  var app = document.getElementById('app');
  var data = { live: [], liveCats: [], films: [], filmCats: [], series: [], seriesCats: [], at: 0 };
  var stack = [];              // screens to go back to: functions that draw them
  var tab = 'home';
  var PAGE = 120;              // tiles drawn at once in a grid; more as the selector nears the end
  var heroPicks = [], heroAt = 0;

  var SCROLLERS = '.strip, .grid-wrap, .body, .episodes, .side, .chips, .page-words';

  /** Where the viewer is on this screen: the selected element (by place and words) and how far each part is scrolled. */
  function spot() {
    var cur = Nav.current(), all = Array.prototype.slice.call(app.querySelectorAll('.f'));
    return { at: all.indexOf(cur), words: cur ? cur.textContent : '', id: (cur && cur.dataset.id) || '', of: all.length,
      scrolls: Array.prototype.map.call(app.querySelectorAll(SCROLLERS), function (e) { return [e.scrollLeft, e.scrollTop]; }) };
  }

  /** Back to that spot on the screen just drawn again. A long grid draws as many pages as the spot needs. */
  function toSpot(sp) {
    if (!sp || sp.at < 0) return;
    var grid = app.querySelector('.grid');
    while (grid && grid._more && app.querySelectorAll('.f').length < sp.of && grid._more()) { }
    var all = Array.prototype.slice.call(app.querySelectorAll('.f')), el = all[sp.at];
    function same(e) { return sp.id ? e.dataset.id === sp.id : e.textContent === sp.words; }
    if (!el || !same(el)) {                            // the page changed a little: the same thing, nearest to the old place
      var best = null;
      all.forEach(function (e, i) { if (same(e) && (best === null || Math.abs(i - sp.at) < Math.abs(best - sp.at))) best = i; });
      el = best === null ? null : all[best];
    }
    if (el) Array.prototype.forEach.call(app.querySelectorAll(SCROLLERS), function (e, i) { if (sp.scrolls[i]) { e.scrollLeft = sp.scrolls[i][0]; e.scrollTop = sp.scrolls[i][1]; } });
    if (el) { Nav.focus(el); pending = null; }
    else pending = { spot: sp, keys: keysPressed, draw: app._draw };   // rows still to come: see settle()
  }

  var pending = null, keysPressed = 0;

  /** More of a page has been drawn: back to the spot that was waiting for it, unless the viewer has moved since. */
  function settle() {
    if (!pending) return;
    if (pending.keys !== keysPressed || pending.draw !== app._draw) { pending = null; return; }
    toSpot(pending.spot);
  }

  function go(draw, keepBack) {
    if (!keepBack && app._draw) stack.push({ draw: app._draw, spot: spot() });
    app._draw = draw;
    draw();
  }

  function back() {
    if (Player.open()) return;
    var prev = stack.pop();
    if (prev) { app._draw = prev.draw; prev.draw(); toSpot(prev.spot); return; }
    // Deep in a page, Back goes to its top first; once more leaves it.
    var body = app.querySelector('.body'), wrap = app.querySelector('.grid-wrap'), now = app.querySelector('.tab.current');
    if (now && Nav.current() !== now && ((body && body.scrollTop > 500) || (wrap && wrap.scrollTop > 500))) {
      [body, wrap].forEach(function (e) { if (e) e.scrollTop = 0; });
      Nav.focus(now);
      return;
    }
    if (tab !== 'home') { tab = 'home'; go(home, true); return; }
    askLeave();
  }

  function byId(list, field, id) {
    id = String(id);
    for (var i = 0; i < list.length; i++) if (String(list[i][field]) === id) return list[i];
    return null;
  }

  function openTab(name, draw) { tab = name; stack = []; app._draw = null; go(draw || DRAW[name], true); }

  function plainName(name) { return String(name || '').replace(/\s*\((19|20)\d\d\)\s*$/, ''); }

  // ---- sign in -----------------------------------------------------------------------------------------

  function signIn(words) {
    stack = [];
    app._draw = signIn;
    app.innerHTML = '';
    var s = h('div', 'signin');
    s.appendChild(h('div', 'brand', 'Stage'));
    s.appendChild(h('div', 'lede', 'Sign in with the details from your IPTV provider (Xtream Codes).'));
    var server = field('Server', 'http://example.com:8080', 'text');
    var user = field('Username', '', 'text');
    var pass = field('Password', '', 'password');
    [server, user, pass].forEach(function (f) { s.appendChild(f.box); });
    var btn = UI.btn('Sign in', 'primary', function () {
      btn.textContent = 'Signing in…';
      Xtream.signIn(server.input.value, user.input.value, pass.input.value).then(function (a) {
        Store.setAccount(a);
        Player.setLimits({ oneConnection: a.maxConnections === 1, formats: a.formats });
        start(true);
      }).catch(function (e) {
        btn.textContent = 'Sign in';
        err.textContent = e.message;
      });
    });
    var line = h('div', 'acts'); line.appendChild(btn);
    if (Phone.able()) line.appendChild(UI.btn('Type on your phone', '', function () {
      Phone.ask('Sign in to Stage', [{ label: 'Server', hint: 'http://example.com:8080' }, { label: 'Username' }, { label: 'Password', secret: true }], function (v) { server.input.value = v[0]; user.input.value = v[1]; pass.input.value = v[2]; Nav.focus(btn); btn._onOk(btn); });
    }));
    s.appendChild(line);
    var err = h('div', 'err', words || '');
    s.appendChild(err);
    s.appendChild(h('div', 'note', 'Stage comes with no channels or accounts. Your details stay on this TV.'));
    app.appendChild(s);
    Nav.screen(app, server.input);
  }

  function field(label, placeholder, type, value) {
    var box = h('label', 'field');
    box.appendChild(h('span', '', label));
    var input = h('input');
    input.type = type;
    input.placeholder = placeholder;
    if (value) input.value = value;
    input.autocomplete = 'off';
    input.spellcheck = false;
    input.setAttribute('autocapitalize', 'off');
    Nav.make(input, function () { input.focus(); });
    box.appendChild(input);
    return { box: box, input: input };
  }

  // ---- the welcome, and loading the catalogue ------------------------------------------------------

  var welcomeEl = null, welcomeAt = 0;

  function welcome() {
    welcomeEl = h('div', 'welcome');
    var going = Store.unfinished()[0];
    var art = going && going.poster ? going.poster : '';
    var pic = h('div', 'welcome-art');
    if (art) UI.backdrop(pic, art);
    welcomeEl.appendChild(pic);
    welcomeEl.appendChild(h('div', 'welcome-shade'));
    var col = h('div', 'welcome-words');
    var brand = h('div', 'welcome-brand');
    brand.appendChild(h('div', 'welcome-mark'));
    brand.appendChild(h('span', '', 'STAGE'));
    col.appendChild(brand);
    var name = Profile.name();
    col.appendChild(h('div', 'welcome-hello', name ? 'Welcome back,' : 'Welcome back'));
    if (name) col.appendChild(h('div', 'welcome-name', name));
    col.appendChild(h('div', 'welcome-line', going ? 'Continue  ·  ' + going.name + (going.sub ? '  ·  ' + going.sub : '') : ''));
    var wx = h('div', 'welcome-wx', '');
    col.appendChild(wx);
    welcomeEl.appendChild(col);
    document.body.appendChild(welcomeEl);
    welcomeAt = Date.now();
    var place = Profile.place(), d = new Date();
    var day = d.toLocaleDateString([], { weekday: 'long', day: 'numeric', month: 'long' });
    wx.textContent = place ? day + '  ·  ' + place.name : day;
    if (place) Weather.now(place.lat, place.lon, Profile.unit()).then(function (w) {
      if (w) wx.textContent = w.temp + '°  ' + w.words + '  ·  ' + place.name + '  ·  ' + day;
    });
  }

  function welcomeDone() {
    if (!welcomeEl) return;
    var el = welcomeEl; welcomeEl = null;
    var wait = Math.max(0, 1400 - (Date.now() - welcomeAt));
    setTimeout(function () { el.classList.add('away'); setTimeout(function () { if (el.parentNode) el.parentNode.removeChild(el); }, 700); }, wait);
  }

  /** Start: the catalogue from the TV's own copy at once (refreshed behind the screen when old), else the network. */
  function start(fresh) {
    UI.setBase((Store.account() || {}).server);
    welcome();
    Library.loadKnown();
    Library.loadSounds();
    setTimeout(welcomeDone, 6000);                   // whatever happens, the welcome never stays
    Cache.get('catalogue').then(function (c) {
      var age = c ? Date.now() - c.at : Infinity;
      if (!fresh && c && c.value && c.value.films && age < 24 * 3600000) {
        data = c.value; data.at = c.at;
        ready();
        var hours = Store.get('refreshHours', 12);
        if (hours && age > hours * 3600000) loadAll(true);
      } else loadAll(false);
    });
  }

  function retry(fn, times) {
    return fn().catch(function (e) { if (times > 0) return new Promise(function (r) { setTimeout(r, 1500); }).then(function () { return retry(fn, times - 1); }); throw e; });
  }

  function loadAll(quiet) {
    if (!quiet) {
      app.innerHTML = '';
      var l = h('div', 'loading');
      l.appendChild(h('div', 'spinner'));
      l.appendChild(h('div', 'loading-words', 'Getting your channels, films and series…'));
      app.appendChild(l);
      Nav.screen(app);
    }
    var none = function () { return null; };           // a request that failed: not the same as an empty list
    var parts = [['liveCats', Xtream.liveCategories], ['filmCats', Xtream.filmCategories], ['seriesCats', Xtream.seriesCategories],
      ['live', Xtream.live], ['films', Xtream.films], ['series', Xtream.series]];
    Promise.all(parts.map(function (p) { return retry(p[1], 1).catch(none); })).then(function (r) {
      var got = { at: Date.now() }, missed = [], changed = false;
      parts.forEach(function (p, i) {
        var fresh = r[i], old = data[p[0]] || [];
        // A list that failed, or came back empty where there was one, never replaces the one the viewer has.
        if (!fresh || (!fresh.length && old.length)) { got[p[0]] = old; if (!fresh) missed.push(p[0]); return; }
        got[p[0]] = fresh;
        if (fresh.length !== old.length) changed = true;
      });
      if (!got.live.length && !got.films.length && !got.series.length) {
        if (quiet) return;
        welcomeDone();
        if (missed.length) cantLoad(); else signIn('Signed in, but the provider sent nothing. Check the server address, or try again later.');
        return;
      }
      data = got;
      if (!missed.length) Cache.set('catalogue', got);   // a half-filled catalogue is not kept: the next start asks again
      if (!quiet) { ready(); if (missed.length) toast('Some lists didn\'t load, so the last ones are shown. Settings has Refresh.', 5000); }
      else { prepare(); if (changed && tab === 'home' && !stack.length && !Player.open()) redraw(); }
    });
  }

  /** The provider didn't answer at all: the account is kept, and trying again is one press. */
  function cantLoad() {
    app.innerHTML = '';
    var l = h('div', 'loading');
    l.appendChild(h('div', 'loading-words', 'Can\'t reach your provider right now. Check the TV\'s internet connection.'));
    var acts = h('div', 'acts'); acts.style.justifyContent = 'center';
    var again = UI.btn('Try again', 'primary', function () { loadAll(false); });
    acts.appendChild(again);
    acts.appendChild(UI.btn('Sign in again', '', function () { signIn(); }));
    l.appendChild(acts);
    app.appendChild(l);
    app._draw = cantLoad;
    Nav.screen(app, again);
  }

  /** The catalogue in hand is new, or the viewer's choices changed: the lists are worked out again. */
  function prepare() {
    Library.set(data);
    Encore.build({ films: Library.shown('films'), series: Library.shown('series') });
    heroPicks = [];
  }

  var started = false;

  /** An app installed in LG's Developer Mode stops opening when that mode runs out: said five days before, once a day. */
  function devWarning() {
    var d = Profile.devUntil(), left = d ? Math.ceil((d - Date.now()) / 86400000) : 99, day = new Date().toDateString();
    if (left > 5 || left < 0 || Store.get('devSaid', '') === day) return;
    Store.set('devSaid', day);
    setTimeout(function () { toast('In ' + left + (left === 1 ? ' day' : ' days') + ' this TV stops opening Stage. Open LG\'s Developer Mode app and press Extend.', 12000); }, 3000);
  }

  function ready() {
    prepare();
    var on = Profile.kid() ? '' : Store.get('startOn', '');
    openTab('home', home);
    if (started) on = '';
    started = true;
    if (on === 'last') { var last = byId(Library.channels(), 'stream_id', Store.recentLive()[0]); if (last) playLive(last, Store.recentLive().map(function (i) { return byId(Library.channels(), 'stream_id', i); }).filter(Boolean)); }
    else if (on && DRAW[on]) openTab(on);
    devWarning();
    var hints = Store.get('hints', 0);
    if (hints < 3) { Store.set('hints', hints + 1); setTimeout(function () { if (tab === 'home' && !Player.on()) toast('Hold OK on anything for more', 5000); }, 6000); }
    welcomeDone();
    setTimeout(checkEpisodes, 15000);
    // Scores, genres and people for the whole library, slowly, so filters and search know them.
    setTimeout(function () { Library.lookUp(Library.shown('films').concat(Library.shown('series')), null, false, true); }, 25000);
  }

  // ---- the frame: tabs along the top, the viewer at the right ----------------------------------------

  var TABS = [['home', 'Home'], ['encore', 'Encore'], ['live', 'Live TV'], ['films', 'Films'], ['series', 'Series'], ['search', 'Search'], ['settings', 'Settings']];
  var DRAW = {};

  function clockWords() { return new Date().toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' }); }
  setInterval(function () { var t = app.querySelector('.time'); if (t) t.textContent = clockWords(); }, 10000);

  function frame(which) {
    app.innerHTML = '';
    UI.tidy();
    var top = h('div', 'tabs');
    top.appendChild(h('div', 'brand small', 'Stage'));
    var mine = null;
    TABS.forEach(function (t) {
      if (Profile.kid() && t[0] === 'settings') return;
      var b = Nav.make(h('div', 'tab' + (t[0] === which ? ' current' : ''), t[1]), function () { if (t[0] !== tab) openTab(t[0]); });
      if (t[0] === which) mine = b;
      top.appendChild(b);
    });
    var who = h('div', 'who');
    var face = h('div', 'face');
    face.style.backgroundColor = Profile.colour();
    if (Profile.face()) face.style.backgroundImage = 'url("' + Profile.face() + '")'; else face.textContent = (Profile.name() || 'S')[0].toUpperCase();
    who.appendChild(face);
    if (Profile.name()) who.appendChild(h('span', '', Profile.name()));
    Nav.make(who, whoMenu);
    var time = h('div', 'time', clockWords());
    top.appendChild(time);
    top.appendChild(who);
    app.appendChild(top);
    var body = h('div', 'body');
    app.appendChild(body);
    return { body: body, tab: mine };
  }

  // ---- tiles -------------------------------------------------------------------------------------------

  function sparePic(x) { var k = Library.info(x); return k && k.p ? Library.picture(k, 'p') : ''; }
  function filmTile(x, meta, spare) { spare = spare || sparePic(x); return UI.poster(x, 'film', meta || Library.facts(x), function () { go(function () { filmPage(x); }); }, spare); }
  function seriesTile(x, meta, spare) { spare = spare || sparePic(x); return UI.poster(x, 'series', meta || Library.facts(x), function () { go(function () { seriesPage(x); }); }, spare); }
  function channelTile(c, list) { return UI.channel(c, function () { playLive(c, list); }); }
  function pickTile(p) { return p.kind === 'film' ? filmTile(p.x, Encore.facts(p.t), p.t.poster) : seriesTile(p.x, Encore.facts(p.t), p.t.poster); }
  function favTile(v) { return v.kind === 'film' ? filmTile(v.x) : seriesTile(v.x); }

  /** Scores for the titles on this screen, looked up behind it and written under their pictures as they come. */
  function scoreLater(list) {
    Library.lookUp(list, function (x) {
      var id = (x.series_id != null ? 'series:' + x.series_id : 'film:' + x.stream_id);
      Array.prototype.forEach.call(app.querySelectorAll('.tile[data-id="' + id + '"] .meta'), function (m) { m.textContent = Library.facts(x); });
    }, true);
  }

  function seenKeys() {
    var k = {}, likes = Store.get('likes', {});
    Store.get('watched', []).forEach(function (w) { k[w] = true; });
    Object.keys(likes).forEach(function (l) { if (likes[l] < 0) k[l] = true; });
    Store.places().forEach(function (p) { if (p.done) { k[p.key] = true; if (p.open && p.open.series) k['series:' + p.open.series] = true; } });
    return k;
  }

  function byKey(k) {
    if (k.indexOf('film:') === 0) { var f = byId(data.films, 'stream_id', k.slice(5)); return f && { kind: 'film', x: f }; }
    if (k.indexOf('series:') === 0) { var t = byId(data.series, 'series_id', k.slice(7)); return t && { kind: 'series', x: t }; }
    return null;
  }

  function favTitles() {
    return Store.favs().map(function (k) {
      if (k.indexOf('film:') === 0) return { kind: 'film', x: byId(data.films, 'stream_id', k.slice(5)) };
      if (k.indexOf('series:') === 0) return { kind: 'series', x: byId(data.series, 'series_id', k.slice(7)) };
      return null;
    }).filter(function (v) { return v && v.x; });
  }

  // ---- Home ---------------------------------------------------------------------------------------------

  function home() {
    var f = frame('home');
    var body = f.body;
    if (heroVer !== Taste.version()) { heroVer = Taste.version(); heroPicks = []; }
    var heroBox = h('div', 'hero');
    body.appendChild(heroBox);
    drawHero(heroBox);

    var going = Store.unfinished().slice(0, 15);
    UI.row(body, 'Continue Watching', going, function (p) {
      var t = h('div', 'tile wide');
      t.dataset.id = 'going:' + p.key;
      t._x = { going: p };
      t.appendChild(UI.art(p.poster, 'art', UI.initials(p.name)));
      t.appendChild(h('div', 'name', UI.clean(p.name)));
      if (p.up) { t.appendChild(h('div', 'meta', 'Up next  ·  ' + p.sub)); return Nav.make(t, function () { resume(p); }); }
      var left = Math.max(0, Math.round((p.dur - p.pos) / 60));
      t.appendChild(h('div', 'meta', (p.sub ? p.sub + '  ·  ' : '') + (left >= 60 ? Math.floor(left / 60) + 'h ' + (left % 60) + 'm' : left + 'm') + ' left'));
      var bar = h('div', 'progress'); var fill = h('div'); fill.style.width = (100 * p.pos / p.dur) + '%'; bar.appendChild(fill); t.appendChild(bar);
      return Nav.make(t, function () { resume(p); });
    });

    UI.row(body, 'New Episodes', newEpisodes(), function (v) { return seriesTile(v.x, v.n + (v.n === 1 ? ' new episode' : ' new episodes')); });
    var favLive = Store.favs().filter(function (k) { return k.indexOf('live:') === 0; }).map(function (k) { return byId(data.live, 'stream_id', k.slice(5)); }).filter(Boolean);
    UI.row(body, 'Favourite Channels', favLive, function (c) { return channelTile(c, favLive); });
    var recent = Store.recentLive().map(function (id) { return byId(data.live, 'stream_id', id); }).filter(Boolean);
    UI.row(body, 'Recently Watched Channels', recent, function (c) { return channelTile(c, recent); });
    UI.row(body, 'My List', favTitles(), favTile);
    homeFns.forEach(function (fn) { var box = h('div'); body.appendChild(box); try { fn(box); } catch (e) { } });

    var seen = seenKeys(), newest = Library.sorted(Library.shown('films'), 0);
    var week = Date.now() / 1000 - 7 * 86400;
    var newFilms = newest.filter(function (x) { return Library.of(x).added > week; }).slice(0, 30);
    UI.row(body, newFilms.length >= 4 ? 'New This Week' : 'New Films', newFilms.length >= 4 ? newFilms : newest.slice(0, 30), function (x) { return filmTile(x); }, 'What your provider added lately');
    var newSeries = Library.sorted(Library.shown('series'), 0).slice(0, 30);
    UI.row(body, 'New Series', newSeries, function (x) { return seriesTile(x); });
    var top = Library.sorted(Library.shown('films').filter(function (x) { return Library.worth(x) >= 7.3 && !seen[  'film:' + x.stream_id]; }), 3).slice(0, 30);
    UI.row(body, 'Highly Rated Films', top, function (x) { return filmTile(x); }, 'By IMDb where known, else your provider');
    because(body, 2);
    Store.get('people', []).slice(0, 3).forEach(function (n) { UI.row(body, 'With ' + n, withPerson(n).slice(0, 30), function (x) { return x.series_id != null ? seriesTile(x) : filmTile(x); }); });
    scoreLater((newFilms.length >= 4 ? newFilms : newest.slice(0, 30)).concat(newSeries));

    var slot = h('div'); body.appendChild(slot);        // Encore's rows join when the lists are in
    var picks = Taste.picks(30);
    UI.row(slot, 'Picked for You', picks, function (x) { return tileFor(x); }, Taste.known() ? 'It follows what you watch, search for and like' : 'Highly rated');
    Library.lookUp(Taste.titles(), null, true);

    Nav.screen(app, heroBox.querySelector('.f') || body.querySelector('.f') || f.tab);
  }

  /** The hero: up to five picks (Encore's, on the provider, unseen; until they come, the newest films), one at a time. */
  var heroVer = '';
  function drawHero(box) {
    var draw = function () {
      var p = heroPicks[heroAt];
      if (!p) return;
      box.innerHTML = '';
      var isPick = !!p.t, x = p.x;
      var art = [isPick ? p.t.backdrop : '', p.kind === 'film' ? x.stream_icon : x.cover];
      var bg = h('div', 'hero-art' + (isPick && p.t.backdrop ? ' wide' : ''));
      UI.backdrop(bg, art);
      box.appendChild(bg);
      var w = h('div', 'hero-words');
      w.appendChild(h('div', 'hero-kicker', p.why || (isPick ? 'Recommended for you' : 'New on your provider')));
      w.appendChild(h('div', 'hero-title', isPick ? p.t.title : UI.clean(x.name).replace(/\s*\([^)]*\)\s*$/, '')));
      var facts = [p.kind === 'film' ? 'Film' : 'Series', isPick ? p.t.year : year(x)];
      if (isPick && p.t.imdb) facts.push('IMDb ' + p.t.imdb.toFixed(1));
      if (isPick && p.t.rt) facts.push('RT ' + p.t.rt + '%');
      if (!isPick && rating(x)) facts.push('★ ' + rating(x));
      w.appendChild(h('div', 'hero-meta', facts.filter(Boolean).join('   ·   ')));
      if (isPick && p.t.desc) w.appendChild(h('div', 'hero-desc', p.t.desc));
      var acts = h('div', 'acts');
      acts.appendChild(UI.btn('▶   Play', 'primary', function () { if (p.kind === 'film') playFilm(x); else go(function () { seriesPage(x); }); }));
      acts.appendChild(Nav.make(round1('info'), function () { go(function () { if (p.kind === 'film') filmPage(x); else seriesPage(x); }); }));
      if (heroPicks.length > 1) acts.appendChild(Nav.make(round1('next'), function () { heroAt = (heroAt + 1) % heroPicks.length; draw(); Nav.focus(box.querySelectorAll('.f')[2], true); }));
      w.appendChild(acts);
      if (heroPicks.length > 1) {
        var dots = h('div', 'dots');
        heroPicks.forEach(function (_, i) { dots.appendChild(h('span', i === heroAt ? 'on' : '')); });
        w.appendChild(dots);
      }
      box.appendChild(w);
      box.appendChild(jumpTo());
    };
    if (!heroPicks.length) {
      heroAt = 0;
      heroPicks = Taste.picks(60).map(function (x) { var k = Library.info(x); return k && k.b ? { kind: x.series_id != null ? 'series' : 'film', x: x, t: { title: UI.clean(x.name).replace(/\s*\([^)]*\)\s*$/, ''), year: Library.of(x).year, imdb: k.i, rt: k.r, backdrop: Library.picture(k, 'b'), desc: k.s }, why: Taste.reason(x) } : null; }).filter(Boolean).slice(0, 5);
      if (heroPicks.length < 3) heroPicks = [];
    }
    if (!heroPicks.length) {
      heroPicks = Library.sorted(Library.shown('films'), 0).slice(0, 5).map(function (x) { return { kind: 'film', x: x }; });
    }
    draw();
    if (heroPicks[0] && heroPicks[0].t) return;         // Encore's picks are in already
    var seen = seenKeys();
    Promise.all([Encore.list('audience', Profile.country()), Encore.list('top_m', Profile.country()), Encore.list('binge', Profile.country())]).then(function (lists) {
      var all = Encore.onProvider(lists[0].concat(lists[1], lists[2]), seen).filter(function (p) { return p.t.backdrop; });
      if (!all.length || !box.isConnected) return;
      var day = Math.floor(Date.now() / 86400000);     // five of them, different each day
      all.sort(function (a, b) { return (hash(a.key + day) % 1000) - (hash(b.key + day) % 1000); });
      heroPicks = all.slice(0, 5);
      heroAt = 0;
      var had = Array.prototype.indexOf.call(box.querySelectorAll('.f'), Nav.current()), words = had >= 0 ? Nav.current().textContent : '';
      draw();
      if (had >= 0) {                                    // the same button as before, wherever it is now
        var now = Array.prototype.slice.call(box.querySelectorAll('.f'));
        Nav.focus(now.filter(function (e) { return e.textContent === words; })[0] || now[0], true);
      }
    });
  }

  function round1(name) { var e = h('div', 'rnd'); e.appendChild(UI.icon(name)); return e; }

  function hash(s) { var x = 0; for (var i = 0; i < s.length; i++) x = (x * 31 + s.charCodeAt(i)) >>> 0; return x; }

  function jumpTo() {
    var j = h('div', 'jump');
    j.appendChild(h('div', 'jump-head', 'JUMP TO'));
    var r = h('div', 'jump-row');
    var going = Store.unfinished();
    if (going.length) r.appendChild(UI.roundBtn('play', 'Continue', function () { resume(going[0]); }));
    r.appendChild(UI.roundBtn('tv', 'Channels', function () { openTab('live'); }));
    if (DRAW.guide) r.appendChild(UI.roundBtn('guide', 'Guide', function () { openTab('guide'); }));
    if (DRAW.sports) r.appendChild(UI.roundBtn('ball', 'Sports', function () { openTab('sports'); }));
    r.appendChild(UI.roundBtn('spark', 'Encore', function () { openTab('encore'); }));
    r.appendChild(UI.roundBtn('film', 'Films', function () { openTab('films'); }));
    r.appendChild(UI.roundBtn('series', 'Series', function () { openTab('series'); }));
    r.appendChild(UI.roundBtn('star', 'My List', function () { openTab('encore', function () { encoreTab('mine'); }); }));
    j.appendChild(r);
    return j;
  }

  // ---- Encore -------------------------------------------------------------------------------------------

  var GROUPS = [['you', 'For You'], ['top', 'Top 100'], ['mood', 'Moods'], ['new', 'New'], ['mine', 'My List']];

  function encoreTab(group) {
    group = group || 'you';
    var f = frame('encore');
    f.body.classList.add('encore');
    var chips = h('div', 'segments');
    GROUPS.forEach(function (g) {
      chips.appendChild(Nav.make(h('div', 'chip' + (g[0] === group ? ' current' : ''), g[1]), function () {
        app._draw = function () { encoreTab(g[0]); };
        encoreTab(g[0]);
      }));
    });
    f.body.appendChild(chips);
    var box = h('div', 'compact');
    f.body.appendChild(box);
    ({ you: forYou, top: topPage, mood: moodPage, 'new': newPage, mine: mine })[group](box);
    if (!box.contains(Nav.current())) Nav.screen(app, chips.querySelector('.current'));
  }

  function tileFor(x, meta) { return x.series_id != null ? seriesTile(x, meta) : filmTile(x, meta); }

  /** One good answer to "what shall we watch?", and one row to choose from instead. */
  var pickAt = 0, pickVer = '';
  function forYou(box) {
    Library.lookUp(Taste.titles(), null, true);
    if (pickVer !== Taste.version()) { pickVer = Taste.version(); pickAt = 0; }
    var list = Taste.picks(60), x = list[pickAt % Math.max(1, list.length)];
    if (!x) { box.appendChild(h('div', 'empty', 'Nothing to suggest yet.')); return; }
    var card = h('div', 'pick'), bg = h('div', 'pick-art'), w = h('div', 'pick-words'), k = Library.info(x);
    UI.backdrop(bg, [k && k.b ? Library.picture(k, 'b') : '', x.backdrop_path, x.series_id != null ? x.cover : x.stream_icon], function (u) { if (!k || !k.b || u.indexOf(k.b) < 0) bg.classList.add('tall'); });
    card.appendChild(bg);
    w.appendChild(h('div', 'pick-why', Taste.reason(x)));
    w.appendChild(h('div', 'pick-title', UI.clean(x.name).replace(/\s*\([^)]*\)\s*$/, '')));
    w.appendChild(h('div', 'pick-facts', titleLine(x)));
    if (k && k.s) w.appendChild(h('div', 'pick-story', k.s));
    var acts = h('div', 'acts');
    acts.appendChild(UI.btn('▶   Play', 'primary', function () { if (x.series_id != null) go(function () { seriesPage(x); }); else playFilm(x); }));
    acts.appendChild(UI.btn('Something else', '', function () { pickAt++; redraw(); }));
    var info = Nav.make(round1('info'), function () { go(function () { titlePage(x); }); }); info.setAttribute('data-webos-voice-label', 'Details');
    var no = Nav.make(round1('close'), function () { Store.like(kindKey(x), -1); toast('Not for me: ' + UI.clean(x.name) + '. Undo it under My List'); redraw(); });
    acts.appendChild(info); acts.appendChild(no);
    w.appendChild(acts);
    card.appendChild(w);
    box.appendChild(card);
    var row = list.filter(function (y) { return y !== x; }), n = Taste.known();
    UI.row(box, 'Picked for You', row.slice(0, 30), function (y) { return tileFor(y); }, n ? 'From the ' + n + (n === 1 ? ' title' : ' titles') + ' you\'ve watched, searched for or liked' : 'Highly rated. It learns from what you watch');
    because(box, 2);
    scoreLater([x].concat(row.slice(0, 40)));
    Nav.screen(app, acts.querySelector('.f'));
  }

  /** Numbered, like IMDb's: the hundred best the provider has. */
  function topPage(box) {
    var v = Store.get('top', { kind: 'film', by: 'imdb', genre: '', seen: true });
    var BY = [['imdb', 'IMDb rating'], ['rt', 'Rotten Tomatoes'], ['pop', 'Popular now'], ['won', 'Award winners']], G = [['', 'All genres']].concat(Encore.LISTS.filter(function (l) { return l[4] === 'genre'; }).map(function (l) { return [l[0].slice(2), l[1]]; }));
    function set(k, val) { return function () { v[k] = val; Store.set('top', v); redraw(); }; }
    var bar = h('div', 'tools');
    [['film', 'Films'], ['series', 'Series']].forEach(function (k) { bar.appendChild(Nav.make(h('div', 'chip' + (v.kind === k[0] ? ' current' : ''), k[1]), set('kind', k[0]))); });
    bar.appendChild(drop(BY.filter(function (b) { return b[0] === v.by; })[0][1], '', function () { Menu.open('Rank by', BY.map(function (b) { return { label: b[1], on: b[0] === v.by, act: set('by', b[0]) }; })); }));
    if (v.by === 'won') {
      var A = Encore.AWARDS.filter(function (a) { return a[2] === v.kind; }), aw = A.filter(function (a) { return a[0] === v.award; })[0] || A[0];
      bar.appendChild(drop(aw[1], '', function () { Menu.open('Award', A.map(function (a) { return { label: a[1], on: a === aw, act: set('award', a[0]) }; })); }));
    } else bar.appendChild(drop((G.filter(function (g) { return g[0] === v.genre; })[0] || G[0])[1], v.genre ? 'active' : '', function () { Menu.open('Genre', G.map(function (g) { return { label: g[1], on: g[0] === v.genre, act: set('genre', g[0]) }; })); }));
    bar.appendChild(Nav.make(h('div', 'chip' + (v.seen ? '' : ' current'), 'Hide watched'), set('seen', !v.seen)));
    var line = h('div', 'grid-title', 'Looking through the list…');
    bar.appendChild(line);
    box.appendChild(bar);
    var grid = h('div', 'grid posters');
    box.appendChild(grid);
    var drawn = 0;
    function show(l, done) {
      if (!grid.isConnected) return;
      l = l.slice(0, 100);
      if (done || l.length < drawn) { if (done && l.length === drawn) { said(l); return; } grid.innerHTML = ''; drawn = 0; }
      l.slice(drawn).forEach(function (p, i) {
        if (!v.seen && Store.watched(p.key)) return;
        var t = pickTile(p); t.firstChild.appendChild(h('div', 'rank', String(drawn + i + 1))); grid.appendChild(t);
      });
      drawn = l.length;
      if (done) said(l);
      settle();
    }
    function said(l) { line.textContent = l.length ? (l.length >= 100 ? 'The best 100' : 'The best ' + l.length) + ' your provider has' : 'Your provider has none of these, or the list didn\'t load.'; }
    if (v.by === 'won') {
      Encore.winners(aw[0]).then(function (r) {
        if (!grid.isConnected) return;
        r.list.forEach(function (p) {
          if (!v.seen && Store.watched(p.key)) return;
          var t = tileFor(p.x); t.firstChild.appendChild(h('div', 'rank year', String(p.won))); grid.appendChild(t);
        });
        line.textContent = r.all ? r.list.length + ' of ' + r.all + ' winners, newest first' : 'The winners didn\'t load. Try again in a moment.';
        scoreLater(r.list.map(function (p) { return p.x; }));
        settle();
      });
      return;
    }
    Encore.top(v.kind, v.by, v.genre, Profile.country(), v.by === 'rt' ? null : show).then(function (l) { show(l, true); });
  }

  /** Moods as plain cards; one opens onto a page of posters. */
  function moodPage(box) {
    var m = Encore.LISTS.filter(function (l) { return l[4] === 'mood' || l[4] === 'kid'; }), g = h('div', 'moods');
    m.forEach(function (l, i) {
      var c = h('div', 'mood m' + (i % 6));
      c.appendChild(h('div', 'mood-name', l[1])); c.appendChild(h('div', 'mood-what', l[2]));
      c.dataset.id = 'mood:' + l[0];
      g.appendChild(Nav.make(c, function () { go(function () { moodList(l); }); }));
    });
    var s = h('div', 'mood bright'); s.appendChild(h('div', 'mood-name', 'Surprise me')); s.appendChild(h('div', 'mood-what', 'One good thing you haven\'t seen'));
    g.appendChild(Nav.make(s, surprise));
    box.appendChild(g);
  }

  function moodList(l) {
    var f = frame('encore'), grid = h('div', 'grid posters'), box = h('div', 'compact');
    f.body.classList.add('encore');
    f.body.appendChild(h('div', 'encore-title', l[1]));
    f.body.appendChild(h('div', 'encore-sub', l[2]));
    box.appendChild(grid); f.body.appendChild(box);
    grid.appendChild(h('div', 'loading-words small', 'Looking…'));
    Nav.screen(app, f.tab);
    var seen = seenKeys(), have = {};
    // Titles join as the list is read, so the page fills at once and nothing under the selector moves.
    function add(items) {
      if (!grid.isConnected) return;
      Encore.onProvider(items, seen).forEach(function (p) {
        var id = Xtream.identity(p.x.name) + p.kind;
        if (have[id]) return;
        have[id] = true;
        var w = grid.querySelector('.loading-words'); if (w) w.remove();
        grid.appendChild(pickTile(p));
      });
      if (Nav.current() === f.tab && grid.querySelector('.f')) Nav.focus(grid.querySelector('.f'), true);
      settle();
    }
    Encore.deep(l[0], Profile.country(), add).then(function (items) {
      add(items);
      var w = grid.querySelector('.loading-words'); if (w) { w.className = 'empty'; w.textContent = 'Your provider has none of these yet.'; }
    });
  }

  /** New on the provider, the ones likely to suit this viewer first. */
  function newPage(box) {
    var since = Date.now() / 1000 - 30 * 86400, seen = seenKeys(), order = {};
    Taste.picks(120).forEach(function (x, i) { order[kindKey(x)] = 120 - i; });
    ['films', 'series'].forEach(function (k) {
      var l = Library.sorted(Library.shown(k), 0).filter(function (x) { return !seen[kindKey(x)]; }), fresh = l.filter(function (x) { return Library.of(x).added > since; });
      l = (fresh.length >= 8 ? fresh : l).slice(0, 60);
      l = l.map(function (x, i) { return [(order[kindKey(x)] || 0) + Library.worth(x) * 4 - i * 0.6, x]; }).sort(function (a, b) { return b[0] - a[0]; }).map(function (p) { return p[1]; });
      UI.row(box, k === 'films' ? 'New Films' : 'New Series', l.slice(0, 40), function (x) { return tileFor(x); }, 'Added lately, best for you first');
      scoreLater(l.slice(0, 40));
    });
  }

  /** Rows for public lists, drawn as each list arrives (two at a time), skipped when the provider has none of it. */
  function encoreRows(box, keys, prefix) {
    var seen = seenKeys(), i = 0, running = 0, any = false, waiting = h('div', 'loading-words small', 'Looking through the lists…');
    box.appendChild(waiting);
    function next() {
      while (running < 2 && i < keys.length) {
        var key = keys[i++];
        running++;
        (function (k) {
          var def = Encore.LISTS.filter(function (l) { return l[0] === k; })[0];
          Encore.list(k, Profile.country()).then(function (items) {
            running--;
            if (!box.isConnected) return;
            var on = Encore.onProvider(items, seen).slice(0, 30);
            if (on.length >= 3) { any = true; UI.row(box, prefix + def[1], on, pickTile, def[2] + (def[2] ? '  ·  ' : '') + on.length + ' on your provider'); settle(); }
            if (i >= keys.length && running === 0) { if (any) waiting.remove(); else waiting.textContent = 'None of these lists has a title your provider carries yet.'; }
            next();
          });
        })(key);
      }
    }
    next();
  }

  /** From the last few films and series watched: more of the same provider category, best rated, unseen. */
  function because(box, most) {
    var seen = seenKeys(), any = 0, used = {};
    // What was watched, then what was liked: more of each by shared genres.
    var from = Store.places().concat(Object.keys(Store.get('likes', {})).filter(function (k) { return Store.liked(k) > 0; }).map(function (k) { var i = k.split(':'); return i[0] === 'film' ? { kind: 'film', id: i[1], liked: true } : { open: { series: i[1] }, liked: true }; }));
    from.slice(0, 14).forEach(function (p) {
      var x = p.kind === 'film' || (p.open && p.open.kind === 'film') ? byId(data.films, 'stream_id', p.id) : (p.open && p.open.series ? byId(data.series, 'series_id', p.open.series) : null);
      if (!x) return;
      var isFilm = x.series_id == null, id = Library.of(x).id;
      if (used[id] || any >= (most || 6) || Library.shut(x.category_id, isFilm ? 'films' : 'series')) return;
      used[id] = true;
      var pool = Library.like(x, function (y) { return seen[isFilm ? 'film:' + y.stream_id : 'series:' + y.series_id]; });
      if (pool.length < 4) return;
      any++;
      UI.row(box, 'Because you ' + (p.liked ? 'liked ' : 'watched ') + UI.clean(x.name), pool, isFilm ? function (y) { return filmTile(y); } : function (y) { return seriesTile(y); });
      scoreLater([x]);
    });
    if (most) return;
    if (!any) box.appendChild(h('div', 'empty', 'Watch a few films or episodes and this page fills up with more like them.'));
  }

  /** This year in numbers, from what was finished here. */
  function numbers(box) {
    var y = new Date().getFullYear(), l = Store.get('history', []).filter(function (e) { return new Date(e.at).getFullYear() === y; });
    if (l.length < 3) return;
    var min = l.reduce(function (n, e) { return n + (e.min || 0); }, 0), g = {}, films = l.filter(function (e) { return e.film; }).length;
    l.forEach(function (e) { (e.g || []).forEach(function (x) { g[x] = (g[x] || 0) + 1; }); });
    var top = Object.keys(g).sort(function (a, b) { return g[b] - g[a]; }).slice(0, 3), row = h('div', 'numbers');
    [[films, films === 1 ? 'film' : 'films'], [l.length - films, 'episodes'], [Math.round(min / 60), 'hours'], [top.join(', ') || '…', 'mostly']].forEach(function (n) { var e = h('div', 'number'); e.appendChild(h('div', 'number-big', String(n[0]))); e.appendChild(h('div', 'number-what', n[1])); row.appendChild(e); });
    box.appendChild(h('div', 'row-title', 'Your ' + y));
    box.appendChild(row);
  }

  /** Something was watched to its end: kept for the numbers, and asked about once. */
  function finished(item, min) {
    var film = item.kind === 'film', x = film ? byId(data.films, 'stream_id', item.id) : item.open && item.open.series ? byId(data.series, 'series_id', item.open.series) : null;
    var hist = Store.get('history', []);
    if (!hist.some(function (e) { return e.key === item.key && Date.now() - e.at < 86400000; })) Store.set('history', hist.concat([{ at: Date.now(), key: item.key, min: Math.round(min), film: film, s: film ? undefined : (item.open || {}).series, g: x ? Library.genres(x).slice(0, 3) : [] }]).slice(-1500));
    if (!x) return;
    var key = kindKey(x), asked = Store.get('asked', []);
    if (Store.liked(key) || asked.indexOf(key) >= 0 || Menu.isOpen() || Player.open()) return;
    Store.set('asked', asked.concat([key]).slice(-500));
    Menu.open('Did you like ' + UI.clean(x.name) + '?', [{ label: 'Yes, more like it', act: function () { Store.like(key, 1); toast('More like this will turn up in Encore'); redraw(); } }, { label: 'Not for me', act: function () { Store.like(key, -1); toast('Kept out of suggestions'); redraw(); } }, { label: 'Skip', act: function () { } }]);
  }

  function mine(box) {
    numbers(box);
    var favs = favTitles();
    UI.row(box, 'My List', favs, favTile);
    var once = {};
    var liked = Object.keys(Store.get('likes', {})).filter(function (k) { return Store.liked(k) > 0; }).map(byKey).filter(Boolean);
    UI.row(box, 'Liked', liked, favTile);
    var no = Object.keys(Store.get('likes', {})).filter(function (k) { return Store.liked(k) < 0; }).reverse().map(byKey).filter(Boolean);
    setTimeout(function () { if (box.isConnected) UI.row(box, 'Not for me', no.slice(0, 40), favTile, 'Hold OK on one to allow it again'); }, 0);
    var hand = Store.get('watched', []).slice().reverse().map(byKey).filter(Boolean);
    var done = Store.places().filter(function (p) { return p.done; }).map(function (p) {
      var x = p.kind === 'film' ? byId(data.films, 'stream_id', p.id) : (p.open && p.open.series ? byId(data.series, 'series_id', p.open.series) : null);
      return x ? { kind: x.stream_id ? 'film' : 'series', x: x } : null;
    }).filter(function (v) { if (!v) return false; var k = v.kind + (v.x.stream_id || v.x.series_id); if (once[k]) return false; once[k] = true; return true; }).concat(hand.filter(function (v) { var k = v.kind + (v.x.stream_id || v.x.series_id); if (once[k]) return false; once[k] = true; return true; }));
    UI.row(box, 'Watched', done.slice(0, 40), favTile);
    if (!favs.length && !done.length && !liked.length) box.appendChild(h('div', 'empty', 'Nothing here yet. Hold OK on a title, or use + on its page, to add it; finishing something lists it under Watched.'));
  }

  // ---- Live TV: categories at the left, channels at the right -------------------------------------

  function liveTab(catId) {
    var f = frame('live');
    var wrap = h('div', 'split');
    var side = h('div', 'side');
    var main = h('div', 'grid-wrap');
    wrap.appendChild(side); wrap.appendChild(main);
    f.body.appendChild(wrap);
    f.body.classList.add('fixed');
    var cats = [{ category_id: '__fav', category_name: 'Favourites' }, { category_id: '', category_name: 'All channels' }].concat(Library.categories('live'));
    var chosen = catId != null ? catId : Library.firstLive();
    var mine = null;
    cats.forEach(function (c) {
      var b = Nav.make(h('div', 'cat' + (String(c.category_id) === String(chosen) ? ' current' : ''), c.category_name), function () {
        app._draw = function () { liveTab(c.category_id); };
        liveTab(c.category_id);
      });
      if (String(c.category_id) === String(chosen)) mine = b;
      side.appendChild(b);
    });
    var list = chosen === '__fav'
      ? Store.favs().filter(function (k) { return k.indexOf('live:') === 0; }).map(function (k) { return byId(data.live, 'stream_id', k.slice(5)); }).filter(Boolean)
      : Library.channels().filter(function (c) { return chosen === '' || String(c.category_id) === String(chosen); });
    var how = chosen === '__fav' ? 0 : Store.get('liveSort', 0), SORT = ['Provider\'s order', 'A to Z', 'Best quality first'];
    if (how) {
      var plain = new Map(), col = new Intl.Collator('en', { numeric: true, sensitivity: 'base' });
      list.forEach(function (c) { plain.set(c, how === 1 ? c.name.replace(/^[A-Z]{2,4}\s*[A-Z]*\s*[:|]\s*/, '') : Library.quality(c.name)); });
      list = list.slice().sort(function (a, b) { return how === 1 ? col.compare(plain.get(a), plain.get(b)) : plain.get(b) - plain.get(a); });
    }
    var bar = h('div', 'tools');
    if (chosen !== '__fav') bar.appendChild(drop('Sort   ·   ' + SORT[how], '', function () {
      Menu.open('Sort channels', SORT.map(function (s, i) { return { label: s, on: i === how, act: function () { Store.set('liveSort', i); redraw(); } }; }));
    }));
    bar.appendChild(h('div', 'grid-title', (mine ? mine.textContent : '') + '  ·  ' + list.length + ' channels'));
    main.appendChild(bar);
    if (!list.length) main.appendChild(h('div', 'empty', chosen === '__fav' ? 'No favourite channels yet. Hold OK on a channel, or press the yellow button, to add it.' : 'No channels here.'));
    var grid = h('div', 'grid chans');
    main.appendChild(grid);
    pageInto(grid, list, function (c) { return channelTile(c, list); });
    if (mine) Nav.screen(app, mine);                   // the category at the left into view, then the first channel
    Nav.screen(app, grid.querySelector('.f') || mine);
  }

  function pageInto(grid, list, make) {
    var shown = 0;
    function more() {
      var end = Math.min(list.length, shown + PAGE);
      for (var i = shown; i < end; i++) {
        var t = make(list[i]);
        if (i === end - 6 && end < list.length) {
          var prev = t._onFocus;
          t._onFocus = function (el) { if (prev) prev(el); if (shown === end) more(); };
        }
        grid.appendChild(t);
      }
      var grew = end > shown;
      shown = end;
      return grew;
    }
    grid._more = more;
    more();
  }

  function playLive(c, list) {
    var i = Math.max(0, list.indexOf(c));
    Player.play({ kind: 'live', id: c.stream_id, name: c.name, sub: c.num ? 'Channel ' + c.num : '', list: list, index: i }, 0, function () { redraw(); });
  }

  // ---- Films and Series --------------------------------------------------------------------------------

  function catalogue(kind, catId, note) {
    var films = kind === 'films';
    var f = frame(kind);
    f.body.classList.add('fixed');
    var cats = [{ category_id: '', category_name: 'All' }].concat(Library.categories(kind));
    var chosen = catId != null ? String(catId) : '';
    var again = function (n) { app._draw = function () { catalogue(kind, chosen); }; catalogue(kind, chosen, n); };
    var v = Library.view(kind);

    var bar = h('div', 'tools');
    var sort = drop('Sort   ·   ' + Library.SHORT[v.sort], '', function () { sortMenu(kind, again); });
    var on = Library.filtersOn(kind);
    var filter = drop('Filter' + (on ? '   ·   ' + on + ' on' : ''), on ? 'active' : '', function () { filterMenu(kind, chosen, again); });
    var name = (cats.filter(function (c) { return String(c.category_id) === chosen; })[0] || cats[0]).category_name;
    var cat = drop(name === 'All' ? 'All categories' : name, '', function () {
      Menu.open('Category', cats.map(function (c) { return { label: c.category_name, on: String(c.category_id) === chosen, act: function () { app._draw = function () { catalogue(kind, c.category_id); }; catalogue(kind, c.category_id, 'cat'); } }; }));
    });
    cat.classList.add('wide');
    [cat, sort, filter].forEach(function (b) { bar.appendChild(b); });
    var line = h('div', 'grid-title');
    bar.appendChild(line);
    f.body.appendChild(bar);

    var chips = h('div', 'chips'), mine = null;
    cats.forEach(function (c) {
      var b = Nav.make(h('div', 'chip' + (String(c.category_id) === chosen ? ' current' : ''), c.category_name), function () {
        app._draw = function () { catalogue(kind, c.category_id); };
        catalogue(kind, c.category_id);
      });
      if (String(c.category_id) === chosen) mine = b;
      chips.appendChild(b);
    });
    f.body.appendChild(chips);

    var wrap = h('div', 'grid-wrap full'), grid = h('div', 'grid posters'), list = [];
    wrap.appendChild(grid);
    f.body.appendChild(wrap);
    function count() {
      var left = needsLooking() ? Library.waiting() : 0;
      line.textContent = list.length + (films ? (list.length === 1 ? ' film' : ' films') : ' series') + (on ? '  ·  ' + Library.filterWords(kind) : '') + (left ? '  ·  still looking up ' + left : '');
    }
    function needsLooking() { return !!(v.g || v.r || v.sort === 3); }
    function fillGrid() {
      list = Library.list(kind, chosen);
      grid.innerHTML = '';
      if (list.length) pageInto(grid, list, function (x) { return films ? filmTile(x) : seriesTile(x); });
      else grid.appendChild(h('div', 'empty', on ? 'Nothing here with ' + Library.filterWords(kind) + '. Filter, at the top, can take them off.' : Library.langs().length ? 'Nothing here in the languages chosen in Settings.' : 'Nothing here yet.'));
      count();
    }
    fillGrid();
    // Genres and scores come from looking titles up: the ones on screen first; all of them when a filter or sort needs it.
    scoreLater(list.slice(0, 60));
    if (needsLooking()) {
      Library.lookUp(Library.shown(kind, chosen, true));
      var had = Library.waiting(), keys = keysPressed, t = setInterval(function () {
        if (!grid.isConnected) { clearInterval(t); return; }
        var left = Library.waiting();
        count();
        // More titles fit now: shown at once while the viewer is not in the grid, so nothing moves under the selector.
        if ((had - left > 40 || !left) && !grid.contains(Nav.current())) { had = left; fillGrid(); }
        if (!left) clearInterval(t);
      }, 1500);
    }
    var to = note === 'sort' ? sort : note === 'filter' ? filter : note === 'cat' ? cat : mine;
    if (mine) Nav.screen(app, mine);
    Nav.screen(app, to);
  }

  /** A button that opens a drop-down. */
  function drop(words, cls, act) {
    var b = h('div', 'drop' + (cls ? ' ' + cls : ''));
    b.appendChild(h('span', '', words));
    b.appendChild(UI.icon('down'));
    return Nav.make(b, act);
  }

  function sortMenu(kind, again) {
    var v = Library.view(kind);
    Menu.open('Sort by', Library.SORTS.map(function (s, i) { return { label: s, on: v.sort === i, act: function () { v.sort = i; Library.setView(kind, v); again('sort'); } }; }));
  }

  function filterMenu(kind, cat, again, at) {
    var v = Library.view(kind), back = function (row) { return function () { filterMenu(kind, cat, again, row); }; };
    function pick(title, names, key, row) {
      return function () {
        Menu.open(title, names.map(function (n, i) { return { label: n, on: (key === 'g' ? (v.g || names[0]) === n : v[key] === i), act: function () { v[key] = key === 'g' ? (i ? n : '') : i; Library.setView(kind, v); again('filter'); filterMenu(kind, cat, again, row); } }; }), null, back(row));
      };
    }
    var genres = Library.genresFound(kind, cat);
    var rows = [{ label: 'Quality', value: Library.QUALITIES[v.q], on: !!v.q, act: pick('Quality', Library.QUALITIES, 'q', 0) },
      { label: 'Rating', value: Library.RATINGS[v.r], on: !!v.r, act: pick('Rating', Library.RATINGS, 'r', 1) },
      { label: 'Year', value: Library.YEARS[v.y], on: !!v.y, act: pick('Year', Library.YEARS, 'y', 2) },
      { label: 'Language', value: Library.quick() ? Library.cap(Library.quick()) + ' only' : 'As in Settings', on: !!Library.quick(), act: function () { languageMenu(function () { again('filter'); filterMenu(kind, cat, again, 3); }, back(3)); } }];
    rows.push({ label: 'Genre', value: v.g || 'Any genre', on: !!v.g, act: function () {
      Library.lookUp(Library.shown(kind, cat, true));                                   // so the list of genres, and the filter, fill in
      if (genres.length) pick('Genre', ['Any genre'].concat(genres), 'g', 4)(); else { toast('Looking the genres up. Try again in a moment.'); }
    } });
    if (Library.filtersOn(kind)) rows.push({ label: 'Remove all filters', red: true, act: function () { v.q = v.r = v.y = 0; v.g = ''; Library.setView(kind, v); if (Library.quick()) { Store.set('quickLang', ''); } again('filter'); } });
    Menu.open('Filter', rows, at);
  }

  function languageMenu(then, from) {
    var usual = Library.langs();
    Menu.open('Language', [{ label: 'As in Settings', value: usual.length ? usual.map(Library.cap).join(', ') : 'All languages', on: !Library.quick(), act: function () { Store.set('quickLang', ''); then(); } }]
      .concat(Library.languagesFound().map(function (l) { return { label: Library.cap(l[0]) + ' only', value: l[1] + ' titles', on: Library.quick() === l[0], act: function () { Store.set('quickLang', l[0]); then(); } }; })), null, from);
  }

  // ---- title pages ---------------------------------------------------------------------------------

  function page(art, title, backdrop) {
    UI.tidy();
    app.innerHTML = '';
    var p = h('div', 'page');
    var bg = h('div', 'page-art'), wide = UI.fix(Array.isArray(backdrop) ? backdrop[0] : backdrop);
    UI.backdrop(bg, [wide, art], function (u) { if (wide && u === wide) bg.classList.add('wide'); });
    p.appendChild(bg);
    var w = h('div', 'page-words');
    w.appendChild(h('div', 'page-title', plainName(title)));
    p.appendChild(w);
    app.appendChild(p);
    return w;
  }

  function kindKey(x) { return x.series_id != null ? 'series:' + x.series_id : 'film:' + x.stream_id; }

  /** The words under a title: year, length, genres, scores, whatever is known so far. */
  function titleLine(x, extra) {
    var k = Library.info(x), g = Library.genres(x).slice(0, 3).join(', '), m = k && k.m && x.series_id == null ? (k.m >= 60 ? Math.floor(k.m / 60) + 'h ' : '') + (k.m % 60) + 'm' : '';
    var i = Library.imdb(x), t = Library.tomato(x), p = Number(rating(x));
    return [Library.of(x).year || (k && k.y) || '', m || extra || '', g, i ? 'IMDb ' + i.toFixed(1) : p ? '★ ' + p.toFixed(1) : '', t ? 'Rotten Tomatoes ' + t + '%' : ''].filter(Boolean).join('   ·   ');
  }

  /** The row of round buttons every title page has: My List, Like, Not for me, Watched, Versions, Trailer. */
  function titleButtons(acts, x, versions) {
    var key = kindKey(x), row = h('div', 'rounds');
    var list = UI.roundBtn(Store.isFav(key) ? 'check' : 'plus', 'My List', function () { var on = Store.toggleFav(key); UI.setRound(list, on ? 'check' : 'plus', 'My List'); toast(on ? 'Added to My List' : 'Removed from My List'); });
    var like = UI.roundBtn(Store.liked(key) > 0 ? 'heartOn' : 'heart', Store.liked(key) > 0 ? 'Liked' : 'Like', function () { var on = Store.liked(key) <= 0; Store.like(key, on ? 1 : 0); UI.setRound(like, on ? 'heartOn' : 'heart', on ? 'Liked' : 'Like'); toast(on ? 'More like this will turn up in Encore' : 'No longer liked'); });
    var seen = UI.roundBtn(Store.watched(key) ? 'eyeOn' : 'eye', Store.watched(key) ? 'Watched' : 'Not watched', function () { var on = !Store.watched(key); Store.setWatched(key, on); UI.setRound(seen, on ? 'eyeOn' : 'eye', on ? 'Watched' : 'Not watched'); });
    [list, like, seen].forEach(function (b) { row.appendChild(b); });
    if (versions && versions.length > 1) row.appendChild(UI.roundBtn('layers', versions.length + ' versions', function () { versionMenu(x, versions); }));
    acts.appendChild(row);
    return { add: function (icon, label, act) { row.appendChild(UI.roundBtn(icon, label, act)); } };
  }

  /** What sets one copy apart from the others: its language, quality and file. */
  function versionWords(c) {
    var f = Library.of(c), q = f.q < 0 ? 'filmed in a cinema' : ['', 'HD', 'Full HD', '4K'][f.q];
    return [f.lang ? Library.cap(f.lang) : 'Language not stated', q, c.stream_id != null ? Library.soundWords(c) : '', c.container_extension ? c.container_extension.toUpperCase() : ''].filter(Boolean).join('  ·  ');
  }

  function versionMenu(x, versions) {
    Menu.open('Version', versions.map(function (c) {
      return { label: versionWords(c), value: UI.clean(c.name).slice(0, 34), on: c === x, act: function () { c._chosen = true; app._draw = function () { titlePage(c); }; titlePage(c); } };
    }));
  }

  function titlePage(x) { if (x.series_id != null) seriesPage(x); else filmPage(x); }

  /** Trailers open in the TV's own YouTube app. */
  function trailer(id) {
    try {
      if (typeof PalmServiceBridge !== 'undefined') {
        var b = new PalmServiceBridge();
        b.onservicecallback = function (r) { try { if (JSON.parse(r).returnValue === false) toast('YouTube didn\'t open. Is it installed on this TV?'); } catch (e) { } };
        b.call('luna://com.webos.applicationManager/launch', JSON.stringify({ id: 'youtube.leanback.v4', params: { contentTarget: 'https://www.youtube.com/tv?v=' + id } }));
      } else window.open('https://www.youtube.com/watch?v=' + id);
    } catch (e) { toast('YouTube didn\'t open'); }
  }

  /** What was looked up about a title goes on its page: the line, story, people, backdrop, a trailer. */
  function dressPage(w, x, parts) {
    if (!w.isConnected) return;
    var k = Library.info(x);
    parts.meta.textContent = titleLine(x, parts.extra);
    if (!k) return;
    if (!parts.plot.textContent && k.s) parts.plot.textContent = k.s;
    var people = [k.d && k.d.length ? 'Directed by ' + k.d.join(' and ') : '', k.c && k.c.length ? 'With ' + k.c.slice(0, 5).join(', ') : ''].filter(Boolean).join('   ·   ');
    if (people) {
      parts.cast.textContent = people;
      if (!parts.people && parts.buttons) { parts.people = true; parts.buttons.add('star', 'People', function () { Menu.open('People', (k.d || []).map(function (n) { return { label: n, value: 'Director', act: function () { go(function () { personPage(n); }); } }; }).concat((k.c || []).map(function (n) { return { label: n, value: following(n) ? 'Following' : '', act: function () { go(function () { personPage(n); }); } }; }))); }); }
    }
    if (k.t && !parts.trailer) { parts.trailer = true; parts.buttons.add('trailer', 'Trailer', function () { trailer(k.t); }); }
    var bg = app.querySelector('.page-art');
    if (bg && k.b && !bg.classList.contains('wide')) UI.backdrop(bg, Library.picture(k, 'b'), function () { bg.classList.add('wide'); });
  }

  function following(n) { return Store.get('people', []).indexOf(n) >= 0; }

  /** What the provider has with or by someone, among the titles looked up so far (the rest are looked up meanwhile). */
  function withPerson(n) {
    return Library.shown('films').concat(Library.shown('series')).filter(function (x) { var k = Library.info(x); return k && ((k.c || []).indexOf(n) >= 0 || (k.d || []).indexOf(n) >= 0); })
      .sort(function (a, b) { return (Library.of(b).year || 0) - (Library.of(a).year || 0); });
  }

  function personPage(n) {
    var f = frame(tab), list = withPerson(n), acts = h('div', 'acts'), grid = h('div', 'grid posters');
    f.body.appendChild(h('div', 'encore-title', n));
    var b = UI.btn(following(n) ? '✓   Following' : 'Follow', 'primary', function () { var l = Store.get('people', []), i = l.indexOf(n); if (i >= 0) l.splice(i, 1); else l.unshift(n); Store.set('people', l); b.textContent = following(n) ? '✓   Following' : 'Follow'; toast(following(n) ? 'Their titles get a row on Home' : 'No longer following'); });
    acts.appendChild(b);
    f.body.appendChild(acts);
    f.body.appendChild(h('div', 'grid-title', list.length + (list.length === 1 ? ' title' : ' titles') + ' on your provider' + (Library.waiting() ? '  ·  still looking through the rest' : '')));
    f.body.appendChild(grid);
    list.forEach(function (x) { grid.appendChild(x.series_id != null ? seriesTile(x) : filmTile(x)); });
    Library.lookUp(Library.shown('films').concat(Library.shown('series')));
    Nav.screen(app, b);
  }

  /** One well-rated title nobody here has seen, different each time. */
  function surprise() {
    var seen = seenKeys(), l = Library.shown('films').concat(Library.shown('series')).filter(function (x) { return !seen[kindKey(x)] && !Store.place(kindKey(x)) && Library.score(x) >= 7; });
    if (!l.length) { toast('Nothing left to surprise you with yet'); return; }
    var x = l[Math.floor(Math.random() * l.length)];
    go(function () { titlePage(x); });
  }

  // ---- new episodes ---------------------------------------------------------------------------------------

  /** Series on My List or being watched: how many episodes each had when last opened, and has now. Checked twice a day, one at a time. */
  function checkEpisodes() {
    var e = Store.get('episodes', {}), at = Store.get('episodesAt', 0), who = Profile.id();
    if (Date.now() - at < 12 * 3600000) return;
    var ids = Store.favs().filter(function (k) { return k.indexOf('series:') === 0; }).map(function (k) { return k.slice(7); });
    Store.places().forEach(function (p) { if (p.open && p.open.series && Date.now() - p.at < 90 * 86400000 && ids.indexOf(String(p.open.series)) < 0) ids.push(String(p.open.series)); });
    ids = ids.slice(0, 25);
    Store.set('episodesAt', Date.now());
    (function next() {
      if (!ids.length || Profile.id() !== who) return;
      if (Player.open()) { setTimeout(next, 20000); return; }
      var id = ids.shift();
      Xtream.seriesInfo(id).then(function (r) {
        var n = countEpisodes(r), was;
        e = Store.get('episodes', {}); was = e[id];
        e[id] = was ? { seen: was.seen, now: n } : { seen: n, now: n };
        Store.set('episodes', e);
        if (n > e[id].seen && tab === 'home' && !stack.length && !Player.open() && !Menu.isOpen()) redraw();
      }).catch(function () { }).then(function () { setTimeout(next, 1500); });
    })();
  }

  function countEpisodes(r) { var s = bySeason(r), n = 0; Object.keys(s).forEach(function (k) { if (Number(k) > 0) n += s[k].length; }); return n; }

  function newEpisodes() {
    var e = Store.get('episodes', {});
    return Object.keys(e).filter(function (id) { return e[id].now > e[id].seen; }).map(function (id) { var x = byId(data.series, 'series_id', id); return x ? { x: x, n: e[id].now - e[id].seen } : null; }).filter(Boolean);
  }

  function moreRow(w, x, box) {
    var seen = seenKeys(), like = Library.like(x, function (y) { return seen[kindKey(y)]; });
    box.innerHTML = '';
    UI.row(box, 'More like this', like, function (y) { return y.series_id != null ? seriesTile(y) : filmTile(y); });
    scoreLater(like);
    settle();
  }

  function filmPage(x) {
    if (tab === 'search' && stack.length === 1) Taste.sought(kindKey(x));
    var w = page(x.stream_icon, x.name);
    var key = 'film:' + x.stream_id, placed = Store.place(key), going = placed && !placed.done && placed.pos > 60;
    var parts = { meta: h('div', 'page-meta', titleLine(x)), plot: h('div', 'plot', ''), cast: h('div', 'cast', ''), extra: '' };
    w.appendChild(parts.meta); w.appendChild(parts.plot); w.appendChild(parts.cast);
    var acts = h('div', 'acts');
    var copy = x;
    var play = UI.btn(going ? '▶   Resume   ·   ' + Math.max(1, Math.round((placed.dur - placed.pos) / 60)) + 'm left' : '▶   Play', 'primary', function () { playFilm(x, null, copy); });
    acts.appendChild(play);
    if (going) acts.appendChild(UI.btn('From the start', '', function () { playFilm(x, 0); }));
    w.appendChild(acts);
    var all = data.films.filter(function (f) { return Library.of(f).id === Library.of(x).id && Math.abs((Library.of(f).year || Library.of(x).year) - (Library.of(x).year || Library.of(f).year)) <= 1; });
    var versions = Library.fold(all).length ? Library.of(Library.fold(all)[0]).copies : all;
    parts.buttons = titleButtons(w, x, versions);
    // Several copies in one language: the one whose sound this TV plays best is what Play plays.
    if (versions.length > 1 && !x._chosen) Library.learnSound(versions).then(function () {
      if (!w.isConnected) return;
      var same = versions.filter(function (c) { return Library.of(c).lang === Library.of(x).lang; }).sort(function (a, b) { return Library.rank(a) - Library.rank(b); });
      if (same[0] && Library.rank(same[0]) < Library.rank(x)) { copy = same[0]; parts.extra2 = 'Playing the copy with the best sound for this TV: ' + versionWords(copy); acts.insertAdjacentElement('afterend', h('div', 'sound-note', parts.extra2)); }
    });
    var set = h('div', 'page-rows'), rows = h('div', 'page-rows');
    w.appendChild(set); w.appendChild(rows);
    Library.collection(x).then(function (c) {
      if (!c || !w.isConnected) return;
      UI.row(set, c.name, c.films, function (y) { return filmTile(y); }, 'In order  ·  ' + c.films.length + ' on your provider');
      settle();
    });
    Nav.screen(app, play);
    dressPage(w, x, parts);
    moreRow(w, x, rows);
    Library.lookUp([x], function () { dressPage(w, x, parts); if (w.isConnected && !rows.contains(Nav.current())) moreRow(w, x, rows); }, true);
    Xtream.filmInfo(x.stream_id).then(function (r) {
      if (!w.isConnected) return;
      var i = (r && r.info) || {};
      parts.extra = i.duration || '';
      if (i.plot || i.description) parts.plot.textContent = i.plot || i.description;
      if (i.cast && !parts.cast.textContent) parts.cast.textContent = 'With ' + i.cast;
      if (i.genre && !x.genre) x.genre = i.genre;
      dressPage(w, x, parts);
      var bg = app.querySelector('.page-art');
      if (bg && i.backdrop_path && !bg.classList.contains('wide')) UI.backdrop(bg, i.backdrop_path, function () { bg.classList.add('wide'); });
      if (r && r.movie_data && r.movie_data.container_extension) x.container_extension = r.movie_data.container_extension;
    }).catch(function () { });
  }

  function otherFilms(x) {
    return function () {
      var id = Xtream.identity(x.name);
      // MP4 copies first: LG lists no TrueHD, and DTS only on some models; both are found in MKVs, hardly ever in MP4s.
      return Promise.resolve(data.films.filter(function (f) { return f.stream_id !== x.stream_id && Xtream.identity(f.name) === id; })
        .sort(function (a, b) { return (b.container_extension === 'mp4' ? 1 : 0) - (a.container_extension === 'mp4' ? 1 : 0); })
        .map(function (f) { return { kind: 'film', id: f.stream_id, words: versionWords(f), name: x.name, ext: f.container_extension, key: 'film:' + x.stream_id }; }));
    };
  }

  function playFilm(x, from, copy) {
    copy = copy || x;
    var key = 'film:' + x.stream_id, placed = Store.place(key);
    var start = from != null ? from : (placed && !placed.done ? placed.pos : 0);
    Player.play({ kind: 'film', id: copy.stream_id, name: plainName(x.name), ext: copy.container_extension, poster: x.stream_icon, key: key, year: Library.of(x).year,
      open: { kind: 'film', id: x.stream_id }, others: otherFilms(x) }, start, function () { redraw(); });
  }

  function seriesPage(x, season) {
    if (tab === 'search' && stack.length === 1) Taste.sought(kindKey(x));
    var w = page(x.cover, x.name, x.backdrop_path);
    var parts = { meta: h('div', 'page-meta', titleLine(x)), plot: h('div', 'plot', x.plot || ''), cast: h('div', 'cast', ''), extra: '' };
    w.appendChild(parts.meta); w.appendChild(parts.plot); w.appendChild(parts.cast);
    var acts = h('div', 'acts');
    w.appendChild(acts);
    var twins = Library.fold(data.series.filter(function (f) { return Library.of(f).id === Library.of(x).id; }));
    parts.buttons = titleButtons(w, x, twins.length ? Library.of(twins.filter(function (t) { return Library.of(t).copies.indexOf(x) >= 0; })[0] || twins[0]).copies : [x]);
    var fav = w.querySelector('.rbtn');
    dressPage(w, x, parts);
    Library.lookUp([x], function () { dressPage(w, x, parts); }, true);
    var seasons = h('div', 'chips');
    w.appendChild(seasons);
    var eps = h('div', 'episodes');
    w.appendChild(eps);
    w.appendChild(h('div', 'loading-words small', 'Getting the episodes…'));
    var rows = h('div', 'page-rows');
    w.appendChild(rows);
    Nav.screen(app, fav);
    Xtream.seriesInfo(x.series_id).then(function (r) {
      if (!w.isConnected) return;                        // the viewer has left the page
      var note = w.querySelector('.loading-words'); if (note) note.remove();
      var all = bySeason(r);
      var nums = Object.keys(all).sort(function (a, b) { return Number(a) - Number(b); });
      var seenEps = Store.get('episodes', {}), many = countEpisodes(r);
      if (seenEps[x.series_id]) { seenEps[x.series_id] = { seen: many, now: many }; Store.set('episodes', seenEps); }
      if (!nums.length) { eps.appendChild(h('div', 'empty', 'No episodes listed yet.')); return; }
      var last = Store.places().filter(function (p) { return p.open && p.open.series === String(x.series_id); })[0];
      var pick = season || (last && last.open.season) || nums[0];
      var lead = null;
      var after = last && last.done ? nextOf(x, all, last) : null;
      if (after) {
        lead = UI.btn('▶   Play ' + after.sub.split('  ·  ')[0], 'primary', function () { playItem(after); });
        if (!season) pick = after.open.season;
      } else if (last && !last.done) {
        lead = UI.btn('▶   Resume ' + last.sub.split('  ·  ')[0], 'primary', function () { resume(last); });
      } else {
        var firstList = all[nums[0]] || [];
        if (firstList[0]) lead = UI.btn('▶   Play S' + nums[0] + ' E' + (firstList[0].episode_num || 1), 'primary', function () { playEpisode(x, nums[0], firstList, 0, all); });
      }
      if (lead) acts.appendChild(lead);
      var firstEp = null;
      nums.forEach(function (n) {
        seasons.appendChild(Nav.make(h('div', 'chip' + (String(n) === String(pick) ? ' current' : ''), 'Season ' + n), function () {
          app._draw = function () { seriesPage(x, n); };
          seriesPage(x, n);
        }));
      });
      var list = all[pick] || all[nums[0]];
      list.forEach(function (e, i) {
        var t = h('div', 'ep');
        t.dataset.id = 'ep:' + e.id;
        t._x = { ep: e, series: x, season: pick, list: list, i: i, all: all };
        var info = e.info || {};
        t.appendChild(UI.art([info.movie_image, info.cover_big, x.cover], 'ep-art', 'E' + (e.episode_num || i + 1)));
        var words = h('div', 'ep-words');
        words.appendChild(h('div', 'ep-title', (e.episode_num ? e.episode_num + '.   ' : '') + (e.title || ('Episode ' + (i + 1))).replace(x.name, '').replace(/^[\s\-–:]+/, '')));
        var p = Store.place('ep:' + e.id);
        var bits = [info.duration, p && !p.done ? Math.max(1, Math.round((p.dur - p.pos) / 60)) + 'm left' : Store.watched('ep:' + e.id) ? 'Watched' : ''].filter(Boolean);
        if (bits.length) words.appendChild(h('div', 'ep-meta', bits.join('  ·  ')));
        if (info.plot) words.appendChild(h('div', 'ep-plot', info.plot));
        t.appendChild(words);
        Nav.make(t, function () { playEpisode(x, pick, list, i, all); });
        if (!firstEp) firstEp = t;
        eps.appendChild(t);
      });
      if (Nav.current() === fav || season || !Nav.current() || !Nav.current().isConnected) Nav.screen(app, season ? seasons.querySelector('.current') : (lead || firstEp || fav));
      moreRow(w, x, rows);
      settle();
    }).catch(function () {
      if (!w.isConnected) return;
      var note = w.querySelector('.loading-words'); if (note) note.textContent = 'The episodes didn\'t load. Back, then try again.';
    });
  }

  /** The episodes by season number. Some providers send a plain list of seasons instead: the episodes say which. */
  function bySeason(r) {
    var e = (r && r.episodes) || {}, out = {};
    Object.keys(e).forEach(function (k) {
      var l = Array.isArray(e[k]) ? e[k] : [];
      if (l.length) out[Array.isArray(e) && l[0].season != null ? String(l[0].season) : k] = l;
    });
    return out;
  }

  /** The episode after a finished one, into the next season if need be; null at the end of the series. */
  function nextOf(x, all, place) {
    var l = all[place.open.season] || [], i = -1;
    l.forEach(function (e, k) { if ('ep:' + e.id === place.key) i = k; });
    return i < 0 ? null : episodeItem(x, place.open.season, l, i, all).next();
  }

  function episodeItem(x, season, list, i, all) {
    var e = list[i];
    return {
      kind: 'episode', id: e.id, ext: e.container_extension, name: plainName(x.name),
      sub: 'S' + season + ' E' + (e.episode_num || i + 1) + (e.title && !/^Episode/i.test(e.title) ? '  ·  ' + e.title.replace(x.name, '').replace(/^[\s\-–:]+/, '') : ''),
      poster: x.cover, key: 'ep:' + e.id, open: { series: String(x.series_id), season: String(season), index: i },
      next: function () {
        if (i + 1 < list.length) return episodeItem(x, season, list, i + 1, all);
        var nums = Object.keys(all || {}).sort(function (a, b) { return Number(a) - Number(b); }), n = nums[nums.indexOf(String(season)) + 1];
        return nums.indexOf(String(season)) >= 0 && n && Number(n) > 0 ? episodeItem(x, n, all[n], 0, all) : null;
      },
      episodes: function () { return { list: list, at: i, item: function (k) { return episodeItem(x, season, list, k, all); } }; },
      others: otherEpisodes(x, season, e.episode_num || i + 1)
    };
  }

  function playItem(it) {
    var placed = Store.place(it.key);
    Player.play(it, placed && !placed.done ? placed.pos : 0, function () { redraw(); });
  }

  function otherEpisodes(x, season, num) {
    return function () {
      var id = Xtream.identity(x.name);
      var twins = data.series.filter(function (s) { return s.series_id !== x.series_id && Xtream.identity(s.name) === id; }).slice(0, 4);
      return Promise.all(twins.map(function (s) {
        return Xtream.seriesInfo(s.series_id).then(function (r) {
          var list = bySeason(r)[String(season)] || [];
          var e = list.filter(function (ep) { return String(ep.episode_num) === String(num); })[0] || list[num - 1];
          return e ? { kind: 'episode', id: e.id, words: versionWords(s).replace(/  ·  MP4|  ·  MKV/, '') + '  ·  ' + String(e.container_extension || '').toUpperCase(), ext: e.container_extension, name: plainName(x.name) } : null;
        }).catch(function () { return null; });
      })).then(function (all) { return all.filter(Boolean).sort(function (a, b) { return (b.ext === 'mp4' ? 1 : 0) - (a.ext === 'mp4' ? 1 : 0); }); });
    };
  }

  function playEpisode(x, season, list, i, all) { playItem(episodeItem(x, season, list, i, all)); }

  var resuming = 0;

  function resume(p) {
    if (p.kind === 'film' || (p.open && p.open.kind === 'film')) {
      var c = byId(data.films, 'stream_id', p.id), x = byId(data.films, 'stream_id', String(p.key).replace('film:', '')) || c;
      if (x) { playFilm(x, null, c || x); return; }
    }
    if (p.open && p.open.series) {
      var s = byId(data.series, 'series_id', p.open.series);
      if (s) {
        toast('Opening ' + plainName(s.name) + '…', 1500);
        var asked = ++resuming, from = app._draw;
        Xtream.seriesInfo(s.series_id).then(function (r) {
          if (asked !== resuming || from !== app._draw || Player.open()) return;   // the viewer has gone elsewhere
          var all = bySeason(r), list = all[p.open.season] || [];
          var i = -1;
          list.forEach(function (e, k) { if (String(e.id) === String(p.id)) i = k; });
          if (i < 0) i = p.open.index || 0;
          if (list[i]) playEpisode(s, p.open.season, list, i, all); else toast('Your provider no longer lists this episode.');
        }).catch(function () { toast('That didn\'t load. Try again in a moment.'); });
        return;
      }
    }
    toast('Your provider no longer lists this.');
  }

  // ---- Search -----------------------------------------------------------------------------------------

  function searchTab(words) {
    var f = frame('search');
    var box = h('div', 'searchbox');
    var input = h('input');
    input.placeholder = 'Search films, series and channels';
    input.value = words || '';
    input.spellcheck = false;
    input.setAttribute('autocapitalize', 'off');
    Nav.make(input, function () { input.focus(); });
    box.appendChild(input);
    if (Phone.able()) box.appendChild(UI.btn('Type on your phone', '', function () { Phone.ask('Search', [{ label: 'A title, channel, actor or director' }], function (v) { keepSearch(v[0]); app._draw = function () { searchTab(v[0]); }; searchTab(v[0]); }); }));
    f.body.appendChild(box);
    var results = h('div', 'results');
    f.body.appendChild(results);
    var t = 0;
    input.addEventListener('input', function () {
      clearTimeout(t);
      t = setTimeout(function () { if (!results.isConnected) return; app._draw = function () { searchTab(input.value); }; fill(results, input.value); }, 350);
    });
    input.addEventListener('keydown', function (e) {
      if (e.keyCode !== Keys.OK) return;
      e.preventDefault(); e.stopPropagation();           // this OK only leaves the box; it must not press the first result
      clearTimeout(t);
      app._draw = function () { searchTab(input.value); };
      fill(results, input.value);
      keepSearch(input.value);
      input.blur();
      var first = results.querySelector('.f');
      if (first) Nav.focus(first);
    });
    fill(results, words || '');
    Nav.screen(app, input);
  }

  function fill(results, words) {
    results.innerHTML = '';
    var w = norm(words), h0 = Store.get('searches', []);
    if (w.length < 2) {
      if (h0.length) {
        var rec = h('div', 'recent');
        rec.appendChild(h('div', 'row-title', 'Searched lately'));
        var line = h('div', 'acts');
        h0.forEach(function (q) { line.appendChild(UI.btn(q, '', function () { app._draw = function () { searchTab(q); }; searchTab(q); })); });
        rec.appendChild(line);
        results.appendChild(rec);
      } else results.appendChild(h('div', 'empty', 'Type a title, a channel, an actor, or a description such as "90s heist film".'));
      return;
    }
    // Names that start with the words first, then a word that does, then anywhere in the name.
    function find(list, name) {
      return list.map(function (x) { var n = norm(name(x)), at = n.indexOf(w); return at < 0 ? null : [at === 0 ? 0 : n[at - 1] === ' ' ? 1 : 2, x]; }).filter(Boolean)
        .sort(function (a, b) { return a[0] - b[0] || (Library.score(b[1]) || 0) - (Library.score(a[1]) || 0); }).slice(0, 40).map(function (p) { return p[1]; });
    }
    var clean = function (x) { return UI.clean(x.name); };
    var films = find(Library.shown('films'), clean), series = find(Library.shown('series'), clean);
    var live = Library.channels().filter(function (c) { return norm(c.name).indexOf(w) >= 0; }).slice(0, 40);
    var people = w.length < 4 ? [] : Library.shown('films').concat(Library.shown('series')).filter(function (x) { var k = Library.info(x); return k && (k.c || []).concat(k.d || []).some(function (n) { return norm(n).indexOf(w) >= 0; }); }).slice(0, 40);
    UI.row(results, 'Films', films, function (x) { return filmTile(x); });
    UI.row(results, 'Series', series, function (x) { return seriesTile(x); });
    UI.row(results, 'Channels', live, function (c) { return channelTile(c, live); });
    UI.row(results, 'With or by "' + words.trim() + '"', people, function (x) { return x.series_id != null ? seriesTile(x) : filmTile(x); });
    if (!films.length && !series.length && !live.length && !people.length) results.appendChild(h('div', 'empty', 'Nothing found for "' + words + '".'));
    scoreLater(films.concat(series));
    // "90s heist film": what the words describe, under any names that match.
    var q = Describe.parse(words), mine = ++describing;
    if (!q) return;
    var slot = h('div', 'compact'), note = h('div', 'grid-title', Describe.said(q) + '  ·  looking…'), grid = h('div', 'grid posters'), none = results.querySelector('.empty'), have = {};
    if (none) none.remove();
    slot.appendChild(h('div', 'row-title', 'Matching your description'));
    slot.appendChild(note); slot.appendChild(grid);
    results.appendChild(slot);
    function show(l) {
      if (mine !== describing || !grid.isConnected) return;
      l.slice(0, 60).forEach(function (x) { var k = kindKey(x); if (!have[k]) { have[k] = true; grid.appendChild(tileFor(x)); } });
      settle();
    }
    Describe.find(q, show).then(function (l) {
      show(l);
      if (mine !== describing || !grid.isConnected) return;
      note.textContent = Describe.said(q) + '  ·  ' + (l.length ? l.length + ' on your provider' : 'nothing on your provider fits');
      scoreLater(l.slice(0, 40));
    });
  }

  var describing = 0;

  function keepSearch(words) {
    words = words.trim();
    if (words.length > 1) Store.set('searches', [words].concat(Store.get('searches', []).filter(function (q) { return q.toLowerCase() !== words.toLowerCase(); })).slice(0, 8));
  }

  function norm(s) {
    return String(s || '').toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/[^a-z0-9 ]/g, ' ').replace(/\s+/g, ' ').trim();
  }

  // ---- Settings -----------------------------------------------------------------------------------------

  function settingsTab() {
    var f = frame('settings');
    var a = Store.account() || {}, s = h('div', 'settings'), keep = Nav.current() ? null : null;
    f.body.appendChild(s);
    function head(t) { s.appendChild(h('div', 'set-head', t)); }
    function row(name, what, value, act) {
      var e = h('div', 'set-row'), w = h('div', 'set-words');
      w.appendChild(h('div', 'set-name', name));
      if (what) w.appendChild(h('div', 'set-what', what));
      e.appendChild(w);
      e.appendChild(h('div', 'set-value', value || ''));
      e.dataset.id = 'set:' + name;
      s.appendChild(act ? Nav.make(e, act) : e);
      return e;
    }
    function choose(title, options, now, then) { return function () { Menu.open(title, options.map(function (o) { return { label: o[1], on: o[0] === now, act: function () { then(o[0]); redraw(); } }; })); }; }
    function chosen(v, options) { return (options.filter(function (o) { return o[0] === v; })[0] || options[0])[1]; }

    head('WHO IS WATCHING');
    var first = row('Your name', 'Shown on the welcome screen', Profile.name() || 'Not set', function () { go(function () { typePage('Your name', '', Profile.name(), 'text', function (v) { Profile.setName(v); }); }); });
    row('People', 'Each has their own list, places and choices', Profile.all().length === 1 ? 'Only you' : Profile.all().length + ' people', whoMenu);
    row('PIN', 'Asked when leaving a child\'s profile', Store.get('pin', '') ? 'Set' : 'Not set', function () { go(function () { typePage('PIN', 'Four digits', '', 'password', function (v) { if (!v) { Store.set('pin', ''); return ''; } if (!/^\d{4}$/.test(v)) return 'Use four digits'; Store.set('pin', v); }); }); });

    head('LIBRARY');
    var ls = Library.langs();
    row('Languages', 'Films and series shown in lists and search', ls.length ? ls.map(Library.cap).join(', ') : 'All', function () { go(languagesPage); });
    var hidden = ['films', 'series', 'live'].reduce(function (n, k) { return n + Library.hiddenCats(k).length; }, 0);
    row('Hide categories', 'Take categories out of the lists', hidden ? hidden + ' hidden' : 'None hidden', function () { go(function () { categoriesPage('films'); }); });
    row('Adult categories', 'Kept out of every list, Home and Search', Store.get('adult', false) ? 'Shown' : 'Hidden', function () { Store.set('adult', !Store.get('adult', false)); prepare(); redraw(); });
    var every = [[0, 'Only when asked'], [3, 'Every 3 hours'], [12, 'Twice a day'], [24, 'Once a day'], [168, 'Once a week']];
    row('Refresh by itself', 'Behind the screen, when Stage opens', chosen(Store.get('refreshHours', 12), every), choose('Refresh by itself', every, Store.get('refreshHours', 12), function (v) { Store.set('refreshHours', v); }));
    row('Refresh lists now', data.live.length + ' channels  ·  ' + data.films.length + ' films  ·  ' + data.series.length + ' series', data.at ? new Date(data.at).toLocaleString([], { hour: 'numeric', minute: '2-digit', day: 'numeric', month: 'short' }) : '', function () { loadAll(false); });
    row('Encore\'s lists', 'Whose popular films and series', Profile.countryName(), choose('Encore\'s lists', Profile.COUNTRIES.map(function (c) { return [c, Profile.countryName(c)]; }), Profile.country(), function (v) { Profile.setCountry(v); heroPicks = []; }));

    head('WATCHING');
    var tongues = [['', 'As the stream has it']].concat(['en', 'hi', 'bn', 'ta', 'te', 'es', 'fr', 'de', 'it', 'ja', 'ko'].map(function (c) { return [c, Player.tongue(c)]; }));
    row('Audio language', 'What every title starts in, when it has it', chosen(Store.get('audioLang', ''), tongues), choose('Audio language', tongues, Store.get('audioLang', ''), function (v) { Store.set('audioLang', v); }));
    var subs = [['', 'Off']].concat(tongues.slice(1));
    row('Subtitles', 'Turned on when a title has this language', chosen(Store.get('subLang', ''), subs), choose('Subtitles', subs, Store.get('subLang', ''), function (v) { Store.set('subLang', v); }));
    row('Subtitles from OpenSubtitles', 'For titles that come without any. Needs your own free key', Store.get('oskey', '') ? 'Key set' : 'Not set up', function () { go(function () { typePage('OpenSubtitles key', 'From your profile on opensubtitles.com, under API consumers. Kept only on this TV', '', 'password', function (v) { Store.set('oskey', v); }); }); });
    var next = [[true, 'On'], [false, 'Off']];
    row('Play the next episode', 'By itself at the end of one', chosen(Store.get('autoNext', true), next), function () { Store.set('autoNext', !Store.get('autoNext', true)); redraw(); });
    row('Clear Continue Watching', 'Empties the Continue Watching row', '', function () { Menu.open('Clear Continue Watching?', [{ label: 'Clear it', red: true, act: function () { Store.set('places', []); toast('Continue Watching cleared'); redraw(); } }, { label: 'Keep it', act: function () { } }]); });

    row('Switch to a backup by itself', 'When a channel won\'t play and your provider has it twice', Store.get('autoBackup', true) ? 'On' : 'Off', function () { Store.set('autoBackup', !Store.get('autoBackup', true)); redraw(); });
    var opens = [['', 'Home'], ['last', 'The last channel'], ['live', 'Live TV'], ['guide', 'TV Guide'], ['encore', 'Encore']];
    row('Stage opens on', '', chosen(Store.get('startOn', ''), opens), choose('Stage opens on', opens, Store.get('startOn', ''), function (v) { Store.set('startOn', v); }));

    head('THIS APP');
    row('Check for an update', 'From this project on GitHub, signed; used the next time Stage opens', Update.ready() ? 'Ready: ' + Update.ready().name : 'Version ' + Boot.running().name, function () {
      if (Update.ready()) { Menu.open('Version ' + Update.ready().name + ' is ready', [{ label: 'Start it now', act: function () { location.reload(); } }, { label: 'The next time Stage opens', act: function () { } }]); return; }
      toast('Looking…');
      Update.check().then(function (r) {
        toast({ none: 'You have the newest version', ready: 'An update is ready. Press OK here again to start it.', install: 'There is a bigger update: it needs installing from a computer once', refused: 'An update was refused: its signature didn\'t match', offline: 'Couldn\'t reach GitHub. Try again later.' }[r], 5000);
        if (tab === 'settings' && !stack.length) redraw();
      });
    });
    row('Update by itself', 'Looks once a day', Store.get('autoUpdate', true) ? 'On' : 'Off', function () { Store.set('autoUpdate', !Store.get('autoUpdate', true)); redraw(); });

    head('ACCOUNT');
    row('Signed in', hostOf(a.server) + (a.maxConnections ? '  ·  ' + a.maxConnections + (a.maxConnections === 1 ? ' screen at a time' : ' screens at a time') : ''), a.expires ? 'Until ' + new Date(a.expires).toLocaleDateString([], { day: 'numeric', month: 'short', year: 'numeric' }) : '', null);
    row('Recent problems', 'What didn\'t play, and why', '', function () { go(problemsPage); });
    if (Profile.devUntil()) row('LG Developer Mode', 'Stage opens until then. Its Developer Mode app has an Extend button', new Date(Profile.devUntil()).toLocaleDateString([], { day: 'numeric', month: 'long', year: 'numeric' }), null);
    row('Sign out', 'Removes the account from this TV', '', function () { Menu.open('Sign out?', [{ label: 'Sign out', red: true, act: function () { Store.setAccount(null); Cache.clear(); signIn(); } }, { label: 'Stay signed in', act: function () { } }]); });
    s.appendChild(h('div', 'set-line dim small', 'Hold OK on a title or channel for more. Watching a channel: ▲ ▼ change it, OK lists channels, ◀ goes to the last one, ▶ is options. A film: ◀ ▶ jump, ▼ is options. Colour buttons: red puts the picture in a corner, green is more, yellow is your list, blue is the Guide.'));
    s.appendChild(h('div', 'set-line dim small', 'Stage for LG ' + Boot.running().name + '   ·   lists and scores from JustWatch, games from ESPN, weather from Open-Meteo'));
    Nav.screen(app, first);
  }

  /** What didn't play lately, in plain words: something to photograph when asking for help. Holds no address or account. */
  function problemsPage() {
    var f = frame('settings'), l = JSON.parse(localStorage.getItem('stage.failures') || '[]').slice(0, 25);
    f.body.appendChild(h('div', 'encore-title', 'Recent problems'));
    var box = h('div', 'settings');
    f.body.appendChild(box);
    l.forEach(function (p) {
      var e = h('div', 'set-row'), w = h('div', 'set-words');
      var why = /refused|error 4/.test(p.why) ? 'The provider refused it' : /error 2|ended|dry/.test(p.why) ? 'The connection dropped' : /start|picture|froze/.test(p.why) ? 'No picture came' : p.why;
      w.appendChild(h('div', 'set-name', p.name + (p.sub ? '  ·  ' + p.sub : '')));
      w.appendChild(h('div', 'set-what', why + (p.played ? ' after ' + Math.round(p.played / 1000) + ' s' : '') + '  ·  ' + p.kind + ' ' + p.id + (p.ext ? '.' + p.ext : '')));
      e.appendChild(w);
      e.appendChild(h('div', 'set-value', new Date(p.at).toLocaleString([], { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' })));
      box.appendChild(Nav.make(e));
    });
    if (!l.length) box.appendChild(h('div', 'empty', 'None. Everything asked for has played.'));
    Nav.screen(app, box.querySelector('.f') || f.tab);
  }

  /** One box to type in. `save` gets the words and returns a complaint, or nothing when all is well. */
  function typePage(title, what, value, type, save) {
    app.innerHTML = '';
    var s = h('div', 'signin');
    s.appendChild(h('div', 'page-title', title));
    if (what) s.appendChild(h('div', 'lede', what));
    var f = field('', '', type, value), err = h('div', 'err', ''), acts = h('div', 'acts');
    s.appendChild(f.box);
    var done = function () { var bad = save(f.input.value.trim()); if (bad) { err.textContent = bad; return; } document.activeElement.blur(); back(); };
    acts.appendChild(UI.btn('Save', 'primary', done));
    if (Phone.able()) acts.appendChild(UI.btn('Type on your phone', '', function () { Phone.ask(title, [{ label: title, secret: type === 'password' }], function (v) { f.input.value = v[0]; done(); }); }));
    acts.appendChild(UI.btn('Cancel', '', back));
    s.appendChild(acts); s.appendChild(err);
    app.appendChild(s);
    Nav.screen(app, f.input);
  }

  function tickPage(title, what, items, isOn, toggle, top) {
    app.innerHTML = '';
    var p = h('div', 'ticks');
    p.appendChild(h('div', 'page-title', title));
    p.appendChild(h('div', 'lede', what));
    if (top) p.appendChild(top);
    var l = h('div', 'grid-wrap ticklist');
    items.forEach(function (it) {
      var e = h('div', 'tick' + (isOn(it) ? ' chosen' : ''));
      e.appendChild(h('span', 'menu-tick', isOn(it) ? '✓' : ''));
      e.appendChild(h('span', 'menu-label', it.label));
      if (it.value) e.appendChild(h('span', 'menu-value', it.value));
      l.appendChild(Nav.make(e, function () { toggle(it); e.classList.toggle('chosen', isOn(it)); e.firstChild.textContent = isOn(it) ? '✓' : ''; }));
    });
    p.appendChild(l);
    app.appendChild(p);
    Nav.screen(app, l.querySelector('.f') || p.querySelector('.f'));
  }

  function languagesPage() {
    var items = Library.languagesFound().map(function (l) { return { id: l[0], label: Library.cap(l[0]), value: l[1] + ' titles' }; });
    items.push({ id: '?', label: 'Titles with no language stated', value: '' });
    tickPage('Languages', 'None ticked: every language. OK ticks one; Back when done.', items,
      function (it) { return it.id === '?' ? Store.get('langUnknown', true) : Library.langs().indexOf(it.id) >= 0; },
      function (it) { if (it.id === '?') Store.set('langUnknown', !Store.get('langUnknown', true)); else { var l = Library.langs(), i = l.indexOf(it.id); if (i >= 0) l.splice(i, 1); else l.push(it.id); Store.set('langs', l); } prepare(); });
  }

  function categoriesPage(kind) {
    var all = kind === 'films' ? data.filmCats : kind === 'series' ? data.seriesCats : data.liveCats;
    var chips = h('div', 'chips');
    [['films', 'Films'], ['series', 'Series'], ['live', 'Channels']].forEach(function (k) { chips.appendChild(Nav.make(h('div', 'chip' + (k[0] === kind ? ' current' : ''), k[1]), function () { app._draw = function () { categoriesPage(k[0]); }; categoriesPage(k[0]); })); });
    tickPage('Categories', 'Ticked ones are shown. OK takes one out or puts it back; Back when done.', all.map(function (c) { return { id: String(c.category_id), label: c.category_name }; }),
      function (it) { return Library.hiddenCats(kind).indexOf(it.id) < 0; },
      function (it) { var l = Library.hiddenCats(kind), i = l.indexOf(it.id); if (i >= 0) l.splice(i, 1); else l.push(it.id); Store.set('hidden.' + kind, l); prepare(); }, chips);
  }

  // ---- people ---------------------------------------------------------------------------------------------

  function whoMenu() {
    var rows = Profile.all().map(function (p) { return { label: p.name + (p.kid ? '  ·  child' : ''), on: p.id === Profile.id(), act: function () { if (p.id !== Profile.id()) leaveKid(function () { switchTo(p.id); }); } }; });
    if (!Profile.kid()) {
      if (Profile.all().length < 6) rows.push({ label: 'Add a person', act: function () { newPerson(false); } }, { label: 'Add a child', act: function () { newPerson(true); } });
      Profile.all().filter(function (p) { return p.kid; }).forEach(function (p) { rows.push({ label: p.name + '\'s bedtime', value: p.bed ? p.bed : 'Off', act: function () { Menu.open('Bedtime for ' + p.name, ['', '18:30', '19:00', '19:30', '20:00', '20:30', '21:00', '21:30', '22:00'].map(function (t) { return { label: t || 'Off', on: (p.bed || '') === t, act: function () { Profile.setBed(p.id, t); toast(t ? 'From ' + t + ' until 6 in the morning, ' + p.name + '\'s profile plays nothing' : 'No bedtime', 4000); } }; }), null, whoMenu); } }); });
      if (Profile.all().length > 1) rows.push({ label: 'Remove a person', red: true, act: function () { Menu.open('Remove, with their lists?', Profile.all().slice(1).map(function (p) { return { label: p.name, red: true, act: function () { var me = Profile.id() === p.id; Profile.remove(p.id); toast(p.name + ' removed'); if (me) switchTo('main'); else redraw(); } }; }), null, whoMenu); } });
      if (LG.able()) rows.push({ label: 'TV inputs', act: LG.inputs });
      rows.push({ label: 'Settings', act: function () { if (tab !== 'settings') openTab('settings'); } });
    }
    Menu.open('Who\'s watching?', rows);
  }

  /** A child's bedtime: from then until six nothing plays, and what is playing stops. */
  function bedtime() {
    if (!Profile.asleep()) return false;
    if (Player.on()) Player.stop();
    toast('It\'s bedtime. See you in the morning.', 5000);
    return true;
  }
  setInterval(function () { if (Player.on()) bedtime(); }, 30000);

  function newPerson(kid) {
    go(function () { typePage(kid ? 'The child\'s name' : 'Their name', kid ? 'No adult categories, no Settings. Set a PIN in Settings so only you can switch back.' : '', '', 'text', function (v) {
      if (!v) return 'Type a name';
      var p = Profile.add(v, kid);
      setTimeout(function () { switchTo(p.id); }, 0);
    }); });
  }

  /** Out of a child's profile only with the PIN, when one is set. */
  function leaveKid(then) {
    var pin = Store.get('pin', '');
    if (!Profile.kid() || !pin) { then(); return; }
    go(function () { typePage('PIN', 'To leave ' + Profile.name() + '\'s profile', '', 'password', function (v) { if (v !== pin) return 'That isn\'t the PIN'; setTimeout(then, 0); }); });
  }

  function switchTo(id) {
    Profile.use(id);
    stack = [];
    prepare();
    welcome();
    openTab('home', home);
    setTimeout(welcomeDone, 900);
  }

  // ---- the menu for a tile (OK held, or the green button) ---------------------------------------------

  function tileMenu(el) {
    var x = el._x, rows = [];
    if (!x) return;
    function add(label, act, red) { rows.push({ label: label, act: act, red: red }); }
    var again = function (words) { if (words) toast(words); redraw(); };
    if (x.going) {
      var p = x.going, key = p.key, title = p.open && p.open.series ? byId(data.series, 'series_id', p.open.series) : byId(data.films, 'stream_id', p.id);
      add(p.up ? 'Play' : 'Resume', function () { resume(p); });
      if (title) add('Open its page', function () { go(function () { titlePage(title); }); });
      if (!p.up) add('Mark as watched', function () { p.pos = p.dur; Store.savePlace(p); again('Marked as watched'); });
      add('Take out of Continue Watching', function () { Store.dropPlace(p.up || key); again('Taken out'); }, true);
      Menu.open(p.name, rows); return;
    }
    if (x.ep) {
      var k = 'ep:' + x.ep.id;
      add('Play', function () { playEpisode(x.series, x.season, x.list, x.i, x.all); });
      if (Store.place(k) && !Store.place(k).done) add('Start over', function () { Store.dropPlace(k); playEpisode(x.series, x.season, x.list, x.i, x.all); });
      add(Store.watched(k) ? 'Mark as not watched' : 'Mark as watched', function () { Store.setWatched(k, !Store.watched(k)); again(); });
      add('Mark all up to here as watched', function () { x.list.slice(0, x.i + 1).forEach(function (e) { Store.setWatched('ep:' + e.id, true); }); again('Marked as watched'); });
      Menu.open('Episode ' + (x.ep.episode_num || x.i + 1), rows); return;
    }
    if (el.classList.contains('chan')) {
      var fav = 'live:' + x.stream_id, others = Library.sameChannel(x);
      add('Watch', function () { Nav.press(); });
      add(Store.isFav(fav) ? 'Remove from favourites' : 'Add to favourites', function () { var on = Store.toggleFav(fav); again(on ? 'Added to Favourites' : 'Removed from Favourites'); });
      if (Store.isFav(fav) && Store.favs().filter(function (k) { return k.indexOf('live:') === 0; }).length > 1) add('Move in favourites', function () {
        Menu.open('Move ' + x.name, [['To the front', 0], ['Earlier', -1], ['Later', 1]].map(function (m) { return { label: m[0], act: function () { Store.moveFav(fav, m[1]); again(); } }; }), null, function () { tileMenu(el); });
      });
      if (others.length) add('Other versions   ·   ' + others.length, function () { Menu.open(x.name, others.map(function (c) { return { label: c.name, act: function () { playLive(c, [x].concat(others)); } }; }), null, function () { tileMenu(el); }); });
      if (Store.recentLive().map(String).indexOf(String(x.stream_id)) >= 0) add('Take out of Recently Watched', function () { Store.set('recentLive', Store.recentLive().filter(function (i) { return String(i) !== String(x.stream_id); })); again('Taken out'); });
      if (!Profile.kid()) add('Hide this category', function () { hideCat('live', x.category_id); }, true);
      Menu.open(x.name, rows); return;
    }
    var id = kindKey(x), series = x.series_id != null;
    if (!series) add(Store.place(id) && !Store.place(id).done ? 'Resume' : 'Play', function () { playFilm(x); });
    if (!series && Store.place(id) && !Store.place(id).done) add('Play from the beginning', function () { playFilm(x, 0); });
    add('Open its page', function () { go(function () { titlePage(x); }); });
    add(Store.isFav(id) ? 'Remove from My List' : 'Add to My List', function () { var on = Store.toggleFav(id); again(on ? 'Added to My List' : 'Removed from My List'); });
    add(Store.watched(id) ? 'Mark as not watched' : 'Mark as watched', function () { Store.setWatched(id, !Store.watched(id)); again(); });
    add(Store.liked(id) > 0 ? 'No longer like' : 'Like', function () { Store.like(id, Store.liked(id) > 0 ? 0 : 1); again(Store.liked(id) > 0 ? 'More like this will turn up in Encore' : ''); });
    add(Store.liked(id) < 0 ? 'Allow in suggestions again' : 'Not for me', function () { Store.like(id, Store.liked(id) < 0 ? 0 : -1); again(Store.liked(id) < 0 ? 'Kept out of suggestions' : ''); });
    add('More like this', function () { go(function () { likePage(x); }); });
    if (!Profile.kid()) add('Hide this category', function () { hideCat(series ? 'series' : 'films', x.category_id); }, true);
    Menu.open(UI.clean(x.name), rows);
  }

  function hideCat(kind, id) {
    Store.set('hidden.' + kind, Library.hiddenCats(kind).concat([String(id)]));
    prepare();
    toast('Hidden. Settings, Hide categories, brings it back.', 4000);
    redraw();
  }

  function likePage(x) {
    var f = frame(tab), seen = seenKeys(), list = Library.like(x, function (y) { return seen[kindKey(y)]; });
    f.body.appendChild(h('div', 'encore-title', 'More like ' + UI.clean(x.name)));
    var grid = h('div', 'grid posters');
    f.body.appendChild(grid);
    list.forEach(function (y) { grid.appendChild(y.series_id != null ? seriesTile(y) : filmTile(y)); });
    if (!list.length) grid.appendChild(h('div', 'empty', 'Nothing close to it on your provider yet.'));
    scoreLater(list);
    Nav.screen(app, grid.querySelector('.f') || f.tab);
  }

  function hostOf(server) {
    try { return new URL(server).hostname.replace(/^([^.]{2})[^.]*/, '$1•••'); } catch (e) { return 'your provider'; }
  }

  DRAW = { home: home, encore: function () { encoreTab(); }, live: function () { liveTab(); }, films: function () { catalogue('films'); }, series: function () { catalogue('series'); },
    search: function () { searchTab(); }, settings: settingsTab };

  /*
   * For screens in files of their own (guide.js, sports.js), loaded after this one:
   *   addTab(id, label, draw, after)  a tab after the tab `after`; draw() draws the whole screen, starting with frame(id)
   *   onKeys(id, fn)                  fn(keyCode) sees keys first while that tab is in front; true when it used the key
   *   homeRow(fn)                     fn(box) may fill a box near the top of Home, now or later (call settle() after)
   *   data()                          {live, liveCats, films, filmCats, series, seriesCats}
   */
  var keyFns = {}, homeFns = [];
  window.Stage = {
    addTab: function (id, label, draw, after) {
      var at = TABS.map(function (t) { return t[0]; }).indexOf(after);
      TABS.splice(at < 0 ? TABS.length - 1 : at + 1, 0, [id, label]);
      DRAW[id] = draw;
    },
    onKeys: function (id, fn) { keyFns[id] = fn; },
    homeRow: function (fn) { homeFns.push(fn); },
    data: function () { return data; },
    frame: frame, go: go, tileMenu: tileMenu, openTab: openTab, redraw: redraw, settle: settle, playLive: playLive, byId: byId,
    /** Plays any player item ({kind, id, name, ...}, see player.js) and redraws the screen after. */
    play: function (item, from) { Player.play(item, from || 0, function () { redraw(); }); }
  };

  /** After the player closes, the screen is drawn again (Continue Watching and stars are fresh), keeping the place. */
  function redraw() {
    if (!app._draw) return;
    var sp = spot();
    app._draw();
    toSpot(sp);
  }

  function askLeave() {
    var t = document.getElementById('toast');
    if (t.classList.contains('show') && t.textContent === 'Press Back again to close Stage') {
      try { if (window.webOS && webOS.platformBack) webOS.platformBack(); else window.close(); } catch (e) { window.close(); }
      return;
    }
    toast('Press Back again to close Stage', 2500);
  }

  // ---- keys -------------------------------------------------------------------------------------------------

  document.addEventListener('keydown', function (e) {
    var k = e.keyCode;
    keysPressed++;
    if (Player.open()) { if (e.repeat && k === Keys.OK) { e.preventDefault(); return; } if (Player.key(k)) e.preventDefault(); return; }
    if (Player.mini() && k === Keys.RED) { Player.full(); e.preventDefault(); return; }
    if (Player.mini() && k === Keys.STOP) { Player.stop(); e.preventDefault(); return; }
    if (!stack.length && keyFns[tab] && keyFns[tab](k)) { e.preventDefault(); return; }
    var inInput = document.activeElement && document.activeElement.tagName === 'INPUT';
    if (inInput && (k === Keys.LEFT || k === Keys.RIGHT || k === Keys.BACKSPACE)) return;
    if (k !== Keys.OK) Nav.cancelHold();
    if (k === Keys.UP) { Nav.move('up'); e.preventDefault(); }
    else if (k === Keys.DOWN) { Nav.move('down'); e.preventDefault(); }
    else if (k === Keys.LEFT) { Nav.move('left'); e.preventDefault(); }
    else if (k === Keys.RIGHT) { Nav.move('right'); e.preventDefault(); }
    else if (k === Keys.OK) { if (!inInput) { Nav.okDown(e.repeat, tileMenu); e.preventDefault(); } }
    else if (k === Keys.BACK || k === Keys.ESC) { if (inInput) document.activeElement.blur(); back(); e.preventDefault(); }
    else if ((k === Keys.PLAY || k === Keys.PLAYPAUSE) && Nav.current() && Nav.current()._x) { playTile(Nav.current()); e.preventDefault(); }
    else if ((k === Keys.CH_UP || k === Keys.CH_DOWN) && !inInput) { for (var n = 0; n < 3; n++) Nav.move(k === Keys.CH_UP ? 'up' : 'down'); e.preventDefault(); }
    else if (k === Keys.YELLOW) { favCurrent(); e.preventDefault(); }
    else if (k === Keys.BLUE && DRAW.guide) { if (tab !== 'guide' || stack.length) openTab('guide'); e.preventDefault(); }
    else if (k === Keys.GREEN || k === Keys.INFO) { if (Nav.current()) tileMenu(Nav.current()); e.preventDefault(); }
  });
  document.addEventListener('keyup', function (e) { if (e.keyCode === Keys.OK && !Player.open() && !Menu.isOpen()) Nav.okUp(); });

  /** The Play button on a tile: straight to it, with no page between. */
  function playTile(el) {
    var x = el._x;
    if (x.going || x.ep || el.classList.contains('chan')) { Nav.press(); return; }
    if (x.series_id == null) { playFilm(x); return; }
    var p = Store.unfinished().filter(function (q) { return q.open && String(q.open.series) === String(x.series_id); })[0];
    if (p) resume(p); else Nav.press();
  }

  /** Yellow: a channel in or out of Favourites, a title in or out of My List. */
  function favCurrent() {
    var cur = Nav.current(), x = cur && cur._x;
    if (!x || x.going || x.ep) return;
    var chan = cur.classList.contains('chan'), key = chan ? 'live:' + x.stream_id : kindKey(x), on = Store.toggleFav(key);
    toast(UI.clean(x.name) + (on ? ' added to ' : ' removed from ') + (chan ? 'Favourites' : 'My List'));
    if (!chan) return;
    var star = cur.querySelector('.star');
    if (on && !star) cur.appendChild(h('div', 'star', '★'));
    if (!on && star) star.remove();
  }

  // ---- start ------------------------------------------------------------------------------------------------

  Player.init();
  Player.onFinished = finished;
  // "Play Oppenheimer": the closest name; a film plays, a series opens. Otherwise what was said is searched for.
  LG.listen(function (words) {
    var w = norm(words), hit = function (l) { return l.filter(function (x) { return norm(UI.clean(x.name)) === w; })[0]; };
    var c = hit(Library.channels()), f = hit(Library.shown('films')), s = hit(Library.shown('series'));
    if (f) playFilm(f); else if (s) go(function () { seriesPage(s); }); else if (c) playLive(c, [c]); else { if (Player.open()) Player.corner(); openTab('search', function () { searchTab(words); }); }
  });
  Player.allowed = function () { return !bedtime(); };
  var a = Store.account();
  if (a) {
    Xtream.set(a);
    Player.setLimits({ oneConnection: a.maxConnections === 1, formats: a.formats });
    if (a.maxConnections == null || !a.formats || a.alt == null) Xtream.signIn(a.server, a.user, a.pass).then(function (fresh) {
      Store.setAccount(fresh);
      Player.setLimits({ oneConnection: fresh.maxConnections === 1, formats: fresh.formats });
    }).catch(function () { });
    start(false);
  } else signIn();
})();
