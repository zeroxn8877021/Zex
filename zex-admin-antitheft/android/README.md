# Zex Admin anti-theft v2.1
Package com.paras.zex.admin, versionCode 3, versionName 2.1.
Same debug keystore as zex-admin v1.0 (update install). Old source untouched.
Build: ./build.sh  -> ~/workspace/your_files/zex/zex-admin-antitheft-v2.1.apk
Tests: python3 simulated-tests.py (42 checks, no phone)
Server: https://zex-admin-antitheft.pages.dev
  POST /api/register {deviceId,deviceName,ownerPassword,deviceSecret,activationCode}
  POST /api/report   {deviceId,deviceSecret,type,lat,lng,accuracy,battery,sim,photoBase64,message,ts}
  POST /api/poll     {deviceId,deviceSecret} -> {ok,activated,commands:[{id,type,message}]}
  POST /api/ack      {deviceId,deviceSecret,commandId,status}
Activation: app shows random 4-digit code in Setup (regenerate button, owner-password gated,
re-registers). Protection stays blocked until poll/report/register response returns activated=true.

Activation code: user can set any custom 4-digit code (Set my own code) or generate a random one; website accepts the registered code.
Mobile login: optional mobile number identifier; server stores HMAC hash + last 4 only.
Website connect: last collectible data (location, battery, SIM status, time) shows immediately; activated device gets fresh locate request on owner login.
