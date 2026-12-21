package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Map;
import java.util.Set;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Moves this home screen's setup from one TV to another in the same home: the IPTV account, the language and
 * category choices, and each profile's own things (watchlist and marks, followed people, favourites, where each
 * title was left, the home screen's settings and layout).
 *
 * The TV that is to receive shows a code of eleven digits and waits: eight made up for this wait, then the last
 * part of its own address on the home network (three digits). On the TV that has the setup, the owner enters
 * that code; the sender talks only to that one address. Before anything of the setup leaves, the two TVs make
 * a fresh key between them (elliptic-curve Diffie-Hellman, P-256) and each proves to the other that it knows
 * the code (receiver first asks, sender proves, then receiver proves back). The setup is then locked with a
 * key made from both the code and that fresh key, so a copy of what travelled cannot be opened by guessing the
 * code afterwards. A TV accepts nothing unless its receive screen is open (ten minutes at most), and gives a
 * caller twenty tries in all before it stops waiting. Nothing is sent anywhere else, and nothing is written to the log.
 *
 * Not carried: saved lists of channels and titles (the receiving TV fetches its own), pictures, weather and
 * news, and anything about which apps were used on the sending TV.
 */
final class Transfer {

    private static final String TAG = "Transfer";
    static final int PORT = 47815;
    private static final int ROUNDS = 40000;
    /** Profile settings that describe the sending TV's moment, not its owner: left behind. */
    private static final String[] LEAVE = {"wx_", "weather_", "news_cache", "news_at", "news_in", "charts_cache", "charts_at", "charts_file", "habit",
            "home_fast", "home_watch", "redirect_boot", "info_at", "markets_text", "picks_why", "recents", "last_app", "ep_counts", "ep_new"};
    /** Of the account's own file, what is carried. The saved lists' dates are not: the receiving TV has no lists yet. */
    private static final String[] ACCOUNT = {"server", "user", "pass", "expires", "connections", "langs", "lang_unknown", "hidden", "auto_days"};

    private Transfer() {
    }

    // ---- locking and unlocking -------------------------------------------------------------------------

    // ---- the handshake: a fresh shared key, and each side proving it knows the code -----------------------

    /** Says this is the second way of handing over (the first sent the locked setup to any address that answered). */
    static final byte[] MAGIC = {'T', 'V', 'H', '2'};
    /** Longest public key accepted (a P-256 key in X.509 form is 91 bytes); longest locked setup. */
    private static final int MAX_KEY = 200, MAX_SETUP = 4_000_000;

    /** A key pair made for one handing over only, then forgotten. */
    static java.security.KeyPair ephemeral() throws Exception {
        java.security.KeyPairGenerator g = java.security.KeyPairGenerator.getInstance("EC");
        g.initialize(new java.security.spec.ECGenParameterSpec("secp256r1"));
        return g.generateKeyPair();
    }

    /**
     * The key both sides arrive at: the code (stretched, salted with both sides' random numbers) mixed with the
     * Diffie-Hellman secret of the two fresh keys and everything both sides said. A wrong code, or anyone in
     * between swapping a key, gives another key, and every proof below then fails.
     */
    static byte[] sessionKey(String code, byte[] nonceR, byte[] pubR, byte[] nonceS, byte[] pubS,
                             java.security.PrivateKey mine, byte[] theirPub) throws Exception {
        java.security.PublicKey their = java.security.KeyFactory.getInstance("EC")
                .generatePublic(new java.security.spec.X509EncodedKeySpec(theirPub));
        javax.crypto.KeyAgreement ka = javax.crypto.KeyAgreement.getInstance("ECDH");
        ka.init(mine);
        ka.doPhase(their, true);
        byte[] shared = ka.generateSecret();
        byte[] codeKey = key(code, concat(nonceR, nonceS)).getEncoded();
        return hmac(codeKey, concat("tvhome-transfer-2".getBytes(StandardCharsets.US_ASCII), shared, nonceR, pubR, nonceS, pubS));
    }

    /** A proof made with the session key, one for each side so neither can echo the other's. */
    static byte[] proof(byte[] session, String who) throws Exception {
        return hmac(session, ("proof:" + who).getBytes(StandardCharsets.US_ASCII));
    }

