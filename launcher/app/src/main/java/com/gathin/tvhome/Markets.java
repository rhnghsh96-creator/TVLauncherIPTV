package com.gathin.tvhome;

import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Daily Brief's markets row: indices, the viewer's own stocks, and any crypto, currencies or commodities they
 * switched on. Each has its price, the day's change, the day's line and range, whether its market is open, and the
 * price after hours. Prices from Yahoo Finance's public chart service (no account): five minutes while a market is
 * open, half an hour while it is closed.
 */
final class Markets {
    private Markets() {
    }

    private static final String TAG = "Markets";
    private static final String PREF = "market_symbols";
    /** The family build's list (each build's own is in its person.xml, read by Person). Shown until the viewer changes the list: the three US indices and India's Nifty 50. */
    static final String DEFAULTS = "^GSPC,^IXIC,^DJI,^NSEI";

    /** Ready to switch on in "Add to Markets": {group, symbol, name}. Their names are also the names shown on the cards. */
    static final String[][] READY = {
            {"INDICES", "^GSPC", "S&P 500"}, {"INDICES", "^IXIC", "Nasdaq"}, {"INDICES", "^DJI", "Dow Jones"},
            {"INDICES", "^RUT", "Russell 2000"}, {"INDICES", "^NSEI", "Nifty 50"}, {"INDICES", "^BSESN", "Sensex"},
            {"INDICES", "^FTSE", "FTSE 100"},
            {"CRYPTO", "BTC-USD", "Bitcoin"}, {"CRYPTO", "ETH-USD", "Ethereum"}, {"CRYPTO", "SOL-USD", "Solana"},
            {"CURRENCIES", "INR=X", "USD / INR"}, {"CURRENCIES", "EURUSD=X", "EUR / USD"}, {"CURRENCIES", "GBPUSD=X", "GBP / USD"},
            {"CURRENCIES", "JPY=X", "USD / JPY"},
            {"COMMODITIES", "GC=F", "Gold"}, {"COMMODITIES", "SI=F", "Silver"}, {"COMMODITIES", "CL=F", "Crude oil"},
    };

    /** Whether a market is trading now. ALWAYS: a market that trades around the clock (crypto), so no dot is shown. */
    static final int CLOSED = 0, OPEN = 1, PRE = 2, AFTER = 3, ALWAYS = 4;

    static final class Quote {
        String symbol = "", name = "", currency = "", type = "";
        double price, previous, low, high;
        double ext;                            // the latest price outside the regular session; 0 if none
        double[] day = new double[0];          // the regular session's prices, oldest first, for the little line
        long preStart, regStart, regEnd, postEnd, extAt, at;   // seconds, as Yahoo gives them; `at` is milliseconds
        long lastTrade;                        // seconds: Yahoo's regularMarketTime, the latest trade; 0 if not given

        double change() {
            return previous == 0 ? 0 : (price - previous) / previous * 100.0;
        }

        /** The after-hours (or pre-market) change against the regular price. */
        double extChange() {
            return price == 0 || ext == 0 ? 0 : (ext - price) / price * 100.0;
        }

        boolean index() {
            return "INDEX".equals(type) || symbol.startsWith("^");
        }

        int state(long nowSec) {
            int s = Markets.state(nowSec, preStart, regStart, regEnd, postEnd, "CRYPTOCURRENCY".equals(type));
            // An index is worked out only in the regular session: Yahoo's pre and post windows for ^GSPC are the
            // stocks' extended hours, not the index's.
            if (index() && (s == PRE || s == AFTER)) return CLOSED;
            if (s == OPEN && quiet(type, lastTrade, nowSec)) return CLOSED;
            return s;
        }
    }

    /** Open, closed, pre-market or after hours at `now`, from the day's trading periods (all in seconds). */
    static int state(long now, long preStart, long regStart, long regEnd, long postEnd, boolean allDay) {
        if (allDay) return ALWAYS;
        if (regStart == 0 || regEnd == 0) return CLOSED;
        if (now >= regStart && now < regEnd) return OPEN;
        if (preStart > 0 && preStart < regStart && now >= preStart && now < regStart) return PRE;
        if (postEnd > regEnd && now >= regEnd && now < postEnd) return AFTER;
        return CLOSED;
    }

