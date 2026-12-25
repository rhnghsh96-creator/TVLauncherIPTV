/*
 * The app is drawn for 1920x1080, which is what the TV gives it. In any other window (a browser on a computer) the
 * whole page is scaled to fit, so nothing is cut off. Fit.scale turns measured pixels back into the app's own.
 */
var Fit = (function () {
  var me = { scale: 1 };
  function fit() {
    var s = Math.min(innerWidth / 1920, innerHeight / 1080);
    me.scale = Math.abs(s - 1) < 0.01 ? 1 : s;
    var b = document.body;
    b.style.transformOrigin = '0 0';
    b.style.transform = me.scale === 1 ? '' : 'translate(' + Math.max(0, (innerWidth - 1920 * s) / 2) + 'px,' + Math.max(0, (innerHeight - 1080 * s) / 2) + 'px) scale(' + s + ')';
  }
  addEventListener('resize', fit);
  fit();
  return me;
})();
