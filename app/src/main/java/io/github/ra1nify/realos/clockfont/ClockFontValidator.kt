package io.github.ra1nify.realos.clockfont

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Conservative structural validator for clock fonts.
 *
 * It is intentionally not a full OpenType sanitizer: it verifies the sfnt directory,
 * the required clock glyphs, the variable-font axes and enough of `gvar`/`loca` to
 * reject truncated or obviously malformed files before the host loads them.
 */
object ClockFontValidator {

    private const val SFNT_TRUETYPE = 0x00010000
    private const val SFNT_TRUE = 0x74727565 // 'true'
    private const val SFNT_OTTO = 0x4F54544F // 'OTTO'
    private const val SFNT_TTCF = 0x74746366 // 'ttcf'
    private const val SFNT_WOFF = 0x774F4646 // 'wOFF'
    private const val SFNT_WOFF2 = 0x774F4632 // 'wOF2'

    private const val MAX_AXES = 32
    private const val MAX_NAME_LENGTH = 64

    sealed interface Result {
        data class Success(
            val displayName: String,
            val type: ClockFontType,
            val weightMin: Int,
            val weightDefault: Int,
            val weightMax: Int,
            val heightMin: Int?,
            val heightDefault: Int?,
            val heightMax: Int?,
            val tabularDigits: Boolean,
            val supportsWeightAdjustment: Boolean = true,
            val warnings: List<String>
        ) : Result

        data class Failure(val error: ClockFontError, val detail: String? = null) : Result
    }

    private class InvalidFont(
        val error: ClockFontError = ClockFontError.MALFORMED,
        detail: String? = null
    ) : Exception(detail)

    private data class Table(val offset: Int, val length: Int)

    private data class Axis(
        val tag: String,
        val min: Float,
        val default: Float,
        val max: Float
    )

    fun validate(file: File, sourceName: String? = null): Result {
        if (!file.isFile) {
            return Result.Failure(ClockFontError.IO_ERROR, "file not found")
        }
        val size = file.length()
        if (size < ClockFontContract.MIN_FILE_BYTES) {
            return Result.Failure(ClockFontError.TOO_SMALL, "size=$size")
        }
        if (size > ClockFontContract.MAX_FILE_BYTES) {
            return Result.Failure(ClockFontError.TOO_LARGE, "size=$size")
        }

        return try {
            val bytes = file.readBytes()
            val font = FontFile(bytes)
            font.validate(sourceName)
        } catch (e: InvalidFont) {
            Result.Failure(e.error, e.message)
        } catch (t: Throwable) {
            Result.Failure(ClockFontError.MALFORMED, t.message)
        }
    }

    private class FontFile(private val bytes: ByteArray) {
        private val buf: ByteBuffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        private val tables = HashMap<String, Table>()
        private val warnings = mutableListOf<String>()
        private var numGlyphs = 0
        private var numberOfHMetrics = 0
        private var indexToLocFormat = 0
        private lateinit var axes: List<Axis>
        private var wghtAxisIndex = -1
        private var clockGlyphIds: Set<Int> = emptySet()

