package io.github.ra1nify.realos.clockfont

/** Builds the stock-metrics SystemUI clock font variant. */
object ClockFontSystemVariant {

    private const val SFNT_TRUETYPE = 0x00010000
    private const val SFNT_TRUE = 0x74727565

    private const val GLYPH_CHARS = "0123456789:. "

    /** Stock metrics used to patch the variant. */
    data class Profile(
        val ascentRatio: Float,
        val descentRatio: Float,
        val lineGapRatio: Float = 0f,
        val advanceAt1000: Map<Char, Int> = emptyMap()
    )

    data class VerticalMetrics(
        val unitsPerEm: Int,
        val ascent: Int,
        val descent: Int,
        val lineGap: Int
    )

    /** Applies [profile]; returns null for unsupported fonts. */
    fun normalize(source: ByteArray, profile: Profile): ByteArray? =
        runCatching { FontFile(source).normalize(profile) }.getOrNull()

    /** Returns the advance width of [ch] in font units. */
    fun advanceOf(source: ByteArray, ch: Char): Int? =
        runCatching { FontFile(source).advanceOf(ch) }.getOrNull()

    /** Returns current hhea metrics. */
    fun metricsOf(source: ByteArray): VerticalMetrics? =
        runCatching { FontFile(source).metricsOf() }.getOrNull()

    /** Returns `hhea.advanceWidthMax` in font units. */
    fun advanceWidthMaxOf(source: ByteArray): Int? =
        runCatching { FontFile(source).advanceWidthMaxOf() }.getOrNull()

    /** Returns `OS/2.xAvgCharWidth` in font units, or null when the table is absent. */
    fun averageCharWidthOf(source: ByteArray): Int? =
        runCatching { FontFile(source).averageCharWidthOf() }.getOrNull()

    /** Recomputes every table checksum and `head.checkSumAdjustment`. */
    fun checksumsMatch(source: ByteArray): Boolean =
        runCatching { FontFile(source).checksumsMatch() }.getOrElse { false }

    private class FontFile(private val bytes: ByteArray) {

        private lateinit var sfnt: SfntTables
        private var unitsPerEm = 0
        private var numGlyphs = 0
        private var numberOfHMetrics = 0

        fun normalize(profile: Profile): ByteArray? {
            parse()
            val hhea = sfnt.table("hhea")?.offset ?: error("missing hhea")
            val hmtx = sfnt.table("hmtx")?.offset ?: error("missing hmtx")
            val cmapRange = sfnt.table("cmap") ?: error("missing cmap")
            val cmap = cmapRange.offset
            val cmapLength = cmapRange.length

            val ascent = (profile.ascentRatio * unitsPerEm).toInt()
            val descent = -(profile.descentRatio * unitsPerEm).toInt()
            val lineGap = (profile.lineGapRatio * unitsPerEm).toInt()

            val copy = bytes.copyOf()
            writeI16(copy, hhea, 4, ascent)
            writeI16(copy, hhea, 6, descent)
            writeI16(copy, hhea, 8, lineGap)

            val os2 = sfnt.table("OS/2")
            if (os2 != null && os2.length >= 78) {
                writeI16(copy, os2.offset, 68, ascent)
                writeI16(copy, os2.offset, 70, descent)
                writeI16(copy, os2.offset, 72, lineGap)
                writeU16(copy, os2.offset, 74, ascent.coerceAtLeast(0))
                writeU16(copy, os2.offset, 76, (-descent).coerceAtLeast(0))
            }

            if (profile.advanceAt1000.isNotEmpty()) {
                val lastMetricIndex = numberOfHMetrics - 1
                var lastMetricTarget: Int? = null
                var sharedTarget: Int? = null

                for (ch in GLYPH_CHARS) {
                    val targetAt1000 = profile.advanceAt1000[ch] ?: continue
                    val gid = SfntCmap.glyphForChar(
                        bytes,
                        cmap,
                        cmapLength,
                        ch.code,
                        numGlyphs
                    ) ?: continue
                    if (gid <= 0 || gid >= numGlyphs) continue
                    val target = (targetAt1000 * unitsPerEm / 1000f).toInt().coerceAtLeast(1)
                    if (gid < numberOfHMetrics) {
                        writeU16(copy, hmtx, gid * 4, target)
                        if (gid == lastMetricIndex) {
                            lastMetricTarget = maxOf(lastMetricTarget ?: 0, target)
                        }
                    } else {
                        // Shared tail glyphs use the largest target advance.
                        sharedTarget = maxOf(sharedTarget ?: 0, target)
                    }
                }

                if (sharedTarget != null) {
                    writeU16(
                        copy,
                        hmtx,
                        lastMetricIndex * 4,
                        maxOf(lastMetricTarget ?: 0, sharedTarget)
                    )
                }

                // Keep the aggregate metrics consistent with the rewritten advances.
                writeAggregateAdvances(copy, hhea, hmtx)
            }

            writeTableChecksums(copy)
            return copy
        }

