package com.gathin.tvhome;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

/** Type on phone (PhoneType): the one-time link, who may call, and what a request may carry. */
public class FeatR4PhoneTest {

    private static final String TOKEN = "abcdefghijkmnpqrstuvwxyz23";
    private static final String HOST = "192.168.1.20:41234";
    private static final String[] LABELS = {"Server address", "Username", "Password"};
    private static final int[] KINDS = {PhoneType.URL, PhoneType.TEXT, PhoneType.SECRET};

    private static PhoneType.Answer ask(String request) throws IOException {
        return PhoneType.decide(new ByteArrayInputStream(request.getBytes(StandardCharsets.UTF_8)), TOKEN, HOST, "Sign in", LABELS, KINDS);
    }

    private static String post(String path, String host, String body) {
        return "POST " + path + " HTTP/1.1\r\nHost: " + host + "\r\nContent-Type: application/x-www-form-urlencoded\r\n"
                + "Content-Length: " + body.getBytes(StandardCharsets.UTF_8).length + "\r\n\r\n" + body;
    }

    @Test
    public void tokenIsLongRandomAndFromTheAlphabet() {
        SecureRandom r = new SecureRandom();
        String a = PhoneType.token(r), b = PhoneType.token(r);
        assertEquals(26, a.length());                          // 26 x 5 bits = 130 bits
        assertTrue(a.matches("[a-km-np-z2-9]+"));
        assertNotEquals(a, b);
    }

    @Test
    public void sameComparesWholeStrings() {
        assertTrue(PhoneType.same("/abc", "/abc"));
        assertFalse(PhoneType.same("/abc", "/abd"));
        assertFalse(PhoneType.same("/abc", "/abcd"));
        assertFalse(PhoneType.same(null, "/abc"));
        assertFalse(PhoneType.same("", "/abc"));
    }

    @Test
    public void onlyHomeNetworkCallersOnTheTvsOwnNetwork() {
        byte[] tv = {(byte) 192, (byte) 168, 1, 20};
        assertTrue(PhoneType.lanPeer(new byte[]{(byte) 192, (byte) 168, 1, 33}, tv, 24));
        assertFalse(PhoneType.lanPeer(new byte[]{(byte) 192, (byte) 168, 2, 33}, tv, 24));     // another network at home
        assertFalse(PhoneType.lanPeer(new byte[]{127, 0, 0, 1}, tv, 24));                      // loopback
        assertFalse(PhoneType.lanPeer(new byte[]{100, 101, 1, 2}, tv, 24));                    // Tailscale
        assertFalse(PhoneType.lanPeer(new byte[]{8, 8, 8, 8}, tv, 24));                        // the internet
        assertFalse(PhoneType.lanPeer(new byte[16], tv, 24));                                  // IPv6
        assertTrue(PhoneType.lanPeer(new byte[]{10, 0, 9, 9}, new byte[]{10, 0, 0, 2}, 16));
        assertTrue(PhoneType.lanPeer(new byte[]{(byte) 172, 20, 0, 9}, null, 0));             // size unknown: private is enough
        assertFalse(PhoneType.lanPeer(new byte[]{(byte) 172, 32, 0, 9}, null, 0));            // just outside 172.16/12
    }

    @Test
    public void getOnTheSecretPathIsThePage() throws IOException {
        PhoneType.Answer a = ask("GET /" + TOKEN + " HTTP/1.1\r\nHost: " + HOST + "\r\n\r\n");
        assertEquals(200, a.status);
        assertTrue(a.page);
        assertNull(a.words);
        assertTrue(a.body.contains("type=\"password\""));
        assertTrue(a.body.contains("name=\"f2\""));
        assertFalse(a.body.contains("type=\"url\""));                 // an address without http:// must still send
        assertFalse(a.body.contains("<script"));
        assertFalse(a.body.contains("src="));                         // nothing from elsewhere
        assertFalse(a.body.contains("http"));
    }

    @Test
    public void wrongTokenOrHostIsRefusedTheSameWay() throws IOException {
        assertEquals(404, ask("GET /" + TOKEN.substring(1) + "x HTTP/1.1\r\nHost: " + HOST + "\r\n\r\n").status);
        assertEquals(404, ask("GET / HTTP/1.1\r\nHost: " + HOST + "\r\n\r\n").status);
        assertEquals(404, ask("GET /" + TOKEN + " HTTP/1.1\r\nHost: evil.example:41234\r\n\r\n").status);
        assertEquals(404, ask("GET /" + TOKEN + " HTTP/1.1\r\n\r\n").status);
        assertEquals(404, ask("PUT /" + TOKEN + " HTTP/1.1\r\nHost: " + HOST + "\r\n\r\n").status);
        assertNull(ask(post("/nope", HOST, "f0=x")).words);
    }