    /**
     * Whether a market Yahoo says is in its session is in fact shut. For futures (gold, silver, oil) and currencies
     * Yahoo gives a whole-day window even when the exchange is closed (all of Sunday until CME opens at 6 PM Eastern,
     * the daily break): there it is open only while trades come, the latest within half an hour.
     */
    static boolean quiet(String type, long lastTradeSec, long nowSec) {
        if (!"FUTURE".equals(type) && !"CURRENCY".equals(type)) return false;
        return lastTradeSec > 0 && nowSec - lastTradeSec > 30 * 60;
    }

    /** "Market open", "Pre-market", "After hours", "Market closed"; "" for a market that never closes. */
    static String stateWords(int state) {
        switch (state) {
            case OPEN: return "Market open";
            case PRE: return "Pre-market";
            case AFTER: return "After hours";
            case CLOSED: return "Market closed";
            default: return "";
        }
    }

    private static final Map<String, Quote> quotes = new ConcurrentHashMap<>();
    private static volatile boolean busy;

    static List<String> symbols(SharedPreferences p) {
        String s = p.getString(PREF, Person.markets);
        List<String> out = new ArrayList<>();
        for (String x : s.split(",")) if (!x.trim().isEmpty() && !out.contains(x.trim())) out.add(x.trim());
        return out;
    }

    static boolean has(SharedPreferences p, String symbol) {
        return symbols(p).contains(symbol);
    }

    static void add(SharedPreferences p, String symbol) {
        p.edit().putString(PREF, android.text.TextUtils.join(",", added(symbols(p), symbol))).apply();
    }

    /**
     * The list with `symbol` in it. An index from the ready lists goes back among the indices in the ready lists'
     * order (S&P 500 first); anything else goes at the end.
     */
    static List<String> added(List<String> all, String symbol) {
        List<String> out = new ArrayList<>(all);
        if (out.contains(symbol)) return out;
        int rank = readyIndex(symbol);
        if (rank >= 0) {
            for (int i = 0; i < out.size(); i++) {
                int r = readyIndex(out.get(i));
                if (r < 0 || r > rank) {
                    out.add(i, symbol);
                    return out;
                }
            }
        }
        out.add(symbol);
        return out;
    }

    /** Where an index stands in the ready lists, or -1 for anything that is not a ready index. */
    private static int readyIndex(String symbol) {
        for (int i = 0; i < READY.length; i++) if ("INDICES".equals(READY[i][0]) && READY[i][1].equals(symbol)) return i;
        return -1;
    }

    static void remove(SharedPreferences p, String symbol) {
        List<String> all = symbols(p);
        all.remove(symbol);
        p.edit().putString(PREF, android.text.TextUtils.join(",", all)).apply();
    }

    /** The name a symbol has in the ready lists, or null. */
    static String readyName(String symbol) {
        for (String[] r : READY) if (r[1].equals(symbol)) return r[2];
        return null;
    }

    /** What is known for a symbol now, or null. */
    static Quote get(String symbol) {
        return quotes.get(symbol);
    }

    /** The card's name: the ready lists' name, else Yahoo's without "Inc." and the like (the symbol if it is long). */
    static String label(Quote q) {
        String ready = readyName(q.symbol);
        if (ready != null) return ready;
        String n = q.name.isEmpty() ? q.symbol : q.name;
        n = n.replaceAll("(?i),? (inc\\.?|corporation|corp\\.?|ltd\\.?|limited|plc|holdings)$", "").trim();
        return n.length() > 18 ? q.symbol : n;
    }

    /**
     * The order of the cards: indices first, in the order they were added; then everything else by the size of
     * today's move, up or down. Symbols with no price yet keep their place after the indices.
     */
    static List<String> order(List<String> symbols, Map<String, Quote> known) {
        List<String> idx = new ArrayList<>(), rest = new ArrayList<>();
        for (String s : symbols) {
            Quote q = known.get(s);
            if (s.startsWith("^") || (q != null && q.index())) idx.add(s);
            else rest.add(s);
        }
        final Map<String, Quote> k = known;
        Collections.sort(rest, (x, y) -> {
            Quote a = k.get(x), b = k.get(y);
            if (a == null || b == null) return a == null && b == null ? 0 : a == null ? 1 : -1;
            return Double.compare(Math.abs(b.change()), Math.abs(a.change()));
        });
        idx.addAll(rest);
        return idx;
    }

    /** The order drawn last, with symbols taken off removed and new ones at the end. */
    static List<String> keep(List<String> last, List<String> symbols) {
        List<String> out = new ArrayList<>();
        for (String s : last) if (symbols.contains(s)) out.add(s);
        for (String s : symbols) if (!out.contains(s)) out.add(s);
        return out;
    }

