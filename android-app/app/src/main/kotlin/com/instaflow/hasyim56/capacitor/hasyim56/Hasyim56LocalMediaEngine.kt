package com.instaflow.hasyim56.capacitor.hasyim56

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.PowerManager
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.URI
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import com.instaflow.hasyim56.domain.model.AppResult
import com.instaflow.hasyim56.domain.model.AudioTrackOption
import com.instaflow.hasyim56.domain.model.MediaFormat
import com.instaflow.hasyim56.domain.model.MediaMetadata
import com.instaflow.hasyim56.domain.model.MediaPlatform
import com.instaflow.hasyim56.domain.model.MediaType
import com.instaflow.hasyim56.domain.validator.FacebookUrlValidator
import com.instaflow.hasyim56.domain.validator.TikTokUrlValidator
import com.instaflow.hasyim56.domain.validator.YouTubeUrlValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class DownloadStallTimeoutException(message: String) : CancellationException(message)

data class Hasyim56LocalExtraOutput(
    val file: File,
    val fileName: String,
    val container: String,
    val sizeBytes: Long,
    val index: Int = 0,
    val kind: String = "image"
)

data class Hasyim56LocalDownloadOutput(
    val file: File,
    val fileName: String,
    val container: String,
    val sizeBytes: Long,
    val platform: MediaPlatform = MediaPlatform.INSTAGRAM,
    val targetFolder: String? = null,
    val additionalFiles: List<Hasyim56LocalExtraOutput> = emptyList()
)

