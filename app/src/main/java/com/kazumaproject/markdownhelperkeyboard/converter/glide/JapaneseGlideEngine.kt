package com.kazumaproject.markdownhelperkeyboard.converter.glide

import com.kazumaproject.markdownhelperkeyboard.converter.candidate.Candidate
import com.kazumaproject.markdownhelperkeyboard.converter.candidate.QWERTY_GLIDE_CANDIDATE_TYPE
import com.kazumaproject.markdownhelperkeyboard.converter.engine.TripleDictionaryData
import com.kazumaproject.qwerty_keyboard.glide.QwertyInputPointers
import com.kazumaproject.qwerty_keyboard.glide.QwertyKeyboardProximityInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.PriorityQueue

/** A hiragana reading and the lowest word cost among the dictionary words that use it. */
data class JapaneseGlideReading(
    val reading: String,
    val cost: Int
)

/**
 * Glide index for Japanese: every reading is spelled out in romaji and indexed like an
 * English word, and each romaji spelling remembers which readings produced it.
 */
class JapaneseGlideDictionary private constructor(
    val provider: QwertyGlideIndexedDictionaryProvider,
    private val readingsByRomaji: Map<String, List<JapaneseGlideReading>>
) {
    val romajiCount: Int get() = readingsByRomaji.size

    fun readingsFor(romaji: String): List<JapaneseGlideReading> =
        readingsByRomaji[romaji].orEmpty()

    companion object {
        const val MAX_READINGS_PER_ROMAJI = 4

        fun fromReadings(readings: Iterable<JapaneseGlideReading>): JapaneseGlideDictionary {
            val byRomaji = HashMap<String, MutableList<JapaneseGlideReading>>()
            for (reading in readings) {
                for (romaji in JapaneseGlideRomaji.spellings(reading.reading)) {
                    if (romaji.length < 2) continue
                    byRomaji.getOrPut(romaji) { ArrayList(1) }.add(reading)
                }
            }
            val trimmed = HashMap<String, List<JapaneseGlideReading>>(byRomaji.size)
            val entries = ArrayList<QwertyGlideDictionaryEntry>(byRomaji.size)
            for ((romaji, list) in byRomaji) {
                val best = list
                    .sortedBy { it.cost }
                    .distinctBy { it.reading }
                    .take(MAX_READINGS_PER_ROMAJI)
                trimmed[romaji] = best
                entries.add(QwertyGlideDictionaryEntry(word = romaji, wordCost = best.first().cost))
            }
            return JapaneseGlideDictionary(
                provider = QwertyGlideIndexedDictionaryProvider(entries),
                readingsByRomaji = trimmed
            )
        }
    }
}

/** Walks the system dictionary and keeps the most common readings that can be traced in romaji. */
object JapaneseGlideReadingCollector {
    fun collect(
        data: TripleDictionaryData,
        maxReadings: Int,
        maxReadingLength: Int = 12,
        checkActive: () -> Unit = {}
    ): List<JapaneseGlideReading> {
        val heap = PriorityQueue<JapaneseGlideReading>(
            maxReadings + 1,
            compareByDescending<JapaneseGlideReading> { it.cost }
        )
        val readings = data.yomiTrie.termIterator(
            data.succinctBitVectorLBSYomi,
            data.succinctBitVectorIsLeafYomi
        )
        var visited = 0
        while (readings.hasNext()) {
            val (reading, termId) = readings.next()
            visited++
            if ((visited and 0x3FFF) == 0) checkActive()
            if (reading.isEmpty() || reading.length > maxReadingLength) continue
            if (!isGlideReading(reading)) continue
            var minCost = Int.MAX_VALUE
            data.tokenArray.forEachDictionaryByYomiTermId(
                termId,
                data.succinctBitVectorTokenArray
            ) { _, wordCost, _ ->
                val cost = wordCost.toInt()
                if (cost < minCost) minCost = cost
            }
            if (minCost == Int.MAX_VALUE) continue
            if (heap.size < maxReadings) {
                heap.add(JapaneseGlideReading(reading, minCost))
            } else if (minCost < heap.peek()!!.cost) {
                heap.poll()
                heap.add(JapaneseGlideReading(reading, minCost))
            }
        }
        return heap.toList()
    }

