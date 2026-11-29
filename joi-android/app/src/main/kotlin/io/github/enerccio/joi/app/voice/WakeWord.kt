package io.github.enerccio.joi.app.voice

import java.text.Normalizer

/** The wake word is text: "Hey <name>" (the assistant's name), found in what the recognizer hears, so a new name for her needs no training. */
object WakeWord {
    /** What is said before her name: "hey Joi", "hi Joi", "ok Joi", "okay Joi". */
    private val greetings = listOf("hey", "hi", "ok", "okay")

    /** The phrases that wake her, for her name. */
    fun phrases(name: String): List<String> {
        val trimmed = name.trim()
        return if (trimmed.isEmpty()) emptyList() else greetings.map { "$it $trimmed" }
    }

    /** What the recognizer is told to expect, so that her name is not heard as another word. */
    fun hints(name: String): List<String> {
        val trimmed = name.trim()
        return if (trimmed.isEmpty()) emptyList() else listOf("Hey $trimmed", trimmed)
    }

    /**
     * What follows the first wake phrase in `text` ("Hey Joi, what time is it" gives "what time is it"; "hey joi" gives ""), null when
     * there is none. Case, accents and punctuation do not matter; the phrase has to be whole words.
     */
    fun remainder(text: String, phrases: List<String>): String? {
        val heard = tokens(text)
        var bestStart = -1
        var bestEnd = 0
        for (phrase in phrases) {
            val wanted = tokens(phrase).map { it.first }
            if (wanted.isEmpty() || heard.size < wanted.size) continue
            for (start in 0..(heard.size - wanted.size)) {
                if (bestStart >= 0 && start >= bestStart) break
                if (wanted.indices.all { heard[start + it].first == wanted[it] }) {
                    bestStart = start
                    bestEnd = heard[start + wanted.size - 1].second
                    break
                }
            }
        }
        if (bestStart < 0) return null
        return text.substring(bestEnd).dropWhile { it.isWhitespace() || it in ",.:;!?-–—…" }.trim()
    }

    /** The words of a text, folded (lowercase, no accents), with where each ends in the text. */
    private fun tokens(text: String): List<Pair<String, Int>> {
        val out = mutableListOf<Pair<String, Int>>()
        var start = -1
        fun close(end: Int) {
            if (start >= 0) {
                out.add(fold(text.substring(start, end)) to end)
                start = -1
            }
        }
        for ((index, c) in text.withIndex()) {
            if (c.isLetterOrDigit() || c == '\'' || c == '’') {
                if (start < 0) start = index
            } else {
                close(index)
            }
        }
        close(text.length)
        return out
    }

    private fun fold(word: String): String = Normalizer.normalize(word.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
}
