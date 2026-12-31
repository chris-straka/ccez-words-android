package uk.ccez.words

import java.security.KeyPairGenerator
import java.security.Signature
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import uk.ccez.words.client.Selection
import uk.ccez.words.client.SelectionPrompt

class SelectionProofTest {
    private val line = "🌱 Je sens le sens"
    private val q = Selection("fr", "sens", line, line.lastIndexOf("sens"), "I feel the meaning")
    private val now = 1_800_000_000_000L
    private val content = """{"term":"sens","word":"sens","meaning":"meaning"}"""

    @Test fun signsTheOriginalExactOccurrenceAndOnlyRestoresCurrentReceipts() {
        val keys = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        var signed: ByteArray? = null
        val proof = SelectionProof.issue(q, content, now) { bytes ->
            signed = Signature.getInstance("SHA256withECDSA").run {
                initSign(keys.private)
                update(bytes)
                sign()
            }
            signed!!
        }
        val json = proof.request()
        assertEquals(q, Selection.parse(json))
        assertFalse(json.has("status"))
        val direct = json.getJSONObject("direct")
        val payload = direct.getString("payload")
        val inner = JSONObject(payload)
        assertEquals(SelectionPrompt.MODEL, inner.getString("model"))
        assertEquals(SelectionPrompt.VERSION, inner.getString("version"))
        assertEquals(q, Selection.parse(inner))
        assertEquals(content, inner.getString("content"))
        assertEquals(signed!!.hex(), direct.getString("signature"))
        assertTrue(Signature.getInstance("SHA256withECDSA").run {
            initVerify(keys.public)
            update(payload.toByteArray())
            verify(signed!!)
        })
        val stored = json.toString().toByteArray()
        val restored = SelectionProof.restore(stored, now + 1000)
        assertEquals(proof.signature, restored.signature)
        assertEquals(q, restored.selection)
        assertEquals("meaning", restored.answer.meaning)
        assertFalse(restored.answer.verified)
        assertTrue(runCatching { SelectionProof.restore(stored, now + 31L * 86_400_000) }.isFailure)
        inner.put("version", "different")
        direct.put("payload", inner.toString())
        assertTrue(runCatching { SelectionProof.restore(json.toString().toByteArray(), now) }.isFailure)
    }

    @Test fun neverSignsUncertainOrDifferentTerms() {
        var signed = false
        for (bad in listOf("{}", """{"uncertain":true}""", content.replace("\"term\":\"sens\"", "\"term\":\"sentir\""))) {
            assertTrue(runCatching { SelectionProof.issue(q, bad, now) {
                signed = true
                ByteArray(72)
            } }.isFailure)
        }
        assertFalse(signed)
    }
}