        fun validate(sourceName: String?): Result {
            val size = bytes.size
            if (size < 12) throw InvalidFont(detail = "sfnt header truncated")

            val version = buf.intAt(0)
            when (version) {
                SFNT_TTCF -> throw InvalidFont(ClockFontError.UNSUPPORTED_FORMAT, "TTC")
                SFNT_OTTO -> throw InvalidFont(ClockFontError.UNSUPPORTED_FORMAT, "CFF/OTF")
                SFNT_WOFF -> throw InvalidFont(ClockFontError.UNSUPPORTED_FORMAT, "WOFF")
                SFNT_WOFF2 -> throw InvalidFont(ClockFontError.UNSUPPORTED_FORMAT, "WOFF2")
                SFNT_TRUETYPE, SFNT_TRUE -> Unit
                else -> throw InvalidFont(ClockFontError.NOT_TTF, "sfnt=0x${version.toUInt().toString(16)}")
            }

            val sfnt = try {
                SfntTables.parse(bytes)
            } catch (e: SfntTables.FormatException) {
                throw InvalidFont(detail = e.message)
            }
            sfnt.tables.forEach { (tag, table) ->
                tables[tag] = Table(table.offset, table.length)
            }

            for (tag in listOf("head", "hhea", "maxp", "hmtx", "cmap", "name", "loca", "glyf", "fvar", "gvar")) {
                if (tables[tag] == null) {
                    throw InvalidFont(ClockFontError.NO_VARIATION, "missing $tag")
                }
            }

            val head = table("head")
            if (head.length < 54) throw InvalidFont(detail = "head truncated")
            if (buf.u32(head.offset + 12) != 0x5F0F3CF5L) {
                throw InvalidFont(detail = "head magic mismatch")
            }
            val unitsPerEm = buf.u16(head.offset + 18)
            if (unitsPerEm !in 16..16384) throw InvalidFont(detail = "unitsPerEm=$unitsPerEm")
            indexToLocFormat = buf.i16(head.offset + 50)
            if (indexToLocFormat !in 0..1) throw InvalidFont(detail = "indexToLocFormat")

            val maxp = table("maxp")
            if (maxp.length < 6) throw InvalidFont(detail = "maxp truncated")
            numGlyphs = buf.u16(maxp.offset + 4)
            if (numGlyphs !in 1..0xFFFF) throw InvalidFont(detail = "numGlyphs=$numGlyphs")

            val hhea = table("hhea")
            if (hhea.length < 36) throw InvalidFont(detail = "hhea truncated")
            numberOfHMetrics = buf.u16(hhea.offset + 34)
            if (numberOfHMetrics !in 1..numGlyphs) {
                throw InvalidFont(detail = "numberOfHMetrics=$numberOfHMetrics")
            }
            val ascent = buf.i16(hhea.offset + 4)
            val descent = buf.i16(hhea.offset + 6)
            if (ascent <= 0 || descent >= 0) {
                warnings += "unusual hhea metrics"
            }

            validateHmtx()
            validateLocaAndGlyf()
            val cmap = table("cmap")
            val glyphIds = validateCmap(cmap)
            clockGlyphIds = glyphIds.values.toSet()
            validateFvar()
            val weightVaries = validateGvar()
            validateOs2()
            val tabularDigits = validateHmtxDigits(glyphIds)

            val wght = axes.firstOrNull { it.tag == "wght" }
                ?: throw InvalidFont(ClockFontError.WEIGHT_RANGE, "missing wght")
            val hght = axes.firstOrNull { it.tag == "HGHT" }

            if (hght != null) {
                val coversHeight = hght.min <= 1f && hght.max >= 1000f
                if (!coversHeight) {
                    throw InvalidFont(
                        ClockFontError.HEIGHT_RANGE,
                        "HGHT ${hght.min}..${hght.max}"
                    )
                }
                if (tables["avar"] != null) {
                    throw InvalidFont(ClockFontError.AVAR_UNSUPPORTED, "avar present")
                }
            }

            if (tables["avar"] != null) {
                warnings += "avar present; fixed weight mapping is remapped by the font"
            }
            if (tables["MVAR"] != null) warnings += "MVAR present"
            if (tables["HVAR"] != null) warnings += "HVAR present"

            val isFlex = hght != null
            val requiredWeightMax = if (isFlex) 1000f else 700f
            if (wght.min > 100f || wght.max < requiredWeightMax) {
                throw InvalidFont(
                    ClockFontError.WEIGHT_RANGE,
                    "wght ${wght.min}..${wght.max}, need <=100..>=$requiredWeightMax"
                )
            }
            if (wght.default !in wght.min..wght.max) {
                throw InvalidFont(ClockFontError.WEIGHT_RANGE, "wght default outside range")
            }
            if (isFlex && hght.default !in hght.min..hght.max) {
                throw InvalidFont(ClockFontError.HEIGHT_RANGE, "HGHT default outside range")
            }

            if (axes.size > 2) warnings += "extra axes=${axes.size}"

            val displayName = readDisplayName()
                ?: sourceName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() }
                ?: "Imported clock font"

            val type = if (isFlex) ClockFontType.FLEX else ClockFontType.FIXED
            return Result.Success(
                displayName = displayName.take(MAX_NAME_LENGTH),
                type = type,
                weightMin = wght.min.toInt(),
                weightDefault = wght.default.toInt(),
                weightMax = wght.max.toInt(),
                heightMin = hght?.min?.toInt(),
                heightDefault = hght?.default?.toInt(),
                heightMax = hght?.max?.toInt(),
                tabularDigits = tabularDigits,
                supportsWeightAdjustment = weightVaries,
                warnings = warnings.toList()
            )
        }

