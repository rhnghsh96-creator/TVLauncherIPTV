package com.gathin.tvhome;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;

/**
 * What music is playing on the TV, from any app (Amazon Music, Spotify, YouTube, AirPlay...), for Home's music
 * backdrop, the Now playing button on the top bar and the Control Center's card. Needs MediaListener enabled; without
 * it nothing is ever shown and nothing breaks.
 */
final class NowPlaying {
    /** One song as it is now. */
    static final class Song {
        String title = "", artist = "", album = "", pkg = "", appName = "";
        Bitmap art;
        boolean playing;
        long position, duration, at;     // position in ms at uptime `at`
        float speed = 1f;

        /** The position now, moving on while it plays. */
        long positionNow() {
            if (!playing) return position;
            long p = position + (long) ((SystemClock.elapsedRealtime() - at) * speed);
            return duration > 0 ? Math.min(duration, p) : p;
        }

        String key() {
            return pkg + "|" + title + "|" + artist;
        }
    }

    interface Listener {
        void changed(Song now);          // null: nothing is playing
    }

    /** A paused song stays shown this long, then it is let go. */
    static final long PAUSED_KEEP_MS = 5 * 60_000L;

    private static NowPlaying one;
    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new ArrayList<>();
    private final List<MediaController> watched = new ArrayList<>();
    private MediaSessionManager msm;
    private boolean started;
    private Song song;
    private String artFor = "";
    private long pausedSince;
    /** The paused song whose clock is running (or ran out): its clock restarts only once it plays again. */
    private String pausedKey;

    static synchronized NowPlaying get(Context c) {
        if (one == null) one = new NowPlaying(c.getApplicationContext());
        return one;
    }

    private NowPlaying(Context c) {
        ctx = c;
    }

    /** Whether this app may see other apps' music (MediaListener is switched on). */
    static boolean allowed(Context c) {
        String on = android.provider.Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        return on != null && on.contains(c.getPackageName() + "/");
    }

    Song song() {
        return song;
    }

    void listen(Listener l) {
        if (!listeners.contains(l)) listeners.add(l);
        // Nothing was worked out while no one listened (Home behind an app): look again now, which tells everyone.
        if (started) {
            pick();                          // tells every listener, this one too
            return;
        }
        start();
        l.changed(song);
    }

    void stopListening(Listener l) {
        listeners.remove(l);
    }

    private final MediaSessionManager.OnActiveSessionsChangedListener sessions = list -> watch(list);

    private void start() {
        if (started) return;
        try {
            msm = (MediaSessionManager) ctx.getSystemService(Context.MEDIA_SESSION_SERVICE);
            ComponentName me = new ComponentName(ctx, MediaListener.class);
            msm.addOnActiveSessionsChangedListener(sessions, me, main);
            started = true;
            watch(msm.getActiveSessions(me));
        } catch (Throwable e) {
            started = false;                 // not allowed (yet): tried again on the next listen or refresh
        }
    }

