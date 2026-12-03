package com.timcordova.quartzlore.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import com.timcordova.quartzlore.graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/** Saved cover files plus a memory cache of decoded covers at a few sizes. */
class CoverCache(context: Context) {
    val dir = File(context.filesDir, "covers").apply { mkdirs() }

    private val memory = object : LruCache<String, ImageBitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val sizesByPath = HashMap<String, MutableSet<Int>>()

    /** Downscales and saves a cover so the library never has to re-read the audio file for it. */
    fun save(bytes: ByteArray, name: String): File? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, 1400) }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val longest = maxOf(bitmap.width, bitmap.height)
        val scaled = if (longest > 1400) {
            val f = 1400f / longest
            Bitmap.createScaledBitmap(bitmap, (bitmap.width * f).toInt(), (bitmap.height * f).toInt(), true)
        } else bitmap
        val file = File(dir, name)
        FileOutputStream(file).use { scaled.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        return file
    }

    fun peek(path: String?, size: Int): ImageBitmap? {
        if (path == null) return null
        memory.get("$path@$size")?.let { return it }
        // Any other size already decoded is better than an empty frame while the right one loads.
        val sizes = synchronized(sizesByPath) { sizesByPath[path]?.toList() }.orEmpty()
        return sizes.sortedByDescending { it }.firstNotNullOfOrNull { memory.get("$path@$it") }
    }

    suspend fun load(path: String, size: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        memory.get("$path@$size")?.let { return@withContext it }
        val file = File(path)
        if (!file.exists()) return@withContext null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, size) }
        val bitmap = BitmapFactory.decodeFile(path, opts) ?: return@withContext null
        val image = bitmap.asImageBitmap()
        memory.put("$path@$size", image)
        synchronized(sizesByPath) { sizesByPath.getOrPut(path) { mutableSetOf() }.add(size) }
        image
    }

    private fun sampleSize(w: Int, h: Int, target: Int): Int {
        var sample = 1
        while (min(w, h) / (sample * 2) >= target) sample *= 2
        return sample
    }
}

/** A cover at about [size] pixels, shown right away from memory when it can be. */
@Composable
fun rememberCover(path: String?, size: Int): ImageBitmap? {
    val covers = LocalContext.current.graph.covers
    var image by remember(path, size) { mutableStateOf(covers.peek(path, size)) }
    LaunchedEffect(path, size) {
        if (path != null) covers.load(path, size)?.let { image = it }
    }
    return image
}

/** Picks a primary and a secondary color from a cover, both light enough for black text. */
object CoverColors {
    fun extract(bitmap: Bitmap): Pair<Int, Int>? {
        val palette = Palette.from(bitmap).maximumColorCount(24).clearFilters().generate()
        val colorful = palette.swatches.filter { swatch ->
            val hsl = swatch.hsl
            hsl[1] > 0.22f && hsl[2] in 0.18f..0.92f
        }
        if (colorful.isEmpty()) return null
        val total = colorful.sumOf { it.population }.toFloat()
        val primary = colorful.maxBy { it.population * (0.4f + it.hsl[1]) }
        val second = colorful.filter { it !== primary }.maxByOrNull { swatch ->
            val distance = hueDistance(swatch.hsl[0], primary.hsl[0]) / 180f
            sqrt(swatch.population / total) * (0.15f + distance) * (0.4f + swatch.hsl[1])
        }
        val primaryColor = readable(primary.rgb, minLight = 0.55f, maxLight = 0.78f)
        val secondaryColor = if (second != null && hueDistance(second.hsl[0], primary.hsl[0]) > 25f) {
            readable(second.rgb, minLight = 0.45f, maxLight = 0.7f)
        } else {
            // Only one color on the cover: use its neighbor on the color wheel.
            val hsl = FloatArray(3).also { ColorUtils.colorToHSL(primaryColor, it) }
            hsl[0] = (hsl[0] + 320f) % 360f
            hsl[1] = hsl[1].coerceAtLeast(0.7f)
            hsl[2] = 0.55f
            ColorUtils.HSLToColor(hsl)
        }
        return primaryColor to secondaryColor
    }

    /** All colorful swatches, for the suggestions under the color picker. */
    fun suggestions(bitmap: Bitmap): List<Int> =
        Palette.from(bitmap).maximumColorCount(16).generate().swatches
            .sortedByDescending { it.population }
            .map { readable(it.rgb, 0.4f, 0.8f) }
            .distinct()
            .take(8)

    fun readable(color: Int, minLight: Float, maxLight: Float): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        hsl[2] = hsl[2].coerceIn(minLight, maxLight)
        return ColorUtils.HSLToColor(hsl)
    }

    private fun hueDistance(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }
}
