#!/usr/bin/env bash
# Builds Notch Capsule with the Android SDK tools only. No Gradle, no network.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
APP="$ROOT/app/src/main"
BUILD="$ROOT/.build"
DIST="$ROOT/dist"
VERSION_NAME="1.4.1"
VERSION_CODE="7"
APK_NAME="NotchCapsule-v${VERSION_NAME}.apk"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [ -z "$SDK" ] || [ ! -d "$SDK" ]; then
  echo "Set ANDROID_HOME to your Android SDK folder first." >&2
  exit 1
fi
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
  JAVAC="$JAVA_HOME/bin/javac"
  JAVA="$JAVA_HOME/bin/java"
  KEYTOOL="$JAVA_HOME/bin/keytool"
else
  JAVAC="$(command -v javac || true)"
  JAVA="$(command -v java || true)"
  KEYTOOL="$(command -v keytool || true)"
fi
if [ -z "$JAVAC" ] || [ -z "$JAVA" ] || [ -z "$KEYTOOL" ]; then
  echo "JDK 17 is required. Set JAVA_HOME or put java, javac and keytool on PATH." >&2
  exit 1
fi
export PATH="$(dirname "$JAVA"):$PATH"

BUILD_TOOLS="$(find "$SDK/build-tools" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | sort -V | tail -1)"
PLATFORM="$SDK/platforms/android-36"
if [ -z "$BUILD_TOOLS" ] || [ ! -x "$BUILD_TOOLS/aapt2" ]; then
  echo "Install Android build-tools (for example: sdkmanager 'build-tools;36.0.0')." >&2
  exit 1
fi
if [ ! -f "$PLATFORM/android.jar" ]; then
  echo "Install the Android 16 platform (sdkmanager 'platforms;android-36')." >&2
  exit 1
fi
ANDROID_JAR="$PLATFORM/android.jar"

rm -rf "$BUILD"
mkdir -p "$BUILD/gen" "$BUILD/classes" "$BUILD/dex" "$DIST"

echo "[1/6] Compiling resources"
"$BUILD_TOOLS/aapt2" compile --dir "$APP/res" -o "$BUILD/res.zip"
"$BUILD_TOOLS/aapt2" link \
  -o "$BUILD/base.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$APP/AndroidManifest.xml" \
  -R "$BUILD/res.zip" \
  --java "$BUILD/gen" \
  --auto-add-overlay \
  --min-sdk-version 26 \
  --target-sdk-version 36 \
  --version-code "$VERSION_CODE" \
  --version-name "$VERSION_NAME"

echo "[2/6] Compiling Java"
find "$APP/java" "$BUILD/gen" -name '*.java' > "$BUILD/sources.txt"
"$JAVAC" -source 8 -target 8 -encoding UTF-8 -Xlint:all,-options \
  -bootclasspath "$ANDROID_JAR" \
  -classpath "$BUILD/gen" \
  -d "$BUILD/classes" \
  @"$BUILD/sources.txt"

echo "[3/6] Building classes.dex"
find "$BUILD/classes" -name '*.class' > "$BUILD/classes.txt"
"$BUILD_TOOLS/d8" --release --min-api 26 --lib "$ANDROID_JAR" \
  --output "$BUILD/dex" @"$BUILD/classes.txt"

echo "[4/6] Packing APK"
cp "$BUILD/base.apk" "$BUILD/unaligned.apk"
python3 - "$BUILD/unaligned.apk" "$BUILD/dex/classes.dex" <<'PY'
import sys, zipfile
apk, dex = sys.argv[1], sys.argv[2]
with zipfile.ZipFile(apk, 'a', zipfile.ZIP_DEFLATED) as z:
    z.write(dex, 'classes.dex')
PY
"$BUILD_TOOLS/zipalign" -f 4 "$BUILD/unaligned.apk" "$BUILD/aligned.apk"

echo "[5/6] Signing"
if [ ! -f "$ROOT/.build-key/debug.keystore" ]; then
  mkdir -p "$ROOT/.build-key"
  "$KEYTOOL" -genkeypair -keystore "$ROOT/.build-key/debug.keystore" \
    -storepass android -keypass android -alias notchcapsule \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -dname "CN=Notch Capsule, O=Local Build, C=IN" >/dev/null 2>&1
fi
KEYSTORE="$ROOT/.build-key/debug.keystore"
"$BUILD_TOOLS/apksigner" sign \
  --ks "$KEYSTORE" \
  --ks-key-alias notchcapsule \
  --ks-pass pass:android \
  --key-pass pass:android \
  --out "$DIST/$APK_NAME" \
  "$BUILD/aligned.apk"
"$BUILD_TOOLS/apksigner" verify --verbose "$DIST/$APK_NAME" | sed -n '1,8p'

echo "[6/6] Done"
ls -lh "$DIST/$APK_NAME"
echo "APK: $DIST/$APK_NAME"
