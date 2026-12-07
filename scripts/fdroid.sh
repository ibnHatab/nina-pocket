#!/usr/bin/env bash
# F-Droid's build of the open APK (arm64-open), everything from source: the step its recipe runs before Gradle
# (fdroiddata metadata/live.nina.pocket.yml: build: scripts/fdroid.sh ..., then gradle arm64,open with
# nina.prepare=false and nina.unsigned=true). The same script runs on a developer's machine to check the recipe.
#
#   scripts/fdroid.sh ROOT [GO_SRC]
#
# ROOT: the checkouts build.sh reads beside nina-pocket (its REPO_ROOT): fsttm-live, nina-live, nina-narratives (nina-live's
#   catalog/domains links ../../nina-narratives/devices, so it sits beside nina-live), nina-google-plugin, nina-ha-plugin,
#   acasa (nina-ha-integration), perotheia-packages/metis-lang; at the commits of PINS.
# GO_SRC: a Go source tree (F-Droid's go srclib at the go.mod's version) built here with the system's Go as bootstrap;
#   without it, the go on PATH (GOTOOLCHAIN=local: no toolchain is downloaded).
# Env: ANDROID_HOME, ANDROID_NDK_HOME (NDK 27), JAVA_HOME; ORT_TOOLS=system (F-Droid: Debian's cmake and Python modules
#   for the ONNX runtime, nothing prebuilt), ORT_JOBS (a number of parallel jobs).
# What is fetched from the network, all source: Go modules (go.sum checked), gomobile at the pinned version, onnxruntime
# v1.32.0 (its commit checked) and the source archives its CMake lists with their hashes, Silero VAD's model (sha256).
set -euo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
root=$(cd "${1:?usage: scripts/fdroid.sh ROOT [GO_SRC]}" && pwd)
GOMOBILE_V=v0.0.0-20261117202452-47699113848a   # golang.org/x/mobile: the gomobile the release builds use
: "${ANDROID_NDK_HOME:?ANDROID_NDK_HOME: the NDK (r27)}"

if [ -n "${2:-}" ]; then
  go_src=$(cd "$2" && pwd)
  [ -x "$go_src/bin/go" ] || (cd "$go_src/src" && ./make.bash)
  export PATH="$go_src/bin:$PATH"
fi
export GOPATH="$here/out/gopath" GOFLAGS=-buildvcs=false GOTOOLCHAIN=local GOTOOLCHAIN_BIND=local
export PATH="$GOPATH/bin:$PATH"
go version
go install "golang.org/x/mobile/cmd/gomobile@$GOMOBILE_V" "golang.org/x/mobile/cmd/gobind@$GOMOBILE_V"

# the ONNX runtime with only her voice models' operators (scripts/onnxruntime.sh)
ort="$here/out/onnxruntime"
[ -s "$ort/libonnxruntime.so" ] || ORT_WORK="$here/out/onnxruntime-work" "$here/scripts/onnxruntime.sh" "$ort"

# the bridge, libmetis_rt, her catalog's image (metisc from metis-lang, built by build.sh) and her files: out/arm64/
REPO_ROOT="$root" ORT_SO="$ort/libonnxruntime.so" "$here/build.sh" arm64-open --prepare
