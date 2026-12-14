#!/bin/bash
set -euo pipefail
sdk=${ANDROID_HOME:-}
if [ -z "$sdk" ]; then
    if [ -d "/opt/android-sdk" ]; then sdk="/opt/android-sdk"; else sdk="$HOME/sdk"; fi
fi
tools=${BUILD_TOOLS:-$(ls -d "$sdk/build-tools/"* 2>/dev/null | sort -V | tail -n 1)}
signing=${SIGNING_DIR:-"$HOME/box-manager-signing"}
export ANDROID_HOME="$sdk"
gradle_cmd=${GRADLE:-}
if [ -z "$gradle_cmd" ]; then
    if [ -x "./gradlew" ]; then gradle_cmd="./gradlew"; else gradle_cmd="gradle"; fi
fi
"$gradle_cmd" :app:assembleRelease
mkdir -p out
unsigned="app/build/outputs/apk/release/app-release-unsigned.apk"
aligned="out/app-aligned.apk"
"$tools/zipalign" -f -p 4 "$unsigned" "$aligned"
"$tools/apksigner" sign --ks "$signing/release.p12" --ks-pass "file:$signing/pass" \
    --out out/BoxManager.apk "$aligned"
rm -f "$aligned"
"$tools/apksigner" verify --verbose out/BoxManager.apk
"$tools/aapt" dump permissions out/BoxManager.apk
sha256sum out/BoxManager.apk
