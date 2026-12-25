package com.paras.zex.admin;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

public class Loc {
    public interface Callback { void done(boolean ok); }

    public static boolean hasForeground(Context c) {
        return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            || c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }
    public static boolean hasBackground(Context c) {
        if (android.os.Build.VERSION.SDK_INT < 29) return hasForeground(c);
        return c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Save best last-known location into prefs. Returns true if any location known. */
    public static boolean refreshLastKnown(Context ctx) {
        if (!hasForeground(ctx)) return new Prefs(ctx).hasLocation();
        try {
            LocationManager lm = (LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
            Location best = null;
            for (String provider : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER}) {
                try {
                    Location l = lm.getLastKnownLocation(provider);
                    if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
                } catch (Exception ignored) {}
            }
            if (best != null) {
                new Prefs(ctx).saveLocation(best.getLatitude(), best.getLongitude(), best.getAccuracy());
                return true;
            }
        } catch (Exception ignored) {}
        return new Prefs(ctx).hasLocation();
    }

    /** Ask for one fresh fix (GPS + network), give up after timeoutMs, then callback. */
    public static void freshFix(Context ctx, long timeoutMs, Callback cb) {
        final Context app = ctx.getApplicationContext();
        refreshLastKnown(app);
        if (!hasForeground(app)) { if (cb != null) cb.done(new Prefs(app).hasLocation()); return; }
        final LocationManager lm = (LocationManager) app.getSystemService(Context.LOCATION_SERVICE);
        final boolean[] finished = {false};
        final Handler handler = new Handler(Looper.getMainLooper());
        LocationListener listener = new LocationListener() {
            @Override public void onLocationChanged(Location l) {
                new Prefs(app).saveLocation(l.getLatitude(), l.getLongitude(), l.getAccuracy());
                finish(true);
            }
            @Override public void onStatusChanged(String p, int s, Bundle b) {}
            @Override public void onProviderEnabled(String p) {}
            @Override public void onProviderDisabled(String p) {}
            void finish(boolean ok) {
                if (finished[0]) return; finished[0] = true;
                handler.removeCallbacksAndMessages(null);
                try { lm.removeUpdates(this); } catch (Exception ignored) {}
                if (cb != null) cb.done(ok || new Prefs(app).hasLocation());
            }
        };
        try {
            boolean any = false;
            for (String provider : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                try {
                    if (lm.isProviderEnabled(provider)) {
                        lm.requestLocationUpdates(provider, 0, 0, listener, Looper.getMainLooper());
                        any = true;
                    }
                } catch (Exception ignored) {}
            }
            if (!any) { if (cb != null) cb.done(new Prefs(app).hasLocation()); return; }
            handler.postDelayed(() -> {
                if (!finished[0]) {
                    finished[0] = true;
                    try { lm.removeUpdates(listener); } catch (Exception ignored) {}
                    if (cb != null) cb.done(new Prefs(app).hasLocation());
                }
            }, timeoutMs);
        } catch (Exception e) {
            if (cb != null) cb.done(new Prefs(app).hasLocation());
        }
    }
}
