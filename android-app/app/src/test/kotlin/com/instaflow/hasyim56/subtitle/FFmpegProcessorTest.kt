package com.instaflow.hasyim56.subtitle.ffmpeg

import android.content.Context
import com.instaflow.hasyim56.subtitle.model.SubtitleOutputType
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class FFmpegProcessorTest {

    private lateinit var tempDir: File
    private lateinit var context: Context

    @Before
    fun setUp() {
        tempDir = File(System.getProperty("java.io.tmpdir"), "ffmpeg_proc_test_${System.nanoTime()}").apply {
            mkdirs()
        }
        context = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        tempDir.deleteRecursively()
    }

    private fun createDummyInputs(): Triple<File, File, File> {
        val video = File(tempDir, "original_reel.mp4").apply { writeBytes(ByteArray(2048) { 0x1A }) }
        val srt = File(tempDir, "track.srt").apply {
            writeText("1\n00:00:00,000 --> 00:00:02,000\nHalo Indonesia & English!\n", Charsets.UTF_8)
        }
        val ass = File(tempDir, "burn.ass").apply {
            writeText("[Script Info]\nPlayResX: 1080\nPlayResY: 1920\n", Charsets.UTF_8)
        }
        return Triple(video, srt, ass)
    }

    @Test
    fun `builds soft subtitle mov_text command preserving video and audio streams`() {
        val (video, srt, ass) = createDummyInputs()
        val out = File(tempDir, "out_soft.mp4")
        val processor = FFmpegProcessor(context, mockk(relaxed = true)) { 500_000_000L }

        val probe = VideoProbeInfo(
            durationMs = 15_000L,
            hasVideo = true,
            videoCodec = "h264",
            width = 1080,
            height = 1920,
            rotationDegrees = 0,
            hasAudio = true,
            audioCodec = "aac",
            bitrateBps = 2_200_000L
        )

        val plans = processor.buildCommandPlans(
            inputVideoFile = video,
            subtitleSrtFile = srt,
            subtitleAssFile = ass,
            outputVideoFile = out,
            outputType = SubtitleOutputType.SOFT_SUBTITLE,
            isoLanguage = "ind",
            probeInfo = probe
        )

        assertTrue(plans.isNotEmpty())
        val cmd = plans.first().args.toList()
        assertTrue(cmd.contains("-sub_charenc"))
        assertTrue(cmd.contains("UTF-8"))
        assertTrue(cmd.contains("0:a:0"))
        assertTrue(cmd.contains("mov_text"))
        assertTrue(cmd.contains("language=ind"))
        assertTrue(cmd.contains("-c:v"))
        assertTrue(cmd.contains("copy"))
        assertTrue(cmd.contains("-c:a"))
    }

    @Test
    fun `builds hard subtitle command omitting audio mapping for audio-less videos`() {
        val (video, srt, ass) = createDummyInputs()
        val out = File(tempDir, "out_hard_silent.mp4")
        val processor = FFmpegProcessor(context, mockk(relaxed = true)) { 500_000_000L }

        val silentProbe = VideoProbeInfo(
            durationMs = 8_000L,
            hasVideo = true,
            videoCodec = "h264",
            width = 1920,
            height = 1080,
            rotationDegrees = 90,
            hasAudio = false,
            audioCodec = null,
            bitrateBps = 1_800_000L
        )

        assertEquals(1080, silentProbe.displayWidth)
        assertEquals(1920, silentProbe.displayHeight)

        val plans = processor.buildCommandPlans(
            inputVideoFile = video,
            subtitleSrtFile = srt,
            subtitleAssFile = ass,
            outputVideoFile = out,
            outputType = SubtitleOutputType.HARD_SUBTITLE,
            isoLanguage = "eng",
            probeInfo = silentProbe
        )

        assertEquals(listOf("h264_mediacodec", "libopenh264"), plans.map { it.label })
        val args = plans.first().args.toList()
        assertFalse(args.contains("0:a:0"))
        assertTrue(args.contains("-an"))
        assertTrue(args.any { it.startsWith("ass=") })
    }

    @Test
    fun `hard subtitle automatically falls back from h264_mediacodec to libopenh264 and streams progress`() = runTest {
        val (video, srt, ass) = createDummyInputs()
        val out = File(tempDir, "out_hard_fallback.mp4")
        val calls = mutableListOf<List<String>>()
        val progressUpdates = mutableListOf<Int>()

        val probe = VideoProbeInfo(
            durationMs = 10_000L,
            hasVideo = true,
            videoCodec = "h264",
            width = 1080,
            height = 1920,
            rotationDegrees = 0,
            hasAudio = true,
            audioCodec = "aac",
            bitrateBps = 2_000_000L
        )

        val fakeBackend = object : FFmpegBackend {
            var fontInitCalled = false
            override fun ensureFontConfig(context: Context) {
                fontInitCalled = true
            }

            override fun probeMedia(filePath: String): VideoProbeInfo = probe

            override suspend fun executeArguments(
                args: Array<String>,
                durationMs: Long,
                onProgressPercent: (Int) -> Unit
            ): FFmpegExecutionResult {
                calls.add(args.toList())
                return if (args.contains("h264_mediacodec")) {
                    FFmpegExecutionResult(
                        success = false,
                        cancelled = false,
                        returnCode = 1,
                        logsTail = "Encoder h264_mediacodec initialization failed"
                    )
                } else {
                    onProgressPercent(45)
                    onProgressPercent(90)
                    out.writeBytes(ByteArray(4096) { 0x2B })
                    FFmpegExecutionResult(success = true, cancelled = false, returnCode = 0, logsTail = "")
                }
            }

            override fun cancelActiveSession() {}
        }

        val processor = FFmpegProcessor(context, fakeBackend) { 500_000_000L }
        val result = processor.processVideoWithSubtitle(
            inputVideoFile = video,
            subtitleSrtFile = srt,
            subtitleAssFile = ass,
            outputVideoFile = out,
            outputType = SubtitleOutputType.HARD_SUBTITLE,
            languageCode = "id",
            probeInfo = probe,
            cancellationFlag = AtomicBoolean(false),
            onProgressPercent = { progressUpdates.add(it) }
        )

        assertTrue(fakeBackend.fontInitCalled)
        assertEquals(2, calls.size)
        assertEquals("libopenh264", result.encoderUsed)
        assertTrue(result.audioPreserved)
        assertTrue(progressUpdates.contains(100))
        assertTrue(progressUpdates.any { it in 40..95 })
    }

    @Test
    fun `rejects cleanly with STORAGE_FULL when free storage is below threshold`() = runTest {
        val (video, srt, ass) = createDummyInputs()
        val out = File(tempDir, "out_full.mp4")
        val processor = FFmpegProcessor(context, mockk(relaxed = true)) { 1_024L * 1_024L } // Only 1 MB free

        val probe = VideoProbeInfo(
            durationMs = 5_000L,
            hasVideo = true,
            videoCodec = "h264",
            width = 720,
            height = 1280,
            rotationDegrees = 0,
            hasAudio = true,
            audioCodec = "aac"
        )

        try {
            processor.processVideoWithSubtitle(
                inputVideoFile = video,
                subtitleSrtFile = srt,
                subtitleAssFile = ass,
                outputVideoFile = out,
                outputType = SubtitleOutputType.HARD_SUBTITLE,
                languageCode = "en",
                probeInfo = probe,
                cancellationFlag = AtomicBoolean(false),
                onProgressPercent = {}
            )
            fail("Expected STORAGE_FULL exception")
        } catch (fpe: FFmpegProcessingException) {
            assertEquals("STORAGE_FULL", fpe.code)
        }
    }

    @Test
    fun `validates processed output and rejects lost audio track`() {
        val out = File(tempDir, "validated.mp4").apply { writeBytes(ByteArray(1024) { 1 }) }
        val fakeBackend = object : FFmpegBackend {
            override fun ensureFontConfig(context: Context) {}
            override fun probeMedia(filePath: String): VideoProbeInfo = VideoProbeInfo(
                durationMs = 5_000L,
                hasVideo = true,
                videoCodec = "h264",
                width = 1080,
                height = 1920,
                rotationDegrees = 0,
                hasAudio = false,
                audioCodec = null
            )

            override suspend fun executeArguments(
                args: Array<String>,
                durationMs: Long,
                onProgressPercent: (Int) -> Unit
            ): FFmpegExecutionResult = FFmpegExecutionResult(true, false, 0, "")

            override fun cancelActiveSession() {}
        }

        val processor = FFmpegProcessor(context, fakeBackend) { 500_000_000L }
        try {
            processor.validateProcessedOutput(
                outputVideoFile = out,
                expectedOutputType = SubtitleOutputType.HARD_SUBTITLE,
                expectedHasAudio = true,
                expectedMinDurationMs = 5_000L
            )
            fail("Expected AUDIO_LOST_IN_OUTPUT")
        } catch (fpe: FFmpegProcessingException) {
            assertEquals("AUDIO_LOST_IN_OUTPUT", fpe.code)
        }
    }

    @Test
    fun `handles FFmpeg cancellation cleanly and removes partial output`() = runTest {
        val (video, srt, ass) = createDummyInputs()
        val out = File(tempDir, "cancelled_out.mp4")
        val flag = AtomicBoolean(false)
        val probe = VideoProbeInfo(
            durationMs = 5_000L,
            hasVideo = true,
            videoCodec = "h264",
            width = 1080,
            height = 1920,
            rotationDegrees = 0,
            hasAudio = true,
            audioCodec = "aac"
        )
        val backend = object : FFmpegBackend {
            override fun ensureFontConfig(context: Context) {}
            override fun probeMedia(filePath: String): VideoProbeInfo = probe
            override suspend fun executeArguments(
                args: Array<String>,
                durationMs: Long,
                onProgressPercent: (Int) -> Unit
            ): FFmpegExecutionResult {
                out.writeBytes(ByteArray(512))
                flag.set(true)
                return FFmpegExecutionResult(success = false, cancelled = true, returnCode = 255, logsTail = "")
            }

            override fun cancelActiveSession() {}
        }

        val processor = FFmpegProcessor(context, backend) { 500_000_000L }
        try {
            processor.processVideoWithSubtitle(
                inputVideoFile = video,
                subtitleSrtFile = srt,
                subtitleAssFile = ass,
                outputVideoFile = out,
                outputType = SubtitleOutputType.SOFT_SUBTITLE,
                languageCode = "en",
                probeInfo = probe,
                cancellationFlag = flag,
                onProgressPercent = {}
            )
            fail("Expected CancellationException")
        } catch (_: CancellationException) {
            assertFalse(out.exists())
        }
    }

    @Test
    fun `rejects missing input video before invoking FFmpeg backend`() = runTest {
        val (_, srt, ass) = createDummyInputs()
        val missingVideo = File(tempDir, "does_not_exist_input_source.mp4")
        val out = File(tempDir, "nested/dir/out.mp4")
        val backend = mockk<FFmpegBackend>(relaxed = true)
        val processor = FFmpegProcessor(context, backend) { 500_000_000L }
        val probe = VideoProbeInfo(5_000L, true, "h264", 1080, 1920, 0, true, "aac")

        try {
            processor.processVideoWithSubtitle(
                inputVideoFile = missingVideo,
                subtitleSrtFile = srt,
                subtitleAssFile = ass,
                outputVideoFile = out,
                outputType = SubtitleOutputType.HARD_SUBTITLE,
                languageCode = "id",
                probeInfo = probe,
                cancellationFlag = AtomicBoolean(false),
                onProgressPercent = {}
            )
            fail("Expected INVALID_SOURCE_VIDEO")
        } catch (fpe: FFmpegProcessingException) {
            assertEquals("INVALID_SOURCE_VIDEO", fpe.code)
        }
    }

    @Test
    fun `rejects empty or missing subtitle file before invoking FFmpeg backend`() = runTest {
        val (video, _, ass) = createDummyInputs()
        val emptySrt = File(tempDir, "empty.srt").apply { writeText("", Charsets.UTF_8) }
        val out = File(tempDir, "out_soft_missing_sub.mp4")
        val processor = FFmpegProcessor(context, mockk(relaxed = true)) { 500_000_000L }
        val probe = VideoProbeInfo(5_000L, true, "h264", 1080, 1920, 0, true, "aac")

        try {
            processor.processVideoWithSubtitle(
                inputVideoFile = video,
                subtitleSrtFile = emptySrt,
                subtitleAssFile = ass,
                outputVideoFile = out,
                outputType = SubtitleOutputType.SOFT_SUBTITLE,
                languageCode = "id",
                probeInfo = probe,
                cancellationFlag = AtomicBoolean(false),
                onProgressPercent = {}
            )
            fail("Expected INVALID_SUBTITLE_FILE")
        } catch (fpe: FFmpegProcessingException) {
            assertEquals("INVALID_SUBTITLE_FILE", fpe.code)
        }
    }

    @Test
    fun `isAttachedPicDisposition treats ffprobe attached_pic 0 JSONObject as real video stream`() {
        val normalVideoDisp = JSONObject(
            """
            {
              "default": 1,
              "dub": 0,
              "original": 0,
              "comment": 0,
              "lyrics": 0,
              "karaoke": 0,
              "forced": 0,
              "hearing_impaired": 0,
              "visual_impaired": 0,
              "clean_effects": 0,
              "attached_pic": 0,
              "timed_thumbnails": 0
            }
            """.trimIndent()
        )
        assertFalse(FFmpegKitBackend.isAttachedPicDisposition(normalVideoDisp, normalVideoDisp.toString()))
        assertFalse(FFmpegKitBackend.isAttachedPicDisposition(null, normalVideoDisp.toString()))
        assertFalse(FFmpegKitBackend.isAttachedPicDisposition(null, "default,attached_pic=0"))
    }

    @Test
    fun `isAttachedPicDisposition detects real attached_pic album cover streams`() {
        val coverArtDisp = JSONObject("""{"default":0,"attached_pic":1}""")
        assertTrue(FFmpegKitBackend.isAttachedPicDisposition(coverArtDisp, coverArtDisp.toString()))
        assertTrue(FFmpegKitBackend.isAttachedPicDisposition(null, """{"attached_pic":1}"""))
        assertTrue(FFmpegKitBackend.isAttachedPicDisposition(null, "attached_pic"))
        assertTrue(FFmpegKitBackend.isAttachedPicDisposition(null, "default,attached_pic=1"))
    }

    @Test
    fun `extractStreamRotation reads rotate tag and display matrix side_data_list`() {
        val tags90 = JSONObject("""{"rotate":"90"}""")
        assertEquals(90, FFmpegKitBackend.extractStreamRotation(null, tags90, null, null))

        val sideDataProps = JSONObject().apply {
            put(
                "side_data_list",
                JSONArray().put(JSONObject("""{"side_data_type":"Display Matrix","rotation":-90}"""))
            )
        }
        assertEquals(270, FFmpegKitBackend.extractStreamRotation(sideDataProps, null, null, null))
        assertEquals(180, FFmpegKitBackend.extractStreamRotation(sideDataProps, tags90, "180", null))
    }

    @Test
    fun `mergeProbeResults enriches missing video from MediaExtractor while keeping audio-only invalid`() {
        val ffprobeAudioOnly = VideoProbeInfo(
            durationMs = 12_000L,
            hasVideo = false,
            videoCodec = null,
            width = 0,
            height = 0,
            rotationDegrees = 0,
            hasAudio = true,
            audioCodec = "aac",
            bitrateBps = 128_000L
        )
        val extractorWithVideo = VideoProbeInfo(
            durationMs = 12_000L,
            hasVideo = true,
            videoCodec = "h264",
            width = 1080,
            height = 1920,
            rotationDegrees = 0,
            hasAudio = true,
            audioCodec = "aac",
            bitrateBps = 2_400_000L
        )
        val merged = FFmpegKitBackend.mergeProbeResults(ffprobeAudioOnly, extractorWithVideo)
        assertTrue(merged.hasVideo)
        assertEquals("h264", merged.videoCodec)
        assertEquals(1080, merged.width)
        assertEquals(1920, merged.height)
        assertTrue(merged.hasAudio)
        assertEquals("aac", merged.audioCodec)

        val extractorAudioOnly = VideoProbeInfo(
            durationMs = 12_000L,
            hasVideo = false,
            videoCodec = null,
            width = 0,
            height = 0,
            rotationDegrees = 0,
            hasAudio = true,
            audioCodec = "aac",
            bitrateBps = 128_000L
        )
        val stillNoVideo = FFmpegKitBackend.mergeProbeResults(ffprobeAudioOnly, extractorAudioOnly)
        assertFalse(stillNoVideo.hasVideo)
        assertTrue(stillNoVideo.hasAudio)
    }
}
