#!/usr/bin/env bash
set -euo pipefail

sdk_root="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
if [[ -z "$sdk_root" ]]; then
  echo "ANDROID_SDK_ROOT / ANDROID_HOME is not set" >&2
  exit 1
fi
packages=()
if [[ ! -d "${sdk_root}/platforms/android-37.0" && ! -d "${sdk_root}/platforms/android-37" ]]; then
  packages+=("platforms;android-37.0")
fi
if [[ ! -d "${sdk_root}/build-tools/36.0.0" ]]; then
  packages+=("build-tools;36.0.0")
fi
if (( ${#packages[@]} > 0 )); then
  sdkmanager="${sdk_root}/cmdline-tools/latest/bin/sdkmanager"
  if [[ ! -x "$sdkmanager" ]]; then
    sdkmanager=$(command -v sdkmanager || true)
  fi
  if [[ -z "$sdkmanager" || ! -x "$sdkmanager" ]]; then
    echo "sdkmanager not found under $sdk_root" >&2
    exit 1
  fi
  (yes || true) | "$sdkmanager" --sdk_root="$sdk_root" --licenses > /dev/null
  "$sdkmanager" --sdk_root="$sdk_root" "${packages[@]}"
fi
