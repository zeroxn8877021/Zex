# Zex Admin Anti-Theft — iOS v2.2 (SwiftUI source)

Android v2.2 parity update: custom 4-digit activation code, mobile-number
website login, aur connect/register par last collectible data report.

iOS version of Zex Admin anti-theft, same server and same Material-3 light-blue
look as the Android app (blue `#1E6FEB`, dark `#0B2A5B`, bg `#EAF3FF`).
Icon: option-2 artwork, converted into `Assets.xcassets/AppIcon.appiconset`
(all iPhone/iPad sizes + 1024 marketing icon, opaque PNG).

Server: `https://zex-admin-antitheft.pages.dev`

```
POST /api/register {deviceId,deviceName,ownerPassword,deviceSecret,activationCode}
POST /api/update-device {deviceId,deviceSecret,ownerPassword,activationCode?,deviceName?,mobileNumber?}
POST /api/report   {deviceId,deviceSecret,type,lat,lng,accuracy,battery,sim,message,ts}
POST /api/poll     {deviceId,deviceSecret} -> {ok,activated,commands:[{id,type,message}]}
POST /api/ack      {deviceId,deviceSecret,commandId,status}
```

## Kya kaam karta hai (iOS-legal features)

- **Setup:** owner password (device par sirf salted SHA-256 hash, Keychain mein),
  `deviceId` (`ios-<uuid>`), `deviceSecret` (Keychain), aur random **4-digit
  activation code** generate hota hai.
- **Register:** code ke saath `/api/register` par register; phir app
  **"Waiting for activation"** state mein code bada-bada dikhati hai. Admin
  panel mein code dalne ke baad poll se `activated=true` aata hai, tabhi
  protection ACTIVE dikhta hai.
- **Location:** When-In-Use permission, optional Always upgrade, "Send location
  now" aur `locate` command par `/api/report` se location + battery.
- **Poll commands (foreground, har 15s):** `ring` (foreground sound + vibration,
  background local notification), `stop_ring`, `message` (screen + notification),
  `locate`, `lock` (sirf app ke andar ki lock screen), `wipe` (support nahi —
  server ko `unsupported_ios_cannot_wipe` ack jata hai).
- **Wrong password:** sirf is app ke andar ke galat owner-password attempts gin
  kar 3 par `wrong_pin` report jati hai.
- **Settings:** owner-password gated re-register, **Generate random code** aur
  **Set my own code** (apni marzi ka koi bhi 4-digit code 0000–9999; code
  badalte hi phir se waiting-for-activation, wahi code admin panel mein dalna
  hoga). Already-registered device par code/name `/api/update-device` se sync
  hota hai (register 409 fallback, Android jaisa).
- **Mobile number login:** Settings mein Add/Change/Remove mobile number
  (owner-password gated). Website par Device ID ki jagah mobile number +
  owner password se login hota hai. Privacy: full number phone par store nahi
  hota (sirf last 4 masked display), server par sirf HMAC hash + last 4
  digits rehte hain. Number remove karte hi mobile login band, Device ID
  login phir bhi chalta hai.
- **Last collectible data:** register/connect hote hi app fresh location +
  battery report bhejti hai, taaki website panel ka "Last collectible data"
  card (last location, battery, collected time, accuracy) turant bhara dikhe.
  SIM status iOS par available nahi hai — `sim` field honestly khaali jati hai.

## iOS limits — sach pehle (Android jaisa nahi hoga)

Normal App Store / free-signed app ke liye Apple ye sab **nahi** deta:

- ❌ Device-admin lock, remote wipe, uninstall block, power-off block
- ❌ Wrong iPhone-passcode attempts dekhna (app ko pata hi nahi chalta)
- ❌ SIM/ICCID padhna (`sim` field khaali jati hai)
- ❌ Silent/Focus bypass karke ring (critical alert = Apple ki special
  entitlement, alag approval chahiye)
- ⚠️ Background location restricted hai: Always permission chahiye, iOS
  location indicator dikhata hai, updates pause/throttle ho sakte hain, aur
  App Store review Always-location par sawaal poochta hai.
- ⚠️ Background mein command polling guaranteed nahi: iOS app ko suspend kar
  deta hai. Commands app khulne/active hone par milte hain. Instant background
  delivery ke liye **APNs push** chahiye (paid Developer account + server par
  APNs key) — entitlements file mein note hai.
- ✅ Asli lost-device route Apple ka **Find My** hai: Lost Mode, location,
  Erase iPhone. Woh hamesha ON rakho; ye app uska replacement nahi hai.
  Lock/wipe/uninstall-control sirf **MDM + supervised device** se milta hai.

## Build steps (Mac par)

1. Mac par Xcode install karo (App Store se, free).
2. Is folder mein `ZexAdminAntiTheft.xcodeproj` double-click karke kholo.
3. Left side project select karo → target `ZexAdminAntiTheft` →
   **Signing & Capabilities**:
   - "Automatically manage signing" ON rakho.
   - Team mein apni Apple ID select karo (free Apple ID chalegi, pehle
     Xcode → Settings → Accounts mein Apple ID add karo).
   - Bundle Identifier agar error de to kuch unique kar do, jaise
     `com.paras.zex.admin.antitheft2`.
4. Upar device list se apna iPhone (USB cable se connected, "Trust" kiya hua)
   ya Simulator choose karo.
5. ▶ Run dabao. Pehli baar iPhone par: Settings → General → VPN & Device
   Management → apni Apple ID → Trust.
6. App kholo → owner password set karo → 4-digit code admin panel
   (`https://zex-admin-antitheft.pages.dev`) mein dalo → device ACTIVE.

## IPA signing — honest baat

- **Yahan Linux VM mein IPA build possible NAHI hai.** iOS build ke liye
  Mac + Xcode lazmi hai; is zip mein sirf source project hai.
- **Bina signing IPA iPhone par install nahi hoga.** Har IPA signed hota hai.
- **Free Apple ID signing:** apne iPhone par direct install ho jata hai, lekin
  app **7 din** baad expire ho jati hai — phir Xcode se dobara Run karke
  refresh karna padta hai. Free account se TestFlight/App Store nahi hota.
- **Paid Apple Developer account ($99/year):** TestFlight (dusron ko test
  build), App Store release, push notifications (APNs), 1-year signing —
  ye sab tabhi milta hai.
- Koi "bina Mac, bina signing, seedha IPA install" wala legal tareeka nahi
  hai; jo sites ye dawa karti hain woh certificate-revocation / risk wali
  hoti hain — un par bharosa mat karo.

## Files

```
ZexAdminAntiTheft.xcodeproj/        Xcode project (hand-written project.pbxproj)
ZexAdminAntiTheft/
  ZexAdminAntiTheftApp.swift        @main entry
  ContentView.swift                 Setup / Unlock / Home / Protection / Settings UI
  Theme.swift                       Material-3 light-blue palette (Android-matched)
  AppState.swift                    Setup, activation, polling, command handling
  APIClient.swift                   register / report / poll / ack
  Store.swift                       Keychain secrets + UserDefaults state
  LocationManager.swift             CoreLocation permission + one-shot fix
  RingPlayer.swift                  Ring sound/vibration + local notification
  Info.plist                        Location usage descriptions, background location
  ZexAdminAntiTheft.entitlements    Empty on purpose (push/critical-alert notes inside)
  Assets.xcassets/AppIcon.appiconset/  Option-2 icon, all sizes
```

Minimum iOS 16, SwiftUI, Swift 5. Koi third-party dependency nahi hai.
