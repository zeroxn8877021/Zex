package com.paras.zex.admin;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.admin.DevicePolicyManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import java.util.List;

/**
 * Visible foreground protection service: polls the owner server about every
 * 20 seconds for commands and reports location about every 2 minutes.
 * The ongoing notification is always shown — this is a legitimate owner app.
 */
public class GuardService extends Service {
    private volatile boolean running = false;
    private Thread worker;
    public static final String CHANNEL = "zex_guard";
    public static final String CHANNEL_ALERT = "zex_alerts";

    public static void start(Context c) {
        Intent i = new Intent(c, GuardService.class);
        if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
        else c.startService(i);
    }
    public static void stop(Context c) { c.stopService(new Intent(c, GuardService.class)); }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        createChannels(this);
        Notification n = buildNotification(this);
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(101, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        else startForeground(101, n);
        if (!running) {
            running = true;
            worker = new Thread(this::loop, "zex-guard");
            worker.start();
        }
        return START_STICKY;
    }

    @Override public void onDestroy() {
        running = false;
        if (worker != null) worker.interrupt();
        super.onDestroy();
    }

    private void loop() {
        long lastLocationReport = 0;
        while (running) {
            try {
                Prefs p = new Prefs(this);
                if (!p.protectionOn()) break;
                // Poll first so activation state stays fresh; protection features
                // (commands, SIM watch, location reports) run only after the
                // owner activates this device from the admin panel.
                List<Api.Command> commands = Api.poll(this);
                if (!p.activated()) {
                    try { Thread.sleep(20_000); } catch (InterruptedException e) { break; }
                    continue;
                }
                checkSim(p);
                for (Api.Command cmd : commands) handleCommand(cmd);
                long now = System.currentTimeMillis();
                if (now - lastLocationReport > 120_000) {
                    lastLocationReport = now;
                    Loc.freshFix(this, 8000, ok -> Api.reportAsync(this, "location", "Periodic location"));
                }
            } catch (Exception ignored) {}
            try { Thread.sleep(20_000); } catch (InterruptedException e) { break; }
        }
        stopForeground(true);
        stopSelf();
    }

    private void checkSim(Prefs p) {
        if (!p.opt("simAlert", true)) return;
        String now = Api.simHash(this);
        if (now.isEmpty()) return;
        String old = p.simHash();
        if (old.isEmpty()) { p.setSimHash(now); return; }
        if (!old.equals(now)) {
            p.setSimHash(now);
            p.addAlert("SIM change detected");
            Loc.refreshLastKnown(this);
            Api.reportAsync(this, "sim_change", "SIM card changed");
            notifyAlert(this, "SIM change detected", "The SIM in this phone was changed.");
        }
    }

    private void handleCommand(Api.Command cmd) {
        Prefs p = new Prefs(this);
        String status = "done";
        try {
            switch (cmd.type) {
                case "lock": {
                    if (!cmd.message.isEmpty()) p.setLockMessage(cmd.message);
                    p.addAlert("Remote lock command received");
                    showLockScreen(cmd.message, false);
                    lockNow();
                    break;
                }
                case "ring": {
                    p.addAlert("Remote ring command received");
                    AlarmPlayer.start(this);
                    showLockScreen(cmd.message.isEmpty() ? "This phone is being located by its owner." : cmd.message, true);
                    break;
                }
                case "stop_ring": {
                    AlarmPlayer.stop(this);
                    p.addAlert("Alarm stopped by owner command");
                    break;
                }
                case "locate": {
                    p.addAlert("Remote locate command received");
                    Loc.freshFix(this, 10000, ok -> Api.reportAsync(this, "location", "Locate command"));
                    break;
                }
                case "message": {
                    p.setLockMessage(cmd.message);
                    p.addAlert("Owner message shown on screen");
                    showLockScreen(cmd.message, false);
                    notifyAlert(this, "Message from owner", cmd.message);
                    break;
                }
                case "unlock_message": {
                    p.setLockMessage("");
                    AlarmPlayer.stop(this);
                    p.addAlert("Lock message cleared by owner");
                    break;
                }
                case "wipe": {
                    // Only ever runs from an authenticated owner command on the server.
                    p.addAlert("Remote wipe command received — erasing phone");
                    Api.ack(this, cmd.id, "wiping");
                    DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
                    if (dpm != null && AdminReceiver.isActive(this)) {
                        dpm.wipeData(0);
                    } else status = "failed: device admin not active";
                    return;
                }
                default:
                    status = "unknown command";
            }
        } catch (Exception e) {
            status = "failed: " + e.getMessage();
        }
        final String s = status;
        Api.IO.execute(() -> Api.ack(this, cmd.id, s));
    }

    public void lockNow() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
            if (dpm != null && AdminReceiver.isActive(this)) dpm.lockNow();
        } catch (Exception ignored) {}
    }

    private void showLockScreen(String message, boolean ringing) {
        Intent i = new Intent(this, LockMessageActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        i.putExtra("message", message == null ? "" : message);
        i.putExtra("ringing", ringing);
        try { startActivity(i); } catch (Exception ignored) {}
        notifyAlert(this, ringing ? "Zex Admin alarm" : "Zex Admin",
                message == null || message.isEmpty() ? "Owner command received" : message);
    }

    public static void createChannels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Zex Admin protection", NotificationManager.IMPORTANCE_LOW));
        nm.createNotificationChannel(new NotificationChannel(CHANNEL_ALERT, "Zex Admin alerts", NotificationManager.IMPORTANCE_HIGH));
    }

    public static Notification buildNotification(Context c) {
        Intent open = new Intent(c, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
        return b.setContentTitle("Zex Admin protection is ON")
                .setContentText("Anti-theft guard active — tap to open")
                .setSmallIcon(R.drawable.ic_shield)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
    }

    public static void notifyAlert(Context c, String title, String text) {
        createChannels(c);
        Intent open = new Intent(c, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, CHANNEL_ALERT) : new Notification.Builder(c);
        Notification n = b.setContentTitle(title).setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setSmallIcon(R.drawable.ic_shield)
                .setContentIntent(pi).setAutoCancel(true).build();
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        nm.notify((int) (System.currentTimeMillis() % 100000), n);
    }
}
