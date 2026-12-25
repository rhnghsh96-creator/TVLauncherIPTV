/*
 * "Type on your phone": while a code is on the TV's screen, a small page is served to the home network. One Send and it
 * shuts; Back or five minutes shut it too. The page is behind a one-time secret in its address (24 random bytes) and is
 * plain HTTP at home, like the TV's own remote pages. Nothing typed is logged, kept here or sent anywhere but the app.
 * Runs in the TV's own Node (ES5 only).
 */
var Service = require('webos-service'), http = require('http'), os = require('os'), crypto = require('crypto');
var service = new Service('com.tvhome.stage.phone');
var server = null, timer = null, waiting = null, awake = null, tries = 0;

function shut(why) {
  if (timer) clearTimeout(timer);
  if (server) try { server.close(); } catch (e) { }
  if (waiting && why) try { waiting.respond({ returnValue: true, closed: why }); } catch (e) { }
  if (awake) try { service.activityManager.complete(awake); } catch (e) { }
  server = timer = waiting = awake = null; tries = 0;
}

function address() {
  var all = os.networkInterfaces(), found = '';
  Object.keys(all).forEach(function (n) { all[n].forEach(function (a) { if (!found && (a.family === 'IPv4' || a.family === 4) && !a.internal && /^(10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.)/.test(a.address)) found = a.address; }); });
  return found;
}

function esc(s) { return String(s).replace(/[&<>"']/g, function (c) { return '&#' + c.charCodeAt(0) + ';'; }); }

function page(title, boxes, done) {
  var form = done ? '<p class="ok">Sent. You can put the phone down.</p>' : '<form method="post">' + boxes.map(function (b, i) {
    return '<label>' + esc(b.label) + '<input name="f' + i + '" type="' + (b.secret ? 'password' : 'text') + '" autocomplete="off" autocapitalize="none" autocorrect="off" spellcheck="false" maxlength="600"' + (i ? '' : ' autofocus') + (b.hint ? ' placeholder="' + esc(b.hint) + '"' : '') + '></label>';
  }).join('') + '<button>Send to the TV</button></form>';
  return '<!DOCTYPE html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="referrer" content="no-referrer"><title>Stage</title><style>body{margin:0;background:#0b0c10;color:#fff;font:17px -apple-system,Roboto,sans-serif;padding:32px 24px}h1{font-weight:500;font-size:26px}label{display:block;margin:22px 0 0;color:#aab;font-size:14px}input{display:block;box-sizing:border-box;width:100%;margin-top:8px;padding:15px;font-size:17px;border-radius:14px;border:1px solid #445;background:#1a1c24;color:#fff}button{margin-top:30px;width:100%;padding:17px;font-size:18px;font-weight:600;border:0;border-radius:28px;background:#fff;color:#111}.ok{font-size:20px;margin-top:40px}</style><h1>' + esc(title) + '</h1>' + form;
}

/** {title, boxes: [{label, secret, hint}]}, subscribed: answers {link}, then {values: [...]} or {closed: why}. */
service.register('open', function (message) {
  shut('another');
  var boxes = (message.payload.boxes || []).slice(0, 5), title = message.payload.title || 'Stage', ip = address();
  if (!ip || !boxes.length) { message.respond({ returnValue: false, errorText: 'no network' }); return; }
  var path = '/' + crypto.randomBytes(24).toString('base64').replace(/\+/g, '-').replace(/\//g, '_');
  waiting = message;
  service.activityManager.create('phone', function (a) { awake = a; });
  server = http.createServer(function (req, res) {
    var send = function (code, body) { res.writeHead(code, { 'Content-Type': 'text/html; charset=utf-8', 'Cache-Control': 'no-store', 'Content-Security-Policy': "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'", 'Connection': 'close' }); res.end(body); };
    if (req.url !== path) { send(404, ''); if (++tries > 40) shut('too many tries'); return; }
    if (req.method === 'GET') { send(200, page(title, boxes, false)); return; }
    if (req.method !== 'POST') { send(405, ''); return; }
    var body = '', over = false;
    req.on('data', function (d) { body += d; if (body.length > 8192 && !over) { over = true; req.destroy(); } });
    req.on('end', function () {
      if (over || !waiting) return;
      var got = {}, w = waiting;
      body.split('&').forEach(function (p) { var i = p.indexOf('='); try { got[p.slice(0, i)] = decodeURIComponent(p.slice(i + 1).replace(/\+/g, ' ')); } catch (e) { } });
      send(200, page(title, boxes, true));
      waiting = null;
      w.respond({ returnValue: true, values: boxes.map(function (b, i) { return String(got['f' + i] || '').slice(0, 600); }) });
      setTimeout(function () { shut(); }, 400);
    });
  });
  server.on('error', function () { shut('error'); });
  server.listen(0, ip, function () { message.respond({ returnValue: true, subscribed: true, link: 'http://' + ip + ':' + server.address().port + path }); });
  timer = setTimeout(function () { shut('time'); }, 300000);
});
service.register('close', function (message) { shut(); message.respond({ returnValue: true }); });
