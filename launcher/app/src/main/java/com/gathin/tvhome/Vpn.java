package com.gathin.tvhome;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;

/**
 * The two VPN services this home screen knows how to reach. A VPN on a Fire TV runs inside its provider's own
 * app (Android lets only an app the owner has approved carry the stick's traffic), so this opens that app, or
 * its page in Amazon's Appstore when it is not installed, and reports whether a VPN is connected right now.
 */
final class Vpn {

    /** {name, the app's package in Amazon's Appstore, a word its package always contains}. */
    static final String[][] APPS = {
            {"Surfshark", "com.surfshark.vpnclient.android", "surfshark"},
            {"NordVPN", "com.nordvpn.android", "nordvpn"},
    };

    private Vpn() {
    }

    /** True while the stick's traffic goes through a VPN, whichever app made it. */
    static boolean on(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** What opens the app, or null when it is not on the stick. */
    static Intent launch(Context c, String[] app) {
        PackageManager pm = c.getPackageManager();
        // The known package first: no list of every app on the stick (this runs each time the tile is drawn).
        Intent known = pm.getLeanbackLaunchIntentForPackage(app[1]);
        if (known == null) known = pm.getLaunchIntentForPackage(app[1]);
        if (known != null) return known;
        try {
            for (PackageInfo p : pm.getInstalledPackages(0)) {
                if (!p.packageName.contains(app[2])) continue;
                Intent i = pm.getLeanbackLaunchIntentForPackage(p.packageName);
                if (i == null) i = pm.getLaunchIntentForPackage(p.packageName);
                if (i != null) return i;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** The app's page in Amazon's Appstore. */
    static Intent store(String[] app) {
        return new Intent(Intent.ACTION_VIEW, Uri.parse("amzn://apps/android?p=" + app[1]));
    }

    static int installed(Context c) {
        int n = 0;
        for (String[] app : APPS) if (launch(c, app) != null) n++;
        return n;
    }

    /** One word for the Control Center: On, Off, or that no VPN app is on the stick yet. */
    static String state(Context c) {
        return state(c, installed(c));
    }

    /** The same, with the number of installed VPN apps already known (counting them scans the packages). */
    static String state(Context c, int installedCount) {
        return on(c) ? "On" : installedCount == 0 ? "Set up" : "Off";
    }
}
