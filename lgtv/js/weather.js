/* The weather line on the welcome screen, from Open-Meteo (no key, no account): "12°  Cloudy", kept half an hour. */
var Weather = (function () {
  var WORDS = { 0: 'Clear', 1: 'Mostly clear', 2: 'Partly cloudy', 3: 'Cloudy', 45: 'Fog', 48: 'Fog', 51: 'Drizzle', 53: 'Drizzle', 55: 'Drizzle',
    56: 'Freezing drizzle', 57: 'Freezing drizzle', 61: 'Light rain', 63: 'Rain', 65: 'Heavy rain', 66: 'Freezing rain', 67: 'Freezing rain',
    71: 'Light snow', 73: 'Snow', 75: 'Heavy snow', 77: 'Snow grains', 80: 'Showers', 81: 'Showers', 82: 'Heavy showers', 85: 'Snow showers',
    86: 'Snow showers', 95: 'Thunderstorms', 96: 'Thunderstorms', 99: 'Thunderstorms' };

  return {
    /** Resolves with {temp, words} for a place, or null; `unit` "F" for Fahrenheit. */
    now: function (lat, lon, unit) {
      var k = 'stage.wx.' + lat.toFixed(2) + ',' + lon.toFixed(2) + unit;
      try { var c = JSON.parse(localStorage.getItem(k) || 'null'); if (c && Date.now() - c.at < 30 * 60000) return Promise.resolve(c.v); } catch (e) { }
      var url = 'https://api.open-meteo.com/v1/forecast?latitude=' + lat + '&longitude=' + lon + '&current=temperature_2m,weather_code' + (unit === 'F' ? '&temperature_unit=fahrenheit' : '');
      return new Promise(function (resolve) {
        var x = new XMLHttpRequest();
        x.open('GET', url, true);
        x.timeout = 8000;
        x.onload = function () {
          try {
            var d = JSON.parse(x.responseText).current;
            var v = { temp: Math.round(d.temperature_2m), words: WORDS[d.weather_code] || '' };
            try { localStorage.setItem(k, JSON.stringify({ at: Date.now(), v: v })); } catch (e) { }
            resolve(v);
          } catch (e) { resolve(null); }
        };
        x.onerror = x.ontimeout = function () { resolve(null); };
        x.send();
      });
    }
  };
})();
