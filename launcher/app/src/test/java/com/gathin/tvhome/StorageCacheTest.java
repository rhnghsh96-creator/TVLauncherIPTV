package com.gathin.tvhome;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Smoother and lighter, using storage instead of memory (1 Dec): thumbs, colours, prefetch, kept blurs. Pure logic. */
public class StorageCacheTest {

    private static final String SHA = IptvStore.sha1("https://image.tmdb.org/t/p/w342/abc.jpg");

    @Test
    public void thumbWidthsAreThe32PxSteps() {
        assertEquals(256, IptvStore.step(240));
        assertEquals(256, IptvStore.step(256));
        assertEquals(288, IptvStore.step(257));
        assertEquals(IptvStore.step(IptvStore.decodeWidth(236, 0, 0, true)), IptvStore.decodeWidth(236, 0, 0, true));
    }

    @Test
    public void thumbNamesFollowTheFormatAndAreFoundAgain() {
        assertEquals(40, SHA.length());
        assertEquals(SHA + "_256a.webp", IptvStore.thumbName(SHA, 256, false, false, 30));
        assertEquals(SHA + "_256a.webp", IptvStore.thumbName(SHA, 256, false, true, 30));     // lossless, still webp
        assertEquals(SHA + "_256r.jpg", IptvStore.thumbName(SHA, 256, true, false, 25));      // a 16-bit photo on the old stick
        assertEquals(SHA + "_256a.png", IptvStore.thumbName(SHA, 256, false, true, 25));      // a see-through logo
        // Whatever is written can be found again.
        for (int sdk : new int[]{25, 30})
            for (boolean r : new boolean[]{true, false})
                for (boolean a : new boolean[]{true, false})
                    assertTrue(java.util.Arrays.asList(IptvStore.thumbNames(SHA, 256, sdk)).contains(IptvStore.thumbName(SHA, 256, r, a, sdk)));
    }

    @Test
    public void onlyFullScreenPicturesKeepTheirOriginal() {
        assertFalse(IptvStore.keepOriginal(256));
        assertFalse(IptvStore.keepOriginal(800));
        assertTrue(IptvStore.keepOriginal(1280));
        assertTrue(IptvStore.keepOriginal(2112));
    }

    @Test
    public void oneColourForEverySizeOfAPoster() {
        assertEquals(IptvStore.colourKey("https://image.tmdb.org/t/p/w185/abc.jpg"), IptvStore.colourKey("https://image.tmdb.org/t/p/original/abc.jpg"));
        assertNotEquals(IptvStore.colourKey("https://image.tmdb.org/t/p/w185/abc.jpg"), IptvStore.colourKey("https://image.tmdb.org/t/p/w185/abd.jpg"));
        String line = IptvStore.colourLine(IptvStore.colourKey("x"), 0xFF12A0FF);
        assertEquals(24, line.length());
        assertTrue(line.endsWith(" 12a0ff\n"));
    }

    @Test
    public void dominantColourIsTheBiggestColourfulGroup() {
        int[] px = new int[100];
        for (int i = 0; i < 100; i++) px[i] = i < 45 ? 0xFF101010 : i < 85 ? 0xFFE02020 : 0x00FFFFFF;
        int d = IptvStore.dominant(px);
        assertEquals(0xFF, d >>> 24);
        assertTrue((d >> 16 & 0xff) > 200 && (d & 0xff) < 60);         // red outweighs a slightly bigger dark grey
        assertEquals(0xFF202020, IptvStore.dominant(new int[]{0, 0x10FFFFFF}));
    }

    @Test
    public void prefetchIsForPublicPictureHostsOnly() {
        String provider = "line.example-iptv.net";
        assertTrue(IptvStore.prefetchable("https://image.tmdb.org/t/p/w342/abc.jpg", provider));
        assertTrue(IptvStore.prefetchable("https://a.espncdn.com/i/teamlogos/nba/500/bos.png", provider));
        assertTrue(IptvStore.prefetchable("https://raw.githubusercontent.com/tv-logo/tv-logos/main/countries/uk/bbc.png", provider));
        assertTrue(IptvStore.prefetchable("https://iptv-org.github.io/logo.png", provider));
        assertFalse(IptvStore.prefetchable("http://line.example-iptv.net/images/abc.jpg", provider));
        assertFalse(IptvStore.prefetchable("http://image.tmdb.org/x.jpg", "image.tmdb.org"));      // the provider's host, whatever its name
        assertFalse(IptvStore.prefetchable("https://raw.githubusercontent.com/someone/else/x.png", provider));
        assertFalse(IptvStore.prefetchable("https://eviltmdb.org/x.png", provider));
        assertFalse(IptvStore.prefetchable("ftp://image.tmdb.org/x.png", provider));
        assertFalse(IptvStore.prefetchable(null, provider));
    }

    @Test
    public void storageIsUsedWhenThereIsRoom() {
        long gb = 1L << 30;
        assertEquals(400L << 20, IptvStore.storeLimits(8 * gb)[0]);
        assertEquals(300L << 20, IptvStore.storeLimits(8 * gb)[1]);
        assertEquals(60L << 20, IptvStore.storeLimits(gb)[0]);
        assertEquals(40L << 20, IptvStore.storeLimits(gb)[1]);
        assertEquals(128L << 20, Kit.netCacheBytes(8 * gb));
        assertEquals(32L << 20, Kit.netCacheBytes(gb));
    }

    @Test
    public void keptBlursAreKeyedByWallpaperSizeAndPath() {
        String k = Frost.diskKey("dn_day", 1920, 1080, true);
        assertEquals(20, k.length());
        assertTrue(k.matches("[0-9a-f]{20}"));
        assertEquals(k, Frost.diskKey("dn_day", 1920, 1080, true));
        assertNotEquals(k, Frost.diskKey("dn_day", 1920, 1080, false));
        assertNotEquals(k, Frost.diskKey("dn_day", 1280, 720, true));
        assertNotEquals(k, Frost.diskKey("dn_night", 1920, 1080, true));
    }
}
