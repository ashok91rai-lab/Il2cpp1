package com.example.engine

import java.nio.charset.StandardCharsets

/**
 * Exception thrown when an analysis operation is cancelled cooperatively.
 */
class AnalysisCancelledException(message: String = "Analysis cancelled by user.") : Exception(message)

/**
 * Structured error codes for binary and metadata parsing failures.
 */
enum class ParseErrorCode {
    INVALID_MAGIC,
    UNSUPPORTED_ENDIANNESS,
    TRUNCATED_FILE,
    UNSUPPORTED_FORMAT,
    UNSUPPORTED_VERSION,
    CORRUPT_HEADER,
    OUT_OF_BOUNDS_TABLE,
    FILE_TOO_LARGE,
    IO_ERROR,
    CANCELLED,
    UNKNOWN
}

class BinaryParseException(
    val code: ParseErrorCode,
    override val message: String,
    val detail: String? = null
) : Exception(message)

/**
 * Memory-safe, bounds-checked, overflow-safe binary reader.
 * Supports little-endian and big-endian decoding with cooperative cancellation.
 */
class BinaryReader(
    private val data: ByteArray,
    var littleEndian: Boolean = true,
    private val isCancelled: () -> Boolean = { false }
) {
    val size: Int get() = data.size

    fun checkCancelled() {
        if (isCancelled()) throw AnalysisCancelledException()
    }

    fun requireRange(offset: Long, length: Long, label: String) {
        if (offset < 0L || length < 0L || offset > data.size.toLong() || length > data.size.toLong() - offset) {
            throw BinaryParseException(
                code = ParseErrorCode.OUT_OF_BOUNDS_TABLE,
                message = "Out-of-bounds read while parsing $label.",
                detail = "offset=$offset (0x${offset.toString(16)}), length=$length, fileSize=${data.size}"
            )
        }
    }

    fun hasRange(offset: Long, length: Long): Boolean {
        return offset >= 0L && length >= 0L && offset <= data.size.toLong() && length <= data.size.toLong() - offset
    }

    fun u8(offset: Int): Int {
        requireRange(offset.toLong(), 1L, "u8")
        return data[offset].toInt() and 0xFF
    }

    fun u16(offset: Int): Int {
        requireRange(offset.toLong(), 2L, "u16")
        val b0 = data[offset].toInt() and 0xFF
        val b1 = data[offset + 1].toInt() and 0xFF
        return if (littleEndian) b0 or (b1 shl 8) else (b0 shl 8) or b1
    }

    fun i16(offset: Int): Short = u16(offset).toShort()

    fun u32(offset: Int): Long {
        requireRange(offset.toLong(), 4L, "u32")
        val b0 = data[offset].toLong() and 0xFFL
        val b1 = data[offset + 1].toLong() and 0xFFL
        val b2 = data[offset + 2].toLong() and 0xFFL
        val b3 = data[offset + 3].toLong() and 0xFFL
        return if (littleEndian) {
            b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        } else {
            (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
        }
    }

    fun i32(offset: Int): Int = u32(offset).toInt()

    fun u64(offset: Int): Long {
        requireRange(offset.toLong(), 8L, "u64")
        val lo = u32(offset)
        val hi = u32(offset + 4)
        return if (littleEndian) {
            lo or (hi shl 32)
        } else {
            (lo shl 32) or hi
        }
    }

    fun readBytes(offset: Int, length: Int, label: String = "bytes"): ByteArray {
        requireRange(offset.toLong(), length.toLong(), label)
        return data.copyOfRange(offset, offset + length)
    }

    fun readUtf8(offset: Int, length: Int, label: String = "string"): String {
        if (length == 0) return ""
        requireRange(offset.toLong(), length.toLong(), label)
        return String(data, offset, length, StandardCharsets.UTF_8)
    }

    /**
     * Reads a null-terminated UTF-8 string inside [tableOffset, tableOffset + tableSize).
     * Never reads beyond the declared table boundary.
     */
    fun readCStringBounded(tableOffset: Int, tableSize: Int, relativeIndex: Int, maxLen: Int = 512): String {
        if (relativeIndex < 0 || relativeIndex >= tableSize) return ""
        val startLong = tableOffset.toLong() + relativeIndex.toLong()
        val endBoundLong = tableOffset.toLong() + tableSize.toLong()
        if (!hasRange(tableOffset.toLong(), tableSize.toLong())) return ""
        val start = startLong.toInt()
        val endBound = minOf(endBoundLong.toInt(), data.size, start + maxLen)
        var cursor = start
        while (cursor < endBound && data[cursor] != 0.toByte()) {
            cursor++
        }
        return String(data, start, cursor - start, StandardCharsets.UTF_8)
    }

    fun startsWith(bytes: ByteArray): Boolean {
        if (data.size < bytes.size) return false
        for (i in bytes.indices) {
            if (data[i] != bytes[i]) return false
        }
        return true
    }

    /**
     * Computes Shannon entropy (0.0 .. 8.0) on a bounded sample to flag packed/encrypted inputs.
     */
    fun estimateEntropy(sampleOffset: Int = 0, maxSampleBytes: Int = 65536): Double {
        if (data.isEmpty() || sampleOffset >= data.size) return 0.0
        val count = minOf(maxSampleBytes, data.size - sampleOffset)
        if (count <= 0) return 0.0
        val freq = IntArray(256)
        for (i in sampleOffset until sampleOffset + count) {
            freq[data[i].toInt() and 0xFF]++
        }
        var entropy = 0.0
        val total = count.toDouble()
        for (f in freq) {
            if (f > 0) {
                val p = f / total
                entropy -= p * (kotlin.math.ln(p) / kotlin.math.ln(2.0))
            }
        }
        return entropy
    }
}
