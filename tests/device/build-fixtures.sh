#!/usr/bin/env bash
# Emulator fixtures only. They simulate receivers and must never be installed on a personal phone.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
out="${1:?Pass a temporary output directory}"
mkdir -p "$out"
out="$(cd "$out" && pwd)"
export PATH="$JAVA_HOME/bin:$PATH"
build="$ANDROID_HOME/build-tools/35.0.0"
platform="$ANDROID_HOME/platforms/android-35/android.jar"
mkdir -p "$out/classes" "$out/dex" "$out/generated"
# Compile the exact production storage classes into the disposable test process.
src="$here/../../app/src/main"
mkdir -p "$out/generated/io/filerelay/ai"
echo 'package io.filerelay.ai; final class R { static class drawable { static final int ic_relay = android.R.drawable.ic_menu_share; } }' > "$out/generated/io/filerelay/ai/R.java"
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$platform" -classpath "$build/core-lambda-stubs.jar" -d "$out/classes" "$here"/src/testpeer/*.java "$here"/src/io/filerelay/ai/*.java \
    "$src/java/io/filerelay/ai/RelayStore.java" "$src/java/io/filerelay/ai/LiveFiles.java" "$src/java/io/filerelay/ai/ChatDocuments.java" "$out/generated/io/filerelay/ai/R.java"
jar cf "$out/classes.jar" -C "$out/classes" .
"$build/d8" --min-api 26 --output "$out/dex" --lib "$platform" "$out/classes.jar"
if [ ! -f "$out/fixture.p12" ]; then
    keytool -genkeypair -alias fixture -keystore "$out/fixture.p12" -storepass fixture-test -keyalg RSA -validity 90 -dname 'CN=Emulator fixtures only'
fi
for pkg in com.openai.chatgpt com.tencent.mobileqq com.google.android.apps.bard com.deepseek.chat com.tencent.mm; do
    sed "s/TEST_PACKAGE/$pkg/g" "$here/AndroidManifest.xml.in" > "$out/AndroidManifest.xml"
    "$build/aapt2" link -I "$platform" --manifest "$out/AndroidManifest.xml" -o "$out/base.apk"
    (cd "$out/dex" && zip -0q "$out/base.apk" classes*.dex)
    "$build/zipalign" -f 4 "$out/base.apk" "$out/aligned.apk"
    "$build/apksigner" sign --ks "$out/fixture.p12" --ks-pass pass:fixture-test --v4-signing-enabled false --out "$out/$pkg.apk" "$out/aligned.apk"
done
