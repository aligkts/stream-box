package com.alicious.streambox.subtitles

const val MAX_SUBTITLE_BYTES: Int = 2_097_152
const val MAX_SUBTITLE_CUES: Int = 20_000

/** Strict UTF-8 (BOM stripped), then UTF-16 when a BOM is present, otherwise Windows-1254. */
fun decodeSubtitleBytes(bytes: ByteArray): String {
    if (bytes.size >= 2) {
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        if (b0 == 0xFF && b1 == 0xFE) return decodeUtf16(bytes, 2, littleEndian = true)
        if (b0 == 0xFE && b1 == 0xFF) return decodeUtf16(bytes, 2, littleEndian = false)
    }
    val hasUtf8Bom = bytes.size >= 3 &&
        bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
    val start = if (hasUtf8Bom) 3 else 0
    return try {
        bytes.decodeToString(start, bytes.size, throwOnInvalidSequence = true)
    } catch (_: CharacterCodingException) {
        decodeWindows1254(bytes)
    }
}

private fun decodeUtf16(bytes: ByteArray, offset: Int, littleEndian: Boolean): String {
    val sb = StringBuilder((bytes.size - offset) / 2)
    var i = offset
    while (i + 1 < bytes.size) {
        val a = bytes[i].toInt() and 0xFF
        val b = bytes[i + 1].toInt() and 0xFF
        sb.append(((if (littleEndian) (b shl 8) or a else (a shl 8) or b)).toChar())
        i += 2
    }
    return sb.toString()
}

private val CP1252_HIGH = intArrayOf(
    0x20AC, 0x81, 0x201A, 0x0192, 0x201E, 0x2026, 0x2020, 0x2021,
    0x02C6, 0x2030, 0x0160, 0x2039, 0x0152, 0x8D, 0x017D, 0x8F,
    0x90, 0x2018, 0x2019, 0x201C, 0x201D, 0x2022, 0x2013, 0x2014,
    0x02DC, 0x2122, 0x0161, 0x203A, 0x0153, 0x9D, 0x017E, 0x0178,
)

private fun decodeWindows1254(bytes: ByteArray): String {
    val sb = StringBuilder(bytes.size)
    for (byte in bytes) {
        val v = byte.toInt() and 0xFF
        val cp = when (v) {
            in 0x80..0x9F -> CP1252_HIGH[v - 0x80]
            0xD0 -> 0x011E
            0xDD -> 0x0130
            0xDE -> 0x015E
            0xF0 -> 0x011F
            0xFD -> 0x0131
            0xFE -> 0x015F
            else -> v
        }
        sb.append(cp.toChar())
    }
    return sb.toString()
}