    /** Symbols whose last fetch failed, and when: not asked again for two minutes, and shown as unavailable. */
    private static final Map<String, Long> failedAt = new ConcurrentHashMap<>();

    static boolean failed(String symbol) {
        Long t = failedAt.get(symbol);
        return t != null && System.currentTimeMillis() - t < 2 * 60_000L;
    }

    static List<String> order(List<String> symbols) {
        return order(symbols, quotes);
    }

    /** Fetches every symbol whose price is out of date, then runs `done` on the main thread. */
    static void refresh(final SharedPreferences p, final Runnable done) {
        if (busy) return;
        final List<String> want = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (String s : symbols(p)) {
            Quote q = quotes.get(s);
            if (failed(s)) continue;                       // tried a moment ago; the next refresh asks again
            if (q == null) {
                want.add(s);
                continue;
            }
            int st = q.state(now / 1000);
            long fresh = st == CLOSED ? 30 * 60_000L : 5 * 60_000L;
            if (now - q.at > fresh) want.add(s);
        }
        if (want.isEmpty()) return;
        busy = true;
        Ui.work(() -> {
            boolean any = false;
            try {
                for (String s : want) {
                    Quote q = fetch(s);
                    if (q != null) {
                        quotes.put(s, q);
                        failedAt.remove(s);
                    } else {
                        // Always noted, also when an older price is kept on the card: the redraw below asks again,
                        // and without the note a dropped connection would be asked at once, over and over.
                        failedAt.put(s, System.currentTimeMillis());
                    }
                    any = true;                    // a card changes either way: a price, or "Unavailable"
                }
            } finally {
                busy = false;
            }
            // Drawn again either way; the redraw asks for anything added meanwhile (the refresh skipped it as busy).
            if (any && done != null) new android.os.Handler(android.os.Looper.getMainLooper()).post(done);
        });
    }

    private static Quote fetch(String symbol) {
        try {
            JSONObject r = new JSONObject(Weather.get("https://query1.finance.yahoo.com/v8/finance/chart/"
                    + URLEncoder.encode(symbol, "UTF-8") + "?range=1d&interval=15m&includePrePost=true"))
                    .getJSONObject("chart").getJSONArray("result").getJSONObject(0);
            return parse(symbol, r);
        } catch (Exception e) {
            Log.w(TAG, "quote failed: " + e.getClass().getSimpleName());
            return null;
        }
    }

