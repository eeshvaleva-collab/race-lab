package lab.proof

import lab.fixed.Indexer as FixedIndexer
import lab.given.Indexer as GivenIndexer
import org.jetbrains.lincheck.Lincheck
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import kotlin.concurrent.thread

@Tag("race-proof")
class RaceProofTest {
    private sealed interface Target {
        data object Given : Target
        data object Fixed : Target
    }

    private fun normalizeTarget(raw: String): Target = when (raw) {
        "given" -> Target.Given
        "fixed" -> Target.Fixed
        else -> error("Unknown mode: $raw")
    }

    @Test
    fun checkTarget() {
        val target = requireNotNull(System.getProperty("kfd.target"))
        require(target in setOf("given", "fixed")) { "Unknown target: $target" }
        val failures = (1..100).count { defectReproduced(target) }
        println("RACE-PROOF: $failures/100 runs failed on $target/")
        assertEquals(0, failures, "Counterexample found")
    }

    private fun defectReproduced(target: String): Boolean {
        val records = listOf("docs/report.pdf" to 1024, "images/photo.jpg" to 2048)

        return when (normalizeTarget(target)) {
            Target.Given -> runScenario(records, ::GivenIndexer, GivenIndexer::record) {
                snapshot().let { it.totalLines to it.filesByExtension }
            }

            Target.Fixed -> runScenario(records, ::FixedIndexer, FixedIndexer::record) {
                snapshot().let { it.totalLines to it.filesByExtension }
            }
        }
    }

    private fun <T> runScenario(
        records: List<Pair<String, Int>>,
        create: () -> T,
        record: T.(String, Int) -> Unit,
        snapshot: T.() -> Pair<Long, Map<String, Int>>
    ): Boolean {
        val expected =
            records.sumOf { it.second.toLong() } to records.groupingBy { it.first.substringAfterLast('.') }.eachCount()

        return failsAssertion {
            Lincheck.runConcurrentTest(10) {
                val indexer = create()
                records.map { (path, lines) -> thread { indexer.record(path, lines) } }.forEach { it.join() }
                check(indexer.snapshot() == expected)
            }
        }
    }

}


private inline fun failsAssertion(block: () -> Unit): Boolean = try {
    block()
    false
} catch (_: AssertionError) {
    true
}