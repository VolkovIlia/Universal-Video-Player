#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)
S="$ROOT/scripts/fork-release.sh"
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
trap 'exit 1' HUP INT TERM
export GIT_CONFIG_NOSYSTEM=1 GIT_AUTHOR_NAME=Fixture GIT_AUTHOR_EMAIL=fixture@example.test
export GIT_COMMITTER_NAME=Fixture GIT_COMMITTER_EMAIL=fixture@example.test
export FORK_BASELINE_CODE=22400 FORK_RELEASES_JSON="$T/releases.json" FORK_UPSTREAM_JSON="$T/upstream.json"
export FORK_ORIGIN_URL="$T/fork.git" FORK_UPSTREAM_URL="$T/upstream.git"
printf '[]\n' > "$FORK_RELEASES_JSON"
printf '{"tag_name":"v2.24.0","draft":false,"prerelease":false}\n' > "$FORK_UPSTREAM_JSON"
git init -q -b main "$T/common"
cd "$T/common"
printf 'VERSION_NAME=${VERSION_NAME:-2.24.0}\nVERSION_CODE=${VERSION_CODE:-22400}\n' > build.sh
printf 'original\n' > shared.txt
git add build.sh shared.txt
git commit -qm common
base=$(git rev-parse HEAD)
git clone -q --bare "$T/common" "$FORK_ORIGIN_URL"
git clone -q --bare "$T/common" "$FORK_UPSTREAM_URL"
git clone -q "$FORK_ORIGIN_URL" "$T/fork"
git clone -q "$FORK_UPSTREAM_URL" "$T/upstream"
cd "$T/fork"
printf 'keep\n' > fork.txt
git add fork.txt
git commit -qm fork
git push -q origin main
forkbase=$(git rev-parse HEAD)
cd "$T/upstream"
printf 'upstream feature\n' > upstream.txt
git add upstream.txt
git commit -qm stable
upstream=$(git rev-parse HEAD)
git tag -a v2.24.0 -m stable
git push -q origin main v2.24.0

fresh() {
    work="$T/$1"
    git clone -q "$FORK_ORIGIN_URL" "$work"
    cd "$work"
}
prepare() { sh "$S" prepare "$1" "$T/$2"; }
publish() { sh "$S" publish "$T/$1"; }
should_fail() {
    if "$@" > "$T/failure" 2>&1; then echo "Expected failure: $*" >&2; exit 1; fi
}
remote() { git --git-dir="$FORK_ORIGIN_URL" rev-parse "$1"; }

fresh clean
prepare sync stage
receipt="$T/stage/receipt.json"
sha=$(jq -er .candidate "$receipt")
[ "$(jq -r .tag "$receipt")" = fork-v2.24.1 ]
[ "$(git show "$sha:fork.txt")" = keep ]
[ "$(git show "$sha:upstream.txt")" = 'upstream feature' ]
[ "$(remote refs/heads/main)" = "$forkbase" ]
[ "$(jq -r .upstream_sha "$receipt")" = "$upstream" ]
fresh clean-rerun
prepare sync stage-rerun
[ "$(jq -r .candidate "$T/stage-rerun/receipt.json")" = "$sha" ]
(
    git clone -q --bare "$FORK_ORIGIN_URL" "$T/clean-remote.git"
    export FORK_ORIGIN_URL="$T/clean-remote.git"
    publish stage
    [ "$(remote refs/heads/main)" = "$sha" ]
    [ "$(remote refs/tags/fork-v2.24.1)" = "$sha" ]
    fresh after-clean-publish
    prepare sync sync-already-merged
    [ "$(jq -r .tag "$T/sync-already-merged/receipt.json")" = fork-v2.24.1 ]
)

cd "$T/upstream"
git tag -f v2.24.0 "$base" >/dev/null
git push -q --force origin v2.24.0
fresh moved
should_fail publish stage
grep -q 'upstream tag moved' "$T/failure"
[ "$(remote refs/heads/main)" = "$forkbase" ]
cd "$T/upstream"
git tag -fa v2.24.0 -m stable "$upstream" >/dev/null
git push -q --force origin v2.24.0
fresh restored
prepare sync stage-good

fresh stale
printf 'concurrent\n' > concurrent.txt
git add concurrent.txt
git commit -qm concurrent
git push -q origin main
should_fail publish stage-good
grep -q 'fork main moved' "$T/failure"

fresh conflict
printf 'mine\n' > shared.txt
git commit -qam 'fork edits common file'
git push -q origin main
cd "$T/upstream"
printf 'theirs\n' > shared.txt
git commit -qam 'upstream edits common file'
git tag v2.24.2
git push -q origin main v2.24.2
printf '{"tag_name":"v2.24.2","draft":false,"prerelease":false}\n' > "$FORK_UPSTREAM_JSON"
fresh conflicting
should_fail prepare sync conflict-stage
grep -q 'v2.24.2.*conflict' "$T/failure"
grep -q 'shared.txt' "$T/failure"

fresh manual
prepare publish-main manual-stage
manual_sha=$(git rev-parse HEAD)
manual_tag=$(jq -er .tag "$T/manual-stage/receipt.json")
[ "$(jq -r .candidate "$T/manual-stage/receipt.json")" = "$manual_sha" ]
publish manual-stage
[ "$(remote "refs/tags/$manual_tag")" = "$manual_sha" ]
publish manual-stage
fresh reserved
prepare publish-main reserved-stage
[ "$(jq -r .tag "$T/reserved-stage/receipt.json")" = "$manual_tag" ]
jq -n --arg tag "$manual_tag" --arg v "${manual_tag#fork-v}" '[{
 tag_name:$tag,draft:false,prerelease:false,body:"Signer-SHA256: fixture",
 assets:[{name:("AnantPlay-Android-v"+$v+".apk")},{name:("AnantPlay-TV-v"+$v+".apk")},{name:"SHA256SUMS.txt"}]}]' > "$FORK_RELEASES_JSON"
fresh released
prepare publish-main done-stage
[ ! -f "$T/done-stage/receipt.json" ]

# A remote tag for another commit is not overwritten or silently renumbered.
printf '[]\n' > "$FORK_RELEASES_JSON"
fresh competing
printf 'development\n' >> fork.txt
git commit -qam another
git push -q origin main
fresh race
should_fail prepare publish-main race-stage
grep -q 'already reserved' "$T/failure"
[ "$(remote "refs/tags/$manual_tag")" = "$manual_sha" ]
printf 'fork delivery expectations pass\n'
