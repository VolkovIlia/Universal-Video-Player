#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
cd "$ROOT"
: "${VERSION_NAME:?built version required}"
: "${VERSION_CODE:?built code required}"
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
trap 'exit 1' HUP INT TERM
export EXPECTED_CANDIDATE=1234567890123456789012345678901234567890
export EXPECTED_BUNDLE_SHA=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa
mkdir "$temp/prepared"
jq -n --arg candidate "$EXPECTED_CANDIDATE" --arg bundle_sha "$EXPECTED_BUNDLE_SHA" \
   --arg version "$VERSION_NAME" --argjson code "$VERSION_CODE" \
   '{$candidate,$bundle_sha,$version,$code}' > "$temp/prepared/receipt.json"
artifacts() { sh scripts/fork-release-artifacts.sh "$@"; }
should_fail() {
    if "$@" > "$temp/failure" 2>&1; then echo "Expected artifact rejection: $*" >&2; exit 1; fi
}
EXPECTED_BUILD_SHA=$(artifacts stage "$temp/prepared" "$temp/unsigned")
export EXPECTED_BUILD_SHA
should_fail env -u KEYSTORE_B64 -u KEYSTORE_PASS sh scripts/fork-release-artifacts.sh sign "$temp/unsigned" "$temp/no-key"
grep -q 'keystore is required' "$temp/failure"
keytool -genkeypair -keystore "$temp/key.p12" -storetype PKCS12 -alias fixture -keyalg RSA -keysize 2048 \
    -dname 'CN=Isolated APK fixture' -validity 1 -storepass fixture-password >/dev/null
keytool -exportcert -alias fixture -keystore "$temp/key.p12" -storepass fixture-password -file "$temp/cert.der" >/dev/null
FORK_SIGNER_SHA256=$(sha256sum "$temp/cert.der" | cut -d' ' -f1)
KEYSTORE_B64=$(base64 < "$temp/key.p12" | tr -d '\n')
KEYSTORE_PASS=fixture-password
export FORK_SIGNER_SHA256 KEYSTORE_B64 KEYSTORE_PASS
EXPECTED_SIGNED_SHA=$(artifacts sign "$temp/unsigned" "$temp/signed")
export EXPECTED_SIGNED_SHA
artifacts verify "$temp/signed"
should_fail env FORK_SIGNER_SHA256=0000000000000000000000000000000000000000000000000000000000000000 \
    sh scripts/fork-release-artifacts.sh sign "$temp/unsigned" "$temp/bad-signer"
grep -q 'wrong certificate' "$temp/failure"
printf 'altered' >> "$temp/signed/AnantPlay-Android.apk"
should_fail artifacts verify "$temp/signed"
grep -q 'signed APK bytes changed' "$temp/failure"
printf 'fork APK artifact expectations pass\n'
