/*
 * Sports: games on now, today and tomorrow, by league, with scores and the provider's channel that carries each.
 * A tab, a row on Home, and a page for each game. After the Fire TV app's Sports.java: the leagues, the words and
 * above all the matching of a game to a channel name are that file's, tuned there on real channel lists.
 *
 * Scores come from ESPN's public scoreboards (site.api.espn.com). They answer a file:// page too (they send
 * Access-Control-Allow-Origin: *), but only to a plain GET: a request with headers of its own is refused. ESPN's
 * /teams addresses do NOT send that header, so teams come from the standings and a team's games from its schedule.
 * Nothing about the viewer is sent, and no stream address is asked for here: accounts often allow one connection.
 */
var Sports = (function () {
  var h = UI.h, toast = UI.toast;
  var BASE = 'https://site.api.espn.com/apis/site/v2/sports/', TABLES = 'https://site.api.espn.com/apis/v2/sports/', F1 = 'racing/f1';
  var MIN = 60000, HOUR = 60 * MIN, DAY = 24 * HOUR;
  var STALE_MS = 5 * MIN, LATE_PRE_MS = 3 * HOUR;
  var clockNow = function () { return Date.now(); };        // the tests set their own clock and answers
  var fetchJson = netJson;

  function now() { return clockNow(); }
  function str(v) { return v == null ? '' : String(v); }
  function arr(v) { return Array.isArray(v) ? v : []; }

  // ---- leagues and teams the viewer chose --------------------------------------------------------------

  /** Every league one can follow: [ESPN path, name, its logo at ESPN]. */
  var SOCCER = 'leaguelogos/soccer/500-dark/', OTHER = 'teamlogos/leagues/500-dark/', COLLEGE = '../redesign/assets/img/icons/NCAASports_';
  var LEAGUES = [
    ['soccer/eng.1', 'Premier League', SOCCER + '23'], ['soccer/uefa.champions', 'Champions League', SOCCER + '2'],
    ['soccer/eng.fa', 'FA Cup', SOCCER + '40'], [F1, 'Formula 1', OTHER + 'f1'], ['football/nfl', 'NFL', OTHER + 'nfl'],
    ['basketball/nba', 'NBA', OTHER + 'nba'], ['soccer/eng.league_cup', 'Carabao Cup', SOCCER + '41'],
    ['soccer/uefa.europa', 'Europa League', SOCCER + '2310'], ['soccer/uefa.europa.conf', 'Conference League', SOCCER + '20296'],
    ['soccer/sco.1', 'Scottish Premiership', SOCCER + '45'], ['soccer/esp.1', 'La Liga', SOCCER + '15'],
    ['soccer/ita.1', 'Serie A', SOCCER + '12'], ['soccer/ger.1', 'Bundesliga', SOCCER + '10'], ['soccer/fra.1', 'Ligue 1', SOCCER + '9'],
    ['soccer/ned.1', 'Eredivisie', SOCCER + '11'], ['soccer/por.1', 'Primeira Liga', SOCCER + '14'], ['soccer/usa.1', 'MLS', SOCCER + '19'],
    ['soccer/ind.1', 'Indian Super League', SOCCER + '2334'], ['soccer/fifa.world', 'FIFA World Cup', SOCCER + '4'],
    ['hockey/nhl', 'NHL', OTHER + 'nhl'], ['baseball/mlb', 'MLB', OTHER + 'mlb'], ['basketball/wnba', 'WNBA', OTHER + 'wnba'],
    ['football/college-football', 'College Football', COLLEGE + 'Football'], ['basketball/mens-college-basketball', 'Men\'s College Basketball', COLLEGE + 'MensBasketball']
  ];
  var PL = 'soccer/eng.1', UCL = 'soccer/uefa.champions', NFL = 'football/nfl', NBA = 'basketball/nba', NHL = 'hockey/nhl', MLB = 'baseball/mlb';
  /** Shown until the viewer chooses, by country. */
  var DEFAULTS = {
    GB: [PL, UCL, 'soccer/eng.fa', F1, NFL, NBA], IE: [PL, UCL, 'soccer/eng.fa', F1, NFL, NBA],
    US: [NFL, NBA, 'football/college-football', NHL, MLB, PL, F1], CA: [NHL, NBA, NFL, MLB, 'soccer/usa.1', PL],
    IN: [PL, UCL, 'soccer/ind.1', F1, NBA], AU: [PL, UCL, F1, NBA, NFL], DE: ['soccer/ger.1', UCL, 'soccer/uefa.europa', F1, NFL],
    FR: ['soccer/fra.1', UCL, F1, NBA], ES: ['soccer/esp.1', UCL, F1, NBA], IT: ['soccer/ita.1', UCL, F1, NBA],
    NL: ['soccer/ned.1', UCL, F1, PL], AE: [PL, UCL, 'soccer/esp.1', F1, NBA]
  };

  function leagueDef(path) { return LEAGUES.filter(function (l) { return l[0] === path; })[0] || null; }
  function leagueName(path) { var l = leagueDef(path); return l ? l[1] : ''; }
  function leagueLogo(path) { var l = leagueDef(path); return l ? small('https://a.espncdn.com/i/' + l[2] + '.png') : ''; }

  /** ESPN's pictures are 500 across; its own resizer gives one the size of a tile (a TV has little memory). */
  function small(url) {
    var m = /^https?:\/\/a\.espncdn\.com(\/.+\.png)$/i.exec(str(url).replace('/i/../', '/'));
    return m ? 'https://a.espncdn.com/combiner/i?img=' + m[1] + '&w=160&h=160' : str(url);
  }

  /** A team's logo made for a dark page first (several clubs' own are navy or black), then the ordinary one. */
  function logos(url) { return url ? [small(url.replace(/\/500\//, '/500-dark/')), small(url)] : []; }

  function leagues() {
    var kept = Store.get('sport.leagues', null), on = kept || Profile.leagues() || DEFAULTS[Profile.country()] || DEFAULTS.GB;
    return LEAGUES.map(function (l) { return l[0]; }).filter(function (p) { return on.indexOf(p) >= 0; });
  }

  function toggleLeague(path) {
    var on = leagues(), i = on.indexOf(path);
    if (i >= 0) on.splice(i, 1); else on.push(path);
    Store.set('sport.leagues', on);
    changed();
    return i < 0;
  }

  /** Teams followed: {path, id, name, league, logo}. A football club is followed in every competition. */
  function teams() { return Store.get('sport.teams', []); }

  function follows(path, id) {
    return !!id && teams().some(function (t) { return t.id === String(id) && (t.path === path || (/^soccer\//.test(t.path) && /^soccer\//.test(path))); });
  }

  function toggleTeam(t) {
    var all = teams(), had = follows(t.path, t.id);
    if (had) all = all.filter(function (x) { return !(x.id === String(t.id) && (x.path === t.path || (/^soccer\//.test(t.path) && /^soccer\//.test(x.path)))); });
    else all.push({ path: t.path, id: String(t.id), name: t.name, league: leagueName(t.path), logo: t.logo || '' });
    Store.set('sport.teams', all);
    changed();
    return !had;
  }

  function hideScores() { return Store.get('sport.hide', false); }

  /** Games tracked: {id, name, start, told}. Kept until the day after they are over. */
  function tracked() { return Store.get('sport.tracked', []); }
  function isTracked(id) { return tracked().some(function (t) { return t.id === id; }); }

  function toggleTrack(g) {
    var all = tracked(), was = isTracked(g.id);
    all = all.filter(function (t) { return t.id !== g.id; });
    if (!was) all.unshift({ id: g.id, name: gameName(g), start: g.start, told: g.playing });
    Store.set('sport.tracked', all.slice(0, 30));
    if (!was) one[g.id] = one[g.id] || { at: now(), games: [g] };
    changed();
    return !was;
  }

  // ---- asking ESPN ---------------------------------------------------------------------------------------

  var asking = 0, waiting = [];

  /** One answer as JSON; at most six questions at a time, so pictures and the provider get their turn. */
  function netJson(url) {
    return new Promise(function (resolve, reject) {
      waiting.push(function () {
        var x = new XMLHttpRequest(), over = function () { asking--; pump(); };
        asking++;
        x.open('GET', url, true);
        x.timeout = 15000;
        x.onload = function () {
          over();
          if (x.status < 200 || x.status >= 300) { var e = new Error('HTTP ' + x.status); e.status = x.status; reject(e); return; }
          try { resolve(JSON.parse(x.responseText)); } catch (e2) { reject(e2); }
        };
        x.onerror = x.ontimeout = function () { over(); reject(new Error('no answer')); };
        x.send();
      });
      pump();
    });
  }

  function pump() { while (asking < 6 && waiting.length) waiting.shift()(); }

  function parseTime(iso) { var t = Date.parse(iso); return isNaN(t) ? 0 : t; }

  function newTeam() { return { id: '', name: '', nick: '', abbr: '', logo: '', score: '', full: '', place: '', also: '', color: '', alt: '', shootout: '', rank: 99, fav: false }; }

  /** ESPN's words for a game that will not be played as listed; '' for any other. */
  function offWords(status) {
    return { STATUS_POSTPONED: 'Postponed', STATUS_CANCELED: 'Cancelled', STATUS_ABANDONED: 'Abandoned', STATUS_SUSPENDED: 'Suspended' }[status] || '';
  }

  /** An abandoned game was played in part: it stays for its day like a finished one. The others go to "off". */
  function readState(g, type) {
    if (!type) return;
    g.state = type.state || 'pre';
    g.detail = str(type.shortDetail);
    if (type.completed && g.state === 'pre') g.state = 'post';
    var off = offWords(type.name);
    if (off === 'Abandoned') { g.state = 'post'; g.abandoned = true; }
    else if (off) { g.state = 'off'; g.offWords = off; }
    else if (g.state === 'post' && type.completed === false) { g.state = 'off'; g.offWords = 'Suspended'; }   // stopped part way, to be finished another day
    g.playing = g.state === 'in';
    g.done = g.state === 'post';
  }

  function broadcasters(c, into) {
    function add(n) { n = str(n).trim(); if (n && into.indexOf(n) < 0) into.push(n); }
    arr(c.broadcasts).forEach(function (b) { if (b.media) add(b.media.shortName); arr(b.names).forEach(add); });
  }

  /** One game from a scoreboard, a team's page or an event by itself: the same shape in all three. */
  function game(path, e) {
    var c = e.competitions[0], g = { id: path + ':' + e.id, path: path, league: leagueName(path), state: 'pre', detail: '', start: parseTime(e.date), period: 0,
      away: newTeam(), home: newTeam(), on: [], note: '', playing: false, done: false, stale: false, offWords: '', abandoned: false, race: false };
    var st = e.status || c.status;
    if (st) { readState(g, st.type); g.period = st.period || 0; }
    g.timeTbd = c.timeValid === false;                 // ESPN then gives only the day
    arr(c.competitors).forEach(function (x) {
      var t = x.team, me = x.homeAway === 'home' ? g.home : g.away;
      if (!t) return;
      me.id = str(t.id);
      me.name = str(t.shortDisplayName || t.displayName);
      me.abbr = str(t.abbreviation);
      me.nick = str(t.name);
      me.full = str(t.displayName);
      me.place = str(t.location);
      me.also = str(t.nickname);
      me.color = str(t.color); me.alt = str(t.alternateColor);
      me.logo = str(t.logo || (arr(t.logos)[0] || {}).href);
      me.score = x.score && typeof x.score === 'object' ? str(x.score.displayValue) : str(x.score);
      if (typeof x.shootoutScore === 'number') me.shootout = String(x.shootoutScore);
      if (x.curatedRank && x.curatedRank.current) me.rank = x.curatedRank.current;
    });
    g.note = str((arr(c.notes)[0] || {}).headline);
    broadcasters(c, g.on);
    return g;
  }

  function sessionName(abbr) {
    var a = str(abbr).toLowerCase().trim();
    if (/^fp\d$/.test(a)) return 'Practice ' + a.slice(2);
    if (a.indexOf('prac') >= 0) return 'Practice';
    if (a === 'race') return 'Race';
    if (/^qual/.test(a)) return 'Qualifying';
    if (a === 'ss' || a === 'sq' || a.indexOf('shootout') >= 0 || (a.indexOf('sprint') >= 0 && a.indexOf('q') >= 0)) return 'Sprint Qualifying';
    if (/^sprint/.test(a) || a === 'sr') return 'Sprint';
    return '';
  }

  var SPONSORS = ['formula 1', 'qatar airways', 'etihad airways', 'gulf air', 'aramco', 'heineken silver', 'heineken', 'crypto.com', 'lenovo', 'msc cruises', 'pirelli', 'aws', 'stc',
    'louis vuitton', 'rolex', 'singapore airlines', 'moët & chandon', 'moet & chandon', 'tag heuer'];

  /** A Grand Prix without its sponsors: "Qatar Airways Qatar Grand Prix" is "Qatar Grand Prix". */
  function raceName(name, country) {
    var n = name.trim(), low = n.toLowerCase();
    if (country && low.lastIndexOf(country.toLowerCase()) >= 0) {
      var from = n.slice(low.lastIndexOf(country.toLowerCase())).trim();
      if (/grand prix/i.test(from)) return from;
      if (/grand prix/i.test(n)) return from + ' Grand Prix';
    }
    for (var cut = true; cut;) {
      cut = false;
      SPONSORS.forEach(function (s) {
        var l = n.toLowerCase();
        if (l.indexOf(s + ' ') === 0 && l.indexOf(s + ' grand prix') !== 0) { n = n.slice(s.length).trim(); cut = true; }
      });
    }
    return n || name;
  }

  /** A race weekend's sessions, each a game: `away` holds the Grand Prix, `home` the session. */
  function sessions(e) {
    var where = (e.circuit && e.circuit.address) || {}, gp = raceName(str(e.name), str(where.country)), out = [];
    arr(e.competitions).forEach(function (c) {
      var what = sessionName(c.type && c.type.abbreviation);
      if (!what) return;
      var g = { id: F1 + ':' + c.id, path: F1, league: 'Formula 1', state: 'pre', detail: '', start: parseTime(c.date || c.startDate), period: 0, away: newTeam(), home: newTeam(), on: [], note: '',
        playing: false, done: false, stale: false, offWords: '', abandoned: false, race: true, timeTbd: c.timeValid === false };
      readState(g, c.status && c.status.type);
      g.away.name = gp; g.away.nick = str(where.country); g.away.abbr = 'F1';
      g.home.name = what; g.home.nick = str(where.city);
      g.drivers = arr(c.competitors).filter(function (d) { return d.athlete; }).sort(function (a, b) { return (a.order || 99) - (b.order || 99); })
        .slice(0, 10).map(function (d) { return str(d.athlete.displayName || d.athlete.shortName); });
      broadcasters(c, g.on);
      out.push(g);
    });
    return out;
  }

  // ---- the games in memory: scoreboards by day, single games, the next game of each followed team ------------

  var boards = {}, one = {}, nexts = {}, failedAt = {}, inFlight = {}, lastGood = 0, tried = false, era = 0;   // era: answers asked for before a test's reset are dropped

  function aboutToStart(g) { return !g.timeTbd && g.state === 'pre' && g.start - now() < 15 * MIN && now() - g.start < 3 * HOUR; }

  function markStale(g, readAt) { if (g.playing && now() - readAt > STALE_MS) g.stale = true; }

  /**
   * An answer kept in `kept[key]`: asked for again after a minute while a game in it is on or near, else after 15.
   * (`keepFor`: as long as that instead.) One that just failed is left alone for two minutes; games on at the last answer then lose their live score.
   */
  function read(kept, key, url, make, keepFor) {
    var have = kept[key], t = now();
    if (failedAt[url] && t - failedAt[url] < 2 * MIN && t >= failedAt[url]) return Promise.resolve();
    if (inFlight[url]) return inFlight[url];
    if (have) {
      var near = have.games.some(function (g) { return g.playing || aboutToStart(g); });
      if (t - have.at < (near && !keepFor ? 50000 : keepFor || 15 * MIN)) return Promise.resolve();
      if (kept === one && have.games[0] && (have.games[0].done || have.games[0].state === 'off')) return Promise.resolve();
    }
    var mine = era;
    return (inFlight[url] = fetchJson(url).then(function (root) {
      if (mine !== era) return;
      delete failedAt[url]; delete inFlight[url];
      lastGood = now();
      kept[key] = { at: now(), games: make(root) };
      changed();
    }).catch(function (e) {
      if (mine !== era) return;
      delete inFlight[url];
      if (e && e.status === 404 && kept === one) kept[key] = { at: now(), games: [], gone: true };   // ESPN no longer knows the game
      else { failedAt[url] = now(); if (have) have.games.forEach(function (g) { markStale(g, have.at); }); }
      changed();
    }));
  }

  function board(path, day) {
    var url = BASE + path + '/scoreboard' + (day ? '?dates=' + day : '');
    return read(boards, path + '|' + day, url, function (root) {
      var out = [];
      arr(root.events).forEach(function (e) {
        try { if (path === F1) out = out.concat(sessions(e)); else out.push(game(path, e)); } catch (err) { /* one odd entry */ }
      });
      return out;
    });
  }

  /** One game by its id, in the scoreboard's own form (a small answer); a session from its weekend's board. */
  function readOne(id) {
    var at = id.indexOf(':'), path = id.slice(0, at);
    if (path === F1) return board(F1, '');
    return read(one, id, BASE + path + '/scoreboard/' + encodeURIComponent(id.slice(at + 1)), function (root) { return [game(path, root)]; });
  }

  // ESPN files games under US Eastern days.
  var ET = new Intl.DateTimeFormat('en-US', { timeZone: 'America/New_York', year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hourCycle: 'h23' });
  function etParts(t) { var p = {}; ET.formatToParts(new Date(t)).forEach(function (x) { p[x.type] = x.value; }); return p; }
  function etDay(t) { var p = etParts(t); return p.year + p.month + p.day; }

  /** The moment of a wall clock time in New York. */
  function etTime(y, mo, d, hr, mi) {
    var guess = Date.UTC(y, mo - 1, d, hr, mi), p = etParts(guess);
    return guess + (guess - Date.UTC(+p.year, p.month - 1, +p.day, +p.hour, +p.minute));
  }

  function dayStart(plus) { var d = new Date(now()); d.setHours(0, 0, 0, 0); d.setDate(d.getDate() + (plus || 0)); return d.getTime(); }

  /** ESPN's day `plus` days from now. Yesterday's too: a late kick-off is filed under the day it began. */
  function boardDay(plus) { var p = etParts(now()), d = new Date(Date.UTC(+p.year, p.month - 1, +p.day + plus)); return d.toISOString().slice(0, 10).replace(/-/g, ''); }

  /** Everything the tab and Home's row show. Resolves when each answer is in, or has failed. */
  function load() {
    var jobs = [], mine = teams(), paths = leagues();
    function also(p) { if (paths.indexOf(p) < 0) paths.push(p); }
    // A followed team's own league, and a club's cups, are read even when not shown: only its games are taken.
    mine.forEach(function (t) {
      also(t.path);
      if (/^soccer\/[a-z]{3}\.1$/.test(t.path) && !/^soccer\/(usa|ind)/.test(t.path)) EUROPE.forEach(also);
      if (/^soccer\/eng/.test(t.path)) ['soccer/eng.fa', 'soccer/eng.league_cup'].forEach(also);
    });
    paths.forEach(function (p) {
      if (p === F1) jobs.push(board(F1, ''));
      else [0, 1, -1].forEach(function (d) { jobs.push(board(p, boardDay(d))); });
    });
    mine.forEach(function (t) { jobs.push(nextOf(t)); });
    singles().forEach(function (id) { jobs.push(readOne(id)); });
    tidyBoards();
    return Promise.all(jobs).then(function () { tried = true; prune(); changed(); });
  }

  var EUROPE = ['soccer/uefa.champions', 'soccer/uefa.europa', 'soccer/uefa.europa.conf'];

  /** A team's next game, from its schedule (a big answer, kept three hours). Football lists results unless asked for fixtures. */
  function nextOf(t) {
    return read(nexts, t.path + '|' + t.id, BASE + t.path + '/teams/' + t.id + '/schedule' + (/^soccer\//.test(t.path) ? '?fixture=true' : ''), function (root) {
      return arr(root.events).map(function (e) { try { return game(t.path, e); } catch (err) { return null; } })
        .filter(function (g) { return g && g.state === 'pre' && g.start > now(); }).sort(function (a, b) { return a.start - b.start; }).slice(0, 1);
    }, 3 * HOUR);
  }

  /** Tracked games no scoreboard has: read by themselves. */
  function singles() {
    return tracked().map(function (t) { return t.id; }).filter(function (id) { return !Object.keys(boards).some(function (k) { return boards[k].games.some(function (g) { return g.id === id; }); }); });
  }

  function tidyBoards() {
    Object.keys(boards).forEach(function (k) { if (now() - boards[k].at > DAY) delete boards[k]; });
    var keep = tracked().map(function (t) { return t.id; });
    Object.keys(one).forEach(function (k) { if (keep.indexOf(k) < 0 && now() - one[k].at > DAY) delete one[k]; });
  }

  /** Tracked games that are over since yesterday, called off, or no longer known to ESPN are let go. */
  function prune() {
    var all = tracked(), left = all.filter(function (t) {
      var g = find(t.id);
      if (g) return !(g.state === 'off' || (g.done && g.start < dayStart()));
      if (one[t.id] && one[t.id].gone) return false;
      return now() - t.start < 2 * DAY;
    });
    if (left.length !== all.length) Store.set('sport.tracked', left);
  }

  function eventNumber(id) { return id.slice(id.lastIndexOf(':') + 1); }

  var games = null;

  /** Every game known, each once (the same match can come from two leagues' answers), with the teams followed marked. */
  function allGames() {
    if (games) return games;
    var seen = {}, out = [], shown = leagues();
    function add(g, always) {
      var n = eventNumber(g.id);
      if (seen[n]) return;
      g.away.fav = !g.race && follows(g.path, g.away.id);
      g.home.fav = !g.race && follows(g.path, g.home.id);
      g.fav = g.away.fav || g.home.fav;
      g.tracked = isTracked(g.id);
      if (!always && !g.fav && !g.tracked && shown.indexOf(g.path) < 0) return;
      seen[n] = true;
      out.push(g);
    }
    Object.keys(boards).sort(function (a, b) { return boards[b].at - boards[a].at; }).forEach(function (k) { boards[k].games.forEach(function (g) { add(g); }); });
    Object.keys(one).forEach(function (k) { one[k].games.forEach(function (g) { add(g); }); });
    teams().forEach(function (t) { var n = nexts[t.path + '|' + t.id]; if (n) n.games.forEach(function (g) { if (g.start > now()) add(g); }); });   // begun: the boards have it
    out.forEach(function (g) { placeOf(g); });
    return (games = out);
  }

  function find(id) { return allGames().filter(function (g) { return g.id === id; })[0] || null; }

  // ---- words ---------------------------------------------------------------------------------------------

  function soccer(g) { return /^soccer\//.test(g.path); }

  /** The two sides in the order each sport writes them: the home side first in football, last in American sports. */
  function sides(g) { return soccer(g) ? [g.home, g.away] : [g.away, g.home]; }

  function gameName(g) {
    if (g.race) return g.away.name + ', ' + g.home.name;
    return soccer(g) ? g.home.name + ' v ' + g.away.name : g.away.name + ' at ' + g.home.name;
  }

  function time(t) { return new Date(t).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' }); }
  function weekday(t) { return new Date(t).toLocaleDateString([], { weekday: 'short' }); }

  function finalWords(detail) {
    if (!detail) return 'Final';
    return detail.replace(/\bFT\b/, 'Full time').replace(/\bAET\b/, 'After extra time').replace('-Pens', ', on penalties');
  }

  function localDay(t) { var d = new Date(t); return d.getFullYear() + ('0' + (d.getMonth() + 1)).slice(-2) + ('0' + d.getDate()).slice(-2); }

  /** Which day a game belongs to on this TV: 0 today, 1 tomorrow... A time not set yet comes as 05:00Z: New York's day. */
  function dayOf(g) {
    var d = g.timeTbd ? etDay(g.start) : localDay(g.start);
    for (var i = -1; i < 8; i++) if (localDay(dayStart(i)) === d) return i;
    return g.start < now() ? -9 : 9;
  }

  /** "Today", "Tomorrow", "Sat", or "8 Jan" further off. */
  function dayWord(g) {
    var d = dayOf(g);
    if (d === 0) return 'Today';
    if (d === 1) return 'Tomorrow';
    if (d >= 2 && d < 7 || d === -1) return weekday(g.start);
    return new Date(g.start).toLocaleDateString([], { day: 'numeric', month: 'short' });
  }

  /** [the state in a word or two, the rest]: ["LIVE", "67'"], ["Today", "17:30"], ["Full time", ""]. */
  function when(g) {
    if (g.stale) return [g.race ? 'Timing' : 'Score', 'unavailable'];
    if (g.playing) {
      if (g.race || !g.detail || hideScores()) return ['LIVE', ''];
      return /^(ht|half)/i.test(g.detail.trim()) ? ['LIVE', 'Half time'] : ['LIVE', g.detail.trim()];
    }
    if (g.done) return g.abandoned ? ['Abandoned', dayOf(g) ? dayWord(g) : ''] : [hideScores() ? 'Finished' : g.race ? 'Finished' : finalWords(g.detail), dayOf(g) ? dayWord(g) : ''];
    if (g.state === 'off') return [g.offWords, dayWord(g)];
    return [dayWord(g), g.timeTbd ? 'Time to be set' : time(g.start)];
  }

  function pensWords(g) { var s = sides(g); return s[0].shootout && s[1].shootout ? s[0].shootout + '-' + s[1].shootout + ' on penalties' : ''; }

  function scored(g) { return (g.playing || g.done) && !g.stale && !g.race && !hideScores(); }

  // ---- the provider's channels: names read once per catalogue ----------------------------------------------

  /** Lower case without accents: "Atlético" is "atletico". */
  function fold(s) {
    s = str(s).toLowerCase();
    if (/[^\x00-\x7f]/.test(s)) s = s.normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/ø/g, 'o').replace(/ł/g, 'l').replace(/ß/g, 'ss');
    return s;
  }

  function spaced(s) { return ' ' + fold(s).replace(/[^a-z0-9&]+/g, ' ').trim() + ' '; }

  var SUPER = /[ᴴᴰᵁᶠᴿᴬᵂ⁶⁰⁵ᵖˢ★◉•]/g;

  /** A channel's name without country tags and quality marks: "US: ESPN HD" is "espn". */
  function bare(name) {
    return fold(name).replace(/[\[(|]?\s*\b(us|usa|en|eng)\b\s*[\])|:]+/g, ' ')          // "US:", "(US)", "USA |"
      .replace(/^\s*(us|usa)\s*[-:|]\s*/, ' ')
      .replace(/[- ]e$/, '')                                                              // "ABC-E": the east coast feed
      .replace(SUPER, ' ')
      .replace(/\b(fhd|uhd|hd|sd|4k|8k|hevc|h\.?26[45]|raw|east|eastern|feed|backup|vip|\+?1080p?|720p?|2160p?|50 ?fps|60 ?fps)\b/g, ' ')
      .replace(/[^a-z0-9+& ]/g, ' ').replace(/\s+/g, ' ').trim();
  }

  /** The same without a British tag, and with the short spellings of Sky's channels made whole. */
  function bareUk(name) {
    var s = bare(fold(name).replace(/[\[(|]?\s*\b(uk|gb)\b\s*[\])|:]+/g, ' ').replace(/^\s*(uk|gb)\b[\s\-:|•]*/, ' ')).replace(/ (uk|gb)$/, '');
    return s.replace(/^sky ?sports?\b|^sky sp\b/, 'sky sports').replace(/^(sky sports) (pl|epl|prem|premier)$/, '$1 premier league')
      .replace(/^(sky sports) mainevent$/, '$1 main event').replace(/^tnt ?sports? ?(\d)\b/, 'tnt sports $1').replace(/^bt sports? (\d)$/, 'tnt sports $1');
  }

  /** The picture quality a name claims: 3 for 4K, 2 Full HD, 1 HD, 0 when it does not say. */
  function quality(name) { return /\b(4k|uhd|2160p?)\b/i.test(name) ? 3 : /\b(fhd|1080p?)\b/i.test(name) ? 2 : /\b(hd|720p?)\b/i.test(name) || /ᴴᴰ/.test(name) ? 1 : 0; }

  var ADULT = /adult|xxx|18\s*\+|\+\s*18|porn/i;
  var HEADING = /#{3,}|={4,}|\*{4,}|-{5,}|_{4,}|[▬═─━■●]{3,}/;

  /** A provider's heading row ("##### SPORTS #####") or a name with no letter or digit in it: plays nothing. */
  function heading(name) { return HEADING.test(name) || !/[\p{L}\p{N}]/u.test(name); }

  function newIndex(live, cats) { return { live: live, cats: cats, words: Object.create(null), bare: Object.create(null), first: Object.create(null), count: 0, done: false }; }

  function put(map, key, e) { var l = map[key]; if (!l) map[key] = [e]; else if (l[l.length - 1] !== e) l.push(e); }

  function indexOne(ix, c, catQuality, adult) {
    var name = str(c.name);
    if (!name || adult[c.category_id] || heading(name) || /\bxxx\b/i.test(name)) return;
    var e = { c: c, id: String(c.stream_id), name: name, pad: spaced(name), raw: name.toLowerCase(), bare: bare(name), q: quality(name) || catQuality[c.category_id] || 0 };
    e.uk = bareUk(name);
    e.pad.trim().split(' ').forEach(function (w) {
      if (!w) return;
      put(ix.words, w, e);
      var m = /^([a-z]{3,})\d+$/.exec(w);                // "NBA04" is found under "nba" too
      if (m) put(ix.words, m[1], e);
    });
    put(ix.bare, e.bare, e);
    if (e.uk !== e.bare) put(ix.bare, e.uk, e);
    put(ix.first, e.bare.split(' ')[0], e);
    if (e.uk !== e.bare) put(ix.first, e.uk.split(' ')[0], e);
    ix.count++;
  }

  /** The names of a catalogue, read in one go (`atOnce`) or a slice at a time so keys are never held up. */
  function buildIndex(live, cats, atOnce, then) {
    var ix = newIndex(live, cats), adult = {}, cq = {}, i = 0;
    arr(cats).forEach(function (c) { if (ADULT.test(str(c.category_name))) adult[c.category_id] = true; cq[c.category_id] = quality(str(c.category_name)); });
    function slice() {
      var t = performance.now();
      while (i < live.length && (atOnce || performance.now() - t < 12)) { for (var k = 0; k < 40 && i < live.length; k++) indexOne(ix, live[i++], cq, adult); }
      if (i < live.length) { setTimeout(slice, 8); return; }
      ix.done = true;
      if (then) then(ix);
    }
    slice();
    return ix;
  }

  var index = null, builds = 0;

  /** The index of the catalogue in use; null while it is being read (screens are told when it is there). */
  function channels() {
    var d = Stage.data();
    if (!index || index.live !== d.live) {
      builds++;
      index = buildIndex(d.live || [], d.liveCats || [], (d.live || []).length < 300, function (ix) { if (index === ix || !index) { places = {}; changed(); } });
      places = {};
    }
    return index.done ? index : null;
  }

  // ---- which channel carries a game ------------------------------------------------------------------------

  /** Streaming services, by how ESPN writes them: a game there is on no channel of its own. */
  var APPS = [['prime video', 'Prime Video'], ['amazon prime', 'Prime Video'], ['netflix', 'Netflix'], ['peacock', 'Peacock'], ['paramount+', 'Paramount+'], ['espn+', 'ESPN+'], ['secn+', 'ESPN+'],
    ['accnx', 'ESPN+'], ['espn unlimited', 'ESPN'], ['espn app', 'ESPN'], ['apple tv', 'Apple TV'], ['mls season pass', 'Apple TV'], ['disney+', 'Disney+'], ['hulu', 'Hulu'], ['youtube tv', 'YouTube TV'],
    ['youtube', 'YouTube'], ['dazn', 'DAZN'], ['hbo max', 'HBO Max'], ['max', 'HBO Max'], ['fox one', 'Fox One'], ['fubo', 'Fubo'], ['nba league pass', 'NBA League Pass'], ['nfl+', 'NFL+'], ['victory+', 'Victory+']];

  function appOf(on) {
    var low = on.toLowerCase();
    for (var i = 0; i < APPS.length; i++) if (low.indexOf(APPS[i][0]) === 0 && !(APPS[i][0] === 'max' && low !== 'max')) return APPS[i][1];
    return '';
  }

  /** The names a broadcaster goes by in providers' lists, for the ones ESPN writes differently. */
  var SPORTSNET = ['sportsnet one', 'sportsnet ontario', 'sportsnet', 'sportsnet 360', 'sportsnet east', 'sportsnet west', 'sportsnet pacific'];
  var ALIASES = {
    'usa net': ['usa network', 'usa'], 'usa network': ['usa network', 'usa'], 'fs1': ['fs1', 'fox sports 1'], 'fs2': ['fs2', 'fox sports 2'],
    'cbssn': ['cbs sports network', 'cbssn', 'cbs sports'], 'secn': ['sec network', 'secn'], 'sec network': ['sec network', 'secn'], 'accn': ['acc network', 'accn'], 'acc network': ['acc network', 'accn'],
    'btn': ['big ten network', 'btn'], 'big ten network': ['big ten network', 'btn'], 'nfl net': ['nfl network'], 'nfl network': ['nfl network'], 'espn2': ['espn 2', 'espn2'],
    'espnu': ['espnu', 'espn u'], 'espnews': ['espnews', 'espn news'], 'trutv': ['trutv', 'tru tv'], 'tele': ['telemundo'], 'bein sports': ['bein sports', 'bein sports usa'],
    'bein sports usa': ['bein sports', 'bein sports usa'], 'unimás': ['unimas'], 'tnt': ['tnt', 'tnt usa'], 'sn': SPORTSNET, 'sportsnet': SPORTSNET, 'sn1': SPORTSNET, 'sn now': SPORTSNET, 'sn360': ['sportsnet 360'],
    'tsn': ['tsn1', 'tsn 1', 'tsn4', 'tsn 4', 'tsn5', 'tsn 5', 'tsn2', 'tsn 2', 'tsn3', 'tsn 3', 'tsn'], 'schn': ['space city home network', 'space city'], 'space city home network': ['space city home network', 'space city']
  };
  function aliases(on) { var n = on.toLowerCase().trim(); return ALIASES[n] || [n]; }

  /*
   * ESPN names only American broadcasters. In Britain and Ireland a league is on the channels below (2026-27), so
   * they are offered after anything that surely carries the game, and marked as a likely place, not a certain one.
   */
  var UK_SKY = ['sky sports main event', 'sky sports premier league', 'tnt sports 1', 'tnt sports 2', 'sky sports football'];
  var UK_TNT = ['tnt sports 1', 'tnt sports 2', 'tnt sports 3', 'tnt sports 4'];
  var USUAL_UK = { 'soccer/eng.1': UK_SKY, 'soccer/uefa.champions': UK_TNT, 'soccer/uefa.europa': UK_TNT, 'soccer/uefa.europa.conf': UK_TNT, 'soccer/eng.fa': UK_TNT,
    'soccer/eng.league_cup': ['sky sports main event', 'sky sports football'], 'soccer/sco.1': ['sky sports main event', 'sky sports football'], 'soccer/esp.1': ['premier sports 1', 'premier sports 2'],
    'football/nfl': ['sky sports nfl'] };

  function usual(path) { return /^(GB|IE)$/.test(Profile.country()) ? USUAL_UK[path] || [] : []; }

  /*
   * A local station's call sign after its network's name ("FOX WNYW New York"): four letters starting with W or K.
   * Any four letters once passed, so "FOX News Channel" counted as a local FOX and a game could open the news.
   */
  var STATION = /^(\d+.*|\(.*|(?!kids\b)[wk][a-z]{3}\b.*|(new york|los angeles|chicago|nashville|boston|philadelphia|washington|atlanta|dallas|miami).*)$/;
  var IN_US = /\b(us|usa)\b/, NOT_US = /\b(uk|ca|mx|au|nz|ar|br|es|latino|latam|deportes|español|espanol|africa|india|in|caribbean|asia)\b/;
  var IN_UK = /\b(uk|gb)\b/, NOT_UK = /\b(us|usa|ca|mx|au|nz|ar|br|es|de|fr|it|pt|nl|tr|ro|gr|latino|latam|deportes|africa|india|in|caribbean|asia|arabia|mena)\b/;

  /** How well a channel's name is a broadcaster's: the name itself best, a local station next; -1 if it is not it. */
  function score(e, alias, uk) {
    var b = uk ? e.uk : e.bare, s;
    if (b === alias) s = 100;
    else if (!uk && b.indexOf(alias + ' ') === 0 && STATION.test(b.slice(alias.length + 1))) s = 70;
    else return -1;
    if ((uk ? IN_UK : IN_US).test(e.raw)) s += 10;
    if ((uk ? NOT_UK : NOT_US).test(e.raw)) s -= 40;
    if (e.q === 1 || e.q === 2) s += 2;
    if (e.q === 3) s -= 3;                                 // HD before its 4K copy, which is often a part-time feed
    return s;
  }

  /** Channels of a broadcaster, best first: [entry, score]. */
  function network(ix, alias, uk) {
    var out = [];
    (uk ? ix.bare[alias] || [] : ix.first[alias.split(' ')[0]] || []).forEach(function (e) { var s = score(e, alias, uk); if (s >= 0) out.push([e, s]); });
    return out.sort(function (a, b) { return b[1] - a[1] || (a[0].name < b[0].name ? -1 : 1); });
  }

  /** What British lists and guides call a club, where ESPN's names would miss it. */
  var ALSO = { 'manchester united': ['man utd', 'man united', 'manchester utd'], 'manchester city': ['man city'], 'tottenham hotspur': ['tottenham', 'spurs'], 'wolverhampton wanderers': ['wolves'],
    'nottingham forest': ['nottm forest', 'nottingham forest'], 'newcastle united': ['newcastle utd'], 'leeds united': ['leeds utd'], 'sheffield united': ['sheffield utd', 'sheff utd'], 'sheffield wednesday': ['sheff wed'],
    'queens park rangers': ['qpr'], 'west bromwich albion': ['west brom'], 'paris saint germain': ['psg'], 'internazionale': ['inter milan', 'inter'], 'ac milan': ['milan'], 'bayern munich': ['bayern', 'fc bayern'],
    'borussia dortmund': ['dortmund'], 'borussia monchengladbach': ['gladbach'], 'atletico madrid': ['atletico', 'atl madrid'], 'sporting cp': ['sporting', 'sporting lisbon'], 'fc porto': ['porto'], 'afc bournemouth': ['bournemouth'],
    'brighton & hove albion': ['brighton'], 'los angeles lakers': ['la lakers'], 'la clippers': ['los angeles clippers'], 'philadelphia 76ers': ['sixers'] };

  function clean(s) { return fold(s).replace(/[^a-z0-9& ]+/g, ' ').replace(/\s+/g, ' ').trim(); }

  function words(list) {
    var out = [];
    list.forEach(function (s) { var w = clean(s); if (w.length >= 3 && out.indexOf(w) < 0) out.push(w); });
    return out;
  }

  /** The names a team goes by: its own, and the looser ones (city, nickname) that another team can share. */
  function names(t) {
    if (t._names && t._names.of === t.name + t.full) return t._names;
    var own = words([t.nick, t.name, t.full].concat(ALSO[clean(t.full)] || []));
    return (t._names = { of: t.name + t.full, own: own, all: words(own.concat([t.place, t.also])) });
  }

  function hasAny(pad, list) { for (var i = 0; i < list.length; i++) if (pad.indexOf(' ' + list[i] + ' ') >= 0) return true; return false; }

  /** How well a name names both teams: 2 each by its own name, 1 when one only by its city or nickname, 0 not both. */
  function fitsPad(pad, away, home) {
    var a = names(away), b = names(home);
    var x = hasAny(pad, a.own) ? 2 : hasAny(pad, a.all) ? 1 : 0, y = x && (hasAny(pad, b.own) ? 2 : hasAny(pad, b.all) ? 1 : 0);
    return Math.min(x, y);
  }
  function fits(name, away, home) { return fitsPad(spaced(name), away, home); }

  var WHEN = /(20\d\d)-(\d\d)-(\d\d)[ T](\d\d):(\d\d)/;
  /** A date in a channel's name written some other way: "Oct 24", "Nov. 3", "11.15", "12/01". */
  var OTHER_DATE = /\b(jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\.?\s+(\d{1,2})\b|\b(\d{1,2})(?:st|nd|rd|th)?\s+(jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\b|\b(\d{1,2})[.\/](\d{1,2})\b/i;
  var MONTHS = ['jan', 'feb', 'mar', 'apr', 'may', 'jun', 'jul', 'aug', 'sep', 'oct', 'nov', 'dec'];

  function whenIn(name) { var m = WHEN.exec(name); return m ? etTime(+m[1], +m[2], +m[3], +m[4], +m[5]) : 0; }

  /** Whether a date written that other way is another day's: "Oct 24" on a game of 24 October is not. */
  function otherDay(name, start) {
    var m = OTHER_DATE.exec(name);
    if (!m) return false;
    var ways = m[1] ? [[MONTHS.indexOf(m[1].slice(0, 3).toLowerCase()) + 1, +m[2]]] : m[3] ? [[MONTHS.indexOf(m[4].slice(0, 3).toLowerCase()) + 1, +m[3]]] : [[+m[5], +m[6]], [+m[6], +m[5]]];
    var e = etParts(start), l = new Date(start);
    return !ways.some(function (w) { return (w[0] === +e.month && w[1] === +e.day) || (w[0] === l.getMonth() + 1 && w[1] === l.getDate()); });
  }

  /** A game channel dated `off` ms from the start: a day and a half when it names both teams, else three hours. */
  function eventNear(fit, off) { return Math.abs(off) < (fit === 2 ? 36 : 3) * HOUR; }

  /** Channels whose names hold one of these phrases, by the rarest word of each: never a walk through the whole list. */
  function holding(ix, phrases) {
    var seen = {}, out = [];
    phrases.forEach(function (p) {
      var best = null;
      p.split(' ').forEach(function (w) { var l = ix.words[w] || []; if (!best || l.length < best.length) best = l; });
      (best || []).forEach(function (e) { if (!seen[e.id]) { seen[e.id] = true; out.push(e); } });
    });
    return out;
  }

  var NOT_THE_GAME = /\b(replay|highlights|classic|full match|preview|review)\b/, OTHERS = /\b(women|womens|wsl|ladies|u18|u19|u21|u23)\b/;

  /** Channels made for this very game ("NBA 02 | Nuggets vs Jazz (2026-10-04 19:00)"), best first: [entry, fit]. */
  function eventChannels(ix, g) {
    var a = names(g.away), b = names(g.home), exact = [], loose = [], undated = [];
    if (!a.all.length || !b.all.length) return [];
    holding(ix, b.all).forEach(function (e) {
      var fit = fitsPad(e.pad, g.away, g.home);
      if (!fit || NOT_THE_GAME.test(e.pad) || (OTHERS.test(e.pad) && !/women|wnba|\.w\./.test(g.path))) return;
      var t = whenIn(e.name);
      if (!t) {
        // No date: taken only when both teams are named, and never with another day's date written some other way.
        if (fit === 2 && !otherDay(e.name, g.start)) undated.push([e, 2, e.q === 3 ? 1 : 0]);
        return;
      }
      if (!eventNear(fit, t - g.start)) return;
      (fit === 2 ? exact : loose).push([e, fit, Math.abs(t - g.start)]);      // nearest first: a list can still hold yesterday's
    });
    var near = function (x, y) { return x[2] - y[2]; };
    return exact.sort(near).concat(loose.sort(near), undated.sort(near));
  }

  /** The word a provider files a league's channels under ("NBA 04 | ..."); '' for leagues without such channels. */
  function leagueWord(path) { return { 'basketball/nba': 'NBA', 'hockey/nhl': 'NHL', 'football/nfl': 'NFL', 'baseball/mlb': 'MLB', 'basketball/wnba': 'WNBA' }[path] || ''; }

  /**
   * Where a league channel goes, or -1 to leave it out: the provider's live game channels, then the league's own
   * network, then others with the word, last the event slots, whose names may be weeks old. 2098 is an empty slot.
   */
  function leagueRank(name, word) {
    var n = name.toLowerCase(), w = word.toLowerCase();
    if (n.indexOf('====') >= 0 || n.indexOf('2098-') >= 0) return -1;
    if (/\b(game|league pass|pass)\s*\d+/.test(n)) return 0;
    if (new RegExp('\\b' + w + '\\s*(tv|network)\\b').test(n)) return /^\s*(us|usa)\b/.test(n) ? 1 : 2;
    return WHEN.test(name) || OTHER_DATE.test(name) ? 4 : 3;
  }

  function leagueNumber(name) { var m = /(?:game|pass|\(?[a-z]{3,4})\s*(\d{1,3})/i.exec(name); return m ? +m[1] : 999; }

  function leagueChannels(ix, word) {
    var lists = ix.leagues || (ix.leagues = {});
    if (lists[word]) return lists[word];
    return (lists[word] = (ix.words[word.toLowerCase()] || []).map(function (e) { return [e, leagueRank(e.name, word), leagueNumber(e.name)]; }).filter(function (x) { return x[1] >= 0; })
      .sort(function (a, b) { return a[1] - b[1] || a[2] - b[2] || (a[0].name < b[0].name ? -1 : 1); }).map(function (x) { return x[0]; }));
  }

  // ---- Formula 1 ----

  var F1_CHANNELS = ['sky sports f1', 'sky f1', 'f1 tv', 'dazn f1', 'f1'];

  function raceScore(e, alias) {
    if (WHEN.test(e.name)) return -1;                    // a channel for one session
    var b = e.uk, s;
    if (b === alias) s = 100;
    else if (b.indexOf(alias + ' ') === 0 && !/\b(replay|highlights|onboard|kids|vod)\b/.test(b.slice(alias.length))) s = 70;
    else return -1;
    return s + (e.q === 1 || e.q === 2 ? 2 : e.q === 3 ? -3 : 0);
  }

  /** Whether a name is for another session: the race never takes the qualifying channel, practice only practice. */
  function namesOtherSession(pad, session) {
    var practice = / (fp1|fp2|fp3|practice|p1|p2|p3) /.test(pad), sprint = pad.indexOf(' sprint ') >= 0, qual = / (qualifying|quali|shootout) /.test(pad);
    if (session === 'practice') return !practice;
    if (practice) return true;
    if (session === 'race') return sprint || qual;
    if (session === 'qualifying') return sprint || !qual;
    if (session === 'sprint') return !sprint || qual;
    return !sprint || !qual;
  }

  function raceChannels(ix, g) {
    var place = words([g.away.nick, g.home.nick, g.away.name.replace(/\s*grand prix\s*/i, ' ')]), n = g.home.name.toLowerCase(), out = [], seen = {};
    var session = /^practice/.test(n) ? 'practice' : /sprint/.test(n) ? (/qualifying/.test(n) ? 'sprint q' : 'sprint') : /^qual/.test(n) ? 'qualifying' : 'race';
    var made = holding(ix, ['grand prix', 'formula 1', 'f1']).map(function (e) {
      var t = whenIn(e.name);
      if (!t || !hasAny(e.pad, place) || namesOtherSession(e.pad, session) || Math.abs(t - g.start) >= 36 * HOUR) return null;
      return [e, (e.pad.indexOf(' ' + session) >= 0 ? 10 : 0) - Math.floor(Math.abs(t - g.start) / HOUR)];
    }).filter(Boolean).sort(function (a, b) { return b[1] - a[1]; });
    function add(e, kind) { if (!seen[e.id]) { seen[e.id] = true; out.push({ e: e, kind: kind }); } }
    made.forEach(function (x) { add(x[0], 'game'); });
    F1_CHANNELS.forEach(function (alias) {
      (ix.first[alias.split(' ')[0]] || []).map(function (e) { return [e, raceScore(e, alias)]; }).filter(function (x) { return x[1] >= 0; })
        .sort(function (a, b) { return b[1] - a[1]; }).forEach(function (x) { add(x[0], 'network'); });
    });
    return out;
  }

  // ---- all of it together ----

  /**
   * The channels to try for a game, best first, each {e, kind, on}: 'game' (named for it), 'network' (a broadcaster
   * ESPN lists), 'usual' (where the league is in this country), 'league' (the provider's channels for the league).
   * A channel naming both teams beats the network's: a local station of a regional game often shows another one.
   */
  function match(ix, g) {
    var out = [], seen = {}, service = '';
    function add(e, kind, on) { if (!seen[e.id]) { seen[e.id] = true; out.push({ e: e, kind: kind, on: on || '' }); } }
    g.on.forEach(function (on) { service = service || appOf(on); });
    if (g.race) return { app: service, list: raceChannels(ix, g) };
    var nets = [];
    g.on.forEach(function (on) {
      if (appOf(on)) return;
      aliases(on).forEach(function (al) { network(ix, al, false).forEach(function (x) { nets.push([x[0], x[1], on]); }); });
    });
    nets.sort(function (a, b) { return b[1] - a[1]; });
    var events = eventChannels(ix, g), top = events[0];
    var first = top && (!nets.length || service || top[1] === 2);
    events.forEach(function (x) { if (x[1] === 2 || first) add(x[0], 'game'); });
    // The best network's own copies together, then the other networks'.
    var lead = nets[0] && nets[0][0].bare;
    nets.forEach(function (x) { if (x[0].bare === lead) add(x[0], 'network', x[2]); });
    nets.forEach(function (x) { add(x[0], 'network', x[2]); });
    events.forEach(function (x) { add(x[0], 'game'); });
    usual(g.path).forEach(function (al) { network(ix, al, true).forEach(function (x) { add(x[0], 'usual'); }); });
    var word = leagueWord(g.path);
    if (word) leagueChannels(ix, word).slice(0, 80).forEach(function (e) { add(e, 'league', word); });
    return { app: service, list: out };
  }

  var places = {};

  /** The channels for a game, worked out once per game and catalogue; g.place is null until the names are read. */
  function placeOf(g) {
    if (g.state === 'off') return (g.place = { app: '', list: [] });
    var ix = channels();
    if (!ix) return (g.place = null);
    var key = g.id + '|' + g.on + '|' + g.start + '|' + Profile.country();
    return (g.place = places[key] || (places[key] = match(ix, g)));
  }

  /** The best channel that is surely for this game; null when there are only likely ones. */
  function sure(g) { var x = g.place && g.place.list[0]; return x && (x.kind === 'game' || x.kind === 'network' || x.hit) ? x : null; }

  /** Channels Up/Down moves through: those for the game, else with the league's own when there are fewer than two. */
  function queue(g) {
    var all = g.place ? g.place.list : [], mine = all.filter(function (x) { return x.kind !== 'league'; });
    return mine.length < 2 ? all : mine;
  }

  /** A channel's name without the date a provider puts after a game's ("(2026-12-26 10:00)"), New York time at that. */
  function tidyName(n) { return n.replace(/\s*\(?20\d\d-\d\d-\d\d[ T]\d\d:\d\d(:\d\d)?\)?\s*$/, '') || n; }

  function whereWords(g) {
    if (g.done) return '';
    if (!g.place) return 'Looking through your channels…';
    var s = sure(g), likely = g.place.list[0];
    if (s) return tidyName(s.e.name);
    if (likely && likely.kind === 'usual') return 'Often on ' + tidyName(likely.e.name);
    if (g.place.app) return 'On ' + g.place.app + (likely ? '. ' + likely.on + ' channels to try' : ', not in your channels');
    if (likely) return likely.on + ' channels to try';
    return g.on.length ? 'On ' + g.on[0] + ', not in your channels' : 'No channel found yet';
  }

  // ---- what is on a channel now (the provider's own guide) ------------------------------------------------

  var epg = {};

  /** The guide of up to eight likely channels: the one whose programme names both teams goes first. */
  function askGuide(g) {
    if (!g.place) return Promise.resolve();
    var list = g.place.list.slice(0, 8), i = 0;
    function next() {
      if (i >= list.length) return Promise.resolve();
      var x = list[i++], have = epg[x.e.id];
      if (have && now() - have.at < 5 * MIN) { note(x, have.now); return next(); }
      return Xtream.shortEpg(x.e.c.stream_id).then(function (r) {
        var l = arr(r && r.epg_listings)[0];
        epg[x.e.id] = { at: now(), now: l ? Xtream.unb64(l.title) : '' };
        note(x, epg[x.e.id].now);
      }).catch(function () { epg[x.e.id] = { at: now(), now: '' }; }).then(next);
    }
    function note(x, title) { x.now = title; x.hit = !!title && g.playing && (g.race ? /\b(f1|formula 1|grand prix)\b/i.test(title) : fits(title, g.away, g.home) > 0); }
    return Promise.all([next(), next(), next()]).then(function () {
      var l = g.place.list, hits = l.filter(function (x) { return x.hit; });
      if (hits.length) g.place.list = hits.concat(l.filter(function (x) { return !x.hit; }));
    });
  }

  // ---- OK on a game -----------------------------------------------------------------------------------------

  var app = document.getElementById('app'), looking = 0;

  /** Plays the channels of a game, from the one at `at`: Up and Down then try the others. */
  function play(g, list, at) {
    var chans = list.map(function (x) { return x.e.c; }), c = chans[at || 0];
    Stage.play({ kind: 'live', id: c.stream_id, name: c.name, sub: gameName(g), list: chans, index: at || 0 });
  }

  function watch(g) {
    if (!g.place) { toast('Still reading your channel list. Try again in a moment.'); return; }
    var list = queue(g);
    if (!list.length) { toast(whereMissing(g), 4500); return; }
    if (sure(g)) { play(g, list, 0); return; }
    // Only likely channels: the provider's guide may say which. A little while at most, then the likeliest one.
    var asked = ++looking, at = Nav.current(), over = false;
    toast('Looking for the channel showing it…', 2500);
    function start() {
      if (over) return;
      over = true;
      if (asked !== looking || Nav.current() !== at || Player.open()) return;       // the viewer has moved on
      play(g, queue(g), 0);
      if (!sure(g)) toast('Not sure which channel has this one. Up / Down tries the next.', 6000);
    }
    askGuide(g).then(start, start);
    setTimeout(start, 2500);
  }

  function whereMissing(g) {
    if (g.place && g.place.app) return 'This is on ' + g.place.app + '. None of your channels has it.';
    return g.on.length ? 'None of your channels has it (on ' + g.on.slice(0, 3).join(', ') + ')' : 'No channel listed for this game yet';
  }

  function press(g) {
    g = find(g.id) || g;
    if (g.playing) watch(g);
    else if (g.state === 'pre') {
      var on = toggleTrack(g);
      toast(on ? 'Tracking ' + gameName(g) + '. You\'ll see a notice when it starts.' : 'No longer tracking ' + gameName(g), 3500);
    } else openGame(g);
  }

  function openGame(g) { Stage.go(function () { gamePage(g); }); }

  // ---- pieces of the screens ------------------------------------------------------------------------------

  /** A row (in the tab) or a tile (on Home) for a game. `el._put(g)` writes what changes without drawing it again. */
  function gameBox(g, tile) {
    var el = h('div', tile ? 'tile sp-tile' : 'sp-row'), st = h('div', 'sp-when'), a = h('div', 'sp-state'), b = h('div', 'sp-clock');
    st.appendChild(a); st.appendChild(b);
    if (tile) { var lg = h('div', 'sp-league', g.league); st.appendChild(lg); }
    el.appendChild(st);
    var mid = h('div', 'sp-teams'), lines = [];
    if (g.race) {
      var r = h('div', 'sp-team');
      r.appendChild(UI.art(leagueLogo(F1), 'sp-logo', 'F1'));
      r.appendChild(h('div', 'sp-name', g.away.name));
      mid.appendChild(r);
      mid.appendChild(h('div', 'sp-session', g.home.name));
    } else sides(g).forEach(function (t) {
      var line = h('div', 'sp-team');
      line.appendChild(UI.art(logos(t.logo), 'sp-logo', (t.abbr || t.name).slice(0, 3)));
      var n = h('div', 'sp-name', t.name), s = h('div', 'sp-score');
      line.appendChild(n); line.appendChild(s);
      mid.appendChild(line);
      lines.push([line, n, s]);
    });
    el.appendChild(mid);
    var w = h('div', 'sp-where'), w1 = h('div', 'sp-ch'), w2 = h('div', 'sp-hint');
    w.appendChild(w1); w.appendChild(w2);
    el.appendChild(w);
    el.dataset.id = 'game:' + g.id;
    function set(e, t) { if (e.textContent !== t) e.textContent = t; }
    el._put = function (g) {
      var t = when(g), show = scored(g), s = sides(g);
      set(a, t[0]); set(b, t[1]);
      el.classList.toggle('live', g.playing && !g.stale);
      el.classList.toggle('over', g.done || g.state === 'off');
      lines.forEach(function (l, i) {
        set(l[1], (s[i].rank < 26 && /college/.test(g.path) ? s[i].rank + ' ' : '') + s[i].name + (s[i].fav ? ' ★' : ''));
        set(l[2], show ? s[i].score + (s[i].shootout ? ' (' + s[i].shootout + ')' : '') : '');
        l[0].classList.toggle('lost', show && g.done && Number(s[i].score) < Number(s[1 - i].score));
      });
      set(w1, whereWords(g));
      w1.classList.toggle('maybe', !g.done && !sure(g));
      var more = queue(g).length - 1;
      set(w2, g.tracked && !g.done ? (g.playing ? 'Tracked' : 'Tracking. You\'ll get a notice') : g.playing ? (more > 0 ? more + ' more to try' : '') : g.state === 'pre' ? 'OK tracks it' : g.done ? (hideScores() ? '' : g.note) || 'OK for details' : '');
      w2.classList.toggle('tracking', !!g.tracked && !g.done);
    };
    el._put(g);
    return Nav.make(el, function () { press(g); });
  }

  /** On now, then still to come by start, then finished, the latest first. */
  function rank(g) { return g.playing ? 0 : g.done || g.state === 'off' ? 2 : 1; }
  function sortTime(g) { return g.timeTbd ? g.start + DAY - 1 : g.start; }
  function inOrder(a, b) { var x = rank(a), y = rank(b); return x - y || (x === 2 ? b.start - a.start : sortTime(a) - sortTime(b)) || (a.id < b.id ? -1 : 1); }

  /** Grouped by league: one with a game on comes first, then the one whose next game is soonest. */
  function byLeague(list) {
    var by = {}, out = [];
    list.forEach(function (g) { if (!by[g.path]) { by[g.path] = { path: g.path, name: g.league, games: [] }; out.push(by[g.path]); } by[g.path].games.push(g); });
    out.forEach(function (l) { l.games.sort(inOrder); });
    return out.sort(function (a, b) { return inOrder(a.games[0], b.games[0]); });
  }

  function mineFirst(list) { return list.slice().sort(function (a, b) { return (b.fav || b.tracked ? 1 : 0) - (a.fav || a.tracked ? 1 : 0) || inOrder(a, b); }); }

  /** Followed teams' and tracked games: on now, finished today, or within the week. */
  function yours() {
    return allGames().filter(function (g) {
      return (g.fav || g.tracked) && (g.playing || (g.done && g.start >= dayStart()) || (g.state === 'pre' && g.start > now() - LATE_PRE_MS && g.start < now() + 7 * DAY));
    }).sort(inOrder);
  }

  function liveNow() { return allGames().filter(function (g) { return g.playing; }); }

  // ---- the tab -----------------------------------------------------------------------------------------------

  var view = '', screen = null, MOST = 40;                 // screen: {el, put()} the sports screen in front

  /** Match day: today's games by kick-off, what is on first; on a day without any, the next day's. */
  function matchDay() {
    var all = allGames(), today = all.filter(function (g) { return g.playing || dayOf(g) === 0; }), out = [], by = {}, head = '';
    if (!today.length) {
      var next = all.filter(function (g) { return g.state === 'pre' && g.start > now(); }).sort(inOrder)[0];
      if (!next) return [];
      today = all.filter(function (g) { return g.state === 'pre' && dayOf(g) === dayOf(next); });
      head = dayHead(next) + '  ·  ';
    }
    today.sort(function (a, b) { return rank(a) - rank(b) || (rank(a) === 2 ? b.start - a.start : sortTime(a) - sortTime(b)) || (b.fav ? 1 : 0) - (a.fav ? 1 : 0); }).forEach(function (g) {
      var k = g.playing ? 'On now' : rank(g) === 2 ? 'Finished' : head + (g.timeTbd ? 'Time to be confirmed' : time(g.start));
      if (!by[k]) { by[k] = { path: '', name: k, games: [] }; out.push(by[k]); }
      by[k].games.push(g);
    });
    return out;
  }

  // ---- tables and top scorers ---------------------------------------------------------------------------------

  var kept6 = {}, tableOf = '';
  function sixHours(url, make) {
    var k = kept6[url];
    if (k && now() - k.at < 6 * HOUR) return Promise.resolve(k.v);
    return fetchJson(url).then(function (r) { var v = make(r); kept6[url] = { at: now(), v: v }; return v; });
  }
  function hasTable(path) { return /^soccer\//.test(path) && !/\.(fa|league_cup)$|fifa\.world/.test(path); }
  function stat(e, n) { var s = arr(e.stats).filter(function (x) { return x.name === n; })[0]; return s ? str(s.displayValue) : ''; }
  function readTable(r) {
    return arr(r.children).map(function (c) { return { name: str(c.name), rows: arr(c.standings && c.standings.entries).map(function (e) {
      var t = e.team || {}, l = arr(t.logos)[0];
      return { id: str(t.id), name: str(t.shortDisplayName || t.displayName), full: str(t.displayName), logo: l ? str(l.href) : '', n: Number(stat(e, 'rank')) || 0, p: stat(e, 'gamesPlayed'), w: stat(e, 'wins'), d: stat(e, 'ties'), l: stat(e, 'losses'), gd: stat(e, 'pointDifferential'), pts: stat(e, 'points'), mark: e.note ? str(e.note.color) : '', why: e.note ? str(e.note.description) : '' };
    }).sort(function (a, b) { return a.n - b.n; }) }; }).filter(function (t) { return t.rows.length; });
  }
  function readScorers(r) {
    var out = {};
    arr(r.stats).forEach(function (c) {
      out[c.name] = arr(c.leaders).slice(0, 10).map(function (l) { var a = l.athlete || {}, m = /(\d+)\s*$/.exec(str(l.displayValue)); return { name: str(a.displayName), team: str((a.team || {}).shortDisplayName || (a.team || {}).displayName), n: m ? m[1] : str(l.value) }; });
    });
    return out;
  }

  function tables(wrap) {
    var ls = leagues().filter(hasTable), bar = h('div', 'tools'), cols = h('div', 'sp-tables'), left = h('div', 'sp-table'), right = h('div', 'sp-scorers');
    if (ls.indexOf(tableOf) < 0) tableOf = ls[0];
    ls.forEach(function (p) { var c = Nav.make(h('div', 'chip' + (p === tableOf ? ' current' : ''), leagueName(p)), function () { tableOf = p; draw(); Nav.focus(app.querySelector('.sp-list .chip.current')); }); bar.appendChild(c); });
    wrap.appendChild(bar); cols.appendChild(left); cols.appendChild(right); wrap.appendChild(cols);
    left.appendChild(h('div', 'empty', 'Getting the table…'));
    var path = tableOf;
    sixHours(TABLES + path + '/standings', readTable).then(function (ts) {
      if (!left.isConnected || path !== tableOf) return;
      left.innerHTML = '';
      if (!ts.length) { left.appendChild(h('div', 'empty', 'No table for this one yet.')); return; }
      ts.forEach(function (t) {
        if (ts.length > 1) left.appendChild(h('div', 'row-title', t.name));
        function line(cells, cls) { var r = h('div', 'sp-trow' + (cls ? ' ' + cls : '')); cells.forEach(function (c, i) { r.appendChild(typeof c === 'string' ? h('div', 'c' + i, c) : c); }); return r; }
        left.appendChild(line(['', h('div', 'c1'), 'P', 'W', 'D', 'L', 'GD', 'Pts'], 'head'));
        t.rows.forEach(function (x) {
          var n = h('div', 'c1'); n.appendChild(UI.art(logos(x.logo), 'sp-logo', x.name.slice(0, 3))); n.appendChild(h('span', '', x.name + (follows(path, x.id) ? ' ★' : '')));
          var r = line([String(x.n), n, x.p, x.w, x.d, x.l, x.gd, x.pts], follows(path, x.id) ? 'mine' : '');
          if (x.mark) r.style.borderLeftColor = x.mark;
          r.dataset.id = 'club:' + x.id;
          left.appendChild(Nav.make(r, function () { var on = toggleTeam({ path: path, id: x.id, name: x.full, logo: x.logo }); toast(follows(path, x.id) ? 'Following ' + x.name : 'No longer following ' + x.name); n.lastChild.textContent = x.name + (follows(path, x.id) ? ' ★' : ''); r.classList.toggle('mine', follows(path, x.id)); return on; }));
        });
      });
      var seen = {}, key = h('div', 'sp-key');
      ts[0].rows.forEach(function (x) { if (x.why && !seen[x.why]) { seen[x.why] = 1; var k = h('span', '', x.why); k.style.borderColor = x.mark; key.appendChild(k); } });
      left.appendChild(key);
      Stage.settle();
    }).catch(function () { if (left.isConnected && path === tableOf) { left.innerHTML = ''; left.appendChild(h('div', 'empty', 'The table isn\'t available right now.')); } });
    sixHours(BASE + path + '/statistics', readScorers).then(function (s) {
      if (!right.isConnected || path !== tableOf) return;
      [['goalsLeaders', 'Top scorers'], ['assistsLeaders', 'Most assists']].forEach(function (k) {
        if (!s[k[0]] || !s[k[0]].length) return;
        right.appendChild(h('div', 'row-title', k[1]));
        s[k[0]].forEach(function (p, i) { var r = h('div', 'sp-prow'); r.appendChild(h('div', 'pn', String(i + 1))); var w = h('div', 'pw'); w.appendChild(h('div', '', p.name)); w.appendChild(h('div', 'pt', p.team)); r.appendChild(w); r.appendChild(h('div', 'pg', p.n)); right.appendChild(r); });
      });
    }).catch(function () { });
  }

  // ---- from the kick-off ----------------------------------------------------------------------------------------

  /** A game's channel that keeps its programmes, long enough back for this game; or null. */
  function archive(g) {
    if (g.state === 'pre' || g.state === 'off' || typeof Guide === 'undefined' || now() - g.start < 4 * MIN) return null;
    if (!g.place) placeOf(g);
    return queue(g).filter(function (x) { return Number(x.e.c.tv_archive) === 1 && now() - g.start < (Number(x.e.c.tv_archive_duration) || 1) * DAY; })[0] || null;
  }
  function fromKickOff(g) {
    var x = archive(g);
    if (!x) { toast('None of this game\'s channels keeps its programmes'); return; }
    var length = soccer(g) ? 135 * MIN : 4 * HOUR;
    Guide.catchupItem(x.e.c, { start: g.start - 2 * MIN, stop: g.done ? g.start + length : Math.min(now(), g.start + length), title: gameName(g) }).then(function (it) {
      if (Player.open()) return;
      Stage.play(it, 0);
      if (g.playing) toast('From the kick-off, up to now', 4000);
    });
  }

  function groupsOf(v) {
    var all = allGames();
    if (v === 'match') return matchDay();
    if (v === 'live') return byLeague(liveNow());
    if (v === 'today') return byLeague(all.filter(function (g) { return g.playing || dayOf(g) === 0; }));
    if (v === 'tomorrow') return byLeague(all.filter(function (g) { return !g.playing && dayOf(g) === 1; }));
    if (v === 'yours') { var y = yours(); return y.length ? [{ path: '', name: 'Your teams and tracked games', games: y }] : []; }
    // A league: what is on, then day by day, then what is over.
    var out = [], days = {};
    all.concat(extra(v)).filter(function (g) { return g.path === v; }).sort(inOrder).forEach(function (g) {
      var k = g.playing ? 'On now' : rank(g) === 2 ? 'Finished' : dayHead(g);
      if (!days[k]) { days[k] = { path: '', name: k, games: [] }; out.push(days[k]); }
      if (days[k].games.indexOf(g) < 0) days[k].games.push(g);
    });
    return out;
  }

  function dayHead(g) { var d = dayOf(g); return d === 0 ? 'Today' : d === 1 ? 'Tomorrow' : new Date(g.start).toLocaleDateString([], { weekday: 'long', day: 'numeric', month: 'long' }); }

  /** A league's further games, from the boards only its own list asks for. */
  function extra(path) {
    var have = {}, out = [];
    allGames().forEach(function (g) { have[g.id] = true; });
    Object.keys(far).forEach(function (k) {
      if (k.indexOf(path + '|') === 0) far[k].games.forEach(function (g) { if (!have[g.id]) { have[g.id] = true; g.tracked = isTracked(g.id); placeOf(g); out.push(g); } });
    });
    return out;
  }

  var far = {};
  function loadLeague(path) {
    if (path === F1) return board(F1, '');
    var asks = [''].concat([2, 3, 4, 5, 6].map(boardDay));
    return Promise.all(asks.map(function (d) {
      return read(far, path + '|' + d, BASE + path + '/scoreboard' + (d ? '?dates=' + d : ''), function (root) {
        return arr(root.events).map(function (e) { try { return game(path, e); } catch (x) { return null; } }).filter(Boolean);
      });
    }));
  }

  function draw() {
    var f = Stage.frame('sports');
    f.body.classList.add('fixed');
    if (!view) view = 'match';
    var chips = h('div', 'chips'), wrap = h('div', 'grid-wrap sp-list');
    var defs = [['match', 'Match day'], ['live', 'Live now'], ['tomorrow', 'Tomorrow'], ['yours', 'Yours']].concat(leagues().some(hasTable) ? [['table', 'Tables']] : []).concat([['choose', 'Leagues & teams']]).concat(leagues().map(function (p) { return [p, leagueName(p)]; }));
    if (!defs.some(function (d) { return d[0] === view; })) view = 'match';
    var mine = null;
    defs.forEach(function (d) {
      var c = Nav.make(h('div', 'chip' + (d[0] === view ? ' current' : ''), d[1]), function () { chosen = true; view = d[0]; draw(); });
      c.dataset.id = 'chip:' + d[0];
      if (d[0] === view) mine = c;
      chips.appendChild(c);
    });
    f.body.appendChild(chips);
    f.body.appendChild(wrap);
    if (view === 'table') { screen = null; tables(wrap); Nav.screen(app, mine); return; }
    if (view === 'choose') { screen = null; chooser(wrap); Nav.screen(app, mine); return; }
    screen = { el: wrap, put: function () { fillList(wrap, chips); }, tick: function () { if (view.indexOf('/') > 0) loadLeague(view); } };
    Nav.screen(app, mine);
    fillList(wrap, chips);
    load();
    if (view.indexOf('/') > 0) loadLeague(view);
  }

  var chosen = false;                                      // the viewer picked a chip: the tab no longer picks for them

  function offline() { return !lastGood || now() - lastGood > STALE_MS && Object.keys(failedAt).length > 0; }

  /** The list for the chip in front; when only scores changed, they are written into the rows already there. */
  function fillList(wrap, chips) {
    var live = liveNow().length;
    var liveChip = chips.querySelector('[data-id="chip:live"]'), words = 'Live now' + (live ? '  ·  ' + live : '');
    if (liveChip.textContent !== words) liveChip.textContent = words;
    var groups = groupsOf(view), sig = view + '|' + hideScores() + '|' + (offline() && tried) + '|' + tried + '|' + groups.map(function (gr) { return gr.name + ':' + gr.games.slice(0, MOST).map(function (g) { return g.id; }); }).join(';');
    var now_ = {};
    groups.forEach(function (gr) { gr.games.forEach(function (g) { now_['game:' + g.id] = g; }); });
    if (wrap._sig === sig && groups.length) {
      Array.prototype.forEach.call(wrap.querySelectorAll('.sp-row'), function (r) { if (now_[r.dataset.id]) r._put(now_[r.dataset.id]); });
      return;
    }
    wrap._sig = sig;
    var cur = Nav.current(), inside = cur && wrap.contains(cur), id = inside ? cur.dataset.id : '', at = inside ? Array.prototype.indexOf.call(wrap.querySelectorAll('.f'), cur) : -1, top = wrap.scrollTop;
    wrap.innerHTML = '';
    if (offline() && tried) wrap.appendChild(h('div', 'sp-note', groups.length ? 'Scores aren\'t available right now. These are from ' + time(lastGood) + '.' : 'Scores aren\'t available right now. They come back by themselves.'));
    if (!groups.length && !(offline() && tried)) wrap.appendChild(h('div', 'empty', tried ? nothing() : 'Getting the games…'));
    groups.forEach(function (gr) {
      var head = h('div', 'sp-head');
      if (gr.path) head.appendChild(UI.art(leagueLogo(gr.path), 'sp-lglogo', ''));
      head.appendChild(h('div', 'row-title', gr.name));
      wrap.appendChild(head);
      gr.games.slice(0, MOST).forEach(function (g) {
        var line = h('div', 'sp-line');
        line.appendChild(gameBox(g));
        var info = Nav.make(h('div', 'sp-info', 'Details'), function () { openGame(find(g.id) || g); });
        info.dataset.id = 'info:' + g.id;
        line.appendChild(info);
        wrap.appendChild(line);
      });
      if (gr.games.length > MOST) wrap.appendChild(h('div', 'sp-note', (gr.games.length - MOST) + ' more games not shown here'));
    });
    if (inside) {
      var all = Array.prototype.slice.call(wrap.querySelectorAll('.f'));
      wrap.scrollTop = top;
      Nav.focus(all.filter(function (e) { return e.dataset.id === id; })[0] || all[Math.min(at, all.length - 1)] || chips.querySelector('.current'));
    }
    Stage.settle();
  }

  function mark(chips) { Array.prototype.forEach.call(chips.children, function (c) { c.classList.toggle('current', c.dataset.id === 'chip:' + view); if (c.dataset.id === 'chip:' + view && Nav.current() && Nav.current().parentNode === chips) Nav.focus(c); }); }

  function nothing() {
    if (view === 'yours') return 'Follow a team under "Leagues & teams", or press OK on a game that hasn\'t started to track it. Both show up here and on Home.';
    var next = allGames().filter(function (g) { return g.state === 'pre' && g.start > now(); }).sort(inOrder)[0];
    if (view === 'live') return 'Nothing on right now in your leagues.' + (next ? ' Next: ' + gameName(next) + ', ' + (dayOf(next) === 0 ? 'today' : dayOf(next) === 1 ? 'tomorrow' : dayWord(next)) + (next.timeTbd ? '' : ' ' + time(next.start)) + '.' : '');
    if (view === 'match') return 'No games today or tomorrow in your leagues.';
    if (view === 'tomorrow') return 'No games tomorrow in your leagues.';
    return 'No games listed in the coming days.';
  }

  // ---- choosing leagues and teams --------------------------------------------------------------------------

  var pickFrom = '', clubs = {};

  function chooser(wrap) {
    wrap.appendChild(h('div', 'row-title', 'Scores'));
    var line = h('div', 'sp-picks');
    line.appendChild(pick('Hide scores', hideScores(), function () { Store.set('sport.hide', !hideScores()); return hideScores(); }));
    line.appendChild(h('div', 'sp-say', 'For games you record or watch later. Scores, results and stats stay off every screen.'));
    wrap.appendChild(line);

    wrap.appendChild(h('div', 'row-title', 'Leagues to show'));
    var ls = h('div', 'sp-picks');
    LEAGUES.forEach(function (l) { ls.appendChild(pick(l[1], leagues().indexOf(l[0]) >= 0, function () { return toggleLeague(l[0]); }, leagueLogo(l[0]))); });
    wrap.appendChild(ls);

    wrap.appendChild(h('div', 'row-title', 'Teams to follow'));
    var had = teams();
    if (had.length) {
      var mine = h('div', 'sp-picks');
      had.forEach(function (t) { mine.appendChild(pick(t.name, true, function () { return toggleTeam(t); }, logos(t.logo))); });
      wrap.appendChild(mine);
    }
    wrap.appendChild(h('div', 'sp-say', 'Pick a league to choose from its teams:'));
    var from = h('div', 'sp-picks sp-from'), box = h('div', 'sp-picks');
    LEAGUES.forEach(function (l) {
      if (l[0] === F1 || l[0] === 'soccer/eng.fa' || l[0] === 'soccer/eng.league_cup') return;     // no table to pick from
      from.appendChild(Nav.make(h('div', 'chip' + (l[0] === pickFrom ? ' current' : ''), l[1]), function (el) {
        pickFrom = l[0];
        Array.prototype.forEach.call(from.children, function (c) { c.classList.toggle('current', c === el); });
        showClubs(box, l[0]);
      }));
    });
    wrap.appendChild(from);
    wrap.appendChild(box);
    if (pickFrom) showClubs(box, pickFrom);
  }

  /** A switch with a tick: OK turns it on or off in place. */
  function pick(name, on, flip, logo) {
    var el = h('div', 'sp-pick' + (on ? ' yes' : ''));
    if (logo && logo.length) el.appendChild(UI.art(logo, 'sp-lglogo', ''));
    el.appendChild(h('span', '', name));
    el.appendChild(h('span', 'sp-tick', '✓'));
    return Nav.make(el, function () { el.classList.toggle('yes', flip()); });
  }

  function showClubs(box, path) {
    box.innerHTML = '';
    box._path = path;
    if (!clubs[path]) {
      box.appendChild(h('div', 'sp-say', 'Getting the teams…'));
      fetchJson(TABLES + path + '/standings').then(function (root) {
        var by = {};
        (function walk(n) { arr(n.standings && n.standings.entries).forEach(function (e) { var t = e.team || {}; if (t.id && t.displayName) by[t.id] = { path: path, id: str(t.id), name: str(t.displayName), logo: str((arr(t.logos)[0] || {}).href) }; }); arr(n.children).forEach(walk); })(root);
        var list = Object.keys(by).map(function (k) { return by[k]; }).sort(function (a, b) { return a.name < b.name ? -1 : 1; });
        if (!list.length) throw new Error('empty');
        clubs[path] = list;
        if (box.isConnected && box._path === path) showClubs(box, path);
      }).catch(function () { if (box.isConnected && box._path === path) { box.innerHTML = ''; box.appendChild(h('div', 'sp-say', 'The teams aren\'t available right now. Try again in a moment.')); } });
      return;
    }
    clubs[path].forEach(function (t) { box.appendChild(pick(t.name, follows(path, t.id), function () { return toggleTeam(t); }, logos(t.logo))); });
  }

  // ---- a game's page -----------------------------------------------------------------------------------------

  var STAT_KEYS = ['possessionPct', 'totalShots', 'shotsOnTarget', 'wonCorners', 'foulsCommitted', 'saves', 'fieldGoalPct', 'threePointFieldGoalPct', 'totalRebounds', 'assists', 'turnovers', 'steals',
    'totalYards', 'netPassingYards', 'rushingYards', 'firstDowns', 'possessionTime', 'shotsTotal', 'powerPlayGoals', 'hits', 'faceoffPercent', 'blockedShots', 'runs', 'errors', 'homeRuns', 'strikeouts'], STATS = 6;
  var STAT_WORDS = { possessionPct: 'Possession', totalShots: 'Shots', shotsOnTarget: 'On target', wonCorners: 'Corners', fieldGoalPct: 'Field goal %', threePointFieldGoalPct: 'Three point %',
    netPassingYards: 'Passing yards', rushingYards: 'Rushing yards', possessionTime: 'Possession' };

  /** A stat as a number for its bar: "36.1", "49%", "29:44"; NaN when it is not one ("37-76"). */
  function statNumber(v) {
    var s = str(v).trim().replace('%', ''), m = /^(\d+):(\d+)$/.exec(s);
    return m ? +m[1] * 60 + +m[2] : /^-?\d+(\.\d+)?$/.test(s) ? Number(s) : NaN;
  }
  function statShare(a, b) { var x = statNumber(a), y = statNumber(b); return isNaN(x) || isNaN(y) || x < 0 || y < 0 || x + y <= 0 ? 0.5 : x / (x + y); }

  /** The stats to show from all ESPN gave ({name: [label, away, home]}): the known ones, else its first numbers. */
  function pickStats(all) {
    function good(r) { return r && !isNaN(statNumber(r[1])) && !isNaN(statNumber(r[2])); }
    function pct(k, v) { return k === 'possessionPct' && !/%$/.test(v) ? v + '%' : v; }
    var out = STAT_KEYS.filter(function (k) { return good(all[k]); }).slice(0, STATS).map(function (k) {
      var r = all[k], l = STAT_WORDS[k] || (r[0] || k).charAt(0).toUpperCase() + (r[0] || k).slice(1).toLowerCase();
      return [l, pct(k, r[1]), pct(k, r[2])];
    });
    return out.length ? out : Object.keys(all).filter(function (k) { return good(all[k]); }).slice(0, STATS).map(function (k) { return all[k]; });
  }

  /** A leader's figure alone: "Matches: 12, Goals: 5" under Goals is "5"; "27 PTS" stays. */
  function leaderValue(category, value) {
    var v = str(value).trim(), cat = str(category).trim().toLowerCase(), last = v, found = null;
    if (v.indexOf(':') < 0) return v;
    v.split(',').forEach(function (part) {
      var c = part.indexOf(':');
      if (c < 0) return;
      var l = part.slice(0, c).trim().toLowerCase();
      last = part.slice(c + 1).trim();
      if (found === null && cat && (l === cat || cat.indexOf(l) === 0 || l.indexOf(cat) === 0)) found = last;
    });
    return found === null ? last : found;
  }

  /** The columns of the score by period: halves, extra time and penalties; quarters or periods, then overtime. */
  function periodNames(path, n, shootout) {
    var out = [], i;
    if (/^soccer\//.test(path)) {
      var more = n - 2 - (shootout ? 1 : 0);
      for (i = 1; i <= n; i++) out.push(i <= 2 ? i + 'H' : shootout && i === n ? 'PEN' : more === 1 ? 'ET' : 'ET' + (i - 2));
      return out;
    }
    var regular = /^baseball\//.test(path) ? 99 : /^hockey\//.test(path) ? 3 : path === 'basketball/mens-college-basketball' ? 2 : 4;
    for (i = 1; i <= n; i++) out.push(i <= regular ? String(i) : shootout && i === n && i > regular + 1 ? 'SO' : i === regular + 1 ? 'OT' : (i - regular) + 'OT');
    return out;
  }

  /** A game in full from ESPN's summary; anything missing is left empty. */
  function parseSummary(path, root) {
    var d = { away: { lines: [] }, home: { lines: [] }, stats: [], leaders: [], scorers: [], situation: '' };
    var comp = arr(root.header && root.header.competitions)[0] || {}, ids = {};
    arr(comp.competitors).forEach(function (x) {
      var side = x.homeAway === 'home' ? 'home' : 'away';
      ids[str(x.team && x.team.id)] = side;
      d[side].lines = arr(x.linescores).map(function (l) { return str(l.displayValue != null ? l.displayValue : l.value); });
      d[side].score = str(x.score);
    });
    var type = comp.status && comp.status.type;
    if (type) { d.state = type.state; d.detail = str(type.shortDetail); }
    var sit = comp.situation || root.situation;
    if (sit) d.situation = str(sit.downDistanceText || sit.shortDownDistanceText);
    var all = {};
    arr(root.boxscore && root.boxscore.teams).forEach(function (t, i) {
      var side = ids[str(t.team && t.team.id)] || t.homeAway || (i ? 'home' : 'away');
      arr(t.statistics).forEach(function (s) {
        if (!s.name) return;
        var r = all[s.name] || (all[s.name] = [str(s.label || s.name), '', '']);
        r[side === 'home' ? 2 : 1] = str(s.displayValue);
      });
    });
    d.stats = pickStats(all);
    arr(root.leaders).forEach(function (t) {
      arr(t.leaders).slice(0, 3).forEach(function (cat) {
        var top = arr(cat.leaders)[0], who = top && top.athlete;
        if (who) d.leaders.push([str(cat.displayName || cat.name), str(who.shortName || who.displayName), leaderValue(cat.displayName, top.displayValue), str(t.team && t.team.abbreviation)]);
      });
    });
    if (/^soccer\//.test(path)) arr(root.keyEvents).forEach(function (k) {
      if (!k.scoringPlay || k.shootout) return;
      var who = arr(k.participants)[0], at = str(k.clock && k.clock.displayValue), kind = str(k.type && k.type.text);
      d.scorers.push([at, who && who.athlete ? str(who.athlete.displayName) : str(k.shortText), /own/i.test(kind) ? 'own goal' : /penalty/i.test(kind) ? 'penalty' : '', ids[str(k.team && k.team.id)] || '']);
    });
    return d;
  }

  var details = {};

  function loadDetail(g) {
    if (g.race) return Promise.resolve(null);
    var have = details[g.id], fresh = g.playing ? 50000 : 10 * MIN;
    if (have && now() - have.at < fresh && have.state === g.state) return Promise.resolve(have.d);
    if (failedAt[g.id] && now() - failedAt[g.id] < MIN) return Promise.resolve(have ? have.d : null);
    return fetchJson(BASE + g.path + '/summary?event=' + encodeURIComponent(eventNumber(g.id))).then(function (root) {
      var ids = Object.keys(details);
      if (ids.length > 20) delete details[ids[0]];
      details[g.id] = { at: now(), state: g.state, d: parseSummary(g.path, root) };
      return details[g.id].d;
    }).catch(function () { failedAt[g.id] = now(); return have ? have.d : null; });
  }

  var KIND_WORDS = { game: 'Named for this game', network: 'Shows this game', usual: 'Often shows this league', league: 'League channel' };

  function gamePage(first) {
    var g = find(first.id) || first, peek = false;
    UI.tidy();
    app.innerHTML = '';
    var p = h('div', 'page sp-page');
    var s = sides(g);
    p.style.background = 'linear-gradient(100deg, ' + tint(s[0]) + ' 0%, rgba(11,12,16,0) 42%), linear-gradient(260deg, ' + tint(s[1]) + ' 0%, rgba(11,12,16,0) 42%), #0b0c10';
    var top = h('div', 'sp-top'), acts = h('div', 'acts sp-acts'), cols = h('div', 'sp-cols'), left = h('div', 'sp-col sp-left'), mid = h('div', 'sp-col sp-mid'), right = h('div', 'sp-col sp-right');
    p.appendChild(top); p.appendChild(acts);
    cols.appendChild(left); cols.appendChild(mid); cols.appendChild(right);
    p.appendChild(cols);
    app.appendChild(p);

    // The scoreboard.
    top.appendChild(h('div', 'sp-kicker', g.league + (g.note && !hideScores() ? '  ·  ' + g.note : '')));   // a note can hold a result
    var big = h('div', 'sp-big' + (g.race ? ' race' : '')), sc = [h('div', 'sp-bigscore'), h('div', 'sp-bigscore')], mids = h('div', 'sp-bigmid'), state = h('div', 'sp-bigstate'), sub = h('div', 'sp-bigsub');
    mids.appendChild(state); mids.appendChild(sub);
    if (g.race) {
      big.appendChild(UI.art(leagueLogo(F1), 'sp-biglogo', 'F1'));
      var rw = h('div', 'sp-racewords'); rw.appendChild(h('div', 'sp-bigname', g.away.name)); rw.appendChild(h('div', 'sp-bigsub', g.home.name)); big.appendChild(rw);
      big.appendChild(mids);
    } else s.forEach(function (t, i) {
      var side = h('div', 'sp-side' + (i ? ' two' : ''));
      side.appendChild(UI.art(logos(t.logo), 'sp-biglogo', t.abbr));
      side.appendChild(h('div', 'sp-bigname', t.full || t.name));
      big.appendChild(side);
      if (!i) { big.appendChild(sc[0]); big.appendChild(mids); big.appendChild(sc[1]); }
    });
    top.appendChild(big);

    function hidden() { return hideScores() && !peek; }

    function buttons() {
      var was = Array.prototype.indexOf.call(acts.children, Nav.current()), list = [];
      if (!g.done && g.state !== 'off') list.push([(g.playing ? '▶   Watch' : '▶   Open the channel'), 'primary', function () { watch(g); }]);
      if (archive(g)) list.push([g.playing ? 'From the kick-off' : '▶   Watch it from the kick-off', g.playing ? '' : 'primary', function () { fromKickOff(g); }]);
      if (g.state === 'pre') list.push([isTracked(g.id) ? '✓   Tracking' : '+   Track', '', function () { toggleTrack(g); buttons(); }]);
      if (!g.race) s.forEach(function (t) {
        if (t.id) list.push([(follows(g.path, t.id) ? '✓   Following ' : '+   Follow ') + t.name, '', function () { toggleTeam({ path: g.path, id: t.id, name: t.full || t.name, logo: t.logo }); buttons(); }]);
      });
      if (hideScores() && (g.playing || g.done)) list.push([peek ? 'Hide the score' : 'Show the score', '', function () { peek = !peek; put(); }]);
      acts.innerHTML = '';
      list.forEach(function (b) { acts.appendChild(UI.btn(b[0], b[1], b[2])); });
      if (was >= 0) Nav.focus(acts.children[Math.min(was, acts.children.length - 1)], true);
    }

    function put() {
      g = find(first.id) || g;
      if (!g.place) placeOf(g);
      var two = sides(g), t = when(g), show = (g.playing || g.done) && !g.stale && !g.race && !hidden();
      if (peek && !g.race && !g.stale) t = g.done ? [g.abandoned ? 'Abandoned' : finalWords(g.detail), ''] : ['LIVE', g.detail];
      state.textContent = t[0] || '';
      state.classList.toggle('live', g.playing && !g.stale);
      var d = details[g.id] && details[g.id].d;
      sub.textContent = [t[1], show ? pensWords(g) : '', show && g.playing && d ? d.situation : ''].filter(Boolean).join('  ·  ');
      if (!g.race) two.forEach(function (x, i) { sc[i].textContent = show ? x.score : ''; });
      buttons();
      facts(d);
      where();
    }

    function facts(d) {
      left.innerHTML = ''; mid.innerHTML = '';
      if (g.race) {
        left.appendChild(h('div', 'sp-colhead', g.done ? 'Result' : 'Order'));
        if (hidden()) left.appendChild(h('div', 'sp-say', 'Scores are hidden.'));
        else if (!(g.playing || g.done) || !g.drivers.length) left.appendChild(h('div', 'sp-say', 'The order appears once it is under way.'));
        else g.drivers.forEach(function (n, i) { left.appendChild(h('div', 'sp-fact', (i + 1) + '.   ' + n)); });
        return;
      }
      var begun = g.playing || g.done;
      if (begun && hidden()) { left.appendChild(h('div', 'sp-colhead', 'Scores are hidden')); left.appendChild(h('div', 'sp-say', '"Show the score" above shows it for this game only.')); return; }
      if (!d) { left.appendChild(h('div', 'sp-say', asked ? 'No details for this game right now.' : 'Getting the details…')); return; }
      var keys = soccer(g) ? ['home', 'away'] : ['away', 'home'], n = Math.min(12, Math.max(d.home.lines.length, d.away.lines.length));
      if (begun && n) {
        left.appendChild(h('div', 'sp-colhead', 'Score by period'));
        var tb = h('div', 'sp-table' + (n > 7 ? ' tight' : ''));
        [[''].concat(periodNames(g.path, n, !!(g.away.shootout || g.home.shootout)), ['T'])].concat(keys.map(function (k) {
          var l = [g[k].abbr || g[k].name]; for (var i = 0; i < n; i++) l.push(d[k].lines[i] != null ? d[k].lines[i] : '-'); return l.concat([g[k].score]);
        })).forEach(function (cells, r) { var tr = h('div', 'sp-tr' + (r ? '' : ' head')); cells.forEach(function (c) { tr.appendChild(h('div', 'sp-td', c)); }); tb.appendChild(tr); });
        left.appendChild(tb);
      }
      if (d.stats.length) {
        left.appendChild(h('div', 'sp-colhead', begun ? 'Stats' : 'Season so far'));
        d.stats.forEach(function (r) {
          var a = soccer(g) ? r[2] : r[1], b = soccer(g) ? r[1] : r[2], line = h('div', 'sp-stat');
          line.appendChild(h('div', 'sp-num', a));
          var m = h('div', 'sp-statmid'); m.appendChild(h('div', '', r[0]));
          var bar = h('div', 'sp-bar'), fill = h('div'); fill.style.width = (100 * statShare(a, b)) + '%'; bar.appendChild(fill); m.appendChild(bar);
          line.appendChild(m);
          line.appendChild(h('div', 'sp-num', b));
          left.appendChild(line);
        });
      }
      if (!left.children.length) left.appendChild(h('div', 'sp-say', begun ? 'No stats for this game.' : 'Stats appear once the game starts.'));
      if (d.scorers.length) {
        mid.appendChild(h('div', 'sp-colhead', 'Goals'));
        d.scorers.slice(-7).forEach(function (x) { fact(x[0] + '   ' + x[1], [x[3] ? g[x[3]].name : '', x[2]].filter(Boolean).join(', ')); });
      } else if (d.leaders.length) {
        mid.appendChild(h('div', 'sp-colhead', begun ? 'Leaders' : 'Season leaders'));
        d.leaders.slice(0, 6).forEach(function (x) { fact(x[1] + (x[3] ? '   ' + x[3] : ''), x[0] + ': ' + x[2]); });
      }
      function fact(a, b) { var e = h('div', 'sp-fact'); e.appendChild(h('div', '', a)); e.appendChild(h('div', 'sp-factsub', b)); mid.appendChild(e); }
    }

    function where() {
      var list = g.place ? g.place.list.slice(0, 60) : [], sig = g.state + '|' + list.map(function (x) { return x.e.id + (x.now || '') + (x.hit ? '!' : ''); }).join();
      if (right._sig === sig && g.place) return;
      right._sig = sig;
      var cur = Nav.current(), inside = cur && right.contains(cur) ? cur.dataset.id : '';
      right.innerHTML = '';
      right.appendChild(h('div', 'sp-colhead', g.done ? 'Channels' : 'Where to watch'));
      if (g.done) { right.appendChild(h('div', 'sp-say', 'This one is over.')); return; }
      if (!g.place) { right.appendChild(h('div', 'sp-say', 'Looking through your channels…')); return; }
      if (g.place.app) right.appendChild(h('div', 'sp-say', 'Shown on ' + g.place.app + ' in the US' + (list.length ? '' : '. None of your channels has it.')));
      else if (!list.length) right.appendChild(h('div', 'sp-say', whereMissing(g)));
      var box = h('div', 'grid-wrap sp-chans');
      list.forEach(function (x, i) {
        var r = h('div', 'sp-chan');
        r.dataset.id = 'chan:' + x.e.id;
        r.appendChild(UI.art(x.e.c.stream_icon, 'plogo', UI.initials(x.e.name)));
        var w = h('div', 'pwords');
        w.appendChild(h('div', 'sp-channame', x.e.name));
        w.appendChild(h('div', 'sp-chansub', x.hit ? 'On now: ' + x.now : (x.kind === 'league' ? x.on + ' channel' : KIND_WORDS[x.kind].replace('game', g.race ? 'session' : 'game')) + (x.now ? '  ·  now ' + x.now : '')));
        r.appendChild(w);
        box.appendChild(Nav.make(r, function () { play(g, list, i); }));
      });
      right.appendChild(box);
      if (inside) Nav.focus(Array.prototype.filter.call(box.children, function (e) { return e.dataset.id === inside; })[0] || box.children[0] || acts.children[0]);
    }

    var asked = false, guided = false;
    function refresh() {
      if (g.path !== F1 && !(boards[g.path + '|' + boardDay(0)])) readOne(g.id);
      loadDetail(g).then(function () { asked = true; if (p.isConnected) put(); });
      if (g.place && !guided && !g.done) { guided = true; askGuide(g).then(function () { if (p.isConnected) where(); }); }
    }
    screen = { el: p, put: function () { put(); if (!guided) refresh(); }, tick: refresh };
    put();
    Nav.screen(app, acts.children[0] || right.querySelector('.f'));
    refresh();
  }

  /** A team's colour, dark enough under white words; its second one when the first is near white or black. */
  function tint(t) {
    function rgb(x) { var m = /^#?([0-9a-f]{6})$/i.exec(str(x)); if (!m) return null; var n = parseInt(m[1], 16); return [n >> 16, (n >> 8) & 255, n & 255]; }
    function light(c) { return (0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2]) / 255; }
    var a = rgb(t.color), b = rgb(t.alt), c = a && light(a) > 0.06 && light(a) < 0.85 ? a : b && light(b) > 0.06 && light(b) < 0.85 ? b : [70, 74, 100];
    var k = Math.min(1, 0.38 / Math.max(0.01, light(c)));
    return 'rgba(' + c.map(function (v) { return Math.round(v * k); }).join(',') + ',.75)';
  }

  // ---- Home's row --------------------------------------------------------------------------------------------

  var homeBox = null, homeAsked = false;

  /** Tracked and followed teams' games, then the others on now. */
  function homeGames() {
    var mine = yours(), live = liveNow().filter(function (g) { return mine.indexOf(g) < 0; }).sort(inOrder);
    return mine.concat(live).slice(0, 20);
  }

  function putHome() {
    if (!homeBox || !homeBox.isConnected) return;
    var list = homeGames(), sig = list.map(function (g) { return g.id; }).join();
    if (homeBox._sig === sig) {
      Array.prototype.forEach.call(homeBox.querySelectorAll('.sp-tile'), function (t, i) { t._put(list[i]); });
      return;
    }
    homeBox._sig = sig;
    var cur = Nav.current(), inside = cur && homeBox.contains(cur), id = inside ? cur.dataset.id : '', strip = homeBox.querySelector('.strip'), left = strip ? strip.scrollLeft : 0;
    homeBox.innerHTML = '';
    var mine = list.some(function (g) { return g.fav || g.tracked; });
    strip = UI.row(homeBox, 'Sports', list, function (g) { return gameBox(g, true); }, mine ? 'Your teams, then what\'s on now' : 'On now in your leagues');
    if (inside) {
      if (strip) strip.scrollLeft = left;
      Nav.focus(Array.prototype.filter.call(homeBox.querySelectorAll('.f'), function (e) { return e.dataset.id === id; })[0] || homeBox.querySelector('.f') || app.querySelector('.f'));
    }
    Stage.settle();
  }

  function homeRow(box) {
    homeBox = box;
    if (tried) { box.isConnected ? putHome() : setTimeout(putHome, 0); load(); return; }
    if (homeAsked) return;
    homeAsked = true;
    setTimeout(load, 1500);                                // the first pictures of Home go first
  }

  // ---- keeping up ---------------------------------------------------------------------------------------------

  var soon = 0;

  /** Something new is known: the screens in front are brought up to date, once for answers that come together. */
  function changed() {
    games = null;
    clearTimeout(soon);
    soon = setTimeout(function () {
      tellStarts(false);
      if (Player.open()) return;
      if (screen && screen.el.isConnected) screen.put();
      putHome();
    }, 120);
  }

  /** The notice for tracked games. With a film on, nothing is asked of the network: the listed time speaks. */
  /** Ten minutes before a tracked game, or one of a team being followed, starts: once. */
  function tellSoon() {
    var told = Store.get('sport.soon', []), n = now(), more = false;
    allGames().forEach(function (g) {
      if (!(g.fav || g.tracked) || g.state !== 'pre' || g.timeTbd || told.indexOf(g.id) >= 0) return;
      var left = g.start - n;
      if (left <= 0 || left > 10.5 * MIN) return;
      told.push(g.id); more = true;
      var s = sure(g), m = Math.max(1, Math.round(left / MIN));
      toast(gameName(g) + ' in ' + m + (m === 1 ? ' minute' : ' minutes') + (s ? '  ·  ' + tidyName(s.e.name) : ''), 9000);
    });
    if (more) Store.set('sport.soon', told.slice(-60));
  }

  function tellStarts(byClock) {
    tellSoon();
    var all = tracked(), some = false;
    all.forEach(function (t) {
      if (t.told) return;
      var g = find(t.id), words = '';
      if (g && g.playing) words = t.name + ' has started';
      else if (g && (g.done || g.state === 'off')) { t.told = some = true; return; }
      else if (byClock && !(g && g.timeTbd) && now() >= t.start && now() - t.start < 3 * HOUR) words = t.name + ' is due to start now';
      if (!words) return;
      t.told = some = true;
      var s = g && sure(g);
      toast(words + (s ? '  ·  ' + tidyName(s.e.name) : ''), 9000);
    });
    if (some) Store.set('sport.tracked', all);
  }

  function visible() { return document.visibilityState !== 'hidden'; }

  /** Once a minute: scores only while a screen shows them and nothing plays; tracked games near their start always. */
  function tick() {
    if (!visible()) return;
    if (Player.open()) { tellStarts(true); return; }
    var showing = (screen && screen.el.isConnected) || (homeBox && homeBox.isConnected && homeAsked);
    if (showing) {
      load();
      if (screen && screen.el.isConnected && screen.tick) screen.tick();
      return;
    }
    tracked().forEach(function (t) { if (!t.told && t.start - now() < 15 * MIN && now() - t.start < 4 * HOUR) readOne(t.id); });
  }

  /** Blue (where the remote has it) opens the page of the game under the selector. */
  function keys(k) {
    var cur = Nav.current(), id = cur && cur.dataset.id || '';
    if (k !== Keys.BLUE || id.indexOf('game:') !== 0) return false;
    var g = find(id.slice(5)) || extra(view).filter(function (x) { return x.id === id.slice(5); })[0];
    if (g) openGame(g);
    return !!g;
  }

  Stage.addTab('sports', 'Sports', draw, 'live');
  Stage.onKeys('sports', keys);
  Stage.homeRow(homeRow);
  setInterval(tick, MIN);

  return {
    /** For dev/sportstests.js: the pieces, and a clock and answers of its own. */
    test: {
      set: function (o) {
        clockNow = o.now || function () { return Date.now(); };
        fetchJson = o.json || netJson;
        era++;
        kept6 = {}; boards = {}; one = {}; nexts = {}; far = {}; failedAt = {}; inFlight = {}; details = {}; clubs = {}; places = {}; epg = {}; index = null; games = null; lastGood = 0; tried = false; view = ''; chosen = false; homeAsked = false; pickFrom = '';
      },
      channels: function (live, cats) { return buildIndex(live, cats || [], true); },
      builds: function () { return builds; },
      open: openGame, load: load, tick: tick, all: allGames, home: homeGames, game: game, sessions: sessions, match: match, queue: queue, fits: fits, bare: bare, bareUk: bareUk, fold: fold, leagueRank: leagueRank, eventNear: eventNear,
      otherDate: function (n) { return OTHER_DATE.test(n); }, namesOtherSession: namesOtherSession, raceName: raceName, sessionName: sessionName, byLeague: byLeague, when: when, whereWords: whereWords, periodNames: periodNames,
      statNumber: statNumber, statShare: statShare, pickStats: pickStats, leaderValue: leaderValue, parseSummary: parseSummary, leagues: leagues, teams: teams, toggleTeam: toggleTeam, toggleTrack: toggleTrack,
      tracked: tracked, heading: heading, live: netJson, BASE: BASE, TABLES: TABLES, view: function (v) { view = v; chosen = true; }
    }
  };
})();
