package com.gathin.tvhome;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * The launcher's one way out to the web: connect and read timeouts, redirects followed by hand (a plain
 * {@code http://} provider may send a {@code https://} address and the other way round, which the platform's own
 * follower refuses), reads bounded to a caller's cap, error streams closed, and a guaranteed disconnect. Also the
 * one place that asks Wikidata's public query service, so its GET/POST choice and "too many" backoff are shared.
 *
 * Nothing here logs an address or a reply: an IPTV address carries the account's username and password.
 */
final class Net {
    private Net() {
    }

    /** Five redirects are enough for a moved provider and a couple of CDN hops; beyond that a loop is suspected. */
    private static final int MAX_REDIRECTS = 5;

    /** Inspects each address before it is opened (Kit.openPicture refuses one inside the home network). */
    interface Guard {
        void check(URL url) throws IOException;
    }

    /** A reply read whole, with the code that came with it: OpenSubtitles reads the body of an error too. */
    static final class Reply {
        final int code;
        final byte[] body;

        Reply(int code, byte[] body) {
            this.code = code;
            this.body = body;
        }
    }

    /**
     * Opens `address` for reading (or, with `postBody`, for a POST of those bytes), following up to five
     * 301/302/303/307/308 redirects across http and https. The returned connection is connected (its response
     * code has been read) and on its final address; the caller reads from and disconnects it.
     */
    static HttpURLConnection open(String address, int connectMs, int readMs, Map<String, String> headers,
                                  byte[] postBody, boolean useCaches) throws IOException {
        return open(address, connectMs, readMs, headers, postBody, useCaches, null);
    }

    /**
     * As above, with `guard` asked about every address (the first and each redirect's) before it is opened.
     * Sensitive headers are dropped when a redirect leaves the original host.
     */
    static HttpURLConnection open(String address, int connectMs, int readMs, Map<String, String> headers,
                                  byte[] postBody, boolean useCaches, Guard guard) throws IOException {
        URL start = new URL(address);
        URL url = start;
        byte[] body = postBody;
        for (int hop = 0; ; hop++) {
            if (hop > MAX_REDIRECTS) throw new IOException("too many redirects");
            String scheme = url.getProtocol();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                throw new IOException("not a web address");
            if (guard != null) guard.check(url);
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
            boolean keep = false;
            try {
                c.setInstanceFollowRedirects(false);
                c.setUseCaches(useCaches);
                c.setConnectTimeout(connectMs);
                c.setReadTimeout(readMs);
                boolean sameHost = url.getHost().equalsIgnoreCase(start.getHost());
                if (headers != null) {
                    for (Map.Entry<String, String> e : headers.entrySet()) {
                        String name = e.getKey();
                        String value = e.getValue();
                        if (name == null || value == null) continue;
                        if (!sameHost && sensitive(name)) continue;
                        c.setRequestProperty(name, value);
                    }
                }
                if (body != null) {
                    c.setDoOutput(true);
                    if (!hasHeader(headers, "Content-Type"))
                        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                    try (OutputStream out = c.getOutputStream()) {
                        out.write(body);
                    }
                }
                int code = c.getResponseCode();
                String next = redirects(code) ? c.getHeaderField("Location") : null;
                if (next == null || next.isEmpty()) {
                    keep = true;
                    return c;
                }
                drain(c.getErrorStream());
                URL target = new URL(url, next);
                String targetScheme = target.getProtocol();
                if (!"http".equalsIgnoreCase(targetScheme) && !"https".equalsIgnoreCase(targetScheme))
                    throw new IOException("not a web address");
                // 303 always, and 301/302 after a POST: the next request is a plain GET (as a browser would).
                if (code == 303 || ((code == 301 || code == 302) && body != null)) body = null;
                url = target;
            } finally {
                if (!keep) c.disconnect();
            }
        }
    }

    /** Reads a whole reply (never more than `maxBytes`), or throws for a non-2xx answer. */
    static byte[] getBytes(String address, int connectMs, int readMs, int maxBytes,
                           Map<String, String> headers, boolean useCaches) throws IOException {
        Reply r = call(address, connectMs, readMs, maxBytes, headers, null, useCaches);
        if (r.code < 200 || r.code >= 300) throw new IOException("HTTP " + r.code);
        return r.body;
    }

    /** POSTs `postBody` and reads a whole reply (never more than `maxBytes`), or throws for a non-2xx answer. */
    static byte[] postBytes(String address, int connectMs, int readMs, int maxBytes,
                            Map<String, String> headers, byte[] postBody, boolean useCaches) throws IOException {
        Reply r = call(address, connectMs, readMs, maxBytes, headers, postBody, useCaches);
        if (r.code < 200 || r.code >= 300) throw new IOException("HTTP " + r.code);
        return r.body;
    }

