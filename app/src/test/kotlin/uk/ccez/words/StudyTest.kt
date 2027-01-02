package uk.ccez.words

import org.junit.Assert.*
import org.junit.Test

class StudyTest {
    @Test fun bothSharedPictureTypesSurviveOfflineAndPracticeChanges() {
        val card = Card("a", "fr", "voler", "to fly")
        assertTrue(card.needsPicture)
        for (id in listOf(17L, -17L)) {
            val linked = card.copy(image = id, artState = "Offline")
            assertFalse(linked.copy(line = "Un oiseau vole.").needsPicture)
        }
        assertFalse(card.copy(known = true).needsPicture)
        assertFalse(card.copy(local = true).needsPicture)
        assertFalse(card.copy(target = "fr").needsPicture)
    }

    @Test fun comparisonsUseTheSourceLanguageForActions() {
        val card = Card("a", "fr", "chair", "flesh")
        val (source, sound, trap) = card.comparisonRows().flatten()
        assertTrue(source.original)
        assertEquals(ComparisonRow("cher", "Cher", "expensive"), sound)
        assertEquals(ComparisonRow("chaise", "Chaise", "chair"), trap)
        assertTrue(trap.question(card).contains("“chaise” (chair)"))
        assertFalse(trap.inDeck(listOf(card, card.copy(word = "chaise", lang = "de")), "fr"))
        assertTrue(trap.inDeck(listOf(card.copy(word = "la chaise")), "fr"))
    }

    @Test fun oldReverseRowsRetainTheirReviewTime() {
        val now = 1_800_000_000_000L
        assertEquals(0L, Schedule().answeredAt())
        var schedule = Schedule()
        repeat(8) {
            for (grade in Grade.entries) assertEquals(now, schedule.next(grade, now).answeredAt())
            schedule = schedule.next(Grade.GOOD, now)
        }
    }

    @Test fun wordsClockPreviewsMatchTheSavedGrade() {
        val now = 1_800_000_000_001L
        val first = Schedule()
        assertEquals(listOf("2 min", "10 min", "16 days"), first.intervals(now).map(::intervalLabel))
        for (s in listOf(first, first.next(Grade.GOOD, now), first.next(Grade.EASY, now))) {
            val at = maxOf(now, s.due)
            for (grade in Grade.entries) {
                val next = s.next(grade, at)
                assertEquals(s.intervals(at)[grade.ordinal], next.due - at)
                assertTrue(next.fsrs.isNotEmpty())
                assertEquals(at, next.answeredAt())
            }
        }
        assertEquals(1000L, Schedule(86_401_000, 3, 4).answeredAt())
        assertEquals("1 day", intervalLabel(86400000))
    }

    val card = Card("a", "fr", "épave", "wreck", "L’épave est rouillée.")
    @Test fun cardDragFollowsTheFingerWithinTheMargins() {
        for (limit in listOf(10f, 18f)) {
            assertEquals(0f, dragDistance(0f, limit), 0f)
            val short = dragDistance(24f, limit)
            val long = dragDistance(640f, limit)
            assertTrue(short > 0 && short < long && long < limit)
            assertEquals(-long, dragDistance(-640f, limit), 0f)
        }
    }

    @Test fun swipesDependOnFaceAndMode() {
        val first = listOf(card).reviewSession(Mode.DAILY, 0)!!
        for (mode in listOf(Mode.DAILY, Mode.REVERSE)) {
            val front = first.copy(mode = mode)
            assertNull(front.swipe(80f, 0f, 64f))
            val answer = front.copy(revealed = true)
            assertEquals(Swipe.LEFT, answer.swipe(-80f, 3f, 64f))
            assertEquals(Swipe.RIGHT, answer.swipe(80f, -3f, 64f))
            assertEquals(Swipe.VERTICAL, answer.swipe(1f, -90f, 64f))
            assertEquals(Swipe.VERTICAL, answer.swipe(20f, 90f, 64f))
            assertNull(answer.swipe(36f, 33f, 64f))
        }
        for (mode in listOf(Mode.ALL, Mode.GRAMMAR))
            assertNull(first.copy(mode = mode, revealed = true).swipe(80f, 0f, 64f))
    }

