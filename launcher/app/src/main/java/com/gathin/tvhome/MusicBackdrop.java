package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.TransitionDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * While music plays, Home's wallpaper becomes the song: its cover, large and soft, fills the screen, and in the open
 * middle of Home sit the cover itself, the title, the artist and how far along it is. Nothing here takes the
 * selector: the remote's play/pause works as always, and the Control Center has the buttons. When the music stops the
 * wallpaper comes back.
 */
final class MusicBackdrop extends FrameLayout implements NowPlaying.Listener {
    private final float dp;
    private final ImageView wash, cover;
    private final TextView label, title, artist, album, elapsed, total;
    private final Bar bar;
    private final LinearLayout player;
    private String shownKey = "";
    private Bitmap shownArt;
    private boolean on;

    MusicBackdrop(Context c) {
        super(c);
        dp = getResources().getDisplayMetrics().density;
        setAlpha(0f);
        setVisibility(GONE);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        wash = new ImageView(c);
        wash.setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(wash, new LayoutParams(-1, -1));
        View dim = new View(c);
        dim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x8C000000, 0x59000000, 0x99000000}));
        addView(dim, new LayoutParams(-1, -1));

        player = new LinearLayout(c);
        player.setGravity(Gravity.CENTER_VERTICAL);
        cover = new ImageView(c);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), 12 * dp);
            }
        });
        cover.setClipToOutline(true);
        cover.setElevation(18 * dp);
        player.addView(cover, new LinearLayout.LayoutParams(px(176), px(176)));

        LinearLayout words = new LinearLayout(c);
        words.setOrientation(LinearLayout.VERTICAL);
        label = text(11, 0x99FFFFFF, false);
        label.setLetterSpacing(0.22f);
        title = text(27, 0xFFFFFFFF, true);
        title.setMaxLines(2);
        artist = text(16, 0xDDFFFFFF, false);
        album = text(13, 0x8CFFFFFF, false);
        words.addView(label);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.topMargin = px(6);
        words.addView(title, tl);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, -2);
        al.topMargin = px(2);
        words.addView(artist, al);
        words.addView(album);
        bar = new Bar(c);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, px(4));
        bl.topMargin = px(16);
        words.addView(bar, bl);
        LinearLayout times = new LinearLayout(c);
        elapsed = text(11, 0x99FFFFFF, false);
        total = text(11, 0x99FFFFFF, false);
        total.setGravity(Gravity.END);
        times.addView(elapsed, new LinearLayout.LayoutParams(0, -2, 1f));
        times.addView(total, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-1, -2);
        ml.topMargin = px(5);
        words.addView(times, ml);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(px(330), -2);
        wl.setMarginStart(px(26));
        player.addView(words, wl);

        // In the open middle of Home: under the clock, above the dock's names, clear of the edge buttons.
        LayoutParams pl = new LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        pl.topMargin = px(146);
        addView(player, pl);
    }

    private int px(float v) {
        return Math.round(v * dp);
    }

    private TextView text(float sp, int color, boolean bold) {
        TextView t = new TextView(getContext());
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setSingleLine(!bold);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        t.setShadowLayer(8f, 0f, 1f, 0x66000000);
        return t;
    }

    @Override
    public void changed(NowPlaying.Song s) {
        boolean show = s != null;
        if (show) fill(s);
        if (show == on) return;
        on = show;
        animate().cancel();
        if (show) {
            setVisibility(VISIBLE);
            animate().alpha(1f).setDuration(700).setInterpolator(Ui.ease()).start();
            removeCallbacks(tick);
            post(tick);
        } else {
            animate().alpha(0f).setDuration(600).setInterpolator(Ui.ease()).withEndAction(() -> {
                setVisibility(GONE);
                removeCallbacks(tick);
            }).start();
        }
    }

    boolean showing() {
        return on;
    }

    /** Home went behind an app: the time line stops ticking, nobody can see it. */
    void pause() {
        removeCallbacks(tick);
    }

    /** Home is back: the time line ticks again if a song is shown. */
    void resume() {
        removeCallbacks(tick);
        if (on) post(tick);
    }

    private void fill(NowPlaying.Song s) {
        label.setText(("Now playing" + (s.appName.isEmpty() ? "" : "  ·  " + s.appName)).toUpperCase(java.util.Locale.ROOT));
        if (!s.key().equals(shownKey)) {
            shownKey = s.key();
            title.setText(s.title);
            artist.setText(s.artist);
            artist.setVisibility(s.artist.isEmpty() ? GONE : VISIBLE);
            album.setText(s.album);
            album.setVisibility(s.album.isEmpty() || s.album.equals(s.title) ? GONE : VISIBLE);
        }
        if (s.art != shownArt) {
            shownArt = s.art;
            setArt(s.art);
        }
        cover.setAlpha(s.playing ? 1f : 0.7f);
        paintTime(s);
    }

    /** The cover, and the same cover made soft for the whole screen, cross-faded from the last one. */
    private void setArt(Bitmap art) {
        Drawable sharp, soft;
        if (art == null) {
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF2A2340, 0xFF14121C});
            sharp = g;
            soft = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF1E1A2E, 0xFF0B0A10});
        } else {
            sharp = new BitmapDrawable(getResources(), art);
            Bitmap small = Bitmap.createScaledBitmap(art, 48, Math.max(1, 48 * art.getHeight() / Math.max(1, art.getWidth())), true);
            Bitmap blurred = Frost.blur(small, 3, 3);
            BitmapDrawable bd = new BitmapDrawable(getResources(), blurred);
            bd.setFilterBitmap(true);
            soft = bd;
        }
        crossfade(cover, sharp, 450);
        crossfade(wash, soft, 900);
    }

    private static void crossfade(ImageView v, Drawable to, int ms) {
        Drawable from = v.getDrawable();
        if (from instanceof TransitionDrawable) from = ((TransitionDrawable) from).getDrawable(1);
        if (from == null) from = new ColorDrawable(0);
        TransitionDrawable t = new TransitionDrawable(new Drawable[]{from, to});
        t.setCrossFadeEnabled(true);
        v.setImageDrawable(t);
        t.startTransition(ms);
    }

    private void paintTime(NowPlaying.Song s) {
        long pos = s.positionNow();
        boolean known = s.duration > 0;
        bar.setVisibility(known ? VISIBLE : INVISIBLE);
        bar.part = known ? pos / (float) s.duration : 0f;
        bar.invalidate();
        elapsed.setText(known ? NowPlaying.time(pos) : "");
        total.setText(known ? "-" + NowPlaying.time(s.duration - pos) : "");
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            NowPlaying.Song s = NowPlaying.get(getContext()).song();
            if (s != null && on) {
                paintTime(s);
                postDelayed(this, 500);
            }
        }
    };

    @Override
    protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    /** The thin line of how far along the song is. */
    private static final class Bar extends View {
        float part;
        private final Paint back = new Paint(Paint.ANTI_ALIAS_FLAG), front = new Paint(Paint.ANTI_ALIAS_FLAG);

        Bar(Context c) {
            super(c);
            back.setColor(0x40FFFFFF);
            front.setColor(0xEEFFFFFF);
        }

        @Override
        protected void onDraw(Canvas c) {
            float h = getHeight(), r = h / 2f, w = getWidth();
            c.drawRoundRect(0, 0, w, h, r, r, back);
            c.drawRoundRect(0, 0, Math.max(h, w * Math.max(0f, Math.min(1f, part))), h, r, r, front);
        }
    }
}
