package com.victor.leeme

import java.text.BreakIterator
import java.util.Locale

/** Divide el texto en párrafos y oraciones (posiciones [inicio, fin) dentro del texto). */
class TextStructure(val text: String) {

    val paragraphs = ArrayList<IntArray>()
    val sentences = ArrayList<IntArray>()
    val sentencePara = ArrayList<Int>()

    init {
        build()
    }

    private fun build() {
        val n = text.length
        var i = 0
        while (i < n) {
            while (i < n && text[i].isWhitespace()) i++
            if (i >= n) break
            var j = text.indexOf('\n', i)
            if (j < 0) j = n
            var e = j
            while (e > i && text[e - 1].isWhitespace()) e--
            if (e > i) {
                val pIdx = paragraphs.size
                paragraphs.add(intArrayOf(i, e))
                splitSentences(i, e) { s, t ->
                    sentences.add(intArrayOf(s, t))
                    sentencePara.add(pIdx)
                }
            }
            i = j + 1
        }
    }

    private fun splitSentences(pStart: Int, pEnd: Int, emit: (Int, Int) -> Unit) {
        val sub = text.substring(pStart, pEnd)
        val bi = BreakIterator.getSentenceInstance(Locale("es"))
        bi.setText(sub)
        var a = bi.first()
        var b = bi.next()
        while (b != BreakIterator.DONE) {
            var s = a
            val e0 = b
            var e = e0
            while (s < e && sub[s].isWhitespace()) s++
            while (e > s && sub[e - 1].isWhitespace()) e--
            // Oraciones muy largas se cortan en comas o espacios
            while (e - s > MAX_CHUNK) {
                var cut = sub.lastIndexOf(", ", s + MAX_CHUNK)
                if (cut <= s + MAX_CHUNK / 3) cut = sub.lastIndexOf(' ', s + MAX_CHUNK)
                cut = if (cut <= s) s + MAX_CHUNK else cut + 1
                emit(pStart + s, pStart + cut)
                s = cut
                while (s < e && sub[s].isWhitespace()) s++
            }
            if (e > s) emit(pStart + s, pStart + e)
            a = b
            b = bi.next()
        }
    }

    fun sentenceAt(pos: Int): Int = lastStartAtOrBefore(sentences, pos)

    fun paraAt(pos: Int): Int = lastStartAtOrBefore(paragraphs, pos)

    fun sentenceText(i: Int): String =
        if (i in sentences.indices) text.substring(sentences[i][0], sentences[i][1]) else ""

    private fun lastStartAtOrBefore(list: List<IntArray>, pos: Int): Int {
        var lo = 0
        var hi = list.size - 1
        var ans = 0
        while (lo <= hi) {
            val m = (lo + hi) ushr 1
            if (list[m][0] <= pos) {
                ans = m; lo = m + 1
            } else {
                hi = m - 1
            }
        }
        return ans
    }

    companion object {
        private const val MAX_CHUNK = 320
    }
}
