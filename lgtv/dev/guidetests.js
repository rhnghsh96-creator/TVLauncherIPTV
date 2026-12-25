/*
 * TV Guide tests against the stand-in, driven with keys as a remote does it. Never against a real provider.
 * Load index.html from dev/standin.py, sign in as test/test, then in the console:
 *   await import('/dev/guidetests.js'); await GuideTests.run()        (or run(['reminder']) for some)
 * The stand-in's channels by the last digit of their id: 4 has no guide, 6 only the short form, 9 a broken full table;
 * ids that divide by 3 keep three days of catch-up. Its clock is in Kathmandu. A category holds two last digits: News 0
 * and 5, Sports 1 and 6, Kids 2 and 7, Movies 3 and 8, the long one 4 and 9. 1005 and 1010 play badly on purpose.
 */
window.GuideTests = (function () {
  function S(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }
  function K(k, n) { for (var i = 0; i < (n || 1); i++) document.dispatchEvent(new KeyboardEvent('keydown', { keyCode: k, which: k, bubbles: true, cancelable: true })); }
  function $(q) { return document.querySelector(q); }
  function all(q) { return Array.prototype.slice.call(document.querySelectorAll(q)); }
  function get(p) { return fetch(p).then(function (r) { return r.json(); }); }
  function tab(n) { all('.tab').filter(function (t) { return t.textContent === n; })[0].click(); }
  async function until(ms, f) { var t = Date.now(); while (Date.now() - t < ms) { var r = await f(); if (r) return r; await S(50); } return false; }
  function L() { return Guide.look(); }
  var LONG = 'A category with a very long name to check how it is cut on the side';
  function keeps(id) { return id % 3 === 0 && id > 1010 && [4, 6, 9].indexOf(id % 10) < 0; }
  function show() { return L().cell.show; }
  function toast() { var t = $('#toast'); return t.classList.contains('show') ? t.textContent : ''; }
  function onGrid() { return Nav.current() === $('.g-grid'); }
  var v = document.getElementById('video'), HOUR = 3600000;
  function plays() { return Player.open() && !v.paused && v.currentTime > 0.2; }
  async function leave() { for (var i = 0; i < 6 && Player.open(); i++) { Player.key(Keys.BACK); await S(50); } }
  async function cat(name) { tab('Home'); await S(100); tab('TV Guide'); var c = all('.guide .chip').filter(function (x) { return x.textContent === name; })[0]; c.click(); await until(4000, function () { return !all('.g-show').some(function (e) { return /Getting/.test(e.textContent); }); }); }
  /** Down to the first channel at or below the selected one that `f` accepts; its programmes in. */
  async function to(f) { for (var i = 0; i < 40 && !f(Number(L().channel.stream_id)); i++) K(Keys.DOWN); var id = L().channel.stream_id; if (!f(Number(id))) throw 'no such channel here'; await until(4000, function () { return L().kept.has(id); }); return f(Number(id)); }
  function set(q) { return fetch('/dev/set?linger=0.2&' + (q || '')); }
  function forget() { L().kept.clear(); }
  function clipped(e) { return e.scrollWidth > e.clientWidth + 1 || e.scrollHeight > e.clientHeight + 1; }
  function kathmandu(t) { return new Date(t + 5.75 * HOUR).toISOString().slice(0, 16).replace('T', ':').replace(/:(\d\d)$/, '-$1'); }

  var T = {
    grid: async function () {
      await cat('News');
      var c = L(), row = $('.g-row.sel'), s = show(), now = Date.now();
      if (all('.g-row').length !== 7) return all('.g-row').length + ' rows';
      if (!row.querySelector('.g-logo') || row.querySelector('.g-name').textContent !== c.channel.name) return 'no channel';
      if (all('.g-time').length !== 4) return 'no times';
      if (!s || s.start > now || s.stop <= now) return 'not on now';
      if ($('.g-title').textContent !== s.title || $('.g-about').textContent !== s.about || !/made-up/.test(s.about)) return 'panel wrong';
      if ($('.g-kicker').textContent.indexOf(c.channel.name) !== 0 || !/On now, .* left/.test($('.g-kicker').textContent)) return $('.g-kicker').textContent;
      if (!$('.g-cell.sel .g-when').textContent) return 'no time in the block';
      var x = $('.g-line').getBoundingClientRect().left / Fit.scale, want = 80 + 380 + (now - c.st.view) / (2 * HOUR) * 1380;
      return Math.abs(x - want) < 12 || 'now line at ' + x + ', not ' + want;
    },
    categories: async function () {
      var c = L().channel || Stage.data().live[4], key = 'live:' + c.stream_id;
      if (!Store.isFav(key)) Store.toggleFav(key);
      tab('Home'); tab('TV Guide');
      var chips = all('.guide .chip').map(function (x) { return x.textContent; });
      if (chips[0] !== 'Favourites' || chips.length !== 2 + Library.categories('live').length) return chips.join();
      await cat('Favourites');
      if (L().list.length !== Store.favs().filter(function (k) { return k.indexOf('live:') === 0; }).length || !L().list.some(function (x) { return x === c; })) return 'favourites wrong';
      K(Keys.UP);
      if ($('.chip.on') !== all('.guide .chip')[0] || onGrid()) return 'Up did not reach the categories';
      K(Keys.RIGHT, 3); K(Keys.OK);
      await S(100);
      return onGrid() && $('.chip.current').textContent === 'Sports' && all('.chip.on').length === 0 && L().list.every(function (x) { return x.category_id === '2'; });
    },
    hiddenCategories: async function () {
      var cats = Library.categories, chans = Library.channels;
      Library.categories = function (k) { return cats(k).filter(function (c) { return c.category_name !== 'Sports'; }); };
      Library.channels = function () { return chans().filter(function (c) { return c.category_id !== '2'; }); };
      try { await cat('All channels'); return L().list.length > 100 && !L().list.some(function (c) { return c.category_id === '2'; }) && !all('.chip').some(function (c) { return c.textContent === 'Sports'; }); }
      finally { Library.categories = cats; Library.channels = chans; }
    },
    noFavourites: async function () {
      Store.set('favs', []);
      await cat('Favourites');
      if (!/yellow/.test($('.g-grid').textContent)) return 'no words';
      K(Keys.DOWN); K(Keys.LEFT); K(Keys.OK); K(Keys.YELLOW); K(Keys.CH_DOWN);
      return Nav.current().isConnected && !Player.open();
    },
    arrowsKeepTime: async function () {
      await cat('News');
      var a = show(); K(Keys.RIGHT, 2);
      var b = show(), t = L().st.anchor;
      if (!b || b.start < a.stop) return 'did not move on';
      var from = L().channel; K(Keys.DOWN, 3);
      if (L().channel === from || L().st.anchor !== t) return 'time not kept';
      await S(700);
      if (L().cell.start > t || L().cell.stop <= t) return 'another time is selected';
      K(Keys.UP, 3);
      if (L().channel !== from || show().start !== b.start) return 'did not come back';
      K(Keys.LEFT, 2);
      return show().start === a.start && L().st.now;
    },
    edgesHold: async function () {
      await cat('News');
      await to(function (id) { return id % 3 !== 0 && ![4, 6, 9].includes(id % 10); });
      K(Keys.LEFT, 80); var lo = L().st.anchor; K(Keys.LEFT, 5);
      if (L().st.anchor !== lo || lo < Date.now() - 6 * HOUR) return 'left edge';
      K(Keys.RIGHT, 300); var hi = L().st.anchor; K(Keys.RIGHT, 5);
      if (L().st.anchor !== hi || hi > Date.now() + 49 * HOUR || hi < Date.now() + 20 * HOUR) return 'right edge';
      if (L().cell.start !== hi) return 'the selected one is not in the window';
      var r = $('.g-cell.sel').getBoundingClientRect(), g = $('.g-strip').getBoundingClientRect();
      return onGrid() && r.left >= g.left - 1 && r.right <= g.right + 1;
    },
    pages: async function () {
      await cat('All channels');
      K(Keys.CH_DOWN, 2);
      if (L().st.sel !== 14) return 'at ' + L().st.sel;
      K(Keys.CH_UP);
      if (L().st.sel !== 7) return 'back at ' + L().st.sel;
      K(Keys.CH_UP, 3);
      return L().st.sel === 0 && $('.g-row.sel .g-name').textContent === L().list[0].name;
    },
    back: async function () {
      await cat('News');
      K(Keys.RIGHT, 4); K(Keys.DOWN, 2);
      var c = L().channel;
      K(Keys.BACK);
      if (!$('.guide') || !L().st.now || L().channel !== c) return 'did not go to now';
      K(Keys.BACK);
      await S(100);
      return !$('.guide') && $('.tab.current').textContent === 'Home';
    },
    okPlays: async function () {
      await cat('News'); v.muted = true;
      await to(function (id) { return id !== 1005 && id !== 1010 && id > 1010; });
      var c = L().channel; K(Keys.OK);
      if (!await until(6000, plays) || $('#osdTitle').textContent !== c.name) return 'did not play';
      var asked = (await get('/dev/log')).filter(function (r) { return r.kind === 'live'; });
      if (!asked.length || asked.some(function (r) { return r.id !== String(c.stream_id); })) return 'other streams were opened';
      await leave(); await S(200);
      return $('.guide') && onGrid() && L().channel === c && L().st.now;
    },
    reminderSetAndRemoved: async function () {
      await cat('Sports'); await to(function (id) { return id % 10 === 1; });
      K(Keys.RIGHT, 2);
      var s = show(), c = L().channel;
      K(Keys.OK);
      if (Player.open()) return 'played it';
      if (!Guide.reminders.has(c.stream_id, s.start) || !/^Reminder set/.test(toast()) || !$('.g-cell.sel .g-bell')) return 'not set';
      if (!/Remove/.test($('.g-help').textContent)) return 'help not changed';
      if (JSON.parse(localStorage.getItem('stage.reminders')).length !== 1) return 'not stored';
      K(Keys.OK);
      return !Guide.reminders.has(c.stream_id, s.start) && !$('.g-bell') && toast() === 'Reminder removed';
    },
    reminder: async function () {
      v.muted = true;
      tab('Films'); await S(200);
      var c = Stage.data().live[20];
      Guide.reminders.toggle(c, { title: 'The Big Match', start: Date.now() + 1500, stop: Date.now() + HOUR });
      Guide.reminders.look(); if ($('.reminder')) return 'too early';
      if (!await until(6000, function () { return $('.reminder'); })) return 'no notice';
      var words = $('.reminder').textContent;
      if (!/The Big Match/.test(words) || !/is on now/.test(words) || words.indexOf(c.name) < 0 || !/OK to watch/.test(words)) return words;
      if (Guide.reminders.all().length) return 'would be told twice';
      var was = Nav.current(); K(Keys.DOWN); if (!$('.reminder') || Nav.current() === was) return 'other keys were taken';
      await S(800); K(Keys.OK);
      if ($('.reminder') || !await until(6000, plays) || $('#osdTitle').textContent !== c.name) return 'OK did not watch';
      await leave(); await S(200);
      return $('.tab.current').textContent === 'Films';
    },
    reminderBack: async function () {
      tab('Films'); await S(200);
      Guide.reminders.toggle(Stage.data().live[20], { title: 'X', start: Date.now() - 1000, stop: Date.now() + HOUR });
      if (!await until(4000, function () { return $('.reminder'); })) return 'no notice';
      await S(800); K(Keys.BACK);
      return !$('.reminder') && !Player.open() && $('.tab.current').textContent === 'Films';
    },
    reminderOverPlayer: async function () {
      v.muted = true;
      var l = Stage.data().live, a = l[20], b = l[21];
      Stage.playLive(a, l); if (!await until(6000, plays)) return 'did not play';
      Guide.reminders.toggle(a, { title: 'Same channel', start: Date.now() - 1000, stop: Date.now() + HOUR });
      await S(2500); if ($('.reminder')) return 'told of the channel on screen';
      K(Keys.OK); await until(1000, function () { return $('.ppanel:not(.hidden)'); });
      Guide.reminders.toggle(b, { title: 'Next door', start: Date.now() - 1000, stop: Date.now() + HOUR });
      await S(2500); if ($('.reminder')) return 'came over the channel list';
      K(Keys.BACK);
      if (!await until(4000, function () { return $('.reminder'); })) return 'no notice';
      var z = document.elementFromPoint(innerWidth - 300 * Fit.scale, 180 * Fit.scale); if (!z || !z.closest('.reminder')) return 'behind the picture';
      await S(800); K(Keys.OK);
      return (await until(8000, function () { return plays() && $('#osdTitle').textContent === b.name; })) || 'did not change channel';
    },
    reminderLateOrGone: async function () {
      var c = Stage.data().live[20], now = Date.now();
      Guide.reminders.toggle(c, { title: 'Over', start: now - HOUR, stop: now - 1000 });
      Guide.reminders.toggle(c, { title: 'Long begun', start: now - HOUR, stop: now + HOUR });
      Store.set('reminders', Store.get('reminders', []).concat([{ who: 'another account', id: c.stream_id, title: 'Not yours', start: now - 1000, stop: now + HOUR }]));
      await S(2500);
      return !$('.reminder') && Guide.reminders.all().length === 0;
    },
    catchup: async function () {
      await cat('News'); await to(keeps);
      K(Keys.LEFT, 3);
      var s = show(), c = L().channel, got = null, was = Player.play, had = Player.catchup;
      if (!s || s.stop > Date.now()) return 'not in the past';
      if (!/catch-up/i.test($('.g-help').textContent)) return 'help does not say so';
      Player.catchup = true; Player.play = function (it) { got = it; };
      try { K(Keys.OK); await until(4000, function () { return got; }); } finally { Player.play = was; Player.catchup = had; }
      if (!got || got.kind !== 'catchup' || got.name !== s.title || String(got.id) !== String(c.stream_id)) return 'no item';
      if (/timeshift|test\/test/.test(JSON.stringify(got))) return 'the address is in the item';
      var u = got.url(), want = '/timeshift/test/test/' + ((s.stop - s.start) / 60000 + 1) + '/' + kathmandu(s.start) + '/' + c.stream_id + '.ts';
      if (u.slice(-want.length) !== want) return 'wrong time or length';
      await fetch(u, { headers: { Range: 'bytes=0-99' } }).then(function (r) { return r.arrayBuffer(); });
      var seen = (await get('/dev/log')).filter(function (r) { return r.kind === 'timeshift'; })[0];
      return seen && seen.unix * 1000 === s.start && seen.said === '206' && document.body.textContent.indexOf('timeshift') < 0;
    },
    catchupTimes: async function () {
      var t = Date.UTC(2026, 11, 25, 22, 40), july = Date.UTC(2026, 6, 25, 22, 40), want = '2026-12-26:04-25', f = Guide.serverTime;
      var got = { zone: f({ start: t }, { name: 'Asia/Kathmandu', off: null }), clock: f({ start: t }, { name: '', off: 5.75 * HOUR }), listing: f({ start: t, at: '2026-12-26 04:25:00' }, { name: '', off: null }) };
      for (var k in got) if (got[k] !== want) return k + ' gave ' + got[k];
      if (f({ start: july }, { name: 'Europe/London', off: 0 }) !== '2026-07-25:23-40') return 'summer time';
      return f({ start: Date.UTC(2026, 11, 25, 0, 5) }, { name: 'Europe/London', off: 0 }) === '2026-12-25:00-05' || 'just after midnight';
    },
    catchupPlays: async function () {
      if (!Player.catchup) return 'the player has no catch-up kind yet';
      await cat('News'); await to(keeps); v.muted = true;
      K(Keys.LEFT, 3); var s = show(), places = JSON.stringify(Store.places()), st = JSON.stringify(L().st);
      K(Keys.OK);
      if (!await until(8000, plays) || $('#osdTitle').textContent !== s.title) return 'did not play';
      v.currentTime = 40; await S(600); await leave(); await S(200);
      if (JSON.stringify(Store.places()) !== places) return 'went into Continue Watching';
      return onGrid() && JSON.stringify(L().st) === st && show().start === s.start;
    },
    noCatchup: async function () {
      await cat('News'); await to(function (id) { return id % 3 !== 0 && ![4, 6, 9].includes(id % 10); });
      K(Keys.LEFT); if (show().stop > Date.now()) return 'not in the past';
      K(Keys.OK); if (toast() !== 'This channel has no catch-up') return 'said: ' + toast();
      await to(keeps);
      var c = L().channel, days = c.tv_archive_duration; K(Keys.LEFT, 60);
      if (show().start > Date.now() - 26 * HOUR) return 'not far enough back';
      c.tv_archive_duration = 1; K(Keys.OK); c.tv_archive_duration = days;
      return /^Too long ago: this channel keeps 1 day$/.test(toast()) && !Player.open();
    },
    yellow: async function () {
      await cat('News'); K(Keys.DOWN);
      var key = 'live:' + L().channel.stream_id, was = Store.isFav(key), star = $('.g-row.sel .g-star');
      K(Keys.YELLOW); if (Store.isFav(key) === was || star.classList.contains('hidden') !== was) return 'not starred';
      K(Keys.YELLOW); return Store.isFav(key) === was && star.classList.contains('hidden') === !was;
    },
    noEpg: async function () {
      await cat(LONG); await to(function (id) { return id % 10 === 4; });
      if ($('.g-row.sel .g-show').textContent !== 'No guide for this channel') return 'a channel with none';
      await to(function (id) { return id % 10 === 9; }); K(Keys.RIGHT, 2); if (L().st.now) return 'still at now';
      await to(function (id) { return id % 10 === 4; }); v.muted = true; K(Keys.OK);       // later in the evening, and still it plays
      if (!await until(8000, plays) || $('#osdTitle').textContent !== L().channel.name) return 'OK at another time did not play';
      await leave(); await S(400);
      await set('epg=none'); forget(); K(Keys.DOWN); K(Keys.UP);
      if (!await until(4000, function () { return all('.g-row').length === 7 && all('.g-show').every(function (e) { return e.textContent === 'No guide for this channel'; }); })) return 'words missing';
      if ($('.g-title').textContent !== L().channel.name) return 'panel';
      K(Keys.RIGHT); K(Keys.LEFT); v.muted = true;
      var c = L().channel; K(Keys.OK);
      return (await until(8000, plays)) && $('#osdTitle').textContent === c.name;
    },
    shortForm: async function () {
      await cat('Sports'); await to(function (id) { return id % 10 === 6; });
      if (!await until(6000, show) || !(await get('/dev/epglog')).asked.some(function (a) { return a.action === 'get_short_epg' && a.id === String(L().channel.stream_id); })) return 'empty table: no short form';
      await cat(LONG); await to(function (id) { return id % 10 === 9; });
      return !!(await until(6000, show)) || 'broken table: no short form';
    },
    neverAnswers: async function () {
      await cat('News'); await set('epg=hang'); forget(); K(Keys.DOWN); K(Keys.UP);
      await S(600);
      if (!/Getting the guide/.test($('.g-row.sel').textContent)) return 'not waiting';
      var n = (await get('/dev/epglog')).now; if (n !== 3) return n + ' open at once';
      v.muted = true; K(Keys.DOWN, 3); var c = L().channel; K(Keys.OK);
      if (!await until(8000, plays) || $('#osdTitle').textContent !== c.name) return 'OK did not play while waiting';
      await leave();
      if (!await until(14000, function () { return all('.g-show').some(function (e) { return /didn't load/.test(e.textContent); }); })) return 'never gave up';
      await set(); K(Keys.CH_DOWN);
      return (await until(5000, function () { return L().kept.get(L().channel.stream_id) && show(); })) ? true : 'did not recover';
    },
    keepsWhatItHad: async function () {
      await cat('News'); var id = L().channel.stream_id, k = L().kept.get(id), n = k.shows.length;
      await set('epg=fail'); k.until = 0; K(Keys.DOWN); K(Keys.UP);
      await until(3000, function () { return L().kept.get(id).until > 0; });
      k = L().kept.get(id);
      if (!k.until) return 'not asked again';
      return n > 0 && k.shows.length === n && k.until < Date.now() + 3 * 60000 && !!show() || JSON.stringify([n, k.how, k.shows.length, k.until - Date.now()]);
    },
    visibleRowsOnly: async function () {
      await cat('All channels'); forget(); await set();
      K(Keys.DOWN, 60); await S(2500);
      var log = await get('/dev/epglog'), tables = log.asked.filter(function (a) { return a.action === 'get_simple_data_table'; }), top = L().st.top;
      var here = L().list.slice(top, top + 7).map(function (c) { return String(c.stream_id); });
      if (log.most > 3) return log.most + ' at once';
      if (tables.length !== 7 || !tables.every(function (a) { return here.indexOf(a.id) >= 0; })) return 'asked for ' + tables.map(function (a) { return a.id; }).join();
      K(Keys.UP); K(Keys.DOWN); await S(700);
      return (await get('/dev/epglog')).asked.length === log.asked.length || 'asked again for what it had';
    },
    tenThousand: async function () {
      var d = Stage.data(), was = d.live, big = was.slice();
      for (var i = big.length; i < 10000; i++) big.push({ num: i + 1, name: 'Channel ' + (i + 1), stream_id: 20000 + i, stream_icon: '', category_id: '1' });
      d.live = big;
      try {
        await cat('All channels'); await set();
        var t = performance.now(); K(Keys.DOWN, 200); var each = (performance.now() - t) / 200;
        if (L().st.sel !== 200) return 'at ' + L().st.sel;
        K(Keys.CH_DOWN, 1500); if (L().st.sel !== 9999 || $('.g-row.sel .g-name').textContent !== 'Channel 10000') return 'end not reached';
        if (all('.g-row').length !== 7 || all('.g-cell').length > 80) return all('.g-row').length + ' rows drawn';
        await S(2000); if ((await get('/dev/epglog')).asked.length > 20) return 'asked for too many';
        for (var j = 0; j < 400; j++) L().kept.set('x' + j, { shows: [], until: 0, how: 'none' });
        K(Keys.CH_UP); await S(1500);
        if (L().kept.size > 300) return L().kept.size + ' schedules kept';
        return each < 16 || each.toFixed(1) + ' ms a key';
      } finally { d.live = was; tab('Home'); }
    },
    pointer: async function () {
      await cat('Sports'); await to(function (id) { return id % 10 === 1; });
      var next = $('.g-cell.sel').nextSibling, r = next.getBoundingClientRect(), s = L().cell;
      next.dispatchEvent(new MouseEvent('mousemove', { bubbles: true, clientX: r.left + 20, clientY: r.top + 20 }));
      if (L().cell.start !== s.stop) return 'did not select it';
      $('.g-cell.sel').click();
      return Guide.reminders.all().length === 1 || 'did not press it';
    },
    readable: async function () {
      await cat('News'); K(Keys.RIGHT);
      Guide.reminders.toggle(Stage.data().live[0], { title: 'A Very Long Title for a Match: Northern Rovers v Southern Wanderers, Second Leg', start: Date.now() - 1000, stop: Date.now() + HOUR });
      if (!await until(4000, function () { return $('.reminder'); })) return 'no notice';
      var bad = [];
      all('.guide *, .reminder *').forEach(function (e) {
        if (!e.childNodes.length || e.childNodes[0].nodeType !== 3 || !e.offsetParent) return;
        var r = e.getBoundingClientRect(), k = Fit.scale;
        if (parseFloat(getComputedStyle(e).fontSize) < 22) bad.push('small: ' + e.className);
        if (!e.closest('.chips') && (r.right > 1905 * k || r.bottom > 1060 * k)) bad.push('off screen: ' + e.className);
      });
      all('.g-help span, .g-time, .g-day, .g-kicker, .reminder div, .g-name').forEach(function (e) { if (clipped(e)) bad.push('cut: ' + e.textContent); });
      if (Nav.current() && all('.f.on').length !== 1) bad.push(all('.f.on').length + ' selectors');
      return bad.length ? bad.join(', ') : true;
    },
    freshOnReturn: async function () {
      await cat('News'); K(Keys.RIGHT, 5); tab('Home'); await S(100); tab('TV Guide'); await S(100);
      return L().st.now && $('.chip.current').textContent === 'News' && onGrid();
    }
  };

  return { names: Object.keys(T), run: async function (names) {
    var out = {}, errs = [], onErr = function (e) { errs.push(e.message || String(e.reason)); };
    addEventListener('error', onErr); addEventListener('unhandledrejection', onErr);
    var favs = Store.favs(), places = Store.places(), reminders = Store.get('reminders', []);
    async function clean() { await leave(); Store.set('reminders', []); if ($('.reminder')) { await S(700); K(Keys.BACK); } await set(); if ($('.tab')) tab('Home'); forget(); await S(250); }
    for (var n of (names || Object.keys(T))) {
      var t = Date.now(), r; await clean();
      try { r = await T[n](); } catch (e) { r = 'ERROR ' + e; }
      out[n] = (r === true ? 'pass' : 'FAIL ' + r) + ' (' + ((Date.now() - t) / 1000).toFixed(1) + ' s)';
    }
    await clean(); Store.set('favs', favs); Store.set('places', places); Store.set('reminders', reminders);
    removeEventListener('error', onErr); removeEventListener('unhandledrejection', onErr);
    if (errs.length) out.scriptErrors = errs;
    return out;
  } };
})();
