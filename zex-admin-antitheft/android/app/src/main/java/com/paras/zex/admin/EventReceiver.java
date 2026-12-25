package com.paras.zex.admin;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.provider.Settings;

public class EventReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (action == null) return;
        Prefs p = new Prefs(context);
        switch (action) {
            case Intent.ACTION_BOOT_COMPLETED:
            case "android.intent.action.QUICKBOOT_POWERON": {
                p.addAlert("Phone restarted (boot)");
                if (p.protectionOn() && p.opt("autoStart", true)) {
                    try { GuardService.start(context); } catch (Exception ignored) {}
                }
                Loc.refreshLastKnown(context);
                Api.reportAsync(context, "boot", "Phone booted");
                GuardService.notifyAlert(context, "Zex Admin", "Phone restarted — protection " + (p.protectionOn() ? "resumed" : "is off"));
                break;
            }
            case Intent.ACTION_SHUTDOWN:
            case Intent.ACTION_REBOOT: {
                // Android does not let any normal app block power-off. Best legal
                // effort: report last location immediately, then optional ring/lock.
                p.addAlert("Phone is shutting down — last location reported");
                Loc.refreshLastKnown(context);
                final PendingResult pending = goAsync();
                final Context app = context.getApplicationContext();
                Api.IO.execute(() -> {
                    Api.report(app, "shutdown", "Phone shutting down", null, 4000);
                    pending.finish();
                });
                if (p.protectionOn() && p.opt("shutdownRing", false)) {
                    AlarmPlayer.start(context);
                }
                break;
            }
            case Intent.ACTION_BATTERY_LOW: {
                p.addAlert("Battery low (" + Api.batteryPercent(context) + "%)");
                Loc.refreshLastKnown(context);
                Api.reportAsync(context, "battery_low", "Battery low");
                break;
            }
            case Intent.ACTION_AIRPLANE_MODE_CHANGED: {
                boolean on = Settings.Global.getInt(context.getContentResolver(),
                        Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
                p.addAlert("Airplane mode " + (on ? "turned ON" : "turned OFF"));
                Loc.refreshLastKnown(context);
                Api.reportAsync(context, "airplane", "Airplane mode " + (on ? "on" : "off"));
                break;
            }
            case "android.intent.action.SIM_STATE_CHANGED": {
                String now = Api.simHash(context);
                String old = p.simHash();
                if (!now.isEmpty() && !old.isEmpty() && !old.equals(now) && p.opt("simAlert", true)) {
                    p.setSimHash(now);
                    p.addAlert("SIM change detected");
                    Loc.refreshLastKnown(context);
                    Api.reportAsync(context, "sim_change", "SIM card changed");
                } else if (!now.isEmpty() && old.isEmpty()) {
                    p.setSimHash(now);
                }
                break;
            }
            case Intent.ACTION_USER_PRESENT: {
                if (p.protectionOn()) {
                    try { GuardService.start(context); } catch (Exception ignored) {}
                }
                break;
            }
        }
    }
}
