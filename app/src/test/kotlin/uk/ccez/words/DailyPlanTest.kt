package uk.ccez.words

import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class DailyPlanTest {
    private val day = startOfDay(1_800_000_000_000)
    private val now = day + 3_600_000
    private val fresh = (1..32).map { Card("$it", "fr", "word$it", "meaning") }
    private val starts = (1L..20L).map { day + it }.toSet()

    @Test fun dailyAllowanceIsSharedAndOptional() {
        for (back in listOf(false, true)) {
            assertEquals(20, fresh.dailyPlan(back, now).cards.size)
            assertEquals(DailyPlan(emptyList(), 5), fresh.dailyPlan(back, now, starts))
            assertEquals(5, fresh.dailyPlan(back, now, starts, 25).cards.size)
            assertEquals(10, fresh.dailyPlan(back, now, starts, 30).cards.size)
            assertEquals(20, fresh.dailyPlan(back, now + 86_400_000, starts).cards.size)
        }
        assertEquals(32, fresh.eligible(Mode.ALL, now).size)
        assertEquals(2, fresh.take(2).dailyPlan(false, now, starts).extra)
    }

    @Test fun spreadNewCardsAcrossUnlimitedReviewsEvenAfterResuming() {
        val reviews = (1..9).map { Card("r$it", "fr", "r$it", "hint", forward = Schedule(day + it)) }
        val all = fresh.take(2) + reviews.reversed()
        val queue = all.dailyPlan(false, now).cards
        assertEquals(listOf(3, 7), queue.indices.filter { queue[it].forward.isNew })
        val after = all.map { if (it == reviews.first()) it.copy(forward = Schedule(now + 1, at = now)) else it }
        assertEquals(queue.drop(1), after.dailyPlan(false, now).cards)
        assertEquals(reviews, all.dailyPlan(false, now, starts).cards)
    }

    @Test fun siblingsWaitUntilTomorrowButLearningStepsStillReturn() {
        val a = Card("a", "fr", "déposer", "drop off", forward = Schedule(day))
        val b = Card("b", "fr", "DÉPOSER", "file", forward = Schedule(day + 1))
        val c = Card("c", "fr", "deposer", "other")
        assertEquals(listOf(a, c), listOf(b, a, c).dailyPlan(false, now).cards)
        val again = b.copy(reverse = Schedule(now, at = now - 100))
        val deck = listOf(a, again)
        assertEquals(listOf(again), deck.dailyPlan(false, now).cards)
        assertEquals(listOf(again), deck.dailyPlan(true, now, starts).cards)
        assertEquals(listOf(a), deck.dailyPlan(false, now + 86_400_000).cards)
    }

    @Test fun dayBoundaryUsesLocalMidnight() {
        val zone = ZoneId.of("America/Edmonton")
        val day = startOfDay(now, zone)
        assertEquals(day, startOfDay(day, zone))
        assertTrue(startOfDay(day - 1, zone) < day)
        assertEquals(day, nextDay(day - 1, zone))
    }
}
