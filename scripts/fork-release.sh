#!/bin/sh
set -eu

FORK=VolkovIlia/Universal-Video-Player
PARENT=AnantPlay/android
ORIGIN=${FORK_ORIGIN_URL:-https://github.com/$FORK.git}
UPSTREAM=${FORK_UPSTREAM_URL:-https://github.com/$PARENT.git}
CANDIDATE_REF=refs/heads/fork-release-candidate

fail() { printf 'fork-release: %s\n' "$*" >&2; exit 1; }
sha_ok() { printf '%s\n' "$1" | grep -Eq '^[0-9a-f]{40}$'; }
version_code() (
    printf '%s\n' "$1" | grep -Eq '^(0|[1-9][0-9]{0,5})\.(0|[1-9][0-9]?)\.(0|[1-9][0-9]?)$' || exit 1
    IFS=.; set -- $1
    value=$((10000 * $1 + 100 * $2 + $3))
    [ "$value" -gt 0 ] && [ "$value" -le 2100000000 ] || exit 1
    printf '%s\n' "$value"
)
version_name() { printf '%d.%d.%d\n' "$(( $1 / 10000 ))" "$(( $1 / 100 % 100 ))" "$(( $1 % 100 ))"; }

fork_git() {
    if [ -z "${FORK_ORIGIN_URL:-}" ] && [ -n "${GH_TOKEN:-}" ]; then
        auth=$(printf 'x-access-token:%s' "$GH_TOKEN" | base64 | tr -d '\n')
        GIT_CONFIG_COUNT=1 GIT_CONFIG_KEY_0=http.https://github.com/.extraHeader \
            GIT_CONFIG_VALUE_0="Authorization: Basic $auth" git "$@"
    else git "$@"
    fi
}

upstream_release() {
    if [ -n "${FORK_UPSTREAM_JSON:-}" ]; then cat "$FORK_UPSTREAM_JSON"
    else gh api "repos/$PARENT/releases/latest"
    fi
}

fork_releases() {
    if [ -n "${FORK_RELEASES_JSON:-}" ]; then cat "$FORK_RELEASES_JSON"
    else
        pages=$(gh api --paginate --slurp "repos/$FORK/releases?per_page=100") || return 1
        printf '%s\n' "$pages" | jq -e 'add // []'
    fi
}

latest_upstream() {
    upstream_tag=$(upstream_release | jq -er 'select(.draft == false and .prerelease == false) | .tag_name') ||
        fail 'upstream stable release unavailable'
    case $upstream_tag in v*) version_code "${upstream_tag#v}" >/dev/null || fail 'invalid upstream tag' ;;
        *) fail 'invalid upstream tag' ;;
    esac
    upstream_ref="refs/fork-release/upstream/tags/$upstream_tag"
    git fetch --no-tags "$UPSTREAM" "refs/tags/$upstream_tag:$upstream_ref" \
        'refs/heads/main:refs/fork-release/upstream/main'
    upstream_oid=$(git rev-parse "$upstream_ref")
    upstream_sha=$(git rev-parse "$upstream_ref^{commit}")
    git merge-base --is-ancestor "$upstream_sha" refs/fork-release/upstream/main ||
        fail "$upstream_tag is not on upstream main"
}

merge_upstream() {
    # The same unpublished base and upstream commit must produce the same merge SHA on rerun.
    a=$(git show -s --format=%ct "$base")
    b=$(git show -s --format=%ct "$upstream_sha")
    [ "$a" -ge "$b" ] || a=$b
    when="@$((a + 1)) +0000"
    merge_work="$out/merge-work"
    git worktree add --detach "$merge_work" "$base"
    if ! GIT_AUTHOR_DATE="$when" GIT_COMMITTER_DATE="$when" \
        GIT_AUTHOR_NAME='Fork release' GIT_COMMITTER_NAME='Fork release' \
        GIT_AUTHOR_EMAIL='fork-release@users.noreply.github.com' \
        GIT_COMMITTER_EMAIL='fork-release@users.noreply.github.com' \
        git -C "$merge_work" -c commit.gpgsign=false merge --no-ff -m "Merge upstream $upstream_tag (stable)" "$upstream_sha"; then
        printf 'fork-release: %s merge conflict; fork refs unchanged\n' "$upstream_tag" >&2
        git -C "$merge_work" diff --name-only --diff-filter=U >&2
        git worktree remove --force "$merge_work"
        exit 1
    fi
    candidate=$(git -C "$merge_work" rev-parse HEAD)
    git worktree remove "$merge_work"
}

check_policy() {
    changed=$(git diff --name-only "$1" "$2" -- .github/workflows scripts/fork-release\* \
        build.sh warp/build.sh test/channel-check.sh test/fork-release.sh ':(glob)test/*Test.java')
    [ -z "$changed" ] || fail "publication or check changes require review before a rerun:
$changed"
}