    /** `plain` locked with the session key: 12 bytes of nonce, then the sealed bytes. */
    static byte[] lock(byte[] session, byte[] plain) throws Exception {
        byte[] iv = new byte[12];
        new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(hmac(session, "lock".getBytes(StandardCharsets.US_ASCII)), "AES"),
                new GCMParameterSpec(128, iv));
        byte[] sealed = c.doFinal(plain);
        return concat(iv, sealed);
    }

    /** What lock() locked, or null when it was locked with another key or altered on the way. */
    static byte[] unlock(byte[] session, byte[] locked) {
        try {
            if (locked == null || locked.length < 29) return null;
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(hmac(session, "lock".getBytes(StandardCharsets.US_ASCII)), "AES"),
                    new GCMParameterSpec(128, locked, 0, 12));
            return c.doFinal(locked, 12, locked.length - 12);
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] hmac(byte[] key, byte[] data) throws Exception {
        javax.crypto.Mac m = javax.crypto.Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(key, "HmacSHA256"));
        return m.doFinal(data);
    }

    private static byte[] concat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) n += p.length;
        byte[] out = new byte[n];
        int at = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, at, p.length);
            at += p.length;
        }
        return out;
    }

    private static byte[] random(int n) {
        byte[] b = new byte[n];
        new SecureRandom().nextBytes(b);
        return b;
    }

    /** A length-prefixed piece, refused when it is empty or longer than `max`. */
    private static byte[] readPiece(DataInputStream in, int max) throws java.io.IOException {
        int n = in.readInt();
        if (n <= 0 || n > max) throw new java.io.IOException("bad length");
        byte[] b = new byte[n];
        in.readFully(b);
        return b;
    }

    private static void writePiece(DataOutputStream out, byte[] b) throws java.io.IOException {
        out.writeInt(b.length);
        out.write(b);
    }

    /**
     * The receiving side of one caller, over any pair of streams: asks, checks the caller's proof of the code,
     * proves back, then takes the locked setup. Returns the setup's bytes, or null when the caller did not know
     * the code (it is told "NO" and nothing of this side's proof). Throws on anything malformed.
     */
    static byte[] receive(DataInputStream in, DataOutputStream out, String code) throws Exception {
        java.security.KeyPair mine = ephemeral();
        byte[] nonceR = random(16), pubR = mine.getPublic().getEncoded();
        out.write(MAGIC);
        out.write(nonceR);
        writePiece(out, pubR);
        out.flush();
        byte[] nonceS = new byte[16];
        in.readFully(nonceS);
        byte[] pubS = readPiece(in, MAX_KEY), theirProof = new byte[32];
        in.readFully(theirProof);
        byte[] session = sessionKey(code, nonceR, pubR, nonceS, pubS, mine.getPrivate(), pubS);
        if (!java.security.MessageDigest.isEqual(theirProof, proof(session, "sender"))) {
            out.writeBytes("NO");
            out.flush();
            return null;
        }
        out.writeBytes("OK");
        out.write(proof(session, "receiver"));
        out.flush();
        byte[] plain = unlock(session, readPiece(in, MAX_SETUP));
        if (plain == null) {                         // proved the code, then sent something else: refused all the same
            out.writeBytes("NO");
            out.flush();
        }
        return plain;
    }

    /**
     * The sending side, over any pair of streams: answers the receiver's ask with its proof, checks the
     * receiver's proof back, and only then sends `payload` locked. Returns "OK" when the receiver took it,
     * "NO" when it refused it or the code was wrong, "FAKE" when the other side could not prove the code
     * (nothing of the setup was sent then).
     */
    static String hand(DataInputStream in, DataOutputStream out, String code, byte[] payload) throws Exception {
        byte[] magic = new byte[4];
        in.readFully(magic);
        if (!java.util.Arrays.equals(magic, MAGIC)) return "FAKE";
        byte[] nonceR = new byte[16];
        in.readFully(nonceR);
        byte[] pubR = readPiece(in, MAX_KEY);
        java.security.KeyPair mine = ephemeral();
        byte[] nonceS = random(16), pubS = mine.getPublic().getEncoded();
        byte[] session = sessionKey(code, nonceR, pubR, nonceS, pubS, mine.getPrivate(), pubR);
        out.write(nonceS);
        writePiece(out, pubS);
        out.write(proof(session, "sender"));
        out.flush();
        byte[] said = new byte[2];
        in.readFully(said);
        if (!"OK".equals(new String(said, StandardCharsets.US_ASCII))) return "NO";
        byte[] theirProof = new byte[32];
        in.readFully(theirProof);
        if (!java.security.MessageDigest.isEqual(theirProof, proof(session, "receiver"))) return "FAKE";
        writePiece(out, lock(session, payload));
        out.flush();
        in.readFully(said);
        return "OK".equals(new String(said, StandardCharsets.US_ASCII)) ? "OK" : "NO";
    }

    // ---- the code ----------------------------------------------------------------------------------------

    /** The code a receiving TV shows: the eight digits, then its address's last part as three ("…036"); null off the network. */
    static String withHost(String eight, String address) {
        if (eight == null || address == null || address.lastIndexOf('.') < 0) return null;
        try {
            int last = Integer.parseInt(address.substring(address.lastIndexOf('.') + 1));
            if (last < 1 || last > 254) return null;
            return eight + String.format(java.util.Locale.US, "%03d", last);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The receiving TV's address a typed code points to, on the sender's own network; null if it names none. */
    static String hostOf(String code, String mine) {
        if (code == null || code.length() != 11 || mine == null || mine.lastIndexOf('.') < 0) return null;
        try {
            int last = Integer.parseInt(code.substring(8));
            if (last < 1 || last > 254) return null;
            return mine.substring(0, mine.lastIndexOf('.') + 1) + last;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Eleven digits as people read them: "1234 5678 036". */
    static String shown(String code) {
        return code.length() == 11 ? spaced(code.substring(0, 8)) + " " + code.substring(8) : spaced(code);
    }

    // ---- the first way's lock, kept for its tests: a setup locked with the code alone -----------------------

    private static SecretKeySpec key(String code, byte[] salt) throws Exception {
        PBEKeySpec spec = new PBEKeySpec(code.toCharArray(), salt, ROUNDS, 256);
        return new SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).getEncoded(), "AES");
    }

    /** `plain` locked with a key made from `code`: 16 bytes of salt, 12 of nonce, then the sealed bytes. */
    static byte[] seal(String code, byte[] plain) throws Exception {
        SecureRandom r = new SecureRandom();
        byte[] salt = new byte[16], iv = new byte[12];
        r.nextBytes(salt);
        r.nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key(code, salt), new GCMParameterSpec(128, iv));
        byte[] sealed = c.doFinal(plain), out = new byte[28 + sealed.length];
        System.arraycopy(salt, 0, out, 0, 16);
        System.arraycopy(iv, 0, out, 16, 12);
        System.arraycopy(sealed, 0, out, 28, sealed.length);
        return out;
    }

    /** The bytes that were sealed, or null when the code is not the one they were sealed with (or they were altered). */
    static byte[] open(String code, byte[] sealed) {
        try {
            if (sealed == null || sealed.length < 45) return null;
            byte[] salt = new byte[16], iv = new byte[12];
            System.arraycopy(sealed, 0, salt, 0, 16);
            System.arraycopy(sealed, 16, iv, 0, 12);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, key(code, salt), new GCMParameterSpec(128, iv));
            return c.doFinal(sealed, 28, sealed.length - 28);
        } catch (Exception e) {
            return null;
        }
    }

    /** A fresh code of eight digits. */
    static String newCode() {
        return String.format(java.util.Locale.US, "%08d", new SecureRandom().nextInt(100_000_000));
    }

    /** Eight digits as people read them: "1234 5678". */
    static String spaced(String code) {
        return code.length() == 8 ? code.substring(0, 4) + " " + code.substring(4) : code;
    }

    // ---- what is carried ---------------------------------------------------------------------------------

    private static boolean left(String key) {
        for (String l : LEAVE) if (key.startsWith(l)) return true;
        return false;
    }

    private static JSONObject values(Map<String, ?> all, java.util.function.Predicate<String> take) throws Exception {
        JSONObject out = new JSONObject();
        for (Map.Entry<String, ?> e : all.entrySet()) {
            if (!take.test(e.getKey())) continue;
            Object v = e.getValue();
            String type = v instanceof String ? "s" : v instanceof Boolean ? "b" : v instanceof Integer ? "i" : v instanceof Long ? "l"
                    : v instanceof Float ? "f" : v instanceof Set ? "S" : null;
            if (type == null) continue;
            out.put(e.getKey(), new JSONArray().put(type).put(v instanceof Set ? new JSONArray((Set<?>) v) : v));
        }
        return out;
    }

    /** Where Profiles keeps the family's list of profiles (names, pictures, child or not); "" until it was changed. */
    private static final String GLOBAL = "tvhome_global", LIST = "profiles";

    /** This TV's setup as one piece of text. With `test`, an empty stand-in that carries nothing of the owner's. */
    static byte[] pack(Context c, boolean test) throws Exception {
        JSONObject all = new JSONObject().put("v", 1).put("test", test);
        if (!test) {
            final java.util.List<String> account = java.util.Arrays.asList(ACCOUNT);
            all.put("iptv", values(Xtream.prefs(c).getAll(), account::contains));
            JSONObject profiles = new JSONObject();
            for (String[] p : Profiles.all(c)) {
                String file = Profiles.file(p[0]);
                profiles.put(file, values(c.getSharedPreferences(file, Context.MODE_PRIVATE).getAll(), k -> !left(k)));
            }
            all.put("profiles", profiles);
            // The profiles the family added go too. Their PINs, like the Kids lock's PIN, stay on this TV: the
            // other TV's owner sets them there.
            String list = c.getSharedPreferences(GLOBAL, Context.MODE_PRIVATE).getString(LIST, "");
            if (!list.isEmpty()) all.put("profile_list", list);
        }
        return all.toString().getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Whether a received setting is one a sender carries: of the account, only ACCOUNT; of a profile, anything
     * but LEAVE. Whatever else a sender names (another app's key, say) is not written here.
     */
    static boolean carried(boolean account, String key) {
        return key != null && (account ? java.util.Arrays.asList(ACCOUNT).contains(key) : !left(key));
    }

    private static int put(SharedPreferences.Editor e, JSONObject values, boolean account) throws Exception {
        int n = 0;
        for (java.util.Iterator<String> it = values.keys(); it.hasNext(); ) {
            String k = it.next();
            if (!carried(account, k)) continue;
            JSONArray tv = values.getJSONArray(k);
            String t = tv.getString(0);
            if ("s".equals(t)) e.putString(k, tv.getString(1));
            else if ("b".equals(t)) e.putBoolean(k, tv.getBoolean(1));
            else if ("i".equals(t)) e.putInt(k, tv.getInt(1));
            else if ("l".equals(t)) e.putLong(k, tv.getLong(1));
            else if ("f".equals(t)) e.putFloat(k, (float) tv.getDouble(1));
            else if ("S".equals(t)) {
                Set<String> set = new java.util.HashSet<>();
                for (int i = 0; i < tv.getJSONArray(1).length(); i++) set.add(tv.getJSONArray(1).getString(i));
                e.putStringSet(k, set);
            } else continue;
            n++;
        }
        return n;
    }

    /**
     * Puts a received setup in place of this TV's own. Returns what arrived, in a line for the owner; the
     * caller then has the lists fetched and the screens drawn again. A test stand-in changes nothing.
     */
    static String apply(Context c, JSONObject all) throws Exception {
        if (all.optInt("v") != 1) throw new IllegalArgumentException("another version");
        if (all.optBoolean("test")) return "test";
        boolean account = all.has("iptv") && all.getJSONObject("iptv").has("server");
        if (account) {
            Xtream.signOut(c);                                         // the old account's lists go with it
            JSONObject iptv = all.getJSONObject("iptv");
            // Another account than this TV's: every profile's favourites, Continue Watching and channel tiles kept
            // by the old provider's numbers go, as on signing in to another account (they would open other
            // titles). Before the sender's settings are written, so the ones it brings for the new account stay.
            Xtream.forgetTitlesIfNew(c, text(iptv, "server"), text(iptv, "user").trim());
            SharedPreferences.Editor e = Xtream.prefs(c).edit();
            put(e, iptv, true);
            e.apply();
        }
        JSONObject profiles = all.optJSONObject("profiles");
        int settings = 0;
        // The sender's list of profiles first, so each profile it names finds its settings below. A setup from a
        // TV that never changed its profiles carries no list: this TV keeps its own.
        String list = all.optString("profile_list", "");
        if (!list.isEmpty()) {
            // The profile in use stays (a child is not dropped into the main profile without its limits), and the
            // ones the sender does not have go for good: their settings, history, PINs and saved files.
            java.util.List<String[]> before = Profiles.all(c);
            java.util.List<String[]> after = Profiles.received(before, list, Profiles.current(c)[0]);
            c.getSharedPreferences(GLOBAL, Context.MODE_PRIVATE).edit().putString(LIST, Profiles.encode(after)).commit();
            for (String id : Profiles.dropped(before, after)) Profiles.forget(c, id);
        }
        if (profiles != null) {
            for (String[] p : Profiles.all(c)) {
                JSONObject values = profiles.optJSONObject(Profiles.file(p[0]));
                if (values == null) continue;
                SharedPreferences.Editor e = c.getSharedPreferences(Profiles.file(p[0]), Context.MODE_PRIVATE).edit();
                settings += put(e, values, false);
                e.apply();
            }
        }
        Library.reset();
        Charts.reset();
        Today.reset();
        Yours.reset();
        return (account ? "the IPTV account and " : "") + settings + " settings, with the watchlist, marks and favourites";
    }

    /** A received text setting's value ("" when missing or of another type). */
    private static String text(JSONObject values, String key) {
        JSONArray tv = values.optJSONArray(key);
        return tv != null && "s".equals(tv.optString(0)) ? tv.optString(1, "") : "";
    }

    // ---- receiving ---------------------------------------------------------------------------------------

    /** What the receive screen is told. */
    interface Arrived {
        /** A setup arrived and was unlocked. Return false to refuse it (then the sender is told so). */
        boolean take(JSONObject setup);
    }

    /** Why a wait ended with nothing delivered. */
    interface GaveUp {
        /** `timedOut`: WAIT_MS passed; otherwise TRIES callers came and none had the code. */
        void gaveUp(boolean timedOut);
    }

    /** How many callers a wait answers, right or wrong, before it stops: a guesser gets this many tries in all. */
    static final int TRIES = 20;
    /** How long a wait stays open, even with its screen left behind (Home pressed): then the door shuts. */
    static final long WAIT_MS = 10 * 60_000L;

    private static ServerSocket waiting;

    /**
     * Waits for a setup sent with `code` (all eleven digits) until stopWaiting() or one arrives. With `testOnly`,
     * only a test stand-in is accepted (for checking the wiring from a computer): a real setup is refused.
     * `gaveUp` runs (on the waiting thread) when TRIES callers came and none delivered, or WAIT_MS passed (it is
     * told which): the wait is over then.
     */
    static synchronized boolean waitFor(final String code, final boolean testOnly, final Arrived then, final GaveUp gaveUp) {
        stopWaiting();
        try {
            final ServerSocket server = new ServerSocket();
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(PORT));
            waiting = server;
            new Thread(() -> {
                int callers = 0;
                boolean done = false, expired = false;
                long until = System.currentTimeMillis() + WAIT_MS;
                // Every caller counts, whatever it sent (a wrong proof, a bad length, nothing at all): twenty, then the door shuts.
                while (!server.isClosed() && callers < TRIES) {
                    long left = until - System.currentTimeMillis();
                    if (left <= 0) {
                        expired = true;
                        break;
                    }
                    try {
                        server.setSoTimeout((int) left);
                    } catch (Exception e) {
                        break;
                    }
                    final boolean[] started = {false};
                    try (Socket s = server.accept()) {
                        // A caller has 4 seconds to say anything at all (a silent one must not hold the door for
                        // long); once its first bytes come it gets the usual 15 seconds, and only then does it count.
                        s.setSoTimeout(4000);
                        final Socket sock = s;
                        java.io.InputStream raw = new java.io.FilterInputStream(s.getInputStream()) {
                            @Override
                            public int read(byte[] b, int off, int len) throws java.io.IOException {
                                int n = super.read(b, off, len);
                                if (n > 0 && !started[0]) {
                                    started[0] = true;
                                    sock.setSoTimeout(15000);
                                }
                                return n;
                            }

                            @Override
                            public int read() throws java.io.IOException {
                                int n = super.read();
                                if (n >= 0 && !started[0]) {
                                    started[0] = true;
                                    sock.setSoTimeout(15000);
                                }
                                return n;
                            }
                        };
                        DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(raw));
                        DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(s.getOutputStream()));
                        byte[] plain = receive(in, out, code);
                        if (plain == null) continue;
                        JSONObject setup = new JSONObject(new String(plain, StandardCharsets.UTF_8));
                        boolean ok = (!testOnly || setup.optBoolean("test")) && then.take(setup);
                        out.writeBytes(ok ? "OK" : "NO");
                        out.flush();
                        if (ok) {
                            done = true;
                            break;
                        }
                    } catch (java.net.SocketTimeoutException e) {
                        // Nobody came in time (accept), or a caller went quiet (its reads): the clock above decides.
                        if (server.isClosed()) break;
                    } catch (Exception e) {
                        if (server.isClosed()) break;
                        Log.w(TAG, "receive: " + e.getClass().getSimpleName());
                    } finally {
                        if (started[0]) callers++;       // only a caller that sent something counts toward the tries
                    }
                }
                boolean mine = stopWaiting(server);          // only this wait's door: a newer one may be open by now
                if (!done && mine && (callers >= TRIES || expired) && gaveUp != null) gaveUp.gaveUp(expired);
            }, "transfer-receive").start();
            return true;
        } catch (Exception e) {
            Log.w(TAG, "cannot wait: " + e.getClass().getSimpleName());
            return false;
        }
    }

    /** Closes this wait's door; true when it was still the current wait (not replaced by a newer one). */
    private static synchronized boolean stopWaiting(ServerSocket mine) {
        try {
            mine.close();
        } catch (Exception ignored) {
        }
        boolean current = waiting == mine;
        if (current) waiting = null;
        return current;
    }

    static synchronized void stopWaiting() {
        try {
            if (waiting != null) waiting.close();
        } catch (Exception ignored) {
        }
        waiting = null;
    }

    // ---- sending -----------------------------------------------------------------------------------------

    /**
     * Hands `payload` to the TV whose code (eleven digits) was typed, at the one address the code names. Returns
     * null when that TV took it, else a line saying what went wrong. Blocks for a few seconds: call it off the
     * main thread.
     */
    static String send(Context c, String code, byte[] payload) {
        final String mine = LocalAdb.wifiAddress(c);
        if (mine == null || mine.lastIndexOf('.') < 0) return "This TV is not on Wi-Fi.";
        final String host = hostOf(code, mine);
        if (host == null) return "That is not a code a TV shows. Check the eleven digits.";
        if (host.equals(mine)) return "That is this TV's own code. Enter the code the other TV shows.";
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, PORT), 3000);
            s.setSoTimeout(20000);
            // Buffered, so each piece leaves whole, not a byte at a time.
            DataOutputStream out = new DataOutputStream(new java.io.BufferedOutputStream(s.getOutputStream(), 65536));
            DataInputStream in = new DataInputStream(new java.io.BufferedInputStream(s.getInputStream()));
            String said = hand(in, out, code, payload);
            return "OK".equals(said) ? null : "FAKE".equals(said) ? "Something at that address is not the other TV. Nothing was sent."
                    : "The other TV did not accept it. Check the code and try again.";
        } catch (java.net.SocketTimeoutException | java.net.ConnectException e) {
            // Connected and then no answer: a TV is there, busy with an earlier caller (up to 15 s) or gone quiet.
            if (s.isConnected()) return "The other TV is busy. Wait a moment and try again.";
            return "No TV is waiting at that code. Open its receive screen first, on the same Wi-Fi.";
        } catch (Exception e) {
            Log.w(TAG, "send: " + e.getClass().getSimpleName());
            return "The other TV stopped answering. Open its receive screen again and use its new code.";
        } finally {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
    }
}
