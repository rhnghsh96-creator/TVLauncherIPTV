/*
 * The catalogue and the public lists, kept on the TV (IndexedDB: localStorage is too small for 10,000 films).
 * The app opens from what it has, then refreshes behind the screen. Never the account.
 */
var Cache = (function () {
  var dbp = null, mem = {};

  function db() {
    if (dbp) return dbp;
    dbp = new Promise(function (resolve) {
      try {
        var r = indexedDB.open('stage', 1);
        r.onupgradeneeded = function () { r.result.createObjectStore('kv'); };
        r.onsuccess = function () { resolve(r.result); };
        r.onerror = function () { resolve(null); };
      } catch (e) { resolve(null); }
    });
    return dbp;
  }

  return {
    get: function (key) {
      return db().then(function (d) {
        if (!d) return mem[key] || null;
        return new Promise(function (resolve) {
          try {
            var t = d.transaction('kv', 'readonly').objectStore('kv').get(key);
            t.onsuccess = function () { resolve(t.result || null); };
            t.onerror = function () { resolve(null); };
          } catch (e) { resolve(null); }
        });
      });
    },
    set: function (key, value) {
      var v = { at: Date.now(), value: value };
      return db().then(function (d) {
        if (!d) { mem[key] = v; return; }
        return new Promise(function (resolve) {
          try {
            var t = d.transaction('kv', 'readwrite');
            t.objectStore('kv').put(v, key);
            t.oncomplete = function () { resolve(); };
            t.onerror = function () { mem[key] = v; resolve(); };
          } catch (e) { mem[key] = v; resolve(); }
        });
      });
    },
    clear: function () {
      mem = {};
      return db().then(function (d) {
        if (!d) return;
        return new Promise(function (resolve) { try { var t = d.transaction('kv', 'readwrite'); t.objectStore('kv').clear(); t.oncomplete = resolve; t.onerror = resolve; } catch (e) { resolve(); } });
      });
    }
  };
})();
