#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?Android SDK directory required}"
: "${JSON_JAR:?JVM org.json 20240303 JAR required}"
[ "$#" -gt 0 ] || { echo 'usage: sh test/channel-check.sh TEST_CLASS ...' >&2; exit 2; }
[ -f "$JSON_JAR" ] && [ -d build/classes ] || { echo 'JVM JSON JAR and compiled Android classes required' >&2; exit 2; }
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
trap 'exit 1' HUP INT TERM
cp="$JSON_JAR:build/classes:$ANDROID_HOME/platforms/android-34/android.jar:libs/*"
for name do
    javac -encoding UTF-8 -cp "$out:$cp" -d "$out" "test/$name.java"
    java -cp "$out:$cp" "me.champdev.weblock.$name"
done
