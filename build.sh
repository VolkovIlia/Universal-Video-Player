#!/bin/sh
# Builds AnantPlay-TV-v<version>.apk and AnantPlay-Android-v<version>.apk with plain SDK tools (no Gradle).
# Needs: an Android SDK (platform 34 + build-tools), a JDK 17+, and the WARP helper built once with warp/build.sh (needs Go).
# Env: ANDROID_HOME, BUILD_TOOLS_VERSION, VERSION_NAME, VERSION_CODE, TEST_EXPORT=1, PHONE_QA=1, DEBUG_TV=1.
# UNSIGNED_RELEASE=1 builds only aligned release candidates; SMOKE_SIGN=1 uses a disposable key.
# TV: Android TV launcher + banner, remote navigation with the cursor on by default.  Android: phone/tablet launcher, touch.
set -e
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
if [ -n "${BUILD_TOOLS_VERSION:-}" ]; then BT="$SDK/build-tools/$BUILD_TOOLS_VERSION"
else BT=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)
fi
JAR=$SDK/platforms/android-34/android.jar
LIBS=$(ls libs/*.jar | tr '\n' ':')
VERSION_CODE=${VERSION_CODE:-23600}
VERSION_NAME=${VERSION_NAME:-2.36.0}   # CI overrides both from the release tag
if [ "${UNSIGNED_RELEASE:-0}" = 1 ] && [ -n "${TEST_EXPORT:-}${PHONE_QA:-}${DEBUG_TV:-}${SMOKE_SIGN:-}" ]; then
  echo 'Unsigned release mode cannot build test, debug or smoke APKs' >&2
  exit 2
fi
cd "$(dirname "$0")"
rm -rf build && mkdir -p build/classes

make_local_key() (
  umask 077
  openssl rand -hex 24 > "$2"
  keytool -genkeypair -keystore "$1" -storetype PKCS12 -alias weblock -keyalg RSA -keysize 4096 \
    -validity 10000 -dname "$3" -storepass:file "$2" >/dev/null
)
if [ "${UNSIGNED_RELEASE:-0}" = 1 ]; then
  mkdir -p build/unsigned
elif [ "${SMOKE_SIGN:-0}" = 1 ]; then
  key=build/smoke.jks pass=build/smoke.pass
  make_local_key "$key" "$pass" "CN=APK Smoke Test"
else
  key=release.jks pass=release.pass
  if [ ! -f "$key" ] && [ ! -f "$pass" ]; then make_local_key "$key" "$pass" "CN=WebLock"; fi
  [ -f "$key" ] && [ -f "$pass" ] || { echo 'Local APK signing needs the existing key and pass file' >&2; exit 1; }
fi

$BT/aapt2 compile --dir res -o build/res.zip
# Link once to generate R.java for the compiler, then once per flavor for the real packages
mkdir -p build/flavor-tv && echo tv > build/flavor-tv/flavor
$BT/aapt2 link -o build/r.apk -I "$JAR" --manifest AndroidManifest.xml build/res.zip -A assets -A build/flavor-tv --java build \
  --min-sdk-version 26 --target-sdk-version 34 --version-code "$VERSION_CODE" --version-name "$VERSION_NAME"
javac -encoding UTF-8 -nowarn -Xlint:-options -source 8 -target 8 -bootclasspath "$JAR:$BT/core-lambda-stubs.jar" -classpath "$LIBS" \
  -d build/classes $(find src build/me -name '*.java')
$BT/d8 --lib "$JAR" --min-api 26 --output build $(find build/classes -name '*.class') $(ls libs/*.jar)
mkdir -p build/lib && cp -R jni/* build/lib/

pack() { # flavor, manifest, output name, optional aapt2 flags
  flavor=$1 manifest=$2 output=$3
  shift 3
  mkdir -p "build/flavor-$flavor" && echo "$flavor" > "build/flavor-$flavor/flavor"
  $BT/aapt2 link -o "build/$flavor.apk" -I "$JAR" --manifest "$manifest" build/res.zip -A assets -A "build/flavor-$flavor" "$@" \
    --min-sdk-version 26 --target-sdk-version 34 --version-code "$VERSION_CODE" --version-name "$VERSION_NAME"
  (cd build && zip -q "$flavor.apk" classes*.dex && zip -qr "$flavor.apk" lib)
  $BT/zipalign -f -p 4 "build/$flavor.apk" "build/$flavor-aligned.apk"
  if [ "${UNSIGNED_RELEASE:-0}" = 1 ]; then
    output="build/unsigned/$output"
    cp "build/$flavor-aligned.apk" "$output"
  else
    "$BT/apksigner" sign --ks "$key" --ks-pass "file:$pass" --v4-signing-enabled false \
      --out "$output" "build/$flavor-aligned.apk"
  fi
  echo "built $(pwd)/$output"
}
# The phone build has no TV launcher entry and no TV banner
sed -e '/LEANBACK_LAUNCHER/d' -e 's| android:banner="@drawable/banner"||' AndroidManifest.xml > build/AndroidManifest-android.xml
if [ "${TEST_EXPORT:-}" = 1 ] && [ "${PHONE_QA:-}" = 1 ]; then
  "$BT/aapt2" compile --dir test/qa-res -o build/qa-res.zip
  sed -e 's/android:name="\./android:name="me.champdev.weblock./g' \
    -e 's/ChannelActivity" android:exported="false/ChannelActivity" android:exported="true/' \
    -e 's/SearchActivity" android:exported="false/SearchActivity" android:exported="true/' \
    -e 's/WebActivity" android:exported="false/WebActivity" android:exported="true/' \
    -e 's/<application /<application android:debuggable="true" /' \
    build/AndroidManifest-android.xml > build/AndroidManifest-phone-qa.xml
  pack android build/AndroidManifest-phone-qa.xml AnantPlay-Android-test.apk \
    --rename-manifest-package me.champdev.weblock.qa -R build/qa-res.zip
  exit 0
fi
# The version is in the file name, so you can tell builds apart in Telegram, Downloads and on the TV
if [ -n "$TEST_EXPORT" ]; then # device testing: ChannelActivity/WebActivity/IptvActivity exported so `adb shell am start` can open a page, and Home answers the HOME key (the emulator has no other launcher)
  sed -e 's|\(\.WebActivity" android:exported="\)false|\1true|' -e 's|\(\.ChannelActivity" android:exported="\)false|\1true|' -e 's|<application |<application android:debuggable="true" |' -e 's|\(\.IptvActivity" android:exported="\)false|\1true|' -e 's|\(\.TitleActivity" android:exported="\)false|\1true|' -e 's|\(\.PlayerActivity" android:exported="\)false|\1true|' -e 's|\(\.DownloadsActivity" android:exported="\)false|\1true|' -e 's|\(\.AuthActivity" android:exported="\)false|\1true|' -e 's|\(\.Cast\$Keep" android:exported="\)false|\1true|' -e 's|<category android:name="android.intent.category.LEANBACK_LAUNCHER"/>|&<category android:name="android.intent.category.HOME"/><category android:name="android.intent.category.DEFAULT"/>|' AndroidManifest.xml > build/AndroidManifest-test.xml
  pack tv build/AndroidManifest-test.xml AnantPlay-TV-test.apk
  sed -e '/LEANBACK_LAUNCHER/d' -e 's| android:banner="@drawable/banner"||' build/AndroidManifest-test.xml > build/AndroidManifest-android-test.xml
  pack android build/AndroidManifest-android-test.xml AnantPlay-Android-test.apk
  exit 0
fi
if [ -n "$DEBUG_TV" ]; then # a real device: the normal TV build with web inspection on (chrome://inspect), nothing else changed
  sed -e 's|<application |<application android:debuggable="true" |' AndroidManifest.xml > build/AndroidManifest-debug.xml
  pack tv build/AndroidManifest-debug.xml AnantPlay-TV-debug.apk
  sed -e '/LEANBACK_LAUNCHER/d' -e 's| android:banner="@drawable/banner"||' build/AndroidManifest-debug.xml > build/AndroidManifest-android-debug.xml
  pack android build/AndroidManifest-android-debug.xml AnantPlay-Android-debug.apk   # the same for a real phone
  exit 0
fi
pack tv AndroidManifest.xml "AnantPlay-TV-v$VERSION_NAME.apk"
pack android build/AndroidManifest-android.xml "AnantPlay-Android-v$VERSION_NAME.apk"
