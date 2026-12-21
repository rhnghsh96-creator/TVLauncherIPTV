package com.gathin.tvhome;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.text.Cue;
import androidx.media3.common.text.CueGroup;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The IPTV player. The picture is always full screen; everything else is glass that floats over it and fades
 * away: a transport bar along the bottom, an options sheet from the right (audio, subtitles, picture, speed,
 * timer), a channel list for live TV, and a "next episode" capsule.
 *
 * Remote: OK plays and pauses. Left and Right scrub (hold to go faster; the picture jumps when you let go).
 * Down or Menu opens the options. On live TV, Up and Down change channel, OK shows the channel list and Left
 * returns to the previous channel. Where a film or episode was left is remembered.
 */
public class IptvPlayer extends Activity implements Player.Listener, Reminders.Busy {

    /** One thing to play, with what is needed to show it, remember it, and fall back if it will not start. */
    static final class Entry {
        String url = "", alt = "", title = "", sub = "", key = "", itemKey = "", icon = "", year = "";
        boolean live, fromStart;
        /** A channel's programme from its start (the Guide's catch-up): a recording, so it ends, and Left / Right move in it. */
        boolean catchup;
        int num, season, episode;                 // an episode's season and number, for finding its subtitles
        /** The channel, film or series this is (a series for an episode): its schedule, versions and Encore entry. */
        Xtream.Item item;

        static Entry live(Context c, Xtream.Item x) {
            Entry e = new Entry();
            e.url = Xtream.url(c, x, false);
            e.alt = Xtream.url(c, x, true);
            // The form this provider's channels last started in goes first: its other form failed after about four
            // seconds on every tune before the one that works was tried.
            if (c.getSharedPreferences("iptv_net", Context.MODE_PRIVATE).getBoolean("live_alt_first", false)) {
                String t = e.url;
                e.url = e.alt;
                e.alt = t;
            }
            e.title = x.name;
            e.sub = "Channel " + x.num;
            e.num = x.num;
            e.key = e.itemKey = x.key();
            e.icon = x.icon;
            e.live = true;
            e.item = x;
            return e;
        }

        static Entry film(Context c, Xtream.Item x) {
            Entry e = new Entry();
            e.url = Xtream.url(c, x, false);
            e.title = x.clean;
            e.sub = x.year;
            e.year = x.year;
            e.key = e.itemKey = x.key();
            e.icon = x.icon;
            e.item = x;
            return e;
        }

        static Entry episode(Context c, Xtream.Item series, Xtream.Episode ep) {
            Entry e = new Entry();
            e.url = Xtream.url(c, ep);
            e.title = series.clean;
            e.sub = "S" + ep.season + " E" + ep.num + (ep.title.isEmpty() ? "" : "   ·   " + ep.title);
            e.key = "e:" + ep.id;
            e.itemKey = series.key();
            e.season = ep.season;
            e.episode = ep.num;
            e.icon = series.icon;
            e.item = series;
            return e;
        }
    }

    private static final String TAG = "IptvPlayer";
    private static List<Entry> queue = new ArrayList<>();
    private static int index;

    /** A line said once over the first channel, for a moment ("12 copies of ESPN: Up and Down to switch"). */
    private static String intro;

    static void start(Context c, List<Entry> entries, int at, String hint) {
        start(c, entries, at);
        intro = hint;
        alternates = true;
    }

    private static long startedAt = -10_000;

    /** The queue is one thing's sources (a game's channels), not a category: its others are that thing's backups. */
    private static boolean alternates;

