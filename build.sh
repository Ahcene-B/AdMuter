#!/usr/bin/env bash

set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
TOOLS_DIR="${ADMUTER_TOOLS:-$HOME/.admuter-build}"
SDK_DIR="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}"
GRADLE_VERSION="8.7"
CMDLINE_TOOLS_URL="https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"
APP_ID="io.github.ahceneb.admuter"     # the app's identifier (applicationId)
CODE_PACKAGE="com.example.admuter"     # the Kotlin package of its classes (namespace)

usage() {
  cat <<USAGE
Usage: ./build.sh             build the APK (debug build)
       ./build.sh --release   build a signed release APK (needs keystore.properties, see the README)
       ./build.sh --install   build, then install on a USB-connected phone
       ./build.sh --clean     clean build (all options can be combined)

Downloads JDK 17, the Android SDK and Gradle if missing (no sudo).
Running it accepts the Android SDK licenses on your behalf.
USAGE
}

DO_INSTALL=0
DO_CLEAN=0
DO_RELEASE=0
for arg in "$@"; do
  case "$arg" in
    --install) DO_INSTALL=1 ;;
    --clean)   DO_CLEAN=1 ;;
    --release) DO_RELEASE=1 ;;
    -h|--help) usage; exit 0 ;;
    *) echo "Unknown option: $arg (try --help)" >&2; exit 1 ;;
  esac
done

info() { printf '\033[1;34m==>\033[0m %s\n' "$*"; }
die()  { printf '\033[1;31mError:\033[0m %s\n' "$*" >&2; exit 1; }

download() {
  local url=$1 out=$2
  if command -v curl >/dev/null 2>&1; then
    curl -fL --retry 3 --progress-bar -o "$out" "$url"
  elif command -v wget >/dev/null 2>&1; then
    wget -q --show-progress -O "$out" "$url"
  else
    die "Need curl or wget. Install one, e.g.: sudo apt install curl"
  fi
}

for cmd in unzip tar; do
  command -v "$cmd" >/dev/null 2>&1 || die "'$cmd' is missing. Install it, e.g.: sudo apt install $cmd"
done

mkdir -p "$TOOLS_DIR"

java_major() {
  local v
  v=$("$1" -version 2>&1 | awk -F'"' '/version/ {print $2; exit}')
  [[ $v == 1.* ]] && v=${v#1.}      # old "1.8" style
  v=${v%%[!0-9]*}
  echo "${v:-0}"
}

JAVA_BIN=""
if [[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/java" ]]; then
  JAVA_BIN="$JAVA_HOME/bin/java"
elif command -v java >/dev/null 2>&1; then
  JAVA_BIN="$(command -v java)"
fi

JAVA_MAJOR=0
[[ -n "$JAVA_BIN" ]] && JAVA_MAJOR=$(java_major "$JAVA_BIN")
if (( JAVA_MAJOR >= 17 && JAVA_MAJOR <= 21 )); then
  JAVA_HOME="$(dirname "$(dirname "$(readlink -f "$JAVA_BIN")")")"
  info "Using Java $JAVA_MAJOR from $JAVA_HOME"
else
  (( JAVA_MAJOR > 0 )) && info "Your Java is version $JAVA_MAJOR; Gradle 8.7 needs 17–21, so using a separate JDK 17."
  JDK_DIR="$TOOLS_DIR/jdk-17"
  if [[ ! -x "$JDK_DIR/bin/java" ]]; then
    case "$(uname -m)" in
      x86_64)        arch=x64 ;;
      aarch64|arm64) arch=aarch64 ;;
      *) die "Unsupported CPU $(uname -m). Install JDK 17 yourself and set JAVA_HOME." ;;
    esac
    info "Downloading JDK 17 (Eclipse Temurin)…"
    download "https://api.adoptium.net/v3/binary/latest/17/ga/linux/$arch/jdk/hotspot/normal/eclipse" \
             "$TOOLS_DIR/jdk.tar.gz"
    rm -rf "$JDK_DIR"
    mkdir -p "$JDK_DIR"
    tar -xzf "$TOOLS_DIR/jdk.tar.gz" -C "$JDK_DIR" --strip-components=1
    rm -f "$TOOLS_DIR/jdk.tar.gz"
  fi
  JAVA_HOME="$JDK_DIR"
  info "Using downloaded JDK in $JAVA_HOME"
fi
export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"

