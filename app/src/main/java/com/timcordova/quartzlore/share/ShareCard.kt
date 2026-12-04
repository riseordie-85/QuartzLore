package com.timcordova.quartzlore.share

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.PathParser
import com.timcordova.quartzlore.R
import com.timcordova.quartzlore.data.Book
import com.timcordova.quartzlore.data.Level
import com.timcordova.quartzlore.ui.Format
import com.timcordova.quartzlore.ui.LoreGlyph
import java.io.File
import java.io.FileOutputStream

enum class ShareFormat(val label: String, val width: Int, val height: Int) {
    Vertical("Vertical", 1080, 1920),
    Square("Square", 1080, 1080),
}

data class ShareAchievement(val title: String, val description: String)

/** Everything a card shows, taken at the moment the share panel opens. */
data class ShareInfo(
    val book: Book,
    val positionMs: Long,
    val speed: Float,
    val primary: Int,
    val secondary: Int,
    val shadows: Boolean,
    val overlay: Boolean,
    val blur: Level,
    val opacity: Level,
)

/**
 * Draws the shareable progress cards from Tim's mockups at full size: vertical (1080 x 1920, for
 * stories) and square (1080 x 1080, for timelines), each with an optional achievement banner.
 * Measurements are the mockups' pixels. The picture is made on the phone and only leaves it
 * when the listener picks somewhere to share it.
 */
object ShareCard {

    fun render(context: Context, info: ShareInfo, format: ShareFormat, achievement: ShareAchievement? = null): Bitmap {
        val w = format.width
        val h = format.height
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bitmap)
        val fonts = Fonts(context)
        val cover = loadCover(info.book.coverPath)

        // Black outside, with the gray blurred cover, like the app.
        c.drawColor(Color.BLACK)
        if (info.overlay && cover != null) {
            drawBlurred(c, cover, RectF(0f, 0f, w.toFloat(), h.toFloat()), info.blur, alphaFor(info.opacity) * 0.55f, gray = true)
        }

        // The colored container.
        val inset = 24f
        val box = RectF(inset, inset + if (format == ShareFormat.Vertical) 2f else 0f, w - inset, h - inset - if (format == ShareFormat.Vertical) 4f else 0f)
        val radius = 40f
        c.save()
        val clip = Path().apply { addRoundRect(box, radius, radius, Path.Direction.CW) }
        c.clipPath(clip)
        val bottom = ColorUtils.blendARGB(info.primary, info.secondary, 0.55f)
        c.drawRect(box, Paint().apply { shader = LinearGradient(0f, box.top, 0f, box.bottom, info.primary, bottom, Shader.TileMode.CLAMP) })
        if (info.overlay && cover != null) drawBlurred(c, cover, box, info.blur, alphaFor(info.opacity), gray = false)
        c.restore()

        val layout = when (format) {
            ShareFormat.Vertical -> if (achievement == null) VERTICAL else VERTICAL_BANNER
            ShareFormat.Square -> if (achievement == null) SQUARE else SQUARE_BANNER
        }

        achievement?.let { drawBanner(c, it, layout, info, fonts) }

