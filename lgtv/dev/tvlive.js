/* Live channels on the TV, each by both transports, one at a time. Same rules as tvtest.js: only with the viewer's OK. */
window.LiveTest = { rows: [], done: false };
(async function () {
  var v = document.getElementById('video'), o = window.LiveTest; if (Player.open()) { o.done = 'someone is watching'; return; }
  function sleep(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }
  function clean() { v.pause(); while (v.firstChild) v.removeChild(v.firstChild); v.removeAttribute('src'); v.load(); }
  async function idle() { var t = Date.now(), n = -1; while (Date.now() - t < 60000) { var u = await Xtream.status().catch(function () { return null; }); n = u ? Number(u.active_cons) : -1; if (n === 0) break; await sleep(1500); } return Math.round((Date.now() - t) / 1000) + 's/' + n; }
  var live = await Xtream.live(), want = [/^UK.*BBC ONE/i, /^UK.*SKY NEWS/i, /^UK.*ITV ?1/i, /^US.*CNN/i, /^UK.*SKY SPORTS MAIN/i], picks = [];
  want.forEach(function (w) { var c = live.filter(function (x) { return w.test(x.name) && !/#####/.test(x.name); })[0]; if (c) picks.push(c); });
  o.picks = picks.map(function (c) { return c.name; });
  var flip = false;
  for (var c of picks) {
    var ways = flip ? ['plex', 'std'] : ['std', 'plex']; flip = !flip;
    for (var w of ways) {
      var waited = await idle(); clean();
      var t0 = Date.now(), first = 0, ev = [], moves = 0, last = -1, at = [], s = document.createElement('source');
      var note = function (e) { ev.push(((Date.now() - t0) / 1000).toFixed(1) + e.type.slice(0, 5)); if (e.type === 'playing' && !first) first = Date.now() - t0; };
      ['playing', 'waiting', 'stalled', 'error', 'ended'].forEach(function (n) { v.addEventListener(n, note); }); s.addEventListener('error', note);
      s.src = Xtream.liveUrl(c.stream_id, true); s.type = 'video/mp2t' + (w === 'plex' ? ';mediaOption=' + encodeURIComponent(JSON.stringify({ mediaTransportType: 'PLEX' })) : '');
      v.appendChild(s); v.load(); v.play().catch(function () { });
      while (Date.now() - t0 < 14000) { await sleep(500); if (v.currentTime !== last) { moves++; last = v.currentTime; } at.push(Math.round(v.currentTime * 10) / 10); }
      var q = v.getVideoPlaybackQuality ? v.getVideoPlaybackQuality().totalVideoFrames : '?';
      ['playing', 'waiting', 'stalled', 'error', 'ended'].forEach(function (n) { v.removeEventListener(n, note); });
      o.rows.push(c.name.slice(0, 26) + ' | ' + w + ' | waited ' + waited + ' | start ' + first + 'ms | clock ' + v.currentTime.toFixed(1) + ' (' + moves + ' moves) | ' + v.videoWidth + 'x' + v.videoHeight + ' | frames ' + q + ' | audio ' + (v.audioTracks ? v.audioTracks.length : '?') + ' | ' + ev.slice(0, 9).join(' '));
      clean();
    }
  }
  o.done = true;
})().catch(function (e) { window.LiveTest.done = 'ERR ' + e; });
'started'
