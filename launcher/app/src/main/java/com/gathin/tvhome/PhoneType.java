package com.gathin.tvhome;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.Locale;

/**
 * "Type on phone": instead of spelling a long key with the remote, the TV shows a QR code; a phone on the same
 * Wi-Fi opens a tiny page served by the TV, types or pastes into it, and presses Send. The words land in the TV's
 * box as if typed there.
 *
 * The door is open only while the code is on screen, and only to the home network: it listens on the TV's own
 * Wi-Fi address (never every address), on a port picked at random, behind a one-time secret in the link (130 bits
 * from SecureRandom). One Send and it shuts; Back, leaving the screen, or five minutes shut it too. The page is
 * plain HTTP on the home network, with nothing fetched from anywhere else. The typed words and the secret are never
 * written to the log.
 */
final class PhoneType {

    private static final String TAG = "PhoneType";
    /** How long the code stays usable. */
    static final long OPEN_MS = 5 * 60_000L;
    /** The most a request may carry: its head, and separately its body (the typed words). */
    static final int MAX_HEAD = 4096, MAX_BODY = 4096;
    /** One caller gets this long in all to send its request, however slowly it drips. */
    static final long CALL_MS = 15_000L;
    /** Wrong links (or anything else refused) before the door shuts for good. */
    static final int TRIES = 40;
    /** Callers answered at the same time; more wait their turn (the browser retries). */
    static final int CALLERS = 4;
    /** The longest text one box takes from the phone. */
    static final int MAX_CHARS = 1000;

    /** What a box asks for, which decides the phone's keyboard and whether the words are hidden. */
    static final int TEXT = 0, SECRET = 1, URL = 2, NUMBER = 3, NAME = 4;

    /** One box on the TV the phone fills: its label on the phone page and what kind of words it takes. */
    static final class Box {
        final EditText into;
        final String label;
        final int kind;

        Box(EditText into, String label, int kind) {
            this.into = into;
            this.label = label;
            this.kind = kind;
        }

        /** The kind read from the box's own input type (a password box is secret, and so on). */
        static Box of(EditText into, String label) {
            return new Box(into, label, kindOf(into.getInputType()));
        }
    }

    // ---- pure logic (unit-tested) --------------------------------------------------------------------------

    /** 32 letters and digits without the look-alikes (l, o, 0, 1): each one carries 5 bits. */
    private static final String ALPHABET = "abcdefghijkmnpqrstuvwxyz23456789";
    static final int TOKEN_CHARS = 26;                 // 130 bits

    static String token(SecureRandom r) {
        StringBuilder b = new StringBuilder(TOKEN_CHARS);
        for (int i = 0; i < TOKEN_CHARS; i++) b.append(ALPHABET.charAt(r.nextInt(ALPHABET.length())));
        return b.toString();
    }

    /** Equal or not, in a time that does not depend on where they first differ. */
    static boolean same(String a, String b) {
        if (a == null || b == null) return false;
        byte[] x = a.getBytes(StandardCharsets.UTF_8), y = b.getBytes(StandardCharsets.UTF_8);
        int diff = x.length ^ y.length;
        for (int i = 0; i < Math.max(x.length, y.length); i++)
            diff |= (i < x.length ? x[i] : 0) ^ (i < y.length ? y[i] : 0);
        return diff == 0;
    }

    static int kindOf(int inputType) {
        int cls = inputType & InputType.TYPE_MASK_CLASS, var = inputType & InputType.TYPE_MASK_VARIATION;
        if (cls == InputType.TYPE_CLASS_NUMBER) return var == InputType.TYPE_NUMBER_VARIATION_PASSWORD ? SECRET : NUMBER;
        if (var == InputType.TYPE_TEXT_VARIATION_PASSWORD || var == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD) return SECRET;
        if (var == InputType.TYPE_TEXT_VARIATION_URI) return URL;
        if (var == InputType.TYPE_TEXT_VARIATION_PERSON_NAME) return NAME;
        return TEXT;
    }