published_tags() {
    jq -er '.[] | select(.draft == false and .prerelease == false) | . as $r |
      select(.tag_name | startswith("fork-v")) | (.tag_name | sub("^fork-v";"")) as $v |
      select((.body // "") | test("(^|\\n)Signer-SHA256: ")) |
      [.assets[].name] as $a |
      select(($a | index("AnantPlay-Android-v" + $v + ".apk")) != null and
        ($a | index("AnantPlay-TV-v" + $v + ".apk")) != null and
        ($a | index("SHA256SUMS.txt")) != null) | $r.tag_name' "$1" || [ "$?" -eq 4 ]
}

source_version_code() {
    defaults=$(git show "$candidate:build.sh") || fail 'build version is missing'
    name=$(printf '%s\n' "$defaults" | sed -n 's/^VERSION_NAME=${VERSION_NAME:-\([0-9.]*\)}.*/\1/p')
    declared=$(printf '%s\n' "$defaults" | sed -n 's/^VERSION_CODE=${VERSION_CODE:-\([0-9]*\)}.*/\1/p')
    source_code=$(version_code "$name") || fail 'invalid version in candidate build.sh'
    [ "$source_code" = "$declared" ] || fail 'candidate version name and code do not agree'
}

select_number() {
    last=0
    for released in $(cat "$out/published-tags"); do
        n=$(version_code "${released#fork-v}") || continue
        [ "$last" -ge "$n" ] || last=$n
        released_sha=$(git rev-parse --verify "refs/fork-release/tags/$released^{commit}" 2>/dev/null) ||
            fail "published release is missing tag $released"
        if [ "$released_sha" = "$candidate" ]; then tag=; return; fi
    done
    tag=
    for reserved in $(git for-each-ref --format='%(refname:strip=3)' 'refs/fork-release/tags/fork-v*'); do
        n=$(version_code "${reserved#fork-v}") || continue
        if [ "$(git rev-parse "refs/fork-release/tags/$reserved^{commit}")" = "$candidate" ]; then
            [ -z "$tag" ] || fail "multiple reserved tags for $candidate"
            tag=$reserved; code=$n
        fi
    done
    if [ -n "$tag" ]; then
        [ "$code" -gt "$last" ] && [ "$code" -gt "$FORK_BASELINE_CODE" ] || fail 'reserved number is no longer installable'
        return
    fi
    [ "$new_candidate" = yes ] || return 0
    source_version_code
    code=$((last + 1))
    [ "$code" -gt "$FORK_BASELINE_CODE" ] || code=$((FORK_BASELINE_CODE + 1))
    [ "$code" -ge "$source_code" ] || code=$source_code
    [ "$code" -le 2100000000 ] || fail 'Android version code exhausted'
    tag="fork-v$(version_name "$code")"
    if git show-ref --verify --quiet "refs/fork-release/tags/$tag"; then fail "$tag already reserved for another commit"; fi
}

prepare() {
    mode=$1 out=$2
    case $mode in sync|publish-main) ;; *) fail 'prepare mode must be sync or publish-main' ;; esac
    printf '%s\n' "${FORK_BASELINE_CODE:-}" | grep -Eq '^[1-9][0-9]{0,9}$' || fail 'set the verified FORK_BASELINE_CODE'
    [ "$FORK_BASELINE_CODE" -lt 2100000000 ] || fail 'baseline outside Android range'
    mkdir -p "$out"
    base=$(git rev-parse HEAD)
    remote_main=$(fork_git ls-remote --exit-code "$ORIGIN" refs/heads/main | cut -f1)
    [ "$base" = "$remote_main" ] || fail 'checkout is not the current fork main'
    fork_git fetch --no-tags "$ORIGIN" 'refs/tags/fork-v*:refs/fork-release/tags/fork-v*'
    fork_releases > "$out/releases.json"
    jq -e 'type == "array"' "$out/releases.json" >/dev/null || fail 'invalid fork releases response'
    published_tags "$out/releases.json" > "$out/published-tags"
    upstream_tag= upstream_sha= upstream_oid=
    candidate=$base
    new_candidate=yes
    if [ "$mode" = sync ]; then
        latest_upstream
        if git merge-base --is-ancestor "$upstream_sha" "$base"; then new_candidate=no
        else merge_upstream
        fi
    fi
    check_policy "$base" "$candidate"
    select_number
    if [ -z "$tag" ]; then
        printf 'fork-release: no unpublished candidate\n'
        if [ -n "${GITHUB_OUTPUT:-}" ]; then printf 'ready=false\n' >> "$GITHUB_OUTPUT"; fi
        return
    fi
    write_receipt
}

write_receipt() {
    git update-ref "$CANDIDATE_REF" "$candidate"
    git bundle create "$out/candidate.bundle" "$CANDIDATE_REF"
    bundle_sha=$(sha256sum "$out/candidate.bundle" | cut -d' ' -f1)
    jq -n --arg base "$base" --arg candidate "$candidate" --arg tag "$tag" --arg mode "$mode" \
        --argjson code "$code" --arg version "${tag#fork-v}" --arg bundle_sha "$bundle_sha" \
        --arg upstream_tag "$upstream_tag" --arg upstream_sha "$upstream_sha" --arg upstream_oid "$upstream_oid" \
        '{base:$base,candidate:$candidate,tag:$tag,mode:$mode,code:$code,version:$version,bundle_sha:$bundle_sha,
          upstream_tag:$upstream_tag,upstream_sha:$upstream_sha,upstream_oid:$upstream_oid}' > "$out/receipt.json"
    if [ -n "${GITHUB_OUTPUT:-}" ]; then
        { printf 'ready=true\n'; jq -r 'to_entries[] | "\(.key)=\(.value)"' "$out/receipt.json"; } >> "$GITHUB_OUTPUT"
    fi
}

