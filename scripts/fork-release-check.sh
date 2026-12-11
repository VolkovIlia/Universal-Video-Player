#!/bin/sh
set -eu
: "${ANDROID_HOME:?Android SDK required}"
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
trap 'exit 1' HUP INT TERM
if [ -z "${JSON_JAR:-}" ]; then
    JSON_JAR="$work/json-20240303.jar"
    curl --fail --silent --show-error --location \
        https://repo.maven.apache.org/maven2/org/json/json/20240303/json-20240303.jar -o "$JSON_JAR"
fi
printf '%s  %s\n' 3cf6cd6892e32e2b4c1c39e0f52f5248a2f5b37646fdfbb79a66b46b618414ed "$JSON_JAR" | sha256sum -c
export JSON_JAR
sh test/channel-check.sh ChannelDataTest GenericChannelDataTest CatalogItemTest CatalogRouteTest OperationLimitTest \
    ChannelFeedTest ChannelDetailTest ChannelWebViewTest ChannelMediaTest SiteVideoReaderTest \
    CatalogTest CatalogSearchPageTest ForkReleaseTest
sh test/fork-release.sh
sh test/fork-artifacts.sh
if ! command -v actionlint >/dev/null 2>&1; then
    GOBIN="$work" go install github.com/rhysd/actionlint/cmd/actionlint@v1.7.7
    PATH="$work:$PATH"
fi
actionlint .github/workflows/build.yml .github/workflows/release.yml .github/workflows/sync-upstream.yml
