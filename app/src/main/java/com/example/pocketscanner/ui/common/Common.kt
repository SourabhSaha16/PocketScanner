package com.example.pocketscanner.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.provider.Settings
import android.util.LruCache
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import com.example.pocketscanner.AppContainer
import com.example.pocketscanner.PocketScannerApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.math.max

@Composable
fun rememberContainer(): AppContainer {
    val ctx = LocalContext.current
    return remember { (ctx.applicationContext as PocketScannerApp).container }
}

/** Small in-memory cache of decoded page images, keyed by file + version (design doc 5: version busts caches). */
object ImageCache {
    private val cache = object : LruCache<String, ImageBitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    fun get(key: String): ImageBitmap? = cache.get(key)
    fun put(key: String, img: ImageBitmap) { cache.put(key, img) }
}

private fun decodeScaled(file: File, maxSide: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    if (bounds.outWidth <= 0) return null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
}

/** Loads [file] off the main thread. Re-loads when [version] changes; null while loading or if missing. */
@Composable
fun rememberFileImage(file: File?, version: Int, maxSide: Int = 1600): ImageBitmap? {
    val key = file?.let { "${it.path}#$version#$maxSide" }
    val state by produceState<ImageBitmap?>(initialValue = key?.let { ImageCache.get(it) }, key1 = key) {
        if (file == null || key == null) { value = null; return@produceState }
        ImageCache.get(key)?.let { value = it; return@produceState }
        val img = withContext(Dispatchers.IO) { decodeScaled(file, maxSide)?.asImageBitmap() }
        if (img != null) ImageCache.put(key, img)
        value = img
    }
    return state
}

/** True when the user turned animations off ("Remove animations" / animator scale 0). */
fun animationsDisabled(context: Context): Boolean =
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

fun View.confirmHaptic() {
    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
}

fun formatDate(ms: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(ms))

fun formatBytes(b: Long): String = when {
    b >= 1_000_000 -> String.format("%.1f MB", b / 1_000_000.0)
    b >= 1_000 -> String.format("%d KB", b / 1_000)
    else -> "$b B"
}