    @Test
    public void postFillsTheBoxesInOrder() throws IOException {
        PhoneType.Answer a = ask(post("/" + TOKEN, HOST, "f0=example.com%3A8080&f2=p%26ss+w%C3%B6rd%0A&f1=me&f1=again&zz=1"));
        assertEquals(200, a.status);
        assertArrayEquals(new String[]{"example.com:8080", "me", "p&ss wörd"}, a.words);
        assertFalse(a.body.contains("p&amp;ss"));                     // the reply never echoes what was typed
    }

    @Test
    public void tooBigBrokenOrUnframedBodiesAreRefused() throws IOException {
        StringBuilder big = new StringBuilder("f0=");
        while (big.length() <= PhoneType.MAX_BODY) big.append('a');
        assertEquals(413, ask(post("/" + TOKEN, HOST, big.toString())).status);
        assertEquals(400, ask(post("/" + TOKEN, HOST, "f0=%zz")).status);
        assertEquals(400, ask("POST /" + TOKEN + " HTTP/1.1\r\nHost: " + HOST + "\r\nContent-Type: application/x-www-form-urlencoded\r\n"
                + "Transfer-Encoding: chunked\r\n\r\n3\r\nf0=\r\n0\r\n\r\n").status);
        assertEquals(400, ask("POST /" + TOKEN + " HTTP/1.1\r\nHost: " + HOST + "\r\nContent-Type: text/plain\r\nContent-Length: 4\r\n\r\nf0=x").status);
        // A head longer than allowed is cut off unread.
        StringBuilder head = new StringBuilder("GET /" + TOKEN + " HTTP/1.1\r\nHost: " + HOST + "\r\nX: ");
        while (head.length() <= PhoneType.MAX_HEAD) head.append('a');
        assertEquals(400, ask(head + "\r\n\r\n").status);
    }

    @Test
    public void cleanKeepsOneLineAndCaps() {
        assertEquals("key123", PhoneType.clean("key123\r\n"));
        assertEquals("a b", PhoneType.clean("a\tb".replace('\t', ' ')));
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 3000; i++) s.append('x');
        assertEquals(PhoneType.MAX_CHARS, PhoneType.clean(s.toString()).length());
    }

    @Test
    public void labelsAreEscapedOnThePage() {
        String p = PhoneType.page("<b>", new String[]{"\"x\" & y"}, new int[]{PhoneType.TEXT});
        assertFalse(p.contains("<b>"));
        assertTrue(p.contains("&quot;x&quot; &amp; y"));
    }

    @Test
    public void replyHasTheGuardsAndNoCors() {
        String r = new String(PhoneType.reply(new PhoneType.Answer(200, "hi", null, true)), StandardCharsets.UTF_8);
        assertTrue(r.startsWith("HTTP/1.1 200 OK\r\n"));
        assertTrue(r.contains("Cache-Control: no-store"));
        assertTrue(r.contains("Content-Security-Policy: default-src 'none'"));
        assertTrue(r.contains("Connection: close"));
        assertFalse(r.toLowerCase().contains("access-control"));
        assertTrue(r.endsWith("\r\n\r\nhi"));
    }

    @Test
    public void kindsFollowTheBoxesInputType() {
        assertEquals(PhoneType.SECRET, PhoneType.kindOf(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD));
        assertEquals(PhoneType.URL, PhoneType.kindOf(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI));
        assertEquals(PhoneType.NUMBER, PhoneType.kindOf(android.text.InputType.TYPE_CLASS_NUMBER));
        assertEquals(PhoneType.TEXT, PhoneType.kindOf(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        assertTrue(PhoneType.hides(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD));
        assertFalse(PhoneType.hides(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
    }

    @Test
    public void aSlowCallerRunsOutOfTime() {
        InputStream drip = new InputStream() {
            @Override
            public int read() {
                return 'a';
            }
        };
        try {
            PhoneType.decide(new PhoneType.Deadline(drip, System.currentTimeMillis() - 1), TOKEN, HOST, "t", LABELS, KINDS);
            fail("should have given up");
        } catch (IOException expected) {
            assertTrue(expected instanceof java.net.SocketTimeoutException);
        }
    }
}
