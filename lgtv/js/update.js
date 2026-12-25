/*
 * Updates by itself: once a day, from this project's public GitHub. Only the version number is read first; the update is
 * fetched when it is newer, checked against the key in boot.js, kept, and used the next time Stage opens. GitHub sees a
 * TV ask for a file, as any website would; nothing about the TV or its viewer is sent.
 */
var Update = (function () {
  var FROM = 'https://raw.githubusercontent.com/rhnghsh96-creator/TVLauncherIPTV/main/lgtv/update/';
  var ready = null, busy = false;

  function from() { return /^(localhost|127\.0\.0\.1)$/.test(location.hostname) ? localStorage.getItem('stage.updateFrom') || '' : FROM; }

  function get(name) {
    return new Promise(function (ok, no) {
      var x = new XMLHttpRequest();
      x.open('GET', from() + name + '?' + Math.floor(Date.now() / 300000), true);
      x.timeout = 60000;
      x.onload = function () { try { if (x.status !== 200) throw 0; ok(JSON.parse(x.responseText)); } catch (e) { no(new Error('offline')); } };
      x.onerror = x.ontimeout = function () { no(new Error('offline')); };
      x.send();
    });
  }

  /** Resolves 'none', 'ready', 'install' (it needs one by computer), 'refused' or 'offline'. */
  function check() {
    if (!from() || busy) return Promise.resolve('none');
    busy = true;
    return get('version.json').then(function (v) {
      Store.set('updateAt', Date.now());
      var now = Math.max(Boot.running().build, ready ? ready.build : 0);
      if (!(v.build > now)) return ready ? 'ready' : 'none';
      if (v.shell !== Boot.SHELL) return 'install';
      return get('stage.json').then(function (file) {
        return Boot.open(file).then(function (u) {
          if (!u) return 'refused';
          if (!Boot.fits(u) || u.build <= now) return 'none';
          return Boot.keep(file).then(function (kept) { if (!kept) return 'offline'; ready = { build: u.build, name: u.name }; return 'ready'; });
        });
      });
    }).catch(function () { return 'offline'; }).then(function (r) { busy = false; return r; });
  }

  // A little after opening, then every hour a look at whether a day has passed; never while something plays.
  function daily() { if (Store.get('autoUpdate', true) && !Player.on() && !document.hidden && Date.now() - Store.get('updateAt', 0) > 20 * 3600000) check(); }
  setTimeout(daily, 40000);
  setInterval(daily, 3600000);

  return { check: check, ready: function () { return ready; } };
})();
