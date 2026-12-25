/*
 * The provider: the Xtream Codes API most IPTV services use (player_api.php). The account (server, username,
 * password) is typed on the TV and kept only in this app's own storage on the TV. It is never logged, and stream
 * addresses (which contain it) are never shown on screen.
 */
var Xtream = (function () {
  var acct = null, ids = Object.create(null);     // ids: names already worked out (20,000 films, asked for often)

  function clean(server) {
    server = (server || '').trim().replace(/\/+$/, '');
    if (server && !/^https?:\/\//i.test(server)) server = 'http://' + server;
    return server;
  }

  function q(v) { return encodeURIComponent(v); }

  function api(params, timeoutMs) {
    var url = acct.server + '/player_api.php?username=' + q(acct.user) + '&password=' + q(acct.pass) + (params ? '&' + params : '');
    return getJson(url, timeoutMs || 30000);
  }

  function getJson(url, timeoutMs) {
    return new Promise(function (resolve, reject) {
      var x = new XMLHttpRequest();
      x.open('GET', url, true);
      x.timeout = timeoutMs;
      x.onload = function () {
        if (x.status < 200 || x.status >= 300) return reject(new Error('HTTP ' + x.status));
        try { resolve(JSON.parse(x.responseText)); } catch (e) { reject(new Error('Not a provider answer')); }
      };
      x.onerror = function () { reject(new Error('Can\'t reach the server')); };
      x.ontimeout = function () { reject(new Error('The server took too long')); };
      x.send();
    });
  }

  /**
   * The provider's other door: http when the account was typed with https, and the other way round. Some panels send a
   * title's stream on to an address with no server name in it ("https:///movie/...") on one of the two and not on the
   * other (measured on 25 Dec 2026: every recent title failed over https and played over http).
   */
  function otherBase(server, info) {
    var m = /^(https?):\/\/([^/:]+)(?::\d+)?/i.exec(server || '');
    if (!m) return '';
    info = info || {};
    var to = m[1].toLowerCase() === 'https' ? 'http' : 'https', port = String((to === 'http' ? info.port : info.https_port) || '');
    return to + '://' + m[2] + (port && port !== (to === 'http' ? '80' : '443') ? ':' + port : '');
  }

  function base(alt) { return alt && acct.alt ? acct.alt : acct.server; }

  function list(v) { return Array.isArray(v) ? v : (v && typeof v === 'object' ? Object.keys(v).map(function (k) { return v[k]; }) : []); }

  return {
    set: function (a) { acct = a ? { server: clean(a.server), user: a.user, pass: a.pass, alt: a.alt || otherBase(clean(a.server)) } : null; },
    clean: clean, otherBase: otherBase,
    hasAlt: function () { return !!(acct && acct.alt); },
    setAlt: function (b) { acct.alt = b; },

    /** Checks the account. Resolves with the account info, or rejects with words for the viewer. */
    signIn: function (server, user, pass) {
      acct = { server: clean(server), user: (user || '').trim(), pass: pass || '' };
      if (!acct.server || !acct.user) return Promise.reject(new Error('Fill in the server and username'));
      return api('', 20000).then(function (r) {
        var ui = r && r.user_info;
        if (!ui || ui.auth === 0 || ui.auth === '0') throw new Error('The username or password is wrong');
        if (ui.status && String(ui.status).toLowerCase() !== 'active') throw new Error('This account is ' + String(ui.status).toLowerCase());
        acct.alt = otherBase(acct.server, r.server_info);
        return { server: acct.server, user: acct.user, pass: acct.pass, expires: ui.exp_date ? Number(ui.exp_date) * 1000 : 0,
          alt: otherBase(acct.server, r.server_info), maxConnections: Number(ui.max_connections) || 0, formats: Array.isArray(ui.allowed_output_formats) ? ui.allowed_output_formats : [] };
      });
    },

    /** The account as the provider sees it now (active_cons, max_connections, status). */
    status: function () { return api('', 10000).then(function (r) { return (r && r.user_info) || null; }); },

    liveCategories: function () { return api('action=get_live_categories').then(list); },
    live: function () { return api('action=get_live_streams', 90000).then(list); },
    filmCategories: function () { return api('action=get_vod_categories').then(list); },
    films: function () { return api('action=get_vod_streams', 90000).then(list); },
    seriesCategories: function () { return api('action=get_series_categories').then(list); },
    series: function () { return api('action=get_series', 90000).then(list); },
    seriesInfo: function (id) { return api('action=get_series_info&series_id=' + q(id)); },
    filmInfo: function (id) { return api('action=get_vod_info&vod_id=' + q(id)); },
    shortEpg: function (id) { return api('action=get_short_epg&stream_id=' + q(id) + '&limit=2', 10000); },

    /** Where a channel plays from: plain MPEG-TS (`plain`), or the segmented form (HLS). */
    liveUrl: function (id, plain, alt) {
      return base(alt) + '/live/' + q(acct.user) + '/' + q(acct.pass) + '/' + id + (plain ? '.ts' : '.m3u8');
    },
    filmUrl: function (id, ext, alt) {
      return base(alt) + '/movie/' + q(acct.user) + '/' + q(acct.pass) + '/' + id + '.' + (ext || 'mp4');
    },
    episodeUrl: function (id, ext, alt) {
      return base(alt) + '/series/' + q(acct.user) + '/' + q(acct.pass) + '/' + id + '.' + (ext || 'mp4');
    },

    /**
     * What a title is known by when copies are compared: the name without a provider's prefix ("EN - ", "4K|"),
     * tags ("[Multi-Audio]", "(Tamil)"), its year and quality words; lower case, letters and digits only.
     * "The Demonologist (2019)", "EN| The Demonologist 4K" and "The Demonologist [MULTI]" are one title.
     */
    identity: function (name) {
      var known = ids[name];
      if (known !== undefined) return known;
      var s = String(name || '').replace(/^[A-Z]{2,3}\s*[|:\-]\s*/, '').replace(/^(4K|FHD|HD|UHD)\s*[|:\-]\s*/i, '')
        .replace(/[\[\(][^\])]*[\]\)]/g, ' ').replace(/\b(19|20)\d\d\b/g, ' ')
        .replace(/\b(4k|uhd|fhd|hd|hevc|x265|x264|multi|dual|audio|sub|dubbed|hindi|tamil|telugu|english)\b/gi, ' ');
      var plain = s.toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/&/g, 'and').replace(/[^a-z0-9]/g, '');
      return (ids[name] = plain || String(name || '').toLowerCase().trim());
    },

    /** EPG titles and descriptions come base64-encoded. */
    unb64: function (s) {
      try { return decodeURIComponent(escape(atob(s || ''))); } catch (e) { return s || ''; }
    }
  };
})();
