/*
 * The player. The picture is always full screen; everything else is glass that floats over it and fades away: a
 * transport bar along the bottom, an options sheet from the right (audio, subtitles, speed), a channel list for
 * live TV, and a "next episode" capsule.
 *
 * Remote, films and episodes: OK plays and pauses. Left and Right jump (hold: faster). Down opens the options.
 * Back leaves and keeps the place. Live TV: Up and Down (or CH +/-) change channel, OK shows the channel list,
 * Left goes back to the last channel, Right opens the options.
 *
 * How a stream is played. Each try is an "attempt" with its own number; an event that belongs to an older attempt is
 * ignored. A failed attempt is followed by the next step of a plan, never by the same thing at once:
 *   Live      a stream that was playing reconnects the same way, waiting 1, 2, 4, 8, 15 s. One that never started is
 *             tried once more after a pause; if the account is full it waits for the last stream to be let go; then
 *             over the other transport, then as HLS unless the account says it isn't allowed HLS.
 *   Film      one that was playing carries on from the same place. One that never started is tried once more, then
 *             the provider's other copies, each from the same place.
 *   Either     one refused at once is first asked for at the provider's other door (http for https): see Xtream.otherBase.
 * A watchdog covers what raises no error: a stream that never starts, and a picture that freezes.
 *
 * MediaOption PLEX: on webOS 26 the TV is reported to open extra requests to a TS stream to read its length, and
 * this transport to avoid them (lennylxx/webos-iptv-player, docs/mpeg-ts.md; LG doesn't document it, and we have not
 * measured it). Used first on one-connection accounts, and tried as the other way on any account.
 */