        private fun validateHmtx() {
            val hmtx = table("hmtx")
            val required = numberOfHMetrics * 4 + (numGlyphs - numberOfHMetrics) * 2
            if (hmtx.length < required) throw InvalidFont(detail = "hmtx truncated")
        }

        private fun validateLocaAndGlyf() {
            val loca = table("loca")
            val glyf = table("glyf")
            val entrySize = if (indexToLocFormat == 0) 2 else 4
            if (loca.length < (numGlyphs + 1) * entrySize) {
                throw InvalidFont(detail = "loca truncated")
            }
            var previous = 0L
            for (i in 0..numGlyphs) {
                val value = if (entrySize == 2) {
                    buf.u16(loca.offset + i * 2).toLong()
                } else {
                    buf.u32(loca.offset + i * 4)
                }
                if (value < previous || value > glyf.length) {
                    throw InvalidFont(detail = "loca offset invalid")
                }
                previous = value
            }
        }

        private fun validateCmap(cmap: Table): Map<Char, Int> {
            if (cmap.length < 4) throw InvalidFont(detail = "cmap truncated")
            val subtable = SfntCmap.findUnicodeSubtable(bytes, cmap.offset, cmap.length)
                ?: throw InvalidFont(ClockFontError.MISSING_GLYPHS, "no Unicode cmap")
            val cmapEnd = cmap.offset + cmap.length

            val result = HashMap<Char, Int>()
            for (ch in "0123456789:") {
                val gid = SfntCmap.glyphFor(bytes, subtable, cmapEnd, ch.code, numGlyphs)
                    ?: throw InvalidFont(ClockFontError.MISSING_GLYPHS, "missing '$ch'")
                result[ch] = gid
            }
            result['.'] = SfntCmap.glyphFor(bytes, subtable, cmapEnd, '.'.code, numGlyphs) ?: -1
            if (result['.'] == -1) warnings += "missing period glyph"
            return result
        }

        private fun validateFvar() {
            val fvar = table("fvar")
            if (fvar.length < 16) throw InvalidFont(detail = "fvar truncated")
            val axesOffset = buf.u16(fvar.offset + 4)
            val axisCount = buf.u16(fvar.offset + 8)
            val axisSize = buf.u16(fvar.offset + 10)
            if (axisCount !in 1..MAX_AXES || axisSize < 20) {
                throw InvalidFont(detail = "fvar axes=$axisCount size=$axisSize")
            }
            val axesEnd = fvar.offset.toLong() + axesOffset + axisCount.toLong() * axisSize
            if (axesOffset < 16 || axesEnd > fvar.offset + fvar.length) {
                throw InvalidFont(detail = "fvar axis array out of bounds")
            }
            val parsed = ArrayList<Axis>(axisCount)
            for (i in 0 until axisCount) {
                val record = fvar.offset + axesOffset + i * axisSize
                val tag = tagAt(record)
                val min = fixedAt(record + 4)
                val default = fixedAt(record + 8)
                val max = fixedAt(record + 12)
                if (!min.isFinite() || !default.isFinite() || !max.isFinite() || min > default || default > max) {
                    throw InvalidFont(detail = "fvar axis $tag invalid")
                }
                if (parsed.any { it.tag == tag }) throw InvalidFont(detail = "duplicate axis $tag")
                parsed += Axis(tag, min, default, max)
            }
            if (parsed.none { it.tag == "wght" }) {
                throw InvalidFont(ClockFontError.WEIGHT_RANGE, "missing wght")
            }
            if (parsed.none { it.min < it.max }) {
                throw InvalidFont(ClockFontError.NO_VARIATION, "no varying axis")
            }
            axes = parsed
            wghtAxisIndex = parsed.indexOfFirst { it.tag == "wght" }
        }

