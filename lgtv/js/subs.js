/*
 * Subtitles drawn by the app: found on OpenSubtitles with the viewer's own key (typed on the TV, kept only there, sent
 * only to OpenSubtitles), kept for the title, and shown over the picture at the size and timing the viewer picks.
 */
var Subs = (function () {
  var BASE = 'https://api.opensubtitles.com/api/v1', cues = [], shown = '';

  function call(method, path, body) {
    return new Promise(function (ok, no) {
      var x = new XMLHttpRequest();
      x.open(method, BASE + path, true);
      x.setRequestHeader('Api-Key', Store.get('oskey', ''));
      x.setRequestHeader('Accept', 'application/json');
      if (body) x.setRequestHeader('Content-Type', 'application/json');
      x.timeout = 15000;
      x.onload = function () {
        var r = null; try { r = JSON.parse(x.responseText); } catch (e) { }
        if (x.status === 401 || x.status === 403) no(new Error('OpenSubtitles didn\'t accept the key'));
        else if (x.status === 406 || x.status === 429) no(new Error((r && r.message) || 'No downloads left today'));
        else if (x.status >= 300 || !r) no(new Error('OpenSubtitles isn\'t answering'));
        else ok(r);
      };
      x.onerror = x.ontimeout = function () { no(new Error('Couldn\'t reach OpenSubtitles')); };
      x.send(body ? JSON.stringify(body) : null);
    });
  }

  /** The cues of an .srt or .vtt file: [{a, b, t}], in seconds, in order. */
  function parse(text) {
    var out = [], time = /(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{1,3})\s*-->\s*(?:(\d+):)?(\d{1,2}):(\d{2})[.,](\d{1,3})/;
    String(text).replace(/\r/g, '').replace(/^\ufeff/, '').split(/\n\s*\n/).forEach(function (block) {
      var lines = block.split('\n'), i = 0, m = null;
      while (i < lines.length && !(m = time.exec(lines[i]))) i++;
      if (!m) return;
      var s = function (k) { return Number(m[k] || 0) * 3600 + Number(m[k + 1]) * 60 + Number(m[k + 2]) + Number((m[k + 3] + '00').slice(0, 3)) / 1000; };
      var t = lines.slice(i + 1).join('\n').replace(/<[^>]+>|\{\\[^}]*\}/g, '').trim();
      if (t) out.push({ a: s(1), b: s(5), t: t });
    });
    return out.sort(function (x, y) { return x.a - y.a; });
  }

  return {
    parse: parse,
    ready: function () { return !!Store.get('oskey', ''); },
    search: function (o, lang) {
      var q = '/subtitles?order_by=download_count&languages=' + encodeURIComponent(lang || 'en') + '&query=' + encodeURIComponent(o.title);
      q += o.episode ? '&type=episode&season_number=' + o.season + '&episode_number=' + o.episode : '&type=movie' + (o.year ? '&year=' + o.year : '');
      return call('GET', q).then(function (r) {
        return (r.data || []).map(function (d) { var a = d.attributes || {}, f = (a.files || [])[0]; return f ? { id: f.file_id, name: a.release || f.file_name || 'Subtitle', hi: !!a.hearing_impaired, n: a.download_count || 0 } : null; }).filter(Boolean).slice(0, 12);
      });
    },
    fetch: function (id) {
      return call('POST', '/download', { file_id: id }).then(function (r) {
        if (!r.link) throw new Error(r.message || 'OpenSubtitles gave no file');
        return new Promise(function (ok, no) {
          var x = new XMLHttpRequest(); x.open('GET', r.link, true); x.timeout = 15000;
          x.onload = function () { var c = parse(x.responseText); if (c.length) ok(x.responseText); else no(new Error('That subtitle file was empty')); };
          x.onerror = x.ontimeout = function () { no(new Error('The subtitle didn\'t download')); };
          x.send();
        });
      });
    },
    keep: function (key, text) { return Cache.set('sub:' + key, text); },
    kept: function (key) { return Cache.get('sub:' + key).then(function (c) { return c ? c.value : null; }); },
    use: function (text) { cues = text ? parse(text) : []; shown = ''; document.getElementById('psubs').textContent = ''; },
    on: function () { return cues.length > 0; },
    /** Draws what is said at `t` seconds. */
    draw: function (t) {
      if (!cues.length) return;
      t -= Store.get('subShift', 0);
      var lo = 0, hi = cues.length - 1, words = '';
      while (lo <= hi) { var m = (lo + hi) >> 1; if (cues[m].b < t) lo = m + 1; else hi = m - 1; }
      for (var i = lo; i < cues.length && cues[i].a <= t; i++) if (cues[i].b >= t) words += (words ? '\n' : '') + cues[i].t;
      if (words !== shown) { shown = words; document.getElementById('psubs').textContent = words; }
    }
  };
})();
