/*
 * What only a TV's own app can do, on LG sets: the TV's volume, its inputs, being spoken to, and the Magic Remote's wheel.
 * Everything here is a bonus: a TV that refuses any of it (or a browser on a computer) loses nothing else.
 *   Volume   luna://com.webos.audio volumeUp, volumeDown (documented by LG; there is no way to read the level).
 *   Inputs   the TV's own input apps, com.webos.app.hdmi1 and so on (not documented; long in common use).
 *   Voice    data-webos-voice-intent and the webOSVoice event, as LG's own toolkit Enact uses them (a trial: LG says
 *            elsewhere that outside apps get no voice control).
 */
var LG = (function () {
  function able() { return typeof PalmServiceBridge !== 'undefined'; }
  function call(uri, params, then) {
    if (!able()) { if (then) then(false); return; }
    try {
      var b = new PalmServiceBridge();
      b.onservicecallback = function (r) { var ok = false; try { ok = JSON.parse(r).returnValue !== false; } catch (e) { } if (then) then(ok); };
      b.call('luna://' + uri, JSON.stringify(params || {}));
    } catch (e) { if (then) then(false); }
  }

  // ---- volume: a fade before the sleep timer stops things, put back after ----
  var lowered = 0, fade = 0;
  function fadeOut(ms, steps) {
    if (fade || !able()) return;
    fade = setInterval(function () { if (lowered >= steps) { clearInterval(fade); fade = 0; return; } call('com.webos.audio/volumeDown', {}, function (ok) { if (ok) lowered++; }); }, ms / steps);
  }
  /** The volume as it was; `quietly` waits until nothing plays. */
  function fadeBack() {
    clearInterval(fade); fade = 0;
    var n = lowered; lowered = 0;
    (function up() { if (n-- > 0) { call('com.webos.audio/volumeUp'); setTimeout(up, 80); } })();
  }

  // ---- inputs ----
  function inputs() {
    Menu.open('Switch the TV to', [1, 2, 3, 4].map(function (n) { return { label: 'HDMI ' + n, act: function () { call('com.webos.applicationManager/launch', { id: 'com.webos.app.hdmi' + n }, function (ok) { if (!ok) UI.toast('This TV has no HDMI ' + n + ', or won\'t let Stage open it'); }); } }; })
      .concat([{ label: 'The TV\'s own channels', act: function () { call('com.webos.applicationManager/launch', { id: 'com.webos.app.livetv' }, function (ok) { if (!ok) UI.toast('That didn\'t open'); }); } },
        { label: 'Show an input in the corner', value: 'Trial', act: function () { Menu.open('In the corner', [1, 2, 3, 4].map(function (n) { return { label: 'HDMI ' + n, act: function () { Player.showInput(n); } }; }), null, inputs); } }]));
  }

  // ---- voice ----
  var saidAt = 0;
  /** Makes an element answer to its name: "select The Dark Knight". */
  function sayable(el, act) {
    var n = el.querySelector && el.querySelector('.name, .set-name, .ep-title, .rlabel'), w = ((n || el).textContent || '').replace(/[^\p{L}\p{N}' ]/gu, ' ').replace(/\s+/g, ' ').trim();
    if (!w || w.length > 80) return;
    el.setAttribute('data-webos-voice-intent', 'Select');
    el.setAttribute('data-webos-voice-label', w);
    if (act) el.addEventListener('webOSVoice', function (e) { e.stopPropagation(); if (Date.now() - saidAt < 900) return; saidAt = Date.now(); act(el); });
  }
  /** "Play Oppenheimer", "next", "pause": heard by the page as a whole. */
  function listen(onPlay) {
    document.body.setAttribute('data-webos-voice-intent', 'PlayContent PlayListControl');
    document.body.addEventListener('webOSVoice', function (e) {
      var d = e.detail || {}, c = String(d.control || '').toLowerCase();
      if (d.intent === 'PlayContent' && d.value) onPlay(String(d.value));
      else if (Player.open()) Player.say(c);
    });
  }
  function justSaid() { return Date.now() - saidAt < 900; }

  // ---- the Magic Remote's wheel: scrolls what it points at ----
  addEventListener('wheel', function (e) {
    if (e.defaultPrevented || Menu.isOpen() && !e.target.closest('.menu-list')) return;
    if (Player.open()) { Player.wheel(e.deltaY, e.target); return; }
    if (e.target.closest('[class^="g-"], [class*=" g-"]')) return;       // the Guide has its own
    for (var p = e.target; p && p !== document.body; p = p.parentElement) {
      if (p.scrollHeight > p.clientHeight + 4 && /hidden|auto|scroll/.test(getComputedStyle(p).overflowY) && !p.classList.contains('strip') && !p.classList.contains('chips')) {
        p.scrollTop += (e.deltaY > 0 ? 1 : -1) * 240;
        var g = p.querySelector('.grid');
        if (g && g._more && p.scrollTop + p.clientHeight > p.scrollHeight - 900) g._more();
        return;
      }
    }
  }, { passive: true });

  /** Arrows at the ends of a row, for the pointer: a row is wider than the screen and has no scroll bar. */
  function arrows(strip) {
    var row = strip.parentElement;
    [['‹', -1, 'left'], ['›', 1, 'right']].forEach(function (a) {
      var b = UI.h('div', 'row-arrow ' + a[2]);
      b.appendChild(UI.icon('next'));
      b.addEventListener('click', function (e) { e.stopPropagation(); strip.scrollBy({ left: a[1] * strip.clientWidth * 0.8, behavior: 'smooth' }); });
      row.appendChild(b);
    });
  }

  return { able: able, call: call, fadeOut: fadeOut, fadeBack: fadeBack, lowered: function () { return lowered; }, inputs: inputs, sayable: sayable, listen: listen, justSaid: justSaid, arrows: arrows };
})();
