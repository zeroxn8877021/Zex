// Zex Admin Anti-Theft — website + backend (Cloudflare Pages Function / Worker)
// Storage binding: DB (Cloudflare D1, strongly consistent). Secret env: SESSION_SECRET.
// Passwords / device secrets / activation codes: salted SHA-256 hashes only.
// Mobile number: NEVER stored plain — only HMAC-SHA256 (SESSION_SECRET) + last 4 digits for masked display.

const MAX_EVENTS = 100;
const MAX_PHOTOS = 20;
const MAX_PHOTO_B64 = 700000; // ~525 KB image
const TOKEN_TTL_MS = 7 * 24 * 60 * 60 * 1000;
const LOGIN_MAX_FAILS = 10;
const LOGIN_LOCK_MS = 15 * 60 * 1000;
const GITHUB_URL = "https://github.com/zeroxn8877021/Zex/tree/zex-admin-antitheft/zex-admin-antitheft";
const APK_PATH = "/zex-admin-antitheft-v2.2.apk";
const APK_VERSION = "v2.2";
const SITE_URL = "https://zex-admin-antitheft.pages.dev";
const INDEXNOW_KEY = "284a8a80c69668ba94932310c18e1226"; // public IndexNow ownership key (not a secret)

const json = (o, s = 200) => new Response(JSON.stringify(o), {
  status: s,
  headers: { "content-type": "application/json", "access-control-allow-origin": "*", "cache-control": "no-store" },
});
const enc = new TextEncoder();
const hex = (buf) => [...new Uint8Array(buf)].map(b => b.toString(16).padStart(2, "0")).join("");
const b64url = (buf) => btoa(String.fromCharCode(...new Uint8Array(buf))).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const b64urlStr = (s) => b64url(enc.encode(s));
function unb64url(s) { s = s.replace(/-/g, "+").replace(/_/g, "/"); while (s.length % 4) s += "="; return atob(s); }
function randHex(n = 16) { const a = new Uint8Array(n); crypto.getRandomValues(a); return hex(a.buffer); }
async function sha256Hex(s) { return hex(await crypto.subtle.digest("SHA-256", enc.encode(s))); }
async function hashSecret(secret, salt) { return sha256Hex(salt + ":" + secret); }
function timingSafeEq(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length !== b.length) return false;
  let d = 0; for (let i = 0; i < a.length; i++) d |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return d === 0;
}
async function hmac(env, msg) {
  const key = await crypto.subtle.importKey("raw", enc.encode(env.SESSION_SECRET || ""), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return b64url(await crypto.subtle.sign("HMAC", key, enc.encode(msg)));
}
async function makeToken(env, deviceId, activated) {
  const payload = b64urlStr(JSON.stringify({ d: deviceId, act: activated === true, exp: Date.now() + TOKEN_TTL_MS }));
  return payload + "." + await hmac(env, payload);
}
async function verifyToken(env, token) {
  if (!token || typeof token !== "string" || !env.SESSION_SECRET) return null;
  const [payload, sig] = token.split(".");
  if (!payload || !sig) return null;
  if (!timingSafeEq(sig, await hmac(env, payload))) return null;
  try {
    const p = JSON.parse(unb64url(payload));
    if (!p.d || !p.exp || p.exp < Date.now()) return null;
    return { deviceId: p.d, activated: p.act === true };
  } catch { return null; }
}
const validId = (id) => typeof id === "string" && /^[A-Za-z0-9_-]{3,64}$/.test(id);
const getDevice = (env, id) => id ? env.DB.prepare("SELECT * FROM devices WHERE deviceId=?").bind(id).first() : null;
// Normalize mobile: strip spaces/-/( ) ; 00->+ ; bare 10-digit assumed India +91. Returns +<7-15 digits> or null.
function normalizeMobile(raw) {
  if (raw === null || raw === undefined) return null;
  let v = String(raw).replace(/[\s\-()]/g, "");
  if (v.startsWith("00")) v = "+" + v.slice(2);
  if (/^\d{10}$/.test(v)) v = "+91" + v;
  if (/^91\d{10}$/.test(v)) v = "+" + v;
  return /^\+\d{7,15}$/.test(v) ? v : null;
}
const looksLikeMobile = (v) => normalizeMobile(v) !== null && /^[+\d][\d\s\-()]*$/.test(String(v).trim());
async function mobileHash(env, normalized) {
  const key = await crypto.subtle.importKey("raw", enc.encode(env.SESSION_SECRET || ""), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return hex(await crypto.subtle.sign("HMAC", key, enc.encode("mobile:" + normalized)));
}
async function getDeviceByMobile(env, normalized) {
  if (!normalized) return null;
  return env.DB.prepare("SELECT * FROM devices WHERE mobileHash=?").bind(await mobileHash(env, normalized)).first();
}
function snapshot(dev){
  return { deviceId:dev.deviceId, deviceName:dev.deviceName, activated:!!dev.activated,
    mobileLast4:dev.mobileLast4||null, lastSeen:dev.lastSeen||null, battery:dev.battery??null,
    sim:dev.sim||null, simStatus:dev.sim?(dev.sim==="no-sim"?"No SIM":"SIM detected"):"Not reported yet",
    lastLocation:(dev.lastLat!==null&&dev.lastLat!==undefined)?{lat:dev.lastLat,lng:dev.lastLng,accuracy:dev.lastAccuracy,ts:dev.lastLocTs}:null,
    collectedAt:dev.lastLocTs||dev.lastSeen||null };
}
async function queueLocateOnLogin(env,dev){
  if(!dev.activated) return false;
  const pending=await env.DB.prepare("SELECT id FROM commands WHERE deviceId=? AND type='locate' AND status='pending' LIMIT 1").bind(dev.deviceId).first();
  if(pending) return false;
  await env.DB.prepare("INSERT INTO commands(id,deviceId,type,message,ts,status) VALUES(?,?, 'locate',NULL,?,'pending')").bind(randHex(8),dev.deviceId,Date.now()).run();
  await addEvent(env,dev.deviceId,{type:"login",message:"Owner connected — fresh location requested"});
  return true;
}
async function addEvent(env, deviceId, ev) {
  await env.DB.prepare("INSERT INTO events(deviceId,type,message,ts,lat,lng,accuracy,battery,sim,photo) VALUES(?,?,?,?,?,?,?,?,?,?)")
    .bind(deviceId, ev.type, ev.message ?? null, ev.ts || Date.now(), ev.lat ?? null, ev.lng ?? null,
          ev.accuracy ?? null, ev.battery ?? null, ev.sim ?? null, ev.photo ? 1 : 0).run();
  await env.DB.prepare("DELETE FROM events WHERE deviceId=? AND id NOT IN (SELECT id FROM events WHERE deviceId=? ORDER BY id DESC LIMIT ?)")
    .bind(deviceId, deviceId, MAX_EVENTS).run();
}
async function verifyDeviceSecret(dev, secret) {
  if (!dev || !secret) return false;
  return timingSafeEq(dev.deviceSecretHash, await hashSecret(String(secret), dev.deviceSecretSalt));
}

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    const p = url.pathname;
    if (req.method === "OPTIONS") return new Response(null, { headers: {
      "access-control-allow-origin": "*", "access-control-allow-methods": "GET,POST,OPTIONS",
      "access-control-allow-headers": "content-type,authorization" } });
    if (p === "/" || p === "/index.html") return new Response(HTML, { headers: { "content-type": "text/html;charset=utf-8", "cache-control": "public, max-age=0, must-revalidate" } });
    if (p === "/robots.txt") return new Response(
      "User-agent: *\nAllow: /\nDisallow: /api/\n\nSitemap: " + SITE_URL + "/sitemap.xml\n",
      { headers: { "content-type": "text/plain;charset=utf-8", "cache-control": "public, max-age=86400" } });
    if (p === "/sitemap.xml") return new Response(
      '<?xml version="1.0" encoding="UTF-8"?>\n<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">\n' +
      "  <url><loc>" + SITE_URL + "/</loc><changefreq>weekly</changefreq><priority>1.0</priority></url>\n</urlset>\n",
      { headers: { "content-type": "application/xml;charset=utf-8", "cache-control": "public, max-age=86400" } });
    if (p === "/" + INDEXNOW_KEY + ".txt") return new Response(INDEXNOW_KEY,
      { headers: { "content-type": "text/plain;charset=utf-8" } });
    if (p === "/manifest.webmanifest") return new Response(JSON.stringify({
      name: "Zex Admin Anti-Theft", short_name: "Zex Admin", start_url: "/", scope: "/",
      display: "standalone", background_color: "#f4f8ff", theme_color: "#0b57d0",
      icons: [{ src: "/icon.svg", sizes: "any", type: "image/svg+xml", purpose: "any" }],
    }), { headers: { "content-type": "application/manifest+json" } });
    if (p === "/icon.svg") return new Response(ICON_SVG, { headers: { "content-type": "image/svg+xml" } });
    if (p === "/sw.js") return new Response(
      "self.addEventListener('fetch',e=>{if(new URL(e.request.url).pathname.startsWith('/api/'))return;e.respondWith(fetch(e.request).catch(()=>caches.match('/')))});self.addEventListener('install',e=>{e.waitUntil(caches.open('zex-admin-v1').then(c=>c.addAll(['/','/manifest.webmanifest','/icon.svg'])));self.skipWaiting()});",
      { headers: { "content-type": "application/javascript" } });
    if (p === "/zex-admin-antitheft-v2.1.apk" || p === "/zex-admin-antitheft.apk" || p === "/download.apk")
      return Response.redirect(SITE_URL + APK_PATH, 302);
    if (p === APK_PATH) {
      // APK is hosted in D1 as base64 chunks (table apk_chunks, uploaded by deploy.py).
      if (!env.DB) return json({ ok: false, error: "APK storage unavailable" }, 503);
      const rows = await env.DB.prepare("SELECT data FROM apk_chunks ORDER BY idx").all();
      const parts = (rows.results || []).map(r => r.data);
      if (!parts.length) return json({ ok: false, error: "APK not uploaded yet", github: GITHUB_URL }, 404);
      const bin = atob(parts.join(""));
      const bytes = new Uint8Array(bin.length);
      for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
      return new Response(bytes, { headers: {
        "content-type": "application/vnd.android.package-archive",
        "content-disposition": 'attachment; filename="zex-admin-antitheft-v2.2.apk"',
        "content-length": String(bytes.length),
        "cache-control": "public, max-age=86400",
      } });
    }
    if (!p.startsWith("/api/")) return new Response("Not found", { status: 404 });
    if (!env.DB) return json({ error: "DB binding missing" }, 500);

    try {
      const body = req.method === "POST" ? await req.json().catch(() => ({})) : {};

      if (p === "/api/register" && req.method === "POST") {
        const { deviceId, deviceName, ownerPassword, deviceSecret, activationCode, mobileNumber } = body;
        if (!validId(deviceId)) return json({ error: "deviceId must be 3-64 chars: letters, numbers, - or _" }, 400);
        if (!ownerPassword || String(ownerPassword).length < 4) return json({ error: "ownerPassword too short (min 4)" }, 400);
        if (!deviceSecret || String(deviceSecret).length < 8) return json({ error: "deviceSecret too short (min 8)" }, 400);
        if (activationCode !== undefined && activationCode !== null && !/^\d{4}$/.test(String(activationCode)))
          return json({ error: "activationCode must be exactly 4 digits" }, 400);
        let mobile = null;
        if (mobileNumber !== undefined && mobileNumber !== null && String(mobileNumber).trim() !== "") {
          mobile = normalizeMobile(mobileNumber);
          if (!mobile) return json({ error: "mobileNumber invalid — use 10 digits or +country code" }, 400);
          if (await getDeviceByMobile(env, mobile)) return json({ error: "mobile number already used by another device" }, 409);
        }
        if (await getDevice(env, deviceId)) return json({ error: "deviceId already registered" }, 409);
        const pwSalt = randHex(), dsSalt = randHex(), actSalt = activationCode ? randHex() : null;
        const activated = activationCode ? 0 : 1;
        await env.DB.prepare(`INSERT INTO devices(deviceId,deviceName,ownerPasswordSalt,ownerPasswordHash,
          deviceSecretSalt,deviceSecretHash,activationCodeSalt,activationCodeHash,activated,createdAt,mobileHash,mobileLast4)
          VALUES(?,?,?,?,?,?,?,?,?,?,?,?)`)
          .bind(deviceId, String(deviceName || deviceId).slice(0, 80),
            pwSalt, await hashSecret(String(ownerPassword), pwSalt),
            dsSalt, await hashSecret(String(deviceSecret), dsSalt),
            actSalt, activationCode ? await hashSecret(String(activationCode), actSalt) : null,
            activated, Date.now(), mobile ? await mobileHash(env, mobile) : null, mobile ? mobile.slice(-4) : null).run();
        await addEvent(env, deviceId, { type: "registered",
          message: activated ? "Device registered" : "Device registered, waiting for activation code" });
        return json({ ok: true, deviceId, activated: !!activated, mobileLast4: mobile ? mobile.slice(-4) : null });
      }

      if (p === "/api/login" && req.method === "POST") {
        const identifier = String(body.identifier ?? body.deviceId ?? "").trim();
        const { ownerPassword } = body;
        let dev = null;
        if (looksLikeMobile(identifier)) dev = await getDeviceByMobile(env, normalizeMobile(identifier));
        if (!dev && validId(identifier)) dev = await getDevice(env, identifier);
        // Generic error: do not reveal whether mobile/Device ID exists (privacy).
        if (!dev) return json({ ok: false, error: "Wrong mobile/Device ID or password" }, 401);
        const deviceId = dev.deviceId;
        if (dev.loginLockedUntil && dev.loginLockedUntil > Date.now())
          return json({ ok: false, error: "Too many wrong attempts. Try again later." }, 429);
        const ok = ownerPassword && timingSafeEq(dev.ownerPasswordHash, await hashSecret(String(ownerPassword), dev.ownerPasswordSalt));
        if (!ok) {
          const fails = (dev.loginFails || 0) + 1;
          if (fails >= LOGIN_MAX_FAILS)
            await env.DB.prepare("UPDATE devices SET loginFails=0, loginLockedUntil=? WHERE deviceId=?")
              .bind(Date.now() + LOGIN_LOCK_MS, deviceId).run();
          else await env.DB.prepare("UPDATE devices SET loginFails=? WHERE deviceId=?").bind(fails, deviceId).run();
          return json({ ok: false, error: "Wrong mobile/Device ID or password" }, 401);
        }
        await env.DB.prepare("UPDATE devices SET loginFails=0, loginLockedUntil=0 WHERE deviceId=?").bind(deviceId).run();
        const freshRequested = await queueLocateOnLogin(env, dev);
        return json({ ok: true, token: await makeToken(env, deviceId, !!dev.activated),
                      deviceId, deviceName: dev.deviceName, activated: !!dev.activated,
                      mobileLast4: dev.mobileLast4 || null, lastData: snapshot(dev), freshRequested });
      }

      if (p === "/api/update-device" && req.method === "POST") {
        // App-authenticated update: activation code and/or mobile login identifier.
        const dev = validId(body.deviceId) ? await getDevice(env, body.deviceId) : null;
        if (!dev || !(await verifyDeviceSecret(dev, body.deviceSecret)))
          return json({ ok: false, error: "Invalid device or secret" }, 401);
        const pwOk = body.ownerPassword && timingSafeEq(dev.ownerPasswordHash,
          await hashSecret(String(body.ownerPassword), dev.ownerPasswordSalt));
        if (!pwOk) return json({ ok: false, error: "Wrong owner password" }, 401);
        const sets = [], binds = [];
        if (body.activationCode !== undefined) {
          if (!/^\d{4}$/.test(String(body.activationCode)))
            return json({ error: "activationCode must be exactly 4 digits" }, 400);
          const actSalt = randHex();
          sets.push("activationCodeSalt=?", "activationCodeHash=?", "activated=0",
                    "activationFails=0", "activationLockedUntil=0");
          binds.push(actSalt, await hashSecret(String(body.activationCode), actSalt));
        }
        let mobileLast4 = dev.mobileLast4 || null;
        if (body.mobileNumber !== undefined) {
          if (body.mobileNumber === null || String(body.mobileNumber).trim() === "") {
            sets.push("mobileHash=NULL", "mobileLast4=NULL"); mobileLast4 = null;
          } else {
            const mobile = normalizeMobile(body.mobileNumber);
            if (!mobile) return json({ error: "mobileNumber invalid — use 10 digits or +country code" }, 400);
            const other = await getDeviceByMobile(env, mobile);
            if (other && other.deviceId !== dev.deviceId)
              return json({ error: "mobile number already used by another device" }, 409);
            sets.push("mobileHash=?", "mobileLast4=?");
            binds.push(await mobileHash(env, mobile), mobile.slice(-4));
            mobileLast4 = mobile.slice(-4);
          }
        }
        if (body.deviceName) { sets.push("deviceName=?"); binds.push(String(body.deviceName).slice(0, 80)); }
        if (!sets.length) return json({ ok: true, activated: !!dev.activated, mobileLast4 });
        binds.push(dev.deviceId);
        await env.DB.prepare(`UPDATE devices SET ${sets.join(",")} WHERE deviceId=?`).bind(...binds).run();
        const activated = body.activationCode !== undefined ? false : !!dev.activated;
        await addEvent(env, dev.deviceId, { type: "updated",
          message: "Device settings updated from app" + (mobileLast4 ? " (mobile login ••••" + mobileLast4 + ")" : "") });
        return json({ ok: true, activated, mobileLast4 });
      }

      if (p === "/api/activate" && req.method === "POST") {
        const auth = await verifyToken(env, body.token);
        if (!auth) return json({ ok: false, error: "Invalid or expired token" }, 401);
        const dev = await getDevice(env, auth.deviceId);
        if (!dev) return json({ ok: false, error: "Device not found" }, 404);
        if (dev.activated) return json({ ok: true, activated: true, already: true, token: await makeToken(env, auth.deviceId, true) });
        if (dev.activationLockedUntil && dev.activationLockedUntil > Date.now())
          return json({ ok: false, error: "Too many wrong codes. Try again later." }, 429);
        const code = String(body.code || "");
        const ok = /^\d{4}$/.test(code) && dev.activationCodeHash &&
          timingSafeEq(dev.activationCodeHash, await hashSecret(code, dev.activationCodeSalt));
        if (!ok) {
          const fails = (dev.activationFails || 0) + 1;
          if (fails >= LOGIN_MAX_FAILS)
            await env.DB.prepare("UPDATE devices SET activationFails=0, activationLockedUntil=? WHERE deviceId=?")
              .bind(Date.now() + LOGIN_LOCK_MS, auth.deviceId).run();
          else await env.DB.prepare("UPDATE devices SET activationFails=? WHERE deviceId=?").bind(fails, auth.deviceId).run();
          return json({ ok: false, error: "Wrong activation code" }, 401);
        }
        await env.DB.prepare("UPDATE devices SET activated=1, activationFails=0, activationLockedUntil=0 WHERE deviceId=?")
          .bind(auth.deviceId).run();
        await addEvent(env, auth.deviceId, { type: "activated", message: "Device activated from admin panel" });
        return json({ ok: true, activated: true, token: await makeToken(env, auth.deviceId, true) });
      }

      if (p === "/api/command" && req.method === "POST") {
        const auth = await verifyToken(env, body.token);
        if (!auth) return json({ ok: false, error: "Invalid or expired token" }, 401);
        const dev = await getDevice(env, auth.deviceId);
        if (!dev) return json({ ok: false, error: "Device not found" }, 404);
        if (!dev.activated) return json({ ok: false, error: "Device not activated. Enter the 4-digit activation code shown in the app first." }, 403);
        const raw = String(body.command || "").trim();
        const lower = raw.toLowerCase();
        let types = [];
        if (lower === "/zex" || lower === "zex") types = ["lock", "ring", "locate"];
        else if (["lock", "ring", "stop_ring", "locate"].includes(lower)) types = [lower];
        else if (lower.startsWith("message:")) types = ["message"];
        else if (lower === "wipe") {
          if (body.confirm !== true) return json({ ok: false, error: "wipe requires confirm:true" }, 400);
          types = ["wipe"];
        } else return json({ ok: false, error: "Unknown command. Use /zex, lock, ring, stop_ring, locate, message:<text>, wipe" }, 400);
        const queued = types.map(t => ({ id: randHex(8), type: t,
          message: t === "message" ? raw.slice(raw.indexOf(":") + 1).trim().slice(0, 500) : null }));
        await env.DB.batch(queued.map(q => env.DB.prepare(
          "INSERT INTO commands(id,deviceId,type,message,ts,status) VALUES(?,?,?,?,?,'pending')")
          .bind(q.id, auth.deviceId, q.type, q.message, Date.now())));
        await addEvent(env, auth.deviceId, { type: "command", message: "Queued: " + types.join(", ") });
        return json({ ok: true, queued });
      }

      if (p === "/api/state" && req.method === "GET") {
        const auth = await verifyToken(env, url.searchParams.get("token"));
        if (!auth) return json({ ok: false, error: "Invalid or expired token" }, 401);
        const dev = await getDevice(env, auth.deviceId);
        if (!dev) return json({ ok: false, error: "Device not found" }, 404);
        const events = (await env.DB.prepare(
          "SELECT type,message,ts,lat,lng,accuracy,battery,sim,photo FROM events WHERE deviceId=? ORDER BY id DESC LIMIT ?")
          .bind(auth.deviceId, MAX_EVENTS).all()).results
          .map(e => ({ ...e, photo: !!e.photo }));
        const photos = (await env.DB.prepare(
          "SELECT ts,dataUrl FROM photos WHERE deviceId=? ORDER BY id DESC LIMIT ?")
          .bind(auth.deviceId, MAX_PHOTOS).all()).results;
        const pendingCommands = (await env.DB.prepare(
          "SELECT id,type,message,ts FROM commands WHERE deviceId=? AND status='pending' ORDER BY ts")
          .bind(auth.deviceId).all()).results;
        return json({
          ok: true,
          device: { deviceId: dev.deviceId, deviceName: dev.deviceName, createdAt: dev.createdAt,
                    lastSeen: dev.lastSeen, battery: dev.battery, sim: dev.sim, activated: !!dev.activated, mobileLast4: dev.mobileLast4 || null },
          lastLocation: snapshot(dev).lastLocation, lastData: snapshot(dev),
          events, photos, pendingCommands,
        });
      }

      if (p === "/api/report" && req.method === "POST") {
        const dev = validId(body.deviceId) ? await getDevice(env, body.deviceId) : null;
        if (!dev || !(await verifyDeviceSecret(dev, body.deviceSecret)))
          return json({ ok: false, error: "Invalid device or secret" }, 401);
        const ts = Number(body.ts) || Date.now();
        const hasLoc = typeof body.lat === "number" && typeof body.lng === "number";
        let photoSaved = false;
        if (body.photoBase64) {
          const b64 = String(body.photoBase64).replace(/^data:image\/[a-z]+;base64,/, "");
          if (b64.length > MAX_PHOTO_B64) return json({ ok: false, error: "Photo too large" }, 413);
          await env.DB.prepare("INSERT INTO photos(deviceId,ts,dataUrl) VALUES(?,?,?)")
            .bind(body.deviceId, ts, "data:image/jpeg;base64," + b64).run();
          await env.DB.prepare("DELETE FROM photos WHERE deviceId=? AND id NOT IN (SELECT id FROM photos WHERE deviceId=? ORDER BY id DESC LIMIT ?)")
            .bind(body.deviceId, body.deviceId, MAX_PHOTOS).run();
          photoSaved = true;
        }
        await env.DB.prepare(`UPDATE devices SET lastSeen=?,
            battery=COALESCE(?,battery), sim=COALESCE(?,sim),
            lastLat=COALESCE(?,lastLat), lastLng=COALESCE(?,lastLng),
            lastAccuracy=COALESCE(?,lastAccuracy), lastLocTs=COALESCE(?,lastLocTs)
          WHERE deviceId=?`)
          .bind(Date.now(), body.battery ?? null, body.sim ? String(body.sim).slice(0, 120) : null,
            hasLoc ? body.lat : null, hasLoc ? body.lng : null,
            hasLoc ? (body.accuracy ?? null) : null, hasLoc ? ts : null, body.deviceId).run();
        await addEvent(env, body.deviceId, { type: String(body.type || "report").slice(0, 40), ts,
          message: body.message ? String(body.message).slice(0, 500) : null,
          lat: hasLoc ? body.lat : null, lng: hasLoc ? body.lng : null, accuracy: hasLoc ? (body.accuracy ?? null) : null,
          battery: body.battery ?? null, sim: body.sim ? String(body.sim).slice(0, 120) : null, photo: photoSaved });
        return json({ ok: true, activated: !!dev.activated });
      }

      if (p === "/api/poll" && req.method === "POST") {
        const dev = validId(body.deviceId) ? await getDevice(env, body.deviceId) : null;
        if (!dev || !(await verifyDeviceSecret(dev, body.deviceSecret)))
          return json({ ok: false, error: "Invalid device or secret" }, 401);
        await env.DB.prepare("UPDATE devices SET lastSeen=? WHERE deviceId=?").bind(Date.now(), body.deviceId).run();
        const commands = (await env.DB.prepare(
          "SELECT id,type,message FROM commands WHERE deviceId=? AND status='pending' ORDER BY ts")
          .bind(body.deviceId).all()).results;
        return json({ ok: true, activated: !!dev.activated, commands });
      }

      if (p === "/api/ack" && req.method === "POST") {
        const dev = validId(body.deviceId) ? await getDevice(env, body.deviceId) : null;
        if (!dev || !(await verifyDeviceSecret(dev, body.deviceSecret)))
          return json({ ok: false, error: "Invalid device or secret" }, 401);
        const cmd = await env.DB.prepare("SELECT * FROM commands WHERE id=? AND deviceId=?")
          .bind(String(body.commandId || ""), body.deviceId).first();
        if (cmd) {
          const status = String(body.status || "done").slice(0, 40);
          await env.DB.prepare("DELETE FROM commands WHERE id=?").bind(cmd.id).run();
          await addEvent(env, body.deviceId, { type: "ack", message: cmd.type + " -> " + status });
        }
        await env.DB.prepare("UPDATE devices SET lastSeen=? WHERE deviceId=?").bind(Date.now(), body.deviceId).run();
        return json({ ok: true, found: !!cmd });
      }

      // Owner-only cleanup (extra): delete own device registration.
      if (p === "/api/unregister" && req.method === "POST") {
        const auth = await verifyToken(env, body.token);
        if (!auth) return json({ ok: false, error: "Invalid or expired token" }, 401);
        await env.DB.batch([
          env.DB.prepare("DELETE FROM commands WHERE deviceId=?").bind(auth.deviceId),
          env.DB.prepare("DELETE FROM events WHERE deviceId=?").bind(auth.deviceId),
          env.DB.prepare("DELETE FROM photos WHERE deviceId=?").bind(auth.deviceId),
          env.DB.prepare("DELETE FROM devices WHERE deviceId=?").bind(auth.deviceId),
        ]);
        return json({ ok: true });
      }

      return json({ error: "unknown route" }, 404);
    } catch (e) { return json({ error: String(e && e.message || e) }, 500); }
  }
};

