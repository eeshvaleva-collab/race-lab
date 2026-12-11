package lab.proof

import lab.fixed.Indexer as FixedIndexer
import lab.given.Indexer as GivenIndexer
import org.jetbrains.lincheck.Lincheck
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import kotlin.concurrent.thread

private const val STATS_MISMATCH_MARKER = "STATS_MISMATCH"
private const val RUNS = 100

@Tag("race-proof")
class RaceProofTest {
    private var firstTrace: String? = null

    private fun failsWithMarker(
        block: () -> Unit
    ): Boolean = try {
        block()
        false
    } catch (e: AssertionError) {
        val trace = e.message ?: ""
        if (trace.contains(STATS_MISMATCH_MARKER)) {
            firstTrace = firstTrace ?: trace
            true
        } else {
            throw e
        }
    }

    @Test
    fun checkTarget() {
        val target = requireNotNull(System.getProperty("kfd.target"))
        require(target in setOf("given", "fixed")) { "Unknown target: $target" }
        val failures = (1..RUNS).count { defectReproduced(target) }
        println("RACE-PROOF: $failures/$RUNS runs failed on $target/")
        firstTrace?.let { println(it) }
        assertEquals(0, failures, "Counterexample found")
    }

    private fun defectReproduced(target: String): Boolean {
        val records = listOf("doc.pdf" to 5, "image.pdf" to 500)
        val expectedLineCount = records.sumOf { it.second.toLong() }
        val expectedExtMap = records.groupingBy { it.first.substringAfterLast('.') }.eachCount()
        val record1 = records[0]
        val record2 = records[1]

        val indexerBuilder: IndexerBuilder = IndexerBuilder.from(target)
        return failsWithMarker {
            Lincheck.runConcurrentTest() {
                val indexer = indexerBuilder.createIndexer()
                val t1 = thread { indexer.record(record1.first, record1.second) }
                val t2 = thread { indexer.record(record2.first, record2.second) }
                t1.join()
                t2.join()
                val actualSnapshot = indexer.snapshot()

                assertEquals(expectedLineCount, actualSnapshot.first) {
                    "$STATS_MISMATCH_MARKER: expected $expectedLineCount lines, received ${actualSnapshot.first} lines"
                }
                assertEquals(expectedExtMap, actualSnapshot.second) {
                    "$STATS_MISMATCH_MARKER: expected=$expectedExtMap lines, actual=${actualSnapshot.second}"
                }
            }
        }
    }
}

internal interface BaseIndexer {
    fun record(path: String, lines: Int)
    fun snapshot(): Pair<Long, Map<String, Int>>
}

internal enum class IndexerBuilder(
    val rawName: String,
    private val create: () -> BaseIndexer
) {
    GIVEN("given", {
        val indexer = GivenIndexer()
        object : BaseIndexer {
            override fun record(path: String, lines: Int) = indexer.record(path, lines)
            override fun snapshot() = indexer.snapshot().let { it.totalLines to it.filesByExtension }
        }
    }),
    FIXED("fixed", {
        val indexer = FixedIndexer()
        object : BaseIndexer {
            override fun record(path: String, lines: Int) = indexer.record(path, lines)
            override fun snapshot() = indexer.snapshot().let { it.totalLines to it.filesByExtension }
        }
    });

    fun createIndexer(): BaseIndexer = create()

    companion object {
        fun from(raw: String): IndexerBuilder =
            entries.find { it.rawName == raw }
                ?: throw IllegalArgumentException("Unknown target: $raw")
    }
}
