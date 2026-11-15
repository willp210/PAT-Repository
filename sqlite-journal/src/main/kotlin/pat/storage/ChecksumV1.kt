package pat.storage

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.time.Instant
import java.util.UUID

data class JournalIdentity(val journalId: String, val mode: ClockMode, val createdAt: Instant, val creatorBuild: String)

/** Exact reviewed v1 framing. Digests are raw 32-byte values, never hex text. */
internal object ChecksumV1 {
    private fun utf8(value: String): ByteArray {
        val buffer = Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(value))
        return ByteArray(buffer.remaining()).also { buffer.get(it) }
    }
    private fun DataOutputStream.lp(bytes: ByteArray) { writeLong(bytes.size.toLong()); write(bytes) }
    private fun DataOutputStream.text(value: String) = lp(utf8(value))
    private fun digest(write: DataOutputStream.() -> Unit): ByteArray {
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { it.write() }
        return MessageDigest.getInstance("SHA-256").digest(buffer.toByteArray())
    }
    fun identity(value: JournalIdentity): ByteArray {
        require(UUID.fromString(value.journalId).toString() == value.journalId) { "Canonical journal UUID required" }
        require(value.creatorBuild.isNotBlank())
        return digest {
            text("PAT/JOURNAL-IDENTITY/v1"); text(value.journalId); text(value.mode.name); text("FICTIONAL_ONLY")
            writeLong(value.createdAt.epochSecond); writeInt(value.createdAt.nano); text(value.creatorBuild)
        }
    }
    fun genesis(identity: ByteArray): ByteArray {
        require(identity.size == 32)
        return digest { text("PAT/BATCH-GENESIS/v1"); write(identity) }
    }
    fun batch(identity: ByteArray, number: Long, firstSequence: Long, eventCount: Long,
              format: Int, previous: ByteArray, payload: ByteArray): ByteArray {
        require(identity.size == 32 && previous.size == 32)
        require(number > 0 && firstSequence > 0 && eventCount > 0 && format > 0)
        return digest {
            text("PAT/BATCH-CHECKSUM/v1"); write(identity)
            writeLong(number); writeLong(firstSequence); writeLong(eventCount); writeInt(format)
            write(previous); lp(payload)
        }
    }
}
