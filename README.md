# Words for Android

Words is a vocabulary trainer with offline review. Use **Today** for vocabulary review. **Reverse**, **Grammar** and **Library** each have their own tab.

## Start a deck

Install the signed APK from [Releases](https://github.com/chris-straka/ccez-words-android/releases/latest) on Android 9 or later. Pick a language at the top and choose **+** in Library. Enter the meaning in English.

You can save a word more than once. Give each meaning a short sentence so you can remember where it fits. Search matches the word, meaning and examples, even when you leave out an accent.

## Snippets

In **Library → Snippets**, choose **+** to save up to 8,000 characters in one language. You can also share plain text to Words from another Android app. Check the language and save the draft. Saving a passage on its own creates no review cards.

Tap one word or both ends of a phrase to see the meaning. Choose **Add to learning** to save it. For a local snippet, check or enter the English meaning in the prefilled card. With a signed pairing, Words syncs passages and highlights directly with the paired server. Only the selected expression and its sentence are used for card generation. Deleting a passage keeps saved cards.

## Review

Words mixes up to **20 new cards per day** into scheduled reviews. The
allowance is shared across languages, Today and Reverse. Each direction
has its own schedule. Only the first grade in that direction uses a slot.
Learning steps and scheduled reviews have no daily limit. Other meanings
of the same word wait until the next day. **Learn 5 more** adds another
group on this device. You can repeat it. The allowance resets at local
midnight. Linked devices share first grades after sync.

In **Today**, when the two languages differ and a saved sentence contains the word or its inflected form, the sentence is the prompt with the word highlighted. Tap to reveal the English sentence directly below the prompt, followed by any saved picture. **Reverse** starts with the English sentence and reveals the original. Each side highlights the part to translate. You can select words in the original after reveal.

Words matches the saved meaning to the English sentence on your device. If the wording differs or several places match, Today shows the translation with the short meaning underneath. Reverse starts with the short meaning in that case and shows both sentences after reveal. Cards without a usable example use the word and meaning. A linked card with several equivalent labels shows one of them in review, Library and chat: the one its example uses, otherwise the first. Different meanings have their own cards. Editing and search keep the full set.

Tap a word in a revealed example to see its meaning. Tap another word to extend the selection to a phrase. Tap inside the phrase to narrow it again. The full highlighted expression uses the answer on the card. For other selections, Words checks the exact example in its cache, then shows any available answer from your deck or the offline dictionary while it checks the meaning in context. Extending or narrowing a selection starts a separate lookup.

Use the chat bubble beside the meaning to ask about the selection in this sentence. Tap the meaning for **Add to learning**, **Mark known** or **Return to learning**. A linked save sends the selected spelling, its position and the displayed sentence to the Words server. Words determines the entry and meaning even when the offline preview is missing. Editing a translation keeps the tap position. If you change the example, the word must occur exactly once in the new text. A linked save checks any contextual answer you saw against the current reading. If the meaning has changed, check the new answer before saving again. Words queues linked saves while offline. In a standalone deck, enter a missing meaning yourself.

The buttons show when the word will return. A new card starts with two minutes for Again, ten minutes for Good and sixteen days for Easy. Later intervals follow the shared FSRS schedule, including offline. Reverse keeps its own history. A correction replaces the previous grade.

After revealing a card in **Today** or **Reverse**, swipe left for Again, right for Easy, or up or down for Good. The card follows your finger and the pending grade lights up. Lift to grade, or drag back until the highlight clears to cancel. Long answers scroll first. At the edge, start a new swipe in that direction for Good. The buttons also work.

Before revealing the next card, swipe right to revisit the previous answer. Its grade is highlighted. Choose a new grade to replace it or press Back to keep it. This also works on the completion screen. Corrections work offline on downloaded cards.

Open the **Today** menu and choose **Review all** to practice every learning card, including those scheduled for later. Tap the card, then **Next**. This leaves both schedules unchanged. Choose **Due now** to resume grading.

In **Library**, the **Again** filter shows cards whose last daily grade was Again. It disappears when those cards have all been graded Good or Easy or marked known. Reverse grades stay independent.

After reveal or in Library, open **Chat** to ask about that meaning. Chat opens with compact word → meaning pairs. Sound-alikes appear together and false friends get their own bubble. Tap a row to hear it with headphones, add a new word to your deck, or choose **Explain** for an example in chat. Articles stay when they distinguish otherwise identical words. These messages use saved notes, work offline and stay in context for follow-up questions. With the [ccez-keys](https://github.com/chris-straka/ccez-keys-android) keyboard, tap the mic to ask aloud. A version that supports it opens an empty chat already listening. **✓** sends the question. Words never uses the microphone itself. Without chat support, choose **Comparisons** from the card menu when notes are available. A curated offline list takes priority. If linked, the companion can supply additional comparisons for the exact saved meaning and spoken form. Words caches those notes locally.

**Grammar** offers French and German exercises. Quiz choices appear after three seconds or when you press **Show choices**. Each answer includes an explanation of both options and a translated example.

Quiz questions have their own review dates. A miss returns in ten minutes. A correct answer returns in one day, then at increasing intervals. Quiz responses leave vocabulary grades unchanged. Settings controls reading aloud, haptics, animations and grammar round length.

## Word lookups

Open **Settings** from Today. An authorized computer can supply the HTTPS server address during pairing, before you first open Words. Pairing leaves an existing server address alone. A compatible signed companion can also supply the address. Words remembers that address even if you remove the companion. You can also enter your own HTTPS server address and choose **Save server**. A manual address takes priority. Turn off **AI on word taps** to use only cached meanings, your deck and dictionaries for previews.

Words downloads just the active language’s dictionary when available. It checks the size and SHA-256 digest before installation. In Settings, **Update** checks for a new copy. A failed update keeps the installed one. **Remove** stops automatic downloads for that language until you choose **Download** or **Import**.

For offline use without a server, choose your language and use **Import** to pick its compressed dictionary from a trusted source. Choose a Words-format gzipped TSV (for example `fr.tsv.gz`) or CC-CEDICT (`cedict.txt.gz`) for Chinese. Imported files have no server checksum. A dictionary may give a more general meaning than the one in the sentence. The meaning menu identifies its source.

## Card options

**Read aloud with headphones** is on by default. Today and Review all read the original sentence or word when a card appears. Reverse waits for you to reveal the answer. Words skips automatic speech while music is playing and stops reading if music resumes. Skipped cards stay silent. Turn this off in Settings to keep playback manual.

Open **⋮** on a review card for **Pronounce** to hear the word again. Reverse offers it after you reveal the answer. Library and Grammar keep their speaker buttons.

Speech uses an installed offline voice. Words checks the active audio output without reading device names or requesting Nearby devices access. It accepts wired headphones, USB audio adapters, Bluetooth LE headsets and classic Bluetooth media audio. A USB or classic Bluetooth speaker on one of these routes can also play speech. The phone speaker stays silent. Playback stops if the output changes. Connected earbuds can play even when out of your ears.

Open **⋮** on a review card or in Library. **Edit translation** edits the answer in place. **Mark known** takes the card out of both review queues. Find it again in Library and select **Return to learning** to restore it.

Use **Split into cards** for distinct meanings. The first keeps the original example and both review schedules. Add a meaning and its own example for each new card. Only saving creates the additional cards.

With a compatible companion, **Suggest meanings** can draft extra English meanings for a linked card. **Make a picture** is available for a linked learning meaning without an illustration. All its examples share the saved picture, even after a cache clear. Each new meaning gets its own example. These services may use paid AI credits. Standalone local cards can be edited, marked known and split manually.

## Privacy and storage

With **AI on word taps** enabled and a Words server configured, selecting a word or phrase may use paid AI credits. Words sends the language, selected text, its UTF-16 position, the example and any available English translation to the server for a contextual preview. Snippets send only the selected sentence. The client stores a bounded cache of successful readings keyed by a hash of the exact input. A preview leaves vocabulary and review dates unchanged. Asking a question about a selection also shares the available translation, meaning, question and up to four prior exchanges for that selection. Saving a linked selection sends the selected word, its position, the example and any English translation to the configured Words service for AI interpretation. These actions can use paid credits.

Words requires no account. It uses the network for contextual previews, dictionary downloads and shared deck sync. Trusted signed readers can request offline lookups, explicitly request contextual previews, or prepare a language’s dictionary. Trusted signed readers can open installed dictionaries read-only. The lookup interface offers no access to cards or schedules. Local cards and review dates live on the device. Uninstalling clears them. Words uses the Android speech engine when reading aloud. The app requests a voice that works offline.

If an explicit lookup fails temporarily, a compatible authorized key manager can ask the cloud model directly. It sends the same short context and keeps the API key to itself. Words signs the validated reply with a device key. It stores up to 128 pending receipts, encrypted and excluded from backups, for up to 30 days. Reopening the app or reconnecting retries delivery to the same server. A paired server can reuse that reply without making another paid request. A changed reading requires another tap to save. A local model or dictionary can also offer a provisional meaning. Neither can supply a verified reading.

Words downloads the shared deck directly from the configured server. The first successful sync stores a separate offline copy for that address. Each meaning has its own forward and reverse schedule. Grades, corrections, edits and selected words are saved on the phone before upload. Pending changes stay with their original server across restarts and have no time limit. A changed meaning or an outdated grade requires a new decision. New split cards appear after the server assigns their IDs.

An optional signed companion can supply the server address, extra context, legacy cards and picture tools. Until the first complete download, existing linked cards remain accessible through the companion. Earlier unsent changes remain in the app that recorded them and sync from there. Once connected, shared cards can be reviewed without the companion. A signed pairing also lets Words sync manually created cards, comparisons, snippets and the daily allowance directly with the paired server. Entering a different lookup address never transfers your local deck or pending changes there.

Requesting suggestions or a picture can send the linked word, meaning, language and example to the companion’s configured services. When you press Send or Explain, word chat shares the word, saved meaning, language, example, comparisons, question and up to four prior exchanges with the companion’s AI service. Opening the conversation makes no AI request. Optional quiz chat sends the exercise, your selection, your question and up to four prior exchanges to the companion’s configured AI service when you press Send. The conversation stays with the current question. The local deck and built-in quizzes work offline without a companion.

## Build

Use JDK 21, the Android SDK with Android 37.1 and the supplied Gradle wrapper. The Words scheduler also needs Rust, cargo-ndk, the Android NDK and the Rust Android targets for arm64, armv7, x86 and x86_64. The scheduler in this repository is also used by the service and companion. The native module packs and reads the offline dictionaries. Network previews use the shared Kotlin Words client. See the [Android offline adapter](offline/README.md) for the optional companion library. No server address, API key or dictionary download is required at build time.

    ./gradlew assembleDebug testDebugUnitTest

A debug build can use a companion signed with the same debug certificate. Release builds use an external signing key, which is excluded from this repository.

## Fresh examples

A paired server can prepare a fresh example for a linked meaning before review. Today and Reverse use the same pair of sentences, including for pronunciation and chat. Library keeps the saved example.

Preparation can send the word, its meaning, recent sentences and one grammar topic or another learning word to the paired server’s AI service. It can use paid AI credits. Local cards work independently.
