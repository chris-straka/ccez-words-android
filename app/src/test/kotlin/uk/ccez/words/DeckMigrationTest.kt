package uk.ccez.words

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
class DeckMigrationTest {
    private val first = "https://one.example.test"
    private val second = "https://two.example.test"
    private val deck = """[{"key":"fr:prêt","lang":"fr","word":"prêt","saved":4,"rev":1,
        "status":"learning","cards":[{"sid":8,"meaning":"ready",
        "examples":[{"line":"Il est prêt.","translation":"He is ready.","form":"prêt","focus":"ready"}],
        "forward":{"due":0,"at":0,"good":1,"easy":16},"reverse":{"due":0,"at":0,"good":1,"easy":16}}]}]"""
    private fun api(post: (String, String) -> String) = DeckTransport(post) { _, _ -> true }
    private val initial = api { path, _ -> check(path == "/deck/study"); deck }
    private val context get() = RuntimeEnvironment.getApplication() as Context

    @Test fun upgradeRetainsOriginalDatabaseAndOfflineQueuesWithoutACompanion() {
        val app = context
        DeckStore(app).use { store ->
            store.save("fr", "mer", "sea", "La mer.", "The sea.", null)
            store.writableDatabase.apply {
                execSQL("DROP TABLE shared")
                execSQL("DROP TABLE outbox")
                version = 4
            }
        }
        DeckStore(app).use { store ->
            store.lookups.configure(first, true)
            assertEquals("mer", store.loadLocal().single().word)
            val linked = SharedDeck(app, store)
            assertTrue(linked.sync(first, initial))
            val shared = store.loadLinked().single()
            assertEquals("words:8", shared.id)
            assertTrue(store.canSelect)
            assertFalse(store.canSync) // No permission to upload private cards or snippets.
            store.toggleKnown(shared)
            store.learn(SentenceSelection(shared, 3..5), preview = Definition("être", "be", "ai"))
            assertThrows(IOException::class.java) {
                linked.sync(first, api { _, _ -> throw IOException("offline") })
            }
        }
        DeckStore(app).use { store ->
            val linked = SharedDeck(app, store)
            val previous = store.loadLinked().single()
            assertTrue(previous.known)
            assertEquals("sea", store.loadLocal().single().meaning)
            store.lookups.configure(second, true)
            assertTrue(store.loadLinked().isEmpty())
            // Identical row IDs from the other address cannot receive the first edits.
            assertTrue(linked.sync(second, initial))
            assertFalse(store.loadLinked().single().known)
            assertThrows(DeckStore.Changed::class.java) { store.toggleKnown(previous) }
            assertThrows(DeckStore.Changed::class.java) { store.learn(SentenceSelection(previous, 3..5)) }
            store.lookups.configure(first, true)
            var status = false
            var saved = false
            linked.sync(first, api { path, body ->
                when (path) {
                    "/words" -> {
                        assertEquals("known", JSONArray(body).getJSONObject(0).getString("status"))
                        status = true
                        ""
                    }
                    "/review/selection" -> {
                        val value = JSONObject(body)
                        assertEquals("être", value.getString("expectedWord"))
                        assertEquals("be", value.getString("expectedMeaning"))
                        assertEquals(3, value.getInt("start"))
                        saved = true
                        """{"word":"être","meaning":"be","status":"learning"}"""
                    }
                    "/deck/study" -> deck.replace("learning", "known")
                    else -> error("Unexpected request")
                }
            })
            assertTrue(saved && status)
            linked.sync(first, api { path, _ -> check(path == "/deck/study"); deck.replace("learning","known") })
            assertTrue(store.loadLinked().single().known)
        }
    }

    @Test fun newSaveDuringSnapshotAndMalformedRepliesDoNotDropTheOutbox() {
        DeckStore(context).use { store ->
            store.lookups.configure(first, true)
            val linked = SharedDeck(context, store)
            assertTrue(linked.sync(first, initial))
            val card = store.loadLinked().single()
            assertFalse(linked.sync(first, api { _, _ ->
                store.toggleKnown(card)
                deck
            }))
            assertTrue(store.loadLinked().single().known)
            assertThrows(IllegalStateException::class.java) {
                linked.sync(first, api { path, _ -> assertEquals("/words", path); "<html>Sign in</html>" })
            }
            assertThrows(JSONException::class.java) {
                linked.sync(first, api { path, _ -> if (path == "/words") "" else "[{}]" })
            }
            assertTrue(store.loadLinked().single().known)
            val calls = mutableListOf<String>()
            linked.sync(first, api { path, _ ->
                calls.add(path)
                if (path == "/words") "" else deck.replace("learning", "known")
            })
            assertEquals(listOf("/words", "/deck/study"), calls)
        }
    }

    @Test fun failedAndStaleGradeReceiptsSurviveProcessRestarts() {
        DeckStore(context).use { store ->
            store.lookups.configure(first, true)
            val linked = SharedDeck(context, store)
            linked.sync(first, initial)
            val before = store.loadLinked().single()
            val result = store.grade(before, false, Grade.GOOD, null)
            assertNotNull(result)
            assertEquals(result!!.after.forward, store.loadLinked().single().forward)
            assertThrows(IllegalStateException::class.java) {
                linked.sync(first, api { path, _ -> check(path == "/deck/replay"); "[]" })
            }
        }
        DeckStore(context).use { store ->
            assertTrue(store.loadLinked().single().forward.at > 0L)
            val linked = SharedDeck(context, store)
            linked.sync(first, api { path, body ->
                if (path == "/deck/replay") {
                    assertEquals("words:8", JSONArray(body).getJSONObject(0).getJSONObject("answer").getString("id"))
                    "[false]"
                } else deck
            })
            assertEquals("Card changed. Review again.", store.takeConflict())
            assertNull(store.takeConflict())
            assertEquals(0L, store.loadLinked().single().forward.at)
        }
    }
}
