/* Screen tests against the stand-in, driven with keys as a remote does it. Load like playtests.js: await AppTests.run() */
window.AppTests = (function () {
  function S(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }
  function K(k, n) { for (var i = 0; i < (n || 1); i++) ['keydown', 'keyup'].forEach(function (t) { (document.activeElement && document.activeElement.tagName === 'INPUT' ? document.activeElement : document).dispatchEvent(new KeyboardEvent(t, { keyCode: k, which: k, bubbles: true, cancelable: true })); }); }
  function $(q) { return document.querySelector(q); }
  function all(q) { return Array.prototype.slice.call(document.querySelectorAll(q)); }
  function cur() { return Nav.current(); }
  function words() { return cur() ? cur().textContent : ''; }
  function tab(n) { all('.tab').filter(function (t) { return t.textContent === n; })[0].click(); }
  function set(q) { return fetch('/dev/set?linger=0.2&' + (q || '')); }
  async function until(ms, f) { var t = Date.now(); while (Date.now() - t < ms) { if (f()) return true; await S(60); } return false; }
  function inView(e) { var r = e.getBoundingClientRect(); return r.left >= -2 && r.right <= innerWidth + 2 && r.top >= -2 && r.bottom <= innerHeight + 2; }
  var v = document.getElementById('video');
  function plays() { return !v.paused && v.currentTime > 0.2; }
  async function home() { Menu.close(); while (Player.open()) { Player.key(Keys.BACK); await S(50); } while (!$('.tab')) { K(27); await S(150); } tab('Settings'); await S(50); tab('Home'); await S(400); }
  async function series() { tab('Series'); await S(300); K(40); K(13); }
  var T = {
    refreshKeepsLists: async function () { await set('fail=get_live_streams'); tab('Settings'); await S(100); $('[data-id="set:Refresh lists now"]').click(); if (!await until(9000, function () { return $('.hero') && !$('.loading'); })) return 'no Home'; tab('Live TV'); await S(300); return all('.chan').length > 10; },
    leftSeriesPage: async function () { await set('delay=1.2'); await series(); await S(200); K(27); await S(1800); return cur().isConnected && !Player.open() && $('.tab.current').textContent === 'Series'; },
    leftContinue: async function () { Store.savePlace({ key: 'ep:90020', pos: 70, dur: 180, name: 'x', sub: 'S1 E1', id: 90020, kind: 'episode', open: { series: '8000', season: '1', index: 0 } }); await home(); await set('delay=1.2'); $('[data-id="going:ep:90020"]').click(); await S(100); tab('Settings'); await S(1800); return !Player.open(); },
    searchOk: async function () { tab('Search'); await S(200); var i = $('.searchbox input'); i.value = 'matrix'; i.dispatchEvent(new Event('input')); await S(500); i.focus(); K(13); await S(300); return !!$('.results') && cur().classList.contains('poster') && !$('.page'); },
    farCategory: async function () { tab('Films'); await S(200); var c = all('.chip'); c[c.length - 1].click(); await S(200); return inView(cur()) && cur() === $('.chip.current'); },
    backToEpisode: async function () { await series(); if (!await until(3000, function () { return all('.ep').length > 5; })) return 'no episodes'; Nav.focus(all('.ep')[4]); var id = cur().dataset.id; K(13); if (!await until(4000, plays)) return 'did not play'; await S(300); K(27); return (await until(2500, function () { return cur() && cur().dataset.id === id; })) || 'on ' + words().slice(0, 30); },
    backToEncoreRow: async function () { tab('Encore'); await S(200); all('.segments .chip').filter(function (c) { return c.textContent === 'New'; })[0].click(); if (!await until(6000, function () { return all('.row').length > 1; })) return 'no rows'; Nav.focus(all('.row')[1].querySelectorAll('.tile')[2]); var id = cur().dataset.id; K(13); await until(1500, function () { return $('.page'); }); K(27); return (await until(3000, function () { return cur() && cur().dataset.id === id; })) || 'on ' + words().slice(0, 30); },
    autoplayThenOk: async function () { Store.set('places', []); await series(); await until(3000, function () { return all('.ep').length > 5; }); Nav.focus(all('.ep')[0]); K(13); await until(4000, plays); v.muted = true; v.currentTime = v.duration - 3; if (!await until(12000, function () { return /E2/.test($('#osdSub').textContent) && plays(); })) return 'E2 did not start, ' + $('#pmsg').textContent + ' ' + (localStorage.getItem('stage.failures') || '').slice(0, 300); await S(400); K(13); await S(400); var ok = v.paused && /E2/.test($('#osdSub').textContent); K(13); return ok || $('#osdSub').textContent; },
    seasonEnd: async function () { await home(); tab('Series'); await S(200); Nav.focus(all('.tile').filter(function (t) { return Number(t.dataset.id.slice(7)) >= 8000 && (Number(t.dataset.id.slice(7)) - 8000) % 4 === 1; })[0]); K(13); await until(3000, function () { return all('.ep').length > 5; }); Nav.focus(all('.ep').pop()); K(13); await until(4000, plays); v.muted = true; v.currentTime = v.duration - 2; return (await until(6000, function () { return /^S2 E1/.test($('#osdSub').textContent); })) || $('#osdSub').textContent; },
    yellowStars: async function () { tab('Live TV'); await S(300); var c = all('.chan')[1], key = c.dataset.id; Nav.focus(c); var was = Store.isFav(key); K(405); var on = Store.isFav(key); K(405); return on !== was && Store.isFav(key) === was; },
    lettersHidden: async function () { await series(); if (!await until(4000, function () { return all('.ep-art.has').length > 2; })) return 'no pictures'; return all('.has > .initials').every(function (i) { return getComputedStyle(i).display === 'none'; }); },
    everyTab: async function () { var bad = []; for (var n of ['Home', 'Encore', 'Live TV', 'Films', 'Series', 'Search', 'Settings']) { tab(n === 'Home' ? 'Settings' : 'Home'); await S(60); tab(n); await S(500); if (!cur() || !cur().isConnected || !inView(cur())) bad.push(n); for (var k of [40, 40, 39, 39, 38, 37]) { K(k); await S(15); if (!cur() || !cur().isConnected || !inView(cur())) { if (bad.indexOf(n + ' moving') < 0) bad.push(n + ' moving'); } } if (document.activeElement.tagName === 'INPUT') document.activeElement.blur(); } return bad.length ? bad.join(', ') : true; }
  };
  return { names: Object.keys(T), run: async function (names) {
    var out = {}, errs = [], onErr = function (e) { errs.push(e.message); };
    addEventListener('error', onErr); addEventListener('unhandledrejection', onErr);
    var places = Store.places(), favs = Store.favs();
    for (var n of (names || Object.keys(T))) { var t = Date.now(), r; await set(); await home(); try { r = await T[n](); } catch (e) { r = 'ERROR ' + e; } out[n] = (r === true ? 'pass' : 'FAIL ' + r) + ' (' + ((Date.now() - t) / 1000).toFixed(1) + ' s)'; }
    await set(); await home(); Store.set('places', places); Store.set('favs', favs);
    removeEventListener('error', onErr); if (errs.length) out.scriptErrors = errs; return out;
  } };
})();