    /** As getBytes, as UTF-8 text. */
    static String getString(String address, int connectMs, int readMs, int maxBytes,
                            Map<String, String> headers, boolean useCaches) throws IOException {
        return new String(getBytes(address, connectMs, readMs, maxBytes, headers, useCaches), "UTF-8");
    }

    /** As postBytes, as UTF-8 text. */
    static String postString(String address, int connectMs, int readMs, int maxBytes,
                             Map<String, String> headers, String postBody, boolean useCaches) throws IOException {
        return new String(postBytes(address, connectMs, readMs, maxBytes, headers,
                postBody == null ? null : postBody.getBytes("UTF-8"), useCaches), "UTF-8");
    }

    /**
     * The reply and its code, error bodies included (OpenSubtitles explains a refused key or used-up downloads
     * there). The connection is disconnected before returning, whether the read finishes or not.
     */
    static Reply call(String address, int connectMs, int readMs, int maxBytes,
                      Map<String, String> headers, byte[] postBody, boolean useCaches) throws IOException {
        HttpURLConnection c = open(address, connectMs, readMs, headers, postBody, useCaches);
        try {
            int code = c.getResponseCode();
            return new Reply(code, body(c, code, maxBytes));
        } finally {
            c.disconnect();
        }
    }

    /**
     * A Wikidata question: GET when its encoded form fits an address (so the web cache can keep the public
     * answer), otherwise POST as a form. A 429 sets the shared quiet time and throws Franchise.Busy.
     */
    static String sparql(String query, String accept, String userAgent) throws IOException {
        return sparql("https://query.wikidata.org/sparql", query, accept, userAgent);
    }

    /** As above against `base`: the local test server uses this to see the GET/POST choice and a 429. */
    static String sparql(String base, String query, String accept, String userAgent) throws IOException {
        if (Franchise.quietMs() > 0) throw new Franchise.Busy();
        String form = "query=" + URLEncoder.encode(query, "UTF-8");
        boolean get = Connections.fitsAddress(form);
        java.util.Map<String, String> headers = new java.util.LinkedHashMap<>();
        headers.put("Accept", accept);
        headers.put("User-Agent", userAgent);
        byte[] body = null;
        String address = base;
        if (get) {
            address += (base.indexOf('?') < 0 ? "?" : "&") + form;
        } else {
            headers.put("Content-Type", "application/x-www-form-urlencoded");
            body = form.getBytes("UTF-8");
        }
        HttpURLConnection c = open(address, 8000, 12000, headers, body, true);
        try {
            int code = c.getResponseCode();
            if (code == 429) {
                drain(c.getErrorStream());
                Franchise.busy(c);              // sets the shared quiet time, then throws Busy
            }
            if (code < 200 || code >= 300) {
                drain(c.getErrorStream());
                throw new IOException("HTTP " + code);
            }
            return new String(body(c, code, 2_000_000), "UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private static boolean redirects(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    private static boolean sensitive(String name) {
        return "Authorization".equalsIgnoreCase(name) || "Proxy-Authorization".equalsIgnoreCase(name)
                || "X-User-Token".equalsIgnoreCase(name) || "Api-Key".equalsIgnoreCase(name);
    }

    private static boolean hasHeader(Map<String, String> headers, String name) {
        if (headers == null) return false;
        for (String key : headers.keySet())
            if (key != null && key.equalsIgnoreCase(name)) return true;
        return false;
    }

    /** Reads the answer (input stream for 2xx, error stream otherwise), ungzipping it when the server says so. */
    private static byte[] body(HttpURLConnection c, int code, int maxBytes) throws IOException {
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        if (in == null) return new byte[0];
        String encoding = c.getContentEncoding();
        if (encoding != null && encoding.toLowerCase(Locale.US).contains("gzip")) in = new GZIPInputStream(in);
        try {
            byte[] got = Kit.readAll(in, maxBytes);
            if (code >= 400) drain(in);
            return got;
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
            }
        }
    }

    /** Uses up (up to a bound) and closes an error stream so its socket can be reused before disconnect. */
    private static void drain(InputStream in) {
        if (in == null) return;
        try {
            byte[] b = new byte[8192];
            int left = 256 * 1024;
            for (int n; left > 0 && (n = in.read(b, 0, Math.min(b.length, left))) > 0; ) left -= n;
        } catch (IOException ignored) {
        } finally {
            try {
                in.close();
            } catch (IOException ignored) {
            }
        }
    }
}
