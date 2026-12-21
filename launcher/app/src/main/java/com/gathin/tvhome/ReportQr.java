package com.gathin.tvhome;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.net.URLEncoder;

/**
 * The newest problem report as a QR code: the phone's camera opens a bug report on GitHub with the report filled in,
 * to read and send from the phone. Nothing leaves the TV by itself; the report was already scrubbed when saved
 * (no account, no addresses), and only its short form goes in the code.
 */
final class ReportQr {
    private ReportQr() {
    }

    static final int MOST = 420;

    /** The short form: the first lines (kind, time, version, device, what happened), the top of the stack, the trail's end. */
    static String shortForm(String report) {
        String[] lines = report.split("\n");
        StringBuilder head = new StringBuilder(), stack = new StringBuilder(), trail = new StringBuilder();
        int stackLines = 0;
        boolean inTrail = false;
        java.util.ArrayDeque<String> lastTrail = new java.util.ArrayDeque<>();
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            if (l.startsWith("What happened just before")) {
                inTrail = true;
                continue;
            }
            if (inTrail) {
                if (!l.trim().isEmpty()) lastTrail.addLast(l.trim());
                while (lastTrail.size() > 3) lastTrail.removeFirst();
            } else if (i < 6) {
                if (!l.trim().isEmpty()) head.append(l.trim()).append('\n');
            } else if (l.trim().startsWith("at ") && stackLines < 5) {
                stack.append(l.trim().replace("com.gathin.tvhome.", "")).append('\n');
                stackLines++;
            } else if (stackLines == 0 && !l.trim().isEmpty() && stack.length() < 200) {
                stack.append(l.trim()).append('\n');          // the exception's own line
            }
        }
        for (String t : lastTrail) trail.append(t).append('\n');
        String out = head + "\n" + stack + "\nBefore:\n" + trail;
        return out.length() > MOST ? out.substring(0, MOST) : out;
    }

    static String link(String shortForm) throws java.io.UnsupportedEncodingException {
        String first = shortForm.split("\n")[0];
        return "https://github.com/" + Updater.REPO + "/issues/new?template=bug_report.yml&title="
                + URLEncoder.encode("Problem report: " + first, "UTF-8") + "&version=" + URLEncoder.encode(BuildConfig.VERSION_NAME.replaceFirst("^3\\.", ""), "UTF-8")
                + "&report=" + URLEncoder.encode(shortForm, "UTF-8");
    }

    /** Shows the newest report's code; says so when there is none. Back closes it. */
    static void show(Activity a) {
        File newest = Reports.newest();
        float d = a.getResources().getDisplayMetrics().density;
        Dialog dlg = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        LinearLayout card = new LinearLayout(a);
        card.setGravity(Gravity.CENTER_VERTICAL);
        int pad = (int) (30 * d);
        card.setPadding(pad, pad, pad, pad);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(28 * d);
        g.setColor(0xFF1A1B21);
        card.setBackground(g);
        TextView words = new TextView(a);
        words.setTextColor(0xE6FFFFFF);
        words.setTextSize(15);
        words.setLineSpacing(0f, 1.3f);
        try {
            if (newest == null) throw new java.io.FileNotFoundException();
            String text = new String(java.nio.file.Files.readAllBytes(newest.toPath()), "UTF-8");
            Qr qr = Qr.encode(link(shortForm(text)).getBytes(java.nio.charset.StandardCharsets.UTF_8), -1);
            Taste.Code code = new Taste.Code(a, qr);
            LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams((int) (300 * d), (int) (300 * d));
            ql.setMarginEnd(pad);
            card.addView(code, ql);
            words.setText("SEND A PROBLEM REPORT\n\n1.  Point your phone's camera at the code.\n2.  It opens a bug report on GitHub, filled in.\n"
                    + "3.  Read it, add what you were doing, and send.\n\nThe report has no account, passwords or addresses in it.\n\nBack to close");
        } catch (Exception e) {
            words.setText("No problem report saved yet.\n\nSettings \u2192 Something's wrong saves one.\n\nBack to close");
        }
        card.addView(words, new LinearLayout.LayoutParams((int) (420 * d), -2));
        LinearLayout outer = new LinearLayout(a);
        outer.setGravity(Gravity.CENTER);
        outer.setBackgroundColor(0xF0060709);
        outer.addView(card);
        dlg.setContentView(outer, new ViewGroup.LayoutParams(-1, -1));
        if (dlg.getWindow() != null) dlg.getWindow().setBackgroundDrawable(new ColorDrawable(0));
        dlg.show();
    }
}
