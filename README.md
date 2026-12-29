# Words for Android

Words is an offline vocabulary trainer. Open **Today** to review cards, use **Practice** for focused drills, or find an example in **Library**.

## Start a deck

Install the signed APK from [Releases](https://github.com/chris-straka/ccez-words-android/releases/latest) on Android 9 or later. Pick a language at the top and choose **Add a word**. Enter the meaning in English. Tap a word in an example, then tap another word to extend the selection. Press **+** to keep the selection and sentence on a new card.

You can save a word more than once. Give each meaning a short sentence so you can remember where it fits. Search matches the word, meaning and examples, even when you leave out an accent.

## Review

Tap a card to reveal its answer. Again brings it back in ten minutes. Good starts at one day and Easy at four. Later intervals grow with successful reviews. Reverse recall starts with the translation and keeps its own schedule.

Practice includes reverse recall, weak words and French and German quizzes about grammar and false friends. Quiz choices appear after three seconds or when you press **Show choices**. Each answer includes an explanation of both options and a translated example.

Quiz questions have their own review dates. A miss returns in ten minutes. A correct answer returns in one day, then at increasing intervals. Quiz responses leave vocabulary grades unchanged. Speaker buttons use an installed offline voice. The settings button controls haptics, animations and round length.

## Privacy and storage

Words requires no account or internet permission. Local cards and review dates live on the device. Uninstalling clears them. Speech goes to the Android speech engine when you press play. The app requests a voice that works offline.

An optional signed companion can provide linked cards on the same device. Words verifies its signing certificate before reading the deck or submitting grades. Linked cards and their schedules belong to the companion. With a compatible companion, **Add to learning** saves a selected word and its sentence there. Manually created local cards stay in Words.

Optional quiz chat sends the exercise, your selection, your question and up to four prior exchanges to the companion’s configured AI service when you press Send. The conversation stays with the current question. The local deck and built-in quizzes work offline without a companion.

## Build

Use JDK 21, the Android SDK with Android 37.1 and the supplied Gradle wrapper.

    ./gradlew assembleDebug testDebugUnitTest

A debug build can use a companion signed with the same debug certificate. Release builds use an external signing key, which is excluded from this repository.
