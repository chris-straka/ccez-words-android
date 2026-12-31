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
Prefer the server's answer when it arrives.

If that preview fails temporarily, call `OfflineWords.resolve(context, tap)`
once for the same tap. It returns an `OfflineAnswer?` with `meaning`, optional
`word`, and `source` (`cache`, `direct`, `local`, or `dictionary`).
`OfflineWords.fallback(context, tap)` returns just the meaning. Both can use a
network model if permitted by Words. Do not run them in parallel with a
working preview, on a rejected selection, during sync, or on a timer.

Use `OfflineWords.observe(context) { ... }` while the card is open. Close
the returned handle on dismissal. The callback runs on the main thread
without any text or identity. Reread `OfflineWords.local(context, tap)` or
`OfflineWords.hint(context, tap, prepare = false)` in a coroutine for the
current selection. These calls never prepare a pack or request a model.

Only a server preview supplies status. When the user chooses Learning or
Known offline, keep the exact selection, original server, requested status,
and action timestamp. Save a displayed server or cache pair as the expected
word and meaning. Local or dictionary results are hints only. Omit both
expected fields when the user has seen only a hint or no reading.

For a `direct` answer retain its original pair and mark the edit for
reconciliation. Call `OfflineWords.sync(context, tap)` before replay. This
can upload an existing receipt and check the cache without starting new
inference. If the confirmed pair changed, stop the edit and show the
correction. Otherwise send the original pair as the guard, including when
the device reports `direct` or has no receipt. Keep the edit queued if the
guarded save fails temporarily. For a 409,
discard the edit, call `OfflineWords.invalidate(context, tap, expected)` to
remove the rejected pair if still cached, and refresh the preview. A changed
reading requires a new explicit action.

`OfflineWords.available(context)` checks for the trusted provider.
`OfflineWords.pack(context, lang)` opens an installed dictionary read-only
for a trusted signed reader. Close the returned `ParcelFileDescriptor` after
use. Opening a pack never downloads it. To prepare a language on demand,
check `available` first and call `v1.prepare` on the provider with the
language as the argument and an empty bundle. Preparation is asynchronous.
If the file is still absent, try again on the next use of that language.

Words checks the caller's signing certificate. The adapter checks the Words
package and signer before sending text. For local testing, use debug builds
signed with the same debug key. The hint request keeps the selected text
on the device with AI disabled. A separate language-only preparation request
lets Words download a missing pack according to its settings. Unsupported or
untrusted providers, Android below API 28, missing answers and timeouts
return no result. Lookup limits are 3 seconds for a hint or local read and
28 seconds for resolve or sync. Caller cancellation propagates.

## Integration

Add the provider to the app manifest's `queries` element.

```xml
<queries>
    <provider android:authorities="uk.ccez.words.lookup" />
</queries>
```

Use `words-offline-0.3.26.jar` from the Words Android release alongside
`words-client-0.3.0.jar` from the [shared client release](https://github.com/chris-straka/ccez-lang-core/releases/tag/v0.3.0)
and Kotlin coroutines. The adapter jar contains neither dependency. For local
jar files in the consuming module's `libs` directory, use

```kotlin
dependencies {
    implementation(files("libs/words-client-0.3.0.jar", "libs/words-offline-0.3.26.jar"))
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
the first argument. Publish only `words-offline-0.3.26.jar`.