        private fun validateGvar(): Boolean {
            val gvar = table("gvar")
            if (gvar.length < 20) throw InvalidFont(detail = "gvar truncated")
            if (buf.u32(gvar.offset) != 0x00010000L) {
                throw InvalidFont(detail = "gvar version")
            }
            val axisCount = buf.u16(gvar.offset + 4)
            val sharedTupleCount = buf.u16(gvar.offset + 6)
            val sharedTuplesOffset = buf.u32(gvar.offset + 8)
            val glyphCount = buf.u16(gvar.offset + 12)
            val flags = buf.u16(gvar.offset + 14)
            val glyphDataOffset = buf.u32(gvar.offset + 16)
            if (axisCount != axes.size || glyphCount != numGlyphs) {
                throw InvalidFont(detail = "gvar axis/glyph count mismatch")
            }
            val sharedBytes = sharedTupleCount.toLong() * axisCount * 2L
            if (sharedTuplesOffset + sharedBytes > gvar.length) {
                throw InvalidFont(detail = "gvar shared tuples")
            }
            if (glyphDataOffset > gvar.length) {
                throw InvalidFont(detail = "gvar glyph data offset")
            }
            val entrySize = if (flags and 1 != 0) 4 else 2
            val offsetsStart = 20
            val offsetsBytes = (numGlyphs + 1).toLong() * entrySize
            if (offsetsStart + offsetsBytes > gvar.length) {
                throw InvalidFont(detail = "gvar offsets truncated")
            }
            var previous = 0L
            for (i in 0..numGlyphs) {
                val pos = gvar.offset + offsetsStart + i * entrySize
                val raw = if (entrySize == 2) buf.u16(pos).toLong() else buf.u32(pos)
                val value = if (entrySize == 2) raw * 2 else raw
                if (value < previous || value > gvar.length - glyphDataOffset) {
                    throw InvalidFont(detail = "gvar glyph offset invalid")
                }
                previous = value
            }
            val weightVaries = if (wghtAxisIndex >= 0) {
                detectWeightDeltas(
                    gvar = gvar,
                    axisCount = axisCount,
                    sharedTupleCount = sharedTupleCount,
                    sharedTuplesOffset = sharedTuplesOffset,
                    glyphDataOffset = glyphDataOffset,
                    offsetsStart = offsetsStart,
                    entrySize = entrySize
                )
            } else {
                false
            }
            if (!weightVaries) warnings += "wght axis has no outline deltas"
            return weightVaries
        }

        private fun glyphVariationOffset(
            gvarOffset: Int,
            offsetsStart: Int,
            entrySize: Int,
            index: Int
        ): Long {
            val pos = gvarOffset + offsetsStart + index * entrySize
            val raw = if (entrySize == 2) buf.u16(pos).toLong() else buf.u32(pos)
            return if (entrySize == 2) raw * 2 else raw
        }

