#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
out=${1:-"$here/build"}
sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-"$HOME/Library/Android/sdk"}}
cache=${GRADLE_USER_HOME:-"$HOME/.gradle"}/caches/modules-2/files-2.1
client=${WORDS_CLIENT_JAR:-}
coroutines=${COROUTINES_JAR:-}
if [[ -z $client ]]; then
    for f in "$cache"/uk.ccez/words-client/0.3.0/*/words-client-0.3.0.jar; do client=$f; done
fi
if [[ -z $coroutines ]]; then
    for f in "$cache"/org.jetbrains.kotlinx/kotlinx-coroutines-core-jvm/1.10.2/*/*.jar; do coroutines=$f; done
fi
[[ -f $client ]] || { echo "Set WORDS_CLIENT_JAR to words-client-0.3.0.jar" >&2; exit 1; }
[[ -f $coroutines ]] || { echo "Set COROUTINES_JAR to kotlinx-coroutines-core-jvm" >&2; exit 1; }
android="$sdk/platforms/android-36/android.jar"
[[ -f $android ]] || { echo "Set ANDROID_HOME to an SDK with Android 36" >&2; exit 1; }
expected=7c2d07869e5c82727956c23382729cd36ee2bb7d5a756400f7380470b9049163
[[ $(shasum -a 256 "$client" | cut -d' ' -f1) == "$expected" ]] || { echo "Unexpected Words client digest" >&2; exit 1; }
mkdir -p "$out"
jar="$out/words-offline-0.3.26.jar"
cp="$client:$android:$coroutines"
flags=(-language-version 2.2 -jvm-target 11)
kotlinc "${flags[@]}" -module-name words_offline -cp "$cp" "$here/OfflineWords.kt" -d "$jar"
kotlinc "${flags[@]}" "-Xfriend-paths=$jar" -cp "$cp:$jar" "$here/OfflineWordsTest.kt" -d "$out/tests.jar"
kotlin -cp "$cp:$jar:$out/tests.jar" uk.ccez.words.client.OfflineWordsTestKt
shasum -a 256 "$jar"
