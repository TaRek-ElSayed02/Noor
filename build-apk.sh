#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
export JAVA_HOME="${JAVA_HOME:-$HOME/workspace/jdk}"
export PATH="$JAVA_HOME/bin:$PATH"
SDK="${ANDROID_HOME:-$HOME/workspace/android-sdk}"
BT="$SDK/build-tools/34.0.0"
AJAR="$SDK/platforms/android-34/android.jar"
OUT=build/manual
rm -rf "$OUT"; mkdir -p "$OUT/res" "$OUT/gen" "$OUT/classes" "$OUT/dex"
"$BT/aapt2" compile --dir app/src/main/res -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/noor-unsigned.apk" -I "$AJAR" --manifest app/src/main/AndroidManifest.xml --java "$OUT/gen" -A app/src/main/assets "$OUT/res.zip"
find app/src/main/java "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 17 -target 17 -cp "$AJAR" -d "$OUT/classes" @"$OUT/sources.txt"
"$BT/d8" --lib "$AJAR" --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')
cd "$OUT/dex" && zip -q ../noor-unsigned.apk classes.dex && cd - > /dev/null
"$BT/zipalign" -f 4 "$OUT/noor-unsigned.apk" "$OUT/noor-aligned.apk"
if [ -f noor-release.keystore ] && [ -f RELEASE-KEY-README.txt ]; then
  PASS=$(grep '^Password:' RELEASE-KEY-README.txt | awk '{print $2}')
  "$BT/apksigner" sign --ks noor-release.keystore --ks-pass "pass:$PASS" --key-pass "pass:$PASS" --ks-key-alias noor --out noor.apk "$OUT/noor-aligned.apk"
else
  if [ ! -f debug.keystore ]; then
    keytool -genkeypair -keystore debug.keystore -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug,O=Android,C=US" > /dev/null 2>&1
  fi
  "$BT/apksigner" sign --ks debug.keystore --ks-pass pass:android --key-pass pass:android --out noor.apk "$OUT/noor-aligned.apk"
fi
"$BT/apksigner" verify noor.apk
ls -lh noor.apk
