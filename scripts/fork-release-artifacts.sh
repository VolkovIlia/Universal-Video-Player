#!/bin/sh
set -eu

fail() { printf 'fork-artifacts: %s\n' "$*" >&2; exit 1; }
BT="${ANDROID_HOME:?Android SDK required}/build-tools/${BUILD_TOOLS_VERSION:-35.0.0}"

receipt() {
    root=$1
    version=$(jq -er .version "$root/receipt.json")
    code=$(jq -er .code "$root/receipt.json")
    candidate=$(jq -er .candidate "$root/receipt.json")
    bundle_sha=$(jq -er .bundle_sha "$root/receipt.json")
    printf '%s\n' "$version" | grep -Eq '^[0-9]+\.[0-9]{1,2}\.[0-9]{1,2}$' || fail 'invalid artifact version'
    printf '%s\n' "$code" | grep -Eq '^[1-9][0-9]{0,9}$' || fail 'invalid artifact code'
    [ "$candidate" = "${EXPECTED_CANDIDATE:?candidate required}" ] || fail 'wrong candidate'
    [ "$bundle_sha" = "${EXPECTED_BUNDLE_SHA:?bundle SHA required}" ] || fail 'wrong bundle SHA'
    [ "$version" = "${VERSION_NAME:?version required}" ] && [ "$code" = "${VERSION_CODE:?version code required}" ] ||
        fail 'wrong artifact version or code'
    android="AnantPlay-Android-v$version.apk"
    tv="AnantPlay-TV-v$version.apk"
}

manifest_hash() { sha256sum "$1" | cut -d' ' -f1; }

checkout_candidate() {
    receipt "$1"
    [ "$(jq -er .base "$root/receipt.json")" = "${EXPECTED_BASE:?fork base required}" ] || fail 'wrong fork base'
    [ "$(git rev-parse HEAD)" = "$EXPECTED_BASE" ] || fail 'workflow was not checked out at fork base'
    [ "$(manifest_hash "$root/candidate.bundle")" = "$bundle_sha" ] || fail 'wrong build bundle'
    git fetch --no-tags "$root/candidate.bundle" \
        'refs/heads/fork-release-candidate:refs/fork-release/build-candidate'
    [ "$(git rev-parse refs/fork-release/build-candidate)" = "$candidate" ] || fail 'wrong build commit'
    git worktree add --detach "$2" "$candidate"
}

stage() {
    prepared=$1 out=$2
    receipt "$prepared"
    mkdir -p "$out"
    cp "$root/receipt.json" "$out/receipt.json"
    cp "build/unsigned/$android" "build/unsigned/$tv" "$out/"
    (cd "$out"; sha256sum "$android" "$tv" > unsigned.sha256)
    jq -n --arg candidate "$candidate" --arg bundle "$bundle_sha" --arg run "${GITHUB_RUN_ID:-local}" \
        --arg attempt "${GITHUB_RUN_ATTEMPT:-0}" --arg sha "$(manifest_hash "$out/unsigned.sha256")" \
        '{candidate:$candidate,bundle_sha:$bundle,run:$run,attempt:$attempt,unsigned_sha:$sha}' > "$out/build.json"
    printf '%s\n' "$(manifest_hash "$out/build.json")"
}

validate_input() {
    [ "$(manifest_hash "$root/build.json")" = "${EXPECTED_BUILD_SHA:?verified build SHA required}" ] || fail 'wrong build receipt'
    jq -e --arg candidate "$candidate" --arg bundle "$bundle_sha" --arg run "${GITHUB_RUN_ID:-local}" \
        --arg sha "$(manifest_hash "$root/unsigned.sha256")" \
        '.candidate==$candidate and .bundle_sha==$bundle and .run==$run and .unsigned_sha==$sha' \
        "$root/build.json" >/dev/null || fail 'unsigned files came from another build'
    [ "$(cd "$root"; sha256sum "$android" "$tv")" = "$(cat "$root/unsigned.sha256")" ] || fail 'unsigned APK changed'
    for input in "$root/$android" "$root/$tv"; do
        "$BT/zipalign" -c -p 4 "$input"
        if "$BT/apksigner" verify "$input" >/dev/null 2>&1; then fail 'candidate APK is already signed'; fi
    done
}

