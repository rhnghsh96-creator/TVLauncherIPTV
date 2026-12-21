package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

/** Proper logos and game lines on the channel tiles of the home screen. */
public class FeatR6LogosTest {

    @Test
    public void providerNamesComeDownToThePlainChannelName() {
        assertEquals("sky sports f1", ChannelLogos.normalise("UK: SKY SPORTS F1 HD"));
        assertEquals("sky sports f1", ChannelLogos.normalise("UK | Sky Sports F1 ᴴᴰ"));
        assertEquals("sky sports f1", ChannelLogos.normalise("Sky Sports F 1 FHD"));
        assertEquals("sky sports main event", ChannelLogos.normalise("UK: Sky Sports Main Event (Backup)"));
        assertEquals("sky sports premier league", ChannelLogos.normalise("VIP | UK: SKY SPORTS PREMIER LEAGUE 4K RAW"));
        assertEquals("cnbc", ChannelLogos.normalise("US | CNBC FHD"));
        assertEquals("cnbc", ChannelLogos.normalise("US CNBC"));
        assertEquals("sky news", ChannelLogos.normalise("[UK] Sky News ᴿᴬᵂ"));
        assertEquals("tnt sports 1", ChannelLogos.normalise("UK: TNT Sports 1 1080p 50fps"));
    }

    @Test
    public void namesMatchAcrossSpacingAndShortForms() {
        assertTrue(ChannelLogos.same("UK: SKY SPORTS F1 HD", "Sky Sports F1"));
        assertTrue(ChannelLogos.same("SkySports F1 FHD", "Sky Sports F1"));
        assertTrue(ChannelLogos.same("UK: Sky Sports PL", "Sky Sports Premier League"));
        assertTrue(ChannelLogos.same("UK: Sky F1", "Sky Sports F1"));
        assertTrue(ChannelLogos.same("UK: BT Sport 1", "TNT Sports 1"));
        assertFalse(ChannelLogos.same("UK: Sky Sports F1", "Sky Sports Football"));
        assertFalse(ChannelLogos.same("UK: Sky Sports Main Event", "Sky Sports+"));
        assertFalse(ChannelLogos.same("", ""));
    }

    @Test
    public void theCountryComesFromThePrefixOrTheBrackets() {
        assertEquals("uk", ChannelLogos.country("UK: Sky Sports F1"));
        assertEquals("us", ChannelLogos.country("US | CNBC"));
        assertEquals("us", ChannelLogos.country("USA - ESPN"));
        assertEquals("uk", ChannelLogos.country("Sky News [GB]"));
        assertEquals("ca", ChannelLogos.country("CA CNBC"));
        assertEquals("", ChannelLogos.country("Sky Sports F1"));
        assertEquals("", ChannelLogos.country("TV5 Monde"));
    }

    @Test
    public void tvLogosAddressFollowsTheirNaming() {
        assertEquals("https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/united-kingdom/sky-sports-f1-uk.png",
                ChannelLogos.tvLogosUrl("sky sports f1", "uk"));
        assertEquals("https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/united-states/cnbc-us.png",
                ChannelLogos.tvLogosUrl("cnbc", "us"));
        assertNull(ChannelLogos.tvLogosUrl("cnbc", ""));
    }

    @Test
    public void onlyLogosAndroidCanShowArePickedTheChannelsOwnFirst() {
        assertEquals(-1, ChannelLogos.logoScore("SVG", null, true, 600, 200));
        assertEquals(-1, ChannelLogos.logoScore("AVIF", null, true, 600, 200));
        assertTrue(ChannelLogos.logoScore("PNG", null, true, 512, 76) > ChannelLogos.logoScore("PNG", "UHD", true, 200, 200));
        assertTrue(ChannelLogos.logoScore("JPEG", null, true, 512, 76) >= 0);
    }

    @Test
    public void glassIsDarkBehindWhiteLogosAndLightBehindDarkOnes() {
        assertFalse(ChannelLogos.lightGlass(ChannelLogos.glass(0.95f)));   // white on clear
        assertTrue(ChannelLogos.lightGlass(ChannelLogos.glass(0.1f)));     // navy on clear
        assertFalse(ChannelLogos.lightGlass(ChannelLogos.glass(0.5f)));
    }

    @Test
    public void blankOrFlatPicturesAreNoLogo() {
        assertTrue(ChannelLogos.broken(8, 8, 1f, 0.3f));
        assertTrue(ChannelLogos.broken(200, 80, 0f, 0f));       // all see-through
        assertTrue(ChannelLogos.broken(200, 200, 1f, 0.001f));  // a grey placeholder square
        assertFalse(ChannelLogos.broken(208, 31, 0.4f, 0.2f));
    }

    private static Sports.Game game(String state, long start, String home, String away, String channel, String key) {
        Sports.Game g = new Sports.Game();
        g.id = home + away;
        g.path = "soccer/eng.1";
        g.state = state;
        g.start = start;
        g.home.abbr = home;
        g.away.abbr = away;
        Xtream.Item x = new Xtream.Item();
        x.name = channel;
        x.id = key;
        x.kind = 0;
        g.channel = x;
        return g;
    }

    private static final long NOW = 1_795_000_000_000L;

    @Test
    public void aLiveGameReadsLiveWithBothSides() {
        assertEquals("LIVE · ARS v CHE", HomeChannels.gameLine(game("in", NOW - 1_000_000, "ARS", "CHE", "x", "1"), NOW));
    }

    @Test
    public void aGameWithinTwoHoursGivesItsTimeLaterOnesNothing() {
        Sports.Game soon = game("pre", NOW + 3600_000L, "LIV", "MCI", "x", "1");
        String time = new java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(new java.util.Date(soon.start));
        assertEquals(time + " · LIV v MCI", HomeChannels.gameLine(soon, NOW));
        assertNull(HomeChannels.gameLine(game("pre", NOW + 3 * 3600_000L, "LIV", "MCI", "x", "1"), NOW));
        assertNull(HomeChannels.gameLine(game("post", NOW - 3600_000L, "LIV", "MCI", "x", "1"), NOW));
        Sports.Game tbd = game("pre", NOW + 600_000L, "LIV", "MCI", "x", "1");
        tbd.timeTbd = true;
        assertNull(HomeChannels.gameLine(tbd, NOW));
    }

    @Test
    public void aFormulaOneSessionNamesTheSession() {
        Sports.Game g = game("in", NOW, "", "", "x", "1");
        g.path = "racing/f1";
        g.home.name = "Race";
        assertEquals("LIVE · F1 Race", HomeChannels.gameLine(g, NOW));
    }

    @Test
    public void theTilesGameIsItsOwnOrACopyOfItsChannelLiveFirst() {
        Sports.Game later = game("pre", NOW + 3600_000L, "LIV", "MCI", "UK: Sky Sports Premier League HD", "99");
        Sports.Game live = game("in", NOW - 600_000L, "ARS", "CHE", "UK: SKY SPORTS PREMIER LEAGUE FHD", "98");
        Sports.Game elsewhere = game("in", NOW, "TOT", "NEW", "UK: TNT Sports 1", "97");
        assertSame(live, HomeChannels.pick(Arrays.asList(later, live, elsewhere), "0:12", "UK: Sky Sports Premier League", NOW));
        assertSame(later, HomeChannels.pick(Arrays.asList(later, elsewhere), "0:99", "something else", NOW));
        assertNull(HomeChannels.pick(Arrays.asList(elsewhere), "0:12", "US | CNBC", NOW));
    }
}
