/* A QR code drawn on the TV (byte mode, lowest correction, ISO/IEC 18004), as on the Fire TV: QR.make(text) -> rows of booleans. */
var QR = (function () {
  var ECC = [-1, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18], BLOCKS = [-1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4];     // versions 1 to 10: up to 271 bytes
  function raw(v) { var r = (16 * v + 128) * v + 64; if (v >= 2) { var a = Math.floor(v / 7) + 2; r -= (25 * a - 10) * a - 55; if (v >= 7) r -= 36; } return r; }
  function cap(v) { return Math.floor(raw(v) / 8) - ECC[v] * BLOCKS[v]; }
  function mul(x, y) { var z = 0; for (var i = 7; i >= 0; i--) { z = (z << 1) ^ ((z >>> 7) * 0x11D); z ^= ((y >>> i) & 1) * x; } return z & 255; }
  function correct(part, n) {
    var d = [], i, j, root = 1, r = [];
    for (i = 0; i < n; i++) { d.push(i === n - 1 ? 1 : 0); r.push(0); }
    for (i = 0; i < n; i++) { for (j = 0; j < n; j++) { d[j] = mul(d[j], root); if (j + 1 < n) d[j] ^= d[j + 1]; } root = mul(root, 2); }
    part.forEach(function (b) { var f = b ^ r.shift(); r.push(0); for (var k = 0; k < n; k++) r[k] ^= mul(d[k], f); });
    return r;
  }
  function make(text) {
    var data = unescape(encodeURIComponent(text)).split('').map(function (c) { return c.charCodeAt(0); }), v = 1, i, j, k;
    while (v <= 10 && cap(v) - (v <= 9 ? 2 : 3) < data.length) v++;
    if (v > 10) return null;
    var bits = [], total = cap(v), size = v * 4 + 17, dark = [], fixed = [];
    function put(x, n) { for (var q = n - 1; q >= 0; q--) bits.push((x >>> q) & 1); }
    put(4, 4); put(data.length, v <= 9 ? 8 : 16); data.forEach(function (b) { put(b, 8); });
    put(0, Math.min(4, total * 8 - bits.length)); while (bits.length % 8) bits.push(0);
    for (var pad = 0xEC; bits.length < total * 8; pad ^= 0xEC ^ 0x11) put(pad, 8);
    var words = []; for (i = 0; i < bits.length; i += 8) words.push(parseInt(bits.slice(i, i + 8).join(''), 2));
    var all = Math.floor(raw(v) / 8), nb = BLOCKS[v], el = ECC[v], shorts = nb - all % nb, sl = Math.floor(all / nb), parts = [], eccs = [], out = [];
    for (i = 0, k = 0; i < nb; i++) { var len = sl - el + (i < shorts ? 0 : 1); parts.push(words.slice(k, k + len)); eccs.push(correct(words.slice(k, k + len), el)); k += len; }
    for (i = 0; i <= sl - el; i++) for (j = 0; j < nb; j++) if (i < parts[j].length) out.push(parts[j][i]);
    for (i = 0; i < el; i++) for (j = 0; j < nb; j++) out.push(eccs[j][i]);
    for (i = 0; i < size; i++) { dark.push([]); fixed.push([]); for (j = 0; j < size; j++) { dark[i].push(false); fixed[i].push(false); } }
    function fix(x, y, on) { dark[y][x] = !!on; fixed[y][x] = true; }
    for (i = 0; i < size; i++) { fix(6, i, i % 2 === 0); fix(i, 6, i % 2 === 0); }
    [[3, 3], [size - 4, 3], [3, size - 4]].forEach(function (c) { for (var dy = -4; dy <= 4; dy++) for (var dx = -4; dx <= 4; dx++) { var dist = Math.max(Math.abs(dx), Math.abs(dy)), x = c[0] + dx, y = c[1] + dy; if (x >= 0 && x < size && y >= 0 && y < size) fix(x, y, dist !== 2 && dist !== 4); } });
    var al = [];
    if (v > 1) { var n = Math.floor(v / 7) + 2, step = Math.floor((v * 4 + n * 2 + 1) / (n * 2 - 2)) * 2; al = [6]; for (i = n - 1, j = size - 7; i >= 1; i--, j -= step) al[i] = j; }
    al.forEach(function (ax, p) { al.forEach(function (ay, q) { if ((!p && !q) || (!p && q === al.length - 1) || (p === al.length - 1 && !q)) return; for (var dy = -2; dy <= 2; dy++) for (var dx = -2; dx <= 2; dx++) fix(ax + dx, ay + dy, Math.max(Math.abs(dx), Math.abs(dy)) !== 1); }); });
    var mask = 2, rem = 1 << 3 | mask, f = rem; for (i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
    f = (f << 10 | rem) ^ 0x5412; function b(q) { return (f >>> q) & 1; }
    for (i = 0; i <= 5; i++) fix(8, i, b(i)); fix(8, 7, b(6)); fix(8, 8, b(7)); fix(7, 8, b(8)); for (i = 9; i < 15; i++) fix(14 - i, 8, b(i));
    for (i = 0; i < 8; i++) fix(size - 1 - i, 8, b(i)); for (i = 8; i < 15; i++) fix(8, size - 15 + i, b(i)); fix(8, size - 8, true);
    if (v >= 7) { rem = v; for (i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25); var vb = v << 12 | rem; for (i = 0; i < 18; i++) { var on = (vb >>> i) & 1, s = size - 11 + i % 3, t = Math.floor(i / 3); fix(s, t, on); fix(t, s, on); } }
    for (i = 0, k = size - 1; k >= 1; k -= 2) { if (k === 6) k = 5; for (var up = 0; up < size; up++) for (j = 0; j < 2; j++) { var x = k - j, y = ((k + 1) & 2) === 0 ? size - 1 - up : up; if (!fixed[y][x]) { var bit = i < out.length * 8 ? (out[i >>> 3] >>> (7 - (i & 7))) & 1 : 0; i++; dark[y][x] = !!(bit ^ (x % 3 === 0 ? 1 : 0)); } } }
    return dark;
  }
  /** The code as a picture element, with the white border a camera needs. */
  function draw(text, px) {
    var m = make(text); if (!m) return null;
    var n = m.length + 8, d = ''; m.forEach(function (r, y) { r.forEach(function (on, x) { if (on) d += 'M' + (x + 4) + ' ' + (y + 4) + 'h1v1h-1z'; }); });
    var e = document.createElement('div'); e.className = 'qr'; e.innerHTML = '<svg viewBox="0 0 ' + n + ' ' + n + '" width="' + px + '" height="' + px + '" shape-rendering="crispEdges"><rect width="100%" height="100%" fill="#fff"/><path fill="#000" d="' + d + '"/></svg>';
    return e;
  }
  return { make: make, draw: draw };
})();
