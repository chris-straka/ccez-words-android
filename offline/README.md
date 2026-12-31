# Android offline hints

`uk.ccez.words.client.OfflineWords` asks the installed Words app for a cached
meaning or a local dictionary gloss. Use it on a deliberate tap outside
private fields. Never call it on a password, a field that disallows learning,
or as the user types.

Use the same `Selection` as the online Words preview. Its start is the
zero-based UTF-16 index of the selected spelling in the displayed sentence.

```kotlin
val line = "Il livre le livre."
val tap = Selection("fr", "livre", line, line.lastIndexOf("livre"))
val gloss = OfflineWords.hint(context, tap)
```

A second overload accepts `context, lang, term, sentence, start, translation`
with an optional English translation. Cancel the request when the tap changes.
Prefer the server's answer when it arrives. Only a server-confirmed reading
can supply a headword, a status, or the expected reading for a save. A hint
is for display only.

Words checks the caller's signing certificate. The adapter checks the Words
package and signer before sending text. For local testing, use debug builds
signed with the same debug key. The provider receives the sentence, selection
offsets and optional translation on the device with AI disabled. A separate
language-only preparation request lets Words download a missing pack according
to its settings. A missing pack, untrusted or absent provider, timeout, or
Android version below API 28 returns `null`. Caller cancellation propagates.

## Integration

Add the provider to the app manifest's `queries` element.

```xml
<queries>
    <provider android:authorities="uk.ccez.words.lookup" />
</queries>
```

Use `words-offline-0.3.25.jar` from the Words Android release alongside
`words-client-0.3.0.jar` from the [shared client release](https://github.com/chris-straka/ccez-lang-core/releases/tag/v0.3.0)
and Kotlin coroutines. The adapter jar contains neither dependency. For local
jar files in the consuming module's `libs` directory, use

```kotlin
dependencies {
    implementation(files("libs/words-client-0.3.0.jar", "libs/words-offline-0.3.25.jar"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
```

## Build and test

Use the Android 36 SDK, a Kotlin compiler supporting language version 2.2
and JVM target 11, and `shasum`. The script checks the shared client's
SHA-256, builds the jar, runs JVM checks for result handling, UTF-16
positions, timeouts and cancellation, and prints the output checksum.
It uses the Gradle cache by default. Set `COROUTINES_JAR` to override
the path to `kotlinx-coroutines-core-jvm-1.10.2.jar`.

```sh
WORDS_CLIENT_JAR=/path/to/words-client-0.3.0.jar ./offline/build.sh
```

The default output directory is `offline/build`. Pass another directory as
the first argument. Publish only `words-offline-0.3.25.jar`.
