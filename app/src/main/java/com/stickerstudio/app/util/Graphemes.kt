package com.stickerstudio.app.util

import android.icu.text.BreakIterator

object Graphemes {
    fun split(s: String): List<String> {
        if (s.isEmpty()) return emptyList()
        val it = BreakIterator.getCharacterInstance()
        it.setText(s)
        val out = ArrayList<String>()
        var start = it.first()
        var end = it.next()
        while (end != BreakIterator.DONE) {
            out += s.substring(start, end)
            start = end
            end = it.next()
        }
        return out
    }

    fun count(s: String) = split(s).count { it.isNotBlank() && it != "," }

    /** Splits user input into individual emoji (ignores spaces/commas). */
    fun emojis(s: String) = split(s).filter { it.isNotBlank() && it != "," }
}