const ICON_SVG = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512"><rect width="512" height="512" rx="110" fill="#0b57d0"/><path d="M256 70l140 52v120c0 96-60 164-140 200C176 406 116 338 116 242V122z" fill="#d3e3fd"/><path d="M256 120l90 34v88c0 64-38 110-90 136-52-26-90-72-90-136v-88z" fill="#0b57d0"/><circle cx="256" cy="235" r="34" fill="#fff"/><rect x="240" y="255" width="32" height="70" rx="16" fill="#fff"/></svg>`;

const HTML = `<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover">
<title>Zex Admin Anti-Theft — Lock, Ring and Locate Your Phone from the Website</title>
<meta name="description" content="Zex Admin Anti-Theft is a free app and website. If your phone is lost or stolen, use the one-click /zex command to lock it, ring it loudly, view its live location, and capture a thief photo after a wrong PIN. Android APK plus an iPhone/iOS website control panel.">
<meta name="keywords" content="Zex Admin, anti theft app, stolen phone lock, lost phone lock ring locate, phone tracker website, thief photo app, free mobile security app, Zex anti theft">
<meta name="robots" content="index,follow,max-image-preview:large">
<meta name="author" content="Zex">
<link rel="canonical" href="https://zex-admin-antitheft.pages.dev/">
<meta property="og:type" content="website">
<meta property="og:site_name" content="Zex Admin Anti-Theft">
<meta property="og:title" content="Zex Admin Anti-Theft — Lock, Ring, Locate Your Phone">
<meta property="og:description" content="If your phone is lost or stolen, use the /zex command from the website: phone lock, loud ring, live location, and thief photo. Free Android app and iOS website panel.">
<meta property="og:url" content="https://zex-admin-antitheft.pages.dev/">
<meta property="og:image" content="https://zex-admin-antitheft.pages.dev/icon.svg">
<meta name="twitter:card" content="summary">
<meta name="twitter:title" content="Zex Admin Anti-Theft">
<meta name="twitter:description" content="Lost or stolen phone? Lock it, ring it, locate it from any browser with Zex Admin Anti-Theft.">
<script type="application/ld+json">{"@context":"https://schema.org","@type":"SoftwareApplication","name":"Zex Admin Anti-Theft","applicationCategory":"SecurityApplication","operatingSystem":"Android, iOS (web)","url":"https://zex-admin-antitheft.pages.dev/","description":"Free anti-theft app and website: lock, ring and locate a lost or stolen phone from any browser, with thief photo on wrong PIN.","offers":{"@type":"Offer","price":"0","priceCurrency":"INR"}}</script>
<link rel="manifest" href="/manifest.webmanifest"><link rel="icon" href="/icon.svg">
<meta name="theme-color" content="#0b57d0">
<meta name="apple-mobile-web-app-capable" content="yes">
<meta name="apple-mobile-web-app-status-bar-style" content="default">
<meta name="apple-mobile-web-app-title" content="Zex Admin">
<link rel="apple-touch-icon" href="/icon.svg">
<style>
*{box-sizing:border-box}body{margin:0;font-family:system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;background:#f4f8ff;color:#0b1b33;min-height:100vh}
.wrap{max-width:680px;margin:0 auto;padding:20px 16px 64px}
header{display:flex;align-items:center;gap:14px;margin:8px 0 4px}
header img{width:56px;height:56px;border-radius:16px}
h1{font-size:26px;margin:0;letter-spacing:.2px}h1 span{color:#0b57d0}
.sub{color:#44546e;margin:2px 0 18px;font-size:14px}
.card{background:#fff;border:1px solid #d3e3fd;border-radius:28px;padding:20px;margin-bottom:16px;box-shadow:0 2px 10px rgba(11,87,208,.07)}
.card h2{font-size:17px;margin:0 0 12px}
label{font-size:13px;color:#44546e;display:block;margin:12px 0 6px}
input{width:100%;padding:14px 16px;border-radius:14px;border:1.5px solid #a8c7fa;background:#f8fbff;color:#0b1b33;font-size:16px;outline:none}
input:focus{border-color:#0b57d0;background:#fff}
button{border:0;cursor:pointer;font-size:15px;font-weight:600;border-radius:999px;padding:13px 20px;background:#0b57d0;color:#fff;transition:.15s}
button:active{transform:scale(.97)}button:disabled{opacity:.55}
button.tonal{background:#d3e3fd;color:#0b3d91}button.outline{background:#fff;color:#0b57d0;border:1.5px solid #a8c7fa}
button.danger{background:#b3261e;color:#fff}
.bigzex{width:100%;padding:22px;font-size:21px;border-radius:28px;background:linear-gradient(135deg,#b3261e,#0b57d0);box-shadow:0 8px 24px rgba(179,38,30,.30);letter-spacing:.4px}
.bigzex small{display:block;font-size:13px;font-weight:500;opacity:.92;margin-top:4px;letter-spacing:0}
.grid{display:grid;grid-template-columns:1fr 1fr;gap:10px}.grid button{width:100%}
.row{display:flex;gap:10px;flex-wrap:wrap;align-items:center}
.meta{color:#44546e;font-size:13px}.err{color:#b3261e;font-size:14px;min-height:20px}.ok{color:#146c2e}
.loc{font-size:20px;font-weight:700}.pill{display:inline-block;background:#d3e3fd;color:#0b3d91;border-radius:999px;padding:4px 12px;font-size:13px;font-weight:600;margin:2px 4px 2px 0}
.ev{padding:10px 0;border-bottom:1px solid #e3edfd;font-size:14px}.ev:last-child{border:0}
.ev b{text-transform:capitalize}.ev time{color:#7a8aa5;font-size:12px;display:block}
.photos{display:grid;grid-template-columns:repeat(auto-fill,minmax(140px,1fr));gap:10px}
.photos figure{margin:0}.photos img{width:100%;border-radius:16px;border:1px solid #d3e3fd;display:block}
.photos figcaption{font-size:12px;color:#7a8aa5;margin-top:4px}
a{color:#0b57d0;font-weight:600}.hidden{display:none}
.dl{display:block;text-align:center;text-decoration:none;background:#0b57d0;color:#fff;font-weight:700;border-radius:999px;padding:15px;font-size:16px}
.toast{position:fixed;left:50%;bottom:24px;transform:translateX(-50%) translateY(80px);background:#0b1b33;color:#fff;padding:13px 22px;border-radius:999px;font-size:14px;transition:.25s;z-index:9;max-width:92vw;text-align:center}
.toast.show{transform:translateX(-50%) translateY(0)}
</style></head><body><div class="wrap">
<header><img src="/icon.svg" alt=""><div><h1>Zex Admin <span>Anti-Theft</span></h1>
<p class="sub" style="margin:0">Phone lost? Lock it, ring it, find it — from any browser.</p></div></header>

<div class="card" id="loginCard">
<h2>Owner login</h2>
<label>Mobile number or Device ID</label><input id="deviceId" placeholder="e.g. 98765 43210 or ZEX-XXXX" autocomplete="username" inputmode="tel">
<label>Owner password</label><input id="password" type="password" placeholder="Your owner password" autocomplete="current-password">
<p class="err" id="loginErr"></p>
<button id="loginBtn" style="width:100%">Login</button>
<p class="meta">First time? Install the Android app below and register your device inside the app, then login here with your mobile number (or Device ID) + password. Your number is never stored in plain text — only a secure hash + last 4 digits. On iPhone/iPad: open this site in Safari → Share → <b>Add to Home Screen</b> to install it like an app.</p>
</div>

<div id="dash" class="hidden">
<div class="card hidden" id="activateCard" style="border-color:#f9ab78;background:#fff8f2">
<h2>Activate this device</h2>
<p class="meta">Open the Zex Admin app on the phone — it shows a <b>4-digit activation code</b>. Enter that code here to activate. Commands stay blocked until activation.</p>
<input id="actCode" inputmode="numeric" autocomplete="one-time-code" maxlength="4" placeholder="0000"
 style="font-size:40px;text-align:center;letter-spacing:18px;font-weight:800;padding:18px 10px 18px 28px">
<p class="err" id="actErr"></p>
<button id="actBtn" style="width:100%;padding:16px;font-size:17px">Activate device</button>
</div>
<div class="card">
<div class="row" style="justify-content:space-between"><h2 id="devName" style="margin:0">Device</h2>
<button class="outline" id="refreshBtn">Refresh</button></div>
<p class="meta" id="devMeta"></p><div id="pills"></div>
<button class="bigzex" id="zexBtn" style="margin-top:14px">/zex — LOCK + RING + LOCATE<small>One tap: locks screen, rings loud, sends location</small></button>
<p class="meta" id="pending"></p>
</div>

<div class="card"><h2>Last collectible data</h2><div id="lastData"><p class="meta">Loading latest phone data…</p></div>
<p class="meta">Your last saved data appears immediately after login, and a fresh location is requested automatically from an activated phone.</p></div>

<div class="card"><h2>Location</h2><div id="locBox"><p class="meta">No location yet. Tap Locate, then Refresh.</p></div></div>

<div class="card"><h2>Commands</h2>
<div class="grid">
<button class="tonal" data-cmd="lock">Lock</button>
<button class="tonal" data-cmd="ring">Ring</button>
<button class="tonal" data-cmd="stop_ring">Stop ring</button>
<button class="tonal" data-cmd="locate">Locate</button>
</div>
<label>Message to show on phone</label>
<input id="msgText" placeholder="e.g. This phone is lost, please call me">
<div class="row" style="margin-top:12px"><button id="msgBtn">Send message</button>
<button class="danger" id="wipeBtn">Wipe phone…</button></div>
<p class="meta">Wipe erases the phone. It asks for confirmation first and cannot be undone.</p>
</div>

<div class="card"><h2>Thief photos</h2><div class="photos" id="photos"><p class="meta">No photos yet.</p></div></div>
<div class="card"><h2>History</h2><div id="events"><p class="meta">No events yet.</p></div>
<div class="row" style="margin-top:14px"><button class="outline" id="logoutBtn">Logout</button></div></div>
</div>

<div class="card"><h2>What if your phone is stolen? Zex Admin Anti-Theft</h2>
<p class="meta">Zex Admin is a free anti-theft security app. If your phone is lost or stolen, log in to this website from any browser and send the <b>/zex</b> command. The phone will <b>lock</b> immediately, <b>ring</b> loudly even on silent, and show its <b>live location</b> here.</p>
<p class="meta"><b>Features:</b> one-click lock, ring and locate · front-camera thief photo after a wrong PIN · SIM change alert · last location before switch-off · battery and last collectible data · lock-screen message · your own 4-digit activation code · mobile-number login · Android APK and an iOS website control panel for iPhone.</p>
<p class="meta"><b>How does it work?</b> Install the Android app on your phone, set an owner password and 4-digit code, then enter the code on the website to activate it. After that, the website is your control panel. If you forget the link, search for <b>Zex Admin Anti-Theft</b>.</p>
</div>

<div class="card"><h2>Get the app</h2>
<a class="dl" href="${APK_PATH}" download>Download Android APK (v2.2)</a>
<p class="meta">Android: install the APK on the phone you want to protect, register it, keep it as device admin. iOS: use this website / Add to Home Screen (PWA) — Apple does not allow anti-theft control of an iPhone from a third-party app, so the iOS version is this control panel.</p>
<p class="meta">Source code: <a href="${GITHUB_URL}" target="_blank" rel="noopener">GitHub — Zex Admin Anti-Theft (zeroxn8877021/Zex, branch zex-admin-antitheft)</a></p>
</div>
<p class="meta" style="text-align:center">Zex Admin Anti-Theft · works on Android + iOS browsers</p>
</div><div class="toast" id="toast"></div>
<script>
const $=id=>document.getElementById(id);
let token=localStorage.getItem("zexAdminToken")||"";
function toast(t){const e=$("toast");e.textContent=t;e.classList.add("show");setTimeout(()=>e.classList.remove("show"),3200)}
async function api(path,opts){const r=await fetch(path,opts);const d=await r.json().catch(()=>({}));if(!r.ok)throw new Error(d.error||("HTTP "+r.status));return d}
const post=(path,body)=>api(path,{method:"POST",headers:{"content-type":"application/json"},body:JSON.stringify(body)});
const esc=s=>String(s??"").replace(/[&<>"']/g,c=>({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
function fmt(ts){return ts?new Date(ts).toLocaleString():"never"}
async function login(){
  $("loginErr").textContent="";$("loginBtn").disabled=true;
  try{const d=await post("/api/login",{identifier:$("deviceId").value.trim(),ownerPassword:$("password").value});
    token=d.token;localStorage.setItem("zexAdminToken",token);showDash();toast("Logged in");
  }catch(e){$("loginErr").textContent=e.message}$("loginBtn").disabled=false;
}
async function refresh(){
  try{const s=await api("/api/state?token="+encodeURIComponent(token));
    $("devName").textContent=s.device.deviceName||s.device.deviceId;
    $("devMeta").textContent=(s.device.mobileLast4?"Mobile: ••••"+s.device.mobileLast4+" · ":"")+"Device ID: "+s.device.deviceId+" · Last seen: "+fmt(s.device.lastSeen);
    $("pills").innerHTML=(s.device.battery!=null?'<span class="pill">Battery '+s.device.battery+'%</span>':"")+(s.device.sim?'<span class="pill">SIM: '+esc(s.device.sim)+"</span>":"");
    const D=s.lastData||{}; const DL=D.lastLocation;
    $("lastData").innerHTML='<div class="grid" style="grid-template-columns:1fr 1fr">'
      +'<div><span class="pill">Location</span><p class="meta">'+(DL?DL.lat.toFixed(6)+", "+DL.lng.toFixed(6):"Not reported yet")+'</p></div>'
      +'<div><span class="pill">Battery</span><p class="meta">'+(D.battery!=null?D.battery+"%":"Not reported yet")+'</p></div>'
      +'<div><span class="pill">SIM</span><p class="meta">'+esc(D.simStatus||"Not reported yet")+'</p></div>'
      +'<div><span class="pill">Time</span><p class="meta">'+fmt(D.collectedAt)+'</p></div></div>'
      +'<p class="meta">Last seen: '+fmt(D.lastSeen)+(DL&&DL.accuracy?" · Location accuracy ±"+Math.round(DL.accuracy)+" m":"")+'</p>';
    const L=s.lastLocation;
    $("locBox").innerHTML=L?'<div class="loc">'+L.lat.toFixed(6)+", "+L.lng.toFixed(6)+'</div><p class="meta">'+fmt(L.ts)+(L.accuracy?" · accuracy ±"+Math.round(L.accuracy)+" m":"")+'</p><a href="https://www.google.com/maps?q='+L.lat+","+L.lng+'" target="_blank" rel="noopener">Open in Maps</a>':'<p class="meta">No location yet. Tap Locate, then Refresh.</p>';
    const notAct = s.device.activated === false;
    $("activateCard").classList.toggle("hidden", !notAct);
    document.querySelectorAll("#zexBtn,[data-cmd],#msgBtn,#wipeBtn").forEach(b=>b.disabled=notAct);
    $("pending").textContent=s.pendingCommands.length?("Waiting for phone: "+s.pendingCommands.map(c=>c.type).join(", ")):"";
    $("photos").innerHTML=s.photos.length?s.photos.map(p=>'<figure><img src="'+p.dataUrl+'" alt="Thief photo"><figcaption>'+fmt(p.ts)+"</figcaption></figure>").join(""):'<p class="meta">No photos yet.</p>';
    $("events").innerHTML=s.events.length?s.events.map(e=>'<div class="ev"><b>'+e.type+"</b>"+(e.message?" — "+e.message:"")+(e.lat!=null?' · <a href="https://www.google.com/maps?q='+e.lat+","+e.lng+'" target="_blank" rel="noopener">map</a>':"")+"<time>"+fmt(e.ts)+"</time></div>").join(""):'<p class="meta">No events yet.</p>';
  }catch(e){toast(e.message);if(/token/i.test(e.message))logout()}
}
function showDash(){$("loginCard").classList.add("hidden");$("dash").classList.remove("hidden");refresh();[3000,8000,15000].forEach(ms=>setTimeout(()=>{if(token)refresh()},ms))}
function logout(){token="";localStorage.removeItem("zexAdminToken");$("dash").classList.add("hidden");$("loginCard").classList.remove("hidden")}
async function sendCmd(command,confirm){
  try{const d=await post("/api/command",{token,command,confirm:confirm===true});
    toast("Sent: "+d.queued.map(q=>q.type).join(", "));setTimeout(refresh,1200);
  }catch(e){toast(e.message)}
}
$("loginBtn").onclick=login;
$("password").addEventListener("keydown",e=>{if(e.key==="Enter")login()});
$("zexBtn").onclick=()=>sendCmd("/zex");
document.querySelectorAll("[data-cmd]").forEach(b=>b.onclick=()=>sendCmd(b.dataset.cmd));
$("msgBtn").onclick=()=>{const t=$("msgText").value.trim();if(!t)return toast("Type a message first");sendCmd("message:"+t);$("msgText").value=""};
$("wipeBtn").onclick=()=>{if(confirm("WIPE this phone? All data will be erased. This cannot be undone."))sendCmd("wipe",true)};
$("refreshBtn").onclick=refresh;$("logoutBtn").onclick=logout;
$("actCode").addEventListener("input",e=>{e.target.value=e.target.value.replace(/\D/g,"").slice(0,4)});
$("actBtn").onclick=async()=>{$("actErr").textContent="";
  try{const d=await post("/api/activate",{token,code:$("actCode").value});if(d.token){token=d.token;localStorage.setItem("zexAdminToken",token)}toast("Device activated");refresh()}
  catch(e){$("actErr").textContent=e.message}};
$("actCode").addEventListener("keydown",e=>{if(e.key==="Enter")$("actBtn").click()});
if(token)showDash();
if("serviceWorker" in navigator)navigator.serviceWorker.register("/sw.js").catch(()=>{});
</script></body></html>`;
