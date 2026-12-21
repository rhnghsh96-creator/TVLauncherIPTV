package com.gathin.tvhome;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/**
 * IPTV's Live TV Guide. At the top a details panel for the programme selected (after Apple TV's: the channel and
 * time, the title, its year, score and plot from Encore's catalogue, or a game's crests and league from Sports) with
 * a small muted picture of the channel once the selector rests there. Under it the guide: the favourite channels
 * only (Home's channel tiles, then the Live TV favourites), each a row of programmes from now to six hours on, in half-hour slots,
 * the one on now tinted as far as it has got, and a line at the present moment.
 *
 * Remote: Left and Right go programme by programme, Up and Down channel by channel, each glide eased. OK on what is
 * on now tunes in; OK on a programme to come sets (or takes away) a reminder. Menu on what is on now, on a channel
 * that keeps its programmes (catch-up), plays it from its start.
 *
 * The grid is a RecyclerView of rows that draw their programmes themselves (no view per programme). Schedules are
 * asked for the rows on screen and a few either side, off the main thread, kept six hours; rows not known yet show
 * empty half-hour cells, and nothing ever waits for the network. Never logs the account or any address.
 */
public class GuideActivity extends Activity {

    private static final String TAG = "Guide";
    /** The door for testing from a computer: am start -n com.gathin.tvhome/.GuideHooks */
    static final String HOOKS = "GuideHooks";