class Hasyim56LocalMediaEngine(
    private val appContext: Context,
    private val pythonBridge: Hasyim56PythonBridge = Hasyim56ChaquopyRuntime,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val streamMuxer: Hasyim56StreamMuxer = Hasyim56StreamMuxer(appContext),
    private val instaloaderBridge: Hasyim56InstaloaderPythonBridge? = null
) {
    companion object {
        private const val TAG = "Hasyim56LocalEngine"
        const val DEFAULT_STALL_TIMEOUT_MS = 180_000L
        const val MERGING_STALL_TIMEOUT_MS = 300_000L
        const val MAX_TOTAL_DOWNLOAD_TIMEOUT_MS = 3_600_000L

        const val FORMAT_ORIGINAL_IMAGE = "original_image"
        const val FORMAT_CAROUSEL_IMAGES = "carousel_images"
        const val FORMAT_CAROUSEL_ALL = "carousel_all"

        private val INSTALOADER_FORMAT_IDS = setOf(
            FORMAT_ORIGINAL_IMAGE,
            FORMAT_CAROUSEL_IMAGES,
            FORMAT_CAROUSEL_ALL
        )
        private val INSTAGRAM_POST_URL_REGEX = Regex(
            "^https://(www\\.|m\\.)?(instagram\\.com|instagr\\.am)/(?:[A-Za-z0-9._]{1,30}/)?p/[A-Za-z0-9_-]{4,64}/?(?:[?#].*)?$",
            RegexOption.IGNORE_CASE
        )
        private val INSTAGRAM_HOST_REGEX = Regex(
            "^https://(www\\.|m\\.)?(instagram\\.com|instagr\\.am)/",
            RegexOption.IGNORE_CASE
        )

        fun isInstagramUrl(url: String): Boolean =
            !YouTubeUrlValidator.isYouTubeUrl(url) &&
                !TikTokUrlValidator.isTikTokUrl(url) &&
                !FacebookUrlValidator.isFacebookUrl(url) &&
                INSTAGRAM_HOST_REGEX.containsMatchIn(url.trim())

        fun isInstagramPostUrl(url: String): Boolean =
            !YouTubeUrlValidator.isYouTubeUrl(url) &&
                !TikTokUrlValidator.isTikTokUrl(url) &&
                !FacebookUrlValidator.isFacebookUrl(url) &&
                INSTAGRAM_POST_URL_REGEX.matches(url.trim())

        fun isInstaloaderFormatId(formatId: String): Boolean =
            formatId.trim().lowercase() in INSTALOADER_FORMAT_IDS

        private val threadSeq = AtomicInteger(1)
        private val activePythonCalls = AtomicInteger(0)
        private val pythonExecutor: ExecutorService = ThreadPoolExecutor(
            4,
            6,
            30L,
            TimeUnit.SECONDS,
            LinkedBlockingQueue(32)
        ) { runnable ->
            Thread(runnable, "hasyim56-py-${threadSeq.getAndIncrement()}").apply {
                isDaemon = true
            }
        }.apply {
            allowCoreThreadTimeOut(true)
        }

        private fun extractSafeHost(url: String): String =
            runCatching { URI(url.trim()).host.orEmpty().lowercase() }.getOrDefault("")

        internal suspend fun <T> withActivityWatchdog(
            stallTimeoutMsProvider: () -> Long,
            maxTotalTimeoutMs: Long,
            pollIntervalMs: Long = 1_000L,
            clockMs: () -> Long = { System.nanoTime() / 1_000_000L },
            lastActivityAtMs: AtomicLong,
            block: suspend () -> T
        ): T = coroutineScope {
            val startedAt = clockMs()
            lastActivityAtMs.set(startedAt)
            val work = async { block() }
            val watchdog = launch {
                while (work.isActive) {
                    delay(pollIntervalMs.coerceAtLeast(10L))
                    if (!work.isActive) break
                    val now = clockMs()
                    val stallMs = stallTimeoutMsProvider().coerceAtLeast(10L)
                    val idleMs = now - lastActivityAtMs.get()
                    val elapsedMs = now - startedAt
                    if (idleMs >= stallMs) {
                        val idleSec = (stallMs / 1000L).coerceAtLeast(1L)
                        work.cancel(
                            DownloadStallTimeoutException(
                                "Embedded download stalled with no progress for ${idleSec}s"
                            )
                        )
                        break
                    }
                    if (elapsedMs >= maxTotalTimeoutMs.coerceAtLeast(stallMs)) {
                        val maxMin = (maxTotalTimeoutMs / 60_000L).coerceAtLeast(1L)
                        work.cancel(
                            DownloadStallTimeoutException(
                                "Embedded download exceeded maximum allowed duration (${maxMin}m)"
                            )
                        )
                        break
                    }
                }
            }
            try {
                work.await()
            } finally {
                watchdog.cancel()
            }
        }
    }

    private suspend fun <T> runCancellablePythonCall(
        jobId: String? = null,
        block: () -> T
    ): T = suspendCancellableCoroutine { cont ->
        val inFlight = activePythonCalls.incrementAndGet()
        if (inFlight >= 4) {
            InstaFlowLog.w(TAG, "High concurrent embedded Python calls: active=$inFlight jobId=${jobId.orEmpty()}")
        }
        val future = pythonExecutor.submit {
            try {
                val res = block()
                if (cont.isActive) {
                    cont.resume(res)
                }
            } catch (t: Throwable) {
                if (cont.isActive) {
                    cont.resumeWithException(t)
                }
            } finally {
                activePythonCalls.decrementAndGet()
            }
        }
        cont.invokeOnCancellation {
            if (!jobId.isNullOrBlank()) {
                cancelJob(jobId)
            }
            future.cancel(true)
        }
    }

    private data class ActiveNetworkState(
        val diag: String,
        val isDefinitelyOffline: Boolean = false,
        val isValidated: Boolean = true,
        val hasVpn: Boolean = false,
        val hasIpv4: Boolean = true,
        val hasIpv6: Boolean = false,
        val ipv4Confirmed: Boolean = true,
        val privateDnsActive: Boolean = false,
        val dataSaverRestricted: Boolean = false,
        val powerSaveMode: Boolean = false,
        val deviceIdleMode: Boolean = false,
        val networkHandle: Long = -1L
    ) {
        val isIpv6Only: Boolean get() = hasIpv6 && !hasIpv4
        val hasBackgroundRestriction: Boolean get() = dataSaverRestricted || powerSaveMode || deviceIdleMode
        val shouldPreferIpv4: Boolean get() = hasIpv4 && ipv4Confirmed && !isIpv6Only
    }

    private val lastNetworkHandle = AtomicLong(-1L)
    private val internetNetworks: MutableSet<Network> = ConcurrentHashMap.newKeySet()
    private val networkCallbackRegistered = AtomicBoolean(false)
    private val initialNetworkLatch = CountDownLatch(1)

    private fun ensureNetworkCallbackRegistered(cm: ConnectivityManager): Boolean {
        if (!networkCallbackRegistered.compareAndSet(false, true)) return false
        val registered = runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    internetNetworks.add(network)
                    initialNetworkLatch.countDown()
                }

                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    if (networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
                        internetNetworks.add(network)
                        initialNetworkLatch.countDown()
                    } else {
                        internetNetworks.remove(network)
                    }
                }

                override fun onLost(network: Network) {
                    internetNetworks.remove(network)
                }
            }
            cm.registerNetworkCallback(request, callback)
        }.isSuccess
        if (!registered) {
            networkCallbackRegistered.set(false)
        }
        return registered
    }

    private fun inspectActiveNetworkState(): ActiveNetworkState {
        return runCatching {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching ActiveNetworkState(diag = "cm=unavailable", ipv4Confirmed = false)
            val pm = runCatching {
                appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            }.getOrNull()
            val dataSaverRestricted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                runCatching {
                    cm.restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED
                }.getOrDefault(false)
            } else {
                false
            }
            val powerSaveMode = runCatching { pm?.isPowerSaveMode == true }.getOrDefault(false)
            val deviceIdleMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                runCatching { pm?.isDeviceIdleMode == true }.getOrDefault(false)
            } else {
                false
            }

            val justRegistered = ensureNetworkCallbackRegistered(cm)
            val activeNetwork = cm.activeNetwork
            if (activeNetwork == null && justRegistered && internetNetworks.isEmpty()) {
                runCatching { initialNetworkLatch.await(150L, TimeUnit.MILLISECONDS) }
            }
            val trackedNetworks: List<Network> = internetNetworks.toList()
            val resolvedNetwork = activeNetwork ?: trackedNetworks.firstOrNull { net ->
                val c = runCatching { cm.getNetworkCapabilities(net) }.getOrNull()
                c != null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
            if (resolvedNetwork == null) {
                val diag = "active=none,allNets=${trackedNetworks.size},dataSaver=$dataSaverRestricted,powerSave=$powerSaveMode,doze=$deviceIdleMode"
                return@runCatching ActiveNetworkState(
                    diag = diag,
                    isDefinitelyOffline = true,
                    isValidated = false,
                    ipv4Confirmed = false,
                    dataSaverRestricted = dataSaverRestricted,
                    powerSaveMode = powerSaveMode,
                    deviceIdleMode = deviceIdleMode
                )
            }

            val caps = cm.getNetworkCapabilities(resolvedNetwork)
                ?: return@runCatching ActiveNetworkState(
                    diag = "caps=none,fromAll=${activeNetwork == null},allNets=${trackedNetworks.size},dataSaver=$dataSaverRestricted,powerSave=$powerSaveMode,doze=$deviceIdleMode",
                    isValidated = false,
                    ipv4Confirmed = false,
                    dataSaverRestricted = dataSaverRestricted,
                    powerSaveMode = powerSaveMode,
                    deviceIdleMode = deviceIdleMode,
                    networkHandle = resolvedNetwork.networkHandle
                )
            val transport = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
                else -> "other"
            }
            val vpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            val internet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val notMetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)

            val linkProps = runCatching { cm.getLinkProperties(resolvedNetwork) }.getOrNull()
            val addrs = linkProps?.linkAddresses?.mapNotNull { it.address }.orEmpty()
            val ipv4Confirmed = addrs.isNotEmpty()
            val hasIpv4 = if (addrs.isEmpty()) false else addrs.any { it is Inet4Address && !it.isLoopbackAddress }
            val hasIpv6 = addrs.any { it is Inet6Address && !it.isLinkLocalAddress && !it.isLoopbackAddress }
            val privateDns = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                linkProps?.isPrivateDnsActive == true
            } else {
                false
            }
            val anyInternet = internet || trackedNetworks.any { net ->
                val c = runCatching { cm.getNetworkCapabilities(net) }.getOrNull()
                c != null && c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            }
            val handle = runCatching { resolvedNetwork.networkHandle }.getOrDefault(-1L)
            val diag = "transport=$transport,fromAll=${activeNetwork == null},allNets=${trackedNetworks.size},vpn=$vpn,internet=$anyInternet,validated=$validated,notMetered=$notMetered,ipv4=$hasIpv4,ipv6=$hasIpv6,ipv4Ok=$ipv4Confirmed,privDns=$privateDns,dataSaver=$dataSaverRestricted,powerSave=$powerSaveMode,doze=$deviceIdleMode"
            ActiveNetworkState(
                diag = diag,
                isDefinitelyOffline = !anyInternet,
                isValidated = validated,
                hasVpn = vpn,
                hasIpv4 = hasIpv4,
                hasIpv6 = hasIpv6,
                ipv4Confirmed = ipv4Confirmed,
                privateDnsActive = privateDns,
                dataSaverRestricted = dataSaverRestricted,
                powerSaveMode = powerSaveMode,
                deviceIdleMode = deviceIdleMode,
                networkHandle = handle
            )
        }.getOrDefault(ActiveNetworkState(diag = "cm=error", ipv4Confirmed = false))
    }

    private fun buildNetworkDiagSnapshot(): String = inspectActiveNetworkState().diag

    private fun resetStaleSessionsIfNetworkChanged(currentHandle: Long) {
        if (currentHandle == -1L) return
        val prev = lastNetworkHandle.getAndSet(currentHandle)
        if (prev != -1L && prev != currentHandle) {
            InstaFlowLog.i(TAG, "Active network changed ($prev -> $currentHandle); resetting cached Instaloader session")
            runCatching {
                if (instaloaderBridge?.isStarted == true) {
                    instaloaderBridge.callInstaloader("reset_instaloader_session_hasyim56")
                }
            }
        }
    }

    private fun formatNetworkHintSuffix(state: ActiveNetworkState): String {
        val notes = mutableListOf<String>()
        if (state.isDefinitelyOffline) {
            if (state.hasBackgroundRestriction) {
                notes.add("background network may be restricted by OS")
            } else {
                notes.add("offline")
            }
        } else if (!state.isValidated) {
            notes.add("network unvalidated")
        }
        if (state.dataSaverRestricted) notes.add("Data Saver active")
        if (state.powerSaveMode) notes.add("Battery Saver active")
        if (state.deviceIdleMode) notes.add("Doze active")
        if (state.hasVpn) notes.add("VPN active")
        if (state.isIpv6Only) notes.add("IPv6-only")
        if (state.privateDnsActive) notes.add("Private DNS active")
        return if (notes.isEmpty()) "" else " (${notes.joinToString(", ")})"
    }

    suspend fun inspectMedia(
        normalizedUrl: String,
        timeoutMs: Long = 45_000L
    ): AppResult<MediaMetadata> = withContext(ioDispatcher) {
        val effectiveTimeoutMs = timeoutMs.coerceIn(10_000L, 120_000L)
        val startedAtMs = System.nanoTime() / 1_000_000L
        val deadlineMs = startedAtMs + effectiveTimeoutMs
        val inspectJobId = "insp_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val igJobId = "${inspectJobId}_ig"
        val isYouTube = YouTubeUrlValidator.isYouTubeUrl(normalizedUrl)
        val isTikTok = TikTokUrlValidator.isTikTokUrl(normalizedUrl)
        val isFacebook = FacebookUrlValidator.isFacebookUrl(normalizedUrl)
        val isIg = isInstagramUrl(normalizedUrl)
        val platformLabel = when {
            isTikTok -> "tiktok"
            isFacebook -> "facebook"
            isYouTube -> "youtube"
            isIg -> "instagram"
            else -> "unknown"
        }
        val safeHost = extractSafeHost(normalizedUrl)
        val netStartState = inspectActiveNetworkState()
        resetStaleSessionsIfNetworkChanged(netStartState.networkHandle)
        InstaFlowLog.d(
            TAG,
            "inspectMedia start jobId=$inspectJobId platform=$platformLabel host=$safeHost timeoutMs=$effectiveTimeoutMs activePy=${activePythonCalls.get()} net=[${netStartState.diag}]"
        )
        // Only hard-abort as OFFLINE when no device network reports INTERNET capability and no OS background/power
        // restriction could be masking the overlay process's activeNetwork visibility.
        if (netStartState.isDefinitelyOffline && !netStartState.hasBackgroundRestriction) {
            InstaFlowLog.w(TAG, "inspectMedia aborted offline jobId=$inspectJobId platform=$platformLabel host=$safeHost net=[${netStartState.diag}]")
            return@withContext AppResult.Error(
                code = "OFFLINE",
                message = "No active internet connection detected. Check Wi-Fi, mobile data, or airplane mode and retry.",
                retryable = true
            )
        }
        if (netStartState.isDefinitelyOffline && netStartState.hasBackgroundRestriction) {
            InstaFlowLog.w(
                TAG,
                "inspectMedia proceeding despite activeNetwork=none under OS restriction jobId=$inspectJobId host=$safeHost net=[${netStartState.diag}]"
            )
        }
        try {
            withTimeout(effectiveTimeoutMs) {
                var triedInstaloader = false

                // For Instagram /p/ posts, detect GraphImage / GraphSidecar / GraphVideo via Instaloader first
                // so images and carousels never hit yt-dlp's "There is no video in this post" error.
                // Cap Instaloader's pre-detect budget so yt-dlp always retains enough time on slow networks.
                if (!isYouTube && !isTikTok && !isFacebook && isInstagramPostUrl(normalizedUrl) && instaloaderBridge != null) {
                    triedInstaloader = true
                    val instaloaderBudgetMs = minOf(18_000L, (effectiveTimeoutMs / 2L).coerceAtLeast(6_000L))
                    val detected = inspectWithInstaloader(
                        normalizedUrl = normalizedUrl,
                        budgetMs = instaloaderBudgetMs,
                        jobId = igJobId
                    )
                    when (detected) {
                        is InstaloaderDetectOutcome.UseInstaloader -> {
                            val elapsed = (System.nanoTime() / 1_000_000L) - startedAtMs
                            InstaFlowLog.i(TAG, "inspectMedia ok jobId=$inspectJobId engine=instaloader elapsedMs=$elapsed")
                            return@withTimeout AppResult.Success(detected.metadata)
                        }
                        is InstaloaderDetectOutcome.UseYtDlp -> {
                            // GraphVideo post: continue to yt-dlp for full video quality/audio options.
                        }
                        is InstaloaderDetectOutcome.TerminalError -> {
                            val elapsed = (System.nanoTime() / 1_000_000L) - startedAtMs
                            InstaFlowLog.w(
                                TAG,
                                "inspectMedia terminal jobId=$inspectJobId engine=instaloader code=${detected.error.code} elapsedMs=$elapsed"
                            )
                            return@withTimeout detected.error
                        }
                        is InstaloaderDetectOutcome.FallbackToYtDlp -> {
                            // Instaloader unavailable or timed out: fall through to yt-dlp if budget remains.
                            InstaFlowLog.d(TAG, "inspectMedia fallback jobId=$inspectJobId from=instaloader to=ytdlp")
                        }
                    }
                }

                val remainingBeforeYtDlp = deadlineMs - (System.nanoTime() / 1_000_000L)
                if (remainingBeforeYtDlp < 3_000L) {
                    val elapsed = (System.nanoTime() / 1_000_000L) - startedAtMs
                    InstaFlowLog.w(
                        TAG,
                        "inspectMedia timeout-before-ytdlp jobId=$inspectJobId elapsedMs=$elapsed net=[${buildNetworkDiagSnapshot()}]"
                    )
                    return@withTimeout AppResult.Error(
                        code = "TIMEOUT",
                        message = "Embedded media inspection timed out after ${effectiveTimeoutMs / 1000}s while contacting Instagram. Check network connectivity or retry.",
                        retryable = true
                    )
                }

                val ytdlpBudgetSec = ((remainingBeforeYtDlp - 1_000L).coerceAtLeast(5_000L) / 1000.0).coerceAtMost(35.0)
                val rawJson = runCancellablePythonCall(jobId = inspectJobId) {
                    val started = pythonBridge.ensureStarted(appContext)
                    if (!started) {
                        return@runCancellablePythonCall """{"ok":false,"errorCode":"PYTHON_INIT_FAILED","message":"Embedded Python runtime failed to initialize on device.","retryable":true}"""
                    }
                    val workDir = Hasyim56ChaquopyRuntime.resolveWorkDir(appContext).absolutePath
                    val ffmpegPath = Hasyim56ChaquopyRuntime.resolveOptionalFfmpegPath(appContext)
                    val preferIpv4 = netStartState.shouldPreferIpv4
                    pythonBridge.callEngine(
                        "inspect_media_hasyim56",
                        normalizedUrl,
                        workDir,
                        ffmpegPath,
                        streamMuxer.isAvailable,
                        inspectJobId,
                        ytdlpBudgetSec,
                        preferIpv4
                    )
                }
                val ytdlpResult = parseInspectResult(rawJson, inspectJobId)
                if (
                    ytdlpResult is AppResult.Error &&
                    isIg &&
                    !triedInstaloader &&
                    instaloaderBridge != null &&
                    isNoVideoError(ytdlpResult.code, ytdlpResult.message)
                ) {
                    val remainingForFallback = deadlineMs - (System.nanoTime() / 1_000_000L)
                    if (remainingForFallback >= 4_000L) {
                        val fallback = inspectWithInstaloader(
                            normalizedUrl = normalizedUrl,
                            budgetMs = minOf(15_000L, remainingForFallback - 500L),
                            jobId = "${inspectJobId}_ig_fb"
                        )
                        if (fallback is InstaloaderDetectOutcome.UseInstaloader) {
                            return@withTimeout AppResult.Success(fallback.metadata)
                        }
                    }
                }
                val elapsed = (System.nanoTime() / 1_000_000L) - startedAtMs
                when (ytdlpResult) {
                    is AppResult.Success -> InstaFlowLog.i(
                        TAG,
                        "inspectMedia ok jobId=$inspectJobId engine=ytdlp platform=$platformLabel elapsedMs=$elapsed"
                    )
                    is AppResult.Error -> InstaFlowLog.w(
                        TAG,
                        "inspectMedia fail jobId=$inspectJobId engine=ytdlp platform=$platformLabel code=${ytdlpResult.code} retryable=${ytdlpResult.retryable} elapsedMs=$elapsed net=[${buildNetworkDiagSnapshot()}]"
                    )
                }
                ytdlpResult
            }
        } catch (ce: CancellationException) {
            cancelJob(inspectJobId)
            cancelJob(igJobId)
            val elapsed = (System.nanoTime() / 1_000_000L) - startedAtMs
            if (ce is TimeoutCancellationException) {
                val endNetState = inspectActiveNetworkState()
                InstaFlowLog.w(
                    TAG,
                    "inspectMedia outer-timeout jobId=$inspectJobId platform=$platformLabel elapsedMs=$elapsed net=[${endNetState.diag}]"
                )
                val netHint = formatNetworkHintSuffix(endNetState)
                AppResult.Error(
                    code = "TIMEOUT",
                    message = "Embedded media inspection timed out after ${effectiveTimeoutMs / 1000}s$netHint. Check network connectivity or retry.",
                    retryable = true
                )
            } else {
                InstaFlowLog.d(TAG, "inspectMedia cancelled jobId=$inspectJobId platform=$platformLabel elapsedMs=$elapsed")
                throw ce
            }
        } catch (t: Throwable) {
            val elapsed = (System.nanoTime() / 1_000_000L) - startedAtMs
            InstaFlowLog.e(
                TAG,
                "inspectMedia exception jobId=$inspectJobId platform=$platformLabel elapsedMs=$elapsed net=[${buildNetworkDiagSnapshot()}]",
                t
            )
            AppResult.Error(
                code = "INTERNAL_ERROR",
                message = t.message ?: "Embedded yt-dlp metadata inspection error",
                retryable = true
            )
        }
    }

    suspend fun downloadMedia(
        jobId: String,
        normalizedUrl: String,
        formatId: String,
        timeoutMs: Long = DEFAULT_STALL_TIMEOUT_MS,
        audioTrackId: String? = null,
        onProgress: (progress: Int, bytesDownloaded: Long, totalBytes: Long, stage: String) -> Unit = { _, _, _, _ -> }
    ): Result<Hasyim56LocalDownloadOutput> = withContext(ioDispatcher) {
        val effectiveStallMs = timeoutMs.coerceIn(15_000L, 600_000L)
        val effectiveMaxTotalMs = maxOf(effectiveStallMs, MAX_TOTAL_DOWNLOAD_TIMEOUT_MS)
        val currentStallMs = AtomicLong(effectiveStallMs)
        val lastActivityAtMs = AtomicLong(System.nanoTime() / 1_000_000L)
        val markActivity: (String) -> Unit = { stage ->
            lastActivityAtMs.set(System.nanoTime() / 1_000_000L)
            if (stage.equals("MERGING", ignoreCase = true)) {
                currentStallMs.set(maxOf(effectiveStallMs, MERGING_STALL_TIMEOUT_MS))
            } else {
                currentStallMs.set(effectiveStallMs)
            }
        }
        try {
            withActivityWatchdog(
                stallTimeoutMsProvider = { currentStallMs.get() },
                maxTotalTimeoutMs = effectiveMaxTotalMs,
                lastActivityAtMs = lastActivityAtMs
            ) {
                val shouldUseInstaloaderDirect = instaloaderBridge != null &&
                    isInstagramUrl(normalizedUrl) &&
                    isInstaloaderFormatId(formatId)

                if (shouldUseInstaloaderDirect) {
                    val skipVideos = formatId.equals(FORMAT_CAROUSEL_IMAGES, ignoreCase = true)
                    return@withActivityWatchdog downloadWithInstaloader(
                        jobId = jobId,
                        normalizedUrl = normalizedUrl,
                        skipVideos = skipVideos,
                        markActivity = markActivity,
                        onProgress = onProgress
                    )
                }

                val rawResult = runCancellablePythonCall(jobId = jobId) {
                    val started = pythonBridge.ensureStarted(appContext)
                    if (!started) {
                        throw IllegalStateException("PYTHON_INIT_FAILED: Embedded Python runtime failed to initialize")
                    }
                    markActivity("INITIALIZING")

                    val workDir = Hasyim56ChaquopyRuntime.resolveWorkDir(appContext).absolutePath
                    val ffmpegPath = Hasyim56ChaquopyRuntime.resolveOptionalFfmpegPath(appContext)

                    val callback = object : Hasyim56ProgressCallback {
                        override fun onProgress(payloadJson: String) {
                            runCatching {
                                val obj = JSONObject(payloadJson)
                                val stage = obj.optString("stage", "DOWNLOADING")
                                markActivity(stage)
                                onProgress(
                                    obj.optInt("progress", 0).coerceIn(0, 95),
                                    obj.optLong("bytesDownloaded", 0L),
                                    obj.optLong("totalBytes", 0L),
                                    stage
                                )
                            }
                        }
                    }

                    val selectedAudio = audioTrackId?.trim()?.takeIf { it.isNotEmpty() }
                    if (selectedAudio != null) {
                        pythonBridge.callEngine(
                            "start_download_hasyim56",
                            jobId,
                            normalizedUrl,
                            workDir,
                            formatId,
                            ffmpegPath,
                            callback,
                            streamMuxer.isAvailable,
                            selectedAudio
                        )
                    } else {
                        pythonBridge.callEngine(
                            "start_download_hasyim56",
                            jobId,
                            normalizedUrl,
                            workDir,
                            formatId,
                            ffmpegPath,
                            callback,
                            streamMuxer.isAvailable
                        )
                    }
                }
                val obj = JSONObject(rawResult)
                if (!obj.optBoolean("ok", false)) {
                    val code = obj.optString("errorCode", "INTERNAL_ERROR")
                    val msg = obj.optString("message", "Embedded yt-dlp download failed")
                    if (instaloaderBridge != null && isInstagramUrl(normalizedUrl) && isNoVideoError(code, msg)) {
                        return@withActivityWatchdog downloadWithInstaloader(
                            jobId = jobId,
                            normalizedUrl = normalizedUrl,
                            skipVideos = false,
                            markActivity = markActivity,
                            onProgress = onProgress
                        )
                    }
                    return@withActivityWatchdog Result.failure(IllegalStateException("$code: $msg"))
                }

                val defaultContainer = if (formatId.startsWith("audio_", ignoreCase = true)) "m4a" else "mp4"
                val parsedPlatform = obj.optString("platform", "").takeIf { it.isNotBlank() }?.let {
                    MediaPlatform.fromId(it)
                } ?: TikTokUrlValidator.detectPlatform(normalizedUrl)
                val parsedFolder = obj.optString("targetFolder", "").takeIf {
                    it.isNotBlank() && it != "null"
                } ?: when (parsedPlatform) {
                    MediaPlatform.TIKTOK -> TikTokUrlValidator.TIKTOK_FOLDER_NAME
                    MediaPlatform.FACEBOOK -> FacebookUrlValidator.FACEBOOK_FOLDER_NAME
                    MediaPlatform.YOUTUBE -> YouTubeUrlValidator.YOUTUBE_FOLDER_NAME
                    MediaPlatform.INSTAGRAM -> null
                }

                if (obj.optBoolean("requiresMux", false)) {
                    val videoPath = obj.optString("videoFilePath", "")
                    val audioPath = obj.optString("audioFilePath", "")
                    val outputPath = obj.optString("filePath", "")
                    val videoFile = if (videoPath.isNotBlank()) File(videoPath) else null
                    val audioFile = if (audioPath.isNotBlank()) File(audioPath) else null
                    if (videoFile == null || audioFile == null || outputPath.isBlank()) {
                        runCatching { videoFile?.delete() }
                        runCatching { audioFile?.delete() }
                        return@withActivityWatchdog Result.failure(
                            IllegalStateException("INPUT_INVALID: Missing separate video/audio stream paths for merge")
                        )
                    }
                    val targetOutputFile = File(outputPath)
                    val combinedInputBytes = (videoFile.length() + audioFile.length())
                        .coerceAtLeast(obj.optLong("sizeBytes", 0L))
                    markActivity("MERGING")
                    onProgress(89, combinedInputBytes, combinedInputBytes, "MERGING")
                    val merged = try {
                        streamMuxer.mergeVideoAndAudio(
                            jobId = jobId,
                            videoFile = videoFile,
                            audioFile = audioFile,
                            outputFile = targetOutputFile,
                            cleanupInputs = true
                        ) { muxPct ->
                            markActivity("MERGING")
                            val mapped = (89 + (muxPct.coerceIn(0, 100) * 6) / 100).coerceIn(89, 95)
                            onProgress(mapped, combinedInputBytes, combinedInputBytes, "MERGING")
                        }
                    } catch (e: Hasyim56MuxException) {
                        return@withActivityWatchdog Result.failure(IllegalStateException("${e.code}: ${e.message}", e))
                    }
                    return@withActivityWatchdog Result.success(
                        Hasyim56LocalDownloadOutput(
                            file = merged.outputFile,
                            fileName = obj.optString("fileName", merged.outputFile.name),
                            container = "mp4",
                            sizeBytes = merged.sizeBytes,
                            platform = parsedPlatform,
                            targetFolder = parsedFolder
                        )
                    )
                }

                val tempFile = File(obj.getString("filePath"))
                if (!tempFile.isFile || !tempFile.canRead() || tempFile.length() <= 0L) {
                    return@withActivityWatchdog Result.failure(
                        IllegalStateException("OUTPUT_INVALID: Downloaded media file is empty or unreadable")
                    )
                }
                val lowerName = tempFile.name.lowercase()
                if (lowerName.endsWith(".part") || lowerName.endsWith(".ytdl") || lowerName.endsWith(".tmp") || lowerName.endsWith(".aria2")) {
                    return@withActivityWatchdog Result.failure(
                        IllegalStateException("OUTPUT_INVALID: Downloaded file is still a temporary partial artifact")
                    )
                }
                val probeBackend = streamMuxer.probeBackend
                val isAudioRequest = formatId.startsWith("audio_", ignoreCase = true)
                if (parsedPlatform == MediaPlatform.TIKTOK) {
                    val finalCheck = Hasyim56TikTokMediaHelper.inspectFinalFile(
                        file = tempFile,
                        fallbackInfo = Hasyim56TikTokMediaHelper.parseFinalFileInfo(obj.optJSONObject("finalFileInfo")),
                        probeBackend = probeBackend
                    )
                    if (!finalCheck.valid) {
                        return@withActivityWatchdog Result.failure(
                            IllegalStateException("OUTPUT_INVALID: ${finalCheck.validationMessage}")
                        )
                    }
                } else if (parsedPlatform == MediaPlatform.FACEBOOK) {
                    val finalCheck = Hasyim56FacebookMediaHelper.inspectFinalFile(
                        file = tempFile,
                        fallbackInfo = Hasyim56FacebookMediaHelper.parseFinalFileInfo(obj.optJSONObject("finalFileInfo")),
                        probeBackend = probeBackend
                    )
                    if (!finalCheck.valid) {
                        return@withActivityWatchdog Result.failure(
                            IllegalStateException("OUTPUT_INVALID: ${finalCheck.validationMessage}")
                        )
                    }
                } else if (parsedPlatform == MediaPlatform.INSTAGRAM) {
                    val probed = runCatching { probeBackend.probeMedia(tempFile.absolutePath) }.getOrNull()
                    if (probed != null) {
                        if (!probed.hasVideo && !probed.hasAudio) {
                            return@withActivityWatchdog Result.failure(
                                IllegalStateException("OUTPUT_INVALID: Downloaded Instagram file contains no readable video or audio stream.")
                            )
                        }
                        if (!isAudioRequest && probed.hasVideo && (probed.displayWidth <= 0 || probed.displayHeight <= 0)) {
                            return@withActivityWatchdog Result.failure(
                                IllegalStateException("OUTPUT_INVALID: Downloaded Instagram video has invalid dimensions (0x0).")
                            )
                        }
                        if (isAudioRequest && !probed.hasAudio) {
                            return@withActivityWatchdog Result.failure(
                                IllegalStateException("OUTPUT_INVALID: Downloaded Instagram audio file contains no audio stream.")
                            )
                        }
                    }
                }

                Result.success(
                    Hasyim56LocalDownloadOutput(
                        file = tempFile,
                        fileName = obj.optString("fileName", tempFile.name),
                        container = obj.optString("container", defaultContainer),
                        sizeBytes = obj.optLong("sizeBytes", tempFile.length()),
                        platform = parsedPlatform,
                        targetFolder = parsedFolder
                    )
                )
            }
        } catch (ce: CancellationException) {
            if (ce is DownloadStallTimeoutException) {
                cancelJob(jobId)
                Result.failure(IllegalStateException("TIMEOUT: ${ce.message}"))
            } else if (ce is TimeoutCancellationException) {
                cancelJob(jobId)
                Result.failure(IllegalStateException("TIMEOUT: Embedded download timed out after ${effectiveStallMs / 1000L}s"))
            } else {
                cancelJob(jobId)
                throw ce
            }
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    fun cancelJob(jobId: String) {
        runCatching { streamMuxer.cancelJob(jobId) }
        runCatching {
            if (pythonBridge.isStarted) {
                pythonBridge.callEngine("cancel_job_hasyim56", jobId)
            }
        }
        runCatching {
            if (instaloaderBridge?.isStarted == true) {
                instaloaderBridge.callInstaloader("cancel_instaloader_job_hasyim56", jobId)
            }
        }
    }

    private sealed interface InstaloaderDetectOutcome {
        data class UseInstaloader(val metadata: MediaMetadata) : InstaloaderDetectOutcome
        data object UseYtDlp : InstaloaderDetectOutcome
        data object FallbackToYtDlp : InstaloaderDetectOutcome
        data class TerminalError(val error: AppResult.Error) : InstaloaderDetectOutcome
    }

    private fun isNoVideoError(code: String, message: String): Boolean {
        val upperCode = code.uppercase()
        if (upperCode == "NO_VIDEO_MEDIA" || upperCode == "FORMAT_UNAVAILABLE") return true
        val lower = message.lowercase()
        return lower.contains("no video in this post") ||
            lower.contains("doesn't contain any video") ||
            lower.contains("does not contain any video")
    }

    private suspend fun inspectWithInstaloader(
        normalizedUrl: String,
        budgetMs: Long = 18_000L,
        jobId: String = "insp_ig_${UUID.randomUUID().toString().replace("-", "").take(10)}"
    ): InstaloaderDetectOutcome {
        val bridge = instaloaderBridge ?: return InstaloaderDetectOutcome.FallbackToYtDlp
        val effectiveBudgetMs = budgetMs.coerceIn(3_000L, 30_000L)
        val timeoutSec = ((effectiveBudgetMs - 500L).coerceAtLeast(3_000L) / 1000.0).coerceAtMost(25.0)
        return try {
            withTimeout(effectiveBudgetMs) {
                val rawJson = runCancellablePythonCall(jobId = jobId) {
                    val started = bridge.ensureStarted(appContext)
                    if (!started) {
                        return@runCancellablePythonCall """{"ok":false,"errorCode":"INSTALOADER_UNAVAILABLE","message":"Instaloader runtime failed to initialize.","retryable":true}"""
                    }
                    val workDir = Hasyim56InstaloaderBridge.resolveWorkDir(appContext).absolutePath
                    bridge.callInstaloader(
                        "detect_instagram_media_type_hasyim56",
                        normalizedUrl,
                        workDir,
                        25,
                        jobId,
                        timeoutSec
                    )
                }
                val obj = JSONObject(rawJson)
                if (!obj.optBoolean("ok", false)) {
                    val code = obj.optString("errorCode", "INTERNAL_ERROR")
                    val category = obj.optString("errorCategory", code)
                    val httpStatus = if (obj.has("httpStatus") && !obj.isNull("httpStatus")) obj.optInt("httpStatus") else -1
                    val elapsedMs = obj.optInt("elapsedMs", -1)
                    val attempts = obj.optJSONArray("networkAttempts")?.toString() ?: "[]"
                    val msg = obj.optString("message", "Instaloader inspection failed")
                    InstaFlowLog.w(
                        TAG,
                        "inspectWithInstaloader fail jobId=$jobId code=$code category=$category http=$httpStatus elapsedMs=$elapsedMs attempts=$attempts"
                    )
                    return@withTimeout if (code == "INVALID_URL" || code == "ACCESS_DENIED" || code == "MEDIA_UNAVAILABLE") {
                        InstaloaderDetectOutcome.TerminalError(
                            AppResult.Error(code = code, message = msg, retryable = false)
                        )
                    } else {
                        InstaloaderDetectOutcome.FallbackToYtDlp
                    }
                }

                val typename = obj.optString("typename", "GraphImage")
                val recommended = obj.optString("recommendedEngine", "")
                val isVideoOnly = obj.optBoolean("isVideoOnly", false)
                if (recommended == "ytdlp" || isVideoOnly || typename.equals("GraphVideo", ignoreCase = true)) {
                    return@withTimeout InstaloaderDetectOutcome.UseYtDlp
                }

                InstaloaderDetectOutcome.UseInstaloader(parseInstaloaderMetadata(obj, normalizedUrl))
            }
        } catch (_: TimeoutCancellationException) {
            cancelJob(jobId)
            InstaFlowLog.w(TAG, "inspectWithInstaloader outer-timeout jobId=$jobId budgetMs=$effectiveBudgetMs")
            InstaloaderDetectOutcome.FallbackToYtDlp
        } catch (ce: CancellationException) {
            cancelJob(jobId)
            throw ce
        } catch (t: Throwable) {
            InstaFlowLog.w(TAG, "inspectWithInstaloader exception jobId=$jobId", t)
            InstaloaderDetectOutcome.FallbackToYtDlp
        }
    }

    private fun parseInstaloaderMetadata(obj: JSONObject, fallbackUrl: String): MediaMetadata {
        val normalizedUrlOut = obj.optString("normalizedUrl", fallbackUrl).ifBlank { fallbackUrl }
        val postId = obj.optString("postId", obj.optString("shortcode", "post"))
        val isCarousel = obj.optBoolean("isCarousel", false)
        val isMixedMedia = obj.optBoolean("isMixedMedia", false)
        val imageCount = obj.optInt("imageCount", 0)
        val videoCount = obj.optInt("videoCount", 0)
        val itemsArr = obj.optJSONArray("items") ?: JSONArray()
        val firstExt = itemsArr.optJSONObject(0)
            ?.optString("extension", "jpg")
            ?.ifBlank { "jpg" }
            ?: "jpg"
        val thumbRaw = obj.optString("thumbnailUrl", "").takeIf { it.isNotBlank() && it != "null" }
            ?: itemsArr.optJSONObject(0)?.optString("displayUrl", "")?.takeIf { it.isNotBlank() && it != "null" }
        val embedRaw = obj.optString("embedUrl", "").takeIf { it.isNotBlank() && it != "null" }
            ?: "${normalizedUrlOut.trimEnd('/')}/embed/captioned/"

        val mediaType = when {
            isCarousel || (imageCount + videoCount) > 1 -> MediaType.CAROUSEL
            else -> MediaType.POST
        }

        val formats = buildList {
            when {
                isMixedMedia -> {
                    add(
                        MediaFormat(
                            id = FORMAT_CAROUSEL_ALL,
                            label = "All Media ($imageCount img, $videoCount vid)",
                            container = firstExt,
                            resolution = "Original",
                            codec = "Original (Mixed)",
                            sizeBytes = 0L,
                            hasAudio = true,
                            isAudioOnly = false,
                            sizeSource = "unknown",
                            qualityTag = "ALL"
                        )
                    )
                    add(
                        MediaFormat(
                            id = FORMAT_CAROUSEL_IMAGES,
                            label = "Images Only ($imageCount slides)",
                            container = firstExt,
                            resolution = "Original",
                            codec = "Original Image",
                            sizeBytes = 0L,
                            hasAudio = false,
                            isAudioOnly = false,
                            sizeSource = "unknown",
                            qualityTag = "IMAGES"
                        )
                    )
                }
                mediaType == MediaType.CAROUSEL -> {
                    val count = imageCount.coerceAtLeast(itemsArr.length()).coerceAtLeast(1)
                    add(
                        MediaFormat(
                            id = FORMAT_CAROUSEL_IMAGES,
                            label = "All Images ($count slides)",
                            container = firstExt,
                            resolution = "Original",
                            codec = "Original Image",
                            sizeBytes = 0L,
                            hasAudio = false,
                            isAudioOnly = false,
                            sizeSource = "unknown",
                            qualityTag = "ORIGINAL"
                        )
                    )
                }
                else -> {
                    add(
                        MediaFormat(
                            id = FORMAT_ORIGINAL_IMAGE,
                            label = "Original Image (${firstExt.uppercase()})",
                            container = firstExt,
                            resolution = "Original",
                            codec = "Original Image",
                            sizeBytes = 0L,
                            hasAudio = false,
                            isAudioOnly = false,
                            sizeSource = "unknown",
                            qualityTag = "ORIGINAL"
                        )
                    )
                }
            }
        }

        return MediaMetadata(
            postId = postId,
            normalizedUrl = normalizedUrlOut,
            mediaType = mediaType,
            authorHandle = obj.optString("authorHandle", "@instagram_creator"),
            authorName = obj.optString("authorName", "Instagram Creator"),
            caption = obj.optString("caption", ""),
            thumbnailUrl = thumbRaw,
            durationSec = 0.0,
            publishedAt = obj.optString("publishedAt", ""),
            sourceMode = obj.optString("sourceMode", if (isMixedMedia) "instaloader_hybrid" else "instaloader_python_api"),
            requiresAuth = false,
            formats = formats,
            embedUrl = embedRaw,
            availableMaxAudioKbps = 0,
            platform = MediaPlatform.INSTAGRAM,
            targetFolder = obj.optString("targetFolder", Hasyim56InstaloaderBridge.DEFAULT_SUBFOLDER)
                .takeIf { it.isNotBlank() && it != "null" }
                ?: Hasyim56InstaloaderBridge.DEFAULT_SUBFOLDER
        )
    }

    private suspend fun downloadWithInstaloader(
        jobId: String,
        normalizedUrl: String,
        skipVideos: Boolean,
        markActivity: (String) -> Unit,
        onProgress: (progress: Int, bytesDownloaded: Long, totalBytes: Long, stage: String) -> Unit
    ): Result<Hasyim56LocalDownloadOutput> {
        val bridge = instaloaderBridge
            ?: return Result.failure(IllegalStateException("INSTALOADER_UNAVAILABLE: Instaloader bridge is not configured"))

        val rawResult = runCancellablePythonCall(jobId = jobId) {
            val started = bridge.ensureStarted(appContext)
            if (!started) {
                throw IllegalStateException("PYTHON_INIT_FAILED: Embedded Python runtime failed to initialize")
            }
            markActivity("INITIALIZING")
            val workDir = Hasyim56InstaloaderBridge.resolveWorkDir(appContext).absolutePath
            val optionsJson = JSONObject().apply {
                put("saveCaption", true)
                put("saveMetadata", true)
                put("skipDuplicates", false)
                put("skipVideos", skipVideos)
            }.toString()

            val callback = object : Hasyim56ProgressCallback {
                override fun onProgress(payloadJson: String) {
                    runCatching {
                        val obj = JSONObject(payloadJson)
                        val stage = obj.optString("stage", "DOWNLOADING")
                        markActivity(stage)
                        onProgress(
                            obj.optInt("progress", 0).coerceIn(0, 95),
                            obj.optLong("bytesDownloaded", 0L),
                            obj.optLong("totalBytes", 0L),
                            stage
                        )
                    }
                }
            }

            bridge.callInstaloader(
                "download_images_hasyim56",
                jobId,
                normalizedUrl,
                workDir,
                optionsJson,
                callback
            )
        }

        val obj = JSONObject(rawResult)
        if (!obj.optBoolean("ok", false)) {
            val code = obj.optString("errorCode", "INTERNAL_ERROR")
            val msg = obj.optString("message", "Instaloader download failed")
            return Result.failure(IllegalStateException("$code: $msg"))
        }

        val filesArr = obj.optJSONArray("files") ?: JSONArray()
        val mediaItems = buildList {
            for (i in 0 until filesArr.length()) {
                val entry = filesArr.optJSONObject(i) ?: continue
                val kind = entry.optString("kind", "").lowercase()
                if (kind != "image" && kind != "video") continue
                val path = entry.optString("filePath", "")
                val f = File(path)
                if (!f.isFile || !f.canRead() || f.length() <= 0L) continue
                val fName = entry.optString("fileName", f.name)
                val ext = fName.substringAfterLast('.', if (kind == "video") "mp4" else "jpg").lowercase()
                add(
                    Hasyim56LocalExtraOutput(
                        file = f,
                        fileName = fName,
                        container = ext,
                        sizeBytes = entry.optLong("sizeBytes", f.length()).coerceAtLeast(f.length()),
                        index = entry.optInt("index", i + 1),
                        kind = kind
                    )
                )
            }
        }.sortedBy { it.index }

        if (mediaItems.isEmpty()) {
            return Result.failure(
                IllegalStateException("OUTPUT_INVALID: Instaloader returned no readable image or video files")
            )
        }

        val primary = mediaItems.first()
        val totalSize = mediaItems.sumOf { it.sizeBytes }
        val targetFolder = obj.optString("targetFolder", Hasyim56InstaloaderBridge.DEFAULT_SUBFOLDER)
            .takeIf { it.isNotBlank() && it != "null" }
            ?: Hasyim56InstaloaderBridge.DEFAULT_SUBFOLDER

        return Result.success(
            Hasyim56LocalDownloadOutput(
                file = primary.file,
                fileName = primary.fileName,
                container = primary.container,
                sizeBytes = totalSize,
                platform = MediaPlatform.INSTAGRAM,
                targetFolder = targetFolder,
                additionalFiles = mediaItems.drop(1)
            )
        )
    }

    private fun parseInspectResult(rawJson: String, jobId: String = ""): AppResult<MediaMetadata> {
        val obj = JSONObject(rawJson)
        if (!obj.optBoolean("ok", false)) {
            val code = obj.optString("errorCode", "INSPECT_ERROR")
            val category = obj.optString("errorCategory", code)
            val httpStatus = if (obj.has("httpStatus") && !obj.isNull("httpStatus")) obj.optInt("httpStatus") else -1
            val elapsedMs = obj.optInt("elapsedMs", -1)
            val forceIpv4 = if (obj.has("forceIpv4") && !obj.isNull("forceIpv4")) obj.optBoolean("forceIpv4").toString() else "n/a"
            val attempts = obj.optJSONArray("networkAttempts")?.toString() ?: "[]"
            InstaFlowLog.w(
                TAG,
                "parseInspectResult error jobId=$jobId code=$code category=$category http=$httpStatus elapsedMs=$elapsedMs forceIpv4=$forceIpv4 attempts=$attempts"
            )
            return AppResult.Error(
                code = code,
                message = obj.optString("message", "Unable to inspect media metadata"),
                retryable = obj.optBoolean("retryable", true)
            )
        }

        val mediaType = runCatching {
            MediaType.valueOf(obj.optString("mediaType", "REEL"))
        }.getOrDefault(MediaType.REEL)

        val thumbRaw = obj.optString("thumbnailUrl", "").takeIf {
            it.isNotBlank() && it != "null"
        }
        val embedRaw = obj.optString("embedUrl", "").takeIf {
            it.isNotBlank() && it != "null"
        }

        val normalizedUrlOut = obj.getString("normalizedUrl")
        val parsedPlatform = obj.optString("platform", "").takeIf { it.isNotBlank() }?.let {
            MediaPlatform.fromId(it)
        } ?: TikTokUrlValidator.detectPlatform(normalizedUrlOut)
        val parsedFolder = obj.optString("targetFolder", "").takeIf {
            it.isNotBlank() && it != "null"
        } ?: when (parsedPlatform) {
            MediaPlatform.TIKTOK -> TikTokUrlValidator.TIKTOK_FOLDER_NAME
            MediaPlatform.FACEBOOK -> FacebookUrlValidator.FACEBOOK_FOLDER_NAME
            MediaPlatform.YOUTUBE -> YouTubeUrlValidator.YOUTUBE_FOLDER_NAME
            MediaPlatform.INSTAGRAM -> null
        }
        val defaultHandle = when (parsedPlatform) {
            MediaPlatform.TIKTOK -> "@tiktok_creator"
            MediaPlatform.FACEBOOK -> "@facebook_creator"
            MediaPlatform.YOUTUBE -> "@youtube_creator"
            MediaPlatform.INSTAGRAM -> "@instagram_creator"
        }
        val defaultName = when (parsedPlatform) {
            MediaPlatform.TIKTOK -> "TikTok Creator"
            MediaPlatform.FACEBOOK -> "Facebook Creator"
            MediaPlatform.YOUTUBE -> "YouTube Creator"
            MediaPlatform.INSTAGRAM -> "Instagram Creator"
        }

        val formatsArr = obj.optJSONArray("formats") ?: JSONArray()
        val formats = buildList {
            for (i in 0 until formatsArr.length()) {
                val item = formatsArr.optJSONObject(i) ?: continue
                val resolvedId = item.optString("id", "").ifBlank {
                    item.optString("formatId", "hd_1080p")
                }
                val vcodec = item.optString("vcodec", "").takeIf { it.isNotBlank() && it != "null" }
                val acodec = item.optString("acodec", "").takeIf { it.isNotBlank() && it != "null" }
                val fallbackCodec = when {
                    vcodec != null && acodec != null && vcodec != "none" && acodec != "none" -> "$vcodec + $acodec"
                    vcodec != null && vcodec != "none" -> vcodec
                    acodec != null && acodec != "none" -> acodec
                    else -> ""
                }
                val resolvedCodec = item.optString("codec", "").ifBlank { fallbackCodec }
                val width = item.optInt("width", 0)
                val height = item.optInt("height", 0)
                val isAudioOnly = item.optBoolean("isAudioOnly", false)
                val resolvedRes = item.optString("resolution", "").ifBlank {
                    if (width > 0 && height > 0) "${width}x$height" else if (isAudioOnly) "audio only" else ""
                }
                val resolvedHasAudio = when {
                    item.has("hasAudio") && !item.isNull("hasAudio") -> item.optBoolean("hasAudio", false)
                    isAudioOnly -> true
                    acodec != null -> !acodec.equals("none", ignoreCase = true)
                    else -> false
                }
                val resolvedContainer = item.optString("container", "").ifBlank {
                    if (isAudioOnly) "m4a" else "mp4"
                }
                add(
                    MediaFormat(
                        id = resolvedId,
                        label = item.optString("label", resolvedId),
                        container = resolvedContainer,
                        resolution = resolvedRes,
                        codec = resolvedCodec,
                        sizeBytes = item.optLong("sizeBytes", 0L),
                        hasAudio = resolvedHasAudio,
                        isAudioOnly = isAudioOnly,
                        sizeEstimated = item.optBoolean("sizeEstimated", false),
                        sizeSource = item.optString("sizeSource", "unknown"),
                        bitrateKbps = item.optInt("bitrateKbps", 0),
                        verifiedBitrate = item.optBoolean("verifiedBitrate", false),
                        qualityTag = item.optString("qualityTag", item.optString("tier", "")),
                        fps = if (item.has("fps") && !item.isNull("fps")) item.optDouble("fps") else null,
                        dynamicRange = item.optString("dynamicRange", "").takeIf { it.isNotBlank() && it != "null" },
                        aspectRatio = item.optString("aspectRatio", "").takeIf { it.isNotBlank() && it != "null" },
                        rawFormatId = item.optString("rawFormatId", "").takeIf { it.isNotBlank() && it != "null" },
                        formatNote = item.optString("formatNote", "").takeIf { it.isNotBlank() && it != "null" },
                        protocol = item.optString("protocol", "").takeIf { it.isNotBlank() && it != "null" },
                        audioSampleRate = if (item.has("audioSampleRate") && !item.isNull("audioSampleRate")) item.optInt("audioSampleRate") else null,
                        audioChannels = if (item.has("audioChannels") && !item.isNull("audioChannels")) item.optInt("audioChannels") else null,
                        watermarked = if (item.has("watermarked") && !item.isNull("watermarked")) item.optBoolean("watermarked") else null
                    )
                )
            }
        }

        val audioTracksArr = obj.optJSONArray("audioTracks") ?: JSONArray()
        val audioTracks = buildList {
            for (i in 0 until audioTracksArr.length()) {
                val track = audioTracksArr.optJSONObject(i) ?: continue
                val trackId = track.optString("id", "").ifBlank {
                    track.optString("formatId", "")
                }.trim()
                if (trackId.isEmpty()) continue
                add(
                    AudioTrackOption(
                        id = trackId,
                        formatId = track.optString("formatId", trackId).ifBlank { trackId },
                        language = track.optString("language", "").takeIf { it != "null" }.orEmpty(),
                        languageName = track.optString("languageName", "Unknown").ifBlank { "Unknown" },
                        formatNote = track.optString("formatNote", "").takeIf { it != "null" }.orEmpty(),
                        codec = track.optString("codec", "").takeIf { it != "null" }.orEmpty(),
                        container = track.optString("container", "").takeIf { it != "null" }.orEmpty(),
                        bitrateKbps = track.optInt("bitrateKbps", 0),
                        sampleRate = if (track.has("sampleRate") && !track.isNull("sampleRate")) track.optInt("sampleRate") else null,
                        channels = if (track.has("channels") && !track.isNull("channels")) track.optInt("channels") else null,
                        sizeBytes = track.optLong("sizeBytes", 0L),
                        sizeEstimated = track.optBoolean("sizeEstimated", false),
                        sizeSource = track.optString("sizeSource", "unknown"),
                        languagePreference = track.optInt("languagePreference", 0),
                        isOriginal = track.optBoolean("isOriginal", false),
                        isDefault = track.optBoolean("isDefault", false),
                        isAutoDubbed = track.optBoolean("isAutoDubbed", false),
                        label = track.optString("label", trackId).ifBlank { trackId }
                    )
                )
            }
        }

        val tikTokDetails = if (parsedPlatform == MediaPlatform.TIKTOK) {
            Hasyim56TikTokMediaHelper.parseInspectionMetadata(obj.optJSONObject("tikTokMetadata"))
        } else {
            null
        }
        val facebookDetails = if (parsedPlatform == MediaPlatform.FACEBOOK) {
            Hasyim56FacebookMediaHelper.parseInspectionMetadata(obj.optJSONObject("facebookMetadata"))
        } else {
            null
        }

        return AppResult.Success(
            MediaMetadata(
                postId = obj.getString("postId"),
                normalizedUrl = normalizedUrlOut,
                mediaType = mediaType,
                authorHandle = obj.optString("authorHandle", defaultHandle),
                authorName = obj.optString("authorName", defaultName),
                caption = obj.optString("caption", ""),
                thumbnailUrl = thumbRaw,
                durationSec = obj.optDouble("durationSec", 0.0).takeIf { !it.isNaN() && !it.isInfinite() && it >= 0.0 } ?: 0.0,
                publishedAt = obj.optString("publishedAt", ""),
                sourceMode = obj.optString("sourceMode", "embedded_ytdlp_chaquopy"),
                requiresAuth = obj.optBoolean("requiresAuth", false),
                formats = formats,
                embedUrl = embedRaw,
                availableMaxAudioKbps = obj.optInt("availableMaxAudioKbps", 0),
                platform = parsedPlatform,
                targetFolder = parsedFolder,
                tikTokDetails = tikTokDetails,
                facebookDetails = facebookDetails,
                audioTracks = audioTracks
            )
        )
    }
}