        // Cover.
        val coverRect = RectF(
            (w - layout.cover) / 2f, layout.coverTop,
            (w + layout.cover) / 2f, layout.coverTop + layout.cover,
        )
        val coverRadius = layout.cover * 0.052f
        if (info.shadows) {
            val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                setShadowLayer(layout.cover * 0.035f, 0f, layout.cover * 0.012f, 0x99000000.toInt())
            }
            c.drawRoundRect(coverRect, coverRadius, coverRadius, shadow)
        }
        c.save()
        c.clipPath(Path().apply { addRoundRect(coverRect, coverRadius, coverRadius, Path.Direction.CW) })
        if (cover != null) {
            c.drawBitmap(cover, centerCrop(cover), coverRect, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        } else {
            c.drawColor(Color.BLACK)
            centered(c, info.book.title, w / 2f, coverRect.centerY(), fonts.bold(layout.cover * 0.09f, info.primary), coverRect.width() * 0.85f)
        }
        c.restore()

        // Text.
        val book = info.book
        val maxText = w - 140f
        centered(c, book.title, w / 2f, layout.title, fonts.bold(layout.titleSize, Color.BLACK), maxText)
        val byline = listOfNotNull(
            book.author.takeIf { it.isNotBlank() }?.let { "By: $it" },
            book.narrator.takeIf { it.isNotBlank() }?.let { "Narrated by: $it" },
        ).joinToString("  |  ")
        if (byline.isNotEmpty()) centered(c, byline, w / 2f, layout.byline, fonts.bold(30f, Color.BLACK), maxText)

        val position = info.positionMs.coerceIn(0, book.durationMs)
        val chapter = book.chapters.getOrNull(book.chapterIndexAt(position))
        val start = chapter?.startMs ?: 0
        val end = chapter?.endMs ?: book.durationMs
        chapter?.let { centered(c, it.title, w / 2f, layout.chapter, fonts.bold(40f, Color.BLACK), maxText) }
        val times = "${Format.clock(position - start)}     ${Format.left(book.durationMs - position, info.speed)}     -${Format.clock(end - position)}"
        centered(c, times, w / 2f, layout.times, fonts.bold(30f, Color.BLACK), maxText)

        // Timeline.
        val fraction = if (end > start) ((position - start).toFloat() / (end - start)).coerceIn(0f, 1f) else 0f
        drawScrub(c, RectF(113f, layout.scrub - 15f, w - 110f, layout.scrub + 15f), fraction, info)

        // Controls (a picture of them; nothing to press on a shared image).
        drawControls(c, w / 2f, layout.controls, layout.controlScale, info.secondary)

        return bitmap
    }

    /** Saves the card to the app's private cache and opens Android's share sheet. */
    fun share(context: Context, bitmap: Bitmap, title: String) {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "quartz-lore-${System.currentTimeMillis()}.png")
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.share", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TITLE, title)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(title, uri)
        context.startActivity(Intent.createChooser(send, "Share progress").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ---- Layouts (mockup pixels) ----------------------------------------------------------------

    private class Layout(
        val bannerTop: Float, val bannerHeight: Float, val bannerTitle: Float, val bannerText: Float,
        val coverTop: Float, val cover: Float,
        val title: Float, val titleSize: Float, val byline: Float, val chapter: Float, val times: Float,
        val scrub: Float, val controls: Float, val controlScale: Float,
    )

    // Text positions are baselines.
    private val VERTICAL = Layout(0f, 0f, 0f, 0f, 255f, 775f, 1165f, 54f, 1205f, 1275f, 1345f, 1404f, 1552f, 1f)
    private val VERTICAL_BANNER = Layout(55f, 182f, 66f, 28f, 355f, 775f, 1265f, 54f, 1305f, 1375f, 1445f, 1504f, 1652f, 1f)
    private val SQUARE = Layout(0f, 0f, 0f, 0f, 60f, 445f, 580f, 52f, 615f, 680f, 724f, 776f, 913f, 1f)
    private val SQUARE_BANNER = Layout(42f, 150f, 56f, 25f, 214f, 330f, 612f, 48f, 646f, 702f, 744f, 792f, 918f, 0.86f)

    // ---- Pieces -------------------------------------------------------------------------------

    private fun drawBanner(c: Canvas, a: ShareAchievement, l: Layout, info: ShareInfo, fonts: Fonts) {
        val rect = RectF(50f, l.bannerTop, 1030f, l.bannerTop + l.bannerHeight)
        val r = 42f
        if (info.shadows) {
            c.drawRoundRect(rect, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = info.secondary
                setShadowLayer(18f, 0f, 6f, 0x88000000.toInt())
            })
        }
        c.drawRoundRect(rect, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = info.secondary })
        c.drawRoundRect(rect, r, r, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 5f
        })
        val titleBase = rect.top + l.bannerHeight * 0.47f
        val textBase = rect.top + l.bannerHeight * 0.80f
        centered(c, a.title, rect.centerX(), titleBase, fonts.bold(l.bannerTitle, Color.BLACK), rect.width() - 60f)
        centered(c, "(${a.description})", rect.centerX(), textBase, fonts.bold(l.bannerText, Color.BLACK), rect.width() - 60f)
    }

    private fun drawScrub(c: Canvas, track: RectF, fraction: Float, info: ShareInfo) {
        val h = track.height()
        val outline = 5f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.BLACK
        c.drawRoundRect(track, h / 2, h / 2, p)
        val inner = RectF(track.left + outline, track.top + outline, track.right - outline, track.bottom - outline)
        val ih = inner.height()
        if (fraction > 0f) {
            p.color = info.primary
            val filled = RectF(inner.left, inner.top, inner.left + (inner.width() * fraction).coerceAtLeast(ih), inner.bottom)
            c.drawRoundRect(filled, ih / 2, ih / 2, p)
        }
        val cx = track.left + track.width() * fraction
        val r = 27f
        p.color = info.secondary
        c.drawCircle(cx, track.centerY(), r, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = outline
        p.color = Color.BLACK
        c.drawCircle(cx, track.centerY(), r - outline / 2, p)
    }

    private fun drawControls(c: Canvas, cx: Float, cy: Float, s: Float, accent: Int) {
        glyph(c, LoreGlyph.SkipPrev, cx - 287f * s, cy, 112f * s, accent, mirror = false, stroke = 1.3f)
        glyph(c, LoreGlyph.Refresh, cx - 177f * s, cy, 124f * s, accent, mirror = true, stroke = 1.3f)
        val play = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        c.drawCircle(cx, cy, 90f * s, play)
        glyph(c, LoreGlyph.Play, cx + 4f * s, cy, 86f * s, null, mirror = false, stroke = 1.5f, ink = Color.WHITE)
        glyph(c, LoreGlyph.Refresh, cx + 177f * s, cy, 124f * s, accent, mirror = false, stroke = 1.3f)
        glyph(c, LoreGlyph.SkipNext, cx + 287f * s, cy, 112f * s, accent, mirror = false, stroke = 1.3f)
    }

    /** Draws one of Tim's 24 x 24 icons centered on (cx, cy) at [size] pixels. */
    private fun glyph(c: Canvas, g: LoreGlyph, cx: Float, cy: Float, size: Float, fill: Int?, mirror: Boolean, stroke: Float, ink: Int = Color.BLACK) {
        val unit = size / 24f
        val m = Matrix().apply {
            setScale(if (mirror) -unit else unit, unit)
            postTranslate(if (mirror) cx + size / 2 else cx - size / 2, cy - size / 2)
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (fill != null) {
            paint.color = fill
            paint.style = Paint.Style.FILL
            if (g.fillCircle) {
                val center = floatArrayOf(12f, g.circleY).also { m.mapPoints(it) }
                c.drawCircle(center[0], center[1], g.circleR * unit, paint)
            }
            g.fills.forEach { d -> c.drawPath(path(d, m), paint) }
        }
        paint.color = ink
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = stroke * unit
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        g.strokes.forEach { d -> c.drawPath(path(d, m), paint) }
    }

    private fun path(d: String, m: Matrix): Path {
        val p = PathParser.createPathFromPathData(d)
        p.transform(m)
        return p
    }

    private fun centered(c: Canvas, text: String, x: Float, baseline: Float, paint: TextPaint, maxWidth: Float) {
        val shown = TextUtils.ellipsize(text, paint, maxWidth, TextUtils.TruncateAt.END).toString()
        paint.textAlign = Paint.Align.CENTER
        c.drawText(shown, x, baseline, paint)
    }

    // ---- Images -------------------------------------------------------------------------------

    private fun loadCover(path: String?): Bitmap? {
        if (path == null || !File(path).exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 800) sample *= 2
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun centerCrop(b: Bitmap): Rect {
        val side = minOf(b.width, b.height)
        val left = (b.width - side) / 2
        val top = (b.height - side) / 2
        return Rect(left, top, left + side, top + side)
    }

    /** Blur by shrinking and stretching back, which looks the same as the app's backdrop. */
    private fun drawBlurred(c: Canvas, cover: Bitmap, dst: RectF, blur: Level, alpha: Float, gray: Boolean) {
        val target = when (blur) {
            Level.Off -> 0
            Level.Some -> 90
            Level.More -> 40
            Level.Most -> 18
        }
        // Cover-fit the destination's shape before shrinking.
        val aspect = dst.width() / dst.height()
        val srcH = cover.height.toFloat()
        val srcW = srcH * aspect
        val src = if (srcW <= cover.width) {
            val left = ((cover.width - srcW) / 2).toInt()
            Rect(left, 0, left + srcW.toInt(), cover.height)
        } else {
            val h = (cover.width / aspect).toInt()
            val top = (cover.height - h) / 2
            Rect(0, top, cover.width, top + h)
        }
        var image = Bitmap.createBitmap(cover, src.left, src.top, src.width().coerceAtLeast(1), src.height().coerceAtLeast(1))
        if (target > 0) {
            val mid = Bitmap.createScaledBitmap(image, 120, (120 / aspect).toInt().coerceAtLeast(1), true)
            image = Bitmap.createScaledBitmap(mid, target, (target / aspect).toInt().coerceAtLeast(1), true)
        }
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            this.alpha = (alpha * 255).toInt().coerceIn(0, 255)
            if (gray) colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        }
        c.drawBitmap(image, null, dst, paint)
    }

    private fun alphaFor(opacity: Level) = when (opacity) {
        Level.Off -> 1f
        Level.Some -> 0.7f
        Level.More -> 0.48f
        Level.Most -> 0.3f
    }

    private class Fonts(context: Context) {
        private val face: Typeface = ResourcesCompat.getFont(context, R.font.open_sans_700) ?: Typeface.DEFAULT_BOLD
        fun bold(size: Float, color: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = face
            textSize = size
            this.color = color
        }
    }
}
