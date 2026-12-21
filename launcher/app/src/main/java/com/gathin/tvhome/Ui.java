package com.gathin.tvhome;

/**
 * The design rules this launcher follows, in one place. See launcher/DESIGN.md for the reasoning.
 *
 * Colour: Apple's system colours in their dark-appearance values, used sparingly. Symbols are white on glass.
 * Colour means one thing: a control is on (its symbol and a little light in its glass), or it has focus (light
 * in the glass). Each colour has one meaning. No coloured badges.
 * Shape: one corner proportion everywhere. A shape that contains another uses the inner radius plus the gap
 * between them, so nested corners stay parallel.
 * Focus: light inside the glass, a lit rim and a slight growth. Never a white fill.
 */
final class Ui {
    private Ui() {
    }

    // Apple system colours, dark appearance.
    static final int RED = 0xFFFF453A, ORANGE = 0xFFFF9F0A, YELLOW = 0xFFFFD60A, GREEN = 0xFF30D158,
            MINT = 0xFF63E6E2, TEAL = 0xFF40C8E0, CYAN = 0xFF64D2FF, BLUE = 0xFF0A84FF, INDIGO = 0xFF5E5CE6,
            PURPLE = 0xFFBF5AF2, PINK = 0xFFFF375F, GREY = 0xFF8E8E93;

    // What each colour means here.
    static final int SLEEP = INDIGO;        // rest, time
    static final int NIGHT = ORANGE;        // warmth (as Night Shift)
    static final int QUIET = PURPLE;        // focus, do not disturb
    static final int WALLPAPER = TEAL;      // appearance
    static final int EDIT = BLUE;           // the home screen itself; also the default focus light
    static final int UTILITIES = GREY;      // general, system
    /** The colour of focus light. Set from the chosen theme when the home screen starts. */
    static int FOCUS = BLUE;

    // Corner radii in dp. Tiles are 14; a container adds its padding to stay concentric.
    static final float TILE = 14, CARD = 13, MODULE = 24, TRAY = 27;

    // Motion in milliseconds.
    /** The three durations (UPDATE-PROMPT 3.4): a selection changing, something fading into its place, something moving. */
    static final int FOCUS_MS = 140, REVEAL_MS = 220, MOVE_MS = 260, SLIDE_IN_MS = 320, SLIDE_OUT_MS = 240;
    /** A whole page sliding in: a little longer, on the eased curve below, so it reads as one calm movement. */
    static final int PAGE_IN_MS = 440, PAGE_OUT_MS = 340;

    /** Apple's sheet curve: leaves quickly, settles slowly, never overshoots. One shared instance (they hold no state). */
    static final android.view.animation.Interpolator EASE = new android.view.animation.PathInterpolator(0.32f, 0.72f, 0f, 1f);
    private static final android.view.animation.Interpolator EASE_OUT = new android.view.animation.PathInterpolator(0.4f, 0f, 0.8f, 0.6f);

    static android.view.animation.Interpolator ease() {
        return EASE;
    }

    /** For leaving: starts gently, then goes, so a page does not snap off the screen. */
    static android.view.animation.Interpolator easeOut() {
        return EASE_OUT;
    }

    /** Slides a freshly built page in, on a hardware layer. */
    static void slideIn(final android.view.View v, float fromX, final int ms, final Runnable end) {
        slideIn(v, fromX, ms, end, true);
    }