sign() (
    receipt "$1"; out=$2
    : "${KEYSTORE_B64:?release keystore is required}"
    : "${KEYSTORE_PASS:?release keystore password is required}"
    signer=$(printf '%s' "${FORK_SIGNER_SHA256:?expected public certificate SHA-256 required}" | tr '[:upper:]' '[:lower:]')
    printf '%s\n' "$signer" | grep -Eq '^[0-9a-f]{64}$' || fail 'invalid signer fingerprint'
    validate_input
    umask 077
    key_dir=$(mktemp -d)
    trap 'rm -rf "$key_dir"' EXIT
    trap 'exit 1' HUP INT TERM
    printf '%s' "$KEYSTORE_B64" | base64 -d > "$key_dir/release.jks"
    printf '%s' "$KEYSTORE_PASS" > "$key_dir/pass"
    unset KEYSTORE_B64 KEYSTORE_PASS
    mkdir -p "$out"
    for name in "$android" "$tv"; do
        "$BT/apksigner" sign --ks "$key_dir/release.jks" --ks-pass "file:$key_dir/pass" \
            --v4-signing-enabled false --out "$out/$name" "$root/$name"
    done
    verify_apk "$out/$android" android "$signer"
    verify_apk "$out/$tv" tv "$signer"
    cp "$out/$android" "$out/AnantPlay-Android.apk"
    cp "$out/$tv" "$out/AnantPlay-TV.apk"
    cp "$root/receipt.json" "$root/build.json" "$out/"
    (cd "$out"; sha256sum "$android" "$tv" AnantPlay-Android.apk AnantPlay-TV.apk > SHA256SUMS.txt)
    printf '%s\n' "$signer" > "$out/signer.sha256"
    printf '%s\n' "$(manifest_hash "$out/SHA256SUMS.txt")"
)

verify_apk() {
    apk=$1 flavor=$2 signer=$3
    "$BT/zipalign" -c -p 4 "$apk"
    printed=$("$BT/apksigner" verify --print-certs "$apk") || fail 'APK signature verification failed'
    actual=$(printf '%s\n' "$printed" | sed -n 's/^Signer #[0-9][0-9]* certificate SHA-256 digest: //p')
    [ "$actual" = "$signer" ] || fail 'APK uses the wrong certificate or has multiple signers'
    badging=$("$BT/aapt" dump badging "$apk") || fail 'cannot read manifest'
    printf '%s\n' "$badging" | grep -F "package: name='me.champdev.weblock' versionCode='$code' versionName='$version'" >/dev/null ||
        fail 'wrong APK package, version code or version name'
    tree=$("$BT/aapt" dump xmltree "$apk" AndroidManifest.xml) || fail 'cannot read manifest flags'
    if printf '%s\n' "$tree" | grep -Eq 'android:(debuggable|testOnly)\([^)]*\).*0xffffffff'; then
        fail 'debug or test APK cannot be published'
    fi
    [ "$(unzip -p "$apk" assets/flavor)" = "$flavor" ] || fail 'wrong APK flavor'
}

verify() {
    receipt "$1"
    [ "$(manifest_hash "$root/SHA256SUMS.txt")" = "${EXPECTED_SIGNED_SHA:?signed checksums SHA required}" ] ||
        fail 'signed artifact checksums changed'
    [ "$(manifest_hash "$root/build.json")" = "${EXPECTED_BUILD_SHA:?verified build SHA required}" ] || fail 'wrong build receipt'
    [ "$(cd "$root"; sha256sum "$android" "$tv" AnantPlay-Android.apk AnantPlay-TV.apk)" = "$(cat "$root/SHA256SUMS.txt")" ] ||
        fail 'signed APK bytes changed'
    cmp -s "$root/$android" "$root/AnantPlay-Android.apk" && cmp -s "$root/$tv" "$root/AnantPlay-TV.apk" || fail 'alias does not match signed APK'
    [ "$(cat "$root/signer.sha256")" = "$(printf '%s' "${FORK_SIGNER_SHA256:?expected signer required}" | tr '[:upper:]' '[:lower:]')" ] ||
        fail 'signed report identifies another certificate'
}

case ${1:-} in
    checkout) [ "$#" -eq 3 ] || fail 'usage: checkout PREPARED WORKTREE'; checkout_candidate "$2" "$3" ;;
    stage) [ "$#" -eq 3 ] || fail 'usage: stage PREPARED OUTPUT'; stage "$2" "$3" ;;
    sign) [ "$#" -eq 3 ] || fail 'usage: sign UNSIGNED OUTPUT'; sign "$2" "$3" ;;
    verify) [ "$#" -eq 2 ] || fail 'usage: verify SIGNED'; verify "$2" ;;
    *) fail 'expected stage, sign or verify' ;;
esac
