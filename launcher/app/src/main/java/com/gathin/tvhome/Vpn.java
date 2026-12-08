package com.gathin.tvhome;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Toast;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Set;

/**
 * The two VPN services this home screen knows how to reach, plus the strict per-app VPN gate (Netflix never opens
 * while no VPN is connected: Surfshark/NordVPN opens first, and Netflix starts automatically once the tunnel is up).
 */
final class Vpn {

    /** {name, the app's package in Amazon's Appstore, a word its package always contains}. */
    static final String[][] APPS = {
            {"Surfshark", "com.surfshark.vpnclient.android", "surfshark"},
            {"NordVPN", "com.nordvpn.android", "nordvpn"},
    };

    /** Apps that must never open without an active VPN tunnel. */
    static final Set<String> REQUIRED = Collections.unmodifiableSet(new HashSet<>(Arrays.asList("com.netflix.ninja")));

    private static final long WAIT_MAX_MS = 120_000L;
    private static Handler mainHandler;
    private static Runnable pendingGo;
    private static String pendingPkg, pendingLabel;
    private static boolean pendingPlainPackage;
    private static long pendingStartedAt, pendingUntil, lastInterceptAt;
    private static ConnectivityManager.NetworkCallback pendingCallback;

    private static Handler main() {
        if (mainHandler == null) mainHandler = new Handler(Looper.getMainLooper());
        return mainHandler;
    }

    private static final Runnable POLL = new Runnable() {
        @Override
        public void run() {
            Context app = pendingApp;
            if (pendingGo == null || app == null) return;
            if (System.currentTimeMillis() > pendingUntil) {
                clearPending(app);
                return;
            }
            if (on(app)) {
                finishPending(app);
                return;
            }
            main().postDelayed(this, 500);
        }
    };
    private static Context pendingApp;

    private Vpn() {
    }

    static boolean required(String pkg) {
        return pkg != null && REQUIRED.contains(pkg);
    }

    /** True for point-to-point tunnel interface names (tun0, wg0, ppp0), excluding IP-in-IP devices like tunl0. */
    static boolean tunnelName(String name) {
        return name != null && name.matches("(tun|wg|ppp)\\d+");
    }

    /**
     * True for a real connected VPN tunnel IPv4 address — explicitly rejecting Surfshark's disconnected Kill-Switch
     * dummy sinkhole (`10.0.0.2/32`), which keeps `tun0` and `TRANSPORT_VPN` up while VPN is actually disconnected.
     */
    static boolean realTunnelIpv4(String hostAddress, int prefixLength) {
        if (hostAddress == null || hostAddress.isEmpty()) return false;
        if ("10.0.0.2".equals(hostAddress) && prefixLength >= 32) return false;
        if (hostAddress.startsWith("127.") || hostAddress.startsWith("169.254.") || "0.0.0.0".equals(hostAddress)) return false;
        return true;
    }