    /**
     * Slides a freshly built page in from `fromX` to its place. The page is drawn once off-screen first, and the
     * movement starts just after: the costly first drawing no longer eats the start of the slide, which
     * showed as a jump (the page appeared already a third of the way in). The slide is started right there (with
     * a 16 ms delay) rather than posted for later: if the page is closed or swapped before it starts, that
     * newer animation replaces this one, instead of this one starting afterwards and undoing the close (which
     * left the page stuck on screen). `layer` false skips the hardware layer, for a page whose glass redraws
     * every frame anyway.
     */
    static void slideIn(final android.view.View v, float fromX, final int ms, final Runnable end, final boolean layer) {
        v.setTranslationX(fromX);
        if (layer) v.setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null);
        v.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                android.view.ViewTreeObserver o = v.getViewTreeObserver();
                if (o.isAlive()) o.removeOnPreDrawListener(this);
                if (!v.isAttachedToWindow()) {
                    if (layer) v.setLayerType(android.view.View.LAYER_TYPE_NONE, null);
                    return true;
                }
                v.animate().translationX(0f).setStartDelay(16).setDuration(ms).setInterpolator(EASE)
                        .withEndAction(() -> {
                            if (layer) v.setLayerType(android.view.View.LAYER_TYPE_NONE, null);
                            if (end != null) end.run();
                        }).start();
                return true;
            }
        });
    }

    // ---- the selected look: white, with dark words ------------------------------------------------------------

    /** Words on a selected (white) thing, and the quieter words beside them. */
    static final int INK = 0xFF16161A, INK_SOFT = 0xA616161A;

    /** The white background of whatever is selected. Being its own class lets the rule and the checker find it. */
    static final class Lit extends android.graphics.drawable.GradientDrawable {
        Lit(float radiusPx) {
            super(Orientation.TOP_BOTTOM, new int[]{0xFFFFFFFF, 0xFFE6E6EC});
            setCornerRadius(radiusPx);
        }
    }

    /** How light a colour looks, 0 (black) to 1 (white). */
    static float light(int c) {
        return (0.299f * (c >> 16 & 0xff) + 0.587f * (c >> 8 & 0xff) + 0.114f * (c & 0xff)) / 255f;
    }

    /** True when words of this colour can be read on the white of a selected thing. */
    static boolean readsOnWhite(int c) {
        return (c >>> 24) >= 0x90 && light(c) < 0.42f;
    }

    /**
     * The colour words take on a selected (white) thing: near-black for white and grey words (softer for words
     * that were quiet), and a deep shade of its own colour for coloured words (a score, a filter that is on).
     */
    static int inkOf(int c) {
        if (readsOnWhite(c)) return c;
        int r = c >> 16 & 0xff, g = c >> 8 & 0xff, b = c & 0xff;
        int max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b));
        if (max - min < 48) return (c >>> 24) < 0xD0 ? INK_SOFT : INK;        // white or grey
        float k = 0.55f;
        int out = 0xFF000000 | (int) (r * k) << 16 | (int) (g * k) << 8 | (int) (b * k);
        while (light(out) >= 0.42f) {
            out = 0xFF000000 | (int) ((out >> 16 & 0xff) * 0.85f) << 16 | (int) ((out >> 8 & 0xff) * 0.85f) << 8 | (int) ((out & 0xff) * 0.85f);
        }
        return out;
    }

    /** A coloured run of words (a score) that turns to its deep shade while it sits on a selected thing. */
    static final class Tint extends android.text.style.CharacterStyle implements android.text.style.UpdateAppearance {
        final int colour;
        boolean onWhite;

        Tint(int colour) {
            this.colour = colour;
        }

        @Override
        public void updateDrawState(android.text.TextPaint tp) {
            tp.setColor(onWhite ? inkOf(colour) : colour);
        }
    }

    // ---- the rule for the selected look, shared by the home screen and IPTV -----------------------------------

    /** Everything that has been given the white background and not yet been seen without it. */
    private static final java.util.ArrayList<android.view.View> litNow = new java.util.ArrayList<>();

    /**
     * The selected look: white, with dark words. Every view given it is remembered; before each frame (keepInk,
     * from each activity's pre-draw) each one still wearing it has its words, marks and scores made dark, whatever
     * coloured them and whenever, and each one that lost it gets its own colours back.
     */
    static Lit select(android.view.View v, float radiusPx) {
        Lit g = new Lit(radiusPx);
        ink(v);
        if (!litNow.contains(v)) litNow.add(v);
        return g;
    }

    /** Views whose background switches itself with focus (a state list holding the white look): checked every frame. */
    private static final java.util.ArrayList<java.lang.ref.WeakReference<android.view.View>> switching = new java.util.ArrayList<>();

    /** For a view whose background is a state list with the white look in its focused state (the home screen's top pills). */
    static void watch(android.view.View v) {
        switching.add(new java.lang.ref.WeakReference<>(v));
    }

    static void keepInk() {
        for (int i = switching.size() - 1; i >= 0; i--) {
            android.view.View v = switching.get(i).get();
            if (v == null) {
                switching.remove(i);
                continue;
            }
            android.graphics.drawable.Drawable bg = v.getBackground();
            if (bg != null && bg.getCurrent() instanceof Lit) ink(v);
            else calm(v);
        }
        for (int i = litNow.size() - 1; i >= 0; i--) {
            android.view.View v = litNow.get(i);
            // Selected before it is on screen (a page that picks its first button while it is being built): it
            // keeps its dark words and stays watched until it is shown, instead of going back to white on white.
            if (!v.isAttachedToWindow() && v.isFocused() && v.getBackground() instanceof Lit) continue;
            if (v.isAttachedToWindow() && v.getBackground() instanceof Lit) ink(v);
            else {
                calm(v);
                litNow.remove(i);
            }
        }
    }

    /** A drawn mark (not a photo or artwork), which turns dark on white. */
    private static boolean mark(android.graphics.drawable.Drawable d) {
        return d instanceof Glyph || d instanceof android.graphics.drawable.VectorDrawable;
    }

    static void ink(android.view.View v) {
        if (v instanceof android.widget.EditText) return;              // a box being typed in keeps its own look
        if (v instanceof android.widget.TextView) {
            android.widget.TextView t = (android.widget.TextView) v;
            int now = t.getCurrentTextColor();
            if (!readsOnWhite(now)) {
                t.setTag(R.id.icon, now);
                t.setTextColor(inkOf(now));
            }
            // Once only (the tag says it is done): colouring a mark asks for a redraw, and this runs before every frame.
            if (t.getTag(R.id.shine) == null) {
                boolean any = false;
                for (android.graphics.drawable.Drawable d : t.getCompoundDrawables()) {
                    if (d == null) continue;
                    d.setColorFilter(INK, android.graphics.PorterDuff.Mode.SRC_IN);
                    any = true;
                }
                if (any) t.setTag(R.id.shine, Boolean.TRUE);
            }
            tints(t, true);
        } else if (v instanceof Line) {
            ((Line) v).setDark(true);
        } else if (v instanceof android.widget.ImageView) {
            android.widget.ImageView im = (android.widget.ImageView) v;
            if (mark(im.getDrawable()) && im.getTag(R.id.shine) == null) {
                im.setColorFilter(INK, android.graphics.PorterDuff.Mode.SRC_IN);
                im.setTag(R.id.shine, Boolean.TRUE);
            }
        } else if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) ink(g.getChildAt(i));
        }
    }

    private static void tints(android.widget.TextView t, boolean onWhite) {
        if (!(t.getText() instanceof android.text.Spanned)) return;
        android.text.Spanned sp = (android.text.Spanned) t.getText();
        boolean changed = false;
        for (Tint x : sp.getSpans(0, sp.length(), Tint.class)) {
            if (x.onWhite != onWhite) {
                x.onWhite = onWhite;
                changed = true;
            }
        }
        if (changed) t.invalidate();
    }

    static void calm(android.view.View v) {
        if (v instanceof android.widget.TextView) {
            android.widget.TextView t = (android.widget.TextView) v;
            Object was = t.getTag(R.id.icon);
            if (was instanceof Integer) {
                int now = t.getCurrentTextColor();
                if (now == inkOf((Integer) was) || now == INK || now == INK_SOFT) t.setTextColor((Integer) was);
                t.setTag(R.id.icon, null);
            }
            if (t.getTag(R.id.shine) != null) {
                for (android.graphics.drawable.Drawable d : t.getCompoundDrawables()) if (d != null) d.clearColorFilter();
                t.setTag(R.id.shine, null);
            }
            tints(t, false);
        } else if (v instanceof Line) {
            ((Line) v).setDark(false);
        } else if (v instanceof android.widget.ImageView) {
            if (v.getTag(R.id.shine) != null) {
                ((android.widget.ImageView) v).clearColorFilter();
                v.setTag(R.id.shine, null);
            }
        } else if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) calm(g.getChildAt(i));
        }
    }

    // ---- one shared worker for the screens' background jobs ---------------------------------------------------

    /**
     * Background jobs (lookups, pictures, lists) run on a small set of reused, low-priority threads instead of a
     * new thread each time: fewer threads alive at once on this stick, and none competing with the screen.
     * At most WORKERS at once (the pool had no limit: a news page started two dozen picture jobs together on a
     * 4-core stick with 1.5 GB); the rest wait their turn in order. Eight, not four: a few jobs run long (the
     * IPTV score filler, a schedule download), and the pictures must not wait behind them. Idle threads end
     * after half a minute.
     */
    static final int WORKERS = 8;
    private static final java.util.concurrent.ThreadPoolExecutor WORK = new java.util.concurrent.ThreadPoolExecutor(
            WORKERS, WORKERS, 30, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<Runnable>(), r -> {
        Thread t = new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            r.run();
        }, "tvhome-work");
        t.setDaemon(true);
        return t;
    });

    static {
        WORK.allowCoreThreadTimeOut(true);
    }

    /**
     * For what the viewer just pressed and is waiting on (OK on a game, a flip to the next one): two threads of its
     * own, so it never queues behind long background jobs in WORK.
     */
    private static final java.util.concurrent.ThreadPoolExecutor QUICK = new java.util.concurrent.ThreadPoolExecutor(
            2, 2, 30, java.util.concurrent.TimeUnit.SECONDS, new java.util.concurrent.LinkedBlockingQueue<Runnable>(), r -> {
        Thread t = new Thread(r, "tvhome-quick");
        t.setDaemon(true);
        return t;
    });

    static {
        QUICK.allowCoreThreadTimeOut(true);
    }

    static void quick(Runnable job) {
        QUICK.execute(() -> {
            try {
                job.run();
            } catch (Throwable t) {
                android.util.Log.w("Ui", "quick job failed: " + t.getClass().getSimpleName());
            }
        });
    }

    static void work(Runnable job) {
        // A job that throws (a full disk, a database error) is logged and dropped: it must not take the app down.
        WORK.execute(() -> {
            try {
                job.run();
            } catch (Throwable t) {
                android.util.Log.w("Ui", "background job failed: " + t.getClass().getSimpleName());
            }
        });
    }
}
