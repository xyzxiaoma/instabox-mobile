#!/bin/bash
set -euo pipefail
sdk=${SDK_DIR:-"$HOME/sdk"}
tools=${BUILD_TOOLS:-"$sdk/android-15"}
android="$sdk/android-35/android.jar"
signing=${SIGNING_DIR:-"$HOME/box-manager-signing"}
mkdir -p out/{gen,classes,dex}
"$tools/aapt2" compile --dir res -o out/res.zip
"$tools/aapt2" link --manifest AndroidManifest.xml -I "$android" -o out/app.apk --java out/gen out/res.zip
javac --release 8 -encoding UTF-8 -cp "$android" -d out/classes *.java out/gen/me/cloudmain/boxmanager/R.java
"$tools/d8" --min-api 26 --lib "$android" --output out/dex out/classes/me/cloudmain/boxmanager/*.class
(cd out/dex && jar uf ../app.apk classes.dex)
"$tools/zipalign" -f 4 out/app.apk out/aligned.apk
"$tools/apksigner" sign --ks "$signing/release.p12" --ks-pass "file:$signing/pass" --out out/BoxManager.apk out/aligned.apk
"$tools/apksigner" verify --verbose out/BoxManager.apk
"$tools/aapt" dump permissions out/BoxManager.apk
sha256sum out/BoxManager.apk
