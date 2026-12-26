package com.busycall.app.blocking

import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * Numbers reported to the US Federal Trade Commission more than once in the last 90 days, looked
 * up on the phone: no caller is ever sent anywhere. Built daily by `tools/spam-list/build.py`.
 *
 * The file: `BCSPAM1\n`, the day the reports end (int, days since 1970), the count (int), then
 * that many 10-digit numbers, 5 bytes each, ascending; all big-endian. [contains] searches the
 * file itself (about 17 short reads), so the list takes no memory.
 */
class SpamList(private val file: File) {

    /** False on any problem: a broken list must never block a call. */
    fun contains(key: String, today: Long): Boolean {
        val wanted = numberOf(key) ?: return false
        return try {
            RandomAccessFile(file, "r").use { f ->
                val header = ByteArray(HEADER_BYTES).also { f.readFully(it) }
                val (day, count) = parseHeader(header)
                // Numbers change hands: an old list would block the wrong people.
                if (today - day > MAX_AGE_DAYS || f.length() != sizeOf(count)) return false
                var low = 0
                var high = count - 1
                while (low <= high) {
                    val middle = (low + high) ushr 1
                    f.seek(sizeOf(middle))
                    val found = readNumber(f::readUnsignedByte)
                    when {
                        found == wanted -> return true
                        found < wanted -> low = middle + 1
                        else -> high = middle - 1
                    }
                }
                false
            }
        } catch (e: IOException) {
            false
        }
    }

    /** Replaces the list with [input] if it is whole and valid; throws, keeping the old one, if not. */
    @Throws(IOException::class)
    fun install(input: InputStream) {
        val part = File(file.path + ".part")
        try {
            part.outputStream().buffered().use { out ->
                val buffer = ByteArray(8192)
                var total = 0L
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > sizeOf(MAX_COUNT)) throw IOException("Spam list too large")
                    out.write(buffer, 0, n)
                }
            }
            validate(part)
            if (!part.renameTo(file)) throw IOException("Spam list not saved")
        } finally {
            part.delete()
        }
    }

    fun delete() {
        file.delete()
    }

    private fun validate(part: File) {
        DataInputStream(part.inputStream().buffered()).use { f ->
            val header = ByteArray(HEADER_BYTES).also { f.readFully(it) }
            val (_, count) = parseHeader(header)
            if (part.length() != sizeOf(count)) throw IOException("Spam list cut short")
            var last = MIN_NUMBER - 1
            repeat(count) {
                val number = readNumber(f::readUnsignedByte)
                if (number <= last || number > MAX_NUMBER) throw IOException("Spam list not in order")
                last = number
            }
        }
    }

    companion object {
        private val MAGIC = "BCSPAM1\n".toByteArray(Charsets.US_ASCII)
        private const val HEADER_BYTES = 16
        private const val NUMBER_BYTES = 5
        private const val MIN_NUMBER = 2_000_000_000L
        private const val MAX_NUMBER = 9_999_999_999L
        const val MAX_COUNT = 400_000
        const val MAX_AGE_DAYS = 45L

        /** File length with [count] numbers, which is also where number [count] starts. */
        private fun sizeOf(count: Int): Long = HEADER_BYTES + count.toLong() * NUMBER_BYTES

        /** [key] (a `CallFilter.keyOf`) as a North American number, or null if it isn't one. */
        private fun numberOf(key: String): Long? =
            key.takeIf { it.length == 10 && it.all { c -> c in '0'..'9' } }?.toLong()?.takeIf { it >= MIN_NUMBER }

        private fun parseHeader(header: ByteArray): Pair<Int, Int> {
            if (MAGIC.indices.any { header[it] != MAGIC[it] }) throw IOException("Not a spam list")
            var at = MAGIC.size
            fun int(): Int { var v = 0; repeat(4) { v = (v shl 8) or (header[at++].toInt() and 0xFF) }; return v }
            val day = int()
            val count = int()
            if (count !in 0..MAX_COUNT) throw IOException("Spam list too large")
            return day to count
        }

        private inline fun readNumber(byte: () -> Int): Long {
            var v = 0L
            repeat(NUMBER_BYTES) { v = (v shl 8) or byte().toLong() }
            return v
        }
    }
}
