/*
 * Playback tests against the stand-in provider, run in a browser on a computer (never on the TV, never against a real
 * provider): load index.html from dev/standin.py, sign in as test/test, then in the console:
 *   await import('/dev/playtests.js'); await PlayTests.run(['plays', 'missing'])      (or run() for all, one after another)
 */
window.PlayTests = (function () {
  var v = document.getElementById('video'), B = location.origin;
  function sleep(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }
  function get(p) { return fetch(B + p).then(function (r) { return r.json(); }); }
  async function until(ms, f) { var t = Date.now(); while (Date.now() - t < ms) { var r = await f(); if (r) return r; await sleep(100); } return null; }
  function words() { var m = document.getElementById('pmsg'); return m.classList.contains('hidden') ? '' : m.textContent; }
  function moving() { return !v.paused && v.currentTime > 0.3 && v.readyState > 2; }
  function film(id, ext, from, more) { v.muted = true; Player.play(Object.assign({ kind: 'film', id: id, ext: ext || 'mp4', name: 'Test ' + id, key: 'film:t' + id }, more), from || 0, function () { }); }
  function chans(ids) { return ids.map(function (i) { return { stream_id: i, name: 'Channel ' + i, num: i - 999 }; }); }
  function live(ids, at) { v.muted = true; var l = chans(ids); Player.play({ kind: 'live', id: l[at || 0].stream_id, name: l[at || 0].name, list: l, index: at || 0 }, 0, function () { }); }
  Xtream.setAlt('');            // the stand-in has one door; otherDoor gives it a second
  async function idle(l) { if (Player.open()) Player.key(Keys.BACK); if (!document.getElementById('ppanel').classList.contains('hidden')) Player.key(Keys.BACK); while (Player.open()) Player.key(Keys.BACK); await sleep(1700); await get('/dev/set?linger=' + (l || 1.5)); }
  var T = {
    plays: async function () { film(7900); return !!(await until(4000, moving)); },
    mkv: async function () { film(7901, 'mkv'); return !!(await until(4000, moving)); },
    redirect: async function () { film(7902); return !!(await until(4000, moving)); },
    slow: async function () { film(7903); var early = await until(5000, moving); return !early && !!(await until(5000, moving)); },
    missing: async function () { film(7904); return !!(await until(12000, function () { return /isn.t playing/.test(words()); })); },
    empty: async function () { film(7905); return !!(await until(12000, function () { return /isn.t playing/.test(words()); })); },
    garbage: async function () { film(7908); return !!(await until(14000, function () { return /isn.t playing/.test(words()); })); },
    silent: async function () { film(7906); var early = await until(20000, function () { return words(); }); var second = await until(10000, async function () { return (await get('/dev/log')).filter(function (r) { return r.id === '7906'; }).length > 1; }); return !early && !!second; },
    otherCopy: async function () { film(7909, 'mkv', 40, { others: function () { return Promise.resolve([{ id: 7910, ext: 'mp4' }]); } }); return !!(await until(14000, function () { return moving() && v.currentTime > 38 && v.currentTime < 60; })); },
    dropCarriesOn: async function () { localStorage.removeItem('stage.failures'); film(7907, 'mp4', 5); await until(5000, moving); v.playbackRate = 12; var f = await until(20000, function () { return JSON.parse(localStorage.getItem('stage.failures') || '[]').filter(function (x) { return x.played > 0; })[0]; }); if (!f) return 'our recovery never ran'; await sleep(200); return !!(await until(12000, function () { return moving() && v.currentTime > 10; })); },
    liveDropComesBack: async function () { localStorage.removeItem('stage.failures'); live([1010, 1001]); await until(5000, moving); v.playbackRate = 12; var f = await until(20000, function () { return JSON.parse(localStorage.getItem('stage.failures') || '[]').filter(function (x) { return x.played > 0; })[0]; }); if (!f) return 'our recovery never ran'; await sleep(200); return !!(await until(12000, moving)) && !JSON.parse(localStorage.getItem('stage.failures')).some(function (x) { return x.hls; }); },
    otherDoor: async function () { var had = Store.get('altFrom', {}); Store.set('altFrom', {}); Xtream.setAlt('http://127.0.0.1:' + location.port); film(7941, 'mp4', 30); var ok = await until(6000, function () { return moving() && v.currentTime > 28; }); var from = Store.get('altFrom', {}).film; Player.key(Keys.BACK); await sleep(1700); await get('/dev/set?linger=1.5'); film(7941); await until(4000, moving); var straight = /127\.0\.0\.1/.test(v.querySelector('source').src) && moving(); Player.key(Keys.BACK); await sleep(1700); film(7950); await until(4000, moving); var after = Store.get('altFrom', {}).film; Store.set('altFrom', had); Xtream.setAlt(''); return !!ok && from === 7941 && straight && after === 7941 || JSON.stringify([ok, from, straight, after]); },
    busyTriesBothDoors: async function () { var had = [Store.get('altFrom', {}), Store.get('altWins', 0)]; Store.set('altFrom', {}); Store.set('altWins', 0); await get('/dev/set?linger=5'); Xtream.setAlt('http://localhost:1'); live([1000, 1001]); await until(4000, moving); Player.key(Keys.DOWN); var ok = await until(24000, async function () { var l = await get('/dev/log'), e = l[l.length - 1]; return moving() && e.id === '1001' && /20/.test(e.said); }); Store.set('altFrom', had[0]); Store.set('altWins', had[1]); Xtream.setAlt(''); return !!ok; },
    doorLearnt: async function () { var had = [Store.get('altFrom', {}), Store.get('altWins', 0)]; Store.set('altFrom', {}); Store.set('altWins', 3); Xtream.setAlt('http://127.0.0.1:' + location.port); film(7941); await until(5000, moving); var first = /127\.0\.0\.1/.test(v.querySelector('source').src); Player.key(Keys.BACK); Xtream.setAlt('http://localhost:1'); await sleep(1800); film(7900); var ok = await until(6000, moving), wins = Store.get('altWins', 0); Store.set('altFrom', had[0]); Store.set('altWins', had[1]); Xtream.setAlt(''); return first && !!ok && wins === 0 || JSON.stringify([first, ok, wins]); },
    resume: async function () { film(7900, 'mp4', 90); return !!(await until(6000, function () { return moving() && v.currentTime > 88 && v.currentTime < 100; })); },
    placeKept: async function () { Store.savePlace({ key: 'film:t7904', pos: 77, dur: 180, name: 'x', id: 7904, kind: 'film' }); film(7904, 'mp4', 77); await sleep(4000); Player.key(Keys.BACK); return Store.place('film:t7904').pos === 77; },
    live: async function () { live([1000, 1001]); return !!(await until(4000, moving)); },
    deadChannel: async function () { live([1005, 1001]); return !!(await until(15000, function () { return /isn.t playing/.test(words()); })); },
    zap: async function () { live([1000, 1001, 1002, 1003]); await until(4000, moving); Player.key(Keys.DOWN); Player.key(Keys.DOWN); Player.key(Keys.DOWN); var ok = await until(8000, async function () { var l = await get('/dev/log'); return moving() && l[l.length - 1].id === '1003'; }); var l = await get('/dev/log'); return !!ok && !l.some(function (r) { return r.id === '1001' || r.id === '1002'; }); },
    lingering: async function () { await get('/dev/set?linger=9'); live([1000, 1001]); await until(4000, moving); Player.key(Keys.DOWN); return !!(await until(25000, async function () { var l = await get('/dev/log'); return moving() && l[l.length - 1].id === '1001' && /20/.test(l[l.length - 1].said); })); },
    away: async function () { film(7900, 'mp4', 60); await until(5000, function () { return moving() && v.currentTime > 58; }); var d = Object.getOwnPropertyDescriptor(Document.prototype, 'hidden'); Object.defineProperty(document, 'hidden', { configurable: true, get: function () { return true; } }); document.dispatchEvent(new Event('visibilitychange')); var gone = !v.querySelector('source'); await sleep(800); delete document.hidden; document.dispatchEvent(new Event('visibilitychange')); return gone && !!(await until(6000, function () { return moving() && v.currentTime > 58; })); },
    seekAndPause: async function () { film(7900); await until(4000, moving); Player.key(Keys.RIGHT); Player.key(Keys.RIGHT); await sleep(1500); var far = v.currentTime > 28; Player.key(Keys.OK); await sleep(300); var p = v.paused; Player.key(Keys.OK); await sleep(500); return far && p && !v.paused; },
    nextEpisode: async function () { film(7900, 'mp4', 160, { sub: 'S1 E1', next: function () { return { kind: 'episode', id: 7901, ext: 'mp4', name: 'Test', sub: 'S1 E2', key: 'ep:t2' }; } }); var cap = await until(8000, function () { return !document.getElementById('pcapsule').classList.contains('hidden'); }); v.playbackRate = 6; return !!cap && !!(await until(12000, async function () { var l = await get('/dev/log'); return moving() && l[l.length - 1].kind === 'series'; })); },
    hugeList: async function () { var ids = []; for (var i = 0; i < 12000; i++) ids.push(1000 + i); live(ids, 0); await until(4000, moving); var t = performance.now(); Player.key(Keys.OK); var ms = performance.now() - t; for (var k = 0; k < 100; k++) Player.key(Keys.DOWN); var on = document.querySelector('.prow.on .pname'); return ms < 150 && on && on.textContent === 'Channel 1100' && document.querySelectorAll('.prow').length <= 60; }
  };
  return {
    names: Object.keys(T),
    run: async function (names) {
      var out = {};
      for (var n of (names || Object.keys(T))) {
        await idle();
        var t = Date.now(), r;
        try { r = await T[n](); } catch (e) { r = 'ERROR ' + e; }
        out[n] = (r === true ? 'pass' : 'FAIL ' + (r || '') + ' [' + words() + '] t=' + v.currentTime.toFixed(1)) + ' (' + ((Date.now() - t) / 1000).toFixed(1) + ' s)';
      }
      await idle();
      Store.set('places', Store.places().filter(function (p) { return !/^(film|ep):t/.test(p.key); }));   // leave no test tiles
      return out;
    }
  };
})();
