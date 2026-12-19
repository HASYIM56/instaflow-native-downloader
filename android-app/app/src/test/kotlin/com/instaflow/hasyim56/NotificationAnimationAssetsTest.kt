package com.instaflow.hasyim56

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NotificationAnimationAssetsTest {

    private fun resolveResDir(): File {
        val candidates = listOf(
            File("src/main/res"),
            File("app/src/main/res"),
            File("android-app/app/src/main/res")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate android-app/app/src/main/res from ${File(".").absolutePath}")
    }

    private fun parseAnimationList(xmlFile: File): Pair<List<String>, Int> {
        val text = xmlFile.readText()
        assertTrue("Animation list must loop continuously: ${xmlFile.path}", text.contains("android:oneshot=\"false\""))
        val itemRegex = Regex("""<item\s+android:drawable="@drawable/([^"]+)"\s+android:duration="(\d+)"\s*/>""")
        val matches = itemRegex.findAll(text).toList()
        val drawables = matches.map { it.groupValues[1] }
        val totalMs = matches.sumOf { it.groupValues[2].toInt() }
        return drawables to totalMs
    }

    @Test
    fun `drawer notification badge animation matches exact 1400ms cycle across light and night themes`() {
        val resDir = resolveResDir()
        val lightAnim = File(resDir, "drawable/h56_download_anim.xml")
        val darkAnim = File(resDir, "drawable-night/h56_download_anim.xml")

        assertTrue(lightAnim.isFile)
        assertTrue(darkAnim.isFile)

        val (lightFrames, lightDurationMs) = parseAnimationList(lightAnim)
        val (darkFrames, darkDurationMs) = parseAnimationList(darkAnim)

        assertEquals(28, lightFrames.size)
        assertEquals(28, darkFrames.size)
        assertEquals(1400, lightDurationMs)
        assertEquals(1400, darkDurationMs)

        lightFrames.forEach { name ->
            assertTrue("Missing light frame $name", File(resDir, "drawable-nodpi/$name.png").isFile)
        }
        darkFrames.forEach { name ->
            assertTrue("Missing dark frame $name", File(resDir, "drawable-nodpi/$name.png").isFile)
        }
    }

    @Test
    fun `status bar monochrome animation matches exact 1400ms cycle and provides completion icon`() {
        val resDir = resolveResDir()
        val statAnim = File(resDir, "drawable/ic_stat_h56_download_anim.xml")
        val statDone = File(resDir, "drawable/ic_stat_h56_download_done.xml")

        assertTrue(statAnim.isFile)
        assertTrue(statDone.isFile)

        val (frames, totalMs) = parseAnimationList(statAnim)
        assertEquals(20, frames.size)
        assertEquals(1400, totalMs)

        frames.forEach { name ->
            val xml = File(resDir, "drawable/$name.xml")
            assertTrue("Missing status bar frame $name", xml.isFile)
            val content = xml.readText()
            assertTrue("Frame $name must include clip-path", content.contains("<clip-path"))
            assertTrue("Frame $name must include explicit evenOdd fillType for digit 6", content.contains("android:fillType=\"evenOdd\""))
        }
    }

    @Test
    fun `custom RemoteViews layouts and theme color resources exist`() {
        val resDir = resolveResDir()
        val requiredFiles = listOf(
            "values/colors.xml",
            "values-night/colors.xml",
            "drawable/h56_notif_progress_bar.xml",
            "drawable/h56_download_done_badge.xml",
            "drawable-night/h56_download_done_badge.xml",
            "drawable-nodpi/h56_notif_done_light.png",
            "drawable-nodpi/h56_notif_done_dark.png",
            "layout/notification_h56_download.xml",
            "layout/notification_h56_download_expanded.xml",
            "layout/notification_h56_status.xml"
        )
        requiredFiles.forEach { rel ->
            assertTrue("Missing required notification resource: $rel", File(resDir, rel).isFile)
        }
    }
}
