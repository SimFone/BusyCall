package com.busycall.app

import com.busycall.app.blocking.SpamList
import com.busycall.app.blocking.SpamListJob
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException

/** The list of reported numbers. The sample file comes from tools/spam-list/build.py's own test. */
class SpamListTest {

    @get:Rule val folder = TemporaryFolder()

    private val today = 20_000L
    private val file by lazy { File(folder.root, "spam_list") }
    private val list by lazy { SpamList(file) }

    private fun bytes(vararg numbers: Long, day: Long = today, count: Int = numbers.size): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).apply {
            writeBytes("BCSPAM1\n")
            writeInt(day.toInt())
            writeInt(count)
            numbers.forEach { n -> writeByte((n shr 32).toInt()); writeInt(n.toInt()) }
        }
        return out.toByteArray()
    }

    @Test fun `finds every number on the list and no other`() {
        val numbers = longArrayOf(2015550001, 2015550003, 4295550100, 7185550000, 9895559999)
        list.install(bytes(*numbers).inputStream())
        for (n in numbers) {
            assertTrue(list.contains("$n", today))
            assertFalse(list.contains("${n + 1}", today))
            assertFalse(list.contains("${n - 1}", today))
        }
        for (key in listOf("", "104", "anonymous", "0000000000", "442071234567")) assertFalse(list.contains(key, today))
    }

    @Test fun `an old, missing or empty list blocks nobody`() {
        assertFalse(list.contains("2015550001", today))
        list.install(bytes(2015550001).inputStream())
        assertTrue(list.contains("2015550001", today + SpamList.MAX_AGE_DAYS))
        assertFalse(list.contains("2015550001", today + SpamList.MAX_AGE_DAYS + 1))
        list.install(bytes().inputStream())
        assertFalse(list.contains("2015550001", today))
        file.writeBytes(byteArrayOf(1, 2, 3))
        assertFalse(list.contains("2015550001", today))
    }

    @Test fun `a bad download keeps the old list`() {
        list.install(bytes(2015550001).inputStream())
        val good = bytes(2015550003, 2015550005)
        val bad = listOf(
            "<html>Not found</html>".toByteArray(),
            ByteArray(0),
            good.copyOf(good.size - 1),
            good + 0,
            bytes(2015550005, 2015550003),
            bytes(2015550003, 2015550003),
            bytes(911),
            bytes(2015550003, count = -1),
            bytes(2015550003, count = Int.MAX_VALUE),
        )
        for (b in bad) assertThrows(IOException::class.java) { list.install(b.inputStream()) }
        assertTrue(list.contains("2015550001", today))
        assertTrue(folder.root.list()!!.contentEquals(arrayOf("spam_list")))
    }

    @Test fun `reads what the build tool writes`() {
        // python tools/spam-list/build.py --self-test prints this file.
        val hex = "42435350414d310a00004e2000000002" + "0078237bf1" + "00abfd2e54"
        list.install(hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray().inputStream())
        assertTrue(list.contains("2015591409", today))
        assertTrue(list.contains("2885496404", today))
    }

    @Test fun `downloads daily on Wi-Fi and weekly on mobile data`() {
        val hour = 3_600_000L
        val now = 1_700_000_000_000L
        assertTrue(SpamListJob.isDue(0, now, metered = true))
        assertFalse(SpamListJob.isDue(now - 11 * hour, now, metered = false))
        assertTrue(SpamListJob.isDue(now - 13 * hour, now, metered = false))
        assertFalse(SpamListJob.isDue(now - 6 * 24 * hour, now, metered = true))
        assertTrue(SpamListJob.isDue(now - 7 * 24 * hour, now, metered = true))
        assertTrue(SpamListJob.isDue(now + hour, now, metered = true)) // the clock was set back
    }
}
