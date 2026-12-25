/*
 * The TV Guide: channels down the left, time across the top, a line at the present moment. The programme selected is
 * told in full at the top.
 *
 * Remote: Left and Right go programme by programme, Up and Down channel by channel at the same time of day, CH + and -
 * a page at a time. OK on what is on now plays the channel; on a programme to come it sets (or takes away) a reminder;
 * on one that is over it plays the provider's catch-up, where the channel keeps its programmes. Yellow stars the
 * channel, blue goes to the categories, Back goes to now and then leaves.
 *
 * Only the seven rows on screen are ever drawn or asked for (a provider can list 10,000 channels): three requests at
 * once at most, a schedule kept half an hour. Nothing here ever opens a stream to see whether it works, and the
 * catch-up address (which holds the account) is made only at the moment the player asks for it.
 */
var Guide = (function () {
  var h = UI.h, toast = UI.toast;
  var MINUTE = 60000, SLOT = 30 * MINUTE, HOUR = 60 * MINUTE, DAY = 24 * HOUR;
  var SPAN = 2 * HOUR, WIDE = 1380;            // the time shown at once, and its width on screen
  var ROW = 84, ROWS = 7;
  var CRUMB = 2 * MINUTE;                      // a gap shorter than this is not a cell of its own
  var BEHIND = 3 * HOUR, AHEAD = 48 * HOUR;    // how far back (a channel without catch-up) and on the guide goes
  var FRESH = 30 * MINUTE, MOST_CHANNELS = 300, MOST_SHOWS = 20000, AT_ONCE = 3, PATIENCE = 10000;

  // The selection: its category, channel and row, the moment it stands on (kept going Up and Down), whether it follows
  // the present moment, the first row drawn, and the time at the left edge.
  var st = { cat: null, sid: null, sel: 0, anchor: 0, now: true, top: 0, view: 0 };
  var ui = null;                               // {grid, axis, rows, line, panel parts, chip, list}

  // ---- times and cells -----------------------------------------------------------------------------------

  function slotOf(t) {                         // rounded down to the half hour, as the TV's clock shows it
    var off = new Date(t).getTimezoneOffset() * MINUTE;
    return Math.floor((t - off) / SLOT) * SLOT + off;
  }

  var clockFmt = new Intl.DateTimeFormat([], { hour: 'numeric', minute: '2-digit' }), dayFmt = new Intl.DateTimeFormat([], { weekday: 'short', day: 'numeric', month: 'short' });
  function clock(t) { return clockFmt.format(t); }
  function span(a, b) { return clock(a) + ' – ' + clock(b); }

  function day(t) {
    var a = new Date(t), b = new Date(); a.setHours(0, 0, 0, 0); b.setHours(0, 0, 0, 0);
    var n = Math.round((a - b) / DAY);
    return n === 0 ? 'Today' : n === 1 ? 'Tomorrow' : n === -1 ? 'Yesterday' : dayFmt.format(t);
  }

  /**
   * Programmes (sorted) as cells between two half hours: each cut to the window and to the one before it, every gap
   * filled with empty cells that end on the half hour, so Left and Right always have somewhere to go.
   */
  function cells(shows, from, to) {
    var out = [], cursor = from;
    function fill(b) {
      while (b - cursor >= CRUMB) {
        var end = Math.min(b, from + (Math.floor((cursor - from) / SLOT) + 1) * SLOT);
        if (b - end < CRUMB) end = b;
        out.push({ start: cursor, stop: end, show: null });
        cursor = end;
      }
    }
    for (var i = 0; i < shows.length; i++) {
      var s = shows[i];
      if (s.stop <= cursor) continue;
      if (s.start >= to) break;
      var begin = Math.max(s.start, cursor), end = Math.min(s.stop, to);
      if (begin - cursor < CRUMB) begin = cursor;
      if (end - begin < CRUMB) continue;
      fill(begin);
      out.push({ start: begin, stop: end, show: s });
      cursor = end;
    }
    fill(to);
    return out;
  }

  /** Which cell holds the moment `t`: the first before the row starts, the last after it ends. */
  function at(list, t) {
    for (var i = 0; i < list.length; i++) if (t < list[i].stop) return i;
    return list.length - 1;
  }

  /** Where the window goes to show a cell: it stays put while the cell shows whole. */
  function viewFor(start, stop, view) {
    if (start < view) return slotOf(start);
    if (stop > view + SPAN) return Math.min(slotOf(start), slotOf(stop + SLOT - 1) - SPAN);
    return view;
  }

  function archiveDays(c) { return Number(c.tv_archive) === 1 ? Number(c.tv_archive_duration) || 0 : 0; }

  // ---- the schedules ---------------------------------------------------------------------------------------

  var kept = new Map(), keptShows = 0, keptFor = '';      // stream id → {shows, until, how: 'ok' | 'none' | 'failed'}, the least used first
  var asking = {}, line = [], wantTimer = 0, zone = null, zoneAsk = null;

  function account() { return Store.account() || {}; }
  function who() { var a = account(), s = a.server + '\n' + a.user, x = 0; for (var i = 0; i < s.length; i++) x = (x * 31 + s.charCodeAt(i)) >>> 0; return x.toString(36); }

  /** One question to the provider. Xtream has none for the full table; this adds it. Returns {answer, abort}. */
  function ask(params) {
    var a = account(), x = new XMLHttpRequest();
    var answer = new Promise(function (resolve, reject) {
      x.open('GET', Xtream.clean(a.server) + '/player_api.php?username=' + encodeURIComponent(a.user) + '&password=' + encodeURIComponent(a.pass) + params, true);
      x.timeout = PATIENCE;
      x.onload = function () { try { if (x.status !== 200) throw 0; resolve(JSON.parse(x.responseText)); } catch (e) { reject('bad'); } };
      x.onerror = function () { reject('gone'); };
      x.ontimeout = function () { reject('late'); };
      x.onabort = function () { reject('left'); };
      x.send();
    });
    return { answer: answer, abort: function () { x.abort(); } };
  }

  function read(c, r) {
    var l = r && r.epg_listings, lo = Date.now() - Math.max(BEHIND, archiveDays(c) * DAY), hi = Date.now() + AHEAD;
    if (l && !Array.isArray(l)) l = Object.keys(l).map(function (k) { return l[k]; });
    return (l || []).map(function (e) {
      return { start: Number(e.start_timestamp) * 1000, stop: Number(e.stop_timestamp) * 1000, e: e };
    }).filter(function (s) { return s.stop > s.start && s.stop > lo && s.start < hi; }).sort(function (a, b) { return a.start - b.start; }).slice(0, 1500).map(function (s) {
      return { start: s.start, stop: s.stop, title: Xtream.unb64(s.e.title).trim() || 'Untitled', about: Xtream.unb64(s.e.description).trim().slice(0, 500), at: String(s.e.start || '') };
    });
  }

  function keep(sid, shows, how) {
    var old = kept.get(sid);
    if (old) { kept.delete(sid); keptShows -= old.shows.length; }
    // An empty or failed answer never hides programmes already known; it is only asked for again sooner.
    if (!shows.length && old && old.shows.length) { shows = old.shows; how = 'ok'; kept.set(sid, { shows: shows, how: how, until: Date.now() + 2 * MINUTE }); }
    else kept.set(sid, { shows: shows, how: how, until: Date.now() + (how === 'ok' ? FRESH : how === 'none' ? 10 * MINUTE : MINUTE) });
    keptShows += shows.length;
    kept.forEach(function (v, k) { if (k !== sid && (kept.size > MOST_CHANNELS || keptShows > MOST_SHOWS)) { kept.delete(k); keptShows -= v.shows.length; } });
  }

  function shown() { return ui ? ui.list.slice(st.top, st.top + ROWS) : []; }

  /** Asks for the rows on screen that have nothing fresh, the selected one first; requests for rows gone by are dropped. */
  function want() {
    if (!ui || !ui.grid.isConnected || Player.open()) return;
    UI.tidy();                                             // logos of rows gone by give up their turn
    var rows = shown(), here = {}, now = Date.now();
    rows.forEach(function (c) { here[c.stream_id] = true; });
    Object.keys(asking).forEach(function (sid) { if (!here[sid]) asking[sid].abort(); });
    line = rows.filter(function (c) { var k = kept.get(c.stream_id); return !asking[c.stream_id] && (!k || k.until < now); });
    line.sort(function (a, b) { return Math.abs(ui.list.indexOf(a, st.top) - st.sel) - Math.abs(ui.list.indexOf(b, st.top) - st.sel); });
    pump();
  }

  /** Once the selector rests, not for every row it passes. */
  function wantSoon() { clearTimeout(wantTimer); wantTimer = setTimeout(want, 250); }

  function pump() {
    while (line.length && Object.keys(asking).length < AT_ONCE) schedule(line.shift());
  }

  /** The full table; where that is empty or refused, the short form (the next programmes only). */
  function schedule(c) {
    var sid = c.stream_id, mine = who(), job = asking[sid] = ask('&action=get_simple_data_table&stream_id=' + encodeURIComponent(sid));
    job.answer.then(function (r) { return read(c, r); }).catch(function (e) { if (e === 'bad') return []; throw e; }).then(function (shows) {
      if (shows.length) return shows;
      var short = ask('&action=get_short_epg&limit=12&stream_id=' + encodeURIComponent(sid));
      job.abort = short.abort;
      return short.answer.then(function (r) { return read(c, r); });
    }).then(function (shows) { return [shows, shows.length ? 'ok' : 'none']; }, function (e) { return e === 'left' ? null : [[], 'failed']; }).then(function (got) {
      delete asking[sid];
      if (got && mine === who()) { keep(sid, got[0], got[1]); if (ui && ui.grid.isConnected) paint(); }
      pump();
    });
  }

  // ---- catch-up ----------------------------------------------------------------------------------------------

  /** The provider's clock: catch-up is asked for in its time zone, not the TV's. Asked for once. */
  function serverZone() {
    if (zone) return Promise.resolve(zone);
    if (zoneAsk) return zoneAsk;
    return (zoneAsk = ask('').answer.then(function (r) {
      var s = (r && r.server_info) || {}, z = { name: '', off: null }, said = Date.parse(String(s.time_now || '').replace(' ', 'T') + 'Z'), then = Number(s.timestamp_now) * 1000 || Date.now();
      if (said) z.off = Math.round((said - then) / (15 * MINUTE)) * 15 * MINUTE;
      // The name knows about summer time, so it is used first, unless the clock beside it says otherwise.
      try { if (s.timezone && (z.off === null || Math.abs(Date.parse(inZone(then, s.timezone) + 'Z') - then - z.off) < 10 * MINUTE)) z.name = s.timezone; } catch (e) { }
      zoneAsk = null;
      return (zone = z);
    }).catch(function () { zoneAsk = null; return { name: '', off: null }; }));
  }

  function inZone(t, name) {                    // "2026-12-25T18:30"
    var p = {};
    new Intl.DateTimeFormat('en-GB', { timeZone: name, hourCycle: 'h23', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit' }).formatToParts(t).forEach(function (x) { p[x.type] = x.value; });
    return p.year + '-' + p.month + '-' + p.day + 'T' + p.hour + ':' + p.minute;
  }

  function serverTime(show, z) {
    var s = z.name ? inZone(show.start, z.name)
      : z.off !== null ? new Date(show.start + z.off).toISOString()
      : /^\d{4}-\d\d-\d\d \d\d:\d\d/.test(show.at) ? show.at                // the listing's own words are in the provider's time too
      : new Date(show.start - new Date(show.start).getTimezoneOffset() * MINUTE).toISOString();
    return s.slice(0, 10) + ':' + s.slice(11, 13) + '-' + s.slice(14, 16);
  }

  function canCatch(c, show) { return show.stop <= Date.now() && show.start > Date.now() - archiveDays(c) * DAY; }

  /**
   * What the player needs for a programme that is over: a player item of kind 'catchup'. It ends with the programme
   * and has no place to keep. url() makes the address when it is played; never log it, show it or store it.
   */
  function catchupItem(c, show) {
    return serverZone().then(function (z) {
      var from = serverTime(show, z), minutes = Math.ceil((show.stop - show.start) / MINUTE) + 1;     // a minute over, so the end isn't lost
      return {
        kind: 'catchup', id: c.stream_id, ext: 'ts', name: show.title, sub: c.name + '  ·  ' + day(show.start) + ' ' + clock(show.start), poster: c.stream_icon || '',
        key: 'catchup:' + c.stream_id + '@' + show.start, minutes: minutes,
        url: function (alt) {                                   // `alt`: the provider's other door, see Xtream.otherBase
          var a = account();
          return Xtream.clean(alt && a.alt ? a.alt : a.server) + '/timeshift/' + encodeURIComponent(a.user) + '/' + encodeURIComponent(a.pass) + '/' + minutes + '/' + from + '/' + c.stream_id + '.ts';
        }
      };
    });
  }

  var catching = 0;

  function playCatchup(c, show) {
    if (!Player.catchup) { toast('Catch-up can\'t be played yet'); return; }       // a player that doesn't know the kind would open the wrong thing
    var mine = ++catching;
    catchupItem(c, show).then(function (it) { if (mine === catching && ui && ui.grid.isConnected && !Player.open()) Stage.play(it, 0); });
  }

  // ---- the screen -----------------------------------------------------------------------------------------------

  function favourites(live) {
    var by = {}, keys = Store.favs().filter(function (k) { return k.indexOf('live:') === 0; });
    keys.forEach(function (k) { by[k.slice(5)] = null; });
    live.forEach(function (c) { if (by[c.stream_id] === null) by[c.stream_id] = c; });
    return keys.map(function (k) { return by[k.slice(5)]; }).filter(Boolean);
  }

  function draw() {
    var again = !!(ui && ui.grid.isConnected);              // the same screen drawn again (the player closed): the place is kept
    if (keptFor !== who()) { kept.clear(); keptShows = 0; zone = null; keptFor = who(); }
    var data = Stage.data(), f = Stage.frame('guide'), favs = favourites(data.live), groups = Library.categories('live');      // without the categories the viewer hid
    var cats = [{ category_id: '__fav', category_name: 'Favourites' }, { category_id: '', category_name: 'All channels' }].concat(groups);
    if (st.cat === null || !cats.some(function (c) { return String(c.category_id) === st.cat; })) st.cat = favs.length ? '__fav' : Library.firstLive() === '__fav' ? '' : Library.firstLive();
    var list = st.cat === '__fav' ? favs : Library.channels().filter(function (c) { return st.cat === '' || String(c.category_id) === st.cat; });

    var g = h('div', 'guide');
    ui = { list: list, rows: {}, panel: h('div', 'g-panel'), axis: h('div', 'g-axis'), grid: h('div', 'g-grid'), line: h('div', 'g-line'), chip: null };
    ui.logo = h('div', 'g-logo'); ui.words = h('div', 'g-words'); ui.help = h('div', 'g-help');
    ui.kicker = h('div', 'g-kicker'); ui.title = h('div', 'g-title'); ui.about = h('div', 'g-about');
    [ui.kicker, ui.title, ui.about].forEach(function (e) { ui.words.appendChild(e); });
    ui.panel.appendChild(ui.words); ui.panel.appendChild(ui.help);
    g.appendChild(ui.panel);
    var chips = h('div', 'chips');
    cats.forEach(function (c) {
      var id = String(c.category_id), mine = id === st.cat;
      var b = Nav.make(h('div', 'chip' + (mine ? ' current' : ''), c.category_name), function () { st.cat = id; st.sid = null; draw(); });
      b.dataset.id = 'guidecat:' + id;
      if (mine) ui.chip = b;
      chips.appendChild(b);
    });
    g.appendChild(chips);
    g.appendChild(ui.axis);
    ui.grid.dataset.id = 'guide';
    g.appendChild(ui.grid);
    f.body.classList.add('guide-body');
    f.body.appendChild(g);
    Nav.screen(document.getElementById('app'), ui.chip);      // the category into view, then the guide itself

    if (!list.length) {
      ui.axis.remove();
      ui.grid.appendChild(h('div', 'empty', st.cat === '__fav' ? 'No favourite channels yet. Press the yellow button on a channel, here or in Live TV, to add it.' : 'No channels here.'));
      ui.kicker.textContent = ''; ui.title.textContent = 'TV Guide';
      return;
    }
    st.sel = 0;
    for (var i = 0; i < list.length; i++) if (String(list[i].stream_id) === st.sid) { st.sel = i; break; }
    if (!again) st.now = true;
    if (st.now) toNow();
    ui.grid.appendChild(ui.line);
    ui.grid.addEventListener('click', function (e) { pointAt(e.target); });
    Nav.make(ui.grid, press, paint);
    var mx = 0, my = 0;
    ui.grid.addEventListener('mousemove', function (e) {       // the Magic Remote's pointer; not the grid moving under a still one
      if (e.clientX === mx && e.clientY === my) return;
      mx = e.clientX; my = e.clientY;
      pointAt(e.target);
    });
    ui.grid.addEventListener('wheel', function (e) { if (e.deltaY) upDown(e.deltaY > 0 ? 1 : -1); });
    if (list.some(function (c) { return archiveDays(c) > 0; })) serverZone();
    Nav.focus(ui.grid);
  }

  function toNow() { st.now = true; st.anchor = Date.now(); st.view = slotOf(st.anchor); }

  /** A row's cells in the window. A channel with nothing listed (or nothing yet) is one wide cell. */
  function rowCells(c, from, to) {
    var k = kept.get(c.stream_id);
    if (!k || !k.shows.length) return [{ start: from, stop: to, show: null, wide: k ? k.how : 'loading' }];
    return cells(k.shows, from, to);
  }

  function selected() {
    var c = ui.list[st.sel], l = rowCells(c, st.view, st.view + SPAN);
    return { c: c, cell: l[at(l, st.anchor)] };
  }

  function px(t) { return Math.round((t - st.view) / SPAN * WIDE); }

  function paint() {
    if (!ui || !ui.list.length) return;
    var list = ui.list, now = Date.now(), end = st.view + SPAN;
    st.sel = Math.max(0, Math.min(list.length - 1, st.sel));
    st.sid = String(list[st.sel].stream_id);
    // The selected row stays one away from the top and the bottom, so what comes next always shows.
    st.top = Math.max(0, Math.min(list.length - ROWS, Math.max(st.sel - ROWS + 2, Math.min(st.sel - 1, st.top))));

    ui.axis.textContent = '';
    ui.axis.appendChild(h('div', 'g-day', day(st.view)));
    for (var t = st.view; t < end; t += SLOT) {
      var m = h('div', 'g-time', clock(t));
      m.style.left = (380 + px(t)) + 'px';
      ui.axis.appendChild(m);
    }

    Object.keys(ui.rows).forEach(function (i) { if (i < st.top || i >= st.top + ROWS) { ui.rows[i].el.remove(); delete ui.rows[i]; } });
    var bells = Reminders.keys();
    for (var i = st.top; i < Math.min(list.length, st.top + ROWS); i++) {
      var r = ui.rows[i] || (ui.rows[i] = newRow(list[i], i));
      r.el.style.top = ((i - st.top) * ROW) + 'px';
      r.el.classList.toggle('sel', i === st.sel);
      r.star.classList.toggle('hidden', !Store.isFav('live:' + list[i].stream_id));
      strip(r.strip, list[i], i === st.sel, now, bells);
    }
    var x = px(now);
    ui.line.classList.toggle('hidden', x < 0 || x > WIDE);
    ui.line.style.left = (380 + x) + 'px';
    if (x >= 0 && x <= WIDE) { var dot = h('div', 'g-dot'); dot.style.left = (380 + x) + 'px'; ui.axis.appendChild(dot); }
    tell(now);
    wantSoon();
  }

  function newRow(c, i) {
    var el = h('div', 'g-row'), chan = h('div', 'g-chan'), row = { el: el, strip: h('div', 'g-strip'), star: h('div', 'g-star', '★') };
    chan.appendChild(UI.art(c.stream_icon, 'g-logo', UI.initials(c.name)));
    chan.appendChild(h('div', 'g-name', c.name));
    chan.appendChild(row.star);
    el.appendChild(chan); el.appendChild(row.strip);
    el._i = i;
    ui.grid.appendChild(el);
    return row;
  }

  var WORDS = { loading: 'Getting the guide…', none: 'No guide for this channel', failed: 'The guide didn\'t load' };

  function strip(box, c, sel, now, bells) {
    var l = rowCells(c, st.view, st.view + SPAN), mine = sel ? at(l, st.anchor) : -1;
    box.textContent = '';
    l.forEach(function (cell, i) {
      var s = cell.show, left = px(cell.start), wide = px(cell.stop) - left - 6;
      var a = s ? s.start : cell.start, b = s ? s.stop : cell.stop;
      var e = h('div', 'g-cell' + (s ? '' : ' none') + (a <= now && now < b && !cell.wide ? ' now' : '') + (b <= now ? ' past' : '') + (i === mine ? ' sel' : ''));
      e.style.left = left + 'px'; e.style.width = wide + 'px';
      e._at = Math.max(cell.start, cell.wide ? st.anchor : 0);
      if (cell.wide) e.appendChild(h('div', 'g-show', WORDS[cell.wide]));
      else if (s && wide >= 80) {
        e.appendChild(h('div', 'g-show', (s.start < st.view ? '‹ ' : '') + s.title));
        e.appendChild(h('div', 'g-when', wide >= 250 ? span(s.start, s.stop) : clock(s.start)));
      }
      if (s && bells[c.stream_id + '@' + s.start]) e.appendChild(h('div', 'g-bell'));
      box.appendChild(e);
    });
  }

  function minutes(ms) { var m = Math.ceil(ms / MINUTE); return m < 60 ? m + ' min' : Math.floor(m / 60) + ' h' + (m % 60 ? ' ' + (m % 60) + ' min' : ''); }

  /** The selected programme, in full, and what the keys do for it. */
  function tell(now) {
    var x = selected(), c = x.c, s = x.cell.show, w = x.cell.wide, a = s ? s.start : x.cell.start, b = s ? s.stop : x.cell.stop, ok = '';
    var bits = [c.name];
    if (!w) {
      bits.push(day(a) + ' ' + span(a, b));
      if (s && a <= now && now < b) bits.push('On now, ' + minutes(b - now) + ' left');
      else if (s && a > now && a - now < DAY) bits.push('Starts in ' + minutes(a - now));
    }
    ui.kicker.textContent = bits.join('   ·   ');
    ui.title.textContent = w ? (w === 'loading' ? 'Getting the guide…' : c.name) : s ? s.title : 'Nothing listed for this time';
    ui.about.textContent = w === 'none' ? 'Your provider sends no guide for this channel. It can still be watched.' : w === 'failed' ? 'The guide for this channel didn\'t load. It is asked for again in a minute.' : s ? s.about : '';
    if (w || (a <= now && now < b)) ok = 'Watch';
    else if (s && a > now) ok = Reminders.has(c.stream_id, s.start) ? 'Remove the reminder' : 'Remind me';
    else if (s) ok = canCatch(c, s) ? 'Watch from catch-up' : 'No catch-up for this';
    ui.help.textContent = '';
    [['ok', 'OK', ok], ['yellow', '', Store.isFav('live:' + c.stream_id) ? 'Remove from Favourites' : 'Add to Favourites'], ['blue', '', 'Categories'], ['back', 'Back', st.now ? 'Leave' : 'Go to now']].forEach(function (r) {
      if (!r[2]) return;
      var p = h('div', 'g-key ' + r[0]);
      p.appendChild(h('span', 'g-cap', r[1])); p.appendChild(h('span', '', r[2]));
      ui.help.appendChild(p);
    });
  }

  // ---- moving ----------------------------------------------------------------------------------------------------

  function across(by) {
    var c = ui.list[st.sel], k = kept.get(c.stream_id), now = Date.now();
    if (!k || !k.shows.length) return;
    var lo = slotOf(now - Math.max(BEHIND, archiveDays(c) * DAY)), hi = Math.min(slotOf(now + AHEAD), Math.max(now + SPAN, k.shows[k.shows.length - 1].stop));
    var l = cells(k.shows, Math.min(lo, st.view), Math.max(slotOf(hi + SLOT - 1), st.view + SPAN)), to = l[at(l, st.anchor) + by];
    if (!to || (by < 0 && to.stop <= lo) || (by > 0 && to.start >= hi)) return;              // the edges hold: nothing leaves the guide
    if (to.start <= now && now < to.stop) toNow();
    else { st.now = false; st.anchor = to.start; st.view = viewFor(to.start, to.stop, st.view); }
    paint();
  }

  function upDown(by) {
    var to = Math.max(0, Math.min(ui.list.length - 1, st.sel + by));
    if (to === st.sel) return;
    st.sel = to;
    paint();
  }

  /** The cell under the pointer is the one selected. */
  function pointAt(el) {
    var cell = el.closest ? el.closest('.g-cell') : null, row = el.closest ? el.closest('.g-row') : null;
    if (!row || !ui.grid.contains(row)) return;
    if (row._i === st.sel && (!cell || cell.classList.contains('sel'))) return;
    st.sel = row._i;
    if (cell) {
      var now = Date.now(), over = parseFloat(cell.style.left), end = over + parseFloat(cell.style.width) + 6;
      if (over <= px(now) && px(now) < end) { st.now = st.view === slotOf(now); st.anchor = now; }
      else { st.now = false; st.anchor = cell._at; }
    }
    paint();
  }

  function press() {
    var x = selected(), c = x.c, s = x.cell.show, now = Date.now(), a = s ? s.start : x.cell.start, b = s ? s.stop : x.cell.stop;
    if (x.cell.wide || (a <= now && now < b)) { Stage.playLive(c, ui.list); return; }
    if (!s) { toast('Nothing listed then'); return; }
    if (a > now) {
      var on = Reminders.toggle(c, s);
      toast(on ? 'Reminder set: ' + s.title + ', ' + day(a) + ' ' + clock(a) : 'Reminder removed');
      paint();
      return;
    }
    if (canCatch(c, s)) playCatchup(c, s);
    else toast(archiveDays(c) ? 'Too long ago: this channel keeps ' + archiveDays(c) + (archiveDays(c) === 1 ? ' day' : ' days') : 'This channel has no catch-up');
  }

  function star() {
    var c = ui.list[st.sel], on = Store.toggleFav('live:' + c.stream_id);
    toast(on ? c.name + ' added to Favourites' : c.name + ' removed from Favourites');
    paint();                                                    // in Favourites it stays on the page until the next visit, to put back
  }

  function key(k) {
    if (!ui || !ui.grid.isConnected || !ui.list.length) return false;
    var cur = Nav.current(), on = cur === ui.grid;
    if (k === Keys.BLUE) { Nav.focus(on ? ui.chip : ui.grid); paint(); return true; }
    if (k === Keys.CH_UP || k === Keys.CH_DOWN) { if (!on) Nav.focus(ui.grid); upDown(k === Keys.CH_UP ? -ROWS : ROWS); return true; }
    if (!on) {
      if (k !== Keys.DOWN || !cur) return false;
      Nav.focus(cur.classList.contains('chip') ? ui.grid : ui.chip);
      return true;
    }
    if (k === Keys.LEFT || k === Keys.RIGHT) { across(k === Keys.LEFT ? -1 : 1); return true; }
    if (k === Keys.UP && st.sel === 0) { Nav.focus(ui.chip); return true; }
    if (k === Keys.UP || k === Keys.DOWN) { upDown(k === Keys.UP ? -1 : 1); return true; }
    if (k === Keys.YELLOW) { star(); return true; }
    if ((k === Keys.BACK || k === Keys.ESC) && !st.now) { toNow(); paint(); return true; }
    return false;
  }

  // The present moment moves on: the line, and the selection with it when it stands on now.
  setInterval(function () {
    if (!ui || !ui.grid.isConnected || !ui.list.length || Player.open()) return;
    if (st.now) toNow();
    paint();
  }, 30000);

  // ---- reminders ----------------------------------------------------------------------------------------------

  /**
   * A programme to come: at its start a small notice shows, whatever screen is in front, while the app is open. OK
   * tunes in, Back puts it away, any other key does what it always does. Opened up to half an hour late (and the
   * programme still on), it is told then. Kept on the TV, each with a mark of the account it belongs to.
   */
  var Reminders = (function () {
    var LATE = 30 * MINUTE, SHOWN = 20000, box = null, boxFor = null, shownAt = 0, away = 0;

    function all() { var now = Date.now(); return Store.get('reminders', []).filter(function (r) { return r.stop > now && r.start + LATE > now; }); }
    function mine() { var w = who(); return all().filter(function (r) { return r.who === w; }); }
    function has(id, start) { return mine().some(function (r) { return String(r.id) === String(id) && r.start === start; }); }
    function keys() { var k = {}; mine().forEach(function (r) { k[r.id + '@' + r.start] = true; }); return k; }
    function drop(r) { Store.set('reminders', all().filter(function (x) { return !(x.who === r.who && String(x.id) === String(r.id) && x.start === r.start); })); }

    /** Sets it, or takes it away when it is there already: true when it is set now. */
    function toggle(c, s) {
      var r = { who: who(), id: c.stream_id, title: s.title, start: s.start, stop: s.stop };
      if (has(r.id, r.start)) { drop(r); return false; }
      Store.set('reminders', all().concat([r]).sort(function (a, b) { return a.start - b.start; }).slice(0, 100));
      return true;
    }

    /** The player's channel list or options are open, or a menu, or the welcome is up: OK there is for that. */
    function choosing() { return Menu.isOpen() || !!document.querySelector('.ppanel:not(.hidden), .pcapsule:not(.hidden), .pstill:not(.hidden), .welcome'); }

    function watching(id) {
      return Player.open() && document.getElementById('osdKind').textContent === 'LIVE' && String(Store.recentLive()[0]) === String(id);
    }

    function look() {
      if (box || !Stage.data().live.length || choosing()) return;
      var now = Date.now(), r = mine().filter(function (x) { return x.start <= now; })[0];
      if (!r) return;
      drop(r);                                                  // told once
      var c = Stage.byId(Stage.data().live, 'stream_id', r.id);
      if (!c || watching(r.id)) return;
      show(r, c);
    }

    function show(r, c) {
      boxFor = c;
      box = h('div', 'reminder');
      box.appendChild(h('div', 'cap-kicker', 'REMINDER'));
      box.appendChild(h('div', 'reminder-title', r.title));
      box.appendChild(h('div', 'reminder-on', 'is on now  ·  ' + c.name));
      box.appendChild(h('div', 'cap-help', 'OK to watch  ·  Back to close'));
      box.addEventListener('click', function (e) { e.stopPropagation(); watch(); });
      document.body.appendChild(box);
      shownAt = Date.now();
      away = setTimeout(hide, SHOWN);
    }

    function hide() { clearTimeout(away); if (box) box.remove(); box = null; }

    function watch() {
      var c = boxFor;
      hide();
      function go() { if (!Player.open()) Stage.playLive(c, Library.channels().filter(function (x) { return String(x.category_id) === String(c.category_id); })); }
      if (!Player.open()) { go(); return; }
      for (var i = 0; i < 5 && Player.open(); i++) Player.key(Keys.BACK);        // what was playing is closed properly, its place kept
      setTimeout(go, 500);                                       // the account may allow one stream: the last one gets a moment to be let go
    }

    // Before every other key handler, and only while the notice shows.
    window.addEventListener('keydown', function (e) {
      if (!box || choosing()) return;
      var k = e.keyCode, back = k === Keys.BACK || k === Keys.ESC;
      if (k !== Keys.OK && !back) return;
      if (k === Keys.OK && (e.repeat || Date.now() - shownAt < 700)) return;                    // meant for what was there before the notice came up
      e.preventDefault(); e.stopImmediatePropagation();
      if (back) hide(); else watch();
    }, true);
    setInterval(look, 2000);

    return { toggle: toggle, has: has, keys: keys, all: mine, look: look };
  })();

  // ---- joining the app -----------------------------------------------------------------------------------------

  Stage.addTab('guide', 'TV Guide', draw, 'live');
  Stage.onKeys('guide', key);

  return { catchupItem: catchupItem, reminders: Reminders,
    /** For tests: a programme's start in the provider's time; where the selection stands, and what is kept. */
    serverTime: serverTime,
    look: function () { var x = ui && ui.list.length ? selected() : {}; return { st: st, channel: x.c, cell: x.cell, list: ui ? ui.list : [], kept: kept, shows: keptShows }; } };
})();
