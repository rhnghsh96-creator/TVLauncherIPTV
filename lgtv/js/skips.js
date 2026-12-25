/*
 * What a series lets the viewer skip, learnt from what they skipped themselves (as on the Fire TV): up to two parts near
 * the start (a recap, an intro), and where the end credits begin. Times in seconds. One entry per series, on the TV.
 */
var Skips = (function () {
  var OPENING = 600, JUMP_MIN = 15, JUMP_MAX = 240, CREDITS = 300;
  function read(key) { return (Store.get('skips', {})[key]) || { parts: [], credits: 0 }; }
  function write(key, p) { var all = Store.get('skips', {}); all[key] = p; Store.set('skips', all); }
  function sort(p) { p.parts.sort(function (a, b) { return a[0] - b[0]; }); p.parts = p.parts.slice(0, 2); }
  return {
    read: read,
    /** A jump from `from` to `to` in an episode `dur` long; true when something was learnt. */
    jumped: function (key, from, to, dur) {
      var p = read(key), jump = to - from;
      if (dur > 0 && from >= dur - CREDITS && to >= dur - 3 && from < dur) { p.credits = dur - from; write(key, p); return true; }
      if (from >= OPENING || jump < JUMP_MIN || jump > JUMP_MAX) return false;
      for (var i = 0; i < p.parts.length; i++) if (from <= p.parts[i][1] + 20 && to >= p.parts[i][0] - 20) { p.parts[i] = [from, to]; sort(p); write(key, p); return true; }
      if (p.parts.length >= 2) {
        var near = Math.abs(p.parts[0][0] - from) <= Math.abs(p.parts[1][0] - from) ? 0 : 1;
        if (Math.abs(p.parts[near][0] - from) > 90) return false;
        p.parts[near] = [from, to];
      } else p.parts.push([from, to]);
      sort(p); write(key, p);
      return true;
    },
    /** Leaving an episode near its end teaches where the credits begin; one early stop does not unteach it. */
    left: function (key, pos, dur) {
      if (!(dur > 0) || pos <= 0 || dur - pos > CREDITS || pos < dur * 0.85 || dur - pos < 20) return;
      var p = read(key), c = dur - pos;
      if (p.credits > 0 && Math.abs(c - p.credits) > 60) return;
      p.credits = p.credits > 0 ? (p.credits + c) / 2 : c;
      write(key, p);
    },
    /** What OK would skip at `pos`: {words, to}, or null. */
    at: function (key, pos) {
      var p = read(key);
      for (var i = 0; i < p.parts.length; i++) {
        var s = p.parts[i];
        if (pos >= Math.max(3, s[0] - 1) && pos < s[1] - 5) return { words: i === 0 && p.parts.length === 2 && s[0] < 20 ? 'Skip recap' : 'Skip intro', to: s[1] };
      }
      return null;
    },
    /** How long before the end the next episode is offered. */
    credits: function (key, dur) {
      if (dur < 600) return 30;
      var usual = Math.max(30, Math.min(90, dur * 0.03)), c = read(key).credits;
      return c > 0 ? Math.min(c, Math.max(usual, dur / 10)) : usual;
    }
  };
})();
