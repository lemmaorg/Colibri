#!/bin/bash
set -e
cd "$(dirname "$0")"
SDK=/usr/lib/android-sdk/platforms/android-23/android.jar
rm -rf build && mkdir -p build/gen build/classes
aapt package -f -M AndroidManifest.xml -S res -A assets -I $SDK -J build/gen -F build/app.apk
javac -nowarn --release 8 -cp $SDK -d build/classes $(find src build/gen -name '*.java') 2>&1 | grep -v "Picked up\|warning" || true
dalvik-exchange --dex --output=build/classes.dex build/classes
(cd build && zip -j -q app.apk classes.dex && zipalign -f -p 4 app.apk aligned.apk)
# Signing key: kept out of git on purpose. See ../keystore/README.md.
KS_DIR="${KS_DIR:-$(cd .. && pwd)/keystore}"
[ -f "$KS_DIR/signing.env" ] && . "$KS_DIR/signing.env"
: "${KS_FILE:?No signing key found. Put the keystore and signing.env in ../keystore (see keystore/README.md).}"
apksigner sign --ks "$KS_FILE" --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" --ks-key-alias "$KS_ALIAS" --min-sdk-version 23 --out build/BinauralBeats.apk build/aligned.apk 2>&1 | grep -v Picked || true
apksigner verify build/BinauralBeats.apk 2>&1 | grep -v Picked || true
zipalign -c -p 4 build/BinauralBeats.apk && echo ALIGNED