        private fun detectWeightDeltas(
            gvar: Table,
            axisCount: Int,
            sharedTupleCount: Int,
            sharedTuplesOffset: Long,
            glyphDataOffset: Long,
            offsetsStart: Int,
            entrySize: Int
        ): Boolean {
            val base = gvar.offset
            val tableEnd = base + gvar.length
            val sharedTuplesStart = base.toLong() + sharedTuplesOffset
            val tableEndLong = tableEnd.toLong()
            var weightVaries = false

            for (glyphIndex in 0 until numGlyphs) {
                if (glyphIndex !in clockGlyphIds) continue
                val startRel = glyphVariationOffset(base, offsetsStart, entrySize, glyphIndex)
                val endRel = glyphVariationOffset(base, offsetsStart, entrySize, glyphIndex + 1)
                if (startRel == endRel) continue
                val glyphStartLong = base.toLong() + glyphDataOffset + startRel
                val glyphEndLong = base.toLong() + glyphDataOffset + endRel
                if (glyphEndLong > tableEndLong) throw InvalidFont(detail = "gvar glyph range")
                val glyphStart = glyphStartLong.toInt()
                val glyphEnd = glyphEndLong.toInt()
                if (glyphEnd - glyphStart < 4) throw InvalidFont(detail = "gvar glyph header truncated")

                val tupleCountWord = buf.u16(glyphStart)
                val tupleCount = tupleCountWord and 0x0FFF
                if (tupleCount == 0) continue
                val sharedPoints = (tupleCountWord and 0x8000) != 0
                val dataOffset = buf.u16(glyphStart + 2)
                var headerPos = glyphStart + 4
                var dataPos = glyphStart + dataOffset
                if (dataPos > glyphEnd) throw InvalidFont(detail = "gvar data offset invalid")
                if (sharedPoints) dataPos = skipPackedPoints(dataPos, glyphEnd)

                for (i in 0 until tupleCount) {
                    if (headerPos + 4 > glyphEnd) throw InvalidFont(detail = "gvar tuple header truncated")
                    val dataSize = buf.u16(headerPos)
                    val tupleIndex = buf.u16(headerPos + 2)
                    headerPos += 4
                    val embeddedPeak = (tupleIndex and 0x8000) != 0
                    val intermediate = (tupleIndex and 0x4000) != 0
                    val privatePoints = (tupleIndex and 0x2000) != 0

                    val peakWght: Int
                    if (embeddedPeak) {
                        if (headerPos + axisCount * 2 > glyphEnd) {
                            throw InvalidFont(detail = "gvar peak tuple truncated")
                        }
                        peakWght = buf.i16(headerPos + wghtAxisIndex * 2)
                        headerPos += axisCount * 2
                    } else {
                        val sharedIndex = tupleIndex and 0x0FFF
                        if (sharedIndex >= sharedTupleCount) {
                            throw InvalidFont(detail = "gvar shared tuple index invalid")
                        }
                        val pos = sharedTuplesStart + sharedIndex.toLong() * axisCount * 2 +
                            wghtAxisIndex * 2
                        if (pos < base || pos + 2 > tableEndLong) {
                            throw InvalidFont(detail = "gvar shared tuple out of range")
                        }
                        peakWght = buf.i16(pos.toInt())
                    }
                    if (intermediate) {
                        if (headerPos + axisCount * 4 > glyphEnd) {
                            throw InvalidFont(detail = "gvar intermediate tuple truncated")
                        }
                        headerPos += axisCount * 4
                    }

                    val sliceEnd = dataPos + dataSize
                    if (sliceEnd > glyphEnd) throw InvalidFont(detail = "gvar tuple data truncated")
                    if (!weightVaries && peakWght != 0) {
                        var deltaPos = dataPos
                        if (privatePoints) deltaPos = skipPackedPoints(deltaPos, sliceEnd)
                        if (scanDeltasNonZero(deltaPos, sliceEnd)) {
                            weightVaries = true
                        }
                    }
                    dataPos = sliceEnd
                }
                if (weightVaries) break
            }
            return weightVaries
        }

        private fun skipPackedPoints(start: Int, limit: Int): Int {
            var pos = start
            if (pos >= limit) throw InvalidFont(detail = "gvar point numbers truncated")
            val first = buf.get(pos).toInt() and 0xFF
            pos++
            val pointCount: Int
            if ((first and 0x80) != 0) {
                if (pos >= limit) throw InvalidFont(detail = "gvar point numbers truncated")
                pointCount = ((first and 0x7F) shl 8) or (buf.get(pos).toInt() and 0xFF)
                pos++
            } else {
                pointCount = first
            }
            if (pointCount == 0) return pos
            var read = 0
            while (read < pointCount) {
                if (pos >= limit) throw InvalidFont(detail = "gvar packed points truncated")
                val header = buf.get(pos).toInt() and 0xFF
                pos++
                val runCount = (header and 0x7F) + 1
                val width = if ((header and 0x80) != 0) 2 else 1
                val bytes = runCount * width
                if (pos + bytes > limit) throw InvalidFont(detail = "gvar packed points truncated")
                pos += bytes
                read += runCount
            }
            return pos
        }

        private fun scanDeltasNonZero(start: Int, limit: Int): Boolean {
            var pos = start
            while (pos < limit) {
                val header = buf.get(pos).toInt() and 0xFF
                pos++
                val runCount = (header and 0x3F) + 1
                when (header and 0xC0) {
                    0x80 -> Unit
                    0xC0 -> {
                        val bytes = runCount * 4
                        if (pos + bytes > limit) throw InvalidFont(detail = "gvar delta run truncated")
                        for (i in 0 until bytes) {
                            if (buf.get(pos + i).toInt() != 0) return true
                        }
                        pos += bytes
                    }
                    0x40 -> {
                        val bytes = runCount * 2
                        if (pos + bytes > limit) throw InvalidFont(detail = "gvar delta run truncated")
                        for (i in 0 until bytes) {
                            if (buf.get(pos + i).toInt() != 0) return true
                        }
                        pos += bytes
                    }
                    else -> {
                        val bytes = runCount
                        if (pos + bytes > limit) throw InvalidFont(detail = "gvar delta run truncated")
                        for (i in 0 until bytes) {
                            if (buf.get(pos + i).toInt() != 0) return true
                        }
                        pos += bytes
                    }
                }
            }
            return false
        }

