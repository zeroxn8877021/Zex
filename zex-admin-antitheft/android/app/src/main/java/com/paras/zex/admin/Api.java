package com.paras.zex.admin;

import android.content.Context;
import android.os.BatteryManager;
import android.os.Build;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class Api {
    public static final String BASE = "https://zex-admin-antitheft.pages.dev";
    public static final ExecutorService IO = Executors.newCachedThreadPool();

    public static class Command {
        public String id = "", type = "", message = "";
    }

    /** Parse poll response. Kept pure so the logic test can mirror it. */
    public static List<Command> parseCommands(JSONObject resp) {
        List<Command> out = new ArrayList<>();
        if (resp == null) return out;
        JSONArray arr = resp.optJSONArray("commands");
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Command c = new Command();
            c.id = o.optString("id", "");
            c.type = o.optString("type", "");
            c.message = o.optString("message", "");
            if (!c.type.isEmpty()) out.add(c);
        }
        return out;
    }

    public static JSONObject post(String path, JSONObject body, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(BASE + path).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) { os.write(data); }
            int code = conn.getResponseCode();
            BufferedReader br = new BufferedReader(new InputStreamReader(
                    code >= 400 ? conn.getErrorStream() : conn.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(); String line;
            while ((line = br.readLine()) != null) sb.append(line);
            JSONObject resp = sb.length() > 0 ? new JSONObject(sb.toString()) : new JSONObject();
            resp.put("_http", code);
            return resp;
        } catch (Exception e) {
            try { return new JSONObject().put("ok", false).put("error", String.valueOf(e.getMessage())); }
            catch (Exception ex) { return new JSONObject(); }
        } finally { if (conn != null) conn.disconnect(); }
    }

    public static boolean register(Context ctx, String ownerPassword) {
        Prefs p = new Prefs(ctx);
        try {
            JSONObject b = new JSONObject();
            b.put("deviceId", p.deviceId());
            b.put("deviceName", p.deviceName());
            b.put("ownerPassword", ownerPassword == null ? "" : ownerPassword);
            b.put("deviceSecret", p.deviceSecret());
            b.put("activationCode", p.activationCode());
            JSONObject r = post("/api/register", b, 12000);
            // Already registered: sync activation code / name via authenticated update.
            if (!r.optBoolean("ok", false) && r.optInt("_http") == 409) {
                JSONObject u = new JSONObject();
                u.put("deviceId", p.deviceId());
                u.put("deviceSecret", p.deviceSecret());
                u.put("ownerPassword", ownerPassword == null ? "" : ownerPassword);
                u.put("activationCode", p.activationCode());
                u.put("deviceName", p.deviceName());
                r = post("/api/update-device", u, 12000);
            }
            boolean ok = r.optBoolean("ok", false);
            if (ok && r.has("mobileLast4") && !r.isNull("mobileLast4"))
                p.setMobileLast4(r.optString("mobileLast4", ""));
            if (r.has("activated")) p.setActivated(r.optBoolean("activated", false));
            if (ok) p.setRegistered(true);
            p.setLastSync(System.currentTimeMillis(), ok ? "Registered with server" : "Register failed: " + r.optString("error", "HTTP " + r.optInt("_http")));
            return ok;
        } catch (Exception e) { return false; }
    }

    /** Set (or remove with null/empty) mobile-number login identifier. Full number sent once over HTTPS; server stores only HMAC hash + last 4. */
    public static JSONObject updateMobile(Context ctx, String ownerPassword, String mobileNumber) {
        Prefs p = new Prefs(ctx);
        try {
            JSONObject u = new JSONObject();
            u.put("deviceId", p.deviceId());
            u.put("deviceSecret", p.deviceSecret());
            u.put("ownerPassword", ownerPassword == null ? "" : ownerPassword);
            if (mobileNumber == null || mobileNumber.trim().isEmpty()) u.put("mobileNumber", JSONObject.NULL);
            else u.put("mobileNumber", mobileNumber.trim());
            JSONObject r = post("/api/update-device", u, 12000);
            if (r.optBoolean("ok", false)) {
                if (r.isNull("mobileLast4")) p.setMobileLast4("");
                else if (r.has("mobileLast4")) p.setMobileLast4(r.optString("mobileLast4", ""));
            }
            return r;
        } catch (Exception e) {
            try { return new JSONObject().put("ok", false).put("error", String.valueOf(e.getMessage())); }
            catch (Exception ex) { return new JSONObject(); }
        }
    }

    public static int batteryPercent(Context ctx) {
        try {
            BatteryManager bm = (BatteryManager) ctx.getSystemService(Context.BATTERY_SERVICE);
            int v = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
            return v >= 0 ? v : -1;
        } catch (Exception e) { return -1; }
    }

    /** Hash of active SIM subscription ids (never sends raw ICCID/number). */
    public static String simHash(Context ctx) {
        try {
            SubscriptionManager sm = (SubscriptionManager) ctx.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE);
            if (sm == null) return "";
            List<SubscriptionInfo> list = sm.getActiveSubscriptionInfoList();
            if (list == null || list.isEmpty()) return "no-sim";
            StringBuilder sb = new StringBuilder();
            for (SubscriptionInfo si : list) {
                sb.append(si.getSubscriptionId()).append(":")
                  .append(si.getIccId() == null ? "" : si.getIccId()).append(";");
            }
            return Prefs.hash(sb.toString()).substring(0, 16);
        } catch (SecurityException e) { return ""; }
        catch (Exception e) { return ""; }
    }

    /** Send one report. type: location,event,photo,shutdown,boot,sim_change,wrong_pin,battery_low,airplane */
    public static boolean report(Context ctx, String type, String message, String photoBase64, int timeoutMs) {
        Prefs p = new Prefs(ctx);
        try {
            JSONObject b = new JSONObject();
            b.put("deviceId", p.deviceId());
            b.put("deviceSecret", p.deviceSecret());
            b.put("type", type);
            if (p.hasLocation()) {
                b.put("lat", p.lat()); b.put("lng", p.lng()); b.put("accuracy", p.acc());
            }
            b.put("battery", batteryPercent(ctx));
            b.put("sim", simHash(ctx));
            if (photoBase64 != null) b.put("photoBase64", photoBase64);
            b.put("message", message == null ? "" : message);
            b.put("ts", System.currentTimeMillis());
            JSONObject r = post("/api/report", b, timeoutMs);
            boolean ok = r.optBoolean("ok", false);
            if (r.has("activated")) p.setActivated(r.optBoolean("activated", false));
            p.setLastSync(System.currentTimeMillis(), ok ? "Report sent (" + type + ")" : "Report failed (" + type + ")");
            return ok;
        } catch (Exception e) { return false; }
    }

    public static void reportAsync(Context ctx, String type, String message) {
        final Context app = ctx.getApplicationContext();
        IO.execute(() -> report(app, type, message, null, 12000));
    }

    public static List<Command> poll(Context ctx) {
        Prefs p = new Prefs(ctx);
        try {
            JSONObject b = new JSONObject();
            b.put("deviceId", p.deviceId());
            b.put("deviceSecret", p.deviceSecret());
            JSONObject r = post("/api/poll", b, 12000);
            if (r.has("activated")) p.setActivated(r.optBoolean("activated", false));
            if (r.optBoolean("ok", false)) {
                p.setLastSync(System.currentTimeMillis(), "Connected — checked for commands");
                return parseCommands(r);
            }
            p.setLastSync(System.currentTimeMillis(), "Poll failed: " + r.optString("error", "HTTP " + r.optInt("_http")));
        } catch (Exception ignored) {}
        return new ArrayList<>();
    }

    public static void ack(Context ctx, String commandId, String status) {
        Prefs p = new Prefs(ctx);
        try {
            JSONObject b = new JSONObject();
            b.put("deviceId", p.deviceId());
            b.put("deviceSecret", p.deviceSecret());
            b.put("commandId", commandId);
            b.put("status", status);
            post("/api/ack", b, 12000);
        } catch (Exception ignored) {}
    }

    public static String modelLine() { return Build.MANUFACTURER + " " + Build.MODEL + " (Android " + Build.VERSION.RELEASE + ")"; }
}
