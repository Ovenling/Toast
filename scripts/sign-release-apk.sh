#!/usr/bin/env bash
# Sign an already-built release APK using a single-key PKCS#12 keystore.
set -euo pipefail
if (( $# != 4 )); then
    echo "Usage: $0 UNSIGNED_APK SIGNED_APK VERSION VERSION_CODE" >&2
    exit 2
fi
unsigned=$1 output=$2 version=$3 code=$4
test -s "$unsigned"
test ! -e "$output"
: "${TOAST_KEYSTORE_BASE64:?Missing Base64-encoded Toast signing keystore}"
: "${TOAST_KEYSTORE_PASSWORD:?Missing Toast signing keystore password}"
: "${TOAST_SIGNER_SHA256:?Missing expected certificate SHA-256}"
[[ "$TOAST_SIGNER_SHA256" =~ ^[0-9a-f]{64}$ ]]

tools="${ANDROID_HOME:?Set ANDROID_HOME}/build-tools/35.0.0"
export LC_ALL=C
badging=$("$tools/aapt2" dump badging "$unsigned")
if [[ "$badging" != "package: name='ing.ovenl.toast' versionCode='$code' versionName='$version'"* ]]; then
    echo "Unexpected APK application ID, version code or version name." >&2
    exit 1
fi
if grep -qx 'application-debuggable' <<< "$badging"; then
    echo "A debuggable APK cannot be signed for release." >&2
    exit 1
fi

umask 077
work=$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/toast-sign.XXXXXX")
trap 'rm -rf -- "$work"' EXIT
printf '%s' "$TOAST_KEYSTORE_BASE64" | base64 --decode > "$work/signing.p12"
unset TOAST_KEYSTORE_BASE64

"$tools/zipalign" -P 16 -f 4 "$unsigned" "$work/aligned.apk"
bash "$tools/apksigner" sign --ks "$work/signing.p12" --ks-type PKCS12 \
    --ks-pass env:TOAST_KEYSTORE_PASSWORD --key-pass env:TOAST_KEYSTORE_PASSWORD \
    --v1-signing-enabled false --v2-signing-enabled false --v3-signing-enabled true \
    --v4-signing-enabled false --out "$work/signed.apk" "$work/aligned.apk"
unset TOAST_KEYSTORE_PASSWORD

verification=$(bash "$tools/apksigner" verify --verbose --print-certs -Werr "$work/signed.apk")
grep -Fx 'Verified using v3 scheme (APK Signature Scheme v3): true' <<< "$verification"
grep -Fx 'Number of signers: 1' <<< "$verification"
actual=$(sed -n 's/^Signer #1 certificate SHA-256 digest: //p' <<< "$verification")
if [[ "$actual" != "$TOAST_SIGNER_SHA256" ]]; then
    echo "Release certificate mismatch. The signed APK will not be emitted." >&2
    exit 1
fi
"$tools/zipalign" -c -P 16 4 "$work/signed.apk"
install -m644 "$work/signed.apk" "$output"
