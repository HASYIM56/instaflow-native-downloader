package com.instaflow.hasyim56

import android.content.Context
import android.content.pm.ApplicationInfo
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56InstaloaderBridge
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56InstaloaderPythonBridge
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56LocalMediaEngine
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56PythonBridge
import com.instaflow.hasyim56.domain.model.AppResult
import com.instaflow.hasyim56.domain.model.MediaType
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class Hasyim56InstaloaderBridgeTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setup() {
        context = mockk(relaxed = true)
        every { context.applicationContext } returns context
        every { context.filesDir } returns tempFolder.root
        every { context.applicationInfo } returns ApplicationInfo().apply {
            nativeLibraryDir = tempFolder.root.absolutePath
        }
    }

    @Test
    fun `validates official Instagram shortcode URLs and rejects unsafe inputs`() {
        assertTrue(Hasyim56InstaloaderBridge.isValidInstagramShortcodeUrl("https://www.instagram.com/p/C8xYzDemo01/"))
        assertTrue(Hasyim56InstaloaderBridge.isValidInstagramShortcodeUrl("https://instagram.com/creator_name/p/AbCdEf12/?img_index=2"))
        assertTrue(Hasyim56InstaloaderBridge.isValidInstagramShortcodeUrl("https://m.instagram.com/reel/ShortCode99/"))

        assertFalse(Hasyim56InstaloaderBridge.isValidInstagramShortcodeUrl(""))
        assertFalse(Hasyim56InstaloaderBridge.isValidInstagramShortcodeUrl("http://www.instagram.com/p/AbCdEf12/"))
        assertFalse(Hasyim56InstaloaderBridge.isValidInstagramShortcodeUrl("https://evil.example.com/p/AbCdEf12/"))
        assertFalse(Hasyim56InstaloaderBridge.isValidInstagramShortcodeUrl("https://www.instagram.com/p/../etc/passwd"))
    }

    @Test
    fun `resolves image video audio caption and metadata MIME types accurately`() {
        assertEquals("image/jpeg", Hasyim56InstaloaderBridge.resolveMimeType("C8xYz.jpg"))
        assertEquals("image/png", Hasyim56InstaloaderBridge.resolveMimeType("C8xYz_02.png"))
        assertEquals("image/webp", Hasyim56InstaloaderBridge.resolveMimeType("C8xYz_03.webp"))
        assertEquals("video/mp4", Hasyim56InstaloaderBridge.resolveMimeType("C8xYz_04.mp4"))
        assertEquals("video/quicktime", Hasyim56InstaloaderBridge.resolveMimeType("C8xYz_05.mov"))
        assertEquals("video/webm", Hasyim56InstaloaderBridge.resolveMimeType("C8xYz_06.webm"))
        assertEquals("audio/mp4", Hasyim56InstaloaderBridge.resolveMimeType("C8xYz_07.m4a"))
        assertEquals("text/plain", Hasyim56InstaloaderBridge.resolveMimeType("C8xYz_caption.txt"))
        assertEquals("application/json", Hasyim56InstaloaderBridge.resolveMimeType("C8xYz_metadata.json"))
    }

    @Test
    fun `routes single image and image carousel to instaloader while keeping reels and youtube on ytdlp`() = runTest {
        val instaloaderCalls = mutableListOf<String>()
        val ytdlpCalls = mutableListOf<String>()

        val fakeInstaloader = object : Hasyim56InstaloaderPythonBridge {
            override var isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true
            override fun callInstaloader(methodName: String, vararg args: Any?): String {
                instaloaderCalls.add(methodName)
                val url = args[0].toString()
                return when {
                    url.contains("ImgPost01") -> """
                        {"ok":true,"postId":"ImgPost01","normalizedUrl":"$url","typename":"GraphImage","recommendedEngine":"instaloader","isCarousel":false,"isMixedMedia":false,"isVideoOnly":false,"imageCount":1,"videoCount":0,"authorHandle":"@demo","authorName":"Demo","caption":"Single photo","thumbnailUrl":"https://scontent.cdninstagram.com/a.jpg","items":[{"index":1,"isVideo":false,"extension":"jpg","displayUrl":"https://scontent.cdninstagram.com/a.jpg"}]}
                    """.trimIndent()
                    url.contains("VidPost01") -> """
                        {"ok":true,"postId":"VidPost01","normalizedUrl":"$url","typename":"GraphVideo","recommendedEngine":"ytdlp","isCarousel":false,"isMixedMedia":false,"isVideoOnly":true,"imageCount":0,"videoCount":1,"items":[{"index":1,"isVideo":true,"extension":"jpg","displayUrl":"https://scontent.cdninstagram.com/t.jpg"}]}
                    """.trimIndent()
                    else -> """
                        {"ok":true,"postId":"CarPost01","normalizedUrl":"$url","typename":"GraphSidecar","recommendedEngine":"instaloader_hybrid","isCarousel":true,"isMixedMedia":true,"isVideoOnly":false,"imageCount":1,"videoCount":1,"authorHandle":"@demo","authorName":"Demo","caption":"Mixed","thumbnailUrl":"https://scontent.cdninstagram.com/1.jpg","items":[{"index":1,"isVideo":false,"extension":"jpg","displayUrl":"https://scontent.cdninstagram.com/1.jpg"},{"index":2,"isVideo":true,"extension":"jpg","displayUrl":"https://scontent.cdninstagram.com/2.jpg"}]}
                    """.trimIndent()
                }
            }
        }

        val fakeYtDlp = object : Hasyim56PythonBridge {
            override var isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true
            override fun callEngine(methodName: String, vararg args: Any?): String {
                ytdlpCalls.add("${methodName}:${args[0]}")
                return """
                    {"ok":true,"postId":"VideoOk","normalizedUrl":"${args[0]}","mediaType":"REEL","authorHandle":"@v","authorName":"V","caption":"Video","durationSec":5.0,"sourceMode":"embedded_ytdlp_chaquopy","requiresAuth":false,"formats":[{"id":"hd_1080p","label":"1080p MP4","container":"mp4","resolution":"1080x1920","codec":"avc1","sizeBytes":1024,"hasAudio":true,"isAudioOnly":false}]}
                """.trimIndent()
            }
        }

        val engine = Hasyim56LocalMediaEngine(
            appContext = context,
            pythonBridge = fakeYtDlp,
            instaloaderBridge = fakeInstaloader
        )

        val imgRes = engine.inspectMedia("https://www.instagram.com/p/ImgPost01/")
        assertTrue(imgRes is AppResult.Success)
        val imgMeta = (imgRes as AppResult.Success).data
        assertEquals(MediaType.POST, imgMeta.mediaType)
        assertEquals("original_image", imgMeta.formats.first().id)
        assertEquals("InstaFlow_Images", imgMeta.targetFolder)
        assertEquals(0, ytdlpCalls.size)

        val mixRes = engine.inspectMedia("https://www.instagram.com/p/CarPost01/")
        assertTrue(mixRes is AppResult.Success)
        val mixMeta = (mixRes as AppResult.Success).data
        assertEquals(MediaType.CAROUSEL, mixMeta.mediaType)
        assertEquals("carousel_all", mixMeta.formats.first().id)
        assertEquals(0, ytdlpCalls.size)

        val vidPostRes = engine.inspectMedia("https://www.instagram.com/p/VidPost01/")
        assertTrue(vidPostRes is AppResult.Success)
        assertEquals(1, ytdlpCalls.size)

        val reelCountBefore = instaloaderCalls.size
        val reelRes = engine.inspectMedia("https://www.instagram.com/reel/ReelOk01/")
        assertTrue(reelRes is AppResult.Success)
        assertEquals(reelCountBefore, instaloaderCalls.size)

        val ytRes = engine.inspectMedia("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertTrue(ytRes is AppResult.Success)
        assertEquals(reelCountBefore, instaloaderCalls.size)
    }

    @Test
    fun `mixed media carousel download returns ordered primary and additional files with skipVideos false`() = runTest {
        val slide1 = File(tempFolder.root, "Mix01_01.jpg").apply { writeBytes(ByteArray(128) { 1 }) }
        val slide2 = File(tempFolder.root, "Mix01_02.mp4").apply { writeBytes(ByteArray(256) { 2 }) }
        var capturedOptions = ""

        val fakeInstaloader = object : Hasyim56InstaloaderPythonBridge {
            override var isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true
            override fun callInstaloader(methodName: String, vararg args: Any?): String {
                assertEquals("download_images_hasyim56", methodName)
                capturedOptions = args[3].toString()
                return """
                    {"ok":true,"targetFolder":"InstaFlow_Images","files":[
                      {"index":2,"fileName":"Mix01_02.mp4","filePath":"${slide2.absolutePath}","kind":"video","sizeBytes":256},
                      {"index":1,"fileName":"Mix01_01.jpg","filePath":"${slide1.absolutePath}","kind":"image","sizeBytes":128}
                    ]}
                """.trimIndent()
            }
        }
        val fakeYtDlp = object : Hasyim56PythonBridge {
            override var isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true
            override fun callEngine(methodName: String, vararg args: Any?): String =
                """{"ok":false,"errorCode":"SHOULD_NOT_CALL","message":"yt-dlp should not be called"}"""
        }

        val engine = Hasyim56LocalMediaEngine(
            appContext = context,
            pythonBridge = fakeYtDlp,
            instaloaderBridge = fakeInstaloader
        )

        val res = engine.downloadMedia(
            jobId = "mix_job_1",
            normalizedUrl = "https://www.instagram.com/p/Mix01/",
            formatId = Hasyim56LocalMediaEngine.FORMAT_CAROUSEL_ALL
        )
        assertTrue(res.isSuccess)
        assertTrue(capturedOptions.contains("\"skipVideos\":false"))
        val output = res.getOrThrow()
        assertEquals("Mix01_01.jpg", output.fileName)
        assertEquals("jpg", output.container)
        assertEquals(1, output.additionalFiles.size)
        assertEquals("Mix01_02.mp4", output.additionalFiles.first().fileName)
        assertEquals("video", output.additionalFiles.first().kind)
        assertEquals(384L, output.sizeBytes)
    }

    @Test
    fun `instaloader terminal errors short-circuit while transient timeout falls back to ytdlp`() = runTest {
        var ytdlpCalls = 0
        val fakeInstaloader = object : Hasyim56InstaloaderPythonBridge {
            override var isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true
            override fun callInstaloader(methodName: String, vararg args: Any?): String {
                val url = args[0].toString()
                return if (url.contains("Private01")) {
                    """{"ok":false,"errorCode":"ACCESS_DENIED","message":"Private post","retryable":false}"""
                } else {
                    """{"ok":false,"errorCode":"TIMEOUT","message":"Connection to Instagram timed out","retryable":true}"""
                }
            }
        }
        val fakeYtDlp = object : Hasyim56PythonBridge {
            override var isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true
            override fun callEngine(methodName: String, vararg args: Any?): String {
                ytdlpCalls += 1
                return """
                    {"ok":true,"postId":"Timeout01","normalizedUrl":"${args[0]}","mediaType":"POST","authorHandle":"@ok","authorName":"Ok","caption":"Fallback OK","durationSec":5.0,"sourceMode":"embedded_ytdlp_chaquopy","requiresAuth":false,"formats":[{"id":"hd_1080p","label":"1080p MP4","container":"mp4","resolution":"1080x1920","codec":"avc1","sizeBytes":1024,"hasAudio":true,"isAudioOnly":false}]}
                """.trimIndent()
            }
        }

        val engine = Hasyim56LocalMediaEngine(
            appContext = context,
            pythonBridge = fakeYtDlp,
            instaloaderBridge = fakeInstaloader
        )

        val denied = engine.inspectMedia("https://www.instagram.com/p/Private01/")
        assertTrue(denied is AppResult.Error)
        assertEquals("ACCESS_DENIED", (denied as AppResult.Error).code)
        assertFalse(denied.retryable)
        assertEquals(0, ytdlpCalls)

        val fallback = engine.inspectMedia("https://www.instagram.com/p/Timeout01/")
        assertTrue(fallback is AppResult.Success)
        assertEquals(1, ytdlpCalls)
    }
}
