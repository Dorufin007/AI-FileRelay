#!/usr/bin/env bash
# Build the native-only app with the official SDK, without Maven or Gradle.
set -euo pipefail
project="$(cd "$(dirname "$0")/.." && pwd)"
sdk="${ANDROID_HOME:?Set ANDROID_HOME to an Android SDK}"
tools="$sdk/build-tools/35.0.0"
android="$sdk/platforms/android-35/android.jar"
jdk="${JAVA_HOME:?Set JAVA_HOME to a full JDK 17 or newer}"
export PATH="$jdk/bin:$PATH"
src="$project/app/src/main"
out="$project/app/build/native"
mkdir -p "$out"
work="$(mktemp -d "$out/tmp.XXXXXXXX")"
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/res" "$work/generated" "$work/classes" "$work/dex"
"$tools/aapt2" compile --dir "$src/res" -o "$work/res.zip"
# Gradle supplies these values during a regular Android Studio build.
sed 's/<manifest /<manifest package="io.filerelay.ai" /' "$src/AndroidManifest.xml" > "$work/AndroidManifest.xml"
"$tools/aapt2" link --manifest "$work/AndroidManifest.xml" -I "$android" --java "$work/generated" \
  --min-sdk-version 26 --target-sdk-version 35 --version-code 35 --version-name 1.2.31 \
  -o "$work/base.apk" "$work/res.zip"
find "$src/java" "$work/generated" -name '*.java' -print > "$work/sources.txt"
"$jdk/bin/javac" -encoding UTF-8 -source 8 -target 8 -bootclasspath "$android" \
   -classpath "$tools/core-lambda-stubs.jar" -d "$work/classes" @"$work/sources.txt"
"$jdk/bin/jar" cf "$work/classes.jar" -C "$work/classes" .
"$tools/d8" --release --min-api 26 --lib "$android" --output "$work/dex" "$work/classes.jar"
(cd "$work/dex" && zip -q -0 "$work/base.apk" classes*.dex)
"$tools/zipalign" -f 4 "$work/base.apk" "$work/aligned.apk"
"$tools/apksigner" sign --ks "${RELAY_KEYSTORE:?Set RELAY_KEYSTORE}" \
    --ks-key-alias "${RELAY_KEY_ALIAS:-relay}" --ks-pass env:RELAY_KEY_PASSWORD --v4-signing-enabled false \
    --out "$work/signed.apk" "$work/aligned.apk"
"$tools/apksigner" verify --verbose --print-certs "$work/signed.apk"
"$tools/zipalign" -c -P 16 4 "$work/signed.apk"
mv "$work/signed.apk" "$out/AI-FileRelay.apk"
echo "$out/AI-FileRelay.apk"
