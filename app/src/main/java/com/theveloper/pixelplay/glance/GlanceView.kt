package com.theveloper.pixelplay.glance

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.os.PowerManager
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import androidx.core.graphics.ColorUtils
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.toPath
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.ui.effects.SongCuts
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sin

/**
 * The cover on the always-on display, cut to the song's shape, with the song's progress running
 * around it. It draws its own frames: while the screen dozes, Android's animators stall.
 */
@SuppressLint("ViewConstructor")
internal class GlanceView(context: Context) : View(context) {
    var options = GlanceOptions()
        set(value) {
            field = value
            wake()
        }

    /** Battery saver keeps the cover still. */
    var isCalm = false
        set(value) {
            field = value
            wake()
        }

    /** The song's position from 0 to 1, asked for on every frame. */
    var progress: () -> Float = { 0f }

    private val density = resources.displayMetrics.density
    private val draws = context.getSystemService(PowerManager::class.java)
        .newWakeLock(DRAW_WAKE_LOCK, "PixelPlayer:glance").apply { setReferenceCounted(false) }

    private val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3f * density
    }
    private val titlePaint = textPaint(sp = 20f, weight = 600)
    private val artistPaint = textPaint(sp = 14f, weight = 500)

    private val shape = Path()
    private val placed = Path()
    private val segment = Path()
    private val matrix = Matrix()
    private val measure = PathMeasure()
    private val point = FloatArray(2)

    private var cut = 0
    private var morph = Morph(SongCuts[0], SongCuts[0])
    private var art: Art? = null
    private var lastArt: Art? = null
    private var accent = Color.WHITE
    private var lastAccent = Color.WHITE
    private var text = Words("", "")
    private var lastText = text

    private val bornAt = now()
    private var songAt = bornAt
    private var artAt = bornAt
    private var accentAt = bornAt
    private var goneAt = 0L
    private var onGone: (() -> Unit)? = null
    private var isDrawing = false

    private val frame = Runnable {
        if (!isDrawing) return@Runnable
        // Without this lock the panel holds the last picture and nothing new gets through.
        draws.acquire(LOCK_MS)
        invalidate()
        schedule()
    }

    fun showSong(id: String, title: String, artist: String) {
        val next = id.hashCode().mod(SongCuts.size).let { if (it == cut) (it + 1) % SongCuts.size else it }
        morph = Morph(SongCuts[cut], SongCuts[next])
        cut = next
        lastText = text
        text = Words(title, artist)
        songAt = now()
        wake()
    }

    fun showArt(bitmap: Bitmap?) {
        lastArt = art
        art = bitmap?.let { Art(it) }
        artAt = now()
        wake()
    }

    fun showAccent(color: Int) {
        lastAccent = accent
        accent = color
        accentAt = now()
        wake()
    }

    /** Fades out, then calls [then]. [cancelHide] brings it back. */
    fun hide(then: () -> Unit) {
        if (goneAt != 0L) return
        goneAt = now()
        onGone = then
        wake()
    }

    fun cancelHide() {
        goneAt = 0L
        onGone = null
        wake()
    }

    /** False while the panel is off, as with the phone in a pocket. */
    fun setDrawing(drawing: Boolean) {
        if (isDrawing == drawing) return
        isDrawing = drawing
        if (drawing) wake() else stop()
    }

    override fun onDetachedFromWindow() {
        isDrawing = false
        stop()
        super.onDetachedFromWindow()
    }

    private fun stop() {
        removeCallbacks(frame)
        if (draws.isHeld) draws.release()
    }

    private fun wake() {
        if (!isDrawing) return
        removeCallbacks(frame)
        post(frame)
    }

    private fun schedule() {
        val gone = goneAt
        if (gone != 0L && now() - gone > FADE_MS) {
            onGone?.also { onGone = null }?.invoke()
            return
        }
        val settling = now() - max(max(songAt, artAt), max(accentAt, max(bornAt, gone))) < CHANGE_MS
        postDelayed(frame, glanceFrameDelay(settling, options.moving && !isCalm))
    }

    override fun onDraw(canvas: Canvas) {
        val now = now()
        val shown = EASE.getInterpolation(part(now, bornAt, FADE_MS)) *
            if (goneAt == 0L) 1f else 1f - part(now, goneAt, FADE_MS)
        if (shown <= 0f) return

        val turning = options.moving && !isCalm
        val changed = part(now, songAt, CHANGE_MS)
        val seconds = if (turning) (now - bornAt) / 1000f else 0f
        // A new song gives the cover a push, which runs out into the slow turn.
        val angle = seconds * DEGREES_PER_SECOND - 120f * (1f - EASE.getInterpolation(changed))
        val breath = if (turning) 1f + 0.02f * sin(seconds * 2f * PI.toFloat() / 7f) else 1f

        // Nothing may stay on the same pixels for hours.
        val minute = now / 60_000
        val drift = EASE.getInterpolation(((now % 60_000) / 4_000f).coerceAtMost(1f))
        val cx = width / 2f + density * mix(driftX(minute - 1), driftX(minute), drift)
        val cy = height * options.heightPercent / 100f + density * mix(driftY(minute - 1), driftY(minute), drift)

        val size = width * options.sizePercent / 100f * breath
        shape.rewind()
        morph.toPath(OVERSHOOT.getInterpolation(changed), shape)

        place(cx, cy, size, angle)
        val swap = EASE.getInterpolation(part(now, artAt, CHANGE_MS))
        lastArt?.takeIf { swap < 1f }?.draw(canvas, cx, cy, size, shown)
        art?.draw(canvas, cx, cy, size, shown * swap) ?: if (swap >= 1f) lastArt = null else Unit

        place(cx, cy, size * RING, angle)
        drawRing(canvas, cx, cy, ColorUtils.blendARGB(lastAccent, accent, part(now, accentAt, CHANGE_MS)), shown)

        if (options.showTitle) {
            val top = cy + width * options.sizePercent / 100f * RING / 2f + 36f * density
            val roll = EASE.getInterpolation(changed)
            val step = 14f * density
            if (roll < 1f) lastText.draw(canvas, cx, top - step * roll, shown * (1f - roll))
            text.draw(canvas, cx, top + step * (1f - roll), shown * roll)
        }
    }

    private fun place(cx: Float, cy: Float, size: Float, angle: Float) {
        // Material shapes fill a unit box.
        matrix.setTranslate(-0.5f, -0.5f)
        matrix.postScale(size, size)
        matrix.postRotate(angle)
        matrix.postTranslate(cx, cy)
        placed.rewind()
        shape.transform(matrix, placed)
    }

    private fun drawRing(canvas: Canvas, cx: Float, cy: Float, color: Int, shown: Float) {
        ringPaint.color = color
        ringPaint.alpha = (45 * shown).toInt()
        canvas.drawPath(placed, ringPaint)

        measure.setPath(placed, true)
        val length = measure.length
        if (length <= 0f || !measure.getPosTan(0f, point, null)) return
        // The outline turns with the cover, and the progress still starts at the top.
        val first = Math.toDegrees(atan2(point[1] - cy, point[0] - cx).toDouble()).toFloat()
        val start = length * ((-90f - first).mod(360f) / 360f)
        val end = start + length * progress().coerceIn(0f, 1f)
        segment.rewind()
        measure.getSegment(start, end.coerceAtMost(length), segment, true)
        if (end > length) measure.getSegment(0f, end - length, segment, false)
        ringPaint.alpha = (190 * shown).toInt()
        canvas.drawPath(segment, ringPaint)
    }

    private fun textPaint(sp: Float, weight: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp * density * resources.configuration.fontScale
        textAlign = Paint.Align.CENTER
        color = Color.WHITE
        typeface = runCatching {
            val font = Font.Builder(resources, R.font.gflex_variable)
                .setFontVariationSettings("'wght' $weight, 'ROND' 100")
                .build()
            Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build()).build()
        }.getOrDefault(Typeface.DEFAULT)
    }

    private inner class Words(private val title: String, private val artist: String) {
        private var fitted: Pair<CharSequence, CharSequence>? = null

        fun draw(canvas: Canvas, x: Float, y: Float, alpha: Float) {
            val room = width * 0.8f
            val (first, second) = fitted ?: Pair(
                TextUtils.ellipsize(title, titlePaint, room, TextUtils.TruncateAt.END),
                TextUtils.ellipsize(artist, artistPaint, room, TextUtils.TruncateAt.END),
            ).also { if (width > 0) fitted = it }
            titlePaint.alpha = (200 * alpha).toInt()
            artistPaint.alpha = (135 * alpha).toInt()
            canvas.drawText(first, 0, first.length, x, y, titlePaint)
            canvas.drawText(second, 0, second.length, x, y + artistPaint.textSize * 1.5f, artistPaint)
        }
    }

    private inner class Art(private val bitmap: Bitmap) {
        private val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        private val fit = Matrix()

        fun draw(canvas: Canvas, cx: Float, cy: Float, size: Float, alpha: Float) {
            // The picture stays upright inside the turning shape, a bit larger than it so corners never run out.
            val scale = size * 1.1f / minOf(bitmap.width, bitmap.height)
            fit.setScale(scale, scale)
            fit.postTranslate(cx - bitmap.width * scale / 2f, cy - bitmap.height * scale / 2f)
            shader.setLocalMatrix(fit)
            artPaint.shader = shader
            artPaint.alpha = (ART_ALPHA * alpha).toInt()
            canvas.drawPath(placed, artPaint)
        }
    }

    private companion object {
        /** PowerManager.DRAW_WAKE_LOCK. The constant is hidden, asking for the lock needs only WAKE_LOCK. */
        const val DRAW_WAKE_LOCK = 0x80
        const val LOCK_MS = 1_000L
        const val FADE_MS = 700L
        const val CHANGE_MS = 1_400L
        const val DEGREES_PER_SECOND = 6f
        const val RING = 1.16f
        const val ART_ALPHA = 215

        val EASE = PathInterpolator(0.2f, 0f, 0f, 1f)
        val OVERSHOOT = OvershootInterpolator(1.4f)

        fun now() = SystemClock.uptimeMillis()
        fun part(now: Long, since: Long, length: Long) = ((now - since).toFloat() / length).coerceIn(0f, 1f)
        fun mix(from: Float, to: Float, part: Float) = from + (to - from) * part
        fun driftX(minute: Long) = 10f * sin(minute * 2.4f)
        fun driftY(minute: Long) = 8f * sin(minute * 1.7f)
    }
}

/** Milliseconds to the next frame: smooth while something changes, then slow, or rare when nothing moves. */
internal fun glanceFrameDelay(settling: Boolean, turning: Boolean): Long = when {
    settling -> 16L
    turning -> 33L
    else -> 10_000L
}
