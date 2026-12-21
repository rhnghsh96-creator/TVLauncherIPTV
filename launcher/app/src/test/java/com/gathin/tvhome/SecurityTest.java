package com.gathin.tvhome;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

/** The security hardening of 29 Nov: the handover between TVs, the test-hook door, and the network guards. */
public class SecurityTest {

    private static final byte[] SETUP = "{\"v\":1,\"test\":true}".getBytes(StandardCharsets.UTF_8);

    /** Runs Transfer.receive on one end of a real loopback socket and Transfer.hand on the other. */
    private static String[] handOver(String receiverCode, String senderCode, AtomicReference<byte[]> got) throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            final AtomicReference<Exception> failed = new AtomicReference<>();
            Thread t = new Thread(() -> {
                try (Socket s = server.accept()) {
                    s.setSoTimeout(10000);
                    DataOutputStream out = new DataOutputStream(s.getOutputStream());
                    byte[] plain = Transfer.receive(new DataInputStream(s.getInputStream()), out, receiverCode);
                    got.set(plain);
                    if (plain != null) {
                        out.writeBytes("OK");
                        out.flush();
                    }
                } catch (Exception e) {
                    failed.set(e);
                }
            });
            t.start();
            String said;
            try (Socket s = new Socket(InetAddress.getLoopbackAddress(), server.getLocalPort())) {
                s.setSoTimeout(10000);
                said = Transfer.hand(new DataInputStream(s.getInputStream()), new DataOutputStream(s.getOutputStream()), senderCode, SETUP);
            }
            t.join(10000);
            return new String[]{said, failed.get() == null ? "" : failed.get().getClass().getSimpleName()};
        }
    }

    @Test
    public void theRightCodeHandsTheSetupOver() throws Exception {
        AtomicReference<byte[]> got = new AtomicReference<>();
        String[] r = handOver("12345678036", "12345678036", got);
        assertEquals("OK", r[0]);
        assertArrayEquals(SETUP, got.get());
    }

    @Test
    public void aWrongCodeIsRefusedBeforeAnythingOfTheSetupIsSent() throws Exception {
        AtomicReference<byte[]> got = new AtomicReference<>(new byte[]{1});
        String[] r = handOver("12345678036", "12345679036", got);
        assertEquals("NO", r[0]);
        assertNull(got.get());              // the receiver never had a locked setup to open
    }

    @Test
    public void aSenderMeetingSomethingElseSendsNothing() throws Exception {
        // Something at the address that is not a waiting TV (any other service, or the old way's listener).
        DataInputStream in = new DataInputStream(new ByteArrayInputStream("HTTP/1.1 200 OK\r\n\r\n".getBytes(StandardCharsets.US_ASCII)));
        java.io.ByteArrayOutputStream sent = new java.io.ByteArrayOutputStream();
        assertEquals("FAKE", Transfer.hand(in, new DataOutputStream(sent), "12345678036", SETUP));
        assertEquals(0, sent.size());
    }

    @Test
    public void bothSidesMakeTheSameKeyOnlyWithTheSameCode() throws Exception {
        java.security.KeyPair r = Transfer.ephemeral(), s = Transfer.ephemeral();
        byte[] nr = new byte[16], ns = new byte[16];
        ns[0] = 7;
        byte[] pr = r.getPublic().getEncoded(), ps = s.getPublic().getEncoded();
        byte[] atR = Transfer.sessionKey("11112222033", nr, pr, ns, ps, r.getPrivate(), ps);
        byte[] atS = Transfer.sessionKey("11112222033", nr, pr, ns, ps, s.getPrivate(), pr);
        assertArrayEquals(atR, atS);
        assertFalse(Arrays.equals(atR, Transfer.sessionKey("11112222034", nr, pr, ns, ps, s.getPrivate(), pr)));
        // The proofs differ by side, so neither side's proof can be sent back as the other's.
        assertFalse(Arrays.equals(Transfer.proof(atR, "sender"), Transfer.proof(atR, "receiver")));
        byte[] locked = Transfer.lock(atR, SETUP);
        assertArrayEquals(SETUP, Transfer.unlock(atS, locked));
        locked[locked.length - 1] ^= 1;
        assertNull(Transfer.unlock(atS, locked));
    }

    @Test
    public void theCodeNamesTheReceivingTvsAddress() {
        assertEquals("12345678036", Transfer.withHost("12345678", "10.0.0.36"));
        assertEquals("1234 5678 036", Transfer.shown("12345678036"));
        assertEquals("10.0.0.36", Transfer.hostOf("12345678036", "10.0.0.20"));
        assertNull(Transfer.hostOf("12345678000", "192.168.1.20"));      // no such address
        assertNull(Transfer.hostOf("12345678255", "192.168.1.20"));
        assertNull(Transfer.hostOf("12345678", "192.168.1.20"));         // the old eight digits name no TV
        assertNull(Transfer.withHost("12345678", null));                  // not on Wi-Fi: no code
        assertEquals(20, Transfer.TRIES);
    }

    // ---- the test hooks' door ------------------------------------------------------------------------------

    @Test
    public void hooksAreHonouredOnlyThroughTheirOwnDoor() {
        assertTrue(Kit.hookDoor("com.gathin.tvhome.Hooks", "Hooks"));
        assertTrue(Kit.hookDoor("com.gathin.tvhome.IptvHooks", "IptvHooks"));
        assertFalse(Kit.hookDoor("com.gathin.tvhome.Hooks", "IptvHooks"));
        assertFalse(Kit.hookDoor("com.gathin.tvhome.MainActivity", "Hooks"));     // an ordinary start
        assertFalse(Kit.hookDoor("com.gathin.tvhome.IptvActivity", "IptvHooks"));
        assertFalse(Kit.hookDoor(null, "Hooks"));
        assertFalse(Kit.fromAdb(null, "Hooks"));
    }

    // ---- the network guards -------------------------------------------------------------------------------

    @Test
    public void picturesAreNeverFetchedFromTheHomeNetwork() throws Exception {
        for (String home : new String[]{"127.0.0.1", "10.0.0.1", "172.16.5.4", "192.168.1.1", "169.254.169.254", "224.0.0.1",
                "0.0.0.0", "::1", "fe80::1", "fd00::1"})
            assertTrue(home, Kit.homeAddress(InetAddress.getByName(home)));
        for (String away : new String[]{"8.8.8.8", "151.101.1.1", "2606:4700::1111"})
            assertFalse(away, Kit.homeAddress(InetAddress.getByName(away)));
        assertTrue(Kit.homeHost("127.0.0.1"));
        assertTrue(Kit.homeHost(""));
    }

    @Test
    public void aReplyPastItsCapFailsInsteadOfFillingMemory() throws Exception {
        byte[] small = new byte[1000];
        assertEquals(1000, Kit.readCapped(new ByteArrayInputStream(small), 1000).length);
        try {
            Kit.readCapped(new ByteArrayInputStream(new byte[40_000]), 32_000);
            org.junit.Assert.fail("a reply past its cap must fail");
        } catch (java.io.IOException expected) {
        }
    }

    @Test
    public void httpsIsTriedFirstAndHttpOnlyAfter() {
        assertEquals(Arrays.asList("http://example.com:8080"), Xtream.tries("example.com:8080/"));
        assertEquals(Arrays.asList("http://example.com"), Xtream.tries("http://example.com/player_api.php"));
        assertEquals(Arrays.asList("https://example.com"), Xtream.tries("https://example.com"));
        assertTrue(Xtream.tries("  ").isEmpty());
        assertTrue(Xtream.sameServer("https://a.tv:8080", "http://A.tv:8080"));
        assertFalse(Xtream.sameServer("https://a.tv:8080", "http://a.tv:8081"));
    }

    // ---- the fast Home helper: who wrote a log line ------------------------------------------------------------

    @Test
    public void theHelperReadsTheWritersProcessFromALogLine() {
        assertEquals(1234, ShellMain.pidOf("I/TvHomeCmd( 1234): sleep-now"));
        assertEquals(612, ShellMain.pidOf("I/ActivityManager(  612): START u0 {act=android.intent.action.MAIN cat=[android.intent.category.HOME]}"));
        assertEquals(-1, ShellMain.pidOf("I/TvHomeCmd: sleep-now"));
        assertEquals(-1, ShellMain.pidOf("I/TvHomeCmd(abc): sleep-now"));
    }

    // ---- the profile files ------------------------------------------------------------------------------

    @Test
    public void onlyProfileFilesAreCleanedFromTheSharedFolder() {
        assertTrue(ProfileMove.profileFile("profile-main-latest.json"));
        assertTrue(ProfileMove.profileFile("profile-main-20261129.json.part"));
        assertFalse(ProfileMove.profileFile("photos.json"));
        assertFalse(ProfileMove.profileFile("profile-main-latest.txt"));
    }
}
