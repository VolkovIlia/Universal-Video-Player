#!/bin/sh
set -eu
REPO=VolkovIlia/Universal-Video-Player
fail() { printf 'fork-publish: %s\n' "$*" >&2; exit 1; }
[ "$#" -eq 2 ] || fail 'usage: PREPARED SIGNED'
[ "${GITHUB_REPOSITORY:-}" = "$REPO" ] && [ "${GITHUB_REF:-}" = refs/heads/main ] || fail 'wrong repository or branch'
prepared=$1 signed=$2
: "${GH_TOKEN:?GitHub publish token required}"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
trap 'exit 1' HUP INT TERM
cmp -s "$prepared/receipt.json" "$signed/receipt.json" || fail 'signed receipt does not match prepared candidate'
sh scripts/fork-release-artifacts.sh verify "$signed"
tag=$(jq -er .tag "$prepared/receipt.json")
version=$(jq -er .version "$prepared/receipt.json")
sha=$(jq -er .candidate "$prepared/receipt.json")
mode=$(jq -er .mode "$prepared/receipt.json")
parent_tag=$(jq -er .upstream_tag "$prepared/receipt.json")
parent_sha=$(jq -er .upstream_sha "$prepared/receipt.json")
signer=$(cat "$signed/signer.sha256")

release_node() {
    pages=$(gh api --paginate --slurp "repos/$REPO/releases?per_page=100") || return 1
    printf '%s\n' "$pages" | jq -c --arg tag "$tag" '(add // []) | map(select(.tag_name==$tag)) | first // null'
}

check_owner() {
    printf '%s\n' "$1" | jq -e --arg sha "$sha" --arg signer "$signer" \
        '(.body | split("\n")) as $lines | ($lines | index("Candidate-SHA: " + $sha)) != null and
          ($lines | index("Signer-SHA256: " + $signer)) != null' >/dev/null ||
        fail 'existing release belongs to a different candidate or signer'
}

node=$(release_node) || fail 'cannot inspect existing release'
if [ "$node" != null ]; then
    check_owner "$node"
    if [ "$(printf '%s\n' "$node" | jq -r .draft)" = false ]; then
        remote=$(git ls-remote "https://github.com/$REPO.git" "refs/tags/$tag" | cut -f1)
        [ "$remote" = "$sha" ] || fail 'published release tag is not the verified candidate'
        printf 'Already published: %s\n' "$tag"
        exit 0
    fi
fi
sh scripts/fork-release.sh publish "$prepared"
if [ "$node" = null ]; then
    {
        printf 'Candidate-SHA: %s\nSigner-SHA256: %s\n' "$sha" "$signer"
        if [ "$mode" = sync ]; then printf 'Upstream-Tag: %s\nUpstream-SHA: %s\n' "$parent_tag" "$parent_sha"
        else printf 'Mode: publish-main\n'
        fi
    } > "$work/notes"
    gh release create --verify-tag --draft --repo "$REPO" --title "Fork $version" --notes-file "$work/notes" "$tag"
fi

node=$(release_node) || fail 'cannot confirm release draft'
check_owner "$node"
[ "$(printf '%s\n' "$node" | jq -r .draft)" = true ] || fail 'release ceased to be a draft'
set -- "AnantPlay-Android-v$version.apk" "AnantPlay-TV-v$version.apk" \
    AnantPlay-Android.apk AnantPlay-TV.apk SHA256SUMS.txt
(
    cd "$signed"
    gh release upload "$tag" --clobber --repo "$REPO" "$@"
)
node=$(release_node) || fail 'cannot list uploaded assets'
check_owner "$node"
[ "$(printf '%s\n' "$node" | jq -r .draft)" = true ] || fail 'release ceased to be a draft'
[ "$(printf '%s\n' "$node" | jq -r '.assets | length')" -eq "$#" ] || fail 'wrong number of uploaded assets'
for name do
    size=$(wc -c < "$signed/$name" | tr -d '[:space:]')
    printf '%s\n' "$node" | jq -e --arg name "$name" --argjson size "$size" \
        '[.assets[] | select(.name==$name and .size==$size and .state=="uploaded")] | length==1' >/dev/null ||
        fail "missing, wrong-sized or unfinished asset: $name"
    gh release download "$tag" --repo "$REPO" --pattern "$name" --dir "$work"
    cmp -s "$signed/$name" "$work/$name" || fail "uploaded asset bytes differ: $name"
done
sh scripts/fork-release.sh publish "$prepared"
gh release edit "$tag" --repo "$REPO" --verify-tag --draft=false --latest