    /** True when the box already hides what is in it (so a secret is not shown in clear). */
    static boolean hides(int inputType) {
        int cls = inputType & InputType.TYPE_MASK_CLASS, var = inputType & InputType.TYPE_MASK_VARIATION;
        return cls == InputType.TYPE_CLASS_TEXT && (var == InputType.TYPE_TEXT_VARIATION_PASSWORD || var == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)
                || cls == InputType.TYPE_CLASS_NUMBER && var == InputType.TYPE_NUMBER_VARIATION_PASSWORD;
    }

    /**
     * True for a caller the door lets in: an IPv4 address in the home's private ranges, and, when the TV's own
     * network size is known, on the TV's own network. Loopback, Tailscale's range and the internet stay out.
     */
    static boolean lanPeer(byte[] peer, byte[] tv, int prefix) {
        if (peer == null || peer.length != 4) return false;
        int a = peer[0] & 0xFF, b = peer[1] & 0xFF;
        boolean home = a == 10 || a == 172 && (b & 0xF0) == 16 || a == 192 && b == 168;
        if (!home) return false;
        if (tv == null || tv.length != 4 || prefix < 8 || prefix > 30) return true;
        for (int i = 0; i < prefix; i++) {
            int mask = 0x80 >> (i % 8);
            if ((peer[i / 8] & mask) != (tv[i / 8] & mask)) return false;
        }
        return true;
    }

    /** What one request asked for: the page, a Send with the boxes' words (`words`), or nothing (refused). */
    static final class Answer {
        final int status;
        final String body;
        final String[] words;
        final boolean page;

        Answer(int status, String body, String[] words, boolean page) {
            this.status = status;
            this.body = body;
            this.words = words;
            this.page = page;
        }
    }

    private static Answer refuse(int status) {
        return new Answer(status, status == 413 ? "Too long." : "Not found.", null, false);
    }

    /**
     * Reads one request from `in` and decides it: GET on the secret path is the page, POST there with a form is
     * the words. Anything else (another path, another Host, too big, a broken form) is refused. `host` is what
     * the Host header must say (the TV's address and port), so a web page elsewhere cannot reach in by a name
     * that points here.
     */
    static Answer decide(InputStream in, String token, String host, String title, String[] labels, int[] kinds) throws IOException {
        byte[] head = readHead(in);
        if (head == null) return refuse(400);
        String[] lines = new String(head, StandardCharsets.ISO_8859_1).split("\r\n");
        String[] first = lines[0].split(" ");
        if (first.length != 3 || !first[2].startsWith("HTTP/1.")) return refuse(400);
        String method = first[0], path = first[1], hostSaid = null, type = "";
        int length = -1;
        for (int i = 1; i < lines.length; i++) {
            int c = lines[i].indexOf(':');
            if (c <= 0) continue;
            String name = lines[i].substring(0, c).trim().toLowerCase(Locale.US), value = lines[i].substring(c + 1).trim();
            if (name.equals("host")) hostSaid = value;
            else if (name.equals("content-type")) type = value.toLowerCase(Locale.US);
            else if (name.equals("content-length")) {
                try {
                    length = Integer.parseInt(value);
                } catch (NumberFormatException e) {
                    return refuse(400);
                }
            } else if (name.equals("transfer-encoding")) return refuse(400);      // only plain bodies with a length
        }
        // Both checks always run, so a wrong Host and a wrong path take the same time.
        boolean right = same(path, "/" + token) & same(hostSaid, host);
        if (!right) return refuse(404);
        if (method.equals("GET")) return new Answer(200, page(title, labels, kinds), null, true);
        if (!method.equals("POST")) return refuse(404);
        if (length < 0 || !type.startsWith("application/x-www-form-urlencoded")) return refuse(400);
        if (length > MAX_BODY) return refuse(413);
        byte[] body = new byte[length];
        for (int got = 0; got < length; ) {
            int n = in.read(body, got, length - got);
            if (n < 0) return refuse(400);
            got += n;
        }
        String[] words = form(new String(body, StandardCharsets.US_ASCII), labels.length);
        if (words == null) return refuse(400);
        return new Answer(200, done(), words, false);
    }

