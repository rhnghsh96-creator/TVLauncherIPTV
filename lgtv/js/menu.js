/*
 * A drop-down of choices over any screen, and the menu that holding OK (or the green button) opens on a tile.
 *   Menu.open('Sort by', [{label, value, on, act, stay, red}], at)
 * OK runs a row's act and closes (unless `stay`); Back closes, or goes back to the menu it came from (`from`).
 */
var Menu = (function () {
  var el = null, rows = [], at = 0, parent = null, list = [];

  function draw(title) {
    if (el) el.remove();
    el = UI.h('div', 'menu');
    var box = UI.h('div', 'menu-box');
    if (title) box.appendChild(UI.h('div', 'menu-title', title));
    var body = UI.h('div', 'menu-list');
    list = rows.map(function (r, i) {
      var e = UI.h('div', 'menu-row' + (r.on ? ' chosen' : '') + (r.red ? ' red' : ''));
      e.appendChild(UI.h('span', 'menu-tick', r.on ? '✓' : ''));
      e.appendChild(UI.h('span', 'menu-label', r.label));
      if (r.value) e.appendChild(UI.h('span', 'menu-value', r.value));
      e.addEventListener('mouseenter', function () { at = i; light(); });
      e.addEventListener('click', function (ev) { ev.stopPropagation(); at = i; choose(); });
      body.appendChild(e);
      return e;
    });
    box.appendChild(body);
    el.appendChild(box);
    el.addEventListener('click', function (ev) { if (ev.target === el) close(); });
    document.body.appendChild(el);
    light();
  }

  function light() {
    list.forEach(function (e, i) { e.classList.toggle('on', i === at); });
    var e = list[at];
    if (e) e.parentElement.scrollTop = Math.max(0, e.offsetTop - e.parentElement.clientHeight / 2 + e.offsetHeight / 2);
  }

  function choose() {
    var r = rows[at];
    if (!r || !r.act) return;
    if (!r.stay) shut();
    r.act();
  }

  function shut() { if (el) el.remove(); el = null; rows = []; parent = null; }
  function close() { var p = parent; shut(); if (p) p(); }

  document.addEventListener('keydown', function (e) {
    if (!el) return;
    e.preventDefault(); e.stopImmediatePropagation();
    var k = e.keyCode;
    if (k === Keys.UP) { at = (at + rows.length - 1) % rows.length; light(); }
    else if (k === Keys.DOWN) { at = (at + 1) % rows.length; light(); }
    else if (k === Keys.CH_UP || k === Keys.CH_DOWN) { at = Math.max(0, Math.min(rows.length - 1, at + (k === Keys.CH_UP ? -8 : 8))); light(); }
    else if (k === Keys.OK && !e.repeat) choose();
    else if (k === Keys.BACK || k === Keys.ESC || k === Keys.BACKSPACE || k === Keys.LEFT) close();
  }, true);

  return {
    open: function (title, items, start, from) {
      rows = items; parent = from || null;
      at = start != null && start >= 0 ? start : Math.max(0, items.map(function (r) { return !!r.on; }).indexOf(true));
      draw(title);
    },
    isOpen: function () { return !!el; },
    close: shut
  };
})();
