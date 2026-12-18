package tn.cruisetunisie.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.TypedValue
import androidx.annotation.ColorInt
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.CancellationException
import tn.cruisetunisie.R

/**
 * Builds the map marker bitmaps (SPEC §5.4, DESIGN.md):
 * - people: round avatar (or monogram) inside a thin colored ring, with the first name in a small
 *   flat label underneath. Friends = red ring, group co-members = blue ring. Stale ones are dimmed
 *   by the caller (Marker.alpha);
 * - me: a navy disc with a red core and a surface halo, distinct from everybody else;
 * - events: blue pin for a CAR_MEET, red dot for a SORTIE meeting point.
 * Avatars are downloaded once with Coil and kept in memory for the screen's lifetime.
 */
class FriendMarkerFactory(private val context: Context) {

    private val res = context.resources
    private val avatars = HashMap<String, Bitmap>()
    private val failed = HashSet<String>()
    private val loading = HashSet<String>()
    private val icons = HashMap<String, Drawable>()

    /** Albert Sans Medium when already loaded (preloaded downloadable font), else the system medium sans. */
    private val labelTypeface: Typeface? =
        runCatching { ResourcesCompat.getCachedFont(context, R.font.albert_sans_medium) }.getOrNull()
            ?: Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private fun dp(v: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, res.displayMetrics)
    private fun sp(v: Float): Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, res.displayMetrics)

    // ---------------------------------------------------------------- avatars

    /** True when [url] still has to be downloaded (not cached, not in flight, not failed). */
    fun needsAvatar(url: String?): Boolean =
        !url.isNullOrBlank() && url !in avatars && url !in loading && url !in failed

    /** Downloads [url] into the cache. Returns true when a new bitmap is ready (redraw the markers). */
    suspend fun loadAvatar(url: String): Boolean {
        if (!needsAvatar(url)) return false
        loading += url
        return try {
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(dp(AVATAR_DP).toInt())
                .allowHardware(false) // drawn on a software Canvas
                .build()
            val result = SingletonImageLoader.get(context).execute(request)
            val bitmap = (result as? SuccessResult)?.image?.toBitmap()
            if (bitmap != null) {
                avatars[url] = bitmap
                icons.keys.removeAll { it.contains(url) }
                true
            } else {
                failed += url
                false
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed += url
            false
        } finally {
            loading -= url
        }
    }

    // ---------------------------------------------------------------- people

    /** Avatar marker. The anchor of the returned drawable's circle center is [personAnchorV]. */
    fun person(
        name: String,
        avatarUrl: String?,
        @ColorInt ringColor: Int,
        @ColorInt haloColor: Int,
        @ColorInt monogramBg: Int,
        @ColorInt monogramFg: Int,
        @ColorInt labelBg: Int,
        @ColorInt labelFg: Int,
    ): Drawable {
        val key = listOf("p", name, avatarUrl.orEmpty(), avatarUrl?.let { it in avatars }, ringColor, haloColor, labelBg)
            .joinToString("|")
        return icons.getOrPut(key) {
            BitmapDrawable(
                res,
                drawPerson(name, avatarUrl?.let { avatars[it] }, ringColor, haloColor, monogramBg, monogramFg, labelBg, labelFg),
            )
        }
    }

    /** Vertical anchor (0..1) of the avatar center in a [person] drawable of height [heightPx]. */
    fun personAnchorV(heightPx: Int): Float = (dp(AVATAR_DP) / 2f) / heightPx.coerceAtLeast(1)

    private fun drawPerson(
        name: String,
        avatar: Bitmap?,
        ringColor: Int,
        haloColor: Int,
        monogramBg: Int,
        monogramFg: Int,
        labelBg: Int,
        labelFg: Int,
    ): Bitmap {
        val size = dp(AVATAR_DP)
        val ring = dp(RING_DP)
        val halo = dp(HALO_DP)

        val firstName = name.trim().substringBefore(' ').take(MAX_LABEL_CHARS)
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = labelFg
            textSize = sp(LABEL_SP)
            typeface = labelTypeface ?: Typeface.DEFAULT
        }
        val padH = dp(6f)
        val labelH = labelPaint.fontMetrics.let { it.descent - it.ascent } + dp(4f)
        val labelW = if (firstName.isEmpty()) 0f else labelPaint.measureText(firstName) + padH * 2
        val gap = dp(3f)

        val width = maxOf(size, labelW).toInt() + 2
        val height = (size + if (firstName.isEmpty()) 0f else gap + labelH).toInt() + 2
        val bmp = createBitmap(width, height)
        val canvas = Canvas(bmp)
        val cx = width / 2f
        val cy = size / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Ring, then a hairline halo separating it from the photo.
        paint.color = ringColor
        canvas.drawCircle(cx, cy, size / 2f, paint)
        paint.color = haloColor
        canvas.drawCircle(cx, cy, size / 2f - ring, paint)
        val inner = size / 2f - ring - halo

        if (avatar != null) {
            val shader = BitmapShader(avatar, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val scale = (inner * 2) / minOf(avatar.width, avatar.height)
            val matrix = Matrix().apply {
                setScale(scale, scale)
                postTranslate(cx - avatar.width * scale / 2f, cy - avatar.height * scale / 2f)
            }
            shader.setLocalMatrix(matrix)
            canvas.drawCircle(cx, cy, inner, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader })
        } else {
            paint.color = monogramBg
            canvas.drawCircle(cx, cy, inner, paint)
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = monogramFg
                textSize = inner * 0.95f
                typeface = Typeface.create(labelTypeface ?: Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val fm = textPaint.fontMetrics
            canvas.drawText(MapLogic.monogram(name), cx, cy - (fm.ascent + fm.descent) / 2f, textPaint)
        }

        if (firstName.isNotEmpty()) {
            // Flat label: surface fill with the ring color as a 2dp underline (no shadow, no pill).
            val top = size + gap
            val rect = RectF(cx - labelW / 2f, top, cx + labelW / 2f, top + labelH)
            paint.color = labelBg
            canvas.drawRoundRect(rect, dp(2f), dp(2f), paint)
            paint.color = ringColor
            canvas.drawRect(rect.left, rect.bottom - dp(2f), rect.right, rect.bottom, paint)
            val fm = labelPaint.fontMetrics
            labelPaint.textAlign = Paint.Align.CENTER
            canvas.drawText(firstName, cx, rect.centerY() - (fm.ascent + fm.descent) / 2f - dp(1f), labelPaint)
        }
        return bmp
    }

    // ---------------------------------------------------------------- me

    /** My position: surface halo, navy disc, red core. */
    fun me(@ColorInt haloColor: Int): Drawable = icons.getOrPut("me|$haloColor") {
        val size = dp(ME_DP)
        val bmp = createBitmap(size.toInt() + 2, size.toInt() + 2)
        val canvas = Canvas(bmp)
        val c = bmp.width / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = haloColor
        canvas.drawCircle(c, c, size / 2f, paint)
        paint.color = ContextCompat.getColor(context, R.color.navy_brand)
        canvas.drawCircle(c, c, size / 2f - dp(3f), paint)
        paint.color = ContextCompat.getColor(context, R.color.cruise_red)
        canvas.drawCircle(c, c, dp(4.5f), paint)
        BitmapDrawable(res, bmp)
    }

    // ---------------------------------------------------------------- events

    /** CAR_MEET: the blue pin from the design system, enlarged for a comfortable touch target. */
    fun carMeet(): Drawable = icons.getOrPut("carmeet") {
        val pin = ContextCompat.getDrawable(context, R.drawable.meet_pin)!!
        val w = dp(PIN_W_DP).toInt()
        val h = dp(PIN_H_DP).toInt()
        BitmapDrawable(res, pin.toBitmap(w, h))
    }

    /** SORTIE meeting point: red dot punched out of the map by a surface outline. */
    fun sortie(@ColorInt haloColor: Int): Drawable = icons.getOrPut("sortie|$haloColor") {
        val size = dp(SORTIE_DP)
        val bmp = createBitmap(size.toInt() + 2, size.toInt() + 2)
        val canvas = Canvas(bmp)
        val c = bmp.width / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = haloColor
        canvas.drawCircle(c, c, size / 2f, paint)
        paint.color = ContextCompat.getColor(context, R.color.tag_sortie)
        canvas.drawCircle(c, c, size / 2f - dp(2.5f), paint)
        paint.color = haloColor
        canvas.drawCircle(c, c, dp(2.5f), paint)
        BitmapDrawable(res, bmp)
    }

    private companion object {
        const val AVATAR_DP = 44f
        const val RING_DP = 2.5f
        const val HALO_DP = 1.5f
        const val LABEL_SP = 11f
        const val MAX_LABEL_CHARS = 14
        const val ME_DP = 22f
        const val PIN_W_DP = 24f
        const val PIN_H_DP = 30f
        const val SORTIE_DP = 20f
    }
}
