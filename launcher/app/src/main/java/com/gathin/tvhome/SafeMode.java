package com.gathin.tvhome;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A guard against a build that crashes at start. Home is this app and the Home button brings it back, so a crash
 * at start would loop on a TV nobody here can reach. Three crashes within ten minutes, and Home opens this plain
 * screen instead (no pictures, no network until asked): check for an update, open Fire TV's own home, or try again.
 * Home shown for 15 seconds without a crash clears the count.
 */
final class SafeMode {
    private SafeMode() {
    }

    static final int CRASHES = 3;
    static final long WINDOW = 10 * 60_000L, STABLE = 15_000L;
    private static final String FILE = "tvhome_safe";

    /** From the crash handler: written at once (commit), as the process is about to end. */
    static void crashed(Context c) {
        SharedPreferences s = c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        s.edit().putString("crashes", add(s.getString("crashes", ""), System.currentTimeMillis())).commit();
    }

    /**
     * Fire TV's own home, opened on purpose (Settings → Fire TV's own home): TV Home's watchers leave it alone for
     * 30 minutes, or until TV Home shows again (the remote's Home button still brings TV Home back at once).
     */
    static void openFireHome(android.app.Activity a) {
        a.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putLong("fire_home_at", System.currentTimeMillis()).commit();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .setPackage("com.amazon.tv.launcher").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            a.startActivity(i);
        } catch (RuntimeException e) {
            fireHomeDone(a);
            a.startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }

    static boolean onFireHome(Context c) {
        long at = c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getLong("fire_home_at", 0), now = System.currentTimeMillis();
        return at > 0 && at <= now && now - at < 30 * 60_000L;
    }

    static void fireHomeDone(Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
        if (p.contains("fire_home_at")) p.edit().remove("fire_home_at").apply();
    }

    static boolean on(Context c) {
        return tripped(c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString("crashes", ""), System.currentTimeMillis());
    }

    static void stable(Context c) {
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().remove("crashes").apply();
    }

    /** The crash times kept: the newest few, comma-separated. */
    static String add(String list, long at) {
        StringBuilder sb = new StringBuilder();
        String[] old = list.isEmpty() ? new String[0] : list.split(",");
        for (int i = Math.max(0, old.length - (CRASHES - 1)); i < old.length; i++) sb.append(old[i]).append(',');
        return sb.append(at).toString();
    }

    /** CRASHES crashes within WINDOW of now. A clock set back doesn't count old ones as new. */
    static boolean tripped(String list, long now) {
        int recent = 0;
        for (String s : list.split(",")) {
            try {
                long t = Long.parseLong(s.trim());
                if (t <= now && now - t < WINDOW) recent++;
            } catch (NumberFormatException ignored) {
            }
        }
        return recent >= CRASHES;
    }

    /** The plain screen. Built from nothing the crashing build might have broken: text and three buttons. */
    public static final class Recovery extends Activity {
        @Override
        protected void onCreate(Bundle b) {
            super.onCreate(b);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER);
            col.setBackgroundColor(0xFF101216);
            TextView title = line("TV Home had trouble starting", 26, true);
            col.addView(title);
            TextView what = line("It stopped three times in a few minutes, so it's in safe mode. A problem report was saved.", 16, false);
            what.setPadding(0, dp(10), 0, dp(26));
            col.addView(what);
            final TextView status = line("", 15, false);
            TextView update = button("Check for update");
            update.setOnClickListener(v -> {
                status.setText("Checking…");
                Updater.check(this, false, (words, installing) -> status.setText(words));
            });
            TextView fire = button("Open Fire TV's own home");
            fire.setOnClickListener(v -> {
                Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                        .setPackage("com.amazon.tv.launcher").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    startActivity(i);
                } catch (RuntimeException e) {
                    startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                }
            });
            TextView again = button("Try TV Home again");
            again.setOnClickListener(v -> {
                stable(this);
                startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                finish();
            });
            TextView send = button("Send the problem report");
            send.setOnClickListener(v -> ReportQr.show(this));
            java.util.List<TextView> buttons = new java.util.ArrayList<>(java.util.Arrays.asList(update, send, fire, again));
            if (Updater.early(this)) {
                // A pre-release that broke this TV: back to the version every TV has.
                final TextView stable = button("Turn off Early updates");
                stable.setOnClickListener(v -> {
                    Updater.setEarly(this, false);
                    stable.setVisibility(android.view.View.GONE);
                    status.setText("Early updates are off. Check for update now takes the version every TV has");
                    update.requestFocus();
                });
                buttons.add(1, stable);
            }
            for (TextView t : buttons) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(420), -2);
                lp.topMargin = dp(10);
                col.addView(t, lp);
            }
            status.setPadding(0, dp(18), 0, 0);
            col.addView(status);
            setContentView(col);
            update.requestFocus();
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent e) {
            // Back stays here: behind this there is only the screen that crashed.
            if (e.getKeyCode() == KeyEvent.KEYCODE_BACK) return true;
            return super.dispatchKeyEvent(e);
        }

        private int dp(int v) {
            return (int) (v * getResources().getDisplayMetrics().density);
        }

        private TextView line(String s, int sp, boolean bold) {
            TextView t = new TextView(this);
            t.setText(s);
            t.setTextSize(sp);
            t.setTextColor(0xFFFFFFFF);
            t.setGravity(Gravity.CENTER);
            t.setMaxWidth(dp(760));
            if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
            return t;
        }

        private TextView button(String s) {
            final TextView t = line(s, 17, false);
            t.setFocusable(true);
            t.setClickable(true);
            t.setPadding(dp(16), dp(12), dp(16), dp(12));
            t.setBackgroundColor(0x33FFFFFF);
            t.setOnFocusChangeListener((v, has) -> {
                t.setBackgroundColor(has ? 0xFFFFFFFF : 0x33FFFFFF);
                t.setTextColor(has ? 0xFF101216 : 0xFFFFFFFF);
            });
            return t;
        }
    }
}
