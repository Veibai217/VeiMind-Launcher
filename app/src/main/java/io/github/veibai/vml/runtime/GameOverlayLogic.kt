package io.github.veibai.vml.runtime

import kotlin.math.max

/**
 * Software-canvas rendering policy for GameActivity's Compose HUD overlay.
 *
 * GameActivity intentionally disables window hardware acceleration to avoid MIUI libMiGL /
 * RenderThread conflicts with the embedded HotSpot GLES context. On a software Canvas,
 * Canvas.drawRenderNode() throws IllegalArgumentException("Software rendering doesn't support
 * drawRenderNode") and crashes the ART main thread, killing the entire :game process.
 *
 * Verified crash trace on MIUI Android 12/13:
 *   DrawGlowOverscrollModifier.draw -> GraphicsLayer -> Canvas.drawRenderNode -> ViewRootImpl.drawSoftware.
 * Therefore overscroll effects, non-zero shadow elevations, selection magnifiers and separate
 * hardware Dialog windows must all remain disabled in GameHudOverlay.
 */
object OverlayRenderPolicy {
    const val SHADOW_ELEVATION_DP = 0f
    const val TONAL_ELEVATION_DP = 0f
    const val BUTTON_SHADOW_ELEVATION_DP = 0f
    const val ALLOW_OVERSCROLL = false
    const val ALLOW_SELECTION_MAGNIFIER = false
    const val USE_SEPARATE_DIALOG_WINDOW = false
}

/**
 * Pure-Kotlin helpers for game overlay log sanitization, boot-completion detection and
 * floating bubble / draggable log card geometry. Kept free of Android/Compose imports
 * so they are directly verifiable with local JVM unit tests.
 */
object LogTextSanitizer {

    // OSC sequences terminated by BEL or ST (ESC \)
    private val ansiOsc = Regex("\u001B\\][^\u0007\u001B]*(?:\u0007|\u001B\\\\)")

    // CSI sequences such as ESC[94m, ESC[1;32m, ESC[?25l
    private val ansiCsi = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")

    // Two-byte escape sequences (e.g. ESC ( B, ESC c)
    private val ansiOther = Regex("\u001B(?:[()][0-2A-Z]|[@-Z\\\\-_])")

    // Orphan SGR codes whose leading ESC byte was dropped (e.g. "[94m [1m[I] [0m").
    // Only matches pure numeric SGR parameters at line start or right after whitespace
    // so normal tags like [I], [W], [E], [Mindustry] or [160.9] are never touched.
    private val orphanSgr = Regex("(?:(?<=^)|(?<=\\s))\\[(?:\\d{1,3};?)*m[ \\t]*")

    // Remaining C0 controls (except TAB=\u0009 and LF=\u000A) and DEL
    private val strayControls = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]")

    fun clean(input: String): String {
        if (input.isEmpty()) return input
        var s = input.replace("\r\n", "\n").replace('\r', '\n')
        if (s.contains('\u001B')) {
            s = ansiOsc.replace(s, "")
            s = ansiCsi.replace(s, "")
            s = ansiOther.replace(s, "")
        }
        if (s.contains('[')) s = orphanSgr.replace(s, "")
        s = strayControls.replace(s, "")
        return s
    }

    /**
     * Mindustry ClientLauncher prints "Total time to load: <ms>" right after all assets
     * and UI are initialized. Community server fetch ("Fetched ... community servers")
     * is another reliable main-menu indicator.
     */
    fun isLoadCompleteSignal(chunk: String): Boolean {
        val c = clean(chunk)
        return c.contains("Total time to load", ignoreCase = true) ||
            c.contains("community servers", ignoreCase = true)
    }
}

object OverlayGeometry {

    const val DEFAULT_BOTTOM_ZONE_FRACTION = 0.28f
    const val FAST_FLING_VELOCITY_PX_S = 1600f

    /** Clamps a card's top-left position so it stays fully inside the safe (cutout-inset) bounds. */
    fun clampCardPosition(
        x: Float,
        y: Float,
        containerW: Float,
        containerH: Float,
        cardW: Float,
        cardH: Float,
        safeLeft: Float = 0f,
        safeTop: Float = 0f,
        safeRight: Float = 0f,
        safeBottom: Float = 0f
    ): Pair<Float, Float> {
        val minX = safeLeft
        val maxX = max(minX, containerW - safeRight - cardW)
        val minY = safeTop
        val maxY = max(minY, containerH - safeBottom - cardH)
        return x.coerceIn(minX, maxX) to y.coerceIn(minY, maxY)
    }

    fun initialCardPosition(
        containerW: Float,
        containerH: Float,
        cardW: Float,
        cardH: Float,
        safeLeft: Float = 0f,
        safeTop: Float = 0f,
        safeRight: Float = 0f,
        safeBottom: Float = 0f
    ): Pair<Float, Float> {
        val availW = (containerW - safeLeft - safeRight - cardW).coerceAtLeast(0f)
        val availH = (containerH - safeTop - safeBottom - cardH).coerceAtLeast(0f)
        return clampCardPosition(
            x = safeLeft + availW * 0.5f,
            y = safeTop + availH * 0.32f,
            containerW = containerW,
            containerH = containerH,
            cardW = cardW,
            cardH = cardH,
            safeLeft = safeLeft,
            safeTop = safeTop,
            safeRight = safeRight,
            safeBottom = safeBottom
        )
    }

    /** True when the card's vertical center has entered the lower-middle drop zone. */
    fun isInBottomCollapseZone(
        cardCenterY: Float,
        containerH: Float,
        bottomZoneFraction: Float = DEFAULT_BOTTOM_ZONE_FRACTION
    ): Boolean {
        if (containerH <= 0f) return false
        return cardCenterY >= containerH * (1f - bottomZoneFraction)
    }

    fun shouldCollapseOnRelease(
        cardCenterY: Float,
        containerH: Float,
        velocityY: Float,
        bottomZoneFraction: Float = DEFAULT_BOTTOM_ZONE_FRACTION
    ): Boolean {
        if (isInBottomCollapseZone(cardCenterY, containerH, bottomZoneFraction)) return true
        // Downward fling below mid-screen also dismisses, matching mobile sheet habits.
        return velocityY > FAST_FLING_VELOCITY_PX_S && cardCenterY > containerH * 0.5f
    }

    /**
     * Snaps a floating bubble horizontally to the nearest left/right safe edge while
     * keeping the user's chosen vertical position.
     */
    fun snapBubblePosition(
        x: Float,
        y: Float,
        bubbleW: Float,
        bubbleH: Float,
        containerW: Float,
        containerH: Float,
        safeLeft: Float = 0f,
        safeTop: Float = 0f,
        safeRight: Float = 0f,
        safeBottom: Float = 0f,
        edgeMargin: Float = 8f
    ): Pair<Float, Float> {
        val leftX = safeLeft + edgeMargin
        val rightX = (containerW - safeRight - bubbleW - edgeMargin).coerceAtLeast(leftX)
        val minY = safeTop + edgeMargin
        val maxY = (containerH - safeBottom - bubbleH - edgeMargin).coerceAtLeast(minY)
        val clampedY = y.coerceIn(minY, maxY)

        val distToLeft = kotlin.math.abs(x - leftX)
        val distToRight = kotlin.math.abs(rightX - x)
        val finalX = if (distToLeft <= distToRight) leftX else rightX
        return finalX to clampedY
    }
}