    /** The request's head (up to the blank line), or null when it is longer than MAX_HEAD or ends early. */
    private static byte[] readHead(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int a = 0, b = 0, c = 0;
        for (int d; (d = in.read()) >= 0; ) {
            if (out.size() >= MAX_HEAD) return null;
            out.write(d);
            if (a == '\r' && b == '\n' && c == '\r' && d == '\n') {
                byte[] all = out.toByteArray();
                return java.util.Arrays.copyOf(all, all.length - 4);
            }
            a = b;
            b = c;
            c = d;
        }
        return null;
    }

    /** The words for boxes f0, f1, … from a sent form ("" for a box not sent), or null when the form is broken. */
    static String[] form(String body, int boxes) {
        String[] out = new String[boxes];
        java.util.Arrays.fill(out, "");
        boolean[] seen = new boolean[boxes];
        for (String pair : body.split("&")) {
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            String key = pair.substring(0, eq);
            if (key.length() < 2 || key.charAt(0) != 'f') continue;
            int i;
            try {
                i = Integer.parseInt(key.substring(1));
            } catch (NumberFormatException e) {
                continue;
            }
            if (i < 0 || i >= boxes || seen[i]) continue;
            seen[i] = true;
            try {
                out[i] = clean(java.net.URLDecoder.decode(pair.substring(eq + 1), "UTF-8"));
            } catch (Exception e) {
                return null;
            }
        }
        return out;
    }

    /** One line of words: no line breaks or other control characters (a pasted key often ends in one), and capped. */
    static String clean(String s) {
        StringBuilder b = new StringBuilder(Math.min(s.length(), MAX_CHARS));
        for (int i = 0; i < s.length() && b.length() < MAX_CHARS; i++) {
            char ch = s.charAt(i);
            if (ch >= 0x20 && ch != 0x7F) b.append(ch);
        }
        return b.toString();
    }