    fun isGlideReading(reading: String): Boolean {
        if (reading.first() == 'ー') return false
        return reading.all { it in 'ぁ'..'ゔ' || it == 'ー' }
    }
}

/**
 * Decodes a glide stroke on the QWERTY layout into Japanese readings (hiragana).
 * The romaji index is built lazily in the background from the system dictionary;
 * until it is ready, [getGlideCandidates] returns no candidates.
 */
class JapaneseGlideEngine(
    private val options: QwertyGlideDecodeOptions = DEFAULT_OPTIONS,
    private val maxReadings: Int = DEFAULT_MAX_READINGS
) : QwertyGlideCandidateProvider {
    private class Ready(
        val dictionary: JapaneseGlideDictionary,
        val decoder: QwertyGlideDecoder
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()

    @Volatile
    private var ready: Ready? = null
    private var warmupJob: Job? = null

    val isReady: Boolean get() = ready != null

    fun warmUpAsync(dictionarySource: suspend () -> TripleDictionaryData?) {
        synchronized(lock) {
            if (ready != null || warmupJob?.isActive == true) return
            warmupJob = scope.launch {
                try {
                    val data = dictionarySource() ?: return@launch
                    val startedAt = System.nanoTime()
                    val readings = JapaneseGlideReadingCollector.collect(
                        data = data,
                        maxReadings = maxReadings,
                        checkActive = { ensureActive() }
                    )
                    ensureActive()
                    val dictionary = JapaneseGlideDictionary.fromReadings(readings)
                    ensureActive()
                    ready = Ready(dictionary, QwertyGlideDecoder(dictionary.provider, options))
                    Timber.d(
                        "Japanese glide index ready: readings=${readings.size} " +
                            "romaji=${dictionary.romajiCount} " +
                            "ms=${(System.nanoTime() - startedAt) / 1_000_000L}"
                    )
                } catch (error: kotlinx.coroutines.CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    Timber.e(error, "Failed to build the Japanese glide index")
                }
            }
        }
    }

    fun cancelWarmup() {
        synchronized(lock) {
            warmupJob?.cancel()
            warmupJob = null
        }
    }

    /** Drops the index, e.g. after the system dictionary was replaced. */
    fun invalidate() {
        synchronized(lock) {
            warmupJob?.cancel()
            warmupJob = null
            ready = null
        }
    }

    override suspend fun getGlideCandidates(
        inputPointers: QwertyInputPointers,
        proximityInfo: QwertyKeyboardProximityInfo,
        previousText: String,
        limit: Int
    ): List<Candidate> {
        val current = ready ?: return emptyList()
        val romajiCandidates = current.decoder.decode(
            inputPointers = inputPointers,
            proximityInfo = proximityInfo,
            previousText = "",
            limit = options.maxResults
        )
        return expandToReadings(romajiCandidates, current.dictionary, limit)
    }

    companion object {
        const val DEFAULT_MAX_READINGS = 80_000

        val DEFAULT_OPTIONS = QwertyGlideDecodeOptions(
            maxResults = 12,
            maxWordLength = 32
        )

        internal fun expandToReadings(
            romajiCandidates: List<Candidate>,
            dictionary: JapaneseGlideDictionary,
            limit: Int
        ): List<Candidate> {
            val result = LinkedHashMap<String, Candidate>()
            for (romaji in romajiCandidates) {
                for (reading in dictionary.readingsFor(romaji.string)) {
                    if (reading.reading in result) continue
                    result[reading.reading] = Candidate(
                        string = reading.reading,
                        type = QWERTY_GLIDE_CANDIDATE_TYPE,
                        length = reading.reading.length.toUByte(),
                        score = romaji.score
                    )
                    if (result.size >= limit) return result.values.toList()
                }
            }
            return result.values.toList()
        }
    }
}
