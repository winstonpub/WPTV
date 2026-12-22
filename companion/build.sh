#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[[ -d "$SDK/build-tools/34.0.0" ]] || { echo "Android build-tools 34.0.0 required"; exit 1; }
BT="$SDK/build-tools/34.0.0"
AJ="$SDK/platforms/android-34/android.jar"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
JAVAC="${JAVA_HOME:+$JAVA_HOME/bin/}javac"
JAR="${JAVA_HOME:+$JAVA_HOME/bin/}jar"
mkdir -p build/classes
rm -rf build/classes
mkdir -p build/classes
"$BT/aapt2" compile --dir app/res -o build/res.zip
"$BT/aapt2" link -o build/base.apk -I "$AJ" --manifest app/AndroidManifest.xml --min-sdk-version 26 --target-sdk-version 32 build/res.zip
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) SEP=';' ;; *) SEP=':' ;; esac
ZXING="../third_party/zxing-core-3.5.3.jar"
"$JAVAC" -nowarn -source 8 -target 8 -bootclasspath "$AJ$SEP$BT/core-lambda-stubs.jar" -classpath "$ZXING" -encoding UTF-8 -d build/classes $(find app/src -name '*.java')
"$JAVA" -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 --release --min-api 26 --lib "$AJ" --output build "$ZXING" $(find build/classes -name '*.class')
"$JAR" uf build/base.apk -C build classes.dex
"$BT/zipalign" -f -p 4 build/base.apk build/aligned.apk
if [[ -n "${WPTV_KEYSTORE:-}" ]]; then
  : "${WPTV_KEYSTORE_PASS:?Set WPTV_KEYSTORE_PASS}"
  "$JAVA" -jar "$BT/lib/apksigner.jar" sign --ks "$WPTV_KEYSTORE" --ks-pass env:WPTV_KEYSTORE_PASS --key-pass env:WPTV_KEYSTORE_PASS --out WPTVCompanion.apk build/aligned.apk
else
  "$JAVA" -jar "$BT/lib/apksigner.jar" sign --ks ../launcher/winstonpubtv.keystore --ks-pass pass:winstonpubtv --key-pass pass:winstonpubtv --out WPTVCompanion.apk build/aligned.apk
fi
