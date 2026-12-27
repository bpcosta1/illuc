#!/usr/bin/env bash
set -euo pipefail

: "${ILLUC_ANDROID_KEYSTORE_BASE64:?Android release keystore is required}"
: "${ILLUC_ANDROID_KEYSTORE_PASSWORD:?Android release keystore password is required}"
sdk_root="${ANDROID_SDK_ROOT:-${ANDROID_HOME:?Android SDK is required}}"
tools="$sdk_root/build-tools/36.0.0"
unsigned=android/app/build/outputs/apk/release/app-release-unsigned.apk
umask 077
signing_dir=$(mktemp -d)
trap 'rm -rf "$signing_dir"' EXIT
printf '%s' "$ILLUC_ANDROID_KEYSTORE_BASE64" | base64 --decode > "$signing_dir/illuc.p12"
"$tools/zipalign" -P 16 -c 4 "$unsigned"
"$tools/apksigner" sign --ks "$signing_dir/illuc.p12" --ks-type PKCS12 \
  --ks-key-alias illuc --ks-pass env:ILLUC_ANDROID_KEYSTORE_PASSWORD \
  --out illuc-android.apk "$unsigned"
"$tools/apksigner" verify --print-certs illuc-android.apk
