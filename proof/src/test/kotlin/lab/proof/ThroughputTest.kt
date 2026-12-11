package lab.proof

import kotlin.concurrent.thread
import kotlin.system.measureTimeMillis

const val WARMUP = 5
const val REPEATS = 10

class ThroughputTest {
    private val chunks = makeInput()

    fun run() {
        val timedOut = warmup()
        collectAndPrintData(skipGiven = timedOut)
    }

    private fun measureParallel(
        builder: IndexerBuilder,
        timeoutMs: Long = 5000L
    ): Long? {
        val indexer = builder.createIndexer()
        var timedOut = false
        val elapsedTime = measureTimeMillis {
            val threads = chunks.map { chunk ->
                thread(isDaemon = true) {
                    chunk.forEach { indexer.record(it.first, it.second) }
                }
            }
            val deadline = System.currentTimeMillis() + timeoutMs
            timedOut = threads.any { thread ->
                val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(0L)
                thread.join(remaining)
                thread.isAlive
            }
        }
        return if (timedOut) null else elapsedTime
    }


    private fun measureOneThread(builder: IndexerBuilder): Long {
        val indexer = builder.createIndexer()
        val elapsedTime = measureTimeMillis {
            chunks.forEach { chunk -> chunk.forEach { indexer.record(it.first, it.second) } }
        }
        return elapsedTime
    }

    private fun computeStats(rawTimes: List<Long?>): Pair<LongRange, Double>? {
        if (rawTimes.isEmpty() || rawTimes.any { it == null }) return null
        val clean = rawTimes.filterNotNull()
        return clean.spread() to clean.median()
    }

    private fun warmup(runs: Int = WARMUP): Boolean {
        var givenTimeout = false
        repeat(runs) {
            if (!givenTimeout) {
                val res = measureParallel(IndexerBuilder.GIVEN)
                if (res == null) givenTimeout = true
            }
            measureParallel(IndexerBuilder.FIXED)
            measureOneThread(IndexerBuilder.FIXED)
        }
        return givenTimeout
    }

    private fun collectAndPrintData(repeats: Int = REPEATS, skipGiven: Boolean = false) {
        val givenTimes = mutableListOf<Long?>()
        val fixedTimes = mutableListOf<Long?>()
        val singleTimes = mutableListOf<Long>()
        var givenTimeout = skipGiven

        if (givenTimeout) givenTimes.add(null)

        repeat(repeats) {
            if (!givenTimeout) {
                val t = measureParallel(IndexerBuilder.GIVEN)
                givenTimes.add(t)
                if (t == null) givenTimeout = true
            }
            fixedTimes.add(measureParallel(IndexerBuilder.FIXED))
            singleTimes.add(measureOneThread(IndexerBuilder.FIXED))
        }

        printReport(givenTimes, fixedTimes, singleTimes)
    }

    private fun printStats(label: String, times: List<Long?>): Pair<LongRange, Double>? {
        val stats = computeStats(times)
        if (stats == null) {
            println("$label: did not complete (timeout); median: N/A, spread: N/A")
            return null
        }
        val (spread, median) = stats
        println("$label: ${times.joinToString(" ")}; median: $median ms, spread: $spread ms")
        return stats
    }

    private fun printReport(
        given: List<Long?>,
        fixedParallel: List<Long?>,
        fixedSeq: List<Long>
    ) {
        val givenStats = printStats("given indexer, $THREADS threads", given)
        val fixedStats = printStats("fixed indexer, $THREADS threads", fixedParallel)
        val singleStats = printStats("fixed indexer, 1 thread", fixedSeq)

        if (givenStats != null && fixedStats != null) {
            val diff = (fixedStats.second - givenStats.second) / givenStats.second * 100.0
            println("Time change: %.1f%%".format(diff))
        }
        if (fixedStats != null && singleStats != null) {
            val scaling = singleStats.second / fixedStats.second
            println("Scaling for fixed indexer: (t_1 / t_$THREADS) = %.2f".format(scaling))
        }
    }

    private fun List<Long>.median(): Double {
        require(isNotEmpty()) { "List must not be empty" }
        val sorted = sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        } else {
            sorted[mid].toDouble()
        }
    }

    private fun List<Long>.spread(): LongRange {
        require(isNotEmpty()) { "Cannot compute spread of an empty list" }
        return min()..max()
    }
}



fun main() {
    ThroughputTest().run()
}