verify_upstream() {
    [ -n "$upstream_tag" ] || return 0
    git ls-remote --exit-code --tags "$UPSTREAM" "refs/tags/$upstream_tag" "refs/tags/$upstream_tag^{}" > "$refs" ||
        fail 'upstream tag moved or disappeared'
    oid=$(awk -v ref="refs/tags/$upstream_tag" '$2==ref {print $1}' "$refs")
    peeled=$(awk -v ref="refs/tags/$upstream_tag^{}" '$2==ref {print $1}' "$refs")
    [ "$oid" = "$upstream_oid" ] && [ "${peeled:-$oid}" = "$upstream_sha" ] || fail 'upstream tag moved'
}

publish() {
    out=$1
    base=$(jq -er .base "$out/receipt.json")
    candidate=$(jq -er .candidate "$out/receipt.json")
    tag=$(jq -er .tag "$out/receipt.json")
    upstream_tag=$(jq -er .upstream_tag "$out/receipt.json")
    upstream_sha=$(jq -er .upstream_sha "$out/receipt.json")
    upstream_oid=$(jq -er .upstream_oid "$out/receipt.json")
    sha_ok "$base" && sha_ok "$candidate" || fail 'invalid receipt commit'
    [ "fork-v$(jq -er .version "$out/receipt.json")" = "$tag" ] &&
        [ "$(version_code "${tag#fork-v}")" = "$(jq -er .code "$out/receipt.json")" ] || fail 'invalid receipt tag'
    [ "$(sha256sum "$out/candidate.bundle" | cut -d' ' -f1)" = "$(jq -er .bundle_sha "$out/receipt.json")" ] || fail 'wrong candidate bundle'
    git fetch --no-tags "$out/candidate.bundle" "$CANDIDATE_REF:refs/fork-release/candidate"
    [ "$(git rev-parse refs/fork-release/candidate)" = "$candidate" ] || fail 'candidate SHA differs from bundle'
    git merge-base --is-ancestor "$base" "$candidate" || fail 'candidate would overwrite fork history'
    check_policy "$base" "$candidate"
    guard=$(mktemp -d)
    trap 'rm -rf "$guard"' EXIT
    refs="$guard/refs"
    verify_upstream
    fork_git ls-remote "$ORIGIN" refs/heads/main "refs/tags/$tag" > "$refs"
    main=$(awk '$2=="refs/heads/main" {print $1}' "$refs")
    existing=$(awk -v tag="refs/tags/$tag" '$2==tag {print $1}' "$refs")
    if [ "$existing" = "$candidate" ] && [ "$main" = "$candidate" ]; then return 0; fi
    [ "$main" = "$base" ] || fail 'fork main moved since verification'
    [ -z "$existing" ] || fail "fork tag $tag already reserved for another commit"
    guard_push
}

# Git refuses a concurrent update after the server advertises its refs. The hook rejects an
# already changed advertisement too, without turning a normal fast-forward into a force push.
guard_push() {
    cat > "$guard/pre-push" <<'HOOK'
#!/bin/sh
set -eu
main=no tag=no
while read -r local_ref new ref old; do
  case $ref in
    refs/heads/main)
      [ "$new" = "$FORK_PUSH_SHA" ] && [ "$old" = "$FORK_PUSH_BASE" ] || exit 1
      main=yes ;;
    "refs/tags/$FORK_PUSH_TAG")
      [ "$new" = "$FORK_PUSH_SHA" ] && [ "$old" = 0000000000000000000000000000000000000000 ] || exit 1
      tag=yes ;;
    *) exit 1 ;;
  esac
done
[ "$tag" = yes ] && { [ "$FORK_PUSH_SHA" = "$FORK_PUSH_BASE" ] || [ "$main" = yes ]; }
HOOK
    chmod +x "$guard/pre-push"
    export FORK_PUSH_BASE=$base FORK_PUSH_SHA=$candidate FORK_PUSH_TAG=$tag
    fork_git -c core.hooksPath="$guard" push --atomic "$ORIGIN" "$candidate:refs/tags/$tag" \
        "$candidate:refs/heads/main"
}

case ${1:-} in
    prepare) [ "$#" -eq 3 ] || fail 'usage: prepare MODE OUT'; prepare "$2" "$3" ;;
    publish) [ "$#" -eq 2 ] || fail 'usage: publish OUT'; publish "$2" ;;
    *) fail 'usage: fork-release.sh {prepare MODE OUT|publish OUT}' ;;
esac
