package com.gathin.tvhome;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Reminders set from the Live TV Guide (and the search's ON TV row): a programme still to come on a channel. One
 * minute before it starts a calm notice shows on whichever of this app's screens is in front ("Arsenal v Chelsea
 * starts on Sky Sports PL · OK: watch"); OK tunes in. On the home screen, left alone, it tunes in by itself when
 * the programme starts. In the player on another channel only the notice shows (OK switches).
 *
 * Kept in the profile's settings, one alarm (inexact, not waking the TV) for the soonest; set again after a restart
 * of the stick, an update, or the app being stopped. The pure rules (which is due, when the next alarm is, the
 * words) are tested on the computer.
 */
public final class Reminders {

    private Reminders() {
    }

    private static final String TAG = "Reminders", PREF = "guide_reminders";
    static final String ACTION = "com.gathin.tvhome.REMINDER";
    /** The notice comes this long before the start; a reminder is let go this long after it. */
    static final long LEAD = 60_000L, LATE = 5 * 60_000L;
    /** An alarm may come a little early or late: what is due within this much counts as due now. */
    static final long SLACK = 20_000L;
    /** How long the notice stays (and OK on it tunes in). */
    static final long SHOWN_MS = 15_000L;

    /** One reminder: a programme on a channel (its item key, "0:123"). */
    static final class Reminder {
        String key = "", channel = "", title = "";
        long start, stop;

        String id() {
            return key + "@" + start;
        }
    }

    // ---- the pure rules ---------------------------------------------------------------------------------

    /** One line per reminder, fields split by tabs (the words lose any tab or line break of their own). */
    static String write(List<Reminder> all) {
        StringBuilder b = new StringBuilder();
        for (Reminder r : all) {
            b.append(clean(r.key)).append('\t').append(clean(r.channel)).append('\t').append(clean(r.title)).append('\t')
                    .append(r.start).append('\t').append(r.stop).append('\n');
        }
        return b.toString();
    }

    static List<Reminder> parse(String text) {
        List<Reminder> out = new ArrayList<>();
        if (text == null) return out;
        for (String line : text.split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length < 5) continue;
            try {
                Reminder r = new Reminder();
                r.key = f[0];
                r.channel = f[1];
                r.title = f[2];
                r.start = Long.parseLong(f[3]);
                r.stop = Long.parseLong(f[4]);
                if (!r.key.isEmpty() && r.start > 0) out.add(r);
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    static boolean has(List<Reminder> all, String key, long start) {
        for (Reminder r : all) if (r.key.equals(key) && r.start == start) return true;
        return false;
    }

    /** Adds `r`, or takes it away when it is there already: true when it is set now. Soonest first. */
    static boolean toggle(List<Reminder> all, Reminder r) {
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id().equals(r.id())) {
                all.remove(i);
                return false;
            }
        }
        all.add(r);
        Collections.sort(all, (a, b) -> Long.compare(a.start, b.start));
        return true;
    }

    /** Without the reminders whose programme began more than LATE ago. */
    static List<Reminder> prune(List<Reminder> all, long now) {
        List<Reminder> out = new ArrayList<>();
        for (Reminder r : all) if (now < r.start + LATE) out.add(r);
        return out;
    }

    /** When the next alarm is due (never in the past), or -1 when there is none to come. */
    static long nextAlarm(List<Reminder> all, long now) {
        long best = -1;
        for (Reminder r : all) {
            if (now >= r.start + LATE) continue;
            long at = Math.max(now, r.start - LEAD);
            if (best < 0 || at < best) best = at;
        }
        return best;
    }

    /** The reminders to tell now: their minute before has come and their programme began at most LATE ago. */
    static List<Reminder> due(List<Reminder> all, long now) {
        List<Reminder> out = new ArrayList<>();
        for (Reminder r : all) if (r.start - LEAD <= now + SLACK && now < r.start + LATE) out.add(r);
        return out;
    }

    /** "Arsenal v Chelsea starts on Sky Sports PL" (or "is on" once it has begun). */
    static String words(Reminder r, String channel, long now) {
        return r.title + (now < r.start ? " starts on " : " is on ") + channel;
    }

    // ---- kept, and the alarm ----------------------------------------------------------------------------

    static List<Reminder> all(Context c) {
        return prune(parse(Profiles.prefs(c).getString(PREF, "")), System.currentTimeMillis());
    }

    private static void save(Context c, List<Reminder> all) {
        Profiles.prefs(c).edit().putString(PREF, write(all)).apply();
    }

    static boolean isSet(Context c, String key, long start) {
        return has(all(c), key, start);
    }

    /** Sets or takes away a reminder; true when it is set now. The alarm follows. */
    static boolean toggle(Context c, Reminder r) {
        List<Reminder> all = all(c);
        boolean on = toggle(all, r);
        save(c, all);
        schedule(c);
        return on;
    }

    /** Sets the one alarm for the soonest reminder (or none). Inexact and not waking the TV: a sleeping TV stays asleep. */
    static void schedule(Context c) {
        try {
            Context app = c.getApplicationContext();
            AlarmManager am = (AlarmManager) app.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            PendingIntent pi = PendingIntent.getBroadcast(app, 0, new Intent(app, Receiver.class).setAction(ACTION),
                    PendingIntent.FLAG_UPDATE_CURRENT | (android.os.Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0));
            long at = nextAlarm(all(app), System.currentTimeMillis());
            if (at < 0) am.cancel(pi);
            else am.set(AlarmManager.RTC, at, pi);
        } catch (Exception e) {
            Log.w(TAG, "alarm not set: " + e.getClass().getSimpleName());
        }
    }

    /** The alarm. Not exported: only this app's own alarm reaches it. */
    public static final class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent intent) {
            if (intent == null || !ACTION.equals(intent.getAction())) return;
            final Context app = c.getApplicationContext();
            List<Reminder> all = all(app);
            final List<Reminder> now = due(all, System.currentTimeMillis());
            // Told once: each due reminder leaves the list as it is told.
            List<Reminder> rest = new ArrayList<>(all);
            rest.removeAll(now);
            save(app, rest);
            schedule(app);
            if (!now.isEmpty()) new Handler(Looper.getMainLooper()).post(() -> {
                // No screen of this app in front (another app, or the TV asleep): kept, and told as soon as one is,
                // while the programme is still on. Dropped unseen, the reminder had done nothing at all.
                if (front == null || front.isFinishing()) untold.addAll(now);
                else for (Reminder r : now) tell(app, r);
            });
        }
    }

    // ---- the notice -------------------------------------------------------------------------------------

    /** This app's screen in front now (set by each screen as it comes and goes), main thread only. */
    private static Activity front;
    /** When a key was last pressed on the home screen (uptime ms): "left alone" means none since the notice. */
    private static long lastKeyAt;
    private static View shown;
    private static Reminder shownFor;
    private static Runnable onOk;
    private static final Handler main = new Handler(Looper.getMainLooper());

    static void inFront(Activity a) {
        front = a;
        if (untold.isEmpty()) return;
        final List<Reminder> late = new ArrayList<>(untold);
        untold.clear();
        final Context app = a.getApplicationContext();
        main.postDelayed(() -> {
            long now = System.currentTimeMillis();
            for (Reminder r : late) if (r.start > now - 30 * 60_000L) tell(app, r);   // within half an hour of its start
        }, 1500);
    }

    /** Reminders that came due while no screen of this app was in front. */
    private static final List<Reminder> untold = new ArrayList<>();

    /** A screen with a drop-down, a list or a question open: OK there is for that, not for the reminder. */
    interface Busy {
        boolean choosing();
    }

    static void gone(Activity a) {
        if (front == a) front = null;
        if (shown != null && shown.getContext() == a) dismiss();
    }

    /**
     * Each screen's keys pass here first: OK while a notice shows tunes in, and the notice takes no other key.
     * True when the key was used.
     */
    static boolean key(Activity a, KeyEvent e) {
        if (a instanceof MainActivity) lastKeyAt = android.os.SystemClock.uptimeMillis();
        if (shown == null || shown.getContext() != a || onOk == null) return false;
        int k = e.getKeyCode();
        if (k != KeyEvent.KEYCODE_DPAD_CENTER && k != KeyEvent.KEYCODE_ENTER && k != KeyEvent.KEYCODE_NUMPAD_ENTER) return false;
        if (a instanceof Busy && ((Busy) a).choosing()) return false;
        if (e.getAction() == KeyEvent.ACTION_UP) {
            Runnable go = onOk;
            dismiss();
            go.run();
        }
        return true;
    }

    private static void dismiss() {
        final View v = shown;
        shown = null;
        shownFor = null;
        onOk = null;
        if (v != null && v.getParent() instanceof android.view.ViewGroup) {
            v.animate().alpha(0f).setDuration(Ui.REVEAL_MS).withEndAction(() -> {
                if (v.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) v.getParent()).removeView(v);
            }).start();
        }
    }

    /** A reminder is due: the notice on the screen in front, if it is one of this app's. */
    static void tell(Context app, final Reminder r) {
        final Activity a = front;
        if (a == null || a.isFinishing()) return;
        final IptvDb db = IptvDb.get(app);
        final Xtream.Item x;
        try {
            x = db.byKey(r.key);
        } catch (Exception e) {
            return;
        }
        if (x == null) return;
        // Already on it in the player: nothing to say.
        if (a instanceof IptvPlayer && ((IptvPlayer) a).playingKey().equals(r.key)) return;
        String chan = HomeChannels.compactName(HomeChannels.shortName(x.name));
        final Runnable watch = () -> tune(a, x);
        show(a, words(r, chan, System.currentTimeMillis()), watch);
        shownFor = r;
        // Home in front and left alone: it tunes in by itself when the programme starts.
        if (a instanceof MainActivity) {
            final long noticeAt = android.os.SystemClock.uptimeMillis();
            long wait = Math.max(0, r.start - System.currentTimeMillis());
            main.postDelayed(() -> {
                if (front == a && lastKeyAt < noticeAt && !a.isFinishing()) {
                    dismiss();
                    watch.run();
                }
            }, wait);
        }
    }

    /** Tunes in from any of this app's screens. */
    static void tune(Activity from, Xtream.Item x) {
        if (!(from instanceof MainActivity)) {
            List<IptvPlayer.Entry> one = new ArrayList<>();
            one.add(IptvPlayer.Entry.live(from, x));
            IptvPlayer.start(from, one, 0);
            if (from instanceof IptvPlayer) from.finish();
        } else {
            from.startActivity(MainActivity.iptvIntent(from, x.key()).putExtra("tune", true)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
        }
    }

    /** The calm notice at the lower right: what starts where, and "OK: watch". */
    static void show(Activity a, String what, Runnable ok) {
        if (shown != null) {
            View old = shown;
            shown = null;
            if (old.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) old.getParent()).removeView(old);
        }
        float d = a.getResources().getDisplayMetrics().density;
        LinearLayout n = new LinearLayout(a);
        n.setOrientation(LinearLayout.VERTICAL);
        n.setPadding((int) (20 * d), (int) (12 * d), (int) (22 * d), (int) (12 * d));
        n.setBackground(Frost.panel(n, 16 * d));
        TextView k = new TextView(a);
        k.setText("REMINDER");
        k.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        k.setTextColor(0xB3FFFFFF);
        k.setLetterSpacing(0.1f);
        n.addView(k);
        TextView t = new TextView(a);
        t.setText(what);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTextColor(0xFFFFFFFF);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setMaxWidth((int) (420 * d));
        t.setMaxLines(2);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setPadding(0, (int) (4 * d), 0, (int) (2 * d));
        n.addView(t);
        TextView h = new TextView(a);
        h.setText("OK: watch");
        h.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        h.setTextColor(0xB3FFFFFF);
        n.addView(h);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        lp.setMargins(0, 0, (int) (48 * d), (int) (30 * d));
        FrameLayout host = a.findViewById(android.R.id.content);
        if (host == null) return;
        host.addView(n, lp);
        n.setAlpha(0f);
        n.setTranslationX(30 * d);
        n.animate().alpha(1f).translationX(0f).setDuration(Ui.REVEAL_MS).setInterpolator(Ui.ease()).start();
        shown = n;
        onOk = ok;
        main.postDelayed(() -> {
            if (shown == n) dismiss();
        }, SHOWN_MS);
    }
}