    @Test fun correctionReusesTheOriginalIntervalsAndReturnsToTheSameNextCard() {
        val before = card.copy(local = true, forward = Schedule(1, 8, 10))
        val second = card.copy(id = "b", word = "autre")
        val start = listOf(before, second).reviewSession(Mode.DAILY, 2)!!.copy(revealed = true)
        val easy = LastGrade(Grade.EASY, before.updated(false, before.forward.next(Grade.EASY, 2), 2, Grade.EASY))
        val next = start.graded(easy)
        assertEquals(Swipe.BACK, next.swipe(80f, 2f, 64f))
        assertNull(next.swipe(-80f, 2f, 64f))
        assertFalse(next.copy(revealed = true).canGoBack)
        val correction = next.previous()
        assertEquals(before, correction.current?.card)
        assertEquals(next, correction.resume())
        assertTrue(correction.revealed)
        assertFalse(correction.canGoBack)
        val again = LastGrade(Grade.AGAIN, before.updated(false, Schedule(600_004), 4, Grade.AGAIN))
        val fixed = correction.graded(again)
        assertEquals(0, fixed.correct)
        assertEquals(1, fixed.index)
        assertFalse(fixed.revealed)
        assertEquals(second, fixed.current?.card)
        assertEquals(before, fixed.previous().current?.card)
        assertFalse(again.matches(easy.after, false))
        assertFalse(again.matches(again.after.copy(known = true), false))
        assertTrue(again.matches(again.after.copy(reverse = Schedule(999)), false))
    }

    @Test fun onlyRegradeLinkedCardsWhenSupportedIncludingAfterTheLastCard() {
        val start = listOf(card).reviewSession(Mode.REVERSE, 1)!!.copy(revealed = true)
        val result = LastGrade(Grade.GOOD, card.copy(reverse = Schedule(10)))
        assertFalse(start.graded(result).canGoBack)
        val end = start.graded(result.copy(priorDays = 0))
        assertTrue(end.done)
        assertEquals(card, end.previous().current?.card)
        assertTrue(end.previous().resume().done)
    }

    @Test fun queueRespectsTimeAndDirection() {
        val past = card.copy(id = "b", word = "avant", forward = Schedule(5))
        val future = card.copy(id = "c", word = "après", forward = Schedule(11))
        val deck = listOf(card, past, future)
        assertEquals(listOf(past, card), deck.eligible(Mode.DAILY, 10))
        assertEquals(deck, deck.eligible(Mode.REVERSE, 10))
        assertEquals(3, deck.eligible(Mode.DAILY, 11).size)
    }

    @Test fun allDueCardsFlowWithoutTenCardRounds() {
        val cards = (1..430).map { card.copy(id = it.toString(), word = "word$it", forward = Schedule(1), reverse = Schedule(1)) }
        for (mode in listOf(Mode.DAILY, Mode.REVERSE)) {
            var session = cards.reviewSession(mode, 10)!!
            assertEquals(430, session.rounds.size)
            repeat(10) { session = session.copy(revealed = true).step(true) }
            assertEquals("11", session.current!!.card.id)
            assertFalse(session.revealed)
        }
    }

    @Test fun extraPracticeIncludesFutureCardsWithoutSchedulingThem() {
        val later = card.copy(forward = Schedule(100), reverse = Schedule(200))
        val deck = listOf(later, card.copy(id = "k", known = true))
        assertNull(deck.reviewSession(Mode.DAILY, 10))
        val all = deck.reviewSession(Mode.ALL, 10)!!
        assertFalse(all.mode.scheduled)
        assertEquals(later, all.current!!.card)
        assertTrue(all.step(false).done)
        assertEquals(100, later.forward.due)
        assertEquals(200, later.reverse.due)
    }