SDKMANAGER="$SDK_DIR/cmdline-tools/latest/bin/sdkmanager"
if [[ ! -x "$SDKMANAGER" ]]; then
  info "Downloading Android command-line tools into $SDK_DIR…"
  mkdir -p "$SDK_DIR/cmdline-tools"
  download "$CMDLINE_TOOLS_URL" "$TOOLS_DIR/cmdline-tools.zip"
  rm -rf "$TOOLS_DIR/cmdline-tmp" "$SDK_DIR/cmdline-tools/latest"
  unzip -q "$TOOLS_DIR/cmdline-tools.zip" -d "$TOOLS_DIR/cmdline-tmp"
  mv "$TOOLS_DIR/cmdline-tmp/cmdline-tools" "$SDK_DIR/cmdline-tools/latest"
  rm -rf "$TOOLS_DIR/cmdline-tmp" "$TOOLS_DIR/cmdline-tools.zip"
fi
export ANDROID_HOME="$SDK_DIR" ANDROID_SDK_ROOT="$SDK_DIR"
export PATH="$SDK_DIR/platform-tools:$PATH"

missing=()
[[ -d "$SDK_DIR/platforms/android-34" ]]  || missing+=("platforms;android-34")
[[ -d "$SDK_DIR/build-tools/34.0.0" ]]    || missing+=("build-tools;34.0.0")
[[ -x "$SDK_DIR/platform-tools/adb" ]]    || missing+=("platform-tools")
if (( ${#missing[@]} )); then
  info "Accepting Android SDK licenses…"
  yes | "$SDKMANAGER" --sdk_root="$SDK_DIR" --licenses >/dev/null 2>&1 || true
  info "Installing SDK packages: ${missing[*]}"
  "$SDKMANAGER" --sdk_root="$SDK_DIR" "${missing[@]}"
fi

cd "$PROJECT_DIR"
echo "sdk.dir=$SDK_DIR" > local.properties

if [[ ! -x ./gradlew || ! -f gradle/wrapper/gradle-wrapper.jar ]]; then
  GRADLE_DIR="$TOOLS_DIR/gradle-$GRADLE_VERSION"
  if [[ ! -x "$GRADLE_DIR/bin/gradle" ]]; then
    info "Downloading Gradle $GRADLE_VERSION…"
    download "https://services.gradle.org/distributions/gradle-$GRADLE_VERSION-bin.zip" "$TOOLS_DIR/gradle.zip"
    unzip -q -o "$TOOLS_DIR/gradle.zip" -d "$TOOLS_DIR"
    rm -f "$TOOLS_DIR/gradle.zip"
  fi
  info "Generating Gradle wrapper (first run downloads build plugins, be patient)…"
  "$GRADLE_DIR/bin/gradle" wrapper --gradle-version "$GRADLE_VERSION" --no-daemon -q
  chmod +x ./gradlew
fi

if (( DO_CLEAN )); then
  info "Cleaning…"
  ./gradlew clean
fi

if (( DO_RELEASE )); then
  [[ -f "$PROJECT_DIR/keystore.properties" ]] || die "No keystore.properties: a release build must be signed.
  See 'Release builds' in the README (one keytool command, once)."
  info "Building signed release APK…"
  ./gradlew assembleRelease
  APK="$PROJECT_DIR/app/build/outputs/apk/release/app-release.apk"
else
  info "Building APK…"
  ./gradlew assembleDebug
  APK="$PROJECT_DIR/app/build/outputs/apk/debug/app-debug.apk"
fi
[[ -f "$APK" ]] || die "Build finished but no APK found at $APK"
cp "$APK" "$PROJECT_DIR/AdMuter.apk"
info "Done: $PROJECT_DIR/AdMuter.apk"

if (( DO_INSTALL )); then
  adb start-server >/dev/null 2>&1 || true
  state=$(adb get-state 2>&1 || true)
  if [[ $state != device ]]; then
    die "No usable phone found ($state).
  - Enable USB debugging (Settings → About phone → tap Build number 7×, then Developer options).
  - Plug in the phone and accept the 'Allow USB debugging' prompt.
  - If adb says 'no permissions', see the udev note in the README."
  fi
  info "Installing on phone…"
  adb install -r "$PROJECT_DIR/AdMuter.apk"
  adb shell am start -n "$APP_ID/$CODE_PACKAGE.MainActivity" >/dev/null 2>&1 || true
  info "Installed. Now turn on 'Ad Muter' in Accessibility settings."
fi
