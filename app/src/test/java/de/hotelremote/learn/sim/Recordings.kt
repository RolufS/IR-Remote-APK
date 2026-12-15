package de.hotelremote.learn.sim

import de.hotelremote.learn.LearnDecoder
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.GZIPInputStream

/** Echte Aufnahme als Zeilenmittel, geschrieben von tools/make_learn_fixtures.py. */
class Recording(val rowNs: Double, val timesNs: LongArray, val rows: Array<FloatArray>) {
    companion object {
        private const val QUANT = 64f

        fun read(input: InputStream): Recording = DataInputStream(BufferedInputStream(GZIPInputStream(input), 1 shl 16)).use { d ->
            val height = d.readInt()
            val frames = d.readInt()
            val skewNs = d.readInt()
            val profile = IntArray(height) { d.readShort().toInt() }
            val times = LongArray(frames)
            val rows = Array(frames) { i ->
                val head = d.readLong()
                times[i] = head and Long.MAX_VALUE
                FloatArray(height) { (profile[it] + if (head < 0) d.readShort().toInt() else d.readByte().toInt()) / QUANT }
            }
            Recording(skewNs.toDouble() / height, times, rows)
        }

        /** Alle Aufnahmen einer Taste; [dir] ersetzt die verkleinerten Testdaten durch vollständige. */
        fun ofKey(key: Int, dir: File? = null): List<Recording> = generateSequence(1) { it + 1 }
            .map { "key${key}_$it.rows.gz" }
            .map { name -> if (dir != null) File(dir, name).takeIf { it.exists() }?.inputStream() else open(name) }
            .takeWhile { it != null }.map { read(it!!) }.toList()

        private fun open(name: String): InputStream? = Recording::class.java.getResourceAsStream("/learn/$name")
    }
}

/** Spielt Aufnahmen nacheinander ab, mit 20 s Abstand. [after] kommt nach jedem Bild. */
fun LearnDecoder.play(recordings: List<Recording>, after: () -> Unit = {}) {
    recordings.forEachIndexed { i, r ->
        for (f in r.timesNs.indices) {
            add(i * 20_000_000_000L + r.timesNs[f], r.rowNs, r.rows[f])
            after()
        }
    }
}