    /** Opens the guide over `from` on a Live TV category (its id as IptvDb.select takes it, and its name). */
    static void open(Activity from, String cat, String label, ArrayList<String> hide) {
        Intent i = new Intent(from, GuideActivity.class);
        if (cat != null) i.putExtra("cat", cat).putExtra("label", label == null ? "" : label);
        if (hide != null) i.putStringArrayListExtra("hide", hide);
        from.startActivity(i);
        from.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    private static final int BG = 0xFF0B0B10;
    // Sizes in dp, inside the TV's safe area (48 at the sides, 27 above and below).
    private static final int SIDE = 48, TOP = 27, BOTTOM = 27, PANEL_H = 168, AXIS_H = 26, ROW = 56, CHANNEL_W = 156,
            PAD = 6, GAP = 3, PREVIEW_W = 256, PREVIEW_H = 144;
    /** How much of the axis shows at once. */
    private static final long VIEW_SPAN = 2 * 3600_000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private float d;
    private FrameLayout root;
    private IptvDb db;
    private RecyclerView grid;
    private LinearLayoutManager rows;
    private Axis axis;
    private NowLine nowLine;
    private TextView label, noticeView;

    /** One channel's row: its channel (null until read), favourite or not, and its programmes as cells. */
    private static final class Row {
        Xtream.Item x;
        boolean fav;
        List<GuideMath.Cell> cells;
        long askedAt;
        /** Asked, and the channel has nothing listed in the window: one wide "No schedule" cell. */
        boolean none;
        /** An empty answer is asked for once more (the provider may have been busy). */
        boolean retried;
    }

    private final List<Row> all = new ArrayList<>();
    /** The category's channels after the favourites, by row number in the database; read forty at a time. */
    private long[] catIds = new long[0];
    private int favCount;
    private final Set<Integer> blocksAsked = new HashSet<>();
    /** Schedules by stream id, the newest few hundred. */
    private final Map<String, List<IptvDb.Show>> shows = new LinkedHashMap<String, List<IptvDb.Show>>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<IptvDb.Show>> eldest) {
            return size() > 300;
        }
    };
    /** The reminders set, by id (Reminders.Reminder.id), for their marks. */
    private final Set<String> reminded = new HashSet<>();

    /** The axis: its start (now, to the half hour), the window's start shown now and where it is gliding to. */
    private long origin;
    private double viewFrom;
    private long viewTarget;
    private ValueAnimator viewGlide, focusGlide;
    /** The selection: its row, and the moment it stands on (kept going Up and Down, as Apple's guide does). */
    private int sel;
    private long anchor;
    /** Where the focus is drawn, in time (it glides from one programme to the next). */
    private double focusA, focusB;
    private int scrolledY;
    private boolean resumed;
    private final TimeZone tz = TimeZone.getDefault();
    private boolean h24;

    // The details panel.
    private TextView kicker, title, meta, plot, hint;
    private ImageView poster, crestA, crestB, backdrop, logo;
    private FrameLayout previewBox;
    private android.view.TextureView previewPicture;
    private TextView previewSay;
    private androidx.media3.exoplayer.ExoPlayer preview;
    private Xtream.Item previewFor;
    private String detailsFor = "";
    private int detailsAsk;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        UiAudit.attach(this);
        d = getResources().getDisplayMetrics().density;
        db = IptvDb.get(this);
        h24 = android.text.format.DateFormat.is24HourFormat(this);
        origin = GuideMath.origin(System.currentTimeMillis(), tz.getOffset(System.currentTimeMillis()));
        viewFrom = viewTarget = origin;
        anchor = System.currentTimeMillis();
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setTag(UiAudit.PANE);
        setContentView(root);
        RefreshPill.attach(this, Gravity.BOTTOM | Gravity.END, 48, 28);
        buildPanel();
        buildGrid();
        if (!Xtream.signedIn(this)) {
            notice("Sign in to Stage first");
            return;
        }
        load(getIntent());
    }

    private int px(float dp) {
        return Math.round(dp * d);
    }

    private TextView text(String s, float sp, int colour) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(colour);
        t.setIncludeFontPadding(false);
        return t;
    }

    // ---- the panel at the top ---------------------------------------------------------------------------

    private void buildPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.HORIZONTAL);
        panel.setPadding(px(12), px(12), px(12), px(12));
        panel.setBackground(Frost.panel(panel, px(16)));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(-1, px(PANEL_H), Gravity.TOP);
        plp.setMargins(px(SIDE), px(TOP), px(SIDE), 0);
        root.addView(panel, plp);

        poster = new ImageView(this);
        poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Kit.clip(poster, px(10));
        poster.setVisibility(View.GONE);
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(px(96), px(PREVIEW_H));
        pl.setMarginEnd(px(14));
        panel.addView(poster, pl);

        LinearLayout words = new LinearLayout(this);
        words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(px(6), px(4), px(14), 0);
        panel.addView(words, new LinearLayout.LayoutParams(0, -1, 1f));
        kicker = text("", 11, 0xB3FFFFFF);
        kicker.setLetterSpacing(0.08f);
        kicker.setSingleLine(true);
        kicker.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(kicker);

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.setPadding(0, px(8), 0, px(6));
        crestA = crest();
        titleRow.addView(crestA, crestParams(false));
        title = text("", 22, 0xFFFFFFFF);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        crestB = crest();
        titleRow.addView(crestB, crestParams(true));
        words.addView(titleRow, new LinearLayout.LayoutParams(-1, -2));

        meta = text("", 12, 0x99FFFFFF);
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(meta);
        plot = text("", 13, 0xD9FFFFFF);
        plot.setMaxLines(3);
        plot.setEllipsize(TextUtils.TruncateAt.END);
        plot.setLineSpacing(0f, 1.15f);
        plot.setPadding(0, px(8), 0, 0);
        words.addView(plot, new LinearLayout.LayoutParams(-1, 0, 1f));
        hint = text("", 11, 0x80FFFFFF);
        hint.setSingleLine(true);
        words.addView(hint);

        // The picture: the title's backdrop (or the channel's logo), and the channel itself once at rest.
        previewBox = new FrameLayout(this);
        previewBox.setBackgroundColor(0xFF050507);
        Kit.clip(previewBox, px(12));
        backdrop = new ImageView(this);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        previewBox.addView(backdrop, new FrameLayout.LayoutParams(-1, -1));
        logo = new ImageView(this);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        previewBox.addView(logo, new FrameLayout.LayoutParams(px(96), px(64), Gravity.CENTER));
        previewPicture = new android.view.TextureView(this);
        previewPicture.setAlpha(0f);
        previewBox.addView(previewPicture, new FrameLayout.LayoutParams(-1, -1));
        previewSay = text("", 12, 0xB3FFFFFF);
        previewSay.setGravity(Gravity.CENTER);
        previewSay.setVisibility(View.GONE);
        previewBox.addView(previewSay, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        panel.addView(previewBox, new LinearLayout.LayoutParams(px(PREVIEW_W), px(PREVIEW_H)));
    }

    private ImageView crest() {
        ImageView v = new ImageView(this);
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setVisibility(View.GONE);
        return v;
    }

    private LinearLayout.LayoutParams crestParams(boolean after) {
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(px(28), px(28));
        if (after) l.setMarginStart(px(10));
        else l.setMarginEnd(px(10));
        return l;
    }

    // ---- the grid ---------------------------------------------------------------------------------------

    private int gridTop() {
        return TOP + PANEL_H + 10 + AXIS_H;
    }

    private void buildGrid() {
        int axisTop = TOP + PANEL_H + 10;
        label = text("", 11, 0x99FFFFFF);
        label.setLetterSpacing(0.06f);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.END);
        label.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams ll = new FrameLayout.LayoutParams(px(CHANNEL_W - 8), px(AXIS_H), Gravity.TOP | Gravity.START);
        ll.setMargins(px(SIDE + 4), px(axisTop), 0, 0);
        root.addView(label, ll);

        axis = new Axis(this);
        FrameLayout.LayoutParams al = new FrameLayout.LayoutParams(-1, px(AXIS_H), Gravity.TOP);
        al.setMargins(px(SIDE + CHANNEL_W), px(axisTop), px(SIDE), 0);
        root.addView(axis, al);

        grid = new RecyclerView(this);
        rows = new LinearLayoutManager(this);
        grid.setLayoutManager(rows);
        grid.setItemAnimator(null);
        grid.setHasFixedSize(true);
        grid.setFocusable(false);
        grid.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        grid.setOverScrollMode(View.OVER_SCROLL_NEVER);
        grid.setVerticalScrollBarEnabled(false);
        grid.getRecycledViewPool().setMaxRecycledViews(0, 12);
        grid.setAdapter(new Rows());
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                scrolledY += dy;
                wantNear();
            }
        });
        FrameLayout.LayoutParams gl = new FrameLayout.LayoutParams(-1, -1, Gravity.TOP);
        gl.setMargins(px(SIDE), px(gridTop()), px(SIDE), px(BOTTOM));
        root.addView(grid, gl);

        // The present moment: one thin line over the axis and the rows.
        nowLine = new NowLine(this);
        FrameLayout.LayoutParams nl = new FrameLayout.LayoutParams(-1, -1, Gravity.TOP);
        nl.setMargins(px(SIDE + CHANNEL_W), px(axisTop), px(SIDE), px(BOTTOM));
        root.addView(nowLine, nl);
    }

    /** Time to x within a strip (and the axis, which has the same width and padding). */
    private float xOf(long t, int width) {
        float k = (width - 2f * px(PAD)) / VIEW_SPAN;
        return (float) (px(PAD) + (t - viewFrom) * k);
    }

    private final class Rows extends RecyclerView.Adapter<RowHolder> {
        @NonNull
        @Override
        public RowHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            LinearLayout r = new LinearLayout(GuideActivity.this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setLayoutParams(new RecyclerView.LayoutParams(-1, px(ROW)));
            LinearLayout ch = new LinearLayout(GuideActivity.this);
            ch.setGravity(Gravity.CENTER_VERTICAL);
            ch.setPadding(px(8), 0, px(8), 0);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(px(CHANNEL_W - PAD), -1);
            cl.topMargin = cl.bottomMargin = px(PAD);
            r.addView(ch, cl);
            ImageView logo = new ImageView(GuideActivity.this);
            logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
            ch.addView(logo, new LinearLayout.LayoutParams(px(40), px(28)));
            TextView name = text("", 13, 0xCCFFFFFF);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            name.setPadding(px(10), 0, 0, 0);
            ch.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
            Strip s = new Strip(GuideActivity.this);
            r.addView(s, new LinearLayout.LayoutParams(0, -1, 1f));
            return new RowHolder(r, ch, logo, name, s);
        }

        @Override
        public void onBindViewHolder(@NonNull RowHolder h, int pos) {
            h.strip.pos = pos;
            Row row = all.get(pos);
            Xtream.Item x = row.x;
            h.paint(pos == sel);
            if (x == null) {
                h.name.setText("");
                h.logo.setImageDrawable(null);
                h.logo.setTag(R.id.icon, null);
                askBlock(pos);
            } else {
                String n = HomeChannels.compactName(HomeChannels.shortName(x.name));
                h.name.setText(row.fav ? "★  " + n : n);
                showLogo(h.logo, x);
            }
            h.strip.invalidate();
        }

        @Override
        public int getItemCount() {
            return all.size();
        }
    }

    private final class RowHolder extends RecyclerView.ViewHolder {
        final View channel;
        final ImageView logo;
        final TextView name;
        final Strip strip;

        RowHolder(View v, View channel, ImageView logo, TextView name, Strip strip) {
            super(v);
            this.channel = channel;
            this.logo = logo;
            this.name = name;
            this.strip = strip;
        }

        void paint(boolean on) {
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setCornerRadius(px(12));
            g.setColor(on ? 0x33FFFFFF : 0x12FFFFFF);
            if (on) g.setStroke(Math.max(1, px(1)), 0x66FFFFFF);
            channel.setBackground(g);
            name.setTextColor(on ? 0xFFFFFFFF : 0xCCFFFFFF);
        }
    }

    /** Small kept logos, decoded once (ChannelLogos.kept, else the provider's own icon through the picture store). */
    private final android.util.LruCache<String, android.graphics.Bitmap> logos = new android.util.LruCache<String, android.graphics.Bitmap>(2 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, android.graphics.Bitmap b) {
            return b.getByteCount();
        }
    };
    private final Set<String> noKept = new HashSet<>();

    /** Logos dark enough to be lost on the dark row (navy, black): drawn on a light rounded tile, as Home's cards are. */
    private final Set<String> darkLogos = new HashSet<>();

    private void showLogo(final ImageView v, final Xtream.Item x) {
        android.graphics.Bitmap have = logos.get(x.key());
        if (have != null) {
            v.setTag(R.id.icon, null);
            setLogo(v, have, darkLogos.contains(x.key()));
            return;
        }
        tile(v, false);
        if (noKept.contains(x.key())) {
            IptvStore.picture(x.icon, v, px(40));
            return;
        }
        v.setImageDrawable(null);
        v.setTag(R.id.icon, "kept:" + x.key());
        final Context app = getApplicationContext();
        final int most = px(80);
        Ui.work(() -> {
            android.graphics.Bitmap b = null;
            boolean dark = false;
            try {
                b = ChannelLogos.kept(app, x.key(), x.name);
                // No logo of its own kept: the provider's, through the picture store, so its brightness is known too.
                if (b == null) b = IptvStore.fetch(app, x.icon, most);
                if (b != null && b.getWidth() > most) {
                    b = android.graphics.Bitmap.createScaledBitmap(b, most, Math.max(1, b.getHeight() * most / b.getWidth()), true);
                }
                if (b != null) dark = darkLogo(ChannelLogos.measure(b)[0]);
            } catch (Throwable ignored) {
            }
            final android.graphics.Bitmap got = b;
            final boolean onLight = dark;
            main.post(() -> {
                if (got != null) {
                    logos.put(x.key(), got);
                    if (onLight) darkLogos.add(x.key());
                } else noKept.add(x.key());
                if (!("kept:" + x.key()).equals(v.getTag(R.id.icon))) return;
                if (got != null) {
                    v.setTag(R.id.icon, null);
                    setLogo(v, got, onLight);
                } else {
                    IptvStore.picture(x.icon, v, px(40));
                }
                if (sel < all.size() && all.get(sel).x != null && all.get(sel).x.key().equals(x.key())) showChannelLogo(x);
            });
        });
    }

    /** Dark as Home's cards judge it (ChannelLogos.glass): such a logo sits on light glass. */
    static boolean darkLogo(float brightness) {
        return ChannelLogos.lightGlass(ChannelLogos.glass(brightness));
    }

    private void setLogo(ImageView v, android.graphics.Bitmap b, boolean dark) {
        tile(v, dark);
        v.setImageBitmap(b);
    }

    /** The light rounded tile behind a dark logo, or none. */
    private void tile(ImageView v, boolean on) {
        if (!on) {
            v.setBackground(null);
            v.setPadding(0, 0, 0, 0);
            return;
        }
        int[] glass = ChannelLogos.glass(0f);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, glass);
        g.setCornerRadius(px(v == logo ? 10 : 6));
        v.setBackground(g);
        int pad = px(v == logo ? 8 : 3);
        v.setPadding(pad, pad, pad, pad);
    }

    // ---- the strips -------------------------------------------------------------------------------------

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), rim = new Paint(Paint.ANTI_ALIAS_FLAG),
            titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG), timePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF(), halo = new RectF();
    private final android.text.TextPaint titleText = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG),
            timeText = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
    private boolean paintsReady;

    private void readyPaints() {
        if (paintsReady) return;
        paintsReady = true;
        rim.setStyle(Paint.Style.STROKE);
        float sp = getResources().getDisplayMetrics().scaledDensity;
        titleText.setTextSize(13 * sp);
        titleText.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titleText.setColor(0xF2FFFFFF);
        timeText.setTextSize(11 * sp);
        timeText.setColor(0x99FFFFFF);
    }

    /** One channel's programmes, drawn straight onto the canvas. */
    private final class Strip extends View {
        int pos = -1;

        Strip(Context c) {
            super(c);
            setWillNotDraw(false);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (pos < 0 || pos >= all.size()) return;
            readyPaints();
            Row row = all.get(pos);
            List<GuideMath.Cell> cells = row.cells != null ? row.cells : placeholders();
            int w = getWidth(), h = getHeight();
            float left = px(PAD), right = w - px(PAD), top = px(PAD), bottom = h - px(PAD), r = px(12);
            long now = System.currentTimeMillis();
            boolean selected = pos == sel;
            int focusAt = selected ? GuideMath.at(cells, anchor) : -1;
            // The cells.
            for (int i = 0; i < cells.size(); i++) {
                GuideMath.Cell cell = cells.get(i);
                float x0 = Math.max(left, xOf(cell.start, w) + px(GAP) / 2f), x1 = Math.min(right, xOf(cell.stop, w) - px(GAP) / 2f);
                if (x1 - x0 < 1) continue;
                boolean on = !cell.empty && cell.onAt(now);
                box.set(x0, top, x1, bottom);
                fill.setColor(cell.empty ? 0x0CFFFFFF : on ? 0x24FFFFFF : 0x16FFFFFF);
                c.drawRoundRect(box, r, r, fill);
                if (on) {
                    // As far as it has got: a brighter tint up to the present moment.
                    float xp = Math.min(x1, Math.max(x0, xOf(now, w)));
                    if (xp > x0) {
                        c.save();
                        c.clipRect(x0, top, xp, bottom);
                        fill.setColor(0x1CFFFFFF);
                        c.drawRoundRect(box, r, r, fill);
                        c.restore();
                    }
                }
            }
            // The focus: brighter, lifted a little, a white rim and a soft light around it (never a dark shadow).
            if (selected && focusAt >= 0) {
                float f0 = Math.max(left, xOf(Math.round(focusA), w) + px(GAP) / 2f), f1 = Math.min(right, xOf(Math.round(focusB), w) - px(GAP) / 2f);
                if (f1 - f0 > 1) {
                    float lift = px(2);
                    box.set(f0 - lift, top - lift, f1 + lift, bottom + lift);
                    rim.setStrokeWidth(px(2));
                    for (int k = 3; k >= 1; k--) {
                        rim.setColor((0x12 * (4 - k)) << 24 | 0xFFFFFF);
                        float out = k * px(1.5f);
                        halo.set(box.left - out, box.top - out, box.right + out, box.bottom + out);
                        c.drawRoundRect(halo, r + out, r + out, rim);
                    }
                    fill.setColor(0x38FFFFFF);
                    c.drawRoundRect(box, r + lift, r + lift, fill);
                    rim.setStrokeWidth(Math.max(1.5f, px(1.5f)));
                    rim.setColor(0xFFFFFFFF);
                    c.drawRoundRect(box, r + lift, r + lift, rim);
                }
            }
            // The words, over everything.
            float pad = px(10);
            if (row.none && !cells.isEmpty()) {
                // One wide cell: the words stay at the left of what is in view.
                titleText.setColor(0x8CFFFFFF);
                float mid = (top + bottom) / 2f;
                Paint.FontMetrics fm = titleText.getFontMetrics();
                c.drawText("No schedule", left + pad + px(4), mid - (fm.ascent + fm.descent) / 2f, titleText);
                return;
            }
            for (int i = 0; i < cells.size(); i++) {
                GuideMath.Cell cell = cells.get(i);
                if (cell.empty) continue;
                float x0 = Math.max(left, xOf(cell.start, w) + px(GAP) / 2f), x1 = Math.min(right, xOf(cell.stop, w) - px(GAP) / 2f);
                float tx = x0 + pad, room = x1 - tx - pad;
                boolean remind = reminded.contains(row.x == null ? "" : row.x.key() + "@" + cell.showStart);
                if (remind) room -= px(12);
                if (room < px(16)) continue;
                titleText.setColor(i == focusAt ? 0xFFFFFFFF : 0xE6FFFFFF);
                CharSequence t = TextUtils.ellipsize(cell.title, titleText, room, TextUtils.TruncateAt.END);
                float mid = (top + bottom) / 2f;
                c.drawText(t, 0, t.length(), tx, mid - px(2), titleText);
                CharSequence when = TextUtils.ellipsize(GuideMath.span(cell.showStart, cell.showStop, tz, h24), timeText, room, TextUtils.TruncateAt.END);
                c.drawText(when, 0, when.length(), tx, mid + px(13), timeText);
                if (remind) {
                    fill.setColor(0xFFFFFFFF);
                    c.drawCircle(x1 - px(10), top + px(10), px(3), fill);
                }
            }
        }
    }

    private List<GuideMath.Cell> placeholders;

    private List<GuideMath.Cell> placeholders() {
        if (placeholders == null || placeholders.isEmpty() || placeholders.get(0).start != origin)
            placeholders = GuideMath.cells(null, origin, origin + GuideMath.SPAN);
        return placeholders;
    }

    /** The time axis: a time at each half hour. */
    private final class Axis extends View {
        Axis(Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas c) {
            readyPaints();
            int w = getWidth();
            timeText.setColor(0xB3FFFFFF);
            float y = getHeight() / 2f + px(4);
            for (long t = origin; t <= origin + GuideMath.SPAN; t += GuideMath.SLOT) {
                float x = xOf(t, w);
                if (x < px(PAD) - 1 || x > w - px(40)) continue;
                c.drawText(GuideMath.clock(t, tz, h24), x + px(4), y, timeText);
            }
            timeText.setColor(0x99FFFFFF);
        }
    }

    /** The present moment, across the axis and the rows. */
    private final class NowLine extends View {
        NowLine(Context c) {
            super(c);
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            float x = xOf(System.currentTimeMillis(), w);
            if (x < px(PAD) || x > w - px(PAD)) return;
            fill.setColor(0xE6FFFFFF);
            c.drawRect(x - px(1) / 2f, px(AXIS_H) - px(6), x + px(1) / 2f + 1, getHeight(), fill);
            c.drawCircle(x, px(AXIS_H) - px(6), px(3), fill);
        }
    }

    private void redrawRows() {
        for (int i = 0; i < grid.getChildCount(); i++) {
            RecyclerView.ViewHolder h = grid.getChildViewHolder(grid.getChildAt(i));
            if (h instanceof RowHolder) ((RowHolder) h).strip.invalidate();
        }
        axis.invalidate();
        nowLine.invalidate();
    }

    // ---- the channels and their schedules ---------------------------------------------------------------

    /**
     * The channels: only the favourites, as Home has them. The channel tiles on Home come first, in Home's order,
     * then the Live TV favourites not on Home, in the order they were made. Each row is the very stream the
     * favourite names: Home's tile reads its "now on" line by that stream id, so the guide reads the same programmes.
     */
    private void load(Intent i) {
        label.setText("FAVOURITES");
        final android.content.SharedPreferences p = Profiles.prefs(this);
        Ui.work(() -> {
            final List<Xtream.Item> favs = new ArrayList<>();
            try {
                List<String> homeKeys = new ArrayList<>();
                final Map<String, String[]> tiles = new HashMap<>();
                for (String[] ch : HomeChannels.list(this)) {
                    homeKeys.add(ch[0]);
                    tiles.put(GuideMath.sidOf(ch[0]), ch);
                }
                List<String> sids = GuideMath.favouriteSids(homeKeys, p.getString("iptv_fav", ""));
                // A kid's profile still leaves out adult channels; otherwise the owner's own choices are never hidden.
                final List<String> adult = new ArrayList<>();
                if (Profiles.kid(this)) for (Xtream.Cat c : db.cats(Xtream.LIVE)) if (IptvActivity.ADULT.matcher(c.name).find()) adult.add(c.id);
                Map<String, Xtream.Item> byId = new HashMap<>();
                if (!sids.isEmpty()) {
                    IptvDb.Sel s = db.select(Xtream.LIVE, "*", sids, null, 6, null, null, null);
                    for (Xtream.Item x : db.rows(s.ids, 0, s.ids.length)) byId.put(x.id, x);
                }
                for (String sid : sids) {
                    Xtream.Item x = byId.get(sid);
                    if (x == null && tiles.containsKey(sid)) {        // a Home tile the library no longer lists: still its row
                        x = new Xtream.Item();
                        x.kind = Xtream.LIVE;
                        x.id = sid;
                        x.name = tiles.get(sid)[1];
                        x.icon = tiles.get(sid)[2];
                    }
                    if (x != null && !adult.contains(x.cat)) favs.add(x);
                }
            } catch (Exception e) {
                Log.w(TAG, "channels not read: " + e.getClass().getSimpleName());
            }
            main.post(() -> {
                if (isFinishing()) return;
                all.clear();
                for (Xtream.Item x : favs) {
                    Row r = new Row();
                    r.x = x;
                    r.fav = true;
                    all.add(r);
                }
                favCount = favs.size();
                grid.getAdapter().notifyDataSetChanged();
                if (all.isEmpty()) {
                    emptyNote();
                    return;
                }
                sel = 0;
                anchor = System.currentTimeMillis();
                placeFocus(false);
                showDetails();
                main.post(this::wantNear);
            });
        });
    }

    /** No favourites yet: how to add one, in the middle of the screen. */
    private void emptyNote() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView a = text("No favourite channels yet", 20, 0xFFFFFFFF);
        a.setGravity(Gravity.CENTER);
        TextView b = text("In Live TV, press Menu on a channel and choose Favourite.", 14, 0xB3FFFFFF);
        b.setGravity(Gravity.CENTER);
        b.setPadding(0, px(8), 0, 0);
        box.addView(a);
        box.addView(b);
        root.addView(box, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
    }

    /** The channels of the rows from `pos`'s block of forty, read once. */
    private void askBlock(int pos) {
        if (pos < favCount) return;
        final int block = (pos - favCount) / 40;
        if (!blocksAsked.add(block)) return;
        final long[] ids = catIds;
        Ui.work(() -> {
            final List<Xtream.Item> got = db.rows(ids, block * 40, 40);
            main.post(() -> {
                if (ids != catIds) return;
                for (int k = 0; k < got.size(); k++) {
                    int at = favCount + block * 40 + k;
                    if (at < all.size()) all.get(at).x = got.get(k);
                }
                grid.getAdapter().notifyItemRangeChanged(favCount + block * 40, got.size());
                wantNear();
                if (sel >= favCount + block * 40 && sel < favCount + block * 40 + got.size()) showDetails();
            });
        });
    }

    /**
     * The schedules of the rows on screen and six either side. What the stick keeps (IptvDb) is read at once for all
     * of them; the provider is asked (two at a time, nearest the selection first) only for what is missing or old.
     * Each row is asked for at most every ten seconds.
     */
    private void wantNear() {
        if (all.isEmpty()) return;
        int first = rows.findFirstVisibleItemPosition(), last = rows.findLastVisibleItemPosition();
        if (first < 0) {
            // Not laid out yet: as many rows as the grid can hold.
            first = 0;
            int h = grid.getHeight() > 0 ? grid.getHeight() : getResources().getDisplayMetrics().heightPixels - px(gridTop() + BOTTOM);
            last = Math.max(0, h / Math.max(1, px(ROW)));
        }
        last = Math.max(first, last);
        int from = Math.max(0, Math.min(first, sel) - 6), to = Math.min(all.size() - 1, Math.max(last, sel) + 6);
        long now = android.os.SystemClock.uptimeMillis();
        final List<Integer> want = new ArrayList<>();
        final List<Xtream.Item> items = new ArrayList<>();
        // Nearest the selection last: the newest job is served first, so those are asked for first of all.
        int far = Math.max(sel - from, to - sel);
        for (int k = far * 2 + 1; k >= 0; k--) {
            int pos = k % 2 == 0 ? sel + k / 2 : sel - (k + 1) / 2;
            if (pos < from || pos > to) continue;
            Row r = all.get(pos);
            if (r.x == null) {
                askBlock(pos);
                continue;
            }
            // A row showing "No schedule" is read again (every ten seconds at most): the stick may have its
            // programmes by now (Home's tiles fetch them too), and an empty answer kept here must not hide them.
            if (r.cells != null && !r.none) continue;
            List<IptvDb.Show> have = shows.get(r.x.id);
            if (have != null && !have.isEmpty()) {
                place(r, have, true);
                continue;
            }
            if (now - r.askedAt < 10_000L && r.askedAt > 0) continue;
            r.askedAt = now;
            want.add(pos);
            items.add(r.x);
        }
        if (items.isEmpty()) return;
        Ui.work(() -> {
            final List<List<IptvDb.Show>> kept = new ArrayList<>();
            for (Xtream.Item x : items) {
                List<IptvDb.Show> k;
                try {
                    k = db.guide(x.id, 24);
                } catch (Exception e) {
                    k = new ArrayList<>();
                }
                kept.add(k);
            }
            main.post(() -> {
                if (isFinishing()) return;
                for (int i = 0; i < items.size(); i++) if (!kept.get(i).isEmpty()) arrived(items.get(i).id, kept.get(i), false);
                // Then the provider, for every one of them (Xtream.schedule answers from the stick while it is fresh).
                for (int i = 0; i < items.size(); i++) ask(want.get(i), items.get(i), false);
            });
        });
    }

    private void ask(final int pos, final Xtream.Item x, final boolean fresh) {
        final Context app = getApplicationContext();
        GuideData.EPG.execute(new IptvStore.Job(() -> isFinishing() || Math.abs(pos - sel) > 14, () -> {
            List<IptvDb.Show> got;
            try {
                got = Xtream.schedule(app, x.id, fresh);
            } catch (Exception e) {
                Log.w(TAG, "schedule failed: " + e.getClass().getSimpleName());
                return;
            }
            final List<IptvDb.Show> s = got;
            main.post(() -> {
                if (isFinishing()) return;
                arrived(x.id, s, true);
                // Nothing at all: asked once more, a little later, straight from the provider.
                if (s.isEmpty() && !fresh) main.postDelayed(() -> {
                    if (isFinishing()) return;
                    int at = -1;
                    for (int i = Math.max(0, sel - 12); i < Math.min(all.size(), sel + 13); i++) {
                        Row r = all.get(i);
                        if (r.x != null && r.x.id.equals(x.id) && r.none && !r.retried) {
                            r.retried = true;
                            at = i;
                        }
                    }
                    if (at >= 0) ask(at, x, true);
                }, 15_000L);
            });
        }));
    }

    /**
     * A channel's schedule has come (from the stick, or finally from the provider when `fin`): every row of that
     * channel takes it (a favourite can be in the list twice), and the rows showing it are drawn again, wherever
     * they are now (rows are recycled: a holder is found by what it shows, not by where it was asked from).
     */
    private void arrived(String sid, List<IptvDb.Show> s, boolean fin) {
        if (s.isEmpty() && !fin) return;
        List<IptvDb.Show> use = GuideMath.keep(shows.get(sid), s);
        shows.put(sid, use);
        boolean selHere = false;
        for (int i = 0; i < all.size(); i++) {
            Row r = all.get(i);
            if (r.x == null || !r.x.id.equals(sid)) continue;
            place(r, use, true);
            if (i == sel) selHere = true;
        }
        for (int i = 0; i < grid.getChildCount(); i++) {
            RecyclerView.ViewHolder h = grid.getChildViewHolder(grid.getChildAt(i));
            if (h instanceof RowHolder) {
                int p = ((RowHolder) h).strip.pos;
                if (p >= 0 && p < all.size() && all.get(p).x != null && all.get(p).x.id.equals(sid)) ((RowHolder) h).strip.invalidate();
            }
        }
        if (selHere) {
            placeFocus(false);
            showDetails();
        }
    }

    /** A row's cells from its channel's programmes: one wide empty cell when nothing is listed in the window. */
    private void place(Row r, List<IptvDb.Show> s, boolean known) {
        List<GuideMath.Cell> cells = GuideMath.cells(s, origin, origin + GuideMath.SPAN);
        boolean any = false;
        for (GuideMath.Cell c : cells) if (!c.empty) any = true;
        if (!any && !known) return;
        r.none = !any;
        r.cells = any ? cells : wide();
    }

    private List<GuideMath.Cell> wide() {
        List<GuideMath.Cell> one = new ArrayList<>();
        one.add(new GuideMath.Cell(origin, origin + GuideMath.SPAN, origin, origin + GuideMath.SPAN, "", "", true));
        return one;
    }

    private List<GuideMath.Cell> cellsOf(int pos) {
        if (pos < 0 || pos >= all.size()) return placeholders();
        Row r = all.get(pos);
        return r.cells != null ? r.cells : placeholders();
    }

    private GuideMath.Cell selectedCell() {
        List<GuideMath.Cell> cells = cellsOf(sel);
        int at = GuideMath.at(cells, anchor);
        return at < 0 ? null : cells.get(at);
    }

    // ---- moving ------------------------------------------------------------------------------------------

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (Reminders.key(this, e)) return true;
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        switch (k) {
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (down) across(k == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1);
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
                if (down) upDown(k == KeyEvent.KEYCODE_DPAD_DOWN ? 1 : -1);
                return true;
            case KeyEvent.KEYCODE_CHANNEL_UP:
            case KeyEvent.KEYCODE_CHANNEL_DOWN:
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_PAGE_DOWN:
                if (down) upDown(k == KeyEvent.KEYCODE_CHANNEL_DOWN || k == KeyEvent.KEYCODE_PAGE_DOWN ? 5 : -5);
                return true;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
                if (down && e.getRepeatCount() == 0) press();
                return true;
            case KeyEvent.KEYCODE_MENU:
                if (down && e.getRepeatCount() == 0) fromStart();
                return true;
            default:
                return super.dispatchKeyEvent(e);
        }
    }

    private void across(int by) {
        if (all.isEmpty()) return;
        List<GuideMath.Cell> cells = cellsOf(sel);
        int at = GuideMath.at(cells, anchor), to = at + by;
        if (at < 0 || to < 0 || to >= cells.size()) return;          // the edges hold: nothing leaves the guide
        GuideMath.Cell c = cells.get(to);
        anchor = Math.max(c.start, origin);
        placeFocus(true);
        showDetails();
    }

    private void upDown(int by) {
        if (all.isEmpty()) return;
        int to = Math.max(0, Math.min(all.size() - 1, sel + by));
        if (to == sel) return;
        int was = sel;
        sel = to;
        stopPreview();
        repaintChannel(was);
        repaintChannel(sel);
        placeFocus(true);
        keepRowInView();
        wantNear();
        showDetails();
    }

    private void repaintChannel(int pos) {
        RecyclerView.ViewHolder h = grid.findViewHolderForAdapterPosition(pos);
        if (h instanceof RowHolder) {
            ((RowHolder) h).paint(pos == sel);
            ((RowHolder) h).strip.invalidate();
        }
    }

    /** Scrolls the rows (eased) so the selected one stays a row away from the top and the bottom. */
    private void keepRowInView() {
        int rowPx = px(ROW), view = grid.getHeight();
        if (view <= 0) return;
        int top = sel * rowPx, want = scrolledY;
        if (top < scrolledY + rowPx) want = top - rowPx;
        else if (top + rowPx > scrolledY + view - rowPx) want = top + 2 * rowPx - view;
        want = Math.max(0, Math.min(Math.max(0, all.size() * rowPx - view), want));
        if (want != scrolledY) grid.smoothScrollBy(0, want - scrolledY, Ui.ease());
    }

    /** The focus glides to the selected cell, and the window with it when the cell is not all in view. */
    private void placeFocus(boolean glide) {
        GuideMath.Cell c = selectedCell();
        if (c == null) return;
        long min = origin, max = origin + GuideMath.SPAN - VIEW_SPAN;
        long want = GuideMath.scrollFor(c.start, c.stop, viewTarget, VIEW_SPAN, min, max);
        if (want != viewTarget) {
            viewTarget = want;
            if (viewGlide != null) viewGlide.cancel();
            if (!glide) {
                viewFrom = want;
            } else {
                viewGlide = ValueAnimator.ofFloat(0f, 1f).setDuration(Ui.MOVE_MS);
                final double from = viewFrom;
                viewGlide.setInterpolator(Ui.ease());
                viewGlide.addUpdateListener(a -> {
                    viewFrom = from + (want - from) * (Float) a.getAnimatedValue();
                    redrawRows();
                });
                viewGlide.start();
            }
        }
        if (focusGlide != null) focusGlide.cancel();
        if (!glide || focusB <= focusA) {
            focusA = c.start;
            focusB = c.stop;
            redrawRows();
            return;
        }
        final double a0 = focusA, b0 = focusB;
        final long a1 = c.start, b1 = c.stop;
        focusGlide = ValueAnimator.ofFloat(0f, 1f).setDuration(Ui.FOCUS_MS + 60);
        focusGlide.setInterpolator(Ui.ease());
        focusGlide.addUpdateListener(an -> {
            float f = (Float) an.getAnimatedValue();
            focusA = a0 + (a1 - a0) * f;
            focusB = b0 + (b1 - b0) * f;
            redrawRows();
        });
        focusGlide.start();
    }

    // ---- OK and Menu -------------------------------------------------------------------------------------

    private void press() {
        GuideMath.Cell c = selectedCell();
        if (c == null || sel >= all.size()) return;
        Xtream.Item x = all.get(sel).x;
        if (x == null) return;
        long now = System.currentTimeMillis();
        if (c.showStart <= now) {                             // on now (or an empty slot of now): tune in
            tuneIn(sel);
            return;
        }
        if (c.empty) {
            notice("Nothing listed then");
            return;
        }
        Reminders.Reminder r = new Reminders.Reminder();
        r.key = x.key();
        r.channel = x.name;
        r.title = c.title;
        r.start = c.showStart;
        r.stop = c.showStop;
        boolean on = Reminders.toggle(this, r);
        if (on) reminded.add(r.id());
        else reminded.remove(r.id());
        notice(on ? "Reminder set: " + c.title + ", " + GuideMath.when(c.showStart, c.showStop, now, tz, h24)
                : "Reminder taken away");
        redrawRows();
        showDetails();
    }

    /** Plays the selected channel, with the rows around it to change channel in the player. */
    private void tuneIn(int pos) {
        stopPreview();
        List<IptvPlayer.Entry> queue = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        int at = 0;
        for (int i = Math.max(0, pos - 30); i < Math.min(all.size(), pos + 31); i++) {
            Xtream.Item x = all.get(i).x;
            if (x == null || !keys.add(x.key())) continue;
            if (i == pos) at = queue.size();
            queue.add(IptvPlayer.Entry.live(this, x));
        }
        if (queue.isEmpty()) return;
        IptvPlayer.start(this, queue, at);
    }

    /** Menu on what is on now, on a channel that keeps its programmes: from the start (the provider's catch-up). */
    private void fromStart() {
        GuideMath.Cell c = selectedCell();
        if (c == null || sel >= all.size() || all.get(sel).x == null) return;
        Xtream.Item x = all.get(sel).x;
        long now = System.currentTimeMillis();
        if (c.empty || !c.onAt(now)) return;
        if (!x.archive) {
            notice("This channel has no catch-up");
            return;
        }
        stopPreview();
        IptvPlayer.Entry e = IptvPlayer.Entry.live(this, x);
        int minutes = (int) ((c.showStop - c.showStart) / 60_000L) + 1;
        e.url = Xtream.timeshiftUrl(this, x, c.showStart, minutes);
        e.alt = "";
        e.catchup = true;                  // it ends with the programme: no reconnecting to it as to a channel
        e.sub = "From the start   ·   " + c.title;
        List<IptvPlayer.Entry> one = new ArrayList<>();
        one.add(e);
        IptvPlayer.start(this, one, 0);
    }

    // ---- the details -------------------------------------------------------------------------------------

    private final Runnable lookUp = this::lookUpDetails, previewStart = this::startPreview;

    /** The panel for the selection: the guide's own words at once, the rest after a moment at rest. */
    private void showDetails() {
        if (sel >= all.size()) return;
        Row row = all.get(sel);
        Xtream.Item x = row.x;
        GuideMath.Cell c = selectedCell();
        long now = System.currentTimeMillis();
        String chan = x == null ? "" : HomeChannels.compactName(HomeChannels.shortName(x.name));
        if (c == null || x == null) {
            kicker.setText(chan.toUpperCase(Locale.US));
            title.setText(x == null ? "" : chan);
            meta.setText("");
            plot.setText("");
            hint.setText("");
            return;
        }
        boolean on = c.onAt(now);
        String when = c.empty ? GuideMath.span(c.start, c.stop, tz, h24) : GuideMath.span(c.showStart, c.showStop, tz, h24);
        String head = row.none ? chan.toUpperCase(Locale.US) : chan.toUpperCase(Locale.US) + "   ·   " + when.toUpperCase(Locale.US);
        if (on && !c.empty) {
            SpannableString s = new SpannableString(head + "   ·   ● LIVE");
            s.setSpan(new ForegroundColorSpan(0xFFFF5A5F), head.length() + 7, s.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            kicker.setText(s);
        } else {
            kicker.setText(head);
        }
        String key = x.key() + "@" + c.showStart;
        boolean remind = reminded.contains(key);
        // A channel with no schedule says so once; one with a schedule and a gap in it keeps its name up.
        title.setText(row.none ? "No programme information" : c.empty ? chan : c.title);
        String soon = GuideMath.startsIn(c.showStart, now);
        meta.setText(row.none ? "" : c.empty ? (row.cells == null ? "Reading the schedule\u2026" : "Nothing listed for this time") : soon);
        plot.setText(c.about);
        if (on || c.showStart <= now) hint.setText(x.archive && !c.empty ? "OK: watch      Menu: from the start" : "OK: watch");
        else if (c.empty) hint.setText("");
        else hint.setText(remind ? "Reminder set      OK: take it away" : "OK: remind me");
        if (!key.equals(detailsFor)) {
            detailsFor = key;
            detailsAsk++;
            crestA.setVisibility(View.GONE);
            crestB.setVisibility(View.GONE);
            poster.setVisibility(View.GONE);
            poster.setImageDrawable(null);
            backdrop.setTag(R.id.icon, null);
            backdrop.setImageDrawable(null);
            showChannelLogo(x);
            GuideData.Details known = c.empty ? null : GuideData.known(c.title);
            if (known != null) fillDetails(known, c);
            main.removeCallbacks(lookUp);
            if (!c.empty && known == null) main.postDelayed(lookUp, 450);
        } else {
            // Drawn again in place (the half-minute tick): what was found stays.
            GuideData.Details known = c.empty ? null : GuideData.known(c.title);
            if (known != null) fillDetails(known, c);
        }
        main.removeCallbacks(previewStart);
        if (previewFor == null || !previewFor.id.equals(x.id)) main.postDelayed(previewStart, 1000);
    }

    private void showChannelLogo(Xtream.Item x) {
        android.graphics.Bitmap b = logos.get(x.key());
        if (b != null) {
            logo.setTag(R.id.icon, null);
            setLogo(logo, b, darkLogos.contains(x.key()));
        } else {
            tile(logo, false);
            IptvStore.picture(x.icon, logo, px(96));
        }
        logo.setVisibility(View.VISIBLE);
    }

    private void lookUpDetails() {
        final GuideMath.Cell c = selectedCell();
        if (c == null || c.empty || sel >= all.size() || all.get(sel).x == null) return;
        final Xtream.Item x = all.get(sel).x;
        final int mine = detailsAsk;
        final Context app = getApplicationContext();
        GuideData.DETAILS.execute(new IptvStore.Job(() -> mine != detailsAsk, () -> {
            if (mine != detailsAsk) return;
            final GuideData.Details got = GuideData.details(app, x, c.title, c.showStart, c.showStop);
            main.post(() -> {
                if (mine == detailsAsk && !isFinishing()) fillDetails(got, c);
            });
        }));
    }

    private void fillDetails(GuideData.Details k, GuideMath.Cell c) {
        List<String> bits = new ArrayList<>();
        String soon = GuideMath.startsIn(c.showStart, System.currentTimeMillis());
        if (!soon.isEmpty()) bits.add(soon);
        if ("game".equals(k.kind) && k.game != null) {
            if (!k.league.isEmpty()) bits.add(k.league);
            if (k.game.live() || k.game.done()) bits.add(k.game.away.name + " " + k.game.away.score + " – " + k.game.home.score + " " + k.game.home.name);
            crest(crestA, k.game.away.logo);
            crest(crestB, k.game.home.logo);
            if (c.about.isEmpty() && !k.game.story.isEmpty()) plot.setText(k.game.story);
        } else if (!k.kind.isEmpty()) {
            bits.add("series".equals(k.kind) ? "Series" : "Film");
            if (!k.year.isEmpty()) bits.add(k.year);
            if (!k.score.isEmpty()) bits.add(k.score);
            if (!k.age.isEmpty()) bits.add(k.age);
            if (!k.genres.isEmpty()) bits.add(k.genres);
            if (!k.plot.isEmpty() && k.plot.length() > c.about.length() / 2) plot.setText(k.plot);
            if (!k.poster.isEmpty()) {
                poster.setVisibility(View.VISIBLE);
                IptvStore.picture(k.poster, poster, px(96));
            }
            if (!k.backdrop.isEmpty()) {
                logo.setVisibility(View.GONE);
                backdrop.setAlpha(0.9f);
                IptvStore.picture(k.backdrop, backdrop, px(PREVIEW_W));
            }
        }
        meta.setText(TextUtils.join("   ·   ", bits));
    }

    private void crest(ImageView v, String url) {
        if (url == null || url.isEmpty()) return;
        v.setVisibility(View.VISIBLE);
        IptvStore.picture(url, v, px(28));
    }

    // ---- the small picture -------------------------------------------------------------------------------

    /** After a second at rest on a channel: it plays in the panel, without sound. The account allows one stream. */
    private void startPreview() {
        if (!resumed || isFinishing() || sel >= all.size()) return;
        final Xtream.Item x = all.get(sel).x;
        if (x == null) return;
        if (previewFor != null && previewFor.id.equals(x.id) && preview != null) return;
        releasePreview();
        previewFor = x;
        say("Tuning in…");
        try {
            androidx.media3.datasource.DefaultHttpDataSource.Factory http = new androidx.media3.datasource.DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true).setUserAgent("Mozilla/5.0 (Linux; Android 7.1) tvhome-iptv")
                    .setConnectTimeoutMs(8000).setReadTimeoutMs(10000);
            preview = new androidx.media3.exoplayer.ExoPlayer.Builder(this)
                    .setMediaSourceFactory(new androidx.media3.exoplayer.source.DefaultMediaSourceFactory(this)
                            .setDataSourceFactory(new androidx.media3.datasource.DefaultDataSource.Factory(this, http))).build();
        } catch (Throwable t) {
            Log.w(TAG, "preview not made: " + t.getClass().getSimpleName());
            say("");
            return;
        }
        preview.setVolume(0f);                               // muted: a glance, not a channel change
        preview.setVideoTextureView(previewPicture);
        final boolean[] triedAlt = {false};
        final androidx.media3.exoplayer.ExoPlayer mine = preview;
        preview.addListener(new androidx.media3.common.Player.Listener() {
            @Override
            public void onRenderedFirstFrame() {
                if (preview != mine) return;
                main.removeCallbacks(gaveUp);
                say("");
                previewPicture.animate().alpha(1f).setDuration(Ui.REVEAL_MS).start();
            }

            @Override
            public void onPlayerError(@NonNull androidx.media3.common.PlaybackException error) {
                if (preview != mine || previewFor != x) return;
                if (!triedAlt[0]) {
                    triedAlt[0] = true;
                    preview.setMediaItem(androidx.media3.common.MediaItem.fromUri(Xtream.url(GuideActivity.this, x, true)));
                    preview.prepare();
                    return;
                }
                main.removeCallbacks(gaveUp);
                say("Not working right now");
                releasePreview();
            }
        });
        preview.setMediaItem(androidx.media3.common.MediaItem.fromUri(Xtream.url(this, x, false)));
        preview.prepare();
        preview.play();
        main.postDelayed(gaveUp, 9000);
    }

    private final Runnable gaveUp = () -> {
        if (preview == null) return;
        say("Not working right now");
        releasePreview();
    };

    private void say(String words) {
        previewSay.setText(words);
        previewSay.setPadding(0, 0, 0, px(8));
        previewSay.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void releasePreview() {
        main.removeCallbacks(gaveUp);
        if (preview != null) {
            try {
                preview.release();
            } catch (Throwable ignored) {
            }
            preview = null;
        }
    }

    /** Stops the small picture at once and lets go of the provider's one stream. */
    private void stopPreview() {
        main.removeCallbacks(previewStart);
        releasePreview();
        previewFor = null;
        previewPicture.animate().cancel();
        previewPicture.setAlpha(0f);
        say("");
    }

    // ---- coming and going --------------------------------------------------------------------------------

    /** Every half minute: the present moment moves, and a new half hour moves the axis on. */
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            long now = System.currentTimeMillis();
            long o = GuideMath.origin(now, tz.getOffset(now));
            if (o != origin) {
                origin = o;
                for (Row r : all) if (r.x != null && shows.get(r.x.id) != null) place(r, shows.get(r.x.id), true);
                if (viewTarget < origin) {
                    viewTarget = origin;
                    viewFrom = origin;
                }
                anchor = Math.max(anchor, origin);
                placeFocus(false);
            }
            redrawRows();
            if (sel < all.size()) showDetails();
            wantNear();                                // rows still "No schedule" look at the stick again
            main.postDelayed(this, 30_000L);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        Reminders.inFront(this);
        reminded.clear();
        for (Reminders.Reminder r : Reminders.all(this)) reminded.add(r.id());
        main.postDelayed(tick, 30_000L);
        redrawRows();
        if (!all.isEmpty()) {
            detailsFor = "";
            showDetails();
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        Reminders.gone(this);
        main.removeCallbacks(tick);
        stopPreview();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        UiAudit.detach(this);
        main.removeCallbacksAndMessages(null);
        if (viewGlide != null) viewGlide.cancel();
        if (focusGlide != null) focusGlide.cancel();
        releasePreview();
        logos.evictAll();
        super.onDestroy();
    }

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    private void notice(String message) {
        if (noticeView != null) root.removeView(noticeView);
        final TextView t = text(message, 13, 0xFFFFFFFF);
        t.setPadding(px(22), px(11), px(22), px(11));
        t.setBackground(Frost.panel(t, -1));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = px(BOTTOM + 6);
        root.addView(t, lp);
        noticeView = t;
        t.setAlpha(0f);
        t.setTranslationY(px(14));
        t.animate().alpha(1f).translationY(0f).setDuration(Ui.REVEAL_MS).setInterpolator(Ui.ease()).start();
        main.postDelayed(() -> {
            if (noticeView == t) t.animate().alpha(0f).setDuration(Ui.REVEAL_MS).withEndAction(() -> root.removeView(t)).start();
        }, 3600);
    }
}
