#!/bin/bash
# 사용: ANDROID_JAR=경로/android.jar ./build.sh
set -e
cd "$(dirname "$0")"
AJ=${ANDROID_JAR:-$HOME/sdk/android.jar}
rm -rf build && mkdir -p build/gen build/classes
aapt package -f -m -J build/gen -M AndroidManifest.xml -S res -I "$AJ" -F build/app.unsigned.apk
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$AJ" -classpath "$AJ" -nowarn -Xlint:none \
  -d build/classes $(find src build/gen -name '*.java')
dalvik-exchange --dex --min-sdk-version=26 --output=build/classes.dex build/classes
(cd build && cp classes.dex classes.dex.tmp && mv classes.dex.tmp classes.dex && aapt add app.unsigned.apk classes.dex >/dev/null)
zipalign -f -p 4 build/app.unsigned.apk build/app.aligned.apk
if [ ! -f release.keystore ]; then
  keytool -genkeypair -keystore release.keystore -storepass sos112pass -keypass sos112pass -alias sos \
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Emergency SOS, O=Personal, C=KR"
fi
apksigner sign --ks release.keystore --ks-pass pass:sos112pass --key-pass pass:sos112pass --ks-key-alias sos \
  --out build/EmergencySOS.apk build/app.aligned.apk
apksigner verify -v build/EmergencySOS.apk | head -5
ls -la build/EmergencySOS.apk
