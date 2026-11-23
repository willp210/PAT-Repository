package pat.storage

import android.app.Instrumentation
import android.os.Bundle
import android.os.Build
import java.io.File
import java.util.UUID

/** No UI. Retains unique app-private test databases, corruption cases and transcripts. */
class JournalProofRunner : Instrumentation() {
    private var arguments = Bundle()
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); this.arguments = arguments ?: Bundle(); start() }
    override fun onStart() {
        val supplied = arguments.getString("run")
        require(supplied == null || supplied.matches(Regex("[A-Za-z0-9_-]+")))
        val directory = File(targetContext.filesDir, supplied ?: "journal-${UUID.randomUUID()}")
        val phase = arguments.getString("phase") ?: "suite"
        if (phase != "verify") check(directory.mkdir()) { "Refuse to reuse test directory" }
        else check(directory.isDirectory)
        val report = File(directory, "$phase-report.txt")
        check(report.createNewFile()) { "Refuse to overwrite report" }
        fun emit(line: String) { report.appendText("$line\n"); sendStatus(0, Bundle().apply { putString("stream", "$line\n") }) }
        var success = false
        try {
            emit("API=${Build.VERSION.SDK_INT}; fingerprint=${Build.FINGERPRINT}; arch=${System.getProperty("os.arch")}; pid=${android.os.Process.myPid()}; maxHeap=${Runtime.getRuntime().maxMemory()}")
            emit("Retained evidence: $directory")
            if (phase == "suite") {
                val golden = File(directory, "golden"); check(golden.mkdir())
                val names = targetContext.assets.list("")!!.filter { it.endsWith(".json") }
                check(names.toSet() == setOf("assisted-response-command-v1.json", "hypothesis-review-event-v1.json",
                    "real-registration-batch-v1.json", "registration-command-v1.json", "registration-event-v1.json",
                    "safety-flag-event-v1.json", "simulated-registration-batch-v1.json"))
                names.forEach { name ->
                    targetContext.assets.open(name).use { input -> File(golden, name).outputStream().use { input.copyTo(it) } }
                    val bytes = File(golden, name).readLines(Charsets.UTF_8).single().toByteArray(Charsets.UTF_8)
                    val encoded = when {
                        name.contains("batch") -> WireCodec.encodeBatch(WireCodec.decodeBatch(bytes))
                        name.contains("command") -> WireCodec.encodeCommand(WireCodec.decodeCommand(bytes))
                        else -> WireCodec.encodeEvent(WireCodec.decodeEvent(bytes))
                    }
                    check(bytes.contentEquals(encoded)); emit("PASS protected golden exact bytes $name")
                }
                runJournalTests(directory.toPath(), golden.toPath(), ::emit)
            } else {
                check(phase == "writer" || phase == "verify")
                recoveryProof(directory.toPath(), WritePoint.valueOf(requireNotNull(arguments.getString("point"))), phase == "verify", ::emit)
            }
            success = true
            emit("JOURNAL PROOF PASS: $phase")
        } catch (e: Throwable) { emit("JOURNAL PROOF FAIL: ${e.stackTraceToString()}") }
        finally { finish(if (success) -1 else 0, Bundle().apply { putString("stream", "report=$report; success=$success\n") }) }
    }
}
