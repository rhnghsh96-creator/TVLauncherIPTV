/*
 * Whose TV this is. A personal package carries js/person.js (window.PERSON: name, place, a small photo), made on
 * the owner's computer from a private folder that is never in the public repository. Without it the viewer
 * types a name in Settings, and the greeting is plain until then. Nothing here leaves the TV.
 */
var Profile = (function () {
  var P = (typeof PERSON === 'object' && PERSON) || {};
  var COUNTRIES = { GB: 'United Kingdom', US: 'United States', IN: 'India', CA: 'Canada', AU: 'Australia', IE: 'Ireland', DE: 'Germany', FR: 'France', ES: 'Spain', IT: 'Italy', NL: 'Netherlands', AE: 'United Arab Emirates' };

  var COLOURS = ['#6d5bd0', '#c2518a', '#2f8f83', '#c07a2c', '#3f78c9', '#8a5a44'];

  function id() { return localStorage.getItem('stage.whoId') || 'main'; }
  function others() { return Store.get('profiles', []); }
  function mine() { return others().filter(function (p) { return p.id === id(); })[0] || null; }

  return {
    /** Everyone on this TV: the first person, then those added: {id, name, kid, colour}. */
    all: function () { return [{ id: 'main', name: localStorage.getItem('stage.name') || P.name || 'Me', kid: false, colour: COLOURS[0], face: P.face || null }].concat(others()); },
    id: id,
    use: function (i) { localStorage.setItem('stage.whoId', i); },
    add: function (name, kid) { var l = others(), p = { id: 'p' + Date.now().toString(36), name: name, kid: !!kid, colour: COLOURS[(l.length + 1) % COLOURS.length] }; Store.set('profiles', l.concat([p])); return p; },
    remove: function (i) {
      Store.set('profiles', others().filter(function (p) { return p.id !== i; }));
      Object.keys(localStorage).forEach(function (k) { if (k.indexOf('stage.' + i + '.') === 0) localStorage.removeItem(k); });
      if (id() === i) localStorage.setItem('stage.whoId', 'main');
    },
    /** A child is watching: nothing for adults, no settings, and a PIN to change person. */
    kid: function () { var m = mine(); return !!(m && m.kid); },
    /** When LG's Developer Mode was last known to run out (personal packages only), or 0. */
    devUntil: function () { return P.devUntil ? Date.parse(P.devUntil) || 0 : 0; },
    setBed: function (i, t) { Store.set('profiles', others().map(function (p) { if (p.id === i) p.bed = t; return p; })); },
    /** Past a child's bedtime, and before six in the morning. */
    asleep: function () {
      var m = mine();
      if (!m || !m.kid || !m.bed) return false;
      var d = new Date(), now = d.getHours() * 60 + d.getMinutes(), t = m.bed.split(':');
      return now >= Number(t[0]) * 60 + Number(t[1]) || now < 360;
    },
    colour: function () { var m = mine(); return m ? m.colour : COLOURS[0]; },

    name: function () { var m = mine(); return m ? m.name : (localStorage.getItem('stage.name') || P.name || ''); },
    setName: function (n) {
      var m = mine();
      if (m) { if (n) Store.set('profiles', others().map(function (p) { if (p.id === m.id) p.name = n; return p; })); return; }
      if (n) localStorage.setItem('stage.name', n); else localStorage.removeItem('stage.name');
    },
    /** The leagues this TV's owner follows, when the personal package says; the viewer's own choice in Sports comes first. */
    leagues: function () { return !mine() && Array.isArray(P.leagues) && P.leagues.length ? P.leagues.slice() : null; },
    face: function () { return mine() ? null : (P.face || null); },
    place: function () { return P.place || null; },                    // {name, lat, lon, country}
    country: function () { return localStorage.getItem('stage.country') || (P.place && P.place.country) || 'GB'; },
    setCountry: function (c) { localStorage.setItem('stage.country', c); },
    countryName: function (c) { return COUNTRIES[c || this.country()] || c; },
    COUNTRIES: Object.keys(COUNTRIES),
    unit: function () { return this.country() === 'US' ? 'F' : 'C'; },
    greeting: function () {
      var hr = new Date().getHours();
      return hr < 5 ? 'Good night' : hr < 12 ? 'Good morning' : hr < 17 ? 'Good afternoon' : hr < 22 ? 'Good evening' : 'Good night';
    }
  };
})();
