package com.kazumaproject.markdownhelperkeyboard.ime_service

object QwertyGlideInputModeResolver {
    /**
     * Glide is available on the QWERTY surface in both English and romaji (Japanese) mode.
     * In romaji mode the stroke is decoded into a Japanese reading by JapaneseGlideEngine.
     */
    @Suppress("UNUSED_PARAMETER")
    fun resolve(
        qwertyGlideInputPreference: Boolean,
        isQwertySurfaceActive: Boolean,
        currentQwertyRomajiModeForSession: Boolean
    ): Boolean {
        return qwertyGlideInputPreference && isQwertySurfaceActive
    }
}