    @Test fun gradingOneMeaningOrDirectionLeavesTheOthersAlone() {
        val second = card.copy(id = "b", meaning = "wrecked ship")
        val reviewed = card.updated(false, card.forward.next(Grade.AGAIN, 10), 10, Grade.AGAIN)
        assertEquals(120_010, reviewed.forward.due)
        assertEquals(Schedule(), reviewed.reverse)
        val back = reviewed.updated(true, reviewed.reverse.next(Grade.EASY, 10), 20, Grade.EASY)
        assertEquals(reviewed.forward, back.forward)
        assertEquals(1_382_400_010, back.reverse.due)
        assertEquals(22, back.reverse.good)
        assertEquals(37, back.reverse.easy)
        assertEquals(listOf(back), listOf(back, second).libraryCards("", true))
        for (grade in listOf(Grade.GOOD, Grade.EASY)) {
            val done = back.updated(false, back.forward.next(grade, 600_010), 600_010, grade)
            assertTrue(listOf(done).libraryCards("", true).isEmpty())
        }
        assertEquals(Schedule(), second.forward)
    }

    @Test fun selectAWordOrExtendItInEitherDirection() {
        val text = "L’enfant traverse la rue."
        val words = wordTokens.findAll(text).map { it.range }.toList()
        assertEquals("L’enfant", text.substring(words.first()))
        assertEquals("rue", text.substring(selectRange(null, words.last())!!))
        assertEquals("la rue", text.substring(selectRange(words[2], words[3])!!))
        assertEquals("la rue", text.substring(selectRange(words[3], words[2])!!))
        assertNull(selectRange(words[1], words[1]))
    }

    @Test fun quizSchedulesAreIndependentAndRespectTheFullRound() {
        val all = questions.due("fr", emptyMap(), 100)
        val times = all.associate { it.id to Schedule().nextQuiz(if (it == all.first()) Grade.AGAIN else Grade.GOOD, 100) }
        assertTrue(questions.due("fr", times, 600_099).isEmpty())
        assertEquals(listOf(all.first()), questions.due("fr", times, 600_100))
        assertEquals(10, questions.due("fr", times, 86_400_100).size)
        assertEquals(10, questions.due("de", times, 101).size)
        assertEquals("quiz:fr:GRAMMAR:" + all.first().prompt, all.first().id)
    }

    @Test fun libraryCombinesSearchWithAgainAndOrdersByDue() {
        val later = card.copy(weak = true, forward = Schedule(100))
        val earlier = card.copy(id = "b", weak = true, forward = Schedule(1))
        val deck = listOf(card, later, earlier)
        assertEquals(listOf(earlier, later), deck.libraryCards("epave", true))
        assertEquals(deck, deck.libraryCards("rouillee", false))
        assertEquals(emptyList<Card>(), deck.libraryCards("nuage", true))
    }

    @Test fun contextKeepsTheAnswerOffTheFront() {
        assertEquals(card.line, card.contextLine())
        assertEquals("une épave", card.copy(cue = "une épave").contextLine())
        assertEquals("", card.copy(line = card.meaning).contextLine())
        assertEquals("", card.copy(translation = card.line).contextLine())
        assertEquals("", card.copy(line = card.word).contextLine())
    }

    @Test fun englishPromptsLocateTheMeaningWithoutHighlightingAnObject() {
        fun match(gloss: String, line: String) = EnglishFocus.ranges(gloss, line).map { line.substring(it) }
        assertEquals(listOf("drop off"), match("to drop off", "drop off a passenger"))
        assertEquals(listOf("drop", "off"), match("to drop off", "I’ll drop you off at the station."))
        assertEquals(listOf("puts", "down"), match("to put down", "She puts her bag down on the table."))
        assertEquals(listOf("deposed"), match("to depose, to remove from power", "They deposed the king."))
        assertEquals(listOf("file"), match("to file, to submit", "He wants to file a complaint."))
        assertEquals(listOf("took"), match("to take", "They took a break."))
        assertEquals(listOf("spoke"), match("to speak", "They spoke yesterday."))
        assertTrue(match("to drop off", "Watch it drop. Off we go!").isEmpty())
        assertEquals(listOf("pension contributions"), match("pension contribution", "My pension contributions grew."))
        assertTrue(match("to file", "This profile is mine.").isEmpty())
        assertTrue(match("to drop off", "He dropped a note. She's off work.").isEmpty())
        assertTrue(match("light", "The light is light.").isEmpty())
        assertTrue(match("of which", "The park he lives near.").isEmpty())
    }

