package com.novelreader.app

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
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Shrunk covers kept in memory, so that scrolling back to a book doesn't read its file again. */
private val covers = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

/** The picture at [file], no wider than [width] pixels. */
private fun shrunk(file: File, width: Int): Bitmap? {
    val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, size)
    var sample = 1
    while (size.outWidth / (sample * 2) >= width) sample *= 2
    val image = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    if (image.width <= width) return image
    return Bitmap.createScaledBitmap(image, width, (image.height * width.toLong() / image.width).toInt().coerceAtLeast(1), true)
}

/** Read in the background, so that scrolling doesn't wait for it. Null until it is ready. */
@Composable
fun rememberCover(file: File, width: Int): ImageBitmap? {
    val key = remember(file, width) { "${file.path}:${file.lastModified()}:$width" }
    var image by remember(key) { mutableStateOf(covers.get(key)) }
    LaunchedEffect(key) {
        if (image == null) {
            image = withContext(Dispatchers.IO) { shrunk(file, width)?.asImageBitmap()?.also { covers.put(key, it) } }
        }
    }
    return image
}
