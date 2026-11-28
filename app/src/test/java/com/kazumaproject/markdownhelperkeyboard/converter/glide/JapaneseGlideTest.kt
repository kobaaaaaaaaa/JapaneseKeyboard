package com.kazumaproject.markdownhelperkeyboard.converter.glide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class JapaneseGlideRomajiTest {
    private fun spell(reading: String) = JapaneseGlideRomaji.spellings(reading)

    @Test
    fun producesHepburnThenKunreiSpellings() {
        assertEquals(listOf("watashi", "watasi"), spell("わたし"))
        assertEquals(listOf("shashin", "syasin"), spell("しゃしん"))
        assertEquals(listOf("juusho", "zyuusyo"), spell("じゅうしょ"))
        assertEquals(listOf("arigatou"), spell("ありがとう"))
    }

    @Test
    fun sokuonDoublesTheNextConsonant() {
        assertEquals(listOf("kitte"), spell("きって"))
        assertEquals(listOf("maccha", "mattya"), spell("まっちゃ"))
        assertEquals(listOf("chotto", "tyotto"), spell("ちょっと"))
    }

    @Test
    fun hatsuonUsesDoubleNBeforeVowelsYAndN() {
        assertEquals(listOf("kanni"), spell("かんい"))
        assertEquals(listOf("honnya"), spell("ほんや"))
        assertEquals(listOf("konnnichiha", "konnnitiha"), spell("こんにちは"))
        assertEquals(listOf("shinbun", "sinbun"), spell("しんぶん"))
    }

    @Test
    fun longVowelMarkIsSkipped() {
        assertEquals(listOf("kohi"), spell("こーひー"))
    }

    @Test
    fun untraceableReadingsAreRejected() {
        assertTrue(spell("あっ").isEmpty())
        assertTrue(spell("ぁ").isEmpty())
        assertTrue(spell("カタカナ").isEmpty())
        assertTrue(spell("").isEmpty())
    }

    @Test
    fun onlyHiraganaReadingsAreCollected() {
        assertTrue(JapaneseGlideReadingCollector.isGlideReading("こーひー"))
        assertTrue(!JapaneseGlideReadingCollector.isGlideReading("ーあ"))
        assertTrue(!JapaneseGlideReadingCollector.isGlideReading("abc"))
    }
}

class JapaneseGlideDecodeTest {
    private val geometry = FixedQwertyGeometryFactory.create()
    private val strokes = SyntheticQwertyGlideStrokeFactory(geometry)
    private val dictionary = JapaneseGlideDictionary.fromReadings(
        listOf(
            JapaneseGlideReading("わたし", 3000),
            JapaneseGlideReading("わたす", 4500),
            JapaneseGlideReading("ありがとう", 3500),
            JapaneseGlideReading("きょう", 3200),
            JapaneseGlideReading("きよう", 5200),
            JapaneseGlideReading("しゃしん", 4000),
            JapaneseGlideReading("こんにちは", 3600),
            JapaneseGlideReading("たべる", 4200),
            JapaneseGlideReading("たべた", 4300),
            JapaneseGlideReading("こーひー", 3900),
            JapaneseGlideReading("こひ", 7000)
        )
    )
    private val decoder = QwertyGlideDecoder(dictionary.provider, JapaneseGlideEngine.DEFAULT_OPTIONS)

    private fun readings(romajiStroke: String): List<String> {
        val romajiCandidates = decoder.decode(
            inputPointers = strokes.ideal(romajiStroke),
            proximityInfo = geometry,
            previousText = "",
            limit = 12
        )
        return JapaneseGlideEngine.expandToReadings(romajiCandidates, dictionary, 12).map { it.string }
    }

    @Test
    fun decodesHepburnStrokesIntoReadings() {
        assertEquals("わたし", readings("watashi").first())
        assertEquals("ありがとう", readings("arigatou").first())
        assertEquals("しゃしん", readings("shashin").first())
        assertEquals("たべる", readings("taberu").first())
    }

    @Test
    fun decodesKunreiStrokesIntoReadings() {
        assertEquals("わたし", readings("watasi").first())
        assertEquals("きょう", readings("kyou").first())
    }

    @Test
    fun sameRomajiOffersReadingsInCostOrder() {
        val result = readings("kohi")
        assertEquals("こーひー", result.first())
        assertTrue("こひ" in result)
    }
}
