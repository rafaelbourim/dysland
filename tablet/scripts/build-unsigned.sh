#!/usr/bin/env bash
# Build with Android SDK + Eclipse ECJ, without shipping or using a private key.
set -euo pipefail
cd "$(dirname "$0")/../android"
sdk="${ANDROID_SDK_ROOT:?Defina ANDROID_SDK_ROOT}"
tools="${ANDROID_BUILD_TOOLS:-$sdk/build-tools/35.0.0}"
android="${ANDROID_PLATFORM_JAR:-$sdk/platforms/android-35/android.jar}"
ecj="${ECJ_JAR:?Aponte ECJ_JAR para o compilador Eclipse ECJ}"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/classes" "$work/dex" "$work/gen" build
"$tools/aapt2" compile --dir res -o "$work/res.zip"
"$tools/aapt2" link -I "$android" --manifest AndroidManifest.xml --java "$work/gen" -o "$work/base.apk" "$work/res.zip"
mapfile -d '' sources < <(find src "$work/gen" -name '*.java' -print0)
java -jar "$ecj" -8 -nowarn -proc:none -bootclasspath "$android:$tools/core-lambda-stubs.jar" -d "$work/classes" "${sources[@]}"
mapfile -d '' classes < <(find "$work/classes" -name '*.class' -print0)
"$tools/d8" --min-api 30 --lib "$android" --output "$work/dex" "${classes[@]}"
(cd "$work/dex"; zip -q "$work/base.apk" classes.dex)
"$tools/zipalign" -f 4 "$work/base.apk" build/Dysland-unsigned.apk
echo 'android/build/Dysland-unsigned.apk pronto. Assine com sua própria chave antes de instalar.'
