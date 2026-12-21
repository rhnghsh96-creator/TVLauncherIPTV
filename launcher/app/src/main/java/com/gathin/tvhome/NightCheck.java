package com.gathin.tvhome;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.util.Log;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * The overnight check of favourite channels (Settings: "Check favourites overnight").
 *
 * <p>Once a night between 3 and 5 am, only when the screen has been off for 45 minutes and nothing plays, it tries up
 * to 15 favourite channels (every profile's, a different 15 each night), one at a time, 15–25 s apart. Each try reads
 * the stream's first bytes and lets go: no picture, never two streams. It stops the moment the screen comes on.
 *
 * <p>A night when more than half fail says more about the provider or the Wi-Fi than the channels: it is thrown away.
 * A channel failing two nights running is marked not working (IptvStore.markDead): it goes to the end of the
 * favourites, as a channel that failed today already does. One good night clears it. Stream addresses hold the
 * account: they are never logged or kept.
 */
final class NightCheck {
    private NightCheck() {
    }

    static final int MOST = 15, JOB = 4242;
    static final long QUIET = 45 * 60_000L;
    private static final String FILE = "iptv_night", TAG = "NightCheck";

    // ---- the rules (unit-tested) ----------------------------------------------------------------------

    /** `n` items from `all`, starting at `from` and wrapping: a different slice each night. */
    static <T> List<T> slice(List<T> all, int from, int n) {
        List<T> out = new ArrayList<>();
        if (all.isEmpty()) return out;
        for (int i = 0; i < Math.min(n, all.size()); i++) out.add(all.get((from + i) % all.size()));
        return out;
    }

    /** The start of a stream: MPEG-TS (sync byte 0x47 every 188 bytes) or an HLS playlist. */
    static boolean looksLikeStream(byte[] b, int n) {
        if (n >= 7 && new String(b, 0, 7, java.nio.charset.StandardCharsets.US_ASCII).equals("#EXTM3U")) return true;
        for (int at = 0; at < Math.min(188, n); at++) {
            if (b[at] != 0x47) continue;
            int seen = 0;
            for (int k = at; k < n; k += 188) if (b[k] == 0x47) seen++;
                else { seen = 0; break; }
            if (seen >= 3) return true;
        }
        return false;
    }

    /** A night to believe: at least one channel tried, and no more than half failed. */
    static boolean believable(int tried, int failed) {
        return tried > 0 && failed * 2 <= tried;
    }

    /** Nights failing in a row after tonight: 0 once it worked. */
    static int streak(int before, boolean ok) {
        return ok ? 0 : before + 1;
    }

    // ---- when -----------------------------------------------------------------------------------------

    /** The next alarm: tomorrow (or tonight) at a random minute between 3:00 and 4:30. */
    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        Calendar at = Calendar.getInstance();
        at.set(Calendar.HOUR_OF_DAY, 3);
        at.set(Calendar.MINUTE, new java.util.Random().nextInt(90));
        at.set(Calendar.SECOND, 0);
        if (at.getTimeInMillis() <= System.currentTimeMillis()) at.add(Calendar.DAY_OF_YEAR, 1);
        PendingIntent pi = PendingIntent.getBroadcast(c, JOB, new Intent(c, Alarm.class),
                PendingIntent.FLAG_UPDATE_CURRENT | (android.os.Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
        am.set(AlarmManager.RTC_WAKEUP, at.getTimeInMillis(), pi);
    }

    /** Screen off now; noted by Home so the check knows for how long. */
    static void screenOff(Context c) {
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putLong("screen_off_at", System.currentTimeMillis()).apply();
    }

    static boolean quietEnough(Context c) {
        PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
        if (pm == null || pm.isInteractive() || Updater.busy(c)) return false;
        long off = c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getLong("screen_off_at", 0);
        long now = System.currentTimeMillis();
        return off > 0 && off <= now && now - off >= QUIET;
    }

    public static final class Alarm extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            schedule(c);                                  // tomorrow's, whatever happens tonight
            if (!Extras.on(Profiles.prefs(c), "x_nightcheck") || !quietEnough(c)) return;
            JobScheduler js = (JobScheduler) c.getSystemService(Context.JOB_SCHEDULER_SERVICE);
            if (js == null) return;
            js.schedule(new JobInfo.Builder(JOB, new ComponentName(c, Job.class))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setOverrideDeadline(60_000).build());
        }
    }

    // ---- the check --------------------------------------------------------------------------------------

    public static final class Job extends JobService {
        private volatile boolean stop;

        @Override
        public boolean onStartJob(final JobParameters params) {
            stop = false;
            new Thread(() -> {
                try {
                    run(getApplicationContext());
                } catch (Throwable t) {
                    Log.w(TAG, "night check: " + t.getClass().getSimpleName());
                }
                jobFinished(params, false);
            }, "night-check").start();
            return true;
        }

        @Override
        public boolean onStopJob(JobParameters params) {
            stop = true;
            return false;
        }

        private void run(Context c) throws InterruptedException {
            List<Xtream.Item> favs = favourites(c);
            if (favs.isEmpty()) return;
            SharedPreferences s = c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
            int from = s.getInt("next", 0) % favs.size();
            List<Xtream.Item> tonight = slice(favs, from, MOST);
            java.util.Map<String, Boolean> result = new java.util.LinkedHashMap<>();
            java.util.Random r = new java.util.Random();
            for (Xtream.Item x : tonight) {
                if (stop || !quietStill(c)) return;           // the screen woke, or something plays: stop, keep nothing
                result.put(x.id, tryOne(c, x));
                Thread.sleep(15_000 + r.nextInt(10_000));
            }
            int failed = 0;
            for (boolean ok : result.values()) if (!ok) failed++;
            s.edit().putInt("next", from + tonight.size()).apply();
            if (!believable(result.size(), failed)) {
                Log.i(TAG, "night check thrown away: " + failed + " of " + result.size() + " failed");
                return;
            }
            SharedPreferences.Editor e = s.edit();
            for (Map.Entry<String, Boolean> m : result.entrySet()) {
                int n = streak(s.getInt("fails_" + m.getKey(), 0), m.getValue());
                e.putInt("fails_" + m.getKey(), n);
                IptvStore.markDead(c, m.getKey(), n >= 2);
            }
            e.putLong("last_run", System.currentTimeMillis()).apply();
            Log.i(TAG, "night check: " + result.size() + " tried, " + failed + " failed");
        }

        private boolean quietStill(Context c) {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            return pm != null && !pm.isInteractive() && !Updater.busy(c);
        }
    }

    /** Every profile's favourite live channels, once each, in profile order. */
    static List<Xtream.Item> favourites(Context c) {
        LinkedHashSet<String> keys = new LinkedHashSet<>();
        for (String[] p : Profiles.all(c)) {
            String favs = c.getSharedPreferences(Profiles.file(p[0]), Context.MODE_PRIVATE).getString("iptv_fav", "");
            for (String k : favs.split(",")) if (!k.isEmpty()) keys.add(k);
        }
        List<Xtream.Item> out = new ArrayList<>();
        IptvDb db = IptvDb.get(c);
        for (String k : keys) {
            Xtream.Item x = db.byKey(k);
            if (x != null && x.kind == Xtream.LIVE) out.add(x);
        }
        return out;
    }

    /** Reads the first bytes of the channel's stream (8 s at most) and lets go. The address is never written down. */
    static boolean tryOne(Context c, Xtream.Item x) {
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(Xtream.url(c, x, true)).openConnection();
            h.setConnectTimeout(8_000);
            h.setReadTimeout(8_000);
            h.setInstanceFollowRedirects(true);
            if (h.getResponseCode() >= 400) return false;
            byte[] b = new byte[188 * 6];
            int n = 0;
            try (InputStream in = h.getInputStream()) {
                for (int got; n < b.length && (got = in.read(b, n, b.length - n)) > 0; ) n += got;
            }
            return looksLikeStream(b, n);
        } catch (Exception e) {
            return false;
        } finally {
            if (h != null) h.disconnect();
        }
    }
}
