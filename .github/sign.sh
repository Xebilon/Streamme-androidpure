#!/usr/bin/env bash
# Signs an APK with StreamMe's own secret key:  sign.sh in.apk out.apk
#
# KEY is "password:base64 of the key file (PKCS12, alias streamme)", from the repository's secret STREAMME_KEY.
# Version 1.0 was signed with a key that is in this repository. Android 9 and newer accept the change from that key to the
# secret one, because the old key signs a note that says so; so 1.1 installs over 1.0 and everything stays. Once that has
# happened, only the secret key can update the app. Android 8 and older don't know such notes and keep looking at the old key.
set -euo pipefail
in=$1; out=$2; cd "$(dirname "$0")/.."
if [ -z "${KEY:-}" ]; then echo "::error::The secret STREAMME_KEY is missing (Settings, Secrets and variables, Actions). Nothing is released without it."; exit 1; fi
KEY=$(printf %s "$KEY" | tr -d ' \r\n\t'); export NEW="${KEY%%:*}" OLD=reelbox-sideload
echo "::add-mask::$NEW"
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT; umask 077
printf %s "${KEY#*:}" | base64 -d > "$t/new.p12" || { echo "::error::STREAMME_KEY isn't complete. Copy the whole line again."; exit 1; }
tools=$(ls -d "${ANDROID_HOME:?}"/build-tools/* | sort -V | tail -1)
old=(--ks app/reelbox.keystore --ks-key-alias reelbox --ks-pass env:OLD)
new=(--ks "$t/new.p12" --ks-type PKCS12 --ks-key-alias streamme --ks-pass env:NEW)
"$tools/apksigner" rotate --out "$t/lineage" --old-signer "${old[@]}" --new-signer "${new[@]}"
"$tools/apksigner" sign "${old[@]}" --next-signer "${new[@]}" --lineage "$t/lineage" --rotation-min-sdk-version 28 --out "$out" "$in"
rm -f "$out.idsig"
"$tools/apksigner" verify --min-sdk-version 28 --print-certs "$out" | tee "$t/certs"
# the key's fingerprint is known, so a wrong key is noticed before anything is released
if [ -n "${EXPECT:-}" ] && ! grep -qi "SHA-256 digest: $EXPECT" "$t/certs"; then echo "::error::This isn't StreamMe's key (its fingerprint is different)."; exit 1; fi
