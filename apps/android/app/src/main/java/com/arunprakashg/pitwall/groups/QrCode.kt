package com.arunprakashg.pitwall.groups

import kotlin.math.abs
import kotlin.math.max

/**
 * A QR code (ISO/IEC 18004) for a short link: byte mode, medium error correction, versions 1 to 6. An invite link is
 * 84 bytes, which is version 5, so nothing larger is built and the app needs no library for it.
 */
class QrCode private constructor(private val version: Int) {
    /** Modules along one side, without the quiet zone. */
    val size = 17 + 4 * version
    private val dark = Array(size) { BooleanArray(size) }

    /** The finder, timing, alignment and format modules, which carry no data and are never masked. */
    private val fixed = Array(size) { BooleanArray(size) }

    fun isDark(x: Int, y: Int): Boolean = dark[y][x]

    private fun fix(x: Int, y: Int, on: Boolean) {
        dark[y][x] = on
        fixed[y][x] = true
    }

    private fun drawPatterns() {
        for (i in 0 until size) {
            fix(6, i, i % 2 == 0)
            fix(i, 6, i % 2 == 0)
        }
        for ((cx, cy) in listOf(3 to 3, size - 4 to 3, 3 to size - 4)) {
            for (dy in -4..4) for (dx in -4..4) {
                val ring = max(abs(dx), abs(dy))
                if (cx + dx in 0 until size && cy + dy in 0 until size) fix(cx + dx, cy + dy, ring != 2 && ring != 4)
            }
        }
        // Versions 2 to 6 have one alignment pattern clear of the finders.
        if (version > 1) for (dy in -2..2) for (dx in -2..2) fix(size - 7 + dx, size - 7 + dy, max(abs(dx), abs(dy)) != 1)
        drawFormat(0)
    }

    /** Which mask was used, twice over. The error correction level's own two bits are 00 for medium. */
    private fun drawFormat(mask: Int) {
        var rem = mask
        repeat(10) { rem = (rem shl 1) xor ((rem ushr 9) * 0x537) }
        val bits = ((mask shl 10) or rem) xor 0x5412
        fun bit(i: Int) = (bits ushr i) and 1 == 1
        for (i in 0..5) fix(8, i, bit(i))
        fix(8, 7, bit(6))
        fix(8, 8, bit(7))
        fix(7, 8, bit(8))
        for (i in 9..14) fix(14 - i, 8, bit(i))
        for (i in 0..7) fix(size - 1 - i, 8, bit(i))
        for (i in 8..14) fix(8, size - 15 + i, bit(i))
        fix(8, size - 8, true)
    }

    /** Two columns at a time from the right, up and then down, stepping over the timing column. */
    private fun drawData(words: IntArray) {
        var i = 0
        var right = size - 1
        while (right >= 1) {
            if (right == 6) right = 5
            for (step in 0 until size) for (x in intArrayOf(right, right - 1)) {
                val y = if ((right + 1) and 2 == 0) size - 1 - step else step
                if (!fixed[y][x] && i < words.size * 8) {
                    dark[y][x] = (words[i / 8] ushr (7 - i % 8)) and 1 == 1
                    i++
                }
            }
            right -= 2
        }
    }

    /** Masking twice puts it back. */
    private fun applyMask(mask: Int) {
        for (y in 0 until size) for (x in 0 until size) {
            val flip = when (mask) {
                0 -> (x + y) % 2
                1 -> y % 2
                2 -> x % 3
                3 -> (x + y) % 3
                4 -> (x / 3 + y / 2) % 2
                5 -> x * y % 2 + x * y % 3
                6 -> (x * y % 2 + x * y % 3) % 2
                else -> ((x + y) % 2 + x * y % 3) % 2
            } == 0
            if (flip && !fixed[y][x]) dark[y][x] = !dark[y][x]
        }
    }