    /** One chart answer as a quote. Kept apart from the network so it can be checked on the computer. */
    static Quote parse(String symbol, JSONObject r) throws Exception {
        JSONObject m = r.getJSONObject("meta");
        Quote q = new Quote();
        q.symbol = symbol;
        q.name = m.optString("shortName", m.optString("longName", symbol));
        q.currency = m.optString("currency", "");
        q.type = m.optString("instrumentType", "");
        q.price = m.optDouble("regularMarketPrice", 0);
        q.previous = m.optDouble("chartPreviousClose", m.optDouble("previousClose", 0));
        q.low = m.optDouble("regularMarketDayLow", 0);
        q.high = m.optDouble("regularMarketDayHigh", 0);
        q.lastTrade = m.optLong("regularMarketTime", 0);
        JSONObject per = m.optJSONObject("currentTradingPeriod");
        if (per != null) {
            JSONObject pre = per.optJSONObject("pre"), reg = per.optJSONObject("regular"), post = per.optJSONObject("post");
            if (pre != null) q.preStart = pre.optLong("start");
            if (reg != null) {
                q.regStart = reg.optLong("start");
                q.regEnd = reg.optLong("end");
            }
            if (post != null) q.postEnd = post.optLong("end");
        }
        JSONArray ts = r.optJSONArray("timestamp");
        JSONArray close = r.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0).optJSONArray("close");
        List<Double> pts = new ArrayList<>();
        for (int i = 0; close != null && i < close.length(); i++) {
            if (close.isNull(i)) continue;
            long t = ts != null && i < ts.length() ? ts.optLong(i) : 0;
            boolean regular = t == 0 || q.regStart == 0 || (t >= q.regStart && t < q.regEnd);
            if (regular) pts.add(close.getDouble(i));
            else if (t > q.extAt) {                // the latest price before or after the regular session
                q.extAt = t;
                q.ext = close.getDouble(i);
            }
        }
        q.day = new double[pts.size()];
        for (int i = 0; i < q.day.length; i++) q.day[i] = pts.get(i);
        // The day's range includes the price itself (Yahoo's low and high can lag it by a few minutes).
        if (q.low <= 0 || q.low > q.price) q.low = q.price;
        if (q.high < q.price) q.high = q.price;
        q.at = System.currentTimeMillis();
        return q.price > 0 ? q : null;
    }

    /**
     * The price outside the regular session to show now, or 0: after hours once the market has closed, pre-market
     * before it opens. Not for indices and markets that never close.
     */
    static double extNow(Quote q, long nowSec) {
        int st = q.state(nowSec);
        if (q.ext <= 0 || q.index() || st == OPEN || st == ALWAYS) return 0;
        if (st == PRE) return q.extAt >= q.preStart && q.extAt < q.regStart ? q.ext : 0;
        return q.extAt >= q.regEnd ? q.ext : 0;          // after hours, or closed after an after-hours session
    }

    /** Companies, funds, currencies and more matching words ("nvidia", "gold"): {symbol, name, exchange}. Off the main thread. */
    static List<String[]> search(String words) {
        List<String[]> out = new ArrayList<>();
        try {
            JSONArray qs = new JSONObject(Weather.get("https://query1.finance.yahoo.com/v1/finance/search?quotesCount=10&newsCount=0&q="
                    + URLEncoder.encode(words, "UTF-8"))).optJSONArray("quotes");
            List<String> kinds = Arrays.asList("EQUITY", "ETF", "INDEX", "CRYPTOCURRENCY", "MUTUALFUND", "CURRENCY", "FUTURE");
            for (int i = 0; qs != null && i < qs.length(); i++) {
                JSONObject q = qs.getJSONObject(i);
                if (!kinds.contains(q.optString("quoteType"))) continue;
                out.add(new String[]{q.optString("symbol"), q.optString("shortname", q.optString("longname", q.optString("symbol"))).replaceAll("\\s+", " ").trim(),
                        q.optString("exchDisp", "")});
            }
        } catch (Exception e) {
            Log.w(TAG, "search failed: " + e.getClass().getSimpleName());
        }
        return out;
    }

    /** Headlines about a stock (or an index): {title, publisher, time in ms, picture}. Kept 15 minutes. Off the main thread. */
    private static final Map<String, List<String[]>> news = new ConcurrentHashMap<>();
    private static final Map<String, Long> newsAt = new ConcurrentHashMap<>();

    static List<String[]> news(Quote q) {
        String key = q.symbol;
        Long at = newsAt.get(key);
        if (at != null && System.currentTimeMillis() - at < 15 * 60_000L) return news.get(key);
        List<String[]> out = new ArrayList<>();
        try {
            // An index is searched by its name ("S&P 500"); a company by its symbol.
            String words = q.index() ? label(q) : q.symbol;
            JSONArray items = new JSONObject(Weather.get("https://query1.finance.yahoo.com/v1/finance/search?quotesCount=0&newsCount=12&q="
                    + URLEncoder.encode(words, "UTF-8"))).optJSONArray("news");
            for (int i = 0; items != null && i < items.length(); i++) {
                JSONObject n = items.getJSONObject(i);
                String pic = "";
                JSONObject th = n.optJSONObject("thumbnail");
                JSONArray res = th == null ? null : th.optJSONArray("resolutions");
                for (int k = 0; res != null && k < res.length(); k++) {
                    JSONObject one = res.getJSONObject(k);
                    if (pic.isEmpty() || one.optInt("width") <= 300) pic = one.optString("url");     // a small one
                }
                out.add(new String[]{n.optString("title"), n.optString("publisher"), String.valueOf(n.optLong("providerPublishTime") * 1000L), pic});
            }
            news.put(key, out);
            newsAt.put(key, System.currentTimeMillis());
        } catch (Exception e) {
            Log.w(TAG, "news failed: " + e.getClass().getSimpleName());
        }
        return out;
    }

    /** "7,297.49", "25,607", "0.0412": two decimals, none for large numbers, more for small ones (four for currencies under 10). */
    static String price(double v) {
        if (v >= 10_000) return String.format(java.util.Locale.US, "%,.0f", v);
        if (v >= 1) return String.format(java.util.Locale.US, "%,.2f", v);
        return String.format(java.util.Locale.US, "%.4f", v);
    }

    static String price(Quote q, double v) {
        if ("CURRENCY".equals(q.type) && v < 10) return String.format(java.util.Locale.US, "%.4f", v);
        return price(v);
    }
}
