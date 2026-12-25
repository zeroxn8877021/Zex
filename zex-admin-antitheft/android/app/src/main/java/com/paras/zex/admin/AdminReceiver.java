package com.paras.zex.admin;

import android.app.admin.DeviceAdminReceiver;
import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

public class AdminReceiver extends DeviceAdminReceiver {
    public static ComponentName component(Context c) {
        return new ComponentName(c, AdminReceiver.class);
    }
    public static boolean isActive(Context c) {
        DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
        return dpm != null && dpm.isAdminActive(component(c));
    }
    public static void applyPolicies(Context c) {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) c.getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm != null && dpm.isAdminActive(component(c))) {
                dpm.setPasswordQuality(component(c), DevicePolicyManager.PASSWORD_QUALITY_NUMERIC);
                dpm.setPasswordMinimumLength(component(c), 4);
            }
        } catch (Exception ignored) {}
    }

    @Override public void onEnabled(Context context, Intent intent) {
        applyPolicies(context);
        new Prefs(context).addAlert("Device Admin activated");
        Api.reportAsync(context, "event", "Device Admin activated");
    }
    @Override public void onDisabled(Context context, Intent intent) {
        new Prefs(context).addAlert("Device Admin deactivated");
        Api.reportAsync(context, "event", "Device Admin deactivated");
    }
    @Override public CharSequence onDisableRequested(Context context, Intent intent) {
        return "Turning this off removes lock, wipe and wrong-PIN photo protection from Zex Admin.";
    }

    @Override public void onPasswordFailed(Context context, Intent intent) {
        Prefs p = new Prefs(context);
        p.addAlert("Wrong PIN / password attempt on lock screen");
        Loc.refreshLastKnown(context);
        Api.reportAsync(context, "wrong_pin", "Wrong PIN attempt");
        if (p.opt("wrongPinPhoto", true) && PhotoCapture.hasPermission(context)) {
            final Context app = context.getApplicationContext();
            PhotoCapture.captureFront(app, base64 -> {
                if (base64 != null) {
                    Api.IO.execute(() -> Api.report(app, "photo", "Wrong PIN photo", base64, 20000));
                    new Prefs(app).addAlert("Wrong-PIN photo captured and sent");
                } else {
                    new Prefs(app).addAlert("Wrong-PIN photo could not be captured");
                }
            });
        }
    }
    @Override public void onPasswordSucceeded(Context context, Intent intent) {
        // Nothing to report for a correct unlock.
    }
}