    /** Asks again (the listener was just switched on, or Home came back). */
    void refresh() {
        main.post(() -> {
            if (!started) start();
            else {
                try {
                    watch(msm.getActiveSessions(new ComponentName(ctx, MediaListener.class)));
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private final MediaController.Callback cb = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            pick();
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            pick();
        }

        @Override
        public void onSessionDestroyed() {
            refresh();
        }
    };

    private void watch(List<MediaController> list) {
        for (MediaController c : watched) {
            try {
                c.unregisterCallback(cb);
            } catch (Throwable ignored) {
            }
        }
        watched.clear();
        if (list != null) {
            for (MediaController c : list) {
                if (c.getPackageName().equals(ctx.getPackageName())) continue;     // Stage's own player
                c.registerCallback(cb, main);
                watched.add(c);
            }
        }
        pick();
    }

    /** The controller of the song shown, for the buttons. */
    private MediaController current() {
        if (song == null) return null;
        for (MediaController c : watched) if (c.getPackageName().equals(song.pkg)) return c;
        return null;
    }

    /** The one to show: a playing session first (the list is newest first), else the newest paused one. */
    private void pick() {
        // No one is showing it (Home is behind an app): skip the work; listen() looks again on the way back.
        if (listeners.isEmpty()) {
            main.removeCallbacks(letGo);
            // Only note a song playing again, so a let-go song that resumed while away gets a fresh clock later.
            for (MediaController c : watched) {
                PlaybackState s = c.getPlaybackState();
                if (s != null && s.getState() == PlaybackState.STATE_PLAYING) pausedKey = null;
            }
            return;
        }
        MediaController best = null;
        for (MediaController c : watched) {
            PlaybackState s = c.getPlaybackState();
            if (s != null && s.getState() == PlaybackState.STATE_PLAYING && c.getMetadata() != null) {
                best = c;
                break;
            }
        }
        if (best == null) {
            for (MediaController c : watched) {
                PlaybackState s = c.getPlaybackState();
                if (s != null && c.getMetadata() != null && (s.getState() == PlaybackState.STATE_PAUSED
                        || s.getState() == PlaybackState.STATE_BUFFERING)) {
                    best = c;
                    break;
                }
            }
        }
        Song next = best == null ? null : read(best);
        if (next != null && next.title.isEmpty()) next = null;
        if (next != null && !next.playing) {
            // Keyed on the song, not on what is shown: a song let go after 5 paused minutes stays let go (song is
            // null by then) until it plays again or another song pauses.
            if (!next.key().equals(pausedKey)) {
                pausedKey = next.key();
                pausedSince = SystemClock.elapsedRealtime();
            }
            if (SystemClock.elapsedRealtime() - pausedSince > PAUSED_KEEP_MS) next = null;
        } else if (next != null) pausedKey = null;         // playing: its next pause starts a fresh clock
        if (next != null && song != null && song.key().equals(next.key()) && next.art == null) next.art = song.art;
        song = next;
        main.removeCallbacks(letGo);
        if (song != null && !song.playing) main.postDelayed(letGo, PAUSED_KEEP_MS + 500);
        tell();
        if (song != null && song.art == null && best != null) fetchArt(best, song);
    }

    private final Runnable letGo = this::pick;

    private void tell() {
        for (Listener l : new ArrayList<>(listeners)) l.changed(song);
    }

    private Song read(MediaController c) {
        Song s = new Song();
        MediaMetadata m = c.getMetadata();
        PlaybackState st = c.getPlaybackState();
        s.pkg = c.getPackageName();
        s.appName = appName(s.pkg);
        if (m != null) {
            s.title = text(m, MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
            s.artist = text(m, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST,
                    MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
            s.album = text(m, MediaMetadata.METADATA_KEY_ALBUM);
            s.duration = Math.max(0, m.getLong(MediaMetadata.METADATA_KEY_DURATION));
            for (String k : new String[]{MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART,
                    MediaMetadata.METADATA_KEY_DISPLAY_ICON}) {
                Bitmap b = m.getBitmap(k);
                if (b != null && !b.isRecycled()) {
                    s.art = b;
                    break;
                }
            }
        }
        if (st != null) {
            s.playing = st.getState() == PlaybackState.STATE_PLAYING;
            s.position = Math.max(0, st.getPosition());
            s.at = st.getLastPositionUpdateTime() > 0 ? st.getLastPositionUpdateTime() : SystemClock.elapsedRealtime();
            s.speed = st.getPlaybackSpeed() == 0 ? 1f : st.getPlaybackSpeed();
        }
        return s;
    }

    private static String text(MediaMetadata m, String... keys) {
        for (String k : keys) {
            CharSequence v = m.getText(k);
            if (v != null && v.toString().trim().length() > 0) return v.toString().trim();
        }
        return "";
    }

    private String appName(String pkg) {
        try {
            return String.valueOf(ctx.getPackageManager().getApplicationLabel(ctx.getPackageManager().getApplicationInfo(pkg, 0)));
        } catch (Throwable e) {
            return "";
        }
    }

    /** The cover given only as an address (many apps do): fetched once per song, off the main thread. */
    private void fetchArt(MediaController c, final Song s) {
        MediaMetadata m = c.getMetadata();
        if (m == null || artFor.equals(s.key())) return;
        String uri = null;
        for (String k : new String[]{MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI}) {
            String v = m.getString(k);
            if (v != null && !v.isEmpty()) {
                uri = v;
                break;
            }
        }
        if (uri == null) return;
        artFor = s.key();
        final String from = uri;
        Ui.work(() -> {
            Bitmap b = null;
            try (java.io.InputStream in = from.startsWith("http") ? new java.net.URL(from).openStream()
                    : ctx.getContentResolver().openInputStream(android.net.Uri.parse(from))) {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inPreferredConfig = Bitmap.Config.ARGB_8888;
                b = BitmapFactory.decodeStream(in, null, o);
                if (b != null && b.getWidth() > 600) b = Bitmap.createScaledBitmap(b, 600, 600 * b.getHeight() / b.getWidth(), true);
            } catch (Throwable ignored) {
            }
            final Bitmap got = b;
            main.post(() -> {
                if (got != null && song != null && song.key().equals(s.key())) {
                    song.art = got;
                    tell();
                }
            });
        });
    }

    // ---- the buttons ----

    void playPause() {
        MediaController c = current();
        if (c == null) return;
        if (song.playing) c.getTransportControls().pause();
        else c.getTransportControls().play();
    }

    void next() {
        MediaController c = current();
        if (c != null) c.getTransportControls().skipToNext();
    }

    void previous() {
        MediaController c = current();
        if (c != null) c.getTransportControls().skipToPrevious();
    }

    /** Opens the app that plays it. */
    android.content.Intent appIntent() {
        if (song == null) return null;
        android.content.Intent i = ctx.getPackageManager().getLeanbackLaunchIntentForPackage(song.pkg);
        if (i == null) i = ctx.getPackageManager().getLaunchIntentForPackage(song.pkg);
        return i;
    }

    /** "3:07" for ms. */
    static String time(long ms) {
        long s = Math.max(0, ms / 1000);
        return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
    }
}
