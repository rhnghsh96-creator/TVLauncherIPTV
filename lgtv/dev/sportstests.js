/*
 * Tests of Sports against the stand-in, with fixed scoreboards and channel names (dev/sports-fixtures/): Saturday 26
 * December 2026, 15:40 in London, whatever today is. Matching first (cases from the Fire TV app's SportsUiTest,
 * SportsDatesTest, SportsPageTest and FixR3SportsTest), then the screens, driven with keys as a remote does it.
 *
 *   python3 -I dev/standin.py 8102, sign in (test / test), load this file, then: await SportsTests.run()
 *
 * `liveFeed` alone asks ESPN itself. ESPN refuses headless Chrome (403 by its name), so run that one in a normal browser.
 */
window.SportsTests = (function () {
  var NOW = Date.parse('2026-12-26T15:40:00Z'), H = 3600000, X = Sports.test, F = null, C = null, asked = [], epgAsks = [], offline = false, skew = 0;
  function S(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }
  function K(k) { (document.activeElement && document.activeElement.tagName === 'INPUT' ? document.activeElement : document).dispatchEvent(new KeyboardEvent('keydown', { keyCode: k, which: k, bubbles: true, cancelable: true })); }
  function $(q) { return document.querySelector(q); }
  function all(q) { return Array.prototype.slice.call(document.querySelectorAll(q)); }
  function cur() { return Nav.current(); }
  async function until(ms, f) { var t = Date.now(); while (Date.now() - t < ms) { if (f()) return true; await S(40); } return false; }
  function tab(n) { all('.tab').filter(function (t) { return t.textContent === n; })[0].click(); }
  function chip(n) { all('.chip').filter(function (t) { return t.textContent.indexOf(n) === 0; })[0].click(); }
  function row(words) { return all('.sp-row').filter(function (r) { return r.textContent.indexOf(words) >= 0; })[0]; }
  function inView(e) { var r = e.getBoundingClientRect(); return r.left >= -2 && r.right <= innerWidth + 2 && r.top >= -2 && r.bottom <= innerHeight + 2; }
  function eq(pairs) { var bad = pairs.filter(function (p) { return JSON.stringify(p[0]) !== JSON.stringify(p[1]); }); return bad.length ? bad.map(function (p) { return 'got ' + JSON.stringify(p[0]) + ', wanted ' + JSON.stringify(p[1]); }).join('; ') : true; }

  function list(names) { return names.map(function (n, i) { return Array.isArray(n) ? { stream_id: 3000 + i, num: i + 1, name: n[1], category_id: n[0], stream_icon: '' } : { stream_id: 3000 + i, num: i + 1, name: n, category_id: '1', stream_icon: '' }; }); }
  function cats() { return C.cats.map(function (c) { return { category_id: c[0], category_name: c[1] }; }); }
  function team(name, full, place) { return { nick: name, name: name, full: full || name, place: place || '', also: '', abbr: name.slice(0, 3).toUpperCase(), score: '0' }; }
  /** A game made by hand. */
  function made(path, away, home, on, start, state) { return { id: path + ':1', path: path, league: '', away: away, home: home, on: on || [], start: start || NOW, state: state || 'in', playing: (state || 'in') === 'in', done: state === 'post', detail: '', offWords: '', race: false }; }
  function names(names_, g, cs) { return X.match(X.channels(list(names_), cs), g).list.map(function (x) { return x.e.name; }); }
  function fromFeed(title) { var f = X.all().filter(function (g) { return (g.home.full + ' ' + g.home.name + ' ' + g.away.name + ' ' + g.path).indexOf(title) >= 0; })[0]; if (!f) throw new Error('no game ' + title); return f; }
  function best(title) { var g = fromFeed(title); return g.place.list[0] ? [g.place.list[0].e.name, g.place.list[0].kind] : null; }

  var eagles = team('Eagles', 'Philadelphia Eagles', 'Philadelphia'), cowboys = team('Cowboys', 'Dallas Cowboys', 'Dallas');

  async function feedOn() {
    asked = []; offline = false; skew = 0;
    ['leagues', 'teams', 'tracked', 'hide'].forEach(function (k) { localStorage.removeItem('stage.sport.' + k); });
    X.set({ now: function () { return NOW + skew; }, json: function (url) {
      asked.push(url);
      var key = url.indexOf(X.TABLES) === 0 ? 'TABLE ' + url.slice(X.TABLES.length).replace('/standings', '') : url.slice(X.BASE.length);
      if (offline) return Promise.reject(new Error('no answer'));
      if (F[key]) return Promise.resolve(JSON.parse(JSON.stringify(F[key])));
      var e = new Error('HTTP 404'); e.status = 404; return Promise.reject(e);
    } });
    var d = Stage.data();
    d.live = list(C.live); d.liveCats = cats();
  }

  async function sports() { while (Player.open()) { Player.key(Keys.BACK); await S(50); } while (!$('.tab')) { K(27); await S(80); } tab('Settings'); await S(40); tab('Sports'); return until(3000, function () { return all('.sp-row').length > 0; }); }

  var T = {
    // ---- match day, tables, kick-off, the ten-minute notice ----
    matchDay: async function () {
      await sports(); chip('Match day'); await S(200);
      var heads = all('.sp-head .row-title').map(function (e) { return e.textContent; }), times = heads.filter(function (t) { return /^\d/.test(t); }), first = heads[0], fin = heads.indexOf('Finished');
      var rows = all('.sp-row').length, live = X.all().filter(function (g) { return g.playing; }).length;
      return (first === 'On now' && times.length > 0 && (fin < 0 || fin === heads.length - 1) && rows > live && live > 0) || JSON.stringify(heads);
    },
    tables: async function () {
      var st = function (r, p, w, d, l, gd, pts) { return [['rank', r], ['gamesPlayed', p], ['wins', w], ['ties', d], ['losses', l], ['pointDifferential', gd], ['points', pts]].map(function (x) { return { name: x[0], displayValue: String(x[1]) }; }); };
      var had = F['TABLE soccer/eng.1'];
      F['TABLE soccer/eng.1'] = { children: [{ name: 'PL', standings: { entries: [{ team: { id: '364', shortDisplayName: 'Liverpool', displayName: 'Liverpool' }, stats: st(2, 16, 10, 3, 3, '+12', 33) }, { team: { id: '359', shortDisplayName: 'Arsenal', displayName: 'Arsenal' }, stats: st(1, 16, 11, 4, 1, '+14', 37), note: { color: '#81D6AC', description: 'Champions League' } }] } }] };
      F['soccer/eng.1/statistics'] = { stats: [{ name: 'goalsLeaders', leaders: [{ displayValue: 'Matches: 16, Goals: 15', athlete: { displayName: 'A Striker', team: { displayName: 'Leeds United' } } }] }] };
      await sports(); chip('Tables'); setTimeout(function () { F['TABLE soccer/eng.1'] = had; }, 3000); if (!await until(2800, function () { return all('.sp-trow').length === 3 && $('.sp-prow'); })) return 'no table';
      var r = all('.sp-trow')[1], order = r.textContent.indexOf('Arsenal') >= 0 && /37$/.test(r.textContent), top = $('.sp-prow').textContent;
      F['TABLE soccer/eng.1'] = had; r.click(); await S(60); var star = /★/.test(r.textContent) && Store.get('sport.teams', []).length === 1; r.click();
      return (order && star && top === '1A StrikerLeeds United15') || JSON.stringify([order, star, top, r.textContent]);
    },
    fromKickOff: async function () {
      await sports(); var g = X.all().filter(function (x) { return x.playing && x.place && x.place.list.length && NOW - x.start > 5 * 60000; })[0]; if (!g) return 'no live game';
      X.open(g); await S(200); var before = all('.sp-acts .btn').some(function (b) { return /kick-off/.test(b.textContent); });
      K(27); await S(100); var q = X.queue(g)[0].e.c; q.tv_archive = 1; q.tv_archive_duration = '3';
      X.open(g); await S(200); var b = all('.sp-acts .btn').filter(function (e) { return /kick-off/.test(e.textContent); })[0]; if (!b) return 'no button';
      var real = Guide.catchupItem, asked_ = null; Guide.catchupItem = function (c, show) { asked_ = [c === q, show.start === g.start - 120000, show.stop <= NOW + 1000 && show.stop > g.start]; return new Promise(function () { }); };
      b.click(); Guide.catchupItem = real; q.tv_archive = 0;
      return !before && JSON.stringify(asked_) === '[true,true,true]' || JSON.stringify([before, asked_]);
    },
    tenMinutesBefore: async function () {
      await sports(); localStorage.removeItem('stage.sport.soon'); var g = X.all().filter(function (x) { return x.state === 'pre' && !x.timeTbd && x.start > NOW + 30 * 60000; }).sort(function (a, b) { return a.start - b.start; })[0]; if (!g) return 'no coming game';
      Store.set('sport.tracked', [{ id: g.id, name: 'x', start: g.start, told: false }]); skew = g.start - NOW - 20 * 60000; $('#toast').textContent = ''; X.tick(); await S(250); var early = $('#toast').textContent;
      skew = g.start - NOW - 10 * 60000; X.tick(); await S(250); var said = $('#toast').textContent; $('#toast').textContent = ''; skew += 60000; X.tick(); await S(250);
      return (early === '' && / in 10 minutes/.test(said) && $('#toast').textContent === '') || JSON.stringify([early, said, $('#toast').textContent]);
    },
    // ---- names and matching ----
    bareNames: function () {
      var same = ['US: ESPN HD', 'ESPN FHD', '(US) ESPN', 'ESPN backup', 'USA | ESPN 1080p'].map(function (n) { return [X.bare(n), 'espn']; });
      ['ESPN2', 'ESPNU', 'ESPN News'].forEach(function (n) { same.push([X.bare(n) === 'espn', false]); });
      ['UK: SKY SPORTS MAIN EVENT FHD', '(UK) Sky Sports Main Event', 'UK| SKY SPORTS MAIN EVENT 4K', 'UK SKY SPORTS MAINEVENT ᴴᴰ', 'Sky Sports Main Event UK'].forEach(function (n) { same.push([X.bareUk(n), 'sky sports main event']); });
      return eq(same.concat([[X.bareUk('UK| Sky Sports PL ᴴᴰ'), 'sky sports premier league'], [X.bareUk('UK: TNT SPORTS 1 4K'), 'tnt sports 1'], [X.bare('Atlético TV'), X.bare('Atletico TV')], [X.fold('Atlético Madrid'), 'atletico madrid']]));
    },
    bothTeams: function () {
      var a = { nick: 'Atlético', name: 'Atlético Madrid', full: '', place: '', also: '' }, b = team('Barcelona'), ny = team('Islanders', 'New York Islanders', 'New York'), r = team('Rangers', 'New York Rangers', 'New York');
      return eq([[X.fits('LaLiga 02 | Atletico Madrid vs Barcelona', a, b), 2], [X.fits('LaLiga 02 | Atlético Madrid vs Barcelona', a, b), 2], [X.fits('LaLiga 02 | Sevilla vs Barcelona', a, b), 0],
        [X.fits('US (NFL 03) | Eagles x Cowboys 8:20 PM', eagles, cowboys), 2], [X.fits('NHL 05 | New York vs Rangers', ny, r), 1], [X.fits('NHL 05 | Boston vs Rangers', ny, r), 0],
        [X.fits('UK: PL | Man Utd v Spurs', team('Manchester United'), { nick: 'Tottenham Hotspur', name: 'Spurs', full: 'Tottenham Hotspur', place: '', also: '' }), 2]]);
    },
    gameChannel: function () {
      var g = made('football/nfl', eagles, cowboys, ['Fox']), l = ['US: FOX WNYW New York HD', 'US (NFL 03) | Eagles x Cowboys 8:20 PM', 'US (NFL 04) | Eagles vs Cowboys @ Oct 24 8:20 PM', 'US (NFL 05) | Eagles vs Giants 8:20 PM', 'US: FOX NEWS CHANNEL HD'];
      var got = names(l, g);
      return eq([[got[0], l[1]], [got[1], l[0]], [got.indexOf(l[2]) >= got.indexOf(l[0]), true], [got.indexOf(l[4]), -1]]);
    },
    datedChannels: function () {
      var g = made('football/nfl', eagles, cowboys, [], NOW), l = ['NFL | Eagles vs Cowboys (2026-12-25 10:40)', 'NFL | Eagles vs Cowboys (2026-12-26 10:40)', 'NFL | Eagles vs Cowboys (2026-10-02 10:40)'];
      var got = X.match(X.channels(list(l)), g).list.filter(function (x) { return x.kind === 'game'; }).map(function (x) { return x.e.name; });
      return eq([[got, [l[1], l[0]]], [X.eventNear(2, 35 * H), true], [X.eventNear(2, 37 * H), false], [X.eventNear(1, 2 * H), true], [X.eventNear(1, 4 * H), false], [X.otherDate('TSN+ 73 :Raptors Basketball Bucks vs Raptors @ Oct 24 6:30 PM'), true],
        [X.otherDate('PPV EVENT 09: UAE Warriors 65 (11.15 9:00 AM ET)'), true], [X.otherDate('NBA 04: Raptors vs Nuggets'), false], [X.otherDate('US (Peacock 072) | Celtics vs. 76ers'), false]]);
    },
    leagueChannels: function () {
      return eq([['(NBA 27) |  (2098-12-31 08:00:01)', -1], ['================  NBA League PASS  ================', -1], ['NBA Game 4 (Local only during live events)', 0], ['Carib NBA League Pass 3 (D)', 0], ['US: NBA TV', 1], ['TR: NBA TV HD', 2],
        ['Bein Sport NBA HD', 3], ['(NBA 23) | Bulls vs Suns (Suns In_Arena) (2026-10-07 20:00:15)', 4]].map(function (x) { return [X.leagueRank(x[0], 'NBA'), x[1]]; }));
    },
    adultAndHeadings: function () {
      var ix = X.channels(list(C.live), cats()), g = made(' soccer/eng.1'.trim(), team('Sunderland'), team('Everton'), ['Fox']), got = X.match(ix, g).list.map(function (x) { return x.e.name; });
      var f = X.match(ix, made('soccer/eng.1', team('Brighton'), team('Fulham'))).list.map(function (x) { return x.e.name; });
      return eq([[got.indexOf('Everton v Sunderland LIVE'), -1], [got.indexOf('FOX'), -1], [got.indexOf('US: FOX WNYW New York HD') >= 0, true], [got.indexOf('Everton v Sunderland (Replay)'), -1], [got.indexOf('WSL: Everton Women v Sunderland Women'), -1],
        [f.some(function (n) { return /====/.test(n); }), false], [['#####', '##### UK SPORTS #####', '★★★★★', '•', '▬▬▬ KIDS ▬▬▬', '---------'].every(X.heading), true], [['24/7 FRIENDS', 'قناة', 'E4', 'UK: SKY SPORTS F1'].some(X.heading), false], [ix.count, C.live.length - 8]]);
    },
    notTntSports: function () {
      var g = made('basketball/nba', team('Heat'), team('Celtics'), ['TNT']);
      return eq([[names(['UK: TNT SPORTS 1 FHD', 'TNT SPORTS 1', 'US: TNT HD'], g), ['US: TNT HD']]]);
    },
    copiesInOrder: function () {
      var g = made('basketball/nba', team('Heat'), team('Celtics'), ['ESPN']);
      return eq([[names(['MX: ESPN HD', 'ESPN', 'US: ESPN 4K', 'US: ESPN HD', 'US: ESPN NEWS'], g), ['US: ESPN HD', 'US: ESPN 4K', 'ESPN']]]);
    },
    feedMatches: async function () {
      await feedOn(); X.all(); await X.load(); X.all();
      return eq([[best('Tottenham Hotspur'), ['UK: EPL 05 | Spurs vs AFC Bournemouth (2026-12-26 10:00)', 'game']], [best('Everton'), ['US: USA NETWORK HD', 'network']], [best('Fulham'), ['UK: SKY SPORTS MAIN EVENT FHD', 'usual']],
        [best('Indianapolis Colts'), ['US (NFL 09) | Bengals at Colts (2026-12-26 16:30:00)', 'game']], [best('Qualifying'), ['F1 | Abu Dhabi Grand Prix - Qualifying (2026-12-26 10:00)', 'game']], [best('Race'), ['F1 | Abu Dhabi Grand Prix - Race (2026-12-27 09:00)', 'game']],
        [fromFeed('Fulham').place.app, 'Peacock']]);
    },
    otherSessions: function () {
      return eq([[X.namesOtherSession(' f1 qatar gp fp1 2026 11 27 08 30 ', 'practice'), false], [X.namesOtherSession(' f1 qatar gp race 2026 11 29 11 00 ', 'practice'), true], [X.namesOtherSession(' f1 qatar gp fp1 2026 11 27 08 30 ', 'race'), true],
        [X.sessionName('FP2'), 'Practice 2'], [X.sessionName('SS'), 'Sprint Qualifying'], [X.raceName('Qatar Airways Qatar Grand Prix', 'Qatar'), 'Qatar Grand Prix'], [X.raceName('Formula 1 Grand Prix de Monaco', 'Monaco'), 'Monaco Grand Prix'], [X.raceName('Heineken Las Vegas Grand Prix', 'USA'), 'Las Vegas Grand Prix']]);
    },
    tenThousand: function () {
      var l = []; for (var i = 0; i < 12000; i++) l.push('UK: ' + ['SKY', 'ITV', 'Movies', 'Kids'][i % 4] + ' Channel ' + i + ' HD');
      l.push('US (NFL 03) | Eagles x Cowboys 8:20 PM', 'US: FOX WNYW New York');
      var t = performance.now(), ix = X.channels(list(l)), built = performance.now() - t;
      t = performance.now();
      for (var k = 0; k < 200; k++) var r = X.match(ix, made('football/nfl', eagles, cowboys, ['Fox']));
      var each = (performance.now() - t) / 200;
      T.tenThousand.note = 'index ' + Math.round(built) + ' ms, ' + each.toFixed(3) + ' ms a game';
      return r.list.length === 2 && each < 1 && built < 3000 || T.tenThousand.note;
    },

    // ---- reading the feed, and words ----
    calledOff: function () {
      function g(name, state, completed) { return X.game('soccer/eng.1', { id: 1, date: '2026-12-26T15:00Z', status: { period: 1, type: { name: name, state: state, completed: completed, shortDetail: 'FT' } }, competitions: [{ competitors: [] }] }); }
      var ab = g('STATUS_ABANDONED', 'post', false), po = g('STATUS_POSTPONED', 'pre', false), su = g('STATUS_X', 'post', false), ok = g('STATUS_FULL_TIME', 'post', true);
      return eq([[[ab.state, ab.done, X.when(ab)[0]], ['post', true, 'Abandoned']], [[po.state, X.when(po)[0]], ['off', 'Postponed']], [su.offWords, 'Suspended'], [[ok.state, X.when(ok)[0]], ['post', 'Full time']]]);
    },
    periodsAndStats: function () {
      return eq([[X.periodNames('hockey/nhl', 5, true), ['1', '2', '3', 'OT', 'SO']], [X.periodNames('basketball/mens-college-basketball', 4, false), ['1', '2', 'OT', '2OT']], [X.periodNames('soccer/eng.fa', 5, true), ['1H', '2H', 'ET1', 'ET2', 'PEN']],
        [X.periodNames('soccer/esp.1', 3, false), ['1H', '2H', 'ET']], [X.periodNames('basketball/nba', 5, false), ['1', '2', '3', '4', 'OT']], [X.statNumber('29:44'), 1784], [isNaN(X.statNumber('37-76')), true], [X.statShare('1', '3'), 0.25], [X.statShare('0', '0'), 0.5],
        [X.pickStats({ foulsCommitted: ['Fouls', '13', '8'], possessionPct: ['Possession', '36.1', '63.9'], fg: ['FG', '37-76', '40-84'], totalShots: ['SHOTS', '14', '21'] }), [['Possession', '36.1%', '63.9%'], ['Shots', '14', '21'], ['Fouls', '13', '8']]],
        [X.leaderValue('Goals', 'Matches: 12, Goals: 5'), '5'], [X.leaderValue('Points', '27 PTS'), '27 PTS']]);
    },
    leagueOrder: function () {
      function g(path, id, state, h) { var x = made(path, team('A'), team('B'), [], NOW + h * H, state); x.id = id; x.league = path; return x; }
      var by = X.byLeague([g('nba', 'n1', 'pre', 5), g('pl', 'e1', 'post', -3), g('nfl', 'f1', 'pre', 1), g('liga', 's1', 'in', -1), g('nba', 'n2', 'in', -0.5), g('pl', 'e2', 'post', -1)]);
      return eq([[by.map(function (l) { return l.path; }), ['liga', 'nba', 'nfl', 'pl']], [by[1].games.map(function (x) { return x.id; }), ['n2', 'n1']], [by[3].games.map(function (x) { return x.id; }), ['e2', 'e1']]]);
    },
    defaultsByCountry: async function () {
      await feedOn(); var was = localStorage.getItem('stage.country'), out = [];
      Profile.setCountry('GB'); out.push([X.leagues(), ['soccer/eng.1', 'soccer/uefa.champions', 'soccer/eng.fa', 'racing/f1', 'football/nfl', 'basketball/nba']]);
      Profile.setCountry('US'); out.push([X.leagues().indexOf('football/nfl') >= 0 && X.leagues().indexOf('baseball/mlb') >= 0 && X.leagues().indexOf('soccer/eng.fa') < 0, true]);
      if (was == null) localStorage.removeItem('stage.country'); else localStorage.setItem('stage.country', was);
      return eq(out);
    },

    // ---- the screens ----
    tabShowsLive: async function () {
      if (!await sports()) return 'no games drawn';
      var opensOn = $('.chip.current').textContent; chip('Live now'); await until(2000, function () { return /5/.test($('.chip.current').textContent); });
      var r = row('Everton'), t = r && r.textContent;
      return eq([[opensOn, 'Match day'], [$('.chip.current').textContent, 'Live now  ·  5'], [!!r, true], [/LIVE37'/.test(t), true], [r.querySelectorAll('.sp-score')[0].textContent + r.querySelectorAll('.sp-score')[1].textContent, '10'], [r.querySelector('.sp-name').textContent, 'Everton'], [r.querySelector('.sp-ch').textContent, 'US: USA NETWORK HD'],
        [row('Fulham').querySelector('.sp-ch').textContent, 'Often on UK: SKY SPORTS MAIN EVENT FHD'], [!!row('Aston Villa'), false], [all('.sp-row .sp-logo').length >= 9, true]]);
    },
    todayAndTomorrow: async function () {
      await sports(); chip('Match day'); await S(200);
      var today = [!!row('Aston Villa'), !!row('Hull'), /17:30|5:30/.test(row('Hull').textContent), !!row('Coventry')];
      chip('Tomorrow'); await S(200);
      var later = [!!row('Coventry'), !!row('Aston Villa'), !!row('Race')];
      return eq([[today, [true, true, true, false]], [later, [true, false, true]]]);
    },
    okPlaysBackups: async function () {
      await fetch('/dev/set?linger=0.2'); await sports();
      Nav.focus(row('Spurs')); K(13);
      if (!await until(3000, function () { return Player.open(); })) return 'did not open the player';
      var first = $('#osdTitle').textContent; await S(600); K(40); await S(200);
      var second = $('#osdTitle').textContent; Player.key(Keys.BACK); await S(300);
      return eq([[first, 'UK: EPL 05 | Spurs vs AFC Bournemouth (2026-12-26 10:00)'], [second, 'UK: EPL 04 | Tottenham v Bournemouth 15:00'], [cur().dataset.id, 'game:soccer/eng.1:401878731']]);
    },
    guideChoosesLikely: async function () {
      await fetch('/dev/set?linger=0.2'); await sports();
      Nav.focus(row('Fulham')); K(13);
      if (!await until(4000, function () { return Player.open(); })) return 'did not open the player';
      var t = $('#osdTitle').textContent; Player.key(Keys.BACK);
      return eq([[t, 'UK: TNT SPORTS 1 FHD'], [epgAsks.filter(function (x, i) { return epgAsks.indexOf(x) === i; }).length <= 8, true]]);      // its guide says "Live: Fulham v Brighton"
    },
    noProbing: async function () {
      await fetch('/dev/set?linger=0.2'); await sports(); chip('Match day'); await S(300); row('Fulham').parentNode.querySelector('.sp-info').click(); await S(900);
      var log = await (await fetch('/dev/log')).json();
      return log.length === 0 || log.length + ' streams asked for by looking';
    },
    okTracks: async function () {
      await sports(); chip('Match day'); await S(200);
      Nav.focus(row('Hull')); var id = cur().dataset.id; K(13); await S(300);
      var on = X.tracked().map(function (t) { return t.name; }), words = row('Hull').textContent, same = cur().dataset.id === id, played = Player.open();
      K(13); await S(300);
      return eq([[on, ['Hull v Liverpool']], [/Tracking/.test(words), true], [same, true], [played, false], [X.tracked().length, 0]]);
    },
    startNotice: async function () {
      await sports(); X.toggleTrack(fromFeed('Hull')); $('#toast').textContent = '';
      var e = F['soccer/eng.1/scoreboard?dates=20261226'].events.filter(function (x) { return /Hull/.test(x.name); })[0], was = JSON.stringify([e.status, e.competitions[0].status]);
      await X.load(); await S(250); var before = $('#toast').textContent;
      skew = 1.9 * H; e.status = e.competitions[0].status = { period: 1, type: { name: 'STATUS_FIRST_HALF', state: 'in', completed: false, shortDetail: "1'" } };
      await X.load(); await S(250); var after = $('#toast').textContent; $('#toast').textContent = '';
      await X.load(); await S(250); var again = $('#toast').textContent;
      was = JSON.parse(was); e.status = was[0]; e.competitions[0].status = was[1];
      return eq([[before, ''], [/^Hull v Liverpool has started/.test(after), true], [again, '']]);
    },
    quietWhilePlaying: async function () {
      await fetch('/dev/set?linger=0.2'); await sports(); X.toggleTrack(fromFeed('Hull')); await S(200);
      Nav.focus(row('Spurs')); K(13); await until(3000, function () { return Player.open(); });
      asked = []; skew = 1.9 * H; $('#toast').textContent = ''; X.tick(); await S(300);
      var n = asked.length, said = $('#toast').textContent; Player.key(Keys.BACK); await S(200); X.tick(); await S(300);
      return eq([[n, 0], [/^Hull v Liverpool is due to start now/.test(said), true], [asked.length > 0, true]]);
    },
    freshOnlyWhenDue: async function () {
      await sports(); asked = []; await X.load(); var soon = asked.length;
      skew = 61000; await X.load(); var minute = asked.slice();
      return eq([[soon, 0], [minute.some(function (u) { return /eng\.1\/scoreboard\?dates=20261226/.test(u); }), true], [minute.some(function (u) { return /dates=20261225/.test(u); }), false]]);
    },
    offlineWords: async function () {
      offline = true; X.set({ now: function () { return NOW + skew; }, json: function () { asked.push('x'); return Promise.reject(new Error('no')); } });
      tab('Settings'); await S(40); tab('Sports'); await S(500);
      var said = $('.sp-list').textContent, bad = all('.sp-row').length;
      tab('Home'); await S(300);
      return eq([[/Scores aren't available right now/.test(said), true], [bad, 0], [all('.sp-tile').length, 0], [!!$('.hero'), true]]);
    },
    staleScores: async function () {
      await sports(); offline = true; skew = 6 * 60000; await X.load(); await S(300);
      return eq([[/Scores aren't available right now\. These are from/.test($('.sp-list').textContent), true], [all('.sp-row').some(function (r) { return /Everton/.test(r.textContent) && /Score.*unavailable/.test(r.textContent); }), true]]);
    },
    hiddenScores: async function () {
      Store.set('sport.hide', true); await sports();
      var r = row('Everton'), t = r.textContent; chip('Match day'); await S(200);
      var over = row('Aston Villa').textContent, digits = all('.sp-score').map(function (s) { return s.textContent; }).join('');
      row('Spurs').parentNode.querySelector('.sp-info').click(); await S(500);
      var page = $('.sp-page').textContent, big = all('.sp-bigscore').map(function (s) { return s.textContent; }).join('');
      all('.sp-acts .btn').filter(function (b) { return b.textContent === 'Show the score'; })[0].click(); await S(200);
      var shown = all('.sp-bigscore').map(function (s) { return s.textContent; }).join('');
      return eq([[/37/.test(t), false], [/Finished/.test(over), true], [digits, ''], [big, ''], [/Goals|1H|Alex Example/.test(page), false], [/Alex Example/.test($('.sp-page').textContent), true], [shown, '22']]);
    },
    gamePage: async function () {
      await sports(); row('Spurs').parentNode.querySelector('.sp-info').click();
      if (!await until(2500, function () { return $('.sp-table') && $('.sp-chan'); })) return 'the page did not fill';
      await S(300);
      var small = all('.sp-page *').filter(function (e) { return e.children.length === 0 && e.textContent.trim() && !e.closest('.plogo') && parseFloat(getComputedStyle(e).fontSize) < 22; }).map(function (e) { return e.className; });
      var cut = all('.sp-left, .sp-mid').filter(function (e) { return e.scrollHeight > e.clientHeight + 2; }).map(function (e) { return e.className + ' ' + e.scrollHeight + '>' + e.clientHeight; });
      var r = [all('.sp-tr').map(function (x) { return x.textContent; }), all('.sp-stat').length, $('.sp-mid').textContent.indexOf('own goal') > 0, all('.sp-chan').length > 5, inView(cur())];
      var at = $('.sp-chan .sp-channame').textContent; K(27); await S(300);
      return eq([[r, [['1HT', 'TOT22', 'BOU22'], 6, true, true, true]], [small, []], [cut, []], [at, 'UK: EPL 05 | Spurs vs AFC Bournemouth (2026-12-26 10:00)'], [cur().dataset.id, 'info:soccer/eng.1:401878731']]);
    },
    playFromPage: async function () {
      await fetch('/dev/set?linger=0.2'); await sports(); row('Spurs').parentNode.querySelector('.sp-info').click(); await until(2000, function () { return all('.sp-chan').length > 2; });
      Nav.focus(all('.sp-chan')[2]); var n = cur().querySelector('.sp-channame').textContent; K(13); await until(2000, function () { return Player.open(); });
      var t = $('#osdTitle').textContent; Player.key(Keys.BACK); await S(300);
      return eq([[t, n], [!!$('.sp-page'), true]]);
    },
    chooseAndFollow: async function () {
      await sports(); chip('Leagues'); await S(200);
      var nba = all('.sp-pick').filter(function (p) { return p.textContent.indexOf('NBA') === 0; })[0]; nba.click();
      all('.sp-from .chip').filter(function (c) { return c.textContent === 'Premier League'; })[0].click(); await S(300);
      var chelsea = all('.sp-pick').filter(function (p) { return p.textContent.indexOf('Chelsea') === 0; })[0];
      if (!chelsea) return 'no Chelsea to pick';
      chelsea.click(); var on = chelsea.classList.contains('yes');
      chip('Yours'); await until(2000, function () { return row('Chelsea'); });
      return eq([[X.leagues().indexOf('basketball/nba'), -1], [on, true], [X.teams().map(function (t) { return t.name; }), ['Chelsea']], [!!row('Chelsea ★'), true], [all('.chip').some(function (c) { return c.textContent === 'NBA'; }), false]]);
    },
    homeRow: async function () {
      await sports(); X.toggleTeam({ path: 'soccer/eng.1', id: '363', name: 'Chelsea', logo: '' }); X.toggleTrack(fromFeed('Hull')); await X.load();
      tab('Home'); await S(400);
      var tiles = all('.sp-tile').map(function (t) { return t.querySelector('.sp-name').textContent.replace(' ★', ''); });
      X.toggleTeam({ path: 'soccer/eng.1', id: '363', name: 'Chelsea' }); X.toggleTrack(fromFeed('Hull')); await S(300);
      var fewer = all('.sp-tile').length;
      return eq([[tiles.slice(0, 2), ['Hull', 'Coventry']], [tiles.length, 7], [fewer, 5]]);
    },
    homeEmpty: async function () {
      await sports(); Store.set('sport.leagues', ['soccer/uefa.champions']); X.set({ now: function () { return NOW; }, json: function () { return Promise.resolve({ events: [] }); } });
      await X.load(); tab('Home'); await S(300);
      return eq([[all('.sp-tile').length, 0], [all('.row-title').some(function (t) { return t.textContent === 'Sports'; }), false]]);
    },
    keysStayInView: async function () {
      await sports(); chip('Match day'); await S(200); var bad = [], seen = {};
      [40, 39, 40, 40, 40, 40, 40, 40, 37, 40, 40, 40, 38, 38, 39, 38].forEach(function (k, i) { K(k); seen[cur().dataset.id] = true; if (!cur().isConnected || !inView(cur())) bad.push(i + ':' + k); });
      return eq([[bad, []], [Object.keys(seen).length > 8, true]]);
    },
    readableRows: async function () {
      await sports(); chip('Match day'); await S(300);
      var small = all('.sp-list *').filter(function (e) { return !e.children.length && e.textContent.trim() && parseFloat(getComputedStyle(e).fontSize) < 22; }).length;
      var cut = all('.sp-row .sp-name, .sp-row .sp-state, .sp-row .sp-clock, .sp-row .sp-ch').filter(function (e) { return e.scrollWidth > e.clientWidth + 1 || (e.classList.contains('sp-ch') && e.scrollHeight > e.clientHeight + 2); }).map(function (e) { return e.textContent; });
      return eq([[small, 0], [cut, []]]);
    },
    indexOnce: async function () {
      await sports(); var n = X.builds(); chip('Match day'); await S(100); await X.load(); chip('Tomorrow'); await S(100); tab('Home'); await S(200);
      var same = X.builds() - n; Stage.data().live = Stage.data().live.slice(); X.toggleTrack(fromFeed('Hull')); await S(300);
      return eq([[same, 0], [X.builds() - n, 1]]);
    },

    /** ESPN itself: the parts of its answers this file reads are still there. */
    liveFeed: async function () {
      var day = new Date().toISOString().slice(0, 10).replace(/-/g, ''), bad = [];
      async function ask(u) { try { return await X.live(u); } catch (e) { bad.push(u.replace(X.BASE, '') + ': ' + e.message); return null; } }
      var r = await ask(X.BASE + 'football/nfl/scoreboard'), e = r && (r.events || [])[0];
      if (r && !Array.isArray(r.events)) bad.push('no events');
      if (e) { var g = X.game('football/nfl', e); if (!g.id || !g.start || !g.home.id || !g.home.logo || !g.home.nick || !g.away.full || ['pre', 'in', 'post', 'off'].indexOf(g.state) < 0) bad.push('a game without its parts'); }
      var f = await ask(X.BASE + 'racing/f1/scoreboard'); if (f && f.events && f.events[0] && !X.sessions(f.events[0]).length) bad.push('no F1 sessions');
      await ask(X.BASE + 'soccer/eng.1/scoreboard?dates=' + day);
      if (e) { var s = await ask(X.BASE + 'football/nfl/summary?event=' + e.id); if (s && !(s.header && s.header.competitions[0].competitors.length === 2)) bad.push('no summary header'); }
      var t = await ask(X.TABLES + 'soccer/eng.1/standings'); if (t && !/"displayName"/.test(JSON.stringify(t))) bad.push('no teams in the standings');
      var c = await ask(X.BASE + 'soccer/eng.1/teams/359/schedule?fixture=true'); if (c && !Array.isArray(c.events)) bad.push('no schedule');
      return bad.length ? bad.join('; ') : true;
    }
  };

  return { names: Object.keys(T), feedOn: async function () { await ready(); await feedOn(); }, run: async function (names_) {
    await ready();
    var out = {}, errs = [], onErr = function (e) { errs.push(e.message || String(e.reason)); }, d = Stage.data(), live = d.live, cs = d.liveCats, kept = {}, epg = Xtream.shortEpg;
    ['leagues', 'teams', 'tracked', 'hide'].forEach(function (k) { kept[k] = localStorage.getItem('stage.sport.' + k); });
    addEventListener('error', onErr); addEventListener('unhandledrejection', onErr);
    // The provider's guide: only TNT Sports 1 is showing the Fulham game.
    Xtream.shortEpg = function (id) { epgAsks.push(id); var c = Stage.data().live.filter(function (x) { return x.stream_id === id; })[0]; return Promise.resolve({ epg_listings: [{ title: btoa(c && /TNT SPORTS 1 FHD/.test(c.name) ? 'Live: Fulham v Brighton' : 'Studio Show') }] }); };
    for (var n of (names_ || Object.keys(T))) {
      var t = Date.now(), r;
      try { await feedOn(); epgAsks = []; r = await T[n](); } catch (e) { r = 'ERROR ' + e; }
      while (Player.open()) { Player.key(Keys.BACK); await S(50); }
      out[n] = (r === true ? 'pass' : 'FAIL ' + r) + ' (' + ((Date.now() - t) / 1000).toFixed(1) + ' s)' + (T[n].note ? ' ' + T[n].note : '');
    }
    Xtream.shortEpg = epg; d.live = live; d.liveCats = cs; X.set({});
    Object.keys(kept).forEach(function (k) { if (kept[k] == null) localStorage.removeItem('stage.sport.' + k); else localStorage.setItem('stage.sport.' + k, kept[k]); });
    while (!$('.tab')) { K(27); await S(100); } tab('Home');
    removeEventListener('error', onErr); removeEventListener('unhandledrejection', onErr);
    if (errs.length) out.scriptErrors = errs;
    return out;
  } };

  async function ready() { if (!F) { F = await (await fetch('dev/sports-fixtures/feed.json')).json(); C = await (await fetch('dev/sports-fixtures/channels.json')).json(); } }
})();
