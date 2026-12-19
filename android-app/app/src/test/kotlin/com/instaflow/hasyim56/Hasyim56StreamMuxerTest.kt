package com.instaflow.hasyim56

import android.content.Context
import android.content.pm.ApplicationInfo
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56LocalMediaEngine
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56MuxException
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56MuxResult
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56ProgressCallback
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56PythonBridge
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56StreamMuxBackend
import com.instaflow.hasyim56.capacitor.hasyim56.Hasyim56StreamMuxer
import com.instaflow.hasyim56.subtitle.ffmpeg.FFmpegExecutionResult
import com.instaflow.hasyim56.subtitle.ffmpeg.VideoProbeInfo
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
import java.util.concurrent.CopyOnWriteArrayList

class Hasyim56StreamMuxerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context
    private lateinit var videoFile: File
    private lateinit var audioFile: File
    private lateinit var outputFile: File

    @Before
    fun setup() {
        context = mockk(relaxed = true)
        every { context.applicationContext } returns context
        every { context.filesDir } returns tempFolder.root
        every { context.applicationInfo } returns ApplicationInfo().apply {
            nativeLibraryDir = tempFolder.root.absolutePath
        }
        videoFile = File(tempFolder.root, "stream_video.mp4").apply {
            writeBytes(ByteArray(1024) { 0x11 })
        }
        audioFile = File(tempFolder.root, "stream_audio.m4a").apply {
            writeBytes(ByteArray(512) { 0x22 })
        }
        outputFile = File(tempFolder.root, "merged_output.mp4")
    }

    private fun probeVideo(
        codec: String = "h264",
        width: Int = 1080,
        height: Int = 1920,
        durationMs: Long = 10_000L
    ) = VideoProbeInfo(
        durationMs = durationMs,
        hasVideo = true,
        videoCodec = codec,
        width = width,
        height = height,
        rotationDegrees = 0,
        hasAudio = false,
        audioCodec = null,
        bitrateBps = 2_400_000L
    )

    private fun probeAudio(
        codec: String = "aac",
        durationMs: Long = 10_000L
    ) = VideoProbeInfo(
        durationMs = durationMs,
        hasVideo = false,
        videoCodec = null,
        width = 0,
        height = 0,
        rotationDegrees = 0,
        hasAudio = true,
        audioCodec = codec
    )

    private fun probeMerged(
        hasVideo: Boolean = true,
        hasAudio: Boolean = true,
        durationMs: Long = 10_000L
    ) = VideoProbeInfo(
        durationMs = durationMs,
        hasVideo = hasVideo,
        videoCodec = if (hasVideo) "h264" else null,
        width = if (hasVideo) 1080 else 0,
        height = if (hasVideo) 1920 else 0,
        rotationDegrees = 0,
        hasAudio = hasAudio,
        audioCodec = if (hasAudio) "aac" else null
    )

    @Test
    fun `buildMuxCommandPlans orders stream copy, video copy aac, and transcode plans correctly`() {
        val muxer = Hasyim56StreamMuxer(context, mockk(relaxed = true))

        val h264AacPlans = muxer.buildMuxCommandPlans(
            videoFile, audioFile, outputFile, probeVideo("h264"), probeAudio("aac"), applyShortest = true
        )
        assertEquals(
            listOf("stream_copy", "video_copy_aac", "h264_mediacodec_aac", "libopenh264_aac"),
            h264AacPlans.map { it.label }
        )
        assertTrue(h264AacPlans.first().args.contains("-shortest"))
        assertTrue(h264AacPlans.first().args.contains("+faststart"))
        assertTrue(h264AacPlans.first().args.contains("0:v:0"))
        assertTrue(h264AacPlans.first().args.contains("1:a:0"))

        val vp9OpusPlans = muxer.buildMuxCommandPlans(
            videoFile, audioFile, outputFile, probeVideo("vp9"), probeAudio("opus"), applyShortest = false
        )
        assertEquals(
            listOf("video_copy_aac", "h264_mediacodec_aac", "libopenh264_aac"),
            vp9OpusPlans.map { it.label }
        )
        assertFalse(vp9OpusPlans.first().args.contains("-shortest"))
        assertTrue(vp9OpusPlans.first().args.contains("aresample=async=1:first_pts=0"))

        val vp8OddPlans = muxer.buildMuxCommandPlans(
            videoFile, audioFile, outputFile, probeVideo("vp8", width = 641, height = 361), probeAudio("vorbis"), applyShortest = false
        )
        assertEquals(
            listOf("h264_mediacodec_aac", "libopenh264_aac"),
            vp8OddPlans.map { it.label }
        )
        assertTrue(vp8OddPlans.first().args.contains("scale=trunc(iw/2)*2:trunc(ih/2)*2"))
    }

    @Test
    fun `shortest flag and codec compatibility helpers behave accurately`() {
        assertTrue(Hasyim56StreamMuxer.shouldUseShortestFlag(10_000L, 10_400L))
        assertFalse(Hasyim56StreamMuxer.shouldUseShortestFlag(10_000L, 16_000L))
        assertFalse(Hasyim56StreamMuxer.shouldUseShortestFlag(0L, 10_000L))

        assertTrue(Hasyim56StreamMuxer.isMp4CopyCompatibleVideoCodec("h264"))
        assertTrue(Hasyim56StreamMuxer.isMp4CopyCompatibleVideoCodec("av01"))
        assertFalse(Hasyim56StreamMuxer.isMp4CopyCompatibleVideoCodec("vp8"))
        assertTrue(Hasyim56StreamMuxer.isMp4CopyCompatibleAudioCodec("aac"))
        assertFalse(Hasyim56StreamMuxer.isMp4CopyCompatibleAudioCodec("opus"))

        assertTrue(Hasyim56StreamMuxer.isMediaMuxerCompatibleVideoMime("video/avc", 26))
        assertFalse(Hasyim56StreamMuxer.isMediaMuxerCompatibleVideoMime("video/av01", 33))
        assertTrue(Hasyim56StreamMuxer.isMediaMuxerCompatibleVideoMime("video/av01", 34))
        assertTrue(Hasyim56StreamMuxer.isMediaMuxerCompatibleAudioMime("audio/mp4a-latm"))
        assertFalse(Hasyim56StreamMuxer.isMediaMuxerCompatibleAudioMime("audio/opus"))
    }

    @Test
    fun `mergeVideoAndAudio falls back from failed stream copy to video_copy_aac and cleans up inputs`() = runTest {
        val executedArgs = mutableListOf<List<String>>()
        val progressSeen = CopyOnWriteArrayList<Int>()
        val fakeBackend = object : Hasyim56StreamMuxBackend {
            override val isAvailable: Boolean = true
            override val isFFmpegKitPresent: Boolean = true

            override fun probeMedia(filePath: String): VideoProbeInfo? = when (filePath) {
                videoFile.canonicalPath -> probeVideo("h264")
                audioFile.canonicalPath -> probeAudio("aac")
                outputFile.canonicalPath -> probeMerged()
                else -> null
            }

            override suspend fun executeFFmpegArgs(
                jobId: String,
                args: Array<String>,
                durationMs: Long,
                onProgressPercent: (Int) -> Unit
            ): FFmpegExecutionResult {
                executedArgs.add(args.toList())
                onProgressPercent(50)
                if (executedArgs.size == 1) {
                    return FFmpegExecutionResult(false, false, 1, "codec copy failed")
                }
                outputFile.writeBytes(ByteArray(1536) { 0x33 })
                return FFmpegExecutionResult(true, false, 0, "")
            }

            override suspend fun muxWithMediaMuxer(
                videoFile: File,
                audioFile: File,
                outputFile: File,
                onProgressPercent: (Int) -> Unit
            ): Hasyim56MuxResult {
                error("MediaMuxer should not be invoked when FFmpegKit succeeds")
            }

            override fun cancelJob(jobId: String) {}
        }

        val muxer = Hasyim56StreamMuxer(
            context = context,
            backend = fakeBackend,
            availableBytesProvider = { 200L * 1024L * 1024L }
        )
        val result = muxer.mergeVideoAndAudio(
            jobId = "mux_1",
            videoFile = videoFile,
            audioFile = audioFile,
            outputFile = outputFile,
            cleanupInputs = true,
            onProgressPercent = { progressSeen.add(it) }
        )

        assertEquals(2, executedArgs.size)
        assertEquals("ffmpeg_kit", result.engineUsed)
        assertEquals("video_copy_aac", result.planUsed)
        assertTrue(outputFile.isFile)
        assertFalse(videoFile.exists())
        assertFalse(audioFile.exists())
        assertTrue(progressSeen.contains(5))
        assertTrue(progressSeen.any { it in 6..99 })
        assertEquals(100, progressSeen.last())
    }

    @Test
    fun `mergeVideoAndAudio falls back to MediaMuxer when FFmpegKit is absent`() = runTest {
        var muxerCalled = false
        val fakeBackend = object : Hasyim56StreamMuxBackend {
            override val isAvailable: Boolean = true
            override val isFFmpegKitPresent: Boolean = false

            override fun probeMedia(filePath: String): VideoProbeInfo? = when (filePath) {
                videoFile.canonicalPath -> probeVideo("h264")
                audioFile.canonicalPath -> probeAudio("aac")
                outputFile.canonicalPath -> probeMerged()
                else -> null
            }

            override suspend fun executeFFmpegArgs(
                jobId: String,
                args: Array<String>,
                durationMs: Long,
                onProgressPercent: (Int) -> Unit
            ): FFmpegExecutionResult {
                error("FFmpegKit should not be invoked when absent")
            }

            override suspend fun muxWithMediaMuxer(
                videoFile: File,
                audioFile: File,
                outputFile: File,
                onProgressPercent: (Int) -> Unit
            ): Hasyim56MuxResult {
                muxerCalled = true
                onProgressPercent(60)
                outputFile.writeBytes(ByteArray(1400) { 0x44 })
                return Hasyim56MuxResult(
                    outputFile = outputFile,
                    sizeBytes = 1400L,
                    durationMs = 10_000L,
                    videoCodec = "h264",
                    audioCodec = "aac",
                    engineUsed = "android_mediamuxer",
                    planUsed = "mediamuxer_interleaved_copy"
                )
            }

            override fun cancelJob(jobId: String) {}
        }

        val muxer = Hasyim56StreamMuxer(
            context = context,
            backend = fakeBackend,
            availableBytesProvider = { 200L * 1024L * 1024L }
        )
        val result = muxer.mergeVideoAndAudio("mux_mm", videoFile, audioFile, outputFile)

        assertTrue(muxerCalled)
        assertEquals("android_mediamuxer", result.engineUsed)
        assertTrue(outputFile.isFile)
        assertFalse(videoFile.exists())
        assertFalse(audioFile.exists())
    }

    @Test
    fun `mergeVideoAndAudio rejects output missing audio and cleans temp files`() = runTest {
        val fakeBackend = object : Hasyim56StreamMuxBackend {
            override val isAvailable: Boolean = true
            override val isFFmpegKitPresent: Boolean = true

            override fun probeMedia(filePath: String): VideoProbeInfo? = when (filePath) {
                videoFile.canonicalPath -> probeVideo("h264")
                audioFile.canonicalPath -> probeAudio("aac")
                outputFile.canonicalPath -> probeMerged(hasVideo = true, hasAudio = false)
                else -> null
            }

            override suspend fun executeFFmpegArgs(
                jobId: String,
                args: Array<String>,
                durationMs: Long,
                onProgressPercent: (Int) -> Unit
            ): FFmpegExecutionResult {
                outputFile.writeBytes(ByteArray(1000) { 0x55 })
                return FFmpegExecutionResult(true, false, 0, "")
            }

            override suspend fun muxWithMediaMuxer(
                videoFile: File,
                audioFile: File,
                outputFile: File,
                onProgressPercent: (Int) -> Unit
            ): Hasyim56MuxResult = error("unused")

            override fun cancelJob(jobId: String) {}
        }

        val muxer = Hasyim56StreamMuxer(
            context = context,
            backend = fakeBackend,
            availableBytesProvider = { 200L * 1024L * 1024L }
        )
        val thrown = runCatching {
            muxer.mergeVideoAndAudio("mux_no_audio", videoFile, audioFile, outputFile)
        }.exceptionOrNull() as? Hasyim56MuxException

        assertEquals("AUDIO_LOST_IN_OUTPUT", thrown?.code)
        assertFalse(outputFile.exists())
        assertFalse(videoFile.exists())
        assertFalse(audioFile.exists())
    }

    @Test
    fun `mergeVideoAndAudio fails fast when output aliases input or storage is full`() = runTest {
        val fakeBackend = mockk<Hasyim56StreamMuxBackend>(relaxed = true)
        every { fakeBackend.isAvailable } returns true
        every { fakeBackend.probeMedia(videoFile.canonicalPath) } returns probeVideo("h264")
        every { fakeBackend.probeMedia(audioFile.canonicalPath) } returns probeAudio("aac")

        val lowStorageMuxer = Hasyim56StreamMuxer(
            context = context,
            backend = fakeBackend,
            availableBytesProvider = { 1024L }
        )
        val aliasErr = runCatching {
            lowStorageMuxer.mergeVideoAndAudio("mux_alias", videoFile, audioFile, videoFile)
        }.exceptionOrNull() as? Hasyim56MuxException
        assertEquals("INPUT_INVALID", aliasErr?.code)
        assertTrue(videoFile.exists())

        val storageErr = runCatching {
            lowStorageMuxer.mergeVideoAndAudio("mux_full", videoFile, audioFile, outputFile)
        }.exceptionOrNull() as? Hasyim56MuxException
        assertEquals("STORAGE_FULL", storageErr?.code)
        assertFalse(videoFile.exists())
        assertFalse(audioFile.exists())
    }

    @Test
    fun `localEngine merges requiresMux response and keeps callback at args index 5`() = runTest {
        var passedNativeMuxFlag: Any? = null
        val stages = CopyOnWriteArrayList<String>()

        val fakeBridge = object : Hasyim56PythonBridge {
            override var isStarted: Boolean = true
            override fun ensureStarted(context: Context): Boolean = true
            override fun callEngine(methodName: String, vararg args: Any?): String {
                assertEquals("start_download_hasyim56", methodName)
                val cb = args[5] as Hasyim56ProgressCallback
                passedNativeMuxFlag = args[6]
                cb.onProgress("""{"pluginSignature":"hasyim56","jobId":"${args[0]}","stage":"DOWNLOADING","progress":55}""")
                cb.onProgress("""{"pluginSignature":"hasyim56","jobId":"${args[0]}","stage":"MERGING","progress":89}""")
                return """{"ok":true,"requiresMux":true,"pluginSignature":"hasyim56","platform":"YOUTUBE","targetFolder":"Youtube","videoFilePath":"${videoFile.absolutePath}","audioFilePath":"${audioFile.absolutePath}","filePath":"${outputFile.absolutePath}","fileName":"merged_output.mp4","container":"mp4","sizeBytes":1536}"""
            }
        }

        val fakeBackend = object : Hasyim56StreamMuxBackend {
            override val isAvailable: Boolean = true
            override val isFFmpegKitPresent: Boolean = true
            override fun probeMedia(filePath: String): VideoProbeInfo? = when (filePath) {
                videoFile.canonicalPath -> probeVideo("h264")
                audioFile.canonicalPath -> probeAudio("aac")
                outputFile.canonicalPath -> probeMerged()
                else -> null
            }

            override suspend fun executeFFmpegArgs(
                jobId: String,
                args: Array<String>,
                durationMs: Long,
                onProgressPercent: (Int) -> Unit
            ): FFmpegExecutionResult {
                onProgressPercent(50)
                outputFile.writeBytes(ByteArray(1536) { 0x66 })
                return FFmpegExecutionResult(true, false, 0, "")
            }

            override suspend fun muxWithMediaMuxer(
                videoFile: File,
                audioFile: File,
                outputFile: File,
                onProgressPercent: (Int) -> Unit
            ): Hasyim56MuxResult = error("unused")

            override fun cancelJob(jobId: String) {}
        }

        val muxer = Hasyim56StreamMuxer(
            context = context,
            backend = fakeBackend,
            availableBytesProvider = { 200L * 1024L * 1024L }
        )
        val engine = Hasyim56LocalMediaEngine(
            appContext = context,
            pythonBridge = fakeBridge,
            streamMuxer = muxer
        )
        val result = engine.downloadMedia(
            jobId = "e2e_mux_1",
            normalizedUrl = "https://www.youtube.com/watch?v=DashOnly01",
            formatId = "hd_1080p",
            onProgress = { _, _, _, stage -> stages.add(stage) }
        )

        assertEquals(true, passedNativeMuxFlag)
        assertTrue(result.isSuccess)
        val output = result.getOrThrow()
        assertEquals(outputFile.canonicalPath, output.file.canonicalPath)
        assertEquals("mp4", output.container)
        assertEquals(1536L, output.sizeBytes)
        assertEquals("Youtube", output.targetFolder)
        assertTrue(stages.contains("MERGING"))
        assertFalse(videoFile.exists())
        assertFalse(audioFile.exists())
    }
}
