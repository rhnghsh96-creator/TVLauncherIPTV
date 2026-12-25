/*
 * Remote control: arrow keys move between the elements marked `.f` on the screen in front (the nearest one in that
 * direction), OK presses, Back goes back. The Magic Remote's pointer works too: pointing at an element selects it.
 */
var Keys = {
  LEFT: 37, UP: 38, RIGHT: 39, DOWN: 40, OK: 13, BACK: 461, BACKSPACE: 8, ESC: 27,
  INFO: 457, PLAY: 415, PAUSE: 19, PLAYPAUSE: 10252, STOP: 413, FF: 417, RW: 412,
  CH_UP: 33, CH_DOWN: 34, RED: 403, GREEN: 404, YELLOW: 405, BLUE: 406
};

var Nav = (function () {
  var root = null, current = null, holding = 0, held = false;

  function visible(el) {
    if (!el.offsetParent && getComputedStyle(el).position !== 'fixed') return false;
    var r = el.getBoundingClientRect();
    return r.width > 0 && r.height > 0;
  }

  function all() {
    return root ? Array.prototype.filter.call(root.querySelectorAll('.f'), visible) : [];
  }

  function focus(el, quiet) {
    if (!el) return;
    if (current && current !== el) current.classList.remove('on');
    current = el;
    var strip = el.closest('.strip'); if (strip) strip._last = el;
    el.classList.add('on');
    if (!quiet) keepInView(el);
    if (el.tagName === 'INPUT') el.focus(); else if (document.activeElement && document.activeElement.tagName === 'INPUT') document.activeElement.blur();
    if (el._onFocus) el._onFocus(el);
  }

  /** Scrolls the element's scroller (rows sideways, pages down) just enough to show it whole. */
  function keepInView(el) {
    var p = el.parentElement;
    while (p && p !== document.body) {
      var cs = getComputedStyle(p);
      var r = el.getBoundingClientRect(), pr = p.getBoundingClientRect(), k = Fit.scale;
      if (/(auto|scroll|hidden)/.test(cs.overflowX) && p.scrollWidth > p.clientWidth) {
        var pad = 60 * k;
        if (r.left < pr.left + pad) p.scrollLeft -= (pr.left + pad - r.left) / k;
        else if (r.right > pr.right - pad) p.scrollLeft += (r.right - pr.right + pad) / k;
      }
      if (/(auto|scroll|hidden)/.test(cs.overflowY) && p.scrollHeight > p.clientHeight) {
        var padY = 90 * k;
        r = el.getBoundingClientRect();
        if (r.top < pr.top + padY) p.scrollTop -= (pr.top + padY - r.top) / k;
        else if (r.bottom > pr.bottom - padY) p.scrollTop += (r.bottom - pr.bottom + padY) / k;
      }
      p = p.parentElement;
    }
  }

  /** The nearest element in a direction: in line first, then close, as a remote user expects. */
  function next(dir) {
    if (!current || !document.body.contains(current)) return all()[0];
    var c = current.getBoundingClientRect(), cx = c.left + c.width / 2, cy = c.top + c.height / 2;
    var best = null, bestScore = Infinity;
    all().forEach(function (el) {
      if (el === current) return;
      var r = el.getBoundingClientRect(), x = r.left + r.width / 2, y = r.top + r.height / 2;
      var main, cross;
      if (dir === 'left') { if (r.right > c.left + 4) return; main = c.left - r.right; cross = Math.abs(y - cy); }
      else if (dir === 'right') { if (r.left < c.right - 4) return; main = r.left - c.right; cross = Math.abs(y - cy); }
      else if (dir === 'up') { if (r.bottom > c.top + 4) return; main = c.top - r.bottom; cross = Math.abs(x - cx); }
      else { if (r.top < c.bottom - 4) return; main = r.top - c.bottom; cross = Math.abs(x - cx); }
      // Elements sharing the row (or column) win over closer ones off to the side.
      var overlap = (dir === 'left' || dir === 'right')
        ? Math.min(r.bottom, c.bottom) - Math.max(r.top, c.top)
        : Math.min(r.right, c.right) - Math.max(r.left, c.left);
      var score = Math.max(0, main) + cross * (overlap > 0 ? 0.3 : 2.5) + (overlap > 0 ? 0 : 400);
      if (score < bestScore) { bestScore = score; best = el; }
    });
    // Up and Down go to where the viewer expects, not only to what is nearest: the tab they are on, the chip that is
    // chosen, and in a row the tile they left it on.
    if (best && (dir === 'up' || dir === 'down')) {
      var bar = best.closest('.tabs, .chips, .segments'), strip = best.closest('.strip'), to = null;
      if (bar && !bar.contains(current)) to = bar.querySelector('.current');
      else if (strip && !strip.contains(current) && strip._last && strip._last.isConnected) to = strip._last;
      if (to && visible(to)) best = to;
    }
    return best;
  }

  return {
    /** A new screen: its root holds the focusable elements; `first` (or the first one) gets the selector. */
    screen: function (el, first) {
      root = el;
      if (current) current.classList.remove('on');
      current = null;
      focus(first || all()[0]);                        // scrolled into view: a far category must not leave the selector off screen
    },
    focus: focus,
    current: function () { return current; },
    move: function (dir) {
      var n = next(dir);
      if (n) { focus(n); return true; }
      return false;
    },
    /** OK went down: a tile with a menu waits to see whether it is held; anything else acts at once. */
    okDown: function (repeat, menu) {
      var el = current, me = this;
      if (repeat || holding) return;
      if (!el || !el._x) { me.press(); return; }
      holding = setTimeout(function () { holding = 0; held = true; menu(el); }, 600);
    },
    okUp: function () { if (holding) { clearTimeout(holding); holding = 0; this.press(); } held = false; },
    cancelHold: function () { clearTimeout(holding); holding = 0; },
    press: function () {
      if (current && current._onOk) current._onOk(current);
      else if (current) current.click();
    },
    /** Marks an element as selectable, with what OK does on it. */
    make: function (el, onOk, onFocus) {
      el.classList.add('f');
      if (onOk) el._onOk = onOk;
      if (onFocus) el._onFocus = onFocus;
      if (typeof LG !== 'undefined') LG.sayable(el, onOk);
      el.addEventListener('contextmenu', function (e) { e.preventDefault(); });
      el.addEventListener('mouseenter', function () { focus(el, true); });
      el.addEventListener('click', function (e) { if (el.tagName !== 'INPUT') { e.preventDefault(); if (held) { held = false; return; } if (typeof LG !== 'undefined' && LG.justSaid()) return; focus(el, true); if (onOk) onOk(el); } });
      return el;
    }
  };
})();