    /** True while an actual connected VPN tunnel is up (not disconnected or sitting on a Kill-Switch sinkhole). */
    static boolean on(Context c) {
        boolean sawTunnelIf = false;
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            while (ifs != null && ifs.hasMoreElements()) {
                NetworkInterface ni = ifs.nextElement();
                if (!tunnelName(ni.getName()) || !ni.isUp()) continue;
                sawTunnelIf = true;
                for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress addr = ia.getAddress();
                    if (addr instanceof Inet4Address && realTunnelIpv4(addr.getHostAddress(), ia.getNetworkPrefixLength())) {
                        return true;
                    }
                }
            }
            // If tun0 exists (e.g., Surfshark Kill Switch 10.0.0.2/32) with no real tunnel IPv4, VPN is disconnected!
            if (sawTunnelIf) return false;
        } catch (Throwable ignored) {
        }
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                for (Network n : cm.getAllNetworks()) {
                    NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                    if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
                    LinkProperties lp = cm.getLinkProperties(n);
                    if (lp == null) continue;
                    for (LinkAddress la : lp.getLinkAddresses()) {
                        InetAddress addr = la.getAddress();
                        if (addr instanceof Inet4Address && realTunnelIpv4(addr.getHostAddress(), la.getPrefixLength())) {
                            return true;
                        }
                    }
                }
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

    static Intent firstInstalled(Context c) {
        for (String[] app : APPS) {
            Intent i = launch(c, app);
            if (i != null) return i;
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
        return on(c) ? "On" : installed(c) == 0 ? "Set up" : "Off";
    }

    private static String componentOf(Intent i) {
        return i != null && i.getComponent() != null ? i.getComponent().flattenToShortString() : null;
    }

    static void launchPackage(Context c, String pkg) {
        PackageManager pm = c.getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        if (i == null) return;
        String cmp = componentOf(i);
        if (cmp != null) Log.i("TvHomeCmd", "start-cmp:" + cmp);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Strict gate: runs `go` immediately when `pkg` needs no VPN or the VPN is already up. Otherwise refuses to open
     * `pkg`, opens the installed VPN client first, and automatically runs `go` the moment the VPN connects.
     */
    static void gate(Context ctx, String pkg, String label, boolean plainPackage, Runnable go) {
        if (!required(pkg) || on(ctx)) {
            go.run();
            return;
        }
        connectThen(ctx, pkg, label, plainPackage, go);
    }

    static void connectThen(final Context ctx, final String pkg, final String label, final boolean plainPackage, final Runnable go) {
        final Context app = ctx.getApplicationContext();
        final String title = label == null || label.isEmpty() ? "Netflix" : label;
        final Intent vpn = firstInstalled(app);
        if ("com.netflix.ninja".equals(pkg)) Log.i("TvHomeCmd", "block-netflix");
        main().post(() -> {
            clearPending(app);
            if (vpn == null) {
                Toast.makeText(app, "VPN required — install Surfshark or NordVPN before opening " + title, Toast.LENGTH_LONG).show();
                return;
            }
            pendingApp = app;
            pendingGo = go;
            pendingPkg = pkg;
            pendingLabel = title;
            pendingPlainPackage = plainPackage;
            pendingStartedAt = System.currentTimeMillis();
            pendingUntil = pendingStartedAt + WAIT_MAX_MS;
            try {
                ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null) {
                    NetworkRequest req = new NetworkRequest.Builder()
                            .addTransportType(NetworkCapabilities.TRANSPORT_VPN)
                            .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                            .build();
                    pendingCallback = new ConnectivityManager.NetworkCallback() {
                        @Override
                        public void onAvailable(Network network) {
                            main().post(() -> {
                                if (pendingGo != null && on(app)) finishPending(app);
                            });
                        }

                        @Override
                        public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                            main().post(() -> {
                                if (pendingGo != null && on(app)) finishPending(app);
                            });
                        }
                    };
                    cm.registerNetworkCallback(req, pendingCallback);
                }
            } catch (Throwable ignored) {
            }
            main().postDelayed(POLL, 500);
            Toast.makeText(app, "Connect VPN first — " + title + " will open automatically once connected", Toast.LENGTH_LONG).show();
            String cmp = componentOf(vpn);
            if (cmp != null) Log.i("TvHomeCmd", "start-cmp:" + cmp);
            vpn.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                app.startActivity(vpn);
            } catch (Throwable ignored) {
            }
        });
    }

    /** Called when an external button (such as the remote's Netflix key) tries to open Netflix while VPN is off. */
    static void interceptExternalNetflix(Context ctx) {
        long now = System.currentTimeMillis();
        if (now - lastInterceptAt < 1500) return;
        lastInterceptAt = now;
        final Context app = ctx.getApplicationContext();
        connectThen(app, "com.netflix.ninja", "Netflix", true, () -> launchPackage(app, "com.netflix.ninja"));
    }

    /**
     * Called when the home screen resumes: if the user left the VPN app without connecting, cancels the pending
     * Netflix launch and returns its name so the user knows it stayed closed.
     */
    static String cancelIfReturnedWithoutVpn(Context ctx) {
        Context app = ctx.getApplicationContext();
        if (pendingGo == null) return null;
        if (on(app)) {
            finishPending(app);
            return null;
        }
        if (System.currentTimeMillis() - pendingStartedAt > 1800) {
            String title = pendingLabel;
            clearPending(app);
            return title;
        }
        return null;
    }

    private static void finishPending(Context app) {
        Runnable go = pendingGo;
        String pkg = pendingPkg;
        String title = pendingLabel;
        boolean plain = pendingPlainPackage;
        clearPending(app);
        if (go == null) return;
        Toast.makeText(app, "VPN connected — opening " + title, Toast.LENGTH_SHORT).show();
        if (plain && pkg != null) {
            launchPackage(app, pkg);
        } else {
            go.run();
        }
    }

    static void clearPending(Context app) {
        main().removeCallbacks(POLL);
        if (pendingCallback != null && app != null) {
            try {
                ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm != null) cm.unregisterNetworkCallback(pendingCallback);
            } catch (Throwable ignored) {
            }
        }
        pendingCallback = null;
        pendingGo = null;
        pendingPkg = null;
        pendingLabel = null;
        pendingPlainPackage = false;
    }
}
