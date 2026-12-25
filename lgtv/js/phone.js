/* Typing on a phone: the TV's helper (service/index.js) serves a one-time page; this shows its code and hands back the words. */
var Phone = (function () {
  var bridge = null, el = null, on = false;
  function call(method, params, answer) {
    var b = new PalmServiceBridge();
    b.onservicecallback = function (r) { var a; try { a = JSON.parse(r); } catch (e) { a = { returnValue: false }; } answer(a); };
    b.call('luna://com.tvhome.stage.phone/' + method, JSON.stringify(params));
    return b;
  }
  function hide() { on = false; if (el) el.remove(); el = null; if (bridge) try { bridge.cancel(); } catch (e) { } bridge = null; }
  function stop() { if (!on) return; hide(); call('close', {}, function () { }); }

  document.addEventListener('keydown', function (e) {
    if (!on) return;
    e.preventDefault(); e.stopImmediatePropagation();
    if (e.keyCode === Keys.BACK || e.keyCode === Keys.ESC || e.keyCode === Keys.OK) stop();
  }, true);

  return {
    able: function () { return typeof PalmServiceBridge !== 'undefined'; },
    /** boxes: [{label, secret, hint}]; `done` gets the words typed, in the same order. */
    ask: function (title, boxes, done) {
      if (on) return;
      on = true;
      el = UI.h('div', 'phone');
      var card = UI.h('div', 'phone-card'), pic = UI.h('div', 'phone-qr'), w = UI.h('div', 'phone-words');
      w.appendChild(UI.h('div', 'phone-kicker', 'TYPE ON YOUR PHONE'));
      w.appendChild(UI.h('div', 'page-title', title));
      var how = UI.h('div', 'lede', 'Getting the code ready…');
      w.appendChild(how);
      card.appendChild(pic); card.appendChild(w); el.appendChild(card);
      document.body.appendChild(el);
      bridge = call('open', { title: title, boxes: boxes, subscribe: true }, function (r) {
        if (!on) return;
        if (r.link) {
          var q = QR.draw(r.link, 460); if (q) pic.appendChild(q);
          how.innerHTML = '';
          ['1.  Put the phone on the same Wi-Fi as this TV.', '2.  Point its camera at the code and open the link.', '3.  Type or paste, then Send.'].forEach(function (l) { how.appendChild(UI.h('div', '', l)); });
          how.appendChild(UI.h('div', 'phone-small', 'It goes straight to this TV over your own Wi-Fi. The page closes after one Send. Back cancels.'));
        } else if (r.values) { hide(); done(r.values); }
        else if (r.closed) { hide(); if (r.closed === 'time') UI.toast('The code ran out. Try again.'); }
        else { how.textContent = 'This TV couldn\'t open the page (' + (r.errorText || 'no answer') + '). Back, then type with the remote.'; }
      });
    }
  };
})();
