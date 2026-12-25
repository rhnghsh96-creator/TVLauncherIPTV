/*
 * Starts Stage: the newest signed update kept on this TV, or the version it was installed with.
 *
 * An update is the app's own scripts and styles in one signed file (dev/release-lg.py). It runs only when its signature
 * checks against KEY, it is newer than what was installed, and it was made for this SHELL (the parts only an install
 * brings: this file, the phone service, the icons). One that doesn't start is dropped for good and the installed version
 * starts instead. This file and js/person.js never come from an update.
 */
var Boot = (function () {
  var FILES = [
    'js/body.js', 'js/fit.js', 'js/xtream.js', 'js/nav.js', 'js/store.js', 'js/cache.js',
    'js/ui.js', 'js/update.js', 'js/profile.js', 'js/weather.js', 'js/encore.js', 'js/library.js',
    'js/qr.js', 'js/phone.js', 'js/menu.js', 'js/skips.js', 'js/subs.js', 'js/lg.js', 'js/taste.js', 'js/describe.js',
    'js/player.js', 'js/app.js', 'js/guide.js', 'js/sports.js'];
  var STYLES = ['css/app.css', 'css/guide.css', 'css/sports.css'];
  var SHELL = 1;
  var KEY = { kty: 'EC', crv: 'P-256', x: '8czRnE3IHYzfv2DsBMisDD1XKhDHd2wwk2ZE6sOBlKI', y: 'YBVQxWA2AwgZ2M-UCLWFtpXXQAo3bPcY9raCtaRcx9I', ext: true };
  var NAME = 'stage-update', mine = window.STAGE_BUILD || { build: 0, name: 'dev' }, running = mine, updated = false;

  function get(k, d) { try { var v = JSON.parse(localStorage.getItem('stage.' + k)); return v == null ? d : v; } catch (e) { return d; } }
  function set(k, v) { try { localStorage.setItem('stage.' + k, JSON.stringify(v)); } catch (e) { } }

  function store(mode, fn) {
    return new Promise(function (ok) {
      try {
        var r = indexedDB.open(NAME, 1);
        r.onupgradeneeded = function () { r.result.createObjectStore('kv'); };
        r.onerror = r.onblocked = function () { ok(null); };
        r.onsuccess = function () {
          var d = r.result, t = d.transaction('kv', mode), q = fn(t.objectStore('kv'));
          t.oncomplete = function () { d.close(); ok(q.result === undefined ? true : q.result); };
          t.onerror = t.onabort = function () { d.close(); ok(null); };
        };
      } catch (e) { ok(null); }
    });
  }

  /** The update inside a signed file, or null: the signature first, and nothing of it is read before that. */
  function open(file) {
    if (!file || typeof file.payload !== 'string' || typeof file.sig !== 'string' || !(window.crypto && crypto.subtle)) return Promise.resolve(null);
    return crypto.subtle.importKey('jwk', KEY, { name: 'ECDSA', namedCurve: 'P-256' }, false, ['verify']).then(function (k) {
      var sig = Uint8Array.from(atob(file.sig), function (c) { return c.charCodeAt(0); });
      return crypto.subtle.verify({ name: 'ECDSA', hash: 'SHA-256' }, k, sig, new TextEncoder().encode(file.payload));
    }).then(function (good) { return good ? JSON.parse(file.payload) : null; }).catch(function () { return null; });
  }

  /** Whether a (verified) update may run here. */
  function fits(u) { return !!u && u.shell === SHELL && u.build > mine.build && get('badBuilds', []).indexOf(u.build) < 0 && Array.isArray(u.js) && u.js.length > 5; }

  function bad(build) { set('badBuilds', get('badBuilds', []).concat([build]).slice(-20)); return store('readwrite', function (s) { return s.delete('app'); }); }

  function runInstalled() {
    STYLES.forEach(function (c) { var l = document.createElement('link'); l.rel = 'stylesheet'; l.href = c; document.head.appendChild(l); });
    FILES.forEach(function (f) { var s = document.createElement('script'); s.async = false; s.src = f; document.body.appendChild(s); });
  }

  function runUpdate(u) {
    running = { build: u.build, name: u.name }; updated = true;
    var c = document.createElement('style'); c.textContent = u.css; document.head.appendChild(c);
    u.js.forEach(function (f) { var s = document.createElement('script'); s.textContent = f.t + '\n//# sourceURL=' + f.n; document.body.appendChild(s); });
    // It must have reached its end, or it is no good: straight back to the installed version.
    if (!window.Stage || !document.querySelector('#app *, .welcome')) bad(u.build).then(function () { location.reload(); });
  }

  function start() {
    var tries = get('bootTries', { build: 0, n: 0 }), done = false;
    var plain = function () { if (!done) { done = true; runInstalled(); } };
    setTimeout(plain, 4000);                              // storage that never answers must not keep the TV waiting
    store('readonly', function (s) { return s.get('app'); }).then(function (file) {
      if (file === null || file === true) return null;
      return open(file);
    }).then(function (u) {
      if (done) return;
      if (!fits(u)) { plain(); return; }
      var n = tries.build === u.build ? tries.n + 1 : 1;
      if (n > 3) { bad(u.build).then(plain, plain); return; }   // three starts that never got to a working screen
      set('bootTries', { build: u.build, n: n });
      done = true;
      runUpdate(u);
    }).catch(plain);
  }

  // Ten seconds of a drawn screen with a selector on it is a working start.
  setTimeout(function look() { if (window.Nav && Nav.current()) set('bootTries', { build: 0, n: 0 }); else setTimeout(look, 5000); }, 10000);

  setTimeout(start, 0);
  return {
    open: open, fits: fits, SHELL: SHELL,
    keep: function (file) { return store('readwrite', function (s) { return s.put(file, 'app'); }); },
    running: function () { return running; }, updated: function () { return updated; }
  };
})();
