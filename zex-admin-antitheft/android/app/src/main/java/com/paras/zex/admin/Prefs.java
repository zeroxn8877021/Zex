package com.paras.zex.admin;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;

public class Prefs {
    private final SharedPreferences sp;
    public Prefs(Context c) { sp = c.getSharedPreferences("zex_admin", Context.MODE_PRIVATE); }

    public String deviceId() {
        String id = sp.getString("deviceId", null);
        if (id == null) {
            id = "ZEX-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.US);
            sp.edit().putString("deviceId", id).apply();
        }
        return id;
    }
    public String deviceSecret() {
        String s = sp.getString("deviceSecret", null);
        if (s == null) {
            byte[] b = new byte[24]; new SecureRandom().nextBytes(b);
            StringBuilder sb = new StringBuilder();
            for (byte x : b) sb.append(String.format(Locale.US, "%02x", x));
            s = sb.toString();
            sp.edit().putString("deviceSecret", s).apply();
        }
        return s;
    }
    public String deviceName() {
        return sp.getString("deviceName", Build.MANUFACTURER + " " + Build.MODEL);
    }
    public void setDeviceName(String n) { sp.edit().putString("deviceName", n).apply(); }

    public boolean hasOwnerPassword() { return sp.getString("ownerHash", null) != null; }
    public void setOwnerPassword(String pw) {
        String salt = UUID.randomUUID().toString();
        sp.edit().putString("ownerSalt", salt).putString("ownerHash", hash(salt + ":" + pw)).apply();
    }
    public boolean checkOwnerPassword(String pw) {
        if (pw == null) return false;
        String salt = sp.getString("ownerSalt", ""), h = sp.getString("ownerHash", null);
        return h != null && h.equals(hash(salt + ":" + pw));
    }
    public static String hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte x : d) sb.append(String.format(Locale.US, "%02x", x));
            return sb.toString();
        } catch (Exception e) { return ""; }
    }

    public boolean protectionOn() { return sp.getBoolean("protectionOn", false); }
    public void setProtectionOn(boolean v) { sp.edit().putBoolean("protectionOn", v).apply(); }
    public boolean registered() { return sp.getBoolean("registered", false); }
    public void setRegistered(boolean v) { sp.edit().putBoolean("registered", v).apply(); }

    /** 4-digit activation code shown in Setup; owner enters it in the admin panel. Separate from owner password. */
    public String activationCode() {
        String c = sp.getString("activationCode", null);
        if (c == null) c = regenerateActivationCode();
        return c;
    }
    public String regenerateActivationCode() {
        String c = String.format(Locale.US, "%04d", new SecureRandom().nextInt(10000));
        sp.edit().putString("activationCode", c).putBoolean("activated", false).apply();
        return c;
    }
    /** User-chosen activation code: exactly 4 digits (0000-9999). Returns false if invalid. */
    public boolean setCustomActivationCode(String code) {
        if (!isValidActivationCode(code)) return false;
        sp.edit().putString("activationCode", code).putBoolean("activated", false).apply();
        return true;
    }
    public static boolean isValidActivationCode(String code) {
        return code != null && code.matches("\\d{4}");
    }
    /** Only last 4 digits kept on phone for masked display; full number is never stored. */
    public String mobileLast4() { return sp.getString("mobileLast4", ""); }
    public void setMobileLast4(String v) { sp.edit().putString("mobileLast4", v == null ? "" : v).apply(); }
    /** Normalize: strip spaces/-/( ), 00->+, bare 10-digit -> +91. Returns null if invalid. */
    public static String normalizeMobile(String raw) {
        if (raw == null) return null;
        String v = raw.replaceAll("[\\s\\-()]", "");
        if (v.startsWith("00")) v = "+" + v.substring(2);
        if (v.matches("\\d{10}")) v = "+91" + v;
        if (v.matches("91\\d{10}")) v = "+" + v;
        return v.matches("\\+\\d{7,15}") ? v : null;
    }
    public boolean activated() { return sp.getBoolean("activated", false); }
    public void setActivated(boolean v) { sp.edit().putBoolean("activated", v).apply(); }

    public boolean opt(String key, boolean def) { return sp.getBoolean(key, def); }
    public void setOpt(String key, boolean v) { sp.edit().putBoolean(key, v).apply(); }

    public String lockMessage() { return sp.getString("lockMessage", ""); }
    public void setLockMessage(String m) { sp.edit().putString("lockMessage", m == null ? "" : m).apply(); }

    public String simHash() { return sp.getString("simHash", ""); }
    public void setSimHash(String h) { sp.edit().putString("simHash", h).apply(); }

    public void saveLocation(double lat, double lng, float acc) {
        sp.edit().putFloat("lat", (float) lat).putFloat("lng", (float) lng)
           .putFloat("acc", acc).putLong("locTs", System.currentTimeMillis()).apply();
    }
    public double lat() { return sp.getFloat("lat", 0f); }
    public double lng() { return sp.getFloat("lng", 0f); }
    public float acc() { return sp.getFloat("acc", 0f); }
    public long locTs() { return sp.getLong("locTs", 0); }
    public boolean hasLocation() { return locTs() > 0; }

    public void setLastSync(long ts, String note) {
        sp.edit().putLong("lastSync", ts).putString("lastSyncNote", note).apply();
    }
    public long lastSync() { return sp.getLong("lastSync", 0); }
    public String lastSyncNote() { return sp.getString("lastSyncNote", "Never synced"); }

    public synchronized void addAlert(String text) {
        String time = new SimpleDateFormat("dd MMM, hh:mm a", Locale.US).format(new Date());
        String old = sp.getString("alerts", "");
        String entry = time + "  •  " + text;
        String all = old.isEmpty() ? entry : entry + "\n" + old;
        String[] lines = all.split("\n");
        if (lines.length > 60) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 60; i++) { if (i > 0) sb.append("\n"); sb.append(lines[i]); }
            all = sb.toString();
        }
        sp.edit().putString("alerts", all).apply();
    }
    public String[] alerts() {
        String a = sp.getString("alerts", "");
        return a.isEmpty() ? new String[0] : a.split("\n");
    }
    public void clearAlerts() { sp.edit().remove("alerts").apply(); }
}