        /**
         * Recomputes `hhea.advanceWidthMax` and `OS/2.xAvgCharWidth` over the whole hmtx table.
         *
         * Both are aggregates over every glyph, so they must be derived from the patched table
         * rather than from the clock glyphs alone; a stale or narrowed value makes some renderers
         * clip the glyphs that are still wider.
         */
        private fun writeAggregateAdvances(target: ByteArray, hhea: Int, hmtx: Int) {
            var maxAdvance = 0
            var sum = 0L
            var counted = 0
            for (gid in 0 until numGlyphs) {
                val advance = if (gid < numberOfHMetrics) {
                    readU16(target, hmtx + gid * 4)
                } else {
                    readU16(target, hmtx + (numberOfHMetrics - 1) * 4)
                }
                if (advance > maxAdvance) maxAdvance = advance
                if (advance > 0) {
                    sum += advance
                    counted++
                }
            }
            if (maxAdvance > 0) writeU16(target, hhea, 10, maxAdvance)

            val os2 = sfnt.table("OS/2") ?: return
            if (os2.length >= 4 && counted > 0) {
                writeI16(target, os2.offset, 2, (sum / counted).toInt())
            }
        }

        private fun readU16(target: ByteArray, offset: Int): Int {
            require(offset >= 0 && offset + 2 <= target.size)
            return ((target[offset].toInt() and 0xFF) shl 8) or
                (target[offset + 1].toInt() and 0xFF)
        }

        /** Recomputes table checksums and `head.checkSumAdjustment` after patching. */
        private fun writeTableChecksums(target: ByteArray) {
            val head = sfnt.table("head") ?: return
            if (head.length < 54) return
            // The checksum over `head` is computed with checkSumAdjustment treated as zero.
            writeU32(target, head.offset, 8, 0)

            val tableRecords = sfnt.tables.entries.sortedBy { it.value.offset }
            for ((_, table) in tableRecords) {
                val record = tableRecordOffset(sfnt, table.offset)
                if (record < 0) continue
                val sum = checksumOf(target, table.offset, table.length)
                writeU32(target, record, 0, sum)
            }

            val fileSum = checksumOf(target, 0, target.size)
            writeU32(target, head.offset, 8, (0xB1B0AFBAL - fileSum) and 0xFFFFFFFFL)
        }

        /** Offset of the table directory record's checksum field, or -1. */
        private fun tableRecordOffset(sfnt: SfntTables, tableOffset: Int): Int {
            val count = sfnt.u16(4)
            for (i in 0 until count) {
                val record = 12 + i * 16
                if (sfnt.u32(record + 8).toInt() == tableOffset) return record + 4
            }
            return -1
        }

        private fun checksumOf(target: ByteArray, offset: Int, length: Int): Long {
            var sum = 0L
            var index = offset
            val end = offset + length
            while (index < end) {
                var word = 0L
                for (byteIndex in 0 until 4) {
                    val at = index + byteIndex
                    val value = if (at < end) target[at].toLong() and 0xFF else 0L
                    word = (word shl 8) or value
                }
                sum = (sum + word) and 0xFFFFFFFFL
                index += 4
            }
            return sum
        }