    static String escape(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            if (ch == '<') b.append("&lt;");
            else if (ch == '>') b.append("&gt;");
            else if (ch == '&') b.append("&amp;");
            else if (ch == '"') b.append("&quot;");
            else if (ch == '\'') b.append("&#39;");
            else b.append(ch);
        }
        return b.toString();
    }

    private static final String STYLE = "<style>body{margin:0;background:#111216;color:#f2f2f5;font:17px/1.4 -apple-system,system-ui,sans-serif}"
            + "form,p{max-width:30em;margin:0 auto;padding:24px 20px}h1{font-size:22px;font-weight:500;margin:8px 0 20px}"
            + "label{display:block;font-size:14px;color:#b8b8c0;margin:0 0 18px}"
            + "input{box-sizing:border-box;width:100%;margin-top:6px;padding:12px 14px;font-size:18px;border-radius:12px;"
            + "border:1px solid #44454d;background:#1d1e24;color:#fff}"
            + "button{width:100%;padding:14px;font-size:18px;font-weight:600;border:0;border-radius:14px;background:#fff;color:#111216}"
            + "small{display:block;margin-top:16px;color:#8a8a94;font-size:13px}</style>";

    private static String top(String title) {
        return "<!doctype html><html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<meta name=\"referrer\" content=\"no-referrer\"><link rel=\"icon\" href=\"data:,\">"
                + "<title>" + escape(title) + "</title>" + STYLE + "</head><body>";
    }

    /** The phone's page: one box per TV box (password-style for a secret), and Send. No script, nothing from elsewhere. */
    static String page(String title, String[] labels, int[] kinds) {
        StringBuilder b = new StringBuilder(top(title));
        b.append("<form method=\"post\" accept-charset=\"utf-8\" autocomplete=\"off\"><h1>").append(escape(title)).append("</h1>");
        for (int i = 0; i < labels.length; i++) {
            int k = kinds[i];
            String type = k == SECRET ? "password" : "text";       // not type=url: it refuses an address without http://
            b.append("<label>").append(escape(labels[i])).append("<input name=\"f").append(i).append("\" type=\"").append(type)
                    .append("\" maxlength=\"").append(MAX_CHARS).append("\" autocomplete=\"off\" spellcheck=\"false\"")
                    .append(k == NAME ? " autocapitalize=\"words\"" : " autocapitalize=\"off\" autocorrect=\"off\"")
                    .append(k == NUMBER ? " inputmode=\"numeric\"" : k == URL ? " inputmode=\"url\"" : "")
                    .append(i == 0 ? " autofocus" : "").append("></label>");
        }
        b.append("<button type=\"submit\">Send to TV</button>")
                .append("<small>Goes straight to the TV over your home Wi-Fi. This page works once, then closes.</small></form></body></html>");
        return b.toString();
    }

    static String done() {
        return top("Sent") + "<p><b>Sent.</b> Look at the TV. You can close this page.</p></body></html>";
    }

    /** The whole reply, headers and all: never cached, never framed, nothing allowed in from elsewhere, no CORS. */
    static byte[] reply(Answer a) {
        byte[] body = a.body.getBytes(StandardCharsets.UTF_8);
        String reason = a.status == 200 ? "OK" : a.status == 404 ? "Not Found" : a.status == 413 ? "Payload Too Large" : "Bad Request";
        String head = "HTTP/1.1 " + a.status + " " + reason + "\r\n"
                + "Content-Type: text/html; charset=utf-8\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "X-Content-Type-Options: nosniff\r\n"
                + "X-Frame-Options: DENY\r\n"
                + "Referrer-Policy: no-referrer\r\n"
                + "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; img-src data:; form-action 'self'; "
                + "base-uri 'none'; frame-ancestors 'none'\r\n"
                + "Connection: close\r\n\r\n";
        byte[] h = head.getBytes(StandardCharsets.US_ASCII), all = new byte[h.length + body.length];
        System.arraycopy(h, 0, all, 0, h.length);
        System.arraycopy(body, 0, all, h.length, body.length);
        return all;
    }

    /** A stream that gives up once `until` has passed: a caller dripping one byte at a time cannot hold the door. */
    static final class Deadline extends InputStream {
        private final InputStream in;
        private final long until;

        Deadline(InputStream in, long until) {
            this.in = in;
            this.until = until;
        }

        private void check() throws IOException {
            if (System.currentTimeMillis() > until) throw new java.net.SocketTimeoutException("too slow");
        }

        @Override
        public int read() throws IOException {
            check();
            return in.read();
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            check();
            return in.read(b, off, len);
        }
    }

    // ---- the door -----------------------------------------------------------------------------------------

    /** The one code on screen now, if any. */
    private static Session now;

    /**
     * Shows the code for `boxes` over `a`. When the phone sends, the words go into the boxes (a box left empty on
     * the phone keeps what it had, when there are several) and then `then` runs; with no `then`, the last box gets
     * its keyboard's action (Search, Next or Done), as if pressed after typing.
     */
    static void open(Activity a, String title, Box[] boxes, Runnable then) {
        stop();
        if (a.isFinishing()) return;
        Session s = new Session(a, title, boxes, then);
        synchronized (PhoneType.class) {
            now = s;
        }
        s.begin();
    }

    static void open(Activity a, Box box) {
        open(a, box.label, new Box[]{box}, null);
    }

    /** True while a code is on screen (its door may already have shut). */
    static boolean showing() {
        synchronized (PhoneType.class) {
            return now != null;
        }
    }

    /** Shuts the door and takes the code off screen. */
    static void stop() {
        Session s;
        synchronized (PhoneType.class) {
            s = now;
            now = null;
        }
        if (s != null) s.end();
    }

    private static boolean current(Session s) {
        synchronized (PhoneType.class) {
            return now == s;
        }
    }

    /** The TV's own IPv4 address on the home network, with its network size, or null when it has none. */
    private static InterfaceAddress lanAddress() {
        InterfaceAddress best = null;
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback() || n.isVirtual() || n.isPointToPoint()) continue;
                String name = n.getName() == null ? "" : n.getName();
                for (InterfaceAddress ia : n.getInterfaceAddresses()) {
                    InetAddress ad = ia.getAddress();
                    if (!(ad instanceof Inet4Address) || !ad.isSiteLocalAddress()) continue;
                    if (name.startsWith("wlan")) return ia;                       // Wi-Fi first
                    if (best == null) best = ia;                                   // else Ethernet
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "address: " + e.getClass().getSimpleName());
        }
        return best;
    }

    private static final class Session {
        final Activity a;
        final String title;
        final Box[] boxes;
        final Runnable then;
        final Handler main = new Handler(Looper.getMainLooper());
        final float d;
        Dialog dialog;
        ServerSocket server;
        TextView status;
        View code;
        Application.ActivityLifecycleCallbacks watch;
        boolean ended;
        // Limit concurrent call handlers to CALLERS (4) to prevent unbounded thread spawning.
        final java.util.concurrent.Semaphore handlerSemaphore = new java.util.concurrent.Semaphore(CALLERS, true);

        Session(Activity a, String title, Box[] boxes, Runnable then) {
            this.a = a;
            this.title = title;
            this.boxes = boxes;
            this.then = then;
            d = a.getResources().getDisplayMetrics().density;
        }

        int px(float dp) {
            return (int) (dp * d);
        }

        void begin() {
            // Idempotent: unregister any previously registered callbacks first.
            if (watch != null) {
                a.getApplication().unregisterActivityLifecycleCallbacks(watch);
                watch = null;
            }
            InterfaceAddress lan = lanAddress();
            String link = null;
            if (lan != null) {
                try {
                    server = new ServerSocket();
                    server.bind(new InetSocketAddress(lan.getAddress(), 0), 4);     // this address only, any free port
                    String token = token(new SecureRandom());
                    String host = lan.getAddress().getHostAddress() + ":" + server.getLocalPort();
                    link = "http://" + host + "/" + token;
                    listen(token, host, lan.getAddress().getAddress(), lan.getNetworkPrefixLength());
                } catch (Exception e) {
                    Log.w(TAG, "listen: " + e.getClass().getSimpleName());
                    closeServer();
                    link = null;
                }
            }
            show(link);
            main.postDelayed(() -> stopped("Stopped after five minutes. Choose Type on phone again for a new code."), OPEN_MS);
            // Leaving the screen (Home, another app, sleep) shuts the door at once.
            watch = new Application.ActivityLifecycleCallbacks() {
                public void onActivityStopped(Activity x) {
                    if (x == a) PhoneType.stopIf(Session.this);
                }

                public void onActivityDestroyed(Activity x) {
                    if (x == a) PhoneType.stopIf(Session.this);
                }

                public void onActivityCreated(Activity x, Bundle b) {
                }

                public void onActivityStarted(Activity x) {
                }

                public void onActivityResumed(Activity x) {
                }

                public void onActivityPaused(Activity x) {
                }

                public void onActivitySaveInstanceState(Activity x, Bundle b) {
                }
            };
            a.getApplication().registerActivityLifecycleCallbacks(watch);
        }

        /**
         * Waits for callers off the screen's thread until one Send, too many refusals, or the end. Each caller gets
         * a short thread of its own (at most CALLERS at once): a phone's browser often opens a spare connection
         * that sends nothing, and the real request must not queue behind it.
         */
        private void listen(final String token, final String host, final byte[] tv, final int prefix) {
            final ServerSocket door = server;
            final String[] labels = new String[boxes.length];
            final int[] kinds = new int[boxes.length];
            for (int i = 0; i < boxes.length; i++) {
                labels[i] = boxes[i].label;
                kinds[i] = boxes[i].kind;
            }
            final long until = System.currentTimeMillis() + OPEN_MS;
            final java.util.concurrent.atomic.AtomicInteger refused = new java.util.concurrent.atomic.AtomicInteger(),
                    busy = new java.util.concurrent.atomic.AtomicInteger();
            final java.util.concurrent.atomic.AtomicBoolean seen = new java.util.concurrent.atomic.AtomicBoolean(),
                    sent = new java.util.concurrent.atomic.AtomicBoolean();
            Thread t = new Thread(() -> {
                while (!door.isClosed() && refused.get() < TRIES) {
                    long left = until - System.currentTimeMillis();
                    if (left <= 0) break;
                    final Socket s;
                    try {
                        door.setSoTimeout((int) left);
                        s = door.accept();
                    } catch (java.net.SocketTimeoutException e) {
                        continue;                                        // the clock above decides
                    } catch (Exception e) {
                        if (!door.isClosed()) Log.w(TAG, "accept: " + e.getClass().getSimpleName());
                        break;
                    }
                    boolean home = lanPeer(s.getInetAddress().getAddress(), tv, prefix);
                    if (!home || !handlerSemaphore.tryAcquire()) {
                        if (!home) refused.incrementAndGet();
                        closeQuietly(s);                                 // not even an answer for a stranger
                        continue;
                    }
                    busy.incrementAndGet();
                    Thread call = new Thread(() -> {
                        try {
                            s.setSoTimeout(5000);
                            Answer ans = decide(new Deadline(s.getInputStream(), System.currentTimeMillis() + CALL_MS), token, host, title, labels, kinds);
                            if (ans.words != null && !sent.compareAndSet(false, true)) ans = refuse(404);   // once only
                            OutputStream out = s.getOutputStream();
                            out.write(reply(ans));
                            out.flush();
                            if (ans.words != null) {
                                final String[] words = ans.words;
                                closeQuietly(door);                    // one Send, then the door is gone
                                main.post(() -> arrived(words));
                            } else if (ans.status != 200) {
                                if (refused.incrementAndGet() >= TRIES) closeQuietly(door);
                            } else if (seen.compareAndSet(false, true)) {
                                main.post(() -> say("Your phone has the page. Type there, then Send."));
                            }
                        } catch (Exception e) {
                            // A caller that went quiet or hung up: nothing to tell anyone.
                            if (!(e instanceof java.net.SocketTimeoutException)) Log.w(TAG, "call: " + e.getClass().getSimpleName());
                        } finally {
                            closeQuietly(s);
                            busy.decrementAndGet();
                            handlerSemaphore.release();
                        }
                    }, "phone-type-call");
                    call.setDaemon(true);
                    call.start();
                }
                closeQuietly(door);
                if (sent.get()) return;
                final boolean tooMany = refused.get() >= TRIES;
                main.post(() -> stopped(tooMany ? "Stopped: too many wrong tries. Choose Type on phone again for a new code."
                        : "Stopped after five minutes. Choose Type on phone again for a new code."));
            }, "phone-type");
            t.setDaemon(true);
            t.start();
        }

        /** On the screen's thread: the words go into the boxes, the code goes away, and the page carries on. */
        private void arrived(String[] words) {
            if (!current(this)) return;
            PhoneType.stop();
            for (int i = 0; i < boxes.length && i < words.length; i++) {
                if (words[i].isEmpty() && boxes.length > 1) continue;
                EditText e = boxes[i].into;
                // A secret never shows in clear on the TV, even in a box that would show it.
                if (boxes[i].kind == SECRET && !hides(e.getInputType())) e.setTransformationMethod(PasswordTransformationMethod.getInstance());
                e.setText(words[i]);
                e.setSelection(e.length());
            }
            EditText last = boxes[boxes.length - 1].into;
            if (!last.isAttachedToWindow()) return;           // the page has gone meanwhile
            if (then != null) {
                then.run();
                return;
            }
            int act = last.getImeOptions() & EditorInfo.IME_MASK_ACTION;
            if (act == EditorInfo.IME_ACTION_UNSPECIFIED || act == EditorInfo.IME_ACTION_NONE) act = EditorInfo.IME_ACTION_DONE;
            last.onEditorAction(act);
        }

        private void say(String s) {
            if (status != null && current(this)) status.setText(s);
        }

        /** The door shut by itself: the code goes, and the card says why until Back. */
        private void stopped(String why) {
            if (!current(this) || ended) return;
            closeServer();
            if (code != null) code.setVisibility(View.INVISIBLE);
            if (status != null) status.setText(why);
        }

        void end() {
            if (ended) return;
            ended = true;
            closeServer();
            main.removeCallbacksAndMessages(null);
            if (watch != null) {
                a.getApplication().unregisterActivityLifecycleCallbacks(watch);
                watch = null;
            }
            if (dialog != null && dialog.isShowing()) {
                try {
                    dialog.dismiss();
                } catch (Exception e) {
                    Log.w(TAG, "dismiss: " + e.getClass().getSimpleName());
                }
            }
        }

        private void closeServer() {
            if (server != null) closeQuietly(server);
        }

        // ---- the card on the TV ----

        private TextView text(String s, float sp, int color) {
            TextView t = new TextView(a);
            t.setText(s);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
            t.setTextColor(color);
            return t;
        }

        /** A card over the screen: the code at the left; at the right what to do, the address, and how it is going. */
        private void show(String link) {
            FrameLayout root = new FrameLayout(a);
            root.setBackgroundColor(0xD9060709);
            LinearLayout card = new LinearLayout(a);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(px(30), px(30), px(36), px(30));
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(px(28));
            g.setColor(0xFF1A1B21);
            g.setStroke(Math.max(1, px(1)), 0x26FFFFFF);
            card.setBackground(g);
            if (link != null) {
                Qr qr = Qr.encode(link.getBytes(StandardCharsets.UTF_8), -1);
                code = new Taste.Code(a, qr);
                LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(px(230), px(230));
                ql.setMarginEnd(px(30));
                card.addView(code, ql);
            }
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            card.addView(col, new LinearLayout.LayoutParams(px(380), -2));
            TextView cap = text("TYPE ON YOUR PHONE", 11, 0x99FFFFFF);
            cap.setLetterSpacing(0.12f);
            col.addView(cap);
            TextView head = text(title, 22, 0xFFFFFFFF);
            head.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            head.setPadding(0, px(4), 0, px(10));
            col.addView(head);
            boolean secret = false;
            for (Box b : boxes) secret |= b.kind == SECRET;
            TextView how = text(link == null ? "This TV isn't on a home network right now, so a phone can't reach it. Connect it to Wi-Fi and try again."
                    : "1.  Put the phone on the same Wi-Fi as this TV.\n2.  Point its camera at the code and open the link.\n3.  Type or paste, then Send."
                    + (secret ? "\n\nWhat you type goes straight to this TV and is never shown on the screen." : ""), 14, 0xD9FFFFFF);
            how.setLineSpacing(0f, 1.3f);
            col.addView(how);
            if (link != null) {
                TextView or = text("Or type this address in the phone's browser:", 12, 0x99FFFFFF);
                or.setPadding(0, px(14), 0, px(2));
                col.addView(or);
                TextView at = text(link.substring("http://".length()), 13, 0xF2FFFFFF);
                at.setTypeface(Typeface.MONOSPACE);
                col.addView(at);
            }
            status = text(link == null ? "" : "Waiting for your phone…", 14, 0xFF7FD7FF);
            status.setPadding(0, px(14), 0, 0);
            col.addView(status);
            TextView foot = text("Back: cancel   ·   The code works for five minutes, once.", 12, 0x80FFFFFF);
            foot.setPadding(0, px(14), 0, 0);
            col.addView(foot);
            root.addView(card, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
            dialog = new Dialog(a, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
            dialog.setContentView(root, new ViewGroup.LayoutParams(-1, -1));
            dialog.setCanceledOnTouchOutside(false);
            dialog.setOnDismissListener(x -> PhoneType.stopIf(this));
            try {
                dialog.show();
            } catch (Exception e) {
                Log.w(TAG, "show: " + e.getClass().getSimpleName());
                PhoneType.stopIf(this);
            }
        }
    }

    /** Stops `s` if it is still the code on screen (a newer one is left alone). */
    private static void stopIf(Session s) {
        synchronized (PhoneType.class) {
            if (now != s) {
                s.end();
                return;
            }
            now = null;
        }
        s.end();
    }

    private static void closeQuietly(java.io.Closeable s) {
        try {
            s.close();
        } catch (Exception ignored) {
        }
    }
}
