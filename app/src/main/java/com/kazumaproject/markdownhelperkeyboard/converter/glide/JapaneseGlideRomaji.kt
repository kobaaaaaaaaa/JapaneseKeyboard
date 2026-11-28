package com.kazumaproject.markdownhelperkeyboard.converter.glide

/**
 * Converts a hiragana reading into the romaji spellings a user would trace on a QWERTY
 * keyboard, so Japanese readings can be matched against a glide stroke by the same decoder
 * that handles English words.
 *
 * Two spelling styles are produced: Hepburn-like ("shi", "chi", "tsu", "fu", "ja", "sha")
 * and Kunrei-like ("si", "ti", "tu", "hu", "zya", "sya"), because people usually stick to
 * one style when they type. Long-vowel marks (ー) are skipped because "-" is not a letter key.
 * Readings that cannot be traced on the letter keys return an empty list.
 */
object JapaneseGlideRomaji {
    const val STYLE_COUNT = 2

    private sealed class Token {
        class Syllable(val spellings: Array<String>) : Token()
        data object Sokuon : Token()
        data object Hatsuon : Token()
    }

    private val basic: Map<Char, Array<String>> = buildMap {
        fun row(kana: String, vararg spellings: Any) {
            kana.forEachIndexed { index, c ->
                val s = spellings[index]
                put(
                    c,
                    when (s) {
                        is String -> arrayOf(s)
                        is Array<*> -> s.map { it as String }.toTypedArray()
                        else -> error("unsupported spelling")
                    }
                )
            }
        }
        row("あいうえお", "a", "i", "u", "e", "o")
        row("かきくけこ", "ka", "ki", "ku", "ke", "ko")
        row("がぎぐげご", "ga", "gi", "gu", "ge", "go")
        row("さしすせそ", "sa", arrayOf("shi", "si"), "su", "se", "so")
        row("ざじずぜぞ", "za", arrayOf("ji", "zi"), "zu", "ze", "zo")
        row("たちつてと", "ta", arrayOf("chi", "ti"), arrayOf("tsu", "tu"), "te", "to")
        row("だぢづでど", "da", "di", "du", "de", "do")
        row("なにぬねの", "na", "ni", "nu", "ne", "no")
        row("はひふへほ", "ha", "hi", arrayOf("fu", "hu"), "he", "ho")
        row("ばびぶべぼ", "ba", "bi", "bu", "be", "bo")
        row("ぱぴぷぺぽ", "pa", "pi", "pu", "pe", "po")
        row("まみむめも", "ma", "mi", "mu", "me", "mo")
        row("やゆよ", "ya", "yu", "yo")
        row("らりるれろ", "ra", "ri", "ru", "re", "ro")
        row("わゐゑを", "wa", "wi", "we", "wo")
        row("ゔ", "vu")
    }

    private val youon: Map<String, Array<String>> = buildMap {
        fun yoon(kana: Char, hepburn: String, kunrei: String = hepburn) {
            "ゃゅょ".zip("auo").forEach { (small, vowel) ->
                val h = hepburn + vowel
                val k = kunrei + vowel
                put("$kana$small", if (h == k) arrayOf(h) else arrayOf(h, k))
            }
        }
        yoon('き', "ky")
        yoon('ぎ', "gy")
        yoon('に', "ny")
        yoon('ひ', "hy")
        yoon('び', "by")
        yoon('ぴ', "py")
        yoon('み', "my")
        yoon('り', "ry")
        yoon('ぢ', "dy")
        yoon('し', "sh", "sy")
        yoon('じ', "j", "zy")
        yoon('ち', "ch", "ty")
        put("しぇ", arrayOf("she", "sye"))
        put("じぇ", arrayOf("je", "zye"))
        put("ちぇ", arrayOf("che", "tye"))
        put("きぇ", arrayOf("kye"))
        put("ふぁ", arrayOf("fa"))
        put("ふぃ", arrayOf("fi"))
        put("ふぇ", arrayOf("fe"))
        put("ふぉ", arrayOf("fo"))
        put("ふゅ", arrayOf("fyu"))
        put("てぃ", arrayOf("thi"))
        put("てゅ", arrayOf("thu"))
        put("でぃ", arrayOf("dhi"))
        put("でゅ", arrayOf("dhu"))
        put("とぅ", arrayOf("twu"))
        put("どぅ", arrayOf("dwu"))
        put("うぃ", arrayOf("wi"))
        put("うぇ", arrayOf("we"))
        put("うぉ", arrayOf("who"))
        put("ゔぁ", arrayOf("va"))
        put("ゔぃ", arrayOf("vi"))
        put("ゔぇ", arrayOf("ve"))
        put("ゔぉ", arrayOf("vo"))
        put("つぁ", arrayOf("tsa"))
        put("つぃ", arrayOf("tsi"))
        put("つぇ", arrayOf("tse"))
        put("つぉ", arrayOf("tso"))
        put("いぇ", arrayOf("ye"))
    }

    private fun Char.isRomajiVowel(): Boolean = this == 'a' || this == 'i' || this == 'u' || this == 'e' || this == 'o'

    /** Returns distinct romaji spellings for [reading], primary (Hepburn-like) first. */
    fun spellings(reading: String): List<String> {
        val units = tokenize(reading) ?: return emptyList()
        if (units.isEmpty()) return emptyList()
        val result = ArrayList<String>(STYLE_COUNT)
        for (style in 0 until STYLE_COUNT) {
            val spelled = spell(units, style) ?: return emptyList()
            if (spelled.isNotEmpty() && spelled !in result) result.add(spelled)
        }
        return result
    }

    private fun tokenize(reading: String): List<Token>? {
        val units = ArrayList<Token>(reading.length)
        var i = 0
        while (i < reading.length) {
            val c = reading[i]
            if (i + 1 < reading.length) {
                val pair = youon[reading.substring(i, i + 2)]
                if (pair != null) {
                    units.add(Token.Syllable(pair))
                    i += 2
                    continue
                }
            }
            when (c) {
                'っ' -> units.add(Token.Sokuon)
                'ん' -> units.add(Token.Hatsuon)
                'ー' -> {} // long vowel mark: not on a letter key, skip it
                else -> {
                    val spellings = basic[c] ?: return null
                    units.add(Token.Syllable(spellings))
                }
            }
            i++
        }
        return units
    }

    private fun spell(units: List<Token>, style: Int): String? {
        val sb = StringBuilder(units.size * 3)
        var pendingDouble = false
        for ((index, unit) in units.withIndex()) {
            when (unit) {
                Token.Sokuon -> {
                    if (pendingDouble) return null
                    pendingDouble = true
                }

                Token.Hatsuon -> {
                    if (pendingDouble) return null
                    val next = units.getOrNull(index + 1)
                    val needsDoubleN = when (next) {
                        is Token.Syllable -> {
                            val first = next.spellings[0][0]
                            first.isRomajiVowel() || first == 'y' || first == 'n'
                        }

                        Token.Hatsuon -> true
                        else -> false
                    }
                    sb.append(if (needsDoubleN) "nn" else "n")
                }

                is Token.Syllable -> {
                    val spelling = unit.spellings[minOf(style, unit.spellings.lastIndex)]
                    if (pendingDouble) {
                        val first = spelling[0]
                        if (first.isRomajiVowel() || first == 'n') return null
                        sb.append(first)
                        pendingDouble = false
                    }
                    sb.append(spelling)
                }
            }
        }
        if (pendingDouble) return null
        return sb.toString()
    }
}