    @Test fun translationSurvivesWhenTheGlossCannotBeHighlighted() {
        val verb = Card("v", "fr", "partir", "to leave", "Il faut partir.", "We have to go.")
        fun answer(card: Card) = card.reviewExample()?.reviewTranslation()
        assertEquals(ReviewTranslation("We have to go.", emptyList()), answer(verb))
        assertFalse(answer(verb)!!.canPrompt)
        val aligned = answer(verb.copy(translation = "We have to leave."))!!
        assertTrue(aligned.canPrompt)
        assertEquals("leave", aligned.text.substring(aligned.focus.single()))
        assertNull(answer(verb.copy(cue = "partir tôt")))
        assertNull(answer(verb.copy(translation = " ")))
        assertNull(answer(verb.copy(translation = verb.line)))
    }

    @Test fun sentencePromptsRequireDifferentLanguages() {
        val verb = Card("s", "fr", "sortir", "to leave", "Il faut sortir.", "We have to leave.")
        assertEquals(verb, verb.reviewExample())
        assertTrue(verb.reviewExample()!!.reviewTranslation()!!.canPrompt)
        assertNull(verb.copy(lang = "en").reviewExample())
        assertNull(verb.copy(target = "fr").reviewExample())
    }

    @Test fun shortAnswersLeaveTheSavedMeaningAvailableForMatchingAndEditing() {
        val card = Card("r", "fr", "remettre", "to hand in, to submit", "Je dois remettre le dossier.", "I must submit the file.")
        assertEquals("to hand in", card.shortAnswer())
        assertTrue(card.reviewTranslation()!!.canPrompt)
        assertEquals("to hand in, to submit", card.meaning)
        val local = card.copy(local = true, meaning = "Hello, how are you?")
        assertEquals(local.meaning, local.shortAnswer())
    }

    @Test fun aWordShowsOneMeaningEverywhere() {
        val card = Card("e", "fr", "écœurer", "to disgust, to sicken, to turn someone's stomach",
            "Cette odeur m'écœure.", "That smell sickens me.")
        assertEquals("to disgust", card.shortAnswer())
        assertEquals("to sicken", card.copy(label = "to sicken").shortAnswer())
        assertEquals("to disgust", card.copy(label = "to annoy").shortAnswer())
        assertFalse("to turn" in card.chatLesson())
        assertEquals("to be (permanently, by nature)", "to be (permanently, by nature); to exist".firstMeaning())
        assertEquals("however", Definition("doch", "however, though; yet", "dictionary").shown)
        assertEquals("yes, please", Definition("bitte", "yes, please", "ai").shown)
    }

    @Test fun promptsKeepTheirOwnPhraseAndHighlightOnlyTheTarget() {
        val drop = Card("drop", "fr", "déposer", "to drop off", "déposer un passager", "drop off a passenger")
        val file = drop.copy(id = "file", meaning = "to file", cue = "déposer plainte")
        assertEquals(drop, drop.exampleCard())
        assertEquals(0..6, drop.focusRange())
        assertEquals("déposer plainte", file.exampleCard()?.line)
        assertEquals("", file.exampleCard()?.translation)
        assertEquals(2..6, card.focusRange())
        assertNull(card.copy(line = "").exampleCard())
        assertNull(card.copy(line = card.meaning).exampleCard())
        assertNull(card.copy(line = card.word).exampleCard())
    }

    @Test fun examplesUseTheInflectionOrFallBackToTheWholeWord() {
        val verb = Card("v", "fr", "serrer", "tighten", "Serre la vis.", form = "serre")
        assertEquals(0..4, verb.focusRange())
        val line = "Desserrer puis serrer."
        assertEquals(line.lastIndexOf("serrer") until line.lastIndex, verb.copy(line = line).focusRange())
        assertNull(verb.copy(line = "Desserrer la vis.").focusRange())
        assertEquals(5..5, Card("b", "zh", "书", "book", "她买了一本书。").focusRange())
        assertEquals(0..1, Card("k", "ko", "시간", "time", "시간이 없어요.").focusRange())
    }