    /**
     * Set when a tracked game started the player by itself: after 20 minutes with no key pressed it asks "Still
     * watching?", and a minute later stops (nobody may be there; the provider's stream stays free).
     */
    static long autoTunedAt = -1;
    private boolean askedStill;
    private long lastKeyAt = android.os.SystemClock.uptimeMillis();
    static final long STILL_AFTER = 20 * 60_000L, STILL_GRACE = 60_000L;
    /** A child's profile past bedtime: the player stops (checked every half minute). */
    private final Runnable bedtime = new Runnable() {
        @Override
        public void run() {
            if (isFinishing()) return;
            if (Bedtime.now(IptvPlayer.this)) {
                flash("It's bedtime");
                getWindow().getDecorView().postDelayed(IptvPlayer.this::finish, 3000);
                return;
            }
            getWindow().getDecorView().postDelayed(this, 30_000);
        }
    };
    private final Runnable stillWatching = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || !mineAuto) return;
            long idle = android.os.SystemClock.uptimeMillis() - lastKeyAt;
            if (!askedStill && idle >= STILL_AFTER) {
                askedStill = true;
                flash("Still watching? Press any button to keep watching");
            } else if (askedStill && idle >= STILL_AFTER + STILL_GRACE) {
                finish();
                return;
            }
            getWindow().getDecorView().postDelayed(this, 10_000);
        }
    };
    /** This player is the one a tracked game started by itself. */
    private boolean mineAuto;

    /**
     * Settings "Score notes while watching" (off unless chosen): every minute, the tracked games' scores; a change
     * shows as the player's own short flash at the top ("Score · Kings 21 – 14 Heat"). Not for the game on screen.
     */
    private final java.util.Map<String, String> notesSeen = new java.util.HashMap<>();
    private final Runnable scoreNotes = new Runnable() {
        @Override
        public void run() {
            if (isFinishing()) return;
            final android.content.SharedPreferences p = Profiles.prefs(IptvPlayer.this);
            View d = getWindow().getDecorView();
            if (!Extras.on(p, "x_playeralerts") || Profiles.kid(IptvPlayer.this)) {
                d.postDelayed(this, 60_000);
                return;
            }
            final android.content.Context app = getApplicationContext();
            final Runnable again = this;
            Ui.work(() -> {
                List<Sports.Game> got;
                try {
                    got = Sports.load(app);
                } catch (Exception e) {
                    got = null;
                }
                final List<Sports.Game> gs = got;
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    if (gs != null) {
                        java.util.Set<String> tracked = Sports.trackedIds(p, gs);
                        String onScreen = games != null ? games.get(gameAt).id : "";
                        for (Sports.Game g : gs) {
                            if (!tracked.contains(g.id)) continue;
                            String key = Sports.alertKey(g), was = notesSeen.put(g.id, key);
                            if (was == null || was.equals(key) || g.id.equals(onScreen)) continue;
                            String a = g.away.nick.isEmpty() ? g.away.name : g.away.nick, h = g.home.nick.isEmpty() ? g.home.name : g.home.nick;
                            flash(Sports.alertHead(was, key) + " \u00B7 " + a + " " + g.away.score + " \u2013 " + g.home.score + " " + h);
                        }
                    }
                    getWindow().getDecorView().postDelayed(again, 60_000);
                });
            });
        }
    };

    /** The live games Up/Down moves between, when the player was started from one (else null). */
    private static List<Sports.Game> games;
    private static int gameAt;
    private long flippedAt;

    static void games(List<Sports.Game> ring, String currentId) {
        games = null;
        if (ring == null || ring.size() < 2) return;
        for (int i = 0; i < ring.size(); i++) if (ring.get(i).id.equals(currentId)) {
            games = ring;
            gameAt = i;
        }
    }

    /**
     * Up/Down with a game on: the next or previous live game, on its matched channel; that game's other channels
     * become the OK list once found. At most one move per 0.4 s, so a held key doesn't open a stream per game.
     */
    private void flipGame(int dir) {
        long t = android.os.SystemClock.uptimeMillis();
        if (t - flippedAt < 400) return;
        flippedAt = t;
        final List<Sports.Game> ring = games;
        gameAt = (gameAt + dir + ring.size()) % ring.size();
        final Sports.Game g = ring.get(gameAt);
        final int was = gameAt;
        List<Entry> one = new ArrayList<>();
        one.add(Entry.live(this, g.channel));
        queue = one;
        alternates = true;
        play(0);
        flash(Sports.gameName(g) + " \u00B7 " + g.channel.name);
        final android.content.Context app = getApplicationContext();
        Ui.quick(() -> {
            final List<Xtream.Item> copies;
            try {
                copies = Sports.copies(app, g.channel);
            } catch (Throwable e) {
                return;
            }
            runOnUiThread(() -> {
                if (games != ring || gameAt != was || isFinishing() || queue.size() != 1) return;
                List<Entry> more = new ArrayList<>(queue);
                for (Xtream.Item x : copies) if (!x.id.equals(g.channel.id)) more.add(Entry.live(this, x));
                queue = more;
            });
        });
    }

    static void start(Context c, List<Entry> entries, int at) {
        // A second OK while the first is opening the player would stack two players (two streams on a one-stream
        // account, and Back twice to leave): one start a second is all a remote can mean.
        long now = android.os.SystemClock.uptimeMillis();
        if (now - startedAt < 1000) return;
        startedAt = now;
        intro = null;                 // a hint whose player never opened must not greet the next thing played
        alternates = false;
        games = null;                 // set again by Sports.watch when this start is a live game
        queue = entries;
        index = at;
        c.startActivity(new Intent(c, IptvPlayer.class));
        if (c instanceof Activity) ((Activity) c).overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private float d;
    private FrameLayout root;
    private SurfaceView surface;
    private ExoPlayer player;
    private Entry now;
    private TextView subtitles, title, sub, timeNow, timeAll, hint, bubble, status, nextCard;
    private Bar bar;
    private View top, bottom;
    private LinearLayout sheet, channels;
    private boolean controlsShown, scrubbing, stopAfter, triedAlt;
    private long scrubTo;
    private int retries, aspect, subSize = 1;
    // Subtitle timing in milliseconds (+ later, − earlier), read by the subtitle renderer; each title starts at 0.
    private final java.util.concurrent.atomic.AtomicInteger subDelay = new java.util.concurrent.atomic.AtomicInteger();
    private float speed = 1f;
    private VideoSize size = VideoSize.UNKNOWN;
    /** The small picture of where a scrub will land, and what fetches it. */
    private android.widget.ImageView preview;
    private final java.util.concurrent.ExecutorService thumbs = java.util.concurrent.Executors.newSingleThreadExecutor();
    private android.media.MediaMetadataRetriever frames;
    private String framesFor = "";
    private volatile long wantFrame = -1;
    private boolean noPreviews;
    /** The picture type chosen (PictureMode), and the GPU view that draws it while one other than Normal is on. */
    private int picture;
    private PictureView look;
    /** The playing picture's size and colour transfer, for PictureMode.allowed; a GPU failure turns types off here. */
    private int videoW, videoH, videoTransfer = -1, videoDepth = -1;
    private String videoMime;
    private boolean pictureBroken;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        UiAudit.attach(this);
        d = getResources().getDisplayMetrics().density;
        keepAwake(true);                         // while the first picture loads; `tick` decides from then on
        // Opened by a tracked game's start (within the last half minute), not by a press: watch for nobody there.
        mineAuto = autoTunedAt > 0 && android.os.SystemClock.uptimeMillis() - autoTunedAt < 30_000L;
        autoTunedAt = -1;
        if (mineAuto) getWindow().getDecorView().postDelayed(stillWatching, 10_000);
        getWindow().getDecorView().postDelayed(scoreNotes, 20_000);
        getWindow().getDecorView().post(bedtime);
        Ui.FOCUS = Extras.themeColor(Profiles.prefs(this));
        if (queue.isEmpty()) {
            finish();
            return;
        }
        // The screensaver starting and stopping: onStop keeps a paused player through it (see leaveIfGone).
        android.content.IntentFilter dreams = new android.content.IntentFilter(Intent.ACTION_DREAMING_STARTED);
        dreams.addAction(Intent.ACTION_DREAMING_STOPPED);
        dreams.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(screenWatch, dreams);
        listening = true;
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);
        setContentView(root);
        surface = new SurfaceView(this);
        root.addView(surface, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));

        subtitles = text("", 22, 0xFFFFFFFF);
        subtitles.setGravity(Gravity.CENTER);
        subtitles.setShadowLayer(8f, 0f, 2f, 0xFF000000);
        subtitles.setPadding(px(120), 0, px(120), 0);
        FrameLayout.LayoutParams sl = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        sl.bottomMargin = px(52);
        root.addView(subtitles, sl);

        buildControls();
        bottom.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> placeSubtitles());
        // The prompt line: "OK: skip recap", "OK: skip intro" or "OK: next episode", only on an episode of a series
        // whose recap, intro or credits the viewer skipped once before. One line, one place, kept current by `tick`.
        // Drawn as a selected button (white, dark words), so it's plain that OK presses it; Play/Pause still pauses.
        skipLine = new TextView(this);
        skipLine.setTextColor(0xFF101216);
        skipLine.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        skipLine.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        skipLine.setPadding(px(20), px(9), px(20), px(9));
        GradientDrawable sk = new GradientDrawable();
        sk.setCornerRadius(px(20));
        sk.setColor(0xF2FFFFFF);
        skipLine.setBackground(sk);
        skipLine.setVisibility(View.GONE);
        FrameLayout.LayoutParams skl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        skl.setMargins(0, 0, px(48), px(110));
        root.addView(skipLine, skl);
        // "Did you like it?": one quiet line over the next-episode card, or alone once a title has stopped.
        askLine = new LinearLayout(this);
        askLine.setOrientation(LinearLayout.VERTICAL);
        askLine.setPadding(px(20), px(14), px(20), px(14));
        askLine.setBackground(glass(22, 0xD0101016));
        askLine.setVisibility(View.GONE);
        FrameLayout.LayoutParams al = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        al.setMargins(0, 0, px(60), px(212));
        root.addView(askLine, al);
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
                .setUserAgent("Mozilla/5.0 (Linux; Android 7.1) tvhome-iptv").setConnectTimeoutMs(15000).setReadTimeoutMs(20000);
        // The stick has 1.5 GB and the app one heap of 192 MB shared with IPTV's posters: left to itself the player
        // buffers up to about 144 MB of a 4K or high-bitrate film and runs out of memory. 40 MB is still over ten
        // seconds of a 25 Mbps stream; ordinary streams keep their full 50 seconds.
        player = new ExoPlayer.Builder(this, SubDelay.renderers(this, subDelay))
                .setTrackSelector(pictureSelector())
                .setMediaSourceFactory(new DefaultMediaSourceFactory(this).setDataSourceFactory(new DefaultDataSource.Factory(this, http)))
                .setLoadControl(new DefaultLoadControl.Builder().setTargetBufferBytes(IptvStore.BUFFER_BYTES).build())
                // A stream offered in several qualities starts at a sharp one on home Wi-Fi rather than climbing up
                // from the softest (Media3 guesses low for a network it has not measured yet).
                .setBandwidthMeter(new androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.Builder(this)
                        .setInitialBitrateEstimate(android.os.Build.VERSION.SDK_INT >= 30 ? 25_000_000L : 12_000_000L).build())
                // The player asks for the sound: music from another app (Spotify) stops instead of playing under it.
                .setAudioAttributes(new androidx.media3.common.AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
                .build();
        player.setVideoSurfaceView(surface);
        player.addListener(this);
        // A new audio output (after a pause, a seek, a new stream): the chosen sound is put on it again.
        player.addAnalyticsListener(new androidx.media3.exoplayer.analytics.AnalyticsListener() {
            @Override
            public void onAudioInputFormatChanged(EventTime t, Format f, androidx.media3.exoplayer.DecoderReuseEvaluation e) {
                soundIn = f.sampleMimeType;
            }

            @Override
            public void onAudioTrackInitialized(EventTime t, androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig config) {
                if (sound != 0) main.post(() -> applySound(false));
                // Once a title: what went out to the TV (the kind of sound only), passed through or decoded here.
                if (!soundLogged) {
                    soundLogged = true;
                    Log.i(TAG, "sound out: " + soundIn + (androidx.media3.common.util.Util.isEncodingLinearPcm(config.encoding)
                            ? " decoded to PCM" : " passthrough") + ", " + config.sampleRate + " Hz");
                }
            }

            @Override
            public void onVideoInputFormatChanged(EventTime t, Format f, androidx.media3.exoplayer.DecoderReuseEvaluation e) {
                rateFromStream(f);              // the decoder has the picture's format: before its first frame
            }

            @Override
            public void onAudioSessionIdChanged(EventTime t, int id) {
                if (sound != 0) main.post(() -> applySound(false));
            }
        });
        // Frame-rate matching: the picture's own rate is measured from the frames as they are shown (IPTV
        // streams rarely state it), then the TV is switched to the refresh rate that fits it (50 Hz for European
        // channels, 23.976 for films), so motion does not judder. Leaving the player gives the TV its usual rate back.
        player.setVideoFrameMetadataListener((presentationTimeUs, releaseTimeNs, format, mediaFormat) -> {
            if (rateDone) return;
            if (lastFrameUs >= 0 && presentationTimeUs > lastFrameUs) {
                long d = presentationTimeUs - lastFrameUs;
                if (d > 5_000 && d < 100_000 && gaps < frameGaps.length) frameGaps[gaps++] = d;
            }
            lastFrameUs = presentationTimeUs;
            if (gaps == frameGaps.length) {
                rateDone = true;
                long[] g = frameGaps.clone();
                java.util.Arrays.sort(g);
                final float fps = 1_000_000f / g[g.length / 2];
                main.post(() -> matchRate(fps));
            }
        });
        root.getViewTreeObserver().addOnPreDrawListener(() -> {
            Ui.keepInk();                  // the selected row: white with dark words, as everywhere else
            return true;
        });
        // The audio and subtitles every title starts with (IPTV Settings); a title's own remembered choice still wins.
        android.content.SharedPreferences langs = Profiles.prefs(this);
        String audio = langs.getString("iptv_audio_lang", ""), subs = langs.getString("iptv_sub_lang", "");
        if (!audio.isEmpty() || !subs.isEmpty()) {
            androidx.media3.common.TrackSelectionParameters.Builder tb = player.getTrackSelectionParameters().buildUpon();
            if (!audio.isEmpty()) tb.setPreferredAudioLanguage(audio);
            if (!subs.isEmpty()) tb.setPreferredTextLanguage(subs).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false);
            player.setTrackSelectionParameters(tb.build());
        }
        play(index);
        main.post(tick);
        if (intro != null) {
            final String hint = intro;
            intro = null;
            main.postDelayed(() -> {
                if (!isFinishing() && !status.getText().toString().contains("try again")) flash(hint);
            }, 1500);
        }
    }

    // ---- building blocks -------------------------------------------------------------------------------

    private int px(float dp) {
        return (int) (dp * d);
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return t;
    }

    /** Glass that floats over moving video: a dark, slightly clear surface with a hairline of light at its rim. */
    private GradientDrawable glass(float radiusDp, int fill) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(px(radiusDp));
        g.setColor(fill);
        g.setStroke(Math.max(1, px(0.75f)), 0x40FFFFFF);
        return g;
    }

    private void buildControls() {
        // Top: what is playing, on a soft shade so it reads over a bright picture.
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(px(60), px(34), px(60), px(46));
        GradientDrawable shade = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xB3000000, 0x00000000});
        t.setBackground(shade);
        title = text("", 26, 0xFFFFFFFF);
        title.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);      // a long name ends in "…", not mid-letter
        t.addView(title);
        sub = text("", 14, 0xD9FFFFFF);
        sub.setPadding(0, px(4), 0, 0);
        t.addView(sub);
        top = t;
        root.addView(t, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        // Bottom: the transport bar, a capsule of glass.
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setPadding(px(26), px(14), px(26), px(12));
        b.setBackground(glass(26, 0xCC101016));          // a little more solid than before: a channel's own captions stay behind the words
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        timeNow = text("0:00", 14, 0xFFFFFFFF);
        line.addView(timeNow, new LinearLayout.LayoutParams(px(74), -2));
        bar = new Bar(this);
        line.addView(bar, new LinearLayout.LayoutParams(0, px(22), 1f));
        timeAll = text("", 14, 0xD9FFFFFF);
        timeAll.setGravity(Gravity.END);
        line.addView(timeAll, new LinearLayout.LayoutParams(px(74), -2));
        b.addView(line);
        hint = text("", 11, 0xB3FFFFFF);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, px(6), 0, 0);
        b.addView(hint);
        bottom = b;
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        bl.setMargins(px(60), 0, px(60), px(34));
        root.addView(b, bl);

        // The time the picture will jump to, shown above the bar while scrubbing.
        bubble = text("", 30, 0xFFFFFFFF);
        bubble.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        bubble.setPadding(px(24), px(10), px(24), px(12));
        bubble.setBackground(glass(24, 0xC0101016));
        bubble.setVisibility(View.GONE);
        FrameLayout.LayoutParams ul = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        ul.bottomMargin = px(128);
        root.addView(bubble, ul);

        // A small picture of the moment the scrub will land on, above the time.
        preview = new android.widget.ImageView(this);
        preview.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        preview.setBackground(glass(14, 0xFF101016));
        preview.setPadding(px(2), px(2), px(2), px(2));
        Kit.clip(preview, px(14));
        preview.setVisibility(View.GONE);
        FrameLayout.LayoutParams vl = new FrameLayout.LayoutParams(px(256), px(144), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        vl.bottomMargin = px(196);
        root.addView(preview, vl);

        // Loading, and anything that went wrong.
        status = text("", 15, 0xFFFFFFFF);
        status.setPadding(px(22), px(11), px(22), px(12));
        status.setBackground(glass(22, 0xC0101016));
        status.setVisibility(View.GONE);
        root.addView(status, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        nextCard = text("", 15, 0xFFFFFFFF);
        nextCard.setPadding(px(22), px(12), px(22), px(13));
        nextCard.setMaxWidth(px(420));
        nextCard.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nextCard.setBackground(glass(22, 0xD0101016));
        nextCard.setVisibility(View.GONE);
        FrameLayout.LayoutParams nl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        nl.setMargins(0, 0, px(60), px(128));
        root.addView(nextCard, nl);
        top.setAlpha(0f);
        bottom.setAlpha(0f);
    }

    /** The line of the film: what has loaded, what has played, and (while scrubbing) where it will jump to. */
    private static final class Bar extends View {
        float played, loaded, target = -1f;
        float mark = -1f;                          // where this viewing started (a resumed film), or -1
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Bar(Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), mid = h / 2f, thick = h * 0.22f, r = thick / 2f;
            p.setColor(0x40FFFFFF);
            c.drawRoundRect(new RectF(0, mid - r, w, mid + r), r, r, p);
            p.setColor(0x73FFFFFF);
            c.drawRoundRect(new RectF(0, mid - r, w * Math.min(1f, loaded), mid + r), r, r, p);
            float at = target >= 0 ? target : played;
            p.setColor(Ui.FOCUS | 0xFF000000);
            c.drawRoundRect(new RectF(0, mid - r, w * Math.min(1f, at), mid + r), r, r, p);
            if (mark > 0.01f && mark < 0.99f) {            // a thin upright tick: where you left off last time
                p.setColor(0xE6FFFFFF);
                float x = w * mark, half = Math.max(1f, h * 0.05f);
                c.drawRect(x - half, mid - h * 0.4f, x + half, mid + h * 0.4f, p);
            }
            p.setColor(0xFFFFFFFF);
            c.drawCircle(Math.max(h * 0.35f, Math.min(w - h * 0.35f, w * at)), mid, target >= 0 ? h * 0.42f : h * 0.3f, p);
        }
    }

    // ---- playing ---------------------------------------------------------------------------------------

    private void play(int at) {
        index = Math.max(0, Math.min(queue.size() - 1, at));
        // The channel being left is "the previous channel" for Left, if it was actually watched (it played). One
        // only flicked past is not, nor a programme from the start.
        Entry was = now;
        if (was != null && was.live && !was.catchup && playedAny && !was.key.equals(queue.get(index).key)) prevLive = was.key;
        playedAny = false;
        now = queue.get(index);
        // The same channel under another name is tried when this one fails: which ones were tried, per channel.
        String group = now.live && now.item != null ? Sports.bare(now.item.name) : "";
        if (!group.equals(backupGroup)) {
            backupGroup = group;
            backupTried.clear();
        }
        if (now.item != null) backupTried.add(now.item.id);
        backups = null;                    // an offer of backups was for the channel before this one
        skipFrom = -1;
        retries = 0;
        triedAlt = false;
        noPreviews = false;
        cancelNext();
        // A sheet still open shows the last title's audio and subtitles: it closes with it.
        if (sheet != null || channels != null) closePanels();
        title.setText(now.title);
        sub.setText(now.sub);
        subtitles.setText("");
        hideAsk();
        endScreen = false;
        videoW = videoH = 0;
        videoTransfer = -1;
        videoDepth = -1;
        videoMime = null;
        likeEntry = null;
        likeInfo = null;
        canAsk = looking = mayAsk = false;
        versions = null;
        nowNext = null;
        // What this series (or film) kept: subtitle size and timing, picture type. The timing fixed for one
        // episode holds for the next; a film keeps its own for when it is started again. Live TV keeps nothing.
        android.content.SharedPreferences kp = Profiles.prefs(this);
        int[] kept = IptvStore.readLook(now.live ? "" : kp.getString("iptv_look_" + now.itemKey, ""));
        if (!now.live) {
            subSize = kept[0];
            subtitles.setTextSize(TypedValue.COMPLEX_UNIT_SP, SUB_SP[subSize]);
        }
        subDelay.set(now.live ? 0 : kept[1]);
        setPicture(IptvStore.pictureFor(now.live ? -1 : kept[2], kp.getInt("iptv_picture", PictureMode.NORMAL)));
        // A programme from the start keeps its own words ("From the start · ..."), not the channel's now and next.
        if (now.live && !now.catchup) loadNowNext(now);
        else if (!now.live && !episode()) loadVersions(now);
        // A programme from the start plays like a recording: a clock and a bar, Left / Right move in it.
        boolean timed = !now.live || now.catchup;
        hint.setText(now.catchup ? "OK: play / pause      Left / Right: 5 seconds (hold to go faster)      Menu: options"
                : now.live ? "Up / Down: channel      OK: channel list      Left: previous channel      Menu: options, favourite, home screen"
                : "OK: play / pause      Left / Right: 5 seconds (hold to go faster)      Down: audio, subtitles, more");
        timeAll.setVisibility(timed ? View.VISIBLE : View.INVISIBLE);
        bar.setVisibility(timed ? View.VISIBLE : View.INVISIBLE);
        timeNow.setText(timed ? "0:00" : "LIVE");
        bar.played = bar.loaded = 0f;            // a new title starts with an empty line
        bar.target = -1f;
        bar.mark = -1f;
        resumedAt = 0;
        skips = episode() ? Skips.read(Profiles.prefs(this).getString("iptv_skips_" + now.itemKey, ""),
                Profiles.prefs(this).getLong("iptv_intro_" + now.itemKey, 0)) : null;
        bar.invalidate();
        open(now.url);
        showControls(true);
    }

    // Frame-rate matching (see where the player is built).
    private final long[] frameGaps = new long[48];
    private volatile int gaps;
    private volatile long lastFrameUs = -1;
    private volatile boolean rateDone;
    private String counted;

    /** What the sound of this title arrived as, and whether what went out has been logged yet. */
    private String soundIn;
    private boolean soundLogged;

    /**
     * Films and episodes whose stream states its frame rate: the TV is switched to it before the first frame (from
     * the chosen track, then again from the decoder's format), so it does not go blank once the film is playing.
     * Measuring the frames stays for streams that do not say. Live channels never switch (see matchRate).
     */
    private void rateFromStream(Format f) {
        if (f == null || rateDone || now == null || now.live || !PictureMode.statedRate(f.frameRate)) return;
        rateDone = true;
        Log.i(TAG, "frame rate stated by the stream");
        matchRate(f.frameRate);
    }

    /**
     * The track chooser. The TV's own size counts, not the 1080p the screen is drawn at, so a 4K panel gets the 4K
     * version of a stream. Among versions the hardware decodes, Media3 1.4.1 already ranks Dolby Vision, AV1, HEVC,
     * VP9, then H.264. A Dolby Vision or HDR version the TV does not report it can show is put behind the others
     * (still played if it is the only one), so a TV without HDR gets the SDR version when there is one.
     */
    private androidx.media3.exoplayer.trackselection.DefaultTrackSelector pictureSelector() {
        int[] hdr = null;
        try {
            android.view.Display.HdrCapabilities caps = getWindowManager().getDefaultDisplay().getHdrCapabilities();
            if (caps != null) hdr = caps.getSupportedHdrTypes();
            Log.i(TAG, "TV HDR types " + java.util.Arrays.toString(hdr));
        } catch (Throwable t) {
            hdr = null;
        }
        final int[] tv = hdr;
        androidx.media3.exoplayer.trackselection.DefaultTrackSelector sel = new androidx.media3.exoplayer.trackselection.DefaultTrackSelector(this) {
            @Override
            protected android.util.Pair<androidx.media3.exoplayer.trackselection.ExoTrackSelection.Definition, Integer> selectVideoTrack(
                    MappedTrackInfo info, int[][][] supports, int[] mixed, Parameters p) throws androidx.media3.exoplayer.ExoPlaybackException {
                return super.selectVideoTrack(info, behindUnshown(info, supports, tv), mixed, p);
            }
        };
        sel.setParameters(sel.buildUponParameters()
                .setViewportSizeToPhysicalDisplaySize(this, true)
                .setExceedRendererCapabilitiesIfNecessary(true));
        return sel;
    }

    /** A copy of the format support with each video format the TV cannot show marked as beyond it. */
    private static int[][][] behindUnshown(androidx.media3.exoplayer.trackselection.MappingTrackSelector.MappedTrackInfo info,
                                           int[][][] supports, int[] tv) {
        if (tv == null) return supports;
        int[][][] out = supports.clone();
        for (int r = 0; r < info.getRendererCount(); r++) {
            if (info.getRendererType(r) != C.TRACK_TYPE_VIDEO) continue;
            androidx.media3.exoplayer.source.TrackGroupArray groups = info.getTrackGroups(r);
            int[][] mine = new int[supports[r].length][];
            for (int g = 0; g < mine.length; g++) {
                mine[g] = supports[r][g].clone();
                for (int i = 0; i < mine[g].length && i < groups.get(g).length; i++) {
                    Format f = groups.get(g).getFormat(i);
                    int transfer = f.colorInfo == null ? -1 : f.colorInfo.colorTransfer;
                    if (PictureMode.tvShows(f.sampleMimeType, transfer, tv)) continue;
                    if (androidx.media3.exoplayer.RendererCapabilities.getFormatSupport(mine[g][i]) != C.FORMAT_HANDLED) continue;
                    mine[g][i] = (mine[g][i] & ~androidx.media3.exoplayer.RendererCapabilities.FORMAT_SUPPORT_MASK) | C.FORMAT_EXCEEDS_CAPABILITIES;
                }
            }
            out[r] = mine;
        }
        return out;
    }

    /** Asks for the TV mode, at the present size, whose refresh rate fits `fps`; nothing if it already fits. */
    private void matchRate(float fps) {
        // Films and episodes only. On a live channel the TV going blank for a second or two while it changes mode
        // came on every channel change (25 fps news at 59.94 Hz asked for 50 Hz each time): zapping should be quick.
        if (now != null && now.live) return;
        try {
            android.view.Display d = getWindowManager().getDefaultDisplay();
            android.view.Display.Mode cur = d.getMode();
            android.view.Display.Mode[] modes = d.getSupportedModes();
            float[] rates = new float[modes.length];
            int[] w = new int[modes.length], h = new int[modes.length];
            for (int i = 0; i < modes.length; i++) {
                rates[i] = modes[i].getRefreshRate();
                w[i] = modes[i].getPhysicalWidth();
                h[i] = modes[i].getPhysicalHeight();
            }
            int at = IptvStore.modeFor(fps, rates, w, h, cur.getPhysicalWidth(), cur.getPhysicalHeight());
            StringBuilder all = new StringBuilder();
            for (int i = 0; i < modes.length; i++) all.append(' ').append(w[i]).append('x').append(h[i]).append('@').append(rates[i]);
            Log.i(TAG, "frame rate " + fps + " fps, TV at " + cur.getPhysicalWidth() + "x" + cur.getPhysicalHeight() + "@" + cur.getRefreshRate()
                    + (at < 0 ? ", no better mode" : ", wants " + rates[at]) + "; modes:" + all);
            if (at < 0 || modes[at].getModeId() == cur.getModeId()) return;
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            if (lp.preferredDisplayModeId == modes[at].getModeId()) return;
            lp.preferredDisplayModeId = modes[at].getModeId();
            getWindow().setAttributes(lp);
        } catch (Throwable t) {
            Log.w(TAG, "frame rate not matched: " + t.getClass().getSimpleName());
        }
    }

    /** The stream, with the subtitle found for it on OpenSubtitles earlier (kept on the stick), if there is one. */
    private MediaItem mediaFor(String address) {
        java.io.File srt = now.live ? null : OpenSubs.saved(this, now.key);
        if (srt == null) return MediaItem.fromUri(address);
        String lang = OpenSubs.code(Profiles.prefs(this).getString("iptv_sub_lang", ""));
        return new MediaItem.Builder().setUri(address).setSubtitleConfigurations(java.util.Collections.singletonList(
                new MediaItem.SubtitleConfiguration.Builder(android.net.Uri.fromFile(srt))
                        .setMimeType(androidx.media3.common.MimeTypes.APPLICATION_SUBRIP).setLanguage(lang)
                        .setLabel("OpenSubtitles").setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build())).build();
    }

    /** A subtitle just downloaded: the stream opened again with it, at the same place, its subtitles on. */
    private void attachSubtitle() {
        long at = player.getCurrentPosition();
        // The stream opened again has its tracks renamed, so the kept audio is picked again for it (choiceFor), and a
        // kept "subtitles off" goes: the viewer has just asked for subtitles, and it would hide this one next time.
        choiceFor = "";
        started = false;                         // the reopened stream gets the start-up allowance, not a false freeze
        stuckFor = steadyFor = 0;
        Profiles.prefs(this).edit().remove("iptv_track_s_" + now.itemKey).apply();
        player.setMediaItem(mediaFor(now.url), at);
        player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build());
        player.prepare();
        player.play();
    }

    /**
     * "Find subtitles": what OpenSubtitles has for this film or episode in the subtitle language set in IPTV
     * Settings (English if none). OK on one downloads it, keeps it, and turns it on.
     */
    private void findSubtitles() {
        if (!OpenSubs.ready(this)) {
            closePanels();
            flash("Add your OpenSubtitles key in Stage Settings, under Subtitles from OpenSubtitles");
            return;
        }
        if (sheet != null) root.removeView(sheet);
        channels = null;
        sheet = panel(true, "Find subtitles");
        final LinearLayout body = listIn(sheet);
        final TextView wait = text("Looking on OpenSubtitles\u2026", 13, 0xB3FFFFFF);
        wait.setPadding(px(14), px(8), 0, 0);
        body.addView(wait);
        final Entry asked = now;
        final String lang = OpenSubs.code(Profiles.prefs(this).getString("iptv_sub_lang", ""));
        Ui.work(() -> {
            List<String[]> got = null;
            String problem = null;
            try {
                got = OpenSubs.search(this, asked.title, asked.year, asked.season, asked.episode, lang);
            } catch (Exception e) {
                problem = e.getMessage() == null ? "Could not reach OpenSubtitles (" + e.getClass().getSimpleName() + ")" : e.getMessage();
            }
            final List<String[]> found = got;
            final String why = problem;
            main.post(() -> {
                if (sheet == null || now != asked || !sheet.isAttachedToWindow()) return;
                body.removeAllViews();
                if (found == null || found.isEmpty()) {
                    TextView t = text(why != null ? why : "OpenSubtitles has nothing for this one in " + new Locale(lang).getDisplayLanguage(Locale.US) + ".",
                            13, 0xB3FFFFFF);
                    t.setPadding(px(14), px(8), px(14), 0);
                    body.addView(t);
                    return;
                }
                label(body, new Locale(lang).getDisplayLanguage(Locale.US).toUpperCase(Locale.US) + "   \u00B7   MOST DOWNLOADED FIRST");
                View first = null;
                for (final String[] f : found) {
                    View v = row(body, f[1] + (f[3].isEmpty() ? "" : "   \u00B7   for the hard of hearing"), false, () -> confirmDownload(f, asked));
                    if (first == null) first = v;
                }
                if (first != null) first.requestFocus();
            });
        });
    }

    /** Before a download: are you sure, with how many are left today (a free key has only five). */
    private void confirmDownload(final String[] f, final Entry asked) {
        if (sheet != null) root.removeView(sheet);
        sheet = panel(true, "Download this subtitle?");
        LinearLayout body = listIn(sheet);
        TextView what = text(f[1], 13, 0xE6FFFFFF);
        what.setPadding(px(14), px(4), px(14), px(6));
        body.addView(what);
        TextView left = text(OpenSubs.leftWords(this) + ". It is kept on this TV for this " + (asked.season > 0 ? "episode." : "film."), 12, 0xB3FFFFFF);
        left.setPadding(px(14), 0, px(14), px(10));
        body.addView(left);
        View yes = row(body, "Yes, download it", false, () -> {
                        closePanels();
                        flash("Downloading the subtitle\u2026");
                        Ui.work(() -> {
                            String err = null;
                            try {
                                OpenSubs.download(this, f[0], asked.key);
                            } catch (Exception e) {
                                err = e.getMessage() == null ? "The subtitle could not be downloaded (" + e.getClass().getSimpleName() + ")" : e.getMessage();
                            }
                            final String e2 = err;
                            main.post(() -> {
                                if (now != asked || player == null) return;
                                if (e2 != null) {
                                    flash(e2);
                                    return;
                                }
                                attachSubtitle();
                                flash("Subtitles on   \u00B7   kept for next time   \u00B7   " + OpenSubs.leftWords(this));
                            });
                        });
        });
        row(body, "Not now", false, this::closePanels);
        yes.requestFocus();
    }

    /** The address the player was last asked to open, to know which form of a live channel played. */
    private String opened = "";

    private void open(String address) {
        opened = address == null ? "" : address;
        main.removeCallbacks(reopen);
        reopening = false;
        say("Loading…");
        lastFrameUs = -1;
        gaps = 0;
        rateDone = false;
        soundLogged = false;
        soundIn = null;
        if (now.live && !now.key.equals(counted)) {       // a home screen channel watched once more
            counted = now.key;
        }
        player.setMediaItem(mediaFor(address));
        player.setPlaybackSpeed(now.live ? 1f : speed);
        player.prepare();
        if (!now.live && !now.fromStart) {
            IptvStore.Seen left = IptvStore.seen(this, now.key);
            if (left != null && !left.finished() && left.pos > 30_000) {
                player.seekTo(left.pos);
                resumedAt = left.pos;
                flash("Resumed at " + IptvActivity.clock(left.pos));
            }
        }
        started = false;
        stuckFor = steadyFor = 0;
        lastPos = -1;
        now.fromStart = false;
        player.play();
    }

    private void say(String s) {
        status.setText(s);
        status.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** A message that goes away by itself. */
    private void flash(final String s) {
        say(s);
        main.postDelayed(() -> {
            if (s.contentEquals(status.getText())) say("");
        }, 2600);
    }

    @Override
    public void onPlaybackStateChanged(int state) {
        if (state == Player.STATE_BUFFERING) {
            if (status.getVisibility() != View.VISIBLE) say("Loading…");
        } else if (state == Player.STATE_READY) {
            // Playing again: "Loading…", "Reconnecting…" and a failure that has put itself right all go.
            String was = status.getText().toString();
            if (was.equals("Loading…") || was.equals("Reconnecting…") || was.contains("try again") || was.contains("backup option")
                    || was.startsWith("Programme ended")) say("");
            if (backups != null) backups = null;       // it plays after all: no question left to answer
            started = true;
            playedAny = true;
            if (now != null && now.live && !opened.isEmpty() && !now.alt.isEmpty()) {
                // Remember which form played: "the other one first" when the second address was the one that worked.
                boolean altPlayed = Xtream.isAltLive(opened);
                android.content.SharedPreferences np = getSharedPreferences("iptv_net", MODE_PRIVATE);
                if (np.getBoolean("live_alt_first", false) != altPlayed) np.edit().putBoolean("live_alt_first", altPlayed).apply();
            }
        } else if (state == Player.STATE_ENDED && !now.live) {
            remember();
            if (stopAfter || index + 1 >= queue.size()) endOrAsk();
            else offerNext();
        } else if (state == Player.STATE_ENDED && now.catchup) {
            // A programme from the start is a recording: its end is the end, not a dropped channel to reopen.
            say("Programme ended      OK: watch again");
            showControls(true);
        } else if (state == Player.STATE_ENDED) {
            // A live channel never "ends": the provider closed it. Open it again, or say so.
            if (!reconnect() && !tryBackup(() -> say("The channel stopped.   OK: try again")))
                say("The channel stopped.   OK: try again");
        }
    }

    // ---- the audio and subtitles chosen for a film or a series are kept for next time --------------------

    private String choiceFor = "";

    private List<Object[]> tracksOf(Tracks tracks, int type) {
        List<Object[]> found = new ArrayList<>();
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != type) continue;
            for (int i = 0; i < g.length; i++) if (listable(g, i, type)) found.add(new Object[]{g, i});
        }
        return found;
    }

    /** A track the sheet may offer: playable, and (for subtitles) text, since picture subtitles (PGS, DVB, VobSub) are never drawn here. */
    private static boolean listable(Tracks.Group g, int i, int type) {
        if (!g.isTrackSupported(i)) return false;
        if (type != C.TRACK_TYPE_TEXT) return true;
        String m = g.getTrackFormat(i).sampleMimeType;
        return !(androidx.media3.common.MimeTypes.APPLICATION_PGS.equals(m) || androidx.media3.common.MimeTypes.APPLICATION_DVBSUBS.equals(m)
                || androidx.media3.common.MimeTypes.APPLICATION_VOBSUB.equals(m));
    }

    private static String langOf(Format f) {
        return f.language == null || f.language.equals("und") ? "" : f.language;
    }

    /** Keeps a choice of audio (type audio) or subtitles (type text; place -1 is Off) for this film or series. */
    private void keepChoice(int type, String lang, int place) {
        if (now == null) return;
        Profiles.prefs(this).edit().putString("iptv_track_" + (type == C.TRACK_TYPE_TEXT ? "s_" : "a_") + now.itemKey, lang + "\t" + place).apply();
    }

    @Override
    public void onTracksChanged(Tracks tracks) {
        if (now == null || player == null || tracks.isEmpty()) return;
        // An open sheet shows the tracks as they are now (one opened while loading said "Loading tracks…").
        if (sheet != null) {
            main.removeCallbacks(resheet);
            main.post(resheet);
        }
        videoOf(tracks);
        if (now.key.equals(choiceFor)) return;
        choiceFor = now.key;
        try {
            androidx.media3.common.TrackSelectionParameters.Builder b = player.getTrackSelectionParameters().buildUpon();
            boolean changed = false;
            // A subtitle found on OpenSubtitles for this one was asked for, so it is shown even if "Off" was kept.
            boolean ownSub = !now.live && OpenSubs.saved(this, now.key) != null;
            for (int type : new int[]{C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT}) {
                String kept = Profiles.prefs(this).getString("iptv_track_" + (type == C.TRACK_TYPE_TEXT ? "s_" : "a_") + now.itemKey, null);
                if (type == C.TRACK_TYPE_TEXT && ownSub && kept != null && kept.endsWith("\t-1")) kept = null;
                if (kept == null || kept.indexOf('\t') < 0) {
                    // No choice kept for this title: subtitles follow Settings again (an earlier title may have switched them off).
                    if (type == C.TRACK_TYPE_TEXT && (ownSub || !Profiles.prefs(this).getString("iptv_sub_lang", "").isEmpty())
                            && player.getTrackSelectionParameters().disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) {
                        b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false);
                        changed = true;
                    }
                    continue;
                }
                String lang = kept.substring(0, kept.indexOf('\t'));
                int place = Integer.parseInt(kept.substring(kept.indexOf('\t') + 1));
                if (type == C.TRACK_TYPE_TEXT && place < 0) {
                    b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true);
                    changed = true;
                    continue;
                }
                List<Object[]> found = tracksOf(tracks, type);
                String[] langs = new String[found.size()];
                for (int i = 0; i < langs.length; i++) langs[i] = langOf(((Tracks.Group) found.get(i)[0]).getTrackFormat((Integer) found.get(i)[1]));
                int at = IptvStore.pickTrack(langs, lang, place);
                if (at < 0) continue;
                Tracks.Group g = (Tracks.Group) found.get(at)[0];
                int i = (Integer) found.get(at)[1];
                if (g.isTrackSelected(i)) continue;
                b.setTrackTypeDisabled(type, false).setOverrideForType(new TrackSelectionOverride(g.getMediaTrackGroup(), i));
                changed = true;
            }
            if (changed) player.setTrackSelectionParameters(b.build());
        } catch (Exception e) {
            Log.w(TAG, "kept tracks not applied: " + e.getClass().getSimpleName());
        }
    }

    /** The playing picture's size and colour transfer; a picture type is put on again or taken off (HDR, 4K). */
    private void videoOf(Tracks tracks) {
        // What this title really plays with is kept, for its page's tags ("4K HDR10", "Dolby 5.1").
        try {
            String pic = "", snd = "";
            for (Tracks.Group g : tracks.getGroups())
                for (int i = 0; i < g.length; i++) {
                    if (!g.isTrackSelected(i)) continue;
                    Format f = g.getTrackFormat(i);
                    String t = f.colorInfo == null ? "" : f.colorInfo.colorTransfer == C.COLOR_TRANSFER_ST2084 ? "2084"
                            : f.colorInfo.colorTransfer == C.COLOR_TRANSFER_HLG ? "hlg" : "";
                    // A wide film (3840x1600) is 4K whatever its height: the 16:9 height of its width counts.
                    if (g.getType() == C.TRACK_TYPE_VIDEO) pic = Xtream.pictureTag(Math.max(f.height, f.width * 9 / 16), f.sampleMimeType, t);
                    if (g.getType() == C.TRACK_TYPE_AUDIO)
                        snd = Xtream.soundTag((f.sampleMimeType + " " + f.codecs).replace("true-hd", "truehd"), f.channelCount, "");
                }
            if (now != null && !now.live && (!pic.isEmpty() || !snd.isEmpty())) {
                String av = pic + "\t" + snd;
                if (!av.equals(Profiles.prefs(this).getString("iptv_av_" + now.itemKey, null)))
                    Profiles.prefs(this).edit().putString("iptv_av_" + now.itemKey, av).apply();
            }
        } catch (Exception ignored) {
        }
        for (Tracks.Group g : tracks.getGroups()) {
            if (g.getType() != C.TRACK_TYPE_VIDEO) continue;
            for (int i = 0; i < g.length; i++) {
                if (!g.isTrackSelected(i)) continue;
                Format f = g.getTrackFormat(i);
                Log.i(TAG, "picture " + f.width + "x" + f.height + " " + f.sampleMimeType + " " + (f.bitrate > 0 ? f.bitrate / 1000 + " kb/s" : "")
                        + " of " + g.length + " in its group");
                // The size comes from onVideoSizeChanged (the picture really on screen); an adaptive group's first
                // "selected" track may be another rung. Only if that has not spoken yet is the track's size used.
                if (videoW == 0) {
                    videoW = Math.max(0, f.width);
                    videoH = Math.max(0, f.height);
                }
                videoTransfer = f.colorInfo == null ? -1 : f.colorInfo.colorTransfer;
                videoMime = f.sampleMimeType;
                videoDepth = f.colorInfo == null ? -1 : f.colorInfo.lumaBitdepth;
                rateFromStream(f);
                applyPicture();
                return;
            }
        }
    }

    /**
     * The one way back from a stream that failed or froze: up to two tries, the film or episode picking up where it
     * stopped. False when both have been used (the caller then says why). The count goes back to nothing only after
     * twenty seconds of steady playing, so a stream that keeps failing at once does not loop.
     */
    private boolean reconnect() {
        if (retries++ >= 2) return false;
        say("Reconnecting…");
        stuckFor = 0;
        started = false;                         // a reopened stream gets the start-up allowance again
        final long at = player.getCurrentPosition();
        final Entry was = now;
        // A frozen stream is still "prepared": stopping it first makes prepare() open it again (the item is kept).
        if (player.getPlaybackState() != Player.STATE_IDLE) player.stop();
        main.removeCallbacks(reopen);
        reopening = true;
        reopen = () -> {
            reopening = false;
            if (player == null || now != was) return;          // another stream was chosen meanwhile
            player.prepare();
            if (!now.live && at > 0) player.seekTo(at);
            player.play();
        };
        main.postDelayed(reopen, 1500);
        return true;
    }

    /** The channel (its bare name, "espn") whose other copies are being tried, and the ones tried so far. */
    private String backupGroup = "";
    private final java.util.Set<String> backupTried = new java.util.HashSet<>();

    /**
     * A live channel that still fails after its retries. Its other copies are looked for: the rest of what was
     * queued with it (a game's other channels), then the same channel under another name in the provider's list
     * ("ESPN FHD", "US: ESPN", "ESPN backup"). The viewer is told it is not working and asked: OK lists the backup
     * options to choose from (showBackups). Nothing is switched by itself: the viewer sees why the picture stopped
     * and picks where to go. True when a search was started; `none` runs if there is nothing left to offer.
     */
    private boolean tryBackup(final Runnable none) {
        if (now == null || !now.live || now.item == null) return false;
        if (backups != null && backupsFor == now) return true;      // already offered: nothing to look for again
        failed.add(now.item.id);
        final Entry was = now;
        final String group = backupGroup;
        final java.util.Set<String> tried = new java.util.HashSet<>(backupTried);
        final List<Entry> queued = new ArrayList<>(queue);
        final boolean queueIsSources = alternates;
        final java.util.Set<String> gone = new java.util.HashSet<>(failed);
        say("Looking for another source\u2026");
        Ui.work(() -> {
            final List<Entry> found = new ArrayList<>();
            final java.util.Set<String> have = new java.util.HashSet<>();
            // What came with it: a game's other channels, the rest of the copies. Only when the queue is short (a
            // whole Live category is not a list of backups for one channel).
            if (queueIsSources) {
                for (Entry e : queued) {
                    if (e == was || e.item == null || !e.live || gone.contains(e.item.id) || IptvStore.dead(this, e.item.id)) continue;
                    if (have.add(e.item.id)) found.add(e);
                }
            }
            try {
                if (!group.isEmpty()) {
                    for (Xtream.Item x : IptvDb.get(this).search(group, Xtream.LIVE, 120)) {
                        if (tried.contains(x.id) || gone.contains(x.id) || !group.equals(Sports.bare(x.name)) || IptvStore.dead(this, x.id)) continue;
                        if (have.add(x.id)) found.add(Entry.live(this, x));
                    }
                }
            } catch (Throwable ignored) {
            }
            main.post(() -> {
                if (player == null || now != was) return;              // left, or another channel was chosen
                if (found.isEmpty()) {
                    backups = null;
                    none.run();
                    return;
                }
                Log.i(TAG, "backups for " + was.title + ": " + found.size());
                backups = found;
                backupsFor = was;
                player.stop();                 // nothing retries or "freezes" under the question
                sayOffer();
            });
        });
        return true;
    }

    /** The backup options found for a channel that failed (tryBackup), and which channel they are for. */
    private List<Entry> backups;
    private Entry backupsFor;
    /** Every source that has failed since this player opened: never offered as a backup again. */
    private final java.util.Set<String> failed = new java.util.HashSet<>();

    /** True while the question "see backup options?" stands for the channel now on. */
    private boolean offering() {
        return backups != null && !backups.isEmpty() && backupsFor == now && now != null;
    }

    private void sayOffer() {
        if (!offering()) return;
        int n = backups.size();
        say(now.title + " isn't working.   OK: see " + n + (n == 1 ? " backup option" : " backup options") + "   Back: leave");
    }

    /** The backup options as a list to choose from. Choosing one plays it in the failed channel's place. */
    private void showBackups() {
        final List<Entry> all = backups;
        if (!offering()) return;
        say("");
        sheet = null;
        channels = panel(false, "Backup options for " + now.title);
        LinearLayout body = listIn(channels);
        channelRows.clear();
        View first = null;
        for (final Entry e : all) {
            View v = row(body, e.title, false, () -> {
                closePanels();
                backups = null;
                int at = queue.indexOf(e);
                if (at < 0) {                      // found in the provider's list: it takes the failed one's place
                    queue.set(index, e);
                    at = index;
                }
                retries = 0;
                triedAlt = false;
                play(at);
            });
            channelRows.add(v);
            if (first == null) first = v;
        }
        final View focus = first;
        if (focus != null) focus.post(focus::requestFocus);
    }

    /** True from a reconnect's stop() until its reopen runs: the player is idle then but still meant to play. */
    private boolean reopening;

    /** The pending reopen after a failure, so a new stream (or leaving) cancels it. */
    private Runnable reopen = () -> {
    };

    @Override
    public void onPlayerError(PlaybackException error) {
        Log.w(TAG, "playback error: " + error.getErrorCodeName());
        // A channel that will not start as a segmented stream is tried once as a plain one; otherwise two retries.
        if (now.live && !triedAlt && !now.alt.isEmpty()) {
            triedAlt = true;
            open(now.alt);
            return;
        }
        if (reconnect()) return;
        final PlaybackException err = error;
        if (tryBackup(() -> {
            int code = 0;
            for (Throwable t = err; t != null && code == 0; t = t.getCause())
                if (t instanceof androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)
                    code = ((androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) t).responseCode;
            say(IptvStore.failWords(err.errorCode, code, now.live));
        })) return;
        int http = 0;
        for (Throwable t = error; t != null && http == 0; t = t.getCause())
            if (t instanceof androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)
                http = ((androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) t).responseCode;
        say(IptvStore.failWords(error.errorCode, http, now.live));
    }

    @Override
    public void onVideoSizeChanged(VideoSize s) {
        size = s;
        if (s.width > 0 && s.height > 0 && (s.width != videoW || s.height != videoH)) {
            videoW = s.width;
            videoH = s.height;
            applyPicture();                      // a new rung of an adaptive stream may be 4K, or no longer
        }
        fit();
    }

    /** Sizes the picture: 0 fit (whole picture, bars if needed), 1 fill (no bars, edges cropped), 2 stretch. */
    private void fit() {
        int w = root.getWidth(), h = root.getHeight();
        if (w == 0 || h == 0 || size.width == 0 || size.height == 0) return;
        float video = size.width * size.pixelWidthHeightRatio / size.height, screen = w / (float) h;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) surface.getLayoutParams();
        if (aspect == 2) {
            lp.width = w;
            lp.height = h;
        } else if ((video > screen) == (aspect == 0)) {
            lp.width = w;
            lp.height = Math.round(w / video);
        } else {
            lp.height = h;
            lp.width = Math.round(h * video);
        }
        surface.setLayoutParams(lp);
        if (look != null) look.setLayoutParams(new FrameLayout.LayoutParams(lp));
    }

    @Override
    public void onCues(CueGroup group) {
        StringBuilder b = new StringBuilder();
        for (Cue c : group.cues) if (c.text != null) b.append(b.length() > 0 ? "\n" : "").append(c.text);
        subtitles.setText(b.toString());
    }

    /** Every half second: the clock and the bar; every few seconds: where this was left; the sleep timer. */
    private final Runnable tick = new Runnable() {
        private int n;

        @Override
        public void run() {
            if (player == null) return;
            if (!now.live || now.catchup) {
                long pos = player.getCurrentPosition(), dur = player.getDuration();
                if (dur > 0 && dur != C.TIME_UNSET) {
                    bar.played = pos / (float) dur;
                    bar.loaded = player.getBufferedPosition() / (float) dur;
                    timeAll.setText(IptvActivity.clock(dur));
                }
                if (!scrubbing) timeNow.setText(IptvActivity.clock(pos));
                if (resumedAt > 0 && dur > 0 && dur != C.TIME_UNSET) bar.mark = resumedAt / (float) dur;
                bar.invalidate();
                if (!now.live) {                 // skip prompts, watched and the end question: films and episodes only
                    prompt(pos, dur);
                    if (dur > 0 && dur != C.TIME_UNSET) {
                        watchedSoFar(pos, dur);
                        if (pos > dur * 0.93) nearEnd();
                    }
                }
            } else if (n % 60 == 0) {
                showNowNext();                   // the programme on now changes while the channel plays
            }
            watchFreeze();
            // The TV stays awake only while the picture moves (or a short while after it stopped, so loading and a
            // moment's buffering never let the screensaver in). Paused, ended or failed, it may sleep as usual.
            if (player.isPlaying()) stillSince = 0;
            else if (stillSince == 0) stillSince = android.os.SystemClock.elapsedRealtime();
            int st = player.getPlaybackState();
            boolean meant = player.getPlayWhenReady() && (st == Player.STATE_BUFFERING || st == Player.STATE_READY || reopening);
            keepAwake(IptvStore.keepAwake(player.isPlaying(), meant, stillSince == 0 ? 0 : android.os.SystemClock.elapsedRealtime() - stillSince));
            // Every 30 seconds (and on leaving, in onPause): each save rewrites the profile's whole settings file.
            if (++n % IptvStore.REMEMBER_TICKS == 0 && player.isPlaying()) remember();
            main.postDelayed(this, 500);
        }
    };

    /** When the picture last stopped moving (elapsed time), or 0 while it plays. */
    private long stillSince;
    private boolean awake;

    /** Keeps the TV from its screensaver and sleep, or lets it have them again. */
    private void keepAwake(boolean on) {
        if (on == awake) return;
        awake = on;
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void remember() {
        if (player == null || now == null) return;
        // A channel that never played (failed, or waiting on "see backup options?") was not watched: it must not
        // become the last channel or a recently watched one.
        if (now.live && !playedAny) return;
        long dur = player.getDuration();
        long pos = now.live ? 0 : player.getCurrentPosition();
        // A film or episode that never got going (no length known yet) is not recorded: it would push the title
        // out of Continue Watching as a "channel".
        if (!now.live && (dur <= 0 || dur == C.TIME_UNSET)) return;
        // An "Up next" episode left in its first seconds stays "Up next": written over with a few seconds, it would
        // count as not started and the series would drop out of Continue Watching.
        if (!now.live && pos < 30_000) {
            IptvStore.Seen was = IptvStore.seen(this, now.key);
            if (was != null && was.pos == IptvStore.UP_NEXT) return;
        }
        IptvStore.mark(this, now.key, now.itemKey, now.title, now.sub, now.icon, pos,
                now.live || dur == C.TIME_UNSET ? 0 : dur);
        // An episode watched to its end: the series stays in Continue Watching, on the episode after it ("Up next").
        if (!now.live && dur > 0 && dur != C.TIME_UNSET && pos > dur * 0.93) markUpNext();
    }

    /** The episode after this one, put in Continue Watching as "Up next" for the series. */
    private void markUpNext() {
        if (index + 1 >= queue.size()) return;
        Entry next = queue.get(index + 1);
        // Only when nothing is known of the next one yet: a rewatch must not wipe its progress or Watched mark. One
        // already "Up next" is marked again, so it stays in front of this finished one, which every save during
        // the credits puts first (Continue Watching goes by the newest entry of a series).
        if (next.itemKey.equals(now.itemKey) && !next.key.equals(now.key) && IptvStore.upNextDue(IptvStore.seen(this, next.key)))
            IptvStore.mark(this, next.key, next.itemKey, next.title, next.sub, next.icon, IptvStore.UP_NEXT, 1);
    }

    // ---- the next episode ------------------------------------------------------------------------------

    private int countdown;
    private final Runnable count = new Runnable() {
        @Override
        public void run() {
            if (countdown <= 0) {
                play(index + 1);
                return;
            }
            Entry next = queue.get(index + 1);
            nextCard.setText("Next   ·   " + next.sub + "\nStarts in " + countdown + "      OK: play now      Back: stop here");
            countdown--;
            main.postDelayed(this, 1000);
        }
    };

    /** Ends a scrub without jumping: the bubble and the preview must not sit under the card or the question. */
    private void dropScrub() {
        if (!scrubbing) return;
        scrubbing = false;
        bar.target = -1f;
        bar.invalidate();
        bubble.setVisibility(View.GONE);
        preview.setVisibility(View.GONE);
        wantFrame = -1;
        main.removeCallbacks(commit);
    }

    private void offerNext() {
        dropScrub();
        // An options sheet left open over the credits goes: it belongs to this episode, and while it is open it
        // takes the keys, so OK and Back could not reach the card.
        if (sheet != null || channels != null) closePanels();
        countdown = 10;
        nextCard.setVisibility(View.VISIBLE);
        main.post(count);
        nearEnd();
        if (canAsk) showAsk();
    }

    private void cancelNext() {
        main.removeCallbacks(count);
        nextCard.setVisibility(View.GONE);
        hideAsk();
    }

    // ---- what Encore learns from the player: watched, liked, disliked -----------------------------------------

    /** Subtitle sizes in sp: small, medium, large. */
    private static final int[] SUB_SP = {17, 22, 28};
    private LinearLayout askLine;
    private static final String[] ANSWERS = IptvStore.answers();
    /** The answer the selector is on (-1: none yet, so OK still plays the next episode), and the stopped end screen. */
    private int askAt = -1;
    private long askShownAt;
    private boolean endScreen;
    /** Encore's entry for what is playing and its details, once looked up near the end; whether to ask about it. */
    private String[] likeEntry;
    private Charts.Info likeInfo;
    private boolean canAsk, looking, mayAsk;
    private String endFor = "", queuedFor = "";
    /** Titles asked about on this run of the app: a series is not asked again at every episode of an evening. */
    private static final java.util.Set<String> shownAsk = new java.util.HashSet<>();

    /** A film or episode watched to 40%: it waits for "Did you like it?" (IptvStore.toAsk), once per film or series. */
    private void watchedSoFar(long pos, long dur) {
        if (now.live || now.item == null || now.itemKey.equals(queuedFor) || !IptvStore.watchedEnough(pos, dur)) return;
        queuedFor = now.itemKey;
        IptvStore.addToAsk(this, now.itemKey, now.title, episode(), now.item.year, now.icon);
    }

    /**
     * Past the credits (93%): Encore's entry for the film or series is looked up once, off the main thread. A film
     * is marked watched in Encore's Library (once: never unmarked by a second viewing), and whether to ask
     * "Did you like it?" is settled, for the end card or the end screen.
     */
    private void nearEnd() {
        if (now == null || now.live || now.item == null || now.key.equals(endFor)) return;
        endFor = now.key;
        final Entry e = now;
        final boolean film = !episode();
        final boolean ask = !Profiles.kid(this) && !shownAsk.contains(e.itemKey) && !IptvStore.wasAsked(this, e.itemKey);
        mayAsk = ask;
        if (!film && !ask) return;
        looking = true;
        final android.content.SharedPreferences p = Profiles.prefs(this);
        Ui.work(() -> {
            String[] m = null;
            Charts.Info info = null;
            try {
                m = IptvStore.catalogueEntry(this, e.item);
                if (m != null) info = Charts.infoKept(m);
            } catch (Exception ex) {
                Log.w(TAG, "catalogue lookup failed: " + ex.getClass().getSimpleName());
            }
            int flags = 0;
            if (m != null) {
                synchronized (Library.class) {             // the same lock as Library.toggle: a like meanwhile is seen
                    flags = Library.flags(p, m[3]);
                    if (film && (flags & Library.WATCHED) == 0) {
                        Library.toggle(p, m, info == null ? "" : info.genreCodes, Library.WATCHED, IptvActivity.peopleOf(info), info == null ? 0 : info.minutes);
                        flags = Library.flags(p, m[3]);
                        Yours.markedElsewhere();
                    }
                }
            }
            final String[] found = m;
            final Charts.Info details = info;
            final int marks = flags;
            main.post(() -> {
                if (now != e || player == null) return;     // another title meanwhile: play() started afresh
                looking = false;
                likeEntry = found;
                likeInfo = details;
                canAsk = found != null && ask && IptvStore.mayAsk(e.live, false, false, marks);
                if (canAsk && (nextCard.getVisibility() == View.VISIBLE || endScreen)) showAsk();
                else if (endScreen && !canAsk) finish();
            });
        });
    }

    /** The question, on the next-episode card or the stopped end screen; it counts as asked for this run. */
    private void showAsk() {
        if (!canAsk || likeEntry == null) return;
        dropScrub();
        main.removeCallbacks(leave);
        shownAsk.add(now.itemKey);
        // Nothing plays next (the end screen): the selector starts on Like, so OK answers. Over the next-episode
        // card it starts nowhere: OK there still means "play the next one".
        askAt = endScreen ? 0 : -1;
        askShownAt = android.os.SystemClock.uptimeMillis();
        drawAsk();
        askLine.setVisibility(View.VISIBLE);
    }

    private void hideAsk() {
        main.removeCallbacks(leave);
        if (askLine != null) askLine.setVisibility(View.GONE);
        askAt = -1;
    }

    /**
     * The question as a small card: "Did you like <title>?", the answers as buttons (the one the selector is on in
     * white with dark words), and under them what the keys do. One line of text with a patch of white behind a
     * word was easy to miss and hard to read from the sofa.
     */
    private void drawAsk() {
        askLine.removeAllViews();
        String about = now == null || now.title == null || now.title.isEmpty() ? "it" : now.title;
        TextView q = text("Did you like " + about + "?", 16, 0xFFFFFFFF);
        q.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        q.setSingleLine(true);
        q.setEllipsize(android.text.TextUtils.TruncateAt.END);
        q.setMaxWidth(px(380));
        askLine.addView(q);
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, px(10), 0, px(8));
        for (int i = 0; i < ANSWERS.length; i++) {
            boolean on = i == askAt;
            TextView chip = text(ANSWERS[i], 14, on ? 0xFF101016 : 0xE6FFFFFF);
            chip.setPadding(px(16), px(7), px(16), px(8));
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setCornerRadius(px(200));
            g.setColor(on ? 0xFFFFFFFF : 0x24FFFFFF);
            chip.setBackground(g);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
            cl.rightMargin = px(8);
            row.addView(chip, cl);
        }
        askLine.addView(row);
        boolean next = nextCard.getVisibility() == View.VISIBLE;
        String keys = askAt < 0 ? "\u25C0 \u25B6  to answer" + (next ? "      OK: next episode" : "")
                : "\u25C0 \u25B6  change      OK: choose";
        if (endScreen) keys += "      Back: leave";
        askLine.addView(text(keys, 12, 0x99FFFFFF));
    }

    /** Left or Right on the question: the selector moves, and the next episode waits while an answer is chosen. */
    private void moveAsk(int by) {
        main.removeCallbacks(count);
        askAt = askAt < 0 ? 0 : (askAt + by + ANSWERS.length) % ANSWERS.length;
        drawAsk();
        if (nextCard.getVisibility() == View.VISIBLE) nextCard.setText("Next   ·   " + queue.get(index + 1).sub + "\nWaiting      OK: answer      Back: stop here");
    }

    /** An answer: Like or Dislike goes to Encore's Library (which marks it watched too); Skip only stops the asking. */
    private void answer(int which) {
        final int flag = IptvStore.answerFlag(which);
        final String[] m = likeEntry;
        final Charts.Info info = likeInfo;
        IptvStore.asked(this, now.itemKey);
        canAsk = false;
        hideAsk();
        if (flag != 0 && m != null) {
            final android.content.SharedPreferences p = Profiles.prefs(this);
            Ui.work(() -> {
                int before, after;
                synchronized (Library.class) {
                    before = Library.flags(p, m[3]);
                    if ((before & flag) == 0) Library.toggle(p, m, info == null ? "" : info.genreCodes, flag, IptvActivity.peopleOf(info), info == null ? 0 : info.minutes);
                    after = Library.flags(p, m[3]);
                }
                Yours.markedElsewhere();
                final String said = IptvStore.markNotice(flag, before, after, false);
                main.post(() -> {
                    if (player != null) flash(said);
                });
            });
        }
        if (endScreen) main.postDelayed(leave, flag != 0 ? 1600 : 300);
        else if (nextCard.getVisibility() == View.VISIBLE) main.post(count);
    }

    private final Runnable leave = this::finish;

    /**
     * The title has stopped (its end, or Back past the credits): the question if it is due, else leave. While its
     * entry is still being looked up the screen waits a few seconds for it.
     */
    private void endOrAsk() {
        nearEnd();
        if (canAsk) {
            endScreen = true;
            showControls(false);
            showAsk();
        } else finish();    // still being looked up: leave now; the ask-later card asks next time (watchedEnough queued it)
    }

    // ---- live TV: now and next ---------------------------------------------------------------------------------

    /** What is on now and next for the channel `e`, from its schedule (kept on the stick for hours), under its name. */
    private List<IptvDb.Show> nowNext;

    private void loadNowNext(final Entry e) {
        if (e.item == null) return;
        Ui.work(() -> {
            List<IptvDb.Show> got = null;
            try {
                got = Xtream.schedule(this, e.item.id, false);
            } catch (Exception ex) {                      // a busy database: no Now/Next line, never a crash
                Log.w(TAG, "now/next: " + ex.getClass().getSimpleName());
            }
            final List<IptvDb.Show> shows = got;
            main.post(() -> {
                if (now != e) return;
                nowNext = shows;
                showNowNext();
            });
        });
    }

    private void showNowNext() {
        if (now == null || !now.live) return;
        String words = nowNext == null ? "" : IptvStore.nowNext(nowNext, System.currentTimeMillis(), new java.text.SimpleDateFormat("h:mm", Locale.US));
        sub.setText(words.isEmpty() ? now.sub : now.sub + "   ·   " + words);
    }

    /** The channel list's rows say what is on, from schedules already kept on the stick (no asking the provider). */
    private void fillChannelGuide(final List<View> rows, final List<Entry> list) {
        Ui.work(() -> {
            IptvDb db = IptvDb.get(this);
            for (int i = 0; i < list.size() && i < rows.size(); i++) {
                Entry e = list.get(i);
                if (e.item == null || !e.live) continue;
                List<IptvDb.Show> shows;
                try {
                    shows = db.guide(e.item.id, 1);
                } catch (Exception ex) {
                    return;
                }
                if (shows.isEmpty() || shows.get(0).start > System.currentTimeMillis()) continue;
                final View r = rows.get(i);
                final String what = "   ·   " + shows.get(0).title;
                main.post(() -> {
                    if (channels == null || !r.isAttachedToWindow() || !(r instanceof LinearLayout)) return;
                    View n = ((LinearLayout) r).getChildAt(0);
                    if (n instanceof TextView) ((TextView) n).append(what);
                });
            }
        });
    }

    // ---- other versions of a film ------------------------------------------------------------------------------

    /** The film's other versions (languages, qualities), each kind once, best first; null until read. */
    private List<Xtream.Item> versions;

    private void loadVersions(final Entry e) {
        if (e.item == null || e.item.row == 0) return;
        Ui.work(() -> {
            List<Xtream.Item> every;
            try {
                every = IptvDb.get(this).versions(e.item, Xtream.rank(this));
            } catch (Exception ex) {
                return;
            }
            List<String> labels = new ArrayList<>();
            int here = -1;
            for (int i = 0; i < every.size(); i++) {
                labels.add(versionName(every.get(i)));
                if (every.get(i).key().equals(e.item.key())) here = i;
            }
            final List<Xtream.Item> kept = new ArrayList<>();
            for (int i : IptvStore.once(labels, here)) kept.add(every.get(i));
            main.post(() -> {
                if (now == e) versions = kept;
            });
        });
    }

    private static String versionName(Xtream.Item x) {
        return IptvStore.versionWords(x.lang, x.q, Xtream.notes(x.name));
    }

    /** Another version of this film, at the same place: its position is handed over, the old one's forgotten. */
    private void switchVersion(Xtream.Item v) {
        long pos = player.getCurrentPosition(), dur = player.getDuration();
        Entry e = Entry.film(this, v);
        if (dur > 0 && dur != C.TIME_UNSET && pos > 30_000) IptvStore.mark(this, e.key, e.itemKey, e.title, e.sub, e.icon, pos, dur);
        else e.fromStart = true;
        IptvStore.forget(this, now.key);
        // What was kept for the film (timing, size, picture) goes with it to the other copy.
        android.content.SharedPreferences p = Profiles.prefs(this);
        String look = p.getString("iptv_look_" + now.itemKey, null);
        if (look != null) p.edit().putString("iptv_look_" + e.itemKey, look).apply();
        queue.set(index, e);
        closePanels();
        play(index);
    }

    // ---- picture types -------------------------------------------------------------------------------------------

    /** Chooses a picture type; it is drawn only where PictureMode allows (not HDR, not 4K), else the plain picture. */
    private void setPicture(int m) {
        picture = m;
        applyPicture();
    }

    private void applyPicture() {
        if (picture == PictureMode.NORMAL || pictureBroken || !PictureMode.allowed(videoW, videoH, videoTransfer, videoMime, videoDepth)) {
            plainPicture();
            return;
        }
        if (look != null) {
            look.setMode(picture);
            return;
        }
        if (videoW == 0 || videoMime == null) return;              // not before the picture's size is known: a 4K or HDR film never gets one
        // EGL is tried once per run of the app before any GPU view is made; until it answers, the plain picture stays.
        Boolean gpu = PictureView.usable();
        if (gpu == null) {
            PictureView.probe(() -> {
                if (player != null) applyPicture();
            });
            return;
        }
        if (!gpu) {
            plainPicture();
            return;
        }
        try {
            final PictureView[] me = new PictureView[1];
            me[0] = new PictureView(this, out -> {
                if (look != me[0] || player == null) return;          // an old view saying goodbye
                if (out != null) {
                    player.setVideoSurface(out);
                    surface.setVisibility(View.INVISIBLE);
                } else {
                    surface.setVisibility(View.VISIBLE);
                    player.setVideoSurfaceView(surface);
                }
            });
            me[0].onFail(this::pictureFailed);
            me[0].setMode(picture);
            look = me[0];
            root.addView(look, 1, new FrameLayout.LayoutParams((FrameLayout.LayoutParams) surface.getLayoutParams()));
        } catch (Throwable t) {
            Log.w(TAG, "picture types off: " + t.getClass().getSimpleName());
            pictureFailed();
        }
    }

    /** Back to the player drawing straight to its SurfaceView. The GPU view goes a moment later, once it has let go. */
    private void plainPicture() {
        if (look == null) return;
        final PictureView old = look;
        look = null;
        surface.setVisibility(View.VISIBLE);
        if (player != null) player.setVideoSurfaceView(surface);
        try {
            old.release();
        } catch (Throwable t) {
            Log.w(TAG, "picture view release: " + t.getClass().getSimpleName());
        }
        main.postDelayed(() -> root.removeView(old), 500);
    }

    /** The GPU path failed: plain picture and Normal for the rest of this viewing, without a word on screen. */
    private void pictureFailed() {
        pictureBroken = true;
        picture = PictureMode.NORMAL;
        plainPicture();
    }

    /** The picture type chosen in the sheet: kept as the usual one, and for this series or film. */
    private void choosePicture(int m) {
        Profiles.prefs(this).edit().putInt("iptv_picture", m).apply();
        setPicture(m);
        saveLook();
    }

    // ---- what is kept per series (and per film) ------------------------------------------------------------------

    /** Subtitle size, timing and picture type, kept for this series or film (not for a channel). */
    private void saveLook() {
        if (now == null || now.live) return;
        Profiles.prefs(this).edit().putString("iptv_look_" + now.itemKey, IptvStore.writeLook(subSize, subDelay.get(), picture)).apply();
    }

    private boolean keptAny() {
        android.content.SharedPreferences p = Profiles.prefs(this);
        for (String k : IptvStore.keptFor(now.itemKey)) if (p.contains(k)) return true;
        return false;
    }

    /** Forgets every choice kept for this series or film: it starts with IPTV Settings' choices next time. */
    private void forgetKept() {
        android.content.SharedPreferences.Editor ed = Profiles.prefs(this).edit();
        for (String k : IptvStore.keptFor(now.itemKey)) ed.remove(k);
        ed.apply();
        subSize = 1;
        subtitles.setTextSize(TypedValue.COMPLEX_UNIT_SP, SUB_SP[subSize]);
        subDelay.set(0);
        setPicture(IptvStore.pictureFor(-1, Profiles.prefs(this).getInt("iptv_picture", PictureMode.NORMAL)));
        flash("Forgotten: this " + (episode() ? "series" : "film") + " starts with your Stage Settings next time");
    }

    // ---- controls --------------------------------------------------------------------------------------

    private final Runnable hide = () -> showControls(false);

    /** Subtitles sit low on a clear picture, and above the transport bar (measured) while it is up. */
    private void placeSubtitles() {
        FrameLayout.LayoutParams sl = (FrameLayout.LayoutParams) subtitles.getLayoutParams();
        int want = controlsShown ? Math.max(px(52), (bottom.getHeight() > 0 ? bottom.getHeight() : px(90)) + px(34) + px(10)) : px(52);
        if (sl.bottomMargin == want) return;
        sl.bottomMargin = want;
        subtitles.setLayoutParams(sl);
    }

    private void showControls(boolean show) {
        main.removeCallbacks(hide);
        if (show != controlsShown) {
            controlsShown = show;
            placeSubtitles();
            top.animate().alpha(show ? 1f : 0f).setDuration(220).start();
            bottom.animate().alpha(show ? 1f : 0f).translationY(show ? 0f : px(18)).setDuration(220).start();
        }
        // They go away by themselves whenever the picture is meant to be running: right after a seek or after
        // un-pausing the player is not "playing" yet, but it has been told to play, and that is what counts.
        if (show && player != null && player.getPlayWhenReady() && !scrubbing && sheet == null && channels == null) {
            main.postDelayed(hide, 3500);
        }
    }

    @Override
    public void onIsPlayingChanged(boolean playing) {
        // The picture has started moving (again): the controls leave it clear a moment later.
        if (playing && controlsShown && !scrubbing && sheet == null && channels == null) {
            main.removeCallbacks(hide);
            main.postDelayed(hide, 3000);
        }
    }

    private final Runnable commit = this::commitScrub;
    private boolean scrubWasPlaying = true;

    /** One step of scrubbing. The longer the key is held, the bigger the steps; the picture moves on release. */
    private void scrub(int direction, int repeat, int base) {
        long dur = player.getDuration();
        if (dur <= 0 || dur == C.TIME_UNSET) return;
        if (!scrubbing) {
            scrubbing = true;
            scrubWasPlaying = player.getPlayWhenReady();
            scrubTo = player.getCurrentPosition();
            bubble.setVisibility(View.VISIBLE);
        }
        // A press moves 5 seconds; holding moves 10, then 30, then 60, then 180 at a time.
        int step = repeat < 5 ? base : repeat < 12 ? base * 2 : repeat < 24 ? base * 6 : repeat < 40 ? base * 12 : base * 36;
        // Forward never lands behind where it is (Right in the last two seconds would otherwise jump back).
        long most = direction > 0 ? Math.max(dur - 2000, scrubTo) : dur - 2000;
        scrubTo = Math.max(0, Math.min(most, scrubTo + direction * step * 1000L));
        bar.target = scrubTo / (float) dur;
        bar.invalidate();
        long by = scrubTo - player.getCurrentPosition();
        bubble.setText(IptvActivity.clock(scrubTo) + "   " + (by >= 0 ? "+" : "−") + IptvActivity.clock(Math.abs(by)));
        timeNow.setText(IptvActivity.clock(scrubTo));
        showControls(true);
        askFrame(scrubTo);
        main.removeCallbacks(commit);
        main.postDelayed(commit, 900);
    }

    /**
     * Asks for the picture at a moment of the film, to show above the bar. It is read over a second connection
     * to the provider, so it is only done when the account allows two streams and the owner has not switched it
     * off; segmented streams cannot be read this way. Only the newest request is served.
     */
    private void askFrame(final long ms) {
        android.content.SharedPreferences store = Profiles.prefs(this);
        boolean allowed = Xtream.connections(this) >= 2 ? store.getBoolean("iptv_previews", true) : store.getBoolean("iptv_previews_try", false);
        if (noPreviews || now.live || now.url.contains(".m3u8") || !allowed) return;
        // Android 7 hands back each frame at full size: one 4K frame is 16-33 MB on the heap the player needs.
        if (!IptvStore.previewFits(size.width, size.height)) return;
        wantFrame = ms;
        final String url = now.url;
        thumbs.execute(() -> {
            if (ms != wantFrame) return;
            try {
                if (frames == null || !url.equals(framesFor)) {
                    if (frames != null) frames.release();
                    frames = new android.media.MediaMetadataRetriever();
                    java.util.Map<String, String> headers = new java.util.HashMap<>();
                    headers.put("User-Agent", "Mozilla/5.0 (Linux; Android 7.1) tvhome-iptv");
                    frames.setDataSource(url, headers);
                    framesFor = url;
                }
                android.graphics.Bitmap full = frames.getFrameAtTime(ms * 1000, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (full == null) return;
                int w = 384, h = Math.max(1, Math.round(384f * full.getHeight() / Math.max(1, full.getWidth())));
                final android.graphics.Bitmap small = android.graphics.Bitmap.createScaledBitmap(full, w, h, true);
                if (small != full) full.recycle();
                main.post(() -> {
                    if (!scrubbing || now == null || !url.equals(now.url)) return;
                    preview.setImageBitmap(small);
                    preview.setVisibility(View.VISIBLE);
                });
            } catch (Throwable t) {
                Log.w(TAG, "no preview pictures for this title: " + t.getClass().getSimpleName());
                noPreviews = true;
            }
        });
    }

    // ---- skip intro ------------------------------------------------------------------------------------------

    private TextView skipLine;

    private boolean episode() {
        return now != null && !now.live && !now.key.equals(now.itemKey);
    }

    /** What this series lets the viewer skip (null for a film or a channel). */
    private Skips.Plan skips;
    /** A run of jumps being made now: where its first began, when its last was made, and in which episode. */
    private long skipFrom = -1, skipAt;
    private String skipFor = "";
    private long resumedAt, lastPos = -1, stuckFor, steadyFor;
    private boolean started;
    /** This entry has shown a picture since play() opened it (started goes false again on every reconnect and jump). */
    private boolean playedAny;
    /** The live channel watched before this one, this session: Left goes back to it, however briefly it was on. */
    private static String prevLive;

    private void saveSkips() {
        if (skips != null && episode()) Profiles.prefs(this).edit().putString("iptv_skips_" + now.itemKey, Skips.write(skips))
                .remove("iptv_intro_" + now.itemKey).apply();
    }

    /** Every half second: the prompt line says what OK skips now, or goes. */
    private void prompt(long pos, long dur) {
        String say = skips == null || scrubbing || sheet != null || channels != null || player == null || !player.isPlaying()
                || nextCard.getVisibility() == View.VISIBLE ? ""
                : Skips.prompt(skips, pos, dur == C.TIME_UNSET ? 0 : dur, !stopAfter && index + 1 < queue.size());
        // "OK: skip intro" is shown as the button's own words: "Skip intro".
        if (say.startsWith("OK: ")) say = Character.toUpperCase(say.charAt(4)) + say.substring(5);
        if (!say.contentEquals(skipLine.getText())) skipLine.setText(say);
        int want = say.isEmpty() ? View.GONE : View.VISIBLE;
        if (skipLine.getVisibility() != want) skipLine.setVisibility(want);
    }

    /**
     * Every half second: a stream meant to be playing that has not moved for too long (Skips.freezeLimit) has frozen
     * without saying so; it is reconnected like a failed one. Twenty seconds of steady playing clears the tries.
     */
    private void watchFreeze() {
        if (offering()) return;             // stopped on purpose, waiting for the viewer's choice
        if (player == null) return;
        int st = player.getPlaybackState();
        // Held by another app's sound for a moment (a call, an announcement): the picture waits on purpose, not frozen.
        boolean meant = player.getPlayWhenReady() && !scrubbing && (st == Player.STATE_BUFFERING || st == Player.STATE_READY)
                && player.getPlaybackSuppressionReason() == Player.PLAYBACK_SUPPRESSION_REASON_NONE;
        long pos = player.getCurrentPosition();
        boolean moving = pos != lastPos;
        lastPos = pos;
        if (!meant || (moving && player.isPlaying())) {
            stuckFor = 0;
            if (meant) {
                steadyFor += 500;
                if (steadyFor >= 20_000) retries = 0;
            }
            return;
        }
        steadyFor = 0;
        stuckFor += 500;
        if (stuckFor < Skips.freezeLimit(now.live, started)) return;
        stuckFor = 0;
        Log.w(TAG, "stream froze at " + pos);
        if (!reconnect() && !tryBackup(() -> say("The stream stopped responding.   OK: try again")))
            say("The stream stopped responding.   OK: try again");
    }

    private void commitScrub() {
        main.removeCallbacks(commit);
        if (!scrubbing) return;
        // A jump forward from the first two and a half minutes of an episode, to within five: taken as skipping
        // the intro, remembered for the series, so the next episodes offer "OK: skip intro".
        long from = player.getCurrentPosition(), dur = player.getDuration();
        // Several jumps one after another (30 s, 30 s again, 10 s back) are one skip: from where the first began
        // to where the last landed. Each alone was too short to learn from, or taught only its own last piece.
        long at = android.os.SystemClock.uptimeMillis();
        if (skipFrom < 0 || at - skipAt > 12_000 || !now.key.equals(skipFor) || scrubTo - skipFrom > Skips.JUMP_MAX) skipFrom = from;
        skipAt = at;
        skipFor = now.key;
        if (skips != null && Skips.learnJump(skips, skipFrom, scrubTo, dur == C.TIME_UNSET ? 0 : dur)) saveSkips();
        scrubbing = false;
        bar.target = -1f;
        bubble.setVisibility(View.GONE);
        preview.setVisibility(View.GONE);
        wantFrame = -1;
        started = false;                         // buffering after a jump is not a freeze
        player.seekTo(scrubTo);
        if (scrubWasPlaying) player.play();      // scrubbing while paused leaves it paused
        showControls(true);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            lastKeyAt = android.os.SystemClock.uptimeMillis();
            askedStill = false;
        }
        if (Reminders.key(this, e)) return true;                // OK on a reminder's notice switches to its channel
        int key = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN, first = down && e.getRepeatCount() == 0;
        if (sheet != null || channels != null) {
            if (mediaKey(key, first)) return true;
            if (sheet != null && (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) && stepDelay(key, down)) return true;
            if (key == KeyEvent.KEYCODE_BACK || key == KeyEvent.KEYCODE_MENU || (key == KeyEvent.KEYCODE_DPAD_LEFT && sheet != null)
                    || (key == KeyEvent.KEYCODE_DPAD_RIGHT && channels != null)) {
                if (first) closePanels();
                return true;
            }
            // The channel list moves one row itself: on Android 7 the ScrollView's own focus search overflows over a
            // long list (rows more than ~12,800 px apart), slides the list and loses the selection.
            if (channels != null && (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN)) {
                if (down) moveChannel(key == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1);
                return true;
            }
            return super.dispatchKeyEvent(e);
        }
        // "Did you like it?": Left / Right choose an answer, OK gives it. Until one is chosen OK keeps its usual job.
        if (askLine.getVisibility() == View.VISIBLE) {
            if (key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT) {
                if (first) moveAsk(key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                return true;
            }
            if (askAt >= 0 && (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER)) {
                // An OK pressed as the question appeared was meant for the picture (pause), not as "Like".
                if (first && android.os.SystemClock.uptimeMillis() - askShownAt > 900) answer(askAt);
                return true;
            }
        }
        if (endScreen) {                         // the title has stopped: Back leaves, nothing else plays
            if (first && key == KeyEvent.KEYCODE_BACK) finish();
            return true;
        }
        if (nextCard.getVisibility() == View.VISIBLE) {
            if (key == KeyEvent.KEYCODE_MEDIA_PAUSE || key == KeyEvent.KEYCODE_MEDIA_STOP) {
                if (first) {                       // Pause or Stop on the card: stay on this one, nothing starts by itself
                    cancelNext();
                    player.pause();
                }
                return true;
            }
            if (first && (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER || key == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)) play(index + 1);
            else if (first && key == KeyEvent.KEYCODE_BACK) {
                // Back on the card: stay on this one (the remote has no Stop). Back again leaves, as after the credits;
                // OK or Play offers the next episode again.
                cancelNext();
                player.pause();
                showControls(true);
            }
            return true;
        }
        // Live TV, on a remote or keyboard with number keys: type a channel's number, and it tunes after a pause.
        int digit = key >= KeyEvent.KEYCODE_0 && key <= KeyEvent.KEYCODE_9 ? key - KeyEvent.KEYCODE_0
                : key >= KeyEvent.KEYCODE_NUMPAD_0 && key <= KeyEvent.KEYCODE_NUMPAD_9 ? key - KeyEvent.KEYCODE_NUMPAD_0 : -1;
        if (digit >= 0 && now != null && now.live) {
            if (first) {
                typed = typed >= 10_000 ? digit : typed * 10 + digit;
                say("Channel " + typed);
                main.removeCallbacks(tune);
                main.postDelayed(tune, 1500);
            }
            return true;
        }
        switch (key) {
            case KeyEvent.KEYCODE_BACK:
                if (first) {
                    if (scrubbing) {                     // Back while scrubbing: stay where the film is
                        dropScrub();
                        showControls(true);              // the controls then go by themselves, as after any jump
                    } else {
                        // Back pressed while an episode plays near its end, after most of it: the credits begin about
                        // here. (Only Back counts: the sleep timer, Home or the screensaver teach nothing.)
                        if (skips != null && player.isPlaying() && player.getDuration() != C.TIME_UNSET
                                && Skips.learnLeave(skips, player.getCurrentPosition(), player.getDuration())) saveSkips();
                        // Back past the credits: the picture stops, and the question is asked if it is due.
                        long dur = player.getDuration();
                        if (!now.live && dur > 0 && dur != C.TIME_UNSET && player.getCurrentPosition() > dur * 0.93) {
                            remember();
                            player.pause();
                            endOrAsk();
                        } else finish();
                    }
                }
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                // A separate Play or Pause key (a TV remote over HDMI, a voice command) does only what it says:
                // Pause never starts a paused film, and neither opens the channel list.
                if (!first) return true;
                boolean play = key == KeyEvent.KEYCODE_MEDIA_PLAY;
                if (play && status.getVisibility() == View.VISIBLE && status.getText().toString().contains("try again")) {
                    retries = 0;
                    triedAlt = false;
                    open(now.url);
                    return true;
                }
                if (scrubbing) commitScrub();
                if (play && playAfterEnd()) return true;
                if (play) player.play();
                else player.pause();
                showControls(true);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                if (!first) return true;
                // OK: first the next-episode card (above), then the prompt line, then play and pause.
                if (skipLine != null && skipLine.getVisibility() == View.VISIBLE && skips != null
                        && (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER)) {
                    String what = skipLine.getText().toString();
                    skipLine.setVisibility(View.GONE);
                    if (what.toLowerCase(java.util.Locale.ROOT).contains("next episode") && !stopAfter && index + 1 < queue.size()) {
                        long dur = player.getDuration();          // this one counts as watched to its end
                        if (dur > 0 && dur != C.TIME_UNSET) {
                            IptvStore.mark(this, now.key, now.itemKey, now.title, now.sub, now.icon, dur, dur);
                            markUpNext();          // as at the end: leaving the next one at once keeps the series going
                        }
                        play(index + 1);
                        return true;
                    }
                    long to = Skips.skipTo(skips, player.getCurrentPosition());
                    skipFrom = -1;                 // a scrub after this is its own, not part of the part just skipped
                    if (to > 0) {
                        started = false;
                        player.seekTo(to);
                        flash(what.toLowerCase(java.util.Locale.ROOT).contains("recap") ? "Recap skipped" : "Intro skipped");
                    }
                    return true;
                }
                if (offering()) {
                    showBackups();
                } else if (status.getVisibility() == View.VISIBLE && status.getText().toString().contains("try again")) {
                    retries = 0;
                    triedAlt = false;
                    open(now.url);
                } else if (scrubbing) {
                    commitScrub();
                } else if (now.live && !now.catchup && key != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                    showChannels();
                } else if (!playAfterEnd()) {
                    if (player.isPlaying()) player.pause();
                    else player.play();
                    showControls(true);
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
            case KeyEvent.KEYCODE_MEDIA_REWIND:
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                if (!down) return true;
                boolean back = key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_MEDIA_REWIND;
                if (now.live && !now.catchup) {
                    if (first && back) previousChannel();
                    return true;
                }
                if (now.catchup && first && (player.getDuration() <= 0 || player.getDuration() == C.TIME_UNSET)) {
                    flash("This programme can't be moved through");     // the provider sent it without a length
                    return true;
                }
                scrub(back ? -1 : 1, e.getRepeatCount(), key == KeyEvent.KEYCODE_DPAD_LEFT || key == KeyEvent.KEYCODE_DPAD_RIGHT ? 5 : 30);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_CHANNEL_UP:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
                if (games != null && now.live && (key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_DPAD_DOWN)) {
                    if (down) flipGame(key == KeyEvent.KEYCODE_DPAD_UP ? -1 : 1);
                    return true;
                }
                if (!first) return true;
                if (now.live && queue.size() < 2) {
                    flash("No other channels in this list");      // not the same stream opened again
                } else if (now.live) {
                    boolean up = key == KeyEvent.KEYCODE_DPAD_UP || key == KeyEvent.KEYCODE_CHANNEL_UP;
                    play((index + (up ? -1 : 1) + queue.size()) % queue.size());
                } else if (key == KeyEvent.KEYCODE_DPAD_DOWN) {
                    showSheet();
                } else {
                    showControls(true);
                }
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (first) showSheet();
                return true;
            default:
                return super.dispatchKeyEvent(e);
        }
    }

    /** Play, Pause and Play/Pause work with a sheet or the channel list open too (they only move the player). */
    private boolean mediaKey(int key, boolean first) {
        if (key != KeyEvent.KEYCODE_MEDIA_PLAY && key != KeyEvent.KEYCODE_MEDIA_PAUSE && key != KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) return false;
        if (first && player != null) {
            if (key != KeyEvent.KEYCODE_MEDIA_PAUSE && playAfterEnd()) return true;
            if (key == KeyEvent.KEYCODE_MEDIA_PLAY) player.play();
            else if (key == KeyEvent.KEYCODE_MEDIA_PAUSE) player.pause();
            else if (player.isPlaying()) player.pause();
            else player.play();
        }
        return true;
    }

    private int typed;
    private final Runnable tune = () -> {
        int[] nums = new int[queue.size()];
        for (int i = 0; i < nums.length; i++) nums[i] = queue.get(i).live ? queue.get(i).num : -1;
        int at = IptvStore.channelAt(nums, typed), asked = typed;
        typed = 0;
        if (at >= 0) play(at);
        else flash("No channel " + asked + " in this list");
    };

    private boolean hasKey(String key) {
        for (Entry e : queue) if (e.key.equals(key)) return true;
        return false;
    }

    /**
     * OK or Play on a title that has ended (the next-episode card was stopped, or a programme from the start is
     * over): the player.play() of a finished title does nothing, so the next episode is offered again, or it starts
     * over. False when the title has not ended.
     */
    private boolean playAfterEnd() {
        if (player == null || now == null || player.getPlaybackState() != Player.STATE_ENDED || (now.live && !now.catchup)) return false;
        if (!now.live && !stopAfter && index + 1 < queue.size()) {
            if (sheet != null || channels != null) closePanels();
            offerNext();
        } else {
            say("");
            started = false;
            player.seekTo(0);
            player.play();
            showControls(true);
        }
        return true;
    }

    private void previousChannel() {
        // The channel just before this one, however briefly watched; the kept last channel when there is none yet.
        String key = prevLive != null && !prevLive.equals(now.key) && hasKey(prevLive) ? prevLive : IptvStore.lastChannel(this, now.key);
        for (int i = 0; key != null && i < queue.size(); i++) {
            if (queue.get(i).key.equals(key)) {
                play(i);
                return;
            }
        }
        flash("No previous channel in this list");
    }

    // ---- the options sheet and the channel list ----------------------------------------------------------

    /**
     * The sheet drawn again a moment after an audio or subtitle choice, once the new tracks are in place. Only
     * while it is still open: Back, the next episode or leaving in that moment closes it for good.
     */
    private final Runnable resheet = () -> {
        if (sheet != null) showSheet();
    };

    private void closePanels() {
        main.removeCallbacks(resheet);
        for (final LinearLayout p : new LinearLayout[]{sheet, channels}) {
            if (p == null) continue;
            p.animate().translationX(p == sheet ? px(380) : -px(380)).alpha(0f).setDuration(200).withEndAction(() -> root.removeView(p)).start();
        }
        sheet = null;
        channels = null;
        channelRows.clear();
        showControls(true);
        sayOffer();                    // Back out of the list of backups: the question stands again
    }

    private LinearLayout panel(boolean right, String heading) {
        LinearLayout p = PlayerPanels.panel(this, heading);
        // As tall as what it lists (up to the screen): two favourite channels were a tall, mostly empty panel.
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(360), -2, (right ? Gravity.END : Gravity.START) | Gravity.TOP);
        lp.setMargins(px(24), px(24), px(24), px(24));
        root.addView(p, lp);
        p.setTranslationX(right ? px(380) : -px(380));
        p.animate().translationX(0f).setDuration(260).setInterpolator(new android.view.animation.DecelerateInterpolator(2f)).start();
        main.removeCallbacks(hide);
        main.removeCallbacks(resheet);               // another panel now: a pending redraw of the old sheet must not cover it
        return p;
    }

    private LinearLayout listIn(LinearLayout p) {
        return PlayerPanels.listIn(p);
    }

    private void label(LinearLayout body, String s) {
        PlayerPanels.label(body, s);
    }

    private View row(LinearLayout body, String name, boolean chosen, final Runnable pick) {
        return PlayerPanels.row(body, name, chosen, pick);
    }

    /** Audio, subtitles, picture, speed, timer: everything about how this is playing, in one sheet. */
    private void showSheet() {
        // Each row has a fixed name (its tag): the words can repeat ("Off", "Normal") or change with the choice.
        final Object was = sheet != null && sheet.findFocus() != null ? sheet.findFocus().getTag() : null;
        final boolean redrawn = sheet != null && sheet.findFocus() != null;     // drawn again in place, no slide
        if (sheet != null) root.removeView(sheet);
        channels = null;
        sheet = panel(true, "Options");
        if (redrawn) sheet.setTranslationX(0f);
        LinearLayout body = listIn(sheet);
        View first = null, again = null;
        Tracks tracks = player.getCurrentTracks();
        // A live channel can be made a favourite from here, without going back to the list.
        if (now.live) {
            label(body, "CHANNEL");
            final boolean fav = IptvStore.favourite(this, now.key);
            tag("fav", row(body, fav ? "★  Favourite" : "☆  Add to favourites", fav, () -> {
                boolean on = IptvStore.toggleFavourite(this, now.key);
                flash(now.title + (on ? " added to favourites" : " removed from favourites"));
                showSheet();
            }));
            // The Live TV Guide over the player (the player stops as it leaves: the account plays one stream).
            tag("guide", row(body, "Guide", false, () -> GuideActivity.open(this, null, null, null)));
            final boolean home = HomeChannels.has(this, now.key);
            tag("home", row(body, home ? "On the home screen" : "Add to the home screen", home, () -> {
                boolean on = HomeChannels.toggle(this, now.key, now.title, now.icon);
                flash(HomeChannels.shortName(now.title) + (on ? " is on the home screen now" : " taken off the home screen"));
                showSheet();
            }));
        }

        // Opened while the stream is still loading: its sound and subtitles are not known yet ("no subtitles" would
        // be wrong). The sheet is drawn again when they arrive (onTracksChanged).
        if (tracks.isEmpty()) {
            label(body, "AUDIO AND SUBTITLES");
            TextView wait = text("Loading tracks…", 12, 0x99FFFFFF);
            wait.setPadding(px(14), px(4), 0, 0);
            body.addView(wait);
        }
        for (final int type : tracks.isEmpty() ? new int[0] : new int[]{C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_TEXT}) {
            boolean text = type == C.TRACK_TYPE_TEXT, any = false, anySelected = false;
            List<Object[]> found = new ArrayList<>();
            for (Tracks.Group g : tracks.getGroups()) {
                if (g.getType() != type) continue;
                for (int i = 0; i < g.length; i++) {
                    if (!listable(g, i, type)) continue;
                    found.add(new Object[]{g, i});
                    if (g.isTrackSelected(i)) anySelected = true;
                }
            }
            if (found.isEmpty() && !text) continue;
            label(body, text ? "SUBTITLES" : "AUDIO");
            if (text) {
                final boolean off = !anySelected;
                View v = tag("sub:off", row(body, "Off", off, () -> {
                    player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build());
                    keepChoice(C.TRACK_TYPE_TEXT, "", -1);
                    subtitles.setText("");
                    main.postDelayed(resheet, 250);
                }));
                if (first == null) first = v;
                if (found.isEmpty()) {
                    TextView none = text("This stream carries no subtitles.", 12, 0x99FFFFFF);
                    none.setPadding(px(14), px(4), 0, 0);
                    body.addView(none);
                }
                // Films and episodes: subtitles from OpenSubtitles. One found before is already among the tracks; the
                // row stays so a wrong one can be replaced.
                if (!now.live) tag("sub:find", row(body, (OpenSubs.saved(this, now.key) != null ? "Find other subtitles" : "Find subtitles")
                        + "   \u00B7   OpenSubtitles", false, this::findSubtitles));
            }
            int n = 0;
            for (final Object[] f : found) {
                final Tracks.Group g = (Tracks.Group) f[0];
                final int i = (Integer) f[1];
                final int place = n;
                View v = tag((text ? "sub:" : "audio:") + place, row(body, trackName(g.getTrackFormat(i), ++n, text), g.isTrackSelected(i), () -> {
                    keepChoice(type, langOf(g.getTrackFormat(i)), place);
                    player.setTrackSelectionParameters(player.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(type, false)
                            .setOverrideForType(new TrackSelectionOverride(g.getMediaTrackGroup(), i)).build());
                    main.postDelayed(resheet, 250);
                }));
                if (first == null) first = v;
                any = true;
            }
            if (text && !found.isEmpty()) {
                final String[] sizes = {"Small", "Medium", "Large"};
                tag("sub:size", row(body, "Size   ·   " + sizes[subSize], false, () -> {
                    subSize = (subSize + 1) % 3;
                    subtitles.setTextSize(TypedValue.COMPLEX_UNIT_SP, SUB_SP[subSize]);
                    saveLook();
                    showSheet();
                }));
                // Left / Right on this row move the subtitles later or earlier (see dispatchKeyEvent); OK puts them back.
                tag("sub:delay", row(body, delayName(), false, () -> {
                    if (subDelay.get() == 0) {
                        flash("Left / Right: subtitles earlier or later");
                        return;
                    }
                    subDelay.set(0);
                    saveLook();
                    showSheet();
                    flash("Subtitle timing back to normal");
                }));
            }
        }
        // Sound: a few shapes of the stick's own equaliser, and a boost for quiet streams.
        label(body, "SOUND");
        for (int i = 0; i < SOUNDS.length; i++) {
            final int at = i;
            tag("sound:" + i, row(body, SOUNDS[i], sound == i, () -> {
                setSound(at);
                showSheet();
            }));
        }
        // Picture types: drawn through the GPU, only for ordinary pictures up to 1080p (HDR and 4K go to the TV as sent).
        label(body, "PICTURE   ·   DYNAMIC SUGGESTED");
        if (pictureBroken || Boolean.FALSE.equals(PictureView.usable())) {
            TextView note = text("Picture types aren't available on this TV", 12, 0x99FFFFFF);
            note.setPadding(px(14), px(4), px(14), 0);
            body.addView(note);
        } else if (!PictureMode.allowed(videoW, videoH, videoTransfer, videoMime, videoDepth)) {
            TextView note = text("Not for HDR or 4K: the TV's own picture settings apply", 12, 0x99FFFFFF);
            note.setPadding(px(14), px(4), px(14), 0);
            body.addView(note);
        } else {
            for (int i = 0; i < PictureMode.NAMES.length; i++) {
                final int m = i;
                tag("look:" + i, row(body, PictureMode.NAMES[i], picture == i, () -> {
                    choosePicture(m);
                    showSheet();
                }));
            }
        }
        label(body, "PICTURE SIZE");
        final String[] shapes = {"Fit the screen", "Fill the screen", "Stretch"};
        for (int i = 0; i < shapes.length; i++) {
            final int a = i;
            View v = tag("picture:" + i, row(body, shapes[i], aspect == i, () -> {
                aspect = a;
                fit();
                showSheet();
            }));
            if (first == null) first = v;
        }
        if (!now.live) {
            label(body, "SPEED");
            final float[] speeds = {0.75f, 1f, 1.25f, 1.5f};
            for (final float s : speeds) {
                tag("speed:" + s, row(body, s == 1f ? "Normal" : s + "×", speed == s, () -> {
                    speed = s;
                    player.setPlaybackSpeed(s);
                    showSheet();
                }));
            }
        }
        label(body, "TIMER");
        final int[] mins = {0, 30, 60, 90};
        // The app's own sleep timer (it also pauses, and puts the TV to sleep), the same one as the top bar's.
        final int left = SleepTimer.minutesLeft();
        for (final int m : mins) {
            tag("timer:" + m, row(body, m == 0 ? "Off" : "Sleep in " + m + " minutes", m == 0 ? left == 0 && !stopAfter : left > m - 30 && left <= m, () -> {
                SleepTimer.set(this, m);
                if (m == 0) stopAfter = false;
                showSheet();
            }));
        }
        if (!now.live) {
            tag("stopafter", row(body, index + 1 < queue.size() ? "Stop after this episode" : "Stop at the end", stopAfter, () -> {
                stopAfter = !stopAfter;
                showSheet();
            }));
            // The last episode still has the one before it.
            if (index + 1 < queue.size() || index > 0) label(body, "EPISODES");
            if (index + 1 < queue.size()) {
                row(body, "Next   ·   " + queue.get(index + 1).sub, false, () -> {
                    remember();
                    closePanels();
                    play(index + 1);
                });
            }
            if (index > 0) row(body, "Previous   ·   " + queue.get(index - 1).sub, false, () -> {
                remember();
                closePanels();
                play(index - 1);
            });
            row(body, "Start from the beginning", false, () -> {
                started = false;
                stuckFor = steadyFor = 0;
                player.seekTo(0);
                closePanels();
            });
            // Other copies of this film (languages, qualities): another one plays from the same place.
            if (versions != null && versions.size() > 1) {
                label(body, "VERSION");
                for (final Xtream.Item v : versions) {
                    final boolean here = v.key().equals(now.key);
                    tag("version:" + v.key(), row(body, versionName(v), here, () -> {
                        if (!here) switchVersion(v);
                    }));
                }
            }
            if (keptAny()) {
                label(body, episode() ? "KEPT FOR THIS SERIES" : "KEPT FOR THIS FILM");
                tag("forget", row(body, "Forget audio, subtitle and picture choices", false, () -> {
                    forgetKept();
                    showSheet();
                }));
            }
        }
        // After a choice the sheet is rebuilt: focus returns to the same row.
        if (was != null) {
            for (int i = 0; i < body.getChildCount() && again == null; i++)
                if (was.equals(body.getChildAt(i).getTag())) again = body.getChildAt(i);
        }
        final View focus = again != null ? again : first;
        if (focus != null) focus.requestFocus();
    }

    private String delayName() {
        return "Timing   ·   " + SubDelay.label(subDelay.get()) + "   ‹ ›";
    }

    /** Left (earlier) or Right (later) on the subtitle timing row: the delay moves a quarter second, the row says so. */
    private boolean stepDelay(int key, boolean down) {
        View f = sheet.findFocus();
        if (f == null || !"sub:delay".equals(f.getTag()) || !(f instanceof LinearLayout)) return false;
        if (down) {
            subDelay.set(SubDelay.step(subDelay.get(), key == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1));
            View name = ((LinearLayout) f).getChildAt(0);
            if (name instanceof TextView) ((TextView) name).setText(delayName());
        } else saveLook();                       // let go: the timing is kept for this series (or film)
        return true;
    }

    /** Gives a sheet row its fixed name, so the selector finds it again when the sheet is drawn anew. */
    private static View tag(String name, View row) {
        row.setTag(name);
        return row;
    }

    private static final String[] SOUNDS = {"Normal", "Clear voices", "More bass", "Night: quiet and even", "Louder"};
    private int sound;
    private android.media.audiofx.Equalizer equalizer;
    private android.media.audiofx.LoudnessEnhancer louder;

    /**
     * Shapes the sound with the stick's own audio effects. Each choice sets the equaliser's bands (given here
     * as lift in decibels from the lowest band to the highest) and, where it helps, a loudness boost.
     */
    private void setSound(int which) {
        sound = which;
        applySound(true);
    }

    private void releaseEffects() {
        try {
            if (equalizer != null) equalizer.release();
            if (louder != null) louder.release();
        } catch (Throwable ignored) {
        }
        equalizer = null;
        louder = null;
    }

    /**
     * Puts the chosen sound on the player's audio as it is now. Android makes a new audio output after a pause,
     * a seek or a new stream; effects made for the old one can stop working there, or silence it, so they are
     * made again for each new output. Normal has no effects at all (not effects switched off).
     */
    private void applySound(boolean say) {
        releaseEffects();
        if (sound == 0 || player == null) return;
        int session = player.getAudioSessionId();
        if (session == C.AUDIO_SESSION_ID_UNSET) return;          // never the whole stick's output (session 0)
        try {
            equalizer = new android.media.audiofx.Equalizer(0, session);
            louder = new android.media.audiofx.LoudnessEnhancer(session);
            final int which = sound;
            float[][] shapes = {{0, 0, 0, 0, 0}, {-2, 0, 3, 4, 2}, {5, 3, 0, 0, 0}, {-3, 0, 2, 2, -1}, {0, 0, 0, 0, 0}};
            int[] boost = {0, 300, 0, 600, 900};                      // hundredths of a decibel
            short bands = equalizer.getNumberOfBands();
            short[] range = equalizer.getBandLevelRange();
            for (short b = 0; b < bands; b++) {
                float lift = shapes[which][Math.min(4, Math.round(b * 4f / Math.max(1, bands - 1)))];
                equalizer.setBandLevel(b, (short) Math.max(range[0], Math.min(range[1], lift * 100)));
            }
            equalizer.setEnabled(which != 0 && which != 4);
            louder.setTargetGain(boost[which]);
            louder.setEnabled(boost[which] > 0);
        } catch (Throwable e) {
            Log.w(TAG, "sound effects not available: " + e.getClass().getSimpleName());
            releaseEffects();
            if (say) {                           // chosen just now: say so, and fall back to Normal
                flash("This stick does not allow sound effects for this stream");
                sound = 0;
            }
        }
    }

    private static String trackName(Format f, int n, boolean text) {
        String lang = f.language == null || f.language.equals("und") ? "" : new Locale(f.language).getDisplayLanguage(Locale.US);
        String label = f.label == null ? "" : f.label;
        String name = !label.isEmpty() ? label + (lang.isEmpty() || label.toLowerCase(Locale.US).contains(lang.toLowerCase(Locale.US)) ? "" : "   ·   " + lang)
                : !lang.isEmpty() ? lang : (text ? "Subtitles " : "Track ") + n;
        if (!text && f.channelCount > 0) name += "   ·   " + (f.channelCount >= 6 ? "surround" : f.channelCount == 2 ? "stereo" : f.channelCount + " ch");
        return name;
    }

    /** Live TV: the channels of this list over the left of the picture; OK tunes, without leaving the stream. */
    private void showChannels() {
        sheet = null;
        channels = panel(false, "Channels");
        LinearLayout body = listIn(channels);
        View here = null;
        channelRows.clear();
        for (int i = 0; i < queue.size(); i++) {
            final int at = i;
            Entry e = queue.get(i);
            View v = row(body, e.sub.replace("Channel ", "") + "    " + e.title, i == index, () -> {
                closePanels();
                if (at != index) play(at);
            });
            channelRows.add(v);
            if (i == index) here = v;
        }
        final View focus = here;
        if (focus != null) focus.post(focus::requestFocus);
        fillChannelGuide(new ArrayList<>(channelRows), new ArrayList<>(queue));
    }

    /** The channel list's rows, in order, so Up and Down can step by place (see dispatchKeyEvent). */
    private final List<View> channelRows = new ArrayList<>();

    /**
     * One row up or down the channel list, staying put at either end. The ScrollView brings a newly focused row
     * into view itself (requestChildFocus), however far down the list it is.
     */
    private void moveChannel(int by) {
        if (channels == null || channelRows.isEmpty()) return;
        int at = channelRows.indexOf(channels.findFocus());
        int to = at < 0 ? Math.max(0, Math.min(channelRows.size() - 1, index)) : IptvStore.stepRow(at, by, channelRows.size());
        if (to != at) channelRows.get(to).requestFocus();
    }

    // ---- coming and going ------------------------------------------------------------------------------

    /** The player on screen right now, for the sleep timer. Main thread only. */
    private static IptvPlayer front;
    /** True when leaving paused a picture that was playing: coming straight back starts it again. */
    private boolean pausedByLeaving;

    /** A sheet or list is open (options, channels, backup options): OK there picks a row, not a reminder's channel. */
    @Override
    public boolean choosing() {
        return sheet != null || channels != null;
    }

    /** The channel or title playing ("0:123"), "" for none: a reminder for it says nothing. */
    String playingKey() {
        return now == null ? "" : now.key;
    }

    /** The sleep timer has run out: stop the picture if this player is the one showing. */
    static void pauseForSleep() {
        IptvPlayer p = front;
        if (p == null || p.player == null) return;
        p.pausedByLeaving = false;
        p.remember();
        p.player.pause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        front = this;
        Reminders.inFront(this);
        // Back from something that only covered the player (the voice overlay, a system box): carry on.
        if (pausedByLeaving && player != null) player.play();
        pausedByLeaving = false;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (front == this) front = null;
        Reminders.gone(this);
        remember();
        if (player != null) {
            pausedByLeaving = player.getPlayWhenReady();
            player.pause();
        }
    }

    /** The screensaver (a dream) is on, from the system's own word. */
    private boolean dreaming, listening;
    private boolean stopped;
    private final android.content.BroadcastReceiver screenWatch = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            String what = i.getAction();
            if (Intent.ACTION_SCREEN_ON.equals(what)) {
                // Awake again: if something else came up in front (the home screen), this kept player goes after all.
                if (stopped) {
                    main.removeCallbacks(leaveIfGone);
                    main.postDelayed(leaveIfGone, 1500);
                }
                return;
            }
            dreaming = Intent.ACTION_DREAMING_STARTED.equals(what);
            if (!dreaming && stopped) {          // the screensaver ended without the player coming back (or the TV slept)
                main.removeCallbacks(leaveIfGone);
                main.postDelayed(leaveIfGone, 1500);
            }
        }
    };

    /** Stopped and still not back a moment later, for a reason other than the screensaver or the screen going off. */
    private final Runnable leaveIfGone = () -> {
        if (!stopped || isFinishing()) return;
        android.os.PowerManager pm = (android.os.PowerManager) getSystemService(POWER_SERVICE);
        if (dreaming || (pm != null && !pm.isInteractive())) {
            pausedByLeaving = false;             // it was paused (or the TV went off): it waits, paused, for the viewer
            return;
        }
        finish();
    };

    @Override
    protected void onStart() {
        super.onStart();
        stopped = false;
        main.removeCallbacks(leaveIfGone);
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Leaving the player (Home, another app) ends it: nothing keeps streaming in the background. The screensaver
        // over a paused picture, or the screen going off, is not leaving: waking finds it where it was, paused. The
        // system's word on which it was can come just after this, so it is read a moment later (onPause paused it).
        stopped = true;
        main.removeCallbacks(leaveIfGone);
        main.postDelayed(leaveIfGone, 1200);
    }

    @Override
    protected void onDestroy() {
        UiAudit.detach(this);
        if (listening) {
            listening = false;
            try {
                unregisterReceiver(screenWatch);
            } catch (Exception ignored) {
            }
        }
        main.removeCallbacksAndMessages(null);
        wantFrame = -1;
        thumbs.execute(() -> {
            try {
                if (frames != null) frames.release();
            } catch (Throwable ignored) {
            }
            frames = null;
        });
        thumbs.shutdown();
        releaseEffects();
        if (look != null) {
            try {
                look.release();
            } catch (Throwable ignored) {
            }
            look = null;
        }
        if (player != null) {
            player.removeListener(this);
            player.release();
            player = null;
        }
        super.onDestroy();
    }
}
