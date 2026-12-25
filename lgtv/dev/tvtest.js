/*
 * What only the TV can answer. Run ONLY with the viewer's OK, while nobody is watching:
 *     dev/inspect.py <tv> eval @dev/tvtest.js          (about 3 minutes; the answer is also kept in window.TvTest)
 * One stream at a time. Before each, it waits until the provider says no stream is counted on the account, so a refusal
 * can't be mistaken for a dead file. Every stream is tried twice before it is called dead. Prints no address and
 * nothing of the account.
 */
(async function () {
  var v = document.getElementById('video'), t00 = Date.now(), out = { note: 'moved = seconds the clock advanced; pic = picture size', waits: [], results: [] };
  window.TvTest = out;
  if (Player.open()) return 'Someone is watching: not run.';
  function sleep(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }
  function clean() { v.pause(); while (v.firstChild) v.removeChild(v.firstChild); v.removeAttribute('src'); v.load(); }
  async function idle() {
    var t = Date.now(), n;
    while (Date.now() - t < 95000) { var u = await Xtream.status().catch(function () { return null; }); n = u ? Number(u.active_cons) : -1; if (n === 0) break; await sleep(3000); }
    out.waits.push(Math.round((Date.now() - t) / 1000) + ' s, then active=' + n);
  }
  async function one(label, url, type, secs) {
    await idle(); clean();
    var ev = [], t0 = Date.now(), first = 0, names = ['loadedmetadata', 'playing', 'waiting', 'stalled', 'error', 'ended'], over = false;
    function note(e) { ev.push(((Date.now() - t0) / 1000).toFixed(1) + ' ' + e.type + (e.target !== v ? '(source)' : '') + (v.error ? ' ' + v.error.code + ' ' + v.error.message : '')); if (e.type === 'playing' && !first) first = Date.now() - t0; if (e.type === 'error') over = true; }
    names.forEach(function (n) { v.addEventListener(n, note); });
    var s = document.createElement('source'); s.src = url; if (type) s.type = type; s.addEventListener('error', note); v.appendChild(s); v.load(); v.play().catch(function () { });
    while (!over && Date.now() - t0 < secs * 1000) await sleep(200);
    names.forEach(function (n) { v.removeEventListener(n, note); });
    var r = { what: label, startedAfterMs: first, moved: Number(v.currentTime.toFixed(1)), pic: v.videoWidth + 'x' + v.videoHeight, duration: isFinite(v.duration) ? Math.round(v.duration) : String(v.duration), audio: v.audioTracks ? v.audioTracks.length : '?', events: ev.slice(0, 12) };
    out.results.push(r); clean(); return r;
  }
  function ok(r) { return r.startedAfterMs > 0 && r.pic !== '0x0' && r.moved > 1; }
  var u = await Xtream.status(); out.account = { max: u.max_connections, active: u.active_cons, formats: u.allowed_output_formats };
  var plex = 'video/mp2t;mediaOption=' + encodeURIComponent(JSON.stringify({ mediaTransportType: 'PLEX' }));
  var live = await Xtream.live(), films = await Xtream.films();
  // A channel that works at all, then the same channel both ways, long enough to see a cut.
  var good = null, tries = live.filter(function (c) { return /^(UK|US).*(BBC ONE|SKY NEWS|ITV ?1|CNN)/i.test(c.name); }).slice(0, 4).map(function (c) { return c.stream_id; });
  for (var i = 0; i < tries.length && !good; i++) { var r = await one('find a channel ' + tries[i], Xtream.liveUrl(tries[i], true), plex, 9); if (r.startedAfterMs && r.pic !== '0x0') good = tries[i]; }
  if (good) { await one('live, single-connection transport', Xtream.liveUrl(good, true), plex, 25); await one('live, standard transport', Xtream.liveUrl(good, true), 'video/mp2t', 25); }
  // Films: two MP4 and two MKV, the MKV with and without a declared type.
  function pick(ext, f) { var l = films.filter(function (x) { return x.container_extension === ext; }); return l[Math.floor(l.length * f)]; }
  for (var p of [['mp4', 0.2], ['mkv', 0.2], ['mkv', 0.6]]) {
    var x = pick(p[0], p[1]); if (!x) continue;
    var a = await one(p[0] + ' ' + x.stream_id, Xtream.filmUrl(x.stream_id, p[0]), '', 12);
    if (!ok(a)) await one(p[0] + ' ' + x.stream_id + ' again', Xtream.filmUrl(x.stream_id, p[0]), '', 12);
    else if (p[0] === 'mkv') await one('mkv ' + x.stream_id + ' with its type declared', Xtream.filmUrl(x.stream_id, p[0]), 'video/x-matroska', 8);
  }
  out.tookSeconds = Math.round((Date.now() - t00) / 1000);
  return out;
})()