    @Test fun comparisonsRespectSenseArticlesAndActualPronunciation() {
        val warn = Card("w", "fr", "prévenir", "to warn, to alert")
        assertNotNull(warn.usageNote())
        assertNull(warn.copy(meaning = "to prevent, to avert").usageNote())
        val chair = Card("c", "fr", "la chair", "flesh, pulp")
        assertEquals(WordPair("a chair", "une chaise"), chair.usageNote())
        assertEquals(WordPair("cher", "expensive"), chair.soundNote())
        assertEquals(WordPair("chair", "flesh"), chair.copy(word = "cher").soundNote())
        assertEquals(WordPair("guerre", "war"), chair.copy(word = "guère").soundNote())
        assertNull(chair.copy(word = "guere").soundNote())
        assertNull(chair.copy(lang = "de").soundNote())
        assertNull(chair.copy(target = "es").soundNote())
        assertNull(chair.copy(word = "sensé", line = "Elle est sensible.", form = "sensible").soundNote())
        assertNull(chair.copy(word = "transiger").soundNote())
    }

    @Test fun chatIntroductionsAreSeparateAndStayInOrderForFollowUps() {
        val card = Card("a", "fr", "chair", "flesh")
        val first = "Chair → flesh\nCher → expensive"
        val second = "Chaise → chair"
        val mirrored = card.copy(comparisons = ComparisonsForCard(card.comparisonKey(),
            card.usageNote(), WordPair("cher", "expensive or dear")))
        assertEquals(listOf(first, second), mirrored.openers())
        val context = mirrored.chatLesson()
        assertTrue(context.contains(first) && context.indexOf(first) < context.indexOf(second))
        assertEquals(listOf(first, second), card.openers())
        assertEquals(listOf("Chair → pulp\nCher → expensive", second), card.copy(meaning = "pulp").openers())
        assertEquals(listOf("Location → rental\nEndroit → location"),
            Card("c", "fr", "location", "rental").openers())
        assertEquals(listOf("Toit → roof\nToi → you"), Card("d", "fr", "toit", "roof").openers())
        assertTrue(Card("b", "fr", "transiger", "to compromise").openers().isEmpty())
        val noun = Card("n", "de", "die Wahl", "choice", form = "Wahl")
        val paired = noun.copy(comparisons = ComparisonsForCard(noun.comparisonKey(),
            null, WordPair("Wal", "whale")))
        assertEquals(listOf("Wahl → choice\nWal → whale"), paired.openers())
        val verb = Card("v", "fr", "tenir", "to hold", form = "tient")
        val synced = verb.copy(comparisons = ComparisonsForCard(verb.comparisonKey(),
            null, WordPair("teint", "complexion")))
        assertEquals(listOf("Tenir (tient) → to hold\nTeint → complexion"), synced.openers())
        assertTrue(synced.copy(form = "tenu").openers().isEmpty())
    }

    @Test fun articlesOnlyStayWhenTheyDisambiguate() {
        assertEquals(listOf("Chair → flesh\nCher → expensive", "Chaise → chair"),
            Card("c", "fr", "la chair", "flesh").openers())
        assertEquals(listOf("Humeur → mood\nHumour → humor"),
            Card("h", "fr", "l’humeur", "mood").openers())
        assertEquals(listOf("Spur → lane\nSporn → riding spur"),
            Card("s", "de", "die Spur", "a lane").openers())
        assertEquals(listOf("der See → lake\ndie See → sea"),
            Card("l", "de", "der See", "lake").openers())
        val summary = Card("r", "fr", "un résumé", "a summary")
        val notes = ComparisonsForCard(summary.comparisonKey(), WordPair("to resume", "reprendre"), null)
        assertEquals(listOf("Résumé → summary\nReprendre → to resume"),
            summary.copy(comparisons = notes).openers())
    }

