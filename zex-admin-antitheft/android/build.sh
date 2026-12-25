#!/usr/bin/env bash
# Manual headless build: aapt2 + javac + d8 + zipalign + apksigner.
# Same package (com.paras.zex.admin) and same debug keystore as zex-admin v1.0,
# so v2.2 installs as an update. Produces ~/workspace/your_files/zex/zex-admin-antitheft-v2.2.apk
set -euo pipefail
cd "$(dirname "$0")"

export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/tools/android-studio/jbr}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/workspace/tools/android-sdk}"
export PATH="$JAVA_HOME/bin:$PATH"
BT="$ANDROID_HOME/build-tools/36.0.0"
ANDROID_JAR="$ANDROID_HOME/platforms/android-36/android.jar"
KEYSTORE="${KEYSTORE:-$HOME/workspace/tools/test-apk/debug.keystore}"
OUT="$HOME/workspace/your_files/zex/zex-admin-antitheft-v2.2.apk"

rm -rf build
mkdir -p build/res build/classes build/dex build/gen "$(dirname "$OUT")"

echo "== aapt2 compile =="
"$BT/aapt2" compile --dir app/src/main/res -o build/res.zip

echo "== aapt2 link =="
"$BT/aapt2" link -o build/unsigned.apk \
  -I "$ANDROID_JAR" \
  --manifest app/src/main/AndroidManifest.xml --version-code 3 --version-name 2.1 --java build/gen \
  build/res.zip

echo "== javac =="
find app/src/main/java build/gen -name '*.java' > build/sources.txt
"$JAVA_HOME/bin/javac" -source 17 -target 17 -encoding UTF-8 \
  -cp "$ANDROID_JAR" -d build/classes @build/sources.txt

echo "== d8 =="
"$BT/d8" --lib "$ANDROID_JAR" --min-api 26 --output build/dex \
  $(find build/classes -name '*.class')

echo "== package =="
cd build/dex && zip -q ../unsigned.apk classes.dex && cd ../..

echo "== zipalign + sign =="
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android \
  --key-pass pass:android --out "$OUT" build/aligned.apk

echo "== verify =="
"$BT/apksigner" verify --verbose "$OUT"
"$BT/aapt2" dump badging "$OUT" | grep -E "^(package|application-label|minSdk|targetSdk|uses-permission)" || true
ls -lh "$OUT"
sha256sum "$OUT"
