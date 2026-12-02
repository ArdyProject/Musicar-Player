package com.musicar.player.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import com.musicar.player.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object AlbumArtHelper {

    private val memoryCache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt().coerceAtLeast(8 * 1024)
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    suspend fun extractHighResArtwork(
        context: Context,
        contentUri: Uri?,
        albumArtUri: Uri?,
        filePath: String? = null
    ): Bitmap? = withContext(Dispatchers.IO) {
        val cacheKey = "${contentUri}_${albumArtUri}_${filePath}"
        memoryCache.get(cacheKey)?.let { return@withContext it }

        var bitmap: Bitmap? = null

        // 1. Try MediaMetadataRetriever embedded picture from contentUri
        if (contentUri != null) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, contentUri)
                val artBytes = retriever.embeddedPicture
                if (artBytes != null && artBytes.isNotEmpty()) {
                    bitmap = decodeSampledBitmap(artBytes, 1080, 1080)
                }
            } catch (_: Exception) {
            } finally {
                try {
                    retriever.release()
                } catch (_: Exception) {
                }
            }
        }

        // 2. Try MediaMetadataRetriever from direct filePath
        if (bitmap == null && !filePath.isNullOrBlank()) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(filePath)
                val artBytes = retriever.embeddedPicture
                if (artBytes != null && artBytes.isNotEmpty()) {
                    bitmap = decodeSampledBitmap(artBytes, 1080, 1080)
                }
            } catch (_: Exception) {
            } finally {
                try {
                    retriever.release()
                } catch (_: Exception) {
                }
            }
        }

        // 3. Try Android 10+ ContentResolver.loadThumbnail
        if (bitmap == null && contentUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                bitmap = context.contentResolver.loadThumbnail(contentUri, Size(1024, 1024), null)
            } catch (_: Exception) {
            }
        }

        // 4. Try legacy albumArtUri stream
        if (bitmap == null && albumArtUri != null) {
            try {
                context.contentResolver.openInputStream(albumArtUri)?.use { stream ->
                    bitmap = BitmapFactory.decodeStream(stream)
                }
            } catch (_: Exception) {
            }
        }

        if (bitmap != null) {
            memoryCache.put(cacheKey, bitmap)
        }
        bitmap
    }

    private fun decodeSampledBitmap(data: ByteArray, reqWidth: Int, reqHeight: Int): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, options)

        var inSampleSize = 1
        if (options.outHeight > reqHeight || options.outWidth > reqWidth) {
            val halfHeight = options.outHeight / 2
            val halfWidth = options.outWidth / 2
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }

        val decodeOptions = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(data, 0, data.size, decodeOptions)
    }

    fun applyFullScreenArtwork(imageView: ImageView, bitmap: Bitmap?) {
        if (bitmap != null) {
            imageView.setPadding(0, 0, 0, 0)
            imageView.scaleType = ImageView.ScaleType.CENTER_CROP
            imageView.clearColorFilter()
            imageView.setImageBitmap(bitmap)
        } else {
            // Clean full-screen dark gradient placeholder when track has no embedded thumbnail
            imageView.setPadding(0, 0, 0, 0)
            imageView.scaleType = ImageView.ScaleType.CENTER_CROP
            imageView.setImageResource(R.drawable.bg_album_placeholder)
        }
    }
}
