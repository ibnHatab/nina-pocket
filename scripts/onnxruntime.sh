#!/usr/bin/env bash
# The ONNX runtime her voice uses on arm64, built with only the operators her models need (the maintainer, 2026-12-07:
# the APK under 30 MB): libonnxruntime.so 14 MB instead of Microsoft's 36 (Maven's onnxruntime-android), the same
# version, so fsttm-live's onnxruntime_go binding is unchanged. build.sh takes it as ORT_SO.
#
#   scripts/onnxruntime.sh [OUT_DIR]     → OUT_DIR/libonnxruntime.so (default out/onnxruntime)
#
# --no_telemetry: onnxruntime 1.32 builds Microsoft's telemetry client (1DS, cpp_client_telemetry) into native builds by
# default; none here (her data stays on the device; F-Droid's policy too).
# The operators: third_party/onnxruntime-ops.config, made from the models the APK carries (openWakeWord's melspectrogram
# and embedding, her wake word, Silero VAD) by onnxruntime's tools/python/create_reduced_build_config.py. A model
# needing another operator (a new wake word trained otherwise) fails at its session: make the config again from it.
# Needs: git, Ninja, ANDROID_HOME's NDK 27 (ANDROID_NDK_HOME), and either uv (cmake >= 3.28, flatbuffers and numpy put
# in a venv here) or, with ORT_TOOLS=system, those from the system (F-Droid's build server: Debian's cmake,
# python3-flatbuffers, python3-numpy; nothing prebuilt fetched).
set -euo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
ORT_V=1.32.0
ORT_COMMIT=fab30a46491a40f5e4c968b80e8a59acbbb91b53   # v1.32.0, checked after the clone
out=$(mkdir -p "${1:-$here/out/onnxruntime}" && cd "${1:-$here/out/onnxruntime}" && pwd)
work="${ORT_WORK:-$HOME/.cache/nina-pocket/onnxruntime-$ORT_V}"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
NDK="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/27.0.12077973}"
mkdir -p "$work"
[ -d "$work/src/.git" ] || git clone -q --depth 1 --branch "v$ORT_V" https://github.com/microsoft/onnxruntime.git "$work/src"
[ "$(git -C "$work/src" rev-parse HEAD)" = "$ORT_COMMIT" ] || { echo "onnxruntime v$ORT_V is not $ORT_COMMIT" >&2; exit 1; }
if [ "${ORT_TOOLS:-}" != system ]; then
  if [ ! -x "$work/venv/bin/cmake" ]; then
    uv venv -q "$work/venv" && uv pip install -q --python "$work/venv/bin/python" "cmake>=3.28,<4" flatbuffers numpy
  fi
  export PATH="$work/venv/bin:$PATH"
fi
(cd "$work/src" && python3 tools/ci_build/build.py --build_dir "$work/build" --config MinSizeRel --android \
  --android_sdk_path "$ANDROID_HOME" --android_ndk_path "$NDK" --android_abi arm64-v8a --android_api 26 \
  --build_shared_lib --no_telemetry --include_ops_by_config "$here/third_party/onnxruntime-ops.config" --disable_ml_ops \
  --skip_tests --parallel ${ORT_JOBS:-} --cmake_generator Ninja --skip_submodule_sync --update --build \
  --cmake_extra_defines onnxruntime_BUILD_UNIT_TESTS=OFF \
    "CMAKE_C_FLAGS=-ffile-prefix-map=$work=/ort" "CMAKE_CXX_FLAGS=-ffile-prefix-map=$work=/ort")   # reproducible: no path of this machine
"$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip" --strip-unneeded \
  -o "$out/libonnxruntime.so" "$work/build/MinSizeRel/libonnxruntime.so"
ls -la "$out/libonnxruntime.so"
