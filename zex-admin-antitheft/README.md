# Zex Admin Anti-Theft

Phone lost or stolen? Lock it, ring it, locate it — from any browser.

- **Website (control panel): https://zex-admin-antitheft.pages.dev**
- **Android APK download (v2.2):** https://zex-admin-antitheft.pages.dev/zex-admin-antitheft-v2.2.apk
  (hosted on the website itself; SHA-256 `5586a468382e119b2d66472e7233e5b6cdc37b22c6193007922c7a9501bc9d68`)
- **Source code:** https://github.com/zeroxn8877021/Zex/tree/zex-admin-antitheft/zex-admin-antitheft
  (branch `zex-admin-antitheft` of the `zeroxn8877021/Zex` repo)
- **iOS:** open the website in Safari → Share → **Add to Home Screen**. The iOS
  version is this installable website/PWA control panel (Apple does not allow a
  third-party app to lock/wipe/locate an iPhone).

## How to use

1. Install the Android APK on the phone you want to protect.
2. In the app, register the device: choose a **Device ID** and an **owner
   password**, and grant device-admin + location permissions.
3. The app shows a **4-digit activation code** for that phone.
4. From any other phone/computer, open the website, login with the same
   Device ID + owner password, and enter the 4-digit code in the big
   **Activate this device** box. Commands stay blocked until activation.
5. Tap **/zex — LOCK + RING + LOCATE**, or use Lock / Ring / Stop ring /
   Locate / Message / Wipe (wipe asks for confirmation).

## API (for the Android app)

Base URL: `https://zex-admin-antitheft.pages.dev`

| Endpoint | Body | Notes |
|---|---|---|
| `POST /api/register` | `{deviceId, deviceName, ownerPassword, deviceSecret, activationCode}` | Password, device secret + 4-digit activation code stored only as salted SHA-256 hashes; device starts `activated=false` |
| `POST /api/activate` | `{token, code}` | Verifies the 4-digit code shown in the app → `activated=true` (rate-limited) |
| `POST /api/login` | `{deviceId, ownerPassword}` | → `{ok, token}` HMAC session token, rate-limited |
| `POST /api/command` | `{token, command, confirm?}` | `command`: `/zex` (= lock+ring+locate), `lock`, `ring`, `stop_ring`, `locate`, `message:<text>`, `wipe` (needs `confirm:true`) |
| `GET /api/state?token=...` | — | Device info, last location, events (max 100), thief photos, pending commands |
| `POST /api/report` | `{deviceId, deviceSecret, type, lat, lng, accuracy, battery, sim, photoBase64, message, ts}` | Device → server report; response includes `activated` flag |
| `POST /api/poll` | `{deviceId, deviceSecret}` | → `{ok, activated, commands:[{id,type,message}]}`; commands are only queued for activated devices |
| `POST /api/ack` | `{deviceId, deviceSecret, commandId, status}` | Device confirms a command |

## Tech / deploy

- Single Cloudflare Pages Function (`worker.js`) serving the Material 3
  light-blue website + PWA manifest + JSON API. Storage: Cloudflare D1 (strongly consistent)
  (binding `DB`). Session tokens: HMAC-SHA256 with a server secret kept in
  Cloudflare env (`SESSION_SECRET`), never in code.
- Redeploy: `python3 deploy.py` (needs the Cloudflare connector; the local
  `.secrets.json` is gitignored and must never be committed).
- The APK is hosted on the website: `deploy.py` uploads
  `zex-admin-antitheft-v2.2.apk` into D1 (`apk_chunks` table, base64 chunks)
  and `worker.js` serves it at `/zex-admin-antitheft-v2.2.apk`
  (old `/zex-admin-antitheft-v2.1.apk` redirects there).

v2.2: APK download hosted on the website + working GitHub source link.
v2.1: custom 4-digit activation code, mobile-number login, Last collectible data card on login with automatic fresh locate request for activated devices.

## SEO / search discovery (free)

- Homepage has title, meta description/keywords, canonical, Open Graph, Twitter card and JSON-LD SoftwareApplication structured data, plus a visible features section (Hinglish + English search terms).
- `https://zex-admin-antitheft.pages.dev/robots.txt` allows crawling (except `/api/`) and points to `https://zex-admin-antitheft.pages.dev/sitemap.xml`.
- IndexNow key file is hosted at the site root; homepage + sitemap were submitted via IndexNow (Bing/Yandex and partners) on 2026-12-25. Google does not use IndexNow or sitemap ping — for Google, add the site in Google Search Console (free) and submit the sitemap there; indexing/ranking is never guaranteed and usually takes days.

## Files in this folder

- `website/` — Cloudflare Pages worker + deploy script for the control panel.
- `android/` — Android app source (text files; launcher PNG icons are not in this snapshot).
- `zex-admin-antitheft-v2.2.apk.base64` — the v2.2 APK encoded as base64 text (GitHub connector cannot push binary files). Direct APK download is on the website above; to rebuild from this file: `base64 -d zex-admin-antitheft-v2.2.apk.base64 > zex-admin-antitheft-v2.2.apk`.
