package com.busycall.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * AGENTS §9: text at least 7:1 on the page and the bars (guide §4), in both themes: the light
 * palette (values/bc_colors.xml, the default) and the dark one (values-night/bc_colors.xml).
 */
class PaletteTest {

    private fun colors(folder: String): Map<String, Int>? {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            for (path in listOf("src/main/res/$folder/bc_colors.xml", "app/src/main/res/$folder/bc_colors.xml")) {
                val f = File(dir, path)
                if (f.isFile) {
                    return Regex("<color name=\"(\\w+)\">#([0-9A-Fa-f]{8})</color>").findAll(f.readText())
                        .associate { it.groupValues[1] to it.groupValues[2].toLong(16).toInt() }
                }
            }
            dir = dir.parentFile
        }
        return null
    }

    private fun luminance(argb: Int): Double {
        fun ch(v: Int): Double {
            val c = v / 255.0
            return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * ch(argb shr 16 and 0xFF) + 0.7152 * ch(argb shr 8 and 0xFF) + 0.0722 * ch(argb and 0xFF)
    }

    private fun contrast(a: Int, b: Int): Double {
        val l1 = luminance(a)
        val l2 = luminance(b)
        return (maxOf(l1, l2) + 0.05) / (minOf(l1, l2) + 0.05)
    }

    private fun check(folder: String) {
        val c = colors(folder)
        assumeTrue("$folder/bc_colors.xml not found from the working directory", c != null)
        val map = c!!
        fun ratio(fg: String, bg: String) = contrast(map.getValue(fg), map.getValue(bg))
        for (bg in listOf("bc_background", "bc_bar")) {
            for (fg in listOf("bc_text", "bc_text_on_bar", "bc_text_muted", "bc_text_time", "bc_accent",
                "bc_accent_soft", "bc_footer_hint", "bc_text_alert")) {
                val r = ratio(fg, bg)
                assertTrue("$folder: $fg on $bg is %.1f:1".format(r), r >= 7.0)
            }
        }
        // Body text on dialogs and on a focused row.
        for (bg in listOf("bc_surface", "bc_surface_dialog", "bc_focus_tint")) {
            val r = ratio("bc_text", bg)
            assertTrue("$folder: bc_text on $bg is %.1f:1".format(r), r >= 7.0)
        }
        // White labels on the green and red buttons; the lit petal's label.
        assertTrue("$folder: on Call", ratio("bc_text_on_color", "bc_call") >= 4.5)
        assertTrue("$folder: on End", ratio("bc_text_on_color", "bc_end") >= 4.5)
        assertTrue("$folder: lit petal", ratio("bc_text_on_accent", "bc_accent_soft") >= 7.0)
        // The focus ring stands out from the page.
        assertTrue("$folder: focus ring", ratio("bc_focus_ring", "bc_background") >= 3.0)
    }

    @Test fun `light theme keeps 7 to 1`() = check("values")

    @Test fun `dark theme keeps 7 to 1`() = check("values-night")

    @Test fun `both themes define the same colours`() {
        val light = colors("values")
        val dark = colors("values-night")
        assumeTrue(light != null && dark != null)
        assertEquals(light!!.keys, dark!!.keys)
    }
}