    @Test fun wordChatUsesTheSavedSenseAndOnlyItsComparisons() {
        val card = Card("private-id", "fr", "chair", "flesh", line = "La chair de la pêche.",
            translation = "The flesh of the peach.", hook = "private hint")
        val context = card.chatLesson()
        assertTrue(context.contains("chair"))
        assertTrue(context.contains("flesh"))
        assertTrue(context.contains("Chaise → chair"))
        assertTrue(context.contains("Cher"))
        assertTrue(context.contains(card.line))
        assertFalse(context.contains("private"))
        assertFalse(card.copy(meaning = "another").chatLesson().contains("Chaise → chair"))
        assertTrue(card.copy(line = "La chair " + "x".repeat(5000)).chatLesson().length <= 2500)
    }

    @Test fun syncedComparisonsFollowTheMeaningAndSpokenForm() {
        val original = Card("a", "fr", "mer", "sea")
        val pair = WordPair("maire", "mayor")
        val annotated = original.copy(comparisons = ComparisonsForCard(original.comparisonKey(), null, pair))
        assertEquals(pair, annotated.copy(reviewed = 200L).syncedNotes()?.sound)
        assertNull(annotated.copy(meaning = "other").syncedNotes())
        assertNull(annotated.copy(form = "other").syncedNotes())
        assertNull(annotated.copy(target = "de").syncedNotes())
        assertNull(annotated.copy(lang = "es").syncedNotes())
    }

    @Test fun usageNotesOnlyMatchTheRightSenseAndLanguages() {
        val rental = Card("l", "fr", "la location", "rental")
        assertNotNull(rental.usageNote())
        assertNull(rental.copy(meaning = "booking").usageNote())
        assertNull(rental.copy(lang = "de").usageNote())
        assertNull(rental.copy(target = "es").usageNote())
        assertNotNull(Card("b", "de", "bekommen", "receive").usageNote())
    }

    @Test fun knownCardsStaySearchableButLeaveBothQueuesAndAgain() {
        val known = card.copy(known = true, weak = true)
        val deck = listOf(known)
        assertEquals(deck, deck.libraryCards("wreck", false))
        assertTrue(deck.libraryCards("", true).isEmpty())
        for (mode in listOf(Mode.DAILY, Mode.REVERSE)) assertTrue(deck.eligible(mode, Long.MAX_VALUE).isEmpty())
    }

    @Test fun splitOnlyOnExplicitSeparatorsAndRequireDistinctMeanings() {
        assertEquals(listOf(Meaning("to overhaul"), Meaning("to recast")), "to overhaul; to recast".initialMeanings())
        assertTrue("to overhaul; to recast".initialMeanings().validSplit())
        assertFalse("to overhaul, to reform".initialMeanings().validSplit())
        assertFalse("to overhaul; Overhaul".initialMeanings().validSplit())
        assertFalse(listOf(Meaning("overhaul"), Meaning("recast", translation = "no source")).validSplit())
    }

    @Test fun searchIsMorePermissiveThanGrading() {
        assertEquals("epave", "Épave".searchKey())
        assertEquals("l'épave", "  L’ÉPAVE ".normalize())
        assertNotEquals("epave", "Épave".normalize())
    }

    @Test fun questionsHaveTwoDistinctChoicesAndExamples() {
        assertEquals(20, questions.map { it.card.id }.distinct().size)
        for (q in questions) {
            assertNotEquals(q.answer.normalize(), q.distractor.normalize())
            assertTrue(q.reason.isNotBlank() && q.contrast.isNotBlank())
            assertTrue(q.translation.isNotBlank() && q.example.isNotBlank())
            assertNotEquals(q.example, q.translation)
            assertNotEquals(q.reason, q.contrast)
            assertTrue(q.lesson(q.distractor).contains("Learner chose: " + q.distractor))
            assertTrue(q.prompt.contains("____"))
            assertFalse(q.card.line.contains("____"))
            assertTrue(q.card.line.contains(q.answer))
        }
    }
}
