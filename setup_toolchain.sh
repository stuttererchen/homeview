#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)/toolchain"
mkdir -p "$ROOT"

if [ ! -d "$ROOT/jdk/Contents/Home" ]; then
  echo "=== 1. Downloading Portable Temurin JDK 17 (macOS arm64) ==="
  curl -fSL "https://api.adoptium.net/v3/binary/latest/17/ga/mac/aarch64/jdk/hotspot/normal/eclipse" -o "$ROOT/jdk17.tar.gz"
  mkdir -p "$ROOT/jdk_tmp"
  tar -xzf "$ROOT/jdk17.tar.gz" -C "$ROOT/jdk_tmp"
  mv "$ROOT/jdk_tmp"/* "$ROOT/jdk"
  rmdir "$ROOT/jdk_tmp"
  rm -f "$ROOT/jdk17.tar.gz"
fi

export JAVA_HOME="$ROOT/jdk/Contents/Home"
export PATH="$JAVA_HOME/bin:$PATH"
java -version

SDK="$ROOT/android-sdk"
if [ ! -x "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
  echo "=== 2. Downloading Official Android Command-Line Tools (macOS) ==="
  curl -fSL "https://dl.google.com/android/repository/commandlinetools-mac-11076708_latest.zip" -o "$ROOT/cmdline-tools.zip"
  mkdir -p "$SDK/cmdline-tools/tmp"
  unzip -q "$ROOT/cmdline-tools.zip" -d "$SDK/cmdline-tools/tmp"
  mv "$SDK/cmdline-tools/tmp/cmdline-tools" "$SDK/cmdline-tools/latest"
  rmdir "$SDK/cmdline-tools/tmp"
  rm -f "$ROOT/cmdline-tools.zip"
fi

export ANDROID_SDK_ROOT="$SDK"
if [ ! -f "$SDK/platforms/android-29/android.jar" ] || [ ! -x "$SDK/build-tools/30.0.3/aapt2" ]; then
  echo "=== 3. Installing Android SDK 29 & build-tools 30.0.3 ==="
  yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$SDK" --licenses >/dev/null || true
  "$SDK/cmdline-tools/latest/bin/sdkmanager" --sdk_root="$SDK" "platforms;android-29" "build-tools;30.0.3"
fi

echo "=== Toolchain Ready! ==="
ls -lh "$SDK/platforms/android-29/android.jar" "$SDK/build-tools/30.0.3/aapt2" "$SDK/build-tools/30.0.3/d8" "$SDK/build-tools/30.0.3/zipalign"