        fun advanceOf(ch: Char): Int? {
            parse()
            val hmtx = sfnt.table("hmtx")?.offset ?: return null
            val cmapRange = sfnt.table("cmap") ?: return null
            val gid = SfntCmap.glyphForChar(
                bytes,
                cmapRange.offset,
                cmapRange.length,
                ch.code,
                numGlyphs
            ) ?: return null
            if (gid <= 0 || gid >= numGlyphs) return null
            return if (gid < numberOfHMetrics) {
                sfnt.u16(hmtx + gid * 4)
            } else {
                sfnt.u16(hmtx + (numberOfHMetrics - 1) * 4)
            }
        }

        fun metricsOf(): VerticalMetrics {
            parse()
            val hhea = sfnt.table("hhea")?.offset ?: error("missing hhea")
            return VerticalMetrics(
                unitsPerEm = unitsPerEm,
                ascent = sfnt.i16(hhea + 4),
                descent = sfnt.i16(hhea + 6),
                lineGap = sfnt.i16(hhea + 8)
            )
        }

        fun advanceWidthMaxOf(): Int {
            parse()
            val hhea = sfnt.table("hhea")?.offset ?: error("missing hhea")
            return sfnt.u16(hhea + 10)
        }

        fun averageCharWidthOf(): Int? {
            parse()
            val os2 = sfnt.table("OS/2") ?: return null
            if (os2.length < 4) return null
            return sfnt.i16(os2.offset + 2)
        }

        /** True when every directory checksum and the whole-file checksum are consistent. */
        fun checksumsMatch(): Boolean {
            parse()
            val head = sfnt.table("head") ?: return false
            if (head.length < 54) return false

            val copy = bytes.copyOf()
            writeU32(copy, head.offset, 8, 0)
            for ((_, table) in sfnt.tables) {
                val record = tableRecordOffset(sfnt, table.offset)
                if (record < 0) return false
                if (sfnt.u32(record) != checksumOf(copy, table.offset, table.length)) return false
            }
            return checksumOf(bytes, 0, bytes.size) == 0xB1B0AFBAL
        }

        private fun parse() {
            val version = SfntTables.versionOf(bytes)
            require(version == SFNT_TRUETYPE.toLong() || version == SFNT_TRUE.toLong()) {
                "unsupported sfnt version"
            }
            sfnt = SfntTables.parse(bytes)

            val headRange = sfnt.table("head") ?: error("missing head")
            require(headRange.length >= 54) { "head truncated" }
            unitsPerEm = sfnt.u16(headRange.offset + 18)
            require(unitsPerEm in 16..16384) { "unitsPerEm" }

            val maxpRange = sfnt.table("maxp") ?: error("missing maxp")
            require(maxpRange.length >= 6) { "maxp truncated" }
            numGlyphs = sfnt.u16(maxpRange.offset + 4)
            require(numGlyphs in 1..0xFFFF) { "numGlyphs" }

            val hheaRange = sfnt.table("hhea") ?: error("missing hhea")
            require(hheaRange.length >= 36) { "hhea truncated" }
            numberOfHMetrics = sfnt.u16(hheaRange.offset + 34)
            require(numberOfHMetrics in 1..numGlyphs) { "numberOfHMetrics" }

            val hmtxRange = sfnt.table("hmtx") ?: error("missing hmtx")
            val required = numberOfHMetrics * 4 + (numGlyphs - numberOfHMetrics) * 2
            require(hmtxRange.length >= required) { "hmtx truncated" }

            val cmapRange = sfnt.table("cmap") ?: error("missing cmap")
            require(cmapRange.length >= 4) { "cmap truncated" }
        }

        private fun writeU16(target: ByteArray, table: Int, relative: Int, value: Int) {
            val offset = table + relative
            require(offset >= 0 && offset + 2 <= target.size)
            target[offset] = (value ushr 8).toByte()
            target[offset + 1] = value.toByte()
        }

        private fun writeI16(target: ByteArray, table: Int, relative: Int, value: Int) {
            writeU16(target, table, relative, value and 0xFFFF)
        }

        private fun writeU32(target: ByteArray, table: Int, relative: Int, value: Long) {
            val offset = table + relative
            require(offset >= 0 && offset + 4 <= target.size)
            target[offset] = (value ushr 24).toByte()
            target[offset + 1] = (value ushr 16).toByte()
            target[offset + 2] = (value ushr 8).toByte()
            target[offset + 3] = value.toByte()
        }
    }
}
