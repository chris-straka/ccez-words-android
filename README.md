# Words for Android

Words is an offline vocabulary trainer. Open **Today** to review cards, use **Practice** for focused drills, or find an example in **Library**.

## Start a deck

Install the signed APK from [Releases](https://github.com/chris-straka/ccez-words-android/releases/latest) on Android 9 or later. Pick a language at the top and choose **Add a word**. Enter the meaning in English. An example containing the word unlocks a missing-word question when the answer is unambiguous.

You can save a word more than once. Give each meaning a short sentence so you can remember where it fits. Search matches the word, meaning and examples, even when you leave out an accent.

## Review

Tap a card to reveal its answer. Again brings it back in ten minutes. Good starts at one day and Easy at four. Later intervals grow with successful reviews. Reverse recall starts with the translation and keeps its own schedule.

Practice includes typing the missing word, listening and spelling, revisiting misses, and short French and German quizzes about grammar and false friends. Only daily and reverse reviews change your due dates. Listening needs an offline text-to-speech voice for the language. The settings button controls haptics, animations and round length.

## Privacy and storage

Words requires no account or internet permission. Local cards and review dates live on the device. Uninstalling clears them. Speech goes to the Android speech engine when you press play. The app requests a voice that works offline.

An optional signed companion can provide linked cards on the same device. Words verifies its signing certificate before reading the deck or submitting grades. Linked cards and their schedules belong to the companion. Without it, the local deck and built-in quizzes work independently.

## Build

Use JDK 21, the Android SDK with Android 37.1 and the supplied Gradle wrapper.

    ./gradlew assembleDebug testDebugUnitTest

A debug build can use a companion signed with the same debug certificate. Release builds use an external signing key, which is excluded from this repository.
