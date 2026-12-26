package com.nuvio.vpn.android;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * "App information around the VPN": "When it fails" (the default) or "Never", per Nuvio profile and
 * kept on this device only. What it allows is decided by the app; this only keeps the choice.
 */
public final class AroundVpnSetting {
    private static final String PREFS = "nuvio_around_vpn";
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    private AroundVpnSetting() {}

    /** Before the profile is known, one profile's "Never" is enough to hold everyone back. */
    public static boolean whenItFails() {
        SharedPreferences saved = prefs();
        if (saved == null) return true;
        int profile = VpnPlaybackProtection.activeUserProfile();
        if (profile > 0) return !saved.getBoolean("never_" + profile, false);
        return !saved.getAll().containsValue(Boolean.TRUE);
    }

    public static void setWhenItFails(boolean value) {
        SharedPreferences saved = prefs();
        if (saved == null) return;
        saved.edit().putBoolean("never_" + VpnPlaybackProtection.activeUserProfile(), !value).apply();
        for (Runnable listener : listeners) listener.run();
    }

    public static void observe(Runnable listener) { listeners.add(listener); }

    private static SharedPreferences prefs() {
        Context app = VpnPlaybackProtection.application;
        return app == null ? null : app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
