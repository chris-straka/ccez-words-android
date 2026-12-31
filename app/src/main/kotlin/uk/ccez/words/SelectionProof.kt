package uk.ccez.words

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject
import uk.ccez.words.client.Selection
import uk.ccez.words.client.SelectionPrompt

// Only a successful response from the pinned relay is eligible for signing.
// A reader cannot supply a proposed answer, model or signature.
internal class SelectionProof private constructor(
    val selection: Selection,
    val issued: Long,
    val payload: String,
    val signature: String,
    val answer: Definition,
) {
    fun request() = selection.request().put("direct", JSONObject()
        .put("payload", payload).put("signature", signature))

    companion object {
        fun issue(selection: Selection, content: String, now: Long, sign: (ByteArray) -> ByteArray): SelectionProof {
            val meaning = SelectionPrompt(selection).parse(content)
            val text = selection.request()
                .put("model", SelectionPrompt.MODEL)
                .put("version", SelectionPrompt.VERSION)
                .put("issuedAt", now).put("content", content).toString()
            val bytes = text.toByteArray()
            require(bytes.size <= 24 * 1024)
            return SelectionProof(selection, now, text, sign(bytes).hex(),
                Definition(meaning.word, meaning.meaning, "direct"))
        }

        fun restore(bytes: ByteArray, now: Long): SelectionProof {
            val data = JSONObject(bytes.toString(Charsets.UTF_8)).getJSONObject("direct")
            val text = data.getString("payload")
            val payload = JSONObject(text)
            val selection = Selection.parse(payload)
            val issued = payload.getLong("issuedAt")
            require(issued in (now - 30L * 86_400_000)..(now + 300_000))
            require(payload.getString("model") == SelectionPrompt.MODEL &&
                payload.getString("version") == SelectionPrompt.VERSION)
            val meaning = SelectionPrompt(selection).parse(payload.getString("content"))
            return SelectionProof(selection, issued, text, data.getString("signature"),
                Definition(meaning.word, meaning.meaning, "direct"))
        }
    }
}

internal object SelectionKeys {
    private const val SIGN = "words-selection-v1"
    private const val STORAGE = "words-outbox-v1"
    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    @Synchronized private fun signer(): KeyStore.PrivateKeyEntry {
        val keys = store()
        if (!keys.containsAlias(SIGN)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").run {
                initialize(KeyGenParameterSpec.Builder(SIGN, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256).build())
                generateKeyPair()
            }
        }
        return keys.getEntry(SIGN, null) as KeyStore.PrivateKeyEntry
    }

    fun publicPoint(): String {
        val point = (signer().certificate.publicKey as ECPublicKey).w
        fun coordinate(bytes: ByteArray) = bytes.hex().takeLast(64).padStart(64, '0')
        return "04" + coordinate(point.affineX.toByteArray()) + coordinate(point.affineY.toByteArray())
    }

    fun sign(bytes: ByteArray): ByteArray = Signature.getInstance("SHA256withECDSA").run {
        initSign(signer().privateKey)
        update(bytes)
        sign()
    }

    @Synchronized fun storage(): SecretKey {
        val keys = store()
        if (keys.containsAlias(STORAGE)) return keys.getKey(STORAGE, null) as SecretKey
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(STORAGE, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
            generateKey()
        }
    }
}

// Pending validated direct readings are the only previews that need the original
// selection after process death. Never move a pending request to a different host.
internal class DirectOutbox(app: Context, origin: String) {
    private val root = File(app.noBackupFilesDir, "direct-readings/" +
        java.security.MessageDigest.getInstance("SHA-256").digest(origin.toByteArray()).hex())

    private fun entry(name: String) = AtomicFile(File(root, name))
    private fun cipher() = Cipher.getInstance("AES/GCM/NoPadding")

    fun pending() = root.listFiles().orEmpty().filter { it.name.length == 64 && it.isFile }
        .sortedByDescending { it.lastModified() }

    fun write(proof: SelectionProof) {
        val name = proof.selection.cacheKey
        val encrypt = cipher().apply {
            init(Cipher.ENCRYPT_MODE, SelectionKeys.storage())
            updateAAD((root.name + name).toByteArray())
        }
        val bytes = encrypt.iv + encrypt.doFinal(proof.request().toString().toByteArray())
        check(encrypt.iv.size == 12 && (root.isDirectory || root.mkdirs()))
        val file = entry(name)
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
        pending().drop(128).forEach { entry(it.name).delete() }
    }

    fun read(name: String): SelectionProof? {
        val file = entry(name)
        if (!file.baseFile.isFile) return null
        return try {
            val bytes = file.readFully()
            val decrypt = cipher().apply {
                init(Cipher.DECRYPT_MODE, SelectionKeys.storage(), GCMParameterSpec(128, bytes, 0, 12))
                updateAAD((root.name + name).toByteArray())
            }
            SelectionProof.restore(decrypt.doFinal(bytes, 12, bytes.size - 12), System.currentTimeMillis())
                .also { require(it.selection.cacheKey == name) }
        } catch (_: java.security.GeneralSecurityException) {
            // The device may still be locked. Keep the encrypted reply for later.
            null
        } catch (_: Exception) {
            file.delete()
            null
        }
    }

    fun remove(proof: SelectionProof) = entry(proof.selection.cacheKey).delete()
}