        private fun validateOs2() {
            val os2 = tables["OS/2"] ?: return
            if (os2.length < 78) {
                warnings += "OS/2 truncated"
                return
            }
            val weightClass = buf.u16(os2.offset + 4)
            if (weightClass !in 1..1000) warnings += "OS/2 weightClass=$weightClass"
        }

        private fun validateHmtxDigits(glyphIds: Map<Char, Int>): Boolean {
            val hmtx = table("hmtx")
            val advances = ArrayList<Int>(10)
            for (ch in "0123456789") {
                val gid = glyphIds[ch] ?: return false
                val advance = if (gid < numberOfHMetrics) {
                    buf.u16(hmtx.offset + gid * 4)
                } else {
                    buf.u16(hmtx.offset + (numberOfHMetrics - 1) * 4)
                }
                advances += advance
            }
            val equal = advances.all { it == advances.first() }
            if (!equal) warnings += "digits are not equal-width by default; relying on tnum"
            return equal
        }

        private fun readDisplayName(): String? {
            val name = tables["name"] ?: return null
            if (name.length < 6) return null
            val count = buf.u16(name.offset + 2)
            val stringOffset = buf.u16(name.offset + 4)
            var best: String? = null
            for (i in 0 until count) {
                val record = name.offset + 6 + i * 12
                if (record + 12 > name.offset + name.length) break
                val platform = buf.u16(record)
                val encoding = buf.u16(record + 2)
                val nameId = buf.u16(record + 6)
                val length = buf.u16(record + 8)
                val offset = buf.u16(record + 10)
                if (nameId != 1 && nameId != 4) continue
                val start = name.offset + stringOffset + offset
                if (start < 0 || start + length > name.offset + name.length) continue
                val value = decodeName(start, length, platform, encoding) ?: continue
                val cleaned = value.filter { it.code in 0x20..0x7E || it.code in 0xA0..0xFFEF }
                    .trim()
                    .take(MAX_NAME_LENGTH)
                if (cleaned.isNotBlank()) {
                    if (nameId == 1) return cleaned
                    if (best == null) best = cleaned
                }
            }
            return best
        }

        private fun decodeName(offset: Int, length: Int, platform: Int, encoding: Int): String? {
            if (length <= 0) return null
            return runCatching {
                val bytes = ByteArray(length) { buf.get(offset + it) }
                when {
                    platform == 0 || platform == 3 && encoding in 0..1 || encoding == 10 -> {
                        val text = String(bytes, Charsets.UTF_16BE)
                        text
                    }
                    else -> String(bytes, Charsets.UTF_8)
                }
            }.getOrNull()
        }

        private fun table(tag: String): Table {
            val table = tables[tag] ?: throw InvalidFont(ClockFontError.NO_VARIATION, "missing $tag")
            return table
        }

        private fun tagAt(offset: Int): String {
            if (offset + 4 > bytes.size) throw InvalidFont(detail = "tag out of bounds")
            return buildString(4) {
                for (i in 0 until 4) append((buf.get(offset + i).toInt() and 0xFF).toChar())
            }
        }

        private fun fixedAt(offset: Int): Float = buf.intAt(offset) / 65536f

        private fun ByteBuffer.intAt(offset: Int): Int {
            if (offset < 0 || offset + 4 > limit()) {
                throw InvalidFont(detail = "read out of bounds")
            }
            return getInt(offset)
        }

        private fun ByteBuffer.u16(offset: Int): Int {
            if (offset < 0 || offset + 2 > limit()) {
                throw InvalidFont(detail = "read out of bounds")
            }
            return getShort(offset).toInt() and 0xFFFF
        }

        private fun ByteBuffer.i16(offset: Int): Int {
            if (offset < 0 || offset + 2 > limit()) {
                throw InvalidFont(detail = "read out of bounds")
            }
            return getShort(offset).toInt()
        }

        private fun ByteBuffer.u32(offset: Int): Long {
            if (offset < 0 || offset + 4 > limit()) {
                throw InvalidFont(detail = "read out of bounds")
            }
            return getInt(offset).toLong() and 0xFFFFFFFFL
        }
    }
}
