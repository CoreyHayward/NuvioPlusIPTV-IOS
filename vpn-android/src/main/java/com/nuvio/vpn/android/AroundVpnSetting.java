package com.nuvio.vpn.android;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * "App information around the VPN": "Off" (the default) or "When it fails", per Nuvio profile and
 * kept on this device only. What it allows is decided by the app; this only keeps the choice.
 */
public final class AroundVpnSetting {
    private static final String PREFS = "nuvio_around_vpn";
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    private AroundVpnSetting() {}

    /** Off until this profile turns it on, and until the saved settings and the profile are known. */
    public static boolean whenItFails() {
        return isOn(prefs(), VpnPlaybackProtection.activeUserProfile());
    }

    public static boolean isOn(SharedPreferences saved, int profile) {
        return saved != null && profile > 0 && saved.getBoolean("on_" + profile, false);
    }

    public static void setWhenItFails(boolean value) {
        SharedPreferences saved = prefs();
        if (saved == null) return;
        saved.edit().putBoolean("on_" + VpnPlaybackProtection.activeUserProfile(), value).apply();
        for (Runnable listener : listeners) listener.run();
    }

    public static void observe(Runnable listener) { listeners.add(listener); }

    private static SharedPreferences prefs() {
        Context app = VpnPlaybackProtection.application;
        return app == null ? null : app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
