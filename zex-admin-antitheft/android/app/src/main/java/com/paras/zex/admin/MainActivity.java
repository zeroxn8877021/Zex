package com.paras.zex.admin;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Zex Admin anti-theft — visible legitimate owner app.
 * Material 3 style light-blue rounded cards, English, vector icons, no emoji.
 * Layout fits Samsung A31 (411dp wide): 16dp side padding, full-width cards.
 */
public class MainActivity extends Activity {
    static final int BLUE = Color.parseColor("#1E6FEB");
    static final int DARK = Color.parseColor("#0B2A5B");
    static final int INK = Color.parseColor("#12233F");
    static final int MUTED = Color.parseColor("#5A6E8C");
    static final int BG = Color.parseColor("#EAF3FF");
    static final int GREEN = Color.parseColor("#178A4C");
    static final int RED = Color.parseColor("#D64545");
    static final int AMBER = Color.parseColor("#B97A0B");

    private Prefs prefs;
    private LinearLayout content;
    private LinearLayout nav;
    private int tab = 0; // 0 Home, 1 Status, 2 Alerts, 3 Setup
    private String pendingOwnerPasswordForRegister = "";

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = new Prefs(this);
        prefs.deviceId(); prefs.deviceSecret(); prefs.activationCode();
        GuardService.createChannels(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        ScrollView scroll = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(18), dp(16), dp(18));
        scroll.addView(content);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(Color.WHITE);
        nav.setPadding(dp(8), dp(6), dp(8), dp(6));
        root.addView(nav, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);
        render();
    }

    @Override protected void onResume() {
        super.onResume();
        if (content != null) render();
    }

    // ---------- UI helpers ----------
    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }
    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(Color.WHITE, 20));
        c.setPadding(dp(18), dp(16), dp(18), dp(16));
        c.setElevation(dp(2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(14);
        c.setLayoutParams(lp);
        content.addView(c);
        animateIn(c, content.getChildCount());
        return c;
    }
    private void animateIn(View v, int index) {
        v.setAlpha(0f);
        v.setTranslationY(dp(24));
        v.animate().alpha(1f).translationY(0)
                .setDuration(380).setStartDelay(Math.min(index * 60L, 360))
                .setInterpolator(new DecelerateInterpolator()).start();
    }
    private TextView text(LinearLayout parent, String s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(dp(2), 1f);
        parent.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return t;
    }
    private TextView spaced(LinearLayout parent, String s, float size, int color, boolean bold, int topDp) {
        TextView t = text(parent, s, size, color, bold);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) t.getLayoutParams();
        lp.topMargin = dp(topDp);
        t.setLayoutParams(lp);
        return t;
    }
    private Button button(LinearLayout parent, String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(primary ? Color.WHITE : BLUE);
        GradientDrawable g = round(primary ? BLUE : Color.parseColor("#DCEBFF"), 14);
        b.setBackground(g);
        b.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        b.setLayoutParams(lp);
        parent.addView(b);
        return b;
    }
    private LinearLayout row(LinearLayout parent) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(r, new LinearLayout.LayoutParams(-1, -2));
        return r;
    }
    private ImageView icon(LinearLayout parent, int res, int sizeDp, int tint) {
        ImageView iv = new ImageView(this);
        iv.setImageResource(res);
        iv.setColorFilter(tint);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp));
        lp.rightMargin = dp(12);
        iv.setLayoutParams(lp);
        parent.addView(iv);
        return iv;
    }
    private TextView pill(LinearLayout parent, String label, boolean ok) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(12);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(ok ? GREEN : RED);
        t.setBackground(round(ok ? Color.parseColor("#DFF5E7") : Color.parseColor("#FDE3E3"), 20));
        t.setPadding(dp(10), dp(4), dp(10), dp(4));
        parent.addView(t, new LinearLayout.LayoutParams(-2, -2));
        return t;
    }
    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private void render() {
        content.removeAllViews();
        buildNav();
        switch (tab) {
            case 0: renderHome(); break;
            case 1: renderStatus(); break;
            case 2: renderAlerts(); break;
            default: renderSetup(); break;
        }
    }

    private void buildNav() {
        nav.removeAllViews();
        int[] icons = {R.drawable.ic_home, R.drawable.ic_pin, R.drawable.ic_bell, R.drawable.ic_settings};
        String[] labels = {"Home", "Status", "Alerts", "Setup"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(4), dp(6), dp(4), dp(6));
            if (tab == i) item.setBackground(round(Color.parseColor("#DCEBFF"), 16));
            ImageView iv = new ImageView(this);
            iv.setImageResource(icons[i]);
            iv.setColorFilter(tab == i ? BLUE : MUTED);
            item.addView(iv, new LinearLayout.LayoutParams(dp(24), dp(24)));
            TextView t = new TextView(this);
            t.setText(labels[i]);
            t.setTextSize(12);
            t.setGravity(Gravity.CENTER);
            t.setTextColor(tab == i ? BLUE : MUTED);
            if (tab == i) t.setTypeface(Typeface.DEFAULT_BOLD);
            item.addView(t);
            item.setOnClickListener(v -> { tab = idx; render(); });
            nav.addView(item, new LinearLayout.LayoutParams(0, -2, 1f));
        }
    }

    private void header() {
        LinearLayout h = row(content);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.bottomMargin = dp(14);
        h.setLayoutParams(hlp);
        FrameLayout badge = new FrameLayout(this);
        badge.setBackground(round(BLUE, 16));
        ImageView shield = new ImageView(this);
        shield.setImageResource(R.drawable.ic_shield);
        shield.setColorFilter(Color.WHITE);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.CENTER);
        badge.addView(shield, slp);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(52), dp(52));
        blp.rightMargin = dp(14);
        h.addView(badge, blp);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        h.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        text(col, "Zex Admin", 24, DARK, true);
        text(col, "Anti-theft protection for your phone", 13, MUTED, false);
        animateIn(h, 0);
    }

    // ---------- Home ----------
    private void renderHome() {
        header();
        boolean activated = prefs.activated();
        boolean on = prefs.protectionOn() && activated;

        LinearLayout status = card();
        LinearLayout r = row(status);
        icon(r, R.drawable.ic_shield, 30, on ? GREEN : (activated ? RED : AMBER));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        text(col, on ? "Protection is ON" : (activated ? "Protection is OFF" : "Waiting for activation"), 19, INK, true);
        text(col, on ? "Guard is running. Commands are checked every 20 seconds."
                : activated ? "Turn protection on to guard this phone."
                : "Code " + prefs.activationCode() + " admin panel mein dalo — device activate hone ke baad hi protection ON hoga.",
                13, MUTED, false);
        if (!activated) {
            Button goSetup = button(status, "Show activation code", true);
            goSetup.setOnClickListener(v -> { tab = 3; render(); });
        } else if (!prefs.hasOwnerPassword()) {
            spaced(status, "First set an owner password in Setup.", 13, AMBER, true, 8);
            Button goSetup = button(status, "Set owner password", true);
            goSetup.setOnClickListener(v -> { tab = 3; render(); });
        } else {
            Button toggle = button(status, on ? "Turn protection OFF" : "Turn protection ON", !on);
            toggle.setOnClickListener(v -> {
                if (on) passwordGate("Turn protection off", () -> {
                    prefs.setProtectionOn(false);
                    GuardService.stop(this);
                    prefs.addAlert("Protection turned OFF by owner");
                    render();
                });
                else startProtection();
            });
        }

        LinearLayout device = card();
        text(device, "This device", 16, INK, true);
        spaced(device, prefs.deviceName(), 14, MUTED, false, 4);
        LinearLayout idRow = row(device);
        TextView idText = new TextView(this);
        idText.setText("Device ID:  " + prefs.deviceId());
        idText.setTextSize(15);
        idText.setTypeface(Typeface.DEFAULT_BOLD);
        idText.setTextColor(DARK);
        idRow.addView(idText, new LinearLayout.LayoutParams(0, -2, 1f));
        Button copy = new Button(this);
        copy.setText("Copy");
        copy.setAllCaps(false);
        copy.setTextColor(BLUE);
        copy.setBackground(round(Color.parseColor("#DCEBFF"), 12));
        copy.setOnClickListener(v -> copyText(prefs.deviceId(), "Device ID copied"));
        idRow.addView(copy, new LinearLayout.LayoutParams(-2, -2));
        spaced(device, activated ? "Activated from admin panel." : "Not activated yet — activation code is in Setup.",
                13, activated ? GREEN : AMBER, true, 8);
        spaced(device, "Server: " + prefs.lastSyncNote() + (prefs.lastSync() > 0
                ? "  (" + new SimpleDateFormat("hh:mm a", Locale.US).format(new Date(prefs.lastSync())) + ")" : ""),
                13, MUTED, false, 4);

        LinearLayout quick = card();
        text(quick, "Quick actions", 16, INK, true);
        Button locate = button(quick, "Send location now", false);
        locate.setOnClickListener(v -> {
            toast("Finding location...");
            Loc.freshFix(this, 10000, ok -> Api.IO.execute(() -> {
                boolean sent = Api.report(this, "location", "Manual location from app", null, 12000);
                runOnUiThread(() -> { toast(sent ? "Location sent to server" : "Could not send — check internet / activation"); render(); });
            }));
        });
        Button ring = button(quick, AlarmPlayer.isRinging() ? "Stop alarm" : "Test ring alarm (full volume)", false);
        ring.setOnClickListener(v -> {
            if (AlarmPlayer.isRinging()) passwordGate("Stop alarm", () -> { AlarmPlayer.stop(this); render(); });
            else { AlarmPlayer.start(this); render(); }
        });
        Button lock = button(quick, "Lock phone now", false);
        lock.setOnClickListener(v -> {
            if (!AdminReceiver.isActive(this)) { toast("Activate Device Admin first (Status tab)"); tab = 1; render(); return; }
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
            if (dpm != null) dpm.lockNow();
        });
        if (!prefs.lockMessage().isEmpty()) {
            spaced(quick, "Lock message on screen: \"" + prefs.lockMessage() + "\"", 13, AMBER, true, 10);
            Button show = button(quick, "Show lock message screen", false);
            show.setOnClickListener(v -> startActivity(new Intent(this, LockMessageActivity.class)));
        }
    }

    private void startProtection() {
        if (!prefs.activated()) {
            toast("Pehle admin panel se device activate karo — code Setup mein hai");
            tab = 3; render(); return;
        }
        if (!AdminReceiver.isActive(this)) {
            toast("Activate Device Admin first (Status tab)");
            tab = 1; render(); return;
        }
        prefs.setProtectionOn(true);
        prefs.addAlert("Protection turned ON");
        GuardService.start(this);
        Api.reportAsync(this, "event", "Protection turned ON");
        toast("Protection is ON");
        render();
    }

    // ---------- Status / permissions ----------
    private void renderStatus() {
        header();
        LinearLayout loc = card();
        text(loc, "Location", 16, INK, true);
        if (prefs.hasLocation()) {
            spaced(loc, String.format(Locale.US, "%.6f, %.6f  (±%.0f m)", prefs.lat(), prefs.lng(), prefs.acc()), 15, DARK, true, 6);
            spaced(loc, "Updated " + new SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(new Date(prefs.locTs())), 13, MUTED, false, 2);
            Button maps = button(loc, "Open in Maps", false);
            maps.setOnClickListener(v -> {
                Intent i = new Intent(Intent.ACTION_VIEW,
                        Uri.parse("geo:" + prefs.lat() + "," + prefs.lng() + "?q=" + prefs.lat() + "," + prefs.lng() + "(Zex Admin)"));
                try { startActivity(i); } catch (Exception e) { toast("No maps app found"); }
            });
        } else {
            spaced(loc, "No location yet. Allow location permission, then tap Send location now on Home.", 13, MUTED, false, 6);
        }
        spaced(loc, "Battery: " + Api.batteryPercent(this) + "%   •   SIM: " + (Api.simHash(this).isEmpty() ? "permission needed" : "detected"), 13, MUTED, false, 8);

        LinearLayout perms = card();
        text(perms, "Permissions and protection setup", 16, INK, true);
        spaced(perms, "Every item below is needed for a protection feature. Tap Grant and allow it.", 13, MUTED, false, 4);

        permRow(perms, R.drawable.ic_shield, "Device Admin",
                "Lock, wipe and wrong-PIN photo. Also stops normal uninstall.",
                AdminReceiver.isActive(this), () -> {
                    Intent i = new Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN);
                    i.putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, AdminReceiver.component(this));
                    i.putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            "Zex Admin anti-theft: lock, locate, ring, wrong-PIN photo and SIM alerts for your own phone.");
                    startActivity(i);
                });
        permRow(perms, R.drawable.ic_pin, "Location (while using app)",
                "Needed to report where the phone is.",
                Loc.hasForeground(this), () ->
                        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 11));
        permRow(perms, R.drawable.ic_pin, "Background location (Allow all the time)",
                "Needed so location reports work when the app is closed.",
                Loc.hasBackground(this), () -> {
                    if (!Loc.hasForeground(this)) {
                        toast("Allow location first, then choose Allow all the time");
                        requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 11);
                    } else if (Build.VERSION.SDK_INT >= 29) {
                        requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION}, 12);
                    }
                });
        permRow(perms, R.drawable.ic_camera, "Camera",
                "Front photo after wrong PIN attempts.",
                PhotoCapture.hasPermission(this), () ->
                        requestPermissions(new String[]{Manifest.permission.CAMERA}, 13));
        if (Build.VERSION.SDK_INT >= 33) {
            permRow(perms, R.drawable.ic_bell, "Notifications",
                    "Protection status and security alerts.",
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
                    () -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 14));
        }
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        boolean batteryOk = pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
        permRow(perms, R.drawable.ic_battery, "Battery: unrestricted",
                "Stops Android from sleeping the guard service.",
                batteryOk, () -> {
                    Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            Uri.parse("package:" + getPackageName()));
                    try { startActivity(i); } catch (Exception e) {
                        startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                    }
                });
        permRow(perms, R.drawable.ic_sim, "Phone / SIM access",
                "Detects when the SIM card is changed.",
                checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED,
                () -> requestPermissions(new String[]{Manifest.permission.READ_PHONE_STATE}, 15));
    }

    private void permRow(LinearLayout parent, int iconRes, String title, String desc, boolean ok, Runnable grant) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackground(round(Color.parseColor("#F2F7FF"), 16));
        wrap.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-1, -2);
        wlp.topMargin = dp(10);
        wrap.setLayoutParams(wlp);
        parent.addView(wrap);
        LinearLayout r = row(wrap);
        icon(r, iconRes, 26, ok ? GREEN : BLUE);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        text(col, title, 15, INK, true);
        text(col, desc, 12, MUTED, false);
        pill(r, ok ? "ON" : "OFF", ok);
        if (!ok) {
            Button g = button(wrap, "Grant", true);
            g.setOnClickListener(v -> grant.run());
        }
    }

    // ---------- Alerts ----------
    private void renderAlerts() {
        header();
        LinearLayout card = card();
        text(card, "Security alerts", 16, INK, true);
        String[] alerts = prefs.alerts();
        if (alerts.length == 0) {
            spaced(card, "No alerts yet. Wrong PIN, SIM change, boot, shutdown and remote commands will appear here.", 13, MUTED, false, 6);
        } else {
            for (String a : alerts) spaced(card, a, 13, INK, false, 8);
        }
        Button test = button(card, "Send test report to server", false);
        test.setOnClickListener(v -> Api.IO.execute(() -> {
            Loc.refreshLastKnown(this);
            boolean sent = Api.report(this, "event", "Test report from app", null, 12000);
            runOnUiThread(() -> { toast(sent ? "Test report sent" : "Failed — check internet / activation"); render(); });
        }));
        if (alerts.length > 0) {
            Button clear = button(card, "Clear alerts", false);
            clear.setOnClickListener(v -> passwordGate("Clear alerts", () -> { prefs.clearAlerts(); render(); }));
        }
    }

    // ---------- Setup ----------
    private void renderSetup() {
        header();

        // Activation code card (big digits)
        LinearLayout act = card();
        LinearLayout r = row(act);
        icon(r, R.drawable.ic_lock, 28, prefs.activated() ? GREEN : AMBER);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        text(col, "Device activation", 16, INK, true);
        text(col, prefs.activated() ? "This device is activated." : "Waiting for activation", 13,
                prefs.activated() ? GREEN : AMBER, true);
        TextView code = new TextView(this);
        code.setText(prefs.activationCode());
        code.setTextSize(54);
        code.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        code.setTextColor(DARK);
        code.setGravity(Gravity.CENTER);
        code.setLetterSpacing(0.35f);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.topMargin = dp(10);
        code.setLayoutParams(clp);
        act.addView(code);
        if (!prefs.activated()) {
            TextView wait = spaced(act, "Waiting for activation — code " + prefs.activationCode()
                    + " admin panel mein dalo. Device activate hone ke baad hi protection features ON honge.",
                    13, MUTED, false, 6);
            wait.setGravity(Gravity.CENTER);
        }
        Button copyCode = button(act, "Copy activation code", false);
        copyCode.setOnClickListener(v -> copyText(prefs.activationCode(), "Activation code copied"));
        Button check = button(act, "Check activation now", true);
        check.setOnClickListener(v -> {
            toast("Checking with server...");
            Api.IO.execute(() -> {
                Api.poll(this);
                runOnUiThread(() -> {
                    toast(prefs.activated() ? "Device activated" : "Still waiting — admin panel mein code dalo");
                    render();
                });
            });
        });
        Button custom = button(act, "Set my own code", true);
        custom.setOnClickListener(v -> {
            if (prefs.hasOwnerPassword()) {
                passwordGateWithValue("Set my own activation code", pw -> customCodeDialog(pw));
            } else customCodeDialog("");
        });
        Button regen = button(act, "Generate random code", false);
        regen.setOnClickListener(v -> {
            if (prefs.hasOwnerPassword()) {
                passwordGateWithValue("Generate random activation code", pw -> regenerateCode(pw));
            } else regenerateCode("");
        });
        spaced(act, "Choose your own 4-digit code or generate a random one — it is up to you. This code is separate from your owner password. Changing it means the device must be activated again from the admin panel with the new code. Avoid easy codes like 1234 or 0000.", 12, MUTED, false, 8);

        // Mobile-number login card (privacy: server stores hash + last 4 only)
        LinearLayout mob = card();
        text(mob, "Mobile number login", 16, INK, true);
        String last4 = prefs.mobileLast4();
        spaced(mob, last4.isEmpty()
                ? "Optional: add your mobile number so you can login on the website with your number instead of the Device ID."
                : "Website login number: \u2022\u2022\u2022\u2022" + last4 + " — you can login with this number or the Device ID.",
                13, MUTED, false, 4);
        spaced(mob, "Privacy: your full number is never stored on the server. Only a secure hash and the last 4 digits are kept, and the number is never shown to anyone.", 12, MUTED, false, 4);
        Button setMobile = button(mob, last4.isEmpty() ? "Add mobile number" : "Change mobile number", true);
        setMobile.setOnClickListener(v -> {
            if (!prefs.hasOwnerPassword()) { toast("Set owner password first"); return; }
            passwordGateWithValue("Mobile number login", pw -> mobileDialog(pw));
        });
        if (!last4.isEmpty()) {
            Button removeMobile = button(mob, "Remove mobile number", false);
            removeMobile.setOnClickListener(v -> passwordGateWithValue("Remove mobile number", pw -> {
                toast("Removing...");
                Api.IO.execute(() -> {
                    org.json.JSONObject res = Api.updateMobile(this, pw, null);
                    runOnUiThread(() -> {
                        toast(res.optBoolean("ok", false) ? "Mobile number removed" : "Failed: " + res.optString("error", "check internet"));
                        render();
                    });
                });
            }));
        }

        // Owner password card
        LinearLayout pwCard = card();
        text(pwCard, "Owner password", 16, INK, true);
        spaced(pwCard, prefs.hasOwnerPassword()
                ? "Owner password is set. It protects turning protection off, stopping the alarm and deactivating Device Admin."
                : "Set an owner password. It protects turning protection off, stopping the alarm and deactivating Device Admin. Keep it secret — it cannot be recovered from the app.",
                13, MUTED, false, 4);
        Button setPw = button(pwCard, prefs.hasOwnerPassword() ? "Change owner password" : "Set owner password", true);
        setPw.setOnClickListener(v -> setOwnerPasswordFlow());

        // Device + server card
        LinearLayout server = card();
        text(server, "Device and server", 16, INK, true);
        spaced(server, "Device ID: " + prefs.deviceId(), 14, DARK, true, 6);
        spaced(server, "Device name: " + prefs.deviceName(), 13, MUTED, false, 2);
        spaced(server, Api.modelLine(), 13, MUTED, false, 2);
        spaced(server, "Server: zex-admin-antitheft.pages.dev", 13, MUTED, false, 2);
        spaced(server, "Status: " + (prefs.registered() ? "Registered" : "Not registered yet")
                + "  •  " + prefs.lastSyncNote(), 13, MUTED, false, 2);
        Button rename = button(server, "Rename device", false);
        rename.setOnClickListener(v -> {
            EditText input = inputField("Device name", false);
            input.setText(prefs.deviceName());
            new AlertDialog.Builder(this).setTitle("Device name").setView(input)
                    .setPositiveButton("Save", (d, w) -> {
                        String n = input.getText().toString().trim();
                        if (!n.isEmpty()) { prefs.setDeviceName(n); render(); }
                    }).setNegativeButton("Cancel", null).show();
        });
        Button register = button(server, "Register / sync with server", true);
        register.setOnClickListener(v -> {
            if (!prefs.hasOwnerPassword()) { toast("Set owner password first"); return; }
            passwordGateWithValue("Register with server", pw -> {
                toast("Registering...");
                Api.IO.execute(() -> {
                    boolean ok = Api.register(this, pw);
                    runOnUiThread(() -> {
                        toast(ok ? (prefs.activated() ? "Registered and activated" : "Registered — ab admin panel mein code " + prefs.activationCode() + " dalo")
                                 : "Register failed — check internet");
                        render();
                    });
                });
            });
        });

        // Feature toggles
        LinearLayout feat = card();
        text(feat, "Protection features", 16, INK, true);
        toggleRow(feat, "Wrong-PIN front photo", "Capture and send a front-camera photo after a wrong lock-screen PIN.", "wrongPinPhoto", true);
        toggleRow(feat, "SIM change alert", "Alert and report when the SIM card changes.", "simAlert", true);
        toggleRow(feat, "Auto-start after restart", "Resume protection automatically when the phone boots.", "autoStart", true);
        toggleRow(feat, "Shutdown guard alarm", "Ring loudly when the phone is being switched off. Android cannot fully block power-off.", "shutdownRing", false);

        // Honest limits + danger zone
        LinearLayout limits = card();
        text(limits, "Honest limits", 16, INK, true);
        spaced(limits, "• Power-off cannot be fully blocked by any normal Android app. On shutdown, Zex Admin immediately reports the last location (and rings if Shutdown guard alarm is on).", 13, MUTED, false, 6);
        spaced(limits, "• Uninstall is blocked while Device Admin is active. A person with the unlocked phone can still deactivate Device Admin from Android Settings — the owner password gate here protects the in-app path.", 13, MUTED, false, 4);
        spaced(limits, "• Remote wipe only runs from an authenticated owner command on the server, and erases the whole phone. There is no undo.", 13, RED, true, 4);
        spaced(limits, "• This is a visible owner app: the protection notification is always shown. There is no hidden mode.", 13, MUTED, false, 4);
        if (AdminReceiver.isActive(this)) {
            Button deactivate = button(limits, "Deactivate Device Admin (owner password)", false);
            deactivate.setOnClickListener(v -> passwordGate("Deactivate Device Admin", () -> {
                DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
                if (dpm != null) dpm.removeActiveAdmin(AdminReceiver.component(this));
                prefs.setProtectionOn(false);
                GuardService.stop(this);
                prefs.addAlert("Device Admin deactivated by owner");
                toast("Device Admin deactivated");
                render();
            }));
        }
    }

    private void mobileDialog(String ownerPassword) {
        EditText input = inputField("Mobile number (10 digits or +91...)", false);
        input.setInputType(InputType.TYPE_CLASS_PHONE);
        new AlertDialog.Builder(this).setTitle("Mobile number login")
                .setMessage("This number becomes your website login ID. It is stored only as a secure hash + last 4 digits — never in plain text.")
                .setView(input)
                .setPositiveButton("Save number", (d, w) -> {
                    String raw = input.getText().toString().trim();
                    String normalized = Prefs.normalizeMobile(raw);
                    if (normalized == null) { toast("Enter a valid mobile number"); return; }
                    toast("Saving...");
                    Api.IO.execute(() -> {
                        // Ensure device exists on server first, then set mobile.
                        Api.register(this, ownerPassword);
                        org.json.JSONObject r = Api.updateMobile(this, ownerPassword, normalized);
                        runOnUiThread(() -> {
                            toast(r.optBoolean("ok", false)
                                    ? "Saved — website par number se login kar sakte ho"
                                    : "Failed: " + r.optString("error", "check internet"));
                            render();
                        });
                    });
                }).setNegativeButton("Cancel", null).show();
    }

    private void customCodeDialog(String ownerPassword) {
        EditText input = inputField("Your 4-digit code (0000-9999)", false);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
        input.setGravity(Gravity.CENTER);
        input.setTextSize(28);
        new AlertDialog.Builder(this).setTitle("Set my own code")
                .setMessage("Type any 4 digits you want. The same code must be entered in the admin panel to activate this device.")
                .setView(input)
                .setPositiveButton("Save code", (d, w) -> {
                    String code = input.getText().toString().trim();
                    if (!Prefs.isValidActivationCode(code)) {
                        toast("Code must be exactly 4 digits");
                        return;
                    }
                    if (!prefs.setCustomActivationCode(code)) {
                        toast("Code must be exactly 4 digits");
                        return;
                    }
                    applyNewCode(code, ownerPassword, "Custom activation code set");
                }).setNegativeButton("Cancel", null).show();
    }

    private void regenerateCode(String ownerPassword) {
        String code = prefs.regenerateActivationCode();
        applyNewCode(code, ownerPassword, "Activation code regenerated");
    }

    private void applyNewCode(String code, String ownerPassword, String alertText) {
        prefs.setProtectionOn(false);
        GuardService.stop(this);
        prefs.addAlert(alertText);
        toast("New code: " + code + " — syncing with server");
        Api.IO.execute(() -> {
            boolean ok = Api.register(this, ownerPassword);
            runOnUiThread(() -> {
                toast(ok ? "New code synced — admin panel mein " + code + " dalo"
                         : "Code changed, but server sync failed — tap Register / sync");
                render();
            });
        });
        render();
    }

    private void toggleRow(LinearLayout parent, String title, String desc, String key, boolean def) {
        LinearLayout r = row(parent);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = dp(12);
        r.setLayoutParams(rlp);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
        text(col, title, 15, INK, true);
        text(col, desc, 12, MUTED, false);
        Switch sw = new Switch(this);
        sw.setChecked(prefs.opt(key, def));
        sw.setOnCheckedChangeListener((v, checked) -> prefs.setOpt(key, checked));
        r.addView(sw, new LinearLayout.LayoutParams(-2, -2));
    }

    // ---------- Password flows ----------
    private EditText inputField(String hint, boolean password) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setPadding(dp(16), dp(12), dp(16), dp(12));
        if (password) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return e;
    }
    private interface PwAction { void run(String pw); }

    private void passwordGate(String title, Runnable action) {
        passwordGateWithValue(title, pw -> action.run());
    }
    private void passwordGateWithValue(String title, PwAction action) {
        if (!prefs.hasOwnerPassword()) { toast("Set owner password first (Setup)"); tab = 3; render(); return; }
        EditText input = inputField("Owner password", true);
        new AlertDialog.Builder(this).setTitle(title).setView(input)
                .setPositiveButton("Confirm", (d, w) -> {
                    String pw = input.getText().toString();
                    if (prefs.checkOwnerPassword(pw)) action.run(pw);
                    else toast("Wrong owner password");
                }).setNegativeButton("Cancel", null).show();
    }

    private void setOwnerPasswordFlow() {
        if (prefs.hasOwnerPassword()) {
            passwordGateWithValue("Enter current owner password", oldPw -> newPasswordDialog());
        } else newPasswordDialog();
    }
    private void newPasswordDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), dp(8));
        EditText p1 = inputField("New owner password (min 4 characters)", true);
        EditText p2 = inputField("Repeat owner password", true);
        box.addView(p1); box.addView(p2);
        new AlertDialog.Builder(this).setTitle("Owner password").setView(box)
                .setPositiveButton("Save", (d, w) -> {
                    String a = p1.getText().toString(), b = p2.getText().toString();
                    if (a.length() < 4) { toast("Password must be at least 4 characters"); return; }
                    if (!a.equals(b)) { toast("Passwords do not match"); return; }
                    prefs.setOwnerPassword(a);
                    prefs.addAlert("Owner password set");
                    toast("Owner password saved — registering device");
                    Api.IO.execute(() -> {
                        boolean ok = Api.register(this, a);
                        runOnUiThread(() -> {
                            toast(ok ? "Registered — ab admin panel mein code " + prefs.activationCode() + " dalo"
                                     : "Password saved. Server register failed — check internet, then Register / sync");
                            render();
                        });
                    });
                    render();
                }).setNegativeButton("Cancel", null).show();
    }

    private void copyText(String value, String doneMsg) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("Zex Admin", value));
        toast(doneMsg);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        render();
    }
}