    /** How hard the pattern is to read: long runs, solid squares, shapes like a finder, and too much of one shade. */
    private fun penalty(): Int {
        var score = 0
        for (line in 0 until size) for (row in listOf(true, false)) {
            val cells = BooleanArray(size) { if (row) dark[line][it] else dark[it][line] }
            var run = 1
            for (i in 1..size) {
                if (i < size && cells[i] == cells[i - 1]) run++
                else {
                    if (run >= 5) score += run - 2
                    run = 1
                }
            }
            for (i in 0..size - FINDER.length) if (FINDER.indices.all { cells[i + it] == (FINDER[it] == '1') } || FINDER.indices.all { cells[i + it] == (FINDER[FINDER.length - 1 - it] == '1') }) score += 40
        }
        for (y in 1 until size) for (x in 1 until size) {
            if (dark[y][x] == dark[y - 1][x] && dark[y][x] == dark[y][x - 1] && dark[y][x] == dark[y - 1][x - 1]) score += 3
        }
        val share = dark.sumOf { row -> row.count { it } } * 100 / (size * size)
        return score + abs(share - 50) / 5 * 10
    }

    companion object {
        private const val FINDER = "10111010000"

        /** All the codewords a version holds, how many blocks they split into, and how many in each block are for repair. */
        private val WORDS = intArrayOf(26, 44, 70, 100, 134, 172)
        private val BLOCKS = intArrayOf(1, 1, 1, 2, 2, 4)
        private val REPAIR = intArrayOf(10, 16, 26, 18, 24, 16)

        private fun dataWords(version: Int) = WORDS[version - 1] - BLOCKS[version - 1] * REPAIR[version - 1]

        /** Null when the text is over 106 bytes. */
        fun of(text: String): QrCode? {
            val bytes = text.toByteArray()
            // Four bits say "bytes" and eight say how many, so two codewords go on the header and the closing zeros.
            val version = (1..WORDS.size).firstOrNull { bytes.size + 2 <= dataWords(it) } ?: return null
            val code = QrCode(version)
            code.drawPatterns()
            code.drawData(withRepair(pack(bytes, dataWords(version)), version))
            val best = (0..7).minBy { mask ->
                code.applyMask(mask)
                code.drawFormat(mask)
                code.penalty().also { code.applyMask(mask) }
            }
            code.applyMask(best)
            code.drawFormat(best)
            return code
        }

        /** 0100, the length, the bytes, 0000, then the two filler words in turn. */
        private fun pack(bytes: ByteArray, room: Int): IntArray {
            val nibbles = listOf(4, bytes.size ushr 4, bytes.size and 15) + bytes.flatMap { listOf((it.toInt() ushr 4) and 15, it.toInt() and 15) } + 0
            val words = nibbles.chunked(2) { (it[0] shl 4) or it[1] }
            return IntArray(room) { words.getOrNull(it) ?: if ((it - words.size) % 2 == 0) 0xEC else 0x11 }
        }

        /** Adds each block's repair words, then deals the blocks out one word at a time. In versions 1 to 6 they are equal. */
        private fun withRepair(data: IntArray, version: Int): IntArray {
            val blocks = data.toList().chunked(data.size / BLOCKS[version - 1])
            val repair = blocks.map { repairWords(it, REPAIR[version - 1]) }
            return (blocks[0].indices.flatMap { i -> blocks.map { it[i] } } + repair[0].indices.flatMap { i -> repair.map { it[i] } }).toIntArray()
        }

        /** Reed-Solomon: the remainder of the block divided by (x - 1)(x - 2)(x - 4)… */
        private fun repairWords(block: List<Int>, count: Int): IntArray {
            val divisor = IntArray(count).also { it[count - 1] = 1 }
            var root = 1
            repeat(count) {
                for (j in 0 until count) divisor[j] = times(divisor[j], root) xor (if (j + 1 < count) divisor[j + 1] else 0)
                root = times(root, 2)
            }
            val rem = IntArray(count)
            for (word in block) {
                val factor = word xor rem[0]
                for (j in 0 until count) rem[j] = (if (j + 1 < count) rem[j + 1] else 0) xor times(divisor[j], factor)
            }
            return rem
        }

        /** Multiplication in the field QR codes use, GF(256) with 0x11D. */
        private fun times(a: Int, b: Int): Int {
            var z = 0
            for (i in 7 downTo 0) z = ((z shl 1) xor ((z ushr 7) * 0x11D)) xor (((b ushr i) and 1) * a)
            return z
        }
    }
}