var Player = (function () {
  var video, el, osd, spin, msg, panelEl, sheetEl, capsule;
  var item = null;          // {kind: 'live'|'film'|'episode', id, name, sub, ext, poster, key, list, index, next(), others()}
  var onClose = null, osdTimer = 0, saveTimer = 0, seekTo = -1, seekStep = 0, seekTimer = 0, lastSeekAt = 0;
  var livePrev = null, autoPlayed = 0, lastKeyAt = 0;
  var open = null;          // 'channels' | 'options' | 'capsule' | 'still' | null
  var limits = { oneConnection: false, formats: [] };
  var epg = {};             // stream id → {now, next, start, stop}
  var att = null;           // the attempt in hand, see begin()
  var plan = null;          // {copies, copy, again, drops, busy, plex, hls, from}: how this item is being played
  var gen = 0, waitTimer = 0, watch = 0, away = null, zapTimer = 0;
  var START_LIVE = 15000, START_FILM = 25000, FROZEN = 12000, STEADY = 10000, BACKOFF = [1000, 2000, 4000, 8000, 15000], BUSY = [3000, 8000, 15000];

  function $(id) { return document.getElementById(id); }
  function h(tag, cls, text) { var e = document.createElement(tag); if (cls) e.className = cls; if (text != null) e.textContent = text; return e; }

  var TONGUES = { en: 'English', hi: 'Hindi', bn: 'Bengali', ta: 'Tamil', te: 'Telugu', es: 'Spanish', fr: 'French', de: 'German', it: 'Italian', ja: 'Japanese', ko: 'Korean',
    ar: 'Arabic', pt: 'Portuguese', ru: 'Russian', tr: 'Turkish', ur: 'Urdu', ml: 'Malayalam', kn: 'Kannada', mr: 'Marathi', pa: 'Punjabi', zh: 'Chinese', nl: 'Dutch', pl: 'Polish' };
  var THREE = { eng: 'en', hin: 'hi', ben: 'bn', tam: 'ta', tel: 'te', spa: 'es', fre: 'fr', fra: 'fr', ger: 'de', deu: 'de', ita: 'it', jpn: 'ja', kor: 'ko', ara: 'ar', por: 'pt', rus: 'ru',
    tur: 'tr', urd: 'ur', mal: 'ml', kan: 'kn', mar: 'mr', pan: 'pa', chi: 'zh', zho: 'zh', dut: 'nl', nld: 'nl', pol: 'pl' };
  function two(code) { code = String(code || '').toLowerCase().split('-')[0]; return THREE[code] || code; }
  function tongue(code) { return TONGUES[two(code)] || String(code || '').toUpperCase(); }
  function trackName(t, i) { return t.language && t.language !== 'und' ? tongue(t.language) + (t.label && t.label !== t.language ? '  ·  ' + t.label : '') : t.label || 'Track ' + (i + 1); }

  var skip = null, sleepAt = 0, stopAfter = false, seekFrom = -1;
  var SHAPES = ['Fit the screen', 'Fill the screen', 'Stretch'], FITS = ['contain', 'cover', 'fill'];
  function shape() { video.style.objectFit = FITS[Store.get('shape', 0)] || 'contain'; }

  /** The viewer's languages for sound and subtitles, once the stream says what it has (it can say so late). */
  function preferTracks() {
    // What was picked for this series (or film) before comes first, then the choice in Settings.
    var a = video.audioTracks, t = video.textTracks, i, mine = choices(), want = mine.a || Store.get('audioLang', ''), sub = mine.s || Store.get('subLang', '');
    if (sub === 'off') { if (t && t.length && !att.read) { att.read = true; for (i = 0; i < t.length; i++) t[i].mode = 'disabled'; } sub = ''; }
    if (a && a.length > 1 && want && !att.heard) {
      var hit = -1; for (i = 0; i < a.length; i++) if (hit < 0 && (want === '#' + i || two(a[i].language) === want)) hit = i;
      if (hit >= 0) { att.heard = true; if (!a[hit].enabled) for (i = 0; i < a.length; i++) a[i].enabled = i === hit; }
    }
    if (t && t.length && sub && !att.read) for (i = 0; i < t.length; i++) if (sub === '#' + i || two(t[i].language) === sub) { att.read = true; t[i].mode = 'showing'; break; }
  }

  function choiceKey() { return !item || item.kind === 'live' || item.kind === 'catchup' ? '' : seriesKey() ? 's' + seriesKey() : item.key; }
  function choices() { return Store.get('tracks', {})[choiceKey()] || {}; }
  /** Sound (`a`) or subtitles (`s`) picked by hand: kept for the whole series, or the film. By language, else by place. */
  function choose(what, track, i) {
    var k = choiceKey(); if (!k) return;
    var all = Store.get('tracks', {}), was = all[k] || {}, l = track && track.language && track.language !== 'und' ? two(track.language) : '';
    delete all[k];
    was[what] = i < 0 ? 'off' : l || '#' + i;
    all[k] = was;
    var ks = Object.keys(all); while (ks.length > 200) delete all[ks.shift()];
    Store.set('tracks', all);
  }

  function seriesKey() { return item && item.open && item.open.series ? item.open.series : ''; }

  /** Skip intro / recap, when this series has taught where they are. */
  function offerSkip() {
    var k = seriesKey(), now = k && open === null && seekTo < 0 ? Skips.at(k, video.currentTime) : null, e = $('pskip');
    if (now && !(skip && skip.words === now.words)) { e.textContent = now.words; e.classList.remove('hidden'); }
    if (!now && skip) e.classList.add('hidden');
    skip = now;
  }

  /** The sleep timer: the player closes when it runs out, and says so a minute before. */
  setInterval(function () {
    if (!sleepAt || !item) return;
    var left = sleepAt - Date.now();
    if (left < 90000) LG.fadeOut(80000, 8);
    if (left <= 0) { sleepAt = 0; close(); LG.fadeBack(); toast('Good night. The sleep timer stopped it.'); }
    else if (left < 60000 && left > 50000) flash('Stopping in a minute. Any key keeps it on.', 8000);
  }, 10000);

  var mini = false, dragging = false;

  /** With the Magic Remote's pointer: buttons under the bar, and a bar to point at, press or drag along. */
  function pointerBar() {
    var bar = osd.querySelector('.bar'), tip = $('osdHover'), keys = $('osdKeys');
    function at(e) { var r = bar.getBoundingClientRect(); return Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)); }
    function film() { return item && item.kind !== 'live' && video.duration && isFinite(video.duration); }
    function show(e) { var p = at(e); tip.textContent = fmt(p * video.duration); tip.style.left = (100 * p) + '%'; tip.classList.add('show'); return p; }
    bar.addEventListener('mousemove', function (e) { if (film() && !dragging) show(e); });
    bar.addEventListener('mouseleave', function () { if (!dragging) tip.classList.remove('show'); });
    bar.addEventListener('mousedown', function (e) { if (!film()) return; e.preventDefault(); dragging = true; seekFrom = video.currentTime; move(e); });
    function move(e) { if (!dragging || !film()) return; seekTo = show(e) * (video.duration - 2); $('osdPos').textContent = fmt(seekTo); $('osdFill').style.width = $('osdThumb').style.left = (100 * seekTo / video.duration) + '%'; showOsd(); }
    addEventListener('mousemove', move);
    addEventListener('mouseup', function () {
      if (!dragging) return;
      dragging = false; tip.classList.remove('show');
      if (seekTo < 0 || !film()) return;
      var to = seekTo; seekTo = -1; att.placed = true;
      if (seriesKey()) Skips.jumped(seriesKey(), seekFrom, to, video.duration);
      try { video.currentTime = to; } catch (e) { }
    });
    var set = function (list) { keys.innerHTML = ''; list.forEach(function (k) { var b = h('div', 'osd-key'); b.appendChild(UI.icon(k[0])); b.title = k[1]; b.addEventListener('click', function (e) { e.stopPropagation(); if (item) { me.key(k[2]); showOsd(); } }); keys.appendChild(b); }); };
    drawKeys = function () { set(item && item.kind === 'live' ? [['prev', 'Channel up', Keys.UP], ['next', 'Channel down', Keys.DOWN], ['series', 'Channels', Keys.OK], ['more', 'Options', Keys.RIGHT], ['corner', 'Corner', Keys.RED], ['close', 'Leave', Keys.BACK]]
      : [['prev', 'Back 10 s', Keys.LEFT], ['play', 'Play or pause', Keys.PLAYPAUSE], ['next', 'On 10 s', Keys.RIGHT], ['more', 'Options', Keys.DOWN], ['corner', 'Corner', Keys.RED], ['close', 'Leave', Keys.BACK]]); };
  }
  var drawKeys = function () { };

  /** The picture in a corner while the viewer looks around (red button, or the options). */
  function corner() {
    if (!item || mini) return;
    closePanels(); hideOsd();
    mini = true;
    el.classList.add('mini');
    toast('In the corner. Red brings it back, Stop ends it.');
    if (me.onCorner) me.onCorner();
  }
  function full() { if (!mini) return; mini = false; el.classList.remove('mini'); showOsd(); }

  function init() {
    el = $('player'); video = $('video'); osd = $('osd'); spin = $('spinner'); msg = $('pmsg');
    panelEl = $('ppanel'); sheetEl = $('psheet'); capsule = $('pcapsule');
    el.addEventListener('mousemove', function () { if (item && !mini && open === null) { osd.classList.add('pointing'); showOsd(); } });
    el.addEventListener('mousedown', function (e) { if (mini) { e.stopPropagation(); } });
    pointerBar();
    el.addEventListener('click', function (e) { if (mini) { e.stopPropagation(); full(); return; } if (e.target.closest('.glassbar')) return; if (item && open === null && !Menu.isOpen() && !panelEl.contains(e.target) && !sheetEl.contains(e.target)) Player.key(Keys.OK); });
    video.addEventListener('waiting', function () { if (live(att)) { spin.classList.remove('hidden'); att.waitingAt = att.waitingAt || Date.now(); } });
    video.addEventListener('playing', onPlaying);
    video.addEventListener('canplay', function () { if (live(att)) { spin.classList.add('hidden'); att.waitingAt = 0; } });
    video.addEventListener('timeupdate', onTime);
    video.addEventListener('error', function () { if (video.error) failed(att, 'error ' + video.error.code + ' ' + (video.error.message || '')); });
    video.addEventListener('ended', ended);
    video.addEventListener('pause', function () { if (item && live(att) && att.playedAt) showOsd(0); });
    video.addEventListener('play', function () { if (item && live(att)) showOsd(); });
    // Another app in front: the TV takes the video hardware away, so the stream is let go and picked up again after.
    document.addEventListener('visibilitychange', function () {
      if (!item) return;
      if (document.hidden) { keepPlace(); away = { at: place() }; stop(); }
      else if (away) { var from = away.at; away = null; begin(item.kind === 'live' ? 0 : from); }
    });
  }

  /** True while attempt `a` is the one in hand and has not ended. */
  function live(a) { return !!(item && a && a === att && !a.over); }

  function isWebOS26() { var m = /Chrome\/(\d+)/.exec(navigator.userAgent); return m && Number(m[1]) >= 132; }

  function fmt(s) {
    if (!isFinite(s) || s < 0) return '';
    s = Math.floor(s);
    var hh = Math.floor(s / 3600), m = Math.floor(s / 60) % 60, x = s % 60;
    return (hh ? hh + ':' + (m < 10 ? '0' : '') : '') + m + ':' + (x < 10 ? '0' : '') + x;
  }

  function clock() { var d = new Date(); return d.toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' }); }

  // ---- what the viewer sees ----------------------------------------------------------------------------

  function showOsd(ms) {
    osd.classList.add('show');
    clearTimeout(osdTimer);
    $('osdClock').textContent = clock();
    if (ms === 0) return;                       // stays (paused)
    osdTimer = setTimeout(function () { if (item && !video.paused) osd.classList.remove('show'); }, ms || 3500);
  }

  function hideOsd() { clearTimeout(osdTimer); osd.classList.remove('show'); }

  function onTime() {
    if (!live(att)) return;
    if (video.currentTime !== att.lastT) { att.lastT = video.currentTime; att.movedAt = Date.now(); if (att.playedAt) att.moves++; att.waitingAt = 0; }
    preferTracks();
    if (item.kind === 'live') return;
    resumeCheck();
    Subs.draw(video.currentTime);
    offerSkip();
    var d = video.duration;
    if (seekTo < 0) {
      $('osdPos').textContent = fmt(video.currentTime);
      $('osdFill').style.width = d ? (100 * video.currentTime / d) + '%' : '0';
      $('osdThumb').style.left = d ? (100 * video.currentTime / d) + '%' : '0';
    }
    $('osdDur').textContent = d && isFinite(d) ? '-' + fmt(d - video.currentTime) : '';
    if (item.next && !stopAfter && d && d - video.currentTime < Skips.credits(seriesKey(), d) && d - video.currentTime > 1 && !mini && open === null && !capsule._shown && !capsule._dismissed) showCapsule();
  }

  function drawLive() {
    var e = epg[item.id];
    var now = e && e.now ? e.now : '';
    $('osdNow').textContent = now;
    $('osdNext').textContent = e && e.next ? 'Next  ·  ' + e.next : '';
    if (e && e.start && e.stop && e.stop > e.start) {
      var p = Math.max(0, Math.min(1, (Date.now() / 1000 - e.start) / (e.stop - e.start)));
      $('osdFill').style.width = (100 * p) + '%';
      $('osdThumb').style.left = (100 * p) + '%';
      $('osdPos').textContent = timeOf(e.start);
      $('osdDur').textContent = timeOf(e.stop);
    } else { $('osdFill').style.width = '0'; $('osdThumb').style.left = '0'; $('osdPos').textContent = ''; $('osdDur').textContent = ''; }
  }

  function timeOf(unix) { return new Date(unix * 1000).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' }); }

  function flash(words, ms) {
    msg.textContent = words;
    msg.classList.remove('hidden');
    clearTimeout(msg._t);
    if (ms) msg._t = setTimeout(function () { msg.classList.add('hidden'); }, ms);
  }

  // ---- playing ---------------------------------------------------------------------------------------------

  /** A <source> whose type the TV says it can't play is skipped without being tried, so only accepted types are named. */
  function typed(t) { return t && video.canPlayType(t.split(';')[0]) ? t : ''; }

  function source() {
    if (item.input) return { url: 'ext://hdmi:' + item.input, type: 'service/webos-external' };
    if (item.kind === 'live') {
      if (plan.hls) return { url: Xtream.liveUrl(item.id, false, plan.alt), type: typed('application/vnd.apple.mpegurl') };
      return { url: Xtream.liveUrl(item.id, true, plan.alt), type: tsType() };
    }
    if (item.kind === 'catchup') return { url: item.url(plan.alt), type: tsType() };
    var c = plan.copies[plan.copy], ext = (c.ext || 'mp4').toLowerCase();
    var types = { mp4: 'video/mp4', m4v: 'video/mp4', m3u8: 'application/vnd.apple.mpegurl' };
    return { url: item.kind === 'film' ? Xtream.filmUrl(c.id, ext, plan.alt) : Xtream.episodeUrl(c.id, ext, plan.alt), type: ext === 'ts' ? tsType() : typed(types[ext]) };
  }

  function tsType() {
    var t = typed('video/mp2t');
    return t && plan.plex ? t + ';mediaOption=' + encodeURIComponent(JSON.stringify({ mediaTransportType: 'PLEX' })) : t;
  }

  /** Lets go of the stream: the TV has one video decoder and the account may have one connection. */
  function stop() {
    if (att) att.over = true;
    gen++;
    clearTimeout(waitTimer);
    clearInterval(watch);
    video.pause();
    while (video.firstChild) video.removeChild(video.firstChild);
    video.removeAttribute('src');
    try { video.load(); } catch (e) { }
  }

  /** Starts `item` afresh, from `from` seconds. */
  function begin(from) {
    plan = { copies: [{ id: item.id, ext: item.ext }], copy: 0, again: 0, drops: 0, busy: 0, askedCopies: false, everPlayed: false, from: from || 0,
      plex: limits.oneConnection && isWebOS26(), swapped: false, alt: doorFor(item), turned: false, hls: false };
    capsule._shown = false; capsule._dismissed = false; capsule.classList.add('hidden');
    if (open === 'capsule') open = null;
    skip = null; $('pskip').classList.add('hidden');
    Subs.use('');
    shape();
    if (item.kind !== 'live') (function (it) { Subs.kept(it.key).then(function (t) { if (t && item === it) Subs.use(t); }); })(item);
    seekTo = -1;
    $('osdTitle').textContent = item.name;
    $('osdSub').textContent = item.sub || '';
    $('osdKind').textContent = item.kind === 'live' ? 'LIVE' : '';
    $('osdNow').textContent = ''; $('osdNext').textContent = '';
    $('osdPos').textContent = ''; $('osdDur').textContent = ''; $('osdFill').style.width = '0'; $('osdThumb').style.left = '0';
    $('osdHelp').textContent = item.kind === 'live' ? 'OK  channels   ·   ▲ ▼  change   ·   ◀  last channel   ·   ▶  options' : 'OK  pause   ·   ◀ ▶  jump   ·   ▼  options';
    msg.classList.add('hidden');
    video.playbackRate = 1;
    drawKeys();
    if (item.kind === 'live' && !item.input) {
      drawLive();
      Store.addRecentLive(item.id);
      fetchEpg(item.id, drawLive);
    }
    attempt(0);
    showOsd(5000);
  }

  /**
   * Which of the provider's two doors (https, http) to knock on first. Ids only grow, and it is the newer titles that
   * one door can't serve, so what is kept is the lowest id that needed the other door; a newer one that didn't moves it.
   */
  function doorFor(it) { var from = Store.get('altFrom', {})[it.kind]; return Xtream.hasAlt() && (Store.get('altWins', 0) >= 3 || (from != null && Number(it.id) >= from)); }
  function learnDoor() {
    var d = Store.get('altFrom', {}), id = Number(item.kind === 'live' ? item.id : plan.copies[plan.copy].id), was = d[item.kind];
    // Three titles that only played at the other door: it is the one this provider really uses, so it goes first.
    if (plan.turned) Store.set('altWins', plan.alt ? Store.get('altWins', 0) + 1 : 0);
    if (plan.alt && plan.turned) d[item.kind] = was == null ? id : Math.min(was, id);
    else if (!plan.alt && was != null && id >= was) d[item.kind] = id + 1;
    else return;
    Store.set('altFrom', d);
  }

  /** One try at the plan's current step, after `delay` ms. */
  function attempt(delay) {
    stop();
    spin.classList.remove('hidden');
    var mine = ++gen;
    waitTimer = setTimeout(function () {
      if (mine !== gen || !item) return;
      var a = att = { n: mine, at: Date.now(), playedAt: 0, lastT: -1, movedAt: 0, moves: 0, seekingAt: 0, waitingAt: 0, over: false, from: plan.from, placed: !(plan.from > 0), seeks: 0 };
      var st = source(), s = document.createElement('source');
      s.src = st.url;
      if (st.type) s.type = st.type;
      s.addEventListener('error', function () { failed(a, 'refused'); });
      video.appendChild(s);
      try { video.load(); } catch (e) { }
      video.play().catch(function () { });
      watch = setInterval(function () { look(a); }, 1000);
    }, delay || 0);
  }

  /** The watchdog: failures that raise no error. */
  function look(a) {
    if (!live(a)) return;
    var now = Date.now();
    if (!a.playedAt) {
      if (now - a.at > (item.kind === 'live' ? START_LIVE : START_FILM)) failed(a, 'did not start');
      return;
    }
    if (video.seeking) {                               // a jump that never lands
      a.seekingAt = a.seekingAt || now;
      if (now - a.seekingAt > START_FILM) failed(a, 'jump did not land');
      return;
    }
    if (a.seekingAt) { a.seekingAt = 0; a.movedAt = now; }
    if (video.paused || seekTo >= 0) { a.movedAt = now; a.waitingAt = 0; return; }
    // On this TV the clock of a live stream can stay at 0 while it plays well, so a clock that never moved proves
    // nothing by itself: only one that was moving and stopped, a stream waiting for data, or one with no picture.
    var frozen = a.moves > 2 && now - a.movedAt > FROZEN, starved = a.waitingAt && now - a.waitingAt > FROZEN;
    var sound = video.audioTracks && video.audioTracks.length > 0;      // a radio channel has no picture to wait for
    var blank = !sound && a.moves < 3 && !video.videoWidth && now - a.playedAt > (item.kind === 'live' ? START_LIVE : 45000);   // a big film can take this long to show
    if (now - a.playedAt > STEADY && !a.waitingAt && !frozen && !blank && (video.videoWidth || a.moves > 2)) { plan.drops = 0; plan.again = 0; plan.busy = 0; }
    if (frozen || starved || blank) failed(a, frozen ? 'picture froze' : starved ? 'ran dry' : 'no picture');
  }

  function onPlaying() {
    if (!live(att)) return;
    spin.classList.add('hidden');
    msg.classList.add('hidden');
    att.waitingAt = 0;
    if (!att.playedAt) { att.playedAt = Date.now(); att.movedAt = Date.now(); plan.everPlayed = true; learnDoor(); if (item.kind === 'live' && !item.input) { Store.setFailing(item.id, false); (item.gone || []).forEach(function (id) { Store.setFailing(id, true); }); item.gone = []; } }
    resumeCheck();
    if (item.kind === 'live') drawLive();
  }

  /** Puts a film back where it was left, and makes sure it took: until then the saved place is not touched. */
  function resumeCheck() {
    if (att.placed || !video.duration || !isFinite(video.duration)) return;
    if (att.from > video.duration - 5) { att.placed = true; return; }
    if (Math.abs(video.currentTime - att.from) < 8 && att.seeks) { att.placed = true; if (!plan.told && att.from > 60) { plan.told = true; flash('Resumed at ' + fmt(att.from), 2500); } return; }
    if (video.seeking || (att.seekAt && Date.now() - att.seekAt < 3000)) return;
    if (att.seeks >= 4) { att.placed = true; toast('Couldn\'t jump to where you left off'); return; }
    att.seeks++; att.seekAt = Date.now();
    try { video.currentTime = att.from; } catch (e) { }
  }

  function toast(w) { if (typeof UI !== 'undefined') UI.toast(w); }

  /** Where the film is now: the place it is on its way to, until it gets there. */
  function place() {
    if (!item || item.kind === 'live') return 0;
    if (seekTo >= 0) return seekTo;
    if (!att || !att.placed || !video.duration) return plan ? plan.from : 0;
    return video.currentTime || plan.from;
  }

  function failed(a, why) {
    if (!live(a)) return;
    var at = place(), played = !!a.playedAt;
    noteFailure(why, a);
    a.over = true;
    if (item.input) { close(); toast('This TV doesn\'t let Stage show its inputs'); return; }
    spin.classList.remove('hidden');
    if (item.kind !== 'live') plan.from = at;

    if (played) {                                      // it was playing: the same again, waiting longer each time
      if (plan.drops < BACKOFF.length) {
        if (plan.drops > 0) flash('Reconnecting…');
        attempt(BACKOFF[plan.drops++]);
        return;
      }
      giveUp();
      return;
    }
    // Each round knocks on both doors: a refusal can also mean the last stream is still being counted, so a door that
    // said no once is not written off, and the next round starts again at the first one.
    if (!plan.everPlayed && Xtream.hasAlt()) {
      plan.alt = !plan.alt;
      plan.turned = !plan.turned;
      if (plan.turned) { attempt(Date.now() - a.at < 3000 ? 400 : 1800); return; }
    }
    if (plan.again < 1) { plan.again++; attempt(1800); return; }
    if (plan.busy < BUSY.length) { askBusy(); return; }
    nextStep();
  }

  /**
   * Refused twice. A provider can go on counting a closed stream for up to a minute and a half, and refuses with
   * the same answers as for a missing file, so it is asked whether the account is full before the title is blamed.
   */
  function askBusy() {
    var mine = gen, it = item;
    var on = function (full) {
      if (mine !== gen || item !== it) return;
      plan.full = full;
      if (!full) { plan.busy = BUSY.length; nextStep(); return; }
      flash('Waiting for your last stream to close…');
      attempt(BUSY[plan.busy++]);
    };
    Xtream.status().then(function (u) { on(!!u && Number(u.max_connections) > 0 && Number(u.active_cons) >= Number(u.max_connections)); }).catch(function () { on(false); });
  }

  function nextStep() {
    if (item.kind === 'live') {
      if (!plan.everPlayed && !plan.swapped && isWebOS26()) { plan.swapped = true; plan.plex = !plan.plex; attempt(1800); return; }
      if (!plan.everPlayed && !plan.hls && (!limits.formats.length || limits.formats.indexOf('m3u8') >= 0)) { plan.hls = true; attempt(1800); return; }
      if (plan.everPlayed && plan.drops < BACKOFF.length) { flash('Reconnecting…'); attempt(BACKOFF[plan.drops++]); return; }
      giveUp();
      return;
    }
    if (plan.everPlayed && plan.drops < BACKOFF.length) { flash('Reconnecting…'); attempt(BACKOFF[plan.drops++]); return; }   // this copy is good
    otherCopy();
  }

  function otherCopy() {
    var mine = gen, it = item;
    function step() {
      if (mine !== gen || item !== it) return;         // the viewer moved on while the copies were looked up
      if (plan.copy + 1 < plan.copies.length) { plan.copy++; plan.turned = false; plan.everPlayed = false; plan.drops = 0; flash('Trying another copy…'); attempt(1200); }
      else giveUp();
    }
    if (plan.askedCopies || !item.others) { step(); return; }
    plan.askedCopies = true;
    item.others().then(function (l) { plan.copies = plan.copies.concat((l || []).slice(0, 5)); step(); }).catch(step);
  }

  /**
   * A channel that won't play: the provider's other channels showing the same thing, best picture first, three at most.
   * Never when the account is full, as no channel would play then.
   */
  function backup() {
    if (item.kind !== 'live' || plan.full || !item.list || Store.get('autoBackup', true) === false) return false;
    var gone = (item.gone || []).concat([String(item.id)]), now = item.list[item.index];
    if (gone.length > 3 || !now) return false;
    var d = Library.sameChannel(now).filter(function (c) { return gone.indexOf(String(c.stream_id)) < 0 && !Store.failing(c.stream_id); })[0];
    if (!d) return false;
    swap(d);
    item.gone = gone;
    UI.toast('That one isn\'t working. Trying ' + d.name, 4000);
    return true;
  }

  /** Everything in the plan was tried. Asks the provider whether the account is busy, so the words can say so. */
  function giveUp() {
    if (backup()) return;
    var mine = gen, it = item, what = item.kind === 'live' ? 'This channel' : 'This';
    var tail = item.kind === 'live' ? '  ▲ ▼ for another, OK to try again, Back to leave.' : '  OK to try again, Back to leave.';
    stop(); mine = gen;
    spin.classList.add('hidden');
    plan.done = true;
    flash(what + ' isn\'t playing right now.' + tail);
    Xtream.status().then(function (u) {
      if (mine !== gen || item !== it || !u) return;
      if (item.kind === 'live' && String(u.status || 'active').toLowerCase() === 'active' && Number(u.active_cons) < (Number(u.max_connections) || 1)) Store.setFailing(item.id, true);
      if (u.status && String(u.status).toLowerCase() !== 'active') flash('Your provider says this account is ' + String(u.status).toLowerCase() + '. Back to leave.');
      else if (Number(u.max_connections) > 0 && Number(u.active_cons) >= Number(u.max_connections))
        flash('Your account is in use somewhere else (' + u.active_cons + ' of ' + u.max_connections + ').' + tail);
    }).catch(function () { if (mine === gen && item === it) flash('Can\'t reach your provider. Check the internet connection.' + tail); });
  }

  /** The last 40 failures, kept on the TV for a look through the inspector: never an address with the account in it. */
  function noteFailure(why, a) {
    try {
      var l = JSON.parse(localStorage.getItem('stage.failures') || '[]'), c = plan.copies[plan.copy];
      l.unshift({ at: new Date().toISOString(), kind: item.kind, id: item.kind === 'live' ? item.id : c.id, ext: c.ext || '', name: item.name, sub: item.sub || '', why: why,
        afterMs: Date.now() - a.at, played: a.playedAt ? Date.now() - a.playedAt : 0, copy: plan.copy, again: plan.again, drops: plan.drops, plex: plan.plex, alt: plan.alt, hls: plan.hls, ready: video.readyState, net: video.networkState });
      localStorage.setItem('stage.failures', JSON.stringify(l.slice(0, 40)));
    } catch (e) { }
  }

  function fetchEpg(id, then) {
    if (epg[id] && Date.now() - epg[id].at < 5 * 60000) { if (then) then(); return; }
    Xtream.shortEpg(id).then(function (r) {
      var l = (r && r.epg_listings) || [];
      epg[id] = { at: Date.now(), now: l[0] ? Xtream.unb64(l[0].title) : '', next: l[1] ? Xtream.unb64(l[1].title) : '',
        start: l[0] ? Number(l[0].start_timestamp) : 0, stop: l[0] ? Number(l[0].stop_timestamp) : 0 };
      if (then && item && item.id === id) then();
    }).catch(function () { epg[id] = { at: Date.now(), now: '', next: '' }; });
  }

  function keepPlace() {
    if (!item || item.kind === 'live' || item.kind === 'catchup' || !att || !att.placed || !video.duration || !isFinite(video.duration) || video.currentTime < 5) return;
    var nx = item.kind === 'episode' && item.next && video.currentTime > video.duration * 0.9 ? item.next() : null;
    Store.savePlace({ nx: nx ? { key: nx.key, id: nx.id, ext: nx.ext, sub: nx.sub, open: nx.open } : null, key: item.key, pos: video.currentTime, dur: video.duration, name: item.name, sub: item.sub || '',
      poster: item.poster || '', open: item.open || null, ext: item.ext, id: item.id, kind: item.kind });
  }

  function ended() {
    if (!live(att)) return;
    if (item.kind === 'live') { failed(att, 'ended'); return; }
    if (video.duration && isFinite(video.duration) && video.currentTime < video.duration * 0.95 - 10) { failed(att, 'ended early'); return; }
    keepPlace();
    if (me.onFinished && item.next && item.next() && Store.get('autoNext', true) && !stopAfter) me.onFinished(item, video.duration / 60);
    playNext(true);
  }

  function playNext(auto) {
    var n = item && item.next ? item.next() : null;
    if (auto && (stopAfter || !Store.get('autoNext', true))) n = null;
    stopAfter = false;
    if (!n) { close(); return; }
    if (auto && ++autoPlayed >= 3 && Date.now() - lastKeyAt > 60 * 60000) { askStill(n); return; }
    item = n;
    var placed = Store.place(item.key);
    begin(placed && !placed.done ? placed.pos : 0);
  }

  // ---- the panels ------------------------------------------------------------------------------------------

  function closePanels() {
    open = null;
    panelEl.classList.add('hidden'); sheetEl.classList.add('hidden');
    if (capsule._shown) { capsule.classList.add('hidden'); capsule._shown = false; capsule._dismissed = true; }
    $('pstill').classList.add('hidden');
  }

  var panelRows = [], panelAt = 0;

  function focusRow(rows, at) {
    rows.forEach(function (r, i) { r.classList.toggle('on', i === at); });
    var r = rows[at];
    if (r) { var box = r.parentElement; var top = r.offsetTop - box.clientHeight / 2 + r.offsetHeight / 2; box.scrollTop = Math.max(0, top); }
  }

  /** The channel list: only the rows around the selector are drawn (a provider can list 10,000). */
  var winFrom = 0, WIN = 60;

  function showChannels() {
    if (!item.list || !item.list.length) return;
    open = 'channels';
    panelAt = item.index;
    drawWindow();
    panelEl.classList.remove('hidden');
    focusChannel();
    hideOsd();
  }

  function drawWindow() {
    winFrom = Math.max(0, Math.min(panelAt - WIN / 2, item.list.length - WIN));
    panelEl.innerHTML = '';
    panelEl.appendChild(h('div', 'phead', 'Channels'));
    var box = h('div', 'plist');
    var first = winFrom;
    panelRows = item.list.slice(winFrom, winFrom + WIN).map(function (c, k) {
      var r = h('div', 'prow' + (winFrom + k === item.index ? ' now' : ''));
      r.appendChild(UI.art(c.stream_icon, 'plogo', UI.initials(c.name)));
      var w = h('div', 'pwords');
      w.appendChild(h('div', 'pname', c.name));
      r._epg = h('div', 'pnow', epg[c.stream_id] && epg[c.stream_id].now ? epg[c.stream_id].now : '');
      w.appendChild(r._epg);
      r.appendChild(w);
      r._id = c.stream_id;
      r.addEventListener('mouseenter', function () { panelAt = first + k; panelRows.forEach(function (q) { q.classList.toggle('on', q === r); }); });
      r.addEventListener('click', function (e) { e.stopPropagation(); Player.key(Keys.OK); });
      box.appendChild(r);
      return r;
    });
    panelEl.appendChild(box);
  }

  function focusChannel() {
    var k = panelAt - winFrom;
    if ((k < 8 && winFrom > 0) || (k > WIN - 8 && winFrom + WIN < item.list.length)) { drawWindow(); k = panelAt - winFrom; }
    focusRow(panelRows, k);
    clearTimeout(epgTimer);
    epgTimer = setTimeout(epgAround, 350);             // once the selector rests, not for every row it passes
  }

  var epgTimer = 0;

  function epgAround() {
    if (open !== 'channels') return;
    var k = panelAt - winFrom;
    panelRows.slice(Math.max(0, k - 2), k + 4).forEach(function (r) {
      var fill = function () { if (epg[r._id] && r._epg.isConnected) r._epg.textContent = epg[r._id].now; };
      if (epg[r._id]) { fill(); return; }
      Xtream.shortEpg(r._id).then(function (x) {
        var l = (x && x.epg_listings) || [];
        epg[r._id] = { at: Date.now(), now: l[0] ? Xtream.unb64(l[0].title) : '', next: l[1] ? Xtream.unb64(l[1].title) : '', start: l[0] ? Number(l[0].start_timestamp) : 0, stop: l[0] ? Number(l[0].stop_timestamp) : 0 };
        fill();
      }).catch(function () { });
    });
  }

  function pick(title, options, now, then) {
    Menu.open(title, options.map(function (o) { return { label: o[1], on: o[0] === now, act: function () { then(o[0], o[1]); } }; }));
  }

  function showOptions() {
    open = 'options';
    sheetEl.innerHTML = '';
    sheetEl.appendChild(h('div', 'phead', 'Options'));
    var box = h('div', 'plist'), isLive = item.kind === 'live', c = isLive ? item.list[item.index] : null;
    panelRows = [];
    function row(name, value, act) {
      var r = h('div', 'prow opt' + (act ? '' : ' none'));
      r.appendChild(h('div', 'pname', name));
      r._value = h('div', 'pvalue', value);
      r.appendChild(r._value);
      r._act = act;
      box.appendChild(r); panelRows.push(r);
      r.addEventListener('mouseenter', function () { panelAt = panelRows.indexOf(r); focusRow(panelRows, panelAt); });
      r.addEventListener('click', function () { if (act) act(r); });
    }
    var i, at = video.audioTracks, tt = video.textTracks;
    if (at && at.length > 1) {
      var names = [], cur = 0;
      for (i = 0; i < at.length; i++) { names.push([i, trackName(at[i], i)]); if (at[i].enabled) cur = i; }
      row('Audio', names[cur][1], function (r) { pick('Audio', names, cur, function (n, w) { cur = n; att.heard = true; choose('a', at[n], n); for (var k = 0; k < at.length; k++) at[k].enabled = k === n; r._value.textContent = w; }); });
    } else row('Audio', 'One track', null);
    var subs = [[-1, 'Off']], on = -1;
    for (i = 0; tt && i < tt.length; i++) { subs.push([i, trackName(tt[i], i)]); if (tt[i].mode === 'showing') on = i; }
    if (Subs.on()) { subs.push([99, 'OpenSubtitles']); on = 99; }
    if (subs.length > 1) row('Subtitles', subs.filter(function (x) { return x[0] === on; })[0][1], function (r) {
      pick('Subtitles', subs, on, function (n, w) { on = n; att.read = true; if (n !== 99) choose('s', n < 0 ? null : tt[n], n); for (var k = 0; k < tt.length; k++) tt[k].mode = k === n ? 'showing' : 'disabled'; if (n !== 99) Subs.use(''); r._value.textContent = w; });
    });
    else row('Subtitles', 'None in this stream', null);
    if (!isLive) {
      row('Find subtitles', Subs.ready() ? 'OpenSubtitles' : 'Needs a key, in Settings', Subs.ready() ? findSubs : null);
      if (Subs.on()) {
        row('Subtitle size', ['Small', 'Medium', 'Large'][Store.get('subSize', 1)], function (r) { var n = (Store.get('subSize', 1) + 1) % 3; Store.set('subSize', n); $('psubs').className = 'psubs size' + n; r._value.textContent = ['Small', 'Medium', 'Large'][n]; });
        row('Subtitle timing', shiftWords(), function (r) { pick('Subtitle timing', [-5, -2, -1, -0.5, 0, 0.5, 1, 2, 5].map(function (n) { return [n, n ? Math.abs(n) + ' s ' + (n < 0 ? 'earlier' : 'later') : 'As it came']; }), Store.get('subShift', 0), function (n) { Store.set('subShift', n); r._value.textContent = shiftWords(); }); });
      }
    }
    row('Picture size', SHAPES[Store.get('shape', 0)], function (r) { var n = (Store.get('shape', 0) + 1) % 3; Store.set('shape', n); shape(); r._value.textContent = SHAPES[n]; });
    if (isLive) {
      var fav = 'live:' + item.id, same = c ? Library.sameChannel(c) : [];
      row('Favourite', Store.isFav(fav) ? 'Yes' : 'No', function (r) { r._value.textContent = Store.toggleFav(fav) ? 'Yes' : 'No'; });
      row('Backup channels', same.length ? String(same.length) : 'None', same.length ? function () { Menu.open('Backup channels', same.map(function (d) { return { label: d.name, act: function () { closePanels(); swap(d); } }; })); } : null);
      if (item.guide) row('What\'s on', '', function () { closePanels(); item.guide(); });
    } else {
      var speeds = [[0.5, '0.5×'], [0.75, '0.75×'], [1, 'Normal'], [1.25, '1.25×'], [1.5, '1.5×'], [2, '2×']];
      row('Speed', (speeds.filter(function (x) { return x[0] === video.playbackRate; })[0] || speeds[2])[1], function (r) { pick('Speed', speeds, video.playbackRate, function (n, w) { video.playbackRate = n; r._value.textContent = w; }); });
      if (item.episodes) row('Episodes', '', function () {
        var e = item.episodes();
        Menu.open('Episodes', e.list.map(function (x, k) { return { label: (x.episode_num || k + 1) + '.  ' + String(x.title || 'Episode').replace(item.name, '').replace(/^[\s\-–:]+/, '').replace(/^S\d+E\d+\s*[-–:]?\s*/i, ''), value: Store.watched('ep:' + x.id) ? 'Watched' : '', on: k === e.at, act: function () { closePanels(); if (k !== e.at) change(e.item(k)); } }; }));
      });
      row('From the start', '', function () { closePanels(); plan.from = 0; att.placed = true; try { video.currentTime = 0; } catch (e) { } video.play().catch(function () { }); });
      if (item.others) row('Another version', '', function () { flash('Looking…'); var it = item; item.others().then(function (l) { if (item !== it) return; msg.classList.add('hidden'); if (!l.length) { flash('Your provider has just this one.', 3000); return; } Menu.open('Another version', l.map(function (o) { return { label: o.words || (o.ext || '').toUpperCase() + '  ·  ' + o.id, act: function () { closePanels(); var from = place(); plan.copies.push({ id: o.id, ext: o.ext }); plan.copy = plan.copies.length - 1; plan.again = 0; plan.from = from; plan.everPlayed = false; attempt(300); } }; })); }).catch(function () { flash('That didn\'t load.', 3000); }); });
      if (item.next && item.next()) { row('Next episode', '', function () { closePanels(); keepPlace(); playNext(false); }); row('Stop after this episode', stopAfter ? 'Yes' : 'No', function (r) { stopAfter = !stopAfter; r._value.textContent = stopAfter ? 'Yes' : 'No'; }); }
    }
    row('Keep it in the corner', 'Red button', corner);
    row('Sleep timer', sleepAt ? Math.ceil((sleepAt - Date.now()) / 60000) + ' min left' : 'Off', function (r) { pick('Sleep timer', [[0, 'Off'], [15, '15 minutes'], [30, '30 minutes'], [45, '45 minutes'], [60, '1 hour'], [90, '1½ hours'], [120, '2 hours']], 0, function (n, w) { sleepAt = n ? Date.now() + n * 60000 : 0; r._value.textContent = n ? w : 'Off'; }); });
    if (isLive) row('Reload the channel', '', function () { closePanels(); begin(0); });
    if (isWebOS26() && (isLive || (item.ext || '') === 'ts')) row('Connection', plan.plex ? 'Single' : 'Standard', function (r) { plan.plex = !plan.plex; r._value.textContent = plan.plex ? 'Single' : 'Standard'; plan.again = 0; plan.drops = 0; attempt(1200); });
    sheetEl.appendChild(box);
    sheetEl.classList.remove('hidden');
    panelAt = 0; while (panelAt < panelRows.length - 1 && !panelRows[panelAt]._act) panelAt++;
    focusRow(panelRows, panelAt);
    hideOsd();
  }

  function shiftWords() { var n = Store.get('subShift', 0); return n ? Math.abs(n) + ' s ' + (n < 0 ? 'earlier' : 'later') : 'As it came'; }

  /** Another item in place of this one, from where that one was left. */
  function change(it) { keepPlace(); item = it; var p = Store.place(it.key); begin(p && !p.done ? p.pos : 0); }

  /** A channel that may not be in the list being watched: it joins it next to this one. */
  function swap(d) {
    var i = item.list.map(function (x) { return String(x.stream_id); }).indexOf(String(d.stream_id));
    if (i < 0) { item.list = item.list.slice(); item.list.splice(item.index + 1, 0, d); i = item.index + 1; }
    livePrev = item.list[item.index];
    item.index = i;
    tune(d);
  }

  function findSubs() {
    var it = item, m = /S(\d+) E(\d+)/.exec(item.sub || ''), lang = Store.get('subLang', '') || 'en';
    flash('Looking on OpenSubtitles…');
    Subs.search({ title: UI.clean(item.name).replace(/\s*\([^)]*\)\s*$/, ''), season: m && item.kind === 'episode' ? Number(m[1]) : 0, episode: m && item.kind === 'episode' ? Number(m[2]) : 0, year: item.year }, lang).then(function (l) {
      if (item !== it) return;
      msg.classList.add('hidden');
      if (!l.length) { flash('None there in ' + tongue(lang) + '.', 3500); return; }
      Menu.open('Subtitles in ' + tongue(lang), l.map(function (o) { return { label: o.name, value: o.hi ? 'for the hard of hearing' : '', act: function () {
        flash('Downloading…');
        Subs.fetch(o.id).then(function (text) { if (item !== it) return; Subs.keep(it.key, text); Subs.use(text); closePanels(); flash('Subtitles on', 2000); }).catch(function (e) { flash(e.message, 4000); });
      } }; }));
    }).catch(function (e) { if (item === it) flash(e.message, 4000); });
  }

  function showCapsule() {
    var n = item.next ? item.next() : null;
    if (!n) return;
    capsule._shown = true;
    capsule.innerHTML = '';
    capsule.appendChild(h('div', 'cap-kicker', 'NEXT EPISODE'));
    capsule.appendChild(h('div', 'cap-title', n.sub || n.name));
    capsule.appendChild(h('div', 'cap-help', 'OK to play it now  ·  Back to stay'));
    capsule.classList.remove('hidden');
    open = 'capsule';
  }

  function askStill(nextItem) {
    if (mini) { close(); return; }
    open = 'still';
    video.pause();
    var s = $('pstill');
    s.innerHTML = '';
    s.appendChild(h('div', 'cap-title', 'Still watching?'));
    s.appendChild(h('div', 'cap-help', 'OK to carry on with ' + (nextItem.sub || nextItem.name) + '  ·  Back to stop'));
    s.classList.remove('hidden');
    s._next = nextItem;
  }

  // ---- keys ------------------------------------------------------------------------------------------------

  function zap(step) {
    if (!item.list || item.list.length < 2) return;
    livePrev = item.list[item.index];
    // Past channels that didn't work lately, unless they are all there is.
    var n = item.list.length, i = item.index, k = 0;
    do { i = (i + step + n) % n; k++; } while (k < n && Store.failing(item.list[i].stream_id));
    item.index = k < n ? i : (item.index + step + n) % n;
    tune(item.list[item.index]);
  }

  /** To a channel. Pressed quickly, the names go by and only the last one is asked for. */
  function tune(c) {
    item.gone = [];
    item.id = c.stream_id; item.name = c.name; item.sub = c.num ? 'Channel ' + c.num : '';
    stop();
    spin.classList.remove('hidden'); msg.classList.add('hidden');
    $('osdTitle').textContent = item.name; $('osdSub').textContent = item.sub;
    drawLive();
    showOsd(5000);
    clearTimeout(zapTimer);
    zapTimer = setTimeout(function () { if (item && item.kind === 'live') begin(0); }, 300);
  }

  /** A channel by its number, typed on the remote: in this list first, then anywhere. */
  var typed_ = '', typeTimer = 0;
  function typeNumber(d) {
    typed_ = (typed_ + d).slice(-5);
    flash('Channel ' + typed_);
    clearTimeout(typeTimer);
    typeTimer = setTimeout(function () {
      var n = Number(typed_), hit = function (l) { return l.filter(function (c) { return Number(c.num) === n; })[0]; }; typed_ = '';
      if (!item || item.kind !== 'live') return;
      var c = hit(item.list) || hit(Library.channels());
      if (!c) { flash('No channel ' + n, 2000); return; }
      msg.classList.add('hidden');
      if (String(c.stream_id) !== String(item.id)) swap(c);
    }, 1600);
  }

  function seek(dir) {
    if (!video.duration || !isFinite(video.duration)) return;
    var now = Date.now();
    seekStep = now - lastSeekAt < 450 ? Math.min(seekStep + 10, 120) : 10;
    lastSeekAt = now;
    var from = seekTo >= 0 ? seekTo : video.currentTime;
    if (seekTo < 0) seekFrom = from;
    att.placed = true;
    seekTo = Math.max(0, Math.min(video.duration - 2, from + seekStep * dir));
    $('osdPos').textContent = fmt(seekTo);
    $('osdFill').style.width = (100 * seekTo / video.duration) + '%';
    $('osdThumb').style.left = (100 * seekTo / video.duration) + '%';
    $('osdJump').textContent = (dir > 0 ? '+' : '−') + seekStep + ' s';
    $('osdJump').classList.add('show');
    clearTimeout(seekTimer);
    seekTimer = setTimeout(function () {
      if (seriesKey()) Skips.jumped(seriesKey(), seekFrom, seekTo, video.duration);
      try { video.currentTime = seekTo; } catch (e) { }
      seekTo = -1;
      $('osdJump').classList.remove('show');
    }, 300);
    showOsd();
  }

  function panelKey(k) {
    var rows = panelRows;
    if (k === Keys.BACK || k === Keys.ESC || k === Keys.BACKSPACE) { closePanels(); showOsd(); return true; }
    var n = open === 'channels' ? item.list.length : rows.length;
    var step = k === Keys.UP ? -1 : k === Keys.DOWN ? 1 : k === Keys.CH_UP ? -8 : k === Keys.CH_DOWN ? 8 : 0;
    if (step) {
      panelAt = Math.max(0, Math.min(n - 1, panelAt + step));
      if (open === 'channels') focusChannel(); else focusRow(rows, panelAt);
      return true;
    }
    if (k === Keys.OK) {
      var r = rows[panelAt];
      if (open === 'channels') { if (panelAt !== item.index) { livePrev = item.list[item.index]; item.index = panelAt; tune(item.list[panelAt]); } closePanels(); showOsd(); }
      else if (r && r._act) r._act(r);
      return true;
    }
    return true;
  }

  function close() {
    keepPlace();
    var over = item && item.kind !== 'live' && item.kind !== 'catchup' && att && att.placed && video.duration && isFinite(video.duration) && video.currentTime > video.duration * 0.93 ? [item, video.duration / 60] : null;
    if (item && item.kind === 'episode' && att && att.playedAt) Skips.left(seriesKey(), video.currentTime, video.duration);
    Subs.use(''); skip = null; stopAfter = false; $('pskip').classList.add('hidden');
    clearInterval(saveTimer);
    clearTimeout(zapTimer); clearTimeout(seekTimer); seekTo = -1; away = null;
    closePanels();
    stop();
    el.classList.add('hidden');
    hideOsd();
    msg.classList.add('hidden');
    var done = onClose;
    mini = false; el.classList.remove('mini', 'pointing'); osd.classList.remove('pointing');
    item = null; onClose = null; autoPlayed = 0; att = null; plan = null;
    if (done) done();
    if (over && me.onFinished) me.onFinished(over[0], over[1]);
  }

  var me = {
    init: init,
    catchup: true,          // plays guide.js's past programmes
    /** What a channel is showing, for its tile: `then` gets the words ('' when the provider doesn't say). */
    now: function (id, then) {
      var e = epg[id];
      if (e && Date.now() - e.at < 5 * 60000) { then(e.now); return; }
      Xtream.shortEpg(id).then(function (r) {
        var l = (r && r.epg_listings) || [];
        epg[id] = { at: Date.now(), now: l[0] ? Xtream.unb64(l[0].title) : '', next: l[1] ? Xtream.unb64(l[1].title) : '', start: l[0] ? Number(l[0].start_timestamp) : 0, stop: l[0] ? Number(l[0].stop_timestamp) : 0 };
        then(epg[id].now);
      }).catch(function () { then(''); });
    },
    /** What is on now: {kind, id, name}, or null. */
    playing: function () { return item ? { kind: item.kind, id: item.id, name: item.name } : null; },
    stop: function () { if (item) close(); },
    onFinished: null,       // told of a title watched to its end when the player closes, or goes on to the next
    allowed: null,          // asked before anything plays; false means not now
    /** In front, taking the keys. A picture in the corner is `on` but not `open`. */
    open: function () { return !!item && !mini; },
    on: function () { return !!item; },
    mini: function () { return mini; },
    full: full, corner: corner, onCorner: null,
    /** One of the TV's own HDMI inputs in the corner: a trial, closed with a word when the TV refuses. */
    showInput: function (n) { var one = { stream_id: 'hdmi' + n, name: 'HDMI ' + n }; me.play({ kind: 'live', input: n, id: 'hdmi' + n, name: one.name, sub: 'The TV\'s own input', list: [one], index: 0 }, 0, function () { }); corner(); },
    /** The wheel over the picture: along a film ten seconds a notch, or through a panel's rows. */
    wheel: function (d, target) {
      if (open === 'channels' || open === 'options') me.key(d > 0 ? Keys.DOWN : Keys.UP);
      else if (open === null && item.kind !== 'live') me.key(d > 0 ? Keys.RIGHT : Keys.LEFT);
      else showOsd();
    },
    /** A spoken control: "pause", "next". */
    say: function (c) {
      if (/pause/.test(c)) video.pause(); else if (/stop/.test(c)) close(); else if (/^play|resume/.test(c)) video.play().catch(function () { });
      else if (/next/.test(c)) { if (item.kind === 'live') zap(1); else if (item.next && item.next()) { keepPlace(); playNext(false); } } else if (/prev/.test(c) && item.kind === 'live') zap(-1);
    },
    tongue: tongue,
    setLimits: function (l) { limits = { oneConnection: !!(l && l.oneConnection), formats: (l && l.formats) || [] }; },
    /** Plays `it`; `startAt` in seconds; `closed` runs when the viewer leaves the player. */
    play: function (it, startAt, closed) {
      if (me.allowed && !me.allowed()) return;
      if (mini) { mini = false; el.classList.remove('mini'); keepPlace(); }
      item = it; onClose = closed; autoPlayed = 0; lastKeyAt = Date.now(); livePrev = null;
      el.classList.remove('hidden');
      $('psubs').className = 'psubs size' + Store.get('subSize', 1);
      begin(startAt || 0);
      clearInterval(saveTimer);
      saveTimer = setInterval(keepPlace, 15000);
    },
    key: function (k) {
      if (!item) return false;
      lastKeyAt = Date.now();
      if (sleepAt && sleepAt - Date.now() < 60000) { sleepAt = Date.now() + 30 * 60000; LG.fadeBack(); flash('Sleep timer: 30 more minutes', 2500); }
      if (open === 'channels' || open === 'options') return panelKey(k);
      if (open === 'capsule') {
        if (k === Keys.OK) { closePanels(); keepPlace(); playNext(false); return true; }
        if (k === Keys.BACK || k === Keys.ESC || k === Keys.BACKSPACE) { closePanels(); return true; }
      }
      if (open === 'still') {
        if (k === Keys.OK) { var n = $('pstill')._next; closePanels(); autoPlayed = 0; item = n; begin(0); return true; }
        if (k === Keys.BACK || k === Keys.ESC || k === Keys.BACKSPACE) { close(); return true; }
        return true;
      }
      var isLive = item.kind === 'live';
      if (k === Keys.RED) { corner(); return true; }
      if (k === Keys.OK && skip) { var to = skip.to; skip = null; $('pskip').classList.add('hidden'); try { video.currentTime = to; } catch (e) { } return true; }
      if (k === Keys.OK && plan.done) { begin(plan.from); return true; }
      if (k === Keys.BACK || k === Keys.ESC || k === Keys.BACKSPACE || k === Keys.STOP) { close(); return true; }
      if (isLive) {
        if (k === Keys.UP || k === Keys.CH_DOWN) { zap(-1); return true; }
        if (k === Keys.DOWN || k === Keys.CH_UP) { zap(1); return true; }       // CH+ is the next channel up
        if (k === Keys.LEFT) { if (livePrev) { var p = livePrev; livePrev = item.list[item.index]; item.index = Math.max(0, item.list.indexOf(p)); tune(p); } return true; }
        if (k === Keys.RIGHT) { showOptions(); return true; }
        if (k === Keys.OK) { showChannels(); return true; }
        if (k === Keys.YELLOW) { flash(Store.toggleFav('live:' + item.id) ? 'Added to Favourites' : 'Removed from Favourites', 1800); return true; }
        var digit = k >= 48 && k <= 57 ? k - 48 : k >= 96 && k <= 105 ? k - 96 : -1;
        if (digit >= 0) { typeNumber(digit); return true; }
        showOsd();
        return true;
      }
      if (k === Keys.LEFT || k === Keys.RW) { seek(-1); return true; }
      if (k === Keys.RIGHT || k === Keys.FF) { seek(1); return true; }
      if (k === Keys.DOWN) { showOptions(); return true; }
      if (k === Keys.OK || k === Keys.PLAYPAUSE || k === Keys.PLAY || k === Keys.PAUSE) {
        if (k === Keys.PLAY || (k !== Keys.PAUSE && video.paused)) video.play().catch(function () { });
        else video.pause();
        return true;
      }
      showOsd();
      return true;
    }
  };
  return me;
})();
