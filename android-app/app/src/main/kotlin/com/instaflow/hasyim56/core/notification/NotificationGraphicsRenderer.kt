package com.instaflow.hasyim56.core.notification

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.annotation.ColorInt
import kotlin.math.max
import kotlin.math.min

/**
 * Pure Android Canvas renderer translating the Obsidian Island v2 HTML prototype's
 * layered ambient glow, abstract-curved sidebar, diagonal liquid progress bar with glowing lead orb,
 * live speed sparkline, and rounded media thumbnail into crisp API 26+ RemoteViews bitmaps.
 */
object NotificationGraphicsRenderer {

    private const val MAX_BG_CACHE_ENTRIES = 8
    private val bgCacheLock = Any()
    private val bgCache = object : LinkedHashMap<String, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean {
            return size > MAX_BG_CACHE_ENTRIES
        }
    }

    /**
     * Renders the rounded island card background with:
     * - Smooth vertical surface gradient
     * - Two soft ambient radial corner glows (--state-soft)
     * - Three translucent organic bottom wave curves (.dl-waves)
     * - Top specular highlight hairline (--highlight-top)
     * - Crisp outer hairline border
     *
     * Cached by theme/state/dimensions so rapid progress ticks never re-allocate
     * or redraw identical background bitmaps.
     */
    fun renderCardBackground(
        widthPx: Int,
        heightPx: Int,
        cornerRadiusPx: Float,
        palette: CustomNotificationPalette,
        strokeWidthPx: Float
    ): Bitmap {
        val w = max(8, widthPx)
        val h = max(8, heightPx)
        val cacheKey = "${palette.theme.id}|${palette.state.name}|$w|$h|${cornerRadiusPx.toBits()}|${strokeWidthPx.toBits()}"
        synchronized(bgCacheLock) {
            val cached = bgCache[cacheKey]
            if (cached != null && !cached.isRecycled) {
                return cached
            }
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val radius = min(cornerRadiusPx, min(w, h) / 2f)

        val clipPath = Path().apply {
            addRoundRect(rect, radius, radius, Path.Direction.CW)
        }
        canvas.save()
        canvas.clipPath(clipPath)

        // Base surface gradient
        val topSurface = if (palette.isDark) {
            CustomNotificationThemeResolver.compositeOver(
                CustomNotificationThemeResolver.withAlpha(palette.textPrimary, 0.03f),
                palette.islandBg
            )
        } else {
            palette.islandBg
        }
        val bottomSurface = if (palette.isDark) {
            CustomNotificationThemeResolver.compositeOver(
                CustomNotificationThemeResolver.withAlpha(Color.BLACK, 0.22f),
                palette.islandBg
            )
        } else {
            CustomNotificationThemeResolver.compositeOver(
                CustomNotificationThemeResolver.withAlpha(palette.textPrimary, 0.025f),
                palette.islandBg
            )
        }
        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, h.toFloat(), topSurface, bottomSurface, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(rect, basePaint)

        // Ambient radial glows (top-left & bottom-right)
        val glowAlpha1 = if (palette.isDark) 0.16f else 0.10f
        val glowAlpha2 = if (palette.isDark) 0.12f else 0.08f
        val glowPaint1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.20f,
                h * 0.14f,
                w * 0.48f,
                CustomNotificationThemeResolver.withAlpha(palette.stateAccent, glowAlpha1),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(rect, glowPaint1)

        val glowPaint2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.88f,
                h * 0.90f,
                w * 0.44f,
                CustomNotificationThemeResolver.withAlpha(palette.stateAccent, glowAlpha2),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(rect, glowPaint2)

        // Layered organic bottom waves (.dl-waves)
        val waveOpacityScale = when (palette.state) {
            NotificationDownloadState.PAUSED -> 0.55f
            NotificationDownloadState.FAILED, NotificationDownloadState.CANCELLED -> 0.7f
            else -> 1.0f
        }
        drawWave(
            canvas = canvas,
            w = w.toFloat(),
            h = h.toFloat(),
            baseY = h * 0.58f,
            amp1 = -h * 0.18f,
            amp2 = h * 0.14f,
            color = CustomNotificationThemeResolver.withAlpha(
                palette.stateAccent,
                (if (palette.isDark) 0.045f else 0.035f) * waveOpacityScale
            )
        )
        drawWave(
            canvas = canvas,
            w = w.toFloat(),
            h = h.toFloat(),
            baseY = h * 0.70f,
            amp1 = h * 0.13f,
            amp2 = -h * 0.16f,
            color = CustomNotificationThemeResolver.withAlpha(
                palette.stateAccent,
                (if (palette.isDark) 0.06f else 0.045f) * waveOpacityScale
            )
        )
        drawWave(
            canvas = canvas,
            w = w.toFloat(),
            h = h.toFloat(),
            baseY = h * 0.82f,
            amp1 = -h * 0.08f,
            amp2 = h * 0.10f,
            color = CustomNotificationThemeResolver.withAlpha(
                palette.stateAccent,
                (if (palette.isDark) 0.05f else 0.035f) * waveOpacityScale
            )
        )

        // Subtle top specular highlight hairline
        val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.topHighlight
            strokeWidth = max(1f, strokeWidthPx * 0.9f)
            style = Paint.Style.STROKE
        }
        canvas.drawLine(radius * 0.7f, strokeWidthPx, w - radius * 0.7f, strokeWidthPx, highlightPaint)
        canvas.restore()

        // Outer hairline border tinted with state accent
        val halfStroke = max(0.5f, strokeWidthPx / 2f)
        val borderRect = RectF(halfStroke, halfStroke, w - halfStroke, h - halfStroke)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, strokeWidthPx)
            color = palette.borderAccent
        }
        canvas.drawRoundRect(borderRect, radius - halfStroke, radius - halfStroke, borderPaint)
        synchronized(bgCacheLock) {
            bgCache[cacheKey] = bmp
        }
        return bmp
    }

    private fun drawWave(
        canvas: Canvas,
        w: Float,
        h: Float,
        baseY: Float,
        amp1: Float,
        amp2: Float,
        @ColorInt color: Int
    ) {
        val path = Path().apply {
            moveTo(0f, baseY)
            cubicTo(
                w * 0.22f, baseY + amp1,
                w * 0.42f, baseY + amp2,
                w * 0.64f, baseY + amp1 * 0.55f
            )
            cubicTo(
                w * 0.82f, baseY + amp2 * 0.75f,
                w * 0.94f, baseY - amp1 * 0.3f,
                w, baseY + amp1 * 0.25f
            )
            lineTo(w, h)
            lineTo(0f, h)
            close()
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.color = color
        }
        canvas.drawPath(path, paint)
    }

    /**
     * Renders the left abstract-curved interactive sidebar (.dl-sidebar) with:
     * - Recessed sidebar surface
     * - Right hairline divider
     * - 3 flowing Bezier curves (outer dashed, mid, inner)
     * - Left-edge active vertical rail track & filled progress indicator
     */
    fun renderSidebarArtwork(
        widthPx: Int,
        heightPx: Int,
        cornerRadiusPx: Float,
        palette: CustomNotificationPalette,
        progress: Int,
        railWidthPx: Float
    ): Bitmap {
        val w = max(12, widthPx)
        val h = max(24, heightPx)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val wf = w.toFloat()
        val hf = h.toFloat()

        // Clip left corners rounded to match card
        val clip = Path().apply {
            addRoundRect(
                RectF(0f, 0f, wf + cornerRadiusPx, hf),
                cornerRadiusPx,
                cornerRadiusPx,
                Path.Direction.CW
            )
        }
        canvas.save()
        canvas.clipPath(clip)

        // Recessed background
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.sidebarBg
        }
        canvas.drawRect(0f, 0f, wf, hf, bgPaint)

        // Outer dashed flowing curve
        val outerPath = Path().apply {
            moveTo(-wf * 0.22f, 0f)
            cubicTo(wf * 0.76f, hf * 0.24f, wf * 0.14f, hf * 0.52f, wf * 0.84f, hf * 0.78f)
            cubicTo(wf * 1.05f, hf * 0.88f, wf * 0.45f, hf * 0.95f, wf * 0.08f, hf)
        }
        val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1.2f, wf * 0.03f)
            strokeCap = Paint.Cap.ROUND
            color = CustomNotificationThemeResolver.withAlpha(palette.stateAccent, 0.30f)
            pathEffect = DashPathEffect(floatArrayOf(hf * 0.14f, hf * 0.06f), 0f)
        }
        canvas.drawPath(outerPath, outerPaint)

        // Mid breathing curve
        val midPath = Path().apply {
            moveTo(wf * 1.15f, hf * 0.08f)
            cubicTo(wf * 0.22f, hf * 0.30f, wf * 0.82f, hf * 0.56f, wf * 0.14f, hf * 0.82f)
            cubicTo(-wf * 0.04f, hf * 0.90f, wf * 0.40f, hf * 0.96f, wf * 0.90f, hf)
        }
        val midPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1.5f, wf * 0.036f)
            strokeCap = Paint.Cap.ROUND
            color = CustomNotificationThemeResolver.withAlpha(palette.stateAccent, 0.42f)
        }
        canvas.drawPath(midPath, midPaint)

        // Inner accent curve
        val innerPath = Path().apply {
            moveTo(wf * 0.50f, -hf * 0.02f)
            cubicTo(wf * 0.14f, hf * 0.22f, wf * 0.85f, hf * 0.46f, wf * 0.32f, hf * 0.72f)
            cubicTo(wf * 0.05f, hf * 0.85f, wf * 0.62f, hf * 0.94f, wf * 0.50f, hf * 1.03f)
        }
        val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1.8f, wf * 0.046f)
            strokeCap = Paint.Cap.ROUND
            color = CustomNotificationThemeResolver.withAlpha(palette.stateAccent, 0.22f)
        }
        canvas.drawPath(innerPath, innerPaint)

        // Active vertical progress rail along far-left edge
        val railPad = hf * 0.12f
        val railTop = railPad
        val railBottom = hf - railPad
        val railTrackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = CustomNotificationThemeResolver.withAlpha(palette.textPrimary, 0.12f)
        }
        val railRect = RectF(0f, railTop, railWidthPx, railBottom)
        canvas.drawRoundRect(railRect, railWidthPx / 2f, railWidthPx / 2f, railTrackPaint)

        val clampedPct = progress.coerceIn(0, 100) / 100f
        if (clampedPct > 0f) {
            val fillHeight = (railBottom - railTop) * clampedPct
            val fillRect = RectF(0f, railTop, railWidthPx, railTop + fillHeight)
            val fillGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = CustomNotificationThemeResolver.withAlpha(palette.stateAccent, 0.45f)
            }
            canvas.drawRoundRect(
                RectF(0f, railTop, railWidthPx * 2.1f, railTop + fillHeight),
                railWidthPx,
                railWidthPx,
                fillGlow
            )
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.stateAccent
            }
            canvas.drawRoundRect(fillRect, railWidthPx / 2f, railWidthPx / 2f, fillPaint)
        }

        // Right hairline divider
        val divPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.dividerColor
            strokeWidth = max(1f, railWidthPx * 0.4f)
        }
        canvas.drawLine(wf - 0.5f, 0f, wf - 0.5f, hf, divPaint)

        canvas.restore()
        return bmp
    }

    /**
     * Renders the capsule progress bar with metallic linear gradient, animated-phase diagonal stripes,
     * and the prototype's signature glowing leading orb at the exact progress tip.
     */
    fun renderProgressBarArtwork(
        widthPx: Int,
        heightPx: Int,
        progress: Int,
        palette: CustomNotificationPalette,
        showStripes: Boolean,
        showGlowHead: Boolean,
        stripePhasePx: Float = 0f
    ): Bitmap {
        val w = max(24, widthPx)
        val h = max(10, heightPx)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        val trackHeight = h * 0.60f
        val trackTop = (h - trackHeight) / 2f
        val trackBottom = trackTop + trackHeight
        val padH = h * 0.42f
        val trackLeft = padH
        val trackRight = w - padH
        val trackWidth = max(4f, trackRight - trackLeft)
        val trackRadius = trackHeight / 2f
        val trackRect = RectF(trackLeft, trackTop, trackRight, trackBottom)

        // Recessed track
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.trackBg
        }
        canvas.drawRoundRect(trackRect, trackRadius, trackRadius, trackPaint)

        val pct = progress.coerceIn(0, 100) / 100f
        val fillRight = trackLeft + (trackWidth * pct)
        if (pct > 0f && fillRight > trackLeft + 1f) {
            val fillRect = RectF(trackLeft, trackTop, fillRight, trackBottom)
            val clipPath = Path().apply {
                addRoundRect(fillRect, trackRadius, trackRadius, Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(clipPath)

            val topTint = CustomNotificationThemeResolver.compositeOver(
                CustomNotificationThemeResolver.withAlpha(Color.WHITE, 0.24f),
                palette.stateAccent
            )
            val bottomTint = CustomNotificationThemeResolver.compositeOver(
                CustomNotificationThemeResolver.withAlpha(Color.BLACK, 0.20f),
                palette.stateAccent
            )
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, trackTop, 0f, trackBottom,
                    intArrayOf(topTint, palette.stateAccent, bottomTint),
                    floatArrayOf(0f, 0.56f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(fillRect, fillPaint)

            if (showStripes) {
                val stripePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = CustomNotificationThemeResolver.withAlpha(Color.WHITE, 0.20f)
                    strokeWidth = trackHeight * 0.55f
                    style = Paint.Style.STROKE
                }
                val spacing = trackHeight * 1.45f
                var x = trackLeft - h + (stripePhasePx % spacing)
                while (x < fillRight + h) {
                    canvas.drawLine(x, trackBottom + 2f, x + h * 0.7f, trackTop - 2f, stripePaint)
                    x += spacing
                }
            }
            canvas.restore()

            if (showGlowHead && progress in 1..99) {
                val cx = fillRight.coerceIn(trackLeft + h * 0.35f, trackRight - h * 0.25f)
                val cy = h / 2f
                val glowR = h * 0.55f
                val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        cx, cy, glowR,
                        CustomNotificationThemeResolver.withAlpha(palette.stateAccent, 0.65f),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawCircle(cx, cy, glowR, glowPaint)

                val orbR = h * 0.32f
                val coreColor = if (palette.isDark) 0xFFFFF8EB.toInt() else Color.WHITE
                val orbFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = coreColor
                }
                canvas.drawCircle(cx, cy, orbR, orbFill)

                val orbStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = palette.stateAccent
                    style = Paint.Style.STROKE
                    strokeWidth = max(1.5f, h * 0.11f)
                }
                canvas.drawCircle(cx, cy, orbR, orbStroke)
            }
        }
        return bmp
    }

    /**
     * Renders the real-time speed sparkline (.dl-spark-path) with smooth line & soft gradient fill.
     */
    fun renderSparkline(
        widthPx: Int,
        heightPx: Int,
        samples: List<Long>,
        palette: CustomNotificationPalette
    ): Bitmap {
        val w = max(24, widthPx)
        val h = max(10, heightPx)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val padY = max(2f, h * 0.16f)
        val baseline = h - padY

        if (samples.size < 2 || samples.all { it <= 0L }) {
            val flatPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = CustomNotificationThemeResolver.withAlpha(palette.stateAccent, 0.36f)
                strokeWidth = max(1.5f, h * 0.11f)
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawLine(0f, baseline, w.toFloat(), baseline, flatPaint)
            return bmp
        }

        val maxVal = samples.maxOrNull()?.coerceAtLeast(1L)?.toFloat() ?: 1f
        val stepX = w.toFloat() / (samples.size - 1).toFloat()
        val usableH = h - (padY * 2f)

        val linePath = Path()
        val fillPath = Path()
        samples.forEachIndexed { idx, v ->
            val x = idx * stepX
            val y = baseline - ((v.coerceAtLeast(0L).toFloat() / maxVal) * usableH)
            if (idx == 0) {
                linePath.moveTo(x, y)
                fillPath.moveTo(x, h.toFloat())
                fillPath.lineTo(x, y)
            } else {
                val prevX = (idx - 1) * stepX
                val prevY = baseline - ((samples[idx - 1].coerceAtLeast(0L).toFloat() / maxVal) * usableH)
                val midX = (prevX + x) / 2f
                linePath.cubicTo(midX, prevY, midX, y, x, y)
                fillPath.cubicTo(midX, prevY, midX, y, x, y)
            }
        }
        fillPath.lineTo(w.toFloat(), h.toFloat())
        fillPath.close()

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                CustomNotificationThemeResolver.withAlpha(palette.stateAccent, 0.28f),
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(fillPath, fillPaint)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.stateAccent
            style = Paint.Style.STROKE
            strokeWidth = max(1.6f, h * 0.11f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        canvas.drawPath(linePath, linePaint)
        return bmp
    }

    /**
     * Renders a rounded 16:9 thumbnail bitmap with subtle dark vignette overlay.
     * Falls back cleanly to the prototype's geometric warm horizon artwork when [source] is null.
     */
    fun renderThumbnailCard(
        widthPx: Int,
        heightPx: Int,
        cornerRadiusPx: Float,
        palette: CustomNotificationPalette,
        source: Bitmap? = null
    ): Bitmap {
        val w = max(24, widthPx)
        val h = max(14, heightPx)
        val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val radius = min(cornerRadiusPx, min(w, h) / 2f)

        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawRoundRect(rect, radius, radius, maskPaint)

        val contentPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        }

        val inner = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val ic = Canvas(inner)
        if (source != null && !source.isRecycled) {
            // Center-crop scale
            val srcRatio = source.width.toFloat() / max(1, source.height).toFloat()
            val dstRatio = w.toFloat() / h.toFloat()
            val dstRect = if (srcRatio > dstRatio) {
                val scaledW = h * srcRatio
                val dx = (w - scaledW) / 2f
                RectF(dx, 0f, dx + scaledW, h.toFloat())
            } else {
                val scaledH = w / srcRatio
                val dy = (h - scaledH) / 2f
                RectF(0f, dy, w.toFloat(), dy + scaledH)
            }
            ic.drawBitmap(source, null, dstRect, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        } else {
            // Prototype _createDefaultThumbSVG() equivalent
            val baseStart = if (palette.isDark) 0xFF24211B.toInt() else palette.elevatedBg
            val baseEnd = if (palette.isDark) 0xFF0E0D0B.toInt() else palette.thumbBg
            ic.drawRect(
                rect,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), baseStart, baseEnd, Shader.TileMode.CLAMP)
                }
            )
            ic.drawRect(
                rect,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        w * 0.72f, h * 0.28f, w * 0.58f,
                        CustomNotificationThemeResolver.withAlpha(palette.stateAccent, 0.36f),
                        Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
            )
            drawWave(
                canvas = ic,
                w = w.toFloat(),
                h = h.toFloat(),
                baseY = h * 0.73f,
                amp1 = -h * 0.18f,
                amp2 = h * 0.12f,
                color = CustomNotificationThemeResolver.withAlpha(palette.stateAccent, 0.18f)
            )
            drawWave(
                canvas = ic,
                w = w.toFloat(),
                h = h.toFloat(),
                baseY = h * 0.84f,
                amp1 = -h * 0.12f,
                amp2 = h * 0.08f,
                color = CustomNotificationThemeResolver.withAlpha(0xFF879871.toInt(), 0.16f)
            )
        }

        // Subtle dark gradient overlay so play icon & duration badge always pop cleanly
        ic.drawRect(
            rect,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, 0f, h.toFloat(),
                    intArrayOf(
                        Color.TRANSPARENT,
                        CustomNotificationThemeResolver.withAlpha(0xFF080807.toInt(), 0.16f),
                        CustomNotificationThemeResolver.withAlpha(0xFF080807.toInt(), 0.68f)
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
        )

        canvas.drawBitmap(inner, 0f, 0f, contentPaint)
        inner.recycle()

        // Crisp hairline border around thumbnail
        val stroke = max(1f, min(w, h) * 0.018f)
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            color = CustomNotificationThemeResolver.withAlpha(
                if (palette.isDark) palette.textPrimary else palette.borderAccent,
                if (palette.isDark) 0.14f else 0.35f
            )
        }
        canvas.drawRoundRect(
            RectF(stroke / 2f, stroke / 2f, w - stroke / 2f, h - stroke / 2f),
            radius,
            radius,
            borderPaint
        )
        return output
    }
}
