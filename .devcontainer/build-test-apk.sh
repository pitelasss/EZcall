#!/usr/bin/env bash
# Builds the unsigned test Sender and publishes it to the test-apk-output branch, like .github/workflows/test-apk.yml.
set -uo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
WORK=${WORK:-/opt/test-apk}
OUT=$WORK/out
SDK=$WORK/sdk
git config --global --add safe.directory "$ROOT"
SHA=$(git -C "$ROOT" rev-parse HEAD)
REMOTE=$(git -C "$ROOT" remote get-url origin)
mkdir -p "$OUT" "$SDK"
say() { echo; echo "=== $(date -u +%T) $*"; }

push() {
  if [ -n "${GITHUB_TOKEN:-}" ]; then
    git -c credential.helper= -c credential.helper='!f() { echo username=x-access-token; echo "password=$GITHUB_TOKEN"; }; f' push -q "$@"
  else
    git push -q "$@"
  fi
}

publish() {
  echo "commit=$SHA build=$1" > "$OUT/status.txt"
  rm -rf "$WORK/pub" && cp -r "$OUT" "$WORK/pub"
  (
    cd "$WORK/pub" || exit 1
    git init -q -b test-apk-output .
    git config user.name "pitelasss"
    git config user.email "pitelasss@users.noreply.github.com"
    git add -A && git commit -q -m "Test build of $SHA" &&
      push --force "$REMOTE" test-apk-output
  ) && say "Published: $1" || say "COULD NOT PUBLISH. The files are in $OUT"
}

prepare() {
  say "Installing Java and Go"
  export DEBIAN_FRONTEND=noninteractive
  apt-get update -q && apt-get install -yq openjdk-21-jdk-headless unzip curl git || return 1
  local java
  java=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
  export JAVA_HOME=$java
  local go
  go=$(awk '$1=="go"{print $2}' "$ROOT/android/vpngateway/go.mod")
  curl -fsSL "https://go.dev/dl/go$go.linux-amd64.tar.gz" | tar -xz -C "$WORK" || return 1
  export PATH="$JAVA_HOME/bin:$WORK/go/bin:$PATH"
  go version || return 1

  say "Installing the Android SDK"
  local ok=1 version
  for version in 14742923 13114758 12266719 11076708; do
    curl -fsSL -o "$WORK/tools.zip" \
      "https://dl.google.com/android/repository/commandlinetools-linux-${version}_latest.zip" && { ok=0; break; }
  done
  [ $ok = 0 ] || return 1
  rm -rf "$SDK/cmdline-tools" && mkdir -p "$SDK/cmdline-tools"
  unzip -q "$WORK/tools.zip" -d "$SDK/cmdline-tools" && mv "$SDK/cmdline-tools/cmdline-tools" "$SDK/cmdline-tools/latest" || return 1
  export ANDROID_HOME=$SDK ANDROID_SDK_ROOT=$SDK
  local manager=$SDK/cmdline-tools/latest/bin/sdkmanager
  (set +o pipefail; yes | "$manager" --licenses > /dev/null)
  "$manager" 'platform-tools' 'platforms;android-36' 'build-tools;36.0.0' 'ndk;28.2.13676358' > "$OUT/sdk.log" 2>&1 ||
    { tail -n 20 "$OUT/sdk.log"; return 1; }
}

build() {
  say "Building the APK. This takes about 10 minutes"
  cd "$ROOT/android" || return 1
  bash ./gradlew --no-daemon :app:assembleRelease -PsenderAbi=arm64 2>&1 | tee "$OUT/build.log" || return 1
  cp app/build/outputs/apk/release/app-release-unsigned.apk "$OUT/ezcall-sender-arm64-unsigned.apk"
}

exec > >(tee "$OUT/run.log") 2>&1
say "Test APK of $SHA"
if ! prepare; then
  publish failure
  say "FAILED while preparing"
  exit 0
fi
if ! build; then
  publish failure
  say "FAILED while building"
  exit 0
fi
publish success
say "THE APK IS READY. Running the unit tests"
bash ./gradlew --no-daemon :app:testDebugUnitTest > "$OUT/tests.log" 2>&1
tail -n 15 "$OUT/tests.log"
publish success
say "ALL DONE. You can close and delete this codespace"
exit 0
